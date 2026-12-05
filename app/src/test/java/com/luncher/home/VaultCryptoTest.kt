package com.luncher.home

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VaultCryptoTest {
    private val pin = VaultPolicy.canonicalPin("482915")
    private val rec = VaultRecovery.canonical(VaultRecovery.generate())!!

    @Test fun argon2idMatchesRfc9106ReferenceVector() {
        // RFC 9106 §5.3 (Argon2id, v=0x13, t=3, m=32 KiB, p=4, secret + associated data).
        val p = org.bouncycastle.crypto.params.Argon2Parameters.Builder(org.bouncycastle.crypto.params.Argon2Parameters.ARGON2_id)
            .withVersion(0x13).withIterations(3).withMemoryAsKB(32).withParallelism(4)
            .withSalt(ByteArray(16) { 2 }).withSecret(ByteArray(8) { 3 }).withAdditional(ByteArray(12) { 4 }).build()
        val g = org.bouncycastle.crypto.generators.Argon2BytesGenerator(); g.init(p)
        val out = ByteArray(32); g.generateBytes(ByteArray(32) { 1 }, out)
        val hex = out.joinToString("") { "%02x".format(it) }
        assertEquals("0d640df58d78766c08c037a34a8b53c9d01ef0452d75b65eb52520e96b01e659", hex)
    }

    @Test fun kdfIsDeterministicAndSaltSensitive() {
        val s1 = ByteArray(16) { 1 }; val s2 = ByteArray(16) { 2 }
        val p = KdfParams(8 * 1024, 1, 1)
        val a = VaultKdf.master(pin, s1, p); val b = VaultKdf.master(pin, s1, p); val c = VaultKdf.master(pin, s2, p)
        assertEquals(32, a.size); assertArrayEquals(a, b); assertFalse(a.contentEquals(c))
    }

    @Test fun correctSecretVerifiesAndUnwrapsTheDataKey() {
        val (r, dek) = VaultRecord.create(VaultSecretKind.PIN, pin, rec, null, null, 1)
        assertArrayEquals(dek, r.verify(VaultPolicy.canonicalPin("482915")))
        assertNull(r.verify(VaultPolicy.canonicalPin("482916")))
        assertArrayEquals(dek, r.verifyRecovery(rec))
        assertNull(r.verifyRecovery(VaultRecovery.canonical("0000-0000-0000-0000-0000")!!))
    }

    @Test fun kindsAreDistinctSecrets() {
        val (r, _) = VaultRecord.create(VaultSecretKind.PIN, VaultPolicy.canonicalPin("147258"), rec, null, null, 1)
        assertNull(r.verify(VaultPolicy.canonicalPattern(listOf(1, 4, 7, 2, 5, 8))))
        assertNull(r.verify(VaultPolicy.canonicalPassphrase("147258")))
    }

    @Test fun recordRoundTripsAndStoresNoPlaintext() {
        val (r, _) = VaultRecord.create(VaultSecretKind.PATTERN, VaultPolicy.canonicalPattern(listOf(1, 2, 3, 6, 9, 8)), rec, null, null, 3)
        val m = r.toMap()
        val back = VaultRecord.fromMap(m)!!
        assertEquals(r, back)
        assertNotNull(back.verify(VaultPolicy.canonicalPattern(listOf(1, 2, 3, 6, 9, 8))))
        val all = m.values.joinToString("|")
        assertFalse(all.contains("1-2-3-6-9-8")); assertFalse(all.contains("pat:"))
    }

    @Test fun damagedRecordIsRejectedNotTreatedAsNoLock() {
        val (r, _) = VaultRecord.create(VaultSecretKind.PIN, pin, rec, null, null, 1)
        assertNull(VaultRecord.fromMap(emptyMap()))
        val broken = r.toMap().toMutableMap<String, String?>().apply { put("r_verifier", "!!notbase64") }
        assertTrue(runCatching { VaultRecord.fromMap(broken) }.isFailure)
        val missing = r.toMap().toMutableMap<String, String?>().apply { remove("r_salt") }
        assertTrue(runCatching { VaultRecord.fromMap(missing) }.isFailure)
    }

    @Test fun credentialChangeKeepsDataKeyAndRecovery() {
        val (r1, dek) = VaultRecord.create(VaultSecretKind.PIN, pin, rec, null, null, 1)
        val newSecret = VaultPolicy.canonicalPassphrase("correct horse battery")
        val (r2, dek2) = VaultRecord.create(VaultSecretKind.PASSPHRASE, newSecret, null, r1, dek, 2)
        assertArrayEquals(dek, dek2)
        assertNull(r2.verify(pin))
        assertArrayEquals(dek, r2.verify(VaultPolicy.canonicalPassphrase("correct horse battery")))
        assertArrayEquals(dek, r2.verifyRecovery(rec))
        assertEquals(2, r2.credVersion)
    }

    @Test fun recoveryCanonicalIsTolerantButStrict() {
        val code = "AB12-CD34-EF56-GH78-JK9M"
        assertArrayEquals(VaultRecovery.canonical(code), VaultRecovery.canonical("ab12cd34ef56gh78jk9m"))
        assertArrayEquals(VaultRecovery.canonical("0000-1111-0000-1111-0000"), VaultRecovery.canonical("OOOO IIII oooo LLLL 0000"))
        assertNull(VaultRecovery.canonical("AB12-CD34"))
        assertNull(VaultRecovery.canonical("AB12-CD34-EF56-GH78-JK9U"))  // U isn't in the alphabet
        assertEquals(24, VaultRecovery.generate().length)
    }

    @Test fun secretPolicy() {
        assertNotNull(VaultPolicy.checkPin("12345"))
        assertNotNull(VaultPolicy.checkPin("123456"))       // sequence
        assertNotNull(VaultPolicy.checkPin("111111"))
        assertNull(VaultPolicy.checkPin("482915"))
        assertNotNull(VaultPolicy.checkPassphrase("short"))
        assertNull(VaultPolicy.checkPassphrase("tall ships"))
        assertNotNull(VaultPolicy.checkPattern(listOf(1, 2, 3, 6, 9)))
        assertNotNull(VaultPolicy.checkPattern(listOf(1, 2, 3, 6, 9, 9)))
        assertNull(VaultPolicy.checkPattern(listOf(1, 2, 3, 6, 9, 8)))
    }

    @Test fun throttleEscalatesAndCaps() {
        assertEquals(0L, VaultThrottle.cooldownMs(4))
        assertEquals(30_000L, VaultThrottle.cooldownMs(5))
        assertEquals(60_000L, VaultThrottle.cooldownMs(6))
        assertEquals(120_000L, VaultThrottle.cooldownMs(7))
        assertEquals(15 * 60_000L, VaultThrottle.cooldownMs(10))
        assertEquals(15 * 60_000L, VaultThrottle.cooldownMs(400))
        var s = ThrottleState(boot = 7)
        repeat(4) { s = VaultThrottle.onFailure(s, 1_000L, 7) }
        assertEquals(0L, VaultThrottle.remainingMs(s, 1_000L))
        s = VaultThrottle.onFailure(s, 1_000L, 7)
        assertEquals(30_000L, VaultThrottle.remainingMs(s, 1_000L))
    }

    @Test fun rebootOrClockJumpNeverShortensCooldown() {
        var s = ThrottleState(boot = 1)
        repeat(6) { s = VaultThrottle.onFailure(s, 500_000L, 1) }      // 60 s cooldown until 560 000
        // Reboot: elapsedRealtime restarts near zero → full cooldown again from now.
        val rebooted = VaultThrottle.normalize(s, 2_000L, 2)
        assertEquals(60_000L, VaultThrottle.remainingMs(rebooted, 2_000L))
        // Same boot, expired → cleared (doesn't come back after a later reboot).
        val done = VaultThrottle.normalize(s, 600_000L, 1)
        assertEquals(0L, done.until); assertEquals(6, done.failures)
        assertEquals(0L, VaultThrottle.normalize(done, 10L, 3).until)
    }
}
