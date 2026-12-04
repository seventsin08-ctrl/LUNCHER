package com.luncher.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Partial swipe, fast swipe, cancel and direction reversal all end in the right state. */
class CollapseGestureTest {
    private val fling = 1000f

    @Test fun progressFollowsFingerAndIsBounded() {
        assertEquals(0f, CollapseGesture.progress(-50f, 200f), 0f)
        assertEquals(0.5f, CollapseGesture.progress(100f, 200f), 1e-6f)
        assertEquals(1f, CollapseGesture.progress(900f, 200f), 0f)
    }

    @Test fun shortSlowPullSpringsBack() = assertFalse(CollapseGesture.closes(0.2f, -100f, fling))

    @Test fun longPullCloses() = assertTrue(CollapseGesture.closes(0.6f, 0f, fling))

    @Test fun quickFlickCloses() = assertTrue(CollapseGesture.closes(0.1f, -2000f, fling))

    @Test fun reversingDownStaysOpen() = assertFalse(CollapseGesture.closes(0.8f, 900f, fling))

    @Test fun contentStaysReadable() {
        val (_, sy, a) = CollapseGesture.look(1f)
        assertTrue(sy >= 0.7f && a >= 0.5f)
        assertEquals(Triple(1f, 1f, 1f), CollapseGesture.look(0f))
    }
}
