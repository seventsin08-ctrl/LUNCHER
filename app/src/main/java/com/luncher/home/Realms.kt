package com.luncher.home

/**
 * ODIN'S VAULT Realms — the pure, Android-free rules (unit-tested). Storage and switching are in [RealmStore].
 *
 * One launcher, one Vault gate, up to [MAX] independently configured Home Screens ("realms"). The secret
 * typed at the gate decides which realm opens; there is no profile chooser. The original setup is the
 * Primary realm; only a Primary session may manage realms or change Vault settings.
 *
 * A realm owns how its Home Screen looks and where things are (every theme-owned setting, its themes,
 * its hidden-app list and Simple Mode state). Everything else stays shared: ODIN'S VAULT settings,
 * reminders, timers, notes, Focus, locked apps, permissions, caches. Realms are launcher profiles, not
 * Android users: other apps, notifications, Android settings and files are the same in every realm.
 */
object Realms {
    const val PRIMARY = "primary"
    /** Primary + three secondary realms. */
    const val MAX = 4
    /** Global key in the launcher's preferences (never swapped): which realm's values are live now. */
    const val ACTIVE_KEY = "realm_active"

    /** Does this preference belong to a realm (swapped on a realm switch)? Unknown keys stay shared. */
    fun isRealmKey(k: String): Boolean =
        ThemeStore.isThemeKey(k) || k == ThemeStore.ACTIVE || k == "s_hidden_apps" || k.startsWith("simple_was_")

    /** Remove realm keys the target doesn't have, write the target's; everything shared is untouched. */
    fun plan(current: Map<String, Any?>, target: Map<String, Any?>): Pair<Set<String>, Map<String, Any?>> {
        val removes = current.keys.filter { isRealmKey(it) && it !in target }.toSet()
        val puts = target.filterKeys { isRealmKey(it) }
        return removes to puts
    }

    /**
     * Gate routing: exactly one realm must match. None, or more than one (never expected: duplicates are
     * refused at setup), denies uniformly — the same answer as a wrong code.
     */
    fun route(matches: List<String>): String? = matches.distinct().singleOrNull()

    /** New realm ids: r1, r2, r3 … (never reused while the realm exists). */
    fun nextId(existing: Collection<String>): String? {
        if (existing.size >= MAX - 1) return null
        var i = 1
        while ("r$i" in existing) i++
        return "r$i"
    }

    fun validName(name: String): String? {
        val n = name.trim()
        return when {
            n.isEmpty() -> "Give the realm a name"
            n.length > 24 -> "Use at most 24 characters"
            else -> null
        }
    }

    data class Realm(val id: String, val name: String, val color: Int, val enabled: Boolean, val created: Long, val template: String)

    /** Starter colours. Primary keeps your current look; these colour the new realms (names are editable). */
    data class Palette(val id: String, val label: String, val color: Int, val top: Int, val bottom: Int, val band: Int, val rim: Int, val glow: Int)
    val palettes = listOf(
        Palette("brown", "Warm Brown", 0xFF5C4630.toInt(), 0xFF3A2A1C.toInt(), 0xFF140D08.toInt(), 0xFF3E2D1F.toInt(), 0xFFE7C9A3.toInt(), 0x55C79A6A),
        Palette("emerald", "Forest Green", 0xFF2F5A3C.toInt(), 0xFF1E3A26.toInt(), 0xFF09140C.toInt(), 0xFF22402B.toInt(), 0xFFB5E3C2.toInt(), 0x5560B07A),
        Palette("crimson", "Crimson Red", 0xFF6A2233.toInt(), 0xFF3C1520.toInt(), 0xFF14070B.toInt(), 0xFF43172A.toInt(), 0xFFF0A9B8.toInt(), 0x55D0607A),
        Palette("silver", "Neutral Grey", 0xFF47494D.toInt(), 0xFF2C2D30.toInt(), 0xFF0C0C0D.toInt(), 0xFF303135.toInt(), 0xFFE2E4E8.toInt(), 0x44FFFFFF)
    )
    fun palette(id: String) = palettes.firstOrNull { it.id == id } ?: palettes.last()

    /** The suggested next realm (name + colour) for the setup screen. */
    fun suggestion(taken: Collection<String>): Pair<String, String> =
        listOf("Emerald" to "emerald", "Crimson" to "crimson", "Silver" to "silver").firstOrNull { it.second !in taken } ?: ("Realm" to "silver")

    /** Settings Simple Mode turns off (kept in step with Settings.simpleKeys). */
    val simpleKeys = listOf("s_island_face", "s_gil_talk",
        "s_sidebar", "s_side_hud", "s_side_msgs", "s_side_rest", "s_headset_popup", "s_ios_landscape", "s_ios_standby")

    /**
     * A blank realm: the launcher's fresh layout in Simple Mode, glass icons tinted with the realm colour,
     * nothing copied from another realm (no pages, folders, widgets, notes or private previews).
     */
    fun blankValues(p: Palette): Map<String, Any?> {
        val v = linkedMapOf<String, Any?>(
            "s_simple" to true, "s_icon_style" to "tinted", "s_tint" to p.rim, "s_glass" to true, "s_tint_panels" to false,
            "s_dim" to 12, "s_island" to true, "s_labels" to false, "s_theme_src" to "wallpaper", "s_theme_surfaces" to false,
            "s_icon_size" to 64)
        for (k in simpleKeys) { v[k] = false; v["simple_was_$k"] = true }
        return v
    }

    /** How a new realm starts. */
    enum class Start { LAYOUT, LOOK, BLANK }

    /**
     * "Same layout as Primary": every realm value of [source] — pages, app order, folders, widgets and
     * their places, dock, hidden apps, icons, Island and Simple Mode — exactly as Primary has them.
     * Only the active-theme pointer is left out (each realm keeps its own saved themes).
     */
    fun layoutValues(source: Map<String, Any?>): Map<String, Any?> =
        source.filterKeys { isRealmKey(it) && it != ThemeStore.ACTIVE }

    /** Keys that describe *where things are* or private content — never copied by "Copy appearance". */
    fun isPlacementOrPrivate(k: String): Boolean =
        k == "s_order" || k == "s_hidden_apps" || k == "s_hidden_widgets" || k == ThemeStore.ACTIVE ||
            k in setOf("widget_positions", "additional_widgets", "home_folders", "standby_page") ||
            listOf("photo_", "quote_", "world_zones_", "sb_").any { k.startsWith(it) } ||
            listOf("order", "apps", "widget", "folder", "page", "pinned", "note", "contact", "photo").any { it in k }

    /** "Copy appearance": the look of [source] (icons, glass, island style, dock style), in Simple Mode, nothing placed. */
    fun appearanceValues(source: Map<String, Any?>, p: Palette): Map<String, Any?> {
        val v = LinkedHashMap<String, Any?>()
        for ((k, x) in source) if (isRealmKey(k) && !isPlacementOrPrivate(k) && !k.startsWith("simple_was_") && k != "s_simple") v[k] = x
        v["s_simple"] = true
        for (k in simpleKeys) { v["simple_was_$k"] = v[k] ?: true; v[k] = false }
        if (v["s_tint"] == null) v["s_tint"] = p.rim
        return v
    }
}
