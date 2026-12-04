package com.luncher.home

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.Build
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.roundToInt

/**
 * The phone's flashlight, as the system reports it. The island only ever shows what the hardware
 * confirmed (through CameraManager's torch callback), never what we asked for: if turning it on
 * fails, the island doesn't say "on".
 */
object TorchLink {
    /** Confirmed on/off and strength (1..maxLevel), updated from the system's torch callback. */
    var on = false
        private set
    var level = 1
        private set
    private val listeners = LinkedHashSet<() -> Unit>()
    fun listen(l: () -> Unit) { listeners += l }
    fun unlisten(l: () -> Unit) { listeners -= l }
    private fun emit() { for (l in listeners.toList()) l() }

    fun confirmed(enabled: Boolean) { if (on != enabled) { on = enabled; emit() } }
    fun confirmedLevel(l: Int) { if (level != l) { level = l; emit() } }

    private fun cm(ctx: Context) = ctx.getSystemService(CameraManager::class.java)

    fun cameraId(ctx: Context): String? = runCatching {
        val cm = cm(ctx) ?: return null
        cm.cameraIdList.firstOrNull { cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true }
    }.getOrNull()

    /** How many strength steps the flashlight has (1 = on/off only; strength needs Android 13 and phone support). */
    fun maxLevel(ctx: Context): Int {
        if (Build.VERSION.SDK_INT < 33) return 1
        val id = cameraId(ctx) ?: return 1
        return runCatching {
            cm(ctx)?.getCameraCharacteristics(id)?.get(CameraCharacteristics.FLASH_INFO_STRENGTH_MAXIMUM_LEVEL) ?: 1
        }.getOrDefault(1).coerceAtLeast(1)
    }

    /** Asks for a strength. Returns false if the phone refused (nothing is shown as changed then). */
    fun setLevel(ctx: Context, l: Int): Boolean {
        if (Build.VERSION.SDK_INT < 33) return false
        val id = cameraId(ctx) ?: return false
        val max = maxLevel(ctx)
        if (max <= 1) return false
        return runCatching { cm(ctx)?.turnOnTorchWithStrengthLevel(id, l.coerceIn(1, max)) }.isSuccess
    }
}

/**
 * The light inside the open flashlight island: a soft beam that grows up from a torch glyph.
 * Its brightness and width follow the confirmed flashlight level, eased over ~140 ms. It is drawn
 * entirely inside this view (and the island clips it), so nothing spills out of the shape.
 */
class TorchBeamView(ctx: Context) : View(ctx) {
    private val d = ctx.resources.displayMetrics.density
    private val beam = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG)
    private val body = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private var shown = 0f
    private var anim: ValueAnimator? = null
    private var beamShader: Shader? = null
    private var glowShader: Shader? = null
    private var shaderH = -1

    /** Target brightness 0..1 (0 = off). */
    fun setLight(v: Float, animate: Boolean = true) {
        val t = v.coerceIn(0f, 1f)
        anim?.cancel()
        if (!animate || Motion.scale <= 0f) { shown = t; invalidate(); return }
        // Reverses from what's on screen now, never from an old end point.
        anim = ValueAnimator.ofFloat(shown, t).apply {
            duration = (140 * Motion.scale).toLong()
            interpolator = DecelerateInterpolator(1.6f)
            addUpdateListener { shown = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    override fun onDetachedFromWindow() { anim?.cancel(); super.onDetachedFromWindow() }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val cx = w / 2f
        val headY = h - 30f * d
        if (shaderH != height) {
            shaderH = height
            beamShader = LinearGradient(0f, headY, 0f, 0f, Color.argb(255, 255, 244, 214), Color.TRANSPARENT, Shader.TileMode.CLAMP)
            glowShader = RadialGradient(cx, headY, 46f * d, Color.argb(255, 255, 236, 190), Color.TRANSPARENT, Shader.TileMode.CLAMP)
        }
        val k = shown
        if (k > 0.01f) {
            // Beam: a cone from the torch head upward; wider and brighter with more strength.
            val half = w * (0.16f + 0.3f * k)
            path.reset()
            path.moveTo(cx - 9f * d, headY); path.lineTo(cx + 9f * d, headY)
            path.lineTo(cx + half, 0f); path.lineTo(cx - half, 0f); path.close()
            beam.shader = beamShader; beam.alpha = (170 * k).roundToInt()
            c.drawPath(path, beam)
            glow.shader = glowShader; glow.alpha = (200 * k).roundToInt()
            c.drawCircle(cx, headY, 46f * d, glow)
        }
        // The torch itself (dim when off).
        body.color = if (k > 0.01f) Color.WHITE else 0xFF8E8E93.toInt()
        c.drawRoundRect(cx - 9f * d, headY, cx + 9f * d, headY + 8f * d, 2f * d, 2f * d, body)
        c.drawRoundRect(cx - 6f * d, headY + 8f * d, cx + 6f * d, h - 4f * d, 3f * d, 3f * d, body)
        body.color = if (k > 0.01f) 0xFFFFD60A.toInt() else 0xFF3A3A3C.toInt()
        c.drawCircle(cx, headY + 14f * d, 2.4f * d, body)
    }
}

/**
 * The open flashlight island: tall and narrow. The beam shows the confirmed light; drag up or down
 * on it to change strength (only on phones that support it); the round button turns it on or off.
 */
class TorchPanel(
    private val ctx: android.app.Activity,
    private val setOn: (Boolean) -> Boolean,
    private val onCollapse: () -> Unit
) : LinearLayout(ctx) {
    private val d = ctx.resources.displayMetrics.density
    private fun dp(v: Int) = (v * d).roundToInt()
    private val max = TorchLink.maxLevel(ctx)
    private val beam = TorchBeamView(ctx)
    private val caption = TextView(ctx).apply {
        setTextColor(0xCCFFFFFF.toInt()); textSize = 13f; gravity = Gravity.CENTER
        fontFeatureSettings = "tnum"
    }
    private val power = FrameLayout(ctx).apply {
        isClickable = true; isFocusable = true
        addView(ImageView(ctx).apply { setImageResource(R.drawable.ic_cc_flashlight) },
            FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER))
    }
    private val sync: () -> Unit = { post { show(true) } }

    init {
        orientation = VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
        setPadding(dp(12), dp(14), dp(12), dp(14))
        addView(beam, LayoutParams(LayoutParams.MATCH_PARENT, dp(150)))
        addView(caption, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6) })
        val row = LinearLayout(ctx).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER }
        row.addView(power, LayoutParams(dp(54), dp(54)))
        val close = TextView(ctx).apply {
            text = "Done"; setTextColor(Color.WHITE); textSize = 14f; gravity = Gravity.CENTER
            background = GradientDrawable().apply { cornerRadius = dp(22).toFloat(); setColor(0xFF2C2C2E.toInt()) }
            isClickable = true; contentDescription = "Close the flashlight panel"
            setOnClickListener { onCollapse() }
        }
        row.addView(close, LayoutParams(dp(74), dp(44)).apply { marginStart = dp(12) })
        addView(row, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10) })

        power.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> Motion.scaleTo(v, 0.9f, Motion.SNAPPY)
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> Motion.scaleTo(v, 1f, Motion.BOUNCY)
            }
            false
        }
        power.setOnClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
            if (!setOn(!TorchLink.on)) caption.text = "Flashlight isn't available right now"
            // The look changes when the phone confirms it (torch callback), not before.
        }
        if (max > 1) {
            beam.contentDescription = "Flashlight strength. Drag up or down to change"
            var startY = 0f; var startLevel = 1
            beam.setOnTouchListener { v, e ->
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> { startY = e.y; startLevel = TorchLink.level; v.parent?.requestDisallowInterceptTouchEvent(true) }
                    MotionEvent.ACTION_MOVE -> {
                        if (!TorchLink.on) return@setOnTouchListener true
                        val steps = ((startY - e.y) / v.height * max * 1.2f).roundToInt()
                        val want = (startLevel + steps).coerceIn(1, max)
                        if (want != TorchLink.level && TorchLink.setLevel(ctx, want))
                            v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    }
                }
                true
            }
        } else beam.contentDescription = "Flashlight"
        show(false)
    }

    private fun show(animate: Boolean) {
        val on = TorchLink.on
        val k = if (!on) 0f else if (max > 1) 0.35f + 0.65f * (TorchLink.level - 1f) / (max - 1f) else 1f
        beam.setLight(k, animate)
        caption.text = when {
            !on -> "Off"
            max > 1 -> "${(100f * TorchLink.level / max).roundToInt()}% · drag the light"
            else -> "On"
        }
        power.background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(if (on) Color.WHITE else 0xFF3A3A3C.toInt()) }
        (power.getChildAt(0) as ImageView).setColorFilter(if (on) 0xFF1C1C1E.toInt() else Color.WHITE)
        power.contentDescription = if (on) "Turn the flashlight off" else "Turn the flashlight on"
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); TorchLink.listen(sync); show(false) }
    override fun onDetachedFromWindow() { TorchLink.unlisten(sync); super.onDetachedFromWindow() }
}
