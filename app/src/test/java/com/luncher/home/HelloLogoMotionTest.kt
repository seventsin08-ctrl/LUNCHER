package com.luncher.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Timing of the Logo Motion hello, matched to the reference clip. */
class HelloLogoMotionTest {
    @Test fun leafOrbitsOneAndAQuarterTurnsFromTheRight() {
        assertEquals(0f, HelloLogoMotion.orbitAngle(1.0f), 0.001f)     // waiting at the right
        assertEquals(0f, HelloLogoMotion.orbitAngle(1.9f), 0.001f)
        assertEquals(-450f, HelloLogoMotion.orbitAngle(3.45f), 0.001f) // ends on top
        // Always moving the same way (up and over), never backwards.
        var last = 1f
        for (i in 0..60) { val a = HelloLogoMotion.orbitAngle(1.9f + i * 0.026f); assertTrue(a <= last + 0.001f); last = a }
    }

    @Test fun biteOpensThenHealsSoTheMarkEndsWhole() {
        assertEquals(0f, HelloLogoMotion.biteRadius(1.6f), 0.001f)
        assertTrue(HelloLogoMotion.biteRadius(1.85f) > 14f)
        assertEquals(0f, HelloLogoMotion.biteRadius(2.4f), 0.001f)
        assertEquals(0f, HelloLogoMotion.biteRadius(HelloLogoMotion.TOTAL), 0.001f)
    }

    @Test fun easingStaysInRange() {
        for (i in 0..20) { val x = i / 20f
            assertTrue(HelloLogoMotion.easeInOut(x) in 0f..1f); assertTrue(HelloLogoMotion.easeOut(x) in 0f..1f) }
        assertEquals(0.5f, HelloLogoMotion.seg(1.5f, 1f, 2f), 0.001f)
    }
}
