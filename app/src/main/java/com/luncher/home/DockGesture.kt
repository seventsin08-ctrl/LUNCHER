package com.luncher.home

/**
 * Landscape island dock: the touch rules for the right-side handle (pure maths, unit-tested).
 * Inward = toward the screen centre = to the left (positive [inward] values).
 */
object DockGesture {
    /** Pull in this far (dp) and let go: the activity is revealed. */
    const val COMMIT_DP = 32f
    /** An inward fling this fast (dp/s, after slop) also reveals. */
    const val FLING_DPS = 600f
    /** Horizontal must beat vertical by this much before it counts as a reveal drag. */
    const val AXIS_RATIO = 1.5f
    /** Free travel before the finger meets elastic resistance (dp). */
    const val FREE_DP = 56f

    enum class Axis { UNDECIDED, INWARD, OTHER }

    /** After touch slop: is this an inward horizontal drag, something else, or still undecided? */
    fun decide(inward: Float, dy: Float, slop: Float): Axis {
        val ax = kotlin.math.abs(inward); val ay = kotlin.math.abs(dy)
        if (ax < slop && ay < slop) return Axis.UNDECIDED
        return if (inward > 0f && ax > ay * AXIS_RATIO) Axis.INWARD else Axis.OTHER
    }

    /** Where the capsule is drawn for a finger travel (bounded elastic resistance past [FREE_DP]). */
    fun follow(inwardDp: Float): Float {
        if (inwardDp <= 0f) return 0f
        if (inwardDp <= FREE_DP) return inwardDp
        val extra = inwardDp - FREE_DP
        return FREE_DP + 24f * (1f - 1f / (extra / 60f + 1f))
    }

    /** On release: reveal (true) or spring back to the dock (false). [vInwardDps] after slop. */
    fun commits(inwardDp: Float, vInwardDps: Float): Boolean =
        inwardDp >= COMMIT_DP || (vInwardDps >= FLING_DPS && inwardDp > 4f)

    /** Swipe outward (to the right) on a revealed capsule/panel: dock it again. */
    fun docks(outwardDp: Float, dy: Float, vOutwardDps: Float): Boolean =
        (outwardDp >= COMMIT_DP && outwardDp > kotlin.math.abs(dy) * AXIS_RATIO) || (vOutwardDps >= FLING_DPS && outwardDp > 8f)

    /** Panel width: 240–320 dp, or the available width minus 2 × 16 dp, whichever is smaller. */
    fun panelWidthDp(availableDp: Float): Float = minOf(320f, maxOf(240f, availableDp - 32f), availableDp - 32f).coerceAtLeast(160f)
}
