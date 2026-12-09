package com.luncher.home

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import java.util.concurrent.Executors

/**
 * Keeps the sidebar on screen everywhere — on top of games, full-screen videos and any app —
 * even if Android closes the launcher screen in the background to save memory.
 * Android requires a small "running" notification for this; it can be hidden in the phone's
 * notification settings.
 */
class SidebarService : Service() {
    companion object {
        private const val CHANNEL = "sidebar"
        private const val ID = 7301
        const val ACTION_REFRESH = "com.applelauncher.home.SIDEBAR_REFRESH"

        /** Start (or refresh) the always-on sidebar if it's turned on and allowed; otherwise stop it. */
        @Volatile var running = false
        fun sync(ctx: Context): Boolean {
            val s = Settings(ctx)
            val allowed = LuncherAccessibility.instance != null || android.provider.Settings.canDrawOverlays(ctx)
            // Also keeps the launcher alive so the island (music, timers…) stays on top of other apps.
            val want = allowed && ((s.sidebarOn && s.sidebarOverApps) || (s.island && s.islandOverApps))
            val i = Intent(ctx, SidebarService::class.java).setAction(ACTION_REFRESH)
            // Already running: just tell it to refresh (no new "is running" notification each time).
            if (want) {
                if (running) { if (runCatching { ctx.startService(i) }.isFailure) runCatching { ctx.startForegroundService(i) } }
                else runCatching { ctx.startForegroundService(i) }
            }
            else runCatching { ctx.stopService(Intent(ctx, SidebarService::class.java)) }
            return want
        }
    }

    private var sidebar: Sidebar? = null
    /** Game mode: the floating ball replaces the Sidebar handle while a game is on screen. */
    private var ball: GameBall? = null
    private val gameListener: () -> Unit = { main.post { applyGame() } }
    private fun gaming() = GameState.playing && Settings(this).gameBall
    private fun applyGame() {
        if (gaming()) {
            runCatching { sidebar?.detach() }
            runCatching { ball?.attach() }
        } else {
            runCatching { ball?.detach() }
            runCatching { sidebar?.attach() }
        }
    }
    private var tools: ToolsBar? = null
    @Volatile private var apps: List<AppInfo> = emptyList()
    private val io = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    /** The landscape Home Screen hides the always-on sidebar too, and brings it back after. */
    private val hold: (Boolean) -> Unit = { on -> main.post { if (on) { runCatching { sidebar?.detach() }; runCatching { ball?.detach() } } else applyGame() } }

    override fun onBind(intent: Intent?): IBinder? = null

    /** ODIN'S VAULT: gate armed → remove every launcher overlay; passed → bring them back. */
    private val vaultListener: () -> Unit = {
        if (VaultGate.required(this)) { runCatching { sidebar?.detach() }; runCatching { ball?.detach() }; runCatching { tools?.detach() } }
        else applyGame()
    }

    override fun onCreate() {
        VaultGate.watchScreen(this)
        VaultGate.listeners += vaultListener
        FloatHold.listen(hold)
        super.onCreate()
        goForeground()
        running = true
        val settings = Settings(this)
        // While gaming, apps open in a small window over the game.
        sidebar = Sidebar(this, null, settings, { apps }) { a -> GameState.launch(this, a.component) }
        ball = GameBall(this) { apps }
        GameState.listen(gameListener)
        loadApps()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Same notice, updated silently (setOnlyAlertOnce): it no longer pops up on every refresh.
        goForeground()
        running = true
        // Settings changed (side, size, apps…): rebuild the handle.
        main.post { applyGame() }
        // The tools bar: always on screen, on the Home Screen and over every app.
        // (The tools now live inside the Dynamic Island, so no separate tools window.)
        main.post { runCatching { tools?.detach(); tools = null } }
        if (intent?.action == ACTION_REFRESH) loadApps()
        return START_STICKY
    }

    private fun loadApps() {
        val s = Settings(this)
        IconFactory.CORNER = s.iconCorner / 100f
        val px = (s.iconSize * resources.displayMetrics.density).toInt() * 2
        io.execute {
            val list = runCatching { AppLoader.load(this, px, s.iconStyle, s.tint) }.getOrDefault(emptyList())
            apps = list
        }
    }

    private fun goForeground() {
        val nm = getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "Sidebar", NotificationManager.IMPORTANCE_MIN).apply {
                description = "Keeps the sidebar available over games and videos"
                setShowBadge(false)
            })
        }
        val open = PendingIntent.getActivity(this, 0,
            Intent(this, SettingsActivity::class.java).putExtra("page", "sidebar").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        @Suppress("DEPRECATION")
        val b = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_set_sidebar)
            // Quiet: never pops up again after the first time (vivo showed it on every refresh).
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_SERVICE)
            .setPriority(Notification.PRIORITY_MIN)
            .setShowWhen(false)
            .setContentTitle("BLACKGATE LUNCHER is running")
            .setContentText("Keeps the island and sidebar on top of your apps")
            .setContentIntent(open)
            .setOngoing(true)
        if (Build.VERSION.SDK_INT >= 31) b.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_DEFERRED)
        val n = b.build()
        if (Build.VERSION.SDK_INT >= 34) startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else startForeground(ID, n)
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        main.postDelayed({ runCatching { ball?.reposition() } }, 250)
    }

    override fun onDestroy() {
        running = false
        VaultGate.listeners -= vaultListener
        FloatHold.unlisten(hold)
        GameState.unlisten(gameListener)
        runCatching { ball?.detach() }; ball = null
        runCatching { sidebar?.detach() }
        runCatching { tools?.detach() }; tools = null
        sidebar = null
        io.shutdownNow()
        super.onDestroy()
    }
}
