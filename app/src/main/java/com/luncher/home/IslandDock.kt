package com.luncher.home

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.dynamicanimation.animation.DynamicAnimation
import androidx.dynamicanimation.animation.SpringAnimation
import androidx.dynamicanimation.animation.SpringForce
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Landscape Dynamic Island dock (over apps, phone turned sideways).
 *
 * DOCKED: only a small handle near the right edge's vertical middle; no activity data is shown.
 * DRAGGING: a finger pulled inward from the handle; the capsule follows it.
 * PEEK: a compact upright capsule (icon + short value); it docks again after a few seconds.
 * EXPANDED: a right-anchored panel with the activity's real controls.
 *
 * Timer ticks / lyric / step updates only change values ([refresh]); they never reveal the dock or
 * restart a transition. The host window is resized (via [onWindow]) to exactly the visible part,
 * so touches anywhere else go straight to the game/app.
 */
class IslandDock(ctx: Context) : FrameLayout(ctx) {
    enum class Phase { DOCKED, DRAGGING, PEEK, EXPANDED }

    var source: () -> List<IslandActivity> = { emptyList() }
    /** Resize the host window (width, height in px; anchored to the right edge, vertical centre). 0×0 = nothing to show. */
    var onWindow: (Int, Int) -> Unit = { _, _ -> }
    var showHandle = true
        set(v) { field = v; if (phase == Phase.DOCKED) settleDocked() }
    /** Accessibility option: a plain tap on the handle also reveals (off by default: swipe only). */
    var tapReveal = false
    var peekMs = 3000L
    var openMs = 8000L
    var haptics: () -> Boolean = { true }
    /** The real screen right now in px (the host Activity is portrait-locked; its own metrics can stay upright). */
    var screen: () -> Pair<Int, Int> = { resources.displayMetrics.widthPixels to resources.displayMetrics.heightPixels }

    var phase = Phase.DOCKED; private set
    /** The chosen activity (kept while it exists; the dock never switches on its own). */
    private var selectedId: String? = null
    private var gen = 0

    private fun dp(v: Float) = (v * resources.displayMetrics.density)
    private fun dpi(v: Int) = dp(v.toFloat()).roundToInt()

    private val capW = dpi(40); private val capH = dpi(124); private val capM = dpi(8)
    private val touchW = dpi(48); private val touchH = dpi(64)

    private val handle = View(ctx).apply {
        background = GradientDrawable().apply { cornerRadius = dp(2f); setColor(0xB3E6E6EA.toInt()) }
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }
    private val capsule = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
        background = material(dp(20f))
        elevation = dp(6f)
        visibility = View.INVISIBLE
    }
    private val capIcon = ImageView(ctx).apply { scaleType = ImageView.ScaleType.CENTER_CROP; clipToOutline = true
        outlineProvider = object : android.view.ViewOutlineProvider() {
            override fun getOutline(v: View, o: android.graphics.Outline) { o.setRoundRect(0, 0, v.width, v.height, v.width * 0.28f) }
        } }
    private val capText = TextView(ctx).apply {
        setTextColor(Color.WHITE); textSize = 12f; gravity = Gravity.CENTER; maxLines = 2
        fontFeatureSettings = "tnum"; typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
    }
    private val panel = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        background = material(dp(24f))
        elevation = dp(8f)
        setPadding(dpi(16), dpi(14), dpi(16), dpi(14))
        visibility = View.GONE
    }

    init {
        clipChildren = false; clipToPadding = false
        addView(handle, LayoutParams(dpi(4), dpi(40), Gravity.END or Gravity.CENTER_VERTICAL).apply { marginEnd = dpi(8) })
        capsule.addView(capIcon, LinearLayout.LayoutParams(dpi(24), dpi(24)))
        capsule.addView(capText, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dpi(8) })
        addView(capsule, LayoutParams(capW, capH, Gravity.END or Gravity.CENTER_VERTICAL).apply { marginEnd = capM })
        addView(panel, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.END or Gravity.CENTER_VERTICAL).apply { marginEnd = capM })
        // Accessible reveal: screen readers get an explicit action instead of the swipe.
        contentDescription = "Dynamic Island, docked. Double-tap to show the activity"
        isFocusable = true
    }

    private fun material(r: Float) = GradientDrawable().apply {
        cornerRadius = r; setColor(0xF214141A.toInt()); setStroke(maxOf(1, dpi(1) / 2 + 1), 0x26FFFFFF)
    }

    // ---------------------------------------------------------------- data

    private fun items() = runCatching { source() }.getOrDefault(emptyList())

    private fun selected(): IslandActivity? {
        val list = items()
        val keep = list.firstOrNull { it.id == selectedId }
        val a = keep ?: list.firstOrNull()
        selectedId = a?.id
        return a
    }

    /** New data: values update in place; nothing opens, nothing restarts. */
    fun refresh() {
        val a = selected()
        if (a == null) { if (phase != Phase.DOCKED) dock(animated = false) else settleDocked(); return }
        when (phase) {
            Phase.DOCKED -> settleDocked()
            Phase.DRAGGING, Phase.PEEK -> bindCapsule(a)
            Phase.EXPANDED -> if (boundShape != shapeKey(a)) { bindPanel(a); fitWindowToPanel() } else updatePanel(a)
        }
    }

    private fun settleDocked() {
        val any = items().isNotEmpty()
        handle.visibility = if (any && showHandle) View.VISIBLE else View.GONE
        handle.alpha = 1f
        if (phase == Phase.DOCKED) onWindow(if (any && showHandle) touchW else 0, if (any && showHandle) touchH else 0)
    }

    private fun bindCapsule(a: IslandActivity) {
        if (a.icon != null) { capIcon.clearColorFilter(); capIcon.setImageBitmap(a.icon) }
        else { capIcon.setImageResource(a.iconRes); if (a.iconTint != 0) capIcon.setColorFilter(a.iconTint) else capIcon.clearColorFilter() }
        val v = a.trailing?.takeIf { it.isNotBlank() } ?: if (a.media != null) (if (a.media.playing()) "▶" else "❚❚") else ""
        capText.text = v.take(7)
        capText.setTextColor(if (a.accent != 0) a.accent else Color.WHITE)
        capsule.contentDescription = "${a.title}. ${a.subtitle}. ${a.trailing ?: ""}"
    }

    /** Turned sideways: the handle grows out of a small pill shape at the edge (no data shown). */
    fun arrive() {
        if (phase != Phase.DOCKED || handle.visibility != View.VISIBLE || Motion.scale <= 0f) return
        handle.animate().cancel()
        handle.alpha = 0f; handle.scaleY = 0.35f; handle.scaleX = 3f; handle.translationX = -dp(10f)
        handle.animate().alpha(1f).scaleX(1f).scaleY(1f).translationX(0f).setDuration(ms(260))
            .setInterpolator(android.view.animation.PathInterpolator(0.2f, 0.9f, 0.1f, 1f)).start()
    }

    // ---------------------------------------------------------------- panel

    private var boundShape: String? = null
    private var pTitle: TextView? = null
    private var pSub: TextView? = null
    private var pValue: TextView? = null
    private var pPlay: TextView? = null
    private var pProgress: View? = null
    private var pProgressFill: View? = null

    private fun shapeKey(a: IslandActivity) = a.id + "|" + (a.media != null) + "|" + a.actions.joinToString { it.first } + "|" + items().size

    private fun bindPanel(a: IslandActivity) {
        boundShape = shapeKey(a)
        panel.removeAllViews()
        val avail = screen().first / resources.displayMetrics.density
        val pw = dpi(DockGesture.panelWidthDp(avail).roundToInt())
        (panel.layoutParams as LayoutParams).width = pw
        val head = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        head.addView(ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            if (a.icon != null) setImageBitmap(a.icon) else { setImageResource(a.iconRes); if (a.iconTint != 0) setColorFilter(a.iconTint) }
            outlineProvider = capIcon.outlineProvider; clipToOutline = true
        }, LinearLayout.LayoutParams(dpi(40), dpi(40)))
        val texts = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        pTitle = TextView(context).apply {
            setTextColor(Color.WHITE); textSize = 16f; maxLines = 1; ellipsize = TextUtils.TruncateAt.END
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        }.also { texts.addView(it) }
        pSub = TextView(context).apply { setTextColor(0xB3FFFFFF.toInt()); textSize = 13f; maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
            .also { texts.addView(it) }
        head.addView(texts, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dpi(12) })
        pValue = TextView(context).apply {
            textSize = 22f; maxLines = 1; fontFeatureSettings = "tnum"; includeFontPadding = false
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        }.also { head.addView(it, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginStart = dpi(8) }) }
        panel.addView(head)
        pPlay = null; pProgress = null; pProgressFill = null
        val m = a.media
        if (m != null) {
            val track = FrameLayout(context).apply { background = GradientDrawable().apply { cornerRadius = dp(2f); setColor(0x33FFFFFF) } }
            val fill = View(context).apply { background = GradientDrawable().apply { cornerRadius = dp(2f); setColor(0xE6FFFFFF.toInt()) } }
            track.addView(fill, LayoutParams(0, LayoutParams.MATCH_PARENT))
            pProgress = track; pProgressFill = fill
            panel.addView(track, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dpi(4)).apply { topMargin = dpi(14) })
            val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
            row.addView(control("⏮", "Previous") { m.onPrev() }, LinearLayout.LayoutParams(0, dpi(48), 1f))
            pPlay = control("", "Play or pause") { m.onPlayPause(); postDelayed({ updatePanel(selected() ?: return@postDelayed) }, 350) }
            row.addView(pPlay, LinearLayout.LayoutParams(0, dpi(48), 1f))
            row.addView(control("⏭", "Next") { m.onNext() }, LinearLayout.LayoutParams(0, dpi(48), 1f))
            panel.addView(row, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dpi(8) })
        } else if (a.actions.isNotEmpty()) {
            val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            for ((name, fn) in a.actions.take(3)) row.addView(button(name) { fn(); postDelayed({ refresh() }, 300) },
                LinearLayout.LayoutParams(0, dpi(48), 1f).apply { setMargins(dpi(3), 0, dpi(3), 0) })
            panel.addView(row, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dpi(12) })
        } else a.open?.let { open ->
            panel.addView(button("Open") { open(); dock(animated = true) },
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dpi(48)).apply { topMargin = dpi(12) })
        }
        // One activity at a time; a compact selector when there are more.
        val list = items()
        if (list.size > 1) {
            val sel = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
            for (it in list.take(4)) sel.addView(chip(it, it.id == a.id), LinearLayout.LayoutParams(dpi(48), dpi(48)))
            panel.addView(sel, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dpi(6) })
        }
        updatePanel(a)
    }

    private fun updatePanel(a: IslandActivity) {
        pTitle?.let { if (it.text?.toString() != a.title) it.text = a.title }
        pSub?.let { val s = a.subtitle; if (it.text?.toString() != s) it.text = s; it.visibility = if (s.isBlank()) View.GONE else View.VISIBLE }
        pValue?.let { val t = a.trailing ?: ""; if (it.text?.toString() != t) it.text = t; it.setTextColor(if (a.accent != 0) a.accent else Color.WHITE)
            it.visibility = if (t.isBlank()) View.GONE else View.VISIBLE }
        val m = a.media ?: return
        // The icon follows the confirmed source state (MediaPolicy), not the tap.
        pPlay?.text = if (m.playing()) "❚❚" else "▶"
        val track = pProgress; val fill = pProgressFill
        if (track != null && fill != null && m.duration > 0) {
            val f = (m.position().toFloat() / m.duration).coerceIn(0f, 1f)
            track.post { (fill.layoutParams as LayoutParams).let { lp -> val w = (track.width * f).roundToInt(); if (lp.width != w) { lp.width = w; fill.layoutParams = lp } } }
        }
    }

    private fun control(glyph: String, desc: String, fn: () -> Unit) = TextView(context).apply {
        text = glyph; setTextColor(Color.WHITE); textSize = 20f; gravity = Gravity.CENTER; contentDescription = desc
        background = android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x33FFFFFF), null,
            GradientDrawable().apply { cornerRadius = dp(24f); setColor(Color.WHITE) })
        setOnClickListener { buzz(); fn(); armAutoDock() }
    }

    private fun button(name: String, fn: () -> Unit) = TextView(context).apply {
        text = name; setTextColor(Color.WHITE); textSize = 14f; gravity = Gravity.CENTER; maxLines = 1
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        background = GradientDrawable().apply { cornerRadius = dp(18f); setColor(0xFF2C2C30.toInt()) }
        setOnClickListener { buzz(); fn(); armAutoDock() }
    }

    private fun chip(a: IslandActivity, on: Boolean) = FrameLayout(context).apply {
        contentDescription = a.title
        val dot = ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            if (a.icon != null) setImageBitmap(a.icon) else { setImageResource(a.iconRes); if (a.iconTint != 0) setColorFilter(a.iconTint) }
            outlineProvider = capIcon.outlineProvider; clipToOutline = true
            alpha = if (on) 1f else 0.55f
        }
        addView(dot, LayoutParams(dpi(26), dpi(26), Gravity.CENTER))
        if (on) background = GradientDrawable().apply { cornerRadius = dp(14f); setStroke(maxOf(1, dpi(1)), 0x66FFFFFF) }
        setOnClickListener {
            if (selectedId == a.id) return@setOnClickListener
            buzz(); selectedId = a.id
            val p = panel
            if (Motion.scale > 0f) p.animate().alpha(0f).setDuration(ms(90)).withEndAction {
                bindPanel(a); fitWindowToPanel(); p.animate().alpha(1f).setDuration(ms(140)).start()
            }.start() else { bindPanel(a); fitWindowToPanel() }
            armAutoDock()
        }
    }

    // ---------------------------------------------------------------- transitions

    private fun ms(v: Long) = (v * Motion.scale).toLong()
    private fun buzz() { if (haptics()) performHapticFeedback(android.view.HapticFeedbackConstants.CONTEXT_CLICK) }

    private val autoDock = Runnable { if (!touching) dock(animated = true) }
    private fun armAutoDock() {
        removeCallbacks(autoDock)
        when (phase) {
            Phase.PEEK -> postDelayed(autoDock, peekMs)
            Phase.EXPANDED -> postDelayed(autoDock, openMs)
            else -> {}
        }
    }

    private var capSpring: SpringAnimation? = null
    private fun capHidden() = (capW + capM).toFloat()

    private fun springCapsule(to: Float, velocity: Float, end: () -> Unit) {
        capSpring?.cancel()
        if (Motion.scale <= 0f) { capsule.translationX = to; end(); return }
        capSpring = SpringAnimation(capsule, DynamicAnimation.TRANSLATION_X, to).apply {
            spring = SpringForce(to).apply { dampingRatio = 0.86f; stiffness = (520f / (Motion.scale * Motion.scale)).coerceIn(50f, 5000f) }
            setStartVelocity(velocity)
            addEndListener { _, canceled, _, _ -> if (!canceled) end() }
            start()
        }
    }

    private var panelSpring: SpringAnimation? = null
    /** Velocity-aware spring for the expanded panel's sideways position. */
    private fun springPanel(to: Float, velocity: Float, end: () -> Unit) {
        panelSpring?.cancel(); panel.animate().cancel()
        if (Motion.scale <= 0f) { panel.translationX = to; end(); return }
        panelSpring = SpringAnimation(panel, DynamicAnimation.TRANSLATION_X, to).apply {
            spring = SpringForce(to).apply { dampingRatio = 0.86f; stiffness = (520f / (Motion.scale * Motion.scale)).coerceIn(50f, 5000f) }
            setStartVelocity(velocity)
            addEndListener { _, canceled, _, _ -> if (!canceled) end() }
            start()
        }
    }

    /** Reveal the compact capsule (from the handle, a finished drag, or the accessible action). */
    fun peek(velocity: Float = 0f) {
        val a = selected() ?: return
        val g = ++gen
        phase = Phase.PEEK
        onWindow(capW + capM * 2 + dpi(8), capH + dpi(16))
        bindCapsule(a)
        panel.visibility = View.GONE
        capsule.visibility = View.VISIBLE
        if (capsule.translationX == 0f && capSpring?.isRunning != true) capsule.translationX = capHidden()
        capsule.alpha = 1f
        handle.animate().alpha(0f).setDuration(ms(90)).start()
        springCapsule(0f, velocity) { if (g == gen) handle.visibility = View.GONE }
        buzz()
        armAutoDock()
    }

    /** Open the right-anchored panel with the activity's controls. */
    fun expand() {
        val a = selected() ?: return
        val g = ++gen
        phase = Phase.EXPANDED
        capSpring?.cancel(); panelSpring?.cancel()
        bindPanel(a)
        fitWindowToPanel()
        panel.visibility = View.VISIBLE
        handle.visibility = View.GONE
        if (Motion.scale > 0f) {
            // Content enters only once its bounds fit: the panel slides in whole from the dock side.
            panel.alpha = 0f; panel.translationX = dp(36f)
            panel.animate().alpha(1f).translationX(0f).setDuration(ms(240))
                .setInterpolator(android.view.animation.PathInterpolator(0.2f, 0.9f, 0.1f, 1f)).start()
            capsule.animate().alpha(0f).setDuration(ms(120)).withEndAction { if (g == gen) capsule.visibility = View.INVISIBLE }.start()
        } else { panel.alpha = 1f; panel.translationX = 0f; capsule.visibility = View.INVISIBLE }
        buzz()
        armAutoDock()
    }

    private fun fitWindowToPanel() {
        val lp = panel.layoutParams as LayoutParams
        val maxH = screen().second - dpi(32)
        panel.measure(MeasureSpec.makeMeasureSpec(lp.width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(maxH, MeasureSpec.AT_MOST))
        onWindow(lp.width + capM * 2, minOf(panel.measuredHeight + dpi(16), maxH + dpi(16)))
    }

    /** Back to the handle. Values stay in memory; nothing is shown until asked again. */
    fun dock(animated: Boolean, velocity: Float = 0f) {
        val g = ++gen
        removeCallbacks(autoDock)
        val from = phase
        phase = Phase.DOCKED
        val finish = {
            if (g == gen) {
                capsule.visibility = View.INVISIBLE; panel.visibility = View.GONE
                panel.translationX = 0f; panel.alpha = 1f; capsule.alpha = 1f
                settleDocked()
                if (handle.visibility == View.VISIBLE && Motion.scale > 0f) { handle.alpha = 0f; handle.animate().alpha(1f).setDuration(ms(160)).start() }
            }
        }
        if (!animated || Motion.scale <= 0f) { capSpring?.cancel(); panelSpring?.cancel(); capsule.translationX = capHidden(); finish(); return }
        when (from) {
            Phase.EXPANDED -> {
                // Slides back toward the dock with the finger's speed; content fades as it goes.
                val out = panel.width.toFloat().coerceAtLeast(dp(120f)) * 0.6f
                panel.animate().alpha(0f).setDuration(ms(180)).start()
                springPanel(out, velocity.coerceAtLeast(0f), finish)
            }
            Phase.PEEK, Phase.DRAGGING -> springCapsule(capHidden(), velocity.coerceAtLeast(0f), finish)
            else -> finish()
        }
    }

    // ---------------------------------------------------------------- touch

    private val slop = ViewConfiguration.get(ctx).scaledTouchSlop.toFloat()
    private var touching = false
    private var downX = 0f; private var downY = 0f; private var pointer = -1
    private var axis = DockGesture.Axis.UNDECIDED
    private var vt: android.view.VelocityTracker? = null
    private var dragFrom = Phase.DOCKED
    /** Set when a gesture was cancelled (second finger, system cancel); ignored until the next DOWN. */
    private var cancelled = false

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        if (phase == Phase.DOCKED) info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_CLICK)
    }
    override fun performAccessibilityAction(action: Int, args: android.os.Bundle?): Boolean {
        if (action == AccessibilityNodeInfo.ACTION_CLICK && phase == Phase.DOCKED) { peek(); return true }
        return super.performAccessibilityAction(action, args)
    }

    /** Buttons/chips in the panel get their taps; a sideways drag on the surface is ours. */
    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        if (phase != Phase.EXPANDED) return true
        track(e)
        return axis == DockGesture.Axis.OTHER && dragFrom == Phase.EXPANDED && outward(e) > slop
    }

    private fun outward(e: MotionEvent) = e.rawX - downX

    private fun track(e: MotionEvent) {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                touching = true; removeCallbacks(autoDock); cancelled = false
                downX = e.rawX; downY = e.rawY; pointer = e.getPointerId(0); axis = DockGesture.Axis.UNDECIDED; dragFrom = phase
                vt?.recycle(); vt = android.view.VelocityTracker.obtain(); vt?.addMovement(e)
            }
            MotionEvent.ACTION_MOVE -> {
                vt?.addMovement(e)
                if (axis == DockGesture.Axis.UNDECIDED) {
                    val inward = downX - e.rawX
                    axis = if (dragFrom == Phase.DOCKED) DockGesture.decide(inward, e.rawY - downY, slop)
                    else if (abs(inward) > slop || abs(e.rawY - downY) > slop) DockGesture.Axis.OTHER else DockGesture.Axis.UNDECIDED
                }
            }
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked != MotionEvent.ACTION_DOWN && e.findPointerIndex(pointer) < 0 && e.actionMasked != MotionEvent.ACTION_CANCEL) return true
        if (e.actionMasked == MotionEvent.ACTION_POINTER_DOWN) { cancelGesture(); cancelled = true; return true }   // multi-touch: not ours
        if (cancelled && e.actionMasked != MotionEvent.ACTION_DOWN) return true
        if (e.actionMasked == MotionEvent.ACTION_DOWN || e.actionMasked == MotionEvent.ACTION_MOVE) track(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                // From the dock, only a touch on the handle area starts anything (the window is that small).
                if (phase == Phase.DOCKED && (handle.visibility != View.VISIBLE)) return false
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                when (dragFrom) {
                    Phase.DOCKED -> if (axis == DockGesture.Axis.INWARD) {
                        if (phase != Phase.DRAGGING) {
                            phase = Phase.DRAGGING; ++gen; capSpring?.cancel()
                            selected()?.let { bindCapsule(it) }
                            onWindow(capW + capM * 2 + dpi(96), capH + dpi(16))
                            capsule.visibility = View.VISIBLE; capsule.alpha = 1f; capsule.translationX = capHidden()
                        }
                        val px = DockGesture.follow((downX - e.rawX - slop).coerceAtLeast(0f) / dp(1f)) * dp(1f)
                        capsule.translationX = capHidden() - px
                        handle.alpha = (1f - px / dp(DockGesture.COMMIT_DP)).coerceIn(0f, 1f)
                    }
                    Phase.PEEK, Phase.EXPANDED -> {
                        val out = outward(e)
                        if (axis == DockGesture.Axis.OTHER && out > 0f && abs(out) > abs(e.rawY - downY)) {
                            removeCallbacks(autoDock)
                            if (dragFrom == Phase.PEEK) capsule.translationX = out * 0.9f
                            else { panelSpring?.cancel(); panel.translationX = out * 0.9f; panel.alpha = (1f - out / dp(220f)).coerceIn(0.35f, 1f) }
                        }
                    }
                    else -> {}
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                touching = false
                vt?.addMovement(e); vt?.computeCurrentVelocity(1000)
                val vx = vt?.xVelocity ?: 0f
                vt?.recycle(); vt = null
                val dpx = dp(1f)
                when (dragFrom) {
                    Phase.DOCKED -> if (phase == Phase.DRAGGING) {
                        val inward = (downX - e.rawX - slop).coerceAtLeast(0f) / dpx
                        if (DockGesture.commits(inward, -vx / dpx)) peek(vx) else dock(animated = true)
                    } else if (tapReveal && axis == DockGesture.Axis.UNDECIDED) peek()
                    Phase.PEEK -> {
                        val out = outward(e)
                        if (axis == DockGesture.Axis.OTHER && DockGesture.docks(out / dpx, (e.rawY - downY) / dpx, vx / dpx)) dock(animated = true, velocity = vx)
                        else if (axis == DockGesture.Axis.UNDECIDED) expand()       // tap on the capsule opens the controls
                        else { springCapsule(0f, vx) {}; armAutoDock() }
                    }
                    Phase.EXPANDED -> {
                        val out = outward(e)
                        if (DockGesture.docks(out / dpx, (e.rawY - downY) / dpx, vx / dpx)) dock(animated = true, velocity = vx)
                        else { springPanel(0f, vx) {}; panel.animate().alpha(1f).setDuration(ms(140)).start(); armAutoDock() }
                    }
                    else -> {}
                }
                return true
            }
            MotionEvent.ACTION_CANCEL -> { cancelGesture(); return true }
        }
        return true
    }

    private fun cancelGesture() {
        touching = false
        vt?.recycle(); vt = null
        when (phase) {
            Phase.DRAGGING -> dock(animated = true)
            Phase.PEEK -> { springCapsule(0f, 0f) {}; armAutoDock() }
            Phase.EXPANDED -> { springPanel(0f, 0f) {}; panel.animate().alpha(1f).setDuration(ms(140)).start(); armAutoDock() }
            else -> {}
        }
        axis = DockGesture.Axis.UNDECIDED
    }

    /** Pause auto-dock while a finger is anywhere on the panel (including its buttons). */
    override fun dispatchTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN) { touching = true; removeCallbacks(autoDock) }
        val r = super.dispatchTouchEvent(e)
        if (e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL) { touching = false; if (phase == Phase.PEEK || phase == Phase.EXPANDED) armAutoDock() }
        return r
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(autoDock); capSpring?.cancel(); panelSpring?.cancel(); vt?.recycle(); vt = null
        super.onDetachedFromWindow()
    }
}
