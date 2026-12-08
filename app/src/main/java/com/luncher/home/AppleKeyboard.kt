package com.luncher.home

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.roundToInt

/**
 * An iPhone-style keyboard drawn by the launcher (dark mode): letters with a pop-up bubble over the key you press,
 * ⇧ shift (double-tap = caps lock), ⌫ that repeats when held, a 123 page with numbers, maths and symbols,
 * 🌐 to switch to the phone's own keyboard, space and a blue "go" key. Keys rise in when it opens.
 */
class AppleKeyboard(ctx: Context) : FrameLayout(ctx) {
    var onText: ((String) -> Unit)? = null
    var onBackspace: (() -> Unit)? = null
    var onGo: (() -> Unit)? = null
    var onGlobe: (() -> Unit)? = null
    var goLabel = "go"; set(v) { field = v; build() }
    /** Key height in dp (Settings › Search › Keyboard Key Height). */
    var keyHeightDp = 50f; set(v) { field = v; build() }

    private val d = ctx.resources.displayMetrics.density
    private fun dp(v: Float) = (v * d).roundToInt()
    private val spring: android.view.animation.Interpolator get() = Motion.ease()
    private val rows = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(4f), dp(10f), dp(4f), dp(8f)) }
    private val bubble = TextView(ctx).apply {
        textSize = 30f; setTextColor(Color.WHITE); gravity = Gravity.CENTER; typeface = Typeface.create("sans-serif", Typeface.NORMAL)
        background = GradientDrawable().apply { cornerRadius = dp(10f).toFloat(); setColor(0xFF6E6E73.toInt()) }
        elevation = dp(8f).toFloat(); visibility = View.GONE
    }
    private var page = 0          // 0 letters, 1 numbers, 2 more symbols
    private var shift = false
    private var caps = false
    private var lastShiftTap = 0L
    private val h = Handler(Looper.getMainLooper())

    // iOS dark keyboard colours: lighter letter keys, darker function keys, a soft shadow under each.
    private val letterCol = 0xFF5B5B5F.toInt()
    private val funcCol = 0xFF39393C.toInt()
    private val goCol = 0xFF0A84FF.toInt()

    init {
        clipChildren = false; clipToPadding = false
        background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0xE6202023.toInt(), 0xF2161618.toInt())).apply {
            cornerRadius = dp(24f).toFloat() }
        addView(rows, LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        addView(bubble, LayoutParams(dp(52f), dp(60f)))
        build()
    }

    private fun keyBg(color: Int): LayerDrawable {
        val shadow = GradientDrawable().apply { cornerRadius = dp(6f).toFloat(); setColor(0x80000000.toInt()) }
        val face = GradientDrawable().apply { cornerRadius = dp(6f).toFloat(); setColor(color) }
        return LayerDrawable(arrayOf(shadow, face)).apply { setLayerInset(1, 0, 0, 0, dp(1.2f)) }
    }

    private fun key(label: String, weight: Float, color: Int, size: Float = 22f, popup: Boolean = false, fn: () -> Unit): TextView =
        TextView(context).apply {
            text = label; textSize = size * (keyHeightDp / 50f).coerceIn(0.8f, 1.25f); setTextColor(Color.WHITE); gravity = Gravity.CENTER
            typeface = Typeface.create("sans-serif", if (size < 18f) Typeface.BOLD else Typeface.NORMAL)
            background = keyBg(color); includeFontPadding = false
            setOnTouchListener { v, e ->
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                        if (popup) showBubble(v, label) else { v.alpha = 0.6f }
                        if (label == "⌫") { fn(); h.postDelayed(repeat, 420) }
                    }
                    MotionEvent.ACTION_UP -> {
                        hideBubble(); v.alpha = 1f; h.removeCallbacks(repeat)
                        if (label != "⌫") fn()
                    }
                    MotionEvent.ACTION_CANCEL -> { hideBubble(); v.alpha = 1f; h.removeCallbacks(repeat) }
                }
                true
            }
            layoutParams = LinearLayout.LayoutParams(0, dp(keyHeightDp), weight).apply { setMargins(dp(2.5f), dp(5f), dp(2.5f), dp(5f)) }
        }

    private val repeat = object : Runnable { override fun run() { onBackspace?.invoke(); h.postDelayed(this, 70) } }

    private fun showBubble(v: View, label: String) {
        bubble.text = label
        val loc = IntArray(2); v.getLocationInWindow(loc)
        val me = IntArray(2); getLocationInWindow(me)
        val bw = maxOf(dp(52f), (v.width * 1.4f).toInt())
        (bubble.layoutParams as LayoutParams).width = bw
        bubble.x = (loc[0] - me[0] + (v.width - bw) / 2f).coerceIn(0f, (width - bw).toFloat())
        bubble.y = (loc[1] - me[1] - dp(58f)).toFloat()
        bubble.visibility = View.VISIBLE; bubble.requestLayout()
        bubble.scaleX = 0.7f; bubble.scaleY = 0.7f; bubble.pivotY = dp(60f).toFloat()
        bubble.animate().scaleX(1f).scaleY(1f).setDuration(90).setInterpolator(spring).start()
    }
    private fun hideBubble() { bubble.visibility = View.GONE }

    private fun type(s: String) {
        val out = if (page == 0 && (shift || caps)) s.uppercase() else s
        onText?.invoke(out)
        if (shift && !caps) { shift = false; build() }
    }

    private fun build() {
        rows.removeAllViews()
        fun row(vararg ks: View, sidePad: Float = 0f) = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER
            setPadding(dp(sidePad), 0, dp(sidePad), 0)
            ks.forEach { addView(it) }
        }.also { rows.addView(it, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)) }
        val up = page == 0 && (shift || caps)
        fun letters(s: String) = s.map { c -> val l = if (up) c.uppercaseChar().toString() else c.toString(); key(l, 1f, letterCol, popup = true) { type(c.toString()) } }.toTypedArray()
        fun syms(s: String) = s.map { c -> key(c.toString(), 1f, letterCol, popup = true) { onText?.invoke(c.toString()) } }.toTypedArray()
        when (page) {
            0 -> {
                row(*letters("qwertyuiop"))
                row(*letters("asdfghjkl"), sidePad = 18f)
                val sh = key(if (caps) "⇪" else "⇧", 1.4f, if (shift || caps) Color.WHITE else funcCol, 20f) {
                    val now = System.currentTimeMillis()
                    if (now - lastShiftTap < 320) { caps = !caps; shift = false } else { shift = !shift; if (caps) { caps = false; shift = false } }
                    lastShiftTap = now; build()
                }.apply { if (shift || caps) setTextColor(Color.BLACK) }
                row(sh, *letters("zxcvbnm"), key("⌫", 1.4f, funcCol, 20f) { onBackspace?.invoke() })
            }
            1 -> {
                row(*syms("1234567890"))
                row(*syms("-/:;()$&@\""))
                row(key("#+=", 1.4f, funcCol, 15f) { page = 2; build() }, *syms(".,?!'"), key("⌫", 1.4f, funcCol, 20f) { onBackspace?.invoke() })
            }
            else -> {
                row(*syms("[]{}#%^*+="))
                row(*syms("_\\|~<>€£¥•"))
                row(key("123", 1.4f, funcCol, 15f) { page = 1; build() }, *syms("×÷.,?!'"), key("⌫", 1.4f, funcCol, 20f) { onBackspace?.invoke() })
            }
        }
        row(
            key(if (page == 0) "123" else "ABC", 1.25f, funcCol, 15f) { page = if (page == 0) 1 else 0; build() },
            key("🌐", 1.05f, funcCol, 17f) { onGlobe?.invoke() },
            key("space", 5f, letterCol, 15f) { onText?.invoke(" ") }.apply { typeface = Typeface.create("sans-serif", Typeface.NORMAL) },
            key(goLabel, 2.2f, goCol, 15f) { onGo?.invoke() })
    }

    /** Keys rise in row by row, key by key (Apple-style). */
    fun animateIn() {
        translationY = dp(60f).toFloat(); alpha = 0f
        animate().translationY(0f).alpha(1f).setDuration(280).setInterpolator(spring).start()
        for (r in 0 until rows.childCount) {
            val row = rows.getChildAt(r) as? LinearLayout ?: continue
            for (k in 0 until row.childCount) {
                val v = row.getChildAt(k)
                v.alpha = 0f; v.translationY = dp(14f).toFloat(); v.scaleX = 0.85f; v.scaleY = 0.85f
                v.animate().alpha(1f).translationY(0f).scaleX(1f).scaleY(1f).setStartDelay(60L + r * 40L + k * 12L)
                    .setDuration(260).setInterpolator(spring).start()
            }
        }
    }

    /** Back to letters, lower case, ready for a new search. */
    fun reset() { page = 0; shift = false; caps = false; build() }
}
