package com.luncher.home

/**
 * Activity Priority Manager: decides which live activity owns the main capsule, which one goes
 * to the small circular island, and which wait in the queue. Pure Kotlin (unit tested).
 *
 * Default order (iPhone-like):
 *  incoming call › urgent alerts & authentication › active call › navigation › recording ›
 *  timers › music › fitness › charging › notifications › info.
 * A short pop-up (notification, Silent switch…) briefly takes the main capsule, then the
 * previous activity returns automatically.
 */
object IslandPriority {
    val defaultOrder = listOf("incoming", "alert", "call", "navigation", "recording", "timer", "music",
        "fitness", "charging", "notification", "info")

    val names = mapOf(
        "incoming" to "Incoming calls", "alert" to "Authentication & urgent alerts", "call" to "Active calls",
        "navigation" to "Navigation", "recording" to "Screen & voice recording", "timer" to "Timers & stopwatch",
        "music" to "Music & media", "fitness" to "Fitness", "charging" to "Charging & battery",
        "notification" to "Notifications & status", "info" to "Weather, steps & info"
    )

    /**
     * A side function (the Timer shortcut, Music…) is hidden while a real activity of the same kind
     * is live, so one running timer never shows as two timer symbols. [live]: (id, isMedia).
     */
    fun shadowedBy(modeId: String, live: List<Pair<String, Boolean>>): Boolean =
        live.any { (id, media) -> categoryOf(id, media) == modeId }

    /** Which category an island activity id belongs to. */
    fun categoryOf(id: String, isMedia: Boolean): String {
        if (isMedia) return "music"
        val key = id.removePrefix("demo:")
        return when {
            key.startsWith("incoming") -> "incoming"
            key in setOf("auth", "lowbattery", "alert", "findmy", "payment") -> "alert"
            key.startsWith("ongoing:call:") || key == "call" -> "call"
            key.startsWith("ongoing:navigation:") || key.startsWith("ongoing:delivery:") || key == "navigation" -> "navigation"
            key.startsWith("ongoing:recording:") || key == "screenrec" || key == "voicerec" -> "recording"
            key == "timer" || key == "timerdone" || key == "stopwatch" || key.startsWith("ongoing:clock:") -> "timer"
            key == "music" -> "music"
            key.startsWith("ongoing:workout:") || key in setOf("heart", "cycling", "racing") -> "fitness"
            key in setOf("charging", "charged", "unplugged", "powersave") -> "charging"
            key == "info" -> "info"
            else -> "notification"
        }
    }

    /** Lower = more important. [order] is the user's order (missing categories fall back to defaults). */
    fun rank(category: String, order: List<String>): Int {
        val full = order.filter { it in defaultOrder } + defaultOrder.filter { it !in order }
        return full.indexOf(category).let { if (it < 0) full.size else it }
    }

    /**
     * Sorts activities: short pop-ups first (they return the island to the previous activity when they
     * end), then by category rank, then oldest first (stable, so nothing flickers between equals).
     */
    fun <T> sort(items: List<T>, id: (T) -> String, isMedia: (T) -> Boolean, transient: Set<String>, order: List<String>): List<T> =
        items.withIndex().sortedWith(compareBy<IndexedValue<T>>(
            { if (id(it.value) in transient) 0 else 1 },
            { rank(categoryOf(id(it.value), isMedia(it.value)), order) },
            { it.index },
        )).map { it.value }

    fun parse(s: String): List<String> = s.split(',').map { it.trim() }.filter { it in defaultOrder }.ifEmpty { defaultOrder }
}

/** Stopwatch with laps, time-based so it stays exact while the launcher is closed or the screen is off. */
object StopwatchState {
    private const val KEY = "stopwatch"
    var startAt = 0L; private set          // when the current run started (0 = paused / stopped)
    var banked = 0L; private set           // time from earlier runs
    val laps = ArrayList<Long>()
    private val listeners = LinkedHashSet<() -> Unit>()
    private val handler by lazy { android.os.Handler(android.os.Looper.getMainLooper()) }
    private val ticker = object : Runnable {
        override fun run() { emit(); if (running) handler.postDelayed(this, 1000L) }
    }

    val running get() = startAt > 0
    val active get() = running || banked > 0
    fun elapsed(now: Long = System.currentTimeMillis()) = banked + if (running) now - startAt else 0L

    fun load(ctx: android.content.Context) {
        val p = ctx.getSharedPreferences("luncher", android.content.Context.MODE_PRIVATE)
        val parts = (p.getString(KEY, "") ?: "").split('|')
        startAt = parts.getOrNull(0)?.toLongOrNull() ?: 0L
        banked = parts.getOrNull(1)?.toLongOrNull() ?: 0L
        laps.clear(); parts.getOrNull(2)?.split(',')?.mapNotNull { it.toLongOrNull() }?.let { laps.addAll(it) }
        if (running) handler.post(ticker)
    }
    private fun save(ctx: android.content.Context) = ctx.getSharedPreferences("luncher", android.content.Context.MODE_PRIVATE).edit()
        .putString(KEY, "$startAt|$banked|${laps.joinToString(",")}").apply()

    fun start(ctx: android.content.Context) { if (!running) { startAt = System.currentTimeMillis(); save(ctx); handler.post(ticker) } }
    fun pause(ctx: android.content.Context) { if (running) { banked = elapsed(); startAt = 0L; save(ctx); emit() } }
    fun lap(ctx: android.content.Context) { if (running) { laps.add(0, elapsed()); while (laps.size > 50) laps.removeAt(laps.lastIndex); save(ctx); emit() } }
    fun reset(ctx: android.content.Context) { startAt = 0L; banked = 0L; laps.clear(); save(ctx); emit() }

    fun format(ms: Long): String {
        val s = ms / 1000; val h = s / 3600; val m = (s % 3600) / 60; val sec = s % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%02d:%02d".format(m, sec)
    }

    fun add(l: () -> Unit) { listeners += l }
    fun remove(l: () -> Unit) { listeners -= l }
    private fun emit() { for (l in listeners.toList()) l() }
}
