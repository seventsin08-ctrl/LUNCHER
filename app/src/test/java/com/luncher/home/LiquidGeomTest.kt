package com.luncher.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The split/merge neck narrows continuously and only lets go near the end — no jumps. */
class LiquidGeomTest {
    @Test fun neckIsThickWhenJoinedAndGoneWhenApart() {
        assertEquals(0.8f, LiquidGeom.neck(0f), 1e-4f)
        assertEquals(0f, LiquidGeom.neck(LiquidGeom.DETACH), 1e-4f)
        assertEquals(0f, LiquidGeom.neck(1f), 1e-4f)
    }

    @Test fun neckNarrowsSmoothly() {
        var prev = LiquidGeom.neck(0f)
        var p = 0.01f
        while (p <= 1f) {
            val n = LiquidGeom.neck(p)
            assertTrue("never grows on the way out", n <= prev + 1e-6f)
            assertTrue("no sudden jump", prev - n < 0.06f)
            prev = n; p += 0.01f
        }
    }

    @Test fun easingStartsAndEndsInPlace() {
        assertEquals(0f, LiquidGeom.ease(0f), 1e-6f)
        assertEquals(1f, LiquidGeom.ease(1f), 1e-6f)
        assertEquals(0.5f, LiquidGeom.ease(0.5f), 1e-6f)
    }
}

class LiquidJoinTest {
    @Test fun joinSitsOnTheCircle() {
        // A point inset·r from the edge: (1-inset)²+h² = 1 on a unit circle.
        val h = LiquidGeom.joinHalf(1f, 0.3f)
        org.junit.Assert.assertEquals(1f, 0.7f * 0.7f + h * h, 1e-4f)
        org.junit.Assert.assertEquals(0f, LiquidGeom.joinHalf(1f, 0f), 1e-6f)
        org.junit.Assert.assertEquals(1f, LiquidGeom.joinHalf(1f, 1f), 1e-6f)
    }
}
