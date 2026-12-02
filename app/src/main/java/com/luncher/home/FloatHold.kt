package com.luncher.home

/**
 * While a full-screen launcher page is up (the landscape Home Screen), the floating extras that live
 * in their own windows — side island, sidebar (also the always-on one), tools strip — must stay away.
 * They check [on] before appearing, and listeners hide/restore them when it changes.
 */
object FloatHold {
    @Volatile var on = false
        private set
    private val listeners = LinkedHashSet<(Boolean) -> Unit>()
    fun listen(l: (Boolean) -> Unit) { listeners += l }
    fun unlisten(l: (Boolean) -> Unit) { listeners -= l }
    fun set(v: Boolean) {
        if (on == v) return
        on = v
        for (l in listeners.toList()) runCatching { l(v) }
    }
}
