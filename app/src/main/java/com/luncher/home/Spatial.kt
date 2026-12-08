package com.luncher.home

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Camera
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.view.View
import kotlin.math.max
import kotlin.math.min

/**
 * Shared, smoothed phone tilt (-1..1 on each axis) for the spatial / 3D effects.
 * The resting angle slowly becomes "neutral", so holding the phone at any angle works.
 */
object Tilt : SensorEventListener {
    var x = 0f
        private set
    var y = 0f
        private set
    /** Absolute side-to-side lean: -1 = left edge down, +1 = right edge down (no neutral re-centring). */
    var rawX = 0f
        private set

    private var manager: SensorManager? = null
    private var registered = false
    private var paused = false
    private var baseX = Float.NaN
    private var baseY = Float.NaN
    private val listeners = LinkedHashSet<() -> Unit>()

    fun add(ctx: Context, l: () -> Unit) {
        listeners += l
        if (manager == null) manager = ctx.applicationContext.getSystemService(SensorManager::class.java)
        register()
    }

    fun remove(l: () -> Unit) {
        listeners -= l
        if (listeners.isEmpty()) unregister()
    }

    fun pause() { paused = true; unregister() }
    fun resume() { paused = false; if (listeners.isNotEmpty()) register() }

    private fun register() {
        if (registered || paused) return
        val m = manager ?: return
        val sensor = m.getDefaultSensor(Sensor.TYPE_GRAVITY) ?: m.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) ?: return
        registered = m.registerListener(this, sensor, SensorManager.SENSOR_DELAY_GAME)
    }

    private fun unregister() {
        if (!registered) return
        manager?.unregisterListener(this)
        registered = false
    }

    override fun onSensorChanged(e: SensorEvent) {
        val rx = -e.values[0] / SensorManager.GRAVITY_EARTH
        val ry = e.values[1] / SensorManager.GRAVITY_EARTH
        rawX = rx.coerceIn(-1f, 1f)
        if (baseX.isNaN()) { baseX = rx; baseY = ry }
        baseX += (rx - baseX) * 0.008f
        baseY += (ry - baseY) * 0.008f
        val tx = ((rx - baseX) * 3.2f).coerceIn(-1f, 1f)
        val ty = ((ry - baseY) * 3.2f).coerceIn(-1f, 1f)
        x += (tx - x) * 0.18f
        y += (ty - y) * 0.18f
        for (l in listeners.toList()) l()
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
}

/** Frame-rate independent smoothing for the spatial motion (unit-tested). */
object SpatialMotion {
    /** Time constant (s) for a smoothness of 0..1: 0.05 s (snappy) to 0.55 s (silky). */
    fun tau(smooth: Float) = 0.05f + smooth.coerceIn(0f, 1f) * 0.5f
    fun follow(cur: Float, target: Float, dt: Float, smooth: Float): Float =
        cur + (target - cur) * (1f - kotlin.math.exp(-dt / tau(smooth)))
}

/**
 * Draws a photo with a "spatial scene" effect: it tilts in 3D, shifts with parallax and
 * catches a moving glare as you move the phone. Optional "extend" fills empty space
 * around a photo with a soft blurred copy instead of cropping it.
 */
class SpatialImageView(ctx: Context) : View(ctx) {
    var bitmap: Bitmap? = null
        set(v) { field = v; blurred = null; dropLayers(); buildLayers(); invalidate() }
    /**
     * Real depth: the subject is cut out (on the phone, see [DepthMask]) and floats in front of the
     * background, with its own soft shadow. Off = the classic flat parallax.
     */
    var layered = false
        set(v) { if (field != v) { field = v; dropLayers(); buildLayers(); invalidate() } }
    /** Called once the subject layers are ready (true) or the photo has no clear subject (false). */
    var onLayers: ((Boolean) -> Unit)? = null
    var filter: ColorFilter? = null
        set(v) { field = v; paint.colorFilter = v; blurPaint.colorFilter = v; edgePaint.colorFilter = v; invalidate() }
    var spatial = true
        set(v) { field = v; updateListening(); invalidate() }
    /** 0..1.5 strength of the 3D effect. */
    var depth = 1f
    var extend = false
        set(v) { field = v; invalidate() }
    /** Extra horizontal shift (e.g. home page scrolling), in pixels. */
    var shiftX = 0f
        set(v) { field = v.coerceIn(-shiftRange, shiftRange); invalidate() }
    /** The most [shiftX] can move either way; the image is zoomed to always cover it. */
    var shiftRange = 0f
    /** Tilt the picture plane in 3D (widgets). Off for full-screen wallpaper so no corner shows. */
    var rotate3d = true

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val shadowPaint = Paint(Paint.FILTER_BITMAP_FLAG).apply {
        colorFilter = android.graphics.PorterDuffColorFilter(0xFF000000.toInt(), android.graphics.PorterDuff.Mode.SRC_IN)
    }
    /** Background with the subject's place filled from its surroundings, the cut-out subject, its shadow. */
    private var bgLayer: Bitmap? = null
    private var fgLayer: Bitmap? = null
    private var shadowLayer: Bitmap? = null
    private var layerGen = 0

    private fun dropLayers() { layerGen++; bgLayer = null; fgLayer = null; shadowLayer = null }

    private fun buildLayers() {
        val b = bitmap ?: return
        if (!layered) return
        val gen = layerGen
        Thread {
            val made = runCatching { makeLayers(b) }.getOrNull()
            post {
                if (gen != layerGen || bitmap !== b) return@post
                if (made != null) { bgLayer = made.first; fgLayer = made.second; shadowLayer = made.third; invalidate() }
                onLayers?.invoke(made != null)
            }
        }.apply { priority = Thread.MIN_PRIORITY }.start()
    }

    /** Builds the three layers at the photo's own size (null = no separable subject: flat parallax stays). */
    private fun makeLayers(b: Bitmap): Triple<Bitmap, Bitmap, Bitmap>? {
        val sw = max(3, if (b.width >= b.height) 160 else 160 * b.width / b.height)
        val sh = max(3, if (b.width >= b.height) 160 * b.height / b.width else 160)
        val small = Bitmap.createScaledBitmap(b, sw, sh, true)
        val px = IntArray(sw * sh); small.getPixels(px, 0, sw, 0, 0, sw, sh)
        val r = DepthMask.estimate(px, sw, sh)
        if (!r.subject) return null
        fun alphaBitmap(a: IntArray): Bitmap = Bitmap.createBitmap(IntArray(a.size) { (a[it].coerceIn(0, 255) shl 24) }, sw, sh, Bitmap.Config.ARGB_8888)
        val hard = BooleanArray(r.alpha.size) { r.alpha[it] > 40 }
        // The cut-out takes a little of what's around the subject too (its dark rim, contact shadow),
        // so nothing of the subject is left behind on the background — no ghost outline when it moves.
        val rim = max(2, min(sw, sh) / 32)
        val fgHard = DepthMask.dilate(hard, sw, sh, rim)
        val fgAlpha = DepthMask.blur(DepthMask.blur(IntArray(fgHard.size) { if (fgHard[it]) 255 else 0 }, sw, sh, max(1, rim / 2)), sw, sh, max(1, rim / 2))
        val maskSmall = alphaBitmap(fgAlpha)
        val mask = Bitmap.createScaledBitmap(maskSmall, b.width, b.height, true)
        val dst = Paint(Paint.FILTER_BITMAP_FLAG).apply { xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.DST_IN) }
        // Subject: the photo, kept only where the mask says "in front".
        val fg = Bitmap.createBitmap(b.width, b.height, Bitmap.Config.ARGB_8888)
        Canvas(fg).apply { drawBitmap(b, 0f, 0f, null); drawBitmap(mask, 0f, 0f, dst) }
        // Background: where the subject was, a soft fill from its surroundings, so no ghost shows
        // when the subject moves aside.
        // The cleared area reaches past the subject by more than the furthest the layers ever move apart.
        val clearHard = DepthMask.dilate(hard, sw, sh, max(4, min(sw, sh) / 9))
        val clearA = IntArray(clearHard.size) { if (clearHard[it]) 255 else 0 }
        val grown = alphaBitmap(DepthMask.blur(DepthMask.blur(clearA, sw, sh, max(2, sw / 30)), sw, sh, max(2, sw / 30)))
        val fill = Bitmap.createScaledBitmap(Bitmap.createScaledBitmap(blurBase(px, clearA, sw, sh), max(1, sw / 6), max(1, sh / 6), true), b.width, b.height, true)
        val fillMasked = Bitmap.createBitmap(b.width, b.height, Bitmap.Config.ARGB_8888)
        Canvas(fillMasked).apply { drawBitmap(fill, 0f, 0f, null); drawBitmap(Bitmap.createScaledBitmap(grown, b.width, b.height, true), 0f, 0f, dst) }
        val bg = Bitmap.createBitmap(b.width, b.height, Bitmap.Config.ARGB_8888)
        Canvas(bg).apply { drawBitmap(b, 0f, 0f, null); drawBitmap(fillMasked, 0f, 0f, null) }
        // Shadow: the mask, very soft (drawn black, offset away from the light).
        val sh2 = alphaBitmap(DepthMask.blur(DepthMask.blur(r.alpha, sw, sh, max(2, sw / 24)), sw, sh, max(2, sw / 24)))
        return Triple(bg, fg, sh2)
    }

    /** Background colours spread into the subject's area (so the fill matches what's around it). */
    private fun blurBase(px: IntArray, a: IntArray, w: Int, h: Int): Bitmap {
        val out = px.copyOf()
        val known = BooleanArray(px.size) { a[it] < 60 }
        repeat(max(w, h)) {
            var changed = false
            val snap = known.copyOf()
            for (y in 0 until h) for (x in 0 until w) {
                val p = y * w + x; if (snap[p]) continue
                var r = 0; var g = 0; var bl = 0; var c = 0
                fun take(q: Int) { if (snap[q]) { val v = out[q]; r += (v shr 16) and 255; g += (v shr 8) and 255; bl += v and 255; c++ } }
                if (x > 0) take(p - 1); if (x < w - 1) take(p + 1); if (y > 0) take(p - w); if (y < h - 1) take(p + w)
                if (c > 0) { out[p] = (0xFF shl 24) or ((r / c) shl 16) or ((g / c) shl 8) or (bl / c); known[p] = true; changed = true }
            }
            if (!changed) return@repeat
        }
        return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
    }
    private val blurPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val glare = Paint(Paint.ANTI_ALIAS_FLAG)
    private val camera = Camera()
    private val m = Matrix()
    private var blurred: Bitmap? = null
    private val listener: () -> Unit = { invalidate() }
    private var listening = false

    private fun updateListening() {
        val want = spatial && isAttachedToWindow
        if (want && !listening) { Tilt.add(context, listener); listening = true }
        if (!want && listening) { Tilt.remove(listener); listening = false }
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); updateListening() }
    override fun onDetachedFromWindow() {
        if (listening) { Tilt.remove(listener); listening = false }
        super.onDetachedFromWindow()
    }

    private var blurredFrom: Bitmap? = null
    private fun blurredCopy(b: Bitmap): Bitmap {
        if (blurredFrom === b) blurred?.let { return it }
        blurredFrom = b
        // Cheap, smooth blur: shrink a lot, then let bitmap filtering scale it back up.
        val w = max(1, b.width / 24); val h = max(1, b.height / 24)
        val small = Bitmap.createScaledBitmap(b, w, h, true)
        val mid = Bitmap.createScaledBitmap(small, max(1, w * 3), max(1, h * 3), true)
        blurred = mid
        return mid
    }

    /** 0..1: how softly the picture follows the phone (higher = slower, silkier). */
    var smoothness = 0.55f
    /** 0..1: a slow floating motion even when the phone is still (0 = off). */
    var drift = 0.35f
    /** Every frame's smoothed motion (-1..1 each way), e.g. for the floating Home Screen. */
    var onMotion: ((Float, Float) -> Unit)? = null
    private var ax = 0f
    private var ay = 0f
    private var lastFrame = 0L
    private val t0 = System.nanoTime()

    /** Spring-smoothed tilt (+ drift). Returns true while still moving (keeps animating). */
    private fun stepMotion(): Boolean {
        val now = System.nanoTime()
        val dt = if (lastFrame == 0L) 0.016f else ((now - lastFrame) / 1e9f).coerceIn(0.001f, 0.1f)
        lastFrame = now
        val t = (now - t0) / 1e9f
        val d = drift.coerceIn(0f, 1f)
        val tx = (Tilt.x + d * 0.22f * kotlin.math.sin(t * 0.42f)).coerceIn(-1f, 1f)
        val ty = (Tilt.y + d * 0.16f * kotlin.math.sin(t * 0.31f + 1.3f)).coerceIn(-1f, 1f)
        ax = SpatialMotion.follow(ax, tx, dt, smoothness); ay = SpatialMotion.follow(ay, ty, dt, smoothness)
        onMotion?.invoke(ax, ay)
        return d > 0f || kotlin.math.abs(tx - ax) > 0.0015f || kotlin.math.abs(ty - ay) > 0.0015f
    }

    private var edgeFrom: Bitmap? = null
    private var edgeColors = intArrayOf(0, 0, 0, 0)
    private val edgePaint = Paint()
    private fun drawEdgeBackdrop(c: Canvas, src: Bitmap, w: Float, h: Float) {
        if (edgeFrom !== src) {
            edgeFrom = src
            val t = Bitmap.createScaledBitmap(src, 24, 24, true)
            fun avg(x0: Int, y0: Int, x1: Int, y1: Int): Int {
                var r = 0; var g = 0; var bl = 0; var n = 0
                for (y in y0 until y1) for (x in x0 until x1) { val v = t.getPixel(x, y); r += (v shr 16) and 255; g += (v shr 8) and 255; bl += v and 255; n++ }
                return (0xFF shl 24) or ((r / n) shl 16) or ((g / n) shl 8) or (bl / n)
            }
            edgeColors = intArrayOf(avg(0, 0, 24, 2), avg(0, 22, 24, 24), avg(0, 0, 2, 24), avg(22, 0, 24, 24))
        }
        edgePaint.shader = LinearGradient(0f, 0f, 0f, h, edgeColors[0], edgeColors[1], Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w, h, edgePaint)
        edgePaint.shader = LinearGradient(0f, 0f, w, 0f, intArrayOf(edgeColors[2] and 0x00FFFFFF or 0x66000000, 0, edgeColors[3] and 0x00FFFFFF or 0x66000000),
            floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w, h, edgePaint)
    }

    /** Draws [bm] as if it were the photo at (left, top) × [scale] (layers may be smaller copies). */
    private fun drawAs(c: Canvas, bm: Bitmap, b: Bitmap, left: Float, top: Float, scale: Float, p: Paint) {
        c.save()
        c.translate(left, top)
        c.scale(scale * b.width / bm.width, scale * b.height / bm.height)
        c.drawBitmap(bm, 0f, 0f, p)
        c.restore()
    }

    override fun onDraw(canvas: Canvas) {
        val b = bitmap ?: return
        val w = width.toFloat(); val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        if (spatial) { if (stepMotion()) postInvalidateOnAnimation() } else { ax = 0f; ay = 0f; lastFrame = 0L }
        val tx = if (spatial) ax * depth else 0f
        val ty = if (spatial) ay * depth else 0f
        val rotating = spatial && rotate3d

        // Furthest the picture can move in each direction; zoom so it always covers the view.
        val moveX = (if (spatial) w * 0.045f * depth else 0f) + shiftRange
        val moveY = if (spatial) h * 0.045f * depth else 0f
        val zoom = 1f + max(2f * moveX / w, 2f * moveY / h) + (if (rotating) 0.16f else 0.015f)

        canvas.save()
        if (rotating) {
            camera.save()
            camera.rotateY(tx * 7f)
            camera.rotateX(-ty * 7f)
            camera.getMatrix(m)
            camera.restore()
            m.preTranslate(-w / 2f, -h / 2f)
            m.postTranslate(w / 2f, h / 2f)
            canvas.concat(m)
        }
        val tpx = -tx * w * 0.045f
        val tpy = -ty * h * 0.045f
        val layers = layered && spatial && fgLayer != null && bgLayer != null
        val back = if (layers) bgLayer!! else b

        // Extend only when the photo's shape really differs from the screen; a photo that (nearly)
        // fits is simply filled edge to edge — no blurred strips at the sides.
        val aspectGap = kotlin.math.abs((b.width.toFloat() / b.height) / (w / h) - 1f)
        val fitMode = extend && aspectGap > 0.12f
        val scale: Float
        if (fitMode) {
            scale = min(w / b.width, h / b.height) * (1f + (zoom - 1f) * 0.5f)
            // Backdrop: a soft, blurred copy of the BACKGROUND only (the subject is taken out first),
            // so no glow of the subject appears beside the photo.
            // Backdrop: the photo's own edge colours as one smooth gradient (top → bottom, left → right
            // blended). No blurred copy, so no blobs or glows can appear around the picture.
            drawEdgeBackdrop(canvas, back, w, h)
        } else scale = max(w / b.width, h / b.height) * zoom
        val dw = b.width * scale; val dh = b.height * scale
        val baseL = (w - dw) / 2f; val baseT = (h - dh) / 2f

        // Background plane.
        val far = if (layers) 0.6f else 1f
        val bl = baseL + tpx * far + shiftX; val bt = baseT + tpy * far
        if (fitMode) {
            val layer = canvas.saveLayer(bl, bt, bl + dw, bt + dh, null)
            drawAs(canvas, back, b, bl, bt, scale, paint)
            featherEdges(canvas, bl, bt, dw, dh, dw < w - 1f, dh < h - 1f)
            canvas.restoreToCount(layer)
        } else drawAs(canvas, back, b, bl, bt, scale, paint)

        if (layers) {
            // The subject floats in front: it moves the other way, sits a touch closer (bigger) and
            // casts a soft shadow that slides away from the light as you tilt.
            val pop = 1.035f
            val fs = scale * pop
            val fl = (w - b.width * fs) / 2f - tpx * 0.8f + shiftX * 1.3f
            val ft = (h - b.height * fs) / 2f - tpy * 0.8f
            shadowPaint.alpha = 105
            drawAs(canvas, shadowLayer!!, b, fl + w * 0.018f + tx * w * 0.02f, ft + h * 0.016f + ty * h * 0.012f, fs, shadowPaint)
            drawAs(canvas, fgLayer!!, b, fl, ft, fs, paint)
        }

        if (spatial) {
            val gx = w * (0.5f + tx * 0.7f)
            glare.shader = LinearGradient(
                gx - w * 0.6f, 0f, gx + w * 0.6f, h,
                intArrayOf(0x00FFFFFF, if (rotate3d) 0x26FFFFFF else 0x10FFFFFF, 0x00FFFFFF),
                floatArrayOf(0.2f, 0.5f, 0.8f),
                Shader.TileMode.CLAMP
            )
            canvas.drawRect(0f, 0f, w, h, glare)
        }
        canvas.restore()
    }

    private val fade = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.DST_OUT)
    }

    /** Fade the photo's borders into the blurred fill so no hard edge shows. */
    private fun featherEdges(c: Canvas, l: Float, t: Float, w: Float, h: Float, sides: Boolean = true, ends: Boolean = true) {
        val fx = if (sides) w * 0.1f else 0f; val fy = if (ends) h * 0.1f else 0f
        val opaque = 0xFF000000.toInt(); val clear = 0x00000000
        if (fx > 0.5f) {
            fade.shader = LinearGradient(l, 0f, l + fx, 0f, opaque, clear, Shader.TileMode.CLAMP)
            c.drawRect(l, t, l + fx, t + h, fade)
            fade.shader = LinearGradient(l + w, 0f, l + w - fx, 0f, opaque, clear, Shader.TileMode.CLAMP)
            c.drawRect(l + w - fx, t, l + w, t + h, fade)
        }
        if (fy > 0.5f) {
            fade.shader = LinearGradient(0f, t, 0f, t + fy, opaque, clear, Shader.TileMode.CLAMP)
            c.drawRect(l, t, l + w, t + fy, fade)
            fade.shader = LinearGradient(0f, t + h, 0f, t + h - fy, opaque, clear, Shader.TileMode.CLAMP)
            c.drawRect(l, t + h - fy, l + w, t + h, fade)
        }
    }

    private fun drawCover(c: Canvas, b: Bitmap, w: Float, h: Float, zoom: Float, px: Float, py: Float, p: Paint) {
        val s = max(w / b.width, h / b.height) * zoom
        val dw = b.width * s; val dh = b.height * s
        c.save()
        c.translate((w - dw) / 2f + px, (h - dh) / 2f + py)
        c.scale(s, s)
        c.drawBitmap(b, 0f, 0f, p)
        c.restore()
    }
}

/**
 * Side-to-side lean for the liquid rainbow, separate from [Tilt] so it keeps working over other apps.
 * It only listens while an island asks for it and the screen is on (off = no sensor, no battery).
 */
object LiquidTilt : SensorEventListener {
    /** -1 = left edge down, +1 = right edge down. Smoothed and slowed: shakes and jolts are ignored. */
    var x = 0f
        private set
    /** Forward / back lean from how you usually hold the phone (-1..1), same smoothing. */
    var y = 0f
        private set
    private var lastNs = 0L
    private var baseY = Float.NaN
    private var manager: SensorManager? = null
    private var registered = false
    private var screenOn = true
    private var receiverOn = false
    private val listeners = LinkedHashSet<() -> Unit>()
    private val screen = object : android.content.BroadcastReceiver() {
        override fun onReceive(c: Context, i: android.content.Intent) {
            screenOn = i.action != android.content.Intent.ACTION_SCREEN_OFF
            if (screenOn && listeners.isNotEmpty()) register() else unregister()
        }
    }

    fun add(ctx: Context, l: () -> Unit) {
        listeners += l
        val app = ctx.applicationContext
        if (manager == null) manager = app.getSystemService(SensorManager::class.java)
        if (!receiverOn) {
            receiverOn = true
            screenOn = app.getSystemService(android.os.PowerManager::class.java)?.isInteractive ?: true
            val f = android.content.IntentFilter().apply {
                addAction(android.content.Intent.ACTION_SCREEN_OFF); addAction(android.content.Intent.ACTION_SCREEN_ON)
            }
            runCatching {
                if (android.os.Build.VERSION.SDK_INT >= 33) app.registerReceiver(screen, f, Context.RECEIVER_NOT_EXPORTED)
                else app.registerReceiver(screen, f)
            }
        }
        if (screenOn) register()
    }

    fun remove(l: () -> Unit) {
        listeners -= l
        if (listeners.isEmpty()) unregister()
    }

    private fun register() {
        if (registered) return
        val m = manager ?: return
        val s = m.getDefaultSensor(Sensor.TYPE_GRAVITY) ?: m.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) ?: return
        registered = m.registerListener(this, s, SensorManager.SENSOR_DELAY_GAME)
    }

    private fun unregister() {
        if (!registered) return
        manager?.unregisterListener(this)
        registered = false
    }

    override fun onSensorChanged(e: SensorEvent) {
        val dt = if (lastNs == 0L) 0.02f else ((e.timestamp - lastNs) / 1e9f).coerceIn(0.001f, 0.2f)
        lastNs = e.timestamp
        val rx = (-e.values[0] / SensorManager.GRAVITY_EARTH).coerceIn(-1f, 1f)
        val ry = (e.values[1] / SensorManager.GRAVITY_EARTH).coerceIn(-1f, 1f)
        if (baseY.isNaN()) baseY = ry
        baseY += (ry - baseY) * (1f - kotlin.math.exp(-dt / 4f))     // your usual angle becomes "level"
        x = calm(x, rx, dt)
        y = calm(y, ((ry - baseY) * 2.5f).coerceIn(-1f, 1f), dt)
        for (l in listeners.toList()) l()
    }

    /** Viscous follow: a slow low-pass plus a speed limit, so only real, gentle tilting moves the water. */
    private fun calm(cur: Float, raw: Float, dt: Float): Float {
        val want = cur + (raw - cur) * (1f - kotlin.math.exp(-dt / 0.35f))
        val maxStep = 1.2f * dt
        val next = cur + (want - cur).coerceIn(-maxStep, maxStep)
        return if (kotlin.math.abs(raw - cur) < 0.015f) cur else next
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
}
