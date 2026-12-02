package com.luncher.home

import android.app.Activity
import android.content.Context
import android.view.WindowManager

/**
 * Ask the screen for its fastest refresh rate (90 / 120 / 144 Hz when the phone has it) for the
 * launcher's own screens and floating windows, so scrolling and animations are as smooth as the
 * display allows.
 */
object HighRefresh {
    /** The fastest refresh rate the screen offers at its current resolution (e.g. 120 on a vivo Y31d). */
    private fun bestRate(ctx: Context): Float = runCatching {
        val d = if (android.os.Build.VERSION.SDK_INT >= 30) ctx.display
            else @Suppress("DEPRECATION") (ctx.getSystemService(WindowManager::class.java)).defaultDisplay
        val cur = d!!.mode
        d.supportedModes.filter { it.physicalWidth == cur.physicalWidth && it.physicalHeight == cur.physicalHeight }
            .maxOf { it.refreshRate }
    }.getOrDefault(0f)

    private fun bestMode(ctx: Context): Int {
        val d = runCatching {
            if (android.os.Build.VERSION.SDK_INT >= 30) ctx.display
            else @Suppress("DEPRECATION") (ctx.getSystemService(WindowManager::class.java)).defaultDisplay
        }.getOrNull() ?: return 0
        val cur = d.mode
        return d.supportedModes
            .filter { it.physicalWidth == cur.physicalWidth && it.physicalHeight == cur.physicalHeight }
            .maxByOrNull { it.refreshRate }?.modeId ?: 0
    }

    fun apply(act: Activity) {
        val id = bestMode(act)
        if (id == 0) return
        val lp = act.window.attributes
        lp.preferredDisplayModeId = id
        // Some phones (vivo's OriginOS among them) only listen to the rate, so ask for both.
        bestRate(act).takeIf { it > 0f }?.let { lp.preferredRefreshRate = it }
        act.window.attributes = lp
    }

    fun apply(ctx: Context, lp: WindowManager.LayoutParams) {
        val id = bestMode(ctx)
        if (id != 0) lp.preferredDisplayModeId = id
        bestRate(ctx).takeIf { it > 0f }?.let { lp.preferredRefreshRate = it }
    }
}
