package com.luncher.home

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ComposeShader
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.SweepGradient
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin

/**
 * The Dynamic Island's accent colour (Timer, Stopwatch, timer panels, the side bubble…), which used to be a
 * fixed orange. Pure colour maths here is unit-tested; [color] is what the island draws with right now.
 */
object IslandAccent {
    const val DEFAULT = 0xFFFF9F0A.toInt()

    /** The colour in use (set from Settings by the launcher). */
    @Volatile var color: Int = DEFAULT

    /** Opaque, and bright enough to read on the black island: brightness is lifted to at least 0.62. */
    fun readable(c: Int): Int {
        val r = (c shr 16) and 0xFF; val g = (c shr 8) and 0xFF; val b = c and 0xFF
        val max = maxOf(r, g, b)
        if (max >= MIN_V255) return (0xFF shl 24) or (c and 0xFFFFFF)
        if (max == 0) return (0xFF shl 24) or (MIN_V255 shl 16) or (MIN_V255 shl 8) or MIN_V255
        val k = MIN_V255.toFloat() / max
        fun ch(v: Int) = (v * k + 0.5f).toInt().coerceIn(0, 255)
        return (0xFF shl 24) or (ch(r) shl 16) or (ch(g) shl 8) or ch(b)
    }

    /** [c] with alpha [a] (0–255), for tinted pill backgrounds. */
    fun withAlpha(c: Int, a: Int): Int = (a.coerceIn(0, 255) shl 24) or (c and 0xFFFFFF)

    fun hex(c: Int): String = "#%06X".format(c and 0xFFFFFF)

    private const val MIN_V255 = 158   // 0.62 × 255
}

/** A hue/saturation disc: angle is the hue, distance from the centre the saturation. */
class ColorWheelView(ctx: Context, initial: Int, private val onChange: (Int) -> Unit) : View(ctx) {
    private val hsv = FloatArray(3).also { Color.colorToHSV(initial, it); if (it[2] < 0.05f) it[2] = 1f }
    private val disc = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shade = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = Color.WHITE }
    private val knob = Paint(Paint.ANTI_ALIAS_FLAG)
    private val d = ctx.resources.displayMetrics.density

    init { contentDescription = "Colour wheel" }

    val value: Float get() = hsv[2]
    val current: Int get() = Color.HSVToColor(hsv)

    fun setValue(v: Float) { hsv[2] = v.coerceIn(0.05f, 1f); invalidate(); onChange(current) }

    override fun onMeasure(w: Int, h: Int) {
        val s = MeasureSpec.getSize(w)
        setMeasuredDimension(s, min(s, (260 * d).toInt()))
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        val cx = w / 2f; val cy = h / 2f; val r = radius()
        val hues = IntArray(13) { Color.HSVToColor(floatArrayOf((it * 30f) % 360f, 1f, 1f)) }
        disc.shader = ComposeShader(SweepGradient(cx, cy, hues, null),
            RadialGradient(cx, cy, r, Color.WHITE, 0x00FFFFFF, Shader.TileMode.CLAMP), PorterDuff.Mode.SRC_OVER)
    }

    private fun radius() = min(width, height) / 2f - 14 * d

    override fun onDraw(c: Canvas) {
        val cx = width / 2f; val cy = height / 2f; val r = radius()
        c.drawCircle(cx, cy, r, disc)
        // Darken the whole disc for the brightness slider.
        shade.color = Color.argb(((1f - hsv[2]) * 255).toInt(), 0, 0, 0)
        c.drawCircle(cx, cy, r, shade)
        val a = Math.toRadians(hsv[0].toDouble())
        val kx = cx + (cos(a) * hsv[1] * r).toFloat(); val ky = cy + (sin(a) * hsv[1] * r).toFloat()
        knob.color = current
        c.drawCircle(kx, ky, 13 * d, knob)
        ring.strokeWidth = 3 * d; c.drawCircle(kx, ky, 13 * d, ring)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN) parent?.requestDisallowInterceptTouchEvent(true)
        if (e.actionMasked == MotionEvent.ACTION_DOWN || e.actionMasked == MotionEvent.ACTION_MOVE) {
            val dx = e.x - width / 2f; val dy = e.y - height / 2f
            var deg = Math.toDegrees(atan2(dy, dx).toDouble()).toFloat(); if (deg < 0) deg += 360f
            hsv[0] = deg; hsv[1] = (hypot(dx, dy) / radius()).coerceIn(0f, 1f)
            invalidate(); onChange(current)
            return true
        }
        return e.actionMasked == MotionEvent.ACTION_UP || super.onTouchEvent(e)
    }

    companion object {
        /**
         * A dark sheet with the wheel, a brightness slider, a live preview of an island pill, and Reset / Done.
         * [preview] labels the pill ("Timer", …). [onPick] receives the colour on Done.
         */
        fun show(act: Activity, title: String, initial: Int, reset: Int, preview: String, liftOnBlack: Boolean = true, onPick: (Int) -> Unit) {
            val d = act.resources.displayMetrics.density
            fun dp(v: Int) = (v * d).toInt()
            val dlg = Dialog(act)
            val col = LinearLayout(act).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(20), dp(18), dp(20), dp(14))
                background = GradientDrawable().apply { cornerRadius = 26 * d; setColor(0xFF1C1C1E.toInt()) }
            }
            col.addView(TextView(act).apply {
                text = title; setTextColor(Color.WHITE); textSize = 18f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            })
            // Preview: the colour as the island will draw it (lifted to stay readable on black).
            val pill = LinearLayout(act).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(16), dp(8), dp(16), dp(8))
                background = GradientDrawable().apply { cornerRadius = 22 * d; setColor(Color.BLACK); setStroke(dp(1), 0x33FFFFFF) }
            }
            val dot = View(act)
            val name = TextView(act).apply { text = preview; setTextColor(Color.WHITE); textSize = 15f; setPadding(dp(10), 0, dp(14), 0) }
            val action = TextView(act).apply { text = "Start"; textSize = 15f; typeface = Typeface.create("sans-serif-medium", Typeface.BOLD) }
            pill.addView(dot, LinearLayout.LayoutParams(dp(18), dp(18))); pill.addView(name); pill.addView(action)
            val hex = TextView(act).apply { setTextColor(0x99FFFFFF.toInt()); textSize = 13f; gravity = Gravity.CENTER }
            var picked = initial
            fun paint(c: Int) {
                picked = c
                val r = if (liftOnBlack) IslandAccent.readable(c) else (c or 0xFF000000.toInt())
                dot.background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(r) }
                action.setTextColor(r)
                hex.text = if (r != (c or 0xFF000000.toInt())) "${IslandAccent.hex(c)} · shown as ${IslandAccent.hex(r)} so it reads on black" else IslandAccent.hex(c)
            }
            val wheel = ColorWheelView(act, initial) { paint(it) }
            col.addView(wheel, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(12) })
            col.addView(TextView(act).apply { text = "Brightness"; setTextColor(0xB3FFFFFF.toInt()); textSize = 13f },
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })
            val bright = SeekBar(act).apply {
                max = 100; progress = (wheel.value * 100).toInt()
                contentDescription = "Brightness"
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(sb: SeekBar, p: Int, user: Boolean) { if (user) wheel.setValue(p / 100f) }
                    override fun onStartTrackingTouch(sb: SeekBar) {}
                    override fun onStopTrackingTouch(sb: SeekBar) {}
                })
            }
            col.addView(bright)
            col.addView(pill, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                gravity = Gravity.CENTER_HORIZONTAL; topMargin = dp(12) })
            col.addView(hex, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6) })
            val buttons = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.END }
            fun btn(t: String, c: Int, f: () -> Unit) = TextView(act).apply {
                text = t; setTextColor(c); textSize = 16f; gravity = Gravity.CENTER
                setPadding(dp(16), 0, dp(16), 0); minHeight = dp(48); setOnClickListener { f() }
            }
            buttons.addView(btn("Reset", 0xB3FFFFFF.toInt()) { onPick(reset); dlg.dismiss() })
            buttons.addView(btn("Cancel", 0xB3FFFFFF.toInt()) { dlg.dismiss() })
            buttons.addView(btn("Done", 0xFF0A84FF.toInt()) { onPick(picked or 0xFF000000.toInt()); dlg.dismiss() })
            col.addView(buttons, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(48)).apply { topMargin = dp(8) })
            paint(initial)
            dlg.setContentView(col)
            dlg.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            dlg.window?.setLayout((act.resources.displayMetrics.widthPixels * 0.9f).toInt(), LinearLayout.LayoutParams.WRAP_CONTENT)
            dlg.show()
        }
    }
}
