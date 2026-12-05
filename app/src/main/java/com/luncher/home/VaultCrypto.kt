package com.luncher.home

import org.bouncycastle.crypto.generators.Argon2BytesGenerator
import org.bouncycastle.crypto.params.Argon2Parameters
import java.security.MessageDigest
import java.security.SecureRandom
import java.text.Normalizer
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * ODIN'S VAULT independent credential — pure logic (no Android), unit-tested.
 *
 * The Vault secret is the launcher's OWN passcode / passphrase / pattern, separate from Android's
 * screen lock (which the app can never read or compare). Only a salted Argon2id-derived verifier is
 * stored; the plaintext, raw pattern and derived keys are never persisted or logged.
 *
 *   master   = Argon2id(secret, salt, m, t, p)            (Bouncy Castle's reviewed implementation)
 *   verifier = HMAC-SHA256(master, "odin-vault/verify/v1")  → stored, compared in constant time
 *   kek      = HMAC-SHA256(master, "odin-vault/kek/v1")     → wraps the Vault data key (AES-GCM)
 *
 * A high-entropy recovery code gets its own salt/verifier/wrapped data key in the same way.
 */
enum class VaultSecretKind(val id: String, val label: String) {
    PIN("pin", "Passcode"), PASSPHRASE("pass", "Passphrase"), PATTERN("pat", "Pattern");
    companion object { fun of(id: String?) = values().firstOrNull { it.id == id } }
}

object VaultPolicy {
    const val MIN_PIN = 6
    const val MAX_PIN = 16
    const val MIN_PASSPHRASE = 8
    const val MIN_PATTERN = 6

    /** null = acceptable; otherwise what's wrong (shown to the owner). */
    fun checkPin(digits: CharSequence): String? = when {
        digits.any { it !in '0'..'9' } -> "Digits only"
        digits.length < MIN_PIN -> "Use at least $MIN_PIN digits"
        digits.length > MAX_PIN -> "Use at most $MAX_PIN digits"
        digits.toSet().size == 1 -> "Don't repeat one digit"
        isRun(digits) -> "Avoid simple sequences like 123456"
        else -> null
    }

    fun checkPassphrase(text: CharSequence): String? = when {
        text.codePoints().count() < MIN_PASSPHRASE -> "Use at least $MIN_PASSPHRASE characters"
        text.isBlank() -> "Can't be only spaces"
        else -> null
    }

    /** Nodes are 1..9 (row-major 3×3). Unique, connected in drawing order. */
    fun checkPattern(nodes: List<Int>): String? = when {
        nodes.any { it !in 1..9 } -> "Invalid pattern"
        nodes.toSet().size != nodes.size -> "Each dot only once"
        nodes.size < MIN_PATTERN -> "Connect at least $MIN_PATTERN dots"
        else -> null
    }

    private fun isRun(d: CharSequence): Boolean {
        if (d.length < 3) return false
        val step = d[1] - d[0]
        if (step != 1 && step != -1) return false
        for (i in 2 until d.length) if (d[i] - d[i - 1] != step) return false
        return true
    }

    /**
     * Canonical bytes for each kind. The kind prefix means a PIN "123456" and the pattern 1-2-3-4-5-6
     * are different secrets. Passphrases are NFC-normalised so the same text always matches.
     */
    fun canonicalPin(digits: CharSequence) = ("pin:" + digits).toByteArray(Charsets.UTF_8)
    fun canonicalPassphrase(text: CharSequence) =
        ("pass:" + Normalizer.normalize(text, Normalizer.Form.NFC)).toByteArray(Charsets.UTF_8)
    fun canonicalPattern(nodes: List<Int>) = ("pat:" + nodes.joinToString("-")).toByteArray(Charsets.UTF_8)
}

/** Argon2id cost (stored with every verifier so it can be raised later without breaking old records). */
data class KdfParams(val memoryKiB: Int, val iterations: Int, val parallelism: Int) {
    companion object {
        /** OWASP Password Storage Cheat Sheet minimum for Argon2id: m = 19 MiB, t = 2, p = 1. */
        val DEFAULT = KdfParams(19 * 1024, 2, 1)
    }
}

object VaultKdf {
    private val rnd = SecureRandom()
    fun random(n: Int) = ByteArray(n).also { rnd.nextBytes(it) }

    fun master(secret: ByteArray, salt: ByteArray, k: KdfParams): ByteArray {
        val p = Argon2Parameters.Builder(Argon2Parameters.ARGON2_id)
            .withVersion(Argon2Parameters.ARGON2_VERSION_13)
            .withSalt(salt).withMemoryAsKB(k.memoryKiB).withIterations(k.iterations).withParallelism(k.parallelism)
            .build()
        val g = Argon2BytesGenerator(); g.init(p)
        val out = ByteArray(32); g.generateBytes(secret, out)
        return out
    }

    fun sub(master: ByteArray, label: String): ByteArray =
        Mac.getInstance("HmacSHA256").run { init(SecretKeySpec(master, "HmacSHA256")); doFinal(label.toByteArray()) }

    fun verifier(master: ByteArray) = sub(master, "odin-vault/verify/v1")
    fun kek(master: ByteArray) = sub(master, "odin-vault/kek/v1")

    /** Constant-time comparison (MessageDigest.isEqual is time-constant since Java 6u17). */
    fun same(a: ByteArray, b: ByteArray) = MessageDigest.isEqual(a, b)

    fun sha256(b: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(b)

    /** AES-256-GCM: returns iv(12) || ciphertext+tag. */
    fun seal(key: ByteArray, plain: ByteArray, aad: ByteArray): ByteArray {
        val iv = random(12)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv)); c.updateAAD(aad)
        return iv + c.doFinal(plain)
    }

    /** Throws if the key is wrong or the data was altered. */
    fun open(key: ByteArray, sealed: ByteArray, aad: ByteArray): ByteArray {
        require(sealed.size > 12 + 16) { "too short" }
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, sealed, 0, 12)); c.updateAAD(aad)
        return c.doFinal(sealed, 12, sealed.size - 12)
    }
}

/** Offline recovery code: 20 Crockford base-32 characters (100 bits), shown once at setup. */
object VaultRecovery {
    private const val ALPHA = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"
    fun generate(): String {
        val r = SecureRandom()
        val raw = CharArray(20) { ALPHA[r.nextInt(32)] }
        return String(raw).chunked(4).joinToString("-")
    }
    /** Tolerant of case, spaces, dashes and the usual look-alikes (O→0, I/L→1). */
    fun canonical(input: CharSequence): ByteArray? {
        val sb = StringBuilder()
        for (ch in input) {
            val c = when (val u = ch.uppercaseChar()) { 'O' -> '0'; 'I', 'L' -> '1'; else -> u }
            if (c == '-' || c.isWhitespace()) continue
            if (c !in ALPHA) return null
            sb.append(c)
        }
        if (sb.length != 20) return null
        return ("rec:" + sb).toByteArray(Charsets.UTF_8)
    }
}

/**
 * The stored Vault credential record (versioned). Everything here is either public parameters or
 * one-way / encrypted material. A record that doesn't parse is treated as unusable (never as "no lock").
 */
data class VaultRecord(
    val version: Int,
    val kind: VaultSecretKind,
    val params: KdfParams,
    val salt: ByteArray,
    val verifier: ByteArray,
    val wrappedDek: ByteArray,
    val recSalt: ByteArray,
    val recVerifier: ByteArray,
    val recWrappedDek: ByteArray,
    val dekHash: ByteArray,
    /** Increments on every credential change (the pending challenge remembers which it was armed for). */
    val credVersion: Int
) {
    fun toMap(): Map<String, String> = mapOf(
        "r_ver" to version.toString(), "r_kind" to kind.id,
        "r_m" to params.memoryKiB.toString(), "r_t" to params.iterations.toString(), "r_p" to params.parallelism.toString(),
        "r_salt" to b64(salt), "r_verifier" to b64(verifier), "r_dek" to b64(wrappedDek),
        "r_rsalt" to b64(recSalt), "r_rverifier" to b64(recVerifier), "r_rdek" to b64(recWrappedDek),
        "r_dekhash" to b64(dekHash), "r_cred" to credVersion.toString()
    )

    companion object {
        const val FORMAT = 1
        val KEYS = listOf("r_ver", "r_kind", "r_m", "r_t", "r_p", "r_salt", "r_verifier", "r_dek",
            "r_rsalt", "r_rverifier", "r_rdek", "r_dekhash", "r_cred")
        private fun b64(b: ByteArray) = Base64.getEncoder().encodeToString(b)
        private fun unb64(s: String?) = Base64.getDecoder().decode(s ?: throw IllegalArgumentException("missing"))

        /** null = no record at all. Throws [IllegalArgumentException] for a damaged record. */
        fun fromMap(m: Map<String, String?>): VaultRecord? {
            if (KEYS.none { m[it] != null }) return null
            try {
                val ver = m["r_ver"]!!.toInt()
                require(ver == FORMAT) { "unknown format" }
                val r = VaultRecord(ver, VaultSecretKind.of(m["r_kind"]) ?: throw IllegalArgumentException("kind"),
                    KdfParams(m["r_m"]!!.toInt(), m["r_t"]!!.toInt(), m["r_p"]!!.toInt()),
                    unb64(m["r_salt"]), unb64(m["r_verifier"]), unb64(m["r_dek"]),
                    unb64(m["r_rsalt"]), unb64(m["r_rverifier"]), unb64(m["r_rdek"]), unb64(m["r_dekhash"]),
                    m["r_cred"]!!.toInt())
                require(r.salt.size >= 16 && r.verifier.size == 32 && r.recSalt.size >= 16 && r.recVerifier.size == 32 && r.dekHash.size == 32)
                require(r.params.memoryKiB >= 8 * 1024 && r.params.iterations >= 1 && r.params.parallelism >= 1)
                return r
            } catch (e: IllegalArgumentException) { throw e }
            catch (e: Exception) { throw IllegalArgumentException("damaged", e) }
        }

        private val AAD_SECRET = "odin-vault/dek/secret".toByteArray()
        private val AAD_RECOVERY = "odin-vault/dek/recovery".toByteArray()

        /**
         * New record for [secret] (canonical bytes). [dek] = keep the existing data key (credential change),
         * or null for a fresh one. [recovery] = keep the existing recovery material from [keepRecoveryFrom],
         * or a new recovery code's canonical bytes.
         */
        fun create(kind: VaultSecretKind, secret: ByteArray, recoveryCanonical: ByteArray?, keepRecoveryFrom: VaultRecord?,
                   dek: ByteArray?, credVersion: Int, params: KdfParams = KdfParams.DEFAULT): Pair<VaultRecord, ByteArray> {
            val key = dek ?: VaultKdf.random(32)
            val salt = VaultKdf.random(16)
            val master = VaultKdf.master(secret, salt, params)
            val verifier = VaultKdf.verifier(master)
            val wrapped = VaultKdf.seal(VaultKdf.kek(master), key, AAD_SECRET)
            master.fill(0)
            val recSalt: ByteArray; val recVer: ByteArray; val recWrapped: ByteArray
            if (recoveryCanonical != null) {
                recSalt = VaultKdf.random(16)
                val rm = VaultKdf.master(recoveryCanonical, recSalt, params)
                recVer = VaultKdf.verifier(rm); recWrapped = VaultKdf.seal(VaultKdf.kek(rm), key, AAD_RECOVERY); rm.fill(0)
            } else {
                val old = keepRecoveryFrom ?: throw IllegalArgumentException("recovery required")
                recSalt = old.recSalt; recVer = old.recVerifier; recWrapped = old.recWrappedDek
            }
            return VaultRecord(FORMAT, kind, params, salt, verifier, wrapped, recSalt, recVer, recWrapped,
                VaultKdf.sha256(key), credVersion) to key
        }
    }

    /** Checks [secret]; returns the unwrapped data key on success, null on a wrong secret. */
    fun verify(secret: ByteArray): ByteArray? = check(secret, salt, verifier, wrappedDek, AAD_SECRET)
    fun verifyRecovery(canonical: ByteArray): ByteArray? = check(canonical, recSalt, recVerifier, recWrappedDek, AAD_RECOVERY)

    private fun check(input: ByteArray, s: ByteArray, v: ByteArray, w: ByteArray, aad: ByteArray): ByteArray? {
        val master = VaultKdf.master(input, s, params)
        try {
            if (!VaultKdf.same(VaultKdf.verifier(master), v)) return null
            val key = runCatching { VaultKdf.open(VaultKdf.kek(master), w, aad) }.getOrNull() ?: return null
            return if (VaultKdf.same(VaultKdf.sha256(key), dekHash)) key else null
        } finally { master.fill(0) }
    }

    fun withRecovery(recoveryCanonical: ByteArray, dek: ByteArray): VaultRecord {
        val rs = VaultKdf.random(16)
        val rm = VaultKdf.master(recoveryCanonical, rs, params)
        val r = copy(recSalt = rs, recVerifier = VaultKdf.verifier(rm), recWrappedDek = VaultKdf.seal(VaultKdf.kek(rm), dek, AAD_RECOVERY))
        rm.fill(0)
        return r
    }

    override fun equals(other: Any?) = other is VaultRecord && toMap() == other.toMap()
    override fun hashCode() = toMap().hashCode()
}

/**
 * Failed-attempt throttling. 5 wrong tries → 30 s, then 60 s, 120 s … capped at 15 min.
 * Never a permanent lockout, never a wipe. Time is elapsedRealtime within one boot; if the boot
 * changed (or the clock looks wrong) an active cooldown restarts in full — never shortened.
 */
data class ThrottleState(val failures: Int = 0, val until: Long = 0L, val boot: Int = -1)

object VaultThrottle {
    const val FREE_TRIES = 5
    const val CAP_MS = 15 * 60_000L

    fun cooldownMs(failures: Int): Long =
        if (failures < FREE_TRIES) 0L else minOf(30_000L shl minOf(failures - FREE_TRIES, 10), CAP_MS)

    fun onFailure(s: ThrottleState, now: Long, boot: Int): ThrottleState {
        val f = s.failures + 1
        val cd = cooldownMs(f)
        return ThrottleState(f, if (cd > 0) now + cd else 0L, boot)
    }

    fun normalize(s: ThrottleState, now: Long, boot: Int): ThrottleState {
        if (s.until == 0L) return if (s.boot == boot) s else s.copy(boot = boot)
        val full = cooldownMs(s.failures).coerceAtLeast(30_000L)
        // Different boot, or a remaining time longer than possible: restart the full cooldown from now.
        if (s.boot != boot || s.until - now > full) return s.copy(until = now + full, boot = boot)
        if (now >= s.until) return s.copy(until = 0L)
        return s
    }

    fun remainingMs(s: ThrottleState, now: Long) = if (s.until > now) s.until - now else 0L
}

/** What the stored credential looks like right now. */
enum class VaultRecordState { NONE, OK, DAMAGED }

/**
 * When the launcher must show the Vault gate. Fail closed: a damaged record, or a pending challenge
 * without a usable record, also requires the gate (only the recovery code or an OS-level reset gets past).
 */
object VaultGateRules {
    fun required(enabled: Boolean, rec: VaultRecordState, sessionVerified: Boolean, pendingId: String?): Boolean =
        enabled && when (rec) {
            VaultRecordState.OK -> !sessionVerified
            VaultRecordState.DAMAGED -> true
            VaultRecordState.NONE -> pendingId != null
        }

    /**
     * "Lock again if left sealed": act only when sealed, the phone is awake and unlocked, the Vault screen
     * isn't in front, no call is active, and the credential is usable (never loop on a damaged record).
     */
    fun shouldEnforce(enabled: Boolean, enforceOn: Boolean, sessionVerified: Boolean, gateInFront: Boolean,
                      rec: VaultRecordState, interactive: Boolean, keyguardLocked: Boolean, inCall: Boolean) =
        enabled && enforceOn && !sessionVerified && !gateInFront && rec == VaultRecordState.OK &&
            interactive && !keyguardLocked && !inCall

    /** A success only consumes the challenge it was shown for; a newer lock (new id) stays pending. */
    fun canConsume(storedId: String?, shownForId: String?) = storedId == shownForId

    /**
     * Screen turned on. A provisional challenge (armed at screen-off) becomes real if Android locked
     * meanwhile; if the keyguard never came up (grace period) it's dropped.
     */
    enum class ScreenOn { ARM, DROP, NOTHING }
    fun onScreenOn(provisional: Boolean, keyguardLocked: Boolean) = when {
        !provisional -> if (keyguardLocked) ScreenOn.ARM else ScreenOn.NOTHING
        keyguardLocked -> ScreenOn.ARM
        else -> ScreenOn.DROP
    }
}
