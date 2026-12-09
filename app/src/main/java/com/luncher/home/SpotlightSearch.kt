package com.luncher.home

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView

/**
 * Spotlight-style Search (Settings › iPhone Features › Search · Focus · Extras › Spotlight Pop-Up):
 * pure layout rules, unit-tested on the JVM.
 */
object SpotlightRules {
    /** How many recent apps the strip shows. */
    const val RECENTS = 4

    /** Recently used apps first, topped up from the suggestions, no repeats, at most [n]. */
    fun <T> recentPicks(recent: List<T>, suggestions: List<T>, n: Int = RECENTS): List<T> =
        (recent + suggestions).distinct().take(n)

    /**
     * Tallest the result list may grow inside the card: what is left of the visible area (between the
     * status bar and the keyboard) after the field, headings and margins ([chrome]), never below [min].
     */
    fun resultsMax(visible: Int, chrome: Int, min: Int): Int = maxOf(min, visible - chrome)
}

/** A RecyclerView that wraps its rows but never grows past [maxH] (then it scrolls). */
class CappedRecycler(ctx: Context) : RecyclerView(ctx) {
    var maxH = 0
        set(v) { if (field != v) { field = v; requestLayout() } }
    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val spec = if (maxH > 0) MeasureSpec.makeMeasureSpec(maxH, MeasureSpec.AT_MOST) else heightSpec
        super.onMeasure(widthSpec, spec)
    }
}

/**
 * The strip of the last [SpotlightRules.RECENTS] apps at the bottom of the Spotlight card; slides
 * sideways. Android doesn't let a launcher take pictures of other apps' screens, so each card shows the
 * app in its own colours (a large faded icon) with its icon in the corner and its name — no live preview.
 */
class SpotlightRecents(ctx: Context) : HorizontalScrollView(ctx) {
    private val row = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
    private val d = ctx.resources.displayMetrics.density
    private fun dp(v: Int) = (v * d).toInt()

    init {
        isHorizontalScrollBarEnabled = false
        overScrollMode = OVER_SCROLL_NEVER
        clipToPadding = false
        setPadding(dp(2), dp(4), dp(2), dp(2))
        addView(row, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
    }

    val hasApps get() = row.childCount > 0

    fun show(apps: List<AppInfo>, open: (AppInfo, View) -> Unit, menu: (AppInfo, View) -> Unit, press: (View) -> OnTouchListener?) {
        row.removeAllViews()
        scrollTo(0, 0)
        visibility = if (apps.isEmpty()) GONE else VISIBLE
        for ((i, a) in apps.withIndex()) {
            val card = FrameLayout(context).apply {
                val base = tone(a.icon)
                background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
                    intArrayOf(blend(base, Color.WHITE, 0.18f), blend(base, Color.BLACK, 0.45f))).apply {
                    cornerRadius = 16 * d
                    setStroke(maxOf(1, (0.8f * d).toInt()), 0x40FFFFFF)
                }
                clipToOutline = true
                contentDescription = a.label
                setOnClickListener { v -> open(a, v) }
                setOnLongClickListener { v -> menu(a, v); true }
                press(this)?.let { setOnTouchListener(it) }
            }
            card.addView(ImageView(context).apply { setImageBitmap(a.icon); alpha = 0.22f; scaleType = ImageView.ScaleType.FIT_CENTER },
                FrameLayout.LayoutParams(dp(78), dp(78), Gravity.CENTER).apply { leftMargin = dp(26) })
            card.addView(TextView(context).apply {
                text = a.label; setTextColor(Color.WHITE); textSize = 12f; maxLines = 1; ellipsize = TextUtils.TruncateAt.END
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setShadowLayer(4 * d, 0f, 0f, 0x66000000)
            }, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP).apply {
                leftMargin = dp(10); rightMargin = dp(10); topMargin = dp(8) })
            card.addView(ImageView(context).apply { setImageBitmap(a.icon); elevation = 4 * d },
                FrameLayout.LayoutParams(dp(34), dp(34), Gravity.BOTTOM or Gravity.START).apply { leftMargin = dp(8); bottomMargin = dp(8) })
            row.addView(card, LinearLayout.LayoutParams(dp(132), dp(96)).apply { if (i > 0) leftMargin = dp(10) })
        }
    }

    /** Glides the cards in one after another. */
    fun cascade(delay: (Long) -> Long, ease: android.view.animation.Interpolator) {
        for (i in 0 until row.childCount) {
            val v = row.getChildAt(i)
            v.animate().cancel(); v.alpha = 0f; v.translationX = 24 * d
            v.animate().alpha(1f).translationX(0f).setStartDelay(delay(90L + 40L * i)).setDuration(delay(360)).setInterpolator(ease).start()
        }
    }

    companion object {
        /** The icon's average colour, kept dark enough for white text. */
        fun tone(b: Bitmap): Int {
            val c = runCatching { Bitmap.createScaledBitmap(b, 1, 1, true).getPixel(0, 0) }.getOrDefault(0xFF3A3A3C.toInt())
            return blend(c or 0xFF000000.toInt(), 0xFF1C1C1E.toInt(), 0.35f)
        }
        fun blend(a: Int, b: Int, t: Float): Int = Color.rgb(
            (Color.red(a) + (Color.red(b) - Color.red(a)) * t).toInt(),
            (Color.green(a) + (Color.green(b) - Color.green(a)) * t).toInt(),
            (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t).toInt())
    }
}
