package com.luncher.home

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** StandBy follows the theme and stays readable on warm, cool, light, dark and Mono wallpapers. */
class StandbyPaletteTest {
    private val walls = mapOf(
        "warm" to 0xFF8B5A3C.toInt(), "cool" to 0xFF1E3A5F.toInt(), "pale green" to 0xFFD8E8D8.toInt(),
        "black" to 0xFF000000.toInt(), "white" to 0xFFFFFFFF.toInt(), "none" to null
    )
    private val accents = listOf(0xFFFFFFFF.toInt(), 0xFF0A84FF.toInt(), 0xFFFF9F0A.toInt(), 0xFF30D158.toInt())

    @Test fun textAndMutedAreReadableOnCards() {
        for ((name, w) in walls) for (acc in accents) {
            val p = StandbyPalette.from(w, acc)
            assertTrue("$name text", StandbyPalette.contrast(p.text, p.card) >= 4.5)
            assertTrue("$name muted", StandbyPalette.contrast(p.muted, p.card) >= 4.5)
            assertTrue("$name accent", StandbyPalette.contrast(p.accent, p.card) >= 3.0 - 1e-9)
        }
    }

    @Test fun paleWallpaperGivesLightStandbyAndDarkGivesDark() {
        assertTrue(StandbyPalette.from(0xFFD8E8D8.toInt(), 0xFFFFFFFF.toInt()).light)
        assertFalse(StandbyPalette.from(0xFF1E3A5F.toInt(), 0xFFFFFFFF.toInt()).light)
    }

    @Test fun nightIsDimAndRedOnlyWhenChosen() {
        val dim = StandbyPalette.from(0xFF1E3A5F.toInt(), 0xFF0A84FF.toInt(), night = true)
        val red = StandbyPalette.from(0xFF1E3A5F.toInt(), 0xFF0A84FF.toInt(), night = true, nightRed = true)
        assertTrue(StandbyPalette.lum(dim.bgTop) < 0.01)
        // Default night keeps the theme's hue (not red); red only when picked.
        val r = (red.text shr 16) and 0xFF; val g = (red.text shr 8) and 0xFF
        assertTrue(r > g * 2)
        val dr = (dim.text shr 16) and 0xFF; val db = dim.text and 0xFF
        assertTrue(db >= dr)
    }
}
