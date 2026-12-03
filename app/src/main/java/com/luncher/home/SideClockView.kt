package com.luncher.home

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.View
import java.util.Calendar
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** A tiny analog clock face for the island's side bubble. Redraws once a second while on screen. */
class SideClockView(ctx: Context) : View(ctx) {
    private val d = ctx.resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    private val tick = object : Runnable { override fun run() { invalidate(); if (isAttachedToWindow) postDelayed(this, 1000L) } }
    override fun onAttachedToWindow() { super.onAttachedToWindow(); post(tick) }
    override fun onDetachedFromWindow() { removeCallbacks(tick); super.onDetachedFromWindow() }

    override fun onDraw(c: Canvas) {
        val cx = width / 2f; val cy = height / 2f
        val r = min(width, height) * 0.36f
        p.style = Paint.Style.FILL; p.color = Color.WHITE
        c.drawCircle(cx, cy, r, p)
        p.color = 0xFF8E8E93.toInt()
        for (i in 0 until 12) {
            val a = Math.toRadians(i * 30.0)
            c.drawCircle(cx + (r * 0.82f * sin(a)).toFloat(), cy - (r * 0.82f * cos(a)).toFloat(), d * 0.55f, p)
        }
        val now = Calendar.getInstance()
        val s = now.get(Calendar.SECOND); val m = now.get(Calendar.MINUTE) + s / 60f; val h = now.get(Calendar.HOUR) + m / 60f
        fun hand(deg: Double, len: Float, w: Float, col: Int) {
            p.style = Paint.Style.STROKE; p.strokeWidth = w; p.color = col
            val a = Math.toRadians(deg)
            c.drawLine(cx, cy, cx + (len * sin(a)).toFloat(), cy - (len * cos(a)).toFloat(), p)
        }
        hand(h * 30.0, r * 0.5f, d * 1.8f, Color.BLACK)
        hand(m * 6.0, r * 0.75f, d * 1.4f, Color.BLACK)
        hand(s * 6.0, r * 0.8f, d * 0.7f, 0xFFFF9500.toInt())
        p.style = Paint.Style.FILL; p.color = 0xFFFF9500.toInt(); c.drawCircle(cx, cy, d * 1.1f, p)
    }
}
