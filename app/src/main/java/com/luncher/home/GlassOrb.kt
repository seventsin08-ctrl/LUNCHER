package com.luncher.home

import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.SweepGradient
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pure motion maths for the ODIN'S VAULT "Glass" orb (unit-tested on the JVM).
 *
 * The look: a black glass sphere with a lit rim and a glossy, comma-shaped swirl lying on its inside
 * surface. The swirl sways in 3D on a seamless [LOOP_S] loop, so its tail slides past the sphere's edge
 * and back, the way the reference clip moves. Purely decorative: nothing here reads or checks a code.
 */
object GlassOrbMotion {
    /** One full sway, in seconds (matches the reference loop). */
    const val LOOP_S = 2.1f
    /** Length of the "Vault opened" finale that plays over the revealed Home screen, in ms. */
    const val FINALE_MS = 720f

    private const val TAU = (2.0 * PI).toFloat()

    /** Yaw (turn left/right) of the swirl at loop time [t] seconds: a smooth, seamless sway. */
    fun yaw(t: Float): Float = 0.15f + 0.4f * sin(TAU * t / LOOP_S) + 0.1f * sin(2f * TAU * t / LOOP_S + 0.7f)

    /** Roll (turn around the view axis) at loop time [t]: a smaller sway a quarter-loop behind. */
    fun roll(t: Float): Float = 0.22f * sin(TAU * t / LOOP_S - 1.1f)

    /** Finale progress [p] 0…1 → orb scale: a quick swell that eases out. */
    fun finaleScale(p: Float): Float { val q = p.coerceIn(0f, 1f); return 1f + 0.42f * (1f - (1f - q) * (1f - q) * (1f - q)) }

    /** Finale progress → orb opacity: holds, then fades smoothly to nothing. */
    fun finaleAlpha(p: Float): Float { val q = ((p.coerceIn(0f, 1f) - 0.25f) / 0.75f).coerceIn(0f, 1f); return 1f - q * q * (3f - 2f * q) }

    /** Finale progress → the light ring's radius (× orb radius) and opacity. */
    fun ringRadius(p: Float): Float = 1f + 1.6f * sqrt(p.coerceIn(0f, 1f))
    fun ringAlpha(p: Float): Float = (1f - p.coerceIn(0f, 1f)).let { it * it }
}

/**
 * Draws the glass orb. One instance per view; no per-frame allocation (paths and arrays are reused,
 * shaders are rebuilt only when the size changes).
 */
class GlassOrbRenderer(private val density: Float) {
    private val n = 44
    // Swirl centre line on the unit sphere, its side vector and half-width (radians-ish), built once.
    private val cx3 = FloatArray(n); private val cy3 = FloatArray(n); private val cz3 = FloatArray(n)
    private val bx3 = FloatArray(n); private val by3 = FloatArray(n); private val bz3 = FloatArray(n)
    private val half = FloatArray(n)
    // Projected edges (screen) + facing (z) per sample.
    private val ax = FloatArray(n); private val ay = FloatArray(n)
    private val ex = FloatArray(n); private val ey = FloatArray(n)
    private val fz = FloatArray(n)

    private val body = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val lowRim = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = 0x22FFFFFF }
    private val swirl = Paint(Paint.ANTI_ALIAS_FLAG)
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = 0xFFFFFFFF.toInt(); strokeCap = Paint.Cap.ROUND }
    private val spec = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bloom = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = 0xFFFFFFFF.toInt() }
    private val path = Path()
    private var sizedR = -1f; private var sizedX = 0f; private var sizedY = 0f

    init {
        // A comma hugging the upper-left of the glass: thin along the left rim, a rounded head inside,
        // then curling over the top and thinning to a tip at the upper right. Laid out as seen from the
        // front (angle θ, distance ρ from the centre), then lifted onto the sphere.
        for (i in 0 until n) {
            val s = i / (n - 1f)
            val th = Math.toRadians(205.0 - 170.0 * s).toFloat()
            val rho = 0.9f - 0.34f * sin(PI.toFloat() * Math.pow(s.toDouble(), 0.75).toFloat())
            cx3[i] = rho * cos(th); cy3[i] = rho * sin(th); cz3[i] = sqrt((1f - rho * rho).coerceAtLeast(0f))
            val bump = sin(PI.toFloat() * Math.pow(s.toDouble(), 0.7).toFloat()).coerceAtLeast(0f)
            half[i] = 0.02f + 0.34f * bump * sqrt(bump)
        }
        for (i in 0 until n) {
            val a = maxOf(0, i - 1); val b = minOf(n - 1, i + 1)
            var tx = cx3[b] - cx3[a]; var ty = cy3[b] - cy3[a]; var tz = cz3[b] - cz3[a]
            val tl = sqrt(tx * tx + ty * ty + tz * tz).coerceAtLeast(1e-5f); tx /= tl; ty /= tl; tz /= tl
            // side = centre × tangent (lies on the surface, across the swirl)
            var sx = cy3[i] * tz - cz3[i] * ty; var sy = cz3[i] * tx - cx3[i] * tz; var sz = cx3[i] * ty - cy3[i] * tx
            val sl = sqrt(sx * sx + sy * sy + sz * sz).coerceAtLeast(1e-5f); sx /= sl; sy /= sl; sz /= sl
            bx3[i] = sx; by3[i] = sy; bz3[i] = sz
        }
    }

    private fun size(x: Float, y: Float, r: Float) {
        if (r == sizedR && x == sizedX && y == sizedY) return
        sizedR = r; sizedX = x; sizedY = y
        body.shader = RadialGradient(x - r * 0.25f, y - r * 0.3f, r * 1.25f,
            intArrayOf(0xFF141416.toInt(), 0xFF070708.toInt(), 0xFF000000.toInt()), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
        // Rim: bright along the upper-left, fading out toward the lower-right.
        rim.shader = SweepGradient(x, y,
            intArrayOf(0x30FFFFFF, 0x10FFFFFF, 0x08FFFFFF, 0x55FFFFFF, 0xDDFFFFFF.toInt(), 0x99FFFFFF.toInt(), 0x30FFFFFF),
            floatArrayOf(0f, 0.2f, 0.4f, 0.55f, 0.66f, 0.8f, 1f))
        rim.strokeWidth = maxOf(1f, density * 1.1f)
        lowRim.strokeWidth = maxOf(1f, density * 2.2f)
        swirl.shader = LinearGradient(x - r, y - r, x + r * 0.4f, y + r * 0.6f,
            intArrayOf(0xFF3A3A3F.toInt(), 0xFF121214.toInt(), 0xFF040405.toInt()), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
        spec.shader = RadialGradient(0f, 0f, 1f, intArrayOf(0xFFFFFFFF.toInt(), 0x88FFFFFF.toInt(), 0x00FFFFFF), floatArrayOf(0f, 0.35f, 1f), Shader.TileMode.CLAMP)
        bloom.shader = RadialGradient(x, y, r, intArrayOf(0xFFFFFFFF.toInt(), 0x66FFFFFF, 0x00FFFFFF), floatArrayOf(0f, 0.4f, 1f), Shader.TileMode.CLAMP)
    }

    /**
     * @param t loop time (s); @param extraYaw added turn (spin-up while verifying / opening);
     * @param light 0…1 rim/edge boost; @param glow 0…1 white bloom from the centre (opening).
     */
    fun draw(c: Canvas, x: Float, y: Float, r: Float, t: Float, extraYaw: Float = 0f, light: Float = 0f, glow: Float = 0f) {
        if (r <= 1f) return
        size(x, y, r)
        c.drawCircle(x, y, r, body)

        val yaw = GlassOrbMotion.yaw(t) + extraYaw; val roll = GlassOrbMotion.roll(t)
        val cyw = cos(yaw); val syw = sin(yaw); val crl = cos(roll); val srl = sin(roll)
        val tilt = 0.18f; val ct = cos(tilt); val st = sin(tilt)
        val rr = r * 0.97f
        fun proj(px: Float, py: Float, pz: Float, out: Int, toA: Boolean) {
            val l = sqrt(px * px + py * py + pz * pz).coerceAtLeast(1e-5f)
            val qx = px / l; val qy = py / l; val qz = pz / l
            val x1 = qx * cyw + qz * syw; val z1 = -qx * syw + qz * cyw          // yaw
            val y2 = qy * ct - z1 * st; val z2 = qy * st + z1 * ct              // tilt
            val x3 = x1 * crl - y2 * srl; val y3 = x1 * srl + y2 * crl          // roll
            if (toA) { ax[out] = x + x3 * rr; ay[out] = y - y3 * rr; fz[out] = z2 } else { ex[out] = x + x3 * rr; ey[out] = y - y3 * rr }
        }
        for (i in 0 until n) {
            val h = half[i]
            proj(cx3[i] + bx3[i] * h, cy3[i] + by3[i] * h, cz3[i] + bz3[i] * h, i, true)
            val f = fz[i]
            proj(cx3[i] - bx3[i] * h, cy3[i] - by3[i] * h, cz3[i] - bz3[i] * h, i, false)
            fz[i] = minOf(f, fz[i])
        }
        // Draw each run of samples that faces the viewer (the tail slides behind the edge and back).
        var i = 0
        while (i < n) {
            if (fz[i] <= 0.02f) { i++; continue }
            var j = i; while (j + 1 < n && fz[j + 1] > 0.02f) j++
            if (j > i) drawRun(c, i, j, light)
            i = j + 1
        }
        // Specular glint on the swirl's head.
        val hi = 14
        if (fz[hi] > 0.1f) {
            val gx = ax[hi] * 0.5f + ex[hi] * 0.5f; val gy = ay[hi] * 0.5f + ey[hi] * 0.5f
            spec.alpha = (255 * (0.45f + 0.55f * fz[hi]) * (0.85f + 0.15f * light)).toInt().coerceIn(0, 255)
            c.save(); c.translate(gx, gy); c.rotate(-35f); c.scale(r * 0.11f, r * 0.055f); c.drawCircle(0f, 0f, 1f, spec); c.restore()
        }
        // Faint reflection low inside the glass, then the rim.
        c.drawArc(x - r * 0.93f, y - r * 0.93f, x + r * 0.93f, y + r * 0.93f, 30f, 110f, false, lowRim)
        rim.alpha = (200 + 55 * light).toInt().coerceIn(0, 255)
        c.drawCircle(x, y, r - rim.strokeWidth / 2f, rim)
        if (glow > 0f) { bloom.alpha = (255 * glow.coerceIn(0f, 1f)).toInt(); c.drawCircle(x, y, r, bloom) }
    }

    private fun drawRun(c: Canvas, a: Int, b: Int, light: Float) {
        path.rewind()
        path.moveTo(ax[a], ay[a])
        for (k in a + 1..b) path.lineTo(ax[k], ay[k])
        for (k in b downTo a) path.lineTo(ex[k], ey[k])
        path.close()
        swirl.alpha = 235
        c.drawPath(path, swirl)
        // Lit edges: the outer (upper) edge bright, the inner one softer, both fading toward the limb.
        for (k in a until b) {
            val f = ((fz[k] + fz[k + 1]) / 2f).coerceIn(0f, 1f)
            val s = k / (b.coerceAtLeast(1)).toFloat()
            edge.strokeWidth = maxOf(1f, density * (1.6f - 0.9f * s))
            edge.alpha = (255 * (0.25f + 0.7f * f) * (0.75f + 0.25f * light)).toInt().coerceIn(0, 255)
            c.drawLine(ax[k], ay[k], ax[k + 1], ay[k + 1], edge)
            edge.strokeWidth = maxOf(1f, density * 0.9f)
            edge.alpha = (255 * (0.1f + 0.32f * f) * (0.75f + 0.25f * light)).toInt().coerceIn(0, 255)
            c.drawLine(ex[k], ey[k], ex[k + 1], ey[k + 1], edge)
        }
    }

    /** The finale's expanding light ring. */
    fun drawRing(c: Canvas, x: Float, y: Float, r: Float, p: Float) {
        ring.strokeWidth = maxOf(1f, density * 1.4f)
        ring.alpha = (200 * GlassOrbMotion.ringAlpha(p)).toInt()
        c.drawCircle(x, y, r * GlassOrbMotion.ringRadius(p), ring)
    }
}

/**
 * "Vault opened" finale: a copy of the glass orb, placed exactly over the gate's orb, that spins up,
 * swells, blooms white and dissolves over the revealed Home screen while a light ring spreads out.
 * Decoration only: it is added after the Vault has already verified and opened, never blocks touches
 * and removes itself when done.
 */
class VaultFinaleView(ctx: android.content.Context, private val ox: Float, private val oy: Float, private val orbR: Float, private val loopT: Float,
                      private val still: android.graphics.Bitmap? = null)
    : android.view.View(ctx) {
    private val orb = GlassOrbRenderer(ctx.resources.displayMetrics.density)
    private var start = 0L
    // The real clip's last frame, drawn as a disc (used instead of the drawn swirl for the "clip" style).
    private val stillPaint = still?.let { b ->
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG or android.graphics.Paint.FILTER_BITMAP_FLAG).apply {
            shader = android.graphics.BitmapShader(b, android.graphics.Shader.TileMode.CLAMP, android.graphics.Shader.TileMode.CLAMP)
        }
    }
    private val glowPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    private val total = (GlassOrbMotion.FINALE_MS * Motion.scale.coerceAtLeast(0.01f)).toLong().coerceAtLeast(1L)

    init {
        isClickable = false; isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
    }

    override fun onTouchEvent(event: android.view.MotionEvent?) = false

    override fun onDraw(c: Canvas) {
        val now = android.os.SystemClock.uptimeMillis()
        if (start == 0L) start = now
        val p = ((now - start).toFloat() / total).coerceIn(0f, 1f)
        val loc = IntArray(2); getLocationOnScreen(loc)
        val x = ox - loc[0]; val y = oy - loc[1]
        val s = GlassOrbMotion.finaleScale(p)
        val a = GlassOrbMotion.finaleAlpha(p)
        orb.drawRing(c, x, y, orbR, p)
        c.saveLayerAlpha(x - orbR * 2f, y - orbR * 2f, x + orbR * 2f, y + orbR * 2f, (255 * a).toInt())
        // Spin-up: an extra turn that accelerates then settles, plus a bloom that peaks early.
        val spin = 4.2f * (1f - (1f - p) * (1f - p))
        val glow = (0.75f * (1f - p) + 0.15f).coerceIn(0f, 1f) * (if (p < 0.12f) p / 0.12f else 1f)
        val sp = stillPaint
        if (sp != null && still != null) {
            val rr = orbR * s
            c.save(); c.rotate(spin * 22f, x, y)
            c.translate(x - rr, y - rr); c.scale(2f * rr / still.width, 2f * rr / still.height)
            c.drawCircle(still.width / 2f, still.height / 2f, minOf(still.width, still.height) / 2f, sp)
            c.restore()
            glowPaint.shader = android.graphics.RadialGradient(x, y, rr, intArrayOf(0xFFFFFFFF.toInt(), 0x66FFFFFF, 0x00FFFFFF),
                floatArrayOf(0f, 0.4f, 1f), android.graphics.Shader.TileMode.CLAMP)
            glowPaint.alpha = (255 * glow).toInt(); c.drawCircle(x, y, rr, glowPaint)
        } else orb.draw(c, x, y, orbR * s, loopT + p * 0.6f, extraYaw = spin, light = 1f, glow = glow)
        c.restore()
        if (p < 1f) postInvalidateOnAnimation() else post { (parent as? android.view.ViewGroup)?.removeView(this); still?.recycle() }
    }

    companion object {
        /** Plays over [host] (the activity's decor view). Skipped when animations are off. */
        fun play(host: android.view.ViewGroup, ox: Float, oy: Float, orbR: Float, loopT: Float, still: android.graphics.Bitmap? = null) {
            if (Motion.scale <= 0f || orbR <= 1f) { still?.recycle(); return }
            host.addView(VaultFinaleView(host.context, ox, oy, orbR, loopT, still),
                android.view.ViewGroup.LayoutParams(android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.MATCH_PARENT))
        }
    }
}
