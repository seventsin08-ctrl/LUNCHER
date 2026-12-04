package com.luncher.home

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.widget.Scroller
import kotlin.math.abs
import kotlin.math.roundToInt

private const val TIMER_ORANGE = 0xFFFF9F0A.toInt()

/**
 * iPhone-style timer ruler: a strip of minute ticks you drag sideways. The minute under the
 * orange marker is the time; ticks up to it glow orange, the rest are dim, and the ends fade out.
 */
class TimerRulerView(ctx: Context, start: Int, private val maxMin: Int = 180, private val onChange: (Int) -> Unit) : View(ctx) {
    private val d = ctx.resources.displayMetrics.density
    private val step = 12f * d                       // px per minute
    private val tick = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND; strokeWidth = 2.4f * d }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER; textSize = 17f * d
        typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
    }
    private val marker = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = TIMER_ORANGE }
    private val fadePaint = Paint().apply { xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.DST_IN) }
    private val tri = Path()
    private val scroller = Scroller(ctx)
    private var vt: VelocityTracker? = null
    private var lastX = 0f
    private var dragging = false

    /** Position in minutes (fractional while moving). */
    private var pos = start.coerceIn(1, maxMin).toFloat()
    val minutes get() = pos.roundToInt().coerceIn(1, maxMin)
    private var lastTick = minutes

    fun set(m: Int) { scroller.forceFinished(true); pos = m.coerceIn(1, maxMin).toFloat(); lastTick = minutes; invalidate() }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        // Soft fade at both ends, like the picker in Control Center.
        fadePaint.shader = LinearGradient(0f, 0f, w.toFloat(), 0f,
            intArrayOf(Color.TRANSPARENT, Color.BLACK, Color.BLACK, Color.TRANSPARENT),
            floatArrayOf(0f, 0.18f, 0.82f, 1f), Shader.TileMode.CLAMP)
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val cx = w / 2f
        val save = c.saveLayer(0f, 0f, w, height.toFloat(), null)
        val labelY = 20f * d
        val top = 30f * d; val bot = top + 34f * d
        val first = (pos - cx / step).toInt() - 1
        val last = (pos + cx / step).toInt() + 1
        for (m in first..last) {
            if (m < 0 || m > maxMin) continue
            val x = cx + (m - pos) * step
            val on = m <= pos + 0.5f
            tick.color = if (on) TIMER_ORANGE else Color.argb(110, 255, 159, 10)
            c.drawLine(x, top, x, bot, tick)
            if (m % 5 == 0) {
                text.color = if (abs(m - pos) < 2.5f) Color.argb(235, 255, 190, 120) else Color.argb(150, 255, 159, 10)
                c.drawText(if (m >= 60 && m % 60 == 0) "${m / 60}h" else "$m", x, labelY, text)
            }
        }
        c.drawRect(0f, 0f, w, height.toFloat(), fadePaint)
        c.restoreToCount(save)
        // The marker under the centre.
        val ty = bot + 7f * d; val s = 7f * d
        tri.reset(); tri.moveTo(cx, ty); tri.lineTo(cx + s, ty + s * 1.1f); tri.lineTo(cx - s, ty + s * 1.1f); tri.close()
        c.drawPath(tri, marker)
    }

    override fun onMeasure(wm: Int, hm: Int) {
        setMeasuredDimension(MeasureSpec.getSize(wm), (82 * d).toInt())
    }

    private fun moved() {
        val m = minutes
        if (m != lastTick) {
            lastTick = m
            performHapticFeedback(if (android.os.Build.VERSION.SDK_INT >= 27) HapticFeedbackConstants.TEXT_HANDLE_MOVE else HapticFeedbackConstants.CLOCK_TICK)
            onChange(m)
        }
        invalidate()
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                scroller.forceFinished(true); lastX = e.x; dragging = true
                vt?.recycle(); vt = VelocityTracker.obtain(); vt?.addMovement(e)
                parent?.requestDisallowInterceptTouchEvent(true)
            }
            MotionEvent.ACTION_MOVE -> {
                vt?.addMovement(e)
                pos = (pos - (e.x - lastX) / step).coerceIn(1f, maxMin.toFloat())
                lastX = e.x; moved()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                dragging = false
                vt?.addMovement(e); vt?.computeCurrentVelocity(1000)
                val v = vt?.xVelocity ?: 0f
                vt?.recycle(); vt = null
                // Fling, then land exactly on a minute.
                val startPx = (pos * step).toInt()
                scroller.fling(startPx, 0, (-v).toInt(), 0, (1 * step).toInt(), (maxMin * step).toInt(), 0, 0)
                val end = scroller.finalX / step
                scroller.finalX = (end.roundToInt().coerceIn(1, maxMin) * step).toInt()
                postInvalidateOnAnimation()
            }
        }
        return true
    }

    override fun computeScroll() {
        if (!dragging && scroller.computeScrollOffset()) {
            pos = scroller.currX / step
            moved()
            postInvalidateOnAnimation()
        } else if (!dragging && abs(pos - pos.roundToInt()) > 0.001f) {
            pos = pos.roundToInt().toFloat(); moved()
        }
    }
}

/** Little drawn symbols for the timer buttons: pause, play, close (X) and a bell. */
class TimerGlyph(ctx: Context, var kind: String, var color: Int) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val path = Path()
    override fun onDraw(c: Canvas) {
        val s = minOf(width, height).toFloat()
        val cx = width / 2f; val cy = height / 2f
        p.color = color
        when (kind) {
            "pause" -> {
                p.style = Paint.Style.FILL
                val bw = s * 0.12f; val bh = s * 0.36f; val gap = s * 0.08f
                c.drawRoundRect(cx - gap - bw, cy - bh / 2, cx - gap, cy + bh / 2, bw / 2, bw / 2, p)
                c.drawRoundRect(cx + gap, cy - bh / 2, cx + gap + bw, cy + bh / 2, bw / 2, bw / 2, p)
            }
            "play" -> {
                p.style = Paint.Style.FILL
                val r = s * 0.2f
                path.reset(); path.moveTo(cx - r * 0.75f, cy - r); path.lineTo(cx + r * 1.05f, cy); path.lineTo(cx - r * 0.75f, cy + r); path.close()
                c.drawPath(path, p)
            }
            "close" -> {
                p.style = Paint.Style.STROKE; p.strokeWidth = s * 0.085f
                val r = s * 0.15f
                c.drawLine(cx - r, cy - r, cx + r, cy + r, p); c.drawLine(cx + r, cy - r, cx - r, cy + r, p)
            }
            "bell" -> {
                p.style = Paint.Style.FILL
                val r = s * 0.34f
                path.reset()
                path.moveTo(cx - r, cy + r * 0.55f)
                path.quadTo(cx - r * 0.7f, cy + r * 0.25f, cx - r * 0.7f, cy - r * 0.1f)
                path.quadTo(cx - r * 0.7f, cy - r * 0.85f, cx, cy - r * 0.85f)
                path.quadTo(cx + r * 0.7f, cy - r * 0.85f, cx + r * 0.7f, cy - r * 0.1f)
                path.quadTo(cx + r * 0.7f, cy + r * 0.25f, cx + r, cy + r * 0.55f)
                path.close()
                c.drawPath(path, p)
                c.drawCircle(cx, cy + r * 0.78f, r * 0.2f, p)
            }
        }
    }
}

/**
 * Orange progress line running around the edge of the open island (the time that's left),
 * with the used-up part in dark grey — like the iPhone timer Live Activity.
 */
class IslandBorderProgress(ctx: Context) {
    private val d = ctx.resources.displayMetrics.density
    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; color = 0xFF3A3A3C.toInt() }
    private val bar = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; color = TIMER_ORANGE }
    private val path = Path()
    private val seg = Path()
    private val pm = PathMeasure()
    private val r = RectF()
    private var kL = Float.NaN
    private var kT = 0f
    private var kW = 0f
    private var kH = 0f
    private var kR = 0f
    private var len = 0f

    fun draw(c: Canvas, left: Float, top: Float, w: Float, h: Float, radius: Float, fraction: Float, color: Int = TIMER_ORANGE) {
        val sw = 5f * d
        track.strokeWidth = sw; bar.strokeWidth = sw; bar.color = color
        // Compared as numbers: no string built every frame.
        if (left != kL || top != kT || w != kW || h != kH || radius != kR) {
            kL = left; kT = top; kW = w; kH = h; kR = radius
            val i = sw / 2f + 2f * d
            r.set(left + i, top + i, left + w - i, top + h - i)
            val rad = (radius - i).coerceAtLeast(0f).coerceAtMost(minOf(r.width(), r.height()) / 2f)
            // Starts at the top centre and runs clockwise.
            path.reset()
            path.moveTo(r.centerX(), r.top)
            path.lineTo(r.right - rad, r.top)
            path.arcTo(r.right - 2 * rad, r.top, r.right, r.top + 2 * rad, -90f, 90f, false)
            path.lineTo(r.right, r.bottom - rad)
            path.arcTo(r.right - 2 * rad, r.bottom - 2 * rad, r.right, r.bottom, 0f, 90f, false)
            path.lineTo(r.left + rad, r.bottom)
            path.arcTo(r.left, r.bottom - 2 * rad, r.left + 2 * rad, r.bottom, 90f, 90f, false)
            path.lineTo(r.left, r.top + rad)
            path.arcTo(r.left, r.top, r.left + 2 * rad, r.top + 2 * rad, 180f, 90f, false)
            path.close()
            pm.setPath(path, false)
            len = pm.length
        }
        val f = fraction.coerceIn(0f, 1f)
        val gap = sw * 1.6f
        // Used-up part (grey), then what's left (orange).
        if (f < 1f) {
            seg.reset(); pm.getSegment(len * f + gap, len - gap, seg, true); c.drawPath(seg, track)
        }
        if (f > 0f) {
            seg.reset(); pm.getSegment(0f, (len * f).coerceAtLeast(0.5f), seg, true); c.drawPath(seg, bar)
        }
    }
}
