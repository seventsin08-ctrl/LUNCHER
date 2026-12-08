package com.luncher.home

import android.view.View
import androidx.dynamicanimation.animation.DynamicAnimation
import androidx.dynamicanimation.animation.SpringAnimation
import androidx.dynamicanimation.animation.SpringForce

/**
 * iOS-style spring physics. Springs keep their velocity when they are interrupted,
 * so a press, release and re-press blend together instead of jumping.
 */
object Motion {
    /** Settings animation scale: 0 = no animation, 0.6 fast, 1 normal, 1.5 slow. */
    var scale = 1f
    /** Spring Motion (iPhone feature 1). Off = same timing but no bounce/overshoot. */
    var bouncy = true
    /**
     * Apple Fluid Motion: springs described like Apple's (response + damping) and Apple's ease-out
     * curve for every timed animation. Off = the launcher's original tuning.
     */
    var fluid = true

    /** Apple-style spring: [response] = seconds for one oscillation, [damping] = ratio (1 = no bounce). */
    fun stiffnessFor(response: Float): Float = (2f * Math.PI.toFloat() / response).let { it * it }

    /** The curve for timed (non-spring) animations: Apple's soft ease-out when fluid. */
    private val appleEase = android.view.animation.PathInterpolator(0.32f, 0.72f, 0f, 1f)
    private val classicEase = android.view.animation.PathInterpolator(0.2f, 0.9f, 0.1f, 1f)
    fun ease(): android.view.animation.Interpolator = if (fluid) appleEase else classicEase

    // Presets tuned to feel like iOS.
    /** Quick, no bounce: finger-down feedback, snapping. */
    val SNAPPY = Spec(1400f, 0.9f, 0.28f, 0.92f)
    /** Gentle bounce: releasing an icon, items landing. */
    val BOUNCY = Spec(520f, 0.62f, 0.42f, 0.72f)
    /** Smooth settle with a hint of overshoot: icons sliding to make room, the dock. */
    val FLUID = Spec(420f, 0.82f, 0.48f, 0.86f)
    /** Large, calm motions: the home screen zooming back. */
    val CALM = Spec(260f, 0.95f, 0.6f, 1f)

    /** [response]/[fluidDamping]: the same motion described Apple's way, used when [fluid] is on. */
    class Spec(val stiffness: Float, val damping: Float, val response: Float = 0.5f, val fluidDamping: Float = 0.86f)

    private fun tagFor(prop: DynamicAnimation.ViewProperty): Int = when {
        prop === DynamicAnimation.SCALE_X -> R.id.spring_scale_x
        prop === DynamicAnimation.SCALE_Y -> R.id.spring_scale_y
        prop === DynamicAnimation.ALPHA -> R.id.spring_alpha
        prop === DynamicAnimation.TRANSLATION_X -> R.id.spring_translation_x
        else -> R.id.spring_translation_y
    }

    fun spring(
        view: View,
        prop: DynamicAnimation.ViewProperty,
        target: Float,
        spec: Spec,
        start: Float? = null,
        endAction: (() -> Unit)? = null
    ) {
        val tag = tagFor(prop)
        (view.getTag(tag) as? SpringAnimation)?.cancel()
        if (scale <= 0f) {
            prop.setValue(view, target)
            endAction?.invoke()
            return
        }
        if (start != null) prop.setValue(view, start)
        // Slower settings = softer spring; faster = stiffer.
        val base = if (fluid) stiffnessFor(spec.response) else spec.stiffness
        val stiffness = (base / (scale * scale)).coerceIn(30f, 10000f)
        val damp = if (fluid) spec.fluidDamping else spec.damping
        val anim = SpringAnimation(view, prop, target).apply {
            spring = SpringForce(target).apply {
                this.stiffness = stiffness
                dampingRatio = if (bouncy) damp else maxOf(damp, 1f)
            }
            setMinimumVisibleChange(
                if (prop === DynamicAnimation.TRANSLATION_X || prop === DynamicAnimation.TRANSLATION_Y)
                    DynamicAnimation.MIN_VISIBLE_CHANGE_PIXELS
                else DynamicAnimation.MIN_VISIBLE_CHANGE_SCALE
            )
            if (endAction != null) {
                addEndListener { _, canceled, _, _ -> if (!canceled) endAction() }
            }
        }
        view.setTag(tag, anim)
        anim.start()
    }

    fun scaleTo(view: View, target: Float, spec: Spec, start: Float? = null, endAction: (() -> Unit)? = null) {
        spring(view, DynamicAnimation.SCALE_X, target, spec, start)
        spring(view, DynamicAnimation.SCALE_Y, target, spec, start, endAction)
    }

    fun alphaTo(view: View, target: Float, spec: Spec, start: Float? = null) =
        spring(view, DynamicAnimation.ALPHA, target.coerceIn(0f, 1f), spec, start)

    fun translateTo(view: View, x: Float, y: Float, spec: Spec, startX: Float? = null, startY: Float? = null) {
        spring(view, DynamicAnimation.TRANSLATION_X, x, spec, startX)
        spring(view, DynamicAnimation.TRANSLATION_Y, y, spec, startY)
    }

    /** Stop every spring on a view (e.g. before it is reused). */
    fun cancel(view: View) {
        for (id in intArrayOf(
            R.id.spring_scale_x, R.id.spring_scale_y, R.id.spring_alpha,
            R.id.spring_translation_x, R.id.spring_translation_y
        )) (view.getTag(id) as? SpringAnimation)?.cancel()
    }
}
