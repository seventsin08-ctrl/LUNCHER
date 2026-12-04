package com.luncher.home

import android.app.Activity
import android.os.Handler
import android.os.SystemClock
import android.widget.Toast

/**
 * ODIN'S VAULT on the Home Screen: the single owner of the inactivity + warning countdown.
 * Every event goes through [VaultMachine]; one cancellable timer carries the generation it was
 * scheduled for, so a stale callback can never warn, lock or unseal.
 *
 * At expiry it hides the launcher's own private surfaces first, then asks Android to lock
 * (it never waits for an animation). Android then owns the keyguard, credentials, biometrics,
 * recovery and emergency calls. "Sealed" is reported only after Android accepted the request,
 * and the launcher returns to watching only after Android reports the device unlocked.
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
    /** Android confirmed the unlock: restore the Home Screen. */
    private val restore: () -> Unit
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
        if (before == VaultState.WARNING && machine.state != VaultState.WARNING) hideWarning()
        schedule()
    }

    fun homeShown() {
        homeFront = true
        val t = now()
        // Still under the keyguard (e.g. resumed behind it): stay sealed / suppressed.
        if (VaultSystem.keyguardLocked(act)) { sync(); return }
        if (machine.state == VaultState.SEALED || machine.state == VaultState.LOCK_REQUESTED) unlockedNow()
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

    /** Android says the device is unlocked (USER_PRESENT / resumed with no keyguard). */
    fun unlockedNow() {
        if (VaultSystem.keyguardLocked(act)) return
        val was = machine.state
        val t = now()
        machine.unlocked(t)
        if (was == VaultState.SEALED || was == VaultState.LOCK_REQUESTED) restore()
        // Resumed behind the keyguard, then unlocked: the Home Screen is now in front — watch afresh.
        if (homeFront) { machine.homeShown(t); machine.configure(settings.vaultEnabled, VaultSystem.readiness(act), t) }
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
        runCatching { beforeLock() }
        val err = VaultSystem.lockNow(act)
        machine.lockResult(err == null, err, now())
        if (err != null) {
            // Honest failure: no "Sealed", the countdown starts again, and the owner is told why.
            Toast.makeText(act, "ODIN'S VAULT couldn't lock the phone: $err", Toast.LENGTH_LONG).show()
            restore()
            schedule()
            return
        }
        // Android accepted the request; confirm the keyguard actually came up.
        val g = machine.generation
        handler.postDelayed({
            if (machine.state == VaultState.SEALED && machine.generation == g && !VaultSystem.keyguardLocked(act) &&
                act.hasWindowFocus()) {
                Toast.makeText(act, "ODIN'S VAULT: Android accepted the lock but the phone didn't lock", Toast.LENGTH_LONG).show()
                machine.unlocked(now()); restore(); schedule()
            }
        }, 2500)
    }

    fun release() { handler.removeCallbacks(tick) }
}
