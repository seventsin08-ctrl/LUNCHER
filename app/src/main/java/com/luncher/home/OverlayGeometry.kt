package com.luncher.home

import kotlin.math.roundToInt

/**
 * Pure geometry for the over-apps Dynamic Island (no Android types, so it is unit-tested).
 *
 * The island over apps lives in a window whose width never changes. With a fixed width and
 * TOP|CENTER_HORIZONTAL gravity the island's centre is `screenW / 2 + anchorX` whatever the
 * island's own size is, so opening or closing it can't shift it sideways. (The old window was
 * WRAP_CONTENT: every size change resized and re-centred the window a frame out of step with the
 * drawing, which showed as a jump right on open and left on close.)
 */
object OverlayGeometry {
    /** Screen-space rectangle in px (left, top, right, bottom). */
    data class Box(val left: Int, val top: Int, val right: Int, val bottom: Int) {
        val width get() = right - left
        val height get() = bottom - top
        val centerX get() = (left + right) / 2f
        fun union(o: Box) = Box(minOf(left, o.left), minOf(top, o.top), maxOf(right, o.right), maxOf(bottom, o.bottom))
    }

    /** The render window is always the full screen width (it never takes touches itself). */
    fun renderWindowWidth(screenW: Int): Int = screenW.coerceAtLeast(1)

    /** Where the island's centre lands on screen for a centred window moved by [anchorX]. */
    fun islandCenterX(screenW: Int, windowW: Int, anchorX: Int): Float {
        val windowLeft = (screenW - windowW) / 2f + anchorX
        return windowLeft + windowW / 2f
    }

    /**
     * How far the anchor may sit from the centre so that a panel [panelW] wide still fits on
     * screen with [marginPx] to spare. Clamping the anchor once (after a drag), instead of sliding
     * the window whenever the island changes size, keeps the centre still while it opens and closes.
     */
    fun maxAnchorX(screenW: Int, panelW: Int, marginPx: Int): Int =
        ((screenW - panelW) / 2 - marginPx).coerceAtLeast(0)

    fun clampAnchorX(x: Int, screenW: Int, panelW: Int, marginPx: Int): Int {
        val m = maxAnchorX(screenW, panelW, marginPx)
        return x.coerceIn(-m, m)
    }

    /** The touch area: exactly the island's on-screen bounds plus a small slop, kept on screen. */
    fun touchBox(island: Box, slopPx: Int, screenW: Int, screenH: Int): Box {
        val l = (island.left - slopPx).coerceAtLeast(0)
        val t = (island.top - slopPx).coerceAtLeast(0)
        val r = (island.right + slopPx).coerceAtMost(screenW).coerceAtLeast(l + 1)
        val b = (island.bottom + slopPx).coerceAtMost(screenH).coerceAtLeast(t + 1)
        return Box(l, t, r, b)
    }

    /** Converts an event position in the touch window to the render window's coordinates. */
    fun forwardOffset(touchWindowLeft: Int, touchWindowTop: Int, renderLeft: Int, renderTop: Int): Pair<Float, Float> =
        (touchWindowLeft - renderLeft).toFloat() to (touchWindowTop - renderTop).toFloat()

    /**
     * Room kept at the right end of the small island for the mic (orange) and camera (green)
     * dots, so they never sit on a count or label. 0 when neither is on.
     */
    fun privacySlotPx(mic: Boolean, cam: Boolean, density: Float): Int {
        if (!mic && !cam) return 0
        val one = (10 * density).roundToInt()
        val two = if (mic && cam) (9 * density).roundToInt() else 0
        return one + two
    }
}
