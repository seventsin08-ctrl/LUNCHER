package com.luncher.home

import org.junit.Assert.assertTrue
import org.junit.Test

class IslandMaterialTest {
    private fun sat(c: Int): Float {
        val r = (c shr 16) and 0xFF; val g = (c shr 8) and 0xFF; val b = c and 0xFF
        val mx = maxOf(r, g, b); val mn = minOf(r, g, b)
        return if (mx == 0) 0f else (mx - mn) / mx.toFloat()
    }
    private fun chroma(c: Int): Int {
        val r = (c shr 16) and 0xFF; val g = (c shr 8) and 0xFF; val b = c and 0xFF
        return maxOf(r, g, b) - minOf(r, g, b)
    }

    @Test fun vividPinkArtStaysASmallAccent() {
        val pink = 0xFFE0218A.toInt()
        val s = IslandMaterial.surface(0xFFFFFFFF.toInt(), pink)
        // Only a hint of the colour: small chroma, nothing like the pink capsule.
        assertTrue("chroma ${chroma(s)}", chroma(s) <= 30)
        assertTrue(StandbyPalette.contrast(0xFFFFFFFF.toInt(), s) >= 7.0)
    }

    @Test fun warmThemeTintsTheSurfaceGently() {
        val amber = 0xFFE8A65A.toInt()
        val s = IslandMaterial.surface(amber, null)
        val r = (s shr 16) and 0xFF; val b = s and 0xFF
        assertTrue("warm: r=$r b=$b", r > b)
        assertTrue(StandbyPalette.contrast(0xFFFFFFFF.toInt(), s) >= 7.0)
    }

    @Test fun monoWithoutArtIsTheNeutral() {
        assertTrue(IslandMaterial.surface(0xFFFFFFFF.toInt(), null) == IslandMaterial.NEUTRAL)
        assertTrue(sat(IslandMaterial.lensTint(0xFFFFFFFF.toInt())) < 0.1f)
    }
}

class SideShadowTest {
    @Test fun runningTimerHidesTheTimerShortcut() {
        assertTrue(IslandPriority.shadowedBy("timer", listOf("music" to true, "timer" to false)))
        assertTrue(IslandPriority.shadowedBy("timer", listOf("ongoing:clock:abc" to false)))
    }
    @Test fun otherShortcutsStay() {
        assertTrue(!IslandPriority.shadowedBy("date", listOf("timer" to false)))
        assertTrue(!IslandPriority.shadowedBy("timer", listOf("music" to true)))
    }
}
