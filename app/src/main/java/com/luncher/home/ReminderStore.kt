package com.luncher.home

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * Reminders with stable ids (the old list matched rows by their text and kept only 20).
 * Global data: never part of a theme, never touched by a theme switch.
 * Stored as JSON under [KEY]; migrated once from the old "ios_reminders" list, order kept.
 */
object ReminderStore {
    const val KEY = "reminders_v2"
    private const val LEGACY = "ios_reminders"
    /** Shown before anything is rejected; never dropped silently. */
    const val MAX_TITLE = 120
    const val MAX_ITEMS = 500

    data class Reminder(val id: String, val title: String, val done: Boolean, val created: Long, val doneAt: Long = 0L)

    // ------------------------------------------------------------------ pure (unit-tested)

    /** One title per non-blank line, in order. Duplicates are allowed (they can be real, separate tasks). */
    fun parseLines(text: String): List<String> = text.split('\n').map { it.trim() }.filter { it.isNotEmpty() }

    /** Lines that are too long, by position (1-based), so they can be shown before anything is saved. */
    fun tooLong(lines: List<String>): List<Int> = lines.mapIndexedNotNull { i, l -> if (l.length > MAX_TITLE) i + 1 else null }

    /** Room for this many more items (0 = full). */
    fun room(current: Int): Int = (MAX_ITEMS - current).coerceAtLeast(0)

    fun legacyParse(s: String): List<Reminder> {
        val now = System.currentTimeMillis()
        return s.split('\n').filter { it.length > 2 }.mapIndexed { i, line ->
            Reminder(UUID.randomUUID().toString(), line.substring(2), line[0] == '1', now - i)
        }
    }

    fun toJson(list: List<Reminder>): String = JSONArray().apply {
        for (r in list) put(JSONObject().put("id", r.id).put("t", r.title).put("d", r.done).put("c", r.created).put("da", r.doneAt))
    }.toString()

    fun fromJson(s: String): List<Reminder> {
        val a = JSONArray(s)
        return (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            val id = o.optString("id").ifBlank { return@mapNotNull null }
            Reminder(id, o.optString("t"), o.optBoolean("d"), o.optLong("c"), o.optLong("da"))
        }
    }

    // ------------------------------------------------------------------ storage

    private fun prefs(c: Context) = c.getSharedPreferences("luncher", Context.MODE_PRIVATE)

    @Synchronized fun all(c: Context): List<Reminder> {
        val p = prefs(c)
        val saved = p.getString(KEY, null)
        // Damaged data is never overwritten with something else: show nothing and keep the stored text.
        if (saved != null) return runCatching { fromJson(saved) }.getOrDefault(emptyList())
        // First run: move the old list over (the same three examples it showed when nothing was saved).
        val legacy = legacyParse(p.getString(LEGACY, null) ?: "0|Drink water\n0|Call back\n0|Plan tomorrow")
        p.edit().putString(KEY, toJson(legacy)).commit()
        return legacy
    }

    @Synchronized private fun write(c: Context, list: List<Reminder>): Boolean = prefs(c).edit().putString(KEY, toJson(list)).commit()

    /** Adds titles (new ones on top, in the order given). Returns how many were added. */
    @Synchronized fun add(c: Context, titles: List<String>): Int {
        val cur = all(c)
        val ok = titles.filter { it.isNotBlank() && it.length <= MAX_TITLE }.take(room(cur.size))
        if (ok.isEmpty()) return 0
        val now = System.currentTimeMillis()
        val fresh = ok.mapIndexed { i, t -> Reminder(UUID.randomUUID().toString(), t.trim(), false, now + ok.size - i) }
        return if (write(c, fresh + cur)) fresh.size else 0
    }

    @Synchronized fun setDone(c: Context, id: String, done: Boolean) =
        write(c, all(c).map { if (it.id == id) it.copy(done = done, doneAt = if (done) System.currentTimeMillis() else 0L) else it })

    @Synchronized fun rename(c: Context, id: String, title: String) {
        val t = title.trim().take(MAX_TITLE); if (t.isEmpty()) return
        write(c, all(c).map { if (it.id == id) it.copy(title = t) else it })
    }

    /** Returns the removed item and its position, for Undo. */
    @Synchronized fun remove(c: Context, id: String): Pair<Reminder, Int>? {
        val cur = all(c); val i = cur.indexOfFirst { it.id == id }; if (i < 0) return null
        write(c, cur.filterIndexed { k, _ -> k != i }); return cur[i] to i
    }

    @Synchronized fun restore(c: Context, r: Reminder, at: Int) {
        val cur = all(c).toMutableList(); if (cur.any { it.id == r.id }) return
        cur.add(at.coerceIn(0, cur.size), r); write(c, cur)
    }

    @Synchronized fun clearCompleted(c: Context): Int {
        val cur = all(c); val keep = cur.filter { !it.done }
        write(c, keep); return cur.size - keep.size
    }

    // ------------------------------------------------------------------ compatibility with older callers

    fun pairs(c: Context): MutableList<Pair<String, Boolean>> = all(c).map { it.title to it.done }.toMutableList()

    /** Older callers edit by position: same length = update in place (ids kept); otherwise rebuild in order. */
    @Synchronized fun savePairs(c: Context, items: List<Pair<String, Boolean>>) {
        val cur = all(c)
        val now = System.currentTimeMillis()
        val out = if (items.size == cur.size) cur.mapIndexed { i, r ->
            val (t, d) = items[i]; r.copy(title = t, done = d, doneAt = if (d && !r.done) now else if (!d) 0L else r.doneAt)
        } else items.mapIndexed { i, (t, d) ->
            cur.firstOrNull { it.title == t }?.copy(done = d) ?: Reminder(UUID.randomUUID().toString(), t, d, now - i)
        }
        write(c, out)
    }
}
