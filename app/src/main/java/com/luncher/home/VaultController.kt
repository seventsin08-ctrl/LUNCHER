package com.luncher.home

import android.app.Activity
import android.os.Handler
import android.os.SystemClock
import android.widget.Toast

/**
 * ODIN'S VAULT on the Home Screen: the single owner of the inactivity + warning countdown.
 * Every event goes through [VaultMachine]; one cancellable timer carries the generation it was
 * scheduled for, so a stale callback can never warn or lock.
 *
 * At expiry it records a durable Vault challenge, hides the launcher's own private surfaces, then
 * asks Android to lock (never waiting for an animation). Unlocking Android does NOT release the
 * Vault: Home stays behind the independent Vault gate ([VaultGate]) until the owner's separate
 * Vault code (or recovery code / bound strong biometric) is verified. A failed Android lock is
 * reported honestly and the gate stays armed (fail closed).
 */
class VaultController(
    private val act: Activity,
    private val settings: Settings,
    private val handler: Handler,
    /** Show (first = true) or update the warning: seconds left and the generation its button must carry. */
    private val warning: (first: Boolean, secondsLeft: Int, gen: Int) -> Unit,
    private val hideWarning: () -> Unit,
    /** Hide StandBy, the open island and any private previews before the lock request. */
    private val beforeLock: () -> Unit,
    /** The gate became required: show it now (before any Home content). */
    private val gate: () -> Unit
) {
    val machine = VaultMachine(settings.vaultActivateSec, settings.vaultWarningSec)
    private var scheduledGen = -1
    private var lastTouch = 0L
    /** The launcher is the resumed activity (it may still be behind the keyguard). */
    private var homeFront = false

    private fun now() = SystemClock.elapsedRealtime()

    private val tick = Runnable { onTick() }

    /** Re-read preferences and what Android reports (on resume, after Settings, after a permission change). */
    fun sync() {
        val t = now()
        machine.setDurations(settings.vaultActivateSec, settings.vaultWarningSec, t)
        val before = machine.state
        machine.configure(settings.vaultEnabled, VaultSystem.readiness(act), t)
        if (VaultGate.required(act)) machine.gateRequired()
        if (before == VaultState.WARNING && machine.state != VaultState.WARNING) hideWarning()
        schedule()
    }

    fun homeShown() {
        homeFront = true
        val t = now()
        VaultGate.recheck(act)
        if (VaultGate.required(act)) { machine.gateRequired(); schedule(); gate(); return }
        machine.homeShown(t)
        sync()
    }

    fun homeHidden() {
        homeFront = false
        if (machine.state == VaultState.WARNING) hideWarning()
        machine.homeHidden()
        schedule()
    }

    /** A real touch on the Home Screen (throttled). Doesn't cancel a visible warning. */
    fun touch() {
        if (machine.state != VaultState.WATCHING) return
        val t = now()
        if (t - lastTouch < 400) return
        lastTouch = t
        if (machine.interaction(t)) schedule()
    }

    /** The explicit "Keep unlocked" action from the warning shown for [gen]. */
    fun keepUnlocked(gen: Int) {
        if (machine.keepUnlocked(now(), gen)) {
            hideWarning()
            if (settings.vaultHaptics) act.window?.decorView?.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY)
        }
        schedule()
    }

    /** Android reports it was unlocked. That's layer 1 only: an Android lock that happened arms the gate. */
    fun androidUnlocked() {
        VaultGate.recheck(act)
        if (VaultGate.required(act)) {
            if (machine.state == VaultState.WARNING) hideWarning()
            machine.gateRequired(); schedule(); gate()
        }
    }

    /** The gate was passed with the independent Vault credential: back to watching, fresh. */
    fun verifiedNow() {
        val t = now()
        machine.verified(t)
        if (homeFront) machine.homeShown(t)
        machine.configure(settings.vaultEnabled, VaultSystem.readiness(act), t)
        schedule()
    }

    val state get() = machine.state

    private fun schedule() {
        handler.removeCallbacks(tick)
        val t = now()
        val due = machine.nextDue(t)
        if (due <= 0L) { scheduledGen = -1; return }
        scheduledGen = machine.generation
        handler.postDelayed(tick, (due - t).coerceAtLeast(0L))
    }

    private fun onTick() {
        val t = now()
        when (machine.tick(t, scheduledGen)) {
            VaultMachine.Action.SHOW_WARNING -> {
                warning(true, machine.warningLeftSec(t), machine.generation)
                if (settings.vaultHaptics) act.window?.decorView?.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
            }
            VaultMachine.Action.UPDATE_WARNING -> warning(false, machine.warningLeftSec(t), machine.generation)
            VaultMachine.Action.LOCK -> { lockNowInternal(); return }
            VaultMachine.Action.NONE -> {}
        }
        schedule()
    }

    private fun lockNowInternal() {
        hideWarning()
        // 1) Durable challenge first: whatever happens next, Home needs the Vault code.
        VaultGate.arm(act)
        // 2) Hide private surfaces (no delay), 3) ask Android to lock.
        runCatching { beforeLock() }
        val err = VaultSystem.lockNow(act)
        machine.lockResult(err == null, err, now())
        machine.gateRequired()
        schedule()
        gate()
        if (err != null) {
            // Honest failure: the phone did NOT lock. The Vault gate still holds the launcher.
            Toast.makeText(act, "BLACKGATE lock system couldn't lock the phone: $err. The Vault code is still required.", Toast.LENGTH_LONG).show()
            return
        }
        // Android accepted; check the keyguard really came up (some phones ignore it in special modes).
        handler.postDelayed({
            if (!VaultSystem.keyguardLocked(act) && act.hasWindowFocus())
                Toast.makeText(act, "Android accepted the lock but the phone didn't lock. The Vault code is still required.", Toast.LENGTH_LONG).show()
        }, 2500)
    }

    fun release() { handler.removeCallbacks(tick) }
}
