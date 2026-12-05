package com.luncher.home

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.AudioManager
import android.text.TextUtils
import android.view.GestureDetector
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import androidx.dynamicanimation.animation.DynamicAnimation
import androidx.dynamicanimation.animation.FloatValueHolder
import androidx.dynamicanimation.animation.SpringAnimation
import androidx.dynamicanimation.animation.SpringForce
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin

/** One live activity shown in the island (music, charging, headphones…). */
class IslandActivity(
    val id: String,
    val icon: Bitmap?,
    val iconRes: Int,
    val iconTint: Int,
    val title: String,
    val subtitle: String,
    val trailing: String?,
    val showBars: Boolean,
    val accent: Int,
    val actions: List<Pair<String, () -> Unit>> = emptyList(),
    /** When set, the expanded island shows the full iPhone-style music player. */
    val media: IslandMedia? = null,
    /** Custom big view for the expanded island (weather gauge, steps, calendar…). */
    val custom: ((Activity) -> View)? = null,
    /** Small live view at the right of the compact island (progress ring, record dot, radar…). */
    val accessory: ((Context) -> View)? = null,
    /** Tap on the compact island: open the app / activity this belongs to. */
    val open: (() -> Unit)? = null,
    /** Simulated activity from the Island Demo panel (always labelled DEMO). */
    val demo: Boolean = false,
    /** Compact: put the live accessory (e.g. the timer ring) on the left instead of the icon and title. */
    val ringLeft: Boolean = false,
    /** Expanded: a progress line runs around the island's edge (0..1 left), like the iPhone timer. */
    val border: (() -> Float)? = null,
    /**
     * Width of the open island for this activity in dp (0 = the usual wide panel). Each activity
     * opens into its own shape: the flashlight tall and narrow, the timer wide and shallow…
     */
    val expandWDp: Int = 0
)

/** A function for the island's side bubble: what it shows (at a given size in px) and what a tap does. */
class SideMode(val id: String, val label: String, val content: (Context, Int) -> View,
    /** One short live line for the peek ("Ends 14:44", "3 to do"…). */
    val detail: (() -> String)? = null,
    /** What a tap does, on the island that was tapped (Home Screen or over an app). */
    val onTap: (DynamicIsland) -> Unit)

/** A round button in the island's pull-down quick controls. */
class QuickAction(val iconRes: Int, val label: String, val active: () -> Boolean, val onTap: () -> Unit)

/** Live music controls for the expanded island. */
class IslandMedia(
    val appIcon: Bitmap?,
    val duration: Long,
    val position: () -> Long,
    val playing: () -> Boolean,
    val outputIconRes: Int,
    val onPlayPause: () -> Unit,
    val onPrev: () -> Unit,
    val onNext: () -> Unit,
    val onSeek: (Long) -> Unit,
    val onAdd: () -> Unit,
    val onOutput: () -> Unit
)

/** Thin rounded progress line; tap or drag on it to seek. */
class IslandProgressView(ctx: android.content.Context) : View(ctx) {
    var fraction = 0f
        set(v) { field = v.coerceIn(0f, 1f); invalidate() }
    var onSeek: ((Float) -> Unit)? = null
    private var dragging = false
    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x4DFFFFFF }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }

    override fun onDraw(canvas: Canvas) {
        val h = if (dragging) height * 0.62f else height * 0.42f
        val top = (height - h) / 2f
        val r = h / 2f
        canvas.drawRoundRect(0f, top, width.toFloat(), top + h, r, r, track)
        canvas.drawRoundRect(0f, top, (width * fraction).coerceAtLeast(h), top + h, r, r, fill)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        val f = (e.x / width.coerceAtLeast(1)).coerceIn(0f, 1f)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { dragging = true; parent?.requestDisallowInterceptTouchEvent(true); fraction = f }
            MotionEvent.ACTION_MOVE -> fraction = f
            MotionEvent.ACTION_UP -> { dragging = false; fraction = f; onSeek?.invoke(f) }
            MotionEvent.ACTION_CANCEL -> { dragging = false; invalidate() }
        }
        return true
    }
}

/**
 * A Dynamic Island–style black pill at the top of the Home Screen.
 * - Grows to show up to three live activities; swipe left/right to switch or hide one.
 * - Tap to expand it into a large card with controls.
 * - Swipe down on it to open your assistant; long-press for volume controls.
 */
const val AIR_W = 60
const val AIR_H = 32   // spec: 48–64 × 26–34 dp; a small lens, not a big orb

class DynamicIsland(
    private val act: Activity,
    private val root: FrameLayout,
    private val onAssistant: () -> Unit,
    private val onVolume: () -> Unit,
    private val haptics: () -> Boolean
) {
    private val activities = LinkedHashMap<String, IslandActivity>()
    private val hidden = HashSet<String>()
    private var index = 0
    private var expanded = false
    var enabled = true
        set(v) { field = v; refresh() }

    private fun dp(v: Int) = (v * act.resources.displayMetrics.density).roundToInt()
    /** Every fixed-length island animation follows the Animation Speed setting (0 = off). */
    private fun ms(v: Int): Long = (v * Motion.scale).toLong().coerceAtLeast(0L)

    private val pill = FrameLayout(act).apply {
        background = GradientDrawable().apply { setColor(Color.BLACK); cornerRadius = dp(20).toFloat() }
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                // While morphing, the island's shape is this visual size (centred at the top); the view
                // itself only changes size at the start and the end, so nothing re-lays out each frame.
                val w = if (visW > 0) minOf(visW, view.width) else view.width
                val h = if (visH > 0) minOf(visH, view.height) else view.height
                val l = (view.width - w) / 2
                val r = if (toolsMode && toolsShape != "pill" && toolsShape != "leaf") toolsRadius(h.toFloat())
                    else minOf(h / 2f, dp(40).toFloat())
                outline.setRoundRect(l, 0, l + w, h, r)
            }
        }
        clipToOutline = true
        elevation = dp(6).toFloat()
        // Real perspective for the 3D flips and tilts.
        cameraDistance = 9000f * act.resources.displayMetrics.density
        visibility = View.GONE
    }
    /** Air Glass: the glass orb drawn under the island's content, following its live shape. */
    private val airDrawable = AirGlassDrawable(act.resources.displayMetrics.density).apply { maxRadius = dp(40).toFloat() }
    /** Song colour for the Air glass (cached per album art), animated when it changes. */
    private var airArt: Bitmap? = null
    private var airTarget = Color.BLACK
    private var airTheme = 0
    /** 0 = resting lens, 1 = live content showing (calm capsule); crossfades ~180 ms. */
    private var activeAnim: android.animation.ValueAnimator? = null
    private var airActiveWant = -1f
    private fun setAirActive(on: Boolean) {
        val target = if (on) 1f else 0f
        if (target == airActiveWant) return
        airActiveWant = target
        // Back to the resting lens: drop the last song's accent; theme changed: re-tint.
        if (!on) tintAir(null) else if (airTheme != ThemeEngine.accent) tintAir(airArt)
        activeAnim?.cancel()
        if (Motion.scale <= 0f || airGlass.visibility != View.VISIBLE) { airDrawable.active = target; airGlass.invalidate(); return }
        activeAnim = android.animation.ValueAnimator.ofFloat(airDrawable.active, target).apply {
            duration = ms(180)
            addUpdateListener { airDrawable.active = it.animatedValue as Float; airGlass.invalidate() }
            start()
        }
    }
    private var tintAnim: android.animation.ValueAnimator? = null
    private fun tintAir(art: Bitmap?) {
        val theme = ThemeEngine.accent
        if (art === airArt && theme == airTheme && tintAnim?.isRunning != true && airDrawable.base == airTarget) return
        airArt = art; airTheme = theme
        airDrawable.lensTint = IslandMaterial.lensTint(theme)
        airDrawable.horizonColor = IslandMaterial.horizon(theme)
        val artColor = if (art == null) null else runCatching {
            // The art's most vivid colour (not a muddy average), kept deep enough for white text.
            val small = Bitmap.createScaledBitmap(art, 12, 12, true)
            val hsv = FloatArray(3); var best = FloatArray(3); var bestScore = -1f
            val avg = FloatArray(3); Color.colorToHSV(Bitmap.createScaledBitmap(art, 1, 1, true).getPixel(0, 0), avg)
            for (y in 0 until 12) for (x in 0 until 12) {
                Color.colorToHSV(small.getPixel(x, y), hsv)
                // Colourful and not too dark or washed out wins.
                val score = hsv[1] * (0.35f + hsv[2]) * (if (hsv[2] < 0.12f) 0.2f else 1f)
                if (score > bestScore) { bestScore = score; best = hsv.copyOf() }
            }
            val pick = if (best[1] < 0.15f) avg else best   // black & white covers stay neutral
            if (pick[1] >= 0.15f) pick[1] = pick[1].coerceIn(0.55f, 0.9f)
            pick[2] = (if (pick[1] >= 0.15f) 0.46f else pick[2] * 0.42f).coerceIn(0.06f, 0.46f)
            Color.HSVToColor(pick)
        }.getOrNull()
        // The song colour is only a small accent in a dark, theme-led capsule (never a pink capsule).
        val target = IslandMaterial.surface(theme, artColor)
        if (target == airTarget) return
        airTarget = target
        tintAnim?.cancel()
        val from = airDrawable.base
        if (Motion.scale <= 0f) { airDrawable.base = target; airGlass.invalidate(); return }
        tintAnim = android.animation.ValueAnimator.ofObject(android.animation.ArgbEvaluator(), from, target).apply {
            duration = (750 * Motion.scale).toLong()
            interpolator = android.view.animation.PathInterpolator(0.4f, 0f, 0.2f, 1f)
            addUpdateListener { airDrawable.base = it.animatedValue as Int; airGlass.invalidate() }
            start()
        }
    }
    /** Lyrics in the small island: the rainbow line fades away and lights up the lyric text instead. */
    private var lyricGlow = false
    private fun setLyricGlow(on: Boolean) {
        val want = on && style == "air"
        if (want == lyricGlow) return
        lyricGlow = want
        airDrawable.lyricMode = want
        val from = airDrawable.streak
        android.animation.ValueAnimator.ofFloat(from, if (want) 0f else 1f).apply {
            duration = (360 * Motion.scale).toLong().coerceAtLeast(1)
            addUpdateListener { airDrawable.streak = it.animatedValue as Float; airGlass.invalidate() }
            start()
        }
        paintLyric()
    }
    /** Rainbow-lit lyric text that drifts with the glass light. */
    private fun paintLyric() {
        if (!lyricGlow || label.width <= 0) { if (label.paint.shader != null) { label.paint.shader = null; label.invalidate() }; return }
        val w = label.width.toFloat()
        val off = (airDrawable.phase - 0.5f) * w * 0.6f
        label.paint.shader = android.graphics.LinearGradient(off - w * 0.2f, 0f, off + w * 1.2f, 0f,
            intArrayOf(0xFFFFC2A8.toInt(), 0xFFFFF1D6.toInt(), Color.WHITE, 0xFFBDEBFF.toInt(), 0xFFDCC6FF.toInt(), 0xFFFFC2A8.toInt()),
            null, android.graphics.Shader.TileMode.MIRROR)
        label.invalidate()
    }
    private val airGlass = object : View(act) {
        override fun onDraw(c: android.graphics.Canvas) {
            val w = if (visW > 0) minOf(visW, width) else width
            val h = if (visH > 0) minOf(visH, height) else height
            val l = (width - w) / 2
            airDrawable.setBounds(l, 0, l + w, h)
            airDrawable.draw(c)
        }
    }.apply { visibility = View.GONE }
    /** Progress line around the open island's edge (timer). */
    private val borderPainter by lazy { IslandBorderProgress(act) }
    private val borderView = object : View(act) {
        private val again = Runnable { invalidate() }
        override fun onDraw(c: android.graphics.Canvas) {
            val f = if (expanded) current()?.border else null
            if (f == null) return
            val w = if (visW > 0) minOf(visW, width) else width
            val h = if (visH > 0) minOf(visH, height) else height
            val l = (width - w) / 2f
            borderPainter.draw(c, l, 0f, w.toFloat(), h.toFloat(), minOf(h / 2f, dp(40).toFloat()), f())
            removeCallbacks(again); postDelayed(again, 250L)
        }
    }
    private val compact = LinearLayout(act).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(8), 0, dp(12), 0)
    }
    private val icon = ImageView(act).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
    private val label = TextView(act).apply {
        // Tabular digits: a ticking timer or step count keeps the same width (the island doesn't twitch).
        fontFeatureSettings = "tnum"
        setTextColor(Color.WHITE)
        textSize = 13f
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
    }
    private val trailing = TextView(act).apply {
        fontFeatureSettings = "tnum"
        textSize = 13f
        typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        maxLines = 1
    }
    private val bars = BarsView(act)
    /** Holds the activity's live accessory (ring, dot, radar) at the right of the compact island. */
    private val accessorySlot = FrameLayout(act).apply { visibility = View.GONE }
    private var accessoryFor: String? = null
    /** Illuminated outline that runs around the island when something starts. */
    private val edge = EdgeTraceView(act)
    /** Settings › Dynamic Island › Edge Light. */
    var edgeLight: Boolean
        get() = edge.enabledTrace
        set(v) { edge.enabledTrace = v }
    /** The user's priority order (Settings › Dynamic Island › Priorities). */
    var priorityOrder: List<String> = IslandPriority.defaultOrder
        set(v) { field = v; index = 0; refresh() }
    /** Short pop-ups currently on screen: they take the main capsule until they end. */
    private val transientIds = HashSet<String>()
    private val expandedView = object : LinearLayout(act) {
        // A row that is not fully revealed yet (still growing into view) can't be pressed: the
        // touch goes to the island itself instead of a half-visible button.
        override fun onInterceptTouchEvent(e: MotionEvent): Boolean =
            e.actionMasked == MotionEvent.ACTION_DOWN && rowHidden(e.y)
    }.apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(20), dp(18), dp(20), dp(16))
        visibility = View.GONE
    }
    /** The cute face  °~°  shown in a round island when nothing else is happening. */
    private val face = IslandFace(act).apply { visibility = View.GONE; ownBadge = false }
    /** Red notification badge, on top of the island (not clipped by it). */
    private val badgeDot = IslandBadge(act).apply { visibility = View.GONE; scaleX = 1f; scaleY = 1f }
    var faceOn = false
    /** Gilbert's size in dp, and what tapping him does. */
    var faceSize = 46
    var onFaceTap: (() -> Unit)? = null
    fun configureFace(s: Settings) { face.configure(s); faceSize = s.gilbertSize; mirror?.configureFace(s); if (face.visibility == View.VISIBLE) refresh() }
    /** How many notifications Gilbert is holding (red bubble). */
    fun setFaceBadge(n: Int) { face.badge = n; badgeDot.count = n; mirror?.setFaceBadge(n); placeBadge() }

    /**
     * Keeps the red badge on the island's top-right edge (at 45° on the round end, half outside it,
     * like an iPhone app badge). Runs before each frame while it's showing; it follows the island's
     * size, morph, position and scale.
     */
    private fun placeBadge() {
        val show = badgeDot.count > 0 && !expanded && pill.visibility == View.VISIBLE &&
            face.visibility == View.VISIBLE && pill.width > 0
        val vis = if (show) View.VISIBLE else View.GONE
        if (badgeDot.visibility != vis) badgeDot.visibility = vis
        if (!show) return
        val vw = (if (visW > 0) minOf(visW, pill.width) else pill.width).toFloat()
        val vh = (if (visH > 0) minOf(visH, pill.height) else pill.height).toFloat()
        val rad = minOf(vh / 2f, dp(40).toFloat())
        // The right end's round corner, in the pill's own coordinates.
        val lx = (pill.width + vw) / 2f - rad + rad * 0.7071f
        val ly = rad - rad * 0.7071f
        // Into the island's container, following the pill's movement and scale.
        val px = pill.left + pill.translationX + pill.pivotX + (lx - pill.pivotX) * pill.scaleX
        val py = pill.top + pill.translationY + pill.pivotY + (ly - pill.pivotY) * pill.scaleY
        val bw = if (badgeDot.width > 0) badgeDot.width else badgeDot.measuredWidth
        val bh = if (badgeDot.height > 0) badgeDot.height else badgeDot.measuredHeight
        val nx = px - bw / 2f; val ny = py - bh / 2f
        if (badgeDot.x != nx) badgeDot.x = nx
        if (badgeDot.y != ny) badgeDot.y = ny
        val a = face.alpha * pill.alpha
        if (badgeDot.alpha != a) badgeDot.alpha = a
    }
    /** Gilbert's feelings: a base mood, short reactions, and where he looks. */
    fun setFaceMood(m: String) { face.baseMood = m; mirror?.setFaceMood(m) }
    fun faceReact(m: String, ms: Long = 1800) { face.react(m, ms); mirror?.faceReact(m, ms) }
    fun faceLookAt(x: Float, y: Float) { face.lookAt(x, y); mirror?.faceLookAt(x, y) }
    private fun showFace(show: Boolean) {
        if (show == (face.visibility == View.VISIBLE)) return
        if (show) {
            face.visibility = View.VISIBLE
            face.alpha = 0f; face.scaleX = 0.5f; face.scaleY = 0.5f
            face.animate().alpha(1f).scaleX(1f).scaleY(1f).setStartDelay(ms(80)).setDuration(ms(320))
                .setInterpolator(android.view.animation.OvershootInterpolator(1.5f)).start()
        } else face.animate().alpha(0f).scaleX(0.5f).scaleY(0.5f).setDuration(ms(140))
            .withEndAction { face.visibility = View.GONE }.start()
    }
    /** Pop an app's logo in the round island (new message, notification, app update…). */
    fun peekIcon(icon: android.graphics.Bitmap?) {
        mirror?.peekIcon(icon)
        if (face.visibility == View.VISIBLE) { face.peek(icon); if (!overlayMode) SoundFX.play(act, "blip") }
    }

    // ---------------------------------------------------------------- Gilbert talks (speech bubble)
    private val bubble: TextView by lazy {
        TextView(act).apply {
            setTextColor(Color.WHITE); textSize = 13.5f; maxWidth = dp(270)
            setPadding(dp(14), dp(9), dp(14), dp(10))
            background = GradientDrawable().apply { cornerRadius = dp(18).toFloat(); setColor(0xF21C1C1E.toInt()); setStroke(maxOf(1, dp(1)), 0x2EFFFFFF) }
            elevation = dp(8).toFloat()
            visibility = View.GONE
            setOnClickListener { hideBubble.run() }
        }.also { root.addView(it, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.TOP or Gravity.CENTER_HORIZONTAL)) }
    }
    private val hideBubble: Runnable = Runnable {
        if (bubble.visibility == View.VISIBLE)
            bubble.animate().alpha(0f).scaleX(0.85f).scaleY(0.85f).setDuration(ms(180)).withEndAction { bubble.visibility = View.GONE }.start()
    }

    /** Gilbert says something in a little bubble under the island. */
    fun say(text: String) {
        mirror?.say(text)
        if (pill.visibility != View.VISIBLE || expanded || searching) return
        bubble.text = text
        (bubble.layoutParams as FrameLayout.LayoutParams).topMargin = topMargin + (pill.height.takeIf { it > 0 } ?: dp(40)) + dp(8)
        bubble.requestLayout()
        bubble.translationX = pill.translationX
        bubble.pivotY = 0f
        bubble.visibility = View.VISIBLE
        bubble.alpha = 0f; bubble.scaleX = 0.6f; bubble.scaleY = 0.6f; bubble.translationY = -dp(8).toFloat()
        bubble.animate().alpha(1f).scaleX(1f).scaleY(1f).translationY(0f).setDuration(ms(320))
            .setInterpolator(android.view.animation.OvershootInterpolator(1.4f)).start()
        if (!overlayMode) SoundFX.play(act, "chirp")
        bubble.removeCallbacks(hideBubble)
        bubble.postDelayed(hideBubble, 6000)
    }

    // ---------------------------------------------------------------- held apps beside Gilbert
    /** Tap an app logo beside Gilbert: see what that app sent. */
    var onHeldTap: ((String) -> Unit)? = null
    private val heldRow: LinearLayout by lazy {
        // A small black capsule (like a second island) holding the app logos and their counts.
        LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; visibility = View.GONE
            setPadding(dp(5), 0, dp(9), 0)
            background = GradientDrawable().apply { cornerRadius = dp(18).toFloat(); setColor(Color.BLACK); setStroke(maxOf(1, dp(1)), 0x26FFFFFF) }
            elevation = dp(4).toFloat()
        }.also { root.addView(it, FrameLayout.LayoutParams(WRAP_CONTENT, dp(36), Gravity.TOP or Gravity.CENTER_HORIZONTAL)) }
    }

    // ---------------------------------------------------------------- 22. Split Island + side bubble
    /**
     * The round bubble to the right of the island. It is as tall as the island. It shows a second
     * live activity (a running timer, a call…) or one of your side functions — Timer, Date, Tasks,
     * Clock, Fitness, Weather, Battery, Stopwatch. Swipe it left / right to change; tap to use it.
     */
    var splitOn = true
    /** Side functions supplied by the launcher (empty = only live activities). */
    var sideModes: List<SideMode> = emptyList()
        set(v) { field = v; sideKey = null; if (pill.visibility == View.VISIBLE) updateSplit() }
    /** Which entry is showing (saved by the launcher). */
    var sideIndex = 0
    var onSideIndex: ((Int) -> Unit)? = null
    private var sideKey: String? = null
    private var sideStamp = 0L
    private val sideGlass by lazy { AirGlassDrawable(act.resources.displayMetrics.density) }
    private val sideBlack by lazy { GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.BLACK); setStroke(maxOf(1, dp(1)), 0x26FFFFFF) } }

    private val splitBubble: FrameLayout by lazy {
        FrameLayout(act).apply {
            visibility = View.GONE
            elevation = dp(4).toFloat()
            outlineProvider = object : ViewOutlineProvider() { override fun getOutline(view: View, outline: Outline) = outline.setOval(0, 0, view.width, view.height) }
            clipToOutline = true
            val det = GestureDetector(act, object : GestureDetector.SimpleOnGestureListener() {
                override fun onDown(e: MotionEvent) = true
                override fun onSingleTapUp(e: MotionEvent): Boolean { tapSide(); return true }
                override fun onLongPress(e: MotionEvent) { val l = sideEntries().getOrNull(sideIndex); if (l?.live != null) { buzz(); cycle(1) } }
                override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
                    if (e1 == null) return false
                    val dx = e2.x - e1.x
                    if (abs(dx) > dp(14) && abs(dx) > abs(e2.y - e1.y)) { stepSide(if (dx > 0) 1 else -1); return true }
                    return false
                }
            })
            var downX = 0f; var stepped = false
            setOnTouchListener { v, e ->
                // Instant press feedback, and a swipe counts as soon as it passes a short distance.
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> { downX = e.rawX; stepped = false; Motion.scaleTo(v, 0.9f, Motion.SNAPPY) }
                    MotionEvent.ACTION_MOVE -> if (!stepped && abs(e.rawX - downX) > dp(22)) { stepped = true; stepSide(if (e.rawX > downX) 1 else -1) }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> Motion.scaleTo(v, 1f, Motion.BOUNCY)
                }
                if (stepped) { if (e.actionMasked == MotionEvent.ACTION_UP) Motion.scaleTo(v, 1f, Motion.BOUNCY); true }
                else det.onTouchEvent(e)
            }
        }.also { root.addView(it, FrameLayout.LayoutParams(dp(36), dp(36), Gravity.TOP or Gravity.CENTER_HORIZONTAL)) }
    }

    // ---------------------------------------------------------------- Liquid split / merge
    /** The bubble stretches out of the island and pinches off (and merges back the same way). */
    var liquidSplit = true
    private val bridge: LiquidBridgeView by lazy {
        LiquidBridgeView(act).apply { elevation = dp(7).toFloat() }   // above island (6) and bubble (4): covers the seam
            .also { root.addView(it, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT)) }
    }
    /** 0 = against the island's end, 1 = settled at its own spot. */
    private var splitP = 1f
    private var splitX = 0f
    private var splitHome = 0f
    private var splitW = 0f
    private var splitH = 0
    private var splitAnim: android.animation.ValueAnimator? = null
    private val splitRunning get() = splitAnim?.isRunning == true

    private fun liquidUsable() = liquidSplit && Motion.scale > 0f
    /** Air Glass: the neck is the live capsule's own (opaque) surface, so there's no seam. */
    private fun bridgeColor() = if (style == "air") airDrawable.base or (0xFF shl 24)
        else (pill.background as? GradientDrawable)?.color?.defaultColor ?: Color.BLACK
    private fun bridgeRim() = if (style == "air") (airDrawable.horizonColor and 0x00FFFFFF) or (60 shl 24) else 0x26FFFFFF

    /** Puts the bubble and the bridge where [splitP] says (one geometry snapshot per frame). */
    private fun applySplitLiq() {
        val b = splitBubble
        val e = LiquidGeom.ease(splitP)
        b.translationX = LiquidGeom.lerp(splitHome, splitX, e)
        val sc = 0.72f + 0.28f * e
        b.scaleX = sc; b.scaleY = sc; b.alpha = 1f
        val rw = root.width.takeIf { it > 0 } ?: screenW()
        val r = splitH / 2f
        val cy = (b.layoutParams as FrameLayout.LayoutParams).topMargin + r
        bridge.set(rw / 2f + pill.translationX + splitW / 2f, r, rw / 2f + b.translationX, r * sc, cy, splitP, bridgeColor(), bridgeRim())
    }

    /** Runs the split (to 1) or merge (to 0) from wherever it is now, so it can reverse mid-way. */
    private fun liquidTo(target: Float, onEnd: (() -> Unit)? = null) {
        splitAnim?.cancel()
        val from = splitP
        val dist = abs(target - from)
        measure(if (target >= 1f) "Split" else "Merge", 400)
        if (dist < 0.001f) { applySplitLiq(); if (target >= 1f) bridge.clear(); onEnd?.invoke(); return }
        var cancelled = false
        splitAnim = android.animation.ValueAnimator.ofFloat(from, target).apply {
            duration = ms((300 * dist).toInt().coerceAtLeast(120))
            interpolator = android.view.animation.LinearInterpolator()
            addUpdateListener { splitP = it.animatedValue as Float; applySplitLiq() }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationCancel(a: android.animation.Animator) { cancelled = true }
                override fun onAnimationEnd(a: android.animation.Animator) {
                    if (cancelled) return
                    if (target >= 1f) bridge.clear()
                    onEnd?.invoke()
                }
            })
            start()
        }
    }

    private fun stopLiquid() { splitAnim?.cancel(); splitAnim = null; splitP = 1f; bridge.clear() }

    private class SideEntry(val key: String, val live: IslandActivity?, val mode: SideMode?)

    /** Other live activities first (a running timer, a call…), then your side functions. */
    private fun sideEntries(): List<SideEntry> {
        val list = visibleList()
        val cur = current()
        val live = list.filter { it !== cur && it.id != "info" && !it.id.startsWith("side:") }.map { SideEntry("live:" + it.id, it, null) }
        val liveKinds = list.map { it.id to (it.media != null) }
        return live + sideModes.filter { !IslandPriority.shadowedBy(it.id, liveKinds) }.map { SideEntry("mode:" + it.id, null, it) }
    }

    private fun stepSide(dir: Int) {
        val n = sideEntries().size
        if (n <= 1) return
        sideIndex = ((sideIndex + dir) % n + n) % n
        onSideIndex?.invoke(sideIndex)
        buzz()
        sideKey = null
        updateSplit(slide = dir)
    }

    private fun tapSide() {
        val e = sideEntries().getOrNull(sideIndex) ?: return
        buzz()
        if (e.live != null) { openId(e.live.id); return }
        e.mode?.onTap?.invoke(this)
        sideKey = null
        splitBubble.postDelayed({ updateSplit() }, 250)
    }

    // ---------------------------------------------------------------- Standby peek
    /** Tap the resting island: it opens a little and shows one of your side functions. Swipe to choose; it stays. */
    /** Functions you can peek at (empty = tapping the resting island does what it used to). */
    var peekModes: List<SideMode> = emptyList()
        set(v) { field = v; if (v.isEmpty()) endPeek() }
    var peekIndex = 0
    var onPeekIndex: ((Int) -> Unit)? = null
    var peeking = false
        private set
    private val peekView = LinearLayout(act).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(8), 0, dp(16), 0); visibility = View.GONE
    }
    private var peekDetail: TextView? = null
    private val peekTick = object : Runnable {
        override fun run() {
            if (!peeking) return
            val m = peekModes.getOrNull(peekIndex)
            peekDetail?.text = m?.detail?.invoke() ?: "Tap to open · swipe to change"
            pill.postDelayed(this, 1000L)
        }
    }
    private fun canPeek() = peekModes.isNotEmpty()

    fun peek() {
        if (!canPeek() || expanded || current() != null || peeking) return
        peeking = true
        buzz()
        showTools(false); showFace(false); parkAtCamera(false); hotspot.visibility = View.GONE
        compact.visibility = View.INVISIBLE
        bindPeek(0)
        peekView.visibility = View.VISIBLE
        peekView.alpha = 0f
        peekView.animate().alpha(1f).setStartDelay((70 * Motion.scale).toLong()).setDuration((220 * Motion.scale).toLong()).start()
        animateSize(dp(214), dp(58), dp(29).toFloat(), squash = false)
        pill.removeCallbacks(peekTick); pill.post(peekTick)
    }

    /** Back to the small resting island. */
    fun endPeek(animate: Boolean = true) {
        if (!peeking) return
        peeking = false
        pill.removeCallbacks(peekTick)
        peekView.animate().cancel(); peekView.visibility = View.GONE; peekView.removeAllViews(); peekDetail = null
        if (animate) refresh()
    }

    private fun bindPeek(dir: Int) {
        val modes = peekModes
        if (modes.isEmpty()) return
        peekIndex = ((peekIndex % modes.size) + modes.size) % modes.size
        val m = modes[peekIndex]
        val size = dp(46)
        peekView.removeAllViews()
        val row = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        row.addView(m.content(act, size), LinearLayout.LayoutParams(size, size))
        val texts = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(TextView(act).apply {
            text = m.label; setTextColor(Color.WHITE); textSize = 15f; maxLines = 1
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        })
        val det = TextView(act).apply {
            setTextColor(0x99FFFFFF.toInt()); textSize = 12f; maxLines = 1; ellipsize = TextUtils.TruncateAt.END
            text = m.detail?.invoke() ?: "Tap to open · swipe to change"
        }
        peekDetail = det
        texts.addView(det)
        // Page dots: which function you're on.
        val dots = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(3), 0, 0) }
        for (i in modes.indices) dots.addView(View(act).apply {
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL
                setColor(if (i == peekIndex) Color.WHITE else 0x55FFFFFF) }
        }, LinearLayout.LayoutParams(dp(4), dp(4)).apply { marginEnd = dp(3) })
        texts.addView(dots)
        row.addView(texts, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginStart = dp(10) })
        peekView.addView(row, LinearLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        if (dir != 0 && Motion.scale > 0f) {
            row.translationX = dir * dp(46).toFloat(); row.alpha = 0f
            row.animate().translationX(0f).alpha(1f).setDuration((260 * Motion.scale).toLong())
                .setInterpolator(android.view.animation.PathInterpolator(0.2f, 0.9f, 0.1f, 1f)).start()
        }
    }

    private fun stepPeek(dir: Int) {
        if (peekModes.size <= 1) return
        peekIndex += dir
        bindPeek(dir)
        onPeekIndex?.invoke(peekIndex)
        buzz()
    }

    private fun tapPeek() {
        val m = peekModes.getOrNull(peekIndex) ?: return
        buzz()
        endPeek(false)
        m.onTap(this)
        // Did it open something in the island? If not (stopwatch, an app…), stay on this function.
        if (!expanded && current() == null) pill.post { if (!expanded && current() == null) { peek(); } }
        else if (!expanded) refresh()
    }

    /** Open one live activity's big panel by id (e.g. the timer). */
    fun openId(id: String): Boolean {
        val i = visibleList().indexOfFirst { it.id == id }
        if (i < 0) return false
        if (expanded) collapse(false)
        index = i
        refresh()
        expand()
        return true
    }

    /** Show a one-off panel in the island (Date, Tasks, Fitness…); it goes away when the island closes. */
    fun showPanel(a: IslandActivity) {
        if (expanded) collapse(false)
        activities.keys.filter { it.startsWith("side:") }.forEach { activities.remove(it) }
        transientIds += a.id
        hidden.remove(a.id)
        activities[a.id] = a
        index = visibleList().indexOfFirst { it.id == a.id }.coerceAtLeast(0)
        refresh()
        expand()
    }

    private var sideHiding = false
    private var sideHoldUntil = 0L
    private val sideLater = Runnable { updateSplit() }

    private fun updateSplit(slide: Int = 0) {
        val list = visibleList()
        val heldShown = !overlayMode && heldRow.visibility == View.VISIBLE
        val entries = if (overlayMode) emptyList() else sideEntries()
        val show = splitOn && !overlayMode && entries.isNotEmpty() && !expanded && !quickMode && !toolsOpen && !searching &&
            pill.visibility == View.VISIBLE && !heldShown && (list.isNotEmpty() || sideModes.isNotEmpty())
        val b = splitBubble
        if (!show) {
            pill.removeCallbacks(sideLater)
            if (b.visibility == View.VISIBLE && !sideHiding) {
                sideHiding = true
                Motion.cancel(b)
                if (liquidUsable() && splitH > 0 && pill.visibility == View.VISIBLE && !expanded) {
                    // Merge: slides back into the island's end, the neck reforms, then it's one shape.
                    splitX = if (splitRunning) splitX else b.translationX
                    liquidTo(0f) { if (sideHiding) { b.visibility = View.GONE; sideHiding = false; splitP = 1f; bridge.clear() } }
                } else {
                    stopLiquid()
                    b.animate().alpha(0f).scaleX(0.4f).scaleY(0.4f).setDuration(ms(160))
                        .withEndAction { if (sideHiding) { b.visibility = View.GONE; sideHiding = false } }.start()
                }
            }
            return
        }
        // Wait until the island has finished shrinking back, so the bubble doesn't pop up over it.
        val springing = widthSpring?.isRunning == true || heightSpring?.isRunning == true
        val wait = maxOf(sideHoldUntil - android.os.SystemClock.uptimeMillis(), if (springing) 60L else 0L)
        if (wait > 0 && (b.visibility != View.VISIBLE || sideHiding)) {
            pill.removeCallbacks(sideLater); pill.postDelayed(sideLater, wait)
            return
        }
        if (sideHiding) {
            // It was on its way out but is wanted again: just come back, no blink.
            sideHiding = false
            b.animate().cancel()
            if (splitRunning) liquidTo(1f)   // reverses from the current frame
            else { Motion.scaleTo(b, 1f, Motion.BOUNCY); Motion.alphaTo(b, 1f, Motion.SNAPPY) }
        }
        sideIndex = sideIndex.coerceIn(0, entries.size - 1)
        val e = entries[sideIndex]
        // Same height as the island (it follows the island's size and the size presets).
        val h = ((if (targetH > 0) targetH else pill.height.takeIf { it > 0 } ?: dp(36)) * pill.scaleY).toInt().coerceAtLeast(dp(28))
        val w = (if (targetW > 0) targetW else pill.width) * pill.scaleX
        val lp = b.layoutParams as FrameLayout.LayoutParams
        val now = android.os.SystemClock.uptimeMillis()
        // Rebuild what's inside when the function changes, the size changes, or every 30 s (clock, date, battery).
        if (sideKey != e.key || lp.width != h || now - sideStamp > 30_000) {
            sideKey = e.key; sideStamp = now
            b.removeAllViews()
            val inner = when {
                e.live != null -> FrameLayout(act).apply {
                    e.live.accessory?.let { acc -> addView(acc(act), FrameLayout.LayoutParams((h * 0.82f).toInt(), (h * 0.82f).toInt(), Gravity.CENTER)) }
                    addView(ImageView(act).apply {
                        scaleType = ImageView.ScaleType.CENTER_CROP
                        outlineProvider = object : ViewOutlineProvider() { override fun getOutline(view: View, outline: Outline) = outline.setOval(0, 0, view.width, view.height) }
                        clipToOutline = true
                        if (e.live.icon != null) setImageBitmap(e.live.icon) else { setImageResource(e.live.iconRes); setColorFilter(e.live.iconTint) }
                    }, FrameLayout.LayoutParams((h * 0.52f).toInt(), (h * 0.52f).toInt(), Gravity.CENTER))
                }
                else -> e.mode!!.content(act, h)
            }
            b.addView(inner, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            b.contentDescription = (e.live?.title ?: e.mode?.label ?: "") + ". Tap to open, swipe to change"
            if (slide != 0 && Motion.scale > 0f) {
                inner.translationX = -slide * h * 0.6f; inner.alpha = 0f
                inner.animate().translationX(0f).alpha(1f).setDuration((240 * Motion.scale).toLong())
                    .setInterpolator(android.view.animation.PathInterpolator(0.2f, 0.9f, 0.1f, 1f)).start()
            }
        }
        b.background = if (style == "air") sideGlass.apply { base = airDrawable.base; streak = 0f; active = 1f; horizonColor = airDrawable.horizonColor } else sideBlack
        if (lp.width != h || lp.height != h) { lp.width = h; lp.height = h }
        // Always on the right of the island; if there's no room there it simply stays hidden
        // (it used to jump over to the left for a moment while the island was still wide).
        val x = (pill.translationX + w / 2f + dp(IslandGeometry.SATELLITE_GAP_DP) + h / 2f).takeIf { screenW() / 2f + it + h / 2f <= screenW() - dp(6) }
        if (x == null) { stopLiquid(); b.visibility = View.GONE; return }
        lp.topMargin = topMargin + ((((if (targetH > 0) targetH else pill.height) * pill.scaleY) - h) / 2).toInt().coerceAtLeast(0)
        b.layoutParams = lp
        splitW = w; splitH = h
        splitHome = pill.translationX + w / 2f - h * 0.3f
        if (b.visibility != View.VISIBLE) {
            b.visibility = View.VISIBLE; b.translationX = x
            if (liquidUsable()) {
                // Split: grows out of the island's end, the neck stretches, pinches and lets go.
                splitX = x; splitP = 0f; applySplitLiq(); liquidTo(1f)
            } else {
                // Appear in place (fade + grow) — no flying in from the middle.
                b.alpha = 0f; b.scaleX = 0.5f; b.scaleY = 0.5f
                Motion.scaleTo(b, 1f, Motion.BOUNCY); Motion.alphaTo(b, 1f, Motion.SNAPPY)
            }
        } else if (splitRunning) splitX = x   // retarget the running split; no second animation
        else if (abs(b.translationX - x) > 0.5f) Motion.spring(b, DynamicAnimation.TRANSLATION_X, x, Motion.FLUID)
    }

    /** Apps Gilbert is holding notifications for: (logo, count, package), shown next to him. */
    private var heldSig = ""
    private val hideHeld = Runnable {
        val row = heldRow
        if (row.visibility == View.VISIBLE)
            row.animate().alpha(0f).scaleX(0.7f).scaleY(0.7f).setDuration(ms(220)).withEndAction { row.visibility = View.GONE; updateSplit() }.start()
    }

    fun setHeld(items: List<Triple<android.graphics.Bitmap?, Int, String>>) {
        if (overlayMode) return
        // Only pop up when something new arrived (not on every refresh); it shows like a reminder
        // for 5 seconds and then tucks away — Gilbert's red badge and his card still have them.
        val sig = items.joinToString { "${it.third}:${it.second}" }
        if (sig == heldSig && items.isNotEmpty()) return
        heldSig = sig
        val row = heldRow
        row.removeAllViews()
        for ((i, item) in items.take(4).withIndex()) {
            val (icon, n, pkg) = item
            // Logo + its count side by side ("[logo] 2"), each tappable.
            val f = LinearLayout(act).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(3), dp(3), dp(3), dp(3))
                setOnClickListener { buzz(); SoundFX.play(act, "pop"); onHeldTap?.invoke(pkg) }
            }
            f.addView(ImageView(act).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                if (icon != null) setImageBitmap(icon) else { setImageResource(R.drawable.ic_chat); setColorFilter(Color.WHITE) }
                outlineProvider = object : ViewOutlineProvider() {
                    override fun getOutline(view: View, outline: Outline) = outline.setRoundRect(0, 0, view.width, view.height, view.width * 0.26f)
                }
                clipToOutline = true
            }, LinearLayout.LayoutParams(dp(22), dp(22)))
            f.addView(TextView(act).apply {
                text = if (n > 99) "99+" else "$n"; textSize = 12f; setTextColor(Color.WHITE)
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginStart = dp(4) })
            row.addView(f, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { if (i > 0) marginStart = dp(2) })
        }
        if (items.size > 4) row.addView(TextView(act).apply {
            text = "+${items.size - 4}"; textSize = 11f; setTextColor(0xB3FFFFFF.toInt())
        }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginStart = dp(4) })
        val show = items.isNotEmpty() && pill.visibility == View.VISIBLE
        pill.removeCallbacks(hideHeld)
        if (show) {
            row.animate().cancel()
            row.visibility = View.VISIBLE; row.alpha = 0f; row.scaleX = 0.6f; row.scaleY = 0.6f
            row.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(ms(260)).setInterpolator(android.view.animation.OvershootInterpolator(1.3f)).start()
            pill.postDelayed(hideHeld, 5000)
        } else row.visibility = View.GONE
        row.post { positionSide() }
    }

    /** Keep the held-app logos just to the right of the island. */
    private fun positionSide() {
        if (splitOn || splitBubble.visibility == View.VISIBLE) updateSplit()
        if (overlayMode) return
        val row = heldRow
        if (row.visibility != View.VISIBLE) return
        val w = (if (targetW > 0) targetW else pill.width) * pill.scaleX
        val h = (if (targetH > 0) targetH else pill.height) * pill.scaleY
        (row.layoutParams as FrameLayout.LayoutParams).topMargin = topMargin + ((h - dp(36)) / 2).toInt().coerceAtLeast(0)
        row.requestLayout()
        // Measure first (its width was 0 before layout, which put it in the wrong place).
        row.measure(View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED), View.MeasureSpec.makeMeasureSpec(dp(36), View.MeasureSpec.EXACTLY))
        val rw = row.measuredWidth
        val sw = screenW()
        // Right of the island; if there's no room there, on its left.
        var tx = pill.translationX + w / 2f + dp(8) + rw / 2f
        if (sw / 2f + tx + rw / 2f > sw - dp(6)) tx = pill.translationX - w / 2f - dp(8) - rw / 2f
        row.animate().translationX(tx).setDuration(ms(220)).start()
    }

    /** The oblong tool strip shown when idle. */
    private val toolsRow = object : LinearLayout(act) {
        override fun onInterceptTouchEvent(e: MotionEvent) = toolsTouch(e)
        override fun onTouchEvent(e: MotionEvent): Boolean { toolsTouch(e); return true }
    }.apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER
        setPadding(dp(8), 0, dp(8), 0)
        visibility = View.GONE
    }
    private var topMargin = 0
    private var widthSpring: SpringAnimation? = null
    private var heightSpring: SpringAnimation? = null
    private var catcher: View? = null

    init {
        icon.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) =
                outline.setRoundRect(0, 0, view.width, view.height, view.width * 0.3f)
        }
        icon.clipToOutline = true
        compact.addView(icon, LinearLayout.LayoutParams(dp(22), dp(22)))
        compact.addView(label, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginStart = dp(8) })
        compact.addView(bars, LinearLayout.LayoutParams(dp(22), dp(16)).apply { marginStart = dp(6) })
        compact.addView(trailing, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginStart = dp(6) })
        compact.addView(accessorySlot, LinearLayout.LayoutParams(dp(22), dp(22)).apply { marginStart = dp(6) })
        pill.addView(airGlass, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        pill.addView(compact, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT, Gravity.TOP))
        pill.addView(peekView, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT, Gravity.TOP))
        pill.addView(expandedView, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.TOP))
        pill.addView(toolsRow, FrameLayout.LayoutParams(MATCH_PARENT, dp(36), Gravity.TOP))
        pill.addView(borderView, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        pill.addView(face, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        pill.addView(edge, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        root.addView(pill, FrameLayout.LayoutParams(dp(120), dp(36), Gravity.TOP or Gravity.CENTER_HORIZONTAL))
        badgeDot.elevation = pill.elevation + dp(1)
        root.addView(badgeDot, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.TOP or Gravity.START))
        // Follow the island every frame it draws (cheap: only moves the badge when something changed).
        pill.viewTreeObserver.addOnPreDrawListener { if (badgeDot.count > 0 || badgeDot.visibility == View.VISIBLE) placeBadge(); true }

        val detector = GestureDetector(act, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent) = true
            override fun onSingleTapUp(e: MotionEvent): Boolean {
                if (peeking) { tapPeek(); return true }
                val cur = current()
                // Tap music: the player opens right in the island. Tap anything else: its app.
                if (!expanded && cur?.open != null && cur.media == null) { buzz(); cur.open.invoke(); return true }
                if (expanded) collapse() else if (cur == null && canPeek()) peek()
                else if (cur == null) {
                    // Tap Gilbert: his card. (The tools still open from the camera strip.)
                    val gil = onFaceTap
                    if (faceOn && face.visibility == View.VISIBLE && gil != null) { buzz(); gil() }
                    else if (toolsOn) toggleTools() else showQuick()
                } else expand()
                return true
            }
            override fun onLongPress(e: MotionEvent) {
                if (peeking) return
                buzz()
                // Long-press a live activity: it expands into its full panel.
                if (!expanded && current() != null) { expand(); return }
                if (expanded) { collapse(); onVolume(); return }
                // Locked in place (Settings › Dynamic Island › Lock Position): no moving, just the volume.
                if (locked) { if (overlayMode) collapse(); onVolume(); return }
                // Over other apps: hold and drag to move the island out of the way (the whole window moves).
                if (overlayMode && onWindowDrag != null) {
                    windowDragging = true
                    Motion.scaleTo(pill, sizeScale * 1.08f, Motion.SNAPPY)
                    return
                }
                if (overlayMode) { collapse(); onVolume(); return }
                // Long-press and drag to move the island; let go without moving for volume.
                dragging = true
                Motion.scaleTo(pill, sizeScale * 1.12f, Motion.SNAPPY)
            }
            override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
                if (e1 == null) return false
                val dx = e2.x - e1.x; val dy = e2.y - e1.y
                // Peek open: swipe sideways to choose a function (it stays), swipe up or down to close.
                if (peeking) {
                    if (abs(dx) > abs(dy) && abs(dx) > dp(24)) stepPeek(if (dx < 0) 1 else -1)
                    else if (abs(dy) > dp(24)) { buzz(); endPeek() }
                    return true
                }
                // Resting island: a sideways swipe opens the peek on the next function.
                if (!expanded && current() == null && canPeek() && abs(dx) > abs(dy) && abs(dx) > dp(24)) {
                    peek(); stepPeek(if (dx < 0) 1 else -1); return true
                }
                if (abs(dy) > abs(dx) && dy > dp(30) && !expanded && current() != null) { expand(); return true }
                if (abs(dy) > abs(dx) && dy < -dp(30) && !expanded) {
                    // Swipe up: dismiss a short pop-up (the previous activity returns).
                    val c = current()
                    if (c != null && c.id in transientIds) { buzz(); remove(c.id); return true }
                }
                if (abs(dy) > abs(dx) && dy > dp(30)) {
                    // Pull down: quick controls (the assistant is one of the buttons).
                    if (quickActions != null) { if (!quickMode) { collapse(false); showQuick() } }
                    else { buzz(); collapse(); onAssistant() }
                    return true
                }
                if (abs(dx) > abs(dy) && abs(dx) > dp(30)) {
                    cycle(if (dx < 0) 1 else -1); return true
                }
                if (dy < -dp(30) && expanded) { collapse(); return true }
                return false
            }
        })
        pill.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ -> v.pivotX = v.width / 2f; v.pivotY = 0f }
        pill.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) { syncLiquid() }
            override fun onViewDetachedFromWindow(v: View) { syncLiquid(); endPeek(false) }
        })
        pill.setOnTouchListener { _, e ->
            // Open island: push it up and it follows your finger; let go to close (or it springs back).
            if (swipeDrag(e, detector)) return@setOnTouchListener true
            if (e.actionMasked == MotionEvent.ACTION_DOWN) {
                downRawX = e.rawX; downRawY = e.rawY
                // Three quick taps: hide the island completely (and its touch area) so it's out of the way.
                val now = android.os.SystemClock.uptimeMillis()
                tapTimes.add(now); while (tapTimes.size > 3) tapTimes.removeAt(0)
                val hide = onTripleTap
                if (hide != null && tapTimes.size == 3 && now - tapTimes[0] < 650) {
                    tapTimes.clear(); buzz(); collapse(false); hide(); return@setOnTouchListener true
                }
            }
            // Instant press feedback (like iOS): the island dips under your finger and springs back.
            if (e.actionMasked == MotionEvent.ACTION_DOWN && !expanded && !dragging && !windowDragging && !toolsMode)
                Motion.scaleTo(pill, sizeScale * 0.94f, Motion.SNAPPY)
            if (windowDragging) windowDrag(e) else if (dragging) drag(e) else detector.onTouchEvent(e)
            if ((e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL) &&
                !expanded && !dragging && !windowDragging && !toolsMode)
                Motion.scaleTo(pill, sizeScale, Motion.BOUNCY)
            true
        }
    }

    // ---------------------------------------------------------------- Swipe up to close (follows the finger)
    /** Settings › Dynamic Island › Swipe Up to Close. */
    var swipeCollapse = true
    private var swDown = false
    private var swActive = false
    private var swX = 0f
    private var swY = 0f
    private var swVel: android.view.VelocityTracker? = null
    private val swSlop by lazy { android.view.ViewConfiguration.get(act).scaledTouchSlop }

    /** Returns true while it owns the gesture (then the tap / hold / fling detector gets nothing). */
    private fun swipeDrag(e: MotionEvent, det: GestureDetector): Boolean {
        if (!swipeCollapse || toolsMode || dragging || windowDragging) { swActive = false; return false }
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                swDown = expanded; swActive = false; swX = e.rawX; swY = e.rawY
                swVel?.recycle(); swVel = if (expanded) android.view.VelocityTracker.obtain() else null
                swVel?.addMovement(e)
                return false
            }
            MotionEvent.ACTION_MOVE -> {
                if (!swDown || !expanded) return false
                swVel?.addMovement(e)
                val up = swY - e.rawY
                if (!swActive) {
                    if (up > swSlop && up > abs(e.rawX - swX) * 1.2f) {
                        swActive = true
                        measure("Swipe", 1500)
                        // The hold / tap underneath is cancelled: no accidental open or volume panel.
                        val c = MotionEvent.obtain(e).apply { action = MotionEvent.ACTION_CANCEL }
                        det.onTouchEvent(c); c.recycle()
                        Motion.cancel(pill)
                        expandedView.animate().cancel()
                    } else return false
                }
                val (sx, sy, a) = CollapseGesture.look(CollapseGesture.progress(up - swSlop, dp(150).toFloat()))
                pill.scaleX = sx; pill.scaleY = sy
                expandedView.alpha = a
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val was = swActive
                swActive = false; swDown = false
                if (!was) { swVel?.recycle(); swVel = null; return false }
                swVel?.addMovement(e)
                swVel?.computeCurrentVelocity(1000)
                val vy = swVel?.yVelocity ?: 0f
                swVel?.recycle(); swVel = null
                val p = CollapseGesture.progress(swY - e.rawY - swSlop, dp(150).toFloat())
                val close = e.actionMasked == MotionEvent.ACTION_UP &&
                    CollapseGesture.closes(p, vy, android.view.ViewConfiguration.get(act).scaledMinimumFlingVelocity * 6f)
                if (close && expanded) { buzz(); collapse() }   // continues from the pushed shape
                else {
                    // Not far enough (or pulled back down): springs back open.
                    Motion.scaleTo(pill, 1f, Motion.FLUID)
                    expandedView.animate().alpha(1f).setStartDelay(0).setDuration(ms(160)).start()
                }
                return true
            }
        }
        return swActive
    }

    /** Called on three quick taps (hide the island out of the way). Null = off. */
    var onTripleTap: (() -> Unit)? = null
    private val tapTimes = ArrayList<Long>()

    /** True if a screen point lands on the island (so the home swipe-down ignores it). */
    fun hit(rawX: Float, rawY: Float): Boolean {
        if (pill.visibility != View.VISIBLE) return false
        val loc = IntArray(2)
        pill.getLocationOnScreen(loc)
        return rawX >= loc[0] - dp(10) && rawX <= loc[0] + pill.width + dp(10) &&
            rawY >= loc[1] - dp(10) && rawY <= loc[1] + pill.height + dp(14)
    }

    /** Over other apps: moves the island's own window (dx, dy since the press; done = let go). */
    var onWindowDrag: ((Float, Float, Boolean) -> Unit)? = null
    private var windowDragging = false

    private fun windowDrag(e: MotionEvent) {
        when (e.actionMasked) {
            MotionEvent.ACTION_MOVE -> onWindowDrag?.invoke(e.rawX - downRawX, e.rawY - downRawY, false)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                windowDragging = false
                Motion.scaleTo(pill, sizeScale, Motion.BOUNCY)
                buzz()
                onWindowDrag?.invoke(e.rawX - downRawX, e.rawY - downRawY, true)
            }
        }
    }

    private fun drag(e: MotionEvent) {
        when (e.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                pill.translationX = offsetX + (e.rawX - downRawX)
                pill.translationY = e.rawY - downRawY
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                dragging = false
                val dx = pill.translationX - offsetX
                val dy = pill.translationY
                Motion.scaleTo(pill, sizeScale, Motion.BOUNCY)
                if (abs(dx) < dp(8) && abs(dy) < dp(8)) {
                    pill.translationX = offsetX; pill.translationY = 0f
                    onVolume()
                } else {
                    buzz()
                    offsetX += dx
                    onMoved?.invoke(dx, dy)
                }
            }
        }
    }

    fun setTopInset(px: Int) {
        pill.translationY = 0f
        topMargin = px
        (pill.layoutParams as FrameLayout.LayoutParams).topMargin = px
        pill.requestLayout()
    }

    /** Decides which activities may appear (from Settings › Island Content). */
    var allow: (String) -> Boolean = { true }
    /** Length of short pop-ups (0 = use the caller's own length). */
    var popupMs = 0L

    fun ids(): Set<String> = activities.keys.toSet()

    // ---- Look & feel (Settings › Dynamic Island)
    /** Size of the small island, 0.8..1.3. */
    var sizeScale = 1f
    /** black | glass | outline | color | lens | air */
    var style = "black"
    /** spring | fade | slide | zoom */
    var anim = "spring"
    /** Sideways position (px) from the centre. */
    var offsetX = 0f
    /** Locked in place: long-press doesn't move it (on the Home Screen or over apps). */
    var locked = false
        set(v) { field = v; mirror?.locked = v }
    private val sheen = IslandSheen(act.resources.displayMetrics.density)
    /** Privacy dots: orange = microphone in use, green = a camera in use (by any app). */
    fun setPrivacy(mic: Boolean, cam: Boolean) {
        mirror?.setPrivacy(mic, cam)
        if (sheen.mic == mic && sheen.cam == cam) return
        sheen.mic = mic; sheen.cam = cam
        pill.foreground = sheen
        sheen.invalidateSelf(); pill.invalidate()
        // Make room for the dots so they never sit on top of a count or label.
        compact.setPadding(dp(8), 0, dp(12) + privacySlot(), 0)
        if (!expanded) refresh()
    }

    /** Extra width at the right end of the small island for the mic/camera dots. */
    private fun privacySlot(): Int = OverlayGeometry.privacySlotPx(sheen.mic, sheen.cam, act.resources.displayMetrics.density)
    /** Called after you long-press and drag the island somewhere new (dx, dy in px). */
    var onMoved: ((Float, Float) -> Unit)? = null

    private var dragging = false
    private var downRawX = 0f
    private var downRawY = 0f

    /** Re-apply size, colour style and position. */
    fun applyLook() {
        val r = (pill.background as? GradientDrawable)?.cornerRadius ?: dp(18).toFloat()
        pill.background = GradientDrawable().apply {
            cornerRadius = r
            when (style) {
                // Open (music player, etc.): nearly solid so nothing behind shows through the text.
                "glass" -> { setColor(Color.argb(if (expanded) 248 else 175, 18, 18, 20)); setStroke(maxOf(1, dp(1)), Color.argb(80, 255, 255, 255)) }
                "outline" -> { setColor(Color.BLACK); setStroke(maxOf(2, dp(2)), ThemeEngine.alpha(ThemeEngine.accent, 220)) }
                "color" -> setColor(IconFactory.blend(Color.BLACK, ThemeEngine.accent, 0.38f))
                // Lens: deep glass, almost black in the middle so the camera disappears into it.
                "lens" -> { setColor(Color.argb(if (expanded) 252 else 245, 6, 6, 10)); setStroke(maxOf(1, dp(1)), Color.argb(60, 255, 255, 255)) }
                // iPhone Air glass: a dark glass orb that lightens toward the bottom. Opened panels
                // stay dark glass so text and controls stay easy to read.
                "air" -> setColor(Color.BLACK)
                else -> setColor(Color.BLACK)
            }
        }
        sheen.lens = style == "lens" && !expanded
        // Air Glass orb: shown on the resting island, faded out while a panel is open (dark glass there).
        val airOn = style == "air" && !toolsMode
        syncLiquid()
        val wasAir = airGlass.visibility == View.VISIBLE && airGlass.alpha > 0.5f
        if (airOn) {
            if (airGlass.visibility != View.VISIBLE) { airGlass.alpha = 0f; airGlass.visibility = View.VISIBLE }
            airGlass.animate().alpha(1f).setDuration((220 * Motion.scale).toLong()).start()
            // The rainbow light glides across once whenever the island settles back, then keeps drifting gently.
            if (expanded) stopDrift() else if (!wasAir && !shimmering) shimmer() else startDrift()
            if (liquidOn) pill.post { kickLiquid() }
        } else if (airGlass.visibility == View.VISIBLE) {
            stopDrift()
            airGlass.animate().alpha(0f).setDuration((140 * Motion.scale).toLong())
                .withEndAction { if (!(style == "air" && !toolsMode)) airGlass.visibility = View.GONE }.start()
        }
        pill.foreground = sheen
        sheen.invalidateSelf()
        if (!expanded && !dragging && !toolsMode) {
            pill.pivotY = 0f
            pill.scaleX = sizeScale; pill.scaleY = sizeScale
            pill.translationX = offsetX
        }
        if (toolsMode) applyToolsLook()
    }

    /** Drops anything that is no longer allowed. */
    fun applyFilter() {
        mirror?.applyFilter()
        val gone = activities.keys.filter { !allow(it) }
        if (gone.isNotEmpty()) { gone.forEach { activities.remove(it) }; refresh() }
    }

    /** Keep a small empty island at the top even when nothing is happening (like iPhone). */
    var alwaysShow = false
    /** Tools shown in the oblong island when nothing is playing (null = off). */
    var idleTools: (() -> List<QuickAction>)? = null
    // Tools bar look (set from Settings › Dynamic Island › Island Tools).
    var toolsScale = 1f
    var toolsColor = Color.BLACK
    var toolsStroke = 0
    var toolsIcon = Color.WHITE
    var toolsShape = "pill"
    var toolsAngle = 0f
    var toolsDx = 0f
    var toolsDy = 0f
    /** Called after you drag the tools bar somewhere new (dx, dy in px from its normal spot). */
    var onToolsMoved: ((Float, Float) -> Unit)? = null
    private var toolsMode = false
    private val toolsOn get() = idleTools != null
    /** Buttons shown when you pull the island down (flashlight, silent, rotation…). */
    var quickActions: (() -> List<QuickAction>)? = null
    private var quickMode = false

    /** A second island (floating over other apps) that copies everything shown here. */
    var mirror: DynamicIsland? = null
    /** True for the floating copy: it lives in its own small window over other apps. */
    var overlayMode = false
    /** Called when the island appears (true) or goes away (false). */
    var onShownChanged: ((Boolean) -> Unit)? = null
    fun isExpanded() = expanded
    /** Is the island on screen right now? */
    fun shownNow() = pill.visibility == View.VISIBLE
    /** Width of the open panel in px (the over-apps window keeps room for it). */
    fun expandedWidthPx() = minOf(screenW() - dp(if (overlayMode) 76 else 28), dp(372))

    fun snapshot(): List<IslandActivity> = activities.values.toList()

    private fun screenW() = if (overlayMode) act.resources.displayMetrics.widthPixels else root.width

    fun put(a: IslandActivity) {
        mirror?.put(a)
        putLocal(a)
        onChanged?.invoke()
    }

    /** Something was added, updated or removed (the landscape dock refreshes its values). */
    var onChanged: (() -> Unit)? = null

    /**
     * An urgent, home-only activity (ODIN'S VAULT warning): it takes the island and opens it, even
     * over an open panel. Other activities stay in memory. Not mirrored over apps.
     */
    fun showUrgent(a: IslandActivity) {
        val wasNew = !activities.containsKey(a.id)
        transientIds += a.id
        putLocal(a)
        if (expanded && openNow()?.id != a.id) collapse(animate = false)
        if (!expanded) { if (wasNew) index = 0; expand() }
    }
    fun isOpenOn(id: String) = expanded && openNow()?.id == id

    /** Music apps hand over a fresh copy of the same album art every update — treat it as the same picture. */
    private fun sameIcon(x: Bitmap?, y: Bitmap?): Boolean {
        if (x === y) return true
        if (x == null || y == null || x.width != y.width || x.height != y.height) return false
        return runCatching { x.sameAs(y) }.getOrDefault(false)
    }

    /** Same layout as before (only text/time changed)? Then we can update in place. */
    private fun sameShape(o: IslandActivity, a: IslandActivity) =
        sameIcon(o.icon, a.icon) && o.iconRes == a.iconRes && o.title == a.title &&
            // Music play ⇄ pause is an in-place update: it used to rebuild the open player (it
            // jumped back / went blank right after you tapped Pause).
            (o.showBars == a.showBars || (o.media != null && a.media != null)) &&
            (o.media == null) == (a.media == null) && o.actions.map { it.first } == a.actions.map { it.first }

    private fun putLocal(a: IslandActivity) {
        if (!allow(a.id)) { removeLocal(a.id); return }
        // Fast path: a ticking timer/clock just changes its numbers — no relayout, no rebuild.
        val old = activities[a.id]
        if (old != null && sameShape(old, a) && pill.visibility == View.VISIBLE && enabled) {
            activities[a.id] = a
            if ((if (expanded) openNow() else current()) === a) {
                if (!expanded) {
                    bind(a)
                    val w = compactWidth(a)
                    val h = compactHeight(a)
                    if (abs(w - pill.width) > dp(6) || abs(h - pill.height) > dp(4)) animateSize(w, h, dp(18).toFloat())
                } else if (a.media == null) {
                    expSubtitle?.text = a.subtitle
                    a.trailing?.let { t -> expTrailing?.let { if (it.text?.toString() != t) it.text = t } }
                }
            }
            return
        }
        val isNew = !activities.containsKey(a.id)
        activities[a.id] = a
        if (isNew) {
            hidden.remove(a.id)
            // The most important activity (or a short pop-up) takes the main capsule.
            index = 0
            if (visibleList().firstOrNull()?.id == a.id) pill.post { edge.trace(a.accent) }
        }
        while (activities.size > 3) {
            val drop = activities.keys.firstOrNull { it != pinnedId && it != a.id } ?: activities.keys.first()
            activities.remove(drop)
        }
        refresh()
    }

    fun remove(id: String) {
        mirror?.remove(id)
        removeLocal(id)
    }

    private fun removeLocal(id: String) {
        transientIds.remove(id)
        // The interrupted activity comes back into the main capsule.
        if (activities.remove(id) != null) { index = 0; refresh(); onChanged?.invoke() }
    }

    /** Show something briefly (e.g. charging started), then let it go. */
    fun flash(a: IslandActivity, millis: Long) {
        mirror?.flash(a, millis)
        if (!allow(a.id)) return
        transientIds += a.id
        putLocal(a)
        onChanged?.invoke()
        // Air Glass: the rainbow sweeps across as the island turns into the notification.
        if (style == "air" && airGlass.visibility == View.VISIBLE) vibrateRainbow()
        val ms = if (popupMs > 0) popupMs else millis
        pill.postDelayed({ if (activities[a.id] === a) removeLocal(a.id) }, ms)
    }

    /**
     * While a game is on screen the island steps aside (like iPhone): only music and notification
     * pop-ups may show. With nothing to show it fades away, and it fades back in when a
     * notification arrives; music keeps it on screen.
     */
    var gameQuiet = false
        set(v) { if (field != v) { field = v; if (v && expanded) collapse(animate = false); refresh() } }

    private fun allowedNow(a: IslandActivity) = !gameQuiet || a.media != null || a.id == "note" || a.id == "timerdone" ||
        a.id.startsWith("ongoing:call:") || a.id.startsWith("ongoing:assistant:")

    private fun visibleList() = IslandPriority.sort(
        activities.values.filter { it.id !in hidden && allowedNow(it) },
        { it.id }, { it.media != null }, transientIds, priorityOrder)

    private fun cycle(dir: Int) {
        val list = visibleList()
        if (list.size <= 1) {
            // Only one activity: swiping tucks it away until something new happens.
            list.firstOrNull()?.let { hidden += it.id }
        } else {
            val from = if (expanded) openNow() else current()
            val at = list.indexOfFirst { it.id == from?.id }.coerceAtLeast(0)
            index = (at + dir + list.size) % list.size
            if (expanded) setOpen(list[index].id, "user swiped")
            // What you swipe to stays: it's remembered by name, not by position in the list.
            if (keepSwipe) pinId(list[index].id)
        }
        buzz()
        refresh()
        // Switch activities with a short slide + crossfade inside the same shape (~200 ms). The old
        // 55° card flip turned the content edge-on, so it looked dimmed or gone for a moment.
        measure("Switch", 300)
        if (expanded) {
            // Open panel: the new activity's content slides/crossfades inside the same contour. The
            // small (compact) header stays hidden — animating it here is what left two headers
            // stacked on the open Calendar / Microphone / Steps panels.
            compact.animate().cancel(); compact.alpha = 0f
            if (Motion.scale > 0f) {
                expandedView.animate().cancel()
                expandedView.translationX = dir * dp(18).toFloat(); expandedView.alpha = 0.2f
                expandedView.animate().translationX(0f).alpha(1f).setStartDelay(0).setDuration(ms(210))
                    .setInterpolator(android.view.animation.PathInterpolator(0.2f, 0.9f, 0.1f, 1f)).start()
            }
        } else if (Motion.scale > 0f) {
            compact.animate().cancel()
            compact.rotationY = 0f
            compact.translationX = dir * dp(14).toFloat(); compact.alpha = 0.35f
            compact.animate().translationX(0f).alpha(1f).setDuration(ms(200))
                .setInterpolator(android.view.animation.PathInterpolator(0.2f, 0.9f, 0.1f, 1f)).start()
        }
    }

    /** Spring a rotation (3D) like the rest of the island's motion. */
    private fun spin(v: View, prop: DynamicAnimation.ViewProperty, from: Float, stiff: Float = 320f, damp: Float = 0.62f) {
        if (Motion.scale <= 0f) { prop.setValue(v, 0f); return }
        prop.setValue(v, from)
        SpringAnimation(v, prop, 0f).apply {
            spring.stiffness = (stiff / (Motion.scale * Motion.scale)).coerceIn(30f, 5000f)
            spring.dampingRatio = damp
            start()
        }
    }

    // ---------------------------------------------------------------- Space-tied reveal (C02)
    /** Space-tied reveal on/off (Settings › Dynamic Island › Reveal Rows As They Fit). */
    var revealBySpace = true
    /** The open panel's rows with their bottom edge in the panel's coordinates (row 0 = header). */
    private fun forEachRow(fn: (View, Int, Int) -> Unit) {
        val n = expandedView.childCount
        val only = if (n == 1) expandedView.getChildAt(0) else null
        if (only is LinearLayout && only.orientation == LinearLayout.VERTICAL && only.childCount > 1) {
            for (i in 0 until only.childCount) { val c = only.getChildAt(i); fn(c, i, only.top + c.bottom) }
        } else for (i in 0 until n) { val c = expandedView.getChildAt(i); fn(c, i, c.bottom) }
    }
    private fun rowHidden(y: Float): Boolean {
        if (!revealBySpace || visH <= 0 || revealBase.isEmpty()) return false
        var hidden = false
        forEachRow { v, i, bottom -> if (i > 0 && y >= bottom - v.height && y <= bottom && v.alpha < 0.99f) hidden = true }
        return hidden
    }
    /** Rows after the header start hidden; each appears only once it fits whole inside the shape. */
    /** Each managed row's own (design) opacity, so dimmed rows stay dimmed after the reveal. */
    private val revealBase = java.util.WeakHashMap<View, Float>()
    private fun prepareReveal(zero: Boolean = true) {
        revealBase.clear()
        if (!revealBySpace || Motion.scale <= 0f || calmNow()) return
        forEachRow { v, i, _ ->
            if (i == 0) return@forEachRow
            v.animate().cancel(); v.translationY = 0f; v.rotationX = 0f
            revealBase[v] = if (v.alpha > 0f) v.alpha else 1f
            if (zero) v.alpha = 0f
        }
    }
    /**
     * Called every frame of the size morph: a row's opacity follows how much room there is for
     * it (0 until its whole height fits, fully visible ~10 dp later). No fixed delays, no
     * half-cut ruler or button; when closing, rows fade before the shape cuts into them.
     */
    private fun reveal() {
        if (!revealBySpace || expandedView.visibility != View.VISIBLE || quickMode) return
        if (revealBase.isEmpty()) return
        if (visH <= 0) { for ((v, a) in revealBase) v.alpha = a; revealBase.clear(); return }
        if (expandedView.isLayoutRequested || expandedView.height == 0) return
        val room = visH - expandedView.top - expandedView.translationY
        val fade = dp(10).toFloat()
        forEachRow { v, i, bottom ->
            val base = revealBase[v] ?: return@forEachRow
            if (i > 0) v.alpha = base * PanelReveal.rowAlpha(room, bottom, fade)
        }
    }

    /** Contents of the big island cascade in, each tipping forward in 3D. */
    private fun cascade(group: android.view.ViewGroup) {
        if (Motion.scale <= 0f) return
        for (i in 0 until group.childCount) {
            val ch = group.getChildAt(i)
            ch.cameraDistance = 8000f * act.resources.displayMetrics.density
            ch.rotationX = 0f
            // The header (artwork + title) is there from the first frame and simply grows with the
            // surface; the rest follows quickly inside the clip. (It used to fade in from nothing over
            // up to ~0.8 s, so the panel looked empty while it opened.)
            if (i == 0) { ch.animate().cancel(); ch.alpha = 1f; ch.translationY = 0f; continue }
            ch.alpha = 0f; ch.translationY = -dp(4).toFloat()
            ch.animate().alpha(1f).translationY(0f)
                .setStartDelay(((40 + (i - 1) * 25).coerceAtMost(120) * Motion.scale).toLong())
                .setDuration((200 * Motion.scale).toLong())
                .setInterpolator(android.view.animation.PathInterpolator(0.2f, 0.9f, 0.1f, 1f)).start()
        }
    }

    private fun buzz() {
        if (haptics()) pill.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
    }

    /** Keep the activity you swiped to, instead of the island switching back on its own. */
    var keepSwipe = true
        set(v) { field = v; if (!v) pinnedId = null }
    /** The activity you chose by swiping (null = most important first). */
    var pinnedId: String? = null
        set(v) { if (field != v) { field = v; mirror?.pinnedId = v; if (pill.isAttachedToWindow) refresh() } }
    /** Saves your choice (and tells the other copy of the island). */
    var onPinned: ((String?) -> Unit)? = null
    private fun pinId(id: String?) { pinnedId = id; onPinned?.invoke(id) }

    /**
     * The activity whose panel is open. While the island is open it stays on what you opened (or
     * swiped to): a new event, a timer tick or a microphone update no longer swaps the open panel
     * underneath you. Settings › Dynamic Island › Keep Open Panel.
     */
    private var openId: String? = null
    var keepOpenPanel = true
    private fun setOpen(id: String?, why: String) {
        if (openId == id) return
        openId = id
        if (IslandFrames.on) android.util.Log.d("Island", "open panel -> $id ($why)")
    }
    /** What the open panel shows: the locked activity while it still exists, else the normal choice. */
    private fun openNow(): IslandActivity? {
        val normal = current()
        if (!expanded || quickMode || !keepOpenPanel) return normal
        return PanelReveal.openPanel(openId, activities.keys, normal?.id)?.let { activities[it] } ?: normal
    }

    private fun current(): IslandActivity? {
        val list = visibleList()
        if (list.isEmpty()) return null
        // Your swiped choice wins over the list order. A short pop-up (notification, charging…)
        // still shows briefly, then the island goes straight back to your choice.
        val pin = pinnedId
        if (keepSwipe && pin != null && list.none { it.id in transientIds }) {
            val i = list.indexOfFirst { it.id == pin }
            if (i >= 0) index = i
        }
        index = index.coerceIn(0, list.size - 1)
        // The info pill (weather, steps…) steps aside while the tools are open.
        if (toolsOpen) return null
        return list[index]
    }

    private fun refresh() {
        pill.post { updateAirBeats() }
        // Something live arrived (or the island opened): the peek steps aside.
        if (peeking && (expanded || current() != null || !canPeek())) endPeek(false)
        val a = current()
        setAirActive(expanded || a != null)
        if (a?.media == null) useBeats(false)
        if (!enabled || (a == null && (gameQuiet || (!alwaysShow && !toolsOn && !faceOn)))) {
            toolsRow.visibility = View.GONE
            if (expanded) collapse(animate = false)
            if (pill.visibility == View.VISIBLE) {
                val a = pill.animate().alpha(0f).setDuration((280 * Motion.scale).toLong())
                    .setInterpolator(android.view.animation.PathInterpolator(0.4f, 0f, 0.2f, 1f))
                when (anim) {
                    "fade" -> {}
                    "slide" -> a.translationY(-dp(50).toFloat())
                    "3d" -> a.rotationX(-55f).scaleX(0.88f * sizeScale).scaleY(0.88f * sizeScale)
                    else -> a.scaleX(0.7f * sizeScale).scaleY(0.7f * sizeScale)
                }
                a.withEndAction { pill.visibility = View.GONE; pill.translationY = 0f; OverlayZones.setIsland(0); onShownChanged?.invoke(false); syncLiquid() }.start()
            }
            return
        }
        if (a == null) compact.visibility = View.INVISIBLE else { compact.visibility = View.VISIBLE; bind(a) }
        if (pill.visibility != View.VISIBLE && calmNow()) {
            // Switching apps: the island is simply already there — no swing-in, no growing.
            pill.visibility = View.VISIBLE
            onShownChanged?.invoke(true)
            syncLiquid()
            pill.animate().cancel(); Motion.cancel(pill)
            pill.alpha = 1f; pill.rotationX = 0f; pill.translationY = 0f
            pill.scaleX = sizeScale; pill.scaleY = sizeScale; pill.translationX = offsetX
        } else if (pill.visibility != View.VISIBLE) {
            pill.visibility = View.VISIBLE
            onShownChanged?.invoke(true)
            syncLiquid()
            pill.alpha = 0f
            pill.translationX = offsetX
            when (anim) {
                "fade" -> {
                    pill.scaleX = sizeScale; pill.scaleY = sizeScale
                    pill.animate().alpha(1f).setDuration((360 * Motion.scale).toLong())
                        .setInterpolator(android.view.animation.DecelerateInterpolator(1.6f)).start()
                }
                "slide" -> {
                    pill.scaleX = sizeScale; pill.scaleY = sizeScale
                    Motion.spring(pill, DynamicAnimation.TRANSLATION_Y, 0f, Motion.FLUID, start = -dp(50).toFloat())
                    Motion.alphaTo(pill, 1f, Motion.SNAPPY)
                }
                "3d" -> {
                    // Swings down from the top edge in 3D, then settles with a soft bounce.
                    pill.scaleX = sizeScale * 0.92f; pill.scaleY = sizeScale * 0.92f
                    spin(pill, DynamicAnimation.ROTATION_X, -60f, 220f, 0.74f)
                    Motion.scaleTo(pill, sizeScale, Motion.FLUID)
                    pill.animate().alpha(1f).setDuration((300 * Motion.scale).toLong())
                        .setInterpolator(android.view.animation.DecelerateInterpolator(1.6f)).start()
                }
                "zoom" -> {
                    pill.scaleX = 0f; pill.scaleY = 0f
                    pill.animate().scaleX(sizeScale).scaleY(sizeScale).alpha(1f)
                        .setInterpolator(android.view.animation.PathInterpolator(0.2f, 0.9f, 0.1f, 1f))
                        .setDuration((380 * Motion.scale).toLong()).start()
                }
                else -> {
                    pill.scaleX = 0.6f * sizeScale; pill.scaleY = 0.6f * sizeScale
                    Motion.scaleTo(pill, sizeScale, Motion.FLUID)
                    Motion.alphaTo(pill, 1f, Motion.SNAPPY)
                }
            }
        }
        if (quickMode) return
        if (peeking) { compact.visibility = View.INVISIBLE; return }
        showTools(a == null && !expanded && toolsOn && toolsOpen)
        showFace(a == null && !expanded && faceOn && !(toolsOn && toolsOpen))
        if (!expanded) animateSize(if (a == null) idleW() else compactWidth(a), if (a == null) idleH() else compactHeight(a),
            if (a == null) idleH() / 2f else dp(18).toFloat())
        else if (a != null) {
            val open = openNow() ?: a
            // Only rebuild the open panel when it is really a different activity or a new layout;
            // unrelated events (another activity ticking/arriving) leave it alone.
            if (open.id != boundId || open !== boundAct) bindExpanded(open)
        } else collapse()
        parkAtCamera(a == null && !expanded && toolsOn && !toolsOpen && !faceOn)
    }

    /** While Search is open the island (tools) fades away, and comes back when it closes. */
    fun setSearching(on: Boolean) {
        searching = on
        // The side bubble and the peek get out of the way of the search bar too.
        if (on) endPeek(false)
        updateSplit()
        pill.animate().cancel()
        if (pill.visibility != View.VISIBLE) return
        pill.animate().alpha(if (on) 0f else 1f).scaleX(sizeScale * (if (on) 0.9f else 1f)).scaleY(sizeScale * (if (on) 0.9f else 1f))
            .setDuration(ms(if (on) 180 else 280)).start()
        pill.isEnabled = !on
    }
    private var searching = false
    private var shimmering = false
    /**
     * For a moment after the island (re)appears on a new screen — opening an app, going home —
     * it takes its place and size instantly instead of animating there, so it stays put.
     */
    private var calmUntil = 0L
    fun settleInstantly(ms: Long = 700) { calmUntil = android.os.SystemClock.uptimeMillis() + ms }
    private fun calmNow() = android.os.SystemClock.uptimeMillis() < calmUntil

    /** Music beat: the rainbow line jumps with the bass (Air Glass, while a song plays). */
    private val airBeat: (Float) -> Unit = { s -> kickRainbow(s) }
    private var airBeatsOn = false
    private fun updateAirBeats() {
        val want = style == "air" && enabled && pill.visibility == View.VISIBLE &&
            activities.values.any { it.media?.playing() == true }
        if (want == airBeatsOn) return
        airBeatsOn = want
        if (want) { Beats.listeners += airBeat; Beats.start(act) } else { Beats.listeners -= airBeat; Beats.stop() }
    }
    private fun kickRainbow(strength: Float) {
        if (Motion.scale <= 0f || airGlass.visibility != View.VISIBLE || !airGlass.isShown) return
        // Don't cut short a bigger ripple (a notification).
        if (wobbleAnim?.isRunning == true && airDrawable.wobble > strength * 0.5f) return
        wobbleAnim?.cancel()
        val amp = (0.35f + 0.55f * strength).coerceIn(0f, 0.9f)
        val t0 = airDrawable.wobbleT
        wobbleAnim = android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
            duration = (420 * Motion.scale).toLong()
            interpolator = android.view.animation.LinearInterpolator()
            addUpdateListener {
                val p = it.animatedValue as Float
                airDrawable.wobble = amp * (1f - p) * (1f - p)
                airDrawable.wobbleT = t0 + p * 16f
                airGlass.invalidate()
            }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(a: android.animation.Animator) { airDrawable.wobble = 0f; airGlass.invalidate() }
            })
            start()
        }
    }
    /** Notification pop: the rainbow line ripples like a plucked string, then settles. */
    private var wobbleAnim: android.animation.ValueAnimator? = null
    private fun vibrateRainbow() {
        if (Motion.scale <= 0f) return
        wobbleAnim?.cancel()
        val shown = airDrawable.streak
        if (shown < 1f) airDrawable.streak = 1f   // lyrics mode: the line flashes back for the ripple
        wobbleAnim = android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
            duration = (950 * Motion.scale).toLong()
            interpolator = android.view.animation.LinearInterpolator()
            addUpdateListener {
                val p = it.animatedValue as Float
                airDrawable.wobble = (1f - p) * (1f - p)
                airDrawable.wobbleT = p * 42f
                if (lyricGlow) airDrawable.streak = if (p < 0.75f) 1f else (1f - p) * 4f
                airGlass.invalidate()
            }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(a: android.animation.Animator) {
                    airDrawable.wobble = 0f
                    if (lyricGlow) airDrawable.streak = 0f
                    airGlass.invalidate()
                }
            })
            start()
        }
    }
    /** The rainbow line drifts slowly back and forth (and breathes) while the Air orb is showing. */
    private var drift: android.animation.ValueAnimator? = null
    private fun startDrift() {
        if (Motion.scale <= 0f || drift?.isRunning == true || shimmering) return
        drift = android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 5200
            repeatCount = android.animation.ValueAnimator.INFINITE
            interpolator = android.view.animation.LinearInterpolator()
            addUpdateListener {
                if (!airGlass.isShown || airDrawable.active >= 0.99f) return@addUpdateListener
                val t = it.animatedValue as Float * 2f * Math.PI.toFloat()
                airDrawable.phase = 0.5f + 0.32f * kotlin.math.sin(t)
                airDrawable.glow = 0.75f + 0.25f * kotlin.math.sin(t * 2f + 1f)
                // The water surface is always gently moving (never a stiff line).
                airDrawable.ripple = 0f
                airGlass.invalidate()
                if (lyricGlow) paintLyric()
            }
            start()
        }
    }
    private fun stopDrift() { drift?.cancel(); drift = null; airDrawable.glow = 1f }

    // ---------------------------------------------------------------- Liquid tilt
    /** Tilt the phone left / right and the Air rainbow and glass flow like liquid. */
    var liquidOn = true
        set(v) { field = v; syncLiquid() }
    /** The Home Screen is behind an app (the island over apps takes over then). */
    var liquidPaused = false
        set(v) { field = v; syncLiquid() }
    private val water = WaterSurface()
    private var liqTarget = 0f; private var liqKicked = 0f
    private var liqBow = 0f; private var liqBowKicked = 0f
    private var liqRunning = false; private var liqLast = 0L; private var liqAttached = false
    private val liqListener: () -> Unit = {
        liqTarget = (LiquidTilt.x * 1.7f).coerceIn(-1f, 1f)
        liqBow = LiquidTilt.y
        // Ignore tiny changes so a still phone lets the water rest (and the frame loop stop).
        if (liqRunning || abs(liqTarget - liqKicked) > 0.01f || abs(liqBow - liqBowKicked) > 0.01f) {
            liqKicked = liqTarget; liqBowKicked = liqBow; kickLiquid() }
    }
    private fun kickLiquid() {
        if (liqRunning) return
        liqRunning = true; liqLast = 0L
        android.view.Choreographer.getInstance().postFrameCallback(liqFrame)
    }
    /** Runs the water simulation every display frame (up to 120 Hz) until the water is calm. */
    private val liqFrame = object : android.view.Choreographer.FrameCallback {
        override fun doFrame(ns: Long) {
            val dt = if (liqLast == 0L) 0.008f else ((ns - liqLast) / 1e9f).coerceIn(0.001f, 0.05f)
            liqLast = ns
            val moving = water.step(dt, liqTarget, liqBow)
            airDrawable.tilt = water.lean
            airDrawable.water = water.heights
            if (airGlass.isShown && airDrawable.active < 0.99f) airGlass.invalidate()
            if (moving && airGlass.isAttachedToWindow) android.view.Choreographer.getInstance().postFrameCallback(this)
            else liqRunning = false
        }
    }
    /** Listen to the motion sensor only while the Air orb is on screen and the feature is on. */
    private fun syncLiquid() {
        // Works on the Home Screen and over other apps; listens only while this island is on screen.
        val want = liquidOn && style == "air" && !toolsMode && Motion.scale > 0f && !liquidPaused &&
            pill.isAttachedToWindow && pill.visibility == View.VISIBLE
        if (want && !liqAttached) { LiquidTilt.add(act, liqListener); liqAttached = true }
        else if (!want && liqAttached) { LiquidTilt.remove(liqListener); liqAttached = false; liqTarget = 0f; kickLiquid() }
    }
    private fun shimmer() {
        if (Motion.scale <= 0f) { airDrawable.phase = 0.5f; return }
        shimmering = true
        android.animation.ValueAnimator.ofFloat(0f, 1f, 0.5f).apply {
            duration = (1100 * Motion.scale).toLong().coerceAtLeast(1)
            interpolator = android.view.animation.DecelerateInterpolator(1.6f)
            addUpdateListener { airDrawable.phase = it.animatedValue as Float; airGlass.invalidate() }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(a: android.animation.Animator) { shimmering = false; if (airGlass.visibility == View.VISIBLE) startDrift() }
            })
            start()
        }
    }

    private fun idleW() = when {
        toolsOn && toolsOpen -> dp(16) + toolCount * dp(34)
        faceOn -> dp(faceSize)           // a round island with Gilbert
        style == "lens" -> dp(36)        // the small round glass lens around the camera (tap it for the tools)
        style == "air" && !toolsOn -> dp(AIR_W)   // the iPhone Air glass orb
        toolsOn -> camera?.let { maxOf(dp(46), it.width() + dp(22)) } ?: dp(48)   // tucked around the front camera
        else -> dp(IslandGeometry.PILL_W_DP)   // one compact resting capsule — no wide empty shell
    }
    private fun idleH() = when {
        faceOn && !(toolsOn && toolsOpen) -> dp(faceSize)
        style == "lens" -> dp(36)   // round lens closed, and the same height for the open tools row
        style == "air" && !toolsOn -> dp(AIR_H)
        toolsOn && !toolsOpen -> camera?.let { maxOf(dp(32), it.height() + dp(14)) } ?: dp(36)
        else -> dp(IslandGeometry.IDLE_H_DP)
    }

    /**
     * A bigger invisible tap area around and below the camera pill: the status bar takes taps
     * at the very top of the screen, so this reaches down past it and is easy to hit.
     */
    private val hotspot by lazy {
        View(act).apply {
            isClickable = true
            setOnClickListener {
                if (!expanded && current() == null && canPeek()) peek()
                else if (toolsOn && !toolsOpen && !expanded && current() == null) toggleTools()
            }
            visibility = View.GONE
        }.also { h ->
            root.addView(h, root.indexOfChild(pill), FrameLayout.LayoutParams(dp(150), dp(72), Gravity.TOP or Gravity.CENTER_HORIZONTAL))
        }
    }

    /** The front camera hole on screen (from the display cutout), so the closed tools hide around it. */
    /** Fine-tune where the tap area sits (px). */
    var hotDx = 0f
    var hotDy = 0f
    var camera: android.graphics.Rect? = null
        set(v) { field = v; if (toolsOn && !toolsOpen && !expanded && current() == null) pill.post { refresh() } }

    /** Closed tools sit exactly on the camera; open (or anything else showing) uses the island's spot. */
    private fun parkAtCamera(on: Boolean) {
        val cam = camera
        // The big tap area sits under the closed pill (around the camera or the island's spot).
        hotspot.visibility = if (on) View.VISIBLE else View.GONE
        (hotspot.layoutParams as FrameLayout.LayoutParams).topMargin = topMargin
        if (!on || cam == null) {
            hotspot.translationX = offsetX + hotDx; hotspot.translationY = -dp(14).toFloat() + hotDy
            if (pill.translationY != 0f && !dragging) pill.animate().translationY(0f).translationX(offsetX)
                .setDuration((280 * Motion.scale).toLong()).start()
            return
        }
        if (overlayMode) {
            // Over other apps the window is already placed at the camera; sliding the island inside
            // the (resizing) window made it flick sideways when it closed.
            if (pill.translationX != offsetX || pill.translationY != 0f) { pill.animate().cancel(); pill.translationX = offsetX; pill.translationY = 0f }
            return
        }
        val loc = IntArray(2); root.getLocationOnScreen(loc)
        val cx = loc[0] + root.width / 2f
        val cy = loc[1] + topMargin + idleH() * sizeScale / 2f
        hotspot.translationX = cam.exactCenterX() - cx + hotDx
        hotspot.translationY = (cam.top - dp(10)) - (loc[1] + topMargin).toFloat() + hotDy
        pill.animate().translationX(cam.exactCenterX() - cx).translationY(cam.exactCenterY() - cy)
            .setDuration((280 * Motion.scale).toLong()).setInterpolator(android.view.animation.PathInterpolator(0.2f, 0.9f, 0.1f, 1f)).start()
    }

    /** What the island is showing now, most important first (for the iPhone Duo page's own island). */
    fun liveList(): List<IslandActivity> = visibleList()

    /** True while music (or other media) is in the island. */
    fun hasMedia() = visibleList().any { it.media != null }

    /** Close the tools and open the music player (the full panel) in the island. */
    fun openMedia(): Boolean {
        if (toolsOpen) { toolsOpen = false; pill.removeCallbacks(closeTools) }
        val list = visibleList()
        val i = list.indexOfFirst { it.media != null }
        if (i < 0) { refresh(); return false }
        index = i
        refresh()
        pill.postDelayed({ expand() }, 120)
        return true
    }

    /** Tools open from the little island around the camera, and tuck back after a few seconds. */
    private var toolsOpen = false
    private val closeTools = Runnable { if (toolsOpen) { toolsOpen = false; refresh() } }
    fun toggleTools() {
        // Works while music (or anything else) is in the island too: the tools step in for a few
        // seconds, then the music comes back.
        if (!toolsOn || expanded) return
        SoundFX.play(act, "pop")
        toolsOpen = !toolsOpen
        buzz()
        pill.removeCallbacks(closeTools)
        if (toolsOpen) pill.postDelayed(closeTools, 6000)
        refresh()
    }
    private var toolCount = 0

    // ---- moving the tools bar: hold it, then drag anywhere
    private var tDown = false; private var tDrag = false
    private var tX = 0f; private var tY = 0f
    private val tLift = Runnable {
        tDrag = true
        buzz()
        pill.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        Motion.scaleTo(pill, sizeScale * toolsScale * 1.08f, Motion.SNAPPY)
        // Let go of the button under the finger.
        val now = android.os.SystemClock.uptimeMillis()
        val c = MotionEvent.obtain(now, now, MotionEvent.ACTION_CANCEL, 0f, 0f, 0)
        for (i in 0 until toolsRow.childCount) toolsRow.getChildAt(i).dispatchTouchEvent(c)
        c.recycle()
    }
    private fun toolsTouch(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                tDown = true; tDrag = false; tX = e.rawX; tY = e.rawY
                // Using the tools keeps them open a little longer.
                pill.removeCallbacks(closeTools); pill.postDelayed(closeTools, 6000)
            }
            MotionEvent.ACTION_MOVE -> {
                if (!tDrag && abs(e.rawX - tX) + abs(e.rawY - tY) > dp(10)) toolsRow.removeCallbacks(tLift)
                if (tDrag) {
                    pill.translationX = offsetX + toolsDx + (e.rawX - tX)
                    pill.translationY = toolsDy + (e.rawY - tY)
                    return true
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                toolsRow.removeCallbacks(tLift); tDown = false
                if (tDrag) {
                    tDrag = false
                    toolsDx += e.rawX - tX; toolsDy += e.rawY - tY
                    Motion.scaleTo(pill, sizeScale * toolsScale, Motion.BOUNCY)
                    onToolsMoved?.invoke(toolsDx, toolsDy)
                    buzz()
                    return true
                }
            }
        }
        return tDrag
    }

    private fun toolsRadius(h: Float): Float = when (toolsShape) {
        "square" -> dp(6).toFloat(); "rounded" -> dp(12).toFloat(); else -> h / 2f
    }

    /** Dress the island as the tools bar: colour, shape, size, tilt and position. */
    fun applyToolsLook() {
        if (!toolsMode) return
        val h = dp(36).toFloat()
        pill.background = GradientDrawable().apply {
            setColor(toolsColor)
            if (toolsStroke != 0) setStroke(maxOf(1, dp(1)), toolsStroke)
            if (toolsShape == "leaf") cornerRadii = floatArrayOf(h / 2, h / 2, dp(4).toFloat(), dp(4).toFloat(), h / 2, h / 2, dp(4).toFloat(), dp(4).toFloat())
            else cornerRadius = toolsRadius(h)
        }
        pill.invalidateOutline()
        for (i in 0 until toolsRow.childCount) ((toolsRow.getChildAt(i) as? FrameLayout)?.getChildAt(0) as? ImageView)?.let { iv ->
            if (iv.tag != "on") iv.setColorFilter(toolsIcon)
        }
        if (!tDrag) {
            pill.animate().rotation(toolsAngle).translationX(offsetX + toolsDx).translationY(toolsDy)
                .setDuration((320 * Motion.scale).toLong()).setInterpolator(android.view.animation.PathInterpolator(0.2f, 0.9f, 0.1f, 1f)).start()
            Motion.scaleTo(pill, sizeScale * toolsScale, Motion.FLUID)
        }
    }

    /** Back to the normal island look and spot. */
    private fun leaveToolsLook() {
        if (!toolsMode) return
        toolsMode = false
        applyLook()
        pill.invalidateOutline()
        pill.animate().rotation(0f).translationY(0f).setDuration((260 * Motion.scale).toLong()).start()
        if (!expanded) { pill.animate().translationX(offsetX); Motion.scaleTo(pill, sizeScale, Motion.FLUID) }
    }

    /** Fill / show the oblong tool row (only while idle and folded). */
    private fun showTools(show: Boolean) {
        if (!show) {
            leaveToolsLook()
            if (toolsRow.visibility == View.VISIBLE) toolsRow.animate().alpha(0f).setDuration(ms(120))
                .withEndAction { toolsRow.visibility = View.GONE }.start()
            return
        }
        toolsMode = true
        // As many tools as fit across the screen (the first ones matter most: Music, Flashlight, Timer…).
        val fit = ((screenW() - dp(40)) / dp(34)).coerceAtLeast(3)
        val list = idleTools?.invoke().orEmpty().take(fit)
        toolCount = list.size
        toolsRow.removeAllViews()
        for (q in list) {
            val on = q.active()
            val b = FrameLayout(act).apply {
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(if (on) Color.WHITE else 0x00000000) }
                contentDescription = q.label
                setOnClickListener { v ->
                    buzz()
                    v.animate().scaleX(0.8f).scaleY(0.8f).setDuration(ms(80)).withEndAction { Motion.scaleTo(v, 1f, Motion.BOUNCY) }.start()
                    // The gear spins as it opens the launcher settings.
                    if (q.label == "Settings") (v as? FrameLayout)?.getChildAt(0)?.animate()?.rotationBy(360f)?.setDuration(ms(520))
                        ?.setInterpolator(android.view.animation.PathInterpolator(0.2f, 0.9f, 0.1f, 1f))?.start()
                    q.onTap()
                    v.postDelayed({ if (toolsRow.visibility == View.VISIBLE && !expanded) showTools(true) }, 600)
                }
            }
            b.addView(ImageView(act).apply {
                setImageResource(q.iconRes); setColorFilter(if (on) 0xFF1C1C1E.toInt() else toolsIcon); tag = if (on) "on" else null
            }, FrameLayout.LayoutParams(dp(17), dp(17), Gravity.CENTER))
            toolsRow.addView(b, LinearLayout.LayoutParams(dp(30), dp(30)).apply { marginStart = dp(2); marginEnd = dp(2) })
        }
        applyToolsLook()
        if (toolsRow.visibility != View.VISIBLE) {
            toolsRow.visibility = View.VISIBLE
            toolsRow.alpha = 0f
            toolsRow.animate().alpha(1f).setStartDelay(ms(80)).setDuration(ms(220)).start()
            for (i in 0 until toolsRow.childCount) {
                val c = toolsRow.getChildAt(i)
                c.scaleX = 0.5f; c.scaleY = 0.5f
                c.animate().scaleX(1f).scaleY(1f).setStartDelay(100L + i * 30L).setDuration(ms(260))
                    .setInterpolator(android.view.animation.PathInterpolator(0.2f, 0.9f, 0.1f, 1f)).start()
            }
        }
    }

    /** Pull-down quick controls: round buttons either side of a close chevron (iOS concept). */
    fun showQuick() {
        val acts = quickActions?.invoke() ?: return
        if (expanded && !quickMode) collapse(false)
        quickMode = true
        expanded = true
        buzz()
        showFace(false)
        showTools(false)
        bindQuick(acts)
        // Same overlapping crossfade as opening the island: never an empty shell.
        ++transitionGen
        compact.animate().cancel()
        compact.animate().alpha(0f).setStartDelay(0).setDuration(ms(120)).start()
        expandedView.animate().cancel()
        if (expandedView.visibility != View.VISIBLE) { expandedView.alpha = 0f; expandedView.visibility = View.VISIBLE }
        expandedView.animate().alpha(1f).setStartDelay(0).setDuration(ms(200)).start()
        expandedView.measure(
            View.MeasureSpec.makeMeasureSpec(expandedW(), View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        Motion.scaleTo(pill, 1f, Motion.FLUID)
        pill.animate().translationX(0f).setDuration((260 * Motion.scale).toLong()).start()
        animateSize(expandedW(), expandedView.measuredHeight, dp(32).toFloat(), squash = false)
        (expandedView.getChildAt(0) as? android.view.ViewGroup)?.let { cascade(it) }
        if (!overlayMode && catcher == null) {
            val c = View(act).apply { isClickable = true; setOnClickListener { collapse() } }
            root.addView(c, root.indexOfChild(pill), FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            catcher = c
        }
    }

    private fun bindQuick(acts: List<QuickAction>) {
        expandedView.removeAllViews()
        expandedView.setPadding(dp(12), dp(12), dp(12), dp(12))
        val row = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val half = (acts.size + 1) / 2
        fun btn(q: QuickAction): View {
            val on = q.active()
            val f = FrameLayout(act).apply {
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(if (on) Color.WHITE else 0xFF2C2C2E.toInt()) }
                contentDescription = q.label
                setOnClickListener { v ->
                    buzz()
                    v.animate().scaleX(0.82f).scaleY(0.82f).setDuration(ms(80)).withEndAction { Motion.scaleTo(v, 1f, Motion.BOUNCY) }.start()
                    q.onTap()
                    v.postDelayed({ if (quickMode) bindQuick(quickActions?.invoke() ?: acts) }, 220)
                }
            }
            f.addView(ImageView(act).apply {
                setImageResource(q.iconRes); setColorFilter(if (on) 0xFF1C1C1E.toInt() else Color.WHITE)
            }, FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER))
            return f
        }
        for (q in acts.take(half)) row.addView(btn(q), LinearLayout.LayoutParams(dp(44), dp(44)).apply { marginEnd = dp(8) })
        row.addView(View(act), LinearLayout.LayoutParams(0, 0, 1f))
        // Centre: close chevron
        row.addView(FrameLayout(act).apply {
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0xFF2C2C2E.toInt()) }
            setOnClickListener { collapse() }
            addView(ImageView(act).apply { setImageResource(R.drawable.ic_set_chevron); setColorFilter(Color.WHITE); rotation = 90f },
                FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER))
        }, LinearLayout.LayoutParams(dp(40), dp(40)))
        row.addView(View(act), LinearLayout.LayoutParams(0, 0, 1f))
        for (q in acts.drop(half)) row.addView(btn(q), LinearLayout.LayoutParams(dp(44), dp(44)).apply { marginStart = dp(8) })
        expandedView.addView(row, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
    }

    /** Small island height: always one line (36 dp). */
    private fun compactHeight(a: IslandActivity): Int {
        // One reserved line, always: a long lyric ends in "…" instead of wrapping and making the
        // island jump between one and two lines as the lyrics change.
        label.maxLines = 1
        return if (a.media != null) dp(36) else dp(IslandGeometry.COMPACT_H_DP)
    }

    private fun compactWidth(a: IslandActivity): Int {
        if (a.media != null) {
            val dots = if (visibleList().size > 1) dp(10) else 0
            val text = label.text?.toString().orEmpty()
            if (text.isEmpty()) return dp(172) + dots + privacySlot()
            // padding 8 + art 22 + gap 8 + text + gap 6 + bars 22 + padding 12 (+ a little room)
            val bars = if (a.showBars) dp(28) else 0
            val need = dp(8) + dp(22) + dp(8) + kotlin.math.ceil(label.paint.measureText(text)).toInt() + bars + dp(12) + dp(10) + dots
            return (need + privacySlot()).coerceIn(dp(172) + dots, screenW() - dp(40))
        }
        val textW = label.paint.measureText(a.title).toInt().coerceAtMost(dp(150))
        val trailW = a.trailing?.let { trailing.paint.measureText(it).toInt() + dp(6) } ?: 0
        val barsW = (if (a.showBars) dp(28) else 0) + (if (a.accessory != null) dp(28) else 0)
        val count = visibleList().size
        val dotsW = if (count > 1) dp(10) else 0
        // One pill holds icon + text + count; it is only as wide as that (120–160 dp), so there is never
        // an empty stretch in the middle. A second activity goes to the separate satellite instead.
        val need = dp(8) + dp(22) + dp(8) + textW + barsW + trailW + dp(14) + dotsW + privacySlot()
        val maxW = minOf(dp(IslandGeometry.COMPACT_MAX_W_DP) + privacySlot(), screenW().coerceAtLeast(dp(300)) - dp(60))
        return need.coerceIn(dp(IslandGeometry.COMPACT_MIN_W_DP), maxW)
    }

    private var boundIcon: Bitmap? = null
    private fun bind(a: IslandActivity) {
        if (style == "air") tintAir(if (a.media != null) a.icon else null)
        setLyricGlow(a.media != null && Lyrics.enabled)
        if (a.icon != null) { if (!sameIcon(boundIcon, a.icon)) { icon.setImageBitmap(a.icon); icon.clearColorFilter(); boundIcon = a.icon } }
        else { icon.setImageResource(a.iconRes); icon.setColorFilter(a.iconTint); boundIcon = null }
        // Music: keep the lyric that's showing (the island is re-bound on every music update —
        // clearing it each time made it flicker).
        if (a.media == null) {
            label.text = a.title
            if (label.ellipsize != TextUtils.TruncateAt.END) { label.ellipsize = TextUtils.TruncateAt.END; label.isSelected = false }
            pill.removeCallbacks(compactLyrics); lyricSongKey = null; lyricRunning = false
            useBeats(false)
        } else {
            useBeats(a.media.playing())
            val key = "${a.title}|${a.subtitle}"
            if (key != lyricSongKey) { lyricSongKey = key; label.text = "" }
            // The island widens to fit the whole lyric line (no sideways scrolling back and forth,
            // and nothing re-set on every music update — that caused the flicker).
            if (label.ellipsize != TextUtils.TruncateAt.END) { label.ellipsize = TextUtils.TruncateAt.END; label.isSelected = false }
            if (Lyrics.enabled && !lyricRunning) { lyricRunning = true; pill.post(compactLyrics) }
        }
        trailing.text = a.trailing ?: ""
        trailing.setTextColor(a.accent)
        trailing.visibility = if (a.trailing == null) View.GONE else View.VISIBLE
        bars.color = a.accent
        bars.visibility = if (a.showBars) View.VISIBLE else View.GONE
        // Timer look: ring on the left, time on the right, nothing in between.
        val wantIdx = if (a.ringLeft && a.accessory != null) 0 else compact.childCount - 1
        if (compact.indexOfChild(accessorySlot) != wantIdx) {
            compact.removeView(accessorySlot)
            compact.addView(accessorySlot, wantIdx, LinearLayout.LayoutParams(dp(22), dp(22)).apply {
                if (wantIdx == 0) marginEnd = dp(6) else marginStart = dp(6) })
        }
        icon.visibility = if (a.ringLeft && a.accessory != null) View.GONE else View.VISIBLE
        if (a.ringLeft && a.accessory != null && a.media == null) label.text = ""
        val acc = a.accessory
        if (acc == null) { accessorySlot.visibility = View.GONE; accessorySlot.removeAllViews(); accessoryFor = null }
        else if (accessoryFor != a.id) {
            accessoryFor = a.id
            accessorySlot.removeAllViews()
            accessorySlot.addView(acc(act), FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            accessorySlot.visibility = View.VISIBLE
            // The new indicator grows out of the capsule.
            accessorySlot.alpha = 0f; accessorySlot.scaleX = 0.3f; accessorySlot.scaleY = 0.3f
            Motion.scaleTo(accessorySlot, 1f, Motion.BOUNCY); Motion.alphaTo(accessorySlot, 1f, Motion.SNAPPY)
        }
    }

    private var ticker: Runnable? = null
    private var expSubtitle: TextView? = null
    /** The open panel's big live value (stopwatch elapsed, timer left…). */
    private var expTrailing: TextView? = null

    private var expArt: View? = null
    private var beatsUsing = false
    /** On every beat: the island gives a small "pop" (and the album art bounces when open). */
    private val onBeat: (Float) -> Unit = { s ->
        if (pill.visibility == View.VISIBLE && !dragging && current()?.media != null && Motion.scale > 0f) {
            if (expanded) {
                expArt?.let { v ->
                    v.animate().cancel()
                    v.scaleX = 1f + 0.06f * s; v.scaleY = 1f + 0.06f * s
                    v.animate().scaleX(1f).scaleY(1f).setDuration(ms(260)).setInterpolator(android.view.animation.DecelerateInterpolator(1.8f)).start()
                }
            } else if (widthSpring?.isRunning != true) {
                val k = sizeScale * (1f + 0.045f * s)
                pill.scaleX = k; pill.scaleY = k
                pill.animate().scaleX(sizeScale).scaleY(sizeScale).setDuration(ms(240))
                    .setInterpolator(android.view.animation.DecelerateInterpolator(1.8f)).start()
            }
        }
    }
    /** Listen for beats only while music is playing in the island. */
    private fun useBeats(on: Boolean) {
        val want = on && beatsOn
        if (want == beatsUsing) return
        beatsUsing = want
        if (want) { Beats.listeners += onBeat; Beats.start(act) } else { Beats.listeners -= onBeat; Beats.stop() }
    }
    /** Told when you switch the beat on/off from the player (so Settings remembers it). */
    var onBeatsToggle: ((Boolean) -> Unit)? = null
    /** Settings › Dynamic Island › Beat Animation. */
    var beatsOn = true
        set(v) { field = v; if (!v) useBeats(false) }

    private var lyricSongKey: String? = null
    private var lyricRunning = false

    /** A soft blur that clears as the new words arrive (Android 12+). */
    private fun blurIn(v: View) {
        if (android.os.Build.VERSION.SDK_INT < 31) return
        android.animation.ValueAnimator.ofFloat(7f, 0f).apply {
            duration = 320; interpolator = android.view.animation.DecelerateInterpolator(2f)
            addUpdateListener {
                val r = (it.animatedValue as Float) * act.resources.displayMetrics.density
                v.setRenderEffect(if (r < 0.5f) null else android.graphics.RenderEffect.createBlurEffect(r, r, android.graphics.Shader.TileMode.DECAL))
            }
            start()
        }
    }

    /** Small island + music: show the current lyric line next to the art (fades as lines change). */
    private val compactLyrics: Runnable = object : Runnable {
        override fun run() {
            val a = current()
            val m = a?.media
            if (a == null || m == null || !Lyrics.enabled) { lyricRunning = false; return }
            if (!expanded) {
                val song = Lyrics.cached(a.title, a.subtitle)
                if (song == null) Lyrics.fetch(a.title, a.subtitle, m.duration) { }
                else {
                    val line = if (song.synced.isNotEmpty()) Lyrics.lineAt(song, m.position() + Lyrics.LEAD_MS) else ""
                    val show = if (line == "♪") "" else line
                    if (label.text.toString() != show) {
                        // Old line drifts up and out, the new one rises in — no jump.
                        label.animate().cancel()
                        label.animate().alpha(0f).translationY(-dp(5).toFloat()).setDuration(ms(120)).withEndAction {
                            label.text = show
                            label.translationY = dp(6).toFloat()
                            label.animate().alpha(1f).translationY(0f).setDuration(ms(320))
                                .setInterpolator(android.view.animation.PathInterpolator(0.2f, 0f, 0f, 1f)).start()
                            blurIn(label)
                            // Grow / shrink smoothly so the whole line fits.
                            val c = current()
                            if (!expanded && c?.media != null) {
                                val w = compactWidth(c)
                                val h = compactHeight(c)
                                if (abs(w - pill.width) > dp(6) || abs(h - pill.height) > dp(4)) animateSize(w, h, dp(18).toFloat())
                            }
                        }.start()
                    }
                }
            }
            pill.postDelayed(this, 250)
        }
    }

    private fun fmtTime(ms: Long): String {
        val s = (ms / 1000).coerceAtLeast(0)
        return if (s >= 3600) String.format("%d:%02d:%02d", s / 3600, (s / 60) % 60, s % 60)
        else String.format("%02d:%02d", s / 60, s % 60)
    }

    /** iPhone-style expanded Now Playing: artwork, title, progress and controls. */
    private fun bindMusic(a: IslandActivity, m: IslandMedia) {
        lyricsSqueezed = false
        expandedView.setPadding(dp(22), dp(20), dp(22), dp(14))
        // Spotify / ArchiveTune look: the album art, blurred, glowing behind the player.
        val glowBmp = blurredArt(a.icon)
        val glowArt = glowBmp?.let { b ->
            // Air Glass: a softer art glow so the song-coloured glass and its bright lip show through.
            val artAlpha = if (style == "air") 60 else 110
            val art = android.graphics.drawable.BitmapDrawable(act.resources, b).apply { alpha = artAlpha }
            // A dark scrim on its own layer, just strong enough that white text stays readable
            // (about 4.5:1) over the brightest band of this cover — bright art no longer washes it out.
            val k = PlayerContrast.scrimFor(ArtCache.brightest, artAlpha / 255.0)
            val top = (255 * minOf(0.9, k + 0.08)).toInt(); val bottom = (255 * k).toInt()
            val scrim = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.argb(top, 0, 0, 0), Color.argb(bottom, 0, 0, 0)))
            android.graphics.drawable.LayerDrawable(arrayOf(art, scrim))
        }
        val old = prevArtBg
        val oldBmp = prevArtBmp
        prevArtBg = null
        // New song while the player is open: the old art glow melts into the new one (only when the
        // art really changed — the same song's updates keep the background as it is).
        expandedView.background = if (glowArt != null && old != null && oldBmp != null && oldBmp !== glowBmp && Motion.scale > 0f)
            android.graphics.drawable.TransitionDrawable(arrayOf(old.let { (it as? android.graphics.drawable.TransitionDrawable)
                ?.getDrawable(it.numberOfLayers - 1) ?: it }, glowArt)).apply {
                isCrossFadeEnabled = true; startTransition((220 * Motion.scale).toInt()) }
        else glowArt
        prevArtBmp = glowBmp
        expandedView.clipToOutline = true
        expandedView.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) = outline.setRoundRect(0, 0, view.width, view.height, dp(40).toFloat())
        }
        val head = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val artFrame = FrameLayout(act)
        expArt = artFrame
        artFrame.addView(ImageView(act).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            if (a.icon != null) setImageBitmap(a.icon) else { setImageResource(a.iconRes); setColorFilter(a.iconTint)
                background = GradientDrawable().apply { setColor(0xFF2C2C2E.toInt()) } }
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) =
                    outline.setRoundRect(0, 0, view.width, view.height, dp(14).toFloat())
            }
            clipToOutline = true
        }, FrameLayout.LayoutParams(dp(66), dp(66)))
        if (m.appIcon != null) {
            artFrame.addView(ImageView(act).apply {
                setImageBitmap(m.appIcon)
                outlineProvider = object : ViewOutlineProvider() {
                    override fun getOutline(view: View, outline: Outline) = outline.setOval(0, 0, view.width, view.height)
                }
                clipToOutline = true
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.BLACK) }
                setPadding(dp(2), dp(2), dp(2), dp(2))
            }, FrameLayout.LayoutParams(dp(24), dp(24), Gravity.BOTTOM or Gravity.END))
        }
        head.addView(artFrame, LinearLayout.LayoutParams(dp(72), dp(72)))
        val texts = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(TextView(act).apply {
            text = a.title; setTextColor(Color.WHITE); textSize = 21f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD); maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        })
        texts.addView(TextView(act).apply {
            // Artist: lighter weight than the title but bright enough to read over any cover.
            text = a.subtitle; setTextColor(0xD0FFFFFF.toInt()); textSize = 16f; maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        })
        // Screen readers get the full names even when they're cut short on screen.
        texts.contentDescription = "${a.title}, ${a.subtitle}"
        head.addView(texts, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginStart = dp(14) })
        // Tap the song title to open the music app itself.
        a.open?.let { openApp -> texts.setOnClickListener { buzz(); collapse(); openApp() } }
        // Beat Animation on/off, right in the player (also in Settings › Dynamic Island).
        head.addView(TextView(act).apply {
            text = "♫"; textSize = 18f; gravity = Gravity.CENTER
            fun paint() {
                setTextColor(if (beatsOn) Color.BLACK else Color.WHITE)
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(if (beatsOn) Color.WHITE else 0x4DFFFFFF) }
                contentDescription = if (beatsOn) "Beat animation on" else "Beat animation off"
            }
            paint()
            setOnClickListener {
                buzz(); SoundFX.play(act, "tick")
                beatsOn = !beatsOn
                if (beatsOn) useBeats(current()?.media?.playing() == true)
                onBeatsToggle?.invoke(beatsOn)
                paint()
                scaleX = 0.8f; scaleY = 0.8f; Motion.scaleTo(this, 1f, Motion.BOUNCY)
            }
        }, LinearLayout.LayoutParams(dp(30), dp(30)).apply { gravity = Gravity.TOP; topMargin = dp(2); marginEnd = dp(10) })
        head.addView(ImageView(act).apply {
            setImageResource(m.outputIconRes)
            setOnClickListener { buzz(); m.onOutput() }
        }, LinearLayout.LayoutParams(dp(30), dp(30)).apply { gravity = Gravity.TOP; topMargin = dp(2) })
        expandedView.addView(head)
        // Live lyrics (when the song is in the lyrics library).
        val lyr = if (Lyrics.enabled) LyricsView(act, big = true).also {
            it.clear("♪")
            // Lyrics already known: show their space from the start, so the island opens once at its
            // final size instead of opening and then growing again a moment later.
            it.visibility = if (Lyrics.cached(a.title, a.subtitle) != null) View.VISIBLE else View.GONE
            // Safety: if the lyrics ever change height, re-fit the open island so the buttons never get cut.
            it.addOnLayoutChangeListener { _, _, t, _, b, _, ot, _, ob -> if (b - t != ob - ot && expanded) pill.post { relayoutExpanded() } }
            expandedView.addView(it, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(12) })
        } else null

        val prog = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        fun timeLabel() = TextView(act).apply {
            setTextColor(0x99FFFFFF.toInt()); textSize = 13f
            fontFeatureSettings = "tnum"
        }
        val elapsed = timeLabel()
        val total = timeLabel().apply { text = fmtTime(m.duration); gravity = Gravity.END }
        val bar = IslandProgressView(act)
        prog.addView(elapsed, LinearLayout.LayoutParams(dp(50), WRAP_CONTENT))
        prog.addView(bar, LinearLayout.LayoutParams(0, dp(16), 1f).apply { setMargins(dp(8), 0, dp(8), 0) })
        prog.addView(total, LinearLayout.LayoutParams(dp(50), WRAP_CONTENT))
        if (m.duration <= 0) { bar.visibility = View.INVISIBLE; total.text = "" }
        bar.onSeek = { f -> buzz(); m.onSeek((f * m.duration).toLong()) }
        expandedView.addView(prog, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(16) })

        val controls = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        fun ctl(res: Int, size: Int, fn: () -> Unit) = ImageView(act).apply {
            setImageResource(res)
            scaleType = ImageView.ScaleType.FIT_CENTER
            setPadding((dp(52) - dp(size)) / 2, 0, (dp(52) - dp(size)) / 2, 0)
            setOnClickListener { v ->
                buzz()
                v.animate().scaleX(0.8f).scaleY(0.8f).setDuration(ms(80)).withEndAction {
                    v.animate().scaleX(1f).scaleY(1f).setDuration(ms(160)).start()
                }.start()
                fn()
            }
        }.also { controls.addView(it, LinearLayout.LayoutParams(0, dp(size), 1f)) }
        ctl(R.drawable.ic_add_circle, 30) { m.onAdd() }
        ctl(R.drawable.ic_island_prev, 32) { m.onPrev() }
        val play = ctl(if (m.playing()) R.drawable.ic_island_pause else R.drawable.ic_island_play, 40) { m.onPlayPause() }
        ctl(R.drawable.ic_island_next, 32) { m.onNext() }
        ctl(R.drawable.ic_broadcast, 30) { m.onOutput() }
        expandedView.addView(controls, LinearLayout.LayoutParams(MATCH_PARENT, dp(56)).apply { topMargin = dp(12) })

        // Keep the time and play/pause icon live while open.
        ticker?.let { pill.removeCallbacks(it) }
        var wasPlaying: Boolean? = null
        val t = object : Runnable {
            override fun run() {
                // The music app sends a fresh player object on every update — follow the newest one
                // for this song instead of stopping (that froze the time and lyrics).
                val cur = current()
                if (!expanded || cur == null || cur.id != a.id || cur.title != a.title) return
                val m = cur.media ?: return
                val pos = m.position().coerceIn(0, if (m.duration > 0) m.duration else Long.MAX_VALUE)
                fmtTime(pos).let { if (elapsed.text?.toString() != it) elapsed.text = it }
                if (m.duration > 0) bar.fraction = pos.toFloat() / m.duration
                if (lyr != null) {
                    val song = Lyrics.cached(a.title, a.subtitle)
                    if (song != null) {
                        // Lyrics found: the open island grows to fit them.
                        // (Unless the screen is too short for them: then they stay folded away.)
                        if (lyr.visibility != View.VISIBLE && !lyricsSqueezed) { lyr.visibility = View.VISIBLE; pill.post { relayoutExpanded() } }
                        lyr.show(song, pos)
                    } else Lyrics.fetch(a.title, a.subtitle, m.duration) { }
                }
                val p = m.playing()
                if (p != wasPlaying) {
                    wasPlaying = p
                    play.setImageResource(if (p) R.drawable.ic_island_pause else R.drawable.ic_island_play)
                }
                pill.postDelayed(this, 250)
            }
        }
        ticker = t
        t.run()
    }

    /** Re-measure the open island after its contents changed. */
    private fun relayoutExpanded() {
        // Only while it's open: a late lyrics/layout update after closing used to blow the closed
        // island back up to the player's size (a big empty box with just the lyric line in it).
        if (!expanded || quickMode) return
        val a = openNow() ?: return
        animateSize(expandedW(), measureOpen(), dp(if (a.media != null) 44 else 40).toFloat(), squash = false)
    }

    /** Set when the player's lyrics were folded away because the screen is too short for them. */
    private var lyricsSqueezed = false
    /** The open island may use about half the screen height (so it never buries the app below). */
    private fun maxOpenH(): Int {
        val h = if (!overlayMode && root.height > 0) root.height else act.resources.displayMetrics.heightPixels
        return (h * 0.52f).toInt()
    }
    /**
     * Measures the open content at its width. If it's taller than the safe part of the screen
     * (sideways, split screen, big text), the optional lyrics fold away first; the song, timeline and
     * controls always stay.
     */
    private fun measureOpen(): Int {
        fun m(): Int {
            expandedView.measure(View.MeasureSpec.makeMeasureSpec(expandedW(), View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
            return expandedView.measuredHeight
        }
        var h = m()
        if (h > maxOpenH()) {
            for (i in 0 until expandedView.childCount) {
                val c = expandedView.getChildAt(i)
                if (c is LyricsView && c.visibility == View.VISIBLE) { c.visibility = View.GONE; lyricsSqueezed = true }
            }
            h = m()
        }
        return h
    }

    /** The open player's art glow before a rebuild, so a new song's glow can cross-fade in. */
    private var prevArtBg: android.graphics.drawable.Drawable? = null
    /** The blurred art bitmap behind the player now (cached per track, see ArtCache). */
    private var prevArtBmp: Bitmap? = null
    /** The activity (and exact version) the open panel was last built from. */
    private var boundId: String? = null
    private var boundAct: IslandActivity? = null
    private fun bindExpanded(a: IslandActivity) {
        boundId = a.id; boundAct = a
        if (expanded && !quickMode) setOpen(a.id, "bind")
        bindExpandedInner(a)
        // Fit the box to what's inside (a panel swapped in used to keep the previous panel's height).
        expandedView.post { relayoutExpanded() }
    }

    private fun bindExpandedInner(a: IslandActivity) {
        expandedView.removeAllViews()
        prevArtBg = expandedView.background
        expandedView.background = null; expandedView.clipToOutline = false
        a.media?.let { bindMusic(a, it); return }
        a.custom?.let { build ->
            expandedView.setPadding(dp(22), dp(18), dp(22), dp(18))
            expandedView.addView(build(act), LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            return
        }
        expandedView.setPadding(dp(20), dp(18), dp(20), dp(16))
        val head = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val big = ImageView(act).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            if (a.icon != null) setImageBitmap(a.icon) else { setImageResource(a.iconRes); setColorFilter(a.iconTint) }
            outlineProvider = icon.outlineProvider
            clipToOutline = true
        }
        head.addView(big, LinearLayout.LayoutParams(dp(56), dp(56)))
        val texts = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(TextView(act).apply {
            text = a.title; setTextColor(Color.WHITE); textSize = 17f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD); maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        })
        texts.addView(TextView(act).apply {
            text = a.subtitle; setTextColor(0xB3FFFFFF.toInt()); textSize = 14f; maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }.also { expSubtitle = it })
        if (a.demo) texts.addView(IslandViews.demoBadge(act))
        head.addView(texts, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginStart = dp(14) })
        if (a.showBars) {
            val b = BarsView(act).apply { color = a.accent }
            head.addView(b, LinearLayout.LayoutParams(dp(30), dp(22)))
        }
        // The live value (stopwatch time, timer left, %…) is the panel's headline, large and with
        // tabular digits so it never shifts while it ticks.
        expTrailing = null
        if (!a.trailing.isNullOrEmpty()) head.addView(TextView(act).apply {
            text = a.trailing; setTextColor(a.accent); textSize = 30f; maxLines = 1
            fontFeatureSettings = "tnum"; includeFontPadding = false
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        }.also { expTrailing = it }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginStart = dp(10) })
        expandedView.addView(head)
        if (a.actions.isNotEmpty()) {
            val row = LinearLayout(act).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
            }
            for ((name, fn) in a.actions) {
                row.addView(TextView(act).apply {
                    text = name
                    setTextColor(Color.WHITE)
                    textSize = 14f
                    gravity = Gravity.CENTER
                    typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                    background = GradientDrawable().apply {
                        cornerRadius = dp(18).toFloat(); setColor(Color.argb(255, 44, 44, 48))
                    }
                    setOnClickListener { buzz(); fn() }
                }, LinearLayout.LayoutParams(0, dp(40), 1f).apply { setMargins(dp(4), 0, dp(4), 0) })
            }
            expandedView.addView(row, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(16) })
        }
    }

    /** Smoothness Check: record this animation's frames (does nothing while the switch is off). */
    private fun measure(name: String, ms: Int) {
        if (!IslandFrames.on) return
        val hz = runCatching { if (android.os.Build.VERSION.SDK_INT >= 30) act.display?.refreshRate else null }.getOrNull()
            ?: (act.getSystemService(android.content.Context.WINDOW_SERVICE) as android.view.WindowManager).defaultDisplay.refreshRate
        IslandFrames.watch(name, (ms * Motion.scale).toLong().coerceAtLeast(100L), hz)
    }

    fun expand() {
        val a = current() ?: return
        if (expanded) return
        expanded = true
        setOpen(a.id, "user opened")
        measure("Open", 500)
        applyLook()
        SoundFX.play(act, "open")
        hideBubble.run()
        buzz()
        showFace(false)
        showTools(false)
        bindExpanded(a)
        Motion.scaleTo(pill, 1f, Motion.FLUID)
        pill.animate().translationX(0f).setDuration((260 * Motion.scale).toLong()).start()
        val gen = ++transitionGen
        // Crossfade: the open content starts at once (from wherever it is if a close was interrupted)
        // while the small content fades out in place — the island is never an empty black shell.
        compact.animate().cancel()
        compact.animate().alpha(0f).setStartDelay(0).setDuration((120 * Motion.scale).toLong()).withLayer().start()
        expandedView.animate().cancel()
        if (expandedView.visibility != View.VISIBLE) { expandedView.alpha = 0f; expandedView.visibility = View.VISIBLE }
        expandedView.animate().alpha(1f).setStartDelay(0).setDuration((200 * Motion.scale).toLong())
            .setInterpolator(android.view.animation.PathInterpolator(0.2f, 0.9f, 0.1f, 1f)).withLayer()
            .withEndAction { if (gen == transitionGen && expanded) expandedView.alpha = 1f }.start()
        // Rows are revealed by available space as the shape grows (header visible from frame one).
        if (revealBySpace) prepareReveal()
        animateSize(expandedW(), measureOpen(), dp(if (a.media != null) 44 else 40).toFloat(), squash = false)
        if (!revealBySpace) cascade(expandedView)
        // Tap anywhere else to fold it back.
        val c = View(act).apply { isClickable = true; setOnClickListener { collapse() } }
        if (!overlayMode) {
            root.addView(c, root.indexOfChild(pill), FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            catcher = c
        }
    }

    /** iPhone 17 Pro Max proportions: a little inset from both edges, never wider than ~372dp. */
    private fun expandedW() = minOf(screenW() - dp(if (overlayMode) 76 else 28), dp(372)).let { full ->
        val want = openNow()?.expandWDp ?: 0
        if (expanded && want > 0) minOf(full, dp(want)) else full
    }.also { w ->
        // The contents are laid out once at the final width and revealed as the island grows, so
        // nothing re-wraps or re-ellipsizes on every frame (that was a big part of the stutter).
        (expandedView.layoutParams as? FrameLayout.LayoutParams)?.let { lp ->
            if (lp.width != w) { lp.width = w; lp.gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL; expandedView.layoutParams = lp }
        }
    }

    fun collapse(animate: Boolean = true) {
        if (!expanded) { endPeek(); return }
        expanded = false
        setOpen(null, "closed"); boundId = null; boundAct = null
        if (animate) measure("Close", 450)
        if (animate) sideHoldUntil = android.os.SystemClock.uptimeMillis() + (420 * Motion.scale).toLong()
        // One-off side panels (Date, Tasks…) go away with the open island.
        activities.keys.filter { it.startsWith("side:") }.forEach { activities.remove(it); transientIds.remove(it) }
        applyLook()
        if (animate) SoundFX.play(act, "close")
        quickMode = false
        catcher?.let { root.removeView(it) }
        catcher = null
        val gen = ++transitionGen
        if (animate) prepareReveal(zero = false)
        expandedView.animate().cancel()
        if (animate && Motion.scale > 0f) {
            // Reverse from the alpha actually on screen; only this close's own end action may hide it.
            expandedView.animate().alpha(0f).setStartDelay(0).setDuration((150 * Motion.scale).toLong()).withLayer()
                .withEndAction { if (gen == transitionGen && !expanded) expandedView.visibility = View.GONE }.start()
        } else expandedView.visibility = View.GONE
        // The small content comes back straight away, overlapping the fade-out (no blank shell).
        compact.animate().cancel()
        compact.animate().alpha(1f).setStartDelay(0)
            .setDuration(if (animate) (180 * Motion.scale).toLong() else 0).withLayer().start()
        Motion.scaleTo(pill, sizeScale, Motion.FLUID)
        pill.animate().translationX(offsetX).setDuration((260 * Motion.scale).toLong()).start()
        val cur = current()
        if (cur != null) animateSize(compactWidth(cur), compactHeight(cur), dp(18).toFloat(), squash = false)
        else if ((alwaysShow || toolsOn || faceOn) && enabled) {
            compact.visibility = View.INVISIBLE
            showTools(toolsOn && toolsOpen)
            showFace(faceOn && !(toolsOn && toolsOpen))
            animateSize(idleW(), idleH(), idleH() / 2f, squash = false)
            parkAtCamera(toolsOn && !toolsOpen && !faceOn)
        }
        else refresh()
    }

    /** Tell the side island / sidebar / chat windows how far down the open island reaches. */
    private fun reportZone(h: Int) {
        if (h <= dp(44) || !pill.isAttachedToWindow || !pill.isShown) { OverlayZones.setIsland(0); return }
        val loc = IntArray(2); pill.getLocationOnScreen(loc)
        val top = (loc[1] - pill.translationY).toInt().coerceAtLeast(0)
        OverlayZones.setIsland(top + h)
    }

    /** Spring the pill's size like the island morphing. */
    private var targetW = 0
    private var targetH = 0
    // No squash anywhere any more: on every size change (lyrics, song changes) it read as the island
    // being compressed. It now just resizes cleanly, keeping its proper shape.
    private fun animateSize(w: Int, h: Int, radius: Float, squash: Boolean = false) {
        targetW = w; targetH = h
        pill.post { positionSide() }
        val lp = pill.layoutParams as FrameLayout.LayoutParams
        val bg = pill.background as? GradientDrawable
        reportZone(h)
        if (!toolsMode) bg?.cornerRadius = radius
        fitChildren(w, h)
        val ws = widthSpring; val hs = heightSpring
        val running = ws != null && hs != null && (ws.isRunning || hs.isRunning)
        if (Motion.scale <= 0f || calmNow()) {
            ws?.cancel(); hs?.cancel(); finishSize(w, h); return
        }
        // Already heading somewhere: just change where to, keeping the speed (no slow-down-then-rush).
        if (running) {
            if (lastW == w && lastH == h) return
            lastW = w; lastH = h
            growTo(maxOf(lp.width, w), maxOf(lp.height, h))
            ws!!.animateToFinalPosition(w.toFloat()); hs!!.animateToFinalPosition(h.toFloat())
            return
        }
        val startW = if (pill.width > 0) pill.width else lp.width
        val startH = if (pill.height > 0) pill.height else lp.height
        if (startW == w && startH == h) { finishSize(w, h); return }
        lastW = w; lastH = h
        pill.scaleY = pill.scaleX
        // One layout now (big enough for both sizes), then the shape alone morphs on the render
        // thread every frame (outline only, no layout), and one layout at the end. Smooth at 120 Hz.
        visW = startW; visH = startH
        growTo(maxOf(startW, w), maxOf(startH, h))
        pill.invalidateOutline()
        val done = { if (widthSpring?.isRunning != true && heightSpring?.isRunning != true) finishSize(lastW, lastH) }
        widthSpring = springInt(startW, w) { v -> visW = v; pill.invalidateOutline(); if (airGlass.visibility == View.VISIBLE) airGlass.invalidate(); if (expanded) borderView.invalidate() }.apply { addEndListener { _, c, _, _ -> if (!c) done() } }
        heightSpring = springInt(startH, h) { v -> visH = v; pill.invalidateOutline(); if (airGlass.visibility == View.VISIBLE) airGlass.invalidate(); if (expanded) borderView.invalidate(); reveal() }.apply { addEndListener { _, c, _, _ -> if (!c) done() } }
    }

    /** Bumped on every expand/collapse; an end action from an older transition does nothing. */
    private var transitionGen = 0

    /** Current animated shape size (0 = the view's own size). */
    private var visW = 0
    private var visH = 0
    private var lastW = 0
    private var lastH = 0

    private fun growTo(w: Int, h: Int) {
        val lp = pill.layoutParams as FrameLayout.LayoutParams
        if (lp.width != w || lp.height != h) { lp.width = w; lp.height = h; pill.layoutParams = lp }
    }

    private fun finishSize(w: Int, h: Int) {
        visW = 0; visH = 0
        growTo(w, h)
        reveal()
        pill.invalidateOutline()
        airGlass.invalidate()
        borderView.invalidate()
        if (splitOn && !overlayMode) updateSplit()
    }

    /** The small (compact) contents keep the target size, centred, so they never sit in a too-big box. */
    private fun fitChildren(w: Int, h: Int) {
        // While opening/open, the small contents keep their own size and fade out in place:
        // stretching them to the panel width parked the compact icon and count at the panel edges.
        if (expanded) return
        for (v in listOf(compact, face)) {
            val clp = v.layoutParams as? FrameLayout.LayoutParams ?: continue
            if (clp.width != w || clp.height != h) {
                clp.width = w; clp.height = h; clp.gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL; v.layoutParams = clp
            }
        }
        (toolsRow.layoutParams as? FrameLayout.LayoutParams)?.let { tlp ->
            if (tlp.width != w) { tlp.width = w; tlp.gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL; toolsRow.layoutParams = tlp }
        }
    }

    var morphOn = true

    private fun springInt(from: Int, to: Int, apply: (Int) -> Unit): SpringAnimation {
        val holder = FloatValueHolder(from.toFloat())
        return SpringAnimation(holder).apply {
            spring = SpringForce(to.toFloat()).apply {
                // Quick and fluid like the iPhone (120 Hz feel): firm, almost no bounce, no slow tail.
                stiffness = (560f / (Motion.scale * Motion.scale)).coerceIn(30f, 10000f)
                dampingRatio = 0.88f
            }
            setMinimumVisibleChange(1f)
            addUpdateListener { _, value, _ -> apply(value.toInt()) }
            start()
        }
    }
}

/** Little animated audio bars, like the island's music waveform. */
class BarsView(ctx: android.content.Context) : View(ctx) {
    var color = Color.WHITE
        set(v) { field = v; paint.color = v; invalidate() }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val start = System.nanoTime()

    override fun onDraw(canvas: Canvas) {
        val t = (System.nanoTime() - start) / 1e9
        val n = 4
        val gap = width / (n * 2f)
        val bw = gap
        for (i in 0 until n) {
            // Real music bands when we can hear the song; otherwise the gentle wave.
            val amp = if (Beats.live) (0.22 + 0.78 * Beats.bands[i].toDouble()).coerceIn(0.2, 1.0)
                else 0.35 + 0.65 * abs(sin(t * (3.1 + i * 0.9) + i * 1.3))
            val bh = (height * amp).toFloat()
            val x = i * (bw + gap) + gap / 2f
            canvas.drawRoundRect(x, (height - bh) / 2f, x + bw, (height + bh) / 2f, bw / 2f, bw / 2f, paint)
        }
        if (isShown && Motion.scale > 0f) postInvalidateOnAnimation()
    }
}

/** Separate volume sliders for ringtone, notifications, alarms and media. */
object VolumePanel {
    fun show(act: Activity, root: FrameLayout, bottomInset: Int) {
        val d = act.resources.displayMetrics.density
        fun dp(v: Int) = (v * d).roundToInt()
        val audio = act.getSystemService(AudioManager::class.java)
        val layer = FrameLayout(act).apply {
            setBackgroundColor(Color.argb(90, 0, 0, 0))
            alpha = 0f
            isClickable = true
        }
        val card = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(18), dp(20), dp(18))
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.argb(240, 50, 50, 54), Color.argb(248, 28, 28, 31))
            ).apply { cornerRadius = dp(30).toFloat(); setStroke(maxOf(1, dp(1)), Color.argb(55, 255, 255, 255)) }
            isClickable = true
            elevation = dp(20).toFloat()
        }
        card.addView(TextView(act).apply {
            text = "Volume"; setTextColor(Color.WHITE); textSize = 20f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        })
        val streams = listOf(
            "Ringtone" to AudioManager.STREAM_RING,
            "Notifications" to AudioManager.STREAM_NOTIFICATION,
            "Alarms" to AudioManager.STREAM_ALARM,
            "Media" to AudioManager.STREAM_MUSIC,
            "Calls" to AudioManager.STREAM_VOICE_CALL
        )
        for ((name, stream) in streams) {
            val max = audio.getStreamMaxVolume(stream)
            val label = TextView(act).apply {
                setTextColor(0xCCFFFFFF.toInt()); textSize = 14f
                text = name
                setPadding(0, dp(14), 0, dp(2))
            }
            card.addView(label)
            card.addView(SeekBar(act).apply {
                this.max = max
                progress = audio.getStreamVolume(stream)
                progressTintList = android.content.res.ColorStateList.valueOf(Color.WHITE)
                thumbTintList = android.content.res.ColorStateList.valueOf(Color.WHITE)
                progressBackgroundTintList = android.content.res.ColorStateList.valueOf(0x55FFFFFF)
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(sb: SeekBar, p: Int, fromUser: Boolean) {
                        if (!fromUser) return
                        runCatching { audio.setStreamVolume(stream, p, 0) }.onFailure {
                            sb.progress = audio.getStreamVolume(stream)
                            android.widget.Toast.makeText(act, "Turn off Do Not Disturb to change $name",
                                android.widget.Toast.LENGTH_SHORT).show()
                        }
                    }
                    override fun onStartTrackingTouch(sb: SeekBar) {}
                    override fun onStopTrackingTouch(sb: SeekBar) {}
                })
            }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        }
        layer.addView(card, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.BOTTOM).apply {
            setMargins(dp(10), 0, dp(10), bottomInset + dp(10))
        })
        root.addView(layer, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        fun close() {
            layer.animate().alpha(0f).setDuration((200 * Motion.scale).toLong()).start()
            Motion.spring(card, androidx.dynamicanimation.animation.DynamicAnimation.TRANSLATION_Y,
                dp(700).toFloat(), Motion.SNAPPY) { root.removeView(layer) }
            layer.postDelayed({ if (layer.parent != null) root.removeView(layer) }, 800)
        }
        layer.setOnClickListener { close() }
        layer.animate().alpha(1f).setDuration((200 * Motion.scale).toLong()).start()
        Motion.spring(card, androidx.dynamicanimation.animation.DynamicAnimation.TRANSLATION_Y, 0f,
            Motion.FLUID, start = dp(700).toFloat())
    }
}
