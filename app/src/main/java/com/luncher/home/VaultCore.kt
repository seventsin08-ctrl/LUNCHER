package com.luncher.home

/**
 * ODIN'S VAULT — the pure, Android-free core (unit-tested).
 *
 * The launcher only watches for inactivity on its own Home Screen and shows a warning. The real
 * protection is Android's own lock: at expiry the controller asks Android to lock the device
 * (DevicePolicyManager.lockNow, with the owner's explicit device-admin opt-in). Android then owns the
 * keyguard, credentials, biometrics, recovery and emergency access. Nothing here stores, sees or
 * collects a PIN, pattern, password or biometric.
 *
 * All times are android.os.SystemClock.elapsedRealtime() milliseconds (monotonic; wall-clock changes
 * and rotation don't move the deadline).
 */
enum class VaultState(val label: String) {
    DISABLED("Disabled"),
    SETUP_REQUIRED("Setup required"),
    /** Enabled and ready, but the Home Screen isn't in front (another app, screen off, Settings…). */
    READY("Ready"),
    WATCHING("Watching"),
    WARNING("Warning"),
    LOCK_REQUESTED("Locking"),
    /** Android was locked (or the launcher restarted): the separate Vault code is needed before Home shows. */
    VAULT_REQUIRED("Vault required"),
    VERIFYING("Verifying"),
    VERIFIED("Verified")
}

/** What Android reports right now. Never cached across process death as "protected". */
data class VaultReadiness(val deviceSecure: Boolean, val lockAuthorized: Boolean, val vaultCode: Boolean = true) {
    /** Android's own lock, permission to request it, and the independent Vault code all exist. */
    val ready get() = deviceSecure && lockAuthorized && vaultCode
}

object VaultTiming {
    const val MIN_ACTIVATE_S = 30
    const val MAX_ACTIVATE_S = 120 * 60
    const val MIN_WARNING_S = 5
    const val MAX_WARNING_S = 60
    const val DEFAULT_ACTIVATE_S = 10 * 60
    const val DEFAULT_WARNING_S = 15

    /** Quick choices (seconds): 30 s, 1, 2, 3, 5, 10, 15, 20 and 30 minutes. */
    val ACTIVATE_CHOICES = listOf(30, 60, 120, 180, 300, 600, 900, 1200, 1800)
    val WARNING_CHOICES = listOf(5, 10, 15, 20, 30, 60)
    /** Custom duration steps: 30 s, then every whole minute up to 120. */
    val CUSTOM_STEPS: List<Int> = listOf(30) + (1..120).map { it * 60 }

    fun clampActivate(s: Int) = s.coerceIn(MIN_ACTIVATE_S, MAX_ACTIVATE_S)
    fun clampWarning(s: Int) = s.coerceIn(MIN_WARNING_S, MAX_WARNING_S)

    /** "30 sec", "2 min", "2 min 15 sec", "120 min". */
    fun format(totalSec: Int): String {
        val m = totalSec / 60; val s = totalSec % 60
        return when {
            m == 0 -> "$s sec"
            s == 0 -> "$m min"
            else -> "$m min $s sec"
        }
    }

    /** Long form for lists: "30 seconds", "1 minute", "10 minutes". */
    fun spoken(sec: Int): String = when {
        sec < 60 -> "$sec seconds"
        sec % 60 != 0 -> format(sec)
        sec == 60 -> "1 minute"
        else -> "${sec / 60} minutes"
    }
}

/**
 * The single authoritative Vault state. Every event goes through here (on the UI thread); timers
 * scheduled by the controller carry the [generation] they were made for and are ignored if it moved.
 */
class VaultMachine(activateSec: Int = VaultTiming.DEFAULT_ACTIVATE_S, warningSec: Int = VaultTiming.DEFAULT_WARNING_S) {
    var activateMs = VaultTiming.clampActivate(activateSec) * 1000L; private set
    var warningMs = VaultTiming.clampWarning(warningSec) * 1000L; private set

    var enabled = false; private set
    var readiness = VaultReadiness(false, false); private set
    var homeVisible = false; private set
    var state = VaultState.DISABLED; private set
    /** When the warning starts / when Android is asked to lock (elapsedRealtime ms; 0 = none). */
    var warningAt = 0L; private set
    var deadline = 0L; private set
    /** Bumped whenever the countdown is started, reset or cancelled. */
    var generation = 0; private set
    /** The last lock attempt's error (null = none / succeeded). */
    var lastLockError: String? = null; private set

    fun setDurations(activateSec: Int, warningSec: Int, now: Long) {
        activateMs = VaultTiming.clampActivate(activateSec) * 1000L
        warningMs = VaultTiming.clampWarning(warningSec) * 1000L
        if (state == VaultState.WATCHING || state == VaultState.WARNING) restart(now)
    }

    fun configure(enabled: Boolean, readiness: VaultReadiness, now: Long) {
        this.enabled = enabled; this.readiness = readiness
        settle(now)
    }

    /** The Home Screen came to the front and is interactive: a fresh interval starts. */
    fun homeShown(now: Long) { homeVisible = true; if (state != VaultState.VAULT_REQUIRED && state != VaultState.LOCK_REQUESTED) settle(now, fresh = true) }

    /** Another app, Settings, screen off…: the home-only countdown ends (return starts fresh). */
    fun homeHidden() {
        homeVisible = false
        if (state == VaultState.WATCHING || state == VaultState.WARNING) { state = VaultState.READY; clear() }
    }

    /** Real interaction on the Home Screen (touch, scroll, keyboard). Doesn't cancel a running warning. */
    fun interaction(now: Long): Boolean {
        if (state != VaultState.WATCHING) return false
        restart(now); return true
    }

    /** The explicit "Keep unlocked" action. Only counts for the warning it was shown for. */
    fun keepUnlocked(now: Long, forGeneration: Int): Boolean {
        if (state != VaultState.WARNING || forGeneration != generation) return false
        // Expiry won the race: Android has (or is about to have) the lock; a late cancel can't undo it.
        if (now >= deadline) return false
        state = VaultState.WATCHING; restart(now); return true
    }

    /** Timer callback. Returns what the controller must do now. */
    fun tick(now: Long, forGeneration: Int): Action {
        if (forGeneration != generation) return Action.NONE
        return when (state) {
            VaultState.WATCHING -> if (now >= deadline) { state = VaultState.LOCK_REQUESTED; Action.LOCK }
                else if (now >= warningAt) { state = VaultState.WARNING; Action.SHOW_WARNING } else Action.NONE
            VaultState.WARNING -> if (now >= deadline) { state = VaultState.LOCK_REQUESTED; Action.LOCK } else Action.UPDATE_WARNING
            else -> Action.NONE
        }
    }

    /** Android's answer to the lock request. A failed lock is never reported as Sealed. */
    fun lockResult(ok: Boolean, error: String?, now: Long) {
        if (state != VaultState.LOCK_REQUESTED) return
        lastLockError = if (ok) null else (error ?: "Android refused the lock")
        if (ok) { state = VaultState.VAULT_REQUIRED; clear() } else { state = VaultState.READY; generation++; settle(now, fresh = true) }
    }

    /** The gate is required (launcher restart, Android lock, damaged record…): no countdown until verified. */
    fun gateRequired() { if (state != VaultState.DISABLED) { state = VaultState.VAULT_REQUIRED; clear() } }

    /** The owner entered the correct Vault code: back to watching, fresh. (Android unlock alone never does this.) */
    fun verified(now: Long) {
        if (state != VaultState.VAULT_REQUIRED && state != VaultState.LOCK_REQUESTED) return
        state = VaultState.READY
        settle(now, fresh = true)
    }

    /** Seconds left in the warning (rounded up), for the countdown text. */
    fun warningLeftSec(now: Long): Int = if (deadline <= now) 0 else ((deadline - now + 999) / 1000).toInt()

    /** The next moment the controller must call [tick] (0 = nothing scheduled). */
    fun nextDue(now: Long): Long = when (state) {
        VaultState.WATCHING -> if (now < warningAt) warningAt else deadline
        VaultState.WARNING -> minOf(deadline, now + 1000 - ((now - warningAt) % 1000))
        else -> 0L
    }

    enum class Action { NONE, SHOW_WARNING, UPDATE_WARNING, LOCK }

    private fun restart(now: Long) {
        generation++
        warningAt = now + activateMs
        deadline = warningAt + warningMs
        if (state == VaultState.WARNING) state = VaultState.WATCHING
    }

    private fun clear() { generation++; warningAt = 0L; deadline = 0L }

    private fun settle(now: Long, fresh: Boolean = false) {
        if (state == VaultState.VAULT_REQUIRED || state == VaultState.LOCK_REQUESTED) {
            if (!enabled) { state = VaultState.DISABLED; clear() }
            return
        }
        val want = when {
            !enabled -> VaultState.DISABLED
            !readiness.ready -> VaultState.SETUP_REQUIRED
            homeVisible -> VaultState.WATCHING
            else -> VaultState.READY
        }
        val was = state
        // A readiness recheck during a warning keeps the warning (and its deadline) as it is.
        state = if (want == VaultState.WATCHING && was == VaultState.WARNING && !fresh) VaultState.WARNING else want
        if (want == VaultState.WATCHING) { if (fresh || (was != VaultState.WATCHING && was != VaultState.WARNING)) restart(now) }
        else if (was == VaultState.WATCHING || was == VaultState.WARNING) clear()
    }
}
