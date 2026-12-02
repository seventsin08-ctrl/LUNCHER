package com.luncher.home

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.RectF
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import kotlin.math.min

/**
 * Small animated pieces drawn inside the Dynamic Island (all plain Canvas, no bitmaps):
 * progress rings, a pulsing record dot, radar rings, check / cross marks, a lock that opens,
 * and an illuminated outline that traces the island's rounded edge. Every looping animation
 * stops when the view leaves the screen, so an idle island costs nothing.
 */
abstract class IslandAnim(ctx: Context) : View(ctx) {
    protected val d = ctx.resources.displayMetrics.density
    protected val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var loop: ValueAnimator? = null
    /** 0..1, repeating while on screen (for pulses, radar, scanning). */
    protected var phase = 0f
    open val loopMs = 0L

    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (loopMs > 0 && Motion.scale > 0f) loop = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = loopMs; repeatCount = ValueAnimator.INFINITE; interpolator = LinearInterpolator()
            addUpdateListener { phase = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    override fun onDetachedFromWindow() { loop?.cancel(); loop = null; super.onDetachedFromWindow() }
}

/** Circular progress (timer, charging, accessory battery, workout goal). [fraction] is read every frame. */
class ProgressRingView(ctx: Context, var color: Int, private val fraction: () -> Float, private val tick: Boolean = true) : IslandAnim(ctx) {
    private val r = RectF()
    /** Live rings (timer, stopwatch) redraw twice a second — never every frame. */
    private val again = object : Runnable { override fun run() { invalidate(); if (isAttachedToWindow) postDelayed(this, 500L) } }
    override fun onAttachedToWindow() { super.onAttachedToWindow(); if (tick) post(again) }
    override fun onDetachedFromWindow() { removeCallbacks(again); super.onDetachedFromWindow() }
    override fun onDraw(c: Canvas) {
        val sw = 2.6f * d
        val s = min(width, height) - sw
        r.set((width - s) / 2f, (height - s) / 2f, (width + s) / 2f, (height + s) / 2f)
        paint.style = Paint.Style.STROKE; paint.strokeWidth = sw; paint.strokeCap = Paint.Cap.ROUND
        paint.color = Color.argb(70, Color.red(color), Color.green(color), Color.blue(color))
        c.drawArc(r, 0f, 360f, false, paint)
        paint.color = color
        c.drawArc(r, -90f, 360f * fraction().coerceIn(0f, 1f), false, paint)
    }
}

/** Red dot that breathes (screen / voice recording). */
class PulseDotView(ctx: Context, private val color: Int = 0xFFFF453A.toInt()) : IslandAnim(ctx) {
    override val loopMs = 1400L
    override fun onDraw(c: Canvas) {
        val base = min(width, height) / 2f
        val k = 0.5f + 0.5f * kotlin.math.sin(phase * 2 * Math.PI).toFloat()
        paint.style = Paint.Style.FILL
        paint.color = Color.argb((60 * k).toInt(), Color.red(color), Color.green(color), Color.blue(color))
        c.drawCircle(width / 2f, height / 2f, base, paint)
        paint.color = color
        c.drawCircle(width / 2f, height / 2f, base * (0.5f + 0.08f * k), paint)
    }
}

/** Concentric radar rings with a glowing centre (find my device, searching). */
class RadarView(ctx: Context, private val color: Int = 0xFF30D158.toInt(), private val found: () -> Boolean = { false }) : IslandAnim(ctx) {
    override val loopMs = 1800L
    override fun onDraw(c: Canvas) {
        val cx = width / 2f; val cy = height / 2f; val max = min(width, height) / 2f
        paint.style = Paint.Style.STROKE; paint.strokeWidth = 1.6f * d
        for (i in 0 until 3) {
            val t = (phase + i / 3f) % 1f
            paint.color = Color.argb((200 * (1f - t)).toInt(), Color.red(color), Color.green(color), Color.blue(color))
            c.drawCircle(cx, cy, max * (0.2f + 0.8f * t), paint)
        }
        paint.style = Paint.Style.FILL; paint.color = color
        c.drawCircle(cx, cy, max * (if (found()) 0.28f else 0.16f), paint)
        paint.color = Color.argb(90, Color.red(color), Color.green(color), Color.blue(color))
        c.drawCircle(cx, cy, max * 0.3f, paint)
    }
}

/** A check (or cross) that draws itself in a circle: authentication / payment results. */
class CheckView(ctx: Context, private val success: Boolean) : IslandAnim(ctx) {
    private var k = 0f
    private val path = Path(); private val seg = Path(); private val pm = PathMeasure()
    private val color = if (success) 0xFF30D158.toInt() else 0xFFFF453A.toInt()
    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        ValueAnimator.ofFloat(0f, 1f).apply {
            duration = (520 * Motion.scale).toLong().coerceAtLeast(1); interpolator = DecelerateInterpolator(1.6f)
            addUpdateListener { k = it.animatedValue as Float; invalidate() }; start()
        }
    }
    override fun onDraw(c: Canvas) {
        val s = min(width, height).toFloat(); val ox = (width - s) / 2f; val oy = (height - s) / 2f
        paint.style = Paint.Style.STROKE; paint.strokeWidth = s * 0.08f; paint.strokeCap = Paint.Cap.ROUND
        paint.strokeJoin = Paint.Join.ROUND; paint.color = color
        c.drawArc(RectF(ox + s * 0.06f, oy + s * 0.06f, ox + s * 0.94f, oy + s * 0.94f), -90f, 360f * min(1f, k * 1.6f), false, paint)
        path.reset()
        if (success) { path.moveTo(ox + s * 0.30f, oy + s * 0.52f); path.lineTo(ox + s * 0.45f, oy + s * 0.66f); path.lineTo(ox + s * 0.71f, oy + s * 0.38f) }
        else { path.moveTo(ox + s * 0.35f, oy + s * 0.35f); path.lineTo(ox + s * 0.65f, oy + s * 0.65f); path.moveTo(ox + s * 0.65f, oy + s * 0.35f); path.lineTo(ox + s * 0.35f, oy + s * 0.65f) }
        pm.setPath(path, false); seg.reset()
        var left = ((k - 0.35f) / 0.65f).coerceIn(0f, 1f)
        do { val len = pm.length; pm.getSegment(0f, len * left, seg, true) } while (pm.nextContour())
        c.drawPath(seg, paint)
    }
}

/** A padlock that scans, then opens ([unlocked]) — a presentation of a real BiometricPrompt result. */
class LockView(ctx: Context, var unlocked: Boolean = false, private val scanning: Boolean = true) : IslandAnim(ctx) {
    override val loopMs = if (scanning) 1200L else 0L
    private var open = 0f
    fun animateOpen() {
        unlocked = true
        ValueAnimator.ofFloat(0f, 1f).apply {
            duration = (380 * Motion.scale).toLong().coerceAtLeast(1); interpolator = DecelerateInterpolator()
            addUpdateListener { open = it.animatedValue as Float; invalidate() }; start()
        }
    }
    override fun onDraw(c: Canvas) {
        val s = min(width, height).toFloat(); val cx = width / 2f; val cy = height / 2f
        val col = if (unlocked) 0xFF30D158.toInt() else Color.WHITE
        paint.color = col; paint.style = Paint.Style.STROKE; paint.strokeWidth = s * 0.08f; paint.strokeCap = Paint.Cap.ROUND
        val shackle = RectF(cx - s * 0.18f, cy - s * 0.38f - open * s * 0.12f, cx + s * 0.18f, cy + s * 0.02f - open * s * 0.12f)
        c.drawArc(shackle, 180f, 180f, false, paint)
        paint.style = Paint.Style.FILL
        c.drawRoundRect(RectF(cx - s * 0.28f, cy - s * 0.08f, cx + s * 0.28f, cy + s * 0.34f), s * 0.06f, s * 0.06f, paint)
        if (scanning && !unlocked) {
            // Scanning ring sweeping around the lock (decorative).
            paint.style = Paint.Style.STROKE; paint.strokeWidth = s * 0.04f; paint.color = 0xFF64D2FF.toInt()
            c.drawArc(RectF(cx - s * 0.47f, cy - s * 0.47f, cx + s * 0.47f, cy + s * 0.47f), 360f * phase - 90f, 90f, false, paint)
        }
    }
}

/**
 * Thin illuminated line that travels once around the island's rounded outline in the activity's
 * colour (cyan for navigation, green for charging, red for recording…), then fades.
 */
class EdgeTraceView(ctx: Context) : View(ctx) {
    private val d = ctx.resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val path = Path(); private val seg = Path(); private val pm = PathMeasure()
    private var t = -1f
    private var color = Color.WHITE
    private var anim: ValueAnimator? = null
    var enabledTrace = true
    init { isClickable = false; importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }

    fun trace(c: Int) {
        if (!enabledTrace || Motion.scale <= 0f || width == 0) return
        color = c
        anim?.cancel()
        anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = (900 * Motion.scale).toLong(); interpolator = DecelerateInterpolator(1.2f)
            addUpdateListener { t = it.animatedValue as Float; invalidate() }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(a: android.animation.Animator) { t = -1f; invalidate() }
            })
            start()
        }
    }

    override fun onDetachedFromWindow() { anim?.cancel(); super.onDetachedFromWindow() }

    override fun onDraw(c: Canvas) {
        if (t < 0f) return
        val inset = 1.2f * d
        val r = min(height / 2f, 40f * d)
        path.reset(); path.addRoundRect(RectF(inset, inset, width - inset, height - inset), r - inset, r - inset, Path.Direction.CW)
        pm.setPath(path, true)
        val len = pm.length
        val head = len * t; val tail = (head - len * 0.28f)
        val alpha = if (t < 0.8f) 1f else (1f - t) / 0.2f
        paint.strokeWidth = 2f * d
        paint.color = Color.argb((230 * alpha).toInt(), Color.red(color), Color.green(color), Color.blue(color))
        seg.reset()
        if (tail >= 0) pm.getSegment(tail, head, seg, true)
        else { pm.getSegment(len + tail, len, seg, true); pm.getSegment(0f, head, seg, true) }
        c.drawPath(seg, paint)
    }
}

/** Big expanded-state centrepieces for the demo and real activities. */
object IslandViews {
    fun big(ctx: Context, view: View, title: String, subtitle: String, accent: Int, demo: Boolean): View {
        val d = ctx.resources.displayMetrics.density
        fun dp(v: Int) = (v * d).toInt()
        val row = android.widget.LinearLayout(ctx).apply { orientation = android.widget.LinearLayout.HORIZONTAL; gravity = android.view.Gravity.CENTER_VERTICAL }
        row.addView(view, android.widget.LinearLayout.LayoutParams(dp(64), dp(64)))
        val col = android.widget.LinearLayout(ctx).apply { orientation = android.widget.LinearLayout.VERTICAL }
        col.addView(android.widget.TextView(ctx).apply { text = title; textSize = 20f; setTextColor(Color.WHITE)
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD) })
        col.addView(android.widget.TextView(ctx).apply { text = subtitle; textSize = 14f; setTextColor(0xB3FFFFFF.toInt()) })
        if (demo) col.addView(demoBadge(ctx))
        row.addView(col, android.widget.LinearLayout.LayoutParams(0, android.view.ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(16) })
        @Suppress("UNUSED_EXPRESSION") accent
        return row
    }

    /** "DEMO" tag so simulated data can never be mistaken for real data. */
    fun demoBadge(ctx: Context) = android.widget.TextView(ctx).apply {
        text = "DEMO DATA"; textSize = 10f; setTextColor(Color.BLACK)
        typeface = android.graphics.Typeface.DEFAULT_BOLD
        val d = ctx.resources.displayMetrics.density
        setPadding((6 * d).toInt(), (2 * d).toInt(), (6 * d).toInt(), (2 * d).toInt())
        background = android.graphics.drawable.GradientDrawable().apply { cornerRadius = 6 * d; setColor(0xFFFFD60A.toInt()) }
        layoutParams = android.widget.LinearLayout.LayoutParams(android.view.ViewGroup.LayoutParams.WRAP_CONTENT, android.view.ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = (6 * d).toInt() }
    }
}
