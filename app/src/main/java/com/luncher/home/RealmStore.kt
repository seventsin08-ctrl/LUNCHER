package com.luncher.home

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * ODIN'S VAULT Realms — storage, credentials and switching (rules in [Realms]).
 *
 *  - Realm list (names, colours, on/off) and each secondary realm's Vault record live in the private
 *    "odin_vault" preferences (excluded from backups), next to the Primary record, which is unchanged.
 *    Each record is the same Argon2id verifier + AES-GCM wrapped key as the Primary one, with its own salt.
 *  - The live realm's values are the launcher's normal preferences. Every other realm is a snapshot
 *    file, encrypted with AES-256-GCM under a non-exportable Android Keystore key, with the realm id as
 *    authenticated data (a snapshot can't be swapped onto another realm).
 *  - A switch only ever happens right after the gate matched that realm's secret: the outgoing realm is
 *    saved, then the incoming one is written in ONE commit (all-or-nothing), then Home is rebuilt.
 */
object RealmStore {
    private const val VPREFS = "odin_vault"
    private const val META = "realms_meta"
    private const val KS_ALIAS = "odin_realm_store_v1"
    private val main = Handler(Looper.getMainLooper())

    @Volatile private var rebuild = false
    /** True once after a switch: Home must be rebuilt from the new realm's values (not just revealed). */
    fun consumeRebuild(): Boolean { val r = rebuild; rebuild = false; return r }

    private fun lprefs(c: Context) = c.applicationContext.getSharedPreferences("luncher", Context.MODE_PRIVATE)
    private fun vprefs(c: Context) = c.applicationContext.getSharedPreferences(VPREFS, Context.MODE_PRIVATE)

    fun activeId(c: Context): String = lprefs(c).getString(Realms.ACTIVE_KEY, null) ?: Realms.PRIMARY
    fun primaryActive(c: Context) = activeId(c) == Realms.PRIMARY

    /** Vault settings and realm management: only while the Primary (owner) realm is the live one. */
    fun ownerMayManage(c: Context) = primaryActive(c)

    // ------------------------------------------------------------------ list

    fun list(c: Context): List<Realms.Realm> = runCatching {
        val a = JSONArray(vprefs(c).getString(META, "[]"))
        (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            val id = o.optString("id"); if (!id.matches(Regex("r[0-9]{1,2}"))) return@mapNotNull null
            Realms.Realm(id, o.optString("name", id).take(24), o.optInt("color"), o.optBoolean("on", true), o.optLong("created"), o.optString("tpl", "silver"))
        }
    }.getOrDefault(emptyList())

    private fun metaJson(l: List<Realms.Realm>) = JSONArray().apply {
        for (r in l) put(JSONObject().put("id", r.id).put("name", r.name).put("color", r.color).put("on", r.enabled)
            .put("created", r.created).put("tpl", r.template))
    }.toString()

    fun hasSecondary(c: Context) = list(c).isNotEmpty()

    fun name(c: Context, id: String) = if (id == Realms.PRIMARY) "Primary" else list(c).firstOrNull { it.id == id }?.name ?: id

    // ------------------------------------------------------------------ files

    private fun root(c: Context) = File(c.filesDir, "realms").apply { mkdirs() }
    fun dir(c: Context, id: String) = File(root(c), id).apply { mkdirs() }
    fun wallFile(c: Context, id: String) = File(dir(c, id), "wall.jpg")
    private fun snapFile(c: Context, id: String) = File(root(c), "$id.snap")

    /** Where the live realm keeps its themes (Primary: the original folder, so nothing moves on upgrade). */
    fun themesDir(c: Context): File {
        val id = activeId(c)
        return (if (id == Realms.PRIMARY) File(c.filesDir, "themes") else File(dir(c, id), "themes")).apply { mkdirs() }
    }

    // ------------------------------------------------------------------ records

    private fun prefix(id: String) = "rm_${id}_"

    fun record(c: Context, id: String): VaultRecord? =
        if (id == Realms.PRIMARY) VaultGate.record(c)
        else runCatching { VaultRecord.fromMap(VaultRecord.KEYS.associateWith { vprefs(c).getString(prefix(id) + it, null) }) }.getOrNull()

    /** Every record the gate tries: Primary first, then each realm that is switched on. */
    fun candidates(c: Context): List<Pair<String, VaultRecord>> {
        val out = ArrayList<Pair<String, VaultRecord>>()
        VaultGate.record(c)?.let { out += Realms.PRIMARY to it }
        for (r in list(c)) if (r.enabled) record(c, r.id)?.let { out += r.id to it }
        return out
    }

    /** Realms whose code type differs from the gate's (the Primary code type changed): unreachable until reset. */
    fun needsNewCode(c: Context, id: String): Boolean {
        val p = VaultGate.record(c) ?: return false
        val r = record(c, id) ?: return true
        return r.kind != p.kind
    }

    /** Worker thread only. Is [secret] already some realm's code (all realms, on or off, except [except])? */
    fun inUseBlocking(c: Context, secret: ByteArray, except: String?): Boolean {
        val all = ArrayList<VaultRecord>()
        if (except != Realms.PRIMARY) VaultGate.record(c)?.let { all += it }
        for (r in list(c)) if (r.id != except) record(c, r.id)?.let { all += it }
        var hit = false
        for (rec in all) {   // no early exit: every record is checked
            val k = runCatching { rec.verify(secret) }.getOrNull()
            if (k != null) { k.fill(0); hit = true }
        }
        return hit
    }

    // ------------------------------------------------------------------ snapshots (Keystore AES-GCM, realm-bound)

    private fun storeKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(KS_ALIAS, null) as? SecretKey)?.let { return it }
        val spec = KeyGenParameterSpec.Builder(KS_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256).build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run { init(spec); generateKey() }
    }

    private fun aad(id: String) = "odin-realm/v1/$id".toByteArray()

    private fun encode(values: Map<String, Any?>): JSONObject {
        val o = JSONObject()
        for ((k, v) in values) {
            if (!Realms.isRealmKey(k) || v == null) continue
            val e = JSONObject()
            when (v) {
                is String -> e.put("t", "s").put("v", v)
                is Int -> e.put("t", "i").put("v", v)
                is Long -> e.put("t", "l").put("v", v)
                is Float -> e.put("t", "f").put("v", v.toDouble())
                is Boolean -> e.put("t", "b").put("v", v)
                is Set<*> -> e.put("t", "set").put("v", JSONArray(v.map { it.toString() }))
                else -> continue
            }
            o.put(k, e)
        }
        return o
    }

    private fun decode(o: JSONObject): Map<String, Any?> {
        val out = LinkedHashMap<String, Any?>()
        for (k in o.keys()) {
            if (!Realms.isRealmKey(k)) continue
            val e = o.optJSONObject(k) ?: continue
            out[k] = when (e.optString("t")) {
                "s" -> e.getString("v"); "i" -> e.getInt("v"); "l" -> e.getLong("v")
                "f" -> e.getDouble("v").toFloat(); "b" -> e.getBoolean("v")
                "set" -> e.getJSONArray("v").let { a -> (0 until a.length()).map { a.getString(it) }.toSet() }
                else -> continue
            }
        }
        return out
    }

    private fun writeSnapshot(c: Context, id: String, values: Map<String, Any?>): Boolean = runCatching {
        val plain = JSONObject().put("v", 1).put("id", id).put("values", encode(values)).toString().toByteArray()
        val ci = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, storeKey()); updateAAD(aad(id)) }
        val out = ci.iv + ci.doFinal(plain)
        plain.fill(0)
        val f = snapFile(c, id); val tmp = File(f.parentFile, f.name + ".tmp")
        tmp.writeBytes(out)
        if (!tmp.renameTo(f)) { f.delete(); check(tmp.renameTo(f)) }
        true
    }.getOrDefault(false)

    private fun readSnapshot(c: Context, id: String): Map<String, Any?>? = runCatching {
        val b = snapFile(c, id).readBytes()
        require(b.size > 12 + 16)
        val ci = Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(Cipher.DECRYPT_MODE, storeKey(), GCMParameterSpec(128, b, 0, 12)); updateAAD(aad(id))
        }
        val o = JSONObject(String(ci.doFinal(b, 12, b.size - 12)))
        require(o.optString("id") == id)
        decode(o.getJSONObject("values"))
    }.getOrNull()

    // ------------------------------------------------------------------ switching

    /**
     * Make [id] the live realm. Called by the gate only, after that realm's secret matched and before the
     * session is marked verified. Nothing changes unless the incoming snapshot opens and the outgoing one
     * is safely saved; the incoming values, removals and the active id are one commit.
     */
    @Synchronized fun switchTo(c: Context, id: String): Boolean {
        val out = activeId(c)
        if (out == id) return true
        if (id != Realms.PRIMARY && list(c).none { it.id == id && it.enabled }) return false
        val incoming = readSnapshot(c, id) ?: return false
        runCatching { ThemeStore.saveActive(c) }
        val p = lprefs(c)
        val cur = p.all
        if (!writeSnapshot(c, out, cur.filterKeys { Realms.isRealmKey(it) })) return false
        val (removes, puts) = Realms.plan(cur, incoming)
        val e = p.edit()
        for (k in removes) e.remove(k)
        for ((k, v) in puts) when (v) {
            is String -> e.putString(k, v); is Int -> e.putInt(k, v); is Long -> e.putLong(k, v)
            is Float -> e.putFloat(k, v); is Boolean -> e.putBoolean(k, v)
            is Set<*> -> e.putStringSet(k, v.map { it.toString() }.toHashSet())
        }
        e.putString(Realms.ACTIVE_KEY, id).putInt("s_version", p.getInt("s_version", 0) + 1)
        if (!e.commit()) return false
        rebuild = true
        val app = c.applicationContext
        Thread { applyWallpaper(app, id) }.start()
        return true
    }

    /** The realm's wallpaper (its theme's, else its own), Home Screen only — the lock screen never shows a realm. */
    private fun applyWallpaper(c: Context, id: String) {
        val themed = runCatching {
            ThemeStore.activeId(c)?.let { ThemeStore.load(c, it) }?.wallpaper?.let { File(ThemeStore.mediaDir(c), it) }
        }.getOrNull()?.takeIf { it.exists() }
        val own = wallFile(c, id).takeIf { it.exists() }
        // Primary: the wallpaper the owner saved here wins (its theme may hold an old capture or none).
        val f = (if (id == Realms.PRIMARY) own ?: themed else themed ?: own) ?: return
        ThemeStore.setSystemWallpaper(c, f)
    }

    fun primaryHasWallpaper(c: Context) = wallFile(c, Realms.PRIMARY).exists()

    /** Owner picked Primary's wallpaper (so it comes back when returning to Primary). */
    fun setPrimaryWallpaper(c: Context, bmp: android.graphics.Bitmap): Boolean = runCatching {
        wallFile(c, Realms.PRIMARY).outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 92, it) }
        if (primaryActive(c)) ThemeStore.setSystemWallpaper(c, wallFile(c, Realms.PRIMARY))
        true
    }.getOrDefault(false)

    // ------------------------------------------------------------------ owner management (Primary session only)

    private fun ownerOk(c: Context) = VaultGate.ownerSession() && primaryActive(c)
    private const val IN_USE = "That code can't be used. Choose a different one."

    /**
     * Create a realm. [secret] = canonical bytes of the realm's code (same type as the Vault code); zeroed here.
     * [done] gets null on success or a message. Nothing is saved unless every step succeeds.
     */
    fun create(c: Context, name: String, paletteId: String, start: Realms.Start, kind: VaultSecretKind,
               secret: ByteArray, w: Int, h: Int, done: (String?) -> Unit) {
        val app = c.applicationContext
        if (!ownerOk(app)) { secret.fill(0); done("Only Primary can add realms"); return }
        val cur = list(app)
        val id = Realms.nextId(cur.map { it.id }) ?: run { secret.fill(0); done("All ${Realms.MAX - 1} extra realms are in use"); return }
        Realms.validName(name)?.let { secret.fill(0); done(it); return }
        val pal = Realms.palette(paletteId)
        val source = if (start != Realms.Start.BLANK) lprefs(app).all else emptyMap()
        VaultGate.background {
            val result: String? = run {
                if (inUseBlocking(app, secret, null)) return@run IN_USE
                val made = runCatching { VaultRecord.create(kind, secret, VaultKdf.random(32), null, null, 1) }.getOrNull()
                    ?: return@run "Couldn't secure the code. Nothing was saved."
                made.second.fill(0)
                val values = when (start) {
                    Realms.Start.LAYOUT -> Realms.layoutValues(source)
                    Realms.Start.LOOK -> Realms.appearanceValues(source, pal)
                    Realms.Start.BLANK -> Realms.blankValues(pal)
                }
                val wallOk = runCatching {
                    // Same layout as Primary: Primary's saved wallpaper too (when there is one).
                    val pw = wallFile(app, Realms.PRIMARY)
                    if (start == Realms.Start.LAYOUT && pw.exists()) { pw.copyTo(wallFile(app, id), overwrite = true); return@runCatching }
                    val bmp = StarterArt.draw(StarterArt.Palette(pal.top, pal.bottom, pal.band, pal.rim, pal.glow), w, h, id.hashCode().toLong())
                    wallFile(app, id).outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 92, it) }
                    bmp.recycle()
                }.isSuccess
                if (!wallOk || !writeSnapshot(app, id, values)) { dir(app, id).deleteRecursively(); snapFile(app, id).delete()
                    return@run "Couldn't save the realm. Nothing was saved." }
                val e = vprefs(app).edit()
                for ((k, v) in made.first.toMap()) e.putString(prefix(id) + k, v)
                e.putString(META, metaJson(cur + Realms.Realm(id, name.trim(), pal.color, true, System.currentTimeMillis(), pal.id)))
                if (!e.commit()) { dir(app, id).deleteRecursively(); snapFile(app, id).delete(); return@run "Couldn't save the realm. Nothing was saved." }
                null
            }
            secret.fill(0)
            main.post { done(result) }
        }
    }

    /** New code for a realm (owner reset — the realm's layout and wallpaper stay). */
    fun setCode(c: Context, id: String, kind: VaultSecretKind, secret: ByteArray, done: (String?) -> Unit) {
        val app = c.applicationContext
        if (!ownerOk(app) || list(app).none { it.id == id }) { secret.fill(0); done("Only Primary can change realm codes"); return }
        VaultGate.background {
            val result: String? = run {
                if (inUseBlocking(app, secret, id)) return@run IN_USE
                val ver = (record(app, id)?.credVersion ?: 0) + 1
                val made = runCatching { VaultRecord.create(kind, secret, VaultKdf.random(32), null, null, ver) }.getOrNull()
                    ?: return@run "Couldn't secure the code. Nothing was changed."
                made.second.fill(0)
                val e = vprefs(app).edit()
                for ((k, v) in made.first.toMap()) e.putString(prefix(id) + k, v)
                if (!e.commit()) "Couldn't save. Nothing was changed." else null
            }
            secret.fill(0)
            main.post { done(result) }
        }
    }

    fun update(c: Context, id: String, name: String? = null, color: Int? = null, enabled: Boolean? = null): Boolean {
        if (!ownerOk(c)) return false
        val l = list(c).map { r ->
            if (r.id != id) r else r.copy(name = name?.trim()?.takeIf { Realms.validName(it) == null } ?: r.name,
                color = color ?: r.color, enabled = enabled ?: r.enabled)
        }
        return vprefs(c).edit().putString(META, metaJson(l)).commit()
    }

    /**
     * Give an existing realm Primary's full layout (pages, widgets, folders, dock, icons, Island), and
     * Primary's saved wallpaper if there is one. Its code, name and colour stay. Owner only, from Primary.
     */
    fun copyPrimaryLayout(c: Context, id: String): Boolean {
        if (!ownerOk(c) || id == Realms.PRIMARY || list(c).none { it.id == id }) return false
        if (!writeSnapshot(c, id, Realms.layoutValues(lprefs(c).all))) return false
        val pw = wallFile(c, Realms.PRIMARY)
        if (pw.exists()) runCatching { pw.copyTo(wallFile(c, id), overwrite = true) }
        return true
    }

    /** Remove a realm: its code, layout snapshot, themes and wallpaper. Apps and Primary's data are never touched. */
    fun remove(c: Context, id: String): Boolean {
        if (!ownerOk(c) || id == Realms.PRIMARY || id == activeId(c)) return false
        val e = vprefs(c).edit()
        for (k in VaultRecord.KEYS) e.remove(prefix(id) + k)
        e.putString(META, metaJson(list(c).filter { it.id != id }))
        if (!e.commit()) return false
        snapFile(c, id).delete()
        File(root(c), id).deleteRecursively()
        return true
    }
}
