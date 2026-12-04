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
}

/**
 * Draws the stretching "bridge" of island material between the island's right end and the bubble.
 * It never takes touches and draws nothing once the two are apart.
 */
class LiquidBridgeView(ctx: Context) : View(ctx) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private var x1 = 0f; private var r1 = 0f
    private var x2 = 0f; private var r2 = 0f
    private var cy = 0f; private var neck = 0f

    init { isClickable = false; isFocusable = false; importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }

    /** [islandRight]: the island's right edge; [bubbleCx]: the bubble's centre; all in this view's pixels. */
    fun set(islandRight: Float, islandR: Float, bubbleCx: Float, bubbleR: Float, centerY: Float, p: Float, color: Int) {
        x1 = islandRight; r1 = islandR; x2 = bubbleCx; r2 = bubbleR; cy = centerY
        neck = LiquidGeom.neck(p) * minOf(islandR, bubbleR)
        paint.color = color
        invalidate()
    }

    fun clear() { if (neck != 0f) { neck = 0f; invalidate() } }

    override fun onTouchEvent(event: android.view.MotionEvent?) = false

    override fun onDraw(c: Canvas) {
        if (neck < 0.75f * resources.displayMetrics.density || r1 <= 0f || r2 <= 0f) return
        // From the island's shoulder to the bubble's middle; the curve pinches in to the neck between them.
        val ax = x1 - r1 * 0.5f
        val bx = x2
        val mid = (ax + bx) / 2f
        val ta = r1 * 0.86f; val tb = r2 * 0.86f
        path.reset()
        path.moveTo(ax, cy - ta)
        path.cubicTo(mid, cy - ta, mid, cy - neck, mid, cy - neck)
        path.cubicTo(mid, cy - neck, mid, cy - tb, bx, cy - tb)
        path.lineTo(bx, cy + tb)
        path.cubicTo(mid, cy + tb, mid, cy + neck, mid, cy + neck)
        path.cubicTo(mid, cy + neck, mid, cy + ta, ax, cy + ta)
        path.close()
        c.drawPath(path, paint)
    }
}
