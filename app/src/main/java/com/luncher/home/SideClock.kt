package com.luncher.home

import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextClock
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import java.util.Calendar
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Sideways Clock (replaces iPhone Duo): turn the phone on its side and the screen splits in two —
 * one half a clock, the other a timer, in Apple's style. Up to three slides (swipe between them);
 * what each half shows is chosen in Settings → Sideways Clock.
 */
class SideClock(act: Activity, root: FrameLayout, stage: Ios.Stage) : IosLayer(act, root, stage, "landscape") {
    companion object {
        /** Everything a half can show: id to name. */
        val KINDS = linkedMapOf(
            "clock" to "Clock", "analog" to "Analog Clock", "timer" to "Timer",
            "stopwatch" to "Stopwatch", "date" to "Date", "battery" to "Battery")
        const val MAX_SLIDES = 3
    }

    /** +90 = phone turned left (top to the left), -90 = turned right. */
    var turn = 90f
    var slides: (() -> List<Pair<String, String>>)? = null
    var battery: (() -> Int)? = null
    var charging: (() -> Boolean)? = null
    var animated: (() -> Boolean)? = null
    var onUserClose: (() -> Unit)? = null

    private fun dp(v: Int) = (v * act.resources.displayMetrics.density).roundToInt()
    private val spring: android.view.animation.Interpolator get() = Motion.ease()
    private val updaters = ArrayList<() -> Unit>()
    private var page: View? = null
    private val tick = object : Runnable {
        override fun run() {
            updaters.forEach { runCatching { it() } }
            page?.postDelayed(this, if (Stopwatch.running) 50L else 250L)
        }
    }
    private val timerListener: () -> Unit = { page?.post { updaters.forEach { runCatching { it() } } } }

    override fun build(l: FrameLayout) {
        l.setBackgroundColor(Color.BLACK)
        updaters.clear()
        val sw = root.width.takeIf { it > 0 } ?: act.resources.displayMetrics.widthPixels
        val sh = root.height.takeIf { it > 0 } ?: act.resources.displayMetrics.heightPixels
        val W = maxOf(sw, sh); val H = minOf(sw, sh)
        val list = (slides?.invoke().orEmpty().ifEmpty { listOf("clock" to "timer") }).take(MAX_SLIDES)
        val box = FrameLayout(act).apply { rotation = turn }
        val pages = list.map { (a, b) ->
            LinearLayout(act).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(30), dp(18), dp(30), dp(26))
                addView(panel(a), LinearLayout.LayoutParams(0, MATCH_PARENT, 1f))
                addView(panel(b), LinearLayout.LayoutParams(0, MATCH_PARENT, 1f).apply { marginStart = dp(18) })
            }
        }
        val vp = ViewPager2(act).apply {
            adapter = object : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
                override fun getItemCount() = pages.size
                override fun getItemViewType(position: Int) = position
                override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = object : RecyclerView.ViewHolder(
                    pages[viewType].apply { layoutParams = RecyclerView.LayoutParams(MATCH_PARENT, MATCH_PARENT) }) {}
                override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {}
            }
            offscreenPageLimit = MAX_SLIDES
            (getChildAt(0) as? RecyclerView)?.overScrollMode = View.OVER_SCROLL_NEVER
        }
        box.addView(vp, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        if (pages.size > 1) {
            val dots = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
            val dv = pages.indices.map { i -> View(act).apply {
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.WHITE) }; alpha = if (i == 0) 0.9f else 0.3f } }
            dv.forEach { dots.addView(it, LinearLayout.LayoutParams(dp(6), dp(6)).apply { setMargins(dp(4), 0, dp(4), 0) }) }
            box.addView(dots, FrameLayout.LayoutParams(MATCH_PARENT, dp(14), Gravity.BOTTOM).apply { bottomMargin = dp(6) })
            vp.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
                override fun onPageSelected(position: Int) {
                    dv.forEachIndexed { i, d -> d.animate().alpha(if (i == position) 0.9f else 0.3f).setDuration(160).start() }
                    vp.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                }
            })
        }
        page = box
        l.addView(box, FrameLayout.LayoutParams(W, H, Gravity.CENTER))
    }

    override fun enter(l: FrameLayout) {
        TimerState.add(timerListener)
        page?.removeCallbacks(tick); page?.post(tick)
        l.alpha = 0f
        l.animate().alpha(1f).setDuration((260 * Motion.scale).toLong()).start()
        page?.let { v ->
            if (animated?.invoke() == false) return@let
            v.rotation = turn * 0.75f; v.scaleX = 0.88f; v.scaleY = 0.88f
            v.animate().rotation(turn).scaleX(1f).scaleY(1f).setDuration((440 * Motion.scale).toLong()).setInterpolator(spring).start()
        }
    }

    override fun exit(l: FrameLayout, done: () -> Unit) {
        page?.animate()?.scaleX(0.92f)?.scaleY(0.92f)?.setDuration((220 * Motion.scale).toLong())?.start()
        l.animate().alpha(0f).setDuration((220 * Motion.scale).toLong()).withEndAction(done).start()
    }

    override fun onHidden() {
        TimerState.remove(timerListener)
        page?.removeCallbacks(tick); page = null; updaters.clear()
    }

    // ================================================================ panels

    private fun card(): FrameLayout = FrameLayout(act).apply {
        background = GradientDrawable().apply { cornerRadius = dp(34).toFloat(); setColor(0xFF111113.toInt()) }
    }
    private fun text(t: String, size: Float, color: Int, style: Int = Typeface.BOLD, family: String = "sans-serif") = TextView(act).apply {
        text = t; textSize = size; setTextColor(color); typeface = Typeface.create(family, style)
        gravity = Gravity.CENTER; includeFontPadding = false; fontFeatureSettings = "tnum"
    }

    private fun panel(kind: String): View = when (kind) {
        "analog" -> analogPanel()
        "timer" -> timerPanel()
        "stopwatch" -> stopwatchPanel()
        "date" -> datePanel()
        "battery" -> batteryPanel()
        else -> clockPanel()
    }

    /** Big StandBy clock: hours and minutes, the date under it. */
    private fun clockPanel(): View {
        val col = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER }
        col.addView(TextClock(act).apply {
            format12Hour = "h:mm"; format24Hour = "H:mm"; textSize = 92f; setTextColor(Color.WHITE)
            typeface = Typeface.create("sans-serif", Typeface.BOLD); includeFontPadding = false; gravity = Gravity.CENTER
            letterSpacing = -0.03f; fontFeatureSettings = "tnum"
        })
        col.addView(TextClock(act).apply {
            format12Hour = "EEEE, MMMM d"; format24Hour = "EEEE, d MMMM"; textSize = 17f; setTextColor(0xFFFF453A.toInt())
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD); gravity = Gravity.CENTER
        }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = dp(6) })
        return col
    }

    /** Apple analog face: ticks, numbers, white hands and the orange second hand. */
    private fun analogPanel(): View = card().apply { addView(AnalogFace(act), FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT).apply { setMargins(dp(14), dp(14), dp(14), dp(14)) }) }

    private class AnalogFace(c: Context) : View(c) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        private val t = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textAlign = Paint.Align.CENTER; typeface = Typeface.create("sans-serif-medium", Typeface.BOLD) }
        override fun onDraw(cv: Canvas) {
            val s = min(width, height) / 2f; if (s <= 0) return
            val cx = width / 2f; val cy = height / 2f
            p.style = Paint.Style.FILL; p.color = 0xFF1C1C1E.toInt(); cv.drawCircle(cx, cy, s, p)
            for (i in 0 until 60) {
                val a = Math.toRadians(i * 6.0); val big = i % 5 == 0
                p.color = if (big) Color.WHITE else 0x66FFFFFF; p.strokeWidth = s * (if (big) 0.022f else 0.01f); p.strokeCap = Paint.Cap.ROUND
                val r1 = s * 0.94f; val r2 = s * (if (big) 0.84f else 0.89f)
                cv.drawLine(cx + (r1 * sin(a)).toFloat(), cy - (r1 * cos(a)).toFloat(), cx + (r2 * sin(a)).toFloat(), cy - (r2 * cos(a)).toFloat(), p)
            }
            t.textSize = s * 0.16f
            for (n in 1..12) { val a = Math.toRadians(n * 30.0); val r = s * 0.68f
                cv.drawText("$n", cx + (r * sin(a)).toFloat(), cy - (r * cos(a)).toFloat() + t.textSize * 0.36f, t) }
            val c = Calendar.getInstance()
            val ms = c.get(Calendar.MILLISECOND); val sec = c.get(Calendar.SECOND) + ms / 1000f
            val min = c.get(Calendar.MINUTE) + sec / 60f; val hr = c.get(Calendar.HOUR) + min / 60f
            fun hand(deg: Float, len: Float, w: Float, col: Int, back: Float = 0f) {
                val a = Math.toRadians(deg.toDouble()); p.color = col; p.strokeWidth = w; p.strokeCap = Paint.Cap.ROUND
                cv.drawLine(cx - (back * sin(a)).toFloat(), cy + (back * cos(a)).toFloat(), cx + (len * sin(a)).toFloat(), cy - (len * cos(a)).toFloat(), p)
            }
            hand(hr * 30f, s * 0.5f, s * 0.06f, Color.WHITE)
            hand(min * 6f, s * 0.78f, s * 0.045f, Color.WHITE)
            p.style = Paint.Style.FILL; p.color = Color.WHITE; cv.drawCircle(cx, cy, s * 0.05f, p)
            hand(sec * 6f, s * 0.86f, s * 0.015f, 0xFFFF9F0A.toInt(), s * 0.16f)
            p.style = Paint.Style.FILL; p.color = 0xFFFF9F0A.toInt(); cv.drawCircle(cx, cy, s * 0.03f, p)
            postInvalidateOnAnimation()
        }
    }

    /** Apple round button: tinted fill, coloured label, a thin ring around it. */
    private fun roundBtn(label: String, color: Int, fn: (View) -> Unit) = TextView(act).apply {
        text = label; textSize = 14f; setTextColor(color); gravity = Gravity.CENTER; typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL; setColor((color and 0x00FFFFFF) or 0x40000000)
            setStroke(dp(2), (color and 0x00FFFFFF) or 0x26000000)
        }
        setOnClickListener { v ->
            v.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
            v.animate().scaleX(0.9f).scaleY(0.9f).setDuration(80).withEndAction { v.animate().scaleX(1f).scaleY(1f).setDuration(220).setInterpolator(spring).start() }.start()
            fn(v)
        }
    }
    private fun setBtn(b: TextView, label: String, color: Int) {
        b.text = label; b.setTextColor(color)
        (b.background as? GradientDrawable)?.apply { setColor((color and 0x00FFFFFF) or 0x40000000); setStroke(dp(2), (color and 0x00FFFFFF) or 0x26000000) }
    }

    /**
     * Timer like Apple's Clock app: pick the length (− / + and quick presets), Start; while it runs an orange
     * ring counts down with the end time under it, Pause / Resume and Cancel. Uses the phone's Clock app for the alarm.
     */
    private fun timerPanel(): View {
        val green = 0xFF30D158.toInt(); val orange = 0xFFFF9F0A.toInt(); val grey = 0xFFAEAEB2.toInt()
        val c = card()
        val col = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setPadding(dp(16), dp(12), dp(16), dp(14)) }
        col.addView(text("Timer", 15f, 0xFFFF9F0A.toInt()), LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        var pick = act.getSharedPreferences("luncher", Context.MODE_PRIVATE).getInt("side_timer_pick", 5)
        val ringBox = FrameLayout(act)
        val ring = TimerRingView(act)
        ringBox.addView(ring, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        val inner = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER }
        val big = text("", 40f, Color.WHITE, Typeface.NORMAL, "sans-serif-light")
        val ends = text("", 13f, 0x99FFFFFF.toInt(), Typeface.NORMAL)
        inner.addView(big); inner.addView(ends, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = dp(4) })
        ringBox.addView(inner, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        col.addView(ringBox, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f).apply { topMargin = dp(4) })
        // Length picker (only while idle).
        val picker = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        fun chip(t: String, fn: () -> Unit) = TextView(act).apply {
            text = t; textSize = 13f; setTextColor(Color.WHITE); gravity = Gravity.CENTER; typeface = Typeface.DEFAULT_BOLD
            background = GradientDrawable().apply { cornerRadius = dp(14).toFloat(); setColor(0xFF2C2C2E.toInt()) }
            setOnClickListener { v -> v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK); fn() }
        }
        val update = ArrayList<() -> Unit>()
        fun save() = act.getSharedPreferences("luncher", Context.MODE_PRIVATE).edit().putInt("side_timer_pick", pick).apply()
        picker.addView(chip("−") { pick = (pick - if (pick > 10) 5 else 1).coerceAtLeast(1); save(); update.forEach { it() } }, LinearLayout.LayoutParams(dp(40), dp(30)))
        for (m in listOf(1, 5, 10, 30)) picker.addView(chip("${m}m") { pick = m; save(); update.forEach { it() } },
            LinearLayout.LayoutParams(dp(42), dp(30)).apply { marginStart = dp(5) })
        picker.addView(chip("+") { pick = (pick + if (pick >= 10) 5 else 1).coerceAtMost(180); save(); update.forEach { it() } },
            LinearLayout.LayoutParams(dp(40), dp(30)).apply { marginStart = dp(5) })
        col.addView(picker, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(8) })
        // Cancel (left) and Start / Pause / Resume (right), like the Clock app.
        val btns = FrameLayout(act)
        val cancel = roundBtn("Cancel", grey) { TimerState.cancel(act); update.forEach { it() } }
        val go = roundBtn("Start", green) {
            when { TimerState.running -> TimerState.pause(act); TimerState.paused -> TimerState.resume(act); else -> TimerState.start(act, pick) }
            update.forEach { it() }
        }
        btns.addView(cancel, FrameLayout.LayoutParams(dp(64), dp(64), Gravity.START or Gravity.CENTER_VERTICAL))
        btns.addView(go, FrameLayout.LayoutParams(dp(64), dp(64), Gravity.END or Gravity.CENTER_VERTICAL))
        col.addView(btns, LinearLayout.LayoutParams(MATCH_PARENT, dp(66)).apply { topMargin = dp(8) })
        c.addView(col, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        val fmt = android.text.format.DateFormat.getTimeFormat(act)
        update += {
            val active = TimerState.running || TimerState.paused
            picker.visibility = if (active) View.GONE else View.VISIBLE
            cancel.alpha = if (active) 1f else 0.4f; cancel.isEnabled = active
            when {
                TimerState.running -> {
                    big.text = TimerState.format(TimerState.remaining)
                    ring.progress = if (TimerState.total > 0) TimerState.remaining / TimerState.total.toFloat() else 0f
                    ends.text = "🔔 " + fmt.format(java.util.Date(TimerState.endAt)); setBtn(go, "Pause", orange)
                }
                TimerState.paused -> {
                    big.text = TimerState.format(TimerState.pausedLeft)
                    ring.progress = if (TimerState.total > 0) TimerState.pausedLeft / TimerState.total.toFloat() else 0f
                    ends.text = "Paused"; setBtn(go, "Resume", green)
                }
                else -> {
                    big.text = TimerState.format(pick * 60_000L); ring.progress = 1f; ends.text = "${pick} min"
                    setBtn(go, "Start", green)
                }
            }
        }
        update.forEach { it() }
        updaters += { update.forEach { it() } }
        return c
    }

    /** Stopwatch: big digits with hundredths, Lap / Reset and Start / Stop, the last laps under it. */
    private fun stopwatchPanel(): View {
        val green = 0xFF30D158.toInt(); val red = 0xFFFF453A.toInt(); val grey = 0xFFAEAEB2.toInt()
        val c = card()
        val col = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setPadding(dp(16), dp(12), dp(16), dp(14)) }
        col.addView(text("Stopwatch", 15f, 0xFFFF9F0A.toInt()), LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        val big = text("00:00.00", 50f, Color.WHITE, Typeface.NORMAL, "sans-serif-light")
        col.addView(big, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        val laps = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        col.addView(laps, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        val btns = FrameLayout(act)
        val lap = roundBtn("Lap", grey) { if (Stopwatch.running) Stopwatch.lap() else Stopwatch.reset() }
        val go = roundBtn("Start", green) { if (Stopwatch.running) Stopwatch.stop() else Stopwatch.start(); page?.removeCallbacks(tick); page?.post(tick) }
        btns.addView(lap, FrameLayout.LayoutParams(dp(64), dp(64), Gravity.START or Gravity.CENTER_VERTICAL))
        btns.addView(go, FrameLayout.LayoutParams(dp(64), dp(64), Gravity.END or Gravity.CENTER_VERTICAL))
        col.addView(btns, LinearLayout.LayoutParams(MATCH_PARENT, dp(66)).apply { topMargin = dp(8) })
        c.addView(col, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        var lapSig = -1
        updaters += {
            big.text = Stopwatch.format(Stopwatch.elapsed())
            if (Stopwatch.running) { setBtn(go, "Stop", red); lap.text = "Lap" } else { setBtn(go, "Start", green); lap.text = if (Stopwatch.elapsed() > 0) "Reset" else "Lap" }
            lap.alpha = if (Stopwatch.running || Stopwatch.elapsed() > 0) 1f else 0.4f
            if (lapSig != Stopwatch.laps.size) {
                lapSig = Stopwatch.laps.size; laps.removeAllViews()
                Stopwatch.laps.withIndex().toList().takeLast(2).reversed().forEach { (i, t) ->
                    val r = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL }
                    r.addView(text("Lap ${i + 1}", 13f, 0xB3FFFFFF.toInt(), Typeface.NORMAL).apply { gravity = Gravity.START }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
                    r.addView(text(Stopwatch.format(t), 13f, 0xB3FFFFFF.toInt(), Typeface.NORMAL))
                    laps.addView(r, LinearLayout.LayoutParams(MATCH_PARENT, dp(20)))
                }
            }
        }
        return c
    }

    /** Date: the weekday in red, the day huge, the month under it. */
    private fun datePanel(): View {
        val c = card()
        val col = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER }
        col.addView(TextClock(act).apply { format12Hour = "EEEE"; format24Hour = "EEEE"; textSize = 20f; setTextColor(0xFFFF453A.toInt())
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD); isAllCaps = true; gravity = Gravity.CENTER })
        col.addView(TextClock(act).apply { format12Hour = "d"; format24Hour = "d"; textSize = 110f; setTextColor(Color.WHITE)
            typeface = Typeface.create("sans-serif", Typeface.BOLD); includeFontPadding = false; gravity = Gravity.CENTER })
        col.addView(TextClock(act).apply { format12Hour = "MMMM yyyy"; format24Hour = "MMMM yyyy"; textSize = 17f; setTextColor(0xB3FFFFFF.toInt()); gravity = Gravity.CENTER })
        c.addView(col, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        return c
    }

    /** Battery: a green ring with the level (⚡ while charging). */
    private fun batteryPanel(): View {
        val c = card()
        val col = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setPadding(dp(18), dp(18), dp(18), dp(18)) }
        val ringBox = FrameLayout(act)
        val ring = TimerRingView(act)
        val pct = text("", 34f, Color.WHITE)
        ringBox.addView(ring, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT)); ringBox.addView(pct, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        col.addView(ringBox, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        val sub = text("This phone", 14f, 0x99FFFFFF.toInt(), Typeface.NORMAL)
        col.addView(sub, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(8) })
        c.addView(col, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        updaters += {
            val lvl = battery?.invoke() ?: 0; val chg = charging?.invoke() == true
            ring.progress = lvl / 100f; pct.text = if (chg) "⚡$lvl%" else "$lvl%"
            sub.text = if (chg) "Charging" else "This phone"
        }
        return c
    }
}

/** Stopwatch kept while the launcher runs (survives turning the phone back and forth). */
object Stopwatch {
    private var startedAt = 0L
    private var banked = 0L
    val laps = ArrayList<Long>()
    val running get() = startedAt > 0
    fun elapsed() = banked + if (running) System.currentTimeMillis() - startedAt else 0L
    fun start() { if (!running) startedAt = System.currentTimeMillis() }
    fun stop() { if (running) { banked += System.currentTimeMillis() - startedAt; startedAt = 0L } }
    fun reset() { startedAt = 0L; banked = 0L; laps.clear() }
    fun lap() { if (running) laps += elapsed() }
    fun format(ms: Long): String {
        val cs = (ms / 10) % 100; val s = (ms / 1000) % 60; val m = ms / 60000
        return "%02d:%02d.%02d".format(m, s, cs)
    }
}
