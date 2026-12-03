package com.luncher.home

import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import java.util.Calendar
import kotlin.math.roundToInt

/**
 * Landscape Home Screen, iPhone Duo style: turn the phone sideways and it opens like a book — a
 * tall photo card with the clock and battery on the left half, and on the right half two widgets,
 * your apps and the dock standing up at the edge, with a soft hinge down the middle. The launcher window stays portrait; this page is drawn turned
 * to match the phone, and the status/nav bars hide while it shows.
 */
class LandscapeHome(act: Activity, root: FrameLayout, stage: Ios.Stage) : IosLayer(act, root, stage, "landscape") {
    var turn = -90f
    var apps: (() -> List<AppInfo>)? = null
    var dock: (() -> List<AppInfo>)? = null
    var onLaunch: ((AppInfo, View) -> Unit)? = null
    var battery: (() -> Int)? = null
    var charging: (() -> Boolean)? = null
    var showLabels = true
    private var land: View? = null
    private val hiddenUnder = ArrayList<Pair<View, Int>>()

    private fun dp(v: Int) = (v * act.resources.displayMetrics.density).roundToInt()
    private val ease = PathInterpolator(0.2f, 0.9f, 0.1f, 1f)

    /** A folder's name and apps, or null if [AppInfo] isn't a folder. */
    var folderOf: ((AppInfo) -> Pair<String, List<AppInfo>>?)? = null
    /** Hide / bring back the launcher's floating extras (island, sidebars, tools) around this page. */
    var onChrome: ((Boolean) -> Unit)? = null
    private var pageLayer: FrameLayout? = null
    private var folderLayer: View? = null
    private var W = 0
    private var H = 0

    /** Photos for the big left card (your Photo widgets' pictures). */
    var photos: (() -> List<android.graphics.Bitmap>)? = null
    /** Opens Search (the round button at the bottom right). */
    var onSearch: (() -> Unit)? = null
    private var slideshow: Runnable? = null

    /** What the page was built with (apps, dock, photos). If the launcher was still loading, the page fills in later. */
    private var builtSig = ""
    private fun dataSig() = "${apps?.invoke()?.size ?: 0}|${dock?.invoke()?.size ?: 0}|${photos?.invoke()?.size ?: 0}"

    /**
     * Rebuild the Duo page in place when its apps / dock / photos changed — e.g. after coming back from an app,
     * the launcher may reload and the page must not stay empty. No animation, nothing else changes.
     */
    fun refresh(force: Boolean = false): Boolean {
        val l = pageLayer ?: return false
        if (!isShowing || editing || popup != null || folderLayer != null) return false
        if (!force && dataSig() == builtSig) return false
        land?.removeCallbacks(tick)
        l.removeAllViews(); slots.clear()
        land?.removeCallbacks(navWatch)
        build(l)
        land?.postDelayed(tick, 1000); land?.postDelayed(navWatch, 150)
        return true
    }

    override fun build(l: FrameLayout) {
        pageLayer = l
        builtSig = dataSig()
        l.setBackgroundColor(0x40000000)
        // Use the real window size (bars hide while this shows), not the smaller display size.
        val rw = root.width.takeIf { it > 0 } ?: act.resources.displayMetrics.widthPixels
        val rh = root.height.takeIf { it > 0 } ?: act.resources.displayMetrics.heightPixels
        W = maxOf(rw, rh); H = minOf(rw, rh)
        val dockApps = dock?.invoke().orEmpty().take(5)
        val g = Ios.duoLayout(W, H, act.resources.displayMetrics.density, showLabels, dockApps.isNotEmpty())
        val page = FrameLayout(act).apply { rotation = turn; clipChildren = false }
        land = page

        edge.clear(); appleStatus = null; batteryRing = null; dockView = null; searchBtn = null
        if (appleBar?.invoke() != false) {
            // ---- iPhone status bar, sideways: the time on the left, signal / data / Wi-Fi / volume / battery on the right.
            page.addView(android.widget.TextClock(act).apply {
                format12Hour = "h:mm"; format24Hour = "H:mm"; textSize = 14f; setTextColor(Color.WHITE)
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD); gravity = Gravity.CENTER_VERTICAL
                setOnClickListener { v -> v.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK); openControls(false) }
            }, at(g.side + dp(6), 0, dp(90), g.top))
            val st = AppleStatus(act).apply {
                refresh(this@LandscapeHome.battery?.invoke() ?: 0, this@LandscapeHome.charging?.invoke() == true)
                setOnClickListener { v -> v.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK); openControls(false) }
            }
            appleStatus = st; st.locked = locked?.invoke() == true
            page.addView(st, at(W - g.side - dp(150), 0, dp(150), g.top))
            edge += st
        } else {
            // ---- iPhone Duo status: time over a round battery ring at the top-right corner (tap = Controls).
            val status = LinearLayout(act).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
                setOnClickListener { v -> v.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK); openControls(false) }
            }
            status.addView(android.widget.TextClock(act).apply {
                format12Hour = "h:mm"; format24Hour = "H:mm"; textSize = 11f; setTextColor(Color.WHITE)
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD); gravity = Gravity.CENTER
            })
            status.addView(BatteryRing(act).also { batteryRing = it; it.set(battery?.invoke() ?: 0, charging?.invoke() == true) },
                LinearLayout.LayoutParams(dp(28), dp(28)).apply { topMargin = dp(3) })
            page.addView(status, at(W - g.side - dp(44), dp(4), dp(44), dp(52)))
            edge += status
        }

        // ---- The hinge: just a soft shadow down the middle (no drawn line), like the fold of iPhone Duo.
        page.addView(View(act).apply {
            background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(0x00000000, 0x1A000000, 0x38000000, 0x1A000000, 0x00000000))
        }, at(g.hinge - dp(14), 0, dp(28), H))

        // ---- Left half: a tall photo card, then the clock, date and battery.
        page.addView(slot("big", "photos"), at(g.side, g.top, g.photoW, g.contentH))
        val clockCol = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.START }
        clockCol.addView(android.widget.TextClock(act).apply {
            format12Hour = "EEEE"; format24Hour = "EEEE"; textSize = 15f; setTextColor(0xFFFF453A.toInt())
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        })
        clockCol.addView(android.widget.TextClock(act).apply {
            format12Hour = "h:mm"; format24Hour = "H:mm"; textSize = 50f; setTextColor(Color.WHITE)
            typeface = Typeface.create("sans-serif", Typeface.BOLD); includeFontPadding = false
            setShadowLayer(dp(6).toFloat(), 0f, dp(1).toFloat(), 0x66000000)
        })
        clockCol.addView(android.widget.TextClock(act).apply {
            format12Hour = "MMMM d"; format24Hour = "d MMMM"; textSize = 15f; setTextColor(0xCCFFFFFF.toInt())
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        })
        page.addView(clockCol, at(g.clockLeft, g.top + dp(4), g.clockW, WRAP_CONTENT))
        val cardH = minOf(dp(112), g.contentH / 2)
        page.addView(slot("mini", "auto"), at(g.clockLeft, g.top + g.contentH - cardH, g.clockW, cardH))

        // ---- Right half: two widgets on top.
        page.addView(slot("w1", "weather"), at(g.rightLeft, g.top, g.widgetW, g.widgetH))
        page.addView(slot("w2", "calendar"), at(g.rightLeft + g.widgetW + dp(12), g.top, g.widgetW, g.widgetH))

        // ---- ...your apps under them (folders open sideways too), paged.
        val list = apps?.invoke().orEmpty()
        val per = g.cols * g.rows
        val pageCount = ((list.size + per - 1) / per).coerceAtLeast(1)
        val pages = (0 until pageCount).map { p -> grid(list.drop(p * per).take(per), g.cols, g.rows) }
        val middle = FrameLayout(act)
        val vp = ViewPager2(act).apply { adapter = Pages(pages); offscreenPageLimit = 1 }
        (vp.getChildAt(0) as? RecyclerView)?.overScrollMode = View.OVER_SCROLL_NEVER
        middle.addView(vp, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT).apply { bottomMargin = dp(12) })
        val dots = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        val dotViews = (0 until pageCount).map { i -> View(act).apply { background = Glass.circle(Color.WHITE); alpha = if (i == 0) 1f else 0.35f } }
        if (pageCount > 1) dotViews.forEach { dots.addView(it, LinearLayout.LayoutParams(dp(6), dp(6)).apply { setMargins(dp(4), 0, dp(4), 0) }) }
        middle.addView(dots, FrameLayout.LayoutParams(MATCH_PARENT, dp(10), Gravity.BOTTOM))
        vp.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) {
                dotViews.forEachIndexed { i, d -> d.animate().alpha(if (i == position) 1f else 0.35f).setDuration(150).start() }
                if (position > 0) vp.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            }
        })
        page.addView(middle, at(g.rightLeft, g.gridTop, g.gridW, g.gridH + dp(12)))

        // ---- The dock, standing up at the right edge, with Search under it.
        val shownDock = dockApps.take(g.dockSlots)
        if (shownDock.isNotEmpty()) {
            val dockCol = LinearLayout(act).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
                setPadding(dp(8), dp(8), dp(8), dp(8))
                background = Glass.panel(act, 26f)
            }
            val room = g.contentH - dp(52) - dp(28) - (if (switcherOn?.invoke() == true) dp(52) else 0)   // above Search (and the switcher)
            val fit = shownDock.take(((room - dp(16)) / dp(56)).coerceAtLeast(1))
            for (a in fit) dockCol.addView(icon(a, false, size = 46), LinearLayout.LayoutParams(dp(46), dp(46)).apply { setMargins(0, dp(5), 0, dp(5)) })
            val dockH = (fit.size * dp(56) + dp(16)).coerceAtMost(room)
            page.addView(dockCol, at(g.dockLeft, g.top + dp(28) + (room - dockH) / 2, g.dockW, dockH))
            edge += dockCol; dockView = dockCol
        }
        page.addView(TextView(act).also { edge += it; searchBtn = it }.apply {
            text = "⌕"; textSize = 22f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            background = Glass.panel(act, 22f)
            setOnClickListener { v -> v.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK); openSearch() }
        }, at(if (g.dockW > 0) g.dockLeft + (g.dockW - dp(44)) / 2 else W - g.side - dp(44),
            g.top + g.contentH - dp(44), dp(44), dp(44)))

        // ---- App Switcher button, above Search: your recent apps, sideways.
        if (switcherOn?.invoke() == true) page.addView(SwitcherIcon(act).also { edge += it }.apply {
            background = Glass.panel(act, 22f)
            setOnClickListener { v -> v.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK); openSwitcher() }
        }, at(if (g.dockW > 0) g.dockLeft + (g.dockW - dp(44)) / 2 else W - g.side - dp(44),
            g.top + g.contentH - dp(44) - dp(52), dp(44), dp(44)))

        // ---- The Dynamic Island, on top of the Duo page (music, timers, charging… live).
        val pill = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), 0, dp(10), 0); minimumWidth = dp(96)
            background = GradientDrawable().apply { setColor(Color.BLACK); cornerRadius = dp(15).toFloat() }
            elevation = dp(4).toFloat()
            setOnClickListener { v -> v.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK); openIsland() }
        }
        islandPill = pill; lastSig = null
        if (islandOn?.invoke() == false) pill.visibility = View.GONE
        page.addView(pill, FrameLayout.LayoutParams(WRAP_CONTENT, dp(30), Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = dp(2) })
        renderIsland()

        // A W×H box turned 90° fills the portrait window exactly.
        l.addView(page, FrameLayout.LayoutParams(W, H, Gravity.CENTER))
    }

    // ================================================================ iPhone Duo live parts
    /** Live island activities (music first). */
    var live: (() -> List<IslandActivity>)? = null
    /** Every app, for the Duo search. */
    var searchApps: (() -> List<AppInfo>)? = null
    private var islandPill: LinearLayout? = null
    /** Switches from Settings: the island on this page, and long-press editing. */
    var islandOn: (() -> Boolean)? = null
    var editable: (() -> Boolean)? = null
    /** The right edge (dock, Search, battery/time) stays sharp and on top even while Search is open. */
    private val edge = ArrayList<View>()
    private var batteryRing: BatteryRing? = null
    private var appleStatus: AppleStatus? = null
    private var dockView: View? = null
    private var searchBtn: View? = null
    /** Settings: the iPhone status bar on this page, and the Apple-style animations. */
    var appleBar: (() -> Boolean)? = null
    var animated: (() -> Boolean)? = null
    /** "Stay in Duo": whether the button is allowed, whether it's on, and how to change it. */
    var lockAllowed: (() -> Boolean)? = null
    /** Sideways App Switcher: recent apps (newest first, with when they were used), and closing one. */
    var recents: (() -> List<Pair<AppInfo, Long>>)? = null
    var onRemoveRecent: ((AppInfo) -> Unit)? = null
    var switcherOn: (() -> Boolean)? = null
    /** Settings: hide the navigation bar too (full screen, but the phone's gestures then need two swipes). */
    var hideNav: (() -> Boolean)? = null
    /** Settings: on Duo, swiping up from the bottom opens the Duo App Switcher instead of the phone's Recents. */
    var ownRecents: (() -> Boolean)? = null
    private fun ownsRecents() = switcherOn?.invoke() == true && ownRecents?.invoke() != false

    // While the navigation bar is hidden, a swipe from the bottom edge reaches the launcher first:
    // that swipe opens the Duo App Switcher, and the bar the phone brings back is hidden again
    // right away, so its own Recents can't open on top of Duo.
    private var edgeDownY = -1f
    private var edgeDownAt = 0L
    fun noteTouch(e: MotionEvent) {
        if (!isShowing || !ownsRecents()) return
        val screenH = root.height.takeIf { it > 0 } ?: act.resources.displayMetrics.heightPixels
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> if (e.rawY > screenH - dp(40)) { edgeDownY = e.rawY; edgeDownAt = e.eventTime } else edgeDownY = -1f
            MotionEvent.ACTION_MOVE -> if (edgeDownY > 0 && edgeDownY - e.rawY > dp(36) && e.eventTime - edgeDownAt < 900) {
                edgeDownY = -1f
                land?.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                openSwitcher()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> edgeDownY = -1f
        }
    }
    private val navWatch = object : Runnable {
        override fun run() {
            if (!isShowing) return
            if (ownsRecents() && Build.VERSION.SDK_INT >= 30) {
                val ins = act.window?.decorView?.rootWindowInsets
                if (ins != null && ins.isVisible(WindowInsets.Type.navigationBars())) setBars(false)
            }
            land?.postDelayed(this, 150)
        }
    }
    var locked: (() -> Boolean)? = null
    var onLock: ((Boolean) -> Unit)? = null
    private fun anim() = animated?.invoke() != false
    private val spring = android.view.animation.PathInterpolator(0.2f, 0.9f, 0.1f, 1f)
    private var popup: View? = null
    private var popupKind = ""
    private var lastSig: String? = null
    private var volSeek: android.widget.SeekBar? = null
    private val audio get() = act.getSystemService(android.media.AudioManager::class.java)
    private val tick = object : Runnable {
        override fun run() {
            renderIsland(); renderMini(); batteryRing?.set(battery?.invoke() ?: 0, charging?.invoke() == true)
            // Still empty from a reload? Fill in as soon as the apps / photos are there.
            if (dataSig() != builtSig && refresh()) return
            appleStatus?.locked = locked?.invoke() == true
            appleStatus?.refresh(battery?.invoke() ?: 0, charging?.invoke() == true)
            land?.postDelayed(this, 1000)
        }
    }
    private val autoClose = Runnable { if (popupKind == "controls-auto") closePopup() }

    private fun current() = live?.invoke()?.firstOrNull()
    private fun iconView(a: IslandActivity, size: Int): View = ImageView(act).apply {
        val bmp = a.media?.appIcon ?: a.icon
        if (bmp != null) setImageBitmap(bmp) else { setImageResource(a.iconRes); if (a.iconTint != 0) setColorFilter(a.iconTint) }
        scaleType = ImageView.ScaleType.CENTER_CROP
        background = GradientDrawable().apply { cornerRadius = dp(size / 4).toFloat(); setColor(0x22FFFFFF) }
        clipToOutline = true
        layoutParams = LinearLayout.LayoutParams(dp(size), dp(size))
    }

    /** Redraw the small island when what it shows changes. */
    private fun renderIsland() {
        val pill = islandPill ?: return
        val a = current()
        val sig = a?.let { "${it.id}|${it.title}|${it.subtitle}|${it.trailing}|${it.media?.playing?.invoke()}" } ?: ""
        if (sig == lastSig) return
        lastSig = sig
        pill.removeAllViews()
        if (a == null) return
        pill.addView(iconView(a, 20))
        pill.addView(TextView(act).apply {
            text = a.title.ifBlank { a.subtitle }; textSize = 12f; setTextColor(Color.WHITE); maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END; maxWidth = dp(160)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginStart = dp(8) })
        if (a.media?.playing?.invoke() == true || (a.media == null && a.showBars))
            pill.addView(BarsView(act).apply { color = a.accent }, LinearLayout.LayoutParams(dp(18), dp(14)).apply { marginStart = dp(10) })
        else a.trailing?.takeIf { it.isNotBlank() }?.let { t ->
            pill.addView(TextView(act).apply { text = t; textSize = 12f; setTextColor(a.accent); typeface = Typeface.DEFAULT_BOLD },
                LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginStart = dp(10) })
        }
        Motion.scaleTo(pill, 1.06f, Motion.SNAPPY); pill.postDelayed({ Motion.scaleTo(pill, 1f, Motion.BOUNCY) }, 120)
    }

    /** Left-half card under the clock: Duo's red Music widget while something plays, else Steps. */
    private fun renderMini(force: Boolean = false) {
        for ((name, h) in slots) {
            val kind = kindOf(name)
            if (kind != "auto" && kind != "music" && kind != "steps") continue
            renderLive(h, kind, force)
        }
    }

    private fun renderLive(h: FrameLayout, kind: String, force: Boolean) {
        val a = if (kind == "steps") null else live?.invoke()?.firstOrNull { it.media != null }
        val m = a?.media
        val sig = if (a != null) "m|${a.title}|${a.subtitle}|${m?.playing?.invoke()}" else "$kind|${InfoData.stepsToday}"
        if (!force && h.tag == sig) return
        h.tag = sig
        h.removeAllViews()
        val box = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), dp(10), dp(12), dp(10)) }
        if (a != null && m != null) {
            box.background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0xFFF2405A.toInt(), 0xFFC81E3C.toInt())).apply { cornerRadius = dp(22).toFloat() }
            val top = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            top.addView(iconView(a, 30))
            top.addView(TextView(act).apply {
                text = if (m.playing()) "NOW PLAYING" else "RECENTLY PLAYED"; textSize = 8.5f; setTextColor(0xE6FFFFFF.toInt())
                typeface = Typeface.DEFAULT_BOLD; maxLines = 2
            }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginStart = dp(8) })
            box.addView(top)
            box.addView(TextView(act).apply { text = a.title; textSize = 13f; setTextColor(Color.WHITE); typeface = Typeface.DEFAULT_BOLD; maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(4) })
            box.addView(TextView(act).apply { text = a.subtitle; textSize = 11f; setTextColor(0xCCFFFFFF.toInt()); maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END })
            box.addView(TextView(act).apply {
                text = if (m.playing()) "❚❚  Pause" else "▶  Play"; textSize = 11f; setTextColor(0xFFC81E3C.toInt()); typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER; setPadding(dp(10), dp(3), dp(10), dp(3))
                background = GradientDrawable().apply { cornerRadius = dp(12).toFloat(); setColor(Color.WHITE) }
                setOnClickListener { v -> v.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK); m.onPlayPause(); v.postDelayed({ renderMini(true) }, 300) }
            }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = dp(6) })
            box.setOnClickListener { if (editing) pickFor(h) else openIsland() }
        } else if (kind == "music") {
            box.background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0xFFF2405A.toInt(), 0xFFC81E3C.toInt())).apply { cornerRadius = dp(22).toFloat() }
            box.addView(TextView(act).apply { text = "🎵 Music"; textSize = 12f; setTextColor(Color.WHITE); typeface = Typeface.DEFAULT_BOLD })
            box.addView(TextView(act).apply { text = "Nothing playing"; textSize = 12f; setTextColor(0xCCFFFFFF.toInt()) },
                LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = dp(6) })
        } else {
            box.background = material(22)
            val steps = InfoData.stepsToday
            box.addView(TextView(act).apply { text = "👟 Steps"; textSize = 11f; setTextColor(0xFF30D158.toInt()); typeface = Typeface.DEFAULT_BOLD })
            box.addView(TextView(act).apply {
                text = if (steps < 0) "—" else String.format(java.util.Locale.getDefault(), "%,d", steps)
                textSize = 24f; setTextColor(Color.WHITE); typeface = Typeface.DEFAULT_BOLD
            })
            box.addView(TextView(act).apply {
                text = if (steps < 0) "Allow Physical activity" else String.format(java.util.Locale.getDefault(), "of %,d", InfoViews.STEP_GOAL)
                textSize = 10f; setTextColor(0x99FFFFFF.toInt())
            })
        }
        h.addView(box, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        if (editing) badge(h)
        wireEdit(h)
    }

    // ---------------------------------------------------------------- editable widgets
    private val settingsStore by lazy { Settings(act) }
    private val slots = LinkedHashMap<String, FrameLayout>()
    private val slotDefault = HashMap<String, String>()
    private var editing = false
    private fun kindOf(name: String) = settingsStore.duoSlot(name, slotDefault[name] ?: "weather")

    /** What each slot may show. */
    private fun choices(name: String) = if (name == "big")
        listOf("photos" to "🖼 Photos", "clock" to "🕰 Clock", "month" to "📅 Month", "weather" to "⛅ Weather", "music" to "🎵 Music")
    else listOf("auto" to "✨ Music / Steps", "weather" to "⛅ Weather", "calendar" to "📅 Calendar", "steps" to "👟 Steps",
        "music" to "🎵 Music", "battery" to "🔋 Batteries", "clock" to "🕰 Clock")

    /** A widget spot. Long-press it to edit the Duo page; in edit mode tap it to pick a different widget. */
    private fun slot(name: String, def: String): FrameLayout {
        slotDefault[name] = def
        val h = FrameLayout(act)
        slots[name] = h
        fill(h, name)
        return h
    }

    private fun fill(h: FrameLayout, name: String) {
        h.removeAllViews(); h.tag = null
        val kind = kindOf(name)
        if (kind == "auto" || kind == "music" || kind == "steps") { renderLive(h, kind, true) }
        else {
            val v = when (kind) {
                "photos" -> photoCard()
                "clock" -> FrameLayout(act).apply {
                    background = material(24)
                    addView(AnalogClockView(act), FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT).apply { setMargins(dp(8), dp(8), dp(8), dp(8)) })
                }
                "month" -> FrameLayout(act).apply {
                    background = material(24); setPadding(dp(10), dp(12), dp(10), dp(10))
                    addView(InfoViews.monthCard(act, InfoData.eventsToday(act)), FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
                }
                "calendar" -> calendarWidget()
                "battery" -> batteryWidget()
                else -> weatherWidget()
            }
            h.addView(v, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            if (editing) badge(h)
        }
        wireEdit(h)
    }

    /** Long-press anywhere on a widget: edit mode (children too, so it works over buttons). In edit mode a tap picks. */
    private fun wireEdit(h: FrameLayout) {
        val lp = View.OnLongClickListener { startEdit(); true }
        fun wire(v: View) { v.setOnLongClickListener(lp); if (v is ViewGroup) for (i in 0 until v.childCount) wire(v.getChildAt(i)) }
        wire(h)
        if (editing) h.getChildAt(0)?.setOnClickListener { pickFor(h) }
    }

    private fun batteryWidget(): View {
        val box = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(14), dp(10), dp(14), dp(10))
            background = material(22)
        }
        val lvl = battery?.invoke() ?: 0
        box.addView(BatteryRing(act).apply { set(lvl, charging?.invoke() == true) }, LinearLayout.LayoutParams(dp(48), dp(48)))
        box.addView(LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(10), 0, 0, 0)
            addView(TextView(act).apply { text = "Batteries"; textSize = 11f; setTextColor(0x99FFFFFF.toInt()); typeface = Typeface.DEFAULT_BOLD })
            addView(TextView(act).apply { text = "$lvl%"; textSize = 24f; setTextColor(Color.WHITE); typeface = Typeface.DEFAULT_BOLD })
            addView(TextView(act).apply { text = if (charging?.invoke() == true) "Charging" else "This phone"; textSize = 10f; setTextColor(0x99FFFFFF.toInt()) })
        })
        return box
    }

    private fun badge(h: FrameLayout) {
        h.addView(TextView(act).apply {
            text = "⇄"; textSize = 13f; setTextColor(Color.BLACK); gravity = Gravity.CENTER; typeface = Typeface.DEFAULT_BOLD
            background = Glass.circle(0xF2FFFFFF.toInt()); elevation = dp(3).toFloat()
            setOnClickListener { pickFor(h) }
        }, FrameLayout.LayoutParams(dp(26), dp(26), Gravity.TOP or Gravity.START).apply { setMargins(dp(4), dp(4), 0, 0) })
    }

    private var doneBar: View? = null
    private fun startEdit() {
        if (editing || editable?.invoke() == false) return
        editing = true
        land?.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        for ((name, h) in slots) { fill(h, name); wiggle(h, true) }
        val page = land as? FrameLayout ?: return
        val bar = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER; elevation = dp(8).toFloat()
        }
        fun pillBtn(t: String, fn: () -> Unit) = TextView(act).apply {
            text = t; textSize = 13f; setTextColor(Color.WHITE); typeface = Typeface.DEFAULT_BOLD; gravity = Gravity.CENTER
            setPadding(dp(16), 0, dp(16), 0); background = Glass.panel(act, 16f)
            setOnClickListener { v -> v.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK); fn() }
        }
        bar.addView(pillBtn("Arrange apps…") { stopEdit(); onEditHome?.invoke() }, LinearLayout.LayoutParams(WRAP_CONTENT, dp(32)).apply { marginEnd = dp(8) })
        bar.addView(pillBtn("Reset") { listOf("big", "mini", "w1", "w2").forEach { settingsStore.setDuoSlot(it, slotDefault[it] ?: "") }
            for ((n, h) in slots) fill(h, n) }, LinearLayout.LayoutParams(WRAP_CONTENT, dp(32)).apply { marginEnd = dp(8) })
        bar.addView(pillBtn("Done") { stopEdit() }, LinearLayout.LayoutParams(WRAP_CONTENT, dp(32)))
        page.addView(bar, FrameLayout.LayoutParams(WRAP_CONTENT, dp(34), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = dp(4) })
        doneBar = bar
    }

    private fun stopEdit() {
        if (!editing) return
        editing = false
        closePopup(true)
        doneBar?.let { (it.parent as? ViewGroup)?.removeView(it) }; doneBar = null
        wiggles.forEach { it.cancel() }; wiggles.clear()
        for ((name, h) in slots) { wiggle(h, false); fill(h, name) }
    }

    private fun wiggle(v: View, on: Boolean) {
        v.animate().cancel()
        if (!on) { v.rotation = 0f; return }
        val a = android.animation.ObjectAnimator.ofFloat(v, View.ROTATION, -0.9f, 0.9f).apply {
            duration = 260; repeatMode = android.animation.ValueAnimator.REVERSE; repeatCount = android.animation.ValueAnimator.INFINITE
            startDelay = (0..120).random().toLong()
        }
        a.start()
        v.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(x: View) {}
            override fun onViewDetachedFromWindow(x: View) { a.cancel() }
        })
        wiggles += a
    }
    private val wiggles = ArrayList<android.animation.ObjectAnimator>()

    /** The widget picker for one slot. */
    private fun pickFor(h: FrameLayout) {
        val name = slots.entries.firstOrNull { it.value === h }?.key ?: return
        val box = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(18), dp(14), dp(18), dp(14)); background = material(28)
        }
        box.addView(TextView(act).apply {
            text = when (name) { "big" -> "Big widget"; "mini" -> "Under the clock"; "w1" -> "Top widget 1"; else -> "Top widget 2" }
            textSize = 15f; setTextColor(Color.WHITE); typeface = Typeface.DEFAULT_BOLD
        })
        val grid = GridLayout(act).apply { columnCount = 3 }
        val cur = kindOf(name)
        for ((k, label) in choices(name)) grid.addView(TextView(act).apply {
            text = label; textSize = 12f; gravity = Gravity.CENTER; typeface = Typeface.DEFAULT_BOLD
            setTextColor(if (k == cur) Color.BLACK else Color.WHITE)
            background = GradientDrawable().apply { cornerRadius = dp(14).toFloat(); setColor(if (k == cur) Color.WHITE else 0x33FFFFFF) }
            setOnClickListener { v ->
                v.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                settingsStore.setDuoSlot(name, k); closePopup(); fill(h, name)
                Motion.scaleTo(h, 0.92f, Motion.SNAPPY); h.postDelayed({ Motion.scaleTo(h, 1f, Motion.BOUNCY) }, 120)
            }
        }, GridLayout.LayoutParams().apply { width = dp(118); height = dp(40); setMargins(dp(4), dp(4), dp(4), dp(4)) })
        box.addView(grid, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = dp(8) })
        showPopup("pick", box, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.CENTER), dim = true)
    }

    /** Opens the portrait Home Screen editor (to arrange apps, which the Duo grid follows). */
    var onEditHome: (() -> Unit)? = null

    // ---------------------------------------------------------------- popups (one at a time)
    private fun showPopup(kind: String, v: View, lp: FrameLayout.LayoutParams, dim: Boolean = false) {
        val page = land as? FrameLayout ?: return
        closePopup(immediate = true)
        val layer = FrameLayout(act).apply {
            isClickable = true; setOnClickListener { closePopup() }
            // Above the island pill (which has elevation); the page behind fades well back.
            elevation = dp(12).toFloat()
            if (dim) setBackgroundColor(0xD9000000.toInt())
        }
        v.isClickable = true
        layer.addView(v, lp)
        page.addView(layer, FrameLayout.LayoutParams(W, H))
        popup = layer; popupKind = kind
        layer.alpha = 0f; layer.animate().alpha(1f).setDuration(160).start()
        v.pivotX = (lp.width.takeIf { it > 0 } ?: dp(300)) / 2f; v.pivotY = 0f
        v.scaleX = 0.7f; v.scaleY = 0.7f
        v.animate().scaleX(1f).scaleY(1f).setDuration((320 * Motion.scale).toLong()).setInterpolator(ease).start()
    }

    /** Soft-blur the Duo page under a full popup (Android 12+), so only the popup reads clearly. */
    private fun blurBehind(on: Boolean) {
        val page = land as? FrameLayout ?: return
        if (Build.VERSION.SDK_INT < 31) return
        val fx = if (on) android.graphics.RenderEffect.createBlurEffect(dp(14).toFloat(), dp(14).toFloat(), android.graphics.Shader.TileMode.CLAMP) else null
        for (i in 0 until page.childCount) { val c = page.getChildAt(i); if (c !== popup && c !in edge) c.setRenderEffect(fx) }
        // Lift the dock, Search and the battery ring above the fade so they stay clear and tappable.
        for (v in edge) v.translationZ = if (on) dp(16).toFloat() else 0f
    }

    /** The side dock and Search button answer with a small lift when Search opens. */
    private fun pulseEdge() {
        listOfNotNull(dockView, searchBtn).forEachIndexed { i, v ->
            v.animate().cancel()
            v.animate().scaleX(1.06f).scaleY(1.06f).translationX(-dp(4).toFloat()).setStartDelay(i * 40L).setDuration(140).setInterpolator(spring)
                .withEndAction { v.animate().scaleX(1f).scaleY(1f).translationX(0f).setStartDelay(0).setDuration(260).setInterpolator(spring).start() }.start()
        }
    }

    private fun closePopup(immediate: Boolean = false) {
        blurBehind(false)
        val p = popup ?: return
        popup = null; popupKind = ""; volSeek = null
        land?.removeCallbacks(autoClose)
        if (immediate) { (p.parent as? ViewGroup)?.removeView(p); return }
        p.animate().alpha(0f).setDuration(150).withEndAction { (p.parent as? ViewGroup)?.removeView(p) }.start()
    }

    /** Tap the island: the activity big (music player with controls), or Controls when nothing is live. */
    private fun openIsland() {
        val a = current() ?: run { openControls(false); return }
        val w = minOf(dp(380), W / 2)
        val box = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(16), dp(20), dp(16))
            background = GradientDrawable().apply { setColor(Color.BLACK); cornerRadius = dp(36).toFloat() }
        }
        val head = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        head.addView(iconView(a, 52))
        val texts = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(TextView(act).apply { text = a.title; textSize = 16f; setTextColor(Color.WHITE); typeface = Typeface.DEFAULT_BOLD; maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END })
        texts.addView(TextView(act).apply { text = a.subtitle; textSize = 13f; setTextColor(0xB3FFFFFF.toInt()); maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END })
        head.addView(texts, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginStart = dp(12) })
        a.open?.let { open -> head.setOnClickListener { closePopup(true); open() } }
        box.addView(head)
        val m = a.media
        if (m != null) {
            val time = TextView(act).apply { textSize = 11f; setTextColor(0x99FFFFFF.toInt()); gravity = Gravity.CENTER }
            val bar = android.widget.ProgressBar(act, null, android.R.attr.progressBarStyleHorizontal).apply {
                max = 1000; progressTintList = android.content.res.ColorStateList.valueOf(Color.WHITE)
                progressBackgroundTintList = android.content.res.ColorStateList.valueOf(0x44FFFFFF)
            }
            fun fmt(ms: Long) = String.format(java.util.Locale.US, "%d:%02d", ms / 60000, (ms / 1000) % 60)
            val upd = object : Runnable { override fun run() {
                if (popupKind != "island") return
                val pos = m.position(); bar.progress = if (m.duration > 0) (pos * 1000 / m.duration).toInt() else 0
                time.text = if (m.duration > 0) "${fmt(pos)}  /  ${fmt(m.duration)}" else ""
                bar.postDelayed(this, 500)
            } }
            box.addView(bar, LinearLayout.LayoutParams(MATCH_PARENT, dp(6)).apply { topMargin = dp(14) })
            box.addView(time, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(4) })
            val row = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
            lateinit var play: TextView
            fun btn(t: String, big: Boolean, fn: () -> Unit) = TextView(act).apply {
                text = t; textSize = if (big) 30f else 24f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
                setOnClickListener { v -> v.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK); fn()
                    v.postDelayed({ play.text = if (m.playing()) "❚❚" else "▶"; lastSig = null; renderIsland() }, 300) }
            }
            row.addView(btn("⏮", false) { m.onPrev() }, LinearLayout.LayoutParams(dp(64), dp(48)))
            play = btn(if (m.playing()) "❚❚" else "▶", true) { m.onPlayPause() }
            row.addView(play, LinearLayout.LayoutParams(dp(72), dp(52)))
            row.addView(btn("⏭", false) { m.onNext() }, LinearLayout.LayoutParams(dp(64), dp(48)))
            box.addView(row, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(4) })
            box.post(upd)
        } else if (a.actions.isNotEmpty()) {
            val row = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL }
            for ((name, fn) in a.actions) row.addView(TextView(act).apply {
                text = name; textSize = 14f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
                background = GradientDrawable().apply { cornerRadius = dp(18).toFloat(); setColor(0xFF2C2C30.toInt()) }
                setOnClickListener { fn(); closePopup() }
            }, LinearLayout.LayoutParams(0, dp(40), 1f).apply { setMargins(dp(4), 0, dp(4), 0) })
            box.addView(row, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(14) })
        }
        showPopup("island", box, FrameLayout.LayoutParams(w, WRAP_CONTENT, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = dp(2) })
    }

    /** Controls (top-right, like iPhone): media & ring volume, mute, Ring / Vibrate / Silent, flashlight. */
    fun openControls(auto: Boolean) {
        val am = audio ?: return
        val w = minOf(dp(300), W / 2 - dp(40))
        val box = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(14), dp(16), dp(14))
            background = material(28)
            setOnTouchListener { _, _ -> land?.removeCallbacks(autoClose); popupKind = "controls"; false }
        }
        val lvl = battery?.invoke() ?: 0
        box.addView(TextView(act).apply {
            text = "Controls   ·   ${if (charging?.invoke() == true) "⚡ " else ""}$lvl%"
            textSize = 14f; setTextColor(Color.WHITE); typeface = Typeface.DEFAULT_BOLD
        })
        fun slider(label: String, stream: Int): android.widget.SeekBar {
            val row = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            row.addView(TextView(act).apply { text = label; textSize = 16f }, LinearLayout.LayoutParams(dp(28), WRAP_CONTENT))
            val sb = android.widget.SeekBar(act).apply {
                max = am.getStreamMaxVolume(stream); progress = am.getStreamVolume(stream)
                progressTintList = android.content.res.ColorStateList.valueOf(Color.WHITE)
                thumbTintList = android.content.res.ColorStateList.valueOf(Color.WHITE)
                setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: android.widget.SeekBar, p: Int, user: Boolean) {
                        if (user) runCatching { am.setStreamVolume(stream, p, 0) }
                    }
                    override fun onStartTrackingTouch(s: android.widget.SeekBar) {}
                    override fun onStopTrackingTouch(s: android.widget.SeekBar) { s.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK) }
                })
            }
            row.addView(sb, LinearLayout.LayoutParams(0, dp(36), 1f))
            box.addView(row, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(8) })
            return sb
        }
        val media = slider("🔊", android.media.AudioManager.STREAM_MUSIC)
        volSeek = media
        val ring = slider("🔔", android.media.AudioManager.STREAM_RING)
        fun chip(t: String, on: Boolean, fn: (TextView) -> Unit) = TextView(act).apply {
            text = t; textSize = 12f; gravity = Gravity.CENTER; typeface = Typeface.DEFAULT_BOLD
            setTextColor(if (on) Color.BLACK else Color.WHITE)
            background = GradientDrawable().apply { cornerRadius = dp(16).toFloat(); setColor(if (on) Color.WHITE else 0x33FFFFFF) }
            setOnClickListener { v -> v.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK); fn(this) }
        }
        // Mute / unmute media (remembers the level).
        val row1 = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL }
        val muted = am.getStreamVolume(android.media.AudioManager.STREAM_MUSIC) == 0
        row1.addView(chip(if (muted) "🔇 Unmute" else "🔈 Mute", muted) {
            val now = am.getStreamVolume(android.media.AudioManager.STREAM_MUSIC)
            if (now > 0) { savedVol = now; am.setStreamVolume(android.media.AudioManager.STREAM_MUSIC, 0, 0) }
            else am.setStreamVolume(android.media.AudioManager.STREAM_MUSIC, savedVol.coerceAtLeast(1), 0)
            media.progress = am.getStreamVolume(android.media.AudioManager.STREAM_MUSIC)
            openControls(false)
        }, LinearLayout.LayoutParams(0, dp(34), 1f).apply { marginEnd = dp(6) })
        row1.addView(chip(if (torchOn) "🔦 Light on" else "🔦 Light", torchOn) { torch(!torchOn); openControls(false) },
            LinearLayout.LayoutParams(0, dp(34), 1f))
        box.addView(row1, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(10) })
        // Ring / Vibrate / Silent.
        val row2 = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL }
        val modes = listOf("🔔 Ring" to android.media.AudioManager.RINGER_MODE_NORMAL,
            "📳 Vibrate" to android.media.AudioManager.RINGER_MODE_VIBRATE, "🔕 Silent" to android.media.AudioManager.RINGER_MODE_SILENT)
        for ((i, pair) in modes.withIndex()) row2.addView(chip(pair.first, am.ringerMode == pair.second) {
            val ok = runCatching { am.ringerMode = pair.second }.isSuccess
            if (!ok) {
                // Android asks for "Do Not Disturb access" before an app may change Silent mode.
                android.widget.Toast.makeText(act, "Allow Do Not Disturb access for Apple Launcher to switch modes", android.widget.Toast.LENGTH_LONG).show()
                runCatching { act.startActivity(android.content.Intent(android.provider.Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
            }
            ring.progress = am.getStreamVolume(android.media.AudioManager.STREAM_RING)
            openControls(false)
        }, LinearLayout.LayoutParams(0, dp(34), 1f).apply { if (i < 2) marginEnd = dp(6) })
        box.addView(row2, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(8) })
        // Stay in Duo: keeps this page even when you turn the phone upright (like iPhone's rotation lock).
        if (lockAllowed?.invoke() != false) {
            val isLocked = locked?.invoke() == true
            box.addView(chip(if (isLocked) "🔒 Staying in Duo" else "🔓 Stay in Duo", isLocked) {
                onLock?.invoke(!isLocked)
                appleStatus?.locked = !isLocked; appleStatus?.invalidate()
                android.widget.Toast.makeText(act, if (!isLocked) "Duo stays on — tap the battery and unlock to leave" else "Duo follows the phone again", android.widget.Toast.LENGTH_SHORT).show()
                openControls(false)
            }, LinearLayout.LayoutParams(MATCH_PARENT, dp(34)).apply { topMargin = dp(8) })
        }
        showPopup(if (auto) "controls-auto" else "controls", box,
            FrameLayout.LayoutParams(w, WRAP_CONTENT, Gravity.TOP or Gravity.END).apply { topMargin = dp(4); marginEnd = dp(70) })
        if (auto) { land?.removeCallbacks(autoClose); land?.postDelayed(autoClose, 2600) }
    }

    private var savedVol = 5
    private var torchOn = false
    private fun torch(on: Boolean) {
        val cm = act.getSystemService(android.hardware.camera2.CameraManager::class.java) ?: return
        val id = runCatching { cm.cameraIdList.firstOrNull { cm.getCameraCharacteristics(it)
            .get(android.hardware.camera2.CameraCharacteristics.FLASH_INFO_AVAILABLE) == true } }.getOrNull() ?: return
        if (runCatching { cm.setTorchMode(id, on) }.isSuccess) torchOn = on
    }

    /** Volume buttons while the Duo page shows: change the volume and show it in Controls. */
    fun volumeKey(step: Int): Boolean {
        if (!isShowing) return false
        val am = audio ?: return false
        am.adjustStreamVolume(android.media.AudioManager.STREAM_MUSIC,
            if (step > 0) android.media.AudioManager.ADJUST_RAISE else android.media.AudioManager.ADJUST_LOWER, 0)
        val sb = volSeek
        if (popupKind.startsWith("controls") && sb != null) {
            sb.progress = am.getStreamVolume(android.media.AudioManager.STREAM_MUSIC)
            if (popupKind == "controls-auto") { land?.removeCallbacks(autoClose); land?.postDelayed(autoClose, 2600) }
        } else openControls(true)
        return true
    }

    /** Two small stacked cards (the App Switcher symbol). */
    private class SwitcherIcon(c: Context) : View(c) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = Color.WHITE }
        private val r = RectF()
        override fun onDraw(cv: Canvas) {
            val d = resources.displayMetrics.density; p.strokeWidth = 1.8f * d
            val cx = width / 2f; val cy = height / 2f
            r.set(cx - 8f * d, cy - 6f * d, cx + 3f * d, cy + 8f * d); cv.drawRoundRect(r, 2.5f * d, 2.5f * d, p)
            p.alpha = 150
            r.set(cx - 3f * d, cy - 9f * d, cx + 8f * d, cy + 5f * d); cv.drawRoundRect(r, 2.5f * d, 2.5f * d, p)
            p.alpha = 255
        }
    }

    /** The app's main colour (its icon averaged), for the card face. */
    private fun tone(b: android.graphics.Bitmap): Int = runCatching {
        val px = android.graphics.Bitmap.createScaledBitmap(b, 6, 6, true)
        var r = 0; var g = 0; var bl = 0; var n = 0
        for (x in 0 until 6) for (y in 0 until 6) { val c = px.getPixel(x, y); if (Color.alpha(c) < 128) continue
            r += Color.red(c); g += Color.green(c); bl += Color.blue(c); n++ }
        if (n == 0) 0xFF2C2C2E.toInt() else Color.rgb(r / n, g / n, bl / n)
    }.getOrDefault(0xFF2C2C2E.toInt())

    /**
     * App Switcher, sideways, the way iPhone does it: your recent apps as big rounded cards sliding in a deck
     * (the newest on the right, older ones tucking in under it as you scroll), each with its icon and name above.
     * Tap a card to open it, flick it up to close it, tap the background to go back.
     */
    fun openSwitcher() {
        if (!isShowing) return
        if (popupKind == "switcher") return
        val list = recents?.invoke().orEmpty().reversed().toMutableList()   // newest on the right, like iOS
        val box = FrameLayout(act).apply { setOnClickListener { closePopup() } }
        val cardH = (H * 0.66f).toInt()
        val cardW = minOf((cardH * 0.62f).toInt(), W / 3)
        val gap = dp(18)
        val headerH = dp(40)
        val row = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.BOTTOM
            val side = (W - cardW) / 2
            setPadding(side, 0, side, 0); clipChildren = false; clipToPadding = false
        }
        val scroller = object : android.widget.HorizontalScrollView(act) {}.apply {
            isHorizontalScrollBarEnabled = false; overScrollMode = View.OVER_SCROLL_NEVER
            clipChildren = false; clipToPadding = false; addView(row)
        }
        if (list.isEmpty()) box.addView(TextView(act).apply {
            text = "No Recent Apps"; textSize = 17f; setTextColor(0xB3FFFFFF.toInt()); gravity = Gravity.CENTER
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        fun ago(t: Long): String {
            if (t <= 0) return ""
            val m = (System.currentTimeMillis() - t) / 60000
            return when { m < 1 -> "Now"; m < 60 -> "${m}m ago"; m < 1440 -> "${m / 60}h ago"; else -> "${m / 1440}d ago" }
        }
        val columns = ArrayList<View>()
        // iOS deck: cards left of centre slide under the next one and shrink a little.
        fun deck() {
            val mid = scroller.scrollX + W / 2f
            for (c in columns) {
                val center = c.left + c.width / 2f
                val d = (center - mid) / (cardW + gap)          // 0 = centre, -1 = one card to the left
                if (d < 0) {
                    c.translationX = -d * (cardW + gap) * 0.42f  // tuck in under the card to its right
                    val s = (1f + d * 0.05f).coerceAtLeast(0.86f); c.scaleX = s; c.scaleY = s
                    c.alpha = (1f + d * 0.18f).coerceIn(0.45f, 1f)
                } else { c.translationX = 0f; c.scaleX = 1f; c.scaleY = 1f; c.alpha = 1f }
            }
        }
        for ((i, pair) in list.withIndex()) {
            val (a, t) = pair
            val col = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL; clipChildren = false; elevation = dp(2 + i).toFloat() }
            // Icon + name above the card (left-aligned, like iPhone).
            val head = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(4), 0, 0, 0) }
            head.addView(ImageView(act).apply { setImageBitmap(a.icon) }, LinearLayout.LayoutParams(dp(28), dp(28)))
            head.addView(TextView(act).apply {
                text = a.label; textSize = 14f; setTextColor(Color.WHITE); maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginStart = dp(8) })
            col.addView(head, LinearLayout.LayoutParams(MATCH_PARENT, headerH))
            // The card: the app's own colour, its icon big in the middle, rounded like the iPhone screen.
            val tc = tone(a.icon)
            val card = FrameLayout(act).apply {
                background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                    intArrayOf(androidx.core.graphics.ColorUtils.blendARGB(tc, Color.BLACK, 0.25f), androidx.core.graphics.ColorUtils.blendARGB(tc, Color.BLACK, 0.7f))).apply {
                    cornerRadius = dp(30).toFloat() }
                outlineProvider = object : android.view.ViewOutlineProvider() {
                    override fun getOutline(v: View, o: android.graphics.Outline) { o.setRoundRect(0, 0, v.width, v.height, dp(30).toFloat()) }
                }
                clipToOutline = true; elevation = dp(10).toFloat()
            }
            card.addView(View(act).apply {   // soft glass sheen at the top
                background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0x33FFFFFF, 0x00FFFFFF))
            }, FrameLayout.LayoutParams(MATCH_PARENT, cardH / 3, Gravity.TOP))
            card.addView(ImageView(act).apply { setImageBitmap(a.icon); elevation = dp(6).toFloat() },
                FrameLayout.LayoutParams(dp(84), dp(84), Gravity.CENTER).apply { bottomMargin = dp(18) })
            card.addView(TextView(act).apply {
                text = a.label; textSize = 15f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD); maxLines = 1
            }, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.CENTER).apply { topMargin = dp(66) })
            ago(t).takeIf { it.isNotEmpty() }?.let { s2 -> card.addView(TextView(act).apply {
                text = s2; textSize = 12f; setTextColor(0x99FFFFFF.toInt()); gravity = Gravity.CENTER
            }, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.BOTTOM).apply { bottomMargin = dp(16) }) }
            col.addView(card, LinearLayout.LayoutParams(cardW, cardH))
            // Tap opens; flick up closes the app from Recents.
            var down = 0f; var dragging = false
            col.setOnTouchListener { v, e ->
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> { down = e.rawX; dragging = false }
                    MotionEvent.ACTION_MOVE -> {
                        // The page is turned 90°, so the card's "up" is sideways on the real screen.
                        val up = ((e.rawX - down) * (if (turn > 0) 1f else -1f)).coerceAtLeast(0f)
                        if (up > dp(12)) { dragging = true; scroller.requestDisallowInterceptTouchEvent(true) }
                        if (dragging) { v.translationY = -up; card.alpha = (1f - up / dp(260)).coerceAtLeast(0.3f) }
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        if (dragging && -v.translationY > dp(70)) {
                            v.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                            v.animate().translationY(-H.toFloat()).alpha(0f).setDuration(220).setInterpolator(spring).withEndAction {
                                columns.remove(v); row.removeView(v); onRemoveRecent?.invoke(a); list.remove(pair)
                                if (row.childCount == 0) land?.postDelayed({ if (popupKind == "switcher") closePopup() }, 200)
                                else scroller.post { deck() }
                            }.start()
                        } else if (dragging) {
                            v.animate().translationY(0f).setDuration(260).setInterpolator(spring).start(); card.animate().alpha(1f).setDuration(200).start()
                        } else if (e.actionMasked == MotionEvent.ACTION_UP) {
                            v.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                            // The card grows to fill the page, then the app opens (iOS-style).
                            card.animate().scaleX(1.12f).scaleY(1.12f).setDuration(160).setInterpolator(spring).start()
                            land?.postDelayed({ closePopup(true); onLaunch?.invoke(a, card) }, 140)
                        }
                    }
                }
                true
            }
            columns += col
            row.addView(col, LinearLayout.LayoutParams(cardW, headerH + cardH).apply { if (i > 0) marginStart = gap })
        }
        scroller.setOnScrollChangeListener { _, _, _, _, _ -> deck() }
        box.addView(scroller, FrameLayout.LayoutParams(MATCH_PARENT, headerH + cardH + dp(20), Gravity.CENTER_VERTICAL))
        showPopup("switcher", box, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT), dim = true)
        (box.parent as? View)?.setBackgroundColor(0x99000000.toInt())
        box.scaleX = 1f; box.scaleY = 1f; box.animate().cancel()
        blurBehind(true)
        // Start on the newest app, then the deck slides up into place.
        scroller.post {
            scroller.scrollTo(row.width, 0); deck()
            if (anim()) for ((i, c) in columns.withIndex().reversed()) {
                val back = columns.size - 1 - i
                c.translationY = dp(60).toFloat(); val a0 = c.alpha; c.alpha = 0f
                c.animate().translationY(0f).alpha(a0).setStartDelay(back * 45L)
                    .setDuration((380 * Motion.scale).toLong()).setInterpolator(spring).start()
            }
        }
    }

    /** Search, sideways: a field, matching apps, a web search, and an on-page keyboard (no rotating). */
    private fun openSearch() {
        val all = (searchApps?.invoke() ?: apps?.invoke().orEmpty()).distinctBy { it.key }
        var q = ""
        val box = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; setPadding(dp(40), dp(10), dp(40), dp(10)) }
        val field = TextView(act).apply {
            textSize = 16f; setTextColor(Color.WHITE); gravity = Gravity.CENTER_VERTICAL; setPadding(dp(16), 0, dp(16), 0)
            background = Glass.panel(act, 20f)
        }
        box.addView(field, LinearLayout.LayoutParams(minOf(dp(440), W - dp(120)), dp(40)))
        val results = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val scroller = android.widget.HorizontalScrollView(act).apply { isHorizontalScrollBarEnabled = false; addView(results) }
        box.addView(scroller, LinearLayout.LayoutParams(WRAP_CONTENT, dp(82)).apply { topMargin = dp(8) })
        fun refresh() {
            field.text = if (q.isEmpty()) "🔍  Search apps" else "🔍  $q▏"
            field.setTextColor(if (q.isEmpty()) 0x99FFFFFF.toInt() else Color.WHITE)
            results.removeAllViews()
            val hits = if (q.isEmpty()) all.take(8) else all.filter { it.label.contains(q, true) }
                .sortedBy { if (it.label.startsWith(q, true)) 0 else 1 }.take(12)
            for ((i, a) in hits.withIndex()) results.addView(icon(a, true, size = 46).also { v ->
                v.setOnClickListener { closePopup(true); onLaunch?.invoke(a, v) }
                if (anim()) {
                    v.alpha = 0f; v.translationY = dp(10).toFloat(); v.scaleX = 0.88f; v.scaleY = 0.88f
                    v.animate().alpha(1f).translationY(0f).scaleX(1f).scaleY(1f).setStartDelay(i * 22L)
                        .setDuration((240 * Motion.scale).toLong()).setInterpolator(spring).start()
                }
            }, LinearLayout.LayoutParams(dp(76), dp(80)))
            if (q.isNotEmpty()) results.addView(TextView(act).apply {
                text = "🌐  Search the web\nfor “$q”"; textSize = 12f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
                setPadding(dp(14), 0, dp(14), 0); background = Glass.panel(act, 18f)
                setOnClickListener {
                    closePopup(true)
                    runCatching { act.startActivity(android.content.Intent(android.content.Intent.ACTION_WEB_SEARCH)
                        .putExtra(android.app.SearchManager.QUERY, q).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
                }
            }, LinearLayout.LayoutParams(WRAP_CONTENT, dp(56)).apply { marginStart = dp(8) })
            if (q.isNotEmpty() && hits.isEmpty()) results.addView(TextView(act).apply {
                text = "No apps found"; textSize = 13f; setTextColor(0x99FFFFFF.toInt()) }, 0)
        }
        // The on-page keyboard turns with the page, so typing stays sideways.
        val keys = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
        val kw = minOf(dp(50), (W - dp(120)) / 10)
        fun key(t: String, wMul: Float = 1f, fn: () -> Unit) = TextView(act).apply {
            text = t; textSize = 15f; setTextColor(Color.WHITE); gravity = Gravity.CENTER; typeface = Typeface.DEFAULT_BOLD
            background = GradientDrawable().apply { cornerRadius = dp(8).toFloat(); setColor(0xFF3A3A3E.toInt()) }
            setOnClickListener { v ->
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP); fn(); refresh()
                if (anim()) { v.animate().cancel(); v.scaleX = 1.12f; v.scaleY = 1.12f
                    v.animate().scaleX(1f).scaleY(1f).setDuration(160).setInterpolator(spring).start() }
            }
            layoutParams = LinearLayout.LayoutParams((kw * wMul).toInt() - dp(5), dp(36)).apply { setMargins(dp(2), dp(2), dp(3), dp(3)) }
        }
        for (row in listOf("QWERTYUIOP", "ASDFGHJKL", "ZXCVBNM")) {
            val r = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
            for (c in row) r.addView(key(c.toString()) { q += c.lowercaseChar() })
            if (row.startsWith("Z")) r.addView(key("⌫", 1.5f) { q = q.dropLast(1) })
            keys.addView(r)
        }
        val last = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        last.addView(key("Clear", 1.6f) { q = "" })
        last.addView(key("space", 4.5f) { if (q.isNotEmpty()) q += " " })
        last.addView(key("Done", 1.6f) { closePopup() })
        keys.addView(last)
        box.addView(keys, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = dp(6) })
        refresh()
        showPopup("search", box, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.TOP).apply { topMargin = dp(6) }, dim = true)
        blurBehind(true)
        if (anim()) {
            // Apple-style: the field drops in, results fade up, then the keyboard rises row by row, key by key.
            box.scaleX = 1f; box.scaleY = 1f; box.animate().cancel()
            fun rise(v: View, delay: Long, dy: Float, scale: Float = 1f) {
                v.alpha = 0f; v.translationY = dy; v.scaleX = scale; v.scaleY = scale
                v.animate().alpha(1f).translationY(0f).scaleX(1f).scaleY(1f).setStartDelay(delay)
                    .setDuration((300 * Motion.scale).toLong()).setInterpolator(spring).start()
            }
            rise(field, 0, -dp(14).toFloat(), 0.94f)
            rise(scroller, 60, dp(10).toFloat())
            for (ri in 0 until keys.childCount) {
                val row = keys.getChildAt(ri) as? ViewGroup ?: continue
                for (ci in 0 until row.childCount) rise(row.getChildAt(ci), 110L + ri * 45L + ci * 14L, dp(18).toFloat(), 0.82f)
            }
            pulseEdge()
        }
    }

    /** Duo-style battery: a thin ring that fills with the level, the number (or ⚡) inside. */
    private class BatteryRing(c: Context) : View(c) {
        private var lvl = 0; private var chg = false
        private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
        private val t = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textAlign = Paint.Align.CENTER; typeface = Typeface.DEFAULT_BOLD }
        private val box = RectF()
        fun set(level: Int, charging: Boolean) { if (level != lvl || charging != chg) { lvl = level; chg = charging; invalidate() } }
        override fun onDraw(cv: Canvas) {
            val s = minOf(width, height).toFloat(); val sw = s * 0.1f
            p.strokeWidth = sw
            box.set(sw, sw, s - sw, s - sw)
            p.color = 0x44FFFFFF; cv.drawArc(box, 0f, 360f, false, p)
            p.color = when { chg -> 0xFF30D158.toInt(); lvl <= 20 -> 0xFFFF453A.toInt(); else -> Color.WHITE }
            cv.drawArc(box, -90f, 360f * lvl.coerceIn(0, 100) / 100f, false, p)
            t.textSize = s * (if (chg) 0.42f else 0.3f)
            cv.drawText(if (chg) "⚡" else "$lvl", s / 2f, s / 2f + t.textSize * 0.36f, t)
        }
    }

    /** Big rounded photo card (left half). Tap = next photo, ▶ = slideshow. */
    private fun photoCard(): View {
        val pics = photos?.invoke().orEmpty()
        val card = FrameLayout(act).apply {
            background = material(26); clipToOutline = true
            outlineProvider = object : android.view.ViewOutlineProvider() {
                override fun getOutline(v: View, o: android.graphics.Outline) = o.setRoundRect(0, 0, v.width, v.height, dp(26).toFloat())
            }
        }
        val img = ImageView(act).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        card.addView(img, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        // A dark fade at the bottom so the caption reads on any picture.
        card.addView(View(act).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0x00000000, 0x99000000.toInt()))
        }, FrameLayout.LayoutParams(MATCH_PARENT, dp(90), Gravity.BOTTOM))
        val cap = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14), 0, dp(14), dp(12)) }
        cap.addView(TextView(act).apply {
            text = if (pics.isEmpty()) "Photos" else "Your Photos"; textSize = 16f; setTextColor(Color.WHITE)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        })
        val sub = TextView(act).apply { textSize = 11f; setTextColor(0xCCFFFFFF.toInt()); typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL) }
        cap.addView(sub)
        card.addView(cap, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.BOTTOM))
        if (pics.isEmpty()) {
            sub.text = "Add a Photo widget to see it here"
            return card
        }
        var i = 0
        fun showPic(animate: Boolean) {
            sub.text = if (pics.size > 1) "${i + 1} of ${pics.size}" else
                java.text.SimpleDateFormat("MMM d, yyyy", java.util.Locale.getDefault()).format(java.util.Date()).uppercase()
            if (!animate) { img.setImageBitmap(pics[i]); return }
            img.animate().alpha(0f).setDuration(180).withEndAction {
                img.setImageBitmap(pics[i]); img.animate().alpha(1f).setDuration(260).start()
            }.start()
        }
        showPic(false)
        if (pics.size > 1) {
            card.setOnClickListener { v -> v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK); i = (i + 1) % pics.size; showPic(true) }
            val play = TextView(act).apply {
                text = "▶"; textSize = 12f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
                background = Glass.circle(0x55FFFFFF)
            }
            play.setOnClickListener {
                val running = slideshow
                if (running != null) { card.removeCallbacks(running); slideshow = null; play.text = "▶"; return@setOnClickListener }
                val r = object : Runnable { override fun run() { i = (i + 1) % pics.size; showPic(true); card.postDelayed(this, 3500) } }
                slideshow = r; play.text = "❚❚"; card.postDelayed(r, 1200)
            }
            card.addView(play, FrameLayout.LayoutParams(dp(30), dp(30), Gravity.BOTTOM or Gravity.END).apply { setMargins(0, 0, dp(12), dp(14)) })
        }
        return card
    }

    /** Weather widget (blue, like iPhone's): temperature, condition, high/low. Tap opens a weather app. */
    private fun weatherWidget(): View {
        val w = InfoData.weather
        val box = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(14), dp(10), dp(14), dp(10))
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0xFF2F6FD6.toInt(), 0xFF1D4FA8.toInt()))
                .apply { cornerRadius = dp(22).toFloat() }
        }
        box.addView(TextView(act).apply { text = "Weather"; textSize = 12f; setTextColor(Color.WHITE); typeface = Typeface.DEFAULT_BOLD })
        if (w == null) {
            box.addView(TextView(act).apply { text = "—"; textSize = 30f; setTextColor(Color.WHITE) })
            box.addView(TextView(act).apply { text = "Not loaded yet"; textSize = 11f; setTextColor(0xCCFFFFFF.toInt()) })
        } else {
            val (e, cond) = InfoData.condition(w.code)
            box.addView(TextView(act).apply { text = "${w.temp}°"; textSize = 30f; setTextColor(Color.WHITE); includeFontPadding = false })
            box.addView(TextView(act).apply { text = "$e $cond"; textSize = 11f; setTextColor(Color.WHITE); maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
            box.addView(TextView(act).apply { text = "H:${w.hi}°  L:${w.lo}°"; textSize = 11f; setTextColor(0xCCFFFFFF.toInt()) })
        }
        return box
    }

    /** Calendar widget: day, big date, and today's events. Tap opens the calendar. */
    private fun calendarWidget(): View {
        val cal = Calendar.getInstance()
        val box = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(14), dp(10), dp(14), dp(10))
            background = GradientDrawable().apply { cornerRadius = dp(22).toFloat(); setColor(0xF2FFFFFF.toInt()) }
            setOnClickListener {
                runCatching { act.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW)
                    .setData(android.provider.CalendarContract.CONTENT_URI.buildUpon().appendPath("time").build())
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
            }
        }
        box.addView(TextView(act).apply {
            text = java.text.SimpleDateFormat("EEEE", java.util.Locale.getDefault()).format(cal.time).uppercase()
            textSize = 11f; setTextColor(0xFFFF3B30.toInt()); typeface = Typeface.DEFAULT_BOLD
        })
        box.addView(TextView(act).apply {
            text = "${cal.get(Calendar.DAY_OF_MONTH)}"; textSize = 32f; setTextColor(Color.BLACK); includeFontPadding = false
            typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
        })
        val n = InfoData.eventsToday(act)
        box.addView(TextView(act).apply {
            text = when { n < 0 -> "Calendar"; n == 0 -> "No events today"; n == 1 -> "1 event today"; else -> "$n events today" }
            textSize = 11f; setTextColor(0x99000000.toInt())
        })
        return box
    }

    private fun at(x: Int, y: Int, w: Int, h: Int) = FrameLayout.LayoutParams(w, h).apply { leftMargin = x; topMargin = y }

    /** The same dark frosted material as the Today View cards. */
    private fun material(r: Int) = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
        intArrayOf(Color.argb(150, 44, 44, 50), Color.argb(170, 24, 24, 28))).apply {
        cornerRadius = dp(r).toFloat(); setStroke(maxOf(1, dp(1) / 2 + 1), Color.argb(34, 255, 255, 255))
    }

    /** A folder opened in landscape: a glass panel that zooms up in the middle, turned like the page. */
    private fun openFolder(name: String, members: List<AppInfo>, from: View) {
        val l = pageLayer ?: return
        closeFolder(immediate = true)
        val holder = FrameLayout(act).apply { rotation = turn; setBackgroundColor(0x66000000); isClickable = true; setOnClickListener { closeFolder() } }
        val cols = if (members.size <= 4) 2 else if (members.size <= 9) 3 else 4
        val panel = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL; isClickable = true
            setPadding(dp(18), dp(14), dp(18), dp(14))
            background = material(30)
        }
        panel.addView(TextView(act).apply { text = name; textSize = 20f; setTextColor(Color.WHITE); typeface = Typeface.create("sans-serif-medium", Typeface.BOLD) })
        val g = GridLayout(act).apply { columnCount = cols }
        for (a in members) g.addView(icon(a, true, inFolder = true), GridLayout.LayoutParams().apply { width = dp(84); height = dp(88) })
        val sv = android.widget.ScrollView(act).apply { isVerticalScrollBarEnabled = false; addView(g) }
        panel.addView(sv, LinearLayout.LayoutParams(WRAP_CONTENT, minOf(((members.size + cols - 1) / cols) * dp(88), H - dp(110))).apply { topMargin = dp(8) })
        holder.addView(panel, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.CENTER))
        l.addView(holder, FrameLayout.LayoutParams(W, H, Gravity.CENTER))
        folderLayer = holder
        holder.alpha = 0f
        holder.animate().alpha(1f).setDuration(180).start()
        Motion.scaleTo(panel, 1f, Motion.FLUID, start = 0.4f)
        from.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
    }

    private fun closeFolder(immediate: Boolean = false) {
        val f = folderLayer ?: return
        folderLayer = null
        if (immediate) { pageLayer?.removeView(f); return }
        f.animate().alpha(0f).setDuration(160).withEndAction { pageLayer?.removeView(f) }.start()
    }

    /** Back closes an open folder first. */
    fun back(): Boolean {
        if (popup != null) { closePopup(); return true }
        if (editing) { stopEdit(); return true }
        if (folderLayer != null) { closeFolder(); return true }; return false
    }

    private class Pages(private val views: List<View>) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun getItemCount() = views.size
        override fun getItemViewType(position: Int) = position
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val v = views[viewType]; (v.parent as? ViewGroup)?.removeView(v)
            v.layoutParams = RecyclerView.LayoutParams(MATCH_PARENT, MATCH_PARENT)
            return object : RecyclerView.ViewHolder(v) {}
        }
        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {}
    }

    private fun grid(list: List<AppInfo>, cols: Int, rows: Int): View {
        val g = GridLayout(act).apply { columnCount = cols; rowCount = rows }
        for (a in list) g.addView(icon(a, showLabels, size = 46), GridLayout.LayoutParams(
            GridLayout.spec(GridLayout.UNDEFINED, 1f), GridLayout.spec(GridLayout.UNDEFINED, 1f)).apply { width = 0; height = 0 })
        // Fill empty cells so the grid keeps its shape on the last page.
        repeat(cols * rows - list.size) {
            g.addView(View(act), GridLayout.LayoutParams(GridLayout.spec(GridLayout.UNDEFINED, 1f), GridLayout.spec(GridLayout.UNDEFINED, 1f)).apply { width = 0; height = 0 })
        }
        return g
    }

    private fun icon(a: AppInfo, label: Boolean, inFolder: Boolean = false, size: Int = 50): View {
        val col = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER }
        col.addView(ImageView(act).apply { setImageBitmap(a.icon) }, LinearLayout.LayoutParams(dp(size), dp(size)))
        if (label) col.addView(TextView(act).apply {
            text = a.label; textSize = 10f; setTextColor(Color.WHITE); maxLines = 1; gravity = Gravity.CENTER
            ellipsize = android.text.TextUtils.TruncateAt.END; setShadowLayer(dp(3).toFloat(), 0f, dp(1).toFloat(), 0x99000000.toInt())
        }, LinearLayout.LayoutParams(dp(78), WRAP_CONTENT).apply { topMargin = dp(4) })
        col.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> Motion.scaleTo(v, 0.86f, Motion.SNAPPY)
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> Motion.scaleTo(v, 1f, Motion.BOUNCY)
            }
            false
        }
        col.setOnClickListener { v ->
            val folder = if (inFolder) null else folderOf?.invoke(a)
            if (folder != null) { openFolder(folder.first, folder.second, v); return@setOnClickListener }
            v.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
            closeFolder(immediate = true)
            onLaunch?.invoke(a, v)
        }
        return col
    }

    /** 2×2 status rings: battery, steps, date, and charging/clock — like iPhone's Batteries widget. */
    private fun rings(): View {
        val box = GridLayout(act).apply {
            columnCount = 2; rowCount = 1
            setPadding(dp(8), dp(8), dp(8), dp(8))
            background = material(28)
        }
        val lvl = battery?.invoke() ?: 0
        val steps = InfoData.stepsToday
        val items = listOf(
            Triple(if (charging?.invoke() == true) "⚡$lvl" else "$lvl%", lvl / 100f, if (lvl <= 20) 0xFFFF453A.toInt() else 0xFF30D158.toInt()),
            Triple(when { steps < 0 -> "—"; steps >= 1000 -> String.format(java.util.Locale.US, "%.1fk", steps / 1000f); else -> "$steps" },
                if (steps < 0) 0f else (steps / 10_000f).coerceAtMost(1f), 0xFF34C759.toInt())
        )
        for ((t, f, c) in items) box.addView(Ring(act, t, f, c), GridLayout.LayoutParams(
            GridLayout.spec(GridLayout.UNDEFINED, 1f), GridLayout.spec(GridLayout.UNDEFINED, 1f)).apply {
            width = 0; height = 0; setMargins(dp(4), dp(4), dp(4), dp(4)) })
        return box
    }

    private class Ring(c: Context, private val label: String, private val frac: Float, private val color: Int) : View(c) {
        private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
        private val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
        private val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textAlign = Paint.Align.CENTER; typeface = Typeface.create("sans-serif-medium", Typeface.BOLD) }
        private val box = RectF()
        private var shown = 0f
        init {
            android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 900; startDelay = 200; interpolator = PathInterpolator(0.2f, 0.9f, 0.1f, 1f)
                addUpdateListener { shown = it.animatedValue as Float; invalidate() }; start()
            }
        }
        override fun onDraw(cv: Canvas) {
            val s = minOf(width, height).toFloat(); if (s <= 0) return
            val sw = s * 0.11f
            track.strokeWidth = sw; arc.strokeWidth = sw
            track.color = Color.argb(60, Color.red(color), Color.green(color), Color.blue(color)); arc.color = color
            val l = (width - s) / 2f + sw; val t = (height - s) / 2f + sw
            box.set(l, t, l + s - sw * 2, t + s - sw * 2)
            cv.drawArc(box, 0f, 360f, false, track)
            cv.drawArc(box, -90f, 360f * frac.coerceIn(0f, 1f) * shown, false, arc)
            txt.textSize = s * (if (label.length > 3) 0.2f else if (label.length > 2) 0.24f else 0.3f)
            cv.drawText(label, width / 2f, height / 2f + txt.textSize * 0.36f, txt)
        }
    }

    override fun enter(l: FrameLayout) {
        // Everything of the portrait Home Screen steps aside (the wallpaper stays).
        hiddenUnder.clear()
        for (i in 0 until root.childCount) {
            val v = root.getChildAt(i)
            if (v === l || v is SpatialImageView || v is SkyView) continue
            if (i <= 2 && v !is ViewGroup) continue   // wallpaper scrim stays
            hiddenUnder += v to v.visibility
            v.visibility = View.INVISIBLE
        }
        setBars(false)
        onChrome?.invoke(false)
        land?.removeCallbacks(tick); land?.postDelayed(tick, 1000)
        land?.removeCallbacks(navWatch); land?.postDelayed(navWatch, 600)
        l.alpha = 0f
        l.animate().alpha(1f).setDuration((260 * Motion.scale).toLong()).start()
        // Rotate into place, like the iPhone turning its Home Screen.
        land?.let { v ->
            v.rotation = turn * 0.72f; v.scaleX = 0.9f; v.scaleY = 0.9f
            v.animate().rotation(turn).scaleX(1f).scaleY(1f).setDuration((420 * Motion.scale).toLong()).setInterpolator(ease).start()
            // Apple-style arrival: widgets and apps fade up one after another, the dock slides in from the edge.
            if (anim() && v is ViewGroup) {
                var n = 0
                for (i in 0 until v.childCount) {
                    val c = v.getChildAt(i)
                    if (c === islandPill) continue
                    val fromEdge = c === dockView || c === searchBtn
                    c.alpha = 0f
                    if (fromEdge) c.translationX = dp(56).toFloat() else { c.translationY = dp(16).toFloat(); c.scaleX = 0.94f; c.scaleY = 0.94f }
                    c.animate().alpha(1f).translationX(0f).translationY(0f).scaleX(1f).scaleY(1f)
                        .setStartDelay(120L + (if (fromEdge) 180L else n++ * 35L))
                        .setDuration((380 * Motion.scale).toLong()).setInterpolator(spring).start()
                }
            }
        }
    }

    override fun exit(l: FrameLayout, done: () -> Unit) {
        land?.animate()?.rotation(turn * 0.72f)?.scaleX(0.9f)?.scaleY(0.9f)?.setDuration((260 * Motion.scale).toLong())?.setInterpolator(ease)?.start()
        l.animate().alpha(0f).setDuration((260 * Motion.scale).toLong()).withEndAction(done).start()
    }

    override fun onHidden() {
        slideshow = null
        land?.removeCallbacks(tick); land?.removeCallbacks(navWatch); popup = null; popupKind = ""; islandPill = null; batteryRing = null; appleStatus = null; dockView = null; searchBtn = null; slots.clear(); editing = false; doneBar = null; wiggles.forEach { it.cancel() }; wiggles.clear()
        folderLayer = null; pageLayer = null
        onChrome?.invoke(true)
        for ((v, vis) in hiddenUnder) v.visibility = vis
        hiddenUnder.clear()
        setBars(true)
    }

    fun hideBars() = setBars(false)

    private fun setBars(show: Boolean) {
        val w = act.window ?: return
        if (Build.VERSION.SDK_INT >= 30) {
            val c = w.insetsController ?: return
            if (show) c.show(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
            else {
                c.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                // Keep the navigation bar so the phone's gestures (Recents, Home, Back) work in one swipe;
                // hiding it made the first swipe only bring the bar back.
                if (hideNav?.invoke() == true || ownsRecents()) c.hide(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
                else { c.hide(WindowInsets.Type.statusBars()); c.show(WindowInsets.Type.navigationBars()) }
            }
        }
    }
}
