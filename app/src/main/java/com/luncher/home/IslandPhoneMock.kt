package com.luncher.home

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Settings › Dynamic Island: a to-scale drawing of this phone's screen (its real resolution,
 * status bar and front-camera hole — a vivo Y31d draws as 720 × 1570 with its own camera),
 * with the island drawn exactly where IslandGeometry puts it on the Home Screen.
 *
 * Drag the island in the drawing to move it. Every pixel you move here is 1/f real pixels,
 * and the result is saved the same way as dragging the real island.
 */
class IslandPhoneMock(ctx: Context, private val s: Settings) : View(ctx) {
    val screen = DeviceScreen.read(ctx)
    /** Called while dragging (done = false, live) and after letting go (done = true, saved). */
    var onMoved: ((done: Boolean) -> Unit)? = null
    private val dm = resources.displayMetrics
    private fun dp(v: Float) = v * dm.density

    private val wallpaper: Drawable? = runCatching { android.app.WallpaperManager.getInstance(ctx).drawable }.getOrNull()

    // Live drag (real px) on top of the saved position.
    private var dragDx = 0f
    private var dragDy = 0f
    private var dragging = false
    private var downX = 0f
    private var downY = 0f

    /** Scale from real screen pixels to this drawing. */
    private var f = 1f
    private val scr = RectF()
    private val bezel = dp(7f)

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val sheen = IslandSheen(resources.displayMetrics.density)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; typeface = Typeface.DEFAULT_BOLD }
    private val guide = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x8830D158.toInt(); strokeWidth = dp(1f); style = Paint.Style.STROKE
        pathEffect = android.graphics.DashPathEffect(floatArrayOf(dp(3f), dp(3f)), 0f)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        // The phone is drawn at 58% of the card width, at its exact aspect ratio.
        val sw = w * 0.58f
        val sh = sw * screen.heightPx / screen.widthPx
        setMeasuredDimension(w, (sh + bezel * 2 + dp(30f)).roundToInt())
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        val sw = w * 0.58f
        f = sw / screen.widthPx
        val sh = screen.heightPx * f
        val left = (w - sw) / 2f
        val top = bezel + dp(8f)
        scr.set(left, top, left + sw, top + sh)
    }

    /** Where the island sits right now, in real screen px (left, top, right, bottom). */
    fun islandRect(): RectF {
        val spot = spot()
        val sc = s.islandScale / 100f
        val (iw, ih) = IslandGeometry.idleSizeDp(s)
        val pw = dp(iw.toFloat()) * sc
        val ph = (dp(ih.toFloat()) * sc).toInt().toFloat()
        val cx = screen.widthPx / 2f + spot.offsetX + dragDx
        val top = spot.top + dragDy
        return RectF(cx - pw / 2f, top, cx + pw / 2f, top + ph)
    }

    /** The camera used for placing: the one the phone reports, or the estimated centred one (same as the Home Screen). */
    private val placeCam get() = screen.camera
    private val onCam get() = s.islandOnCamera && placeCam != null

    fun spot() = IslandGeometry.place(dm.density, screen.widthPx, screen.statusTop, screen.cutTop, placeCam,
        s.islandPlacement, s.islandOnCamera, s.islandX, s.islandNudge, s.islandCamDx, s.islandCamDy, s.islandScale, IslandGeometry.idleSizeDp(s).second, IslandGeometry.idleSizeDp(s).first)

    /** Move the saved position by whole dp (the arrow buttons). */
    fun nudge(dxDp: Int, dyDp: Int) {
        IslandGeometry.applyDrag(s, dm.density, onCam, dxDp * dm.density, dyDp * dm.density)
        invalidate(); onMoved?.invoke(true)
    }

    private fun toMock(r: RectF) = RectF(scr.left + r.left * f, scr.top + r.top * f, scr.left + r.right * f, scr.top + r.bottom * f)

    override fun onDraw(c: Canvas) {
        // Phone body
        val corner = screen.cornerPx * f
        paint.style = Paint.Style.FILL; paint.color = 0xFF1C1C1E.toInt()
        c.drawRoundRect(RectF(scr.left - bezel, scr.top - bezel, scr.right + bezel, scr.bottom + bezel), corner + bezel, corner + bezel, paint)
        paint.style = Paint.Style.STROKE; paint.strokeWidth = dp(1.5f); paint.color = 0xFF48484A.toInt()
        c.drawRoundRect(RectF(scr.left - bezel, scr.top - bezel, scr.right + bezel, scr.bottom + bezel), corner + bezel, corner + bezel, paint)
        // Screen with the wallpaper
        val clip = Path().apply { addRoundRect(scr, corner, corner, Path.Direction.CW) }
        c.save(); c.clipPath(clip)
        paint.style = Paint.Style.FILL; paint.color = 0xFF0B0B10.toInt(); c.drawRect(scr, paint)
        wallpaper?.let { d ->
            val iw = d.intrinsicWidth.coerceAtLeast(1).toFloat(); val ih = d.intrinsicHeight.coerceAtLeast(1).toFloat()
            val k = maxOf(scr.width() / iw, scr.height() / ih)
            val dw = iw * k; val dh = ih * k
            d.setBounds((scr.centerX() - dw / 2).toInt(), (scr.centerY() - dh / 2).toInt(), (scr.centerX() + dw / 2).toInt(), (scr.centerY() + dh / 2).toInt())
            d.alpha = 170; d.draw(c); d.alpha = 255
        }
        // Status bar band (its real height)
        paint.color = 0x33000000; c.drawRect(scr.left, scr.top, scr.right, scr.top + screen.statusTop * f, paint)
        text.textSize = (screen.statusTop * f * 0.5f).coerceAtLeast(dp(5f))
        val baseY = scr.top + screen.statusTop * f * 0.68f
        c.drawText("9:41", scr.left + dp(9f), baseY, text)
        // battery
        val bw = text.textSize * 1.6f; val bh = text.textSize * 0.75f
        paint.style = Paint.Style.STROKE; paint.strokeWidth = dp(0.8f); paint.color = Color.WHITE
        val br = RectF(scr.right - dp(9f) - bw, baseY - bh, scr.right - dp(9f), baseY)
        c.drawRoundRect(br, bh / 4, bh / 4, paint)
        paint.style = Paint.Style.FILL; c.drawRect(br.left + 1.5f, br.top + 1.5f, br.left + br.width() * 0.7f, br.bottom - 1.5f, paint)
        // A faint icon grid so you can see what the island sits over
        paint.color = 0x22FFFFFF
        val cols = s.columns.coerceIn(3, 7)
        val cell = scr.width() / cols
        val gTop = scr.top + screen.statusTop * f + cell * 0.9f
        for (row in 0 until 5) for (col in 0 until cols) {
            val x = scr.left + col * cell + cell * 0.2f; val y = gTop + row * cell * 1.15f
            c.drawRoundRect(RectF(x, y, x + cell * 0.6f, y + cell * 0.6f), cell * 0.15f, cell * 0.15f, paint)
        }
        // Island (drawn under the camera so the camera shows through, like on the real phone)
        val isl = toMock(islandRect())
        paint.color = when (s.islandStyle) {
            "glass" -> Color.argb(190, 18, 18, 20)
            "color" -> IconFactory.blend(Color.BLACK, ThemeEngine.accent, 0.38f)
            else -> Color.BLACK
        }
        c.drawRoundRect(isl, isl.height() / 2, isl.height() / 2, paint)
        if (dragging || s.islandStyle == "outline") {
            paint.style = Paint.Style.STROKE; paint.strokeWidth = dp(1.2f)
            paint.color = if (dragging) 0xFF0A84FF.toInt() else ThemeEngine.alpha(ThemeEngine.accent, 220)
            c.drawRoundRect(isl, isl.height() / 2, isl.height() / 2, paint); paint.style = Paint.Style.FILL
        }
        if (s.islandStyle == "air" && !s.islandFace) {
            paint.shader = android.graphics.LinearGradient(0f, isl.top, 0f, isl.bottom,
                intArrayOf(Color.BLACK, Color.BLACK, 0xFF4A4A52.toInt(), 0xFFB9B9C2.toInt()), floatArrayOf(0f, 0.45f, 0.75f, 1f),
                android.graphics.Shader.TileMode.CLAMP)
            c.drawRoundRect(isl, isl.height() / 2, isl.height() / 2, paint); paint.shader = null
            sheen.lens = false; sheen.air = true
            sheen.setBounds(isl.left.toInt(), isl.top.toInt(), isl.right.toInt(), isl.bottom.toInt()); sheen.draw(c); sheen.air = false
        }
        if (s.islandStyle == "lens" && !s.islandFace) {
            sheen.lens = true; sheen.setBounds(isl.left.toInt(), isl.top.toInt(), isl.right.toInt(), isl.bottom.toInt()); sheen.draw(c)
        }
        // Front camera, at its real position and size
        screen.camera?.let { cam ->
            val cr = toMock(RectF(cam))
            paint.color = 0xFF050505.toInt()
            c.drawOval(cr, paint)
            paint.style = Paint.Style.STROKE; paint.strokeWidth = dp(0.8f); paint.color = 0xFF2C2C3A.toInt()
            c.drawOval(cr, paint); paint.style = Paint.Style.FILL
            // Green guide lines through the camera centre while placing on the camera
            if (onCam) {
                c.drawLine(cr.centerX(), scr.top, cr.centerX(), isl.bottom + dp(10f), guide)
                c.drawLine(isl.left - dp(10f), cr.centerY(), isl.right + dp(10f), cr.centerY(), guide)
            }
        }
        c.restore()
        // Lock badge under the phone while the position is locked.
        if (s.islandLocked) {
            text.textSize = dp(11f); text.color = 0xFFFFD60A.toInt()
            val t = "🔒 Locked"
            c.drawText(t, scr.centerX() - text.measureText(t) / 2f, scr.bottom + bezel + dp(12f), text)
            text.color = Color.WHITE
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val hit = toMock(islandRect()).apply { inset(-dp(18f), -dp(18f)) }
                if (!hit.contains(e.x, e.y)) return false
                if (s.islandLocked) {
                    // Locked: tell the user instead of moving.
                    android.widget.Toast.makeText(context, "The island is locked. Turn off Lock Position to drag it.", android.widget.Toast.LENGTH_SHORT).show()
                    return false
                }
                dragging = true; downX = e.x; downY = e.y
                parent?.requestDisallowInterceptTouchEvent(true)
                performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY)
                invalidate(); return true
            }
            MotionEvent.ACTION_MOVE -> if (dragging) {
                // Finger movement in the drawing → real screen pixels.
                dragDx = (e.x - downX) / f; dragDy = (e.y - downY) / f
                // Keep it on the screen.
                val r = islandRect()
                if (r.left < 0) dragDx -= r.left
                if (r.right > screen.widthPx) dragDx -= r.right - screen.widthPx
                if (r.top < 0) dragDy -= r.top
                invalidate(); onMoved?.invoke(false); return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (dragging) {
                dragging = false
                if (abs(dragDx) > 0.5f || abs(dragDy) > 0.5f)
                    IslandGeometry.applyDrag(s, dm.density, onCam, dragDx, dragDy)
                dragDx = 0f; dragDy = 0f
                performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY)
                invalidate(); onMoved?.invoke(true); return true
            }
        }
        return dragging
    }

    /** A line of exact numbers for under the drawing. */
    fun readout(): String {
        val r = islandRect(); val d = dm.density
        val cam = screen.camera
        val inch = Math.hypot(screen.widthPx.toDouble(), screen.heightPx.toDouble()) / dm.ydpi.coerceAtLeast(1f)
        val sb = StringBuilder()
        sb.append("${screen.name} · ${screen.widthPx} × ${screen.heightPx} px · ${screen.dpi} dpi · %.2f\"".format(inch))
        sb.append("\nStatus bar ${screen.statusTop} px")
        if (cam != null) sb.append(" · Camera ${cam.width()} × ${cam.height()} px at (${cam.centerX()}, ${cam.centerY()})" +
            if (screen.cameraReported) "" else " (estimated: the phone doesn't report its camera)")
        sb.append("\nIsland ${r.width().roundToInt()} × ${r.height().roundToInt()} px · top ${r.top.roundToInt()} px · ")
        val off = r.centerX() - screen.widthPx / 2f
        sb.append("${if (off >= 0) "+" else ""}${(off / d).roundToInt()} dp from centre")
        if (onCam) {
            sb.append("\nFrom camera: ${signed(s.islandCamDx)} dp sideways, ${signed(s.islandCamDy)} dp down")
        }
        return sb.toString()
    }
    private fun signed(v: Int) = if (v > 0) "+$v" else "$v"
}
