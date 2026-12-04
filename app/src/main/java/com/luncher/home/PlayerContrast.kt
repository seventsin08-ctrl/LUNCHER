package com.luncher.home

import kotlin.math.pow

/**
 * Keeps the open music player readable over any album art. The blurred art glows behind the
 * player; a dark scrim on top is made just strong enough that white text stays at about 4.5:1
 * contrast (WCAG AA for normal text) even over the brightest part of a bright cover.
 * Pure maths (no Android types) so it is unit-tested.
 */
object PlayerContrast {
    /** sRGB channel (0..255) to linear light. */
    fun linear(c: Int): Double {
        val s = c / 255.0
        return if (s <= 0.04045) s / 12.92 else ((s + 0.055) / 1.055).pow(2.4)
    }

    /** WCAG relative luminance of an ARGB colour (alpha ignored). */
    fun luminance(argb: Int): Double =
        0.2126 * linear((argb shr 16) and 0xFF) + 0.7152 * linear((argb shr 8) and 0xFF) + 0.0722 * linear(argb and 0xFF)

    fun contrast(l1: Double, l2: Double): Double {
        val hi = maxOf(l1, l2); val lo = minOf(l1, l2)
        return (hi + 0.05) / (lo + 0.05)
    }

    /**
     * Opacity (0..1) of a black scrim so that white text over art of luminance [artLum], drawn at
     * [artAlpha] over a black island, reaches [target] contrast. Linear-light compositing.
     */
    fun scrimFor(artLum: Double, artAlpha: Double, target: Double = 4.5, floor: Double = 0.12): Double {
        // Brightest background allowed for white text: (1 + 0.05) / target - 0.05.
        val maxBg = (1.05 / target - 0.05).coerceAtLeast(0.0)
        val bg = artLum * artAlpha
        if (bg <= maxBg) return floor
        return (1.0 - maxBg / bg).coerceIn(floor, 0.85)
    }
}
