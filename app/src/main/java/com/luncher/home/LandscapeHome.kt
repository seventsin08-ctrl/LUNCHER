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

    override fun build(l: FrameLayout) {
        pageLayer = l
        l.setBackgroundColor(0x40000000)
        // Use the real window size (bars hide while this shows), not the smaller display size.
        val rw = root.width.takeIf { it > 0 } ?: act.resources.displayMetrics.widthPixels
        val rh = root.height.takeIf { it > 0 } ?: act.resources.displayMetrics.heightPixels
        W = maxOf(rw, rh); H = minOf(rw, rh)
        val dockApps = dock?.invoke().orEmpty().take(5)
        val g = Ios.duoLayout(W, H, act.resources.displayMetrics.density, showLabels, dockApps.isNotEmpty())
        val page = FrameLayout(act).apply { rotation = turn; clipChildren = false }
        land = page

        // ---- Status strip (the real bars hide while this page shows): time left, battery right.
        page.addView(android.widget.TextClock(act).apply {
            format12Hour = "h:mm"; format24Hour = "H:mm"; textSize = 14f; setTextColor(Color.WHITE)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD); gravity = Gravity.CENTER_VERTICAL
        }, at(g.side + dp(6), 0, dp(80), g.top))
        val lvl = battery?.invoke() ?: 0
        page.addView(TextView(act).apply {
            text = (if (charging?.invoke() == true) "⚡ " else "") + "$lvl%"
            textSize = 13f; setTextColor(if (lvl <= 20 && charging?.invoke() != true) 0xFFFF453A.toInt() else Color.WHITE)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD); gravity = Gravity.CENTER_VERTICAL or Gravity.END
        }, at(W - g.side - dp(96), 0, dp(90), g.top))

        // ---- The hinge: a soft crease down the middle, like the fold of iPhone Duo.
        page.addView(View(act).apply {
            background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(0x00000000, 0x55000000, 0x33FFFFFF, 0x55000000, 0x00000000))
        }, at(g.hinge - dp(5), 0, dp(10), H))

        // ---- Left half: a tall photo card, then the clock, date and battery.
        page.addView(photoCard(), at(g.side, g.top, g.photoW, g.contentH))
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
        val ringH = minOf(g.clockW / 2, dp(78))
        page.addView(rings(), at(g.clockLeft, g.top + g.contentH - ringH, minOf(g.clockW, ringH * 2), ringH))

        // ---- Right half: two widgets on top.
        page.addView(weatherWidget(), at(g.rightLeft, g.top, g.widgetW, g.widgetH))
        page.addView(calendarWidget(), at(g.rightLeft + g.widgetW + dp(12), g.top, g.widgetW, g.widgetH))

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
            for (a in shownDock) dockCol.addView(icon(a, false, size = 46), LinearLayout.LayoutParams(dp(46), dp(46)).apply { setMargins(0, dp(5), 0, dp(5)) })
            val dockH = (shownDock.size * dp(56) + dp(16)).coerceAtMost(g.contentH - dp(52))
            page.addView(dockCol, at(g.dockLeft, g.top + (g.contentH - dp(52) - dockH) / 2, g.dockW, dockH))
        }
        page.addView(TextView(act).apply {
            text = "⌕"; textSize = 22f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            background = Glass.panel(act, 22f)
            setOnClickListener { v -> v.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK); onSearch?.invoke() }
        }, at(if (g.dockW > 0) g.dockLeft + (g.dockW - dp(44)) / 2 else W - g.side - dp(44),
            g.top + g.contentH - dp(44), dp(44), dp(44)))

        // A W×H box turned 90° fills the portrait window exactly.
        l.addView(page, FrameLayout.LayoutParams(W, H, Gravity.CENTER))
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
    fun back(): Boolean { if (folderLayer != null) { closeFolder(); return true }; return false }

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
        l.alpha = 0f
        l.animate().alpha(1f).setDuration((260 * Motion.scale).toLong()).start()
        // Rotate into place, like the iPhone turning its Home Screen.
        land?.let { v ->
            v.rotation = turn * 0.72f; v.scaleX = 0.9f; v.scaleY = 0.9f
            v.animate().rotation(turn).scaleX(1f).scaleY(1f).setDuration((420 * Motion.scale).toLong()).setInterpolator(ease).start()
        }
    }

    override fun exit(l: FrameLayout, done: () -> Unit) {
        land?.animate()?.rotation(turn * 0.72f)?.scaleX(0.9f)?.scaleY(0.9f)?.setDuration((260 * Motion.scale).toLong())?.setInterpolator(ease)?.start()
        l.animate().alpha(0f).setDuration((260 * Motion.scale).toLong()).withEndAction(done).start()
    }

    override fun onHidden() {
        slideshow = null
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
                c.hide(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
            }
        }
    }
}
