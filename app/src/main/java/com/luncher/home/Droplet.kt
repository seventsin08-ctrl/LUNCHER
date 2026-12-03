package com.luncher.home

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import kotlin.math.hypot

/**
 * Liquid "droplet" effect while dragging an app:
 * - [field]: apps and widgets near the finger dip and squish a little, like a water surface
 *   pressed by a drop, and spring back as the finger moves away.
 * - [splash]: on release a soft ring spreads from the drop point and the surrounding icons and
 *   widgets bob in a wave travelling outward.
 * Only scale and pivot are touched (never translation), so it never fights the reflow animation.
 */
object Droplet {
    /** How far (dp) the finger's "pressure" reaches. */
    private const val RADIUS_DP = 140f
    private val touched = HashSet<View>()

    /** Pure math, unit tested: how strongly a view at [distance] from the finger is pressed (0..1). */
    fun strength(distance: Float, radius: Float): Float {
        if (radius <= 0f || distance >= radius) return 0f
        val t = 1f - distance / radius
        return t * t
    }

    /** Scale a pressed view shrinks to: up to 7% for the closest neighbours. */
    fun pressedScale(strength: Float): Float = 1f - 0.07f * strength.coerceIn(0f, 1f)

    /** Delay before a view bobs in the splash wave (ms): the wave travels ~1 dp per ms. */
    fun waveDelay(distancePx: Float, density: Float): Long = (distancePx / density * 1.1f).toLong().coerceIn(0L, 420L)

    private fun center(v: View): Pair<Float, Float> {
        val loc = IntArray(2); v.getLocationOnScreen(loc)
        return (loc[0] + v.width * v.scaleX / 2f) to (loc[1] + v.height * v.scaleY / 2f)
    }

    private fun targets(groups: List<ViewGroup?>, exclude: View?): List<View> =
        groups.filterNotNull().flatMap { g -> (0 until g.childCount).map { g.getChildAt(it) } }
            .filter { it !== exclude && it.isShown && it.width > 0 && it.height > 0 }

    private var lastWake = 0L
    private var wakeX = 0f
    private var wakeY = 0f

    /** Draw the water ring circles too (Settings › Animations › Droplet Rings). Off = only the apps move. */
    @Volatile var rings = false

    /** Call on every drag move with the finger's screen position. */
    fun field(groups: List<ViewGroup?>, rawX: Float, rawY: Float, exclude: View?, root: FrameLayout? = null) {
        if (Motion.scale <= 0f) return
        val ctx = groups.firstNotNullOfOrNull { it }?.context ?: return
        // A soft ripple ring trails the finger, like dragging a drop across water.
        if (root != null) {
            val now = android.os.SystemClock.uptimeMillis()
            val moved = hypot(rawX - wakeX, rawY - wakeY)
            if (now - lastWake > 140 && moved > 10f * ctx.resources.displayMetrics.density) {
                lastWake = now; wakeX = rawX; wakeY = rawY
                ripple(root, rawX, rawY, strong = false)
            }
        }
        val radius = RADIUS_DP * ctx.resources.displayMetrics.density
        for (v in targets(groups, exclude)) {
            val (cx, cy) = center(v)
            val d = hypot(cx - rawX, cy - rawY)
            val s = strength(d, radius)
            if (s <= 0f) {
                if (v in touched) { touched -= v; Motion.scaleTo(v, 1f, Motion.BOUNCY) }
                continue
            }
            // Pivot on the side away from the finger, so the view leans away like displaced water.
            v.pivotX = (v.width / 2f + (cx - rawX).coerceIn(-v.width / 2f, v.width / 2f))
            v.pivotY = (v.height / 2f + (cy - rawY).coerceIn(-v.height / 2f, v.height / 2f))
            touched += v
            Motion.scaleTo(v, pressedScale(s), Motion.FLUID)
        }
    }

    /** Let every pressed view spring back (drag ended or cancelled). */
    fun release() {
        for (v in touched) if (v.isAttachedToWindow) Motion.scaleTo(v, 1f, Motion.BOUNCY)
        touched.clear()
    }

    /** The drop: a ring spreads from the finger and the neighbours bob in a travelling wave. */
    fun splash(root: FrameLayout, groups: List<ViewGroup?>, rawX: Float, rawY: Float, exclude: View?) {
        release()
        if (Motion.scale <= 0f) return
        val density = root.resources.displayMetrics.density
        ripple(root, rawX, rawY, strong = true)
        val reach = 260f * density
        for (v in targets(groups, exclude)) {
            val (cx, cy) = center(v)
            val d = hypot(cx - rawX, cy - rawY)
            if (d > reach) continue
            val k = 1f - d / reach
            val depth = 0.16f * k + 0.03f
            // The wave tips it like a leaf on water (a 3D tilt, so it never fights the edit-mode jiggle).
            val tilt = (if (cy >= rawY) 1f else -1f) * (14f * k + 3f)
            v.pivotX = v.width / 2f; v.pivotY = v.height / 2f
            v.postDelayed({
                if (!v.isAttachedToWindow) return@postDelayed
                Motion.scaleTo(v, 1f, Motion.BOUNCY, start = 1f - depth)
                v.cameraDistance = 8000f * density
                Motion.spring(v, androidx.dynamicanimation.animation.DynamicAnimation.ROTATION_X, 0f, Motion.BOUNCY, start = tilt)
            }, (waveDelay(d, density) * Motion.scale).toLong())
        }
    }

    /** Spawn a water ripple at a screen point: [strong] = the drop splash, else a small trailing wake. */
    private fun ripple(root: FrameLayout, rawX: Float, rawY: Float, strong: Boolean) {
        // Off by default: only the apps move (Settings › Animations › Droplet Rings brings the circles back).
        if (!rings) return
        val rootLoc = IntArray(2); root.getLocationOnScreen(rootLoc)
        val ring = Ring(root.context, strong).apply { cx = rawX - rootLoc[0]; cy = rawY - rootLoc[1] }
        root.addView(ring, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        ValueAnimator.ofFloat(0f, 1f).apply {
            duration = ((if (strong) 1100 else 650) * Motion.scale).toLong().coerceAtLeast(1)
            interpolator = DecelerateInterpolator(1.5f)
            addUpdateListener { ring.t = it.animatedValue as Float; ring.invalidate() }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(a: android.animation.Animator) { root.removeView(ring) }
            })
            start()
        }
    }

    /**
     * Water rings: three waves one after another (bright crest + soft shadow trough, like light
     * on water), a glassy bulge in the middle and a few splash drops for the drop itself.
     */
    private class Ring(ctx: Context, private val strong: Boolean) : View(ctx) {
        var cx = 0f; var cy = 0f; var t = 0f
        private val d = ctx.resources.displayMetrics.density
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        private val drops = if (strong) List(7) { i -> (i * 51.4f + (Math.random() * 20).toFloat()) to (0.7f + Math.random().toFloat() * 0.6f) } else emptyList()
        init { isClickable = false; isFocusable = false; importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }

        override fun onDraw(c: Canvas) {
            val maxR = d * (if (strong) 240f else 70f)
            val waves = if (strong) 3 else 1
            for (w in 0 until waves) {
                // Each wave starts a little after the one before it.
                val tw = ((t - w * 0.14f) / (1f - w * 0.14f)).coerceIn(0f, 1f)
                if (tw <= 0f) continue
                val a = (1f - tw) * (if (w == 0) 1f else 0.65f)
                val r = d * 8f + maxR * tw
                // Dark trough just inside, bright crest on the outside: reads as a real ripple.
                paint.strokeWidth = d * (if (strong) 5f else 2.5f) * (1f - tw * 0.6f)
                paint.color = android.graphics.Color.argb((70 * a).toInt(), 0, 0, 0)
                c.drawCircle(cx, cy, r - paint.strokeWidth, paint)
                paint.strokeWidth = d * (if (strong) 2.6f else 1.6f) * (1f - tw * 0.5f)
                paint.color = android.graphics.Color.argb(((if (strong) 210 else 130) * a).toInt(), 255, 255, 255)
                c.drawCircle(cx, cy, r, paint)
            }
            if (strong) {
                // Glassy bulge where the drop landed, fading quickly.
                val ba = (1f - t * 2.2f).coerceIn(0f, 1f)
                if (ba > 0f) {
                    fill.shader = android.graphics.RadialGradient(cx, cy, d * (18f + 30f * t),
                        intArrayOf(android.graphics.Color.argb((120 * ba).toInt(), 255, 255, 255), android.graphics.Color.TRANSPARENT),
                        null, android.graphics.Shader.TileMode.CLAMP)
                    c.drawCircle(cx, cy, d * (18f + 30f * t), fill)
                }
                // Splash drops: fly out, arc down and fade.
                fill.shader = null
                val ft = (t * 1.6f).coerceIn(0f, 1f)
                if (ft < 1f) for ((ang, sp) in drops) {
                    val rad = Math.toRadians(ang.toDouble())
                    val dist = d * 46f * sp * ft
                    val x = cx + (Math.cos(rad) * dist).toFloat()
                    val y = cy + (Math.sin(rad) * dist).toFloat() - d * 22f * sp * (ft - ft * ft) * 4f + d * 18f * ft * ft
                    fill.color = android.graphics.Color.argb((200 * (1f - ft)).toInt(), 255, 255, 255)
                    c.drawCircle(x, y, d * 2.6f * (1f - ft * 0.5f), fill)
                }
            }
        }
    }
}
