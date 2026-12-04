package com.luncher.home

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View

/**
 * The red notification badge on the round island, drawn like an iPhone app badge: it sits on the
 * island's top-right edge and pokes out past it. It is its own view on top of the island (not
 * inside it), so the island's round clipping can't chop it.
 */
class IslandBadge(ctx: Context) : View(ctx) {
    private val d = ctx.resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFF3B30.toInt() }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = Color.BLACK }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE; textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
    }
    private val r = RectF()

    var count = 0
        set(v) {
            val old = field
            field = v.coerceAtLeast(0)
            if (old == field) return
            requestLayout(); invalidate()
            // Pops in when it first appears, and gives a small bump when the number changes.
            if (Motion.scale > 0f && field > 0) {
                if (old == 0) Motion.scaleTo(this, 1f, Motion.BOUNCY, start = 0.2f)
                else Motion.scaleTo(this, 1f, Motion.BOUNCY, start = 1.25f)
            }
        }

    fun label() = if (count > 9) "9+" else "$count"

    override fun onMeasure(wm: Int, hm: Int) {
        val h = (18 * d).toInt()
        text.textSize = 11f * d
        // One digit: a circle. "9+": a short capsule, like iOS.
        val w = maxOf(h, (text.measureText(label()) + 10 * d).toInt())
        setMeasuredDimension(w, h)
    }

    override fun onDraw(c: Canvas) {
        if (count <= 0) return
        val sw = 1.5f * d
        ring.strokeWidth = sw
        r.set(sw / 2, sw / 2, width - sw / 2, height - sw / 2)
        val rad = r.height() / 2
        c.drawRoundRect(r, rad, rad, fill)
        // A thin black ring separates it from the island and whatever is behind.
        c.drawRoundRect(r, rad, rad, ring)
        c.drawText(label(), width / 2f, height / 2f - (text.descent() + text.ascent()) / 2, text)
    }
}
