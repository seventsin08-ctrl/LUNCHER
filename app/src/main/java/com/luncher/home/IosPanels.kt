package com.luncher.home

import android.animation.ValueAnimator
import android.app.Activity
import android.app.Notification
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.service.notification.StatusBarNotification
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextClock
import android.widget.TextView
import androidx.dynamicanimation.animation.DynamicAnimation
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.random.Random

private val EASE_IOS: android.view.animation.Interpolator get() = Motion.ease()
private fun Context.dpx(v: Int) = (v * resources.displayMetrics.density).roundToInt()

private fun label(c: Context, s: String, size: Float, color: Int = Color.WHITE, bold: Boolean = false) = TextView(c).apply {
    text = s; textSize = size; setTextColor(color)
    typeface = Typeface.create(if (bold) "sans-serif-medium" else "sans-serif", if (bold) Typeface.BOLD else Typeface.NORMAL)
}

/**
 * A panel that covers the Home Screen (Notification Center, Today View, StandBy, lock page).
 * It asks the [Ios.Stage] first, so two of them can never be on screen together.
 */
abstract class IosLayer(protected val act: Activity, protected val root: FrameLayout, protected val stage: Ios.Stage, private val id: String) {
    protected var layer: FrameLayout? = null
    val isShowing get() = layer != null
    /** Blur/dim the Home Screen behind (true) or bring it back (false). */
    var onBlur: ((Boolean) -> Unit)? = null

    protected abstract fun build(l: FrameLayout)
    protected open fun enter(l: FrameLayout) {
        l.alpha = 0f
        l.animate().alpha(1f).setDuration((240 * Motion.scale).toLong()).setInterpolator(EASE_IOS).start()
    }
    protected open fun exit(l: FrameLayout, done: () -> Unit) {
        l.animate().alpha(0f).setDuration((200 * Motion.scale).toLong()).setInterpolator(EASE_IOS).withEndAction(done).start()
    }

    fun show(): Boolean {
        if (layer != null) return true
        if (!stage.request(id)) return false
        val l = FrameLayout(act).apply { isClickable = true; isFocusable = true }
        layer = l
        build(l)
        root.addView(l, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        onBlur?.invoke(true)
        enter(l)
        return true
    }

    fun hide(immediate: Boolean = false) {
        val l = layer ?: return
        layer = null
        onBlur?.invoke(false)
        val finish = { root.removeView(l); stage.release(id); onHidden() }
        if (immediate || Motion.scale <= 0f) finish() else exit(l, finish)
    }

    protected open fun onHidden() {}
}

// ====================================================================== 23. Notification Center

class NotificationCenter(act: Activity, root: FrameLayout, stage: Ios.Stage) : IosLayer(act, root, stage, "nc") {
    var appInfo: ((String) -> Pair<Bitmap?, String>?)? = null
    var summary: (() -> List<Triple<String, String, String>>)? = null
    var onSummaryRead: (() -> Unit)? = null
    var topInset = 0
    var bottomInset = 0
    private var panel: LinearLayout? = null

    override fun build(l: FrameLayout) {
        l.setBackgroundColor(Color.argb(150, 0, 0, 0))
        val col = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL; setPadding(act.dpx(14), topInset + act.dpx(18), act.dpx(14), bottomInset + act.dpx(30)) }
        panel = col
        // The big clock, like the top of iPhone's Notification Center.
        col.addView(TextClock(act).apply {
            format12Hour = "EEEE, MMMM d"; format24Hour = "EEEE, d MMMM"; textSize = 17f; setTextColor(0xE6FFFFFF.toInt()); gravity = Gravity.CENTER
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        col.addView(TextClock(act).apply {
            format12Hour = "h:mm"; format24Hour = "H:mm"; textSize = 78f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            typeface = Typeface.create("sans-serif", Typeface.BOLD); includeFontPadding = false
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = act.dpx(18) })
        fill(col)
        val scroll = ScrollView(act).apply { isVerticalScrollBarEnabled = false; overScrollMode = View.OVER_SCROLL_NEVER; addView(col) }
        l.addView(scroll, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        col.setOnClickListener { hide() }
        l.setOnClickListener { hide() }
        // Swipe up anywhere to put it away.
        var downY = 0f
        scroll.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> downY = e.rawY
                MotionEvent.ACTION_UP -> if (downY - e.rawY > act.dpx(90) && !scroll.canScrollVertically(1)) { hide(); return@setOnTouchListener true }
            }
            false
        }
    }

    private fun fill(col: LinearLayout) {
        while (col.childCount > 2) col.removeViewAt(2)
        val sum = summary?.invoke().orEmpty()
        if (sum.isNotEmpty()) {
            col.addView(card(null, "Your Summary", "${sum.size} notification${if (sum.size == 1) "" else "s"}",
                sum.take(4).joinToString("\n") { "• ${it.second.ifBlank { it.first }}: ${it.third}" }.take(400), 0xFFFF9F0A.toInt()) {
                onSummaryRead?.invoke(); fill(col)
            }, rowLp())
        }
        if (NotificationService.instance == null) {
            col.addView(card(null, "Notification Centre", "Allow notification access",
                "Tap to let BLACKGATE LUNCHER show your notifications here", 0xFF0A84FF.toInt()) {
                runCatching { act.startActivity(android.content.Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
                hide()
            }, rowLp())
            return
        }
        val sbns = NotificationService.active().filter {
            it.packageName != act.packageName && !it.isOngoing && it.notification.flags and Notification.FLAG_GROUP_SUMMARY == 0
        }
        val notes = sbns.map { Ios.Note(it.packageName, it.key, it.postTime) }
        val byKey = sbns.associateBy { it.key }
        val groups = Ios.group(notes)
        if (groups.isEmpty() && sum.isEmpty()) {
            col.addView(label(act, "No Older Notifications", 15f, 0x99FFFFFF.toInt()).apply { gravity = Gravity.CENTER; setPadding(0, act.dpx(30), 0, 0) },
                LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            return
        }
        if (groups.isNotEmpty()) {
            val head = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(act.dpx(6), 0, act.dpx(4), act.dpx(8)) }
            head.addView(label(act, "Notification Centre", 20f, Color.WHITE, true), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            head.addView(label(act, "Clear All", 14f, Color.WHITE, true).apply {
                setPadding(act.dpx(12), act.dpx(6), act.dpx(12), act.dpx(6)); background = Glass.pill(0x33FFFFFF, act.dpx(14).toFloat())
                setOnClickListener { v ->
                    v.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
                    NotificationService.clear(sbns.filter { it.isClearable }.map { it.key }); fill(col)
                }
            })
            col.addView(head)
        }
        for ((pkg, list) in groups) {
            val first = byKey[list.first().title] ?: continue
            val (title, text) = textOf(first)
            val info = appInfo?.invoke(pkg)
            val more = list.size - 1
            val body = if (more > 0) "$text\n+$more more" else text
            val v = card(info?.first, info?.second ?: pkg, title, body, 0) {
                runCatching { first.notification.contentIntent?.send() }
                hide()
            }
            swipeToClear(v) { NotificationService.clear(list.mapNotNull { byKey[it.title] }.filter { it.isClearable }.map { it.key }) }
            col.addView(v, rowLp())
        }
    }

    private fun textOf(s: StatusBarNotification): Pair<String, String> {
        val ex = s.notification.extras
        return (ex?.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: "") to (ex?.getCharSequence(Notification.EXTRA_TEXT)?.toString() ?: "")
    }

    private fun rowLp() = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = act.dpx(8) }

    private fun card(icon: Bitmap?, app: String, title: String, text: String, accent: Int, onTap: () -> Unit): View {
        val c = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.TOP
            setPadding(act.dpx(14), act.dpx(12), act.dpx(14), act.dpx(12))
            background = Glass.panel(act, 22f)
            setOnClickListener { onTap() }
        }
        val img = ImageView(act).apply {
            if (icon != null) setImageBitmap(icon) else background = Glass.circle(if (accent != 0) accent else 0x55FFFFFF)
            outlineProvider = object : android.view.ViewOutlineProvider() {
                override fun getOutline(view: View, o: android.graphics.Outline) = o.setRoundRect(0, 0, view.width, view.height, view.width * 0.26f)
            }
            clipToOutline = true
        }
        c.addView(img, LinearLayout.LayoutParams(act.dpx(38), act.dpx(38)).apply { marginEnd = act.dpx(12) })
        val t = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        t.addView(label(act, app.uppercase(), 11f, 0x99FFFFFF.toInt(), true))
        if (title.isNotBlank()) t.addView(label(act, title, 15f, Color.WHITE, true).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
        if (text.isNotBlank()) t.addView(label(act, text, 14f, 0xE6FFFFFF.toInt()).apply { maxLines = 5; ellipsize = android.text.TextUtils.TruncateAt.END })
        c.addView(t, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        return c
    }

    /** Swipe a card sideways to clear it, like on iPhone. */
    private fun swipeToClear(v: View, clear: () -> Unit) {
        var x0 = 0f; var moved = false
        v.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { x0 = e.rawX; moved = false }
                MotionEvent.ACTION_MOVE -> { val dx = e.rawX - x0; if (abs(dx) > act.dpx(12)) { moved = true; v.parent?.requestDisallowInterceptTouchEvent(true); v.translationX = dx; v.alpha = 1f - abs(dx) / v.width.coerceAtLeast(1) } }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (moved && abs(v.translationX) > v.width * 0.35f) {
                        v.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
                        v.animate().translationX(if (v.translationX > 0) v.width.toFloat() else -v.width.toFloat()).alpha(0f).setDuration(180)
                            .withEndAction { clear(); (v.parent as? LinearLayout)?.removeView(v) }.start()
                        return@setOnTouchListener true
                    }
                    if (moved) { Motion.spring(v, DynamicAnimation.TRANSLATION_X, 0f, Motion.FLUID); v.animate().alpha(1f).setDuration(150).start(); return@setOnTouchListener true }
                }
            }
            false
        }
    }

    override fun enter(l: FrameLayout) {
        super.enter(l)
        val p = panel ?: return
        Motion.spring(p, DynamicAnimation.TRANSLATION_Y, 0f, Motion.FLUID, start = -act.dpx(140).toFloat())
    }

    override fun exit(l: FrameLayout, done: () -> Unit) {
        panel?.animate()?.translationY(-act.dpx(160).toFloat())?.setDuration((220 * Motion.scale).toLong())?.setInterpolator(EASE_IOS)?.start()
        super.exit(l, done)
    }
}

// ====================================================================== 21. Today View

class TodayView(act: Activity, root: FrameLayout, stage: Ios.Stage) : IosLayer(act, root, stage, "today") {
    /** Builds the cards each time it opens (fresh data). */
    var cards: (() -> List<View>)? = null
    var topInset = 0
    var bottomInset = 0
    private var sheet: View? = null
    private val tiles = ArrayList<View>()

    /** iOS widget material: dark frosted glass with a hairline edge (readable on any wallpaper). */
    private fun material(): GradientDrawable = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
        intArrayOf(Color.argb(150, 44, 44, 50), Color.argb(170, 24, 24, 28))).apply {
        cornerRadius = act.dpx(26).toFloat(); setStroke(maxOf(1, act.dpx(1) / 2 + 1), Color.argb(34, 255, 255, 255))
    }

    override fun build(l: FrameLayout) {
        // Whole-screen frosted dim, like the blurred Home Screen behind iPhone's Today View.
        l.background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0xCC0B0B0F.toInt(), 0xB30B0B0F.toInt(), 0xE60B0B0F.toInt()))
        val top = maxOf(topInset, act.window?.decorView?.rootWindowInsets?.stableInsetTop ?: 0, act.dpx(24))
        val frame = FrameLayout(act)
        sheet = frame
        tiles.clear()

        // Cards scroll under a fixed header.
        val col = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL; setPadding(act.dpx(16), top + act.dpx(92), act.dpx(16), bottomInset + act.dpx(28)) }
        for (card in cards?.invoke().orEmpty()) {
            val f = FrameLayout(act).apply {
                background = material(); clipToOutline = true
                outlineProvider = object : android.view.ViewOutlineProvider() {
                    override fun getOutline(v: View, o: android.graphics.Outline) = o.setRoundRect(0, 0, v.width, v.height, act.dpx(26).toFloat())
                }
                addView(card, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            }
            pressable(f)
            tiles += f
            col.addView(f, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = act.dpx(14) })
        }
        col.addView(label(act, "Edit", 15f, Color.WHITE, true).apply {
            gravity = Gravity.CENTER; setPadding(act.dpx(22), act.dpx(9), act.dpx(22), act.dpx(9)); background = Glass.pill(0x33FFFFFF, act.dpx(18).toFloat())
            setOnClickListener { hide(); onEdit?.invoke() }
        }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = act.dpx(6) })
        val scroll = ScrollView(act).apply { isVerticalScrollBarEnabled = false; overScrollMode = View.OVER_SCROLL_NEVER; addView(col); clipToPadding = false }
        frame.addView(scroll, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))

        // Header: small date over a big bold "Today", on a soft fade so cards slide under it cleanly.
        val head = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(act.dpx(20), top + act.dpx(10), act.dpx(20), act.dpx(14))
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0xF20B0B0F.toInt(), 0xCC0B0B0F.toInt(), 0x000B0B0F))
        }
        head.addView(TextClock(act).apply {
            format12Hour = "EEEE, MMMM d"; format24Hour = "EEEE, d MMMM"; textSize = 14f; setTextColor(0x99FFFFFF.toInt())
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD); isAllCaps = true; letterSpacing = 0.04f
        })
        val title = label(act, "Today", 34f, Color.WHITE, true)
        head.addView(title)
        frame.addView(head, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.TOP))
        // Big title gently shrinks as you scroll, like iOS large titles.
        scroll.setOnScrollChangeListener { _, _, y, _, _ ->
            val k = (y / act.dpx(80).toFloat()).coerceIn(0f, 1f)
            title.pivotX = 0f; title.pivotY = title.height.toFloat()
            title.scaleX = 1f - 0.22f * k; title.scaleY = 1f - 0.22f * k
        }
        l.addView(frame, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))

        // Swipe left anywhere to go back; tap the dim area to close.
        var x0 = 0f; var y0 = 0f; var horizontal = false
        scroll.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { x0 = e.rawX; y0 = e.rawY; horizontal = false }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - x0
                    if (!horizontal && dx < -act.dpx(14) && abs(dx) > abs(e.rawY - y0) * 1.4f) horizontal = true
                    if (horizontal) { frame.translationX = dx.coerceAtMost(0f); frame.alpha = 1f + dx / (frame.width * 1.5f); return@setOnTouchListener true }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (horizontal) {
                    if (frame.translationX < -act.dpx(90)) hide()
                    else { Motion.spring(frame, DynamicAnimation.TRANSLATION_X, 0f, Motion.FLUID); frame.animate().alpha(1f).setDuration(160).start() }
                    return@setOnTouchListener true
                }
            }
            false
        }
    }

    /** Called by the Edit button (opens the widget gallery). */
    var onEdit: (() -> Unit)? = null

    private fun pressable(v: View) {
        v.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> Motion.scaleTo(v, 0.97f, Motion.SNAPPY)
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> Motion.scaleTo(v, 1f, Motion.BOUNCY)
            }
            false
        }
    }

    override fun enter(l: FrameLayout) {
        super.enter(l)
        val f = sheet ?: return
        // The page slides in from the left, then each card floats up into place one after another.
        Motion.spring(f, DynamicAnimation.TRANSLATION_X, 0f, Motion.FLUID, start = -act.resources.displayMetrics.widthPixels * 0.35f)
        for ((i, t) in tiles.withIndex()) {
            t.alpha = 0f; t.translationY = act.dpx(36).toFloat(); t.scaleX = 0.96f; t.scaleY = 0.96f
            t.postDelayed({
                Motion.spring(t, DynamicAnimation.TRANSLATION_Y, 0f, Motion.FLUID)
                Motion.scaleTo(t, 1f, Motion.BOUNCY)
                Motion.alphaTo(t, 1f, Motion.SNAPPY)
            }, ((60 + i * 55) * Motion.scale).toLong())
        }
    }

    override fun exit(l: FrameLayout, done: () -> Unit) {
        sheet?.animate()?.translationX(-act.resources.displayMetrics.widthPixels * 0.6f)?.alpha(0f)?.setDuration((240 * Motion.scale).toLong())?.setInterpolator(EASE_IOS)?.start()
        super.exit(l, done)
    }
}

// ====================================================================== 31. StandBy

class StandBy(act: Activity, root: FrameLayout, stage: Ios.Stage) : IosLayer(act, root, stage, "standby") {
    /** +90 = phone turned left (top to the left), -90 = turned right. */
    var turn = 90f
    var battery: (() -> Int)? = null
    var charging: (() -> Boolean)? = null
    var photo: (() -> Bitmap?)? = null
    /** Tapped away by you (so it doesn't come straight back while the phone is still sideways). */
    var onUserClose: (() -> Unit)? = null

    private val prefs get() = act.getSharedPreferences("luncher", Context.MODE_PRIVATE)
    private fun opt(k: String, def: Boolean) = prefs.getBoolean("sb_$k", def)
    private fun ms(v: Int) = (v * Motion.scale).toLong()

    private var box: FrameLayout? = null
    private var host: FrameLayout? = null
    private var dots: LinearLayout? = null
    private var bg: GradientDrawable? = null
    private var bgAnim: ValueAnimator? = null
    private var curTop = Color.BLACK
    private var curBottom = Color.BLACK
    private var base: Int? = null
    private var pal = StandbyPalette.from(null, Color.WHITE)
    private var page = 0
    private var ring: StandbyRing? = null
    private var ringLabel: TextView? = null
    private var editor: View? = null

    /** Pages you swipe between. Photo only when it's turned on and there is a photo. */
    private fun pages(): List<String> = buildList {
        add("ambient"); add("focus"); add("night")
        if (opt("photo", true) && photo?.invoke() != null) add("photo")
    }
    private fun pageName(p: String) = when (p) { "focus" -> "Focus"; "night" -> "Night"; "photo" -> "Photo"; else -> "Clock" }

    /** The wallpaper's main colour (what the launcher's theme is built from). */
    private fun wallBase(): Int? = if (Build.VERSION.SDK_INT < 27) null else runCatching {
        android.app.WallpaperManager.getInstance(act).getWallpaperColors(android.app.WallpaperManager.FLAG_SYSTEM)?.primaryColor?.toArgb()
    }.getOrNull()

    private fun palFor(p: String) = StandbyPalette.from(base, ThemeEngine.accent, night = p == "night", nightRed = opt("night_red", false))

    override fun build(l: FrameLayout) {
        base = wallBase()
        val ps = pages()
        page = prefs.getInt("standby_page", 0).coerceIn(0, ps.size - 1)
        pal = palFor(ps[page])
        curTop = pal.bgTop; curBottom = pal.bgBottom
        bg = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(curTop, curBottom))
        l.background = bg
        // The real window size (the display size can leave out the navigation bar).
        val sw = root.width.takeIf { it > 0 } ?: act.resources.displayMetrics.widthPixels
        val sh = root.height.takeIf { it > 0 } ?: act.resources.displayMetrics.heightPixels
        // The launcher stays portrait; StandBy draws its own landscape page rotated to match the phone.
        val b = SwipeBox(act) { dir -> if (editor == null) go(page + dir) }.apply { rotation = turn }
        val h = FrameLayout(act)
        b.addView(h, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        val d = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER; importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO }
        b.addView(d, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = act.dpx(10) })
        box = b; host = h; dots = d
        // Only real controls react to a tap; tapping anywhere else puts StandBy away (as before).
        b.isClickable = true
        b.setOnClickListener { if (editor != null) closeEditor() else { onUserClose?.invoke(); hide() } }
        b.setOnLongClickListener { if (editor == null) openEditor(); true }
        b.contentDescription = "StandBy. Swipe sideways for other pages, touch and hold for options, tap to close."
        h.addView(buildPage(ps[page]), FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        renderDots()
        // A sh×sw box rotated 90° fills the portrait window exactly.
        l.addView(b, FrameLayout.LayoutParams(sh, sw, Gravity.CENTER))
    }

    // ------------------------------------------------------------------ motion

    /** The landscape "down" direction in portrait screen pixels (the page is rotated by [turn]). */
    private fun downOffset(px: Float): Pair<Float, Float> {
        val a = Math.toRadians(turn.toDouble())
        return (-kotlin.math.sin(a) * px).toFloat() to (kotlin.math.cos(a) * px).toFloat()
    }

    override fun enter(l: FrameLayout) {
        val b = box ?: return super.enter(l)
        if (Motion.scale <= 0f) return
        val (dx, dy) = downOffset(act.dpx(10).toFloat())
        l.alpha = 0f
        b.scaleX = 0.98f; b.scaleY = 0.98f; b.translationX = dx; b.translationY = dy
        l.animate().alpha(1f).setDuration(ms(300)).setInterpolator(EASE_IOS).start()
        b.animate().scaleX(1f).scaleY(1f).translationX(0f).translationY(0f).setDuration(ms(360)).setInterpolator(EASE_IOS).start()
    }

    override fun exit(l: FrameLayout, done: () -> Unit) {
        box?.animate()?.scaleX(0.98f)?.scaleY(0.98f)?.setDuration(ms(240))?.setInterpolator(EASE_IOS)?.start()
        l.animate().alpha(0f).setDuration(ms(240)).setInterpolator(EASE_IOS).withEndAction(done).start()
    }

    override fun onHidden() {
        bgAnim?.cancel(); bgAnim = null
        box = null; host = null; dots = null; ring = null; ringLabel = null; editor = null; bg = null
    }

    private fun fadeBgTo(top: Int, bottom: Int) {
        val g = bg ?: return
        bgAnim?.cancel()
        val fromTop = curTop; val fromBottom = curBottom
        curTop = top; curBottom = bottom
        if (Motion.scale <= 0f) { g.colors = intArrayOf(top, bottom); return }
        val ev = android.animation.ArgbEvaluator()
        bgAnim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = ms(300); interpolator = EASE_IOS
            addUpdateListener {
                val t = it.animatedFraction
                g.colors = intArrayOf(ev.evaluate(t, fromTop, top) as Int, ev.evaluate(t, fromBottom, bottom) as Int)
            }
            start()
        }
    }

    // ------------------------------------------------------------------ pages

    /** Moves to page [n] (sideways slide), or rebuilds the current page in place with a crossfade ([force]). */
    private fun go(n: Int, force: Boolean = false) {
        val h = host ?: return
        val ps = pages()
        val to = n.coerceIn(0, ps.size - 1)
        if (to == page && !force) return
        val dir = Integer.signum(to - page)
        page = to
        prefs.edit().putInt("standby_page", to).apply()
        val old = h.getChildAt(0)
        val nv = buildPage(ps[to])
        fadeBgTo(pal.bgTop, pal.bgBottom)
        h.addView(nv, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        renderDots()
        if (dir != 0) box?.announceForAccessibility("${pageName(ps[to])}, page ${to + 1} of ${ps.size}")
        if (old == null) return
        if (Motion.scale <= 0f) { h.removeView(old); return }
        val dist = act.dpx(36).toFloat() * dir
        nv.alpha = 0f; nv.translationX = dist
        nv.animate().alpha(1f).translationX(0f).setDuration(ms(280)).setInterpolator(EASE_IOS).start()
        old.animate().alpha(0f).translationX(-dist).setDuration(ms(220)).setInterpolator(EASE_IOS)
            .withEndAction { h.removeView(old) }.start()
    }

    private fun renderDots() {
        val d = dots ?: return
        d.removeAllViews()
        val ps = pages()
        if (ps.size < 2) return
        for (i in ps.indices) d.addView(View(act).apply {
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(if (i == page) pal.text else pal.muted) }
            alpha = if (i == page) 0.9f else 0.35f
        }, LinearLayout.LayoutParams(act.dpx(6), act.dpx(6)).apply { marginStart = act.dpx(4); marginEnd = act.dpx(4) })
    }

    private fun card(): GradientDrawable = GradientDrawable().apply {
        cornerRadius = act.dpx(24).toFloat(); setColor(pal.card); setStroke(act.dpx(1), pal.cardStroke)
    }

    private fun narrow(): Boolean {
        val d = act.resources.displayMetrics.density
        val longSide = (root.height.takeIf { it > 0 } ?: act.resources.displayMetrics.heightPixels) / d
        return longSide < 560f
    }

    private fun buildPage(p: String): View {
        pal = palFor(p)
        ring = null; ringLabel = null
        val narrow = narrow()
        val row = LinearLayout(act).apply {
            orientation = if (narrow) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(act.dpx(32), act.dpx(18), act.dpx(32), act.dpx(30))
        }
        if (p == "night") {
            // Night: just a dim clock. Red only if you chose it in the options.
            row.gravity = Gravity.CENTER
            row.addView(clock(true), LinearLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            return row
        }
        val side = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_VERTICAL }
        when (p) {
            "focus" -> side.addView(focusCard(), LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            "photo" -> side.addView(photoCard(), LinearLayout.LayoutParams(MATCH_PARENT, if (narrow) act.dpx(140) else MATCH_PARENT))
            else -> {
                side.addView(batteryCard(), LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
                if (opt("event", true) && !narrow)
                    side.addView(eventCard(), LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = act.dpx(12) })
            }
        }
        if (narrow) {
            row.addView(clock(false), LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
            row.addView(side, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = act.dpx(10) })
        } else {
            // Clock first: it takes most of the width.
            row.addView(clock(false), LinearLayout.LayoutParams(0, MATCH_PARENT, 0.58f))
            row.addView(side, LinearLayout.LayoutParams(0, MATCH_PARENT, 0.42f).apply { marginStart = act.dpx(24) })
        }
        return row
    }

    private fun clock(night: Boolean): View {
        val secs = opt("seconds", false)
        val col = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL; gravity = if (night) Gravity.CENTER else Gravity.CENTER_VERTICAL or Gravity.START }
        val t = TextClock(act).apply {
            // Follows the phone's 12/24-hour setting.
            format12Hour = if (secs) "h:mm:ss" else "h:mm"; format24Hour = if (secs) "H:mm:ss" else "H:mm"
            setTextColor(pal.text); typeface = Typeface.create("sans-serif", Typeface.BOLD)
            fontFeatureSettings = "tnum"; includeFontPadding = false; maxLines = 1
            gravity = if (night) Gravity.CENTER else Gravity.CENTER_VERTICAL or Gravity.START
            setAutoSizeTextTypeUniformWithConfiguration(36, if (night) 150 else 170, 2, android.util.TypedValue.COMPLEX_UNIT_SP)
            if (night) alpha = 0.85f
        }
        col.addView(t, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        col.addView(TextClock(act).apply {
            format12Hour = "EEEE, MMMM d"; format24Hour = "EEEE, d MMMM"; textSize = 18f; setTextColor(pal.muted)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            gravity = if (night) Gravity.CENTER else Gravity.START
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        return col
    }

    private fun batteryCard(): View {
        val c = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; background = card()
            setPadding(act.dpx(16), act.dpx(14), act.dpx(16), act.dpx(14))
        }
        val r = StandbyRing(act).apply { track = pal.track; fill = pal.accent; ink = pal.text; set(battery?.invoke() ?: 0, false) }
        ring = r
        c.addView(r, LinearLayout.LayoutParams(act.dpx(56), act.dpx(56)))
        val lab = label(act, "", 17f, pal.text, true)
        ringLabel = lab
        c.addView(lab, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginStart = act.dpx(14) })
        updateBatteryText()
        return c
    }

    private fun updateBatteryText() {
        val lvl = battery?.invoke() ?: 0
        val on = charging?.invoke() ?: true
        ringLabel?.text = when { lvl >= 100 -> "Fully charged"; on -> "Charging"; else -> "Not charging" }
        ring?.contentDescription = "Battery $lvl percent"
    }

    /** Call when the battery level or charging state changes (animates only on a real change). */
    fun refreshBattery() {
        if (!isShowing) return
        ring?.set(battery?.invoke() ?: 0, true)
        updateBatteryText()
    }

    /** Call after the launcher's theme or wallpaper colours change: StandBy recolours in place. */
    fun retheme() {
        if (!isShowing) return
        base = wallBase()
        // Only when the colours really changed, and never under the open options card.
        if (palFor(pages().getOrElse(page) { "ambient" }) == pal || editor != null) return
        go(page, force = true)
    }

    private fun eventCard(): View {
        val c = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL; background = card()
            setPadding(act.dpx(16), act.dpx(14), act.dpx(16), act.dpx(14))
        }
        c.addView(label(act, "NEXT UP", 12f, pal.muted, true).apply { letterSpacing = 0.08f })
        val title = label(act, " ", 17f, pal.text, true).apply { maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END }
        val meta = label(act, " ", 14f, pal.muted).apply { maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END; fontFeatureSettings = "tnum" }
        c.addView(title, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = act.dpx(4) })
        c.addView(meta)
        // Read off the main thread; shows only what the calendar really has.
        val ctx = act.applicationContext
        Thread {
            val allowed = GilbertPlanner.calendarAllowed(ctx)
            val now = System.currentTimeMillis()
            val e = if (allowed) GilbertPlanner.events(ctx, "today").firstOrNull { it.end > now } else null
            act.runOnUiThread {
                if (!c.isAttachedToWindow && c.parent == null) return@runOnUiThread
                when {
                    !allowed -> { title.text = "Calendar not connected"; meta.text = "Allow calendar access to see your next event here." }
                    e == null -> { title.text = "Nothing else today"; meta.text = "Your calendar is clear." }
                    else -> {
                        title.text = e.title
                        val time = if (e.allDay) "All day" else android.text.format.DateFormat.getTimeFormat(ctx).format(java.util.Date(e.start))
                        meta.text = if (e.where.isBlank()) time else "$time · ${e.where}"
                    }
                }
                c.contentDescription = "Next up: ${title.text}, ${meta.text}"
            }
        }.start()
        return c
    }

    private fun focusCard(): View {
        val c = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL; background = card()
            setPadding(act.dpx(18), act.dpx(16), act.dpx(18), act.dpx(16))
        }
        c.addView(label(act, "Focus session", 19f, pal.text, true))
        val status = label(act, "", 15f, pal.muted).apply { fontFeatureSettings = "tnum" }
        c.addView(status, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = act.dpx(2) })
        val onBtn = StandbyPalette.readable(if (StandbyPalette.lum(pal.accent) > 0.5) Color.BLACK else Color.WHITE, pal.accent)
        val btn = label(act, "", 16f, onBtn, true).apply {
            gravity = Gravity.CENTER; isClickable = true; isFocusable = true
            background = GradientDrawable().apply { cornerRadius = act.dpx(22).toFloat(); setColor(pal.accent) }
            setPadding(act.dpx(18), 0, act.dpx(18), 0)
        }
        c.addView(btn, LinearLayout.LayoutParams(MATCH_PARENT, act.dpx(46)).apply { topMargin = act.dpx(14) })
        var shownLeft = ""
        val render: () -> Unit = {
            val run = TimerState.running
            val left = if (run) "${TimerState.format(TimerState.remaining)} left" else "25 minutes"
            if (left != shownLeft) { shownLeft = left; status.text = left }
            val want = if (run) "Stop Timer" else "Start Timer"
            if (btn.text != want) { btn.text = want; btn.contentDescription = if (run) "Stop the focus timer" else "Start a 25 minute focus timer" }
        }
        btn.setOnClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
            if (TimerState.running) TimerState.cancel(act) else TimerState.start(act, 25, "Focus")
            render()
        }
        btn.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> Motion.scaleTo(v, 0.96f, Motion.SNAPPY)
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> Motion.scaleTo(v, 1f, Motion.BOUNCY)
            }
            false
        }
        // The countdown ticks only while this page is on screen.
        c.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) { TimerState.add(render); render() }
            override fun onViewDetachedFromWindow(v: View) { TimerState.remove(render) }
        })
        render()
        return c
    }

    private fun photoCard(): View {
        val r = act.dpx(24).toFloat()
        val f = FrameLayout(act).apply {
            background = card(); clipToOutline = true
            outlineProvider = object : android.view.ViewOutlineProvider() { override fun getOutline(v: View, o: android.graphics.Outline) = o.setRoundRect(0, 0, v.width, v.height, r) }
        }
        photo?.invoke()?.let { f.addView(ImageView(act).apply { setImageBitmap(it); scaleType = ImageView.ScaleType.CENTER_CROP; contentDescription = "Photo" }, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT)) }
        return f
    }

    // ------------------------------------------------------------------ options (touch and hold)

    private fun openEditor() {
        val b = box ?: return
        b.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        val scrim = FrameLayout(act).apply { setBackgroundColor(0x99000000.toInt()); isClickable = true; setOnClickListener { closeEditor() } }
        val col = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL; background = card(); isClickable = true
            setPadding(act.dpx(20), act.dpx(16), act.dpx(20), act.dpx(14))
        }
        col.addView(label(act, "StandBy Options", 19f, pal.text, true), LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = act.dpx(6) })
        val states = android.content.res.ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(pal.accent, pal.muted))
        fun row(text: String, key: String, def: Boolean) {
            col.addView(android.widget.Switch(act).apply {
                this.text = text; textSize = 16f; setTextColor(pal.text); isChecked = opt(key, def)
                thumbTintList = states; trackTintList = states
                minHeight = act.dpx(48)
                setOnCheckedChangeListener { _, v -> prefs.edit().putBoolean("sb_$key", v).apply(); go(page, force = true) }
            }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        }
        row("Show seconds", "seconds", false)
        row("Next calendar event", "event", true)
        row("Photo page", "photo", true)
        row("Red clock on Night page", "night_red", false)
        col.addView(label(act, "Done", 16f, pal.accent, true).apply {
            gravity = Gravity.CENTER; isClickable = true; isFocusable = true; minHeight = act.dpx(44)
            contentDescription = "Close StandBy options"
            setOnClickListener { closeEditor() }
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = act.dpx(4) })
        val scroll = ScrollView(act).apply { isVerticalScrollBarEnabled = false; addView(col) }
        scrim.addView(scroll, FrameLayout.LayoutParams(act.dpx(340), WRAP_CONTENT, Gravity.CENTER))
        b.addView(scrim, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        editor = scrim
        if (Motion.scale > 0f) { scrim.alpha = 0f; scrim.animate().alpha(1f).setDuration(ms(200)).setInterpolator(EASE_IOS).start() }
        scrim.announceForAccessibility("StandBy options")
    }

    private fun closeEditor() {
        val e = editor ?: return
        editor = null
        renderDots()
        if (Motion.scale <= 0f) { box?.removeView(e); return }
        e.animate().alpha(0f).setDuration(ms(180)).setInterpolator(EASE_IOS).withEndAction { (e.parent as? FrameLayout)?.removeView(e) }.start()
    }

    /** Lets a sideways swipe turn the page without the tap/hold underneath also firing. */
    private class SwipeBox(ctx: Context, val onSwipe: (Int) -> Unit) : FrameLayout(ctx) {
        private val slop = android.view.ViewConfiguration.get(ctx).scaledTouchSlop
        private var downX = 0f
        private var downY = 0f
        private var swiping = false
        override fun dispatchTouchEvent(e: MotionEvent): Boolean {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { downX = e.x; downY = e.y; swiping = false }
                MotionEvent.ACTION_MOVE -> if (!swiping) {
                    val dx = e.x - downX; val dy = e.y - downY
                    if (abs(dx) > slop * 2 && abs(dx) > abs(dy) * 1.5f) {
                        swiping = true
                        val c = MotionEvent.obtain(e).apply { action = MotionEvent.ACTION_CANCEL }
                        super.dispatchTouchEvent(c); c.recycle()
                    }
                }
                MotionEvent.ACTION_UP -> if (swiping) {
                    swiping = false
                    val dx = e.x - downX
                    if (abs(dx) > 48 * resources.displayMetrics.density) onSwipe(if (dx < 0) 1 else -1)
                    return true
                }
                MotionEvent.ACTION_CANCEL -> if (swiping) { swiping = false; return true }
            }
            if (swiping) return true
            return super.dispatchTouchEvent(e)
        }
    }
}

/** StandBy's small battery ring: level as an arc with the percentage inside. Animates only on a real change. */
class StandbyRing(ctx: Context) : View(ctx) {
    private val d = ctx.resources.displayMetrics.density
    var track = 0x33FFFFFF
    var fill = Color.WHITE
    var ink = Color.WHITE
    private var target = -1
    private var shown = 0f
    private var anim: ValueAnimator? = null
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER; typeface = Typeface.create("sans-serif-medium", Typeface.BOLD); fontFeatureSettings = "tnum"
    }
    private val oval = RectF()

    fun set(level: Int, animate: Boolean) {
        val l = level.coerceIn(0, 100)
        if (l == target) return
        target = l
        anim?.cancel()
        if (!animate || Motion.scale <= 0f || !isAttachedToWindow) { shown = l.toFloat(); invalidate(); return }
        anim = ValueAnimator.ofFloat(shown, l.toFloat()).apply {
            duration = (160 * Motion.scale).toLong(); interpolator = EASE_IOS
            addUpdateListener { shown = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    override fun onDetachedFromWindow() { anim?.cancel(); super.onDetachedFromWindow() }

    override fun onDraw(c: Canvas) {
        val sw = 5f * d
        stroke.strokeWidth = sw
        oval.set(sw / 2, sw / 2, width - sw / 2, height - sw / 2)
        stroke.color = track; c.drawArc(oval, 0f, 360f, false, stroke)
        stroke.color = fill; c.drawArc(oval, -90f, 3.6f * shown, false, stroke)
        text.color = ink; text.textSize = 14f * d
        c.drawText("${target.coerceAtLeast(0)}%", width / 2f, height / 2f - (text.descent() + text.ascent()) / 2, text)
    }
}

// ====================================================================== 32. Charging ring

class ChargingRing(act: Activity, root: FrameLayout, stage: Ios.Stage) : IosLayer(act, root, stage, "charging") {
    var level = 0
    override fun build(l: FrameLayout) {
        l.isClickable = false
        val ring = RingView(act, level)
        l.addView(ring, FrameLayout.LayoutParams(act.dpx(170), act.dpx(170), Gravity.CENTER))
        ring.scaleX = 0.6f; ring.scaleY = 0.6f
        Motion.scaleTo(ring, 1f, Motion.BOUNCY)
        ring.play()
        l.postDelayed({ hide() }, 2200)
    }

    private class RingView(c: Context, private val level: Int) : View(c) {
        private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = 0x3330D158; strokeCap = Paint.Cap.ROUND }
        private val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = 0xFF30D158.toInt(); strokeCap = Paint.Cap.ROUND }
        private val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = 0x8830D158.toInt(); strokeCap = Paint.Cap.ROUND }
        private val disc = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xCC000000.toInt() }
        private val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textAlign = Paint.Align.CENTER; typeface = Typeface.create("sans-serif-medium", Typeface.BOLD) }
        private var p = 0f
        private val box = RectF()
        init { setLayerType(LAYER_TYPE_SOFTWARE, null) } // blur mask needs software; tiny view, drawn ~40 frames once
        fun play() = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = (900 * Motion.scale.coerceAtLeast(0.3f)).toLong(); interpolator = EASE_IOS
            addUpdateListener { p = it.animatedValue as Float; invalidate() }; start()
        }
        override fun onDraw(c: Canvas) {
            val s = width.coerceAtMost(height).toFloat()
            val sw = s * 0.08f
            track.strokeWidth = sw; arc.strokeWidth = sw; glow.strokeWidth = sw * 1.6f
            if (glow.maskFilter == null) glow.maskFilter = BlurMaskFilter(sw, BlurMaskFilter.Blur.NORMAL)
            box.set(sw * 1.5f, sw * 1.5f, s - sw * 1.5f, s - sw * 1.5f)
            c.drawCircle(s / 2, s / 2, s / 2, disc)
            c.drawArc(box, 0f, 360f, false, track)
            val sweep = 360f * level.coerceIn(0, 100) / 100f * p
            c.drawArc(box, -90f, sweep, false, glow)
            c.drawArc(box, -90f, sweep, false, arc)
            txt.textSize = s * 0.2f
            c.drawText("⚡${(level * p).toInt()}%", s / 2, s / 2 + txt.textSize * 0.35f, txt)
        }
    }
}

// ====================================================================== 29. Siri glow

/** Rainbow glow around the screen edge; brightens with your voice. Only runs while listening. */
class EdgeGlowView(c: Context) : View(c) {
    var level = 0f
        set(v) { field = v.coerceIn(0f, 1f) }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val soft = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private var angle = 0f
    private var running = false
    private val box = RectF()
    private val colors = intArrayOf(0xFF0A84FF.toInt(), 0xFFBF5AF2.toInt(), 0xFFFF375F.toInt(), 0xFFFF9F0A.toInt(), 0xFF64D2FF.toInt(), 0xFF0A84FF.toInt())
    private val tick = object : Runnable { override fun run() { if (!running) return; angle = (angle + 3f) % 360f; invalidate(); postOnAnimation(this) } }

    fun start() {
        if (running) return
        running = true; visibility = VISIBLE; alpha = 0f
        animate().alpha(1f).setDuration(260).start()
        postOnAnimation(tick)
    }
    fun stop() {
        if (!running) return
        running = false
        animate().alpha(0f).setDuration(260).withEndAction { visibility = GONE }.start()
    }
    override fun onDetachedFromWindow() { running = false; super.onDetachedFromWindow() }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        val r = resources.displayMetrics.density * 44f
        val shader = SweepGradient(w / 2, h / 2, colors, null).apply {
            setLocalMatrix(android.graphics.Matrix().apply { setRotate(angle, w / 2, h / 2) })
        }
        val sw = resources.displayMetrics.density * (5f + 7f * level)
        paint.shader = shader; paint.strokeWidth = sw
        soft.shader = shader; soft.strokeWidth = sw * 3.2f; soft.alpha = 90
        box.set(0f, 0f, w, h)
        c.drawRoundRect(box, r, r, soft)
        c.drawRoundRect(box, r, r, paint)
    }
}

// ====================================================================== 33. Live weather sky

class SkyView(c: Context) : View(c) {
    var sky = Ios.Sky.CLEAR_DAY
        set(v) { field = v; seed() }
    /** Asked before each frame: may the sky move right now? (Stage + battery saver + visible). */
    var fps: () -> Int = { 0 }
    private val bgPaint = Paint()
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG)
    // Soft clouds from a cached radial gradient (GPU-friendly, no blur pass).
    private val cloud = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = android.graphics.RadialGradient(0f, 0f, 100f, intArrayOf(0xFFFFFFFF.toInt(), 0x00FFFFFF), null, Shader.TileMode.CLAMP)
    }
    private var parts = FloatArray(0)
    private var t = 0f
    private var lastH = 0

    private fun seed() {
        val n = when (sky) { Ios.Sky.RAIN, Ios.Sky.STORM -> 70; Ios.Sky.SNOW -> 55; Ios.Sky.CLEAR_NIGHT -> 60; Ios.Sky.CLOUDS, Ios.Sky.FOG -> 6; else -> 4 }
        val r = Random(7)
        parts = FloatArray(n * 3) { i -> when (i % 3) { 0 -> r.nextFloat(); 1 -> r.nextFloat(); else -> 0.4f + r.nextFloat() * 0.6f } }
        lastH = 0
        invalidate()
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        if (lastH != height) {
            lastH = height
            val (top, bottom) = when (sky) {
                Ios.Sky.CLEAR_DAY -> 0xFF2F7BD9.toInt() to 0xFF8EC5F5.toInt()
                Ios.Sky.CLEAR_NIGHT -> 0xFF050816.toInt() to 0xFF1B2440.toInt()
                Ios.Sky.CLOUDS -> 0xFF5A6E85.toInt() to 0xFF9AAABB.toInt()
                Ios.Sky.RAIN -> 0xFF2E3A48.toInt() to 0xFF56677A.toInt()
                Ios.Sky.STORM -> 0xFF15191F.toInt() to 0xFF3A4350.toInt()
                Ios.Sky.SNOW -> 0xFF7D8DA3.toInt() to 0xFFC9D3DF.toInt()
                Ios.Sky.FOG -> 0xFF7A8088.toInt() to 0xFFB4B9BF.toInt()
            }
            bgPaint.shader = LinearGradient(0f, 0f, 0f, h, top, bottom, Shader.TileMode.CLAMP)
        }
        c.drawRect(0f, 0f, w, h, bgPaint)
        val n = parts.size / 3
        for (i in 0 until n) {
            val x0 = parts[i * 3]; val y0 = parts[i * 3 + 1]; val z = parts[i * 3 + 2]
            when (sky) {
                Ios.Sky.RAIN, Ios.Sky.STORM -> {
                    val y = ((y0 + t * 0.9f * z) % 1f) * h; val x = x0 * w
                    dot.color = Color.argb((90 * z).toInt(), 200, 220, 255); dot.strokeWidth = 2f * z
                    c.drawLine(x, y, x - 6f * z, y + 30f * z, dot)
                }
                Ios.Sky.SNOW -> {
                    val y = ((y0 + t * 0.12f * z) % 1f) * h; val x = (x0 * w + kotlin.math.sin((t * 2 + i).toDouble()).toFloat() * 14f)
                    dot.color = Color.argb((200 * z).toInt(), 255, 255, 255); c.drawCircle(x, y, 3f * z + 1f, dot)
                }
                Ios.Sky.CLEAR_NIGHT -> {
                    val tw = 0.5f + 0.5f * kotlin.math.sin((t * 3 + i * 1.7f).toDouble()).toFloat()
                    dot.color = Color.argb((160 * z * tw).toInt(), 255, 255, 255); c.drawCircle(x0 * w, y0 * h * 0.7f, 1.6f * z, dot)
                }
                else -> {
                    val x = ((x0 + t * 0.015f * z) % 1.3f - 0.15f) * w; val y = y0 * h * 0.5f
                    cloud.alpha = (if (sky == Ios.Sky.CLEAR_DAY) 60f else 120f * z).toInt().coerceAtMost(150)
                    c.save(); c.translate(x, y); c.scale(2.2f * z, 0.7f * z); c.drawCircle(0f, 0f, 100f, cloud); c.restore()
                }
            }
        }
        if (sky == Ios.Sky.STORM && (t * 10).toInt() % 97 == 0) c.drawColor(0x33FFFFFF)
        val f = fps()
        if (f > 0 && isShown) {
            t += 1f / f
            postInvalidateDelayed(1000L / f)
        }
    }

    /** Called when the sky may move again (home visible, nothing covering it). */
    fun wake() { if (fps() > 0) invalidate() }
}

// ====================================================================== 34. Lock-style page

class LockCover(act: Activity, root: FrameLayout, stage: Ios.Stage) : IosLayer(act, root, stage, "lockpage") {
    var info: (() -> String)? = null
    private var content: LinearLayout? = null

    override fun build(l: FrameLayout) {
        l.setBackgroundColor(Color.argb(120, 0, 0, 0))
        val col = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; setPadding(0, act.dpx(90), 0, 0) }
        content = col
        col.addView(TextClock(act).apply {
            format12Hour = "EEEE, MMMM d"; format24Hour = "EEEE, d MMMM"; textSize = 19f; setTextColor(0xE6FFFFFF.toInt())
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        })
        col.addView(TextClock(act).apply {
            format12Hour = "h:mm"; format24Hour = "H:mm"; textSize = 96f; setTextColor(Color.WHITE)
            typeface = Typeface.create("sans-serif", Typeface.BOLD); includeFontPadding = false
        })
        info?.invoke()?.takeIf { it.isNotBlank() }?.let {
            col.addView(label(act, it, 15f, Color.WHITE).apply {
                setPadding(act.dpx(14), act.dpx(7), act.dpx(14), act.dpx(7)); background = Glass.panel(act, 16f)
            }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = act.dpx(14) })
        }
        l.addView(col, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.TOP))
        val hint = label(act, "Swipe up to open", 14f, 0xCCFFFFFF.toInt()).apply { gravity = Gravity.CENTER }
        l.addView(hint, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.BOTTOM).apply { bottomMargin = act.dpx(60) })
        l.addView(View(act).apply { background = Glass.pill(0xCCFFFFFF.toInt(), act.dpx(3).toFloat()) },
            FrameLayout.LayoutParams(act.dpx(134), act.dpx(5), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = act.dpx(34) })
        // Follow the finger up; let go past a third of the screen (or fling) to open.
        var y0 = 0f; var t0 = 0L
        l.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { y0 = e.rawY; t0 = e.eventTime }
                MotionEvent.ACTION_MOVE -> { val dy = (e.rawY - y0).coerceAtMost(0f); l.translationY = dy; l.alpha = 1f + dy / l.height.coerceAtLeast(1) }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    val dy = y0 - e.rawY; val fast = dy > act.dpx(60) && e.eventTime - t0 < 250
                    if (dy > l.height / 3f || fast) {
                        l.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                        l.animate().translationY(-l.height.toFloat()).alpha(0f).setDuration((220 * Motion.scale).toLong()).withEndAction { hide(immediate = true) }.start()
                    } else { Motion.spring(l, DynamicAnimation.TRANSLATION_Y, 0f, Motion.FLUID); l.animate().alpha(1f).setDuration(150).start() }
                }
            }
            true
        }
    }
}

// ====================================================================== 13. App Lock

object AppLock {
    /** Asks for your fingerprint (or screen lock) before [onPass]. Falls back to opening on old phones. */
    fun check(act: Activity, appName: String, onPass: () -> Unit) {
        if (Build.VERSION.SDK_INT < 28) { onPass(); return }
        val b = android.hardware.biometrics.BiometricPrompt.Builder(act)
            .setTitle("Unlock $appName")
            .setSubtitle("Use your fingerprint to open")
        if (Build.VERSION.SDK_INT >= 30) b.setAllowedAuthenticators(
            android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_WEAK or
                android.hardware.biometrics.BiometricManager.Authenticators.DEVICE_CREDENTIAL)
        else if (Build.VERSION.SDK_INT >= 29) @Suppress("DEPRECATION") b.setDeviceCredentialAllowed(true)
        // Android 9 has no screen-lock fallback in the prompt (that call crashed there): it needs a Cancel button.
        else b.setNegativeButton("Cancel", act.mainExecutor) { _, _ -> }
        val prompt = runCatching { b.build() }.getOrElse { onPass(); return }
        runCatching {
            prompt.authenticate(android.os.CancellationSignal(), act.mainExecutor,
                object : android.hardware.biometrics.BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: android.hardware.biometrics.BiometricPrompt.AuthenticationResult?) = onPass()
                    override fun onAuthenticationError(code: Int, msg: CharSequence?) {
                        // No fingerprint or screen lock set up on this phone: the lock can't work, so don't trap the app.
                        if (code == android.hardware.biometrics.BiometricPrompt.BIOMETRIC_ERROR_HW_NOT_PRESENT ||
                            code == android.hardware.biometrics.BiometricPrompt.BIOMETRIC_ERROR_HW_UNAVAILABLE ||
                            code == android.hardware.biometrics.BiometricPrompt.BIOMETRIC_ERROR_NO_BIOMETRICS ||
                            (Build.VERSION.SDK_INT >= 29 && code == android.hardware.biometrics.BiometricPrompt.BIOMETRIC_ERROR_NO_DEVICE_CREDENTIAL)) onPass()
                    }
                })
        }.onFailure { onPass() }
    }
}
