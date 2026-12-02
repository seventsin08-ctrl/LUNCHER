package com.luncher.home

import android.content.Context
import android.graphics.Rect
import android.os.Build
import android.view.WindowManager
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * The one place that decides where the Dynamic Island sits. The real island (MainActivity),
 * the actual-size preview and the phone mock-up in Settings all use this, so what you see
 * in Settings is exactly where it lands on the Home Screen.
 *
 * All inputs and outputs are real screen pixels, except the user's offsets which are dp.
 */
object IslandGeometry {
    const val PILL_H_DP = 36
    const val PILL_W_DP = 118
    /** Ranges (dp) for the user's position, shared by the sliders and dragging. */
    val X_RANGE = -160..160
    val NUDGE_RANGE = -20..400
    val CAM_DX_RANGE = -160..160
    val CAM_DY_RANGE = -40..400

    data class Spot(val top: Int, val offsetX: Float, val onCamera: Boolean)

    /**
     * @param screenW width of the window the island lives in (px)
     * @param statusTop status bar height (px)
     * @param cutTop display cutout height at the top (px, 0 = none)
     * @param cam the front-camera cutout rectangle (px), or null
     */
    fun place(
        density: Float, screenW: Int, statusTop: Int, cutTop: Int, cam: Rect?,
        placement: String, onCamera: Boolean, xDp: Int, nudgeDp: Int, camDxDp: Int, camDyDp: Int, scale: Int
    ): Spot = place(density, screenW, statusTop, cutTop,
        cam?.let { floatArrayOf(it.exactCenterX(), it.exactCenterY()) }, placement, onCamera, xDp, nudgeDp, camDxDp, camDyDp, scale)

    /** Same as above with the camera given by its centre (x, y) — plain numbers so it can be unit-tested. */
    fun place(
        density: Float, screenW: Int, statusTop: Int, cutTop: Int, camCentre: FloatArray?,
        placement: String, onCamera: Boolean, xDp: Int, nudgeDp: Int, camDxDp: Int, camDyDp: Int, scale: Int
    ): Spot {
        fun dp(v: Int) = (v * density).roundToInt()
        val pillH = (dp(PILL_H_DP) * scale / 100f).toInt()
        if (onCamera && camCentre != null) {
            // The camera sits in the middle of the pill, then your fine adjustment is added.
            val top = ((camCentre[1] - pillH / 2f).roundToInt() + dp(camDyDp)).coerceAtLeast(dp(2))
            val x = camCentre[0] - screenW / 2f + dp(camDxDp)
            return Spot(top, x, true)
        }
        val band = if (cutTop > 0) cutTop else statusTop
        val base = if (placement == "statusbar") ((band - dp(PILL_H_DP)) / 2).coerceAtLeast(dp(3)) else statusTop + dp(4)
        return Spot((base + dp(nudgeDp)).coerceAtLeast(dp(2)), dp(xDp).toFloat(), false)
    }

    /** Apply a drag of (dx, dy) px to the saved position (the camera offsets when on the camera). */
    fun applyDrag(s: Settings, density: Float, onCamera: Boolean, dx: Float, dy: Float) {
        if (onCamera) {
            s.islandCamDx = (s.islandCamDx + dx / density).roundToInt().coerceIn(CAM_DX_RANGE)
            s.islandCamDy = (s.islandCamDy + dy / density).roundToInt().coerceIn(CAM_DY_RANGE)
        } else {
            s.islandX = (s.islandX + dx / density).roundToInt().coerceIn(X_RANGE)
            s.islandNudge = (s.islandNudge + dy / density).roundToInt().coerceIn(NUDGE_RANGE)
        }
    }

    /** The front camera among the cutout rectangles: at the top edge, small, closest to the centre. */
    fun pickCamera(rects: List<Rect>?, screenW: Int, density: Float): Rect? =
        rects?.filter { it.top <= (4 * density) && it.height() < (80 * density) }
            ?.minByOrNull { abs(it.centerX() - screenW / 2) }
}

/**
 * The real screen of the phone this is running on: full resolution, density, status bar
 * and the front-camera cutout, read from the phone itself. On a vivo Y31d that is its own
 * 720 × 1570 panel and camera hole, so the Settings mock-up is that phone to the pixel.
 * If the phone doesn't report something, the vivo Y31d's published figures are used.
 */
data class DeviceScreen(
    val name: String,
    val widthPx: Int, val heightPx: Int, val density: Float, val dpi: Int,
    val statusTop: Int, val cutTop: Int, val camera: Rect?, val cameraReported: Boolean,
    val cornerPx: Int
) {
    companion object {
        // vivo Y31d published specs: 6.75" LCD, 720 × 1570 px (~256 ppi). Used only as a fallback.
        const val Y31D_W = 720
        const val Y31D_H = 1570
        const val Y31D_INCH = 6.75f

        fun read(ctx: Context): DeviceScreen {
            val res = ctx.resources
            val dm = res.displayMetrics
            val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
            var w = 0; var h = 0
            if (Build.VERSION.SDK_INT >= 30) {
                val b = wm.maximumWindowMetrics.bounds; w = b.width(); h = b.height()
            } else {
                val real = android.util.DisplayMetrics()
                @Suppress("DEPRECATION") wm.defaultDisplay.getRealMetrics(real); w = real.widthPixels; h = real.heightPixels
            }
            if (w <= 0 || h <= 0) { w = Y31D_W; h = Y31D_H }
            // Portrait measurements, whichever way the phone is held.
            if (w > h) { val t = w; w = h; h = t }
            val sbId = res.getIdentifier("status_bar_height", "dimen", "android")
            val status = if (sbId > 0) res.getDimensionPixelSize(sbId) else (24 * dm.density).roundToInt()
            var cam: Rect? = null; var cut = 0; var reported = false
            if (Build.VERSION.SDK_INT >= 29) {
                @Suppress("DEPRECATION")
                val c = runCatching { wm.defaultDisplay.cutout }.getOrNull()
                if (c != null) {
                    cut = c.safeInsetTop
                    cam = IslandGeometry.pickCamera(c.boundingRects, w, dm.density)
                    reported = cam != null
                }
            }
            if (cam == null) {
                // Fallback: a centred front camera inside the status bar, the size a Y31d-class camera
                // hole draws at (about 26 dp across).
                val d = (26 * dm.density).roundToInt()
                val cy = status / 2
                cam = Rect(w / 2 - d / 2, cy - d / 2, w / 2 + d / 2, cy + d / 2)
            }
            var corner = 0
            if (Build.VERSION.SDK_INT >= 31) {
                @Suppress("DEPRECATION")
                corner = runCatching { wm.defaultDisplay.getRoundedCorner(android.view.RoundedCorner.POSITION_TOP_LEFT)?.radius ?: 0 }.getOrDefault(0)
            }
            if (corner <= 0) corner = (24 * dm.density).roundToInt()
            val name = listOf(Build.MANUFACTURER, Build.MODEL).filter { !it.isNullOrBlank() }
                .joinToString(" ").replaceFirstChar { it.uppercase() }.ifBlank { "This phone" }
            return DeviceScreen(name, w, h, dm.density, dm.densityDpi, status, cut, cam, reported, corner)
        }
    }
}
