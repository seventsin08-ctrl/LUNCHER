package com.luncher.home

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Themes: named snapshots of everything the launcher *looks like* and *where things are* (icons, glass,
 * island style and positions, pages, folders, widget placements, dock, players…), plus an optional
 * launcher-owned wallpaper image.
 *
 * Never part of a theme (they belong to the person or the phone, and survive every theme switch):
 * ODIN'S VAULT (settings, challenge, throttle, biometrics), reminders, timers, notes, Focus,
 * hidden/locked apps, permissions asked, migrations, caches and history.
 *
 * Storage: one JSON file per theme in filesDir/themes (written atomically: temp file + rename).
 * The active theme id lives in the launcher's own preferences under [ACTIVE] and is switched in the
 * same single commit that writes the theme's values, so a switch is all-or-nothing.
 */
object ThemeStore {
    const val SCHEMA = 1
    const val DEFAULT_ID = "default"
    const val ACTIVE = "theme_active"
    private const val PREFS = "luncher"
    /** Starter templates (original artwork drawn by [StarterArt]). */
    val starters = listOf("black" to "Black", "burgundy" to "Burgundy")

    /** Settings keys ("s_…") that are about the person or device, not the look. */
    private val globalSettings = setOf("s_version", "s_hidden_apps", "s_locked_apps", "s_pending_edit", "s_hist_seen",
        "s_game_apps", "s_not_game_apps", "s_apply_wallpaper")
    /** Layout keys outside "s_" that a theme owns. */
    private val layoutKeys = setOf("widget_positions", "additional_widgets", "home_folders", "standby_page")
    private val layoutPrefixes = listOf("photo_", "photo_bw_", "photo_spatial_", "quote_", "world_zones_", "sb_")

    /** Does this preference belong to a theme? Everything unknown stays global (safe default). */
    fun isThemeKey(k: String): Boolean = when {
        k in globalSettings -> false
        k.startsWith("s_") -> true
        k in layoutKeys -> true
        layoutPrefixes.any { k.startsWith(it) } -> true
        else -> false
    }

    data class Theme(val id: String, val name: String, val base: String, val created: Long, val updated: Long,
                     val values: Map<String, Any?>, val wallpaper: String?, val readOnly: Boolean)

    // ------------------------------------------------------------------ pure helpers (unit-tested)

    /** What a switch must remove and write so the preferences equal [target] for theme keys, untouched otherwise. */
    fun plan(current: Map<String, Any?>, target: Map<String, Any?>): Pair<Set<String>, Map<String, Any?>> {
        val removes = current.keys.filter { isThemeKey(it) && it !in target }.toSet()
        val puts = target.filterKeys { isThemeKey(it) }
        return removes to puts
    }

    fun encode(values: Map<String, Any?>): JSONObject {
        val o = JSONObject()
        for ((k, v) in values) {
            if (!isThemeKey(k) || v == null) continue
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

    fun decode(o: JSONObject): Map<String, Any?> {
        val out = LinkedHashMap<String, Any?>()
        for (k in o.keys()) {
            if (!isThemeKey(k)) continue
            val e = o.optJSONObject(k) ?: continue
            out[k] = when (e.optString("t")) {
                "s" -> e.getString("v")
                "i" -> e.getInt("v")
                "l" -> e.getLong("v")
                "f" -> e.getDouble("v").toFloat()
                "b" -> e.getBoolean("v")
                "set" -> e.getJSONArray("v").let { a -> (0 until a.length()).map { a.getString(it) }.toSet() }
                else -> continue
            }
        }
        return out
    }

    fun toJson(t: Theme): JSONObject = JSONObject()
        .put("schema", SCHEMA).put("id", t.id).put("name", t.name).put("base", t.base)
        .put("created", t.created).put("updated", t.updated).put("readOnly", t.readOnly)
        .put("wallpaper", t.wallpaper ?: JSONObject.NULL).put("values", encode(t.values))

    /** Throws IllegalArgumentException for a file from a newer/unknown schema or without an id. */
    fun fromJson(o: JSONObject): Theme {
        val schema = o.optInt("schema", 0)
        require(schema in 1..SCHEMA) { "Unsupported theme format $schema" }
        val id = o.optString("id"); require(id.isNotBlank() && id.matches(Regex("[a-z0-9_-]{1,40}"))) { "Bad theme id" }
        return Theme(id, o.optString("name", id).take(40), o.optString("base", "copy"), o.optLong("created"), o.optLong("updated"),
            decode(o.optJSONObject("values") ?: JSONObject()), o.optString("wallpaper").takeIf { !o.isNull("wallpaper") && it.isNotBlank() },
            o.optBoolean("readOnly", false))
    }

    // ------------------------------------------------------------------ storage

    /** Each realm keeps its own themes (Primary: the original folder). */
    private fun dir(ctx: Context) = RealmStore.themesDir(ctx)
    fun mediaDir(ctx: Context) = File(dir(ctx), "media").apply { mkdirs() }
    private fun file(ctx: Context, id: String) = File(dir(ctx), "$id.json")
    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun writeAtomic(f: File, text: String) {
        val tmp = File(f.parentFile, f.name + ".tmp")
        tmp.writeText(text)
        if (!tmp.renameTo(f)) { f.delete(); check(tmp.renameTo(f)) { "Couldn't save ${f.name}" } }
    }

    fun save(ctx: Context, t: Theme) = writeAtomic(file(ctx, t.id), toJson(t).toString())

    fun load(ctx: Context, id: String): Theme? = runCatching { fromJson(JSONObject(file(ctx, id).readText())) }.getOrNull()

    fun all(ctx: Context): List<Theme> = (dir(ctx).listFiles { f -> f.name.endsWith(".json") } ?: emptyArray())
        .mapNotNull { f -> runCatching { fromJson(JSONObject(f.readText())) }.getOrNull() }
        .sortedWith(compareBy<Theme>({ it.id != DEFAULT_ID }, { it.created }))

    fun activeId(ctx: Context): String? = prefs(ctx).getString(ACTIVE, null)

    private fun currentThemeValues(ctx: Context): Map<String, Any?> = prefs(ctx).all.filterKeys { isThemeKey(it) }

    /**
     * First run (one time): an immutable "Default" recovery snapshot of the setup as installed, and an
     * editable "My Setup" copy that becomes active. Nothing on screen changes.
     */
    @Synchronized fun migrate(ctx: Context) {
        if (file(ctx, DEFAULT_ID).exists() && activeId(ctx) != null) return
        val now = System.currentTimeMillis()
        val values = currentThemeValues(ctx)
        val wall = captureSystemWallpaper(ctx, DEFAULT_ID)
        if (!file(ctx, DEFAULT_ID).exists())
            save(ctx, Theme(DEFAULT_ID, "Default", "snapshot", now, now, values, wall, readOnly = true))
        if (activeId(ctx) == null) {
            val mine = Theme("mine", "My Setup", "copy", now, now, values, wall, readOnly = false)
            save(ctx, mine)
            prefs(ctx).edit().putString(ACTIVE, mine.id).commit()
        }
    }

    /** Keep the active theme's file in step with what's on screen (edits always belong to the active theme). */
    fun saveActive(ctx: Context) {
        val id = activeId(ctx) ?: return
        val t = load(ctx, id) ?: return
        if (t.readOnly) return
        save(ctx, t.copy(values = currentThemeValues(ctx), updated = System.currentTimeMillis()))
    }

    fun newId(ctx: Context, base: String): String {
        val stem = base.lowercase().replace(Regex("[^a-z0-9]"), "").take(20).ifBlank { "theme" }
        var i = 1
        while (file(ctx, "$stem$i").exists()) i++
        return "$stem$i"
    }

    /** A copy of the active theme (as it is on screen now). */
    fun duplicateActive(ctx: Context): Theme {
        saveActive(ctx)
        val src = activeId(ctx)?.let { load(ctx, it) }
        val now = System.currentTimeMillis()
        val id = newId(ctx, "copy")
        val wall = src?.wallpaper?.let { copyMedia(ctx, it, id) }
        val t = Theme(id, "${src?.name ?: "Theme"} Copy".take(40), "copy", now, now, currentThemeValues(ctx), wall, false)
        save(ctx, t); return t
    }

    /**
     * The clean starter: the launcher's fresh layout and defaults (no copy of your pages), the chosen
     * original wallpaper, glass icons, a glass dock and the island at the top centre.
     */
    fun createStarter(ctx: Context, template: String, wallpaperFile: String?, name: String): Theme {
        val now = System.currentTimeMillis()
        val id = newId(ctx, template)
        val values = linkedMapOf<String, Any?>(
            "s_icon_style" to "clear", "s_glass" to true, "s_tint_panels" to false, "s_tint" to 0xFFFFFFFF.toInt(),
            "s_dim" to 8, "s_island" to true, "s_labels" to true, "s_theme_src" to "wallpaper", "s_theme_surfaces" to false)
        val wall = wallpaperFile?.let { copyMedia(ctx, it, id) }
        val t = Theme(id, name.take(40), template, now, now, values, wall, false)
        save(ctx, t); return t
    }

    fun rename(ctx: Context, id: String, name: String) {
        val t = load(ctx, id) ?: return
        if (t.readOnly) return
        save(ctx, t.copy(name = name.trim().take(40).ifBlank { t.name }, updated = System.currentTimeMillis()))
    }

    /** Deleting the active theme or Default is refused (pick another first). */
    fun delete(ctx: Context, id: String): Boolean {
        if (id == DEFAULT_ID || id == activeId(ctx)) return false
        val t = load(ctx, id)
        t?.wallpaper?.let { File(mediaDir(ctx), it).delete() }
        return file(ctx, id).delete()
    }

    /**
     * Switch: save the current theme, then write the target theme's values, remove theme keys it doesn't
     * have, and set the active id — all in ONE commit (all-or-nothing). Global data is never touched.
     * Default is applied as a fresh editable copy, so Default itself stays as it was.
     */
    @Synchronized fun apply(ctx: Context, id: String): Boolean {
        saveActive(ctx)
        var t = load(ctx, id) ?: return false
        if (t.readOnly) {
            val now = System.currentTimeMillis()
            val cid = newId(ctx, "restored")
            t = Theme(cid, "Restored Default", "snapshot", now, now, t.values, t.wallpaper?.let { copyMedia(ctx, it, cid) }, false)
            save(ctx, t)
        }
        val p = prefs(ctx)
        val (removes, puts) = plan(p.all, t.values)
        val e = p.edit()
        for (k in removes) e.remove(k)
        for ((k, v) in puts) when (v) {
            is String -> e.putString(k, v); is Int -> e.putInt(k, v); is Long -> e.putLong(k, v)
            is Float -> e.putFloat(k, v); is Boolean -> e.putBoolean(k, v)
            is Set<*> -> e.putStringSet(k, v.map { it.toString() }.toHashSet())
        }
        e.putString(ACTIVE, t.id).putInt("s_version", p.getInt("s_version", 0) + 1)
        if (!e.commit()) return false
        t.wallpaper?.let { setSystemWallpaper(ctx, File(mediaDir(ctx), it)) }
        return true
    }

    /** A widget from another app is still used by some saved theme: don't release it. */
    fun widgetReferenced(ctx: Context, appWidgetId: Int): Boolean {
        // Another realm may place this widget; its layout is sealed, so keep every widget while realms exist.
        if (RealmStore.hasSecondary(ctx)) return true
        val key = "appwidget_$appWidgetId"
        return all(ctx).any { t -> (t.values["additional_widgets"] as? String)?.contains(key) == true }
    }

    // ------------------------------------------------------------------ wallpaper (launcher-owned copies)

    private fun copyMedia(ctx: Context, name: String, id: String): String? = runCatching {
        val src = File(mediaDir(ctx), name)
        if (!src.exists()) return null
        val out = "$id-${System.currentTimeMillis()}.jpg"
        src.copyTo(File(mediaDir(ctx), out), overwrite = true); out
    }.getOrNull()

    /** Save a bitmap as a theme wallpaper (JPEG in the launcher's own storage). */
    fun storeWallpaper(ctx: Context, bmp: android.graphics.Bitmap, tag: String): String {
        val name = "$tag-${System.currentTimeMillis()}.jpg"
        File(mediaDir(ctx), name).outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 92, it) }
        return name
    }

    /** Android 13+ doesn't let ordinary apps read the system wallpaper; then Default keeps "whatever is set". */
    private fun captureSystemWallpaper(ctx: Context, tag: String): String? = runCatching {
        val d = android.app.WallpaperManager.getInstance(ctx).drawable ?: return null
        val bmp = (d as? android.graphics.drawable.BitmapDrawable)?.bitmap ?: return null
        storeWallpaper(ctx, bmp, tag)
    }.getOrNull()

    fun defaultHasWallpaper(ctx: Context) = load(ctx, DEFAULT_ID)?.wallpaper != null

    fun setSystemWallpaper(ctx: Context, f: File) {
        runCatching {
            val bmp = android.graphics.BitmapFactory.decodeFile(f.path) ?: return
            android.app.WallpaperManager.getInstance(ctx).setBitmap(bmp, null, true, android.app.WallpaperManager.FLAG_SYSTEM)
        }
    }
}
