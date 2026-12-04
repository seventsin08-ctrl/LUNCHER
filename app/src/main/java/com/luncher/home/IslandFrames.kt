package com.luncher.home

/**
 * Pure frame statistics for one kind of island animation (unit-tested): intervals between drawn
 * frames, compared with the display's own frame budget (8.3 ms at 120 Hz, 16.7 ms at 60 Hz).
 */
class FrameStats {
    var frames = 0; private set
    var late = 0; private set
    var longestNs = 0L; private set
    var runs = 0; private set

    /** A frame is "on time" if it came within 1.5 budgets (one display refresh plus scheduling slack). */
    fun add(intervalNs: Long, budgetNs: Long) {
        frames++
        if (intervalNs > budgetNs * 3 / 2) late++
        if (intervalNs > longestNs) longestNs = intervalNs
    }
    fun run() { runs++ }
    fun onTimePct(): Int = if (frames == 0) 100 else ((frames - late) * 100L / frames).toInt()
    fun longestMs(): Float = longestNs / 1e6f
}

/**
 * Settings › Dynamic Island › Smoothness Check. While on, every island animation (open, close,
 * split, merge, switch, swipe) records the real time between frames on this phone, so smoothness is
 * measured, not guessed. Nothing is recorded or kept while it's off; results live only in memory.
 */
object IslandFrames {
    @Volatile var on = false
    private val stats = linkedMapOf<String, FrameStats>()
    private var label: String? = null
    private var until = 0L
    private var last = 0L
    private var budgetNs = 16_666_667L
    private var looping = false

    private val cb = object : android.view.Choreographer.FrameCallback {
        override fun doFrame(ns: Long) {
            val l = label
            if (l == null || ns > until) { looping = false; label = null; last = 0L; return }
            if (last != 0L) synchronized(stats) { stats.getOrPut(l) { FrameStats() }.add(ns - last, budgetNs) }
            last = ns
            android.view.Choreographer.getInstance().postFrameCallback(this)
        }
    }

    /** Record frames for [ms] milliseconds under [name] (main thread). */
    fun watch(name: String, ms: Long, refreshHz: Float) {
        if (!on) return
        budgetNs = (1e9 / refreshHz.coerceIn(30f, 240f)).toLong()
        if (label != name) last = 0L
        label = name
        until = System.nanoTime() + ms * 1_000_000L
        synchronized(stats) { stats.getOrPut(name) { FrameStats() }.run() }
        if (!looping) { looping = true; android.view.Choreographer.getInstance().postFrameCallback(cb) }
    }

    fun report(): String = synchronized(stats) {
        if (stats.isEmpty()) return "Nothing recorded yet. Turn on Smoothness Check, use the island (open, close, swipe, play music with a timer so it splits), then come back."
        val hz = (1e9 / budgetNs).toInt()
        "Display: about $hz Hz (one frame = ${"%.1f".format(budgetNs / 1e6)} ms)\n\n" +
            stats.entries.joinToString("\n") { (k, s) ->
                "$k: ${s.onTimePct()}% of ${s.frames} frames on time · longest ${"%.0f".format(s.longestMs())} ms · ${s.runs}×"
            }
    }

    fun reset() = synchronized(stats) { stats.clear() }
}
