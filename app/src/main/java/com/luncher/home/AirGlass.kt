package com.luncher.home

import kotlin.math.abs
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable

/**
 * The iPhone Air glass orb: a dark glass dome on top (black, or the song's colour), a bright white
 * glass bowl underneath, a curved horizon between them with a rainbow light streak, and a glossy rim.
 * Drawn under the island's content so text and icons always sit on top of it.
 *
 * Built for 120 Hz: every gradient is cached and only rebuilt when the size or colour changes;
 * the drifting rainbow just slides its cached gradient, so a frame allocates nothing.
 */
class AirGlassDrawable(private val density: Float = 3f) : Drawable() {
    /** The dark glass colour: black, or tinted by the song that's playing. */
    var base = Color.BLACK
        set(v) { if (field != v) { field = v; keyW = -1f }; invalidateSelf() }
    /** 0..1 how much of the rainbow line shows (it fades out while lyrics take over). */
    var streak = 1f
        set(v) { field = v; invalidateSelf() }
    /** Biggest corner radius (the open island's corners). */
    var maxRadius = Float.MAX_VALUE
    /** Lyrics in the small island: keep the glass lip low so two lines of text stay on dark glass. */
    var lyricMode = false
        set(v) { if (field != v) { field = v; keyW = -1f } }
    /** 0..1: where the rainbow light sits along the horizon (animated for the glide). */
    var phase = 0.5f
        set(v) { field = v; invalidateSelf() }
    /** 0..1 brightness of the rainbow (breathes slowly while idle). */
    var glow = 1f
        set(v) { field = v; invalidateSelf() }
    /** Notification "vibrate": wave height (0 = still) and its running time. */
    var wobble = 0f
    var wobbleT = 0f
    /** Liquid tilt: -1..1 (+ = right side down). The glass surface stays level like water, so it rises on the low side. */
    var tilt = 0f
    /** Water surface heights (-1..1 per column, + = higher), from [WaterSurface]; null = still. */
    var water: FloatArray? = null
    /** Gentle always-on ripple (0..1) and its running time, so the line never looks stiff. */
    var ripple = 0f
    var rippleT = 0f
    /**
     * 0 = resting lens (glass bowl + one curved horizon), 1 = something live is showing: a calm dark
     * capsule with only a faint rim — no streak or bright glass across the timer, lyrics or icons.
     */
    var active = 0f
        set(v) { field = v.coerceIn(0f, 1f); invalidateSelf() }
    /** Theme colours for the resting lens: the lower glass tint and its horizon line. */
    var lensTint = 0xFF8A8A92.toInt()
        set(v) { if (field != v) { field = v; keyW = -1f }; invalidateSelf() }
    var horizonColor = 0xFFE8E8EE.toInt()
        set(v) { if (field != v) { field = v; keyW = -1f }; invalidateSelf() }

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val shape = Path()
    private val bowl = Path()
    private val curve = Path()
    private val r = RectF()
    private val m = Matrix()

    // Cached geometry + shaders (rebuilt only when this key changes).
    private var w = 0f; private var h = 0f; private var rad = 0f
    private var horizon = 0f; private var sag = 0f
    private var bowlShader: Shader? = null
    private var mistShader: Shader? = null
    private var sideShader: Shader? = null
    private var domeShader: Shader? = null
    private var rimShader: Shader? = null
    private var rainbow: Shader? = null
    private val dome = RectF()

    private fun rebuild(bw: Float, bh: Float) {
        w = bw; h = bh
        rad = minOf(minOf(w, h) / 2f, maxRadius)
        val orb = w < h * 1.8f
        // Empty island = orb: the horizon sits a little below the middle, like the reference.
        // With content it drops lower so text stays on the dark glass. As the island opens into a
        // big panel the glass becomes a thin lip along the bottom — blended, so the morph never jumps.
        val smallH = h * if (orb) 0.56f else if (lyricMode) 0.86f else 0.72f
        val smallSag = h * if (orb) 0.12f else 0.07f
        val lip = 13f * density
        val t = ((h - 46f * density) / (44f * density)).coerceIn(0f, 1f)
        horizon = smallH + (h - lip - smallH) * t
        sag = smallSag + (3.5f * density - smallSag) * t

        shape.reset(); r.set(0f, 0f, w, h); shape.addRoundRect(r, rad, rad, Path.Direction.CW)
        // The lower lens: a soft translucent tint from the theme (35–45 %), not a white bloom.
        fun lt(a: Int) = (lensTint and 0x00FFFFFF) or (a shl 24)
        bowlShader = LinearGradient(0f, horizon - sag, 0f, h,
            intArrayOf(lt(70), lt(105), lt(115), lt(95), lt(70)),
            floatArrayOf(0f, 0.25f, 0.55f, 0.85f, 1f), Shader.TileMode.CLAMP)
        mistShader = LinearGradient(0f, horizon - sag, 0f, horizon + sag + minOf(h * 0.16f, 8f * density),
            (base and 0x00FFFFFF) or (120 shl 24), Color.TRANSPARENT, Shader.TileMode.CLAMP)
        sideShader = LinearGradient(0f, 0f, w, 0f,
            intArrayOf(Color.argb(120, 40, 40, 48), Color.TRANSPARENT, Color.TRANSPARENT, Color.argb(120, 40, 40, 48)),
            floatArrayOf(0f, 0.28f, 0.72f, 1f), Shader.TileMode.CLAMP)
        dome.set(w * 0.22f, minOf(h * 0.06f, 4f * density), w * 0.78f, minOf(h * 0.24f, 14f * density))
        domeShader = LinearGradient(0f, dome.top, 0f, dome.bottom, Color.argb(40, 255, 255, 255), Color.TRANSPARENT, Shader.TileMode.CLAMP)
        // Quiet rim, a little brighter low down near the horizon.
        rimShader = LinearGradient(0f, 0f, 0f, h, (horizonColor and 0x00FFFFFF) or (40 shl 24),
            (horizonColor and 0x00FFFFFF) or (150 shl 24), Shader.TileMode.CLAMP)
        // The rainbow spans 76% of the width, centred; drifting only moves it with a matrix.
        val lx = w * 0.12f; val rx = w * 0.88f
        // One subdued curved horizon in the theme's light (no rainbow), fading out toward the edges.
        val hz = horizonColor and 0x00FFFFFF
        rainbow = LinearGradient(lx, 0f, rx, 0f,
            intArrayOf(Color.TRANSPARENT, hz or (150 shl 24), hz or (235 shl 24), hz or (150 shl 24), Color.TRANSPARENT),
            floatArrayOf(0f, 0.25f, 0.5f, 0.75f, 1f), Shader.TileMode.CLAMP)
        buildCurve(0f); rebuildBowl()
        curved = false
    }

    /** The horizon: higher at the sides, dipping in the middle; leaning with [lift], rocking with [rock], waving with [amp]. */
    private fun buildCurve(amp: Float, lift: Float = 0f, rock: Float = 0f) {
        curve.reset()
        val wa = water
        if (amp < 0.2f && abs(lift) < 0.2f && abs(rock) < 0.2f && wa == null && ripple * waterPx < 0.2f) {
            curve.moveTo(0f, horizon - sag)
            curve.quadTo(w / 2f, horizon + sag, w, horizon - sag)
            return
        }
        val steps = if (wa != null) 44 else 28
        for (i in 0..steps) {
            val x = w * i / steps
            val u = x / w
            // Same dip as the quad curve (parabola), plus a travelling wave that fades at the ends.
            var y = horizon - sag + 4f * sag * u * (1f - u)
            if (amp >= 0.2f) y += amp * kotlin.math.sin(u * 18.85f - wobbleT) * kotlin.math.sin(u * Math.PI.toFloat())
            // Liquid: the surface stays level with the ground, so it climbs on the side you tip down,
            // and rocks back and forth (first slosh mode) while it settles.
            y -= lift * (2f * u - 1f)
            y += rock * kotlin.math.cos(u * Math.PI.toFloat())
            if (ripple > 0f) {
                // Two slow waves drifting past each other: a living water surface.
                val e = kotlin.math.sin(u * Math.PI.toFloat())
                y += ripple * waterPx * e * (0.6f * kotlin.math.sin(u * 9.4f - rippleT) + 0.4f * kotlin.math.sin(u * 15.7f + rippleT * 2f))
            }
            if (wa != null) {
                // Water: smooth (cosine) blend between the simulated columns.
                val fx = u * (wa.size - 1); val i0 = fx.toInt().coerceAtMost(wa.size - 2); val t = fx - i0
                val k = (1f - kotlin.math.cos(t * Math.PI.toFloat())) / 2f
                y -= ((wa[i0] * (1f - k) + wa[i0 + 1] * k).coerceIn(-1.5f, 1.5f)) * waterPx
            }
            if (i == 0) curve.moveTo(x, y) else curve.lineTo(x, y)
        }
    }

    private fun rebuildBowl() { bowl.reset(); bowl.addPath(curve); bowl.lineTo(w, h); bowl.lineTo(0f, h); bowl.close() }

    override fun draw(c: Canvas) {
        val b = bounds
        if (b.isEmpty) return
        val bw = b.width().toFloat(); val bh = b.height().toFloat()
        // Compared as numbers: no string built every frame.
        if (bw != keyW || bh != keyH || maxRadius != keyR) { keyW = bw; keyH = bh; keyR = maxRadius; rebuild(bw, bh) }
        c.save()
        c.translate(b.left.toFloat(), b.top.toFloat())
        c.clipPath(shape)
        c.drawColor(base)

        // Shape the surface for this frame (only when something moves it — a still orb uses the cached curve).
        val amp = if (streak > 0.01f) wobble * minOf(h * 0.12f, 5f * density) else 0f
        waterPx = minOf(h * 0.26f, 11f * density)
        val wa = water
        var peak = 0f
        if (wa != null) for (v in wa) peak = maxOf(peak, abs(v))
        if (peak * waterPx < 0.2f) water = null
        val bend = amp >= 0.2f || water != null || ripple * waterPx >= 0.2f
        if (bend || curved) { buildCurve(amp); rebuildBowl() }
        curved = bend
        val top = horizon - sag - peak * waterPx

        // Resting lens only: tinted glass bowl, misty edge, side shading (fades out while live).
        val idle = 1f - active
        if (idle > 0.01f) {
            fill.alpha = (255 * idle).toInt()
            fill.shader = bowlShader; c.drawPath(bowl, fill)
            c.save(); c.clipPath(bowl)
            fill.shader = mistShader; c.drawRect(0f, top, w, h, fill)
            fill.shader = sideShader; c.drawRect(0f, top, w, h, fill)
            c.restore()
        }

        // Rainbow light along the horizon (slides with the phase; waves when a notification arrives).
        if (streak * idle > 0.01f) {
            // The light pools toward the low side, like it's floating on the liquid.
            m.setTranslate((phase - 0.5f) * w * 0.3f + tilt * w * 0.2f, 0f)
            rainbow?.setLocalMatrix(m)
            line.shader = rainbow
            val boost = 1f + wobble * 0.5f
            // A soft halo, then the fine line itself.
            line.strokeWidth = maxOf(1.5f, minOf(h * 0.06f, 3f * density) * boost)
            line.alpha = (55 * glow * streak * idle * boost).toInt().coerceIn(0, 255)
            c.drawPath(curve, line)
            line.strokeWidth = maxOf(1f, minOf(h * 0.028f, 1.2f * density))
            line.alpha = (220 * (0.7f + 0.3f * glow) * streak * idle).toInt().coerceIn(0, 255)
            c.drawPath(curve, line)
        }

        // Faint reflection on the dark dome.
        fill.alpha = (255 * idle).toInt()
        if (idle > 0.01f) { fill.shader = domeShader; c.drawOval(dome, fill) }
        fill.alpha = 255
        c.restore()

        // Glossy rim: faint on top, bright at the bottom.
        m.setTranslate(0f, b.top.toFloat())
        rimShader?.setLocalMatrix(m)
        rimPaint.shader = rimShader
        // 0.5–1 dp; while live it drops to a faint, even outline.
        rimPaint.strokeWidth = maxOf(1f, minOf(bh * 0.03f, 1f * density))
        rimPaint.alpha = (255 * (1f - 0.6f * active)).toInt()
        val i = rimPaint.strokeWidth / 2f
        r.set(b.left + i, b.top + i, b.right - i, b.bottom - i)
        c.drawRoundRect(r, rad - i, rad - i, rimPaint)
    }
    private var curved = false
    private var waterPx = 0f
    private var keyW = -1f
    private var keyH = -1f
    private var keyR = -1f

    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(colorFilter: ColorFilter?) {}
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}


/**
 * A little 1-D water simulation for the Air Glass island: a row of columns that pull toward a
 * level surface (which leans as you tilt the phone) and push on their neighbours, so a tilt sends
 * real waves across that bounce off the ends, slosh back and settle — and the total water stays the same.
 */
class WaterSurface(private val n: Int = 32) {
    val heights = FloatArray(n)
    private val vel = FloatArray(n)
    private val dev = FloatArray(n)
    private val goal = FloatArray(n)
    /** The lean the water is heading to (for where the rainbow light pools). */
    var lean = 0f
        private set

    /**
     * Advance by [dt] seconds toward a side lean [target] (-1..1) and a forward/back [bow] (-1..1).
     * Viscous like syrup: no bouncing; the walls tip first and the surface follows in a slow curve.
     * Returns true while anything still moves.
     */
    fun step(dt: Float, target: Float, bow: Float = 0f): Boolean {
        lean = target
        // Where the water wants to rest: leaning, clinging up the glass in the corners (more on the
        // low side), and dished / domed when you tip the phone forward or back.
        var gm = 0f
        for (i in 0 until n) {
            val e = 2f * i / (n - 1f) - 1f
            val e2 = e * e
            goal[i] = target * e + target * 0.35f * e2 * e + bow * 0.55f * e2 + 0.12f * e2 * e2
            gm += goal[i]
        }
        gm /= n
        for (i in 0 until n) goal[i] -= gm
        var left = dt.coerceAtMost(0.05f)
        while (left > 1e-5f) {
            val h = minOf(left, 1f / 240f); left -= h
            for (i in 0 until n) dev[i] = heights[i] - goal[i]
            for (i in 0 until n) {
                val l = dev[if (i == 0) 0 else i - 1]
                val r = dev[if (i == n - 1) n - 1 else i + 1]
                // Slow waves, heavy damping: bends and flows, never jiggles.
                vel[i] += (-dev[i] * 0.4f + (l + r - 2f * dev[i]) * 250f - vel[i] * 2.6f) * h
            }
            var mean = 0f
            for (i in 0 until n) { heights[i] += vel[i] * h; mean += heights[i] }
            mean /= n
            for (i in 0 until n) heights[i] -= mean
        }
        for (i in 0 until n) if (abs(vel[i]) > 0.006f || abs(heights[i] - goal[i]) > 0.004f) return true
        return false
    }
}
