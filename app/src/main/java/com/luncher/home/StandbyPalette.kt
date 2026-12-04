package com.luncher.home

/**
 * StandBy's colours, worked out from the launcher's own theme: the wallpaper's main colour and the
 * theme accent. Nothing is a fixed StandBy colour — a warm wallpaper gives a warm StandBy, a pale
 * one gives a light StandBy with dark text. Text is pushed until it reads at 4.5:1 or better on its
 * card. Pure integer maths (no Android types) so it is unit-tested.
 */
object StandbyPalette {
    data class Pal(
        val bgTop: Int, val bgBottom: Int, val card: Int, val cardStroke: Int,
        val text: Int, val muted: Int, val accent: Int, val track: Int, val light: Boolean
    )

    private fun a(c: Int) = (c ushr 24) and 0xFF
    private fun r(c: Int) = (c shr 16) and 0xFF
    private fun g(c: Int) = (c shr 8) and 0xFF
    private fun b(c: Int) = c and 0xFF
    fun argb(al: Int, rr: Int, gg: Int, bb: Int) =
        (al.coerceIn(0, 255) shl 24) or (rr.coerceIn(0, 255) shl 16) or (gg.coerceIn(0, 255) shl 8) or bb.coerceIn(0, 255)

    /** [x] mixed toward [y] by t (0 = x, 1 = y), opaque. */
    fun mix(x: Int, y: Int, t: Float): Int {
        fun m(p: Int, q: Int) = (p + (q - p) * t).toInt()
        return argb(255, m(r(x), r(y)), m(g(x), g(y)), m(b(x), b(y)))
    }
    fun withAlpha(c: Int, al: Int) = argb(al, r(c), g(c), b(c))
    fun lum(c: Int) = PlayerContrast.luminance(c)
    fun contrast(x: Int, y: Int) = PlayerContrast.contrast(lum(x), lum(y))

    /** Moves [fg] toward black or white until it reads at [target] on [bg]. */
    fun readable(fg: Int, bg: Int, target: Double = 4.5): Int {
        if (contrast(fg, bg) >= target) return fg
        val toward = if (lum(bg) > 0.4) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
        var t = 0.1f
        var c = fg
        while (t <= 1.0001f) { c = mix(fg, toward, t); if (contrast(c, bg) >= target) return c; t += 0.1f }
        return toward
    }

    /**
     * @param wall the wallpaper's main colour (null = none known: neutral)
     * @param accent the launcher's theme accent (white = Mono)
     * @param night dim night page (dims the theme; red only if [nightRed])
     */
    fun from(wall: Int?, accent: Int, night: Boolean = false, nightRed: Boolean = false): Pal {
        val base = wall ?: 0xFF2C2C2E.toInt()
        val light = !night && lum(base) > 0.55
        if (night) {
            val ink = if (nightRed) 0xFFB3392B.toInt() else readable(mix(base, 0xFFFFFFFF.toInt(), 0.35f), 0xFF000000.toInt(), 3.0)
            val dimInk = mix(ink, 0xFF000000.toInt(), 0.45f)
            return Pal(0xFF050505.toInt(), 0xFF000000.toInt(), 0xFF0B0B0B.toInt(), withAlpha(ink, 30),
                ink, dimInk, ink, 0xFF1A1A1A.toInt(), false)
        }
        return if (light) {
            val bgTop = mix(base, 0xFFFFFFFF.toInt(), 0.55f)
            val bgBottom = mix(base, 0xFFFFFFFF.toInt(), 0.35f)
            val card = mix(base, 0xFFFFFFFF.toInt(), 0.82f)
            val text = readable(mix(base, 0xFF000000.toInt(), 0.78f), card, 7.0)
            val muted = readable(mix(text, card, 0.35f), card, 4.5)
            val acc = readable(if (accent == 0xFFFFFFFF.toInt()) mix(base, 0xFF000000.toInt(), 0.5f) else accent, card, 3.0)
            Pal(bgTop, bgBottom, card, withAlpha(mix(base, 0xFF000000.toInt(), 0.4f), 40), text, muted, acc,
                mix(card, text, 0.12f), true)
        } else {
            val bgTop = mix(base, 0xFF000000.toInt(), 0.62f)
            val bgBottom = mix(base, 0xFF000000.toInt(), 0.84f)
            val card = mix(base, 0xFF000000.toInt(), 0.5f)
            val text = readable(mix(base, 0xFFFFFFFF.toInt(), 0.9f), card, 7.0)
            val muted = readable(mix(text, card, 0.35f), card, 4.5)
            val acc = readable(if (accent == 0xFFFFFFFF.toInt()) mix(base, 0xFFFFFFFF.toInt(), 0.55f) else accent, card, 3.0)
            Pal(bgTop, bgBottom, card, withAlpha(0xFFFFFFFF.toInt(), 26), text, muted, acc,
                mix(card, 0xFFFFFFFF.toInt(), 0.1f), false)
        }
    }
}
