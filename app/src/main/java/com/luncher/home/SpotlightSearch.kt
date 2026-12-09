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
    const val RECENTS = 3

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
        isFillViewport = true
        setPadding(dp(2), dp(4), dp(2), dp(2))
        // Three equal tiles across the card; a missing app leaves its slot empty so the others never move.
        row.weightSum = SpotlightRules.RECENTS.toFloat()
        addView(row, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
    }

    val hasApps get() = row.childCount > 0

    fun show(apps: List<AppInfo>, open: (AppInfo, View) -> Unit, menu: (AppInfo, View) -> Unit, press: (View) -> OnTouchListener?) {
        row.removeAllViews()
        scrollTo(0, 0)
        visibility = if (apps.isEmpty()) GONE else VISIBLE
        for ((i, a) in apps.take(SpotlightRules.RECENTS).withIndex()) {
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
            row.addView(card, LinearLayout.LayoutParams(0, dp(96), 1f).apply { if (i > 0) leftMargin = dp(10) })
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

/** Which slot of a bar [width] px wide, split into [count] equal slots, the finger at [x] is over. */
fun SpotlightRules.slotAt(x: Float, width: Int, count: Int): Int =
    if (count <= 0 || width <= 0) -1 else (x / (width.toFloat() / count)).toInt().coerceIn(0, count - 1)

/**
 * Logo Bar (Spotlight › Recent Apps Style): the last apps as logos only, in a dark rounded track.
 * A soft glass segment and an accent halo mark the chosen app and glide between apps on a spring as
 * your finger slides across; lift to open it, hold to get its menu. Names sit quietly underneath.
 */
class SpotlightLogoBar(ctx: Context) : LinearLayout(ctx) {
    private val d = ctx.resources.displayMetrics.density
    private fun dp(v: Int) = (v * d).toInt()
    // The track takes every touch itself so a finger can slide across the logos (the logos stay
    // buttons for TalkBack, which doesn't use touches).
    private val track = object : FrameLayout(ctx) { override fun onInterceptTouchEvent(ev: android.view.MotionEvent?) = true }
    private val segment = View(ctx)
    private val halo = View(ctx)
    private val icons = LinearLayout(ctx)
    private val names = LinearLayout(ctx)
    private val iconViews = ArrayList<ImageView>()
    private val nameViews = ArrayList<TextView>()
    private var apps: List<AppInfo> = emptyList()
    private var sel = 0
    private var slotW = 0f
    private val haloD get() = dp(42)

    private var onOpen: (AppInfo, View) -> Unit = { _, _ -> }
    private var onMenu: (AppInfo, View) -> Unit = { _, _ -> }
    private var longFired = false
    private val longPress = Runnable {
        apps.getOrNull(sel)?.let { a -> longFired = true; performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS); onMenu(a, iconViews[sel]) }
    }

    val hasApps get() = apps.isNotEmpty()

    init {
        orientation = VERTICAL
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        track.setPadding(dp(6), dp(6), dp(6), dp(6))
        track.background = GradientDrawable().apply {
            cornerRadius = 32 * d; setColor(0xE60A0A0B.toInt()); setStroke(maxOf(1, (0.8f * d).toInt()), 0x1FFFFFFF)
        }
        segment.background = GradientDrawable().apply { cornerRadius = 26 * d; setColor(0x1CFFFFFF); setStroke(maxOf(1, (0.6f * d).toInt()), 0x14FFFFFF) }
        halo.background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(accent()) }
        halo.elevation = 0f
        track.addView(segment, FrameLayout.LayoutParams(0, dp(52), Gravity.CENTER_VERTICAL or Gravity.START))
        track.addView(halo, FrameLayout.LayoutParams(haloD, haloD, Gravity.CENTER_VERTICAL or Gravity.START))
        icons.orientation = HORIZONTAL
        track.addView(icons, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, dp(52), Gravity.CENTER_VERTICAL))
        addView(track, LayoutParams(LayoutParams.MATCH_PARENT, dp(64)))
        names.orientation = HORIZONTAL
        names.setPadding(dp(6), 0, dp(6), 0)
        addView(names, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })
        track.addOnLayoutChangeListener { _, l, _, r, _, ol, _, or2, _ -> if (r - l != or2 - ol) layoutSlots() }
        track.setOnTouchListener { _, e -> touch(e) }
    }

    private fun accent(): Int = if (ThemeEngine.accent == android.graphics.Color.WHITE) 0xFFF2C14E.toInt() else ThemeEngine.accent

    fun show(list: List<AppInfo>, open: (AppInfo, View) -> Unit, menu: (AppInfo, View) -> Unit) {
        apps = list; onOpen = open; onMenu = menu
        (halo.background as GradientDrawable).setColor(accent())
        icons.removeAllViews(); names.removeAllViews(); iconViews.clear(); nameViews.clear()
        visibility = if (list.isEmpty()) GONE else VISIBLE
        for ((i, a) in list.withIndex()) {
            val slot = FrameLayout(context)
            val iv = ImageView(context).apply { setImageBitmap(a.icon); contentDescription = a.label }
            slot.addView(iv, FrameLayout.LayoutParams(dp(32), dp(32), Gravity.CENTER))
            icons.addView(slot, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
            iconViews += iv
            val col = LinearLayout(context).apply { orientation = VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
            col.addView(TextView(context).apply {
                text = "${i + 1}"; textSize = 10f; setTextColor(0xFFFFFFFF.toInt()); gravity = Gravity.CENTER
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            })
            col.addView(TextView(context).apply {
                text = a.label; textSize = 11.5f; setTextColor(0xFFFFFFFF.toInt()); gravity = Gravity.CENTER
                maxLines = 2; ellipsize = TextUtils.TruncateAt.END; typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            })
            names.addView(col, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            nameViews += col.getChildAt(1) as TextView
            // Accessibility: each logo is a real button.
            slot.isFocusable = true; slot.contentDescription = a.label
            slot.setOnClickListener { onOpen(a, iv) }
        }
        sel = 0
        Motion.cancel(segment); Motion.cancel(halo); Motion.cancel(track)
        segment.scaleX = 1f; halo.scaleX = 1f; halo.scaleY = 1f; track.scaleX = 1f; track.scaleY = 1f; track.alpha = 1f
        layoutSlots()
        select(0, animate = false)
    }

    private fun layoutSlots() {
        val n = apps.size
        if (n == 0 || track.width == 0) return
        slotW = (track.width - track.paddingLeft - track.paddingRight).toFloat() / n
        val lp = segment.layoutParams as FrameLayout.LayoutParams
        // Resize after the current layout pass (resizing during it was ignored, leaving a sliver).
        if (lp.width != slotW.toInt()) segment.post { lp.width = slotW.toInt(); segment.layoutParams = lp }
        // Only the sliding springs stop here; the entrance's grow-in springs must keep running
        // (stopping them froze the highlight at a sliver and the halo at nothing).
        stopSlide(segment); stopSlide(halo)
        segment.translationX = sel * slotW
        halo.translationX = sel * slotW + (slotW - haloD) / 2f
    }

    private fun stopSlide(v: View) {
        (v.getTag(R.id.spring_translation_x) as? androidx.dynamicanimation.animation.SpringAnimation)?.cancel()
    }

    private fun select(i: Int, animate: Boolean = true) {
        if (i !in apps.indices) return
        sel = i
        val spec = Motion.FLUID
        if (slotW > 0f) {
            if (animate) {
                Motion.spring(segment, androidx.dynamicanimation.animation.DynamicAnimation.TRANSLATION_X, i * slotW, spec)
                Motion.spring(halo, androidx.dynamicanimation.animation.DynamicAnimation.TRANSLATION_X, i * slotW + (slotW - haloD) / 2f, spec)
            } else layoutSlots()
        }
        for ((k, iv) in iconViews.withIndex()) {
            val on = k == i
            if (animate) { Motion.scaleTo(iv, if (on) 1.08f else 0.9f, Motion.SNAPPY); Motion.alphaTo(iv, if (on) 1f else 0.78f, Motion.SNAPPY) }
            else { iv.scaleX = if (on) 1.08f else 0.9f; iv.scaleY = iv.scaleX; iv.alpha = if (on) 1f else 0.78f }
        }
        for ((k, tv) in nameViews.withIndex()) {
            val a = if (k == i) 1f else 0.55f
            val col = tv.parent as View
            if (animate) Motion.alphaTo(col, a, Motion.SNAPPY) else col.alpha = a
        }
    }

    private fun touch(e: android.view.MotionEvent): Boolean {
        if (apps.isEmpty()) return false
        val i = SpotlightRules.slotAt(e.x - track.paddingLeft, track.width - track.paddingLeft - track.paddingRight, apps.size)
        when (e.actionMasked) {
            android.view.MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                longFired = false
                Motion.scaleTo(track, 0.975f, Motion.SNAPPY)
                if (i != sel) select(i)
                removeCallbacks(longPress); postDelayed(longPress, 450)
            }
            android.view.MotionEvent.ACTION_MOVE -> if (i != sel && !longFired) {
                select(i)
                performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
                removeCallbacks(longPress); postDelayed(longPress, 450)
            }
            android.view.MotionEvent.ACTION_UP -> {
                removeCallbacks(longPress)
                Motion.scaleTo(track, 1f, Motion.BOUNCY)
                val inside = e.y >= 0 && e.y <= track.height
                if (!longFired && inside) apps.getOrNull(sel)?.let { a ->
                    val iv = iconViews[sel]
                    Motion.scaleTo(iv, 1.22f, Motion.SNAPPY)
                    onOpen(a, iv)
                }
            }
            android.view.MotionEvent.ACTION_CANCEL -> { removeCallbacks(longPress); Motion.scaleTo(track, 1f, Motion.CALM) }
        }
        return true
    }

    /** Entrance: the track settles, the highlight grows in, logos pop one after another, names follow. */
    fun cascade(delay: (Long) -> Long) {
        if (apps.isEmpty()) return
        // Not measured yet (it was hidden): play once it has its size.
        if (track.width == 0) { post { if (track.width > 0) { layoutSlots(); cascade(delay) } }; return }
        Motion.scaleTo(track, 1f, Motion.FLUID, start = 0.94f)
        Motion.alphaTo(track, 1f, Motion.FLUID, start = 0f)
        segment.pivotX = 0f
        Motion.spring(segment, androidx.dynamicanimation.animation.DynamicAnimation.SCALE_X, 1f, Motion.FLUID, start = 0.2f)
        Motion.scaleTo(halo, 1f, Motion.BOUNCY, start = 0f)
        for ((k, iv) in iconViews.withIndex()) {
            val target = if (k == sel) 1.08f else 0.9f
            iv.scaleX = 0.4f; iv.scaleY = 0.4f; iv.alpha = 0f
            postDelayed({ Motion.scaleTo(iv, target, Motion.BOUNCY); Motion.alphaTo(iv, if (k == sel) 1f else 0.78f, Motion.FLUID) }, delay(80L + 45L * k))
        }
        for ((k, tv) in nameViews.withIndex()) {
            val col = tv.parent as View
            val a = if (k == sel) 1f else 0.55f
            col.alpha = 0f; col.translationY = 6 * d
            col.animate().alpha(a).translationY(0f).setStartDelay(delay(160L + 45L * k)).setDuration(delay(320)).setInterpolator(Motion.ease()).start()
        }
    }
}

/**
 * One progress value (0 = Home, 1 = Search open) drives Home, the dim layer and the Spotlight card,
 * so the swipe, the settle, closing and an interrupted settle are all the same animation from the
 * current pose (Search motion storyboard).
 */
object SearchReveal {
    /** Finger travel (dp) that maps to the whole reveal. */
    const val TRAVEL_DP = 160f
    const val OPEN_AT = 0.45f
    const val FLING_DP_S = 900f
    const val FLING_MIN_DP = 24f

    fun remap(p: Float, a: Float, b: Float): Float = ((p - a) / (b - a)).coerceIn(0f, 1f)
    fun easeOut(t: Float): Float { val q = 1f - t.coerceIn(0f, 1f); return 1f - q * q * q }

    /** Progress after [dyDp] of travel (down opens, up closes) from [startP]. */
    fun progress(startP: Float, dyDp: Float): Float = (startP + dyDp / TRAVEL_DP).coerceIn(0f, 1f)

    // Home: icons and dock fade to 12 %, scale eases 1.00 → 0.97. Dim layer 0 → 58 %.
    fun homeAlpha(p: Float): Float = 1f - 0.88f * p.coerceIn(0f, 1f)
    fun homeScale(p: Float): Float = 1f - 0.03f * easeOut(p)
    fun dim(p: Float): Float = 0.58f * p.coerceIn(0f, 1f)
    // Card: lifts in from 56 dp, fades in over 0.12–0.72. Badge row and app tiles: 0.40–0.95, ≤ 12 dp lift.
    fun panelAlpha(p: Float): Float = remap(p, 0.12f, 0.72f)
    fun panelLiftDp(p: Float): Float = 56f * (1f - easeOut(p))
    fun rowAlpha(p: Float): Float = remap(p, 0.40f, 0.95f)
    fun rowLiftDp(p: Float): Float = 12f * (1f - easeOut(rowAlpha(p)))

    /** Where a released swipe settles: a fling wins, otherwise the 0.45 threshold. */
    fun settleTarget(p: Float, velocityDpS: Float, travelDp: Float): Float = when {
        velocityDpS >= FLING_DP_S && travelDp >= FLING_MIN_DP -> 1f
        velocityDpS <= -FLING_DP_S && travelDp <= -FLING_MIN_DP -> 0f
        p >= OPEN_AT -> 1f
        else -> 0f
    }

    /** Settling time scaled by the distance left: 140–240 ms opening, 180–220 ms closing. */
    fun settleMs(from: Float, to: Float): Long {
        val d = kotlin.math.abs(to - from).coerceIn(0f, 1f)
        return if (to >= from) (140f + 100f * d).toLong() else (180f + 40f * d).toLong()
    }
}

/**
 * What the keyboard's Search key and the web row do with a query (Ultimate Launcher fix brief):
 * a website address opens that site; otherwise an app whose name matches exactly, or the only matching
 * app, opens; anything else becomes a web search. Pure logic, so it is unit-tested.
 */
object SearchActions {
    sealed class Go {
        object None : Go()
        data class App(val index: Int) : Go()
        data class Site(val url: String) : Go()
        data class Web(val query: String) : Go()
    }

    private val HOST = Regex("^(?:[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\\.)+[a-z]{2,24}(?::\\d{1,5})?(?:[/?#].*)?$", RegexOption.IGNORE_CASE)

    /** A web address for [q] — "https://…", "http://…" or a bare domain like "example.com/path" — else null. */
    fun webTarget(q: String): String? {
        val t = q.trim()
        if (t.isEmpty() || t.any { it.isWhitespace() }) return null
        val lower = t.lowercase()
        if (lower.startsWith("http://") || lower.startsWith("https://")) {
            val rest = t.substringAfter("://")
            return if (rest.isNotEmpty() && HOST.matches(rest)) t else null
        }
        if (lower.contains("://")) return null
        return if (HOST.matches(t)) "https://$t" else null
    }

    /** [labels] are the matching apps' names, best match first. */
    fun goAction(q: String, labels: List<String>): Go {
        val t = q.trim()
        if (t.isEmpty()) return Go.None
        webTarget(t)?.let { return Go.Site(it) }
        val exact = labels.indexOfFirst { it.trim().equals(t, ignoreCase = true) }
        if (exact >= 0) return Go.App(exact)
        if (labels.size == 1) return Go.App(0)
        return Go.Web(t)
    }
}

/**
 * Search's notification badges that you've already seen: a badge hides once seen (Search closed while
 * it was showing), tapped, or its app opened, and returns only when that app's count goes up again.
 * Counts only — never titles or text. Pure logic, unit-tested; stored as "pkg:count|pkg:count".
 */
object BadgeSeen {
    fun parse(s: String?): Map<String, Int> = s.orEmpty().split('|').mapNotNull { e ->
        val i = e.lastIndexOf(':'); if (i <= 0) null else e.substring(0, i).let { k -> e.substring(i + 1).toIntOrNull()?.let { k to it } }
    }.toMap()

    fun format(m: Map<String, Int>): String = m.entries.filter { it.value > 0 }.joinToString("|") { "${it.key}:${it.value}" }

    /** Forget what was cleared: a seen count can't exceed what's there now (so new ones show again later). */
    fun reconcile(counts: Map<String, Int>, seen: Map<String, Int>): Map<String, Int> =
        seen.mapNotNull { (k, v) -> val now = counts[k] ?: 0; if (now <= 0) null else k to minOf(v, now) }.toMap()

    /** Apps with unseen notifications and how many are new. */
    fun visible(counts: Map<String, Int>, seen: Map<String, Int>): Map<String, Int> =
        counts.mapNotNull { (k, v) -> val n = v - (seen[k] ?: 0); if (n > 0) k to n else null }.toMap()

    fun markSeen(seen: Map<String, Int>, counts: Map<String, Int>, pkgs: Collection<String>): Map<String, Int> =
        seen + pkgs.mapNotNull { p -> counts[p]?.takeIf { it > 0 }?.let { p to it } }
}
