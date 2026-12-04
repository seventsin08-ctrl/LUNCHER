package com.luncher.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DockGestureTest {
    @Test fun axisNeedsInwardAndOneAndAHalfTimesVertical() {
        assertEquals(DockGesture.Axis.UNDECIDED, DockGesture.decide(3f, 2f, 8f))
        assertEquals(DockGesture.Axis.INWARD, DockGesture.decide(20f, 10f, 8f))
        assertEquals(DockGesture.Axis.OTHER, DockGesture.decide(20f, 15f, 8f))   // too diagonal
        assertEquals(DockGesture.Axis.OTHER, DockGesture.decide(-20f, 0f, 8f))   // outward
        assertEquals(DockGesture.Axis.OTHER, DockGesture.decide(2f, 30f, 8f))    // vertical: the app/game keeps it
    }

    @Test fun commitAt32dpOrFling() {
        assertFalse(DockGesture.commits(31f, 0f))
        assertTrue(DockGesture.commits(32f, 0f))
        assertTrue(DockGesture.commits(12f, 700f))
        assertFalse(DockGesture.commits(12f, 300f))
        assertFalse(DockGesture.commits(2f, 2000f))   // a twitch is not a reveal
    }

    @Test fun elasticFollowIsBoundedAndContinuous() {
        assertEquals(20f, DockGesture.follow(20f), 0f)
        assertEquals(56f, DockGesture.follow(56f), 1e-4f)
        assertTrue(DockGesture.follow(500f) < 56f + 24f)
        assertTrue(DockGesture.follow(100f) > DockGesture.follow(80f))
    }

    @Test fun dockSwipeAndPanelWidth() {
        assertTrue(DockGesture.docks(40f, 5f, 0f))
        assertFalse(DockGesture.docks(40f, 40f, 0f))
        assertEquals(320f, DockGesture.panelWidthDp(800f), 0f)
        assertEquals(268f, DockGesture.panelWidthDp(300f), 0f)
        assertEquals(320f, DockGesture.panelWidthDp(400f), 0f)
        assertEquals(240f, DockGesture.panelWidthDp(272f), 0f)
    }
}
