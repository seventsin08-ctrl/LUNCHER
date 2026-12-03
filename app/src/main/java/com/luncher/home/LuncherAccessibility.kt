package com.luncher.home

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.view.accessibility.AccessibilityEvent

/**
 * Optional helper. When the user turns it on, the launcher can open the system
 * Recents (real app previews), lock the screen with a double-tap, and pull down
 * notifications. It reads nothing on screen.
 */
class LuncherAccessibility : AccessibilityService() {
    companion object {
        var instance: LuncherAccessibility? = null
            private set

        fun perform(action: Int): Boolean = instance?.performGlobalAction(action) ?: false
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        // Lets the headphone pop-up appear on top of any app.
        runCatching { HeadsetPopup.get(applicationContext) }
        // Bring the always-on sidebar back (e.g. after a restart).
        runCatching { SidebarService.sync(applicationContext) }
    }

    override fun onUnbind(intent: Intent?): Boolean {
        instance = null
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        instance = null
        super.onDestroy()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Only which app is in front (to know when a game is being played). Nothing on screen is read.
        if (event?.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            val pkg = event.packageName?.toString()
            runCatching { GameState.onForeground(applicationContext, pkg) }
            // iPhone Duo: the phone's own Recents opened over Duo → close it; the Duo App Switcher shows instead.
            if (pkg != null && DuoGuard.shouldBounce(pkg, recentsHosts())) {
                DuoGuard.bounced = true
                performGlobalAction(GLOBAL_ACTION_BACK)
            }
        }
    }

    /** The apps that draw the phone's Recents screen: System UI and the phone's own Home app(s). */
    private var hosts: Set<String>? = null
    private fun recentsHosts(): Set<String> = hosts ?: runCatching {
        packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0)
            .map { it.activityInfo.packageName }.filter { it != packageName }.toSet() + "com.android.systemui"
    }.getOrDefault(setOf("com.android.systemui")).also { hosts = it }
    override fun onInterrupt() {}
}

/**
 * iPhone Duo keeps the phone's own Recents from opening on top of it (Settings → iPhone Duo → Duo Switcher Only).
 * Armed only for a moment right after the launcher leaves the screen while Duo is showing.
 */
object DuoGuard {
    @Volatile var armed = false
    @Volatile var pausedAt = 0L
    @Volatile var bounced = false
    fun shouldBounce(pkg: String, hosts: Set<String>): Boolean =
        armed && System.currentTimeMillis() - pausedAt < 2500 && pkg in hosts
}
