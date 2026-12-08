package com.luncher.home

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Typeface
import android.view.View
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * ODIN'S VAULT numeric orb: a slowly turning sphere of small grey numerals around a bright centre,
 * inside a fine rim, on near-black. Purely decorative branding/status — the numerals are a fixed
 * pseudo-random pattern (never credential-derived) and the orb never collects or checks anything.
 *
 * Fibonacci-sphere layout, perspective depth and grey luminance; one frame clock
 * (postInvalidateOnAnimation) only while visible; no per-frame allocation; phase kept across
 * pauses. Reduced motion (or [animate] = false): a static orb.
 */
class VaultOrbView(ctx: Context) : View(ctx) {
    enum class Mode { REST, FOCUS, VERIFY, SUCCESS }

    /** Turn the orb (Settings › ODIN'S VAULT › Orb animation, and Android's animation setting). */
    var animate = true
        set(v) { field = v; invalidate() }
    /** Glass swirl look (Settings › ODIN'S VAULT › Orb Style); false = the original numeric orb. */
    var glass = Settings(ctx).vaultOrbStyle == "glass"
        set(v) { field = v; invalidate() }
    private val glassOrb = GlassOrbRenderer(ctx.resources.displayMetrics.density)
    /** Glass loop time (s) and extra turn, kept across pauses; read by the "Vault opened" finale. */
    var loopT = 0f; private set
    private var spinExtra = 0f

    /** Orb centre (on screen) and radius, for the finale that continues this orb over Home. */
    fun screenOrb(): FloatArray {
        val l = IntArray(2); getLocationOnScreen(l)
        return floatArrayOf(l[0] + width / 2f, l[1] + height / 2f, minOf(width, height) / 2f - maxOf(1f, resources.displayMetrics.density * 0.75f))
    }

    var mode = Mode.REST
        set(v) { if (field != v) { field = v; modeAt = now() } ; invalidate() }

    private val n = 220
    private val px = FloatArray(n); private val py = FloatArray(n); private val pz = FloatArray(n)
    private val glyph = CharArray(n)
    private val digits = "0123456789".toCharArray()
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE; textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
    }
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = 0x8CFFFFFF.toInt() }
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG)
    private val core = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }

    /** Seconds per revolution at rest. */
    private val periodS = 11f
    private var phase = 0f
    private var lastFrame = 0L
    private var modeAt = 0L

    init {
        // Deterministic layout and numerals (fixed seed): a design pattern, not data.
        val golden = PI * (3.0 - sqrt(5.0))
        var seed = 0x2F6E2B1
        for (i in 0 until n) {
            val y = 1.0 - (i + 0.5) * 2.0 / n
            val r = sqrt(1.0 - y * y)
            val t = golden * i
            px[i] = (cos(t) * r).toFloat(); py[i] = y.toFloat(); pz[i] = (sin(t) * r).toFloat()
            seed = seed * 1103515245 + 12345
            glyph[i] = digits[((seed ushr 16) and 0x7FFF) % 10]
        }
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    private fun now() = android.os.SystemClock.uptimeMillis()

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        val r = minOf(w, h) / 2f
        if (r <= 0f) return
        glow.shader = RadialGradient(w / 2f, h / 2f, r * 0.42f,
            intArrayOf(0xF2FFFFFF.toInt(), 0x66FFFFFF, 0x14FFFFFF, 0x00FFFFFF), floatArrayOf(0f, 0.25f, 0.6f, 1f), Shader.TileMode.CLAMP)
        rim.strokeWidth = maxOf(1f, resources.displayMetrics.density * 0.75f)
    }

    private fun moving() = animate && Motion.scale > 0f && isShown && windowVisibility == VISIBLE

    override fun onDraw(c: Canvas) {
        if (glass) { drawGlass(c); return }
        val w = width.toFloat(); val h = height.toFloat()
        val cx = w / 2f; val cy = h / 2f
        val r = minOf(w, h) / 2f - rim.strokeWidth
        if (r <= 0f) return
        val t = now()
        if (moving()) {
            if (lastFrame != 0L) phase += ((t - lastFrame).coerceIn(0L, 64L) / 1000f) * (2f * PI.toFloat() / periodS)
            lastFrame = t
        } else lastFrame = 0L

        val sinA = sin(phase); val cosA = cos(phase)
        // A slight forward tilt so it reads as a sphere, not a disc.
        val tilt = 0.32f; val sinT = sin(tilt); val cosT = cos(tilt)
        val since = (t - modeAt).toFloat()
        // Verify: a soft band sweeps left → right over ~650 ms (repeats while verifying).
        val bandX = if (mode == Mode.VERIFY) ((since % 650f) / 650f) * 2.6f - 1.3f else 99f
        val gather = when (mode) {
            Mode.FOCUS -> (since / 300f).coerceIn(0f, 1f)
            Mode.VERIFY -> 1f
            Mode.SUCCESS -> 1f - (since / 260f).coerceIn(0f, 1f) * 0.6f
            Mode.REST -> 0f
        }
        val base = r * 0.075f
        for (i in 0 until n) {
            // Rotate around the vertical axis, then tilt.
            val x0 = px[i] * cosA + pz[i] * sinA
            val z0 = -px[i] * sinA + pz[i] * cosA
            val y1 = py[i] * cosT - z0 * sinT
            val z1 = py[i] * sinT + z0 * cosT
            val depth = (z1 + 1f) / 2f                      // 0 back … 1 front
            val persp = 0.78f + 0.22f * depth
            val sx = cx + x0 * r * 0.9f * persp
            val sy = cy + y1 * r * 0.9f * persp
            var lum = 0.16f + 0.74f * depth * depth
            if (bandX < 90f) { val d = kotlin.math.abs(x0 - bandX); if (d < 0.35f) lum += (1f - d / 0.35f) * 0.55f }
            lum = lum.coerceIn(0f, 1f)
            text.textSize = base * (0.7f + 0.55f * depth) * (1f - 0.12f * gather * depth)
            text.alpha = (lum * 255f).toInt()
            c.drawText(glyph, i, 1, sx, sy + text.textSize * 0.35f, text)
        }
        // Centre light: gathers when focusing/verifying, settles after success.
        val g = 1f + 0.35f * gather
        c.save(); c.scale(g, g, cx, cy); c.drawCircle(cx, cy, r * 0.42f, glow); c.restore()
        c.drawCircle(cx, cy, r * 0.055f * (1f + 0.25f * gather), core)
        c.drawCircle(cx, cy, r, rim)
        if (moving() || (mode != Mode.REST && since < 700f)) postInvalidateOnAnimation()
    }

    private fun drawGlass(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        val r = minOf(w, h) / 2f - maxOf(1f, resources.displayMetrics.density * 0.75f)
        if (r <= 0f) return
        val t = now()
        val since = (t - modeAt).toFloat()
        if (moving()) {
            if (lastFrame != 0L) {
                val dt = (t - lastFrame).coerceIn(0L, 64L) / 1000f
                loopT = (loopT + dt) % GlassOrbMotion.LOOP_S
                // Verifying: the swirl turns on its own; opening: it spins up.
                spinExtra += dt * when (mode) { Mode.VERIFY -> 3.2f; Mode.SUCCESS -> 9f; else -> 0f }
            }
            lastFrame = t
        } else lastFrame = 0L
        val light = when (mode) {
            Mode.FOCUS -> (since / 300f).coerceIn(0f, 1f)
            Mode.VERIFY -> 0.7f + 0.3f * sin(since / 650f * 2f * PI.toFloat())
            Mode.SUCCESS -> 1f
            Mode.REST -> 0f
        }
        val glow = if (mode == Mode.SUCCESS) (since / 260f).coerceIn(0f, 1f) * 0.75f else 0f
        glassOrb.draw(c, w / 2f, h / 2f, r, loopT, spinExtra, light, glow)
        if (moving() || (mode != Mode.REST && since < 700f)) postInvalidateOnAnimation()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (visibility == VISIBLE) invalidate()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility == VISIBLE) invalidate()
    }
}
