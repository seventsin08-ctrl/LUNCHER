package com.luncher.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VaultCoreTest {
    private val ready = VaultReadiness(deviceSecure = true, lockAuthorized = true)

    private fun watching(act: Int, warn: Int, t0: Long = 1_000L) = VaultMachine(act, warn).apply {
        configure(true, ready, t0); homeShown(t0)
    }

    /** Runs timer callbacks exactly as the controller schedules them, up to [until]. */
    private fun VaultMachine.runUntil(until: Long): List<VaultMachine.Action> {
        val out = ArrayList<VaultMachine.Action>()
        var now = 0L
        while (true) {
            val due = nextDue(now.coerceAtLeast(warningAt - activateMs))
            if (due == 0L || due > until) break
            now = due
            out += tick(now, generation)
            if (state == VaultState.LOCK_REQUESTED) break
        }
        return out
    }

    @Test fun twoMinutesPlusFifteenSecondsLocksAt2m15() {
        val m = watching(120, 15, t0 = 0L)
        assertEquals(VaultState.WATCHING, m.state)
        assertEquals(120_000L, m.warningAt)
        assertEquals(135_000L, m.deadline)
        assertEquals(VaultMachine.Action.NONE, m.tick(119_999L, m.generation))
        assertEquals(VaultMachine.Action.SHOW_WARNING, m.tick(120_000L, m.generation))
        assertEquals(VaultState.WARNING, m.state)
        assertEquals(15, m.warningLeftSec(120_000L))
        assertEquals(VaultMachine.Action.UPDATE_WARNING, m.tick(134_000L, m.generation))
        assertEquals(VaultMachine.Action.LOCK, m.tick(135_000L, m.generation))
        assertEquals(VaultState.LOCK_REQUESTED, m.state)
    }

    @Test fun threeMinutesPlusFiveSeconds() {
        val m = watching(180, 5, t0 = 0L)
        assertEquals(185_000L, m.deadline)
        val acts = m.runUntil(185_000L)
        assertEquals(VaultMachine.Action.SHOW_WARNING, acts.first())
        assertEquals(VaultMachine.Action.LOCK, acts.last())
    }

    @Test fun durationsAreClamped() {
        val m = VaultMachine(5, 500)
        assertEquals(30_000L, m.activateMs)
        assertEquals(60_000L, m.warningMs)
        val big = VaultMachine(999_999, 1)
        assertEquals(7_200_000L, big.activateMs)
        assertEquals(5_000L, big.warningMs)
        assertEquals("2 min 15 sec", VaultTiming.format(135))
        assertEquals("10 min 15 sec", VaultTiming.format(615))
        assertEquals("30 sec", VaultTiming.format(30))
    }

    @Test fun interactionResetsWhileWatchingButNotDuringWarning() {
        val m = watching(60, 10, t0 = 0L)
        assertTrue(m.interaction(50_000L))
        assertEquals(110_000L, m.warningAt)
        m.tick(110_000L, m.generation)
        assertEquals(VaultState.WARNING, m.state)
        // A stray touch doesn't silently cancel a visible warning: only "Keep unlocked" does.
        assertFalse(m.interaction(112_000L))
        assertEquals(VaultState.WARNING, m.state)
    }

    @Test fun keepUnlockedResetsAndStaleCancelIsIgnored() {
        val m = watching(60, 10, t0 = 0L)
        m.tick(60_000L, m.generation)
        val g = m.generation
        assertTrue(m.keepUnlocked(65_000L, g))
        assertEquals(VaultState.WATCHING, m.state)
        assertEquals(125_000L, m.warningAt)
        // The same (old) warning's button again: no effect.
        assertFalse(m.keepUnlocked(66_000L, g))
    }

    @Test fun expiryWinsOverASimultaneousCancel() {
        val m = watching(60, 10, t0 = 0L)
        m.tick(60_000L, m.generation)
        val g = m.generation
        assertFalse(m.keepUnlocked(70_000L, g))   // at the deadline: too late
        assertEquals(VaultMachine.Action.LOCK, m.tick(70_000L, g))
    }

    @Test fun leavingHomeCancelsAndReturnStartsFresh() {
        val m = watching(120, 15, t0 = 0L)
        m.tick(120_000L, m.generation)
        val g = m.generation
        m.homeHidden()
        assertEquals(VaultState.READY, m.state)
        assertEquals(VaultMachine.Action.NONE, m.tick(135_000L, g))   // stale timer
        m.homeShown(500_000L)
        assertEquals(VaultState.WATCHING, m.state)
        assertEquals(620_000L, m.warningAt)
    }

    @Test fun readinessRecheckKeepsTheDeadline() {
        val m = watching(120, 15, t0 = 0L)
        val d = m.deadline
        m.configure(true, ready, 40_000L)   // e.g. rotation / resume recheck
        assertEquals(d, m.deadline)
        m.tick(120_000L, m.generation)
        m.configure(true, ready, 121_000L)
        assertEquals(VaultState.WARNING, m.state)
        assertEquals(d, m.deadline)
    }

    @Test fun failedLockIsNeverSealed() {
        val m = watching(30, 5, t0 = 0L)
        m.tick(30_000L, m.generation); m.tick(35_000L, m.generation)
        assertEquals(VaultState.LOCK_REQUESTED, m.state)
        m.lockResult(false, "admin revoked", 35_000L)
        assertNotEquals(VaultState.VAULT_REQUIRED, m.state)
        assertEquals(VaultState.WATCHING, m.state)
        assertEquals("admin revoked", m.lastLockError)
    }

    @Test fun sealedUntilAndroidConfirmsUnlock() {
        val m = watching(30, 5, t0 = 0L)
        m.tick(30_000L, m.generation); m.tick(35_000L, m.generation)
        m.lockResult(true, null, 35_000L)
        assertEquals(VaultState.VAULT_REQUIRED, m.state)
        m.homeShown(40_000L)                 // e.g. activity resumed under the keyguard
        assertEquals(VaultState.VAULT_REQUIRED, m.state)
        m.verified(60_000L)
        assertEquals(VaultState.WATCHING, m.state)
        assertEquals(90_000L, m.warningAt)
    }

    @Test fun setupRequiredWithoutCredentialOrPermission() {
        val m = VaultMachine(120, 15)
        m.configure(true, VaultReadiness(deviceSecure = false, lockAuthorized = true), 0L)
        m.homeShown(0L)
        assertEquals(VaultState.SETUP_REQUIRED, m.state)
        m.configure(true, VaultReadiness(deviceSecure = true, lockAuthorized = false), 0L)
        assertEquals(VaultState.SETUP_REQUIRED, m.state)
        m.configure(false, ready, 0L)
        assertEquals(VaultState.DISABLED, m.state)
        assertEquals(VaultMachine.Action.NONE, m.tick(999_999L, m.generation))
    }

    @Test fun permissionRevokedMidWarningStopsIt() {
        val m = watching(30, 10, t0 = 0L)
        m.tick(30_000L, m.generation)
        m.configure(true, VaultReadiness(true, false), 31_000L)
        assertEquals(VaultState.SETUP_REQUIRED, m.state)
        assertEquals(VaultMachine.Action.NONE, m.tick(40_000L, m.generation))
    }

    @Test fun resumedBehindKeyguardThenUnlockedWatchesFresh() {
        val m = watching(60, 10)
        m.runUntil(1_000L + 70_000L)
        assertEquals(VaultState.LOCK_REQUESTED, m.state)
        m.lockResult(true, null, 71_000L)
        assertEquals(VaultState.VAULT_REQUIRED, m.state)
        m.homeHidden()                              // screen off
        m.verified(200_000L)                        // Android: unlocked (controller rechecked keyguard)
        assertEquals(VaultState.READY, m.state)
        m.homeShown(200_000L)                       // controller: launcher already in front
        assertEquals(VaultState.WATCHING, m.state)
        assertEquals(200_000L + 60_000L, m.warningAt)
        assertEquals(200_000L + 70_000L, m.deadline)
    }

    @Test fun disablingWhileSealedClearsIt() {
        val m = watching(30, 5)
        m.runUntil(1_000L + 35_000L)
        m.lockResult(true, null, 36_000L)
        m.configure(false, ready, 40_000L)
        assertEquals(VaultState.DISABLED, m.state)
        assertEquals(0L, m.nextDue(41_000L))
    }
}
