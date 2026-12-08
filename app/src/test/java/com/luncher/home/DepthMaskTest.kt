package com.luncher.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DepthMaskTest {
    private fun img(w: Int, h: Int, f: (Int, Int) -> Int) = IntArray(w * h) { f(it % w, it / w) }

    @Test fun subjectOnPlainBackgroundIsInFront() {
        val w = 120; val h = 160
        // Black background, a grey "rock" in the middle (with a dark shadow side inside it).
        val px = img(w, h) { x, y ->
            val inRock = x in 35..85 && y in 50..110
            when { !inRock -> 0xFF050505.toInt(); x < 45 -> 0xFF202020.toInt(); else -> 0xFFB0B0B0.toInt() }
        }
        val r = DepthMask.estimate(px, w, h)
        assertTrue(r.subject)
        assertTrue("centre in front", r.alpha[80 * w + 60] > 200)
        assertTrue("corner behind", r.alpha[5 * w + 5] < 30)
        assertTrue(r.coverage in 0.05f..0.5f)
    }

    @Test fun edgesAreSoftNotJagged() {
        val w = 120; val h = 120
        val px = img(w, h) { x, y -> if (x in 30..90 && y in 30..90) 0xFFFFFFFF.toInt() else 0xFF000000.toInt() }
        val r = DepthMask.estimate(px, w, h)
        val row = (25..35).map { r.alpha[60 * w + it] }
        // Rises gradually across the border, never jumps straight from 0 to 255.
        assertTrue(row.zipWithNext().all { (a, b) -> b >= a - 2 })
        assertTrue(row.zipWithNext().all { (a, b) -> b - a < 200 })
    }

    @Test fun busyFullFramePhotoFallsBackToFloorDepth() {
        val w = 100; val h = 100
        var seed = 7
        val px = img(w, h) { _, _ -> seed = seed * 1103515245 + 12345; 0xFF000000.toInt() or (seed ushr 8 and 0xFFFFFF) }
        val r = DepthMask.estimate(px, w, h)
        assertFalse(r.subject)
        assertTrue(r.alpha[(h - 1) * w] > r.alpha[0])
        assertEquals(0, r.alpha[0])
    }
}

class SpatialMotionTest {
    @Test fun followIsSmoothAndFrameRateIndependent() {
        // 60 fps vs 120 fps over the same half second end up in the same place.
        var a = 0f; repeat(30) { a = SpatialMotion.follow(a, 1f, 1f / 60, 0.55f) }
        var b = 0f; repeat(60) { b = SpatialMotion.follow(b, 1f, 1f / 120, 0.55f) }
        assertEquals(a, b, 0.002f)
        assertTrue(a in 0.5f..0.99f)   // eased, never a jump
    }

    @Test fun silkierIsSlowerThanSnappy() {
        val snappy = SpatialMotion.follow(0f, 1f, 1f / 60, 0f)
        val silky = SpatialMotion.follow(0f, 1f, 1f / 60, 1f)
        assertTrue(snappy > silky)
        assertTrue(silky > 0f)
    }
}
