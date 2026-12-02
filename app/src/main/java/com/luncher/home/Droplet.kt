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

    /** Call on every drag move with the finger's screen position. */
    fun field(groups: List<ViewGroup?>, rawX: Float, rawY: Float, exclude: View?) {
        if (Motion.scale <= 0f) return
        val ctx = groups.firstNotNullOfOrNull { it }?.context ?: return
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
        val rootLoc = IntArray(2); root.getLocationOnScreen(rootLoc)
        val ring = Ring(root.context).apply { cx = rawX - rootLoc[0]; cy = rawY - rootLoc[1] }
        root.addView(ring, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        ValueAnimator.ofFloat(0f, 1f).apply {
            duration = (650 * Motion.scale).toLong().coerceAtLeast(1)
            interpolator = DecelerateInterpolator(1.8f)
            addUpdateListener { ring.t = it.animatedValue as Float; ring.invalidate() }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(a: android.animation.Animator) { root.removeView(ring) }
            })
            start()
        }
        val reach = 260f * density
        for (v in targets(groups, exclude)) {
            val (cx, cy) = center(v)
            val d = hypot(cx - rawX, cy - rawY)
            if (d > reach) continue
            val depth = 0.10f * (1f - d / reach) + 0.02f
            v.pivotX = v.width / 2f; v.pivotY = v.height / 2f
            v.postDelayed({
                if (v.isAttachedToWindow) Motion.scaleTo(v, 1f, Motion.BOUNCY, start = 1f - depth)
            }, (waveDelay(d, density) * Motion.scale).toLong())
        }
    }

    /** A thin, fading ring of light spreading from the drop point. */
    private class Ring(ctx: Context) : View(ctx) {
        var cx = 0f; var cy = 0f; var t = 0f
        private val d = ctx.resources.displayMetrics.density
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        init { isClickable = false; isFocusable = false; importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }
        override fun onDraw(c: Canvas) {
            val a = (1f - t)
            paint.strokeWidth = d * (3f * a + 0.5f)
            paint.color = android.graphics.Color.argb((150 * a).toInt(), 255, 255, 255)
            c.drawCircle(cx, cy, d * (12f + 220f * t), paint)
            paint.color = android.graphics.Color.argb((70 * a).toInt(), 255, 255, 255)
            c.drawCircle(cx, cy, d * (6f + 130f * t), paint)
        }
    }
}
