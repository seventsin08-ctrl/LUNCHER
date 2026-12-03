package com.luncher.home

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.telephony.TelephonyManager
import android.view.View

/**
 * iPhone-style status icons, drawn like the real thing: cellular bars with the radio (5G / LTE / 3G),
 * Wi-Fi arcs, a small speaker with the media volume, and the battery pill with the level inside
 * (green with a bolt while charging, red at 20% and below). All values are read from the phone.
 */
class AppleStatus(ctx: Context) : View(ctx) {
    private val d = ctx.resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val t = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; typeface = Typeface.create("sans-serif-medium", Typeface.BOLD) }
    private val r = RectF()
    private val path = Path()

    var battery = 0; private set
    var charging = false; private set
    private var bars = -1           // 0..4, -1 = no SIM / unknown
    private var radio = ""          // "5G", "LTE", "3G", "2G" or ""
    private var wifi = -1           // 0..3, -1 = not on Wi-Fi
    private var cellData = false
    private var vol = 0f
    /** "Stay in Duo" is on: a small lock shows, like iPhone's rotation lock. */
    var locked = false
    /** Shown values ease to their new value (Apple-style smooth changes). */
    private var shownBattery = -1f
    private var shownVol = -1f
    private var volPulse = 0f

    fun refresh(level: Int, isCharging: Boolean) {
        val c = context
        battery = level.coerceIn(0, 100); charging = isCharging
        // Cellular: signal level and which radio it's on (no phone permission needed).
        runCatching {
            val tm = c.getSystemService(TelephonyManager::class.java)
            val ss = if (Build.VERSION.SDK_INT >= 28) tm?.signalStrength else null
            bars = if (ss != null && tm?.simState == TelephonyManager.SIM_STATE_READY) ss.level.coerceIn(0, 4) else -1
            radio = if (Build.VERSION.SDK_INT >= 29 && ss != null) {
                val kinds = ss.cellSignalStrengths.map { it.javaClass.simpleName }
                when {
                    kinds.any { it.contains("Nr") } -> "5G"
                    kinds.any { it.contains("Lte") } -> "LTE"
                    kinds.any { it.contains("Wcdma") || it.contains("Tdscdma") || it.contains("Cdma") } -> "3G"
                    kinds.any { it.contains("Gsm") } -> "2G"
                    else -> ""
                }
            } else ""
        }
        // Wi-Fi or mobile data.
        runCatching {
            val cm = c.getSystemService(ConnectivityManager::class.java)
            val caps = cm?.getNetworkCapabilities(cm.activeNetwork)
            wifi = if (caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true) {
                val rssi = if (Build.VERSION.SDK_INT >= 29) caps.signalStrength else -60
                when { rssi >= -60 -> 3; rssi >= -72 -> 2; rssi >= -85 -> 1; else -> 0 }
            } else -1
            cellData = caps?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true
        }
        runCatching {
            val am = c.getSystemService(AudioManager::class.java)
            val v = am.getStreamVolume(AudioManager.STREAM_MUSIC) / am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1).toFloat()
            if (shownVol >= 0f && kotlin.math.abs(v - vol) > 0.001f) volPulse = 1f
            vol = v
        }
        if (shownBattery < 0) shownBattery = battery.toFloat()
        if (shownVol < 0) shownVol = vol
        invalidate()
    }

    override fun onDraw(cv: Canvas) {
        // Ease the moving parts a little each frame until they arrive.
        var again = false
        if (kotlin.math.abs(shownBattery - battery) > 0.2f) { shownBattery += (battery - shownBattery) * 0.18f; again = true } else shownBattery = battery.toFloat()
        if (kotlin.math.abs(shownVol - vol) > 0.002f) { shownVol += (vol - shownVol) * 0.2f; again = true } else shownVol = vol
        if (volPulse > 0f) { volPulse = (volPulse - 0.04f).coerceAtLeast(0f); again = true }

        val h = height.toFloat()
        val cy = h / 2f
        var x = width.toFloat()   // drawn right to left

        // ---- Battery pill: outline, fill, cap, and the number inside (iOS 16+ style).
        val bw = 25f * d; val bh = 12f * d
        x -= 2f * d
        r.set(x - 2f * d, cy - 2.2f * d, x, cy + 2.2f * d)
        p.style = Paint.Style.FILL; p.color = 0x80FFFFFF.toInt()
        cv.drawRoundRect(r, 1f * d, 1f * d, p)
        x -= 3f * d
        r.set(x - bw, cy - bh / 2, x, cy + bh / 2)
        p.color = 0x59FFFFFF
        cv.drawRoundRect(r, 3.6f * d, 3.6f * d, p)
        val fillColor = when { charging -> 0xFF30D158.toInt(); battery <= 20 -> 0xFFFF3B30.toInt(); else -> Color.WHITE }
        val fw = (bw * shownBattery / 100f).coerceAtLeast(2f * d)
        cv.save(); cv.clipRect(r.left, r.top, r.left + fw, r.bottom)
        p.color = fillColor; cv.drawRoundRect(r, 3.6f * d, 3.6f * d, p)
        cv.restore()
        t.textSize = 8.6f * d; t.textAlign = Paint.Align.CENTER
        t.color = if (fillColor == Color.WHITE && shownBattery > 55) Color.BLACK else Color.WHITE
        val label = if (charging) "⚡$battery" else "$battery"
        t.textSize = if (label.length > 3) 7.4f * d else 8.6f * d
        cv.drawText(label, r.centerX(), cy + t.textSize * 0.36f, t)
        x = r.left - 6f * d

        // ---- Speaker with the volume as three small waves (louder = more), pulsing when it changes.
        val sx = x - 14f * d
        p.style = Paint.Style.FILL; p.color = Color.WHITE
        path.reset()
        path.moveTo(sx, cy - 2.4f * d); path.lineTo(sx + 2.6f * d, cy - 2.4f * d); path.lineTo(sx + 6f * d, cy - 5.4f * d)
        path.lineTo(sx + 6f * d, cy + 5.4f * d); path.lineTo(sx + 2.6f * d, cy + 2.4f * d); path.lineTo(sx, cy + 2.4f * d); path.close()
        cv.drawPath(path, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = 1.4f * d; p.strokeCap = Paint.Cap.ROUND
        val waves = when { shownVol <= 0.01f -> 0; shownVol < 0.34f -> 1; shownVol < 0.67f -> 2; else -> 3 }
        if (waves == 0) {
            p.color = 0xFFFF3B30.toInt()
            cv.drawLine(sx + 8f * d, cy - 3f * d, sx + 13f * d, cy + 3f * d, p)
            cv.drawLine(sx + 13f * d, cy - 3f * d, sx + 8f * d, cy + 3f * d, p)
        } else for (i in 1..3) {
            p.color = if (i <= waves) Color.WHITE else 0x40FFFFFF
            val rad = (2.6f + i * 2.4f) * d * (1f + 0.15f * volPulse)
            r.set(sx + 6f * d - rad, cy - rad, sx + 6f * d + rad, cy + rad)
            cv.drawArc(r, -45f, 90f, false, p)
        }
        x = sx - 7f * d

        // ---- Wi-Fi fan (3 arcs + dot) when on Wi-Fi.
        if (wifi >= 0) {
            val wx = x - 8f * d; val by = cy + 5f * d
            for (i in 0..2) {
                p.style = Paint.Style.STROKE; p.strokeWidth = 1.8f * d
                p.color = if (i < wifi) Color.WHITE else 0x40FFFFFF
                val rad = (4f + i * 3.4f) * d
                r.set(wx - rad, by - rad, wx + rad, by + rad)
                cv.drawArc(r, -135f, 90f, false, p)
            }
            p.style = Paint.Style.FILL; p.color = if (wifi > 0) Color.WHITE else 0x40FFFFFF
            cv.drawCircle(wx, by - 0.4f * d, 1.3f * d, p)
            x = wx - 13f * d
        } else if (cellData && radio.isNotEmpty()) {
            // ---- Mobile data: the radio name (5G / LTE…), like iPhone.
            t.textSize = 10.5f * d; t.textAlign = Paint.Align.RIGHT; t.color = Color.WHITE
            cv.drawText(radio, x, cy + t.textSize * 0.36f, t)
            x -= t.measureText(radio) + 5f * d
        }

        // ---- Cellular bars (4, rising).
        if (bars >= 0) {
            p.style = Paint.Style.FILL
            val bwid = 3f * d; val gap = 1.5f * d
            for (i in 3 downTo 0) {
                val bhgt = (3.4f + i * 2.4f) * d
                p.color = if (i < bars) Color.WHITE else 0x40FFFFFF
                r.set(x - bwid, cy + 5f * d - bhgt, x, cy + 5f * d)
                cv.drawRoundRect(r, 1f * d, 1f * d, p)
                x -= bwid + gap
            }
        }
        // ---- Rotation-lock style padlock.
        if (locked) {
            x -= 6f * d
            p.style = Paint.Style.STROKE; p.strokeWidth = 1.5f * d; p.color = Color.WHITE
            r.set(x - 7f * d, cy - 6.5f * d, x - 1f * d, cy + 0.5f * d)
            cv.drawArc(r, 180f, 180f, false, p)
            p.style = Paint.Style.FILL
            r.set(x - 9f * d, cy - 2.5f * d, x + 1f * d, cy + 5.5f * d)
            cv.drawRoundRect(r, 1.6f * d, 1.6f * d, p)
        }
        if (again) postInvalidateOnAnimation()
    }

}
