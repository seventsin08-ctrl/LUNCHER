package com.luncher.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GlassOrbMotionTest {
    @Test fun swayLoopsSeamlessly() {
        val l = GlassOrbMotion.LOOP_S
        for (t in listOf(0f, 0.3f, 1.1f)) {
            assertEquals(GlassOrbMotion.yaw(t), GlassOrbMotion.yaw(t + l), 1e-4f)
            assertEquals(GlassOrbMotion.roll(t), GlassOrbMotion.roll(t + l), 1e-4f)
        }
    }

    @Test fun finaleGrowsThenDisappears() {
        assertEquals(1f, GlassOrbMotion.finaleScale(0f), 1e-6f)
        assertEquals(1f, GlassOrbMotion.finaleAlpha(0f), 1e-6f)
        assertEquals(0f, GlassOrbMotion.finaleAlpha(1f), 1e-6f)
        assertEquals(0f, GlassOrbMotion.ringAlpha(1f), 1e-6f)
        var prevS = 0f; var prevA = 2f
        for (i in 0..20) {
            val p = i / 20f
            val s = GlassOrbMotion.finaleScale(p); val a = GlassOrbMotion.finaleAlpha(p)
            assertTrue(s >= prevS && a <= prevA); prevS = s; prevA = a
        }
    }
}
