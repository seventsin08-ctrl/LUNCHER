package com.luncher.home

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator

/**
 * "Timer done" alert owned by the launcher (Settings › Timer › Timer Done Alert).
 *
 * When a countdown reaches 0 the phone shows a high-priority notification and keeps buzzing
 * until you tap Stop, tap the notification, or swipe it away. An exact alarm makes it fire
 * even when the launcher is in the background; the launcher's own 1-second ticker fires it
 * too when it is open. Each countdown fires at most once (see [Rules.shouldFire]).
 */
object TimerAlert {
    const val CHANNEL = "timer_done_v1"
    const val NOTE_ID = 7701
    private const val REQ_FIRE = 7700
    const val ACTION_FIRE = "com.luncher.home.TIMER_FIRE"
    const val ACTION_STOP = "com.luncher.home.TIMER_STOP"
    const val ACTION_RESTART = "com.luncher.home.TIMER_RESTART"
    private const val KEY_FIRED = "timer_fired_for"

    /** Buzz pattern: 0.6 s on, 0.4 s off, repeated. */
    val PATTERN = longArrayOf(0L, 600L, 400L)

    /** Pure decisions, unit-tested. */
    object Rules {
        /** Late by more than this when we notice (phone was off, app was killed) → don't buzz. */
        const val STALE_MS = 60_000L

        /** Fire for this deadline? Not twice for the same countdown, not long after the fact. */
        fun shouldFire(endAt: Long, firedFor: Long, now: Long): Boolean =
            endAt > 0L && firedFor != endAt && now >= endAt - 1_500L && now - endAt <= STALE_MS
    }

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("luncher", Context.MODE_PRIVATE)
    fun enabled(ctx: Context) = Settings(ctx).timerDoneAlert

    private fun firePi(ctx: Context): PendingIntent = PendingIntent.getBroadcast(ctx, REQ_FIRE,
        Intent(ctx, TimerAlertReceiver::class.java).setAction(ACTION_FIRE),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    /** Arm the alarm for [endAt] (wall clock). Exact when Android allows it, else within a minute. */
    fun schedule(ctx: Context, endAt: Long) {
        if (!enabled(ctx) || endAt <= 0L) return
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return
        val pi = firePi(ctx)
        runCatching {
            if (Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, endAt, pi)
            else am.setWindow(AlarmManager.RTC_WAKEUP, endAt, 60_000L, pi)
        }.onFailure { runCatching { am.setWindow(AlarmManager.RTC_WAKEUP, endAt, 60_000L, pi) } }
    }

    fun unschedule(ctx: Context) {
        runCatching { ctx.getSystemService(AlarmManager::class.java)?.cancel(firePi(ctx)) }
    }

    /** Called by the alarm and by the launcher's ticker; fires once per countdown. */
    fun maybeFire(ctx: Context) {
        val app = ctx.applicationContext
        val p = prefs(app)
        val endAt = p.getLong("timer_end", 0L)
        if (!enabled(app) || !Rules.shouldFire(endAt, p.getLong(KEY_FIRED, 0L), System.currentTimeMillis())) return
        p.edit().putLong(KEY_FIRED, endAt).apply()
        fire(app)
    }

    /** Mark an old, missed deadline as handled so it never buzzes later. */
    fun markHandled(ctx: Context, endAt: Long) { prefs(ctx).edit().putLong(KEY_FIRED, endAt).apply() }

    @Volatile private var buzzing: Vibrator? = null

    private fun fire(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        val posted = nm != null && runCatching {
            if (nm.getNotificationChannel(CHANNEL) == null) {
                nm.createNotificationChannel(NotificationChannel(CHANNEL, "Timer done", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "Buzzes until you stop it when a launcher timer finishes"
                    enableVibration(true); vibrationPattern = PATTERN
                    setSound(null, null)
                    lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                })
            }
            fun br(action: String, code: Int) = PendingIntent.getBroadcast(ctx, code,
                Intent(ctx, TimerAlertReceiver::class.java).setAction(action),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            val stop = br(ACTION_STOP, 7702)
            val restart = br(ACTION_RESTART, 7703)
            val open = PendingIntent.getActivity(ctx, 7704,
                Intent(ctx, MainActivity::class.java).setAction(ACTION_STOP).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            val mins = (prefs(ctx).getLong("timer_total", 0L) / 60_000L).toInt()
            val n = Notification.Builder(ctx, CHANNEL)
                .setSmallIcon(R.drawable.ic_qa_timer)
                .setContentTitle("Timer done")
                .setContentText(if (mins > 0) "Your $mins-minute timer has finished. Tap Stop to silence it." else "Tap Stop to silence it.")
                .setCategory(Notification.CATEGORY_ALARM)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setContentIntent(open)
                .setDeleteIntent(stop)
                .setAutoCancel(true)
                .addAction(Notification.Action.Builder(null, "Stop", stop).build())
                .addAction(Notification.Action.Builder(null, if (mins > 0) "Restart $mins min" else "Restart", restart).build())
                .build()
            // Repeats the buzz until the notification is dismissed.
            n.flags = n.flags or Notification.FLAG_INSISTENT
            nm.notify(NOTE_ID, n)
        }.isSuccess && nm.areNotificationsEnabled()
        // Our own buzz as well (alarm vibration, so it also works when the ringer is on vibrate/silent).
        // Without a visible notification there'd be nothing to stop it with, so it then buzzes ~10 s only.
        val vib = vibrator(ctx) ?: return
        val attrs = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
        runCatching {
            vib.cancel()
            if (posted) {
                @Suppress("DEPRECATION") vib.vibrate(VibrationEffect.createWaveform(PATTERN, 0), attrs)
                buzzing = vib
            } else {
                val once = LongArray(21) { i -> if (i == 0) 0L else if (i % 2 == 1) 600L else 400L }
                @Suppress("DEPRECATION") vib.vibrate(VibrationEffect.createWaveform(once, -1), attrs)
            }
        }
    }

    private fun vibrator(ctx: Context): Vibrator? =
        if (Build.VERSION.SDK_INT >= 31) ctx.getSystemService(android.os.VibratorManager::class.java)?.defaultVibrator
        else @Suppress("DEPRECATION") ctx.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator

    /** Silence: remove the notification and stop buzzing. */
    fun stop(ctx: Context) {
        val app = ctx.applicationContext
        runCatching { app.getSystemService(NotificationManager::class.java)?.cancel(NOTE_ID) }
        runCatching { (buzzing ?: vibrator(app))?.cancel() }
        buzzing = null
    }

    val ringing get() = buzzing != null
}

/** Alarm → fire; notification buttons → stop / restart. */
class TimerAlertReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        when (intent.action) {
            TimerAlert.ACTION_FIRE -> TimerAlert.maybeFire(ctx)
            TimerAlert.ACTION_STOP -> TimerAlert.stop(ctx)
            TimerAlert.ACTION_RESTART -> {
                TimerAlert.stop(ctx)
                TimerState.load(ctx.applicationContext)
                TimerState.restart(ctx.applicationContext)
            }
        }
    }
}
