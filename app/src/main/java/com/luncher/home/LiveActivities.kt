package com.luncher.home

import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.provider.AlarmClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.dynamicanimation.animation.DynamicAnimation
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * A countdown timer shared by the Timer widget, the Dynamic Island and Control Center.
 * Starting it also sets a real timer in the phone's Clock app (no UI), so it still rings
 * when the launcher is closed.
 */
object TimerState {
    private const val KEY_END = "timer_end"
    private const val KEY_TOTAL = "timer_total"
    var endAt = 0L
        private set
    var total = 0L
        private set
    private val listeners = LinkedHashSet<() -> Unit>()
    private val handler = Handler(Looper.getMainLooper())
    /** App context for the "Timer done" alert (set by load/start). */
    private var appCtx: Context? = null
    private val ticker = object : Runnable {
        override fun run() {
            emit()
            if (running) handler.postDelayed(this, 1000L - System.currentTimeMillis() % 1000L)
            else if (endAt != 0L) appCtx?.let { TimerAlert.maybeFire(it) }   // just reached 0
        }
    }

    /** Settings › Timer › Timer Done Alert on: the launcher alerts itself, so the Clock app isn't also asked. */
    private fun useClock(ctx: Context) = !TimerAlert.enabled(ctx)

    /** Paused timer: the time that was left (0 = not paused). */
    var pausedLeft = 0L
        private set
    val paused get() = pausedLeft > 0 && endAt == 0L

    /**
     * The deadline on the monotonic clock (elapsedRealtime), so changing the phone's time or time
     * zone can't make the countdown jump. 0 = unknown (e.g. after a restart of the phone): then the
     * wall-clock deadline is used.
     */
    private var endElapsed = 0L
    private fun nowEl() = android.os.SystemClock.elapsedRealtime()
    /** When this boot started on the wall clock (to tell if a saved monotonic deadline is still valid). */
    private fun bootWall() = System.currentTimeMillis() - nowEl()
    private fun mark() { endElapsed = if (endAt > 0L) nowEl() + (endAt - System.currentTimeMillis()) else 0L }

    val remaining get() = when {
        endAt == 0L -> 0L
        endElapsed > 0L -> (endElapsed - nowEl()).coerceAtLeast(0L)
        else -> (endAt - System.currentTimeMillis()).coerceAtLeast(0L)
    }
    val running get() = endAt != 0L && remaining > 0L

    fun load(ctx: Context) {
        appCtx = ctx.applicationContext
        val p = ctx.getSharedPreferences("luncher", Context.MODE_PRIVATE)
        endAt = p.getLong(KEY_END, 0L); total = p.getLong(KEY_TOTAL, 0L); pausedLeft = p.getLong("timer_paused", 0L)
        // Same boot (start time within a few seconds): the saved monotonic deadline still holds.
        val el = p.getLong("timer_end_el", 0L)
        endElapsed = if (endAt != 0L && el > 0L && kotlin.math.abs(p.getLong("timer_boot", 0L) - bootWall()) < 10_000L) el
            else { mark(); endElapsed }
        if (running) { handler.post(ticker); TimerAlert.schedule(ctx, endAt) }
        else if (endAt != 0L) {
            // Ran out while we weren't looking: alert if it only just happened, otherwise never.
            if (TimerAlert.Rules.shouldFire(endAt, p.getLong("timer_fired_for", 0L), System.currentTimeMillis())) TimerAlert.maybeFire(ctx)
            else TimerAlert.markHandled(ctx, endAt)
        }
    }

    fun start(ctx: Context, minutes: Int, label: String = "Timer") {
        total = minutes * 60_000L
        pausedLeft = 0L
        endAt = System.currentTimeMillis() + total
        endElapsed = nowEl() + total
        save(ctx)
        appCtx = ctx.applicationContext
        TimerAlert.stop(ctx)
        TimerAlert.schedule(ctx, endAt)
        // Hand the alarm to the system Clock app so it rings even if we're not running.
        if (useClock(ctx)) runCatching {
            ctx.startActivity(Intent(AlarmClock.ACTION_SET_TIMER)
                .putExtra(AlarmClock.EXTRA_LENGTH, minutes * 60)
                .putExtra(AlarmClock.EXTRA_MESSAGE, label)
                .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        handler.removeCallbacks(ticker)
        handler.post(ticker)
    }

    /** Pause: remember what's left and stop the Clock app's timer. */
    fun pause(ctx: Context) {
        if (!running) return
        pausedLeft = remaining
        endAt = 0L; endElapsed = 0L
        save(ctx)
        TimerAlert.unschedule(ctx)
        if (useClock(ctx)) runCatching {
            ctx.startActivity(Intent("android.intent.action.DISMISS_TIMER")
                .putExtra(AlarmClock.EXTRA_SKIP_UI, true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        emit()
    }

    /** Resume a paused timer (hands a fresh timer for the time left to the Clock app). */
    fun resume(ctx: Context) {
        if (!paused) return
        val left = pausedLeft
        pausedLeft = 0L
        endAt = System.currentTimeMillis() + left
        endElapsed = nowEl() + left
        save(ctx)
        appCtx = ctx.applicationContext
        TimerAlert.schedule(ctx, endAt)
        if (useClock(ctx)) runCatching {
            ctx.startActivity(Intent(AlarmClock.ACTION_SET_TIMER)
                .putExtra(AlarmClock.EXTRA_LENGTH, ((left + 999) / 1000).toInt())
                .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        handler.removeCallbacks(ticker); handler.post(ticker)
    }

    /** Start the same length again. */
    fun restart(ctx: Context) {
        val mins = ((if (total > 0) total else pausedLeft) / 60_000L).toInt().coerceAtLeast(1)
        pausedLeft = 0L
        start(ctx, mins)
    }

    fun cancel(ctx: Context) {
        endAt = 0L; endElapsed = 0L; total = 0L; pausedLeft = 0L
        save(ctx)
        TimerAlert.unschedule(ctx)
        TimerAlert.stop(ctx)
        // Ask the Clock app to dismiss its timer too (supported on many phones).
        if (useClock(ctx)) runCatching {
            ctx.startActivity(Intent("android.intent.action.DISMISS_TIMER")
                .putExtra(AlarmClock.EXTRA_SKIP_UI, true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        emit()
    }

    private fun save(ctx: Context) {
        ctx.getSharedPreferences("luncher", Context.MODE_PRIVATE).edit()
            .putLong(KEY_END, endAt).putLong(KEY_TOTAL, total).putLong("timer_paused", pausedLeft)
            .putLong("timer_end_el", endElapsed).putLong("timer_boot", bootWall()).apply()
    }

    fun format(ms: Long): String {
        val s = (ms + 999) / 1000
        val h = s / 3600; val m = (s % 3600) / 60; val sec = s % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%02d:%02d".format(m, sec)
    }

    fun add(l: () -> Unit) { listeners += l }
    fun remove(l: () -> Unit) { listeners -= l }
    private fun emit() { for (l in listeners.toList()) l() }
}

/** Countdown ring used by the Timer widget. */
class TimerRingView(ctx: Context) : View(ctx) {
    var progress = 0f
        set(v) { field = v; invalidate() }
    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; color = 0x33FFFFFF; strokeCap = Paint.Cap.ROUND
    }
    private val bar = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; color = 0xFFFF9F0A.toInt(); strokeCap = Paint.Cap.ROUND
    }

    override fun onDraw(canvas: Canvas) {
        val s = min(width, height).toFloat()
        val st = s * 0.09f
        track.strokeWidth = st; bar.strokeWidth = st
        val r = s / 2f - st
        val rect = RectF(width / 2f - r, height / 2f - r, width / 2f + r, height / 2f + r)
        canvas.drawArc(rect, 0f, 360f, false, track)
        canvas.drawArc(rect, -90f, 360f * progress.coerceIn(0f, 1f), false, bar)
    }
}

/** Live Activity widget: a timer with quick presets that also feeds the Dynamic Island. */
object TimerWidget {
    fun create(ctx: Context): View {
        val d = ctx.resources.displayMetrics.density
        fun dp(v: Int) = (v * d).roundToInt()
        val col = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(12), dp(12), dp(12), dp(10))
        }
        val ringBox = FrameLayout(ctx)
        val ring = TimerRingView(ctx)
        ringBox.addView(ring, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        val time = TextView(ctx).apply {
            setTextColor(Color.WHITE)
            textSize = 20f
            typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
            gravity = Gravity.CENTER
            fontFeatureSettings = "tnum"
        }
        val hint = TextView(ctx).apply {
            text = "Tap to set"; setTextColor(0x99FFFFFF.toInt()); textSize = 10f; gravity = Gravity.CENTER
        }
        val mid = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER }
        mid.addView(time, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        mid.addView(hint, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        ringBox.addView(mid, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        col.addView(ringBox, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        val chips = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        val presets = listOf(1, 5, 10, 15)
        val chipViews = presets.map { m ->
            TextView(ctx).apply {
                text = "${m}m"
                setTextColor(Color.WHITE)
                textSize = 12f
                gravity = Gravity.CENTER
                background = GradientDrawable().apply { cornerRadius = dp(10).toFloat(); setColor(0x33FFFFFF) }
                setOnClickListener { TimerState.start(ctx, m) }
            }
        }
        chipViews.forEach { chips.addView(it, LinearLayout.LayoutParams(0, dp(24), 1f).apply { setMargins(dp(2), 0, dp(2), 0) }) }
        col.addView(chips, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(8) })

        fun render() {
            if (TimerState.running) {
                time.text = TimerState.format(TimerState.remaining)
                ring.progress = if (TimerState.total > 0) TimerState.remaining.toFloat() / TimerState.total else 0f
                chips.visibility = View.GONE
                hint.text = "Tap to cancel"; hint.visibility = View.VISIBLE
            } else {
                hint.text = "Tap to set"
                hint.visibility = if (Settings(ctx).timerWidgetAdjust) View.VISIBLE else View.GONE
                time.text = "Timer"
                ring.progress = 0f
                chips.visibility = View.VISIBLE
            }
        }
        val listener: () -> Unit = { render() }
        col.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) { TimerState.add(listener); render() }
            override fun onViewDetachedFromWindow(v: View) { TimerState.remove(listener) }
        })
        ringBox.setOnClickListener {
            if (TimerState.running) TimerState.cancel(ctx)
            else if (Settings(ctx).timerWidgetAdjust) showAdjuster(ctx)
        }
        render()
        return col
    }

    /** Pure: the length the adjuster starts on / steps to (1 min … 3 h). */
    fun clampMinutes(m: Int) = m.coerceIn(1, MAX_MIN)
    const val MAX_MIN = 180
    fun label(m: Int) = if (m >= 60) "%d:%02d:00".format(m / 60, m % 60) else "%02d:00".format(m)

    /** The widget's adjuster: drag the minute ruler or use −/+ and quick picks, then Start. */
    fun showAdjuster(ctx: Context) {
        val d = ctx.resources.displayMetrics.density
        fun dp(v: Int) = (v * d).roundToInt()
        val prefs = ctx.getSharedPreferences("luncher", Context.MODE_PRIVATE)
        var mins = clampMinutes(prefs.getInt("timer_last_min", 5))
        val dlg = android.app.Dialog(ctx)
        dlg.window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
        val accent = IslandAccent.color
        val card = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(18), dp(18), dp(18), dp(16))
            background = GradientDrawable().apply { cornerRadius = dp(26).toFloat(); setColor(0xF21C1C1E.toInt()) }
        }
        card.addView(TextView(ctx).apply { text = "Set Timer"; setTextColor(Color.WHITE); textSize = 17f; typeface = Typeface.DEFAULT_BOLD })
        val readout = TextView(ctx).apply {
            setTextColor(accent); textSize = 44f; includeFontPadding = false; gravity = Gravity.CENTER
            typeface = Typeface.create("sans-serif-light", Typeface.NORMAL); fontFeatureSettings = "tnum"
        }
        card.addView(readout, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(8) })
        lateinit var ruler: TimerRulerView
        fun set(m: Int, moveRuler: Boolean) {
            mins = clampMinutes(m); readout.text = label(mins)
            readout.contentDescription = "$mins minutes"
            if (moveRuler) ruler.set(mins)
        }
        ruler = TimerRulerView(ctx, mins) { m -> set(m, false) }
        card.addView(ruler, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(6) })
        fun pill(t: String, bg: Int, fg: Int, desc: String = t, tap: () -> Unit) = TextView(ctx).apply {
            text = t; setTextColor(fg); textSize = 15f; gravity = Gravity.CENTER; contentDescription = desc
            background = GradientDrawable().apply { cornerRadius = dp(20).toFloat(); setColor(bg) }
            isClickable = true; minHeight = dp(44)
            setOnClickListener { it.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK); tap() }
        }
        // Fine steps.
        val steps = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        for ((t, delta) in listOf("−5" to -5, "−1" to -1, "+1" to 1, "+5" to 5)) {
            steps.addView(pill(t, 0x33FFFFFF, Color.WHITE, (if (delta < 0) "Minus " else "Plus ") + "${abs(delta)} minute" + (if (abs(delta) > 1) "s" else "")) { set(mins + delta, true) },
                LinearLayout.LayoutParams(0, dp(44), 1f).apply { setMargins(dp(3), 0, dp(3), 0) })
        }
        card.addView(steps, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(10) })
        // Quick picks.
        val quick = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        for (m in listOf(1, 5, 10, 15, 30, 60)) {
            quick.addView(pill(if (m == 60) "1h" else "${m}m", 0x1FFFFFFF, 0xCCFFFFFF.toInt(), if (m == 60) "1 hour" else "$m minutes") { set(m, true) },
                LinearLayout.LayoutParams(0, dp(40), 1f).apply { setMargins(dp(2), 0, dp(2), 0) })
        }
        card.addView(quick, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(8) })
        val actions = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        actions.addView(pill("Cancel", 0x33FFFFFF, Color.WHITE) { dlg.dismiss() },
            LinearLayout.LayoutParams(0, dp(48), 1f).apply { marginEnd = dp(6) })
        actions.addView(pill("Start", IslandAccent.withAlpha(accent, 0x3D), accent) {
            prefs.edit().putInt("timer_last_min", mins).apply()
            TimerState.start(ctx, mins)
            dlg.dismiss()
        }, LinearLayout.LayoutParams(0, dp(48), 1f).apply { marginStart = dp(6) })
        card.addView(actions, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(14) })
        set(mins, false)
        val frame = FrameLayout(ctx).apply { setPadding(dp(16), 0, dp(16), 0) }
        frame.addView(card, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.CENTER))
        dlg.setContentView(frame)
        dlg.window?.setLayout(MATCH_PARENT, WRAP_CONTENT)
        dlg.show()
    }
}

/**
 * Smart Stack: several widgets in one space. Swipe up or down to flip between them
 * (with a spring), dots show where you are, and it rotates on its own every so often.
 */
class SmartStackView(ctx: Context, private val pages: List<View>, private val onPageChanged: (Int) -> Unit = {}) :
    FrameLayout(ctx) {

    companion object {
        /** True while a finger is on a stack, so the Home Screen's swipe-down search waits. */
        @Volatile var touching = false
    }

    private var index = 0
    private val dots = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER }
    private var downY = 0f
    private var downX = 0f
    private var dragging = false
    /** Auto Smart Stack (iPhone feature 16): picks the most useful page; null = plain rotation. */
    var smartPick: ((Int) -> Int)? = null
    private var lastTouch = 0L
    private val rotate = object : Runnable {
        override fun run() {
            val pick = smartPick
            if (isAttachedToWindow && !touching && pages.size > 1) {
                if (pick == null) show(index + 1, 1)
                // Smart: only switch when something else matters more, and never right after you swiped.
                else if (System.currentTimeMillis() - lastTouch > 60_000) {
                    val want = pick(index).coerceIn(0, pages.size - 1)
                    if (want != index) show(want, if (want > index) 1 else -1)
                }
            }
            postDelayed(this, if (pick == null) 25_000L else 20_000L)
        }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).roundToInt()

    init {
        clipChildren = true
        for ((i, p) in pages.withIndex()) {
            addView(p, LayoutParams(MATCH_PARENT, MATCH_PARENT))
            p.visibility = if (i == 0) View.VISIBLE else View.INVISIBLE
        }
        addView(dots, LayoutParams(dp(8), WRAP_CONTENT, Gravity.END or Gravity.CENTER_VERTICAL).apply { marginEnd = dp(5) })
        paintDots()
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); postDelayed(rotate, 25_000L) }
    override fun onDetachedFromWindow() { removeCallbacks(rotate); touching = false; super.onDetachedFromWindow() }

    private fun paintDots() {
        dots.removeAllViews()
        if (pages.size < 2) return
        for (i in pages.indices) {
            dots.addView(View(context).apply {
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.WHITE) }
                alpha = if (i == index) 1f else 0.35f
            }, LinearLayout.LayoutParams(dp(5), dp(5)).apply { setMargins(0, dp(2), 0, dp(2)) })
        }
    }

    /** Flip to page [to]; dir 1 = content moves up (next), -1 = down (previous). */
    fun show(to: Int, dir: Int) {
        if (pages.size < 2) return
        val next = ((to % pages.size) + pages.size) % pages.size
        if (next == index) return
        val out = pages[index]; val inc = pages[next]
        val h = height.toFloat().coerceAtLeast(1f)
        inc.visibility = View.VISIBLE
        Motion.spring(inc, DynamicAnimation.TRANSLATION_Y, 0f, Motion.FLUID, start = h * dir)
        Motion.scaleTo(inc, 1f, Motion.FLUID, start = 0.92f)
        Motion.spring(out, DynamicAnimation.TRANSLATION_Y, -h * dir, Motion.FLUID) {
            out.visibility = View.INVISIBLE; out.translationY = 0f
        }
        Motion.scaleTo(out, 0.92f, Motion.FLUID)
        index = next
        paintDots()
        onPageChanged(next)
    }

    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { downY = e.y; downX = e.x; dragging = false; touching = true; lastTouch = System.currentTimeMillis() }
            MotionEvent.ACTION_MOVE -> {
                val dy = e.y - downY
                if (!dragging && abs(dy) > dp(14) && abs(dy) > abs(e.x - downX) * 1.3f && pages.size > 1) {
                    dragging = true
                    parent?.requestDisallowInterceptTouchEvent(true)
                    return true
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> touching = false
        }
        return false
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_MOVE -> pages[index].translationY = (e.y - downY) * 0.5f
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                touching = false
                val dy = e.y - downY
                if (dragging && abs(dy) > dp(28)) {
                    if (Motion.scale > 0f) performHapticFeedback(android.view.HapticFeedbackConstants.CONTEXT_CLICK)
                    show(if (dy < 0) index + 1 else index - 1, if (dy < 0) 1 else -1)
                } else {
                    Motion.spring(pages[index], DynamicAnimation.TRANSLATION_Y, 0f, Motion.BOUNCY)
                }
                dragging = false
            }
        }
        return true
    }

    @Suppress("unused")
    private fun detach(v: View) = (v.parent as? ViewGroup)?.removeView(v)
}
