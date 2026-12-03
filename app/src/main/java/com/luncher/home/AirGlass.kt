package com.luncher.home

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable

/**
 * The iPhone Air glass orb: a black glass dome on top, a bright white glass bowl underneath,
 * a curved horizon between them with a rainbow light streak, and a glossy rim.
 * Drawn under the island's content so text and icons always sit on top of it.
 */
class AirGlassDrawable(private val density: Float = 3f) : Drawable() {
    /** The dark glass colour: black, or tinted by the song that's playing. */
    var base = Color.BLACK
        set(v) { field = v; invalidateSelf() }
    /** 0..1 how much of the rainbow line shows (it fades out while lyrics take over). */
    var streak = 1f
        set(v) { field = v; invalidateSelf() }
    /** Biggest corner radius (the open island's corners). */
    var maxRadius = Float.MAX_VALUE
    /** Lyrics in the small island: keep the glass lip low so two lines of text stay on dark glass. */
    var lyricMode = false

    /** 0..1: where the rainbow light sits along the horizon (animated for the glide). */
    var phase = 0.5f
        set(v) { field = v; invalidateSelf() }

    /** 0..1 brightness of the rainbow (breathes slowly while idle). */
    var glow = 1f
        set(v) { field = v; invalidateSelf() }

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val shape = Path()
    private val bowl = Path()
    private val curve = Path()
    private val r = RectF()

    override fun draw(c: Canvas) {
        val b = bounds
        if (b.isEmpty) return
        val w = b.width().toFloat(); val h = b.height().toFloat()
        val rad = minOf(minOf(w, h) / 2f, maxRadius)
        val orb = w < h * 1.8f
        // Empty island = orb: the horizon sits a little below the middle, like the reference.
        // With content (weather, music…) it drops lower so the text stays on the dark glass.
        // As the island opens into a big panel the glass becomes a thin lip along the bottom —
        // blended continuously so the morph from small to big never jumps.
        val smallH = h * if (orb) 0.56f else if (lyricMode) 0.86f else 0.72f
        val smallSag = h * if (orb) 0.12f else 0.07f
        val lip = 13f * density
        val t = ((h - 46f * density) / (44f * density)).coerceIn(0f, 1f)
        val horizon = smallH + (h - lip - smallH) * t
        val sag = smallSag + (3.5f * density - smallSag) * t
        c.save()
        c.translate(b.left.toFloat(), b.top.toFloat())
        r.set(0f, 0f, w, h)
        shape.reset(); shape.addRoundRect(r, rad, rad, Path.Direction.CW)
        c.clipPath(shape)
        c.drawColor(base)

        // The curved horizon: higher at the sides, dipping in the middle.
        curve.reset()
        curve.moveTo(0f, horizon - sag)
        curve.quadTo(w / 2f, horizon + sag, w, horizon - sag)
        bowl.reset(); bowl.addPath(curve); bowl.lineTo(w, h); bowl.lineTo(0f, h); bowl.close()

        // White glass bowl: silver at the horizon, bright white below, slightly grey at the very edge.
        fill.shader = LinearGradient(0f, horizon - sag, 0f, h,
            intArrayOf(0xFF8E8E96.toInt(), 0xFFDCDCE2.toInt(), 0xFFFFFFFF.toInt(), 0xFFF4F4F7.toInt(), 0xFFC9C9D0.toInt()),
            floatArrayOf(0f, 0.25f, 0.55f, 0.85f, 1f), Shader.TileMode.CLAMP)
        c.drawPath(bowl, fill)
        // Misty edge: the black melts into the glass just under the horizon.
        c.save(); c.clipPath(bowl)
        fill.shader = LinearGradient(0f, horizon - sag, 0f, horizon + sag + minOf(h * 0.16f, 8f * density),
            (base and 0x00FFFFFF) or (210 shl 24), Color.TRANSPARENT, Shader.TileMode.CLAMP)
        c.drawRect(0f, horizon - sag, w, h, fill)
        // Side shading so the bowl looks round.
        fill.shader = LinearGradient(0f, 0f, w, 0f,
            intArrayOf(Color.argb(120, 40, 40, 48), Color.TRANSPARENT, Color.TRANSPARENT, Color.argb(120, 40, 40, 48)),
            floatArrayOf(0f, 0.28f, 0.72f, 1f), Shader.TileMode.CLAMP)
        c.drawRect(0f, horizon - sag, w, h, fill)
        c.restore()

        // Rainbow light along the horizon: warm on the left, white core, blue/violet on the right.
        val shift = (phase - 0.5f) * w * 0.3f
        val lx = w * 0.12f + shift; val rx = w * 0.88f + shift
        line.shader = LinearGradient(lx, 0f, rx, 0f,
            intArrayOf(Color.TRANSPARENT, Color.argb(200, 255, 140, 70), Color.argb(240, 255, 230, 190), Color.WHITE,
                Color.argb(230, 140, 210, 255), Color.argb(210, 170, 120, 255), Color.TRANSPARENT),
            floatArrayOf(0f, 0.2f, 0.38f, 0.5f, 0.64f, 0.8f, 1f), Shader.TileMode.CLAMP)
        line.strokeWidth = maxOf(1.5f, h * 0.075f)
        val sw = minOf(h * 0.075f, 4f * density); val cw = minOf(h * 0.028f, 1.6f * density)
        if (streak > 0.01f) {
            line.strokeWidth = maxOf(1.5f, sw)
            line.alpha = (150 * glow * streak).toInt().coerceIn(0, 255)
            c.drawPath(curve, line)
            line.strokeWidth = maxOf(1f, cw)
            line.alpha = (255 * (0.6f + 0.4f * glow) * streak).toInt().coerceIn(0, 255)
            c.drawPath(curve, line)
        }

        // Faint reflection on the black dome.
        r.set(w * 0.22f, h * 0.06f.coerceAtMost(4f * density / h), w * 0.78f, minOf(h * 0.24f, 14f * density))
        fill.shader = LinearGradient(0f, r.top, 0f, r.bottom, Color.argb(40, 255, 255, 255), Color.TRANSPARENT, Shader.TileMode.CLAMP)
        c.drawOval(r, fill)
        c.restore()

        // Glossy rim: faint on top, bright at the bottom.
        line.shader = LinearGradient(0f, b.top.toFloat(), 0f, b.bottom.toFloat(),
            Color.argb(70, 255, 255, 255), Color.argb(235, 255, 255, 255), Shader.TileMode.CLAMP)
        line.alpha = 255
        line.strokeWidth = maxOf(1f, minOf(h * 0.035f, 1.6f * density))
        val i = line.strokeWidth / 2f
        r.set(b.left + i, b.top + i, b.right - i, b.bottom - i)
        c.drawRoundRect(r, rad - i, rad - i, line)
    }

    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(colorFilter: ColorFilter?) {}
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}
