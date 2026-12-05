package com.luncher.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VaultGateRulesTest {
    private val R = VaultGateRules

    @Test fun androidUnlockAloneNeverPassesTheGate() {
        // Enabled + credential + no verified session (fresh process, or after any Android lock): gate.
        assertTrue(R.required(true, VaultRecordState.OK, sessionVerified = false, pendingId = "c1"))
        assertTrue(R.required(true, VaultRecordState.OK, sessionVerified = false, pendingId = null))   // process death / reboot
        assertFalse(R.required(true, VaultRecordState.OK, sessionVerified = true, pendingId = null))
    }

    @Test fun failsClosedOnDamagedOrMissingCredentialWithChallenge() {
        assertTrue(R.required(true, VaultRecordState.DAMAGED, false, null))
        assertTrue(R.required(true, VaultRecordState.DAMAGED, true, null))
        assertTrue(R.required(true, VaultRecordState.NONE, false, "c1"))
    }

    @Test fun setupRequiredDoesNotClaimProtection() {
        // Enabled but never enrolled (e.g. upgraded from 253): no gate, settings shows Setup required.
        assertFalse(R.required(true, VaultRecordState.NONE, false, null))
        assertFalse(R.required(false, VaultRecordState.OK, false, "c1"))
    }

    @Test fun successConsumesOnlyTheChallengeItAnswered() {
        assertTrue(R.canConsume("c1", "c1"))
        assertTrue(R.canConsume(null, null))
        assertFalse(R.canConsume("c2", "c1"))      // locked again meanwhile
        assertFalse(R.canConsume("c1", null))
    }

    @Test fun screenOnArmsOnlyForARealAndroidLock() {
        assertEquals(VaultGateRules.ScreenOn.ARM, R.onScreenOn(provisional = true, keyguardLocked = true))
        assertEquals(VaultGateRules.ScreenOn.DROP, R.onScreenOn(provisional = true, keyguardLocked = false))   // lock-after grace
        assertEquals(VaultGateRules.ScreenOn.ARM, R.onScreenOn(provisional = false, keyguardLocked = true))
        assertEquals(VaultGateRules.ScreenOn.NOTHING, R.onScreenOn(provisional = false, keyguardLocked = false))
    }

    @Test fun machineStaysSealedUntilVaultVerification() {
        val m = VaultMachine(60, 10)
        m.configure(true, VaultReadiness(true, true, true), 0L); m.homeShown(0L)
        assertEquals(VaultState.WATCHING, m.state)
        m.gateRequired()
        assertEquals(VaultState.VAULT_REQUIRED, m.state)
        assertEquals(0L, m.nextDue(1_000L))                       // no countdown behind the gate
        m.homeShown(5_000L)                                        // Android unlocked + Home resumed: still sealed
        assertEquals(VaultState.VAULT_REQUIRED, m.state)
        m.configure(true, VaultReadiness(true, true, true), 6_000L)
        assertEquals(VaultState.VAULT_REQUIRED, m.state)
        m.verified(7_000L); m.homeShown(7_000L)
        assertEquals(VaultState.WATCHING, m.state)
        assertEquals(67_000L, m.warningAt)
    }

    @Test fun noVaultCodeMeansSetupRequired() {
        val m = VaultMachine(60, 10)
        m.configure(true, VaultReadiness(deviceSecure = true, lockAuthorized = true, vaultCode = false), 0L); m.homeShown(0L)
        assertEquals(VaultState.SETUP_REQUIRED, m.state)
    }

    @Test fun lockAgainOnlyWhenSomeoneLeftTheSealedVault() {
        val ok = VaultRecordState.OK
        assertTrue(R.shouldEnforce(true, true, false, gateInFront = false, rec = ok, interactive = true, keyguardLocked = false, inCall = false))
        assertFalse(R.shouldEnforce(true, true, false, gateInFront = true, rec = ok, interactive = true, keyguardLocked = false, inCall = false))
        assertFalse(R.shouldEnforce(true, true, true, false, ok, true, false, false))
        assertFalse(R.shouldEnforce(true, true, false, false, ok, true, false, inCall = true))
        assertFalse(R.shouldEnforce(true, true, false, false, ok, true, keyguardLocked = true, inCall = false))
        assertFalse(R.shouldEnforce(true, true, false, false, ok, interactive = false, keyguardLocked = false, inCall = false))
        assertFalse(R.shouldEnforce(true, true, false, false, VaultRecordState.DAMAGED, true, false, false))
        assertFalse(R.shouldEnforce(true, false, false, false, ok, true, false, false))
        assertFalse(R.shouldEnforce(false, true, false, false, ok, true, false, false))
    }
}
