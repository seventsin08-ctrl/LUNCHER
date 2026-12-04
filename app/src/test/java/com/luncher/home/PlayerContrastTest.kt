package com.luncher.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerContrastTest {
    private val artAlpha = 110 / 255.0

    @Test fun luminanceOfWhiteAndBlack() {
        assertEquals(1.0, PlayerContrast.luminance(0xFFFFFFFF.toInt()), 1e-6)
        assertEquals(0.0, PlayerContrast.luminance(0xFF000000.toInt()), 1e-6)
    }

    @Test fun whiteArtGetsAStrongScrimThatMeetsAA() {
        val s = PlayerContrast.scrimFor(1.0, artAlpha)
        val bg = 1.0 * artAlpha * (1 - s)
        assertTrue(PlayerContrast.contrast(1.0, bg) >= 4.5 - 1e-9)
        assertTrue(s > 0.5)
    }

    @Test fun everyArtBrightnessReachesAA() {
        for (i in 0..20) {
            val lum = i / 20.0
            val s = PlayerContrast.scrimFor(lum, artAlpha)
            val bg = lum * artAlpha * (1 - s)
            assertTrue("lum=$lum", PlayerContrast.contrast(1.0, bg) >= 4.5 - 1e-9)
        }
    }

    @Test fun darkArtKeepsOnlyAFaintScrim() {
        assertEquals(0.12, PlayerContrast.scrimFor(0.05, artAlpha), 1e-9)
    }
}
