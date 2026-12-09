package com.luncher.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class IslandAccentTest {
    private fun maxCh(c: Int) = maxOf((c shr 16) and 0xFF, (c shr 8) and 0xFF, c and 0xFF)

    @Test fun brightColoursAreKeptButMadeOpaque() {
        assertEquals(0xFFFF9F0A.toInt(), IslandAccent.readable(0xFFFF9F0A.toInt()))
        assertEquals(0xFF0A84FF.toInt(), IslandAccent.readable(0x800A84FF.toInt()))
    }

    @Test fun darkColoursAreLiftedKeepingTheirHue() {
        val r = IslandAccent.readable(0xFF200010.toInt())   // very dark magenta
        assertTrue(maxCh(r) >= 158)
        assertTrue(((r shr 16) and 0xFF) > (r and 0xFF))      // still red-leaning
        assertEquals(0, (r shr 8) and 0xFF)
        assertTrue(maxCh(IslandAccent.readable(0xFF000000.toInt())) >= 158)   // black becomes grey, not invisible
    }

    @Test fun alphaAndHex() {
        assertEquals(0x3DFF9F0A, IslandAccent.withAlpha(0xFFFF9F0A.toInt(), 0x3D))
        assertEquals("#FF9F0A", IslandAccent.hex(0xFFFF9F0A.toInt()))
    }
}
