package com.luncher.home

import android.app.Activity
import android.app.Dialog
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlin.math.roundToInt

/**
 * Island Demo: a testing panel that can start every kind of island activity on its own, so the
 * shapes, colours, priorities and transitions can be tried without other apps. Everything it
 * shows is simulated and labelled "DEMO" (compact text and the expanded panel). Only
 * "Real Authentication" uses a real system check (Android BiometricPrompt via [AppLock]).
 */
class IslandDemo(private val act: Activity, private val island: () -> DynamicIsland?) {
    private val main = Handler(Looper.getMainLooper())
    private val started = HashMap<String, Long>()
    private var deviceFound = false
    private fun dp(v: Int) = (v * act.resources.displayMetrics.density).roundToInt()
    private fun since(id: String) = System.currentTimeMillis() - (started[id] ?: System.currentTimeMillis())
    private fun mmss(ms: Long): String { val s = ms / 1000; return "%d:%02d".format(s / 60, s % 60) }

    private val ticker = object : Runnable {
        override fun run() {
            val isl = island() ?: return
            val live = started.keys.toList()
            for (id in live) if (id in isl.ids()) refresh(id) else started.remove(id)
            if (started.isNotEmpty()) main.postDelayed(this, 1000)
        }
    }

    private fun start(id: String) {
        started[id] = System.currentTimeMillis()
        refresh(id)
        main.removeCallbacks(ticker); main.postDelayed(ticker, 1000)
    }

    private fun put(a: IslandActivity) { island()?.put(a) }
    private fun flash(a: IslandActivity, ms: Long) { island()?.flash(a, ms) }
    private fun end(id: String) { started.remove(id); island()?.remove(id) }

    private fun act(id: String, icon: Int, tint: Int, title: String, sub: String, trailing: String?, accent: Int,
                    bars: Boolean = false, actions: List<Pair<String, () -> Unit>> = emptyList(),
                    accessory: ((android.content.Context) -> android.view.View)? = null,
                    custom: ((Activity) -> android.view.View)? = null) =
        IslandActivity("demo:$id", null, icon, tint, "Demo · $title", "$sub · DEMO", trailing, bars, accent,
            actions + ("Stop demo" to { end("demo:$id") }), custom = custom, accessory = accessory, demo = true)

    /** (Re)builds a ticking demo with its latest numbers. */
    private fun refresh(id: String) {
        val t = since(id)
        when (id) {
            "demo:music" -> put(act("music", R.drawable.ic_music, 0xFFFF375F.toInt(), "Song Title", "Artist", null, 0xFFFF375F.toInt(), bars = true))
            "demo:call" -> put(act("call", R.drawable.ic_cc_person, 0xFF30D158.toInt(), "Demo Caller", "Active call", mmss(t), 0xFF30D158.toInt(), bars = true,
                actions = listOf("End" to { end("demo:call"); flash(act("callended", R.drawable.ic_cc_person, Color.WHITE, "Call Ended", mmss(t), null, Color.WHITE), 2500) })))
            "demo:navigation" -> {
                val ft = (900 - t / 1000 * 30).coerceAtLeast(0)
                put(act("navigation", R.drawable.ic_isl_turnleft, 0xFF64D2FF.toInt(), "Turn left", "Main Street · arrive 12:40", "$ft FT", 0xFF64D2FF.toInt()))
            }
            "demo:screenrec" -> put(act("screenrec", R.drawable.ic_cc_record, 0xFFFF453A.toInt(), "Screen Recording", "Recording", mmss(t), 0xFFFF453A.toInt(),
                accessory = { PulseDotView(it) }))
            "demo:voicerec" -> put(act("voicerec", R.drawable.ic_cc_mic, 0xFFFF453A.toInt(), "Voice Memo", "Recording", mmss(75_000 + t), 0xFFFF453A.toInt(), bars = true))
            "demo:timer" -> {
                val left = (23_000 - t).coerceAtLeast(0)
                if (left == 0L) { end("demo:timer"); flash(act("timerdone", R.drawable.ic_qa_timer, 0xFFFF9F0A.toInt(), "Timer Done", "", "0:00", 0xFFFF9F0A.toInt()), 3000); return }
                put(act("timer", R.drawable.ic_qa_timer, 0xFFFF9F0A.toInt(), "Timer", "23-second timer", mmss(left + 999), 0xFFFF9F0A.toInt(),
                    accessory = { ProgressRingView(it, 0xFFFF9F0A.toInt(), { (23_000 - since("demo:timer")).coerceAtLeast(0) / 23_000f }) }))
            }
            "demo:heart" -> put(act("heart", R.drawable.ic_isl_heart, 0xFFFF375F.toInt(), "Heart Rate", "Workout", "${84 + (t / 2000 % 6)} BPM", 0xFFFF375F.toInt()))
            "demo:cycling" -> {
                val mi = 1.82 + t / 1000 * 0.01
                put(act("cycling", R.drawable.ic_isl_bike, 0xFFFFD60A.toInt(), "Cycling", "%.2f miles".format(mi), "%.1f MI".format(mi), 0xFFFFD60A.toInt()))
            }
            "demo:racing" -> put(act("racing", R.drawable.ic_isl_flag, 0xFFFF453A.toInt(), "Race", "Lap time ${mmss(t)}", "Lap 5", 0xFFFF453A.toInt()))
            "demo:sports" -> put(act("sports", R.drawable.ic_cc_game, Color.WHITE, "GC 92 — 85 MT", "4th quarter · 2:31 (sample score)", "Q4", 0xFF0A84FF.toInt()))
            "demo:train" -> put(act("train", R.drawable.ic_isl_train, 0xFF30D158.toInt(), "Train arriving", "Central Station · platform 2", "1m", 0xFF30D158.toInt()))
            "demo:flight" -> put(act("flight", R.drawable.ic_isl_plane, 0xFF64D2FF.toInt(), "Flight AB123", "Departs 14:05 · gate C5", "2h 10m", 0xFF64D2FF.toInt()))
            "demo:findmy" -> {
                val found = t > 4000
                deviceFound = found
                put(act("findmy", R.drawable.ic_cc_location, 0xFF30D158.toInt(), if (found) "Device Found" else "Finding Device…",
                    if (found) "About 3 m away" else "Searching nearby", null, 0xFF30D158.toInt(),
                    accessory = { RadarView(it, found = { deviceFound }) },
                    custom = { a -> IslandViews.big(a, RadarView(a, found = { deviceFound }), if (found) "Device Found" else "Finding Device…",
                        if (found) "About 3 m away" else "Searching nearby", 0xFF30D158.toInt(), true) }))
                if (found) started.remove(id)
            }
        }
    }

    // ---------------------------------------------------------------------- one-shot demos

    private fun charging() = flash(act("charging", R.drawable.ic_bolt, 0xFF30D158.toInt(), "Charging", "Battery 72%", "72%", 0xFF30D158.toInt(),
        accessory = { ProgressRingView(it, 0xFF30D158.toInt(), { 0.72f }, tick = false) }), 4500)
    private fun lowBattery() = flash(act("lowbattery", R.drawable.ic_cc_battery, 0xFFFF453A.toInt(), "Low Battery", "20% remaining", "20%", 0xFFFF453A.toInt(),
        accessory = { ProgressRingView(it, 0xFFFF453A.toInt(), { 0.2f }, tick = false) }), 4500)
    private fun bluetooth() = flash(act("bluetooth", R.drawable.ic_headphones, Color.WHITE, "Earbuds Connected", "Left 80% · Right 76%", "80%", 0xFF30D158.toInt(),
        accessory = { ProgressRingView(it, 0xFF30D158.toInt(), { 0.8f }, tick = false) }), 4500)
    private fun focus() = flash(act("focus", R.drawable.ic_cc_moon, 0xFFBF5AF2.toInt(), "Sleep Focus", "On", "On", 0xFFBF5AF2.toInt()), 3000)
    private fun silent() = flash(act("ringer", R.drawable.ic_cc_bell_off, 0xFFFF453A.toInt(), "Silent", "", "Off", 0xFFFF453A.toInt()), 2500)
    private fun incoming() = put(act("incoming", R.drawable.ic_cc_person, 0xFF30D158.toInt(), "Demo Caller", "Incoming call", null, 0xFF30D158.toInt(),
        accessory = { PulseDotView(it, 0xFF30D158.toInt()) },
        actions = listOf(
            "Accept" to { end("demo:incoming"); start("demo:call") },
            "Decline" to { end("demo:incoming") })))

    /** Lock scans, opens, then a green check: the presentation of an authentication result. */
    private fun authDemo(real: Boolean, success: Boolean = true) {
        val lock = { a: Activity -> LockView(a) }
        put(act("auth", R.drawable.ic_cc_lock, Color.WHITE, if (real) "Authenticating" else "Face ID", "Looking…", null, 0xFF64D2FF.toInt(),
            accessory = { LockView(it) }, custom = { a -> IslandViews.big(a, lock(a), "Authenticating", "Look at the screen", 0xFF64D2FF.toInt(), true) }))
        island()?.expand()
        main.postDelayed({
            end("demo:auth")
            flash(act("authok", R.drawable.ic_cc_lock, if (success) 0xFF30D158.toInt() else 0xFFFF453A.toInt(), if (success) "Unlocked" else "Not Recognised", "", null,
                if (success) 0xFF30D158.toInt() else 0xFFFF453A.toInt(), accessory = { CheckView(it, success) },
                custom = { a -> IslandViews.big(a, CheckView(a, success), if (success) "Unlocked" else "Not Recognised", if (success) "Authenticated" else "Try again", 0xFF30D158.toInt(), true) }), 2500)
            island()?.expand()
        }, 1800)
    }

    private fun realAuth() {
        // A real system check (BiometricPrompt / screen lock). The island only shows the result.
        AppLock.check(act, "Island test") {
            flash(IslandActivity("authok", null, R.drawable.ic_cc_lock, 0xFF30D158.toInt(), "Authenticated", "Verified by Android", null, false,
                0xFF30D158.toInt(), accessory = { CheckView(it, true) }), 2500)
        }
    }

    private fun payment() {
        put(act("payment", R.drawable.ic_cc_lock, Color.WHITE, "Wallet", "Processing \$12.50", null, 0xFF64D2FF.toInt(), accessory = { LockView(it) }))
        main.postDelayed({
            end("demo:payment")
            flash(act("paid", R.drawable.ic_cc_lock, 0xFF30D158.toInt(), "Done", "\$12.50 — simulated payment", null, 0xFF30D158.toInt(),
                accessory = { CheckView(it, true) }, custom = { a -> IslandViews.big(a, CheckView(a, true), "Done", "\$12.50 · simulated, no money moved", 0xFF30D158.toInt(), true) }), 3000)
        }, 1800)
    }

    private fun multiple() { start("demo:music"); start("demo:timer"); start("demo:navigation") }

    fun clearAll() {
        val isl = island() ?: return
        for (id in isl.ids()) if (id.startsWith("demo:")) isl.remove(id)
        started.clear()
    }

    // ---------------------------------------------------------------------- the panel

    fun show() {
        val dialog = Dialog(act)
        dialog.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
        val col = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(18), dp(18), dp(18))
            background = GradientDrawable().apply { cornerRadius = dp(28).toFloat(); setColor(0xF2141416.toInt()) }
        }
        col.addView(TextView(act).apply { text = "Island Demo"; textSize = 22f; setTextColor(Color.WHITE); typeface = android.graphics.Typeface.DEFAULT_BOLD })
        col.addView(TextView(act).apply {
            text = "Every activity here is simulated and labelled DEMO. Tap one to start it; tap the island to open it, long-press to expand, swipe sideways to switch."
            textSize = 13f; setTextColor(0xB3FFFFFF.toInt()); setPadding(0, dp(6), 0, dp(12))
        })
        val grid = GridLayout(act).apply { columnCount = 2 }
        val items = listOf<Pair<String, () -> Unit>>(
            "Music playing" to { start("demo:music") }, "Incoming call" to { incoming() },
            "Active call" to { start("demo:call") }, "Navigation" to { start("demo:navigation") },
            "Charging 72%" to { charging() }, "Low battery 20%" to { lowBattery() },
            "Screen recording" to { start("demo:screenrec") }, "Voice recording" to { start("demo:voicerec") },
            "Timer 0:23" to { start("demo:timer") }, "Stopwatch (real)" to { StopwatchState.start(act) },
            "Heart rate" to { start("demo:heart") }, "Cycling" to { start("demo:cycling") },
            "Racing lap" to { start("demo:racing") }, "Sports score" to { start("demo:sports") },
            "Train arriving" to { start("demo:train") }, "Flight status" to { start("demo:flight") },
            "Earbuds connected" to { bluetooth() }, "Sleep Focus" to { focus() },
            "Silent switch" to { silent() }, "Face ID (demo)" to { authDemo(false) },
            "Auth failed (demo)" to { authDemo(false, success = false) }, "Real authentication" to { realAuth() },
            "Payment (demo)" to { payment() }, "Find device" to { deviceFound = false; island()?.remove("demo:findmy"); start("demo:findmy") },
            "Music + timer + nav" to { multiple() }, "Clear all demos" to { clearAll() },
        )
        for ((name, fn) in items) {
            grid.addView(TextView(act).apply {
                text = name; textSize = 14f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
                background = GradientDrawable().apply { cornerRadius = dp(16).toFloat(); setColor(0xFF2C2C2E.toInt()) }
                setOnClickListener { fn(); dialog.dismiss() }
            }, GridLayout.LayoutParams(GridLayout.spec(GridLayout.UNDEFINED), GridLayout.spec(GridLayout.UNDEFINED, 1f)).apply {
                width = 0; height = dp(48); setMargins(dp(4), dp(4), dp(4), dp(4))
            })
        }
        col.addView(grid)
        val scroll = ScrollView(act).apply { addView(col) }
        dialog.setContentView(scroll, android.view.ViewGroup.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        dialog.window?.setLayout((act.resources.displayMetrics.widthPixels * 0.92f).toInt(), WRAP_CONTENT)
        dialog.window?.setGravity(Gravity.BOTTOM)
        dialog.show()
    }
}
