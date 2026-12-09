package com.luncher.home

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import java.security.KeyStore
import java.util.Base64
import java.util.UUID
import java.util.concurrent.Executors
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * ODIN'S VAULT gate: the launcher's own, independent second check after Android's lock.
 *
 * Source of truth:
 *  - the credential record + a durable pending challenge (id + credential version) live in the
 *    private "odin_vault" preferences (excluded from backups), written with commit();
 *  - the "verified" session lives only in memory: process death, any real Android lock, or a
 *    credential change revokes it. A general authenticated flag is never persisted.
 *
 * App-level protection only: it guards Apple Launcher's Home Screen, widgets, Settings, search,
 * StandBy and island controls — not other apps, notifications or Android's system controls.
 */
object VaultGate {
    private const val PREFS = "odin_vault"
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "odin-vault-kdf").apply { priority = Thread.NORM_PRIORITY } }

    @Volatile private var verified = false
    /** Which realm the live session opened (Realms.PRIMARY unless a secondary realm's code matched). */
    @Volatile var realm: String = Realms.PRIMARY; private set
    /** Owner authority: a verified session of the Primary realm. Realm and Vault management require it. */
    fun ownerSession() = verified && realm == Realms.PRIMARY
    /** KDF work for realm management, on the same single Vault worker (never the main thread). */
    fun background(task: () -> Unit) { worker.execute { runCatching(task) } }
    /** Why the last saveCredential failed (shown to the owner), null = generic. */
    var lastSaveError: String? = null; private set
    /** The Vault data key, held only while verified (for Vault-private data). */
    private var dek: ByteArray? = null
    /** Listeners (home, settings) that must react when the gate becomes required or is passed. */
    val listeners = ArrayList<() -> Unit>()

    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private fun fire() { main.post { listeners.toList().forEach { runCatching { it() } } } }

    // ------------------------------------------------------------------ record

    fun recordState(ctx: Context): VaultRecordState = try {
        if (readRecord(ctx) == null) VaultRecordState.NONE else VaultRecordState.OK
    } catch (e: IllegalArgumentException) { VaultRecordState.DAMAGED }

    /** Throws [IllegalArgumentException] for a damaged record. */
    fun readRecord(ctx: Context): VaultRecord? {
        val p = prefs(ctx)
        return VaultRecord.fromMap(VaultRecord.KEYS.associateWith { p.getString(it, null) })
    }

    fun record(ctx: Context): VaultRecord? = runCatching { readRecord(ctx) }.getOrNull()
    fun enrolled(ctx: Context) = recordState(ctx) == VaultRecordState.OK

    private fun writeRecord(ctx: Context, r: VaultRecord): Boolean {
        val e = prefs(ctx).edit()
        for ((k, v) in r.toMap()) e.putString(k, v)
        return e.commit()
    }

    // ------------------------------------------------------------------ session / challenge

    fun pendingId(ctx: Context): String? = prefs(ctx).getString("pend_id", null)
    fun isVerified() = verified

    fun required(ctx: Context): Boolean {
        if (!Settings(ctx).vaultEnabled) return false
        if (verified) return false                       // fast path: a live, verified session
        return VaultGateRules.required(true, recordState(ctx), false, pendingId(ctx))
    }

    // ------------------------------------------------------------------ screen / lock watcher (process-wide)

    // ------------------------------------------------------------------ enforcement while sealed

    /** Home's Vault code screen is resumed and in front (set by MainActivity). */
    @Volatile var gateInFront = false
    private const val ENFORCE_AFTER_MS = 2_000L
    private var enforceCtx: Context? = null
    private var awaySince = 0L
    private val enforceRun = object : Runnable {
        override fun run() {
            enforceCtx?.let { runCatching { enforceTick(it) } }
            main.postDelayed(this, 500)
        }
    }

    private fun inCall(ctx: Context): Boolean = runCatching {
        val m = ctx.getSystemService(android.media.AudioManager::class.java).mode
        m == android.media.AudioManager.MODE_IN_CALL || m == android.media.AudioManager.MODE_IN_COMMUNICATION ||
            m == android.media.AudioManager.MODE_RINGTONE
    }.getOrDefault(false)

    /**
     * Sealed, phone unlocked and awake, but the Vault code screen isn't in front (another app, the
     * shade, unpinned…) for 2 s: bring Home's Vault screen to the front and ask Android to lock again.
     * Never while the Vault screen is in front (time to type), during a call, or with a damaged record.
     */
    private fun enforceTick(ctx: Context) {
        val s = Settings(ctx)
        val away = VaultGateRules.shouldEnforce(s.vaultEnabled, s.vaultEnforce, verified, gateInFront, recordState(ctx),
            ctx.getSystemService(android.os.PowerManager::class.java)?.isInteractive == true,
            VaultSystem.keyguardLocked(ctx), inCall(ctx)) && required(ctx)
        if (!away) { awaySince = 0L; return }
        val now = SystemClock.elapsedRealtime()
        if (awaySince == 0L) { awaySince = now; return }
        if (now - awaySince < ENFORCE_AFTER_MS) return
        awaySince = 0L
        // 1) The Vault screen comes to the front (so unlocking lands on it), 2) Android locks.
        runCatching {
            ctx.startActivity(Intent(ctx, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        }
        VaultSystem.lockNow(ctx)
    }

    @Volatile private var watching = false
    /** Watches screen off/on and unlock for the whole process (Home and the always-on services call this). */
    fun watchScreen(ctx: Context) {
        if (watching) return
        watching = true
        val app = ctx.applicationContext
        enforceCtx = app
        main.removeCallbacks(enforceRun); main.postDelayed(enforceRun, 500)
        val f = android.content.IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF); addAction(Intent.ACTION_SCREEN_ON); addAction(Intent.ACTION_USER_PRESENT)
        }
        val r = object : android.content.BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                when (i.action) {
                    Intent.ACTION_SCREEN_OFF -> screenOff(app)
                    else -> recheck(app)
                }
            }
        }
        runCatching { androidx.core.content.ContextCompat.registerReceiver(app, r, f, androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED) }
            .onFailure { watching = false }
    }

    /**
     * Arm the gate durably (before Android's lock is requested, on a real Android lock, on uncertainty).
     * Revokes the session at once.
     */
    fun arm(ctx: Context) {
        val s = Settings(ctx)
        if (!s.vaultEnabled || recordState(ctx) != VaultRecordState.OK) { revoke(); return }
        // Already sealed with a challenge: keep it (a second lock while sealed needs no new challenge).
        if (!verified && pendingId(ctx) != null) { prefs(ctx).edit().remove("pend_prov").commit(); fire(); return }
        val ver = record(ctx)?.credVersion ?: 0
        prefs(ctx).edit().putString("pend_id", UUID.randomUUID().toString()).putInt("pend_ver", ver)
            .remove("pend_prov").commit()
        revoke()
        fire()
    }

    /** Screen went off: Android *may* lock (lock-after delay). Recorded durably; decided at screen-on. */
    fun screenOff(ctx: Context) {
        if (!Settings(ctx).vaultEnabled || recordState(ctx) != VaultRecordState.OK) return
        prefs(ctx).edit().putBoolean("pend_prov", true).commit()
    }

    /** Screen on / launcher resumed / user present: an Android lock that happened arms the gate. */
    fun recheck(ctx: Context) {
        val prov = prefs(ctx).getBoolean("pend_prov", false)
        when (VaultGateRules.onScreenOn(prov, VaultSystem.keyguardLocked(ctx))) {
            VaultGateRules.ScreenOn.ARM -> if (verified || prov) arm(ctx)
            VaultGateRules.ScreenOn.DROP -> prefs(ctx).edit().remove("pend_prov").commit()
            VaultGateRules.ScreenOn.NOTHING -> {}
        }
    }

    fun revoke() {
        val was = verified
        verified = false
        dek?.fill(0); dek = null
        if (was) fire()
    }

    /** Correct secret / recovery / biometric for the challenge [shownFor]: consume atomically, then verified. */
    @Synchronized private fun pass(ctx: Context, key: ByteArray, shownFor: String?, realmId: String = Realms.PRIMARY): Result {
        val p = prefs(ctx)
        if (!VaultGateRules.canConsume(p.getString("pend_id", null), shownFor)) { key.fill(0); return Result.Stale }
        // Realms: the matched realm becomes the live one BEFORE anything is revealed (nothing of the old realm shows).
        if (!RealmStore.switchTo(ctx, realmId)) { key.fill(0); return Result.Unavailable }
        val ok = p.edit().remove("pend_id").remove("pend_ver").remove("pend_prov").commit()
        if (!ok) { key.fill(0); return Result.Stale }
        resetThrottle(ctx)
        dek?.fill(0); dek = key
        realm = realmId
        verified = true
        fire()
        return Result.Ok
    }

    // ------------------------------------------------------------------ throttling (persisted)

    private fun boot(ctx: Context) = runCatching {
        android.provider.Settings.Global.getInt(ctx.contentResolver, android.provider.Settings.Global.BOOT_COUNT)
    }.getOrDefault(-1)

    private fun throttle(ctx: Context): ThrottleState {
        val p = prefs(ctx)
        val raw = ThrottleState(p.getInt("t_fail", 0), p.getLong("t_until", 0L), p.getInt("t_boot", -1))
        val n = VaultThrottle.normalize(raw, SystemClock.elapsedRealtime(), boot(ctx))
        if (n != raw) saveThrottle(ctx, n)
        return n
    }
    private fun saveThrottle(ctx: Context, t: ThrottleState) {
        prefs(ctx).edit().putInt("t_fail", t.failures).putLong("t_until", t.until).putInt("t_boot", t.boot).commit()
    }
    private fun resetThrottle(ctx: Context) = saveThrottle(ctx, ThrottleState(boot = boot(ctx)))
    fun cooldownLeftMs(ctx: Context) = VaultThrottle.remainingMs(throttle(ctx), SystemClock.elapsedRealtime())
    fun failures(ctx: Context) = throttle(ctx).failures

    // ------------------------------------------------------------------ verification

    sealed class Result {
        object Ok : Result()
        object Wrong : Result()
        class Cooldown(val ms: Long) : Result()
        /** Passed, but a newer lock happened meanwhile: the gate stays (show it again). */
        object Stale : Result()
        object Unavailable : Result()
    }

    /**
     * Checks a Vault secret (canonical bytes; they are zeroed here) off the main thread.
     * [consume] = this is the gate (pass the challenge); false = a sensitive-change re-check only.
     */
    fun verifySecret(ctx: Context, secret: ByteArray, shownFor: String?, consume: Boolean, done: (Result) -> Unit) {
        val app = ctx.applicationContext
        if (consume) {
            // The gate: try every realm's record (no early exit), route to the single match.
            val cands = RealmStore.candidates(app)
            if (cands.size > 1) { verifyRouted(app, cands, secret, shownFor, done); return }
        } else if (!RealmStore.primaryActive(app)) {
            // A re-check inside a secondary realm checks that realm's own code (never grants owner authority).
            val id = RealmStore.activeId(app)
            val rec = RealmStore.record(app, id) ?: run { secret.fill(0); done(Result.Unavailable); return }
            verifyWith(app, shownFor, false, done, rec) { r -> r.verify(secret).also { secret.fill(0) } }
            return
        }
        verifyWith(ctx, shownFor, consume, done) { r -> r.verify(secret).also { secret.fill(0) } }
    }

    /** Recovery code: Primary's only (it opens Primary). */
    fun verifyRecoveryCode(ctx: Context, canonical: ByteArray, shownFor: String?, done: (Result) -> Unit) =
        verifyWith(ctx, shownFor, true, done) { r -> r.verifyRecovery(canonical).also { canonical.fill(0) } }

    private fun verifyRouted(app: Context, cands: List<Pair<String, VaultRecord>>, secret: ByteArray, shownFor: String?, done: (Result) -> Unit) {
        val left = cooldownLeftMs(app)
        if (left > 0) { secret.fill(0); done(Result.Cooldown(left)); return }
        worker.execute {
            val hits = ArrayList<Pair<String, ByteArray>>()
            for ((id, rec) in cands) runCatching { rec.verify(secret) }.getOrNull()?.let { hits += id to it }
            secret.fill(0)
            val chosen = Realms.route(hits.map { it.first })
            val key = hits.firstOrNull { it.first == chosen }?.second
            for ((_, k) in hits) if (k !== key) k.fill(0)
            main.post {
                if (chosen == null || key == null) {
                    val t = VaultThrottle.onFailure(throttle(app), SystemClock.elapsedRealtime(), boot(app))
                    saveThrottle(app, t)
                    val cd = VaultThrottle.remainingMs(t, SystemClock.elapsedRealtime())
                    done(if (cd > 0) Result.Cooldown(cd) else Result.Wrong)
                } else done(pass(app, key, shownFor, chosen))
            }
        }
    }

    private fun verifyWith(ctx: Context, shownFor: String?, consume: Boolean, done: (Result) -> Unit,
                           only: VaultRecord? = null, check: (VaultRecord) -> ByteArray?) {
        val app = ctx.applicationContext
        val left = cooldownLeftMs(app)
        if (left > 0) { done(Result.Cooldown(left)); return }
        val rec = only ?: record(app) ?: run { done(Result.Unavailable); return }
        worker.execute {
            val key = runCatching { check(rec) }.getOrNull()
            main.post {
                if (key == null) {
                    val t = VaultThrottle.onFailure(throttle(app), SystemClock.elapsedRealtime(), boot(app))
                    saveThrottle(app, t)
                    val cd = VaultThrottle.remainingMs(t, SystemClock.elapsedRealtime())
                    done(if (cd > 0) Result.Cooldown(cd) else Result.Wrong)
                } else if (!consume) {
                    resetThrottle(app)
                    dek?.fill(0); dek = key
                    done(Result.Ok)
                } else done(pass(app, key, shownFor))
            }
        }
    }

    /** The current data key (only while verified). Callers must not keep it. */
    fun dataKey(): ByteArray? = if (verified) dek?.copyOf() else null

    // ------------------------------------------------------------------ credential management

    /**
     * Create (first setup: [oldDek] null) or change the Vault secret. First setup returns the new
     * recovery code to show once. Runs the KDF off the main thread. Revokes the session afterwards
     * (spec: credential change ends the session) unless this is the first setup.
     */
    fun saveCredential(ctx: Context, kind: VaultSecretKind, secret: ByteArray, done: (ok: Boolean, recoveryCode: String?) -> Unit) {
        val app = ctx.applicationContext
        val old = record(app)
        lastSaveError = null
        if (old != null && (!ownerSession() || !RealmStore.primaryActive(app))) { secret.fill(0); done(false, null); return }   // owner only
        val oldKey = dataKey()
        if (old != null && oldKey == null) { secret.fill(0); done(false, null); return }   // change requires verification
        worker.execute {
            // Realms: the Vault code can't be the same as a realm's code (which one is never said).
            if (RealmStore.hasSecondary(app) && RealmStore.inUseBlocking(app, secret, Realms.PRIMARY)) {
                secret.fill(0); oldKey?.fill(0)
                main.post { lastSaveError = "That code can't be used. Choose a different one."; done(false, null) }
                return@execute
            }
            val code = if (old == null) VaultRecovery.generate() else null
            val result = runCatching {
                VaultRecord.create(kind, secret, code?.let { VaultRecovery.canonical(it) }, old, oldKey, (old?.credVersion ?: 0) + 1)
            }.getOrNull()
            secret.fill(0)
            main.post {
                if (result == null || !writeRecord(app, result.first)) { done(false, null); return@post }
                if (old == null) { dek?.fill(0); dek = result.second; realm = Realms.PRIMARY; verified = true; resetThrottle(app) }
                else { result.second.fill(0); revoke() }
                fire()
                done(true, code)
            }
        }
    }

    /** New recovery code (old one stops working). Requires a verified session. */
    fun newRecoveryCode(ctx: Context, done: (String?) -> Unit) {
        val app = ctx.applicationContext
        val r = record(app) ?: run { done(null); return }
        if (!ownerSession()) { done(null); return }
        val key = dataKey() ?: run { done(null); return }
        worker.execute {
            val code = VaultRecovery.generate()
            val nr = runCatching { r.withRecovery(VaultRecovery.canonical(code)!!, key) }.getOrNull()
            key.fill(0)
            main.post { done(if (nr != null && writeRecord(app, nr)) code else null) }
        }
    }

    /** Vault turned off (after verification): the challenge is cleared; the credential stays for next time. */
    fun disabled(ctx: Context) {
        prefs(ctx).edit().remove("pend_id").remove("pend_ver").remove("pend_prov").commit()
        fire()
    }

    // ------------------------------------------------------------------ optional strong biometrics

    private const val BIO_ALIAS = "odin_vault_bio_v1"
    fun bioEnabled(ctx: Context) = prefs(ctx).getString("bio_ct", null) != null
    var bioInvalidated: Boolean = false; private set

    fun bioSupported(ctx: Context): Boolean {
        if (Build.VERSION.SDK_INT < 28) return false
        if (Build.VERSION.SDK_INT >= 30) {
            val bm = ctx.getSystemService(android.hardware.biometrics.BiometricManager::class.java) ?: return false
            return bm.canAuthenticate(android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_STRONG) ==
                android.hardware.biometrics.BiometricManager.BIOMETRIC_SUCCESS
        }
        return VaultSystem.hasFingerprintHardware(ctx)
    }

    private fun keyStore() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    private fun newBioKey(): SecretKey {
        runCatching { keyStore().deleteEntry(BIO_ALIAS) }
        val b = KeyGenParameterSpec.Builder(BIO_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setUserAuthenticationRequired(true)
            .setInvalidatedByBiometricEnrollment(true)
        if (Build.VERSION.SDK_INT >= 30) b.setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG)
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run { init(b.build()); generateKey() }
    }

    fun bioDisable(ctx: Context) {
        prefs(ctx).edit().remove("bio_ct").remove("bio_iv").commit()
        runCatching { keyStore().deleteEntry(BIO_ALIAS) }
    }

    private fun prompt(act: Activity, title: String, cipher: Cipher, done: (Cipher?, String?) -> Unit) {
        if (Build.VERSION.SDK_INT < 28) { done(null, "Not supported"); return }
        val b = android.hardware.biometrics.BiometricPrompt.Builder(act).setTitle(title)
            .setSubtitle("BLACKGATE lock system · strong biometric")
            .setNegativeButton("Use Vault code", act.mainExecutor) { _, _ -> done(null, "Cancelled") }
        if (Build.VERSION.SDK_INT >= 30) b.setAllowedAuthenticators(android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_STRONG)
        val p = runCatching { b.build() }.getOrElse { done(null, "Unavailable"); return }
        runCatching {
            p.authenticate(android.hardware.biometrics.BiometricPrompt.CryptoObject(cipher), android.os.CancellationSignal(), act.mainExecutor,
                object : android.hardware.biometrics.BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(r: android.hardware.biometrics.BiometricPrompt.AuthenticationResult) =
                        done(r.cryptoObject?.cipher, null)
                    override fun onAuthenticationError(code: Int, msg: CharSequence?) = done(null, msg?.toString() ?: "Cancelled")
                })
        }.onFailure { done(null, "Unavailable") }
    }

    /** Bind strong biometrics (only right after the Vault secret was verified: needs the data key). */
    fun bioEnable(act: Activity, done: (ok: Boolean, why: String?) -> Unit) {
        if (!ownerSession()) { done(false, "Only Primary can turn on biometrics"); return }
        val key = dataKey() ?: run { done(false, "Enter your Vault code first"); return }
        if (!bioSupported(act)) { key.fill(0); done(false, "No strong biometric is set up on this phone"); return }
        val cipher = runCatching { Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, newBioKey()) } }
            .getOrElse { key.fill(0); done(false, "Android Keystore refused the key"); return }
        prompt(act, "Use biometrics for BLACKGATE lock system", cipher) { c, why ->
            if (c == null) { key.fill(0); bioDisable(act); done(false, why); return@prompt }
            val ok = runCatching {
                val ct = c.doFinal(key)
                prefs(act).edit().putString("bio_ct", Base64.getEncoder().encodeToString(ct))
                    .putString("bio_iv", Base64.getEncoder().encodeToString(c.iv)).commit()
            }.getOrDefault(false)
            key.fill(0)
            if (ok) bioInvalidated = false else bioDisable(act)
            done(ok, if (ok) null else "Couldn't save")
        }
    }

    /**
     * Gate unlock with strong biometrics (CryptoObject-bound; no device-credential fallback).
     * A biometric enrollment change invalidates the key: biometrics switch off until re-bound with the Vault code.
     */
    fun bioUnlock(act: Activity, shownFor: String?, done: (Result?, String?) -> Unit) {
        val p = prefs(act)
        val ct = p.getString("bio_ct", null); val iv = p.getString("bio_iv", null)
        val rec = record(act)
        if (ct == null || iv == null || rec == null) { done(null, "Biometrics aren't set up for the Vault"); return }
        val cipher = try {
            val k = keyStore().getKey(BIO_ALIAS, null) as? SecretKey ?: throw KeyPermanentlyInvalidatedException()
            Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, k, GCMParameterSpec(128, Base64.getDecoder().decode(iv))) }
        } catch (e: KeyPermanentlyInvalidatedException) {
            bioDisable(act); bioInvalidated = true
            done(null, "Biometrics changed on this phone. Enter your Vault code, then turn biometrics on again."); return
        } catch (e: Exception) { done(null, "Biometrics unavailable"); return }
        prompt(act, "Unlock BLACKGATE lock system", cipher) { c, why ->
            if (c == null) { done(null, why); return@prompt }
            val key = runCatching { c.doFinal(Base64.getDecoder().decode(ct)) }.getOrNull()
            if (key == null || !VaultKdf.same(VaultKdf.sha256(key), rec.dekHash)) { key?.fill(0); done(null, "Biometric check failed"); return@prompt }
            // Biometrics are bound to Primary only (never guessed from the fingerprint/face).
            done(pass(act, key, shownFor, Realms.PRIMARY), null)
        }
    }

    // ------------------------------------------------------------------ routing for other entry points

    /**
     * For every launcher activity other than Home: if the gate is required, go to Home (which shows
     * the gate) and close this one. Returns true when blocked. Checked on create AND resume, and before
     * protected actions (authorization is validated before acting, not only when drawing).
     */
    fun blockIfRequired(act: Activity): Boolean {
        recheck(act)
        if (!required(act)) return false
        runCatching {
            act.startActivity(Intent(act, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        }
        act.finish()
        return true
    }
}
