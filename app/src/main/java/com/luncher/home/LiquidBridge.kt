package com.luncher.home

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.view.View

/**
 * Shape maths for the liquid split / merge between the island and its side bubble (pure, unit-tested).
 * p = 0: the bubble sits against the island's end, joined by a thick neck. p = 1: it has settled at
 * its own spot, fully separate. The neck narrows smoothly and lets go a little before p = 1.
 */
object LiquidGeom {
    /** Where the neck lets go (as a fraction of the way out). */
    const val DETACH = 0.78f

    /** Neck thickness as a fraction of the smaller radius: 0.8 joined → 0 detached. */
    fun neck(p: Float): Float {
        val k = (1f - p.coerceIn(0f, 1f) / DETACH).coerceIn(0f, 1f)
        return 0.8f * Math.pow(k.toDouble(), 0.8).toFloat()
    }

    /** Smooth in/out easing for position, so it starts and settles gently (no rubber bounce). */
    fun ease(p: Float): Float { val t = p.coerceIn(0f, 1f); return t * t * (3f - 2f * t) }

    fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t

    /**
     * Half-height of a circle of radius [r] at a point [inset]·r in from its outer edge — where the neck
     * joins each lobe, so the neck meets the island's end and the bubble exactly on their outlines.
     */
    fun joinHalf(r: Float, inset: Float): Float {
        val d = 1f - inset.coerceIn(0f, 1f)
        return r * kotlin.math.sqrt((1f - d * d).coerceAtLeast(0f))
    }

    /** How far into each lobe the neck starts: the island's end (clear of its content) and the bubble. */
    const val ISLAND_INSET = 0.3f
    const val BUBBLE_INSET = 0.4f
}


/**
 * The connected part of the liquid split/merge, drawn ON TOP of the island and the bubble: one filled
 * neck in the island's own colour that covers the seam where the two outlines would cross, plus one
 * rim along its top and bottom edge. So while they're joined it reads as one shape with one outline
 * (not a bridge painted under two bordered pills). Draws nothing once they're apart; never takes touches.
 */
class LiquidBridgeView(ctx: Context) : View(ctx) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val path = Path()
    private val edge = Path()
    private var x1 = 0f; private var r1 = 0f
    private var x2 = 0f; private var r2 = 0f
    private var cy = 0f; private var neck = 0f

    init { isClickable = false; isFocusable = false; importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }

    /** [islandRight]: the island's right edge; [bubbleCx]: the bubble's centre; all in this view's pixels. */
    fun set(islandRight: Float, islandR: Float, bubbleCx: Float, bubbleR: Float, centerY: Float, p: Float, color: Int, rimColor: Int = 0x26FFFFFF) {
        x1 = islandRight; r1 = islandR; x2 = bubbleCx; r2 = bubbleR; cy = centerY
        neck = LiquidGeom.neck(p) * minOf(islandR, bubbleR)
        paint.color = color or (0xFF shl 24)
        rim.color = rimColor
        rim.strokeWidth = maxOf(1f, resources.displayMetrics.density * 0.9f)
        invalidate()
    }

    fun clear() { if (neck != 0f) { neck = 0f; invalidate() } }

    override fun onTouchEvent(event: android.view.MotionEvent?) = false

    override fun onDraw(c: Canvas) {
        if (neck < 0.75f * resources.displayMetrics.density || r1 <= 0f || r2 <= 0f) return
        // Join points: a little inside the island's round end and the bubble's left side, exactly on
        // their outlines, so the neck's fill hides the two rims where they would cross.
        val ax = x1 - r1 * LiquidGeom.ISLAND_INSET
        val bx = x2 - r2 * (1f - LiquidGeom.BUBBLE_INSET)
        if (bx <= ax + 1f) return   // still overlapping: the two shapes already touch
        val ha = LiquidGeom.joinHalf(r1, LiquidGeom.ISLAND_INSET)
        val hb = LiquidGeom.joinHalf(r2, LiquidGeom.BUBBLE_INSET)
        val n = minOf(neck, ha, hb)
        val mid = (ax + bx) / 2f
        val k = (bx - ax) * 0.32f
        path.reset(); edge.reset()
        // Top edge: leaves the island, pinches to the neck, swells into the bubble (tangent cubics).
        path.moveTo(ax, cy - ha)
        path.cubicTo(ax + k, cy - ha, mid - k, cy - n, mid, cy - n)
        path.cubicTo(mid + k, cy - n, bx - k, cy - hb, bx, cy - hb)
        edge.addPath(path)
        path.lineTo(bx, cy + hb)
        path.cubicTo(bx - k, cy + hb, mid + k, cy + n, mid, cy + n)
        path.cubicTo(mid - k, cy + n, ax + k, cy + ha, ax, cy + ha)
        path.close()
        c.drawPath(path, paint)
        // The one outline: along the neck's top and bottom.
        edge.moveTo(ax, cy + ha)
        edge.cubicTo(ax + k, cy + ha, mid - k, cy + n, mid, cy + n)
        edge.cubicTo(mid + k, cy + n, bx - k, cy + hb, bx, cy + hb)
        c.drawPath(edge, rim)
    }
}
