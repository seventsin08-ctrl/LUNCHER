package com.luncher.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** Over-apps island geometry (repair spec P0: the centre must not move while it opens/closes). */
class OverlayGeometryTest {
    private val screenW = 1080
    private val screenH = 2400
    private val density = 3f

    @Test fun centreDoesNotDependOnIslandSize() {
        val w = OverlayGeometry.renderWindowWidth(screenW)
        for (anchor in listOf(-120, 0, 37, 200)) {
            val c = OverlayGeometry.islandCenterX(screenW, w, anchor)
            assertEquals(screenW / 2f + anchor, c, 0.01f)
        }
        // Same window width before, during and after opening: zero centre error (≤ 1 dp required).
        val compact = OverlayGeometry.islandCenterX(screenW, w, 0)
        val open = OverlayGeometry.islandCenterX(screenW, w, 0)
        assertTrue(abs(compact - open) <= density)
    }

    @Test fun anchorClampKeepsTheOpenPanelOnScreen() {
        val panel = 1000
        val margin = 18
        val m = OverlayGeometry.maxAnchorX(screenW, panel, margin)
        assertEquals(22, m)
        assertEquals(22, OverlayGeometry.clampAnchorX(500, screenW, panel, margin))
        assertEquals(-22, OverlayGeometry.clampAnchorX(-500, screenW, panel, margin))
        assertEquals(10, OverlayGeometry.clampAnchorX(10, screenW, panel, margin))
        // A panel wider than the screen can't move at all.
        assertEquals(0, OverlayGeometry.clampAnchorX(300, screenW, 1200, margin))
        // Panel edges stay inside the screen for every clamped anchor.
        for (x in -600..600 step 50) {
            val a = OverlayGeometry.clampAnchorX(x, screenW, panel, margin)
            val c = OverlayGeometry.islandCenterX(screenW, screenW, a)
            assertTrue(c - panel / 2f >= 0f && c + panel / 2f <= screenW)
        }
    }

    @Test fun touchBoxMatchesVisibleBoundsWithSlop() {
        val island = OverlayGeometry.Box(400, 30, 680, 138)
        val t = OverlayGeometry.touchBox(island, 18, screenW, screenH)
        assertEquals(OverlayGeometry.Box(382, 12, 698, 156), t)
        assertEquals(island.centerX, t.centerX, 0.5f)
    }

    @Test fun touchBoxStaysOnScreen() {
        val t = OverlayGeometry.touchBox(OverlayGeometry.Box(-40, -10, 100, 50), 18, screenW, screenH)
        assertEquals(0, t.left); assertEquals(0, t.top)
        val r = OverlayGeometry.touchBox(OverlayGeometry.Box(1000, 2380, 1100, 2420), 18, screenW, screenH)
        assertEquals(screenW, r.right); assertEquals(screenH, r.bottom)
    }

    @Test fun unionCoversBothParts() {
        val u = OverlayGeometry.Box(10, 10, 50, 40).union(OverlayGeometry.Box(60, 5, 90, 30))
        assertEquals(OverlayGeometry.Box(10, 5, 90, 40), u)
    }

    @Test fun forwardOffsetMapsTouchWindowToRenderWindow() {
        val (ox, oy) = OverlayGeometry.forwardOffset(382, 12, 0, 0)
        // A tap at (10, 10) in the touch window is at (392, 22) in the full-width render window.
        assertEquals(392f, 10f + ox, 0f); assertEquals(22f, 10f + oy, 0f)
    }

    @Test fun privacyDotsGetTheirOwnSlot() {
        assertEquals(0, OverlayGeometry.privacySlotPx(false, false, density))
        assertEquals(30, OverlayGeometry.privacySlotPx(true, false, density))
        assertEquals(30, OverlayGeometry.privacySlotPx(false, true, density))
        assertEquals(57, OverlayGeometry.privacySlotPx(true, true, density))
    }
}
