package com.luncher.home

import android.annotation.SuppressLint
import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlin.math.hypot

private fun Context.dpx(v: Int) = (v * resources.displayMetrics.density).toInt()
private fun Context.dpf(v: Float) = v * resources.displayMetrics.density

/** 3×3 Vault pattern pad (the launcher's own input; nodes 1..9 row-major). */
@SuppressLint("ViewConstructor")
class VaultPatternView(ctx: Context) : View(ctx) {
    var onDone: (List<Int>) -> Unit = {}
    private val nodes = ArrayList<Int>()
    private var fx = 0f; private var fy = 0f
    private var error = false
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = 0x55FFFFFF }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; color = 0xCCFFFFFF.toInt() }

    init {
        contentDescription = "Vault pattern: draw through at least 6 dots"
        ring.strokeWidth = ctx.dpf(1.2f); line.strokeWidth = ctx.dpf(3f)
    }

    private fun cx(n: Int) = width * (0.5f + ((n - 1) % 3 - 1) * 0.32f)
    private fun cy(n: Int) = height * (0.5f + ((n - 1) / 3 - 1) * 0.32f)

    fun clear() { nodes.clear(); error = false; invalidate() }
    fun showError() { error = true; invalidate(); postDelayed({ clear() }, 600) }

    override fun onMeasure(w: Int, h: Int) {
        val s = minOf(MeasureSpec.getSize(w), context.dpx(280))
        setMeasuredDimension(s, s)
    }

    override fun onDraw(c: Canvas) {
        val r = width * 0.035f
        line.color = if (error) 0xCCFF453A.toInt() else 0xCCFFFFFF.toInt()
        for (i in 1 until nodes.size) c.drawLine(cx(nodes[i - 1]), cy(nodes[i - 1]), cx(nodes[i]), cy(nodes[i]), line)
        if (nodes.isNotEmpty() && isEnabled && !error && pressed) c.drawLine(cx(nodes.last()), cy(nodes.last()), fx, fy, line)
        for (n in 1..9) {
            val on = n in nodes
            dot.color = if (on) (if (error) 0xFFFF453A.toInt() else Color.WHITE) else 0x99FFFFFF.toInt()
            c.drawCircle(cx(n), cy(n), if (on) r * 1.35f else r, dot)
            if (on) c.drawCircle(cx(n), cy(n), r * 3f, ring)
        }
    }

    private var pressed = false
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (!isEnabled || error) return true
        fx = e.x; fy = e.y
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { parent?.requestDisallowInterceptTouchEvent(true); nodes.clear(); pressed = true; hit() }
            MotionEvent.ACTION_MOVE -> hit()
            MotionEvent.ACTION_UP -> {
                pressed = false
                val got = ArrayList(nodes)
                if (got.isNotEmpty()) onDone(got)
            }
            MotionEvent.ACTION_CANCEL -> { pressed = false; clear() }
        }
        invalidate()
        return true
    }

    private fun hit() {
        val rad = width * 0.12f
        for (n in 1..9) if (n !in nodes && hypot(fx - cx(n), fy - cy(n)) < rad) {
            nodes += n
            performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        }
    }
}

/**
 * The independent Vault credential input: own numeric keypad (no system keyboard), passphrase field
 * (no suggestions, no autofill, no personalised learning) or the 3×3 pattern. Produces canonical bytes
 * that the caller verifies; nothing is stored here and the buffers are cleared after each submit.
 */
@SuppressLint("ViewConstructor")
class VaultEntryView(ctx: Context, val kind: VaultSecretKind) : LinearLayout(ctx) {
    /** Canonical secret bytes (caller owns and must zero them) or a pattern node list's bytes. */
    var onSubmit: (ByteArray, raw: Any) -> Unit = { _, _ -> }
    private val digits = CharArray(VaultPolicy.MAX_PIN)
    private var len = 0
    private val dots = TextView(ctx)
    private var pass: EditText? = null
    private var pattern: VaultPatternView? = null
    private val keys = ArrayList<View>()

    init {
        orientation = VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
        when (kind) {
            VaultSecretKind.PIN -> buildPin()
            VaultSecretKind.PASSPHRASE -> buildPass()
            VaultSecretKind.PATTERN -> pattern = VaultPatternView(ctx).also { p ->
                p.onDone = { n -> onSubmit(VaultPolicy.canonicalPattern(n), n) }
                addView(p, LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
            }
        }
    }

    private fun buildPin() {
        val ctx = context
        dots.apply { setTextColor(Color.WHITE); textSize = 22f; letterSpacing = 0.3f; gravity = Gravity.CENTER; minHeight = ctx.dpx(34)
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES }
        addView(dots, LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        paintDots()
        val grid = LinearLayout(ctx).apply { orientation = VERTICAL }
        val rows = listOf(listOf("1", "2", "3"), listOf("4", "5", "6"), listOf("7", "8", "9"), listOf("⌫", "0", "OK"))
        for (row in rows) {
            val r = LinearLayout(ctx).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER }
            for (k in row) {
                val b = TextView(ctx).apply {
                    text = k; gravity = Gravity.CENTER; setTextColor(Color.WHITE)
                    textSize = if (k.length == 1 && k[0].isDigit()) 26f else 17f
                    typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
                    background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(if (k[0].isDigit()) 0x22FFFFFF else 0x00000000) }
                    contentDescription = when (k) { "⌫" -> "Delete"; "OK" -> "Enter"; else -> k }
                    setOnClickListener { press(k) }
                }
                keys += b
                r.addView(b, LayoutParams(ctx.dpx(68), ctx.dpx(68)).apply { setMargins(ctx.dpx(10), ctx.dpx(5), ctx.dpx(10), ctx.dpx(5)) })
            }
            grid.addView(r)
        }
        addView(grid, LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = ctx.dpx(10) })
    }

    private fun press(k: String) {
        if (!isEnabled) return
        performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        when (k) {
            "⌫" -> if (len > 0) { len--; digits[len] = ' ' }
            "OK" -> submitPin()
            else -> if (len < digits.size) digits[len++] = k[0]
        }
        paintDots()
    }

    private fun submitPin() {
        if (len == 0) return
        val prefix = "pin:".toByteArray()
        val out = ByteArray(prefix.size + len)
        System.arraycopy(prefix, 0, out, 0, prefix.size)
        for (i in 0 until len) out[prefix.size + i] = digits[i].code.toByte()
        val raw = String(digits, 0, len)          // only for enrollment policy checks; not stored
        clear()
        onSubmit(out, raw)
    }

    private fun paintDots() {
        dots.text = if (len == 0) "· · · · · ·" else "●".repeat(len)
        dots.contentDescription = "$len digits entered"
    }

    private fun buildPass() {
        val ctx = context
        val e = EditText(ctx).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            if (android.os.Build.VERSION.SDK_INT >= 26) importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
            setTextColor(Color.WHITE); setHintTextColor(0x66FFFFFF); hint = "Vault passphrase"; textSize = 18f
            gravity = Gravity.CENTER; isSingleLine = true; isLongClickable = false; setTextIsSelectable(false)
            background = GradientDrawable().apply { cornerRadius = ctx.dpf(14f); setStroke(maxOf(1, ctx.dpx(1)), 0x66FFFFFF) }
            setPadding(ctx.dpx(14), ctx.dpx(12), ctx.dpx(14), ctx.dpx(12))
            setOnEditorActionListener { _, a, ev -> if (a == EditorInfo.IME_ACTION_DONE || ev?.keyCode == KeyEvent.KEYCODE_ENTER) { submitPass(); true } else false }
        }
        pass = e
        addView(e, LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        val ok = TextView(ctx).apply {
            text = "Continue"; setTextColor(Color.BLACK); textSize = 16f; gravity = Gravity.CENTER
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            background = GradientDrawable().apply { cornerRadius = ctx.dpf(24f); setColor(Color.WHITE) }
            setOnClickListener { submitPass() }
        }
        keys += ok
        addView(ok, LayoutParams(MATCH_PARENT, ctx.dpx(48)).apply { topMargin = ctx.dpx(12) })
    }

    private fun submitPass() {
        val e = pass ?: return
        if (!isEnabled || e.text.isEmpty()) return
        val raw = e.text.toString()
        val bytes = VaultPolicy.canonicalPassphrase(raw)
        e.text.clear()
        onSubmit(bytes, raw)
    }

    fun focusInput() { pass?.requestFocus() }
    fun clear() { digits.fill(' '); len = 0; paintDots(); pass?.text?.clear(); pattern?.clear() }

    override fun setEnabled(enabled: Boolean) {
        super.setEnabled(enabled)
        keys.forEach { it.isEnabled = enabled; it.alpha = if (enabled) 1f else 0.35f }
        pass?.isEnabled = enabled; pattern?.isEnabled = enabled
        alpha = if (enabled) 1f else 0.6f
    }

    /** Wrong code: a short shake (≈180 ms); the challenge stays. */
    fun shake() {
        pattern?.showError()
        if (Motion.scale <= 0f) return
        val d = context.dpf(10f)
        animate().cancel()
        translationX = 0f
        animate().translationX(d).setDuration(36).withEndAction {
            animate().translationX(-d).setDuration(54).withEndAction {
                animate().translationX(d * 0.5f).setDuration(45).withEndAction {
                    animate().translationX(0f).setDuration(45).start()
                }.start()
            }.start()
        }.start()
    }
}

/**
 * The ODIN'S VAULT gate screen (near-black, numeric orb, "Enter Vault code").
 *  GATE  — Home's gate after an Android lock / restart: passes the pending challenge.
 *  CHECK — re-enter the Vault code before a sensitive change (doesn't touch the challenge).
 *  TEST  — Settings › Test Vault: checks the code, changes nothing.
 * The orb/motion never decides anything: only [VaultGate]'s verification result does.
 */
@SuppressLint("ViewConstructor")
class VaultGateView(private val act: Activity, private val mode: Mode, private val title: String? = null) : FrameLayout(act) {
    enum class Mode { GATE, CHECK, TEST }

    var onPassed: () -> Unit = {}
    var onCancel: (() -> Unit)? = null
    /** GATE only: "Pin this screen" (Android asks "Pin app?"). */
    var onPin: (() -> Unit)? = null

    private val settings = Settings(act)
    private val orb = VaultOrbView(act).apply { animate = settings.vaultOrbAnim }

    /** Decoration only: where the orb is on screen and its loop time, so the "Vault opened" finale can
     *  continue it over Home. Null when the finale is off or the orb isn't the glass style. */
    fun finaleOrb(): FloatArray? {
        if (!settings.vaultFinale || !orb.glass || !orb.isShown) return null
        val o = orb.screenOrb(); return floatArrayOf(o[0], o[1], o[2], orb.loopT)
    }
    private val heading = TextView(act)
    private val sub = TextView(act)
    private val status = TextView(act)
    private val col = LinearLayout(act)
    private var entry: VaultEntryView? = null
    private var shownFor: String? = VaultGate.pendingId(act)
    private var busy = false
    private var recoveryMode = false
    private val links = LinearLayout(act)

    init {
        setBackgroundColor(0xFF050506.toInt())
        isClickable = true; isFocusable = true           // nothing underneath receives touches
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
        val sv = ScrollView(act).apply { isFillViewport = true; isVerticalScrollBarEnabled = false }
        col.orientation = LinearLayout.VERTICAL; col.gravity = Gravity.CENTER_HORIZONTAL
        col.setPadding(act.dpx(24), act.dpx(44), act.dpx(24), act.dpx(24))
        sv.addView(col, LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        addView(sv, LayoutParams(MATCH_PARENT, MATCH_PARENT))

        col.addView(TextView(act).apply {
            text = "ODIN'S VAULT"; setTextColor(0x99FFFFFF.toInt()); textSize = 12f; letterSpacing = 0.22f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        })
        val dm = act.resources.displayMetrics
        val size = minOf((dm.widthPixels * 0.42f).toInt(), (dm.heightPixels * 0.22f).toInt())
        col.addView(orb, LinearLayout.LayoutParams(size, size).apply { topMargin = act.dpx(18) })
        heading.apply { setTextColor(Color.WHITE); textSize = 26f; gravity = Gravity.CENTER; typeface = Typeface.create("sans-serif-light", Typeface.NORMAL) }
        col.addView(heading, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = act.dpx(16) })
        sub.apply { setTextColor(0x99FFFFFF.toInt()); textSize = 13f; gravity = Gravity.CENTER }
        col.addView(sub, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = act.dpx(6) })
        status.apply { setTextColor(0xFFFF9F0A.toInt()); textSize = 13f; gravity = Gravity.CENTER; minHeight = act.dpx(20)
            accessibilityLiveRegion = ACCESSIBILITY_LIVE_REGION_POLITE }
        links.orientation = LinearLayout.VERTICAL; links.gravity = Gravity.CENTER_HORIZONTAL
        build()
    }

    private fun link(text: String, onClick: () -> Unit) = TextView(act).apply {
        this.text = text; setTextColor(0xCCFFFFFF.toInt()); textSize = 15f; gravity = Gravity.CENTER
        minHeight = act.dpx(48); setPadding(act.dpx(12), 0, act.dpx(12), 0)
        setOnClickListener { if (!busy) onClick() }
    }

    private fun build() {
        // Remove previous entry/status/links (keep label, orb, heading, sub).
        while (col.childCount > 4) col.removeViewAt(4)
        links.removeAllViews()
        val rs = VaultGate.recordState(act)
        val rec = VaultGate.record(act)
        if (rs != VaultRecordState.OK || rec == null) {
            heading.text = "Vault credential unavailable"
            sub.text = "The Vault's stored credential is missing or damaged, so it can't be checked. " +
                "Nothing is unlocked. To reset, open Android Settings › Apps › Apple Launcher › Storage › Clear storage " +
                "(this removes the Vault and the launcher's own settings), or choose another Home app."
            col.addView(status)
            onCancel?.let { c -> links.addView(link("Close") { c() }); col.addView(links) }
            return
        }
        if (recoveryMode) { buildRecovery(); return }
        heading.text = when (mode) { Mode.GATE -> "Enter Vault code"; Mode.CHECK -> title ?: "Confirm with Vault code"; Mode.TEST -> "Test your Vault code" }
        sub.text = when (rec.kind) {
            VaultSecretKind.PIN -> "Your separate Vault passcode — not your phone's screen lock"
            VaultSecretKind.PASSPHRASE -> "Your separate Vault passphrase — not your phone's screen lock"
            VaultSecretKind.PATTERN -> "Draw your separate Vault pattern — not your phone's screen lock"
        }
        val e = VaultEntryView(act, rec.kind)
        e.onSubmit = { bytes, _ -> submit(bytes) }
        entry = e
        col.addView(e, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = act.dpx(18) })
        col.addView(status, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = act.dpx(8) })
        if (mode == Mode.GATE && VaultGate.bioEnabled(act) && VaultGate.bioSupported(act)) links.addView(link("Use biometrics") { bio() })
        if (mode == Mode.GATE && settings.vaultPinGate && !pinned()) links.addView(link("Pin this screen") { onPin?.invoke() })
        if (mode == Mode.GATE) links.addView(link("Forgot Vault code? Use recovery code") { recoveryMode = true; status.text = ""; build() })
        onCancel?.let { c -> links.addView(link("Cancel") { c() }) }
        col.addView(links, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = act.dpx(6) })
        if (VaultGate.bioInvalidated) status.text = "Biometrics changed on this phone — enter your Vault code, then turn biometrics on again in Vault settings."
        cooldownTick()
        e.focusInput()
    }

    private fun buildRecovery() {
        heading.text = "Recovery code"
        sub.text = "Enter the 20-character recovery code you saved when you set up the Vault."
        val f = EditText(act).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or
                InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
            if (android.os.Build.VERSION.SDK_INT >= 26) importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
            setTextColor(Color.WHITE); setHintTextColor(0x55FFFFFF); hint = "XXXX-XXXX-XXXX-XXXX-XXXX"; textSize = 17f
            typeface = Typeface.MONOSPACE; gravity = Gravity.CENTER; isSingleLine = true
            background = GradientDrawable().apply { cornerRadius = act.dpf(14f); setStroke(maxOf(1, act.dpx(1)), 0x66FFFFFF) }
            setPadding(act.dpx(12), act.dpx(12), act.dpx(12), act.dpx(12))
        }
        col.addView(f, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = act.dpx(18) })
        val go = TextView(act).apply {
            text = "Unlock with recovery code"; setTextColor(Color.BLACK); textSize = 16f; gravity = Gravity.CENTER
            background = GradientDrawable().apply { cornerRadius = act.dpf(24f); setColor(Color.WHITE) }
        }
        col.addView(go, LinearLayout.LayoutParams(MATCH_PARENT, act.dpx(48)).apply { topMargin = act.dpx(12) })
        col.addView(status, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = act.dpx(8) })
        links.addView(link("Back to Vault code") { recoveryMode = false; status.text = ""; build() })
        col.addView(links)
        go.setOnClickListener {
            if (busy) return@setOnClickListener
            val c = VaultRecovery.canonical(f.text)
            f.text.clear()
            if (c == null) { status.text = "That isn't a valid recovery code (20 characters)"; return@setOnClickListener }
            begin()
            shownFor = VaultGate.pendingId(act)
            VaultGate.verifyRecoveryCode(act, c, shownFor) { r -> result(r, go) }
        }
    }

    private fun begin() {
        busy = true; entry?.isEnabled = false
        orb.mode = VaultOrbView.Mode.VERIFY
        status.text = ""
        heading.text = "Verifying…"
    }

    private fun submit(bytes: ByteArray) {
        if (busy) { bytes.fill(0); return }
        begin()
        shownFor = VaultGate.pendingId(act)       // the challenge this answer is for (a newer lock → Stale)
        val consume = mode == Mode.GATE
        VaultGate.verifySecret(act, bytes, shownFor, consume) { r -> result(r, entry) }
    }

    private fun bio() {
        busy = true
        shownFor = VaultGate.pendingId(act)
        VaultGate.bioUnlock(act, shownFor) { r, why ->
            busy = false
            if (r == null) { status.text = why ?: ""; if (VaultGate.bioInvalidated) build(); return@bioUnlock }
            result(r, entry)
        }
    }

    private fun result(r: VaultGate.Result, shakeView: View?) {
        busy = false
        when (r) {
            is VaultGate.Result.Ok -> {
                heading.text = "Verified"
                orb.mode = VaultOrbView.Mode.SUCCESS
                if (settings.vaultHaptics) performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                // White core settles (≈260 ms), then the host fades the launcher in.
                postDelayed({ onPassed() }, if (Motion.scale > 0f) (260 * Motion.scale).toLong() else 0L)
                return
            }
            is VaultGate.Result.Wrong -> {
                orb.mode = VaultOrbView.Mode.REST
                restoreHeading()
                val left = VaultThrottle.FREE_TRIES - VaultGate.failures(act)
                status.text = if (left in 1..2) "Wrong Vault code — $left ${if (left == 1) "try" else "tries"} before a pause" else "Wrong Vault code"
                (shakeView as? VaultEntryView)?.shake() ?: shakeView?.let { wobble(it) }
                entry?.isEnabled = true
                if (settings.vaultHaptics) performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            }
            is VaultGate.Result.Cooldown -> { orb.mode = VaultOrbView.Mode.REST; restoreHeading(); (shakeView as? VaultEntryView)?.shake(); cooldownTick() }
            is VaultGate.Result.Stale -> {
                // The phone was locked again while verifying: this new challenge needs the code again.
                shownFor = VaultGate.pendingId(act)
                orb.mode = VaultOrbView.Mode.REST; restoreHeading()
                status.text = "The phone was locked again — enter the Vault code once more"
                entry?.isEnabled = true
            }
            is VaultGate.Result.Unavailable -> build()
        }
    }

    private fun wobble(v: View) { v.animate().translationX(act.dpf(8f)).setDuration(45).withEndAction { v.animate().translationX(0f).setDuration(90).start() }.start() }

    private fun restoreHeading() {
        heading.text = if (recoveryMode) "Recovery code" else when (mode) {
            Mode.GATE -> "Enter Vault code"; Mode.CHECK -> title ?: "Confirm with Vault code"; Mode.TEST -> "Test your Vault code" }
    }

    private val cooldownRun = Runnable { cooldownTick() }
    private fun cooldownTick() {
        removeCallbacks(cooldownRun)
        val ms = VaultGate.cooldownLeftMs(act)
        if (ms <= 0) {
            if (status.text.startsWith("Too many")) status.text = ""
            if (!busy) entry?.isEnabled = true
            return
        }
        entry?.isEnabled = false
        val s = ((ms + 999) / 1000).toInt()
        status.text = "Too many tries. Try again in %d:%02d".format(s / 60, s % 60)
        postDelayed(cooldownRun, 1000)
    }

    override fun onDetachedFromWindow() { removeCallbacks(cooldownRun); super.onDetachedFromWindow() }

    /** Back on the gate never leaves it (Home is behind it); in CHECK/TEST it cancels. */
    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        if (e.keyCode == KeyEvent.KEYCODE_BACK) { if (e.action == KeyEvent.ACTION_UP) onCancel?.invoke(); return true }
        return super.dispatchKeyEvent(e)
    }

    /** Fade in (≈220 ms; instant with reduced motion). */
    private fun pinned(): Boolean = runCatching {
        act.getSystemService(android.app.ActivityManager::class.java).lockTaskModeState != android.app.ActivityManager.LOCK_TASK_MODE_NONE
    }.getOrDefault(false)

    fun appear() {
        orb.mode = VaultOrbView.Mode.FOCUS
        postDelayed({ if (orb.mode == VaultOrbView.Mode.FOCUS) orb.mode = VaultOrbView.Mode.REST }, 500)
        if (Motion.scale <= 0f) return
        alpha = 0f; animate().alpha(1f).setDuration((220 * Motion.scale).toLong()).start()
    }
}

/** Full-screen secure dialogs for re-checking the Vault code, testing it, and setting it up. */
object VaultDialogs {
    private fun secureDialog(act: Activity): Dialog = Dialog(act, android.R.style.Theme_Black_NoTitleBar_Fullscreen).apply {
        window?.apply {
            setBackgroundDrawable(ColorDrawable(0xFF050506.toInt()))
            addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        }
    }

    /** Ask for the existing Vault code before a sensitive change. [done] true only on a verified code. */
    fun check(act: Activity, title: String, done: (Boolean) -> Unit) {
        if (!VaultGate.enrolled(act)) { done(false); return }
        val d = secureDialog(act)
        var finished = false
        fun finish(ok: Boolean) { if (finished) return; finished = true; d.dismiss(); done(ok) }
        val v = VaultGateView(act, VaultGateView.Mode.CHECK, title)
        v.onPassed = { finish(true) }
        v.onCancel = { finish(false) }
        d.setOnCancelListener { finish(false) }
        d.setContentView(v); d.show(); v.appear()
    }

    fun test(act: Activity) {
        val d = secureDialog(act)
        val v = VaultGateView(act, VaultGateView.Mode.TEST)
        v.onPassed = {
            android.widget.Toast.makeText(act, "Vault code verified. This was a test: nothing was unlocked or changed.", android.widget.Toast.LENGTH_LONG).show()
            d.dismiss()
        }
        v.onCancel = { d.dismiss() }
        d.setContentView(v); d.show(); v.appear()
    }

    /**
     * Realms: ask for a new realm code of [kind] (enter + confirm, same rules as the Vault code) and hand the
     * canonical bytes to [done] (null = cancelled). Nothing is stored here; the caller zeroes the bytes.
     */
    fun newRealmCode(act: Activity, kind: VaultSecretKind, realmName: String, done: (ByteArray?) -> Unit) {
        val d = secureDialog(act)
        var finished = false
        fun finish(b: ByteArray?) { if (finished) { b?.fill(0); return }; finished = true; d.dismiss(); done(b) }
        val root = FrameLayout(act).apply { setBackgroundColor(0xFF050506.toInt()) }
        val sv = ScrollView(act).apply { isFillViewport = true }
        val col = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
            setPadding(act.dpx(24), act.dpx(48), act.dpx(24), act.dpx(24)) }
        sv.addView(col); root.addView(sv, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        fun header(t: String, sub: String) {
            col.removeAllViews()
            col.addView(TextView(act).apply { text = "ODIN'S VAULT · REALM CODE"; setTextColor(0x99FFFFFF.toInt()); textSize = 12f; letterSpacing = 0.2f })
            col.addView(TextView(act).apply { text = t; setTextColor(Color.WHITE); textSize = 26f; gravity = Gravity.CENTER
                typeface = Typeface.create("sans-serif-light", Typeface.NORMAL) },
                LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = act.dpx(20) })
            col.addView(TextView(act).apply { text = sub; setTextColor(0x99FFFFFF.toInt()); textSize = 14f; gravity = Gravity.CENTER },
                LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = act.dpx(8) })
        }
        fun cancelLink() = TextView(act).apply {
            text = "Cancel"; setTextColor(0x99FFFFFF.toInt()); textSize = 15f; gravity = Gravity.CENTER; minHeight = act.dpx(48)
            setOnClickListener { finish(null) }
        }.also { col.addView(it, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = act.dpx(8) }) }
        lateinit var enter: () -> Unit
        fun confirm(first: ByteArray) {
            header("Confirm", "Enter the same ${kind.label.lowercase()} again.")
            val e = VaultEntryView(act, kind)
            col.addView(e, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = act.dpx(20) })
            cancelLink()
            e.onSubmit = { b, _ ->
                val same = VaultKdf.same(b, first)
                b.fill(0)
                if (same) finish(first) else {
                    first.fill(0); e.shake()
                    android.widget.Toast.makeText(act, "Those didn't match — start again", android.widget.Toast.LENGTH_SHORT).show()
                    e.postDelayed({ enter() }, 400)
                }
            }
            e.focusInput()
        }
        enter = {
            header("Code for “$realmName”", "Typing this code at the Vault screen opens $realmName. It must be different from " +
                "every other realm's code and from your phone's screen lock.")
            val st = TextView(act).apply { setTextColor(0xFFFF9F0A.toInt()); textSize = 13f; gravity = Gravity.CENTER }
            val e = VaultEntryView(act, kind)
            col.addView(e, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = act.dpx(20) })
            col.addView(st, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = act.dpx(8) })
            cancelLink()
            e.onSubmit = { b, raw ->
                val problem = when (kind) {
                    VaultSecretKind.PIN -> VaultPolicy.checkPin(raw as String)
                    VaultSecretKind.PASSPHRASE -> VaultPolicy.checkPassphrase(raw as String)
                    VaultSecretKind.PATTERN -> @Suppress("UNCHECKED_CAST") VaultPolicy.checkPattern(raw as List<Int>)
                }
                if (problem != null) { b.fill(0); st.text = problem; e.shake() } else confirm(b)
            }
            e.focusInput()
        }
        enter()
        d.setOnCancelListener { finish(null) }
        d.setContentView(root); d.show()
    }

    /**
     * Create the Vault code (first time) or a new one (the caller has just verified the old one).
     * Choose kind → enter → confirm → (first time) show the recovery code once. Cancel changes nothing.
     */
    fun setup(act: Activity, done: (Boolean) -> Unit) {
        val d = secureDialog(act)
        var finished = false
        fun finish(ok: Boolean) { if (finished) return; finished = true; d.dismiss(); done(ok) }
        val root = FrameLayout(act).apply { setBackgroundColor(0xFF050506.toInt()) }
        val sv = ScrollView(act).apply { isFillViewport = true }
        val col = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
            setPadding(act.dpx(24), act.dpx(48), act.dpx(24), act.dpx(24)) }
        sv.addView(col); root.addView(sv, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        val first = !VaultGate.enrolled(act)

        fun header(t: String, s: String) {
            col.removeAllViews()
            col.addView(TextView(act).apply { text = "ODIN'S VAULT · VAULT CODE"; setTextColor(0x99FFFFFF.toInt()); textSize = 12f; letterSpacing = 0.2f })
            col.addView(TextView(act).apply { text = t; setTextColor(Color.WHITE); textSize = 26f; gravity = Gravity.CENTER
                typeface = Typeface.create("sans-serif-light", Typeface.NORMAL) },
                LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = act.dpx(20) })
            col.addView(TextView(act).apply { text = s; setTextColor(0x99FFFFFF.toInt()); textSize = 14f; gravity = Gravity.CENTER },
                LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = act.dpx(8) })
        }
        fun button(t: String, primary: Boolean, onClick: () -> Unit) = TextView(act).apply {
            text = t; textSize = 16f; gravity = Gravity.CENTER
            setTextColor(if (primary) Color.BLACK else Color.WHITE)
            background = GradientDrawable().apply { cornerRadius = act.dpf(24f); if (primary) setColor(Color.WHITE) else setStroke(maxOf(1, act.dpx(1)), 0x55FFFFFF) }
            setOnClickListener { onClick() }
        }.also { col.addView(it, LinearLayout.LayoutParams(MATCH_PARENT, act.dpx(52)).apply { topMargin = act.dpx(10) }) }
        fun cancelLink() = TextView(act).apply {
            text = "Cancel"; setTextColor(0x99FFFFFF.toInt()); textSize = 15f; gravity = Gravity.CENTER; minHeight = act.dpx(48)
            setOnClickListener { finish(false) }
        }.also { col.addView(it, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = act.dpx(8) }) }

        lateinit var choose: () -> Unit
        fun showRecovery(code: String) {
            header("Save your recovery code", "It's the only way back in if you forget your Vault code. Write it down and keep it " +
                "somewhere safe, away from this phone. It won't be shown again.")
            col.addView(TextView(act).apply {
                text = code; setTextColor(Color.WHITE); textSize = 22f; typeface = Typeface.MONOSPACE; gravity = Gravity.CENTER
                setTextIsSelectable(false); letterSpacing = 0.06f
                background = GradientDrawable().apply { cornerRadius = act.dpf(14f); setStroke(maxOf(1, act.dpx(1)), 0x66FFFFFF) }
                setPadding(act.dpx(12), act.dpx(18), act.dpx(12), act.dpx(18))
            }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = act.dpx(24) })
            button("I've written it down", true) { finish(true) }
        }
        fun confirm(kind: VaultSecretKind, firstBytes: ByteArray) {
            header("Confirm", "Enter the same ${kind.label.lowercase()} again.")
            val st = TextView(act).apply { setTextColor(0xFFFF9F0A.toInt()); textSize = 13f; gravity = Gravity.CENTER }
            val e = VaultEntryView(act, kind)
            col.addView(e, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = act.dpx(20) })
            col.addView(st, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = act.dpx(8) })
            cancelLink()
            e.onSubmit = { b, _ ->
                val same = VaultKdf.same(b, firstBytes)
                b.fill(0)
                if (!same) {
                    firstBytes.fill(0)
                    e.shake()
                    android.widget.Toast.makeText(act, "Those didn't match — start again", android.widget.Toast.LENGTH_SHORT).show()
                    e.postDelayed({ choose() }, 400)
                } else {
                    e.isEnabled = false
                    st.setTextColor(0x99FFFFFF.toInt()); st.text = "Securing…"
                    VaultGate.saveCredential(act, kind, firstBytes) { ok, code ->
                        if (!ok) { st.setTextColor(0xFFFF453A.toInt()); st.text = VaultGate.lastSaveError ?: "Couldn't save. Nothing was changed."; e.isEnabled = true; return@saveCredential }
                        if (code != null) showRecovery(code) else finish(true)
                    }
                }
            }
            e.focusInput()
        }
        fun enter(kind: VaultSecretKind) {
            header(if (first) "Create your Vault ${kind.label.lowercase()}" else "New Vault ${kind.label.lowercase()}", when (kind) {
                VaultSecretKind.PIN -> "At least ${VaultPolicy.MIN_PIN} digits. Use a different code from your phone's screen lock."
                VaultSecretKind.PASSPHRASE -> "At least ${VaultPolicy.MIN_PASSPHRASE} characters. Use something different from your phone's screen lock."
                VaultSecretKind.PATTERN -> "Connect at least ${VaultPolicy.MIN_PATTERN} dots. Use a different pattern from your phone's screen lock."
            })
            val st = TextView(act).apply { setTextColor(0xFFFF9F0A.toInt()); textSize = 13f; gravity = Gravity.CENTER }
            val e = VaultEntryView(act, kind)
            col.addView(e, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = act.dpx(20) })
            col.addView(st, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = act.dpx(8) })
            cancelLink()
            e.onSubmit = { b, raw ->
                val problem = when (kind) {
                    VaultSecretKind.PIN -> VaultPolicy.checkPin(raw as String)
                    VaultSecretKind.PASSPHRASE -> VaultPolicy.checkPassphrase(raw as String)
                    VaultSecretKind.PATTERN -> @Suppress("UNCHECKED_CAST") VaultPolicy.checkPattern(raw as List<Int>)
                }
                if (problem != null) { b.fill(0); st.text = problem; e.shake() } else confirm(kind, b)
            }
            e.focusInput()
        }
        choose = {
            header(if (first) "Set up your Vault code" else "Change your Vault code",
                "This is a separate code that only Apple Launcher checks, after your phone's own unlock. " +
                    "Someone who knows your phone's PIN still can't open the launcher without it.")
            button("Passcode (6+ digits)", true) { enter(VaultSecretKind.PIN) }
            button("Passphrase (8+ characters)", false) { enter(VaultSecretKind.PASSPHRASE) }
            button("Pattern (6+ dots)", false) { enter(VaultSecretKind.PATTERN) }
            cancelLink()
        }
        choose()
        d.setOnCancelListener { finish(false) }
        d.setContentView(root); d.show()
    }
}
