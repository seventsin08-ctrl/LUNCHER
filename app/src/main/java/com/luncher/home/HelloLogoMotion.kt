package com.luncher.home

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * "Logo Motion" hello: on white, a thin ring with a slash unwinds, blocks sweep in a fruit, a bite
 * pops out as a leaf that circles the fruit and settles on top, then "hello" grows in underneath.
 * The fruit and leaf are the launcher's own drawing (not anyone's logo). Times are in seconds.
 */
class HelloLogoMotion(ctx: Context) : View(ctx) {
    companion object {
        const val TOTAL = 4.1f

        fun clamp01(v: Float) = v.coerceIn(0f, 1f)
        /** 0..1 progress of [t] between [a] and [b]. */
        fun seg(t: Float, a: Float, b: Float) = clamp01((t - a) / (b - a))
        fun easeInOut(x: Float) = if (x < 0.5f) 4 * x * x * x else 1 - Math.pow((-2.0 * x + 2), 3.0).toFloat() / 2
        fun easeOut(x: Float) = 1 - (1 - x) * (1 - x) * (1 - x)

        /** Leaf orbit angle (degrees; 0 = right of the fruit, negative = upward): one and a quarter turns. */
        fun orbitAngle(t: Float): Float = -450f * easeInOut(seg(t, 1.9f, 3.45f))

        /** Bite size: opens 1.65–1.8 s, heals 1.95–2.35 s (the finished mark is a whole fruit). */
        fun biteRadius(t: Float): Float = 15f * easeOut(seg(t, 1.65f, 1.8f)) * (1f - easeInOut(seg(t, 1.95f, 2.35f)))

        /** The fruit body in a 100-unit box centred on 0,0 (two top lobes, soft dip at the bottom). */
        fun body(): Path = Path().apply {
            moveTo(0f, -32f)
            cubicTo(-12f, -44f, -44f, -46f, -51f, -16f)
            cubicTo(-58f, 12f, -40f, 52f, -22f, 55f)
            cubicTo(-12f, 57f, -7f, 51f, 0f, 51f)
            cubicTo(7f, 51f, 12f, 57f, 22f, 55f)
            cubicTo(40f, 52f, 58f, 12f, 51f, -16f)
            cubicTo(44f, -46f, 12f, -44f, 0f, -32f)
            close()
        }

        /** An almond leaf, 26 long, pointing up, centred on 0,0. */
        fun leaf(): Path = Path().apply {
            moveTo(0f, -13f)
            cubicTo(9f, -7f, 9f, 7f, 0f, 13f)
            cubicTo(-9f, 7f, -9f, -7f, 0f, -13f)
            close()
        }
    }

    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; style = Paint.Style.FILL }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; style = Paint.Style.STROKE; strokeCap = Paint.Cap.BUTT }
    private val word = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.BLACK; textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD); letterSpacing = 0.12f
    }
    private val bodyPath = body()
    private val leafPath = leaf()
    private val tmp = Path()
    private val bitten = Path()
    private val bite = Path()
    private val arc = RectF()
    private val m = Matrix()
    private var t = 0f
    private var anim: ValueAnimator? = null
    var onFinished: (() -> Unit)? = null

    fun play() {
        anim?.cancel()
        if (Motion.scale <= 0f) { t = TOTAL; invalidate(); onFinished?.invoke(); return }
        anim = ValueAnimator.ofFloat(0f, TOTAL).apply {
            duration = (TOTAL * 1000).toLong(); interpolator = LinearInterpolator(); startDelay = 200
            addUpdateListener { t = it.animatedValue as Float; invalidate() }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(a: android.animation.Animator) { if (t >= TOTAL - 0.01f) onFinished?.invoke() }
            })
            start()
        }
    }

    fun stop() { anim?.cancel() }
    override fun onDetachedFromWindow() { stop(); super.onDetachedFromWindow() }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        val u = min(w, h) * 0.34f / 100f            // 100 units ≈ a third of the screen width
        c.save()
        c.translate(w / 2f, h * 0.42f)
        c.scale(u, u)

        // 1. Thin ring that unwinds (0 – 1.55 s), arc sliding round the top.
        val ringP = seg(t, 0f, 1.55f)
        if (ringP < 1f) {
            line.strokeWidth = 1.6f
            val sweep = 360f * (1f - easeInOut(ringP))
            val start = 90f - 40f * ringP + 330f * easeInOut(ringP)
            arc.set(-48f, -48f, 48f, 48f)
            c.drawArc(arc, start, sweep, false, line)
        }
        // 2. Slash inside the ring: grows, thickens, then thins away (0.05 – 0.65 s).
        if (t in 0.05f..0.65f) {
            val a = seg(t, 0.05f, 0.3f); val b = seg(t, 0.3f, 0.65f)
            val len = 24f * easeOut(a) * (1f - b * 0.6f)
            line.strokeWidth = 1.6f + 4.5f * sin(Math.PI.toFloat() * seg(t, 0.05f, 0.6f))
            c.save(); c.rotate(22f)
            c.drawLine(0f, -len, 0f, len * (1f - b), line)
            c.restore()
        }
        // 3. Blocks sweep the fruit in (0.85 – 1.6 s): a bar from the left that grows into the shape.
        val fillP = seg(t, 0.85f, 1.6f)
        if (fillP > 0f) {
            // A bite (1.65 – 1.8 s) is cut from the right; once the piece has flown off as the leaf,
            // the fruit closes up again (1.95 – 2.35 s) so it ends whole.
            val biteR = biteRadius(t)
            bitten.set(bodyPath)
            if (biteR > 0.3f) { bite.reset(); bite.addCircle(55f, -4f, biteR, Path.Direction.CW); bitten.op(bite, Path.Op.DIFFERENCE) }
            c.save()
            if (fillP < 1f) {
                // Stepped wipe: a bar that thickens upward and widens right in small jumps.
                val steps = 7f
                val q = (fillP * steps).toInt() / steps + 0.02f
                val right = -60f + 125f * easeOut(q)
                val top = 12f - 75f * easeInOut(q)
                val bottom = 16f + 46f * easeOut(min(1f, q * 1.4f))
                c.clipRect(-60f, top, right, bottom)
                if (q < 0.9f) c.clipRect(-60f, top, right - 18f * (1f - q), bottom + 1f)  // a notch on the leading edge
            }
            c.drawPath(bitten, ink)
            c.restore()
        }
        // 4. The bitten piece becomes a leaf: out to the right (1.7 – 1.9 s), circles (to 3.45 s), settles on top.
        if (t >= 1.7f) {
            val out = easeOut(seg(t, 1.7f, 1.9f))
            val ang = Math.toRadians(orbitAngle(t).toDouble())
            val r = 55f + 13f * out
            var x = (r * cos(ang)).toFloat(); var y = (r * sin(ang)).toFloat()
            var rot = orbitAngle(t)                      // tangent to the orbit
            val settle = easeInOut(seg(t, 3.3f, 3.65f))
            if (settle > 0f) {
                x += (13f - x) * settle; y += (-55f - y) * settle
                rot += (40f - rot % 360f) * settle
            }
            val s = 0.4f + 0.6f * out
            m.reset(); m.postScale(s, s); m.postRotate(rot); m.postTranslate(x, y)
            tmp.reset(); leafPath.transform(m, tmp)
            c.drawPath(tmp, ink)
        }
        // Stem: grows out of the top as the leaf lands (3.3 – 3.6 s).
        val sp = easeOut(seg(t, 3.3f, 3.6f))
        if (sp > 0f) {
            line.strokeWidth = 4f; line.strokeCap = Paint.Cap.ROUND
            tmp.reset(); tmp.moveTo(0f, -33f); tmp.quadTo(-1f, -33f - 9f * sp, 3f * sp, -33f - 16f * sp)
            c.drawPath(tmp, line)
            line.strokeCap = Paint.Cap.BUTT
        }
        // 5. "hello" grows in under the fruit (3.45 – 3.8 s).
        val wp = seg(t, 3.45f, 3.8f)
        if (wp > 0f) {
            word.textSize = 17f
            word.alpha = (255 * wp).toInt()
            c.save(); val ws = 0.55f + 0.45f * easeOut(wp); c.translate(0f, 80f); c.scale(ws, ws)
            c.drawText("hello", 0f, 0f, word)
            c.restore()
        }
        c.restore()
    }
}
