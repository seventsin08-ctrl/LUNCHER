package com.luncher.home

/**
 * The Air Glass island's colours, from the 247 corrective spec: the theme first, the wallpaper
 * second, the song's artwork only as a small accent (never the whole capsule turning pink).
 * Pure integer maths (no Android types) so it is unit-tested.
 */
object IslandMaterial {
    /** Dark neutral the active capsule is built on. */
    const val NEUTRAL = 0xFF0E0E11.toInt()
    /** How much of the song's colour may show in the capsule body (spec: 0–15 %, max 20 %). */
    const val ART_WEIGHT = 0.12f
    /** How much of the theme colour shows in the capsule body. */
    const val THEME_WEIGHT = 0.10f

    /**
     * The active capsule's surface: dark neutral, a touch of the theme, a smaller touch of the
     * art. [theme] = launcher accent (white = Mono, adds nothing); [art] = the song's colour or null.
     */
    fun surface(theme: Int, art: Int?): Int {
        var c = NEUTRAL
        if (theme != 0xFFFFFFFF.toInt()) c = StandbyPalette.mix(c, theme, THEME_WEIGHT)
        if (art != null) c = StandbyPalette.mix(c, art, ART_WEIGHT)
        // White text must stay easy to read (≥ 7:1) whatever colours went in.
        var t = 0f
        var out = c
        while (StandbyPalette.contrast(0xFFFFFFFF.toInt(), out) < 7.0 && t < 1f) { t += 0.1f; out = StandbyPalette.mix(c, 0xFF000000.toInt(), t) }
        return out
    }

    /** The resting lens's lower glass tint and its one curved horizon line, from the theme. */
    fun lensTint(theme: Int): Int =
        // Kept deep (mixed toward the dark neutral) so the lower glass reads as tinted glass, not a brown fill.
        if (theme == 0xFFFFFFFF.toInt()) 0xFF5E5E66.toInt() else StandbyPalette.mix(theme, NEUTRAL, 0.45f)

    fun horizon(theme: Int): Int =
        if (theme == 0xFFFFFFFF.toInt()) 0xFFE8E8EE.toInt() else StandbyPalette.mix(theme, 0xFFFFFFFF.toInt(), 0.45f)
}
