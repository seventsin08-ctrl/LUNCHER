package com.luncher.home

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF

/**
 * Flat symbols drawn right into the island (like Apple's SF Symbols) instead of emoji:
 * weather, calendar, steps and calories. No tile or background, so they look built in.
 */
object IslandGlyphs {
    private const val WHITE = 0xFFFFFFFF.toInt()
    private const val SUN = 0xFFFFD60A.toInt()
    private const val RAIN = 0xFF64D2FF.toInt()
    private const val RED = 0xFFFF453A.toInt()
    private const val GREEN = 0xFF30D158.toInt()
    private const val ORANGE = 0xFFFF9F0A.toInt()

    /** The symbol for an emoji the info island used to show, or null if there is none. */
    fun forEmoji(e: String, size: Int): Bitmap? {
        val kind = when (e) {
            "☀️" -> "sun"; "🌤️" -> "partly"; "☁️" -> "cloud"; "🌫️" -> "fog"; "🌦️" -> "drizzle"
            "🌧️" -> "rain"; "🌨️" -> "snow"; "⛈️" -> "storm"; "🌡️" -> "thermo"
            "📅", "🗓️" -> "calendar"; "🚶" -> "walk"; "🔥" -> "flame"
            else -> return null
        }
        return draw(kind, size)
    }

    fun draw(kind: String, size: Int): Bitmap {
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val u = size / 64f
        c.scale(u, u)
        val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
        when (kind) {
            "sun" -> sun(c, 32f, 32f, 1f, fill, line)
            "partly" -> { sun(c, 23f, 22f, 0.72f, fill, line); cloud(c, 36f, 38f, 0.82f, fill) }
            "cloud" -> cloud(c, 32f, 32f, 1f, fill)
            "fog" -> { cloud(c, 32f, 26f, 0.85f, fill); line.color = WHITE; line.strokeWidth = 4f
                c.drawLine(12f, 46f, 52f, 46f, line); c.drawLine(18f, 55f, 46f, 55f, line) }
            "drizzle", "rain" -> { cloud(c, 32f, 24f, 0.88f, fill); line.color = RAIN; line.strokeWidth = 4.2f
                val n = if (kind == "rain") 3 else 2
                for (i in 0 until n) { val x = 22f + i * (20f / maxOf(1, n - 1)) * (if (n == 2) 1f else 1f)
                    if (kind == "rain") c.drawLine(x + 3f, 42f, x - 3f, 56f, line) else c.drawPoint(x, 48f + (i % 2) * 6f, line) } }
            "snow" -> { cloud(c, 32f, 24f, 0.88f, fill); fill.color = WHITE
                for ((x, y) in listOf(22f to 46f, 32f to 53f, 42f to 46f)) c.drawCircle(x, y, 3.2f, fill) }
            "storm" -> { cloud(c, 32f, 24f, 0.88f, fill); fill.color = SUN
                c.drawPath(Path().apply { moveTo(34f, 38f); lineTo(25f, 50f); lineTo(32f, 50f); lineTo(28f, 61f); lineTo(41f, 46f); lineTo(34f, 46f); close() }, fill) }
            "thermo" -> { line.color = WHITE; line.strokeWidth = 4f; c.drawRoundRect(RectF(27f, 8f, 37f, 44f), 5f, 5f, line)
                fill.color = RED; c.drawCircle(32f, 47f, 9f, fill); c.drawRect(29.5f, 24f, 34.5f, 46f, fill) }
            "calendar" -> { fill.color = WHITE; c.drawRoundRect(RectF(10f, 12f, 54f, 54f), 9f, 9f, fill)
                fill.color = RED; c.drawRoundRect(RectF(10f, 12f, 54f, 25f), 9f, 9f, fill); c.drawRect(10f, 19f, 54f, 25f, fill)
                fill.color = 0xFF1C1C1E.toInt(); for (r in 0..1) for (k in 0..2) c.drawCircle(21f + k * 11f, 34f + r * 10f, 2.6f, fill) }
            "walk" -> { fill.color = GREEN; c.drawCircle(35f, 11f, 6f, fill); line.color = GREEN; line.strokeWidth = 6f
                c.drawLine(33f, 21f, 29f, 37f, line)            // body
                c.drawLine(29f, 37f, 37f, 46f, line); c.drawLine(37f, 46f, 37f, 57f, line)   // front leg
                c.drawLine(29f, 37f, 22f, 47f, line); c.drawLine(22f, 47f, 17f, 55f, line)   // back leg
                c.drawLine(32f, 25f, 22f, 31f, line); c.drawLine(32f, 25f, 41f, 33f, line) } // arms
            "flame" -> { fill.color = ORANGE
                c.drawPath(Path().apply { moveTo(32f, 6f); cubicTo(46f, 20f, 52f, 32f, 50f, 42f); cubicTo(48f, 54f, 40f, 59f, 32f, 59f)
                    cubicTo(22f, 59f, 14f, 52f, 14f, 41f); cubicTo(14f, 32f, 20f, 26f, 24f, 20f); cubicTo(25f, 28f, 28f, 31f, 31f, 31f)
                    cubicTo(31f, 22f, 31f, 14f, 32f, 6f); close() }, fill)
                fill.color = SUN; c.drawPath(Path().apply { moveTo(32f, 34f); cubicTo(40f, 42f, 41f, 48f, 39f, 52f)
                    cubicTo(37f, 56f, 27f, 56f, 25f, 51f); cubicTo(23f, 46f, 28f, 41f, 32f, 34f); close() }, fill) }
        }
        return bmp
    }

    private fun sun(c: Canvas, cx: Float, cy: Float, k: Float, fill: Paint, line: Paint) {
        fill.color = SUN; c.drawCircle(cx, cy, 11f * k, fill)
        line.color = SUN; line.strokeWidth = 4f * k
        for (i in 0 until 8) {
            val a = Math.toRadians(i * 45.0)
            val r1 = 17f * k; val r2 = 23f * k
            c.drawLine(cx + (Math.cos(a) * r1).toFloat(), cy + (Math.sin(a) * r1).toFloat(),
                cx + (Math.cos(a) * r2).toFloat(), cy + (Math.sin(a) * r2).toFloat(), line)
        }
    }

    private fun cloud(c: Canvas, cx: Float, cy: Float, k: Float, fill: Paint) {
        fill.color = WHITE
        c.save(); c.translate(cx, cy); c.scale(k, k)
        c.drawCircle(-10f, 2f, 10f, fill)
        c.drawCircle(2f, -6f, 13f, fill)
        c.drawCircle(13f, 3f, 9f, fill)
        c.drawRoundRect(RectF(-21f, 2f, 22f, 12f), 5f, 5f, fill)
        c.restore()
    }
}
