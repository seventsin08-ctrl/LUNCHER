package com.luncher.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The island's placement maths, shared by the Home Screen and the Settings previews. */
class IslandGeometryTest {
    // vivo Y31d: 720 × 1570, density 2.0 (320 dpi), 48 px status bar.
    private val d = 2f
    private val w = 720
    private val status = 48

    private fun place(cam: FloatArray?, onCam: Boolean = true, placement: String = "below",
                      x: Int = 0, nudge: Int = 0, cdx: Int = 0, cdy: Int = 0, scale: Int = 100) =
        IslandGeometry.place(d, w, status, if (cam != null) status else 0, cam, placement, onCam, x, nudge, cdx, cdy, scale)

    @Test fun cameraSitsInTheMiddleOfThePill() {
        val s = place(floatArrayOf(360f, 24f))
        assertTrue(s.onCamera)
        // pill 72 px tall, centred on y = 24 → top = -12, clamped to 2 dp = 4 px
        assertEquals(4, s.top)
        assertEquals(0f, s.offsetX, 0.01f)
    }

    @Test fun cameraLowerDownIsCentredExactly() {
        val s = place(floatArrayOf(360f, 60f))
        assertEquals(60 - 36, s.top)
    }

    @Test fun offCentreCameraMovesTheIslandSideways() {
        val s = place(floatArrayOf(400f, 60f))
        assertEquals(40f, s.offsetX, 0.01f)
    }

    @Test fun cameraOffsetsAreAddedInDp() {
        val s = place(floatArrayOf(360f, 60f), cdx = 10, cdy = 5)
        assertEquals(20f, s.offsetX, 0.01f)
        assertEquals(24 + 10, s.top)
    }

    @Test fun cameraModeIgnoresTheFreePosition() {
        val a = place(floatArrayOf(360f, 60f), x = 50, nudge = 80)
        val b = place(floatArrayOf(360f, 60f))
        assertEquals(b, a)
    }

    @Test fun withoutACameraTheFreePositionIsUsed() {
        val s = place(null, x = 10, nudge = 20)
        assertFalse(s.onCamera)
        assertEquals(status + 8 + 40, s.top)
        assertEquals(20f, s.offsetX, 0.01f)
    }

    @Test fun cameraModeOffUsesFreePosition() {
        val s = place(floatArrayOf(360f, 24f), onCam = false, x = -5)
        assertFalse(s.onCamera)
        assertEquals(-10f, s.offsetX, 0.01f)
    }

    @Test fun nudgeIsLimitedToItsRange() {
        // -400 is clamped to -20 dp: 48 + 8 - 40 = 16 px.
        val s = place(null, nudge = -400)
        assertEquals(16, s.top)
    }

    @Test fun neverAboveTheTopEdge() {
        val s = place(floatArrayOf(360f, 10f), cdy = -40)
        assertEquals(4, s.top)
    }

    @Test fun scaleChangesTheCentring() {
        val s = place(floatArrayOf(360f, 100f), scale = 120)
        // 72 px × 1.2 = 86 px tall → top = 100 - 43
        assertEquals(57, s.top)
    }

    @Test fun aHugeSidewaysValueStillStaysOnScreen() {
        // The old bug saved ~180 dp; the resting pill must still fit inside 720 px with 8 px to spare.
        val pillPx = IslandGeometry.PILL_W_DP * 2f
        val s = place(null, x = 180)
        assertEquals((720 - pillPx) / 2f - 8f, s.offsetX, 0.5f)
        val c = place(floatArrayOf(360f, 60f), cdx = 999)
        assertEquals((720 - pillPx) / 2f - 8f, c.offsetX, 0.5f)
    }

    @Test fun landscapeWidthGivesMoreRoom() {
        val s = IslandGeometry.place(d, 1570, 0, 0, null as FloatArray?, "statusbar", true, 150, 0, 0, 0, 100)
        assertEquals(300f, s.offsetX, 0.01f)
    }

    @Test fun roundIslandIsCentredOnTheCamera() {
        // A 36 × 36 dp lens and a 46 dp Gilbert orb both put the camera in their middle.
        val lens = IslandGeometry.place(d, w, status, status, floatArrayOf(360f, 80f), "below", true, 0, 0, 0, 0, 100, 36, 36)
        assertEquals(80 - 36, lens.top)
        val orb = IslandGeometry.place(d, w, status, status, floatArrayOf(360f, 80f), "below", true, 0, 0, 0, 0, 100, 46, 46)
        assertEquals(80 - 46, orb.top)
    }
}
