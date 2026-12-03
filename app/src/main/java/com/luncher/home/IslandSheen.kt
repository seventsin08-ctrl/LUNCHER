package com.luncher.home

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.graphics.drawable.Drawable

/**
 * Drawn on top of the island:
 *  - Lens style: the small round liquid-glass look (a soft top highlight and a faint rainbow
 *    refraction along the bottom rim), so the camera shows through a glass bubble.
 *  - Privacy dots, like iPhone: orange while any app uses the microphone, green while any app
 *    uses a camera. Both come from Android's own public signals (see PrivacyWatch).
 */
class IslandSheen(private val density: Float) : Drawable() {
    var lens = false
    /** iPhone Air glass orb: dark glass core, bright glossy bottom and a rainbow light streak. */
    var air = false
    /** 0..1 sweep of the rainbow streak (animated briefly whenever the island changes). */
    var phase = 0.5f
    private val streak = Paint(Paint.ANTI_ALIAS_FLAG)
    var mic = false
    var cam = false

    private val hi = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG)
    private val r = RectF()

    override fun draw(c: Canvas) {
        val b = bounds
        if (b.isEmpty) return
        val w = b.width().toFloat(); val h = b.height().toFloat()
        val rad = h / 2f
        // The glass shine and rainbow rim belong to the small lens / pill only — never on the open
        // player or any big panel (there it drew a stray oval over the music player).
        if (lens && h <= 64f * density) {
            // Top highlight: a soft white sheen over the upper half.
            r.set(b.left + w * 0.12f, b.top + h * 0.06f, b.right - w * 0.12f, b.top + h * 0.5f)
            hi.shader = LinearGradient(0f, r.top, 0f, r.bottom, Color.argb(70, 255, 255, 255), Color.TRANSPARENT, Shader.TileMode.CLAMP)
            c.drawRoundRect(r, r.height() / 2f, r.height() / 2f, hi)
            // Rainbow refraction along the rim, strongest at the bottom.
            rim.strokeWidth = maxOf(1f, 1.4f * density)
            rim.shader = SweepGradient(b.exactCenterX(), b.exactCenterY(),
                intArrayOf(Color.argb(30, 255, 255, 255), Color.argb(150, 255, 80, 80), Color.argb(150, 255, 210, 60),
                    Color.argb(150, 80, 220, 255), Color.argb(150, 190, 110, 255), Color.argb(30, 255, 255, 255), Color.argb(30, 255, 255, 255)),
                floatArrayOf(0f, 0.12f, 0.22f, 0.32f, 0.42f, 0.55f, 1f))
            val i = rim.strokeWidth / 2f
            r.set(b.left + i, b.top + i, b.right - i, b.bottom - i)
            c.drawRoundRect(r, rad - i, rad - i, rim)
        }
        if (air && h <= 64f * density) drawAir(c, w, h)
        // Privacy dots sit inside the right end of the small island (not on open panels).
        if (h > 64f * density) return
        val d = 3.2f * density
        var x = b.right - rad * 0.55f - d
        val y = b.exactCenterY()
        if (w < 3 * h) {
            // Small round island: the dots go at the top-right edge instead of covering the camera.
            x = b.right - d * 1.2f
        }
        if (cam) { dot.color = 0xFF30D158.toInt(); c.drawCircle(x, if (w < 3 * h) b.top + d * 1.4f else y, d, dot); x -= d * 2.8f }
        if (mic) { dot.color = 0xFFFF9F0A.toInt(); c.drawCircle(x, if (w < 3 * h) b.top + d * 1.4f else y, d, dot) }
    }

    private fun drawAir(c: Canvas, w: Float, h: Float) {
        val b = bounds
        val rad = h / 2f
        // Soft white glow along the bottom: the light passing through the glass.
        r.set(b.left + w * 0.08f, b.top + h * 0.55f, b.right - w * 0.08f, b.bottom - h * 0.04f)
        hi.shader = LinearGradient(0f, r.top, 0f, r.bottom, Color.TRANSPARENT, Color.argb(120, 255, 255, 255), Shader.TileMode.CLAMP)
        c.drawRoundRect(r, r.height() / 2f, r.height() / 2f, hi)
        // The rainbow streak across the middle; it slides a little with the phase.
        val cy = b.top + h * 0.6f
        val span = w * 0.62f
        val cx = b.exactCenterX() + (phase - 0.5f) * w * 0.18f
        val left = cx - span / 2f; val right = cx + span / 2f
        streak.shader = LinearGradient(left, 0f, right, 0f,
            intArrayOf(Color.TRANSPARENT, Color.argb(200, 255, 120, 60), Color.argb(230, 255, 236, 200), Color.argb(255, 255, 255, 255),
                Color.argb(220, 120, 220, 255), Color.argb(200, 180, 120, 255), Color.TRANSPARENT),
            floatArrayOf(0f, 0.18f, 0.36f, 0.5f, 0.64f, 0.82f, 1f), Shader.TileMode.CLAMP)
        val th = maxOf(1.2f * density, h * 0.09f)
        r.set(left, cy - th, right, cy + th)
        c.drawOval(r, streak)
        // A thinner bright core makes it read as light, not paint.
        r.set(left + span * 0.2f, cy - th * 0.35f, right - span * 0.2f, cy + th * 0.35f)
        c.drawOval(r, streak)
        // Glossy shell: a light rim, brightest at the bottom, and a faint highlight on top.
        rim.strokeWidth = maxOf(1f, 1.2f * density)
        rim.shader = LinearGradient(0f, b.top.toFloat(), 0f, b.bottom.toFloat(),
            Color.argb(70, 255, 255, 255), Color.argb(210, 255, 255, 255), Shader.TileMode.CLAMP)
        val i = rim.strokeWidth / 2f
        r.set(b.left + i, b.top + i, b.right - i, b.bottom - i)
        c.drawRoundRect(r, rad - i, rad - i, rim)
        r.set(b.left + w * 0.2f, b.top + h * 0.07f, b.right - w * 0.2f, b.top + h * 0.3f)
        hi.shader = LinearGradient(0f, r.top, 0f, r.bottom, Color.argb(45, 255, 255, 255), Color.TRANSPARENT, Shader.TileMode.CLAMP)
        c.drawRoundRect(r, r.height() / 2f, r.height() / 2f, hi)
    }

    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(colorFilter: ColorFilter?) {}
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}
