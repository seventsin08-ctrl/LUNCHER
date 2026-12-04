package com.luncher.home

/**
 * Swipe up to close the open Dynamic Island: how far the finger has pushed it (0..1) and, on
 * release, whether it closes or springs back open. Uses distance plus speed, so a short flick
 * closes and a slow pull that comes back down stays open. Pure maths (unit-tested).
 */
object CollapseGesture {
    /** Push past this much of the way and let go: it closes. */
    const val CLOSE_AT = 0.35f

    /** Progress for an upward finger travel of [dyUp] px (positive = up) over a full-close distance [full]. */
    fun progress(dyUp: Float, full: Float): Float = if (full <= 0f) 0f else (dyUp / full).coerceIn(0f, 1f)

    /**
     * @param vy finger speed in px/s (negative = moving up)
     * @param fling speed that counts as a flick, px/s
     */
    fun closes(progress: Float, vy: Float, fling: Float): Boolean = when {
        vy > fling * 0.5f -> false          // heading back down: you changed your mind
        vy < -fling -> progress > 0.04f     // a quick flick up closes even from a short pull
        else -> progress >= CLOSE_AT
    }

    /** How the open island looks while being pushed: (scaleX, scaleY, content alpha). Stays readable. */
    fun look(progress: Float): Triple<Float, Float, Float> {
        val p = progress.coerceIn(0f, 1f)
        return Triple(1f - 0.10f * p, 1f - 0.28f * p, 1f - 0.45f * p)
    }
}
