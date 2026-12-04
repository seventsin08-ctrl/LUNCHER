package com.luncher.home

/**
 * Open-island rules that don't need a screen (unit-tested):
 *  - how visible a panel row is for the room the growing shape gives it, and
 *  - which activity the open panel shows (it stays on what the user opened or swiped to).
 */
object PanelReveal {
    /** 0 until the row's whole height fits ([room] ≥ [bottom]), fully visible [fade] px later. */
    fun rowAlpha(room: Float, bottom: Int, fade: Float): Float =
        if (fade <= 0f) (if (room >= bottom) 1f else 0f) else ((room - bottom) / fade).coerceIn(0f, 1f)

    /** The open panel's activity: the locked one while it still exists, else the normal choice. */
    fun openPanel(lockedId: String?, liveIds: Collection<String>, normal: String?): String? =
        if (lockedId != null && lockedId in liveIds) lockedId else normal
}
