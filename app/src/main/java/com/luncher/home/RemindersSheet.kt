package com.luncher.home

import android.app.Activity
import android.app.Dialog
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.dynamicanimation.animation.DynamicAnimation
import androidx.dynamicanimation.animation.SpringAnimation
import androidx.dynamicanimation.animation.SpringForce
import kotlin.math.roundToInt

/**
 * Reminders as one clear bottom sheet: the Home Screen is dimmed (and blurred where Android supports it)
 * and can't be touched while it's open; a solid charcoal sheet with a grabber, title and a quiet "open"
 * badge; 48 dp rows (icon + text, not colour alone); a collapsible Completed section; Undo after
 * completing or deleting; and an obvious New Reminder button that opens an inline composer.
 *
 * Composer: Enter saves one row and keeps focus for the next. Pasting several lines shows a preview
 * ("3 reminders will be added") and adds them in one step. Too-long lines are pointed out before
 * anything is saved — nothing is merged or dropped silently. Closing with unsaved text asks first.
 */
class RemindersSheet(private val act: Activity, private val onChanged: () -> Unit) {
    private val accent = 0xFFE5C8F0.toInt()
    private val sheetColor = 0xFF242226.toInt()
    private fun dp(v: Int) = (v * act.resources.displayMetrics.density).roundToInt()
    private fun ms(v: Long) = (v * Motion.scale).toLong()

    private lateinit var dialog: Dialog
    private lateinit var sheet: LinearLayout
    private lateinit var rows: LinearLayout
    private lateinit var badge: TextView
    private lateinit var composer: LinearLayout
    private lateinit var input: EditText
    private lateinit var preview: TextView
    private lateinit var addBtn: TextView
    private lateinit var undoBar: LinearLayout
    private var showCompleted = false
    private var undo: (() -> Unit)? = null

    fun show(startComposing: Boolean = false) {
        dialog = Dialog(act, android.R.style.Theme_Translucent_NoTitleBar)
        val root = FrameLayout(act).apply {
            setBackgroundColor(0x99000000.toInt())
            isClickable = true
            setOnClickListener { close() }                       // tap the dimmed area to close
        }
        sheet = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                cornerRadii = floatArrayOf(dp(28).toFloat(), dp(28).toFloat(), dp(28).toFloat(), dp(28).toFloat(), 0f, 0f, 0f, 0f)
                setColor(sheetColor); setStroke(1, 0x1FFFFFFF)
            }
            isClickable = true                                   // touches on the sheet never reach the dim
            setPadding(dp(20), dp(8), dp(20), dp(16))
        }
        // Grabber + header (drag down to close).
        val grab = View(act).apply { background = GradientDrawable().apply { cornerRadius = dp(3).toFloat(); setColor(0x66FFFFFF) } }
        val grabWrap = FrameLayout(act).apply { minimumHeight = dp(24); contentDescription = "Close reminders"; setOnClickListener { close() } }
        grabWrap.addView(grab, FrameLayout.LayoutParams(dp(40), dp(5), Gravity.CENTER))
        sheet.addView(grabWrap, LinearLayout.LayoutParams(MATCH_PARENT, dp(24)))
        val head = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        head.addView(TextView(act).apply {
            text = "Reminders"; setTextColor(Color.WHITE); textSize = 30f
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            isFocusable = true; accessibilityHeading()
        }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        badge = TextView(act).apply {
            setTextColor(0xCCFFFFFF.toInt()); textSize = 13f
            setPadding(dp(10), dp(4), dp(10), dp(4))
            background = GradientDrawable().apply { cornerRadius = dp(12).toFloat(); setColor(0x22FFFFFF) }
        }
        head.addView(badge)
        sheet.addView(head)
        dragToClose(grabWrap); dragToClose(head)

        rows = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(act).apply { isFillViewport = false; addView(rows) }
        val maxH = (act.resources.displayMetrics.heightPixels * 0.5f).toInt()
        sheet.addView(object : FrameLayout(act) {
            override fun onMeasure(w: Int, h: Int) = super.onMeasure(w, MeasureSpec.makeMeasureSpec(maxH, MeasureSpec.AT_MOST))
        }.apply { addView(scroll) }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(8) })

        // Undo (after completing / deleting)
        undoBar = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; visibility = View.GONE
            setPadding(dp(14), 0, dp(6), 0); minimumHeight = dp(48)
            background = GradientDrawable().apply { cornerRadius = dp(14).toFloat(); setColor(0xFF3A3840.toInt()) }
        }
        sheet.addView(undoBar, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(8) })

        buildComposer()
        sheet.addView(composer, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(8) })

        addBtn = TextView(act).apply {
            text = "+  New Reminder"; setTextColor(0xFF1C1C1E.toInt()); textSize = 16f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD); gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(18), 0, dp(18), 0); minHeight = dp(52)
            background = GradientDrawable().apply { cornerRadius = dp(16).toFloat(); setColor(accent) }
            setOnClickListener { openComposer() }
        }
        sheet.addView(addBtn, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(12) })

        root.addView(sheet, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.BOTTOM))
        dialog.setContentView(root)
        dialog.setOnKeyListener { _, code, e ->
            if (code == android.view.KeyEvent.KEYCODE_BACK && e.action == android.view.KeyEvent.ACTION_UP) { close(); true } else false
        }
        dialog.window?.apply {
            setLayout(MATCH_PARENT, MATCH_PARENT)
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
            // One bounded blur behind the sheet where Android supports it (12+); otherwise the dim alone.
            if (android.os.Build.VERSION.SDK_INT >= 31 && Settings(act).glass) runCatching {
                addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND); attributes = attributes.apply { blurBehindRadius = dp(18) }
            }
        }
        render()
        dialog.show()
        // Gesture-linked entry: the sheet rises with a spring; the dim fades in.
        if (Motion.scale > 0f) {
            root.alpha = 0f; root.animate().alpha(1f).setDuration(ms(180)).start()
            sheet.translationY = dp(420).toFloat()
            spring(0f)
        }
        if (startComposing) sheet.post { openComposer() }
    }

    private fun View.accessibilityHeading() { if (android.os.Build.VERSION.SDK_INT >= 28) isAccessibilityHeading = true }

    private fun spring(to: Float, v: Float = 0f, end: (() -> Unit)? = null) {
        SpringAnimation(sheet, DynamicAnimation.TRANSLATION_Y, to).apply {
            spring = SpringForce(to).apply { dampingRatio = 0.86f; stiffness = (520f / (Motion.scale * Motion.scale).coerceAtLeast(0.05f)).coerceIn(50f, 5000f) }
            setStartVelocity(v)
            if (end != null) addEndListener { _, c, _, _ -> if (!c) end() }
            start()
        }
    }

    private fun dragToClose(v: View) {
        var downY = 0f; var dragging = false
        var vt: android.view.VelocityTracker? = null
        v.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { downY = e.rawY; dragging = false; vt = android.view.VelocityTracker.obtain(); vt?.addMovement(e) }
                MotionEvent.ACTION_MOVE -> {
                    vt?.addMovement(e)
                    val dy = e.rawY - downY
                    if (!dragging && dy > dp(8)) dragging = true
                    if (dragging) sheet.translationY = dy.coerceAtLeast(0f)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    vt?.addMovement(e); vt?.computeCurrentVelocity(1000)
                    val vy = vt?.yVelocity ?: 0f; vt?.recycle(); vt = null
                    if (dragging) {
                        if (sheet.translationY > sheet.height * 0.3f || vy > dp(900)) close(vy) else spring(0f, vy)
                        return@setOnTouchListener true
                    }
                    return@setOnTouchListener false
                }
            }
            dragging
        }
    }

    // ------------------------------------------------------------------ list

    private fun render() {
        val all = ReminderStore.all(act)
        val open = all.filter { !it.done }
        val done = all.filter { it.done }
        badge.text = if (open.isEmpty()) "All done" else "${open.size} open"
        badge.contentDescription = "${open.size} open reminders"
        rows.removeAllViews()
        if (all.isEmpty()) {
            rows.addView(TextView(act).apply {
                text = "No reminders yet"; setTextColor(0xB3FFFFFF.toInt()); textSize = 15f
                gravity = Gravity.CENTER_VERTICAL; minHeight = dp(48)
            })
            rows.addView(TextView(act).apply {
                text = "Add first reminder"; setTextColor(accent); textSize = 15f; gravity = Gravity.CENTER_VERTICAL; minHeight = dp(48)
                setOnClickListener { openComposer() }
            })
        }
        for (r in open) rows.addView(row(r))
        if (done.isNotEmpty()) {
            rows.addView(TextView(act).apply {
                text = (if (showCompleted) "▾  " else "▸  ") + "Completed (${done.size})"
                setTextColor(0xCCFFFFFF.toInt()); textSize = 14f; gravity = Gravity.CENTER_VERTICAL; minHeight = dp(48)
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                contentDescription = "Completed, ${done.size}. " + if (showCompleted) "Expanded" else "Collapsed"
                setOnClickListener { showCompleted = !showCompleted; render() }
            })
            if (showCompleted) {
                for (r in done) rows.addView(row(r))
                rows.addView(TextView(act).apply {
                    text = "Clear Completed…"; setTextColor(0xFFFF6961.toInt()); textSize = 14f; gravity = Gravity.CENTER_VERTICAL; minHeight = dp(48)
                    setOnClickListener {
                        android.app.AlertDialog.Builder(act, R.style.Theme_Luncher_Dialog)
                            .setTitle("Clear ${done.size} completed?").setMessage("They'll be deleted. This can't be undone.")
                            .setPositiveButton("Clear") { _, _ -> ReminderStore.clearCompleted(act); changed() }
                            .setNegativeButton("Cancel", null).show()
                    }
                })
            }
        }
    }

    private fun row(r: ReminderStore.Reminder): View {
        val row = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; minimumHeight = dp(48) }
        val circle = TextView(act).apply {
            gravity = Gravity.CENTER; textSize = 13f; setTextColor(Color.BLACK)
            text = if (r.done) "✓" else ""
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL
                if (r.done) setColor(accent) else setStroke(dp(2), 0xCCFFFFFF.toInt()) }
            contentDescription = if (r.done) "Mark ${r.title} as not done" else "Complete ${r.title}"
        }
        val hit = FrameLayout(act).apply {
            minimumWidth = dp(48); minimumHeight = dp(48)
            addView(circle, FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER))
            setOnClickListener { v ->
                v.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
                ReminderStore.setDone(act, r.id, !r.done)
                offerUndo(if (r.done) "Marked not done" else "Completed “${r.title.take(24)}”") { ReminderStore.setDone(act, r.id, r.done) }
                changed()
            }
        }
        row.addView(hit, LinearLayout.LayoutParams(dp(48), dp(48)))
        val label = TextView(act).apply {
            text = r.title; textSize = 16f; maxLines = 3
            setTextColor(if (r.done) 0x99FFFFFF.toInt() else Color.WHITE)
            if (r.done) paintFlags = paintFlags or Paint.STRIKE_THRU_TEXT_FLAG
            gravity = Gravity.CENTER_VERTICAL; minHeight = dp(48)
            setOnClickListener { edit(r) }
            contentDescription = r.title + (if (r.done) ", completed" else "") + ". Double-tap to edit"
        }
        row.addView(label, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginStart = dp(4) })
        return row
    }

    private fun edit(r: ReminderStore.Reminder) {
        val e = EditText(act).apply {
            setText(r.title); setSelection(text.length); setTextColor(Color.WHITE); textSize = 17f
            filters = arrayOf(android.text.InputFilter.LengthFilter(ReminderStore.MAX_TITLE))
        }
        android.app.AlertDialog.Builder(act, R.style.Theme_Luncher_Dialog).setTitle("Edit Reminder")
            .setView(FrameLayout(act).apply { setPadding(dp(20), dp(8), dp(20), 0); addView(e) })
            .setPositiveButton("Save") { _, _ -> ReminderStore.rename(act, r.id, e.text.toString()); changed() }
            .setNeutralButton("Delete") { _, _ ->
                val removed = ReminderStore.remove(act, r.id)
                if (removed != null) offerUndo("Deleted “${r.title.take(24)}”") { ReminderStore.restore(act, removed.first, removed.second) }
                changed()
            }
            .setNegativeButton("Cancel", null).show()
    }

    private fun offerUndo(msg: String, fn: () -> Unit) {
        undo = fn
        undoBar.removeAllViews()
        undoBar.addView(TextView(act).apply { text = msg; setTextColor(Color.WHITE); textSize = 14f; maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        undoBar.addView(TextView(act).apply {
            text = "Undo"; setTextColor(accent); textSize = 15f; typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            gravity = Gravity.CENTER; minWidth = dp(64); minHeight = dp(48)
            setOnClickListener { undo?.invoke(); undo = null; undoBar.visibility = View.GONE; changed() }
        })
        undoBar.visibility = View.VISIBLE
        undoBar.announceForAccessibility("$msg. Undo available")
        undoBar.removeCallbacks(hideUndo); undoBar.postDelayed(hideUndo, 5000)
    }
    private val hideUndo = Runnable { undo = null; if (::undoBar.isInitialized) undoBar.visibility = View.GONE }

    private fun changed() { render(); onChanged() }

    // ------------------------------------------------------------------ composer

    private fun buildComposer() {
        composer = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL; visibility = View.GONE
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = GradientDrawable().apply { cornerRadius = dp(16).toFloat(); setColor(0xFF2F2C33.toInt()) }
        }
        input = EditText(act).apply {
            hint = "New reminder (one per line to add several)"; setHintTextColor(0x80FFFFFF.toInt())
            setTextColor(Color.WHITE); textSize = 17f; background = null; minHeight = dp(48)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            imeOptions = EditorInfo.IME_ACTION_DONE
            maxLines = 6
        }
        // Enter on the keyboard = save this one and stay for the next (pasted multi-line text is kept as a batch).
        input.setOnEditorActionListener { _, id, _ -> if (id == EditorInfo.IME_ACTION_DONE) { commit(keepOpen = true); true } else false }
        input.setOnKeyListener { _, code, e ->
            if (code == android.view.KeyEvent.KEYCODE_ENTER && e.action == android.view.KeyEvent.ACTION_DOWN && !e.isShiftPressed) { commit(keepOpen = true); true } else false
        }
        preview = TextView(act).apply { setTextColor(0xB3FFFFFF.toInt()); textSize = 13f; visibility = View.GONE }
        val buttons = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.END or Gravity.CENTER_VERTICAL }
        buttons.addView(TextView(act).apply {
            text = "Done"; setTextColor(0xCCFFFFFF.toInt()); textSize = 15f; gravity = Gravity.CENTER; minWidth = dp(64); minHeight = dp(48)
            setOnClickListener { finishComposing() }
        })
        buttons.addView(TextView(act).apply {
            text = "Add"; setTextColor(0xFF1C1C1E.toInt()); textSize = 15f; gravity = Gravity.CENTER; minWidth = dp(72); minHeight = dp(44)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            background = GradientDrawable().apply { cornerRadius = dp(22).toFloat(); setColor(accent) }
            setOnClickListener { commit(keepOpen = true) }
        }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginStart = dp(8) })
        input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                // A typed Enter (one new line character) saves; pasted multi-line text stays as a batch to review.
                if (s != null && count == 1 && start < s.length && s[start] == '\n') input.post { commit(keepOpen = true) }
            }
            override fun afterTextChanged(s: Editable?) { updatePreview() }
        })
        composer.addView(input, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        composer.addView(preview)
        composer.addView(buttons, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
    }

    private fun updatePreview() {
        val lines = ReminderStore.parseLines(input.text.toString())
        val long = ReminderStore.tooLong(lines)
        val room = ReminderStore.room(ReminderStore.all(act).size)
        preview.visibility = if (lines.size > 1 || long.isNotEmpty() || lines.size > room) View.VISIBLE else View.GONE
        preview.text = when {
            long.isNotEmpty() -> "Line ${long.joinToString(", ")} is longer than ${ReminderStore.MAX_TITLE} characters — shorten it to add."
            lines.size > room -> "Only $room more fit (limit ${ReminderStore.MAX_ITEMS}). Remove some lines or clear completed first."
            else -> "${lines.size} reminders will be added: " + lines.take(3).joinToString(" · ") { it.take(20) } + if (lines.size > 3) " …" else ""
        }
        preview.setTextColor(if (long.isNotEmpty() || lines.size > room) 0xFFFF9F0A.toInt() else 0xB3FFFFFF.toInt())
    }

    private fun openComposer() {
        addBtn.visibility = View.GONE
        composer.visibility = View.VISIBLE
        input.requestFocus()
        input.post { act.getSystemService(InputMethodManager::class.java)?.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT) }
    }

    /** Saves valid text. Returns false (and keeps the text) if anything would be rejected. */
    private fun commit(keepOpen: Boolean): Boolean {
        val lines = ReminderStore.parseLines(input.text.toString())
        if (lines.isEmpty()) { if (!keepOpen) finishComposing(); return true }
        if (ReminderStore.tooLong(lines).isNotEmpty() || lines.size > ReminderStore.room(ReminderStore.all(act).size)) {
            updatePreview(); input.performHapticFeedback(HapticFeedbackConstants.REJECT); return false
        }
        val n = ReminderStore.add(act, lines)
        if (n != lines.size) { preview.visibility = View.VISIBLE; preview.text = "Couldn't save — your text is still here."; return false }
        input.setText("")
        input.announceForAccessibility(if (n == 1) "Reminder added" else "$n reminders added")
        changed()
        if (keepOpen) input.requestFocus()
        return true
    }

    private fun finishComposing() {
        if (input.text.isNotBlank() && !commit(keepOpen = false)) return
        act.getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(input.windowToken, 0)
        composer.visibility = View.GONE
        addBtn.visibility = View.VISIBLE
    }

    private fun close(velocity: Float = 0f) {
        if (::input.isInitialized && composer.visibility == View.VISIBLE && input.text.isNotBlank()) {
            spring(0f)
            android.app.AlertDialog.Builder(act, R.style.Theme_Luncher_Dialog)
                .setTitle("Discard this reminder?").setMessage("What you typed hasn't been added yet.")
                .setPositiveButton("Keep Editing", null)
                .setNegativeButton("Discard") { _, _ -> input.setText(""); close() }
                .show()
            return
        }
        act.getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(sheet.windowToken, 0)
        if (Motion.scale <= 0f) { dialog.dismiss(); return }
        spring(sheet.height.toFloat().coerceAtLeast(dp(400).toFloat()), velocity.coerceAtLeast(0f)) { runCatching { dialog.dismiss() } }
        (sheet.parent as? View)?.animate()?.alpha(0f)?.setDuration(ms(200))?.start()
    }
}
