package com.luncher.home

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader

/**
 * Original abstract starter wallpapers, drawn in code (no third-party artwork is bundled):
 * offset rounded bands with a soft rim light on a deep gradient, with a fine grain.
 * "black" is graphite, "burgundy" is a deep wine tone.
 */
object StarterArt {
    data class Palette(val top: Int, val bottom: Int, val band: Int, val rim: Int, val glow: Int)

    fun palette(template: String) = when (template) {
        "burgundy" -> Palette(0xFF2A1418.toInt(), 0xFF120709.toInt(), 0xFF2E161B.toInt(), 0xFFE7A3B0.toInt(), 0x55C77786)
        else -> Palette(0xFF1C1C1E.toInt(), 0xFF0A0A0B.toInt(), 0xFF202022.toInt(), 0xFFE8E8EC.toInt(), 0x44FFFFFF)
    }

    fun draw(template: String, w: Int, h: Int, seed: Long = 7L): Bitmap = draw(palette(template), w, h, seed)

    fun draw(p: Palette, w: Int, h: Int, seed: Long = 7L): Bitmap {
        val bmp = Bitmap.createBitmap(w.coerceAtLeast(64), h.coerceAtLeast(64), Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val W = bmp.width.toFloat(); val H = bmp.height.toFloat()
        val bg = Paint().apply { shader = LinearGradient(0f, 0f, 0f, H, p.top, p.bottom, Shader.TileMode.CLAMP) }
        c.drawRect(0f, 0f, W, H, bg)

        // Bands: alternate left / right anchors, each a capsule with a rim stroke and a soft glow under it.
        val bandH = H / 5.2f
        val r = bandH * 0.48f
        val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = W * 0.0035f; color = p.rim; alpha = 150 }
        val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = W * 0.02f; color = p.glow
            maskFilter = BlurMaskFilter(W * 0.03f, BlurMaskFilter.Blur.NORMAL)
        }
        for (i in 0 until 6) {
            val top = -bandH * 0.35f + i * bandH * 0.98f
            val left = i % 2 == 0
            val rect = if (left) RectF(-W * 0.25f, top, W * 0.78f, top + bandH) else RectF(W * 0.22f, top, W * 1.25f, top + bandH)
            fill.shader = LinearGradient(0f, rect.top, 0f, rect.bottom, lighten(p.band, 0.06f), p.band, Shader.TileMode.CLAMP)
            c.drawRoundRect(rect, r, r, fill)
            c.drawRoundRect(rect, r, r, glow)
            c.drawRoundRect(rect, r, r, rim)
        }
        // A quiet vignette keeps icons readable over the bands.
        val vig = Paint().apply {
            shader = RadialGradient(W / 2f, H * 0.45f, maxOf(W, H) * 0.75f, intArrayOf(0x00000000, 0x99000000.toInt()),
                floatArrayOf(0.45f, 1f), Shader.TileMode.CLAMP)
        }
        c.drawRect(0f, 0f, W, H, vig)
        // Fine grain (deterministic).
        val rnd = java.util.Random(seed)
        val dot = Paint().apply { color = 0xFFFFFFFF.toInt() }
        val n = (W * H / 90f).toInt().coerceAtMost(220_000)
        for (k in 0 until n) {
            dot.alpha = 4 + rnd.nextInt(7)
            c.drawPoint(rnd.nextFloat() * W, rnd.nextFloat() * H, dot)
        }
        return bmp
    }

    private fun lighten(c: Int, f: Float): Int {
        val r = ((c shr 16 and 255) + (255 - (c shr 16 and 255)) * f).toInt()
        val g = ((c shr 8 and 255) + (255 - (c shr 8 and 255)) * f).toInt()
        val b = ((c and 255) + (255 - (c and 255)) * f).toInt()
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }
}
