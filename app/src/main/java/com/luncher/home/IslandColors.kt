package com.luncher.home

import android.graphics.Bitmap
import android.graphics.Color

/** Accent colours for the island taken from album artwork (the most vivid colour, kept bright). */
object IslandColors {
    private var lastArt: Bitmap? = null
    private var lastColor = 0

    fun fromArt(art: Bitmap?, fallback: Int): Int {
        if (art == null || art.isRecycled) return fallback
        if (art === lastArt) return lastColor
        val c = runCatching { vivid(Bitmap.createScaledBitmap(art, 16, 16, true), fallback) }.getOrDefault(fallback)
        lastArt = art; lastColor = c
        return c
    }

    /** Picks the most saturated, reasonably bright pixel and lifts it so it reads on black. */
    private fun vivid(b: Bitmap, fallback: Int): Int {
        val hsv = FloatArray(3)
        var best = fallback; var score = 0f
        for (x in 0 until b.width) for (y in 0 until b.height) {
            Color.colorToHSV(b.getPixel(x, y), hsv)
            val s = hsv[1] * (0.35f + hsv[2])
            if (s > score && hsv[2] > 0.25f) { score = s; best = b.getPixel(x, y) }
        }
        if (score < 0.15f) return fallback          // grey / black artwork: keep the default colour
        Color.colorToHSV(best, hsv)
        hsv[1] = hsv[1].coerceAtLeast(0.5f); hsv[2] = hsv[2].coerceIn(0.75f, 1f)
        return Color.HSVToColor(hsv)
    }
}
