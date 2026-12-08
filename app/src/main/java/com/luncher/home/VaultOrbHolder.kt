package com.luncher.home

import android.content.Context
import android.graphics.Canvas
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.net.Uri
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import kotlin.math.PI
import kotlin.math.sin

/**
 * ODIN'S VAULT orb slot. Shows the orb in the chosen style (Settings › ODIN'S VAULT › Appearance › Orb Style):
 *  - "clip": the real glass-orb clip, looping silently, with a soft light that answers typing/checking/opening;
 *  - "glass": the drawn glass swirl; "numerals": the original numeric orb; "off": no orb at all.
 * Same small API the gate used on [VaultOrbView] (mode, animate). Decorative only: it never reads,
 * checks or delays anything — the gate's verification result drives it, never the other way round.
 */
class VaultOrbHolder(ctx: Context) : FrameLayout(ctx) {
    private val style = Settings(ctx).vaultOrbStyle
    private val drawn = VaultOrbView(ctx).apply { glass = style != "numerals" }
    private var clip: VaultClipView? = null
    private val light = LightView(ctx)

    var animate = true
        set(v) { field = v; drawn.animate = v; clip?.animate = v }
    var mode = VaultOrbView.Mode.REST
        set(v) { field = v; drawn.mode = v; clip?.mode = v; light.mode = v }

    /** True when an orb is shown that has the "Vault opened" finale (glass or clip). */
    val hasFinale get() = isShown && style != "off" && (clip != null || drawn.glass)
    val loopT get() = drawn.loopT

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        if (style == "off") visibility = GONE
        if (style == "clip") {
            clip = VaultClipView(ctx) { useDrawnInstead() }.also { addView(it, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)) }
            addView(light, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, o: Outline) {
                    val d = minOf(view.width, view.height); o.setOval((view.width - d) / 2, (view.height - d) / 2, (view.width + d) / 2, (view.height + d) / 2)
                }
            }
            clipToOutline = true
        } else addView(drawn, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    /** The clip couldn't play on this phone: fall back to the drawn glass swirl. */
    private fun useDrawnInstead() {
        val c = clip ?: return
        removeView(c); removeView(light); clip = null; clipToOutline = false
        drawn.glass = true; drawn.animate = animate; drawn.mode = mode
        addView(drawn, 0, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    /** Orb centre (screen), radius and loop time, plus a still of the clip (null for the drawn orb). */
    fun finaleInfo(): Pair<FloatArray, android.graphics.Bitmap?> {
        val l = IntArray(2); getLocationOnScreen(l)
        val o = floatArrayOf(l[0] + width / 2f, l[1] + height / 2f, minOf(width, height) / 2f, drawn.loopT)
        return o to clip?.let { c -> runCatching { c.getBitmap(minOf(c.width, 512), minOf(c.height, 512)) }.getOrNull() }
    }

    /** Soft light over the clip: brightens on typing, pulses while checking, blooms on opening. */
    private class LightView(ctx: Context) : View(ctx) {
        var mode = VaultOrbView.Mode.REST
            set(v) { if (field != v) { field = v; at = android.os.SystemClock.uptimeMillis() }; invalidate() }
        private var at = 0L
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }
        override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
            p.shader = RadialGradient(w / 2f, h / 2f, minOf(w, h) / 2f,
                intArrayOf(0xFFFFFFFF.toInt(), 0x55FFFFFF, 0x00FFFFFF), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
        }
        override fun onDraw(c: Canvas) {
            val since = (android.os.SystemClock.uptimeMillis() - at).toFloat()
            val moving = Motion.scale > 0f
            val a = when (mode) {
                VaultOrbView.Mode.REST -> 0f
                VaultOrbView.Mode.FOCUS -> 0.10f * (if (moving) (since / 300f).coerceIn(0f, 1f) else 1f)
                VaultOrbView.Mode.VERIFY -> 0.12f + 0.08f * sin(since / 650f * 2f * PI.toFloat())
                VaultOrbView.Mode.SUCCESS -> 0.7f * (if (moving) (since / 260f).coerceIn(0f, 1f) else 1f)
            }
            if (a > 0f) { p.alpha = (255 * a).toInt(); c.drawCircle(width / 2f, height / 2f, minOf(width, height) / 2f, p) }
            if (moving && (mode == VaultOrbView.Mode.VERIFY || since < 700f) && mode != VaultOrbView.Mode.REST) postInvalidateOnAnimation()
        }
    }
}

/**
 * Plays res/raw/vault_orb_clip (the user's glass-orb clip, cropped to the orb, silent, a seamless loop)
 * on a TextureView. Faster while the code is being checked and opening. Pauses whenever it can't be
 * seen; still (first frame) with the Orb Animation switch off or Android's Remove animations.
 */
class VaultClipView(ctx: Context, private val onFail: () -> Unit) : TextureView(ctx), TextureView.SurfaceTextureListener {
    var animate = true
        set(v) { field = v; sync() }
    var mode = VaultOrbView.Mode.REST
        set(v) { field = v; sync() }
    private var player: MediaPlayer? = null
    private var surface: Surface? = null
    private var ready = false

    init {
        surfaceTextureListener = this
        isOpaque = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    private fun wantsPlay() = animate && Motion.scale > 0f && windowVisibility == VISIBLE && isShown

    private fun sync() {
        val mp = player ?: return
        if (!ready) return
        runCatching {
            if (wantsPlay()) {
                val speed = when (mode) { VaultOrbView.Mode.VERIFY -> 1.6f; VaultOrbView.Mode.SUCCESS -> 2.2f; else -> 1f }
                // Setting a speed also starts playback, so it's only done when it should play.
                mp.playbackParams = mp.playbackParams.setSpeed(speed)
                if (!mp.isPlaying) mp.start()
            } else if (mp.isPlaying) mp.pause()
        }
    }

    override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) {
        runCatching {
            val s = Surface(st); surface = s
            player = MediaPlayer().apply {
                setDataSource(context, Uri.parse("android.resource://${context.packageName}/${R.raw.vault_orb_clip}"))
                setSurface(s)
                isLooping = true
                setVolume(0f, 0f)
                setOnPreparedListener { ready = true; seekTo(0); sync() }
                setOnErrorListener { _, _, _ -> post { release(); onFail() }; true }
                prepareAsync()
            }
        }.onFailure { release(); post { onFail() } }
    }

    override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) {}
    override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean { release(); return true }
    override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}

    override fun onWindowVisibilityChanged(visibility: Int) { super.onWindowVisibilityChanged(visibility); sync() }
    override fun onVisibilityChanged(changedView: View, visibility: Int) { super.onVisibilityChanged(changedView, visibility); sync() }
    override fun onDetachedFromWindow() { release(); super.onDetachedFromWindow() }

    private fun release() {
        ready = false
        player?.let { runCatching { it.setOnErrorListener(null); it.release() } }; player = null
        surface?.let { runCatching { it.release() } }; surface = null
    }
}
