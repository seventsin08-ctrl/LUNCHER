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

    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(colorFilter: ColorFilter?) {}
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}
