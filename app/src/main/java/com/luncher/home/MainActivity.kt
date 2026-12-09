package com.luncher.home

import androidx.dynamicanimation.animation.DynamicAnimation
import android.accessibilityservice.AccessibilityService
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.Activity
import android.app.ActivityOptions
import android.app.AlertDialog
import android.app.Dialog
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.app.SearchManager
import android.app.WallpaperManager
import android.app.usage.UsageStatsManager
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.RadialGradient
import android.graphics.RenderEffect
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.ColorDrawable
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.SystemClock
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.UserManager
import android.provider.AlarmClock
import android.provider.MediaStore
import android.provider.Settings as SysSettings
import android.text.TextUtils
import android.view.GestureDetector
import android.view.Gravity
import android.view.KeyEvent
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.ViewOutlineProvider
import android.view.animation.LinearInterpolator
import android.view.animation.OvershootInterpolator
import android.view.animation.PathInterpolator
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.Space
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.doOnLayout
import androidx.core.view.drawToBitmap
import androidx.core.widget.addTextChangedListener
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

class MainActivity : Activity() {

    companion object {
        private const val CELL_H = 94
        private const val PAGE_PAD = 14
        private const val MIN_PAGES = 3
        private const val KEY_HOME_PAGES = "home_page_count"
        private const val MAX_HOME_PAGES = 101
        private const val KEY_DOCK = "dock"
        private const val KEY_RECENT = "recent"
        private const val KEY_BADGE_SEEN = "spot_badge_seen"
        /** Space kept under the App Library's last row (page dots / search pill sit there). */
        private const val LIBRARY_BOTTOM_DP = 72
        private const val REQ_PHOTO = 4100
        private const val REQ_WIDGET_BIND = 4101
        private const val REQ_WIDGET_CONFIGURE = 4102
        private const val WIDGET_HOST_ID = 1024

        private val EASE: android.view.animation.Interpolator get() = Motion.ease()
        private val SPRING = OvershootInterpolator(1.6f)

        /**
         * One Island over other apps, process-wide. A recreated Home (realm switch, configuration change)
         * must never leave the old instance's overlay window behind: the newest attach removes any other.
         */
        private var overlayOwner: java.lang.ref.WeakReference<MainActivity>? = null
    }

    /** Set in onDestroy: delayed attach callbacks of a destroyed Home do nothing. */
    private var destroyed = false

    private lateinit var prefs: SharedPreferences
    private lateinit var settings: Settings
    private lateinit var appWidgetManager: AppWidgetManager
    private lateinit var appWidgetHost: AppWidgetHost
    private var appliedVersion = -1

    private lateinit var root: FrameLayout
    private lateinit var scrim: View
    private lateinit var content: LinearLayout
    private lateinit var pager: ViewPager2
    private lateinit var dots: LinearLayout
    private lateinit var searchPill: TextView
    private lateinit var dockRow: LinearLayout
    private var dockWidthAnimator: ValueAnimator? = null
    private var dockWidthSpring: androidx.dynamicanimation.animation.SpringAnimation? = null
    private var dockTargetWidth = 0
    private var displayedDockKeys: List<String> = emptyList()
    private lateinit var defaultBanner: TextView
    private lateinit var searchOverlay: LinearLayout
    private lateinit var searchField: EditText
    private lateinit var appleKeys: AppleKeyboard
    private lateinit var searchHeader: TextView
    private lateinit var calcRow: TextView
    private lateinit var searchExtras: LinearLayout
    private lateinit var webRow: TextView
    private lateinit var editBar: FrameLayout
    private lateinit var gestures: GestureDetector
    private lateinit var switcher: AppSwitcher
    private lateinit var headsetPopup: HeadsetPopup
    private lateinit var island: DynamicIsland
    private lateinit var controlCenter: ControlCenter
    private var focusId: String? = null

    // ---- iPhone features 1–35 (see Ios.kt). One Stage decides what may show, so nothing overlaps.
    private val stage = Ios.Stage()
    private lateinit var nc: NotificationCenter
    private lateinit var todayView: TodayView
    private lateinit var standBy: StandBy
    /** Sideways Clock (replaced iPhone Duo): clock + timer halves, up to 3 slides. */
    private lateinit var sideClock: SideClock
    private lateinit var lockCover: LockCover
    private lateinit var chargingRing: ChargingRing
    private lateinit var landscape: LandscapeHome
    private var sky: SkyView? = null
    private var orientationWatch: android.view.OrientationEventListener? = null
    private var sidewaysDir = 0f
    private var sidewaysSince = 0L
    private var lastLaunchView: View? = null
    private var lastLaunchAt = 0L
    /** Icon Stacking: extra apps carried along with the one being dragged. */
    private val stackCarry = ArrayList<String>()
    private var stackBadge: TextView? = null
    private val timerListener: () -> Unit = { refreshIslandTimer() }
    private var timerWasRunning = false
    private lateinit var spatialWall: SpatialImageView
    private var spatialWallUri: String? = null
    private var wasCharging: Boolean? = null

    private val searchAdapter by lazy {
        AppListAdapter(false, { a, v -> launch(a, v) }, { a, v -> showAppMenu(a, v) })
    }
    private val pagesAdapter = PagesAdapter()

    private var allApps: List<AppInfo> = emptyList()
    private var appsReady = false
    private var pages: List<Page> = emptyList()
    private var searchResults: List<AppInfo> = emptyList()

    private var batteryLevel = 0
    private var batteryCharging = false
    private var batteryRing: BatteryRingView? = null
    private var batteryText: TextView? = null

    private val photoCache = HashMap<String, Bitmap>()
    private var pendingPhotoId: String? = null

    private val badgeViews = ArrayList<Pair<String, TextView>>()

    // Now Playing
    private var mediaController: MediaController? = null
    private var mediaListening = false
    private var musicViews: MusicViews? = null

    // Motion & modes
    private var menuLayer: FrameLayout? = null
    /** Runs after the menu closes and its chosen action has started (used to reopen a folder). */
    private var menuOnClose: (() -> Unit)? = null
    private var currentBlur = 0f
    private var blurAnimator: ValueAnimator? = null
    private var entrancePending = true
    private var isActive = false
    private var insetTop = 0
    private var insetBottom = 0

    // Edit mode / drag
    private var editMode = false
    private val jiggles = ArrayList<ObjectAnimator>()
    private var drag: DragState? = null
    private var dragGhost: ImageView? = null
    /** The icon still gliding into place after a drop (Smooth Drop). */
    private var landingGhost: View? = null
    private var activeFolderDialog: FolderDialog? = null
    private var widgetDrag: WidgetDragState? = null
    private var activeResizeHandle: Pair<View, View.OnTouchListener>? = null
    private var pendingHomeHold: Runnable? = null
    /** App whose long-press menu is open while the finger is still down; moving it starts a drag. */
    private var menuHold: Triple<AppInfo, Boolean, View>? = null
    private var menuHoldCancelled = false
    private var holdX = 0f
    private var holdY = 0f
    private var previewOrder: List<String>? = null
    /** A blank page exists only for this drag until an item is dropped on it. */
    private var temporaryDragPageCount = 0
    private var folderHoverView: View? = null
    private var pendingReorder: Runnable? = null
    private var pendingReorderKey: String? = null
    private data class ScreenPosition(val page: Int, val x: Int, val y: Int)
    private var reflowPositions: Map<String, ScreenPosition> = emptyMap()
    private var reflowRevision = 0
    private val edgeFlip = Runnable { flipPageDuringDrag() }
    private var edgeDir = 0

    private val io = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val showSearchPill = Runnable { setPillMode(wantSearch = true) }

    private val cols: Int get() = settings.columns
    /** Icon size, never bigger than a grid cell (so the 4th column always fits on screen). */
    private val iconDp: Int get() = minOf(settings.iconSize,
        (cellW() / resources.displayMetrics.density - 14f).toInt().coerceAtLeast(36))
    private val anim: Float get() = settings.animScale
    private fun dur(ms: Long): Long = (ms * anim).toLong()

    private val packageReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            reloadApps()
            // An app was installed or updated: the face shows its logo.
            if (i.action == Intent.ACTION_PACKAGE_ADDED || i.action == Intent.ACTION_PACKAGE_REPLACED)
                i.data?.schemeSpecificPart?.let { pkg -> mainHandler.postDelayed({ peekApp(pkg) }, 600) }
        }
    }

    // ================================================================ Gilbert's feelings
    private var lastGazeAt = 0L
    private val appMoodListener: (String) -> Unit = { pkg -> mainHandler.post {
        updateGilbertMood(pkg)
        allApps.firstOrNull { it.packageName == pkg }?.let { GilbertMemory.app(this, it.label) }
    } }

    /** What Gilbert feels about what's on screen (and the time / phone state). */
    private fun updateGilbertMood(pkg: String? = GameState.foreground) {
        if (!::island.isInitialized) return
        if (!settings.gilbertEmotions) { island.setFaceMood("neutral"); return }
        val hour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
        val h = runCatching { Gilbert.health(this) }.getOrNull()
        val mood = when {
            searchingNow -> "curious"
            isActive && (hour >= 23 || hour < 6) -> "sleepy"
            h != null && h.battery in 0..15 && !h.charging -> "sad"
            isActive -> if (Gilbert.heldCount() > 0) "thinking" else "neutral"
            pkg != null -> appMood(pkg)
            else -> "neutral"
        }
        island.setFaceMood(mood)
        gilbertMood = mood
    }

    /** Watching (video), listening (music), chatting (happy), browsing/searching (curious)… */
    private fun appMood(pkg: String): String {
        val p = pkg.lowercase()
        val cat = if (Build.VERSION.SDK_INT >= 26) runCatching { packageManager.getApplicationInfo(pkg, 0).category }.getOrDefault(-1) else -1
        return when {
            listOf("youtube", "netflix", "tiktok", "musically", "ugc.trill", "video", "primevideo", "disney", "hbo", "iqiyi",
                "viu", "twitch", "bilibili", "vlc", "mxtech").any { p.contains(it) } || cat == android.content.pm.ApplicationInfo.CATEGORY_VIDEO -> "watching"
            listOf("spotify", "music", "soundcloud", "deezer", "podcast").any { p.contains(it) } || cat == android.content.pm.ApplicationInfo.CATEGORY_AUDIO -> "listening"
            listOf("chrome", "browser", "firefox", "opera", "quicksearch", "googlequicksearchbox", "bing", "duckduckgo").any { p.contains(it) } -> "curious"
            listOf("messenger", "orca", "whatsapp", "telegram", "viber", "messaging", "instagram", "snapchat", "discord").any { p.contains(it) } ||
                cat == android.content.pm.ApplicationInfo.CATEGORY_SOCIAL -> "happy"
            listOf("camera", "gallery", "photos", "albums").any { p.contains(it) } || cat == android.content.pm.ApplicationInfo.CATEGORY_IMAGE -> "love"
            cat == android.content.pm.ApplicationInfo.CATEGORY_PRODUCTIVITY || cat == android.content.pm.ApplicationInfo.CATEGORY_NEWS -> "thinking"
            else -> "neutral"
        }
    }

    /** Gilbert's red bubble + the logos of held apps next to him. */
    private fun refreshHeld() {
        if (!::island.isInitialized) return
        island.setFaceBadge(Gilbert.heldCount())
        island.setHeld(Gilbert.held.entries.reversed().map { (pkg, n) ->
            Triple(allApps.firstOrNull { it.packageName == pkg }?.icon, n, pkg)
        })
    }

    // ---- Gilbert talks now and then
    private var nextTalk = System.currentTimeMillis() + 25_000
    private var gilbertMood = "neutral"
    private fun maybeTalk() {
        if (!::island.isInitialized || !settings.islandFace || !settings.gilbertTalk || GameState.playing || searchingNow) return
        val now = System.currentTimeMillis()
        if (now < nextTalk) return
        nextTalk = now + settings.gilbertTalkMin * 60_000L + (Math.random() * 90_000).toLong()
        island.say(GilbertTalk.line(this, settings, gilbertMood))
    }

    /** Tap Gilbert: his card (held notifications, noisiest apps, phone check). */
    /**
     * Classic launcher housekeeping: no Gilbert tile / share target, and the old "All Father" system
     * is gone for good — its stored information is deleted and anything it had switched off comes back.
     */
    private fun classicCleanup() {
        if (!Features.GILBERT) for (c in listOf(GilbertTileService::class.java, GilbertShareActivity::class.java)) runCatching {
            val cn = android.content.ComponentName(this, c)
            if (packageManager.getComponentEnabledSetting(cn) != android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED)
                packageManager.setComponentEnabledSetting(cn, android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED, android.content.pm.PackageManager.DONT_KILL_APP)
        }
        if (prefs.getBoolean("af_removed_v187", false)) return
        runCatching {
            val old = getSharedPreferences("allfather", MODE_PRIVATE)
            if (old.getBoolean("mode", false)) {
                settings.island = old.getBoolean("was_island", true); settings.islandTools = old.getBoolean("was_tools", true)
                settings.sideHud = old.getBoolean("was_side", true); settings.sidebarOn = old.getBoolean("was_sidebar", true)
            }
            old.edit().clear().commit()
            deleteSharedPreferences("allfather")
            java.io.File(filesDir, "allfather").deleteRecursively()
        }
        prefs.edit().putBoolean("af_removed_v187", true).apply()
    }

    // Tap Gilbert: his console. Double-tap: his console, already listening — just talk.
    private var lastGilTap = 0L
    private val gilSingle = Runnable { openGilbert() }
    private fun gilbertTap() {
        val now = System.currentTimeMillis()
        if (now - lastGilTap < 320) {
            lastGilTap = 0L
            root.removeCallbacks(gilSingle)
            GilbertConsole.openInbox = { if (::sideHud.isInitialized) sideHud.openHistory(); Gilbert.clearHeld() }
            GilbertConsole.openTools = { if (::island.isInitialized) island.toggleTools() }
            haptic(root, HapticFeedbackConstants.CONFIRM)
            GilbertLauncher.open(this, null, byVoice = true)
        } else {
            lastGilTap = now
            root.postDelayed(gilSingle, 320)
        }
    }

    private fun openGilbert() {
        // One place for everything: his HUD console (00 NOW has what the card used to show).
        GilbertConsole.openInbox = { if (::sideHud.isInitialized) sideHud.openHistory(); Gilbert.clearHeld() }
        GilbertConsole.openTools = { if (::island.isInitialized) island.toggleTools() }
        GilbertLauncher.open(this)
        if (true) return
        Gilbert.showPanel(this, root, settings,
            appInfo = { pkg -> allApps.firstOrNull { it.packageName == pkg }?.let { it.icon to it.label } },
            openApp = { pkg ->
                Gilbert.held.remove(pkg); island.setFaceBadge(Gilbert.heldCount())
                packageManager.getLaunchIntentForPackage(pkg)?.let { runCatching { startActivity(it) } }
            },
            openInbox = { if (::sideHud.isInitialized) sideHud.openHistory(); Gilbert.clearHeld() },
            openTools = { island.toggleTools() },
            openChat = { GilbertLauncher.open(this) })
    }

    /** Pop this app's logo in the island's round face. */
    private fun peekApp(pkg: String) {
        if (!::island.isInitialized || !settings.islandFace) return
        val bmp = allApps.firstOrNull { it.packageName == pkg }?.icon ?: runCatching {
            val d = packageManager.getApplicationIcon(pkg)
            val b = android.graphics.Bitmap.createBitmap(96, 96, android.graphics.Bitmap.Config.ARGB_8888)
            val cv = android.graphics.Canvas(b); d.setBounds(0, 0, 96, 96); d.draw(cv); b
        }.getOrNull()
        island.peekIcon(bmp)
    }
    /** Zoom the home screen in when the phone is unlocked. */
    private val unlockReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            // Android unlocked (layer 1). If Android had locked, the Vault gate is now armed: Home stays
            // behind it until the separate Vault code is entered. Android's unlock never opens the Vault.
            vault?.androidUnlocked()
            if (VaultGate.required(this@MainActivity)) { showVaultGate(); return }
            if (!isActive && !isFinishing && vaultPrivacyOn()) { mainHandler.removeCallbacks(delayedAttach); mainHandler.postDelayed(delayedAttach, 300) }
            if (isActive || hasWindowFocus()) {
                if (settings.ios("lockpage") && ::lockCover.isInitialized && !overlayOpen()) lockCover.show() else playUnlockZoom()
            }
        }
    }

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) = updateBattery(i)
    }

    private class MusicViews(
        val art: ImageView,
        val bg: ImageView,
        val title: TextView,
        val artist: TextView,
        val source: TextView,
        val play: ImageView,
        val hint: TextView,
        val body: View
    )

    private class DragState(
        val app: AppInfo,
        val fromDock: Boolean,
        val source: View,
        val floating: ImageView,
        val size: Int,
        val originFolderId: String? = null
    )

    private class WidgetDragState(
        val widget: PlacedWidget,
        val page: Int,
        val source: View,
        val floating: ImageView,
        val width: Int,
        val height: Int,
        val grabX: Float,
        val grabY: Float
    )

    private data class HomeFolder(val id: String, val name: String, val keys: List<String>)

    // ================================================================ lifecycle

    private var pendingHello: Runnable? = null
    private var libraryIme: ((Int) -> Unit)? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CrashLog.install(this)
        HighRefresh.apply(this)   // fastest refresh rate the screen has (90/120 Hz…)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        prefs = getSharedPreferences("luncher", MODE_PRIVATE)
        // Themes: one-time Default recovery snapshot + "My Setup" (nothing on screen changes).
        Thread { runCatching { ThemeStore.migrate(applicationContext) } }.start()
        settings = Settings(this)
        appWidgetManager = AppWidgetManager.getInstance(this)
        appWidgetHost = AppWidgetHost(this, WIDGET_HOST_ID)
        applyStyleGlobals()
        Motion.scale = motionScaleNow()
        useHighestRefreshRate()
        buildUi()
        setContentView(root)
        ContextCompat.registerReceiver(
            this, unlockReceiver, IntentFilter(Intent.ACTION_USER_PRESENT), ContextCompat.RECEIVER_EXPORTED
        )
        headsetPopup = HeadsetPopup.get(this)
        headsetPopup.attach(this, root)
        island = DynamicIsland(this, root, { openAssistant() }, { showVolumePanel() }, { settings.haptics })
        island.onChanged = { landDock?.refresh() }
        setupVault()
        controlCenter = ControlCenter(this, root,
            music = { currentMusic() },
            musicPlaying = { MediaPolicy.active(mediaController?.playbackState?.state) },
            playPause = { togglePlay() },
            next = { mediaController?.transportControls?.skipToNext() },
            prev = { mediaController?.transportControls?.skipToPrevious() },
            focusLabel = { Focus.current(this)?.name ?: "Off" },
            onFocus = { showFocusSheet() },
            onTimer = { showTimerPicker(null) },
            onLock = { lockScreen() },
            onBlur = { on -> animateBlur(if (on) dp(26).toFloat() else 0f, dur(260)) },
            haptics = { settings.haptics })
        controlCenter.media = { currentIslandMedia() }
        controlCenter.mediaTitle = {
            mediaController?.metadata?.let { m ->
                (m.getString(MediaMetadata.METADATA_KEY_TITLE) ?: "Now Playing") to (m.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: "")
            }
        }
        controlCenter.musicApp = { mediaController?.packageName?.let { packageManager.getLaunchIntentForPackage(it) } }
        controlCenter.onVolumePanel = { showVolumePanel() }
        controlCenter.tileStyle = settings.ccStyle
        applyIslandLook()
        island.onMoved = { dx, dy ->
            // Remember where you dragged it (saved in dp so it fits any screen density). With
            // Centre on Camera on, the drag is saved as your adjustment from the camera, so it sticks.
            IslandGeometry.applyDrag(settings, resources.displayMetrics.density, islandOnCam, dx, dy)
            appliedVersion = settings.version
            ViewCompat.requestApplyInsets(root)
        }
        // Re-colour everything when the wallpaper changes.
        ThemeEngine.watch(this) {
            applyStyleGlobals(); restylePersistent(); applyIslandLook()
            // Gilbert's colours follow the new wallpaper too.
            if (::island.isInitialized) island.configureFace(settings)
            overlayIsland?.configureFace(settings)
            rebuild()
        }
        TimerState.load(this)
        TimerState.add(timerListener)
        focusId = Focus.current(this)?.id
        island.enabled = settings.island
        island.popupMs = settings.islandPopupMs.toLong()
        island.alwaysShow = settings.islandAlways
        applyIslandExtras(island)
        island.faceOn = settings.islandFace
        island.configureFace(settings)
        island.onFaceTap = { gilbertTap() }
        island.beatsOn = settings.islandBeats
        island.onBeatsToggle = { on ->
            settings.islandBeats = on; overlayIsland?.beatsOn = on
            if (on && !Beats.allowed(this)) runCatching { requestPermissions(arrayOf(android.Manifest.permission.RECORD_AUDIO), 7710) }
        }
        Gilbert.onHeldChanged = { mainHandler.post { refreshHeld() } }
        island.onHeldTap = { pkg ->
            // Tap a logo beside Gilbert: what that app sent.
            if (::sideHud.isInitialized) sideHud.openHistoryFor(pkg)
            Gilbert.held.remove(pkg); refreshHeld()
        }
        // The tools live in the island: hidden around the camera, tap it to open them.
        island.idleTools = if (settings.islandTools) ({ idleTools() }) else null
        island.quickActions = null // only one tools bar (ToolsBar) — none inside the island
        island.sideIndex = getSharedPreferences("luncher", MODE_PRIVATE).getInt("isl_side_mode", 0)
        island.onSideIndex = { getSharedPreferences("luncher", MODE_PRIVATE).edit().putInt("isl_side_mode", it).apply() }
        island.keepSwipe = settings.islandKeepSwipe
        island.pinnedId = if (settings.islandKeepSwipe) getSharedPreferences("luncher", MODE_PRIVATE).getString("isl_pinned", null) else null
        island.onPinned = { id -> getSharedPreferences("luncher", MODE_PRIVATE).edit().putString("isl_pinned", id).apply()
            island.pinnedId = id; overlayIsland?.pinnedId = id }
        island.peekIndex = getSharedPreferences("luncher", MODE_PRIVATE).getInt("isl_peek_mode", 0)
        island.onPeekIndex = { i -> getSharedPreferences("luncher", MODE_PRIVATE).edit().putInt("isl_peek_mode", i).apply()
            island.peekIndex = i; overlayIsland?.peekIndex = i }
        island.allow = { id ->
            settings.islandAllows(when {
                id == "timerdone" -> "timer"
                id.startsWith("ongoing:") -> id.split(":")[1]
                id == "mic" || id == "camera" -> "privacy"
                else -> id
            })
        }
        loadSpatialWallpaper()
        ViewCompat.requestApplyInsets(root)

        switcher = AppSwitcher(
            this, root,
            onOpen = { app, v -> switcher.hide(0f); launch(app, v) },
            onRemove = { app -> dismissFromSwitcher(app) },
            onClosed = { animateBlur(0f, dur(220)); restoreHome(true) }
        )

        gestures = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onFling(e1: MotionEvent?, e2: MotionEvent, velocityX: Float, velocityY: Float): Boolean {
                if (e1 == null || overlayOpen() || editMode || drag != null) return false
                if (::island.isInitialized && island.hit(e1.rawX, e1.rawY)) return false
                if (SmartStackView.touching) return false
                if (pages.getOrNull(pager.currentItem) is Page.Library) return false
                val dy = e2.y - e1.y
                val dx = e2.x - e1.x
                // Today View: swipe right on the first page.
                if (abs(dx) > abs(dy) * 1.5f && dx > dp(80) && velocityX > 800 && pager.currentItem == 0 &&
                    settings.ios("today")) { openToday(); return true }
                if (abs(dy) < abs(dx) * 1.5f) return false
                if (dy > dp(70) && velocityY > 700) {
                    // Pull down from the top of the screen: Notification Center; anywhere else: Search.
                    if (settings.ios("nc") && e1.rawY < root.height * 0.22f) openNc() else onSwipeDown()
                    return true
                }
                if (dy < -dp(80) && velocityY < -700) {
                    if (settings.spotlightSearch && settings.searchSwipeUp && !overlayOpen() && !editMode) { openSearch(); return true }
                    if (settings.swipeUp == "library") {
                        onSwipeUp(); return true
                    }
                    return false
                }
                return false
            }

            override fun onDoubleTap(e: MotionEvent): Boolean {
                if (!settings.doubleTapLock || overlayOpen() || editMode) return false
                lockScreen()
                return true
            }
        })

        NotificationService.onChange = { updateBadges() }
        NotificationService.onPosted = { pkg, title, text ->
            // Gilbert sees everything: counts it, pops the app's logo, and decides whether it may
            // pop up now (priority apps / within the limit) or waits quietly with him.
            Gilbert.record(this, pkg)
            Gilbert.note(this, pkg, title, text)
            // Gaming: the game ball decides (Everyone / Priority / No one) and shows a small banner beside it.
            val ballNow = GameBall.instance
            val gameHandled = GameState.playing && ballNow != null && pkg != GameState.foreground
            if (gameHandled) ballNow!!.onNotification(pkg, title, text, allApps.firstOrNull { it.packageName == pkg }?.icon)
            // You're already in that app: it can see its own messages, so nothing pops up for it.
            // Other apps keep popping up as usual.
            val inThatApp = (settings.gilbertQuietInApp && !isActive && GameState.foreground == pkg) ||
                settings.notifStyle == "original"   // Android's own banners only
            // Scheduled Summary (feature 24): these apps wait quietly and arrive together later.
            val held = settings.ios("summary") && pkg in settings.summaryApps && !gameHandled
            if (held) holdForSummary(pkg, title, text)
            if (!inThatApp && !gameHandled && !held) {
                if (pkg !in settings.gilbertQuiet) peekApp(pkg)
                val isMessage = NotificationService.lastChat[pkg] != null && title.isNotBlank()
                if (Gilbert.shouldPop(this, settings, pkg, isMessage)) showNotificationInIsland(pkg, title, text)
            }
        }
        IslandServices.liveApps = settings.liveApps
        NotificationService.onOngoing = { refreshOngoing() }
        startPrivacyWatch()
        sideHud = SideHud(this, settings)
        GilbertConsole.openInbox = { sideHud.openHistory(); Gilbert.clearHeld() }
        GilbertConsole.openTools = { if (::island.isInitialized) island.toggleTools() }
        sideHud.onPlayPause = { togglePlay() }
        sideHud.onMoved = { setupSidebar() }
        NotificationService.loadHistory(this)
        // Recently used apps for the side island's extension (tap to switch apps).
        sideHud.deviceProvider = { runCatching { HeadsetPopup.get(this).connectedNow() }.getOrNull() }
        sideHud.recentProvider = {
            switcherEntries().map { e ->
                val app = e.app
                app.icon to {
                    runCatching {
                        startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setComponent(app.component)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED))
                    }
                    Unit
                }
            }
        }
        sideHud.historyProvider = { NotificationService.chatHistory.values.toList() }
        sideHud.appLookup = { pkg -> allApps.firstOrNull { it.packageName == pkg }?.let { it.icon to it.label } }
        sideHud.openChat = { c ->
            val pi = c.open
            if (pi != null) IslandServices.send(this, pi)
            else packageManager.getLaunchIntentForPackage(c.pkg)?.let { runCatching { startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
        }
        root.post { runCatching { sideHud.rest() } }
        setupSidebar()
        GameState.listen(gameListener)
        GameState.appListeners += appMoodListener
        GameState.appListeners += landDockAppListener
        root.postDelayed({ setupTapZone() }, 600)
        setupIos()
        InfoData.listen(infoListener)
        mainHandler.postDelayed(infoTicker, 1500)
        runCatching { getSystemService(android.hardware.camera2.CameraManager::class.java).registerTorchCallback(torchCallback, mainHandler) }
        ContextCompat.registerReceiver(this, ringerReceiver, IntentFilter(android.media.AudioManager.RINGER_MODE_CHANGED_ACTION), ContextCompat.RECEIVER_EXPORTED)
        // "hello" only when the launcher is set up fresh: first install, or after a reset / imported setup.
        // (Anyone who already saw it in an earlier version counts as set up.)
        // Also once after every update: "hello", then What's New with everything that changed.
        // BLACKGATE first run (fresh install only): shield intro → optional Support → Home; hello waits for it.
        val welcomeFirst = settings.blackgateIntro && !WelcomeActivity.isDone(this) && WelcomeActivity.freshInstall(this)
        if (welcomeFirst) runCatching { startActivity(Intent(this, WelcomeActivity::class.java)); overridePendingTransition(0, 0) }
        val cur = WhatsNew.current(this)
        val seen = prefs.getInt("seen_launcher_version", -1)
        val fresh = !prefs.getBoolean("hello_done", false) && !prefs.contains("hello_seen_version")
        if (fresh || (cur > 0 && cur != seen)) {
            prefs.edit().putBoolean("hello_done", true).putInt("seen_launcher_version", cur).apply()
            val from = if (seen in 1 until cur) seen else cur - 1
            // hello → a short tour of the features → what changed in this update
            val hello = Runnable { showHello { WhatsNew.showTour(this, root) { if (cur > 0) WhatsNew.show(this, root, from, cur) } } }
            if (welcomeFirst) pendingHello = hello else root.postDelayed(hello, 300)
        }
        // 188: every notification pops up in the top Dynamic Island, the island sits on the camera,
        // and the dual (split) island is on. Applied once; the user can change them again after.
        if (!prefs.getBoolean("mig_188_island", false)) {
            settings.notifStyle = "launcher"
            settings.islandOnCamera = true
            settings.setIos("split", true)
            prefs.edit().putBoolean("mig_188_island", true).apply()
        }
        // 190: on the camera the island now keeps its own sideways/up-down adjustment. Carry over a
        // Left/Right you'd already set while it was on the camera, so nothing jumps.
        if (!prefs.getBoolean("mig_190_island_cam", false)) {
            if (settings.islandOnCamera && settings.islandCamDx == 0)
                settings.islandCamDx = settings.islandX.coerceIn(IslandGeometry.CAM_DX_RANGE)
            prefs.edit().putBoolean("mig_190_island_cam", true).apply()
        }
        // 191: older versions could save the camera's own offset as your Left/Right position, which
        // pushed the island off the side of the screen. Start the position fresh once (on the camera).
        if (!prefs.getBoolean("mig_191_island_pos", false)) {
            settings.islandX = 0; settings.islandNudge = 0
            settings.islandCamDx = 0; settings.islandCamDy = 0
            settings.islandAppsDx = 0; settings.islandAppsDy = 0
            settings.islandLandDx = 0; settings.islandLandDy = 0
            settings.islandOnCamera = true
            prefs.edit().putBoolean("mig_191_island_pos", true).apply()
        }
        // 192: the new look from your references — the small round glass Lens island on the camera,
        // always there and locked in place. Applied once; change any of it in Settings › Dynamic Island.
        if (!prefs.getBoolean("mig_192_island_lens", false)) {
            settings.islandStyle = "lens"
            settings.islandFace = false
            settings.islandAlways = true
            settings.islandLocked = true
            settings.islandOnCamera = true
            prefs.edit().putBoolean("mig_192_island_lens", true).apply()
        }
        // 193: the lock stays available but starts off, so you can move the island; the tools come back.
        if (!prefs.getBoolean("mig_193_unlock", false)) {
            settings.islandLocked = false
            settings.islandTools = true
            prefs.edit().putBoolean("mig_193_unlock", true).apply()
            // A one-time tip in the island itself.
            root.postDelayed({
                if (::island.isInitialized) island.flash(IslandActivity("tip193", null, R.drawable.ic_qa_timer, Color.WHITE,
                    "Tap for Music, Timer & more", "Tap music for its player", "", false, 0xFF0A84FF.toInt()), 5000)
            }, 2500)
        }
        // 202: Simple Mode keeps the Dynamic Island now (Duo and Sidebar go off instead).
        if (!prefs.getBoolean("mig_202_simple", false)) {
            settings.migrateSimple202()
            prefs.edit().putBoolean("mig_202_simple", true).apply()
        }
        // 194: you want it locked in place: Lock Position back on (Settings › Dynamic Island to change).
        if (!prefs.getBoolean("mig_194_lock", false)) {
            settings.islandLocked = true
            prefs.edit().putBoolean("mig_194_lock", true).apply()
        }
        registerReceivers()
        if (intent?.getBooleanExtra("island_demo", false) == true) root.postDelayed({ islandDemo.show() }, 600)
        appliedVersion = settings.version
        reloadApps()
    }

    override fun onStart() {
        super.onStart()
        runCatching { appWidgetHost.startListening() }
    }

    override fun onStop() {
        runCatching { appWidgetHost.stopListening() }
        super.onStop()
    }

    override fun onResume() {
        // Back on the Home Screen: the island just stays where it is instead of animating back in.
        if (::island.isInitialized) island.settleInstantly(700)
        // Back from the BLACKGATE first run: now the hello / tour can play.
        if (pendingHello != null && WelcomeActivity.isDone(this)) { val h = pendingHello!!; pendingHello = null; root.postDelayed(h, 300) }
        DuoGuard.armed = false
        // Came back because the phone's Recents was closed over Duo: show the Duo App Switcher instead.
        if (DuoGuard.bounced) {
            DuoGuard.bounced = false
            root.postDelayed({ if (::landscape.isInitialized && landscape.isShowing) landscape.openSwitcher() }, 180)
        }
        super.onResume()
        classicCleanup()
        // Back home: clear any leftover Gilbert console task out of recent apps.
        runCatching {
            getSystemService(android.app.ActivityManager::class.java).appTasks.forEach { t ->
                val base = t.taskInfo.baseIntent.component?.className ?: return@forEach
                if (base.endsWith("GilbertChatActivity") || base.endsWith("GilbertShareActivity")) t.finishAndRemoveTask()
            }
        }
        GameState.leftApps()   // back on the Home Screen: no game on screen
        if (::pager.isInitialized) pager.post { runCatching { pager.requestTransform() } }
        mainHandler.post { updateGilbertMood() }
        if (::island.isInitialized) root.post { setupTapZone() }
        // "Show hello again" from Settings › General.
        if (prefs.getBoolean("hello_force", false)) {
            prefs.edit().remove("hello_force").apply()
            root.postDelayed({ showHello() }, 250)
        }
        Tilt.resume()
        if (::island.isInitialized) island.liquidPaused = false
        zoomBackToIcon()
        sky?.wake()
        if (Focus.applySchedule(this) || Focus.current(this)?.id != focusId) applyFocusState(announce = true)
        isActive = true
        if (tiltWanted()) runCatching { orientationWatch?.enable() }
        // The "System online" wake word was replaced by double-tapping Gilbert: switch it off once.
        getSharedPreferences("luncher", MODE_PRIVATE).let { pr ->
            if (!pr.getBoolean("wake_off_v176", false)) { settings.voiceOn = false; pr.edit().putBoolean("wake_off_v176", true).apply() } }
        runCatching { VoiceService.sync(this) }
        if (::sideHud.isInitialized) runCatching { sideHud.rest() }
        mainHandler.removeCallbacks(overlayKeeper)
        if (::island.isInitialized) detachOverlayIsland()
        // Hidden by triple-tap while you were in an app: back on the Home Screen it returns.
        // (Hidden right here on the Home Screen: it returns the next time you come back.)
        if (islandHiddenUntil != 0L && !hiddenOnHome) showIslandAgain()
        hiddenOnHome = false
        refreshOngoing()
        root.postDelayed({ askOverAppsPermission() }, 1200)
        if (::headsetPopup.isInitialized) headsetPopup.hostResumed = true
        defaultBanner.visibility = if (isDefaultHome()) View.GONE else View.VISIBLE
        if (settings.version != appliedVersion) applySettings()
        if (prefs.getBoolean("s_apply_wallpaper", false)) {
            prefs.edit().putBoolean("s_apply_wallpaper", false).apply()
            applyGlassWallpaper()
        }
        if (::landscape.isInitialized && landscape.isShowing) root.postDelayed({ if (landscape.isShowing) landscapeChrome(false) }, 120)
        if (settings.pendingEdit) {
            settings.pendingEdit = false
            mainHandler.postDelayed({ enterEditMode() }, 250)
        }
        setupMedia()
        updateBadges()
        if (content.alpha < 1f && !switcher.isShowing) restoreHome(animated = true)
        // ODIN'S VAULT: the Home Screen is in front — recheck Android's state, then watch afresh.
        vault?.homeShown()
        // The gate may have been raised while Home was in the background: pin once it's in front.
        VaultGate.gateInFront = vaultGateView != null
        if (vaultGateView != null) root.post { pinVaultGate() }
    }

    override fun onPause() {
        DuoGuard.armed = ::landscape.isInitialized && landscape.isShowing && settings.duoSwitcher && settings.duoOwnRecents
        DuoGuard.pausedAt = System.currentTimeMillis()
        // Opened an app from the landscape page: the side bars may show over other apps again.
        if (::landscape.isInitialized && landscape.isShowing) landscapeChrome(true)
        Tilt.pause()
        VaultGate.gateInFront = false
        vault?.homeHidden()
        if (::island.isInitialized) island.liquidPaused = true
        orientationWatch?.disable()
        isActive = false
        // Wait a moment: if you're only opening the launcher's own Settings, stay off.
        mainHandler.removeCallbacks(delayedAttach)
        mainHandler.postDelayed(delayedAttach, 450)
        // Keep it there while you're in other apps: if Android drops the window (or you just granted
        // the permission), it comes straight back.
        mainHandler.removeCallbacks(overlayKeeper)
        mainHandler.postDelayed(overlayKeeper, 4000)
        if (::headsetPopup.isInitialized) headsetPopup.hostResumed = false
        activeFolderDialog?.let { folder ->
            if (folder.draggingMember) {
                folder.draggingMember = false
                folder.dismiss()
            }
        }
        if (activeResizeHandle != null) {
            activeResizeHandle = null
            refreshPages()
        }
        if (drag != null) cancelDrag()
        clearDragGhost()
        if (widgetDrag != null) cancelWidgetDrag()
        cancelHomeHold()
        super.onPause()
    }

    override fun onRestart() {
        super.onRestart()
        if (anim > 0f) when (launchStyle()) {
            "zoom" -> { content.scaleX = 1.12f; content.scaleY = 1.12f; content.alpha = 0f }
            "fade" -> content.alpha = 0f
            "slide" -> { content.alpha = 0f; content.translationY = dp(36).toFloat() }
        }
        restoreHome(animated = true)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // Tapping the "Timer done" notification silences it (only stops the buzz; opens nothing past the lock).
        if (intent.action == TimerAlert.ACTION_STOP) TimerAlert.stop(this)
        // Direct routes (Home button, shortcuts, demo links) never act while the Vault gate is required.
        if (vaultGateView != null || VaultGate.required(this)) { showVaultGate(); return }
        if (intent.getBooleanExtra("island_demo", false)) { root.postDelayed({ islandDemo.show() }, 350); return }
        goHome()
    }

    /** Island Demo (Settings › Dynamic Island › Island Demo): try every activity without other apps. */
    private val islandDemo by lazy { IslandDemo(this) { if (::island.isInitialized) island else null } }

    private fun applyIslandExtras(i: DynamicIsland) {
        i.edgeLight = settings.islandEdge
        i.priorityOrder = IslandPriority.parse(settings.islandPriority)
        i.locked = settings.islandLocked
        syncPrivacyDots()
    }

    // ---------------------------------------------------------------- privacy dots
    private var privacyWatch: PrivacyWatch? = null
    private var privacyNow = false to false
    /** Orange / green dots in the island while any app uses the microphone / a camera. */
    private fun syncPrivacyDots() {
        val want = settings.island && settings.islandPrivacyDots
        if (want && privacyWatch == null) {
            privacyWatch = PrivacyWatch(this) { mic, cam ->
                privacyNow = mic to cam
                if (::island.isInitialized) island.setPrivacy(mic, cam)   // the over-apps copy follows (mirror)
            }.also { it.start() }
        } else if (!want && privacyWatch != null) {
            privacyWatch?.stop(); privacyWatch = null
            privacyNow = false to false
            if (::island.isInitialized) island.setPrivacy(false, false)
        } else if (want && ::island.isInitialized) {
            island.setPrivacy(privacyNow.first, privacyNow.second)
        }
    }

    // ---------------------------------------------------------------- stopwatch in the island
    private val stopwatchListener: () -> Unit = { refreshIslandStopwatch() }
    private fun refreshIslandStopwatch() {
        if (!::island.isInitialized) return
        if (!StopwatchState.active) { island.remove("stopwatch"); return }
        val lap = StopwatchState.laps.size
        island.put(IslandActivity("stopwatch", null, R.drawable.ic_qa_timer, IslandAccent.color, "Stopwatch",
            if (lap > 0) "Lap ${lap + 1} · last ${StopwatchState.format(StopwatchState.laps[0])}" else if (StopwatchState.running) "Running" else "Paused",
            StopwatchState.format(StopwatchState.elapsed()), false, IslandAccent.color,
            if (StopwatchState.running) listOf("Lap" to { StopwatchState.lap(this) }, "Pause" to { StopwatchState.pause(this) }, "Reset" to { StopwatchState.reset(this) })
            else listOf("Resume" to { StopwatchState.start(this) }, "Reset" to { StopwatchState.reset(this) }),
            accessory = { ProgressRingView(it, IslandAccent.color, { (StopwatchState.elapsed() % 60_000L) / 60_000f }) }))
    }

    // ---------------------------------------------------------------- system states shown in the island
    private val islandSystemReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            if (!::island.isInitialized || !settings.island) return
            when (i.action) {
                android.os.PowerManager.ACTION_POWER_SAVE_MODE_CHANGED -> {
                    val on = getSystemService(android.os.PowerManager::class.java).isPowerSaveMode
                    island.flash(IslandActivity("powersave", null, R.drawable.ic_cc_battery, 0xFFFFD60A.toInt(), "Low Power Mode",
                        "", if (on) "On" else "Off", false, 0xFFFFD60A.toInt()), 2500)
                }
                android.app.NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED -> {
                    val on = getSystemService(android.app.NotificationManager::class.java).currentInterruptionFilter > 1
                    island.flash(IslandActivity("focus", null, R.drawable.ic_cc_moon, 0xFFBF5AF2.toInt(), "Do Not Disturb",
                        "", if (on) "On" else "Off", false, 0xFFBF5AF2.toInt()), 2500)
                }
                Intent.ACTION_POWER_DISCONNECTED -> island.flash(IslandActivity("unplugged", null, R.drawable.ic_cc_battery, Color.WHITE,
                    "Not Charging", "", "$batteryLevel%", false, Color.WHITE), 2200)
                android.bluetooth.BluetoothDevice.ACTION_ACL_CONNECTED, android.bluetooth.BluetoothDevice.ACTION_ACL_DISCONNECTED -> {
                    // Headphones already get the big headset card; other accessories show here.
                    if (settings.headsetPopup && i.action == android.bluetooth.BluetoothDevice.ACTION_ACL_CONNECTED) return
                    val dev: android.bluetooth.BluetoothDevice? = if (Build.VERSION.SDK_INT >= 33)
                        i.getParcelableExtra(android.bluetooth.BluetoothDevice.EXTRA_DEVICE, android.bluetooth.BluetoothDevice::class.java)
                        else @Suppress("DEPRECATION") i.getParcelableExtra(android.bluetooth.BluetoothDevice.EXTRA_DEVICE)
                    val name = runCatching { dev?.name }.getOrNull() ?: "Bluetooth device"
                    // Battery is only reported by some devices (hidden API, read if available).
                    val level = runCatching { dev?.javaClass?.getMethod("getBatteryLevel")?.invoke(dev) as Int }.getOrDefault(-1)
                    val connected = i.action == android.bluetooth.BluetoothDevice.ACTION_ACL_CONNECTED
                    island.flash(IslandActivity("bluetooth", null, R.drawable.ic_cc_bluetooth, if (connected) 0xFF0A84FF.toInt() else Color.WHITE,
                        name, if (connected) "Connected" else "Disconnected", if (level in 0..100) "$level%" else null, false,
                        0xFF30D158.toInt(), accessory = if (connected && level in 0..100) ({ ctx: Context -> ProgressRingView(ctx, 0xFF30D158.toInt(), { level / 100f }, tick = false) }) else null), 3000)
                }
            }
        }
    }

    @Deprecated("Launcher handles back itself")
    override fun onBackPressed() {
        if (vaultGateView != null) return; Gilbert.panelClose?.let { it(); return }
        // Spotlight: Back hides the built-in keyboard first; a second Back closes Search.
        if (spotlightOn && searchOverlay.visibility == View.VISIBLE && ::appleKeys.isInitialized && appleKeys.visibility == View.VISIBLE) {
            hideSearchKeyboard(); searchField.clearFocus(); spotCard.requestFocus(); return
        }
        goHome()
    }

    private val holo by lazy {
        HoloSettings(this, root) { (0 until root.childCount).map { root.getChildAt(it) } }
    }

    private fun goHome() {
        when {
            Gilbert.isPanelOpen() -> Gilbert.panelClose?.invoke()
            holo.isOpen -> holo.close()
            drag != null -> cancelDrag()
            widgetDrag != null -> cancelWidgetDrag()
            menuLayer != null -> dismissMenu()
            switcher.isShowing -> switcher.hide(anim)
            ::controlCenter.isInitialized && controlCenter.isShowing -> controlCenter.hide()
            ::nc.isInitialized && nc.isShowing -> nc.hide()
            ::todayView.isInitialized && todayView.isShowing -> todayView.hide()
            ::standBy.isInitialized && standBy.isShowing -> { tilt.dismissed = true; standBy.hide() }
            ::lockCover.isInitialized && lockCover.isShowing -> lockCover.hide()
            // "Stay in Duo" on: Back / the edge swipe / Home only close what's open on the Duo page, never Duo itself.
            ::sideClock.isInitialized && sideClock.isShowing -> { tilt.dismissed = true; sideClock.hide() }
            ::landscape.isInitialized && landscape.isShowing -> if (!landscape.back() && !(settings.duoLockButton && settings.duoLock)) { tilt.dismissed = true; landscape.hide() }
            searchOverlay.visibility == View.VISIBLE -> closeSearch()
            editMode -> exitEditMode()
            pager.currentItem != homePageIndex() -> pager.currentItem = homePageIndex()
        }
    }

    /** The page Home returns to: page 1, or the page chosen for the current Focus. */
    private fun homePageIndex(): Int =
        focusId?.let { Focus.homePage(this, it) }?.coerceIn(0, (homePageCount() - 1).coerceAtLeast(0)) ?: 0

    private fun overlayOpen() =
        menuLayer != null || switcher.isShowing || searchOverlay.visibility == View.VISIBLE ||
            (::controlCenter.isInitialized && controlCenter.isShowing) || iosLayerOpen()

    private fun iosLayerOpen() = (::nc.isInitialized && nc.isShowing) || (::todayView.isInitialized && todayView.isShowing) ||
        (::standBy.isInitialized && standBy.isShowing) || (::lockCover.isInitialized && lockCover.isShowing) ||
        (::landscape.isInitialized && landscape.isShowing)

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        // Vault gate: touches go only to the gate. Authorization is re-checked before acting on any touch.
        if (vaultGateView != null) return super.dispatchTouchEvent(ev)
        if (ev.actionMasked == MotionEvent.ACTION_DOWN && VaultGate.required(this)) { showVaultGate(); return true }
        if (ev.actionMasked == MotionEvent.ACTION_DOWN || ev.actionMasked == MotionEvent.ACTION_MOVE) vault?.touch()
        // iPhone Duo: a swipe up from the bottom edge opens the Duo App Switcher (not the phone's Recents).
        if (::landscape.isInitialized && landscape.isShowing) landscape.noteTouch(ev)
        // Gilbert's eyes follow your finger on the Home Screen.
        if (settings.gilbertEmotions && ::island.isInitialized && (ev.actionMasked == MotionEvent.ACTION_DOWN ||
                (ev.actionMasked == MotionEvent.ACTION_MOVE && ev.eventTime - lastGazeAt > 120))) {
            lastGazeAt = ev.eventTime
            val w = root.width.coerceAtLeast(1).toFloat(); val h = root.height.coerceAtLeast(1).toFloat()
            island.faceLookAt((ev.rawX - w / 2) / (w / 2), (ev.rawY / h) * 1.6f - 0.2f)
        }
        // A new touch means an earlier drag lost its UP/CANCEL event; never leave its image stuck.
        if (ev.actionMasked == MotionEvent.ACTION_DOWN && (drag != null || widgetDrag != null)) {
            if (drag != null) cancelDrag() else cancelWidgetDrag()
        } else if (ev.actionMasked == MotionEvent.ACTION_DOWN && dragGhost != null) {
            clearDragGhost()
        }
        // Route the small resize handle before the page and app drag gestures see it.
        if (editMode && ev.actionMasked == MotionEvent.ACTION_DOWN) {
            activeResizeHandle = resizeHandleAt(ev.rawX, ev.rawY)
            if (activeResizeHandle != null) cancelHomeHold()
        }
        activeResizeHandle?.let { (view, listener) ->
            listener.onTouch(view, ev)
            if (ev.actionMasked == MotionEvent.ACTION_UP || ev.actionMasked == MotionEvent.ACTION_CANCEL)
                activeResizeHandle = null
            return true
        }
        if (drag != null || widgetDrag != null) {
            when (ev.actionMasked) {
                // Icon Stacking (feature 11): tap other icons with another finger to carry them along.
                MotionEvent.ACTION_POINTER_DOWN -> if (drag != null) stackPick(ev)
                MotionEvent.ACTION_MOVE -> if (drag != null) { moveDrag(ev.rawX, ev.rawY); placeStackBadge() }
                    else moveWidgetDrag(ev.rawX, ev.rawY)
                MotionEvent.ACTION_UP -> if (drag != null) endDrag(ev.rawX, ev.rawY)
                    else endWidgetDrag(ev.rawX, ev.rawY)
                MotionEvent.ACTION_CANCEL -> if (drag != null) cancelDrag() else cancelWidgetDrag()
            }
            return true
        }
        menuHold?.let { (app, fromDock, source) ->
            if (!menuHoldCancelled) {
                // The pages under the menu saw the finger go down; tell them the gesture ended.
                menuHoldCancelled = true
                val cancel = MotionEvent.obtain(ev).apply { action = MotionEvent.ACTION_CANCEL }
                super.dispatchTouchEvent(cancel)
                cancel.recycle()
            }
            when (ev.actionMasked) {
                MotionEvent.ACTION_MOVE -> if (hypot(ev.rawX - holdX, ev.rawY - holdY) > dp(10)) {
                    menuHold = null
                    dismissMenu(immediate = true)
                    if (source.isAttachedToWindow) {
                        enterEditMode(refresh = false)
                        startDrag(app, fromDock, source, ev.rawX, ev.rawY)
                    }
                }
                // Lifting the finger keeps the menu open so an action can be tapped.
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> menuHold = null
            }
            return true
        }
        if (handleSearchDrag(ev)) return true
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> scheduleHomeHold(ev.rawX, ev.rawY)
            MotionEvent.ACTION_MOVE -> if (hypot(ev.rawX - holdX, ev.rawY - holdY) > dp(10)) cancelHomeHold()
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> cancelHomeHold()
        }
        if (::gestures.isInitialized) gestures.onTouchEvent(ev)
        return super.dispatchTouchEvent(ev)
    }

    // ================================================================ island info (weather, steps, date…)
    private val infoIcons = HashMap<String, android.graphics.Bitmap>()
    private var infoCycle = 0
    private val infoListener: () -> Unit = { updateInfoIsland(advance = false) }
    private val infoTicker = object : Runnable {
        override fun run() { updateInfoIsland(advance = true); updateGilbertMood(); maybeTalk(); checkSummary(); mainHandler.postDelayed(this, 10_000) }
    }
    // Drawn symbols that look built into the island; emoji only for anything without a symbol.
    private fun infoIcon(key: String, e: String, bg: Int = 0) = infoIcons.getOrPut(key) {
        IslandGlyphs.forEmoji(e, dp(48)) ?: InfoViews.emoji(this, e, bg) }

    private fun updateInfoIsland(advance: Boolean) {
        if (!::island.isInitialized) return
        val mode = settings.islandInfo
        if (mode == "off" || !settings.island) { island.remove("info"); return }
        InfoData.startSteps(this)
        InfoData.refreshWeather(this)
        val kinds = listOf("weather", "date", "steps", "events", "calories", "timer")
        var a: IslandActivity? = null
        if (mode == "cycle") {
            if (advance) infoCycle++
            for (t in 0 until kinds.size) { a = infoActivity(kinds[(infoCycle + t) % kinds.size]); if (a != null) break }
        } else a = infoActivity(mode)
        if (a == null) island.remove("info") else island.put(a)
    }

    private fun infoActivity(kind: String): IslandActivity? = when (kind) {
        "weather" -> InfoData.loadWeather(this)?.let { w ->
            val (e, cond) = InfoData.condition(w.code)
            IslandActivity("info", infoIcon("w$e", e), 0, 0, "${w.temp}°", "$cond · feels like ${w.feels}°",
                "${w.hi}/${w.lo}", false, 0xFFFF9F68.toInt(), custom = { InfoViews.weatherGauge(it, InfoData.weather) })
        }
        "date" -> {
            val cal = java.util.Calendar.getInstance()
            val mon = java.text.SimpleDateFormat("MMM", java.util.Locale.getDefault()).format(cal.time).uppercase()
            IslandActivity("info", infoIcon("cal", "📅"), 0, 0, mon, "Today", "${cal.get(java.util.Calendar.DAY_OF_MONTH)}",
                false, 0xFFFF453A.toInt(), custom = { InfoViews.monthCard(it, InfoData.eventsToday(this)) })
        }
        "steps" -> if (InfoData.stepsToday < 0) null else IslandActivity("info", infoIcon("steps", "🚶", 0xFF30D158.toInt()), 0, 0, "",
            "Steps today", String.format(java.util.Locale.getDefault(), "%,d", InfoData.stepsToday), false, 0xFF30D158.toInt(),
            custom = { InfoViews.stepsIsland(it) })
        "events" -> InfoData.eventsToday(this).takeIf { it >= 0 }?.let { n ->
            IslandActivity("info", infoIcon("ev", "🗓️"), 0, 0, "Events", "Today", "$n", false, Color.WHITE,
                custom = { InfoViews.monthCard(it, n) })
        }
        "calories" -> if (InfoData.stepsToday < 0) null else IslandActivity("info", infoIcon("cal2", "🔥", 0xFFFF9500.toInt()), 0, 0, "kcal",
            "Burned today", String.format(java.util.Locale.getDefault(), "%.1f", InfoData.calories()), false, IslandAccent.color,
            custom = { InfoViews.stepsIsland(it) })
        // A timer always within reach: tap the island, pick minutes, it starts (the live countdown takes over).
        "timer" -> if (TimerState.running || TimerState.paused) null else IslandActivity("info", null, R.drawable.ic_qa_timer,
            IslandAccent.color, "Timer", "Tap to start a timer", "Start", false, IslandAccent.color,
            custom = { timerIslandPanel(it) })
        else -> null
    }

    // ---------------------------------------------------------------- Side bubble functions
    /** What the round bubble beside the island can be. Swipe it to change, tap to use. */
    private fun sideModes(): List<SideMode> {
        val orange = IslandAccent.color; val green = 0xFF30D158.toInt(); val red = 0xFFFF453A.toInt(); val blue = 0xFF0A84FF.toInt()
        fun icon(ctx: Context, res: Int, tint: Int, size: Int) = ImageView(ctx).apply {
            setImageResource(res); setColorFilter(tint); scaleType = ImageView.ScaleType.FIT_CENTER
            val pad = (size * 0.24f).toInt(); setPadding(pad, pad, pad, pad)
        }
        fun ringWith(ctx: Context, size: Int, color: Int, frac: () -> Float, centre: View) = FrameLayout(ctx).apply {
            addView(ProgressRingView(ctx, color, frac), FrameLayout.LayoutParams((size * 0.8f).toInt(), (size * 0.8f).toInt(), Gravity.CENTER))
            addView(centre, FrameLayout.LayoutParams((size * 0.5f).toInt(), (size * 0.5f).toInt(), Gravity.CENTER))
        }
        fun label(ctx: Context, t: String, color: Int, px: Float) = TextView(ctx).apply {
            text = t; setTextColor(color); gravity = Gravity.CENTER; includeFontPadding = false
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, px)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD); maxLines = 1
        }
        fun glyph(ctx: Context, bmp: android.graphics.Bitmap?) = ImageView(ctx).apply { if (bmp != null) setImageBitmap(bmp) }
        return listOf(
            SideMode("timer", "Timer", { ctx, h ->
                if (TimerState.running || TimerState.paused) ringWith(ctx, h, orange,
                    { if (TimerState.total > 0) 1f - (if (TimerState.paused) TimerState.pausedLeft else TimerState.remaining).toFloat() / TimerState.total else 0f },
                    ImageView(ctx).apply { setImageResource(R.drawable.ic_qa_timer); setColorFilter(orange) })
                else icon(ctx, R.drawable.ic_qa_timer, orange, h)
            }, detail = { if (TimerState.running || TimerState.paused) (if (TimerState.paused) "Paused · " else "") + TimerState.format(if (TimerState.paused) TimerState.pausedLeft else TimerState.remaining) + " left" else "Tap to set a timer" }) { isl ->
                if (TimerState.running || TimerState.paused) { if (!isl.openId("timer")) showTimerPopup() }
                else isl.showPanel(IslandActivity("side:timer", null, R.drawable.ic_qa_timer, orange, "Timer", "Pick how long", "",
                    false, orange, custom = { timerIslandPanel(it) }))
            },
            SideMode("date", "Date", { ctx, h ->
                val cal = java.util.Calendar.getInstance()
                LinearLayout(ctx).apply {
                    orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
                    addView(label(ctx, java.text.SimpleDateFormat("EEE", java.util.Locale.getDefault()).format(cal.time).uppercase(), red, h * 0.2f))
                    addView(label(ctx, "${cal.get(java.util.Calendar.DAY_OF_MONTH)}", Color.WHITE, h * 0.36f))
                }
            }, detail = { java.text.SimpleDateFormat("EEEE, MMM d", java.util.Locale.getDefault()).format(java.util.Date()) }) { isl ->
                val cal = java.util.Calendar.getInstance()
                isl.showPanel(IslandActivity("side:date", infoIcon("cal", "📅"), 0, 0,
                    java.text.SimpleDateFormat("MMM", java.util.Locale.getDefault()).format(cal.time).uppercase(), "Today",
                    "${cal.get(java.util.Calendar.DAY_OF_MONTH)}", false, red, custom = { InfoViews.monthCard(it, InfoData.eventsToday(this)) }))
            },
            SideMode("tasks", "Tasks", { ctx, h ->
                val left = IosWidgets.loadReminders(ctx).count { !it.second }
                FrameLayout(ctx).apply {
                    addView(icon(ctx, R.drawable.ic_qa_tasks, blue, h), FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
                    // The bubble is round: a badge in the square's corner got cut off. Sit it on the
                    // upper-right of the circle, fully inside (centre 0.31h out + 0.17h radius < 0.5h).
                    if (left > 0) addView(label(ctx, if (left > 9) "9+" else "$left", Color.WHITE, h * 0.2f).apply {
                        background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(red) }
                        translationX = h * 0.22f; translationY = -h * 0.22f
                    }, FrameLayout.LayoutParams((h * 0.34f).toInt(), (h * 0.34f).toInt(), Gravity.CENTER))
                }
            }, detail = { IosWidgets.loadReminders(this).firstOrNull { !it.second }?.first ?: "Nothing to do" }) { isl ->
                val next = IosWidgets.loadReminders(this).firstOrNull { !it.second }?.first
                isl.showPanel(IslandActivity("side:tasks", null, R.drawable.ic_qa_tasks, blue, "Tasks",
                    next ?: "Nothing to do", "", false, blue, custom = { tasksIslandPanel(it) }))
            },
            SideMode("clock", "Clock", { ctx, _ -> SideClockView(ctx) }, detail = { java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(java.util.Date()) + " · tap for alarms" }) { _ ->
                try { startActivity(Intent(android.provider.AlarmClock.ACTION_SHOW_ALARMS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                catch (_: Exception) { toast("No clock app found") }
            },
            SideMode("fitness", "Fitness", { ctx, h ->
                ringWith(ctx, h, green, { if (InfoData.stepsToday > 0) InfoData.stepsToday / 10000f else 0f },
                    glyph(ctx, IslandGlyphs.forEmoji("🚶", h)))
            }, detail = { if (InfoData.stepsToday < 0) "Allow Physical activity" else String.format(java.util.Locale.getDefault(), "%,d steps today", InfoData.stepsToday) }) { isl ->
                if (InfoData.stepsToday < 0) toast("Allow Physical activity for the launcher to count steps")
                else isl.showPanel(IslandActivity("side:fitness", infoIcon("steps", "🚶", green), 0, 0, "",
                    "Steps today", String.format(java.util.Locale.getDefault(), "%,d", InfoData.stepsToday), false, green,
                    custom = { InfoViews.stepsIsland(it) }))
            },
            SideMode("weather", "Weather", { ctx, h ->
                val w = InfoData.loadWeather(ctx)
                if (w == null) glyph(ctx, IslandGlyphs.draw("cloud", h)).apply { val pad = (h * 0.24f).toInt(); setPadding(pad, pad, pad, pad) }
                else LinearLayout(ctx).apply {
                    orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
                    addView(glyph(ctx, IslandGlyphs.forEmoji(InfoData.condition(w.code).first, h)),
                        LinearLayout.LayoutParams((h * 0.36f).toInt(), (h * 0.36f).toInt()))
                    addView(label(ctx, "${w.temp}°", Color.WHITE, h * 0.22f))
                }
            }, detail = { InfoData.loadWeather(this)?.let { w -> "${w.temp}° · " + InfoData.condition(w.code).second } ?: "Not available yet" }) { isl ->
                val w = InfoData.loadWeather(this)
                if (w == null) toast("Weather isn't available yet")
                else {
                    val (e, cond) = InfoData.condition(w.code)
                    isl.showPanel(IslandActivity("side:weather", infoIcon("w$e", e), 0, 0, "${w.temp}°", cond,
                        "${w.hi}/${w.lo}", false, 0xFFFF9F68.toInt(), custom = { InfoViews.weatherGauge(it, InfoData.weather) }))
                }
            },
            SideMode("battery", "Battery", { ctx, h ->
                val c = if (batteryCharging) green else if (batteryLevel <= 20) red else Color.WHITE
                ringWith(ctx, h, c, { batteryLevel / 100f }, label(ctx, "$batteryLevel", c, h * 0.22f))
            }, detail = { "$batteryLevel%" + if (batteryCharging) " · charging" else "" }) { isl ->
                try { startActivity(Intent(Intent.ACTION_POWER_USAGE_SUMMARY).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                catch (_: Exception) { toast("Battery $batteryLevel%" + if (batteryCharging) " · charging" else "") }
            },
            SideMode("stopwatch", "Stopwatch", { ctx, h ->
                if (StopwatchState.active) label(ctx, StopwatchState.format(StopwatchState.elapsed()).substringBefore('.'),
                    if (StopwatchState.running) orange else Color.WHITE, h * 0.2f)
                else icon(ctx, R.drawable.ic_qa_timer, Color.WHITE, h)
            }, detail = { if (StopwatchState.active) StopwatchState.format(StopwatchState.elapsed()) + if (StopwatchState.running) "" else " · paused" else "Tap to start" }) { isl ->
                if (StopwatchState.running) StopwatchState.pause(this) else StopwatchState.start(this)
                toast(if (StopwatchState.running) "Stopwatch started" else "Stopwatch paused · " + StopwatchState.format(StopwatchState.elapsed()))
            }
        )
    }

    /** Fold whichever island is open (Home Screen or over an app). */
    private fun collapseIslands() {
        if (::island.isInitialized) island.collapse()
        overlayIsland?.collapse()
    }

    /** Island Tasks panel: the nearest thing to do, tick it off, or see them all. */
    private fun tasksIslandPanel(ctx: android.app.Activity): View = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(4), dp(4), dp(4), dp(6))
        val items = IosWidgets.loadReminders(ctx)
        val next = items.indexOfFirst { !it.second }
        val left = items.count { !it.second }
        addView(TextView(ctx).apply { text = "Up next"; setTextColor(0x99FFFFFF.toInt()); textSize = 13f })
        addView(TextView(ctx).apply {
            text = if (next >= 0) items[next].first else "All done"; setTextColor(Color.WHITE); textSize = 20f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD); maxLines = 2
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = dp(4) })
        addView(TextView(ctx).apply {
            text = if (left > 1) "${left - 1} more after this" else ""; setTextColor(0x99FFFFFF.toInt()); textSize = 13f
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = dp(10) })
        val row = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        if (next >= 0) row.addView(TextView(ctx).apply {
            text = "✓ Done"; gravity = Gravity.CENTER; textSize = 15f; setTextColor(0xFF30D158.toInt())
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            background = Glass.pill(0x3330D158, dp(20).toFloat()); isClickable = true
            setOnClickListener {
                haptic(it, HapticFeedbackConstants.CONFIRM)
                items[next] = items[next].first to true
                IosWidgets.saveReminders(ctx, items)
                collapseIslands()
            }
        }, LinearLayout.LayoutParams(0, dp(42), 1f).apply { setMargins(dp(4), 0, dp(4), 0) })
        row.addView(TextView(ctx).apply {
            text = "All tasks…"; gravity = Gravity.CENTER; textSize = 15f; setTextColor(Color.WHITE)
            background = Glass.pill(0x33FFFFFF, dp(20).toFloat()); isClickable = true
            setOnClickListener { haptic(it); collapseIslands(); showTasksPanel() }
        }, LinearLayout.LayoutParams(0, dp(42), 1f).apply { setMargins(dp(4), 0, dp(4), 0) })
        addView(row, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
    }

    /** Island Timer panel (iPhone style): drag the minute ruler, then Start Timer. */
    private fun timerIslandPanel(ctx: android.app.Activity): View = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        val prefs = getSharedPreferences("luncher", MODE_PRIVATE)
        val orange = IslandAccent.color
        var mins = prefs.getInt("timer_last_min", 15).coerceIn(1, 180)
        val time = TextView(ctx).apply {
            text = "%d:00".format(mins).let { if (mins < 10) "0$it" else it }
            setTextColor(orange); textSize = 46f; includeFontPadding = false
            typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
            fontFeatureSettings = "tnum"
        }
        fun show(m: Int) {
            time.text = if (m >= 60) "%d:%02d:00".format(m / 60, m % 60) else "%02d:00".format(m)
        }
        show(mins)
        addView(TimerRulerView(ctx, mins) { m -> mins = m; show(m) }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        val row = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        row.addView(TextView(ctx).apply {
            text = "Start Timer"; setTextColor(orange); textSize = 17f; gravity = Gravity.CENTER
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            background = Glass.pill(IslandAccent.withAlpha(orange, 0x3D), dp(28).toFloat()); isClickable = true
            setPadding(dp(22), 0, dp(22), 0)
            setOnClickListener {
                haptic(it, HapticFeedbackConstants.CONFIRM)
                prefs.edit().putInt("timer_last_min", mins).apply()
                collapseIslands()
                TimerState.start(this@MainActivity, mins)
                refreshIslandTimer(); updateInfoIsland(false)
            }
            setOnLongClickListener { haptic(it); collapseIslands(); showTimerPicker(null); true }
        }, LinearLayout.LayoutParams(WRAP_CONTENT, dp(54)))
        row.addView(View(ctx), LinearLayout.LayoutParams(0, 1, 1f))
        row.addView(time, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
        addView(row, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(10) })
    }

    /** Running timer in the open island: pause / resume, the time left, when it rings, cancel. */
    private fun timerRunningPanel(ctx: android.app.Activity): View = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(4), dp(10), dp(4), dp(10))
        val orange = IslandAccent.color
        fun roundBtn(kind: String, bg: Int, fg: Int, onTap: (View) -> Unit) = FrameLayout(ctx).apply {
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(bg) }
            isClickable = true
            addView(TimerGlyph(ctx, kind, fg), FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            setOnTouchListener { v, e ->
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> Motion.scaleTo(v, 0.88f, Motion.SNAPPY)
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> Motion.scaleTo(v, 1f, Motion.BOUNCY)
                }
                false
            }
            setOnClickListener { haptic(it, HapticFeedbackConstants.CONFIRM); onTap(it) }
        }
        val pauseBtn = roundBtn("pause", 0xFF333336.toInt(), Color.WHITE) {
            if (TimerState.paused) TimerState.resume(this@MainActivity) else TimerState.pause(this@MainActivity)
            refreshIslandTimer()
        }
        val centre = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
        val ringRow = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val ends = TextView(ctx).apply { setTextColor(0x99FFFFFF.toInt()); textSize = 14f; fontFeatureSettings = "tnum" }
        ringRow.addView(TimerGlyph(ctx, "bell", 0x99FFFFFF.toInt()), LinearLayout.LayoutParams(dp(16), dp(16)).apply { marginEnd = dp(3) })
        ringRow.addView(ends)
        val big = TextView(ctx).apply {
            setTextColor(Color.WHITE); textSize = 46f; includeFontPadding = false
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD); fontFeatureSettings = "tnum"
        }
        val sub = TextView(ctx).apply { setTextColor(0x99FFFFFF.toInt()); textSize = 15f }
        centre.addView(ringRow); centre.addView(big); centre.addView(sub)
        val cancel = roundBtn("close", 0xFF5C1A17.toInt(), 0xFFFF453A.toInt()) {
            collapseIslands(); TimerState.cancel(this@MainActivity); refreshIslandTimer(); updateInfoIsland(false)
        }
        addView(pauseBtn, LinearLayout.LayoutParams(dp(58), dp(58)))
        addView(centre, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        addView(cancel, LinearLayout.LayoutParams(dp(58), dp(58)))
        val fmt = java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT)
        val tick = object : Runnable {
            override fun run() {
                val paused = TimerState.paused
                val left = if (paused) TimerState.pausedLeft else TimerState.remaining
                // Only touch the text when the seconds actually change (no relayout four times a second).
                fun TextView.put(v: String) { if (text?.toString() != v) text = v }
                big.put(TimerState.format(left))
                sub.put(if (paused) "Paused" else "Timer")
                ends.put(fmt.format(java.util.Date(System.currentTimeMillis() + left)))
                ringRow.alpha = if (paused) 0.4f else 1f
                (pauseBtn.getChildAt(0) as TimerGlyph).apply {
                    val k = if (paused) "play" else "pause"
                    // Pause ↔ play swaps with a small local pop on the button only.
                    if (kind != k) { kind = k; invalidate(); Motion.scaleTo(this, 1f, Motion.BOUNCY, start = 0.6f) }
                }
                if (isAttachedToWindow) postDelayed(this, 250L)
            }
        }
        addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) { post(tick) }
            override fun onViewDetachedFromWindow(v: View) { removeCallbacks(tick) }
        })
        tick.run()
    }

    /** The tap strip at the camera (above the status bar) that opens the island tools. */
    private var tapZone: CameraTapZone? = null
    private var searchingNow = false
    private fun setupTapZone() {
        if (!settings.islandTools) { tapZone?.detach(); tapZone = null; return }
        val z = tapZone ?: CameraTapZone(this, settings) {
            // Open the tools on whichever island is on screen (Home Screen, or over an app).
            if (isActive && ::island.isInitialized) island.toggleTools()
            else overlayIsland?.toggleTools() ?: island.toggleTools()
        }.also { tapZone = it }
        if (::island.isInitialized) z.camera = island.camera
        z.attach()
        z.setHidden(searchingNow || GameState.playing)
    }

    /** A game came on screen (or left): hide / bring back the islands and pop-ups. */
    private val gameListener: () -> Unit = { mainHandler.post { applyGameState() } }
    private fun applyGameState() {
        val g = GameState.playing
        // The island stays available over games but steps aside: it fades away when idle,
        // fades back in for notifications, and stays while music is playing.
        overlayIsland?.gameQuiet = g
        // Which surface shows is decided in one place only (a game must never bring back the top island sideways).
        if (overlayRoot != null) applyOverlayLook()
        tapZone?.setHidden(g || searchingNow)
        if (::sideHud.isInitialized) runCatching { if (g) sideHud.dismiss() else sideHud.rest() }
    }

    override fun onDestroy() {
        destroyed = true
        if (floatListening && ::spatialWall.isInitialized) { spatialWall.onMotion = null; floatListening = false }
        VaultGate.listeners -= vaultGateListener
        mainHandler.removeCallbacks(overlayKeeper)
        mainHandler.removeCallbacks(delayedAttach)
        mainHandler.removeCallbacks(unhideIsland)
        privacyWatch?.stop(); privacyWatch = null
        runCatching { getSystemService(android.hardware.display.DisplayManager::class.java).unregisterDisplayListener(rotationListener) }
        GameState.unlisten(gameListener)
        GameState.appListeners -= appMoodListener
        GameState.appListeners -= landDockAppListener
        vault?.release()
        runCatching { unregisterReceiver(screenReceiver) }
        VaultSystem.changed = null
        tapZone?.detach(); tapZone = null
        InfoData.unlisten(infoListener)
        mainHandler.removeCallbacks(infoTicker)
        cancelHomeHold()
        dockWidthAnimator?.cancel()
        dockWidthAnimator = null
        dockWidthSpring?.cancel()
        dockWidthSpring = null
        runCatching { unregisterReceiver(unlockReceiver) }
        if (::headsetPopup.isInitialized) headsetPopup.detach(this)
        NotificationService.onChange = null
        NotificationService.onPosted = null
        NotificationService.onOngoing = null
        sidebar?.detach()
        if (::sideHud.isInitialized) sideHud.dismiss()
        runCatching { unregisterReceiver(ringerReceiver) }
        runCatching { unregisterReceiver(islandSystemReceiver) }
        StopwatchState.remove(stopwatchListener)
        runCatching { getSystemService(android.hardware.camera2.CameraManager::class.java).unregisterTorchCallback(torchCallback) }
        if (::island.isInitialized) detachOverlayIsland()
        ThemeEngine.unwatch(this)
        stopPrivacyWatch()
        mainHandler.removeCallbacks(ongoingTicker)
        TimerState.remove(timerListener)
        runCatching { unregisterReceiver(packageReceiver) }
        runCatching { unregisterReceiver(batteryReceiver) }
        if (mediaListening) {
            runCatching {
                getSystemService(MediaSessionManager::class.java).removeOnActiveSessionsChangedListener(sessionsListener)
            }
        }
        mediaController?.unregisterCallback(mediaCallback)
        stopJiggle()
        io.shutdownNow()
        super.onDestroy()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == HeadsetPopup.REQ_BLUETOOTH && ::headsetPopup.isInitialized) {
            headsetPopup.onPermissionResult()
        }
    }

    @Deprecated("Uses the classic result API, which is fine for a plain Activity")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_WIDGET_BIND || requestCode == REQ_WIDGET_CONFIGURE) {
            val saved = prefs.getInt("pending_widget_id", AppWidgetManager.INVALID_APPWIDGET_ID)
            val returned = data?.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, saved) ?: saved
            if (resultCode != RESULT_OK || saved == AppWidgetManager.INVALID_APPWIDGET_ID || returned != saved) {
                cancelPendingAppWidget(saved)
            } else if (requestCode == REQ_WIDGET_BIND) {
                configureOrAddAppWidget(saved)
            } else {
                finishAddingAppWidget(saved)
            }
            return
        }
        if (requestCode != REQ_PHOTO) return
        val id = pendingPhotoId ?: return
        pendingPhotoId = null
        val uri = data?.data
        if (resultCode != RESULT_OK || uri == null) return
        runCatching {
            contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        prefs.edit().putString("photo_$id", uri.toString()).apply()
        photoCache.remove(id)
        refreshPages()
    }

    // ================================================================ settings

    private fun applyStyleGlobals() {
        Glass.glass = settings.glass
        IconFactory.CORNER = settings.iconCorner / 100f
        Lyrics.enabled = settings.lyrics
        Lyrics.LEAD_MS = settings.lyricsLead.toLong()
        // Theme: colours follow the wallpaper (or system / your pick) unless set to Mono.
        ThemeEngine.resolve(this, settings)
        if (::standBy.isInitialized) standBy.retheme()
        if (ThemeEngine.colorful) {
            Glass.tint = ThemeEngine.accent
            Glass.tintPanels = settings.themeSurfaces || settings.tintPanels
        } else {
            Glass.tint = settings.tint
            Glass.tintPanels = settings.tintPanels
        }
        // Liquid Glass slider: 0 = frosted (more opaque), 100 = crystal clear.
        Glass.opacity = 1.6f - settings.glassClarity / 100f * 1.2f
        Glass.shine = settings.ios("shine")
        IconFactory.style = settings.iconStyle
        IconFactory.tint = settings.tint
    }

    /** Called when something changed in Settings: restyle everything and re-render icons. */
    /** Run at the screen's fastest refresh rate (90/120 Hz) so motion stays buttery. */
    private fun useHighestRefreshRate() {
        runCatching {
            @Suppress("DEPRECATION")
            val disp: android.view.Display = (if (Build.VERSION.SDK_INT >= 30) this@MainActivity.display
                else windowManager.defaultDisplay) ?: return
            val current = disp.mode
            val best = disp.supportedModes
                .filter { it.physicalWidth == current.physicalWidth && it.physicalHeight == current.physicalHeight }
                .maxByOrNull { it.refreshRate } ?: return
            val attrs = window.attributes
            attrs.preferredDisplayModeId = best.modeId
            window.attributes = attrs
        }
    }

    private fun applySettings() {
        Motion.scale = motionScaleNow()
        if (::island.isInitialized) {
            island.enabled = settings.island
            island.popupMs = settings.islandPopupMs.toLong()
            island.alwaysShow = settings.islandAlways
            applyIslandExtras(island); overlayIsland?.let { applyIslandExtras(it) }
            island.faceOn = settings.islandFace
            overlayIsland?.faceOn = settings.islandFace
            island.configureFace(settings)
            island.idleTools = if (settings.islandTools) ({ idleTools() }) else null
            root.post { setupTapZone() }
            overlayIsland?.idleTools = island.idleTools
            applyIslandLook()
            island.applyFilter()
            ViewCompat.requestApplyInsets(root)
        }
        if (::controlCenter.isInitialized) controlCenter.tileStyle = settings.ccStyle
        applyIosSettings()
        setupSidebar()
        if (::sideHud.isInitialized) runCatching { sideHud.rest() }
        loadSpatialWallpaper()
        appliedVersion = settings.version
        applyStyleGlobals()
        restylePersistent()
        applyPageEffect()
        if (currentBlur > 0f && !settings.blur) animateBlur(0f, 1)
        reloadApps()
    }

    // ================================================================ Island over other apps

    /** Whether the island is currently placed on the front camera (drags then adjust the camera offset). */
    private var islandOnCam = false
    private var lastIslandTop = 0
    private var lastIslandX = 0f
    private var overlayIsland: DynamicIsland? = null
    private var overlayRoot: FrameLayout? = null
    private var overlayWm: android.view.WindowManager? = null
    private var overlayLp: android.view.WindowManager.LayoutParams? = null
    /** Small touch window over the island's visible bounds (the render window never takes touches). */
    private var overlayTouch: View? = null
    private var overlayTouchLp: android.view.WindowManager.LayoutParams? = null
    private var overlayTouching = false

    /** When you leave the Home Screen, a copy of the island floats over the app you open. */
    /** Hidden by three quick taps: no island and no touch area until you're back on the Home Screen (or 30 min). */
    private var islandHiddenUntil = 0L
    private fun islandHiddenNow() = System.currentTimeMillis() < islandHiddenUntil
    private val unhideIsland = Runnable { showIslandAgain() }

    private var hiddenOnHome = false
    private fun hideIslandForNow() {
        hiddenOnHome = isActive
        islandHiddenUntil = System.currentTimeMillis() + 30 * 60_000L
        mainHandler.post {
            runCatching { detachOverlayIsland() }
            if (::island.isInitialized && isActive) island.enabled = false
            android.widget.Toast.makeText(this, "Island hidden — it comes back on the Home Screen", android.widget.Toast.LENGTH_SHORT).show()
            mainHandler.removeCallbacks(unhideIsland)
            mainHandler.postDelayed(unhideIsland, 30 * 60_000L)
        }
    }

    private fun showIslandAgain() {
        if (islandHiddenUntil == 0L) return
        islandHiddenUntil = 0L
        mainHandler.removeCallbacks(unhideIsland)
        if (::island.isInitialized) island.enabled = settings.island
        if (!isActive && !isFinishing) runCatching { attachOverlayIsland() }
    }

    /** Leaving Home: float the Island over the app after a moment (not for the launcher's own Settings). */
    private val delayedAttach = Runnable {
        if (!destroyed && !isActive && !SettingsActivity.visible && !isFinishing) runCatching { attachOverlayIsland() }
    }

    private fun attachOverlayIsland() {
        if (destroyed || isActive || isDestroyed) return
        if (overlayIsland != null || !::island.isInitialized) return
        // Exactly one overlay Island: a previous Home instance's window (if any survived) goes first.
        overlayOwner?.get()?.let { other -> if (other !== this) runCatching { other.detachOverlayIsland() } }
        if (islandHiddenNow()) return
        if (vaultBlocksOverlay()) return
        if (!settings.island || !settings.islandOverApps) return
        val svc = LuncherAccessibility.instance
        val type = when {
            svc != null -> android.view.WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
            android.provider.Settings.canDrawOverlays(this) -> android.view.WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            else -> return
        }
        val wm = (svc ?: this).getSystemService(android.view.WindowManager::class.java) ?: return
        val holder = FrameLayout(this).apply {
            clipChildren = false; clipToPadding = false
            setPadding(dp(30), dp(4), dp(30), dp(18))
        }
        val ov = DynamicIsland(this, holder, { openAssistant() }, {
            // Long-press over an app: the phone's own volume slider.
            runCatching {
                getSystemService(android.media.AudioManager::class.java).adjustStreamVolume(
                    android.media.AudioManager.STREAM_MUSIC, android.media.AudioManager.ADJUST_SAME,
                    android.media.AudioManager.FLAG_SHOW_UI)
            }
        }, { settings.haptics })
        ov.overlayMode = true
        ov.alwaysShow = island.alwaysShow
        applyIslandExtras(ov)
        ov.quickActions = island.quickActions
        ov.idleTools = island.idleTools
        ov.peekModes = island.peekModes
        ov.peekIndex = island.peekIndex
        ov.onPeekIndex = island.onPeekIndex
        ov.keepSwipe = island.keepSwipe
        ov.swipeCollapse = island.swipeCollapse
        ov.keepOpenPanel = island.keepOpenPanel
        ov.revealBySpace = island.revealBySpace
        ov.pinnedId = island.pinnedId
        ov.onPinned = island.onPinned
        ov.liquidOn = island.liquidOn
        ov.faceOn = island.faceOn
        ov.configureFace(settings)
        ov.beatsOn = settings.islandBeats
        ov.onBeatsToggle = { on -> settings.islandBeats = on; island.beatsOn = on }
        // Over other apps too, tapping Gilbert opens his HUD console (00 NOW has the inbox button).
        ov.onFaceTap = { gilbertTap() }
        ov.onTripleTap = if (settings.islandTripleHide) ({ hideIslandForNow() }) else null
        ov.camera = island.camera
        applyToolsStyle(ov)
        ov.allow = island.allow
        ov.popupMs = island.popupMs
        ov.sizeScale = island.sizeScale; ov.style = island.style; ov.anim = island.anim
        ov.offsetX = 0f
        // It appears already in place and at its size (no swing-in or growing every time you open an app).
        ov.settleInstantly(900)
        ov.applyLook()
        ov.setTopInset(0)
        // Render window: always the full screen width and never touchable. Its width never changes,
        // so the island's centre stays at screenW/2 + x while it opens and closes (no sideways jump).
        val lp = android.view.WindowManager.LayoutParams(
            OverlayGeometry.renderWindowWidth(screenNow().first), WRAP_CONTENT, type,
            android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                android.view.WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                android.view.WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
            android.graphics.PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            HighRefresh.apply(this@MainActivity, this)
            overlayTarget().let { (tx, ty) -> x = tx; y = ty }
            if (Build.VERSION.SDK_INT >= 28) layoutInDisplayCutoutMode =
                android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        // Touch window: sits exactly over the island and hands every touch to the island's views.
        // It only takes touches while the island is showing; a tap anywhere else folds it back.
        val pad = object : View(this) {
            override fun onTouchEvent(e: MotionEvent): Boolean {
                if (e.actionMasked == MotionEvent.ACTION_OUTSIDE) { ov.collapse(); return false }
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> overlayTouching = true
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> overlayTouching = false
                }
                val me = IntArray(2); getLocationOnScreen(me)
                val them = IntArray(2); holder.getLocationOnScreen(them)
                val (ox, oy) = OverlayGeometry.forwardOffset(me[0], me[1], them[0], them[1])
                val fwd = MotionEvent.obtain(e)
                fwd.offsetLocation(ox, oy)
                val handled = runCatching { holder.dispatchTouchEvent(fwd) }.getOrDefault(false)
                fwd.recycle()
                if (!overlayTouching) holder.post { syncOverlayTouch() }
                return handled || e.actionMasked == MotionEvent.ACTION_DOWN
            }
        }
        val tlp = android.view.WindowManager.LayoutParams(
            1, 1, type,
            android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                android.view.WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                android.view.WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                android.view.WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
                android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
            android.graphics.PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            if (Build.VERSION.SDK_INT >= 28) layoutInDisplayCutoutMode =
                android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        ov.onShownChanged = { _ -> syncOverlayTouch() }
        // The island's size changes are layouts inside the render window: keep the touch area on it.
        holder.viewTreeObserver.addOnGlobalLayoutListener { if (!overlayTouching) syncOverlayTouch() }
        // Hold the island over an app and drag it anywhere so it doesn't cover the app's buttons.
        var startX = 0; var startY = 0; var started = false
        ov.onWindowDrag = { dx, dy, done ->
            val l = overlayLp
            if (l != null) {
                if (!started) { startX = l.x; startY = l.y; started = true }
                val m = resources.displayMetrics
                val (sw, sh) = screenNow()
                // Kept where the open panel still fits, so opening it never has to slide the island.
                l.x = OverlayGeometry.clampAnchorX(startX + dx.toInt(), sw, ov.expandedWidthPx(), dp(6))
                l.y = (startY + dy.toInt()).coerceIn(0, sh - dp(80))
                runCatching { overlayWm?.updateViewLayout(overlayRoot, l) }
                if (done) {
                    started = false
                    keepOverlayOnScreen()
                    overlayRoot?.post { syncOverlayTouch() }
                    // Saved as the distance from where the island normally sits, separately for
                    // upright and turned sideways.
                    val (bx, by) = overlayBase()
                    val ddx = ((l.x - bx) / m.density).roundToInt().coerceIn(-200, 200)
                    val ddy = ((l.y - by) / m.density).roundToInt().coerceIn(-40, 600)
                    if (isSideways()) { settings.islandLandDx = ddx; settings.islandLandDy = ddy }
                    else { settings.islandAppsDx = ddx; settings.islandAppsDy = ddy }
                }
            }
        }
        if (overlayLookWanted() != IslandPresentation.Look.TOP) holder.visibility = View.INVISIBLE
        if (runCatching { wm.addView(holder, lp) }.isFailure) return
        if (runCatching { wm.addView(pad, tlp) }.isFailure) { runCatching { wm.removeViewImmediate(holder) }; return }
        DragPass.watch(wm, pad)
        overlayIsland = ov; overlayRoot = holder; overlayWm = wm; overlayLp = lp
        overlayOwner = java.lang.ref.WeakReference(this)
        overlayTouch = pad; overlayTouchLp = tlp
        overlayAttachedAt = android.os.SystemClock.uptimeMillis()
        ov.gameQuiet = GameState.playing
        island.mirror = ov
        ov.setPrivacy(privacyNow.first, privacyNow.second)
        for (a in island.snapshot()) ov.put(a)
        ov.onChanged = { landDock?.refresh() }
        // Sideways: start docked at the right edge (never flash the top-centre pill first).
        if (overlayLookWanted() != IslandPresentation.Look.TOP) holder.visibility = View.INVISIBLE
        holder.post { applyOverlayLook() }
        // It may already be showing (Gilbert, music…): make sure it takes taps over other apps right away.
        holder.post { syncOverlayTouch() }
    }

    private var overlaySlide: android.animation.ValueAnimator? = null
    private var overlayAttachedAt = 0L

    /**
     * Over apps: if the island pokes past the side of the screen (after you drag it, or when it grows
     * for a long lyric), glide it back in so the whole island — and every word — stays visible.
     */
    /** The whole screen as it is right now (wider when turned sideways), in px. */
    private fun screenNow(): Pair<Int, Int> {
        // The display itself, as it is right now (follows the app in front, both landscape directions).
        runCatching {
            val d = applicationContext.getSystemService(android.hardware.display.DisplayManager::class.java)
                .getDisplay(android.view.Display.DEFAULT_DISPLAY)
            val pt = android.graphics.Point()
            @Suppress("DEPRECATION") d.getRealSize(pt)
            if (pt.x > 0 && pt.y > 0) return pt.x to pt.y
        }
        val wm = getSystemService(android.view.WindowManager::class.java)
        if (Build.VERSION.SDK_INT >= 30) { val b = wm.maximumWindowMetrics.bounds; return b.width() to b.height() }
        val m = android.util.DisplayMetrics()
        @Suppress("DEPRECATION") wm.defaultDisplay.getRealMetrics(m)
        return m.widthPixels to m.heightPixels
    }

    private fun isSideways(): Boolean = screenNow().let { (w, h) -> w > h }

    /**
     * Where the over-apps island window goes before your own drag: upright, exactly where the
     * Home Screen island is (on the camera); turned sideways, top centre (the camera is on a side).
     * The window has 4 dp of padding above the island.
     */
    private fun overlayBase(): Pair<Int, Int> {
        if (isSideways()) return 0 to dp(2)
        return lastIslandX.roundToInt() to (lastIslandTop - dp(4)).coerceAtLeast(0)
    }

    private fun overlayTarget(): Pair<Int, Int> {
        val (bx, by) = overlayBase()
        return if (isSideways()) (bx + dp(settings.islandLandDx)) to (by + dp(settings.islandLandDy)).coerceAtLeast(0)
            else (bx + dp(settings.islandAppsDx)) to (by + dp(settings.islandAppsDy)).coerceAtLeast(0)
    }

    /** Put the over-apps island where it belongs (after moving it in Settings or turning the phone). */
    private fun positionOverlay() {
        val l = overlayLp ?: return
        val r = overlayRoot ?: return
        if (!r.isAttachedToWindow) return
        val (tx, ty) = overlayTarget()
        if (l.x == tx && l.y == ty) { keepOverlayOnScreen(); r.post { syncOverlayTouch() }; return }
        l.x = tx; l.y = ty
        // Turning the phone changes the screen width: the render window follows it.
        l.width = OverlayGeometry.renderWindowWidth(screenNow().first)
        runCatching { overlayWm?.updateViewLayout(r, l) }
        r.post { keepOverlayOnScreen(); syncOverlayTouch() }
    }

    /** Turning the phone moves the over-apps island to the right spot for that way round. */
    private val rotationListener = object : android.hardware.display.DisplayManager.DisplayListener {
        private var wasSideways: Boolean? = null
        override fun onDisplayAdded(displayId: Int) {}
        override fun onDisplayRemoved(displayId: Int) {}
        override fun onDisplayChanged(displayId: Int) {
            val now = isSideways()
            val turned = now != wasSideways
            wasSideways = now
            // Turned sideways: the top-centre pill is suppressed at once, in the same frame (the dock takes over).
            if (overlayRoot != null && overlayLookWanted() != IslandPresentation.Look.TOP) {
                overlayIsland?.collapse(animate = false); overlayRoot?.visibility = View.INVISIBLE
            }
            root.post { if (turned) positionOverlay(); if (overlayRoot != null) applyOverlayLook() }
        }
    }

    private fun keepOverlayOnScreen() {
        val l = overlayLp ?: return
        val r = overlayRoot ?: return
        if (!r.isAttachedToWindow || r.width <= 0) return
        // The screen as it is right now (wider when the phone is turned sideways).
        val (sw, sh) = screenNow()
        // The window is the full screen width: keep room for the open panel around the anchor.
        val panelW = overlayIsland?.expandedWidthPx() ?: (r.width - r.paddingLeft - r.paddingRight)
        if (l.width != OverlayGeometry.renderWindowWidth(sw)) l.width = OverlayGeometry.renderWindowWidth(sw)
        val target = OverlayGeometry.clampAnchorX(l.x, sw, panelW, dp(6))
        val targetY = l.y.coerceIn(0, (sh - r.height - dp(24)).coerceAtLeast(0))
        if (target == l.x && targetY == l.y) return
        overlaySlide?.cancel()
        // Right after opening an app, snap into place instead of sliding (it should just be there).
        if (android.os.SystemClock.uptimeMillis() - overlayAttachedAt < 1200) {
            l.x = target; l.y = targetY; runCatching { overlayWm?.updateViewLayout(r, l) }
            r.post { syncOverlayTouch() }; return
        }
        val fx = l.x; val fy = l.y
        overlaySlide = android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 260; interpolator = android.view.animation.DecelerateInterpolator(2f)
            addUpdateListener {
                val t = it.animatedValue as Float
                l.x = (fx + (target - fx) * t).roundToInt(); l.y = (fy + (targetY - fy) * t).roundToInt()
                runCatching { overlayWm?.updateViewLayout(r, l) }
                if (t >= 1f) r.post { syncOverlayTouch() }
            }
            start()
        }
    }

    private val overlayKeeper: Runnable = object : Runnable {
        override fun run() {
            if (destroyed || isActive || isFinishing || !::island.isInitialized) return
            if (!SettingsActivity.visible && settings.island && settings.islandOverApps && !vaultBlocksOverlay() &&
                overlayRoot?.isAttachedToWindow != true) {
                runCatching { detachOverlayIsland(); attachOverlayIsland() }
            }
            mainHandler.postDelayed(this, 4000)
        }
    }

    /**
     * The island can only float over other apps with Android's "Display over other apps"
     * permission (or the launcher's Accessibility service). Ask once a day until it's allowed,
     * instead of silently not showing.
     */
    private fun askOverAppsPermission() {
        if (!isActive || !settings.island || !settings.islandOverApps) return
        if (LuncherAccessibility.instance != null || android.provider.Settings.canDrawOverlays(this)) return
        val last = prefs.getLong("ask_over_apps_at", 0L)
        if (System.currentTimeMillis() - last < 24 * 3600_000L) return
        prefs.edit().putLong("ask_over_apps_at", System.currentTimeMillis()).apply()
        android.app.AlertDialog.Builder(this)
            .setTitle("Show the Dynamic Island over apps")
            .setMessage("So the island, your music player, timers and notifications stay at the top in every app, " +
                "allow \"Display over other apps\" for BLACKGATE LUNCHER.\n\nOn vivo, also allow \"Display pop-up windows\" " +
                "if it's listed, and keep BLACKGATE LUNCHER unlocked in Recent apps so it isn't closed in the background.")
            .setPositiveButton("Allow") { _, _ ->
                runCatching {
                    startActivity(Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        android.net.Uri.parse("package:$packageName")))
                }
            }
            .setNegativeButton("Not now", null)
            .show()
    }

    /**
     * The launcher's animation speed: your Animation Speed setting, or none at all when Android's
     * "Remove animations" (Accessibility) is on — springs included, which Android can't turn off itself.
     */
    private fun motionScaleNow(): Float =
        if (!android.animation.ValueAnimator.areAnimatorsEnabled()) 0f else settings.animScale

    private fun detachOverlayIsland() {
        detachLandDock()
        island.mirror = null
        val r = overlayRoot
        if (r != null) runCatching { overlayWm?.removeViewImmediate(r) }
        overlayTouch?.let { t -> runCatching { overlayWm?.removeViewImmediate(t) } }
        overlayIsland = null; overlayRoot = null; overlayWm = null; overlayLp = null
        overlayTouch = null; overlayTouchLp = null; overlayTouching = false
        if (overlayOwner?.get() === this) overlayOwner = null
    }

    /**
     * Puts the over-apps touch window exactly over what the island shows (pill and anything beside
     * it), touchable only while the island is on screen. Touches anywhere else go to the app below.
     */
    private fun syncOverlayTouch() {
        val holder = overlayRoot ?: return
        val pad = overlayTouch ?: return
        val tl = overlayTouchLp ?: return
        val ov = overlayIsland ?: return
        if (!holder.isAttachedToWindow || !pad.isAttachedToWindow) return
        // Docked sideways: the top-centre island takes no touches at all (the dock window has its own).
        val shown = ov.shownNow() && landDock == null && holder.visibility == View.VISIBLE
        var box: OverlayGeometry.Box? = null
        if (shown) {
            val loc = IntArray(2)
            for (i in 0 until holder.childCount) {
                val c = holder.getChildAt(i)
                if (c.visibility != View.VISIBLE || c.width <= 0 || c.height <= 0) continue
                // Full-size layers (tap catchers, effects) aren't part of the island's shape.
                if (c.width >= holder.width - holder.paddingLeft - holder.paddingRight && c.height >= holder.height / 2) continue
                c.getLocationOnScreen(loc)
                val b = OverlayGeometry.Box(loc[0], loc[1], loc[0] + (c.width * c.scaleX).roundToInt(), loc[1] + (c.height * c.scaleY).roundToInt())
                box = box?.union(b) ?: b
            }
        }
        val flags0 = tl.flags
        val (sw, sh) = screenNow()
        if (box == null) {
            tl.flags = tl.flags or android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
            if (tl.flags == flags0) return
        } else {
            val t = OverlayGeometry.touchBox(box, dp(6), sw, sh)
            tl.flags = tl.flags and android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
            if (tl.flags == flags0 && tl.x == t.left && tl.y == t.top && tl.width == t.width && tl.height == t.height) return
            tl.x = t.left; tl.y = t.top; tl.width = t.width; tl.height = t.height
        }
        runCatching { overlayWm?.updateViewLayout(pad, tl) }
    }


    // ================================================================ ODIN'S VAULT (home-only inactivity lock)

    private var vault: VaultController? = null
    private var vaultCard: View? = null
    private var vaultCardGen = -1

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            when (i.action) {
                // Locked/screen off: with private previews hidden, nothing of the launcher floats over the lock screen.
                Intent.ACTION_SCREEN_OFF -> if (vaultPrivacyOn()) { runCatching { detachOverlayIsland() } }
            }
        }
    }

    private fun vaultPrivacyOn() = settings.vaultEnabled && settings.vaultHidePreviews

    /** The floating island must not appear above the keyguard while the Vault keeps previews private. */
    private fun vaultBlocksOverlay() = VaultGate.required(this) || (vaultPrivacyOn() && VaultSystem.keyguardLocked(this))

    private fun setupVault() {
        vault = VaultController(this, settings, mainHandler,
            warning = { first, left, gen -> showVaultWarning(first, left, gen) },
            hideWarning = { hideVaultWarning() },
            beforeLock = {
                // Security first: no StandBy, landscape page, open island or previews while Android locks.
                if (::standBy.isInitialized) standBy.hide(immediate = true)
                if (::landscape.isInitialized) landscape.hide(immediate = true)
                if (::sideClock.isInitialized) sideClock.hide(immediate = true)
                if (::island.isInitialized) island.collapse(animate = false)
                if (Motion.scale > 0f) content.animate().alpha(0.55f).setDuration(120).start()
            },
            gate = { showVaultGate() })
        VaultSystem.changed = { mainHandler.post { vault?.sync() } }
        VaultGate.watchScreen(this)
        VaultGate.listeners += vaultGateListener
        if (VaultGate.required(this)) showVaultGate()
        ContextCompat.registerReceiver(this, screenReceiver, IntentFilter(Intent.ACTION_SCREEN_OFF), ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    // ---------------- The independent Vault gate (layer 2, after Android's own unlock)

    private var vaultGateView: VaultGateView? = null
    private val vaultGateListener: () -> Unit = { if (VaultGate.required(this)) showVaultGate() }

    /**
     * Cover the whole launcher with the Vault gate. The launcher's root is made INVISIBLE (no drawing,
     * no touches, hidden from accessibility), the over-apps island is removed, and the window is
     * FLAG_SECURE so no screenshot/recents thumbnail shows Home. No system overlay, no Back/Home blocking.
     */
    private fun showVaultGate() {
        if (vaultGateView != null || isFinishing || !::root.isInitialized) return
        if (!VaultGate.required(this)) return
        hideVaultWarning()
        runCatching { detachOverlayIsland() }
        if (::standBy.isInitialized) standBy.hide(immediate = true)
        if (::landscape.isInitialized) landscape.hide(immediate = true)
        if (::sideClock.isInitialized) sideClock.hide(immediate = true)
        if (::island.isInitialized) island.collapse(animate = false)
        root.animate().cancel()
        root.visibility = View.INVISIBLE
        root.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        val g = VaultGateView(this, VaultGateView.Mode.GATE)
        g.onPassed = { passVaultGate() }
        g.onPin = { pinVaultGate(manual = true) }
        findViewById<FrameLayout>(android.R.id.content).addView(g, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        vaultGateView = g
        g.isFocusableInTouchMode = true; g.requestFocus()
        g.appear()
        VaultGate.gateInFront = isActive
        pinAsked = false
        pinVaultGate()
    }

    // ---------------- App pinning while sealed (Android's lock task: blocks swipe up, Recents and the shade)

    // Android itself shows "Pin app?" every time a normal app pins itself (only a device-owner app can
    // skip it). So the launcher asks automatically at most once per seal — and only if "Ask To Pin
    // Automatically" is on; otherwise the gate's "Pin this screen" button asks when you want it.
    private var pinAsked = false

    private fun pinnedNow(): Boolean = runCatching {
        getSystemService(android.app.ActivityManager::class.java).lockTaskModeState != android.app.ActivityManager.LOCK_TASK_MODE_NONE
    }.getOrDefault(false)

    private fun pinVaultGate(manual: Boolean = false) {
        if (vaultGateView == null || !settings.vaultPinGate || !isActive || isFinishing) return
        if (pinnedNow()) { pinAsked = true; return }
        if (!manual) {
            if (pinAsked || !settings.vaultPinAuto) return
            // Wait until the gate is really in front: not behind the lock screen, window focused.
            if (VaultSystem.keyguardLocked(this) || !hasWindowFocus()) return
            val seal = VaultGate.pendingId(this) ?: return
            if (settings.vaultPinAskedFor == seal) { pinAsked = true; return }   // already asked for this seal
            settings.vaultPinAskedFor = seal
        }
        pinAsked = true
        // Only while resumed and focused; Android refuses lock task from the background.
        runCatching { startLockTask() }
    }

    private fun unpinVaultGate() {
        if (pinnedNow()) runCatching { stopLockTask() }
    }

    /** Only after VaultGate reports a verified session: gate fades out, Home fades in (≈220 ms). */
    private fun passVaultGate() {
        val g = vaultGateView ?: return
        if (VaultGate.required(this)) {
            // Never reveal on anything but a verified session (e.g. re-locked meanwhile): fresh gate.
            (g.parent as? android.view.ViewGroup)?.removeView(g); vaultGateView = null; showVaultGate(); return
        }
        if (RealmStore.consumeRebuild()) {
            // ODIN'S VAULT Realms: another realm opened. Home is rebuilt from that realm's values while the
            // gate still covers everything, so nothing of the previous realm is ever shown.
            vaultGateView = null
            VaultGate.gateInFront = false
            unpinVaultGate()
            vault?.verifiedNow()
            recreate()
            return
        }
        vaultGateView = null
        VaultGate.gateInFront = false
        unpinVaultGate()
        window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        content.animate().cancel(); content.alpha = 1f; content.scaleX = 1f; content.scaleY = 1f
        root.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
        root.visibility = View.VISIBLE
        val d = if (Motion.scale > 0f) (220 * Motion.scale).toLong() else 0L
        root.alpha = 0f; root.scaleX = 0.98f; root.scaleY = 0.98f
        root.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(d)
            .setInterpolator(Motion.ease()).start()
        g.animate().alpha(0f).setDuration(d).withEndAction { (g.parent as? android.view.ViewGroup)?.removeView(g) }.start()
        vault?.verifiedNow()
        // Decoration after the Vault has opened: the glass orb's finale over Home (Settings › ODIN'S VAULT).
        runCatching { g.finaleOrb()?.let { (o, still) -> VaultFinaleView.play(window.decorView as android.view.ViewGroup, o[0], o[1], o[2], o[3], still) } }
    }

    private fun vaultActivity(left: Int, gen: Int): IslandActivity {
        val accent = if (ThemeEngine.accent == Color.WHITE) 0xFFE8D2A6.toInt() else ThemeEngine.accent
        return IslandActivity("vault", null, R.drawable.ic_cc_lock, accent, "BLACKGATE LOCK", "Securing in ${left}s",
            "${left}s", false, accent, actions = listOf("Keep unlocked" to { vault?.keepUnlocked(gen) }))
    }

    /**
     * The warning: upright it opens the Dynamic Island (other activities stay in memory); on the
     * sideways pages (StandBy, Sideways Clock) or with the island off, a launcher-owned card with the
     * same Keep unlocked action appears instead (at the landscape right side).
     */
    private fun showVaultWarning(first: Boolean, left: Int, gen: Int) {
        val sideways = ::standBy.isInitialized && (standBy.isShowing || sideClock.isShowing || landscape.isShowing)
        val useIsland = !sideways && ::island.isInitialized && settings.island && island.enabled
        if (useIsland) {
            removeVaultCard()
            val a = vaultActivity(left, gen)
            if (first || !island.isOpenOn("vault")) island.showUrgent(a) else island.put(a)
            return
        }
        val turn = when { !sideways -> 0f; sideClock.isShowing -> sideClock.turn; landscape.isShowing -> landscape.turn; else -> standBy.turn }
        val card = (vaultCard as? LinearLayout)?.takeIf { vaultCardGen == gen } ?: buildVaultCard(gen, turn)
        (card.getChildAt(1) as? TextView)?.text = "Securing in ${left}s"
    }

    private fun buildVaultCard(gen: Int, turn: Float): LinearLayout {
        removeVaultCard()
        val accent = if (ThemeEngine.accent == Color.WHITE) 0xFFE8D2A6.toInt() else ThemeEngine.accent
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(20), dp(14), dp(20), dp(12))
            background = GradientDrawable().apply { cornerRadius = dp(26).toFloat(); setColor(0xF2141416.toInt()); setStroke(maxOf(1, dp(1)), Color.argb(110, Color.red(accent), Color.green(accent), Color.blue(accent))) }
            elevation = dp(12).toFloat()
            isClickable = true
            contentDescription = "BLACKGATE lock system warning"
        }
        card.addView(TextView(this).apply { text = "BLACKGATE LOCK SYSTEM"; setTextColor(accent); textSize = 12f; letterSpacing = 0.08f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD) })
        card.addView(TextView(this).apply { setTextColor(Color.WHITE); textSize = 17f; fontFeatureSettings = "tnum"
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL) }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = dp(2) })
        card.addView(TextView(this).apply {
            text = "Keep unlocked"; setTextColor(Color.BLACK); textSize = 15f; gravity = Gravity.CENTER
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            background = GradientDrawable().apply { cornerRadius = dp(24).toFloat(); setColor(accent) }
            setOnClickListener { vault?.keepUnlocked(gen) }
        }, LinearLayout.LayoutParams(dp(180), dp(48)).apply { topMargin = dp(10) })
        val lp = FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT)
        // Sideways: the card sits at the landscape page's right side, upright for the reader.
        //   turn  90 → the page's right edge is the portrait bottom; turn -90 → the portrait top.
        lp.gravity = when {
            turn > 45f -> Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            turn < -45f -> Gravity.TOP or Gravity.CENTER_HORIZONTAL
            else -> Gravity.TOP or Gravity.CENTER_HORIZONTAL
        }
        val safe = dp(if (turn == 0f) 56 else 90)
        if (lp.gravity and Gravity.BOTTOM == Gravity.BOTTOM) lp.bottomMargin = safe else lp.topMargin = safe
        card.rotation = turn
        root.addView(card, lp)
        vaultCard = card; vaultCardGen = gen
        if (Motion.scale > 0f) { card.alpha = 0f; card.scaleX = 0.92f; card.scaleY = 0.92f
            card.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration((240 * Motion.scale).toLong()).start() }
        return card
    }

    private fun removeVaultCard() {
        vaultCard?.let { c -> (c.parent as? android.view.ViewGroup)?.removeView(c) }
        vaultCard = null; vaultCardGen = -1
    }

    private fun hideVaultWarning() {
        removeVaultCard()
        if (::island.isInitialized) {
            if (island.isOpenOn("vault")) island.collapse(animate = true)
            island.remove("vault")
        }
    }

    // ================================================================ Landscape dock (over apps, sideways)

    private var landDock: IslandDock? = null
    private var landDockLp: android.view.WindowManager.LayoutParams? = null

    /** What the over-apps island should show right now (see [IslandPresentation]). */
    private fun overlayLookWanted(): IslandPresentation.Look {
        val fg = GameState.foreground
        return IslandPresentation.decide(vaultBlocksOverlay(), isSideways(), settings.islandLandDock,
            fg != null && fg in settings.islandLandOptOut)
    }

    private fun syncLandDock() = applyOverlayLook()

    /**
     * The ONLY place that sets the over-apps island's visibility and adds/removes the dock. Activity
     * updates never call this, so a timer tick, music, steps or a notification can't change the surface.
     */
    private fun applyOverlayLook() {
        val r = overlayRoot ?: return
        if (vaultBlocksOverlay()) { runCatching { detachOverlayIsland() }; return }   // sealed: nothing, no previews
        if (!r.isAttachedToWindow || overlayIsland == null) return
        var look = overlayLookWanted()
        if (look == IslandPresentation.Look.DOCK) look = IslandPresentation.afterAttach(look, landDock != null || attachLandDock())
        if (look != IslandPresentation.Look.DOCK) detachLandDock()
        if (look == IslandPresentation.Look.TOP) {
            if (r.visibility != View.VISIBLE) {
                // Upright again: the island fades/scales back in at its place (activity state kept in memory).
                r.visibility = View.VISIBLE
                if (Motion.scale > 0f) {
                    r.alpha = 0f; r.scaleX = 0.92f; r.scaleY = 0.92f
                    r.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration((220 * Motion.scale).toLong())
                        .setInterpolator(Motion.ease()).start()
                } else { r.alpha = 1f; r.scaleX = 1f; r.scaleY = 1f }
            }
        } else {
            if (r.visibility == View.VISIBLE) overlayIsland?.collapse(animate = false)
            r.animate().cancel(); r.alpha = 1f; r.scaleX = 1f; r.scaleY = 1f
            r.visibility = View.INVISIBLE
        }
        if (look == IslandPresentation.Look.DOCK) {
            landDock?.apply { showHandle = settings.islandLandHandle; peekMs = settings.islandLandPeekSec * 1000L
                openMs = settings.islandLandOpenSec * 1000L; tapReveal = settings.islandLandTapReveal; refresh() }
            positionLandDock()
        }
        syncOverlayTouch()
    }

    /** Right edge, vertical middle, clear of the nav bar, cutout and the back-gesture zone. */
    private fun landDockRightInset(): Int {
        var r = 0
        if (Build.VERSION.SDK_INT >= 30) runCatching {
            val ins = getSystemService(android.view.WindowManager::class.java).currentWindowMetrics.windowInsets
            val bars = ins.getInsetsIgnoringVisibility(android.view.WindowInsets.Type.systemBars() or android.view.WindowInsets.Type.displayCutout())
            val gest = ins.getInsets(android.view.WindowInsets.Type.systemGestures())
            r = maxOf(bars.right, gest.right)
        }
        return r + dp(2)
    }

    private fun positionLandDock() {
        val d = landDock ?: return
        val l = landDockLp ?: return
        val x = landDockRightInset()
        if (l.x != x) { l.x = x; runCatching { overlayWm?.updateViewLayout(d, l) } }
    }

    private fun attachLandDock(): Boolean {
        val wm = overlayWm ?: return false
        val type = overlayLp?.type ?: return false
        val dock = IslandDock(this)
        dock.source = { overlayIsland?.liveList() ?: emptyList() }
        dock.haptics = { settings.haptics }
        dock.screen = { screenNow() }
        val lp = android.view.WindowManager.LayoutParams(1, 1, type,
            android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                android.view.WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            android.graphics.PixelFormat.TRANSLUCENT).apply {
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            x = landDockRightInset()
            HighRefresh.apply(this@MainActivity, this)
            if (Build.VERSION.SDK_INT >= 28) layoutInDisplayCutoutMode =
                android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        // The window is always exactly the visible handle / capsule / panel: touches elsewhere go to the app.
        dock.onWindow = { w, h ->
            val none = w <= 0 || h <= 0
            lp.width = if (none) 1 else w; lp.height = if (none) 1 else h
            lp.flags = if (none) lp.flags or android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                else lp.flags and android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
            dock.visibility = if (none) View.INVISIBLE else View.VISIBLE
            if (dock.isAttachedToWindow) runCatching { wm.updateViewLayout(dock, lp) }
        }
        if (runCatching { wm.addView(dock, lp) }.isFailure) return false
        landDock = dock; landDockLp = lp
        dock.refresh()
        dock.arrive()
        return true
    }

    private fun detachLandDock() {
        val d = landDock ?: return
        runCatching { overlayWm?.removeViewImmediate(d) }
        landDock = null; landDockLp = null
    }

    private val landDockAppListener: (String) -> Unit = { _ -> mainHandler.post { if (overlayRoot != null) syncLandDock() } }

    // ================================================================ Side island, quick controls, sidebar, hello

    private lateinit var sideHud: SideHud
    private var sidebar: Sidebar? = null
    private var torchOn = false
    private var helloView: HelloView? = null

    private fun openMusicApp() {
        val i = mediaController?.packageName?.let { packageManager.getLaunchIntentForPackage(it) }
            ?: Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_MUSIC)
        runCatching { startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.onFailure { toast("No music app found") }
    }

    /** Volume up/down by one step, shown as the side island. */
    private fun stepVolume(step: Int) {
        val am = getSystemService(android.media.AudioManager::class.java)
        am.adjustStreamVolume(android.media.AudioManager.STREAM_MUSIC,
            if (step > 0) android.media.AudioManager.ADJUST_RAISE else android.media.AudioManager.ADJUST_LOWER,
            if (settings.sideHud && settings.sideShowVolume) 0 else android.media.AudioManager.FLAG_SHOW_UI)
        if (settings.sideHud && settings.sideShowVolume && ::sideHud.isInitialized) {
            val max = am.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC).coerceAtLeast(1)
            sideHud.volume(am.getStreamVolume(android.media.AudioManager.STREAM_MUSIC) / max.toFloat())
        }
    }

    // On the Home Screen the volume buttons show the side island instead of Android's slider.
    override fun onKeyDown(keyCode: Int, event: android.view.KeyEvent): Boolean {
        if (vaultGateView != null) return super.onKeyDown(keyCode, event)
        // iPhone Duo page: the volume buttons show its own Controls (turned with the page).
        if ((keyCode == android.view.KeyEvent.KEYCODE_VOLUME_UP || keyCode == android.view.KeyEvent.KEYCODE_VOLUME_DOWN) &&
            settings.duoVolumeKeys && ::landscape.isInitialized && landscape.volumeKey(if (keyCode == android.view.KeyEvent.KEYCODE_VOLUME_UP) 1 else -1)) return true
        if (settings.sideHud && settings.sideShowVolume && (keyCode == android.view.KeyEvent.KEYCODE_VOLUME_UP || keyCode == android.view.KeyEvent.KEYCODE_VOLUME_DOWN)) {
            stepVolume(if (keyCode == android.view.KeyEvent.KEYCODE_VOLUME_UP) 1 else -1)
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    private val ringerReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            val mode = getSystemService(android.media.AudioManager::class.java).ringerMode
            if (::island.isInitialized && settings.island) {
                // iPhone-style: the island shows Silent / Ring with a little bell when you switch.
                val (icon, tint, title) = when (mode) {
                    android.media.AudioManager.RINGER_MODE_NORMAL -> Triple(R.drawable.ic_cc_bell, Color.WHITE, "Ring")
                    android.media.AudioManager.RINGER_MODE_VIBRATE -> Triple(R.drawable.ic_cc_bell_off, 0xFFFF9F0A.toInt(), "Vibrate")
                    else -> Triple(R.drawable.ic_cc_bell_off, 0xFFFF453A.toInt(), "Silent")
                }
                island.flash(IslandActivity("ringer", null, icon, tint, title, "", if (mode == android.media.AudioManager.RINGER_MODE_NORMAL) "On" else "Off",
                    false, tint), 2200)
                haptic(root, HapticFeedbackConstants.CONTEXT_CLICK)
                return
            }
            if (!settings.sideHud || !settings.sideShowRinger || !::sideHud.isInitialized) return
            when (mode) {
                android.media.AudioManager.RINGER_MODE_NORMAL ->
                    sideHud.status(listOf(R.drawable.ic_cc_bell to Color.WHITE), "RING")
                android.media.AudioManager.RINGER_MODE_VIBRATE ->
                    sideHud.status(listOf(R.drawable.ic_cc_bell_off to 0xFFFF453A.toInt(), R.drawable.ic_cc_bell to 0xFF8E8E93.toInt()), "SILENT")
                else -> sideHud.status(listOf(R.drawable.ic_cc_bell_off to 0xFFFF453A.toInt()), "SILENT")
            }
        }
    }

    private val torchCallback = object : android.hardware.camera2.CameraManager.TorchCallback() {
        override fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
            if (cameraId != TorchLink.cameraId(this@MainActivity)) return
            torchOn = enabled
            TorchLink.confirmed(enabled)
            refreshTorchIsland()
        }
        override fun onTorchStrengthLevelChanged(cameraId: String, newStrengthLevel: Int) {
            if (cameraId == TorchLink.cameraId(this@MainActivity)) TorchLink.confirmedLevel(newStrengthLevel)
        }
    }

    /** Returns false if the phone refused (no flashlight, camera in use…). The state shown comes from the callback. */
    private fun setTorch(on: Boolean): Boolean {
        val cm = getSystemService(android.hardware.camera2.CameraManager::class.java) ?: return false
        val id = TorchLink.cameraId(this) ?: return false
        return runCatching { cm.setTorchMode(id, on); torchOn = on }.isSuccess
    }

    /**
     * Flashlight in the Dynamic Island while it's on (confirmed by the phone). Opens into a tall,
     * narrow light control. When it goes off, the beam fades first, then the activity leaves.
     */
    private val torchGone = Runnable { if (!TorchLink.on && ::island.isInitialized) island.remove("torch") }
    private fun refreshTorchIsland() {
        if (!::island.isInitialized) return
        mainHandler.removeCallbacks(torchGone)
        if (!TorchLink.on) { mainHandler.postDelayed(torchGone, (220 * Motion.scale).toLong()); return }
        island.put(IslandActivity("torch", null, R.drawable.ic_cc_flashlight, Color.WHITE, "Flashlight", "On", "On",
            false, 0xFFFFD60A.toInt(),
            listOf("Turn Off" to { setTorch(false); Unit }),
            custom = { a -> TorchPanel(a, { on -> setTorch(on) }, { collapseIslands() }) },
            expandWDp = 200))
    }

    /** The oblong island's tools when nothing is playing. */
    private fun idleTools(): List<QuickAction> {
        val am = getSystemService(android.media.AudioManager::class.java)
        val list = ArrayList<QuickAction>()
        // Music first: opens the player in the island when something is playing, else your music app.
        list += QuickAction(R.drawable.ic_music, "Music", { MediaPolicy.active(mediaController?.playbackState?.state) }) {
            // Bring back the last song (even paused) and open its player in the island.
            refreshIslandMusic()
            if (!(::island.isInitialized && island.hasMedia() && island.openMedia())) openMusicApp()
        }
        list += QuickAction(R.drawable.ic_qa_timer, "Timer", { TimerState.running }) {
            if (::island.isInitialized) island.collapse()
            root.postDelayed({ showTimerPopup() }, 160)
        }
        list += QuickAction(R.drawable.ic_qa_timer, "Stopwatch", { StopwatchState.running }) {
            if (StopwatchState.running) StopwatchState.pause(this) else StopwatchState.start(this)
        }
        list += QuickAction(R.drawable.ic_qa_tasks, "Tasks", { IosWidgets.loadReminders(this).any { !it.second } }) {
            if (::island.isInitialized) island.collapse()
            root.postDelayed({ showTasksPanel() }, 160)
        }
        list += QuickAction(R.drawable.ic_cc_flashlight, "Flashlight", { torchOn }) { setTorch(!torchOn) }
        list += QuickAction(R.drawable.ic_set_gear, "Settings", { false }) {
            // The launcher's own settings (classic design).
            root.postDelayed({ runCatching { startActivity(Intent(this, SettingsActivity::class.java)) } }, 180)
        }
        list += QuickAction(R.drawable.ic_cc_sun, "Brightness", { false }) { cycleBrightness() }
        list += QuickAction(R.drawable.ic_cc_camera, "Camera", { false }) {
            val ok = runCatching { startActivity(Intent(android.provider.MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)) }.isSuccess ||
                runCatching { startActivity(Intent(android.provider.MediaStore.ACTION_IMAGE_CAPTURE)) }.isSuccess
            if (!ok) toast("No camera app found")
        }
        list += QuickAction(R.drawable.ic_cc_bell_off, "Silent", { am.ringerMode != android.media.AudioManager.RINGER_MODE_NORMAL }) {
            runCatching {
                am.ringerMode = if (am.ringerMode == android.media.AudioManager.RINGER_MODE_NORMAL)
                    android.media.AudioManager.RINGER_MODE_VIBRATE else android.media.AudioManager.RINGER_MODE_NORMAL
            }
        }
        list += QuickAction(R.drawable.ic_cc_game, "Game Mode", { settings.gameMode }) { toggleGameMode() }
        list += QuickAction(R.drawable.ic_cc_lock, "Lock Screen", { false }) {
            lockScreen()
        }
        return list
    }

    /** Tap: 25 → 50 → 75 → 100 % → 25 %… (needs "Modify system settings"). */
    private fun cycleBrightness() {
        if (!android.provider.Settings.System.canWrite(this)) {
            toast("Allow “Modify system settings” to change brightness")
            runCatching { startActivity(Intent(android.provider.Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:$packageName"))) }
            return
        }
        runCatching {
            val cr = contentResolver
            android.provider.Settings.System.putInt(cr, android.provider.Settings.System.SCREEN_BRIGHTNESS_MODE,
                android.provider.Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
            val cur = android.provider.Settings.System.getInt(cr, android.provider.Settings.System.SCREEN_BRIGHTNESS, 128)
            val steps = listOf(64, 128, 191, 255)
            val next = steps.firstOrNull { it > cur + 8 } ?: steps.first()
            android.provider.Settings.System.putInt(cr, android.provider.Settings.System.SCREEN_BRIGHTNESS, next)
            toast("Brightness ${(next * 100f / 255).roundToInt()}%")
        }
    }

    /** Game Mode: Do Not Disturb while you play (tap again to turn it off). */
    private fun toggleGameMode() {
        // Used over an app the launcher didn't know was a game: remember it as one.
        val fg = GameState.foreground
        if (!isActive && fg != null && !GameState.playing) { GameState.setGame(this, fg, true); toast("🎮 Marked as a game"); return }
        val nm = getSystemService(android.app.NotificationManager::class.java)
        if (!nm.isNotificationPolicyAccessGranted) {
            toast("Allow Do Not Disturb access for Game Mode")
            runCatching { startActivity(Intent(android.provider.Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)) }
            return
        }
        val on = !settings.gameMode
        settings.gameMode = on
        runCatching {
            nm.setInterruptionFilter(if (on) android.app.NotificationManager.INTERRUPTION_FILTER_PRIORITY
                else android.app.NotificationManager.INTERRUPTION_FILTER_ALL)
        }
        toast(if (on) "🎮 Game Mode on — notifications silenced" else "Game Mode off")
    }

    /** Pull-down island controls. */
    private fun quickActions(): List<QuickAction> {
        val am = getSystemService(android.media.AudioManager::class.java)
        val list = ArrayList<QuickAction>()
        list += QuickAction(R.drawable.ic_cc_flashlight, "Flashlight", { torchOn }) { setTorch(!torchOn) }
        list += QuickAction(R.drawable.ic_cc_moon, "Focus", { focusId != null }) { island.collapse(); showFocusSheet() }
        list += QuickAction(R.drawable.ic_qa_timer, "Timer", { TimerState.running }) {
            if (::island.isInitialized) island.collapse()
            root.postDelayed({ showTimerPopup() }, 160)
        }
        list += QuickAction(R.drawable.ic_qa_timer, "Stopwatch", { StopwatchState.running }) {
            if (StopwatchState.running) StopwatchState.pause(this) else StopwatchState.start(this)
        }
        list += QuickAction(R.drawable.ic_qa_tasks, "Tasks", { IosWidgets.loadReminders(this).any { !it.second } }) {
            if (::island.isInitialized) island.collapse()
            root.postDelayed({ showTasksPanel() }, 160)
        }
        list += QuickAction(R.drawable.ic_cc_bell_off, "Silent", { am.ringerMode != android.media.AudioManager.RINGER_MODE_NORMAL }) {
            runCatching {
                am.ringerMode = if (am.ringerMode == android.media.AudioManager.RINGER_MODE_NORMAL)
                    android.media.AudioManager.RINGER_MODE_VIBRATE else android.media.AudioManager.RINGER_MODE_NORMAL
            }
        }
        list += QuickAction(R.drawable.ic_cc_rotation, "Rotation Lock", {
            runCatching { android.provider.Settings.System.getInt(contentResolver, android.provider.Settings.System.ACCELEROMETER_ROTATION) == 0 }.getOrDefault(false)
        }) {
            if (android.provider.Settings.System.canWrite(this)) runCatching {
                val cur = android.provider.Settings.System.getInt(contentResolver, android.provider.Settings.System.ACCELEROMETER_ROTATION, 1)
                android.provider.Settings.System.putInt(contentResolver, android.provider.Settings.System.ACCELEROMETER_ROTATION, if (cur == 1) 0 else 1)
            } else {
                toast("Allow “Modify system settings” to lock rotation")
                runCatching { startActivity(Intent(android.provider.Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:$packageName"))) }
            }
        }
        list += QuickAction(R.drawable.ic_cc_contrast, "Dark Mode", {
            (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES
        }) {
            island.collapse()
            val ok = runCatching { startActivity(Intent("android.settings.DARK_THEME_SETTINGS")) }.isSuccess
            if (!ok) runCatching { startActivity(Intent(android.provider.Settings.ACTION_DISPLAY_SETTINGS)) }
        }
        return list
    }

    private fun setupSidebar() {
        // Over other apps (games, videos…) a background service keeps the sidebar alive;
        // otherwise it lives on the Home Screen only.
        if (SidebarService.sync(this) && settings.sidebarOverApps) { sidebar?.detach(); return }
        if (sidebar == null) sidebar = Sidebar(this, this, settings, { allApps }) { a -> GameState.launch(this, a.component) }
        root.post { runCatching { sidebar?.attach() } }
    }

    /** The iPhone "hello" screen. */
    private fun showHello(then: (() -> Unit)? = null) {
        if (helloView != null) return
        SoundFX.play(this, "hello")
        val v = HelloView(this) {
            helloView?.let { root.removeView(it) }
            helloView = null
            then?.invoke()
        }
        helloView = v
        root.addView(v, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        v.alpha = 0f
        v.animate().alpha(1f).setDuration(400).start()
    }

    private fun applyIslandLook() {
        if (!::island.isInitialized) return
        // Island accent (Settings › Dynamic Island › Custom Island Color): redraw the Timer etc. when it changes.
        val accent = if (settings.islandAccentCustom) IslandAccent.readable(settings.islandAccentColor) else IslandAccent.DEFAULT
        if (accent != IslandAccent.color) {
            IslandAccent.color = accent
            mainHandler.post { runCatching { updateInfoIsland(false); refreshIslandTimer() } }
        }
        island.sizeScale = settings.islandScale / 100f
        island.style = settings.islandStyle
        island.liquidOn = settings.islandLiquid
        overlayIsland?.liquidOn = settings.islandLiquid
        island.anim = settings.islandAnim
        island.offsetX = dp(settings.islandX).toFloat()
        island.applyLook()
        applyToolsStyle(island)
        overlayIsland?.let { applyToolsStyle(it) }
    }

    /** Island tools bar: size, colour, shape, angle and where you dragged it. */
    private fun applyToolsStyle(isl: DynamicIsland) {
        val op = (settings.toolsOpacity * 255 / 100).coerceIn(40, 255)
        fun withA(c: Int, a: Int = op) = (c and 0x00FFFFFF) or (a shl 24)
        isl.toolsScale = settings.toolsScale / 100f
        val base = when (settings.toolsColor) {
            "glass" -> withA(Color.rgb(28, 28, 32), (op * 0.72f).toInt())
            "theme" -> withA(IconFactory.blend(Color.BLACK, ThemeEngine.accent, 0.5f))
            "white" -> withA(Color.rgb(245, 245, 247))
            "custom" -> withA(settings.toolsCustomColor)
            else -> withA(Color.BLACK)
        }
        isl.toolsColor = base
        isl.toolsStroke = if (settings.toolsColor == "glass") 0x55FFFFFF else 0
        val lum = (0.299 * Color.red(base) + 0.587 * Color.green(base) + 0.114 * Color.blue(base)) / 255
        isl.toolsIcon = if (lum > 0.62) 0xFF1C1C1E.toInt() else Color.WHITE
        isl.toolsShape = settings.toolsShape
        isl.toolsAngle = settings.toolsAngle.toFloat()
        isl.toolsDx = 0f; isl.toolsDy = 0f   // the tools stay with the island (no dragging)
        isl.hotDx = dp(settings.hotspotDx).toFloat(); isl.hotDy = dp(settings.hotspotDy).toFloat()
        isl.toolsAngle = 0f
        isl.onToolsMoved = { dx, dy ->
            val d = resources.displayMetrics.density
            settings.toolsDx = (dx / d).roundToInt(); settings.toolsDy = (dy / d).roundToInt()
            // Keep the other copy (over apps) in the same spot.
            for (o in listOfNotNull(island, overlayIsland)) if (o !== isl) { o.toolsDx = dx; o.toolsDy = dy; o.applyToolsLook() }
        }
        isl.applyToolsLook()
    }

    private fun restylePersistent() {
        scrim.alpha = ((settings.dim + Focus.extraDim(focusId)).coerceAtMost(95)) / 100f
        searchPill.background = Glass.panel(this, 16f)
        dots.background = Glass.panel(this, 16f)
        val dr = settings.dockRadius.toFloat()
        dockRow.background = when (settings.dockStyle) {
            "dark" -> GradientDrawable().apply { cornerRadius = dp(dr.toInt()).toFloat(); setColor(0xD9141416.toInt()); setStroke(maxOf(1, dp(1)), 0x22FFFFFF) }
            "light" -> GradientDrawable().apply { cornerRadius = dp(dr.toInt()).toFloat(); setColor(0xCCF2F2F7.toInt()); setStroke(maxOf(1, dp(1)), 0x33FFFFFF) }
            "clear" -> null
            else -> Glass.panel(this, dr)
        }
        (dockRow.parent as? View)?.visibility = if (settings.dockOn) View.VISIBLE else View.GONE
        defaultBanner.background = Glass.panel(this, 18f)
        searchField.background = Glass.panel(this, 14f)
    }

    private fun haptic(v: View?, type: Int = HapticFeedbackConstants.LONG_PRESS) {
        if (settings.haptics) v?.performHapticFeedback(if (settings.ios("haptics")) tunedHaptic(type) else type)
    }

    /** Tuned Haptics (feature 35): light ticks for taps/swipes, firmer for holds, a "thunk" for drops. */
    private fun tunedHaptic(type: Int): Int = when (type) {
        HapticFeedbackConstants.CLOCK_TICK -> if (Build.VERSION.SDK_INT >= 34) HapticFeedbackConstants.SEGMENT_FREQUENT_TICK else type
        HapticFeedbackConstants.CONTEXT_CLICK -> if (Build.VERSION.SDK_INT >= 27) HapticFeedbackConstants.KEYBOARD_PRESS else type
        HapticFeedbackConstants.LONG_PRESS -> type
        else -> type
    }

    // ================================================================ UI skeleton

    private fun buildUi() {
        root = FrameLayout(this)
        spatialWall = SpatialImageView(this).apply { visibility = View.GONE }
        root.addView(spatialWall, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        scrim = View(this).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.argb(200, 0, 0, 0), Color.argb(50, 0, 0, 0), Color.argb(255, 0, 0, 0))
            )
        }
        root.addView(scrim, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))

        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
        }

        defaultBanner = TextView(this).apply {
            text = "Tap here to make BLACKGATE LUNCHER your Home app"
            setTextColor(Color.WHITE)
            textSize = 14f
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(10), dp(16), dp(10))
            visibility = View.GONE
            setOnClickListener { openHomeSettings() }
        }
        content.addView(defaultBanner, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
            setMargins(dp(16), dp(6), dp(16), dp(4))
        })

        pager = ViewPager2(this).apply {
            adapter = pagesAdapter
            offscreenPageLimit = 2
        }
        (pager.getChildAt(0) as? RecyclerView)?.overScrollMode = View.OVER_SCROLL_NEVER
        // If the pages turn out narrower/wider than the screen size we guessed, lay the grid out again
        // so every column (including the 4th) fits exactly.
        pager.addOnLayoutChangeListener(View.OnLayoutChangeListener { _, l, _, r, _, ol, _, or, _ ->
            if (r - l != or - ol && r - l > 0) { pager.post { refreshPages() } }
        })
        content.addView(pager, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))

        val pillHolder = FrameLayout(this)
        searchPill = TextView(this).apply {
            text = "Search"
            setTextColor(0xF2FFFFFF.toInt())
            textSize = 13f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            gravity = Gravity.CENTER
            setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.ic_search, 0, 0, 0)
            compoundDrawablePadding = dp(5)
            setPadding(dp(13), 0, dp(15), 0)
            setOnClickListener { openSearch() }
        }
        searchPill.setOnTouchListener(pressEffect(searchPill, 0.92f))
        pillHolder.addView(searchPill, FrameLayout.LayoutParams(WRAP_CONTENT, dp(30), Gravity.CENTER))
        dots = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(9), 0, dp(9), 0)
            alpha = 0f
        }
        pillHolder.addView(dots, FrameLayout.LayoutParams(WRAP_CONTENT, dp(24), Gravity.CENTER))
        content.addView(pillHolder, LinearLayout.LayoutParams(MATCH_PARENT, dp(42)))

        dockRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(13), dp(8), dp(13))
            clipChildren = false
            clipToPadding = false
        }
        val dockArea = FrameLayout(this).apply {
            clipChildren = false
            clipToPadding = false
        }
        dockArea.addView(dockRow, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.CENTER))
        content.addView(dockArea, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
            setMargins(dp(10), dp(2), dp(10), dp(8))
        })

        root.addView(content, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        buildEditBar(pillHolder)
        buildSearchOverlay()
        restylePersistent()

        // Place the island again once the screen's real width is known (and whenever it changes).
        root.addOnLayoutChangeListener { _, l, _, r, _, ol, _, or, _ -> if (r - l != or - ol) ViewCompat.requestApplyInsets(root) }
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            insetTop = bars.top
            insetBottom = bars.bottom
            if (::headsetPopup.isInitialized) headsetPopup.bottomInset = bars.bottom
            // The island sits just below the status bar so it never covers the clock or icons,
            // and the Home Screen moves down to make room for it.
            // Position comes from Settings › Dynamic Island (in or below the status bar, plus a nudge).
            val cut = insets.getInsets(WindowInsetsCompat.Type.displayCutout()).top
            // The real width (before the first layout the view says 0, which pushed the island sideways).
            val screenW = root.width.takeIf { it > 0 } ?: resources.displayMetrics.widthPixels
            // The camera from this window's cutout; if the window isn't told, from the phone's display
            // (or a centred estimate) — the same camera the Settings preview draws.
            val camRect = (if (Build.VERSION.SDK_INT >= 28)
                IslandGeometry.pickCamera(insets.toWindowInsets()?.displayCutout?.boundingRects, screenW, resources.displayMetrics.density) else null)
                ?: DeviceScreen.read(this, portrait = false).camera
            // Same maths as the Settings preview (IslandGeometry), so the preview is exactly where it lands.
            val spot = IslandGeometry.place(resources.displayMetrics.density, screenW, bars.top, cut, camRect,
                settings.islandPlacement, settings.islandOnCamera, settings.islandX, settings.islandNudge,
                settings.islandCamDx, settings.islandCamDy, settings.islandScale, IslandGeometry.idleSizeDp(settings).second, IslandGeometry.idleSizeDp(settings).first)
            val islandTop = spot.top
            islandOnCam = spot.onCamera
            if (::island.isInitialized) island.offsetX = spot.offsetX
            // Only push the Home Screen down when the island sits near the top; lower down it floats.
            val islandBottom = islandTop + (dp(36) * settings.islandScale / 100f).toInt()
            // Gilbert (the small orb) floats over the Home Screen — moving him never shifts your apps.
            val islandRoom = if (settings.island && !settings.islandFace && islandTop < bars.top + dp(70))
                (islandBottom + dp(6) - bars.top).coerceAtLeast(0) else 0
            if (::island.isInitialized) island.setTopInset(islandTop)
            // Where the front camera hole is, so the closed tools can hide right around it.
            val cam = if (Build.VERSION.SDK_INT >= 28) insets.toWindowInsets()?.displayCutout?.boundingRects
                ?.filter { it.top <= dp(4) && it.height() < dp(80) }?.minByOrNull { kotlin.math.abs(it.centerX() - root.width / 2) } else null
            if (::island.isInitialized) island.camera = cam
            overlayIsland?.camera = cam
            tapZone?.camera = cam
            lastIslandTop = islandTop
            lastIslandX = spot.offsetX
            positionOverlay()
            content.setPadding(0, bars.top + islandRoom, 0, bars.bottom)
            searchOverlay.setPadding(dp(16), bars.top + dp(10), dp(16), maxOf(bars.bottom, ime.bottom))
            libraryIme?.invoke(ime.bottom)
            if (spotlightOn) searchOverlay.post { fitSpotlight() }
            insets
        }

        pager.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) {
                updateDots(position)
                if (pager.scrollState != ViewPager2.SCROLL_STATE_IDLE) haptic(root, HapticFeedbackConstants.CLOCK_TICK)
            }

            override fun onPageScrollStateChanged(state: Int) {
                // While swiping, draw each page from a cached GPU layer so it stays at full frame rate.
                val rv = pager.getChildAt(0) as? RecyclerView
                val layer = if (state == ViewPager2.SCROLL_STATE_IDLE) View.LAYER_TYPE_NONE else View.LAYER_TYPE_HARDWARE
                if (rv != null) for (i in 0 until rv.childCount) {
                    val c = rv.getChildAt(i)
                    if (c.layerType != layer) c.setLayerType(layer, null)
                }
                mainHandler.removeCallbacks(showSearchPill)
                if (state == ViewPager2.SCROLL_STATE_IDLE) mainHandler.postDelayed(showSearchPill, 1000)
                else setPillMode(wantSearch = false)
            }

            override fun onPageScrolled(position: Int, positionOffset: Float, positionOffsetPixels: Int) {
                val n = pages.size
                val token = root.windowToken ?: return
                if (n < 2) return
                if (spatialWall.visibility == View.VISIBLE) {
                    // Gentle parallax across all pages, centred, never past the zoomed edge.
                    val f = (position + positionOffset) / (n - 1).coerceAtLeast(1)
                    spatialWall.shiftX = -(f - 0.5f) * 2f * spatialWall.shiftRange
                }
                runCatching {
                    val wm = WallpaperManager.getInstance(this@MainActivity)
                    wm.setWallpaperOffsetSteps(1f / (n - 1), 0f)
                    wm.setWallpaperOffsets(token, (position + positionOffset) / (n - 1), 0f)
                }
            }
        })
        applyPageEffect()
    }

    private fun applyPageEffect() {
        val effect = if (anim == 0f) "flat" else settings.pageEffect
        pager.setPageTransformer { page, position ->
            page.alpha = 1f
            page.scaleX = 1f
            page.scaleY = 1f
            page.rotationY = 0f
            page.rotationX = 0f
            page.rotation = 0f
            page.translationX = 0f
            page.translationY = 0f
            page.cameraDistance = 8000f * resources.displayMetrics.density
            page.pivotX = page.width / 2f
            page.pivotY = page.height / 2f
            // Pages further than one screen away are simply hidden-normal (no half-turned leftovers).
            if (abs(position) >= 1f && effect != "flat" && effect != "depth" && effect != "cube" && effect != "tilt" && effect != "roll") {
                page.alpha = if (abs(position) >= 1f) 0f else 1f
                return@setPageTransformer
            }
            val p = abs(position).coerceAtMost(1f)
            when (effect) {
                "depth" -> {
                    page.alpha = 1f - p * 0.35f
                    val s = 1f - p * 0.06f
                    page.scaleX = s; page.scaleY = s
                }
                "cube" -> {
                    page.cameraDistance = page.width * 14f
                    page.pivotX = if (position < 0f) page.width.toFloat() else 0f
                    page.rotationY = 55f * position.coerceIn(-1f, 1f)
                }
                "zoom" -> {
                    val s = 1f - p * 0.18f
                    page.scaleX = s; page.scaleY = s
                    page.alpha = 1f - p * 0.6f
                }
                // Rolls like a wheel around the bottom.
                "roll" -> {
                    page.pivotY = page.height * 1.6f
                    page.rotation = 18f * position.coerceIn(-1f, 1f)
                }
                // Flips over like a card around its middle.
                "flip" -> {
                    page.cameraDistance = page.width * 20f
                    page.translationX = -position * page.width
                    page.rotationY = 180f * position.coerceIn(-1f, 1f)
                    page.alpha = if (p < 0.5f) 1f else 0f
                }
                // The next page slides over the current one like a stack of cards.
                "card" -> {
                    if (position > 0f) {
                        page.translationX = -position * page.width
                        val s = 1f - p * 0.12f
                        page.scaleX = s; page.scaleY = s
                        page.alpha = 1f - p * 0.5f
                    }
                }
                // Pages tilt away in 3D.
                "tilt" -> {
                    page.cameraDistance = page.width * 10f
                    page.rotationY = -25f * position.coerceIn(-1f, 1f)
                    page.alpha = 1f - p * 0.3f
                }
                // Android-style: the old page shrinks back while the new one slides in.
                "stack" -> {
                    if (position < 0f) {
                        page.translationX = -position * page.width * 0.7f
                        val s = 1f - p * 0.1f
                        page.scaleX = s; page.scaleY = s
                        page.alpha = 1f - p * 0.7f
                    }
                }
                "fade" -> {
                    page.translationX = -position * page.width
                    page.alpha = 1f - p
                }
            }
        }
    }

    private fun buildEditBar(host: FrameLayout) {
        editBar = FrameLayout(this).apply { visibility = View.GONE }
        val plus = TextView(this).apply {
            text = "＋"
            setTextColor(Color.WHITE)
            textSize = 18f
            gravity = Gravity.CENTER
            background = Glass.panel(this@MainActivity, 17f)
            setOnClickListener { showRestoreWidgetsMenu(this) }
        }
        plus.setOnTouchListener(pressEffect(plus, 0.9f))
        editBar.addView(plus, FrameLayout.LayoutParams(dp(34), dp(34), Gravity.START or Gravity.CENTER_VERTICAL).apply {
            marginStart = dp(16)
        })
        val pageControls = TextView(this).apply {
            text = "Pages"
            contentDescription = "Manage home pages"
            setTextColor(Color.WHITE)
            textSize = 15f
            gravity = Gravity.CENTER
            setPadding(dp(15), 0, dp(15), 0)
            background = Glass.panel(this@MainActivity, 17f)
            setOnClickListener { showPageMenu() }
        }
        pageControls.setOnTouchListener(pressEffect(pageControls, 0.9f))
        editBar.addView(pageControls, FrameLayout.LayoutParams(WRAP_CONTENT, dp(34), Gravity.CENTER))
        val done = TextView(this).apply {
            text = "Done"
            setTextColor(Color.WHITE)
            textSize = 15f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            gravity = Gravity.CENTER
            setPadding(dp(18), 0, dp(18), 0)
            background = Glass.panel(this@MainActivity, 17f)
            setOnClickListener { exitEditMode() }
        }
        done.setOnTouchListener(pressEffect(done, 0.9f))
        editBar.addView(done, FrameLayout.LayoutParams(WRAP_CONTENT, dp(34), Gravity.END or Gravity.CENTER_VERTICAL).apply {
            marginEnd = dp(16)
        })
        // The existing search strip gives edit controls their own space above the dock.
        host.addView(editBar, FrameLayout.LayoutParams(MATCH_PARENT, dp(40), Gravity.CENTER))
    }

    private fun buildSearchOverlay() {
        searchOverlay = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0x99101012.toInt())
            visibility = View.GONE
            isClickable = true
            // Spotlight: tapping the blurred Home around the card closes Search.
            setOnClickListener { if (spotlightOn) closeSearch() }
        }
        spotCard = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; isClickable = true }
        spotWrap = FrameLayout(this).apply { clipChildren = false; clipToPadding = false }
        spotWrap.addView(spotCard, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        spotClose = TextView(this).apply {
            text = "✕"; setTextColor(Color.WHITE); textSize = 15f; gravity = Gravity.CENTER
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            // 44 dp touch target around a 34 dp button.
            background = android.graphics.drawable.InsetDrawable(GradientDrawable().apply {
                shape = GradientDrawable.OVAL; setColor(0xF2323235.toInt()); setStroke(maxOf(1, dp(1)), 0x4DFFFFFF)
            }, dp(7))
            elevation = dp(24).toFloat()
            contentDescription = "Close Search"
            visibility = View.GONE
            setOnClickListener { closeSearch() }
            setOnTouchListener(pressEffect(this, 0.86f))
        }
        spotWrap.addView(spotClose, FrameLayout.LayoutParams(dp(48), dp(48), Gravity.TOP or Gravity.END))
        spotTop = View(this); spotBottom = View(this)
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        searchField = EditText(this).apply {
            hint = "Search apps, math, the web"
            setHintTextColor(0x99FFFFFF.toInt())
            setTextColor(Color.WHITE)
            textSize = 17f
            setPadding(dp(14), dp(10), dp(14), dp(10))
            setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.ic_search, 0, 0, 0)
            compoundDrawablePadding = dp(8)
            isSingleLine = true
            imeOptions = EditorInfo.IME_ACTION_SEARCH
        }
        row.addView(searchField, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        // Clear: empties the field where it is and keeps typing (48 dp target).
        searchClearBtn = TextView(this).apply {
            text = "⊗"; setTextColor(0xCCFFFFFF.toInt()); textSize = 20f; gravity = Gravity.CENTER
            contentDescription = "Clear search"
            visibility = View.GONE
            setOnClickListener {
                searchField.setText("")
                searchField.requestFocus(); searchField.setSelection(0)
            }
        }
        row.addView(searchClearBtn, LinearLayout.LayoutParams(dp(48), dp(48)).apply { marginStart = -dp(48) })
        val cancel = TextView(this).apply {
            searchCancel = this
            text = "Cancel"
            setTextColor(Color.WHITE)
            textSize = 16f
            setPadding(dp(14), dp(10), dp(4), dp(10))
            setOnClickListener { closeSearch() }
        }
        row.addView(cancel, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
        searchRow = row
        // Apps with notifications (icon + count), above the field. Only with notification access.
        spotBadgeRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        spotBadges = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false; overScrollMode = View.OVER_SCROLL_NEVER; visibility = View.GONE
            addView(spotBadgeRow)
        }
        spotCard.addView(spotBadges, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = dp(10) })
        spotCard.addView(row, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

        calcRow = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 30f
            typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
            setPadding(dp(16), dp(12), dp(16), dp(12))
            background = Glass.panel(this@MainActivity, 14f)
            visibility = View.GONE
            setOnClickListener {
                val cm = getSystemService(ClipboardManager::class.java)
                cm?.setPrimaryClip(ClipData.newPlainText("result", text.toString().removePrefix("= ")))
                toast("Copied")
            }
        }
        spotCard.addView(calcRow, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(14) })
        searchExtras = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        spotCard.addView(searchExtras, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

        searchHeader = TextView(this).apply {
            text = "Suggestions"
            setTextColor(0xB3FFFFFF.toInt())
            textSize = 13f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setPadding(dp(4), dp(18), 0, dp(6))
        }
        spotCard.addView(searchHeader, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

        val results = CappedRecycler(this).apply {
            layoutManager = LinearLayoutManager(this@MainActivity)
            adapter = searchAdapter
            overScrollMode = View.OVER_SCROLL_NEVER
            // Rows never fly between old and new places (that made them slide over the heading);
            // the list is simply redrawn, and on opening the rows glide in (see cascadeSearchRows).
            itemAnimator = null
            clipToPadding = true; clipChildren = true
        }
        searchResultsView = results
        spotCard.addView(results, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))

        webRow = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 15f
            setPadding(dp(14), dp(12), dp(14), dp(12))
            setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.ic_search, 0, 0, 0)
            compoundDrawablePadding = dp(10)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            visibility = View.GONE
            setOnClickListener {
                val q = searchField.text.toString()
                val site = SearchActions.webTarget(q)
                if (site != null) openSite(site) else searchWeb(q)
            }
        }
        spotCard.addView(webRow, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
            bottomMargin = dp(8)
        })
        spotRecents = SpotlightRecents(this).apply { visibility = View.GONE }
        spotCard.addView(spotRecents, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(14) })
        spotBar = SpotlightLogoBar(this).apply { visibility = View.GONE }
        spotCard.addView(spotBar, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(16); bottomMargin = dp(2) })
        searchOverlay.addView(spotTop, LinearLayout.LayoutParams(MATCH_PARENT, 0, 0f))
        searchOverlay.addView(spotWrap, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        searchOverlay.addView(spotBottom, LinearLayout.LayoutParams(MATCH_PARENT, 0, 0f))
        // The launcher's own iPhone-style keyboard (Settings › Search › Built-in Keyboard).
        appleKeys = AppleKeyboard(this).apply {
            goLabel = "search"
            onText = { t ->
                val e = searchField.text
                val a = searchField.selectionStart.coerceAtLeast(0); val b = searchField.selectionEnd.coerceAtLeast(0)
                e.replace(minOf(a, b), maxOf(a, b), t)
            }
            onBackspace = {
                val e = searchField.text
                val a = searchField.selectionStart; val b = searchField.selectionEnd
                if (a != b && a >= 0) e.delete(minOf(a, b), maxOf(a, b)) else if (a > 0) e.delete(a - 1, a)
            }
            onGo = { searchField.onEditorAction(EditorInfo.IME_ACTION_GO) }
            onGlobe = {
                // Switch to the phone's own keyboard for this search.
                visibility = View.GONE
                searchField.showSoftInputOnFocus = true
                searchField.requestFocus()
                imm().showSoftInput(searchField, InputMethodManager.SHOW_IMPLICIT)
            }
            visibility = View.GONE
        }
        // Fits inside the screen as a rounded panel, lifted a little above the gesture bar.
        // The overlay's side padding was clipping the keys (q and p were cut off).
        searchOverlay.clipToPadding = false; searchOverlay.clipChildren = false
        searchOverlay.addView(appleKeys, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
            marginStart = -dp(10); marginEnd = -dp(10); bottomMargin = dp(12); topMargin = dp(6) })
        // Tapping the field brings the built-in keyboard back.
        searchField.setOnFocusChangeListener { _, has -> if (has && spotlightOn && searchOverlay.visibility == View.VISIBLE) showSearchKeyboard() }
        searchField.setOnClickListener {
            if (settings.builtInKeyboard && appleKeys.visibility != View.VISIBLE && !searchField.showSoftInputOnFocus) {
                appleKeys.visibility = View.VISIBLE; appleKeys.animateIn() }
        }
        root.addView(searchOverlay, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))

        searchField.addTextChangedListener(afterTextChanged = {
            val t = it?.toString().orEmpty()
            searchClearBtn.visibility = if (settings.searchClear && t.isNotEmpty()) View.VISIBLE else View.GONE
            searchField.setPadding(searchField.paddingLeft, searchField.paddingTop,
                if (searchClearBtn.visibility == View.VISIBLE) dp(48) else dp(16), searchField.paddingBottom)
            filterSearch(t)
        })
        searchField.setOnEditorActionListener { _, _, _ ->
            val q = searchField.text.toString().trim().lowercase()
            if (q.contains("timer") || q == "tim") {
                closeSearch(false)
                showTimerPopup()
                return@setOnEditorActionListener true
            }
            if (settings.searchSmartGo) {
                when (val go = SearchActions.goAction(searchField.text.toString(), searchResults.map { it.label })) {
                    is SearchActions.Go.App -> searchResults.getOrNull(go.index)?.let { launch(it, searchField) }
                    is SearchActions.Go.Site -> openSite(go.url)
                    is SearchActions.Go.Web -> searchWeb(go.query)
                    SearchActions.Go.None -> {}
                }
                return@setOnEditorActionListener true
            }
            val first = searchResults.firstOrNull()
            if (first != null) launch(first, searchField) else searchWeb(searchField.text.toString())
            true
        }
    }

    private fun setPillMode(wantSearch: Boolean) {
        // Search Pill (feature 12) can be turned off: then the page dots always show.
        val search = wantSearch && settings.ios("searchpill")
        searchPill.animate().alpha(if (search) 1f else 0f).setDuration(dur(220)).setInterpolator(EASE).start()
        dots.animate().alpha(if (search) 0f else 1f).setDuration(dur(220)).setInterpolator(EASE).start()
    }

    private fun updateDots(selected: Int) {
        dots.removeAllViews()
        for (i in pages.indices) {
            val v = View(this).apply {
                background = Glass.circle(Color.WHITE)
                alpha = if (i == selected) 1f else 0.35f
            }
            dots.addView(v, LinearLayout.LayoutParams(dp(7), dp(7)).apply { setMargins(dp(4), 0, dp(4), 0) })
        }
    }

    // ================================================================ motion helpers

    private fun animateBlur(to: Float, duration: Long, force: Boolean = false) {
        if (Build.VERSION.SDK_INT < 31) return
        val target = if (settings.blur || force) to else 0f
        blurAnimator?.cancel()
        if (duration <= 1L) {
            currentBlur = target
            content.setRenderEffect(
                if (target < 0.5f) null else RenderEffect.createBlurEffect(target, target, Shader.TileMode.CLAMP)
            )
            return
        }
        blurAnimator = ValueAnimator.ofFloat(currentBlur, target).apply {
            this.duration = duration
            interpolator = EASE
            var lastStep = -1
            addUpdateListener {
                val v = it.animatedValue as Float
                currentBlur = v
                val step = (v * 2).toInt() // half-pixel steps look identical but cost far less
                if (step != lastStep) {
                    lastStep = step
                    content.setRenderEffect(
                        if (v < 0.5f) null else RenderEffect.createBlurEffect(v, v, Shader.TileMode.CLAMP)
                    )
                }
            }
            start()
        }
    }

    /** Stop springs on the home content before handing it to a ViewPropertyAnimator. */
    private fun contentAnimate(): android.view.ViewPropertyAnimator {
        Motion.cancel(content)
        return content.animate()
    }

    /** The home screen settles back with a calm spring, like returning home on iPhone. */
    private fun restoreHome(animated: Boolean) {
        content.animate().cancel()
        if (!animated || anim == 0f) {
            Motion.cancel(content)
            content.scaleX = 1f; content.scaleY = 1f; content.alpha = 1f; content.translationY = 0f
            return
        }
        Motion.scaleTo(content, 1f, Motion.CALM)
        Motion.alphaTo(content, 1f, Motion.CALM)
        if (content.translationY != 0f) content.animate().translationY(0f).setDuration(dur(320)).setInterpolator(EASE).start()
        if (currentBlur > 0f && menuLayer == null && searchOverlay.visibility != View.VISIBLE) {
            animateBlur(0f, dur(380))
        }
    }

    /** iPhone-style "unlock" zoom: the whole home screen flies in from slightly larger. */
    private fun playUnlockZoom() {
        if (anim == 0f || overlayOpen() || editMode) return
        content.animate().cancel()
        Motion.scaleTo(content, 1f, Motion.CALM, start = 1.16f)
        Motion.alphaTo(content, 1f, Motion.CALM, start = 0f)
    }

    private fun pressEffect(target: View, scale: Float = 0.88f) = View.OnTouchListener { _, e ->
        if (anim > 0f) {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    // Sink quickly under the finger and dim slightly.
                    Motion.scaleTo(target, scale, Motion.SNAPPY)
                    Motion.alphaTo(target, 0.78f, Motion.SNAPPY)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    // Pop back with a soft bounce.
                    Motion.scaleTo(target, 1f, Motion.BOUNCY)
                    Motion.alphaTo(target, 1f, Motion.CALM)
                }
            }
        }
        false
    }

    private fun entrance(v: View, col: Int, row: Int) {
        if (!entrancePending || anim == 0f) return
        v.alpha = 0f
        v.scaleX = 0.8f
        v.scaleY = 0.8f
        // Ripple out from the top-left like the iOS home screen appearing.
        v.postDelayed({
            Motion.scaleTo(v, 1f, Motion.BOUNCY)
            Motion.alphaTo(v, 1f, Motion.CALM)
        }, dur(row * 40L + col * 25L))
    }

    private fun startJiggle(v: View) {
        if (anim == 0f || !settings.ios("jiggle")) return
        val a = ObjectAnimator.ofFloat(v, "rotation", -1.8f, 1.8f).apply {
            duration = 115L + (Math.random() * 40).toLong()
            repeatMode = ValueAnimator.REVERSE
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            startDelay = (Math.random() * 120).toLong()
        }
        a.start()
        jiggles += a
    }

    private fun stopJiggle() {
        for (a in jiggles) a.cancel()
        jiggles.clear()
    }

    // ================================================================ data

    private fun reloadApps() {
        val iconPx = dp(iconDp) * 2
        val style = settings.iconStyle
        val tint = settings.tint
        io.execute {
            val apps = runCatching { AppLoader.load(this, iconPx, style, tint) }.getOrDefault(emptyList())
            mainHandler.post {
                if (!isDestroyed) {
                    allApps = apps
                    appsReady = true
                    rebuild()
                    mainHandler.postDelayed({ entrancePending = false }, 1200)
                }
            }
        }
    }

    private fun rowsPerPage(): Int {
        if (settings.rows in 4..7) return settings.rows
        val m = resources.displayMetrics
        val hDp = m.heightPixels / m.density
        return ((hDp - 230f) / CELL_H).toInt().coerceIn(4, 7)
    }

    private fun defaultWidgetsFor(page: Int): List<PlacedWidget> {
        val wide = cols
        val half = cols / 2
        val right = cols - half
        return when (page) {
            0 -> listOf(
                PlacedWidget(WidgetType.PHOTO, 0, 0, half, 2, "p1"),
                PlacedWidget(WidgetType.CLOCK_ICON, right, 1, 1, 1),
                PlacedWidget(WidgetType.CALENDAR_ICON, right + 1, 1, 1, 1),
                PlacedWidget(WidgetType.PHOTO, right, 2, half, 2, "p2"),
                PlacedWidget(WidgetType.MUSIC, 0, 4, wide, 2)
            )
            1 -> listOf(
                PlacedWidget(WidgetType.PHOTO, right, 0, half, 2, "p3"),
                PlacedWidget(WidgetType.CALENDAR, 0, 2, wide, 2),
                PlacedWidget(WidgetType.PHOTO, 0, 4, half, 2, "p4")
            )
            2 -> listOf(
                PlacedWidget(WidgetType.PHOTO, 0, 0, wide, 2, "p5"),
                PlacedWidget(WidgetType.BATTERY, right, 2, half, 2)
            )
            else -> emptyList()
        }
    }

    private fun widgetPositions(): JSONObject = runCatching {
        JSONObject(prefs.getString("widget_positions", "{}") ?: "{}")
    }.getOrDefault(JSONObject())

    private fun additionalWidgetData(): JSONObject = runCatching {
        JSONObject(prefs.getString("additional_widgets", "{}") ?: "{}")
    }.getOrDefault(JSONObject())

    private fun additionalWidgets(): List<Pair<Int, PlacedWidget>> {
        val json = additionalWidgetData()
        return json.keys().asSequence().mapNotNull { id ->
            val item = json.optJSONObject(id) ?: return@mapNotNull null
            val type = runCatching { WidgetType.valueOf(item.optString("type")) }.getOrNull() ?: return@mapNotNull null
            val width = item.optInt("w", 1).coerceIn(1, cols)
            val height = item.optInt("h", 1).coerceIn(1, rowsPerPage())
            val page = item.optInt("page", 0).coerceIn(0, 100)
            val w = PlacedWidget(type,
                item.optInt("col", 0).coerceIn(0, cols - width),
                item.optInt("row", 0).coerceIn(0, rowsPerPage() - height), width, height, id, page)
            page to w
        }.toList()
    }

    private fun saveAdditionalWidget(w: PlacedWidget, page: Int) {
        val json = additionalWidgetData()
        json.put(w.id, JSONObject().put("type", w.type.name).put("page", page)
            .put("col", w.col).put("row", w.row).put("w", w.w).put("h", w.h))
        prefs.edit().putString("additional_widgets", json.toString()).apply()
    }

    private fun widgetsFor(page: Int): List<PlacedWidget> {
        val positions = widgetPositions()
        val builtIn = (0 until MIN_PAGES).flatMap { origin ->
            defaultWidgetsFor(origin).mapNotNull { widget ->
                val stable = widget.copy(originPage = origin)
                val saved = positions.optJSONObject(widgetKey(origin, stable))
                val savedPage = saved?.optInt("page", origin)?.coerceIn(0, 100) ?: origin
                val width = (saved?.optInt("w", widget.w) ?: widget.w).coerceIn(1, cols)
                val height = (saved?.optInt("h", widget.h) ?: widget.h).coerceIn(1, rowsPerPage())
                if (savedPage != page) null else stable.copy(
                    col = (saved?.optInt("col", widget.col) ?: widget.col).coerceIn(0, cols - width),
                    row = (saved?.optInt("row", widget.row) ?: widget.row).coerceIn(0, rowsPerPage() - height),
                    w = width, h = height
                )
            }
        }
        return builtIn + additionalWidgets().filter { it.first == page }.map { it.second }
    }

    private fun lastWidgetPage(): Int {
        val positions = widgetPositions()
        val builtInMax = positions.keys().asSequence().mapNotNull { positions.optJSONObject(it)?.optInt("page", 0) }
            .maxOrNull()?.coerceIn(0, 100) ?: 0
        return maxOf(builtInMax, additionalWidgets().maxOfOrNull { it.first } ?: 0)
    }

    private fun widgetKey(page: Int, w: PlacedWidget) =
        if (w.id.startsWith("extra_") || w.id.startsWith("appwidget_")) "extra:${w.id}"
        else "${if (w.originPage >= 0) w.originPage else page}:${w.type.name}:${w.id}"

    private fun widgetVisible(page: Int, w: PlacedWidget): Boolean {
        if (w.type == WidgetType.APPWIDGET) return true
        val typeKey = when (w.type) {
            WidgetType.CLOCK_ICON, WidgetType.CALENDAR_ICON -> "ICONS"
            WidgetType.PHOTO_WIDE -> "PHOTO"
            else -> w.type.name
        }
        return settings.widgetEnabled(typeKey) && widgetKey(page, w) !in settings.hiddenWidgets
    }

    /** Keep restored or re-enabled widgets from covering one another after a layout change. */
    private fun resolveWidgetCollisions() {
        val last = maxOf(MIN_PAGES - 1, lastWidgetPage()).coerceIn(0, 100)
        val widgets = (0..last).flatMap { page ->
            widgetsFor(page).filter { widgetVisible(page, it) }.map { page to it }
        }.sortedBy { (_, w) -> if (w.id.startsWith("extra_") || w.id.startsWith("appwidget_")) 0 else 1 }
        val occupied = mutableListOf<WidgetGrid.Placement>()
        val builtInPositions = widgetPositions()
        val added = additionalWidgetData()
        var changed = false
        for ((page, w) in widgets) {
            val desired = WidgetGrid.Placement(page, w.col, w.row, w.w, w.h)
            val target = if (WidgetGrid.fits(desired, cols, rowsPerPage(), occupied)) desired
                else WidgetGrid.firstFit(cols, rowsPerPage(), w.w, w.h,
                    listOf(page) + (0..100).filter { it != page }, occupied) ?: continue
            occupied += target
            if (target != desired) {
                if (w.id.startsWith("extra_") || w.id.startsWith("appwidget_")) {
                    added.optJSONObject(w.id)?.put("page", target.page)?.put("col", target.col)?.put("row", target.row)
                } else {
                    builtInPositions.put(widgetKey(page, w), JSONObject().put("page", target.page)
                        .put("col", target.col).put("row", target.row).put("w", w.w).put("h", w.h))
                }
                changed = true
            }
        }
        if (changed) prefs.edit().putString("widget_positions", builtInPositions.toString())
            .putString("additional_widgets", added.toString()).apply()
    }

    private fun folders(): List<HomeFolder> {
        val json = runCatching { JSONObject(prefs.getString("home_folders", "{}") ?: "{}") }.getOrDefault(JSONObject())
        return json.keys().asSequence().mapNotNull { id ->
            val value = json.optJSONObject(id) ?: return@mapNotNull null
            val members = value.optJSONArray("apps") ?: JSONArray()
            HomeFolder(id, value.optString("name", "Folder"),
                (0 until members.length()).mapNotNull { members.optString(it).takeIf(String::isNotEmpty) }.distinct())
        }.toList()
    }

    private fun saveFolders(folders: List<HomeFolder>) {
        val json = JSONObject()
        folders.forEach { folder ->
            json.put(folder.id, JSONObject().put("name", folder.name).put("apps", JSONArray(folder.keys)))
        }
        prefs.edit().putString("home_folders", json.toString()).apply()
    }

    private fun folderComponent(id: String) = ComponentName(packageName, "$packageName.folder.$id")
    private fun folderId(app: AppInfo): String? {
        val prefix = "$packageName.folder."
        return if (app.component.packageName == packageName && app.component.className.startsWith(prefix))
            app.component.className.removePrefix(prefix) else null
    }

    private fun folderApp(folder: HomeFolder, appsByKey: Map<String, AppInfo>): AppInfo {
        val side = dp(iconDp).coerceAtLeast(1) * 2
        val bitmap = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        paint.color = 0xBB333338.toInt()
        canvas.drawRoundRect(0f, 0f, side.toFloat(), side.toFloat(), side * 0.23f, side * 0.23f, paint)
        val gap = side * 0.09f
        val size = (side - gap * 3) / 2f
        folder.keys.mapNotNull { appsByKey[it] }.take(4).forEachIndexed { index, app ->
            val left = gap + (index % 2) * (size + gap)
            val top = gap + (index / 2) * (size + gap)
            canvas.drawBitmap(app.icon, null, RectF(left, top, left + size, top + size), paint)
        }
        return AppInfo(folder.name, folderComponent(folder.id), bitmap)
    }

    /** Home apps in display order (custom order first, new apps at the end). */
    private fun homeApps(dockKeys: Set<String>): List<AppInfo> {
        val hidden = settings.hiddenApps
        val orderIndex = (previewOrder ?: settings.order).withIndex().associate { it.value to it.index }
        val groups = folders()
        val members = groups.flatMap { it.keys }.toSet()
        val byKey = allApps.associateBy { it.key }
        val grouped = groups.filter { folder -> folder.keys.any { it in byKey } }.map { folderApp(it, byKey) }
        return (allApps.filter { it.key !in members } + grouped)
            .filter { it.key !in dockKeys && it.key !in hidden }
            .sortedWith(compareBy({ orderIndex[it.key] ?: Int.MAX_VALUE }, { it.label.lowercase() }))
    }

    private fun rebuild() {
        // The sideways Duo page follows the Home Screen (it filled in empty after coming back from an app).
        if (::landscape.isInitialized && landscape.isShowing) mainHandler.post { landscape.refresh() }
        reflowPositions = captureReflowPositions()
        reflowRevision++
        resolveWidgetCollisions()
        val dock = dockApps()
        val dockKeys = dock.map { it.key }.toSet()
        val home = homeApps(dockKeys)
        val homeByKey = home.associateBy { it.key }
        val slots = HomeGridOrder.normalize(previewOrder ?: settings.order, home.map { it.key })
        val rows = rowsPerPage()

        val result = mutableListOf<Page>()
        var next = 0
        var page = 0
        val lastWidget = lastWidgetPage()
        while (page < maxOf(minimumHomePages(), temporaryDragPageCount) || next < slots.size || page <= lastWidget) {
            val widgets = widgetsFor(page).filter { it.row + it.h <= rows && it.col + it.w <= cols && widgetVisible(page, it) }
            val taken = BooleanArray(rows * cols)
            for (w in widgets) {
                for (r in w.row until w.row + w.h) {
                    for (c in w.col until w.col + w.w) taken[r * cols + c] = true
                }
            }
            val apps = mutableListOf<Pair<AppInfo, Int>>()
            for (cell in 0 until rows * cols) {
                if (!taken[cell] && next < slots.size) {
                    val key = slots[next++]
                    homeByKey[key]?.let { apps += it to cell }
                }
            }
            result += Page.Home(widgets, apps)
            page++
        }
        if (settings.libraryOn) result += Page.Library

        pages = result
        refreshPages()
        if (pager.currentItem >= pages.size) pager.setCurrentItem(0, false)
        updateDots(pager.currentItem)
        buildDock(dock)
        filterSearch(searchField.text?.toString().orEmpty())
        appliedVersion = settings.version
    }

    @Suppress("NotifyDataSetChanged")
    private fun refreshPages() {
        stopJiggle()
        badgeViews.clear()
        musicViews = null
        pagesAdapter.notifyDataSetChanged()
        // Re-apply the swipe effect so no page is left rotated / see-through after a rebuild.
        pager.post { runCatching { pager.requestTransform() } }
    }

    private fun dockKeys(): List<String> =
        prefs.getString(dockPrefKey(), "").orEmpty().split('|').filter { it.isNotEmpty() }

    private fun dockApps(): List<AppInfo> {
        val byKey = allApps.associateBy { it.key }
        if (prefs.contains(dockPrefKey())) return dockKeys().mapNotNull { byKey[it] }.take(cols)
        val defaults = defaultDock()
        if (defaults.isNotEmpty()) prefs.edit().putString(dockPrefKey(), defaults.joinToString("|") { it.key }).apply()
        return defaults
    }

    private fun defaultDock(): List<AppInfo> {
        val intents = listOf(
            Intent(Intent.ACTION_DIAL),
            Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_MESSAGING),
            Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA),
            Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_MUSIC)
        )
        val result = mutableListOf<AppInfo>()
        for (i in intents) {
            val pkg = runCatching {
                packageManager.resolveActivity(i, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
            }.getOrNull() ?: continue
            allApps.firstOrNull { a -> a.packageName == pkg && result.none { it.key == a.key } }?.let { result += it }
        }
        for (a in allApps) {
            if (result.size >= 4) break
            if (result.none { it.key == a.key }) result += a
        }
        return result.take(4)
    }

    private fun saveDock(keys: List<String>) {
        prefs.edit().putString(dockPrefKey(), keys.distinct().joinToString("|")).apply()
    }

    private fun setDock(keys: List<String>) {
        saveDock(keys)
        rebuild()
    }

    private fun recentKeys(): List<String> =
        prefs.getString(KEY_RECENT, "").orEmpty().split('|').filter { it.isNotEmpty() }

    private fun recordRecent(app: AppInfo) {
        markBadgesSeen(listOf(app.packageName))
        val list = (listOf(app.key) + recentKeys().filter { it != app.key }).take(20)
        // Siri Suggestions learn from when you open each app (last 300 opens, kept on the phone).
        val log = (prefs.getString("launch_log", "").orEmpty().split('\n').filter { it.isNotBlank() } +
            "${System.currentTimeMillis()}|${app.key}").takeLast(300)
        prefs.edit().putString("launch_log", log.joinToString("\n")).apply()
        prefs.edit()
            .putString(KEY_RECENT, list.joinToString("|"))
            .putLong("rt_${app.key}", System.currentTimeMillis())
            .apply()
    }

    // ================================================================ pages

    private inner class PagesAdapter : RecyclerView.Adapter<PageHolder>() {
        override fun getItemCount(): Int = pages.size

        override fun getItemViewType(position: Int): Int = if (pages[position] is Page.Library) 1 else 0

        override fun onCreateViewHolder(parent: android.view.ViewGroup, viewType: Int): PageHolder =
            PageHolder(FrameLayout(parent.context).apply {
                layoutParams = android.view.ViewGroup.LayoutParams(MATCH_PARENT, MATCH_PARENT)
                clipChildren = false
            })

        override fun onBindViewHolder(holder: PageHolder, position: Int) {
            holder.frame.removeAllViews()
            val view = when (val p = pages[position]) {
                is Page.Home -> buildHomePage(p, position)
                Page.Library -> buildLibraryPage()
            }
            holder.frame.addView(view, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        }
    }

    /** The real width the pages get (the window can be narrower than the screen on some phones). */
    private fun gridScreenW(): Int {
        val pw = if (::pager.isInitialized) pager.width else 0
        val rw = if (::root.isInitialized) root.width else 0
        return when { pw > 0 -> pw; rw > 0 -> rw; else -> resources.displayMetrics.widthPixels }
    }
    private fun cellW(): Int = (gridScreenW() - dp(PAGE_PAD) * 2) / cols

    private fun place(col: Int, row: Int, w: Int, h: Int): FrameLayout.LayoutParams {
        val cw = cellW()
        return FrameLayout.LayoutParams(cw * w, dp(CELL_H) * h).apply {
            leftMargin = cw * col
            topMargin = dp(CELL_H) * row
        }
    }

    private fun captureReflowPositions(): Map<String, ScreenPosition> {
        if (!::pager.isInitialized || anim == 0f || entrancePending) return emptyMap()
        val rv = pager.getChildAt(0) as? RecyclerView ?: return emptyMap()
        val found = mutableMapOf<String, ScreenPosition>()
        for (i in 0 until rv.childCount) {
            val holderView = rv.getChildAt(i)
            val index = rv.getChildViewHolder(holderView).bindingAdapterPosition
            if (index == RecyclerView.NO_POSITION) continue
            val frame = (holderView as? FrameLayout)?.getChildAt(0) as? FrameLayout ?: continue
            if (frame.tag != "home-page") continue
            for (n in 0 until frame.childCount) {
                val child = frame.getChildAt(n)
                val key = child.tag as? String ?: continue
                if (!key.startsWith("layout:")) continue
                val loc = IntArray(2)
                child.getLocationOnScreen(loc)
                found[key] = ScreenPosition(index, loc[0], loc[1])
            }
        }
        return found
    }

    private fun animateReflow(view: View, key: String, pageIndex: Int) {
        val old = reflowPositions[key] ?: return
        if (old.page != pageIndex || anim == 0f) return
        val revision = reflowRevision
        view.post {
            if (revision != reflowRevision || !view.isAttachedToWindow) return@post
            val loc = IntArray(2)
            view.getLocationOnScreen(loc)
            val dx = (old.x - loc[0]).toFloat()
            val dy = (old.y - loc[1]).toFloat()
            if (abs(dx) < 1f && abs(dy) < 1f) return@post
            // Slide from the old spot to the new one with a fluid spring (iOS-style reflow).
            Motion.translateTo(view, 0f, 0f, Motion.FLUID, startX = dx, startY = dy)
        }
    }

    private fun buildHomePage(p: Page.Home, pageIndex: Int): View {
        val frame = FrameLayout(this).apply {
            setPadding(dp(PAGE_PAD), dp(6), dp(PAGE_PAD), 0)
            clipChildren = false
            clipToPadding = false
            tag = "home-page"
            setOnLongClickListener {
                if (!editMode) showHomeMenu(it)
                true
            }
            setOnClickListener { if (editMode) exitEditMode() }
        }
        for (w in p.widgets) {
            val built = buildWidget(w, pageIndex)
            val v = if (editMode) withWidgetResizeHandle(built, w, pageIndex) else built
            val key = "layout:widget:${widgetKey(pageIndex, w)}"
            v.tag = key
            frame.addView(v, place(w.col, w.row, w.w, w.h))
            entrance(v, w.col, w.row)
            animateReflow(v, key, pageIndex)
        }
        for ((app, cell) in p.apps) {
            val v = makeAppCell(app, fromDock = false)
            val key = "layout:app:${app.key}"
            v.tag = key
            if (drag?.app?.key == app.key) v.alpha = 0.2f
            frame.addView(v, place(cell % cols, cell / cols, 1, 1))
            entrance(v, cell % cols, cell / cols)
            if (drag?.app?.key != app.key) animateReflow(v, key, pageIndex)
        }
        return frame
    }

    private fun buildLibraryPage(): View {
        // One owner for the side gutters: 16 dp for the header and field; the scrolling content gets 12 dp
        // plus 4 dp of its own padding it may draw into, so card shadows and the press-zoom of the first and
        // last columns are never cut off at the edges.
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(6), dp(12), 0)
            clipChildren = false; clipToPadding = false
        }
        val head = LinearLayout(this).apply {
            setPadding(dp(4), 0, dp(4), 0)
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        head.addView(TextView(this).apply {
            text = settings.libraryTitle.ifBlank { "App Library" }
            setTextColor(Color.WHITE)
            textSize = 30f
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            setShadowLayer(8f, 0f, 1f, 0x80000000.toInt())
        }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        val gear = TextView(this).apply {
            text = "⚙"
            setTextColor(Color.WHITE)
            textSize = 20f
            gravity = Gravity.CENTER
            background = Glass.panel(this@MainActivity, 18f)
            setOnClickListener { openSettings() }
        }
        gear.setOnTouchListener(pressEffect(gear, 0.9f))
        head.addView(gear, LinearLayout.LayoutParams(dp(36), dp(36)))
        col.addView(head, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

        val field = EditText(this).apply {
            hint = "Search App Library"
            setHintTextColor(0x99FFFFFF.toInt())
            setTextColor(Color.WHITE)
            textSize = 16f
            background = Glass.panel(this@MainActivity, 14f)
            setPadding(dp(14), dp(9), dp(14), dp(9))
            setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.ic_search, 0, 0, 0)
            compoundDrawablePadding = dp(8)
            isSingleLine = true
        }
        col.addView(field, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
            topMargin = dp(10); bottomMargin = dp(8); marginStart = dp(4); marginEnd = dp(4)
        })

        // Search results (shown while typing) and the smart folders (shown otherwise).
        val libAdapter = AppListAdapter(false, { a, v -> launch(a, v) }, { a, v -> showAppMenu(a, v) })
        val list = RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(this@MainActivity)
            adapter = libAdapter
            overScrollMode = View.OVER_SCROLL_NEVER
            visibility = View.GONE
            // The last row scrolls fully clear of the page dots / search pill below the page.
            clipToPadding = false; setPadding(dp(4), 0, dp(4), dp(LIBRARY_BOTTOM_DP))
        }
        val categories = android.widget.ScrollView(this).apply {
            overScrollMode = View.OVER_SCROLL_NEVER
            isVerticalScrollBarEnabled = false
            clipToPadding = false; clipChildren = false
            setPadding(dp(4), dp(4), dp(4), dp(LIBRARY_BOTTOM_DP))
        }
        // Keyboard open for the Library search: shrink the scrolling area so results stay reachable.
        libraryIme = { imeH ->
            val extra = maxOf(0, imeH - content.paddingBottom - dp(80))
            categories.setPadding(dp(4), dp(4), dp(4), dp(LIBRARY_BOTTOM_DP) + extra)
            list.setPadding(dp(4), 0, dp(4), dp(LIBRARY_BOTTOM_DP) + extra)
        }
        categories.addView(buildLibraryFolders())
        // List style: every app A–Z instead of the smart folders.
        val asList = settings.libraryStyle == "list"
        if (asList) {
            libAdapter.submit(allApps.sortedBy { it.label.lowercase() })
            list.visibility = View.VISIBLE; categories.visibility = View.GONE
        }
        field.addTextChangedListener(afterTextChanged = { s ->
            val q = s?.toString().orEmpty().trim()
            if (q.isEmpty() && asList) {
                libAdapter.submit(allApps.sortedBy { it.label.lowercase() })
                list.visibility = View.VISIBLE; categories.visibility = View.GONE
            } else if (q.isEmpty()) {
                list.visibility = View.GONE; categories.visibility = View.VISIBLE
            } else {
                libAdapter.submit(allApps.filter { it.label.contains(q, true) }.sortedBy { !it.label.startsWith(q, true) })
                list.visibility = View.VISIBLE; categories.visibility = View.GONE
            }
        })
        val body = FrameLayout(this).apply { clipChildren = false; clipToPadding = false }
        body.addView(categories, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        body.addView(list, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        col.addView(body, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        return col
    }

    // ================================================================ cells & widgets

    private fun roundedOutline(radiusDp: Float? = null) = object : ViewOutlineProvider() {
        override fun getOutline(view: View, outline: Outline) {
            val r = radiusDp?.let { dp(it).toFloat() } ?: (minOf(view.width, view.height) * IconFactory.CORNER)
            outline.setRoundRect(0, 0, view.width, view.height, r)
        }
    }

    private fun label(text: String): TextView = TextView(this).apply {
        this.text = text
        setTextColor(Color.WHITE)
        textSize = settings.labelSize / 10f
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        gravity = Gravity.CENTER
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        setShadowLayer(6f, 0f, 1f, 0x99000000.toInt())
    }

    private fun minusButton(onClick: () -> Unit): TextView = TextView(this).apply {
        text = "−"
        setTextColor(Color.WHITE)
        textSize = 16f
        typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        gravity = Gravity.CENTER
        includeFontPadding = false
        background = Glass.circle(0xF0505055.toInt())
        elevation = dp(3).toFloat()
        setOnClickListener {
            haptic(this, HapticFeedbackConstants.CONTEXT_CLICK)
            onClick()
        }
    }

    /** Generic icon cell: icon + optional badge + optional label, with springy press feedback. */
    private fun makeCell(
        icon: View,
        text: String?,
        badgePackage: String?,
        onClick: (View) -> Unit,
        onLong: ((View) -> Unit)?,
        onRemove: (() -> Unit)? = null
    ): View {
        val cell = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(0, dp(4), 0, 0)
            clipChildren = false
            clipToPadding = false
        }
        val holder = FrameLayout(this).apply { clipChildren = false }
        icon.outlineProvider = roundedOutline()
        icon.clipToOutline = true
        holder.addView(icon, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        if (badgePackage != null && badgesOn() && !editMode) {
            val badge = makeBadge()
            holder.addView(badge, FrameLayout.LayoutParams(WRAP_CONTENT, dp(21), Gravity.TOP or Gravity.END).apply {
                topMargin = -dp(7); marginEnd = -dp(8)
            })
            badgeViews += badgePackage to badge
            applyBadge(badge, NotificationService.counts[badgePackage] ?: 0)
        }
        if (editMode && onRemove != null) {
            holder.addView(minusButton(onRemove), FrameLayout.LayoutParams(dp(22), dp(22), Gravity.TOP or Gravity.START).apply {
                topMargin = -dp(7); marginStart = -dp(7)
            })
        }
        cell.addView(holder, LinearLayout.LayoutParams(dp(iconDp), dp(iconDp)))
        if (text != null && settings.showLabels) {
            cell.addView(label(text), LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
                topMargin = dp(5); leftMargin = dp(2); rightMargin = dp(2)
            })
        }
        if (editMode) {
            startJiggle(holder)
        } else {
            cell.setOnClickListener { onClick(holder) }
            if (onLong != null) cell.setOnLongClickListener { onLong(holder); true }
            cell.setOnTouchListener(pressEffect(holder))
        }
        return cell
    }

    private fun makeAppCell(app: AppInfo, fromDock: Boolean, showLabel: Boolean = true): View {
        val icon = ImageView(this).apply { setImageBitmap(app.icon) }
        val cell = makeCell(
            icon, if (showLabel) app.label else null, if (folderId(app) == null) app.packageName else null,
            { launch(app, it) }, null,
            onRemove = { removeFromHome(app, fromDock) }
        )
        if (editMode) {
            val holder = (cell as LinearLayout).getChildAt(0)
            cell.setOnTouchListener(DragHandler(app, fromDock, holder))
        }
        return cell
    }

    private fun makeBadge(): TextView = TextView(this).apply {
        setTextColor(Color.BLACK)
        textSize = 11.5f
        typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        gravity = Gravity.CENTER
        minWidth = dp(21)
        includeFontPadding = false
        setPadding(dp(6), 0, dp(6), 0)
        background = Glass.pill(0xFFF4F4F4.toInt(), dp(11).toFloat())
        elevation = dp(2).toFloat()
        visibility = View.GONE
    }

    private fun applyBadge(badge: TextView, count: Int) {
        if (count <= 0 || !badgesOn()) {
            badge.visibility = View.GONE
            return
        }
        val wasHidden = badge.visibility != View.VISIBLE
        badge.text = if (count > 999) "999+" else count.toString()
        badge.visibility = View.VISIBLE
        if (wasHidden && badge.isAttachedToWindow && anim > 0f) {
            badge.scaleX = 0f; badge.scaleY = 0f
            badge.animate().scaleX(1f).scaleY(1f).setDuration(dur(380)).setInterpolator(SPRING).start()
        }
    }

    private fun updateBadges() {
        badgeViews.removeAll { !it.second.isAttachedToWindow && it.second.parent == null }
        for ((pkg, view) in badgeViews) applyBadge(view, NotificationService.counts[pkg] ?: 0)
    }

    private fun widgetFrame(
        inner: View,
        text: String,
        onClick: (View) -> Unit,
        onLong: ((View) -> Unit)? = null,
        onRemove: (() -> Unit)? = null,
        /** Oblong: ends fully rounded (a pill / stadium) instead of 22dp corners. */
        pill: Boolean = false
    ): View {
        val inset = ((cellW() - dp(iconDp)) / 2).coerceAtLeast(0)
        val outer = FrameLayout(this).apply { clipChildren = false }
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(inset, dp(4), inset, 0)
            clipChildren = false
        }
        val box = FrameLayout(this).apply {
            // GradientDrawable caps the radius at half the height, so a huge radius = pill ends.
            background = Glass.panel(this@MainActivity, if (pill) 999f else 22f)
            outlineProvider = if (pill) object : android.view.ViewOutlineProvider() {
                override fun getOutline(view: View, outline: android.graphics.Outline) =
                    outline.setRoundRect(0, 0, view.width, view.height, minOf(view.width, view.height) / 2f)
            } else roundedOutline(22f)
            clipToOutline = true
        }
        box.addView(inner, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        box.addView(View(this).apply {
            background = GradientDrawable().apply {
                cornerRadius = dp(if (pill) 999 else 22).toFloat()
                setStroke(maxOf(1, dp(1)), Color.argb(if (settings.glass) 80 else 30, 255, 255, 255))
            }
        }, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        wrap.addView(box, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        val lbl = label(text)
        if (!settings.showLabels) lbl.visibility = View.INVISIBLE
        wrap.addView(lbl, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
            topMargin = dp(5); bottomMargin = dp(9)
        })
        outer.addView(wrap, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        if (editMode) {
            startJiggle(box)
            if (onRemove != null) {
                outer.addView(minusButton(onRemove), FrameLayout.LayoutParams(dp(22), dp(22)).apply {
                    leftMargin = inset - dp(7); topMargin = dp(4) - dp(7)
                })
            }
        } else {
            box.setOnClickListener { onClick(box) }
            if (onLong != null) box.setOnLongClickListener { onLong(box); true }
            box.setOnTouchListener(pressEffect(box, 0.95f))
        }
        return outer
    }

    private data class WidgetResizeBounds(val minW: Int, val minH: Int, val maxW: Int, val maxH: Int)

    /** Built-in widgets can resize on both axes; app widgets follow their provider's resize mode. */
    private fun widgetResizeBounds(w: PlacedWidget): WidgetResizeBounds {
        var maxW = (cols - w.col).coerceAtLeast(w.w)
        var maxH = (rowsPerPage() - w.row).coerceAtLeast(w.h)
        if (w.type == WidgetType.APPWIDGET) {
            val id = w.id.removePrefix("appwidget_").toIntOrNull()
            val info = id?.let { appWidgetManager.getAppWidgetInfo(it) }
                ?: return WidgetResizeBounds(w.w, w.h, w.w, w.h)
            val horizontal = info.resizeMode and AppWidgetProviderInfo.RESIZE_HORIZONTAL != 0
            val vertical = info.resizeMode and AppWidgetProviderInfo.RESIZE_VERTICAL != 0
            val inset = ((cellW() - dp(iconDp)) / 2).coerceAtLeast(0)
            val minWidthPx = (if (info.minResizeWidth > 0) info.minResizeWidth else info.minWidth) + inset * 2
            val minHeightPx = (if (info.minResizeHeight > 0) info.minResizeHeight else info.minHeight) + dp(38)
            val minW = ((minWidthPx + cellW() - 1) / cellW()).coerceIn(1, w.w)
            val minH = ((minHeightPx + dp(CELL_H) - 1) / dp(CELL_H)).coerceIn(1, w.h)
            if (Build.VERSION.SDK_INT >= 31) {
                if (info.maxResizeWidth > 0)
                    maxW = minOf(maxW, ((info.maxResizeWidth + inset * 2) / cellW()).coerceAtLeast(w.w))
                if (info.maxResizeHeight > 0)
                    maxH = minOf(maxH, ((info.maxResizeHeight + dp(38)) / dp(CELL_H)).coerceAtLeast(w.h))
            }
            return WidgetResizeBounds(if (horizontal) minW else w.w, if (vertical) minH else w.h,
                if (horizontal) maxW else w.w, if (vertical) maxH else w.h)
        }
        val (minW, minH) = when (w.type) {
            WidgetType.PHOTO, WidgetType.PHOTO_WIDE, WidgetType.CLOCK_ICON, WidgetType.CALENDAR_ICON -> 1 to 1
            WidgetType.BATTERY -> 1 to 2
            else -> 2 to 2
        }
        return WidgetResizeBounds(minW.coerceAtMost(w.w), minH.coerceAtMost(w.h), maxW, maxH)
    }

    private fun widgetResizeCandidate(page: Int, w: PlacedWidget, width: Int, height: Int): WidgetGrid.Placement? {
        val bounds = widgetResizeBounds(w)
        if (width !in bounds.minW..bounds.maxW || height !in bounds.minH..bounds.maxH) return null
        val occupied = widgetsFor(page).filter { widgetVisible(page, it) && widgetKey(page, it) != widgetKey(page, w) }
            .map { WidgetGrid.Placement(page, it.col, it.row, it.w, it.h) }
        return WidgetGrid.resize(WidgetGrid.Placement(page, w.col, w.row, w.w, w.h),
            width, height, bounds.minW, bounds.minH, cols, rowsPerPage(), occupied)
    }

    private fun saveWidgetSize(page: Int, w: PlacedWidget, width: Int, height: Int) {
        if (widgetResizeCandidate(page, w, width, height) == null) {
            toast("There isn't room for that widget size")
            rebuild()
            return
        }
        if (w.id.startsWith("extra_") || w.id.startsWith("appwidget_")) {
            saveAdditionalWidget(w.copy(w = width, h = height), page)
        } else {
            val positions = widgetPositions()
            positions.put(widgetKey(page, w), JSONObject().put("page", page).put("col", w.col).put("row", w.row)
                .put("w", width).put("h", height))
            prefs.edit().putString("widget_positions", positions.toString()).apply()
        }
        rebuild()
    }

    private fun showWidgetSizeMenu(page: Int, w: PlacedWidget) {
        val bounds = widgetResizeBounds(w)
        val sizes = (bounds.minH..bounds.maxH).flatMap { h ->
            (bounds.minW..bounds.maxW).mapNotNull { width -> widgetResizeCandidate(page, w, width, h) }
        }
        if (sizes.isEmpty()) { toast("There isn't room to resize this widget"); return }
        val labels = sizes.map { "${it.width} × ${it.height}" +
            if (it.width == w.w && it.height == w.h) "  ·  current" else "" }
        AlertDialog.Builder(this, R.style.Theme_Luncher_Dialog).setTitle("Widget size · columns × rows")
            .setItems(labels.toTypedArray()) { _, index ->
                val selected = sizes[index]
                if (selected.width != w.w || selected.height != w.h)
                    saveWidgetSize(page, w, selected.width, selected.height)
            }.setNegativeButton("Cancel", null).show()
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun withWidgetResizeHandle(content: View, w: PlacedWidget, page: Int): View {
        val outer = FrameLayout(this).apply { clipChildren = false; clipToPadding = false }
        outer.addView(content, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        val bounds = widgetResizeBounds(w)
        if (bounds.minW == bounds.maxW && bounds.minH == bounds.maxH) return outer
        val handle = TextView(this).apply {
            text = "↘"
            textSize = 22f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            contentDescription = "Resize widget. Drag the handle or tap for sizes."
            background = Glass.circle(0xF0505055.toInt())
            elevation = dp(6).toFloat()
            setOnClickListener { showWidgetSizeMenu(page, w) }
        }
        outer.addView(handle, FrameLayout.LayoutParams(dp(36), dp(36), Gravity.BOTTOM or Gravity.END).apply {
            bottomMargin = dp(2); marginEnd = dp(2)
        })
        var startX = 0f
        var startY = 0f
        var previewW = w.w
        var previewH = w.h
        var moved = false
        var blocked = false
        val resizeListener = View.OnTouchListener { view, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    cancelHomeHold()
                    view.parent?.requestDisallowInterceptTouchEvent(true)
                    startX = event.rawX; startY = event.rawY
                    previewW = w.w; previewH = w.h; moved = false; blocked = false
                    haptic(view, HapticFeedbackConstants.CONTEXT_CLICK)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - startX
                    val dy = event.rawY - startY
                    if (hypot(dx, dy) > dp(10)) moved = true
                    val width = (w.w + (dx / cellW()).roundToInt()).coerceIn(bounds.minW, bounds.maxW)
                    val height = (w.h + (dy / dp(CELL_H)).roundToInt()).coerceIn(bounds.minH, bounds.maxH)
                    if (widgetResizeCandidate(page, w, width, height) != null) {
                        previewW = width; previewH = height; blocked = false
                        outer.layoutParams = outer.layoutParams.apply { this.width = cellW() * width; this.height = dp(CELL_H) * height }
                    } else blocked = true
                    true
                }
                MotionEvent.ACTION_UP -> {
                    view.parent?.requestDisallowInterceptTouchEvent(false)
                    if (!moved) view.performClick()
                    else if (previewW != w.w || previewH != w.h) saveWidgetSize(page, w, previewW, previewH)
                    else if (blocked) toast("Choose a space without another widget")
                    true
                }
                MotionEvent.ACTION_CANCEL -> {
                    view.parent?.requestDisallowInterceptTouchEvent(false)
                    outer.layoutParams = outer.layoutParams.apply { width = cellW() * w.w; height = dp(CELL_H) * w.h }
                    true
                }
                else -> true
            }
        }
        handle.tag = resizeListener
        handle.setOnTouchListener(resizeListener)
        return outer
    }

    private fun buildWidget(w: PlacedWidget, page: Int): View {
        val remove = { hideWidget(page, w) }
        return when (w.type) {
            WidgetType.CLOCK_ICON ->
                if (w.w == 1 && w.h == 1) makeCell(AnalogClockView(this), "Clock", null,
                    { openIntent(Intent(AlarmClock.ACTION_SHOW_ALARMS), it) }, null, remove)
                else widgetFrame(AnalogClockView(this), "Clock",
                    { openIntent(Intent(AlarmClock.ACTION_SHOW_ALARMS), it) }, null, remove)
            WidgetType.CALENDAR_ICON ->
                if (w.w == 1 && w.h == 1) makeCell(CalendarIconView(this), "Calendar", null,
                    { openCalendar(it) }, null, remove)
                else widgetFrame(CalendarIconView(this), "Calendar", { openCalendar(it) }, null, remove)
            WidgetType.PHOTO ->
                widgetFrame(photoWidget(w.id), "Photo", { v -> photoTapped(w.id, v) }, { v -> showPhotoMenu(w.id, v) }, remove)
            WidgetType.CALENDAR ->
                widgetFrame(calendarWidget(), "Calendar", { openCalendar(it) }, null, remove)
            WidgetType.BATTERY ->
                widgetFrame(batteryWidget(), "Batteries", { openIntent(Intent(Intent.ACTION_POWER_USAGE_SUMMARY), it) }, null, remove)
            WidgetType.MUSIC ->
                widgetFrame(musicWidget(), "Now Playing",
                    { musicTapped(it) }, null, remove,
                    pill = settings.musicOblong && settings.musicStyle == "classic")
            WidgetType.APPWIDGET -> buildAppWidget(w, remove)
            WidgetType.DIGITAL_CLOCK ->
                widgetFrame(MoreWidgets.digitalClock(this, false), "Digital Clock",
                    { openIntent(Intent(AlarmClock.ACTION_SHOW_ALARMS), it) }, null, remove)
            WidgetType.WIDE_CLOCK ->
                widgetFrame(MoreWidgets.digitalClock(this, true), "Wide Clock",
                    { openIntent(Intent(AlarmClock.ACTION_SHOW_ALARMS), it) }, null, remove)
            WidgetType.WORLD_CLOCK ->
                widgetFrame(MoreWidgets.worldClocks(this, WorldClockZones.resolve(prefs.getString("world_zones_${w.id}", null))),
                    "World Clock", { editWorldClock(w.id) }, null, remove)
            WidgetType.DATE_CARD ->
                widgetFrame(MoreWidgets.dateCard(this), "Date", { openCalendar(it) }, null, remove)
            WidgetType.QUOTE ->
                widgetFrame(MoreWidgets.quoteCard(this, prefs.getString("quote_${w.id}", null) ?: "One day at a time."),
                    "Quote", { editQuote(w.id) }, null, remove)
            WidgetType.PHOTO_WIDE ->
                widgetFrame(photoWidget(w.id), "Wide Photo", { v -> photoTapped(w.id, v) }, { v -> showPhotoMenu(w.id, v) }, remove)
            WidgetType.IPOD ->
                widgetFrame(IPodView(this, { currentMusic() }, { currentIslandMedia() }, { openMusicApp() }, { step -> stepVolume(step) }),
                    "iPod", { }, null, remove)
            WidgetType.TIMER ->
                widgetFrame(TimerWidget.create(this), "Timer", { v -> showTimerPicker(v) }, null, remove)
            WidgetType.WEATHER -> {
                InfoData.loadWeather(this); InfoData.refreshWeather(this)
                widgetFrame(InfoViews.todayWeather(this), "Weather", { InfoData.refreshWeather(this, force = true); toast("Updating weather…") }, null, remove)
            }
            WidgetType.STEPS -> {
                InfoData.startSteps(this)
                widgetFrame(FrameLayout(this).apply {
                    setPadding(dp(16), dp(14), dp(16), dp(14))
                    addView(InfoViews.stepsCard(this@MainActivity), FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.CENTER_VERTICAL))
                }, "Steps", { }, null, remove)
            }
            WidgetType.STACK -> {
                // Smart Stack: swipe up/down between date, batteries, timer and clock.
                val stack = SmartStackView(this, listOf(
                    MoreWidgets.dateCard(this), batteryWidget(), TimerWidget.create(this),
                    MoreWidgets.digitalClock(this, false)
                ))
                // Auto Smart Stack (feature 16): shows what matters right now.
                if (settings.ios("smartstack")) stack.smartPick = { cur ->
                    Ios.stackPick(java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY),
                        TimerState.running, batteryLevel, batteryCharging, cur)
                }
                widgetFrame(stack, "Smart Stack", { }, null, remove)
            }
            WidgetType.REMINDERS ->
                widgetFrame(IosWidgets.reminders(this, (w.h * 2 - 1).coerceIn(2, 8), onOpen = { showTasksPanel() }) { addReminder() }, "Reminders", { }, null, remove)
            WidgetType.SCREEN_TIME ->
                widgetFrame(IosWidgets.screenTime(this) { pkg -> allApps.firstOrNull { it.packageName == pkg }?.label }, "Screen Time", { }, null, remove)
            WidgetType.STOCKS ->
                widgetFrame(IosWidgets.stocks(this, Ios.cleanTickers(settings.stockTickers)) { editStocks() }, "Stocks", { editStocks() }, null, remove)
            WidgetType.SHORTCUTS ->
                widgetFrame(IosWidgets.shortcuts(this, settings.shortcutIds) { id, v -> runShortcut(id, v) }, "Shortcuts", { }, null, remove)
            WidgetType.XL -> {
                InfoData.loadWeather(this); InfoData.refreshWeather(this)
                // Extra Large (feature 15): a whole-page dashboard.
                widgetFrame(IosWidgets.extraLarge(this, listOf(
                    InfoViews.todayWeather(this),
                    IosWidgets.reminders(this, 3, onOpen = { showTasksPanel() }) { addReminder() },
                    batteryWidget(),
                    IosWidgets.screenTime(this) { pkg -> allApps.firstOrNull { it.packageName == pkg }?.label }
                )), "Extra Large", { }, null, remove)
            }
        }
    }

    private fun editQuote(id: String) {
        val input = glassField(prefs.getString("quote_$id", null) ?: "One day at a time.").apply {
            isSingleLine = false
            maxLines = 4
            filters = arrayOf(android.text.InputFilter.LengthFilter(140))
            setSelection(text.length)
        }
        AlertDialog.Builder(this, R.style.Theme_Luncher_Dialog).setTitle("Edit quote").setView(wrapField(input))
            .setPositiveButton("Save") { _, _ ->
                val value = input.text.toString().trim().ifEmpty { "One day at a time." }
                prefs.edit().putString("quote_$id", value).apply()
                refreshPages()
            }.setNegativeButton("Cancel", null).show()
    }

    private fun editWorldClock(id: String) {
        val cities = WorldClockZones.choices
        val saved = WorldClockZones.resolve(prefs.getString("world_zones_$id", null))
            .map { it.key }.toSet()
        val selected = BooleanArray(cities.size) { cities[it].key in saved }
        AlertDialog.Builder(this, R.style.Theme_Luncher_Dialog).setTitle("Choose up to four cities")
            .setMultiChoiceItems(cities.map { it.label }.toTypedArray(), selected) { dialog, which, checked ->
                selected[which] = checked
                if (checked && selected.count { it } > 4) {
                    selected[which] = false
                    (dialog as AlertDialog).listView.setItemChecked(which, false)
                    toast("Choose up to four cities")
                } else if (!checked && selected.none { it }) {
                    selected[which] = true
                    (dialog as AlertDialog).listView.setItemChecked(which, true)
                    toast("Choose at least one city")
                }
            }
            .setPositiveButton("Save") { _, _ ->
                val ids = cities.filterIndexed { index, _ -> selected[index] }.joinToString("|") { it.key }
                prefs.edit().putString("world_zones_$id", ids).apply()
                refreshPages()
            }.setNegativeButton("Cancel", null).show()
    }

    private fun buildAppWidget(w: PlacedWidget, remove: () -> Unit): View {
        val id = w.id.removePrefix("appwidget_").toIntOrNull()
        val info = id?.let { appWidgetManager.getAppWidgetInfo(it) }
        if (id == null || info == null) {
            return widgetFrame(TextView(this).apply {
                text = "Widget unavailable"
                gravity = Gravity.CENTER
                setTextColor(Color.WHITE)
            }, "Widget", {}, null, remove)
        }
        val hostView = runCatching { appWidgetHost.createView(this, id, info) }.getOrElse {
            return widgetFrame(TextView(this).apply {
                text = "Widget unavailable"
                gravity = Gravity.CENTER
                setTextColor(Color.WHITE)
            }, "Widget", {}, null, remove)
        }
        val inset = ((cellW() - dp(iconDp)) / 2).coerceAtLeast(0)
        val density = resources.displayMetrics.density
        val widthDp = ((cellW() * w.w - inset * 2) / density).roundToInt().coerceAtLeast(1)
        val heightDp = ((dp(CELL_H) * w.h - dp(38)) / density).roundToInt().coerceAtLeast(1)
        runCatching { hostView.updateAppWidgetSize(null, widthDp, heightDp, widthDp, heightDp) }
        val name = runCatching { info.loadLabel(packageManager) }.getOrDefault("Widget")
        return widgetFrame(hostView, name, {}, null, remove)
    }

    private fun photoWidget(id: String): View {
        val frame = FrameLayout(this)
        // Spatial Scene: the photo tilts in 3D with the phone (like iOS spatial photos).
        val img = SpatialImageView(this).apply {
            spatial = prefs.getBoolean("photo_spatial_$id", true) && anim > 0f
            depth = 0.9f
        }
        if (prefs.getBoolean("photo_bw_$id", true)) img.filter = IconFactory.grayscale()
        val hint = TextView(this).apply {
            text = "+\nAdd Photo"
            setTextColor(0xCCFFFFFF.toInt())
            textSize = 14f
            gravity = Gravity.CENTER
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }
        frame.addView(img, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        frame.addView(hint, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))

        val cached = photoCache[id]
        val uri = prefs.getString("photo_$id", null)
        if (cached != null) {
            img.bitmap = cached; hint.visibility = View.GONE
        } else if (uri != null) {
            hint.visibility = View.GONE
            io.execute {
                val bmp = decodeSampled(Uri.parse(uri), dp(360))
                mainHandler.post {
                    if (bmp != null) {
                        photoCache[id] = bmp
                        if (::landscape.isInitialized && landscape.isShowing) landscape.refresh()
                        img.alpha = 0f
                        img.bitmap = bmp
                        img.animate().alpha(1f).setDuration(dur(300)).setInterpolator(EASE).start()
                    } else {
                        hint.visibility = View.VISIBLE
                    }
                }
            }
        }
        return frame
    }

    private fun calendarWidget(): View {
        val today = LocalDate.now()
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(10), dp(12), dp(10))
        }
        val left = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
        }
        left.addView(TextView(this).apply {
            text = today.dayOfMonth.toString()
            setTextColor(Color.WHITE)
            textSize = 52f
            typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
            gravity = Gravity.CENTER
            includeFontPadding = false
        })
        left.addView(TextView(this).apply {
            text = String.format(
                Locale.getDefault(), "%d/%02d %s", today.year, today.monthValue,
                today.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault())
            )
            setTextColor(0xE6FFFFFF.toInt())
            textSize = 12f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            gravity = Gravity.CENTER
            setPadding(0, dp(6), 0, 0)
        })
        row.addView(left, LinearLayout.LayoutParams(0, MATCH_PARENT, 0.9f))

        val right = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        right.addView(TextView(this).apply {
            text = today.month.getDisplayName(TextStyle.FULL, Locale.getDefault())
            setTextColor(Color.WHITE)
            textSize = 15f
            typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD_ITALIC)
            gravity = Gravity.CENTER
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

        val grid = GridLayout(this).apply { columnCount = 7 }
        val heads = listOf("M", "T", "W", "T", "F", "S", "S")
        val first = today.withDayOfMonth(1)
        val lead = first.dayOfWeek.value - 1
        val days = today.lengthOfMonth()
        val rowsNeeded = (lead + days + 6) / 7
        val cells = heads.map { it to 0 } +
            (0 until rowsNeeded * 7).map { i ->
                val d = i - lead + 1
                (if (d in 1..days) d.toString() else "") to (if (d == today.dayOfMonth) 2 else 1)
            }
        val accent = if (settings.tint == Color.WHITE) Color.WHITE else settings.tint
        for ((txt, kind) in cells) {
            val tv = TextView(this).apply {
                text = txt
                textSize = 9f
                gravity = Gravity.CENTER
                includeFontPadding = false
                typeface = Typeface.create(Typeface.SERIF, if (kind == 0) Typeface.BOLD else Typeface.NORMAL)
                when (kind) {
                    0 -> setTextColor(0xB3FFFFFF.toInt())
                    2 -> {
                        setTextColor(if (accent == Color.WHITE) Color.BLACK else Color.WHITE)
                        background = Glass.circle(accent)
                    }
                    else -> setTextColor(0xE6FFFFFF.toInt())
                }
            }
            val lp = GridLayout.LayoutParams(
                GridLayout.spec(GridLayout.UNDEFINED, 1f),
                GridLayout.spec(GridLayout.UNDEFINED, 1f)
            ).apply { width = 0; height = 0; setMargins(dp(1), dp(1), dp(1), dp(1)) }
            grid.addView(tv, lp)
        }
        right.addView(grid, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f).apply { topMargin = dp(4) })
        row.addView(right, LinearLayout.LayoutParams(0, MATCH_PARENT, 1.4f))
        return row
    }

    private fun batteryWidget(): View {
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(12))
        }
        val ring = BatteryRingView(this).apply {
            level = batteryLevel
            charging = batteryCharging
        }
        col.addView(ring, LinearLayout.LayoutParams(dp(58), dp(58)))
        col.addView(Space(this), LinearLayout.LayoutParams(0, 0, 1f))
        val pct = TextView(this).apply {
            text = "$batteryLevel%"
            setTextColor(Color.WHITE)
            textSize = 40f
            typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
            includeFontPadding = false
        }
        col.addView(pct, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
        batteryRing = ring
        batteryText = pct
        return col
    }

    private fun roundIconButton(res: Int, sizeDp: Int, filled: Boolean, onClick: () -> Unit): ImageView =
        ImageView(this).apply {
            setImageResource(res)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            val pad = dp(sizeDp / 4)
            setPadding(pad, pad, pad, pad)
            if (filled) {
                background = Glass.circle(Color.WHITE)
                setColorFilter(Color.BLACK)
            } else {
                setColorFilter(0xF2FFFFFF.toInt())
            }
            setOnClickListener { haptic(this, HapticFeedbackConstants.CONTEXT_CLICK); onClick() }
            setOnTouchListener(pressEffect(this, 0.82f))
        }

    // ================================================================ Now Playing styles
    private var vinylSpin: android.animation.ObjectAnimator? = null
    private var playerFrame: FrameLayout? = null
    private var playerStyleNow: PlayerStyles.Style? = null
    private var playerLyrics: LyricsView? = null
    private var playerBlur: ImageView? = null
    private var lastBlurArt: android.graphics.Bitmap? = null
    private var playerFg: ((Int) -> Unit)? = null
    private var lastArtForTone: android.graphics.Bitmap? = null
    private val lyricsTicker = object : Runnable {
        override fun run() {
            updateLyricsLine()
            if (playerLyrics != null) mainHandler.postDelayed(this, 200)
        }
    }

    /** Current song position, counting time since the music app last reported it. */
    private fun songPosition(): Long {
        val st = mediaController?.playbackState ?: return 0
        if (st.state != PlaybackState.STATE_PLAYING) return st.position
        val since = android.os.SystemClock.elapsedRealtime() - st.lastPositionUpdateTime
        return st.position + (since * st.playbackSpeed).toLong()
    }

    private fun updateLyricsLine() {
        val tv = playerLyrics ?: return
        if (!Lyrics.enabled) return
        // Showing the last song (music app closed): no live position, so no lyrics until you press play.
        if (mediaController?.metadata == null) { tv.clear(""); return }
        val v = musicViews ?: return
        val title = v.title.text.toString(); val artist = v.artist.text.toString()
        if (title.isBlank() || v.body.visibility != View.VISIBLE) { tv.clear(); return }
        val song = Lyrics.cached(title, artist)
        if (song == null) {
            val dur = mediaController?.metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L
            Lyrics.fetch(title, artist, dur) { }
            tv.clear("♪")
            return
        }
        tv.show(song, songPosition())
    }

    /** Album tone: the background takes the album art's average colour. */
    private fun applyPlayerTone(art: android.graphics.Bitmap?) {
        val st = playerStyleNow ?: return
        if (art !== lastBlurArt) { lastBlurArt = art; playerBlur?.takeIf { it.visibility == View.VISIBLE }?.setImageBitmap(blurredArt(art)) }
        val f = playerFrame ?: return
        if (st.tone != "album" || art === lastArtForTone) return
        lastArtForTone = art
        val c = art?.let { runCatching { android.graphics.Bitmap.createScaledBitmap(it, 1, 1, true).getPixel(0, 0) }.getOrNull() } ?: 0xFF3A3A3C.toInt()
        val dark = IconFactory.blend(c, Color.BLACK, 0.35f)
        val lum = (Color.red(dark) * 0.3 + Color.green(dark) * 0.59 + Color.blue(dark) * 0.11)
        val bgD = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(IconFactory.blend(c, Color.WHITE, 0.08f), dark)).apply {
            cornerRadius = dp(22).toFloat() }
        if (st.art == "poster") (f.getChildAt(2) as? View)?.background = GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP,
            intArrayOf((dark and 0x00FFFFFF) or 0xE6000000.toInt(), 0x22000000)).apply { cornerRadius = dp(22).toFloat() }
        else f.background = bgD
        playerFg?.invoke(if (lum > 165) 0xFF1C1C1E.toInt() else Color.WHITE)
    }

    /** Builds the Now Playing widget in the chosen style (everything but "Classic"). */
    private fun styledPlayer(st: PlayerStyles.Style): View {
        vinylSpin?.cancel(); vinylSpin = null
        lastArtForTone = null
        val light = st.tone == "light"
        var fg = if (light) 0xFF1C1C1E.toInt() else Color.WHITE
        val frame = FrameLayout(this).apply {
            background = when (st.tone) {
                "light" -> GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0xFFF7F7FA.toInt(), 0xFFDCDCE2.toInt()))
                "glass" -> null
                "accent" -> GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(
                    IconFactory.blend(ThemeEngine.accent, Color.WHITE, 0.1f), IconFactory.blend(ThemeEngine.accent, Color.BLACK, 0.45f)))
                "album" -> GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0xFF5A5A60.toInt(), 0xFF2C2C2E.toInt()))
                else -> GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0xFF6E6E73.toInt(), 0xFF2C2C2E.toInt()))
            }?.apply { (this as GradientDrawable).cornerRadius = dp(22).toFloat() }
        }
        // Poster: the album art fills the widget behind a soft shade.
        val bg = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            visibility = if (st.art == "poster") View.VISIBLE else View.GONE
            if (st.art == "poster") { outlineProvider = roundedOutline(22f); clipToOutline = true }
        }
        frame.addView(bg, if (st.art == "poster") FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT) else FrameLayout.LayoutParams(1, 1))
        // Spotify / ArchiveTune look: a soft blurred copy of the album art glowing behind the player.
        val blurLayer = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP; alpha = if (st.tone == "glass") 0.75f else 0.45f
            outlineProvider = roundedOutline(22f); clipToOutline = true
            visibility = if (st.art != "poster" && st.tone != "light") View.VISIBLE else View.GONE
        }
        frame.addView(blurLayer, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        playerBlur = blurLayer
        frame.addView(View(this).apply {
            visibility = if (st.art == "poster") View.VISIBLE else View.GONE
            background = GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP,
                if (light) intArrayOf(0xF2FFFFFF.toInt(), 0x66FFFFFF) else intArrayOf(0xF0000000.toInt(), 0x33000000)).apply { cornerRadius = dp(22).toFloat() }
        }, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))

        val body = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(14), dp(10), dp(14), dp(10))
        }
        // The art
        val art = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            outlineProvider = if (st.art == "square") roundedOutline(14f) else object : android.view.ViewOutlineProvider() {
                override fun getOutline(view: View, outline: android.graphics.Outline) = outline.setOval(0, 0, view.width, view.height)
            }
            clipToOutline = true
            setImageResource(R.drawable.ic_music); setColorFilter(0xB3FFFFFF.toInt())
        }
        val artHolder: View? = when (st.art) {
            "vinyl" -> {
                val rec = FrameLayout(this)
                val disc = FrameLayout(this).apply {
                    background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0xFF111111.toInt()); setStroke(dp(2), 0xFF2A2A2A.toInt()) }
                    elevation = dp(6).toFloat()
                }
                // Grooves
                disc.addView(View(this).apply { background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0); setStroke(dp(1), 0x22FFFFFF) } },
                    FrameLayout.LayoutParams(dp(78), dp(78), Gravity.CENTER))
                disc.addView(art, FrameLayout.LayoutParams(dp(50), dp(50), Gravity.CENTER))
                rec.addView(disc, FrameLayout.LayoutParams(dp(92), dp(92), Gravity.CENTER))
                // Tone arm resting on the edge of the record
                rec.addView(View(this).apply {
                    background = GradientDrawable().apply { cornerRadius = dp(2).toFloat(); setColor(if (light) 0xFF8E8E93.toInt() else 0xFFD1D1D6.toInt()) }
                    pivotX = dp(2).toFloat(); pivotY = 0f; rotation = 28f; elevation = dp(8).toFloat()
                }, FrameLayout.LayoutParams(dp(4), dp(56), Gravity.TOP or Gravity.END).apply { topMargin = dp(9); marginEnd = dp(9) })
                rec.addView(View(this).apply {
                    background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(if (light) 0xFFC7C7CC.toInt() else 0xFF8E8E93.toInt()) }
                    elevation = dp(9).toFloat()
                }, FrameLayout.LayoutParams(dp(16), dp(16), Gravity.TOP or Gravity.END).apply { topMargin = dp(2); marginEnd = dp(2) })
                vinylSpin = android.animation.ObjectAnimator.ofFloat(disc, View.ROTATION, 0f, 360f).apply {
                    duration = 6000; repeatCount = android.animation.ValueAnimator.INFINITE; interpolator = android.view.animation.LinearInterpolator()
                }
                rec.layoutParams = LinearLayout.LayoutParams(dp(104), dp(104)); rec
            }
            "square" -> art.apply { elevation = dp(6).toFloat(); layoutParams = LinearLayout.LayoutParams(dp(88), dp(88)) }
            "round" -> {
                val r = FrameLayout(this).apply { background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor((fg and 0x00FFFFFF) or 0x22000000) } }
                r.addView(art, FrameLayout.LayoutParams(dp(80), dp(80), Gravity.CENTER))
                vinylSpin = android.animation.ObjectAnimator.ofFloat(art, View.ROTATION, 0f, 360f).apply {
                    duration = 12000; repeatCount = android.animation.ValueAnimator.INFINITE; interpolator = android.view.animation.LinearInterpolator()
                }
                r.layoutParams = LinearLayout.LayoutParams(dp(92), dp(92)); r
            }
            else -> null
        }
        // Words, buttons and lyrics
        val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val source = TextView(this).apply { textSize = 11f; maxLines = 1 }
        val title = TextView(this).apply {
            textSize = 16f; typeface = Typeface.create("sans-serif-medium", Typeface.BOLD); maxLines = 1; ellipsize = TextUtils.TruncateAt.END
        }
        val artist = TextView(this).apply { textSize = 13f; maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
        texts.addView(source); texts.addView(title); texts.addView(artist)
        val controls = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val ctlViews = ArrayList<ImageView>()
        fun ctl(res: Int, onClick: () -> Unit) = ImageView(this).apply {
            setImageResource(res); scaleType = ImageView.ScaleType.CENTER_INSIDE
            setOnClickListener {
                haptic(this, HapticFeedbackConstants.CLOCK_TICK); SoundFX.play(this@MainActivity, "tick")
                scaleX = 0.8f; scaleY = 0.8f; Motion.scaleTo(this, 1f, Motion.BOUNCY); onClick()
            }
        }.also { ctlViews += it }
        controls.addView(ctl(R.drawable.ic_prev) { mediaController?.transportControls?.skipToPrevious() ?: mediaKey(KeyEvent.KEYCODE_MEDIA_PREVIOUS) },
            LinearLayout.LayoutParams(dp(32), dp(32)))
        val play = ctl(R.drawable.ic_play) { togglePlay() }
        controls.addView(play, LinearLayout.LayoutParams(dp(36), dp(36)).apply { marginStart = dp(10); marginEnd = dp(10) })
        controls.addView(ctl(R.drawable.ic_next) { mediaController?.transportControls?.skipToNext() ?: mediaKey(KeyEvent.KEYCODE_MEDIA_NEXT) },
            LinearLayout.LayoutParams(dp(32), dp(32)))
        texts.addView(controls, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = dp(4) })
        val lyrics = LyricsView(this).apply { visibility = if (Lyrics.enabled) View.VISIBLE else View.GONE }
        texts.addView(lyrics, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(4) })
        // With lyrics on, the app name makes room for them (it's still on the island).
        if (Lyrics.enabled) source.visibility = View.GONE

        val textsLp = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)
        if (artHolder == null) { body.addView(texts, textsLp) }
        else if (st.artRight) { body.addView(texts, textsLp.apply { marginEnd = dp(12) }); body.addView(artHolder) }
        else { body.addView(artHolder); body.addView(texts, textsLp.apply { marginStart = dp(12) }) }
        frame.addView(body, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        val hint = TextView(this).apply { textSize = 14f; gravity = Gravity.CENTER; typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL) }
        frame.addView(hint, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))

        // Colours that follow the background (light text on dark, dark text on light).
        val paint: (Int) -> Unit = { c ->
            fg = c
            title.setTextColor(c); hint.setTextColor(c)
            artist.setTextColor((c and 0x00FFFFFF) or 0xA6000000.toInt())
            source.setTextColor((c and 0x00FFFFFF) or 0x80000000.toInt())
            lyrics.color = c
            for (b in ctlViews) {
                b.setColorFilter(c)
                b.background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor((c and 0x00FFFFFF) or 0x1F000000) }
            }
        }
        paint(fg)
        playerFg = paint
        playerFrame = frame; playerStyleNow = st; playerLyrics = lyrics
        musicViews = MusicViews(art, bg, title, artist, source, play, hint, body)
        updateMusic()
        mainHandler.removeCallbacks(lyricsTicker); mainHandler.post(lyricsTicker)
        return frame
    }

    private fun musicWidget(): View {
        vinylSpin?.cancel(); vinylSpin = null
        playerFrame = null; playerStyleNow = null; playerLyrics = null; playerFg = null; playerBlur = null; lastBlurArt = null
        val st = PlayerStyles.playerStyle(settings.musicStyle)
        if (st.art != "classic") return styledPlayer(st)
        val frame = FrameLayout(this)
        val bg = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            alpha = 0.32f
            colorFilter = IconFactory.grayscale(0.9f)
        }
        frame.addView(bg, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))

        val oblong = settings.musicOblong
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            // Oblong: keep everything clear of the round ends.
            if (oblong) setPadding(dp(30), dp(16), dp(30), dp(14)) else setPadding(dp(14), dp(14), dp(14), dp(12))
        }
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val art = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            outlineProvider = if (oblong) object : android.view.ViewOutlineProvider() {
                override fun getOutline(view: View, outline: android.graphics.Outline) = outline.setOval(0, 0, view.width, view.height)
            } else roundedOutline(10f)
            clipToOutline = true
            background = Glass.panel(this@MainActivity, if (oblong) 999f else 10f)
            setImageResource(R.drawable.ic_music)
            setColorFilter(0xB3FFFFFF.toInt())
        }
        top.addView(art, LinearLayout.LayoutParams(dp(58), dp(58)))
        val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val title = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 15f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        val artist = TextView(this).apply {
            setTextColor(0xB3FFFFFF.toInt())
            textSize = 13f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        texts.addView(title)
        texts.addView(artist)
        top.addView(texts, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginStart = dp(12) })
        val play = roundIconButton(R.drawable.ic_play, 44, true) { togglePlay() }
        top.addView(play, LinearLayout.LayoutParams(dp(44), dp(44)))
        body.addView(top, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        body.addView(Space(this), LinearLayout.LayoutParams(0, 0, 1f))

        val controls = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        controls.addView(roundIconButton(R.drawable.ic_prev, 36, false) {
            mediaController?.transportControls?.skipToPrevious() ?: mediaKey(KeyEvent.KEYCODE_MEDIA_PREVIOUS)
        }, LinearLayout.LayoutParams(dp(36), dp(36)))
        controls.addView(roundIconButton(R.drawable.ic_next, 36, false) {
            mediaController?.transportControls?.skipToNext() ?: mediaKey(KeyEvent.KEYCODE_MEDIA_NEXT)
        }, LinearLayout.LayoutParams(dp(36), dp(36)).apply { marginStart = dp(10) })
        val source = TextView(this).apply {
            setTextColor(0x99FFFFFF.toInt())
            textSize = 12f
            gravity = Gravity.END
            maxLines = 1
        }
        controls.addView(source, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        body.addView(controls, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        frame.addView(body, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))

        val hint = TextView(this).apply {
            setTextColor(0xD9FFFFFF.toInt())
            textSize = 14f
            gravity = Gravity.CENTER
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setCompoundDrawablesRelativeWithIntrinsicBounds(0, R.drawable.ic_music, 0, 0)
            compoundDrawablePadding = dp(6)
        }
        frame.addView(hint, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))

        musicViews = MusicViews(art, bg, title, artist, source, play, hint, body)
        updateMusic()
        return frame
    }

    /** Resize around the centre while keeping the dock's height and page geometry unchanged. */
    private fun resizeDock(target: Int) {
        if (target == dockTargetWidth) return
        dockTargetWidth = target
        dockWidthAnimator?.cancel()
        dockWidthAnimator = null
        val lp = dockRow.layoutParams as FrameLayout.LayoutParams
        val current = if (lp.width > 0) lp.width else dockRow.width
        if (!dockRow.isLaidOut || current <= 0 || anim <= 0f) {
            dockWidthSpring?.cancel()
            lp.width = target
            dockRow.layoutParams = lp
            return
        }
        // Spring the width so the glass pill stretches and settles like iOS.
        dockWidthSpring?.cancel()
        val holder = androidx.dynamicanimation.animation.FloatValueHolder(current.toFloat())
        dockWidthSpring = androidx.dynamicanimation.animation.SpringAnimation(holder).apply {
            spring = androidx.dynamicanimation.animation.SpringForce(target.toFloat()).apply {
                stiffness = (Motion.FLUID.stiffness / (anim * anim)).coerceIn(30f, 10000f)
                dampingRatio = 0.78f
            }
            setMinimumVisibleChange(1f)
            addUpdateListener { _, value, _ ->
                val params = dockRow.layoutParams as FrameLayout.LayoutParams
                params.width = value.toInt()
                dockRow.layoutParams = params
            }
            start()
        }
    }

    private fun buildDock(dock: List<AppInfo>) {
        val keys = dock.map { it.key }
        val animateItems = dockRow.isLaidOut && anim > 0f && keys != displayedDockKeys
        val oldCenters = mutableMapOf<String, Int>()
        if (animateItems) {
            for (i in 0 until dockRow.childCount) {
                val child = dockRow.getChildAt(i)
                val key = child.tag as? String ?: continue
                val loc = IntArray(2)
                child.getLocationOnScreen(loc)
                oldCenters[key] = loc[0] + child.width / 2
            }
        }
        displayedDockKeys = keys
        val available = ((if (content.width > 0) content.width else resources.displayMetrics.widthPixels) -
            dp(20)).coerceAtLeast(1)
        val slot = if (dock.isEmpty()) 0 else minOf(dp(iconDp + 12),
            ((available - dp(16)) / dock.size).coerceAtLeast(1))
        val target = if (dock.isEmpty()) minOf(dp(230), available) else minOf(available, dp(16) + slot * dock.size)
        val dockIcon = if (dock.isEmpty()) dp(iconDp) else minOf(dp(iconDp * settings.dockIconPct / 100), (slot - dp(4)).coerceAtLeast(1))
        dockRow.minimumHeight = dp(iconDp + 26)
        dockRow.removeAllViews()
        if (dock.isEmpty()) {
            dockRow.addView(TextView(this).apply {
                text = if (editMode) "Drag apps here" else "Long-press an app → Add to Dock"
                setTextColor(0xB3FFFFFF.toInt())
                gravity = Gravity.CENTER
                textSize = 13f
            }, LinearLayout.LayoutParams(MATCH_PARENT, dp(iconDp)))
            resizeDock(target)
            return
        }
        for (app in dock) {
            val cell = makeAppCell(app, fromDock = true, showLabel = false)
            (cell as LinearLayout).apply {
                setPadding(0, 0, 0, 0)
                tag = app.key
                contentDescription = app.label
                val icon = getChildAt(0)
                val iconParams = icon.layoutParams as LinearLayout.LayoutParams
                iconParams.width = dockIcon
                iconParams.height = dockIcon
                icon.layoutParams = iconParams
            }
            dockRow.addView(cell, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            if (animateItems) {
                val oldCenter = oldCenters[app.key]
                if (oldCenter == null) {
                    cell.alpha = 0f
                    cell.scaleX = 0.8f
                    cell.scaleY = 0.8f
                    cell.doOnLayout {
                        if (cell.isAttachedToWindow) {
                            Motion.scaleTo(cell, 1f, Motion.BOUNCY)
                            Motion.alphaTo(cell, 1f, Motion.CALM)
                        }
                    }
                } else {
                    cell.doOnLayout {
                        if (cell.isAttachedToWindow) {
                            val loc = IntArray(2)
                            cell.getLocationOnScreen(loc)
                            val dx = (oldCenter - loc[0] - cell.width / 2).toFloat()
                            Motion.spring(cell, androidx.dynamicanimation.animation.DynamicAnimation.TRANSLATION_X,
                                0f, Motion.FLUID, start = dx)
                        }
                    }
                }
            }
        }
        resizeDock(target)
    }

    // ================================================================ edit mode & drag

    private fun enterEditMode(refresh: Boolean = true) {
        if (editMode) return
        if (menuLayer != null) dismissMenu(immediate = true)
        if (searchOverlay.visibility == View.VISIBLE) closeSearch(false)
        editMode = true
        pager.isUserInputEnabled = true   // a Focus page lock never stops you arranging pages
        haptic(root)
        mainHandler.removeCallbacks(showSearchPill)
        searchPill.animate().cancel()
        dots.animate().cancel()
        searchPill.visibility = View.GONE
        dots.visibility = View.GONE
        editBar.visibility = View.VISIBLE
        editBar.alpha = 0f
        editBar.animate().alpha(1f).setDuration(dur(200)).start()
        if (refresh) {
            refreshPages()
            buildDock(dockApps())
        }
    }

    private fun exitEditMode() {
        if (!editMode) return
        editMode = false
        editBar.animate().cancel()
        editBar.visibility = View.GONE
        searchPill.visibility = View.VISIBLE
        dots.visibility = View.VISIBLE
        setPillMode(wantSearch = true)
        refreshPages()
        buildDock(dockApps())
        applyFocusLock()
    }

    private fun removeFromHome(app: AppInfo, fromDock: Boolean) {
        if (folderId(app) != null) {
            ungroupFolder(app)
            return
        }
        if (fromDock) {
            setDock(dockKeys() - app.key)
            return
        }
        settings.hiddenApps = settings.hiddenApps + app.key
        toast("${app.label} is still in the App Library")
        rebuild()
    }

    private fun hideWidget(page: Int, w: PlacedWidget) {
        if (w.id.startsWith("extra_") || w.id.startsWith("appwidget_")) {
            val json = additionalWidgetData()
            json.remove(w.id)
            prefs.edit().putString("additional_widgets", json.toString()).apply()
            if (w.type == WidgetType.APPWIDGET) {
                w.id.removePrefix("appwidget_").toIntOrNull()?.let { id ->
                    // Another saved theme still shows this widget: keep its binding (it comes back with that theme).
                    Thread { ThemeStore.saveActive(this); val keep = ThemeStore.widgetReferenced(this, id)
                        if (!keep) runOnUiThread { runCatching { appWidgetHost.deleteAppWidgetId(id) } } }.start()
                }
            } else if (w.type == WidgetType.PHOTO || w.type == WidgetType.PHOTO_WIDE) {
                prefs.edit().remove("photo_${w.id}").remove("photo_bw_${w.id}").apply()
                photoCache.remove(w.id)
            } else if (w.type == WidgetType.QUOTE) {
                prefs.edit().remove("quote_${w.id}").apply()
            } else if (w.type == WidgetType.WORLD_CLOCK) {
                prefs.edit().remove("world_zones_${w.id}").apply()
            }
            rebuild()
            return
        }
        settings.hiddenWidgets = settings.hiddenWidgets + widgetKey(page, w)
        rebuild()
    }

    private fun showRestoreWidgetsMenu(anchor: View) = showWidgetGallery()

    /** Cell size (columns x rows) a built-in widget uses when added. */
    private fun builtInSize(type: WidgetType): Pair<Int, Int> {
        val width = when (type) {
            WidgetType.CLOCK_ICON, WidgetType.CALENDAR_ICON -> 1
            WidgetType.CALENDAR, WidgetType.MUSIC, WidgetType.PHOTO_WIDE,
            WidgetType.WIDE_CLOCK, WidgetType.WORLD_CLOCK, WidgetType.WEATHER, WidgetType.STEPS,
            WidgetType.XL, WidgetType.SHORTCUTS, WidgetType.STOCKS -> cols
            else -> (cols / 2).coerceAtLeast(1)
        }
        val height = when (type) {
            WidgetType.CLOCK_ICON, WidgetType.CALENDAR_ICON -> 1
            WidgetType.IPOD -> 3
            WidgetType.XL -> Ios.xlSize(cols, rowsPerPage()).second
            WidgetType.SHORTCUTS -> (Ios.shortcutGrid(settings.shortcutIds.size).second).coerceIn(1, 4)
            else -> 2
        }
        return width to height
    }

    /**
     * iOS-style widget gallery: a sheet slides up with a live preview of every widget,
     * its name and size, and an Add Widget button. Search filters the list.
     */
    private fun showWidgetGallery() {
        if (menuLayer != null) dismissMenu(immediate = true)
        val gallery = listOf(
            Triple(WidgetType.PHOTO, "Photo", "A photo you pick, with an optional 3D depth effect"),
            Triple(WidgetType.PHOTO_WIDE, "Wide Photo", "A panoramic photo across the screen"),
            Triple(WidgetType.CLOCK_ICON, "Clock", "Analog clock, small"),
            Triple(WidgetType.DIGITAL_CLOCK, "Digital Clock", "Big time and date"),
            Triple(WidgetType.WIDE_CLOCK, "Wide Digital Clock", "Time, date and day across the screen"),
            Triple(WidgetType.WORLD_CLOCK, "World Clock", "Times in the cities you choose"),
            Triple(WidgetType.CALENDAR_ICON, "Calendar Icon", "Today's date, small"),
            Triple(WidgetType.CALENDAR, "Calendar", "The month with today highlighted"),
            Triple(WidgetType.DATE_CARD, "Date Card", "Day and date at a glance"),
            Triple(WidgetType.QUOTE, "Quote", "Your own words on the Home Screen"),
            Triple(WidgetType.BATTERY, "Batteries", "Phone and headphone battery levels"),
            Triple(WidgetType.MUSIC, "Now Playing", "What's playing, with controls"),
            Triple(WidgetType.STACK, "Smart Stack", "Swipe up and down between widgets"),
            Triple(WidgetType.TIMER, "Timer", "Start a timer; it counts down live in the island"),
            Triple(WidgetType.IPOD, "iPod", "Classic click wheel: spin for volume, tap to play, skip and open music"),
            Triple(WidgetType.WEATHER, "Weather", "Today's temperature, high/low and the next two days"),
            Triple(WidgetType.STEPS, "Steps", "Today's steps and calories with your last 7 days")
        ) + listOfNotNull(
            Triple(WidgetType.XL, "Extra Large", "A whole page: clock, weather, reminders, battery and screen time").takeIf { settings.ios("xlwidget") },
            Triple(WidgetType.REMINDERS, "Reminders", "Tick things off right on the Home Screen").takeIf { settings.ios("interactive") },
            Triple(WidgetType.SCREEN_TIME, "Screen Time", "Today's phone time and your top apps").takeIf { settings.ios("screentime") },
            Triple(WidgetType.STOCKS, "Stocks", "Live prices for the stocks you pick").takeIf { settings.ios("stocks") },
            Triple(WidgetType.SHORTCUTS, "Shortcuts", "Up to 16 buttons: torch, timer, camera, Focus…").takeIf { settings.ios("shortcuts") }
        )
        val layer = FrameLayout(this).apply { setBackgroundColor(Color.argb(110, 0, 0, 0)); isClickable = true }
        val sheet = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            isClickable = true
            background = GradientDrawable().apply {
                cornerRadii = floatArrayOf(dp(34).toFloat(), dp(34).toFloat(), dp(34).toFloat(), dp(34).toFloat(), 0f, 0f, 0f, 0f)
                setColor(0xF51C1C1E.toInt())
            }
            setPadding(0, dp(10), 0, 0)
        }
        var closed = false
        fun close() {
            if (closed) return
            closed = true
            animateBlur(0f, dur(220))
            sheet.animate().translationY(sheet.height.toFloat()).setDuration(dur(260)).setInterpolator(EASE).start()
            layer.animate().alpha(0f).setDuration(dur(260)).withEndAction {
                root.removeView(layer)
                // Previews borrowed the live music/battery views; give them back to the Home Screen.
                rebuild()
            }.start()
        }
        layer.setOnClickListener { close() }
        // Grab handle + header
        sheet.addView(View(this).apply { background = Glass.pill(0x55FFFFFF, dp(3).toFloat()) },
            LinearLayout.LayoutParams(dp(40), dp(5)).apply { gravity = Gravity.CENTER_HORIZONTAL })
        val header = FrameLayout(this).apply { setPadding(dp(20), dp(10), dp(20), 0) }
        header.addView(TextView(this).apply {
            text = "Widgets"; setTextColor(Color.WHITE); textSize = 28f
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
        }, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.START or Gravity.CENTER_VERTICAL))
        header.addView(TextView(this).apply {
            text = "Done"; setTextColor(0xFF0A84FF.toInt()); textSize = 17f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            setPadding(dp(8), dp(8), dp(4), dp(8))
            setOnClickListener { close() }
        }, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.END or Gravity.CENTER_VERTICAL))
        sheet.addView(header)
        val search = glassField("").apply { hint = "Search Widgets"; setSingleLine() }
        sheet.addView(search, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { setMargins(dp(16), dp(10), dp(16), dp(6)) })

        val listBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(6), dp(16), insetBottom + dp(24)) }
        val scroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false; addView(listBox) }
        sheet.addView(scroll, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))

        val avail = resources.displayMetrics.widthPixels - dp(32) - dp(32)
        fun card(name: String, desc: String, size: String, preview: View?, onAdd: () -> Unit): View {
            val c = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(16), dp(16), dp(16), dp(14))
                background = GradientDrawable().apply { cornerRadius = dp(26).toFloat(); setColor(0xFF2C2C2E.toInt()) }
            }
            if (preview != null) c.addView(preview, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply {
                gravity = Gravity.CENTER_HORIZONTAL; bottomMargin = dp(12)
            })
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            row.addView(TextView(this).apply {
                text = "$name\n$desc · $size"; setTextColor(Color.WHITE); textSize = 15f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            row.addView(TextView(this).apply {
                text = "+ Add"; setTextColor(Color.WHITE); textSize = 15f; gravity = Gravity.CENTER
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                background = Glass.pill(0xFF0A84FF.toInt(), dp(18).toFloat())
                setPadding(dp(16), dp(8), dp(16), dp(8))
                setOnClickListener { haptic(it, HapticFeedbackConstants.CONFIRM); closed = true; root.removeView(layer); animateBlur(0f, dur(200)); rebuild(); onAdd() }
            })
            c.addView(row)
            c.setOnClickListener { v -> v.animate().scaleX(0.97f).scaleY(0.97f).setDuration(80).withEndAction { Motion.scaleTo(v, 1f, Motion.BOUNCY) }.start() }
            return c
        }

        /** The real widget, drawn at its true size and shrunk to fit the card. Taps are blocked. */
        fun preview(type: WidgetType): View? = runCatching {
            val (w, h) = builtInSize(type)
            val realW = w * cellW()
            val realH = h * dp(CELL_H)
            val widget = buildWidget(PlacedWidget(type, 0, 0, w, h, "preview_${type.name}", 0), 0)
            val scale = minOf(1f, avail / realW.toFloat())
            val holder = FrameLayout(this).apply { clipChildren = false }
            val inner = FrameLayout(this).apply { pivotX = 0f; pivotY = 0f; scaleX = scale; scaleY = scale }
            inner.addView(widget, FrameLayout.LayoutParams(realW, realH))
            holder.addView(inner, FrameLayout.LayoutParams(realW, realH))
            holder.addView(View(this).apply { isClickable = true }, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            holder.layoutParams = LinearLayout.LayoutParams((realW * scale).toInt(), (realH * scale).toInt())
            FrameLayout(this).apply {
                addView(holder, FrameLayout.LayoutParams((realW * scale).toInt(), (realH * scale).toInt()))
            }
        }.getOrNull()

        fun fill(q: String) {
            listBox.removeAllViews()
            val query = q.trim().lowercase()
            if (query.isEmpty() || "installed apps".contains(query) || "app widgets".contains(query)) {
                listBox.addView(card("Widgets from Your Apps", "Add a widget made by an installed app", "various", null) {
                    showInstalledWidgets()
                }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = dp(12) })
            }
            for ((type, name, desc) in gallery) {
                if (query.isNotEmpty() && !name.lowercase().contains(query) && !desc.lowercase().contains(query)) continue
                val (w, h) = builtInSize(type)
                listBox.addView(card(name, desc, "${w}×${h}", preview(type)) { addBuiltInWidget(type) },
                    LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = dp(12) })
            }
            // Widgets you removed from the Home Screen earlier.
            for (key in settings.hiddenWidgets.toList().sorted()) {
                val parts = key.split(':')
                val nm = when (parts.getOrNull(1)) {
                    "PHOTO" -> "Photo"; "CALENDAR" -> "Calendar"; "BATTERY" -> "Batteries"; "MUSIC" -> "Now Playing"
                    "CLOCK_ICON" -> "Clock"; "CALENDAR_ICON" -> "Calendar Icon"; else -> "Widget"
                }
                if (query.isNotEmpty() && !nm.lowercase().contains(query)) continue
                val pg = (parts.getOrNull(0)?.toIntOrNull() ?: 0) + 1
                listBox.addView(card("Restore $nm", "Put back the one you removed from page $pg", "original", null) {
                    restoreBuiltInWidget(key)
                }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = dp(12) })
            }
        }
        fill("")
        search.addTextChangedListener(afterTextChanged = { fill(it?.toString().orEmpty()) })

        layer.addView(sheet, FrameLayout.LayoutParams(MATCH_PARENT, (resources.displayMetrics.heightPixels * 0.9f).toInt(), Gravity.BOTTOM))
        root.addView(layer, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        animateBlur(dp(22).toFloat(), dur(280))
        layer.alpha = 0f
        layer.animate().alpha(1f).setDuration(dur(220)).start()
        Motion.spring(sheet, androidx.dynamicanimation.animation.DynamicAnimation.TRANSLATION_Y, 0f, Motion.FLUID,
            start = resources.displayMetrics.heightPixels.toFloat())
    }

    @Suppress("unused")
    private fun showOldWidgetMenu() {
        val items = mutableListOf<Pair<String, () -> Unit>>()
        items += "Widgets from installed apps" to { showInstalledWidgets() }
        items += "Photo" to { addBuiltInWidget(WidgetType.PHOTO) }
        items += "Wide Photo" to { addBuiltInWidget(WidgetType.PHOTO_WIDE) }
        items += "Clock" to { addBuiltInWidget(WidgetType.CLOCK_ICON) }
        items += "Digital Clock" to { addBuiltInWidget(WidgetType.DIGITAL_CLOCK) }
        items += "Wide Digital Clock" to { addBuiltInWidget(WidgetType.WIDE_CLOCK) }
        items += "World Clock" to { addBuiltInWidget(WidgetType.WORLD_CLOCK) }
        items += "Calendar icon" to { addBuiltInWidget(WidgetType.CALENDAR_ICON) }
        items += "Calendar" to { addBuiltInWidget(WidgetType.CALENDAR) }
        items += "Date Card" to { addBuiltInWidget(WidgetType.DATE_CARD) }
        items += "Editable Quote" to { addBuiltInWidget(WidgetType.QUOTE) }
        items += "Batteries" to { addBuiltInWidget(WidgetType.BATTERY) }
        items += "Now Playing" to { addBuiltInWidget(WidgetType.MUSIC) }
        items += "Smart Stack (swipe between widgets)" to { addBuiltInWidget(WidgetType.STACK) }
        items += "Timer (Live Activity)" to { addBuiltInWidget(WidgetType.TIMER) }
        items += "Weather" to { addBuiltInWidget(WidgetType.WEATHER) }
        items += "Steps" to { addBuiltInWidget(WidgetType.STEPS) }
        val hidden = settings.hiddenWidgets.toList().sorted()
        for (key in hidden) {
            val parts = key.split(':')
            val name = when (parts.getOrNull(1)) {
                "PHOTO" -> "Photo"
                "CALENDAR" -> "Calendar"
                "BATTERY" -> "Batteries"
                "MUSIC" -> "Now Playing"
                "CLOCK_ICON" -> "Clock"
                "CALENDAR_ICON" -> "Calendar Icon"
                else -> "Widget"
            }
            val page = (parts.getOrNull(0)?.toIntOrNull() ?: 0) + 1
            items += "Restore $name (page $page)" to { restoreBuiltInWidget(key) }
        }
        AlertDialog.Builder(this, R.style.Theme_Luncher_Dialog).setTitle("Add widgets")
            .setItems(items.map { it.first }.toTypedArray()) { _, which -> items[which].second() }
            .setNegativeButton("Cancel", null).show()
    }

    private fun findWidgetSpace(width: Int, height: Int): WidgetGrid.Placement? {
        val last = maxOf(MIN_PAGES - 1, homePageCount() - 1, lastWidgetPage()).coerceAtMost(99)
        val preferred = pager.currentItem.coerceIn(0, last)
        val pagesToTry = listOf(preferred) + (0..(last + 1)).filter { it != preferred }
        val occupied = (0..last).flatMap { page ->
            widgetsFor(page).filter { widgetVisible(page, it) && it.col + it.w <= cols && it.row + it.h <= rowsPerPage() }
                .map { WidgetGrid.Placement(page, it.col, it.row, it.w, it.h) }
        }
        return WidgetGrid.firstFit(cols, rowsPerPage(), width, height, pagesToTry, occupied)
    }

    private fun restoreBuiltInWidget(key: String) {
        val maxPage = maxOf(MIN_PAGES - 1, lastWidgetPage())
        val found = (0..maxPage).asSequence().flatMap { page ->
            widgetsFor(page).asSequence().filter { widgetKey(page, it) == key }.map { page to it }
        }.firstOrNull() ?: return
        val (page, widget) = found
        val typeKey = if (widget.type == WidgetType.CLOCK_ICON || widget.type == WidgetType.CALENDAR_ICON) "ICONS" else widget.type.name
        settings.setWidgetEnabled(typeKey, true)
        val current = WidgetGrid.Placement(page, widget.col, widget.row, widget.w, widget.h)
        val occupied = widgetsFor(page).filter { widgetKey(page, it) != key && widgetVisible(page, it) }
            .map { WidgetGrid.Placement(page, it.col, it.row, it.w, it.h) }
        val place = if (WidgetGrid.fits(current, cols, rowsPerPage(), occupied)) current
            else findWidgetSpace(widget.w, widget.h)
        if (place == null) { toast("There is not enough room for this widget"); return }
        val positions = widgetPositions()
        positions.put(key, JSONObject().put("page", place.page).put("col", place.col).put("row", place.row)
            .put("w", widget.w).put("h", widget.h))
        prefs.edit().putString("widget_positions", positions.toString()).apply()
        settings.hiddenWidgets = settings.hiddenWidgets - key
        rebuild()
        pager.setCurrentItem(place.page, anim > 0f)
    }

    private fun addBuiltInWidget(type: WidgetType) {
        val (width, height) = builtInSize(type)
        val typeKey = when (type) {
            WidgetType.CLOCK_ICON, WidgetType.CALENDAR_ICON -> "ICONS"
            WidgetType.PHOTO_WIDE -> "PHOTO"
            else -> type.name
        }
        settings.setWidgetEnabled(typeKey, true)
        val place = findWidgetSpace(width, height)
        if (place == null) { toast("There is not enough room for this widget"); return }
        val id = "extra_" + UUID.randomUUID().toString().replace("-", "")
        val widget = PlacedWidget(type, place.col, place.row, width, height, id, place.page)
        saveAdditionalWidget(widget, place.page)
        rebuild()
        pager.setCurrentItem(place.page, anim > 0f)
    }

    private fun widgetCellSize(info: AppWidgetProviderInfo): Pair<Int, Int> {
        val inset = ((cellW() - dp(iconDp)) / 2).coerceAtLeast(0)
        val minWidth = (info.minWidth + inset * 2).coerceAtLeast(1)
        val minHeight = (info.minHeight + dp(38)).coerceAtLeast(1)
        val width = (minWidth + cellW() - 1) / cellW().coerceAtLeast(1)
        val height = (minHeight + dp(CELL_H) - 1) / dp(CELL_H).coerceAtLeast(1)
        val targetWidth = if (Build.VERSION.SDK_INT >= 31) info.targetCellWidth.takeIf { it <= cols } ?: 0 else 0
        val targetHeight = if (Build.VERSION.SDK_INT >= 31) info.targetCellHeight.takeIf { it <= rowsPerPage() } ?: 0 else 0
        return maxOf(1, width, targetWidth) to maxOf(1, height, targetHeight)
    }

    private fun showInstalledWidgets() {
        val profiles = runCatching { getSystemService(UserManager::class.java).userProfiles }.getOrDefault(emptyList())
        val byProfile = profiles.flatMap { profile ->
            runCatching { appWidgetManager.getInstalledProvidersForProfile(profile) }.getOrDefault(emptyList())
        }
        val installed = if (byProfile.isNotEmpty()) byProfile
            else runCatching { appWidgetManager.installedProviders }.getOrDefault(emptyList())
        val providers = installed
            .distinctBy { "${it.provider.flattenToString()}:${it.profile}" }
            .filter { it.widgetCategory == 0 || (it.widgetCategory and AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN) != 0 }
            .sortedBy { runCatching { it.loadLabel(packageManager) }.getOrDefault(it.provider.packageName).lowercase() }
        if (providers.isEmpty()) {
            toast("No home-screen widgets were found in your installed apps")
            return
        }
        val labels = providers.map { info ->
            val name = runCatching { info.loadLabel(packageManager) }.getOrDefault(info.provider.packageName)
            "$name  ·  ${info.provider.packageName}"
        }
        AlertDialog.Builder(this, R.style.Theme_Luncher_Dialog).setTitle("Widgets from apps")
            .setItems(labels.toTypedArray()) { _, index -> beginAppWidget(providers[index]) }
            .setNegativeButton("Cancel", null).show()
    }

    @Suppress("DEPRECATION")
    private fun beginAppWidget(info: AppWidgetProviderInfo) {
        val (width, height) = widgetCellSize(info)
        if (findWidgetSpace(width, height) == null) {
            toast("This widget is too large for this home-screen grid")
            return
        }
        val previous = prefs.getInt("pending_widget_id", AppWidgetManager.INVALID_APPWIDGET_ID)
        if (previous != AppWidgetManager.INVALID_APPWIDGET_ID) cancelPendingAppWidget(previous)
        val id = runCatching { appWidgetHost.allocateAppWidgetId() }.getOrElse {
            toast("Could not add this widget")
            return
        }
        prefs.edit().putInt("pending_widget_id", id).apply()
        val allowed = runCatching {
            appWidgetManager.bindAppWidgetIdIfAllowed(id, info.profile, info.provider, null)
        }.getOrDefault(false)
        if (allowed) {
            configureOrAddAppWidget(id)
            return
        }
        val intent = Intent(AppWidgetManager.ACTION_APPWIDGET_BIND)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, info.provider)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER_PROFILE, info.profile)
        runCatching { startActivityForResult(intent, REQ_WIDGET_BIND) }.onFailure {
            cancelPendingAppWidget(id)
            toast("Android could not open widget permission")
        }
    }

    private fun configureOrAddAppWidget(id: Int) {
        val info = appWidgetManager.getAppWidgetInfo(id)
        if (info == null) {
            cancelPendingAppWidget(id)
            toast("This widget is no longer available")
            return
        }
        if (info.configure == null) {
            finishAddingAppWidget(id)
            return
        }
        runCatching {
            appWidgetHost.startAppWidgetConfigureActivityForResult(this, id, 0, REQ_WIDGET_CONFIGURE, null)
        }.onFailure {
            cancelPendingAppWidget(id)
            toast("Could not open this widget's setup")
        }
    }

    private fun cancelPendingAppWidget(id: Int) {
        if (id != AppWidgetManager.INVALID_APPWIDGET_ID) runCatching { appWidgetHost.deleteAppWidgetId(id) }
        prefs.edit().remove("pending_widget_id").apply()
    }

    private fun finishAddingAppWidget(id: Int) {
        val info = appWidgetManager.getAppWidgetInfo(id)
        if (info == null) { cancelPendingAppWidget(id); toast("This widget is no longer available"); return }
        val (width, height) = widgetCellSize(info)
        val place = findWidgetSpace(width, height)
        if (place == null) { cancelPendingAppWidget(id); toast("There is not enough room for this widget"); return }
        val widget = PlacedWidget(WidgetType.APPWIDGET, place.col, place.row, width, height, "appwidget_$id", place.page)
        saveAdditionalWidget(widget, place.page)
        prefs.edit().remove("pending_widget_id").apply()
        rebuild()
        pager.setCurrentItem(place.page, anim > 0f)
    }

    @SuppressLint("ClickableViewAccessibility")
    private inner class DragHandler(
        private val app: AppInfo,
        private val fromDock: Boolean,
        private val holder: View
    ) : View.OnTouchListener {
        private var downX = 0f
        private var downY = 0f
        private var dragging = false

        override fun onTouch(v: View, e: MotionEvent): Boolean {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX; downY = e.rawY
                    dragging = false
                    v.parent?.requestDisallowInterceptTouchEvent(true)
                }
                MotionEvent.ACTION_MOVE -> {
                    if (!dragging && hypot(e.rawX - downX, e.rawY - downY) > dp(6)) {
                        dragging = true
                        startDrag(app, fromDock, holder, e.rawX, e.rawY)
                    }
                    if (dragging) moveDrag(e.rawX, e.rawY)
                }
                MotionEvent.ACTION_UP -> {
                    v.parent?.requestDisallowInterceptTouchEvent(false)
                    if (dragging) endDrag(e.rawX, e.rawY)
                    dragging = false
                }
                MotionEvent.ACTION_CANCEL -> {
                    v.parent?.requestDisallowInterceptTouchEvent(false)
                    // RecyclerView can detach the source while rendering a drag preview and
                    // send a synthetic cancel. The activity owns the live drag and handles
                    // real cancellation; rebuilding here would re-enter its layout/draw pass.
                    dragging = false
                }
            }
            return true
        }
    }

    private fun rootOffset(): IntArray {
        val loc = IntArray(2)
        root.getLocationOnScreen(loc)
        return loc
    }

    private fun cancelHomeHold() {
        pendingHomeHold?.let { mainHandler.removeCallbacks(it) }
        pendingHomeHold = null
    }

    private fun currentPageFrame(): FrameLayout? {
        val rv = pager.getChildAt(0) as? RecyclerView ?: return null
        val holder = rv.findViewHolderForAdapterPosition(pager.currentItem)?.itemView as? FrameLayout ?: return null
        return holder.getChildAt(0) as? FrameLayout
    }

    private fun resizeHandleAt(rawX: Float, rawY: Float): Pair<View, View.OnTouchListener>? {
        val page = pages.getOrNull(pager.currentItem) as? Page.Home ?: return null
        val frame = currentPageFrame() ?: return null
        for (i in page.widgets.indices) {
            val wrapper = frame.getChildAt(i) as? FrameLayout ?: continue
            val handle = wrapper.getChildAt(1) ?: continue
            val listener = handle.tag as? View.OnTouchListener ?: continue
            val loc = IntArray(2)
            handle.getLocationOnScreen(loc)
            if (handle.isShown && rawX >= loc[0] && rawX < loc[0] + handle.width &&
                rawY >= loc[1] && rawY < loc[1] + handle.height) return handle to listener
        }
        return null
    }

    /** Hold an icon or built-in widget directly on the home screen to pick it up. */
    private fun scheduleHomeHold(rawX: Float, rawY: Float) {
        cancelHomeHold()
        holdX = rawX; holdY = rawY
        if (!::pager.isInitialized || overlayOpen()) return
        val pageIndex = pager.currentItem
        val page = pages.getOrNull(pageIndex) as? Page.Home ?: return
        val frame = currentPageFrame() ?: return
        fun contains(view: View?): Boolean {
            if (view == null) return false
            val loc = IntArray(2)
            view.getLocationOnScreen(loc)
            return view.width > 0 && view.height > 0 && rawX >= loc[0] && rawX < loc[0] + view.width &&
                rawY >= loc[1] && rawY < loc[1] + view.height
        }
        val dock = dockApps()
        val di = dock.indices.firstOrNull { contains(dockRow.getChildAt(it)) }
        val wi = if (di == null) page.widgets.indices.firstOrNull { contains(frame.getChildAt(it)) } else null
        val ai = if (di == null) page.apps.indices.firstOrNull { contains(frame.getChildAt(page.widgets.size + it)) } else null
        val source = (when {
            di != null -> dockRow.getChildAt(di)
            wi != null -> frame.getChildAt(wi)
            ai != null -> frame.getChildAt(page.widgets.size + ai)
            else -> return
        }) ?: return
        val task = Runnable {
            pendingHomeHold = null
            if (!isActive || overlayOpen() || !source.isAttachedToWindow) return@Runnable
            source.cancelLongPress()
            val heldApp = if (di != null) dock[di] else if (ai != null) page.apps[ai].first else null
            if (!editMode && heldApp != null) {
                // iOS / Android style: the app lifts and its menu (App Info, Uninstall…) opens on it.
                // Keep holding and move the finger to pick it up and drag it instead.
                menuHold = Triple(heldApp, di != null, source)
                menuHoldCancelled = false
                showAppMenu(heldApp, source, quickActions = true)
                return@Runnable
            }
            enterEditMode(refresh = false)
            if (di != null) startDrag(dock[di], true, source, holdX, holdY)
            else if (wi != null) startWidgetDrag(page.widgets[wi], pageIndex, source, holdX, holdY)
            else if (ai != null) startDrag(page.apps[ai].first, false, source, holdX, holdY)
        }
        pendingHomeHold = task
        mainHandler.postDelayed(task, (ViewConfiguration.getLongPressTimeout() - 40L).coerceAtLeast(200L))
    }

    private fun startWidgetDrag(widget: PlacedWidget, page: Int, source: View, rawX: Float, rawY: Float) {
        val bitmap = runCatching { source.drawToBitmap() }.getOrNull() ?: return
        temporaryDragPageCount = 0
        val width = source.width.coerceAtLeast(1)
        val height = source.height.coerceAtLeast(1)
        val sourceLoc = IntArray(2)
        source.getLocationOnScreen(sourceLoc)
        val grabX = (rawX - sourceLoc[0]).coerceIn(0f, width.toFloat())
        val grabY = (rawY - sourceLoc[1]).coerceIn(0f, height.toFloat())
        val floating = ImageView(this).apply {
            setImageBitmap(bitmap)
            elevation = dp(14).toFloat()
            alpha = 0.9f
        }
        root.addView(floating, FrameLayout.LayoutParams(width, height))
        val off = rootOffset()
        floating.x = rawX - off[0] - grabX
        floating.y = rawY - off[1] - grabY
        source.alpha = 0.2f
        pager.isUserInputEnabled = false
        haptic(source)
        widgetDrag = WidgetDragState(widget, page, source, floating, width, height, grabX, grabY)
    }

    private fun moveWidgetDrag(rawX: Float, rawY: Float) {
        val d = widgetDrag ?: return
        val off = rootOffset()
        d.floating.x = rawX - off[0] - d.grabX
        d.floating.y = rawY - off[1] - d.grabY
        updateDragEdge(rawX, rawY)
    }

    private fun finishWidgetDrag(d: WidgetDragState) {
        widgetDrag = null
        temporaryDragPageCount = 0
        edgeDir = 0
        mainHandler.removeCallbacks(edgeFlip)
        pager.isUserInputEnabled = true
        d.source.alpha = 1f
        root.removeView(d.floating)
    }

    private fun cancelWidgetDrag() {
        val d = widgetDrag ?: return
        finishWidgetDrag(d)
        rebuild()
    }

    private fun endWidgetDrag(rawX: Float, rawY: Float) {
        val d = widgetDrag ?: return
        val targetPage = pager.currentItem
        val target = pages.getOrNull(targetPage) as? Page.Home
        val frame = currentPageFrame()
        val onNewPage = temporaryDragPageCount > 0 && targetPage == temporaryDragPageCount - 1
        finishWidgetDrag(d)
        if (target == null || (frame == null && !onNewPage) || overDock(rawX, rawY)) { rebuild(); return }
        val loc = IntArray(2)
        if (frame != null) frame.getLocationOnScreen(loc) else pager.getLocationOnScreen(loc)
        val w = d.widget
        val col = ((rawX - loc[0] - (frame?.paddingLeft ?: dp(PAGE_PAD)) - d.grabX) / cellW())
            .roundToInt().coerceIn(0, (cols - w.w).coerceAtLeast(0))
        val row = ((rawY - loc[1] - (frame?.paddingTop ?: dp(6)) - d.grabY) / dp(CELL_H))
            .roundToInt().coerceIn(0, (rowsPerPage() - w.h).coerceAtLeast(0))
        val occupied = target.widgets.filter { widgetKey(targetPage, it) != widgetKey(d.page, w) }
            .map { WidgetGrid.Placement(targetPage, it.col, it.row, it.w, it.h) }
        val blocked = !WidgetGrid.fits(WidgetGrid.Placement(targetPage, col, row, w.w, w.h), cols, rowsPerPage(), occupied)
        if (blocked) {
            toast("Choose a space without another widget")
        } else {
            if (w.id.startsWith("extra_") || w.id.startsWith("appwidget_")) {
                saveAdditionalWidget(w.copy(col = col, row = row, originPage = targetPage), targetPage)
            } else {
                val positions = widgetPositions()
                positions.put(widgetKey(d.page, w), JSONObject().put("page", targetPage).put("col", col).put("row", row)
                    .put("w", w.w).put("h", w.h))
                prefs.edit().putString("widget_positions", positions.toString()).apply()
            }
        }
        rebuild()
    }

    private fun startDrag(app: AppInfo, fromDock: Boolean, source: View, rawX: Float, rawY: Float,
                          originFolderId: String? = null) {
        if (drag != null) return
        clearDragGhost()
        clearLandingGhost()
        temporaryDragPageCount = 0
        previewOrder = currentOrder()
        val size = dp(iconDp)
        val floating = ImageView(this).apply {
            setImageBitmap(app.icon)
            contentDescription = "Moving ${app.label}"
            outlineProvider = roundedOutline()
            clipToOutline = true
            elevation = dp(14).toFloat()
        }
        root.addView(floating, FrameLayout.LayoutParams(size, size))
        dragGhost = floating
        val off = rootOffset()
        floating.x = rawX - off[0] - size / 2f
        floating.y = rawY - off[1] - size / 2f
        Motion.scaleTo(floating, 1.18f, Motion.BOUNCY)
        source.animate().alpha(0.2f).setDuration(dur(120)).start()
        pager.isUserInputEnabled = false
        haptic(source)
        drag = DragState(app, fromDock, source, floating, size, originFolderId)
    }

    private var carryOnDrop: List<String> = emptyList()

    private fun stackPick(ev: MotionEvent) {
        val d = drag ?: return
        if (!settings.ios("stacking") || d.fromDock || d.originFolderId != null) return
        val i = ev.actionIndex
        val rx = if (Build.VERSION.SDK_INT >= 29) ev.getRawX(i) else ev.getX(i) + (ev.rawX - ev.x)
        val ry = if (Build.VERSION.SDK_INT >= 29) ev.getRawY(i) else ev.getY(i) + (ev.rawY - ev.y)
        val hit = gridHit(rx, ry) ?: return
        val app = hit.page.apps.getOrNull(hit.appIndex)?.first ?: return
        if (app.key == d.app.key || app.key in stackCarry || folderId(app) != null || stackCarry.size >= 15) return
        stackCarry += app.key
        haptic(root, HapticFeedbackConstants.CONTEXT_CLICK)
        // The picked icon flies into the stack under your finger.
        hit.frame.findViewWithTag<View>("layout:app:${app.key}")?.let { v ->
            val off = rootOffset(); val loc = IntArray(2); v.getLocationOnScreen(loc)
            v.animate().translationX(d.floating.x + off[0] - loc[0]).translationY(d.floating.y + off[1] - loc[1])
                .scaleX(0.4f).scaleY(0.4f).alpha(0f).setDuration(dur(240)).setInterpolator(EASE).start()
        }
        val b = stackBadge ?: TextView(this).apply {
            setTextColor(Color.WHITE); textSize = 13f; gravity = Gravity.CENTER
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            background = Glass.circle(0xFFFF3B30.toInt()); elevation = dp(12).toFloat()
        }.also { stackBadge = it; root.addView(it, FrameLayout.LayoutParams(dp(24), dp(24))) }
        b.text = "${stackCarry.size + 1}"
        placeStackBadge()
        Motion.scaleTo(b, 1f, Motion.BOUNCY, start = 0.5f)
        Motion.scaleTo(d.floating, 1f, Motion.BOUNCY, start = 1.12f)
    }

    private fun placeStackBadge() {
        val b = stackBadge ?: return
        val d = drag ?: return
        b.x = d.floating.x + d.size - dp(16); b.y = d.floating.y - dp(6)
    }

    private fun moveDrag(rawX: Float, rawY: Float) {
        val d = drag ?: return
        val off = rootOffset()
        val x = rawX - off[0]
        val y = rawY - off[1]
        d.floating.x = x - d.size / 2f
        d.floating.y = y - d.size / 2f
        updateDragEdge(rawX, rawY)
        previewAppReorder(rawX, rawY)
        // Droplet: nearby apps and widgets dip like water around the dragged app.
        Droplet.rings = settings.dropletRings
        if (settings.droplet && anim > 0f) Droplet.field(listOf(currentPageFrame(), dockRow), rawX, rawY, d.source, root)
    }

    private fun updateDragEdge(rawX: Float, rawY: Float) {
        val off = rootOffset()
        val x = rawX - off[0]
        val edge = dp(28)
        val dir = when {
            overDock(rawX, rawY) -> 0
            x < edge -> -1
            x > root.width - edge -> 1
            else -> 0
        }
        if (dir != edgeDir) {
            edgeDir = dir
            mainHandler.removeCallbacks(edgeFlip)
            if (dir != 0) mainHandler.postDelayed(edgeFlip, 650)
        }
    }

    private fun flipPageDuringDrag() {
        if ((drag == null && widgetDrag == null) || edgeDir == 0) return
        val target = PageDragNavigation.next(pager.currentItem, homePageCount(), edgeDir,
            temporaryDragPageCount > 0) ?: return
        cancelPendingReorder()
        highlightFolderTarget(null)
        if (target.createPage) {
            temporaryDragPageCount = target.page + 1
            rebuild()
            // Select it immediately so a quick release still drops on the new page.
            pager.setCurrentItem(target.page, false)
            haptic(root, HapticFeedbackConstants.CONTEXT_CLICK)
            return // Do not create many pages while the finger stays at the edge.
        }
        pager.setCurrentItem(target.page, anim > 0f)
        haptic(root, HapticFeedbackConstants.CONTEXT_CLICK)
        mainHandler.postDelayed(edgeFlip, 900)
    }

    private fun homePageCount() = pages.count { it is Page.Home }

    private fun minimumHomePages() = prefs.getInt(KEY_HOME_PAGES, MIN_PAGES).coerceIn(1, MAX_HOME_PAGES)

    private class PageSheetAction(
        val title: String,
        val detail: String,
        val symbol: String,
        val destructive: Boolean = false,
        val run: () -> Unit
    )

    private fun pageSheetBackground() = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = dp(24).toFloat()
        setColor(0xF526262B.toInt())
        setStroke(maxOf(1, dp(0.7f)), 0x25FFFFFF)
    }

    /** A compact, bottom-aligned action sheet matching the launcher's dark glass style. */
    private fun showPageSheet(title: String, subtitle: String, actions: List<PageSheetAction>) {
        val dialog = Dialog(this)
        dialog.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
        val sheet = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = pageSheetBackground()
            outlineProvider = roundedOutline(24f)
            clipToOutline = true
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(20), dp(20), dp(16))
        }
        header.addView(TextView(this).apply {
            text = title
            textSize = 20f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            setTextColor(Color.WHITE)
            maxLines = 2
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        header.addView(TextView(this).apply {
            text = subtitle
            textSize = 13f
            setTextColor(0xFFB4B4BC.toInt())
            setLineSpacing(dp(2).toFloat(), 1f)
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(5) })
        card.addView(header)
        actions.forEach { action ->
            card.addView(View(this).apply { setBackgroundColor(0x24FFFFFF) },
                LinearLayout.LayoutParams(MATCH_PARENT, maxOf(1, dp(0.6f))).apply {
                    marginStart = dp(20)
                    marginEnd = dp(20)
                })
            val tint = if (action.destructive) 0xFFFF6961.toInt() else 0xFF64ADFF.toInt()
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(20), dp(10), dp(20), dp(10))
                minimumHeight = dp(66)
                isClickable = true
                isFocusable = true
                background = android.graphics.drawable.RippleDrawable(
                    android.content.res.ColorStateList.valueOf(0x22FFFFFF), null, null
                )
                setOnClickListener { dialog.dismiss(); action.run() }
            }
            row.addView(TextView(this).apply {
                text = action.symbol
                textSize = 22f
                gravity = Gravity.CENTER
                setTextColor(tint)
                background = Glass.circle(if (action.destructive) 0x33FF6961 else 0x3364ADFF)
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }, LinearLayout.LayoutParams(dp(36), dp(36)).apply { marginEnd = dp(14) })
            val labels = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_VERTICAL
            }
            labels.addView(TextView(this).apply {
                text = action.title
                textSize = 16f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setTextColor(if (action.destructive) tint else Color.WHITE)
            }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            labels.addView(TextView(this).apply {
                text = action.detail
                textSize = 12f
                setTextColor(0xFFB4B4BC.toInt())
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
            }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(2) })
            row.addView(labels, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            row.addView(TextView(this).apply {
                text = "›"
                textSize = 24f
                setTextColor(0xFF8E8E98.toInt())
                gravity = Gravity.CENTER
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }, LinearLayout.LayoutParams(dp(18), dp(36)))
            card.addView(row, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        }
        sheet.addView(card, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        val cancel = TextView(this).apply {
            text = "Cancel"
            textSize = 16f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            gravity = Gravity.CENTER
            setTextColor(0xFF64ADFF.toInt())
            background = pageSheetBackground()
            setOnClickListener { dialog.dismiss() }
        }
        sheet.addView(cancel, LinearLayout.LayoutParams(MATCH_PARENT, dp(54)).apply { topMargin = dp(8) })
        dialog.setContentView(sheet)
        dialog.setCanceledOnTouchOutside(true)
        dialog.show()
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            addFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            setDimAmount(0.60f)
            setGravity(Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
            setLayout(minOf(dp(440), (resources.displayMetrics.widthPixels - dp(32)).coerceAtLeast(1)), WRAP_CONTENT)
            attributes = attributes.apply { y = dp(12) }
        }
        if (anim > 0f) {
            sheet.alpha = 0f
            sheet.translationY = dp(14).toFloat()
            sheet.animate().alpha(1f).translationY(0f).setDuration(dur(240)).setInterpolator(EASE).start()
        }
    }

    private fun showPageMenu() {
        val count = homePageCount()
        val index = pager.currentItem
        val subtitle = if (pages.getOrNull(index) is Page.Home) "Page ${index + 1} of $count"
            else "$count home pages"
        showPageSheet("Home Pages", subtitle, listOf(
            PageSheetAction("Add Page", "Create a new home screen", "＋") { addHomePage() },
            PageSheetAction("Remove This Page", "Move its items to other pages", "−", destructive = true) {
                confirmRemoveHomePage()
            }
        ))
    }

    private fun addHomePage() {
        val count = homePageCount()
        if (count >= MAX_HOME_PAGES) { toast("Maximum number of pages reached"); return }
        prefs.edit().putInt(KEY_HOME_PAGES, count + 1).apply()
        rebuild()
        pager.setCurrentItem(count, false)
        toast("Page added")
    }

    private fun confirmRemoveHomePage() {
        val page = pager.currentItem
        if (pages.getOrNull(page) !is Page.Home) { toast("Choose a home page first"); return }
        if (homePageCount() <= 1) { toast("Keep at least one home page"); return }
        showPageSheet(
            "Remove this page?",
            "Apps and widgets will move to other pages if there is room. Apps will not be uninstalled.",
            listOf(PageSheetAction("Remove Page", "Move items and remove this page", "−", destructive = true) {
                removeHomePage(page)
            })
        )
    }

    /** Plan first, then persist all positions together so nothing is lost if a page won't fit. */
    private fun removeHomePage(page: Int) {
        if (!appsReady) { toast("Apps are still loading. Try again in a moment."); return }
        val homePages = pages.filterIsInstance<Page.Home>()
        if (page !in homePages.indices || homePages.size <= 1) return
        val rows = rowsPerPage()
        val snapshots = homePages.indices.flatMap { oldPage ->
            widgetsFor(oldPage).map { widget -> Triple(oldPage, widget, widgetKey(oldPage, widget)) }
        }
        val widgets = snapshots.map { (oldPage, widget, key) ->
            HomePageEditor.Widget(key, WidgetGrid.Placement(oldPage, widget.col, widget.row, widget.w, widget.h),
                widgetVisible(oldPage, widget) && widget.col + widget.w <= cols && widget.row + widget.h <= rows)
        }
        val icons = homePages.flatMapIndexed { oldPage, home ->
            home.apps.map { (app, cell) -> HomePageEditor.Icon(app.key, oldPage, cell) }
        }
        val plan = HomePageEditor.remove(homePages.size, page, cols, rows, widgets, icons)
        if (plan == null) {
            toast("Not enough room on the other pages. Move or remove some items first.")
            return
        }
        val positions = widgetPositions()
        // Old hidden or orphaned positions must not keep a removed page alive.
        for (key in positions.keys().asSequence().toList()) {
            val value = positions.optJSONObject(key) ?: continue
            val oldPage = value.optInt("page", 0)
            val shifted = when { oldPage < page -> oldPage; oldPage > page -> oldPage - 1; else -> page }
            value.put("page", shifted.coerceIn(0, plan.pageCount - 1))
        }
        val added = additionalWidgetData()
        for ((_, widget, key) in snapshots) {
            val dest = plan.widgets[key] ?: return
            if (widget.id.startsWith("extra_") || widget.id.startsWith("appwidget_")) {
                val item = added.optJSONObject(widget.id) ?: return
                item.put("page", dest.page).put("col", dest.col).put("row", dest.row)
                    .put("w", dest.width).put("h", dest.height)
            } else {
                positions.put(key, JSONObject().put("page", dest.page).put("col", dest.col).put("row", dest.row)
                    .put("w", dest.width).put("h", dest.height))
            }
        }
        previewOrder = null
        prefs.edit().putString("widget_positions", positions.toString())
            .putString("additional_widgets", added.toString())
            .putString("s_order", plan.order.joinToString("|"))
            .putInt(KEY_HOME_PAGES, plan.pageCount)
            .putInt("s_version", settings.version + 1).apply()
        rebuild()
        pager.setCurrentItem(page.coerceAtMost(plan.pageCount - 1), false)
        toast("Page removed; its apps and widgets were moved")
    }

    private fun overDock(rawX: Float, rawY: Float): Boolean {
        val loc = IntArray(2)
        dockRow.getLocationOnScreen(loc)
        // The invisible drop area includes one extra slot on each side while there is room.
        val extra = if (displayedDockKeys.size < cols) dp((iconDp + 12) / 2) else 0
        return rawX >= loc[0] - extra && rawX <= loc[0] + dockRow.width + extra &&
            rawY >= loc[1] - dp(10) && rawY <= loc[1] + dockRow.height + dp(10)
    }

    private fun endDrag(rawX: Float, rawY: Float) {
        val d = drag ?: return
        carryOnDrop = stackCarry.toList()
        val onNewPage = temporaryDragPageCount > 0 && pager.currentItem == temporaryDragPageCount - 1
        // Smooth Drop: keep the floating icon so it can glide into its new spot after the re-layout.
        val glide = if (settings.smoothDrop && anim > 0f) dragGhost?.also { dragGhost = null } else null
        finishDragVisuals(d)
        if (glide != null) root.post { landGhost(glide, d.app.key) }
        // Droplet splash once the page has re-laid itself out around the dropped app.
        if (settings.droplet && anim > 0f) root.postDelayed({
            Droplet.splash(root, listOf(currentPageFrame(), dockRow), rawX, rawY, null)
        }, 60)
        if (overDock(rawX, rawY)) {
            if (detachFolderMemberForDrag(d)) dropIntoDock(d, rawX) else { previewOrder = null; rebuild() }
        } else dropOnHome(d, rawX, rawY, onNewPage)
    }

    private fun cancelDrag() {
        val d = drag ?: return
        Droplet.release()
        finishDragVisuals(d)
        previewOrder = null
        rebuild()
    }

    private fun finishDragVisuals(d: DragState) {
        drag = null
        stackCarry.clear()
        stackBadge?.let { root.removeView(it) }; stackBadge = null
        temporaryDragPageCount = 0
        cancelPendingReorder()
        highlightFolderTarget(null)
        edgeDir = 0
        mainHandler.removeCallbacks(edgeFlip)
        pager.isUserInputEnabled = true
        applyFocusLock()
        d.source.animate().cancel()
        d.source.alpha = 1f
        clearDragGhost()
        haptic(root, HapticFeedbackConstants.CONTEXT_CLICK)
    }

    /** Glide the dropped icon from the finger to where the app now sits, then hand over to the real icon. */
    private fun landGhost(ghost: ImageView, key: String) {
        clearLandingGhost()
        landingGhost = ghost
        val cell = dockRow.findViewWithTag<View>(key) ?: root.findViewWithTag<View>("layout:app:$key")
        val holder = (cell as? android.view.ViewGroup)?.getChildAt(0) ?: cell
        if (holder == null || !holder.isAttachedToWindow || holder.width == 0) {
            // Landed in a folder or off-screen: shrink and fade away.
            ghost.animate().scaleX(0.5f).scaleY(0.5f).alpha(0f).setDuration(dur(220)).setInterpolator(EASE)
                .withEndAction { clearLandingGhost(ghost) }.start()
            return
        }
        val loc = IntArray(2)
        holder.getLocationOnScreen(loc)
        val off = rootOffset()
        // Undo any reflow slide still running on the cell so we aim at its final spot.
        val tx = loc[0] - off[0] - (cell?.translationX ?: 0f) + (holder.width - ghost.width) / 2f
        val ty = loc[1] - off[1] - (cell?.translationY ?: 0f) + (holder.height - ghost.height) / 2f
        val scale = holder.width.toFloat() / ghost.width.coerceAtLeast(1)
        holder.alpha = 0f
        Motion.spring(ghost, DynamicAnimation.TRANSLATION_X, tx, Motion.FLUID)
        Motion.spring(ghost, DynamicAnimation.TRANSLATION_Y, ty, Motion.FLUID)
        Motion.scaleTo(ghost, scale, Motion.FLUID) {
            holder.alpha = 1f
            ghost.animate().alpha(0f).setDuration(dur(90)).withEndAction { clearLandingGhost(ghost) }.start()
        }
        // Safety net: never leave the ghost or a hidden icon behind.
        mainHandler.postDelayed({ if (landingGhost === ghost) { holder.alpha = 1f; clearLandingGhost(ghost) } }, 1500)
    }

    private fun clearLandingGhost(only: View? = null) {
        val g = landingGhost ?: return
        if (only != null && only !== g) return
        Motion.cancel(g); g.animate().cancel()
        if (::root.isInitialized) root.removeView(g)
        landingGhost = null
    }

    /** Remove the drag image immediately even if an animation or touch is cancelled. */
    private fun clearDragGhost() {
        dragGhost?.let { ghost ->
            ghost.animate().cancel()
            if (::root.isInitialized) root.removeView(ghost)
        }
        dragGhost = null
    }

    private fun dropIntoDock(d: DragState, rawX: Float) {
        if (folderId(d.app) != null) {
            previewOrder = null
            toast("Move folders on the Home Screen")
            rebuild()
            return
        }
        val dock = dockKeys().filter { k -> allApps.any { it.key == k } }.toMutableList()
        val loc = IntArray(2)
        dockRow.getLocationOnScreen(loc)
        val slots = if (d.fromDock) dock.size else dock.size + 1
        val idx = (((rawX - loc[0]) / dockRow.width.coerceAtLeast(1)) * slots).toInt().coerceIn(0, slots - 1)
        if (d.fromDock) {
            dock.remove(d.app.key)
            dock.add(idx.coerceIn(0, dock.size), d.app.key)
        } else if (dock.size >= cols) {
            // Dock full: swap with the app under the finger, which moves to the dragged app's spot.
            val swapIdx = idx.coerceIn(0, dock.size - 1)
            val replaced = dock[swapIdx]
            dock[swapIdx] = d.app.key
            settings.order = currentOrder().map { if (it == d.app.key) replaced else it }
        } else {
            dock.add(idx.coerceIn(0, dock.size), d.app.key)
        }
        settings.hiddenApps = settings.hiddenApps - d.app.key
        previewOrder = null
        setDock(dock)
    }

    /** Full current home order, preserving explicitly empty cells. */
    private fun currentOrder(): List<String> =
        HomeGridOrder.normalize(previewOrder ?: settings.order, homeApps(dockKeys().toSet()).map { it.key })

    /** Map a visible grid cell to its position among cells not occupied by widgets. */
    private fun slotIndexFor(pageIndex: Int, targetCell: Int): Int? {
        val rows = rowsPerPage()
        if (targetCell !in 0 until rows * cols) return null
        var index = 0
        for (p in 0..pageIndex) {
            val page = pages.getOrNull(p) as? Page.Home ?: return null
            val taken = BooleanArray(rows * cols)
            page.widgets.forEach { w ->
                for (r in w.row until minOf(rows, w.row + w.h)) {
                    for (c in w.col until minOf(cols, w.col + w.w)) taken[r * cols + c] = true
                }
            }
            for (cell in taken.indices) {
                if (p == pageIndex && cell == targetCell) return if (taken[cell]) null else index
                if (!taken[cell]) index++
            }
        }
        return null
    }

    private data class GridHit(
        val page: Page.Home, val frame: FrameLayout, val cell: Int,
        val appIndex: Int, val centered: Boolean, val localX: Float
    )

    private fun gridHit(rawX: Float, rawY: Float, allowEdgeDrop: Boolean = false): GridHit? {
        val page = pages.getOrNull(pager.currentItem) as? Page.Home ?: return null
        val frame = currentPageFrame() ?: return null
        val loc = IntArray(2)
        frame.getLocationOnScreen(loc)
        var x = rawX - loc[0] - frame.paddingLeft
        val y = rawY - loc[1] - frame.paddingTop
        val gridWidth = cellW() * cols
        if (allowEdgeDrop && x >= -dp(28) && x < gridWidth + dp(28)) {
            x = x.coerceIn(0f, (gridWidth - 1).toFloat())
        }
        if (x < 0 || y < 0 || x >= gridWidth || y >= dp(CELL_H) * rowsPerPage()) return null
        val col = (x / cellW()).toInt()
        val row = (y / dp(CELL_H)).toInt()
        val cell = row * cols + col
        val index = page.apps.indexOfFirst { it.second == cell }
        val cx = (col + 0.5f) * cellW()
        val cy = row * dp(CELL_H) + dp(4) + dp(iconDp) / 2f
        val centered = abs(x - cx) < dp(iconDp * 0.34f) && abs(y - cy) < dp(iconDp * 0.34f)
        return GridHit(page, frame, cell, index, centered, x - col * cellW())
    }

    private fun highlightFolderTarget(view: View?) {
        if (folderHoverView === view) return
        folderHoverView?.animate()?.scaleX(1f)?.scaleY(1f)?.setDuration(120)?.start()
        folderHoverView = view
        view?.animate()?.scaleX(1.08f)?.scaleY(1.08f)?.setDuration(120)?.start()
    }

    private fun cancelPendingReorder() {
        pendingReorder?.let { mainHandler.removeCallbacks(it) }
        pendingReorder = null
        pendingReorderKey = null
    }

    /** Reflow other icons as the dragged app crosses a cell boundary. */
    private fun previewAppReorder(rawX: Float, rawY: Float) {
        val d = drag ?: return
        if (overDock(rawX, rawY)) { cancelPendingReorder(); highlightFolderTarget(null); return }
        val hit = gridHit(rawX, rawY) ?: run { cancelPendingReorder(); highlightFolderTarget(null); return }
        val target = hit.page.apps.getOrNull(hit.appIndex)?.first
        if (target != null && target.key != d.app.key && hit.centered && folderId(d.app) == null) {
            cancelPendingReorder()
            highlightFolderTarget(hit.frame.getChildAt(hit.page.widgets.size + hit.appIndex))
            return
        }
        highlightFolderTarget(null)
        if (d.fromDock || d.originFolderId != null || target == null || target.key == d.app.key) {
            cancelPendingReorder(); return
        }
        val after = hit.localX > cellW() / 2f
        val key = "${d.app.key}|${target.key}|$after|${pager.currentItem}"
        if (pendingReorderKey == key) return
        cancelPendingReorder()
        pendingReorderKey = key
        val task = Runnable {
            pendingReorder = null; pendingReorderKey = null
            if (drag?.app?.key != d.app.key) return@Runnable
            val order = HomeGridOrder.moveAround(currentOrder(), d.app.key, target.key, after)
            if (order != previewOrder) {
                previewOrder = order
                rebuild()
            }
        }
        pendingReorder = task
        mainHandler.postDelayed(task, 150)
    }

    private fun putIntoFolder(d: DragState, target: AppInfo): Boolean {
        if (folderId(d.app) != null || d.app.key == target.key) return false
        val groups = folders().toMutableList()
        val oldOrder = currentOrder().filter { it != d.app.key }.toMutableList()
        val targetId = folderId(target)
        val folder = if (targetId != null) {
            val index = groups.indexOfFirst { it.id == targetId }
            if (index < 0) return false
            groups[index] = groups[index].copy(keys = (groups[index].keys + d.app.key).distinct())
            groups[index]
        } else {
            val group = HomeFolder(UUID.randomUUID().toString().replace("-", ""), "Folder", listOf(target.key, d.app.key))
            groups += group
            val index = oldOrder.indexOf(target.key)
            if (index >= 0) oldOrder[index] = folderComponent(group.id).flattenToString()
            else oldOrder.add(folderComponent(group.id).flattenToString())
            group
        }
        if (d.fromDock) saveDock(dockKeys().filter { it != d.app.key })
        saveFolders(groups)
        settings.hiddenApps = settings.hiddenApps - d.app.key - target.key
        previewOrder = null
        settings.order = oldOrder
        rebuild()
        toast(if (targetId == null) "Folder created" else "Added to ${folder.name}")
        return true
    }

    /** The folder and app picker use the same three-column icon-and-name tiles. */
    private inner class FolderGridAdapter(
        private var apps: List<AppInfo>,
        private val selected: Set<String> = emptySet(),
        private val onTap: (AppInfo, View) -> Unit,
        private val onHold: ((AppInfo, View) -> Unit)? = null,
        private val editing: Boolean = false,
        private val onRemove: ((AppInfo) -> Unit)? = null
    ) : RecyclerView.Adapter<FolderGridAdapter.Holder>() {
        fun move(from: Int, to: Int) {
            apps = apps.toMutableList().also { it.add(to, it.removeAt(from)) }
            notifyItemMoved(from, to)
        }
        inner class Holder(val tile: LinearLayout, val icon: ImageView, val badge: TextView,
                           val label: TextView) : RecyclerView.ViewHolder(tile)

        override fun onCreateViewHolder(parent: android.view.ViewGroup, viewType: Int): Holder {
            val tile = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                setPadding(dp(4), dp(9), dp(4), dp(7))
                layoutParams = RecyclerView.LayoutParams(MATCH_PARENT, dp(108))
                isClickable = true
                isFocusable = true
            }
            val imageWrap = FrameLayout(this@MainActivity)
            val icon = ImageView(this@MainActivity).apply {
                scaleType = ImageView.ScaleType.FIT_CENTER
                outlineProvider = roundedOutline()
                clipToOutline = true
            }
            imageWrap.addView(icon, FrameLayout.LayoutParams(dp(60), dp(60)))
            val badge = TextView(this@MainActivity).apply {
                text = "✓"
                textSize = 13f
                gravity = Gravity.CENTER
                setTextColor(Color.WHITE)
                typeface = Typeface.DEFAULT_BOLD
                background = Glass.circle(0xFF0A84FF.toInt())
                visibility = View.GONE
            }
            imageWrap.addView(badge, FrameLayout.LayoutParams(dp(22), dp(22), Gravity.TOP or Gravity.END))
            tile.addView(imageWrap, LinearLayout.LayoutParams(dp(64), dp(64)))
            val label = TextView(this@MainActivity).apply {
                gravity = Gravity.CENTER
                setTextColor(Color.WHITE)
                textSize = 12f
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
                setShadowLayer(dp(2).toFloat(), 0f, 1f, 0xA0000000.toInt())
            }
            tile.addView(label, LinearLayout.LayoutParams(MATCH_PARENT, dp(28)).apply { topMargin = dp(4) })
            return Holder(tile, icon, badge, label)
        }

        override fun getItemCount() = apps.size

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val app = apps[position]
            holder.label.text = app.label
            // Use the same selected style as the home screen, including original colors.
            holder.icon.setImageBitmap(app.icon)
            holder.badge.visibility = if (app.key in selected || editing) View.VISIBLE else View.GONE
            (holder.tile.tag as? android.animation.Animator)?.cancel(); holder.tile.tag = null
            holder.tile.rotation = 0f
            if (editing) {
                // Wiggle like iOS edit mode; the − badge takes the app out of the folder.
                holder.badge.text = "−"
                holder.badge.background = Glass.circle(0xE0505056.toInt())
                holder.badge.contentDescription = "Remove ${app.label} from folder"
                holder.badge.setOnClickListener { onRemove?.invoke(app) }
                if (anim > 0f) {
                    val w = android.animation.ObjectAnimator.ofFloat(holder.tile, View.ROTATION, -1.6f, 1.6f).apply {
                        duration = 130L + (position % 3) * 12L
                        repeatMode = android.animation.ValueAnimator.REVERSE
                        repeatCount = android.animation.ValueAnimator.INFINITE
                        startDelay = (position * 37L) % 120L
                        start()
                    }
                    holder.tile.tag = w
                }
            } else {
                holder.badge.text = "✓"
                holder.badge.background = Glass.circle(0xFF0A84FF.toInt())
                holder.badge.setOnClickListener(null); holder.badge.isClickable = false
            }
            holder.tile.contentDescription = if (app.key in selected) "${app.label}, added" else app.label
            holder.tile.setOnClickListener { onTap(app, holder.icon) }
            holder.tile.setOnLongClickListener {
                if (onHold == null) false else { onHold.invoke(app, holder.icon); true }
            }
        }

        @Suppress("NotifyDataSetChanged")
        fun replaceApps(newApps: List<AppInfo>) { apps = newApps; notifyDataSetChanged() }
    }

    /** Keep the original gesture in the dialog window while the icon moves over the home screen. */
    private inner class FolderDialog : Dialog(this@MainActivity) {
        var zoomPanel: View? = null
        var zoomPivot: Pair<Float, Float>? = null
        private var closing = false

        /** Shrinks back into the folder icon before going away (unless an app is being dragged out). */
        override fun dismiss() {
            val p = zoomPanel
            if (closing || p == null || draggingMember || anim == 0f || !p.isShown || zoomPivot == null) { super.dismiss(); return }
            closing = true
            Motion.cancel(p)
            p.animate().scaleX(0.18f).scaleY(0.18f).alpha(0f).setDuration(dur(200)).setInterpolator(EASE)
                .withEndAction { runCatching { super.dismiss() } }.start()
        }
        var lastRawX = 0f
        var lastRawY = 0f
        var draggingMember = false
        var dragStartX = 0f
        var dragStartY = 0f
        var movedMember = false
        /** Hold and let go without moving: show that app's menu (App Info, Uninstall, …). */
        var onHoldRelease: (() -> Unit)? = null

        override fun dispatchTouchEvent(event: MotionEvent): Boolean {
            lastRawX = event.rawX
            lastRawY = event.rawY
            if (draggingMember) {
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        draggingMember = false
                        cancelDrag()
                        dismiss()
                    }
                    MotionEvent.ACTION_MOVE -> {
                        if (hypot(event.rawX - dragStartX, event.rawY - dragStartY) > dp(8)) movedMember = true
                        moveDrag(event.rawX, event.rawY)
                    }
                    MotionEvent.ACTION_UP -> {
                        draggingMember = false
                        if (movedMember) endDrag(event.rawX, event.rawY)
                        else { cancelDrag(); onHoldRelease?.invoke() }
                        onHoldRelease = null
                        dismiss()
                    }
                    MotionEvent.ACTION_CANCEL -> {
                        draggingMember = false
                        cancelDrag()
                        dismiss()
                    }
                }
                return true
            }
            return super.dispatchTouchEvent(event)
        }
    }

    /** A compact, rounded panel over the home screen, with system back/outside tap to close. */
    private fun folderDialog(panel: View, widthFraction: Float = 0.88f): FolderDialog {
        val dialog = FolderDialog()
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        dialog.setContentView(panel)
        dialog.setCanceledOnTouchOutside(true)
        dialog.show()
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            addFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            setDimAmount(0.62f)
            setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or
                android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN)
            setLayout((resources.displayMetrics.widthPixels * widthFraction).toInt(), WRAP_CONTENT)
        }
        return dialog
    }

    private fun folderHeaderButton(symbol: String, description: String) = TextView(this).apply {
        text = symbol
        contentDescription = description
        textSize = 24f
        gravity = Gravity.CENTER
        setTextColor(Color.WHITE)
        background = Glass.circle(0x557F7F86)
        isClickable = true
        isFocusable = true
    }

    private fun openFolder(app: AppInfo, from: View? = null, editing: Boolean = false, instant: Boolean = false) {
        val id = folderId(app) ?: return
        val group = folders().firstOrNull { it.id == id } ?: return
        val byKey = allApps.associateBy { it.key }
        val members = group.keys.mapNotNull { byKey[it] }.toMutableList()
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = Glass.folder(this@MainActivity, 30f)
            setPadding(dp(16), dp(16), dp(16), dp(16))
        }
        val header = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        // Edit mode: the name is typed right in the folder, like iOS.
        val title = (if (editing) EditText(this).apply {
            setSingleLine(); imeOptions = EditorInfo.IME_ACTION_DONE
            background = Glass.pill(0x553F3F46, dp(12).toFloat())
            setPadding(dp(12), dp(4), dp(12), dp(4))
            hint = "Folder name"; setHintTextColor(0xFFB8B8BE.toInt())
        } else TextView(this)).apply {
            text = group.name
            textSize = 20f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(Color.WHITE)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        header.addView(title, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        val more = if (editing) TextView(this).apply {
            text = "Done"; textSize = 16f; gravity = Gravity.CENTER
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            setTextColor(0xFF70B7FF.toInt()); contentDescription = "Done editing folder"
            isClickable = true
        } else folderHeaderButton("⋯", "Folder options")
        val add = folderHeaderButton("+", "Add apps to folder")
        header.addView(more, LinearLayout.LayoutParams(if (editing) WRAP_CONTENT else dp(38), dp(38)).apply {
            marginEnd = dp(8); marginStart = dp(8) })
        header.addView(add, LinearLayout.LayoutParams(dp(38), dp(38)))
        panel.addView(header, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        // Adaptive size: small folders open compact, big ones open wide and tall.
        val folderCols = if (members.size <= 4) 2 else 3
        val grid = RecyclerView(this).apply {
            layoutManager = GridLayoutManager(this@MainActivity, folderCols)
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
            clipToPadding = false
            setPadding(0, dp(8), 0, 0)
        }
        val gridHeight = minOf(dp(108) * maxOf(1, (members.size + folderCols - 1) / folderCols) + dp(8),
            (resources.displayMetrics.heightPixels * 0.55f).toInt())
        panel.addView(grid, LinearLayout.LayoutParams(MATCH_PARENT, gridHeight))
        val dialog = folderDialog(panel, when {
            members.size <= 2 -> 0.58f
            members.size <= 4 -> 0.66f
            else -> 0.88f
        })
        activeFolderDialog = dialog
        haptic(root, HapticFeedbackConstants.CONTEXT_CLICK)
        if (anim > 0f && !instant) {
            panel.alpha = 0f
            // Smoother Folders (feature 8): grow out of the folder icon, and later shrink back into it.
            val src = from?.takeIf { settings.ios("folders") && it.isAttachedToWindow }
            if (src != null) {
                dialog.zoomPanel = panel
                panel.post {
                    val p = IntArray(2); val f = IntArray(2)
                    panel.getLocationOnScreen(p); src.getLocationOnScreen(f)
                    panel.pivotX = (f[0] + src.width / 2f - p[0]); panel.pivotY = (f[1] + src.height / 2f - p[1])
                    dialog.zoomPivot = panel.pivotX to panel.pivotY
                    Motion.scaleTo(panel, 1f, Motion.FLUID, start = 0.18f)
                    Motion.alphaTo(panel, 1f, Motion.SNAPPY)
                }
            } else {
                Motion.scaleTo(panel, 1f, Motion.BOUNCY, start = 0.72f)
                Motion.alphaTo(panel, 1f, Motion.SNAPPY)
            }
        }
        fun saveName() {
            if (!editing) return
            val name = title.text.toString().trim().take(40).ifEmpty { "Folder" }
            if (name != group.name) saveFolders(folders().map { if (it.id == id) it.copy(name = name) else it })
        }
        lateinit var adapter: FolderGridAdapter
        if (editing) {
            adapter = FolderGridAdapter(members, onTap = { _, _ -> }, editing = true, onRemove = { member ->
                removeFolderMember(app, member.key)
                val still = folders().firstOrNull { it.id == id }
                if (still == null) dialog.dismiss()
                else { members.removeAll { it.key == member.key }; adapter.replaceApps(members.toList()) }
            })
            grid.adapter = adapter
            // Hold and drag to reorder the apps inside the folder.
            androidx.recyclerview.widget.ItemTouchHelper(object : androidx.recyclerview.widget.ItemTouchHelper.SimpleCallback(
                androidx.recyclerview.widget.ItemTouchHelper.UP or androidx.recyclerview.widget.ItemTouchHelper.DOWN or
                    androidx.recyclerview.widget.ItemTouchHelper.LEFT or androidx.recyclerview.widget.ItemTouchHelper.RIGHT, 0) {
                override fun onMove(rv: RecyclerView, a: RecyclerView.ViewHolder, b: RecyclerView.ViewHolder): Boolean {
                    val from = a.bindingAdapterPosition; val to = b.bindingAdapterPosition
                    if (from < 0 || to < 0) return false
                    members.add(to, members.removeAt(from))
                    adapter.move(from, to)
                    haptic(rv, HapticFeedbackConstants.CLOCK_TICK)
                    return true
                }
                override fun onSwiped(vh: RecyclerView.ViewHolder, dir: Int) {}
                override fun onSelectedChanged(vh: RecyclerView.ViewHolder?, state: Int) {
                    super.onSelectedChanged(vh, state)
                    vh?.itemView?.animate()?.scaleX(1.15f)?.scaleY(1.15f)?.setDuration(dur(150))?.start()
                }
                override fun clearView(rv: RecyclerView, vh: RecyclerView.ViewHolder) {
                    super.clearView(rv, vh)
                    vh.itemView.animate().scaleX(1f).scaleY(1f).setDuration(dur(150)).start()
                    val keys = members.map { it.key }
                    saveFolders(folders().map { if (it.id == id) it.copy(keys = keys + it.keys.filter { k -> k !in keys }) else it })
                }
            }).attachToRecyclerView(grid)
            more.setOnClickListener { saveName(); dialog.dismiss() }
            (title as EditText).setOnEditorActionListener { _, _, _ -> saveName()
                (getSystemService(INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager).hideSoftInputFromWindow(title.windowToken, 0); true }
        } else grid.adapter = FolderGridAdapter(members, onTap = { member, _ ->
            dialog.dismiss()
            launch(member, null)
        }, onHold = { member, source ->
            // Do not remove the member until a valid drop; cancellation leaves the folder intact.
            val wasEditing = editMode
            dialog.onHoldRelease = {
                // Let go without moving: open the app's own menu, like any Home Screen app.
                if (!wasEditing && editMode) exitEditMode()
                source.alpha = 1f
                val shot = runCatching {
                    val loc = IntArray(2); panel.getLocationOnScreen(loc)
                    panel.drawToBitmap() to loc
                }.getOrNull()
                showFolderMemberMenu(member, app, source, shot)
            }
            enterEditMode(refresh = false)
            startDrag(member, false, source, dialog.lastRawX, dialog.lastRawY, id)
            dialog.dragStartX = dialog.lastRawX
            dialog.dragStartY = dialog.lastRawY
            dialog.movedMember = false
            dialog.draggingMember = true
            panel.visibility = View.INVISIBLE
            dialog.window?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        })
        dialog.setOnDismissListener {
            if (editing) { saveName(); rebuild() }
            if (activeFolderDialog === dialog) activeFolderDialog = null
            if (dialog.draggingMember) {
                dialog.draggingMember = false
                cancelDrag()
            }
        }
        add.setOnClickListener {
            saveName()
            dialog.dismiss()
            showFolderAppPicker(id)
        }
        if (!editing) more.setOnClickListener { anchor ->
            PopupMenu(this, anchor).apply {
                menu.add("Edit folder").setOnMenuItemClickListener {
                    dialog.dismiss(); openFolder(app, editing = true, instant = true); true
                }
                menu.add("Rename folder").setOnMenuItemClickListener {
                    dialog.dismiss(); renameFolder(app); true
                }
                menu.add("Remove an app").setOnMenuItemClickListener {
                    AlertDialog.Builder(this@MainActivity, R.style.Theme_Luncher_Dialog).setTitle("Remove app from folder")
                        .setItems(members.map { it.label }.toTypedArray()) { _, index ->
                            dialog.dismiss(); removeFolderMember(app, members[index].key)
                        }.setNegativeButton("Cancel", null).show()
                    true
                }
                menu.add("Ungroup apps").setOnMenuItemClickListener {
                    dialog.dismiss(); ungroupFolder(app); true
                }
                show()
            }
        }
    }

    private fun showFolderAppPicker(folderId: String) {
        if (folders().none { it.id == folderId }) return
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = Glass.folder(this@MainActivity, 30f)
            setPadding(dp(16), dp(16), dp(16), dp(16))
        }
        val header = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        header.addView(TextView(this).apply {
            text = "Add apps"
            textSize = 20f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(Color.WHITE)
        }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        val done = TextView(this).apply {
            text = "Done"
            textSize = 16f
            gravity = Gravity.CENTER
            setTextColor(0xFF70B7FF.toInt())
            setPadding(dp(10), dp(8), dp(10), dp(8))
        }
        header.addView(done, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
        panel.addView(header)
        val search = EditText(this).apply {
            hint = "Search apps"
            setSingleLine()
            textSize = 15f
            setTextColor(Color.WHITE)
            setHintTextColor(0xFFB8B8BE.toInt())
            background = Glass.pill(0x553F3F46, dp(12).toFloat())
            setPadding(dp(12), 0, dp(12), 0)
            imeOptions = EditorInfo.IME_ACTION_DONE
        }
        panel.addView(search, LinearLayout.LayoutParams(MATCH_PARENT, dp(43)).apply {
            topMargin = dp(12); bottomMargin = dp(8)
        })
        val grid = RecyclerView(this).apply {
            layoutManager = GridLayoutManager(this@MainActivity, 3)
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
        }
        panel.addView(grid, LinearLayout.LayoutParams(MATCH_PARENT,
            (resources.displayMetrics.heightPixels * 0.54f).toInt().coerceAtLeast(dp(160))))
        val dialog = folderDialog(panel, 0.92f)
        lateinit var adapter: FolderGridAdapter
        adapter = FolderGridAdapter(availableFolderApps(""), onTap = { selectedApp, _ ->
            if (addAppToFolder(folderId, selectedApp.key)) {
                adapter.replaceApps(availableFolderApps(search.text?.toString().orEmpty()))
                toast("Added ${selectedApp.label}")
            }
        })
        grid.adapter = adapter
        search.addTextChangedListener { text ->
            adapter.replaceApps(availableFolderApps(text?.toString().orEmpty()))
        }
        done.setOnClickListener {
            dialog.dismiss()
            val refreshed = folders().firstOrNull { it.id == folderId }
            if (refreshed != null) openFolder(folderApp(refreshed, allApps.associateBy { it.key }))
        }
    }

    private fun availableFolderApps(queryText: String): List<AppInfo> {
        val grouped = folders().flatMap { it.keys }.toSet()
        val available = FolderMembership.available(allApps.map { it.key }, grouped).toSet()
        val query = queryText.trim()
        return allApps.filter { it.key in available && (query.isEmpty() ||
            it.label.contains(query, ignoreCase = true) || it.packageName.contains(query, ignoreCase = true)) }
    }

    private fun addAppToFolder(folderId: String, key: String): Boolean {
        val groups = folders()
        val group = groups.firstOrNull { it.id == folderId } ?: return false
        if (groups.any { existing -> existing.keys.any { it.substringBefore('/') == key.substringBefore('/') } }) return false
        val members = FolderMembership.add(group.keys, key, allApps.map { it.key }.toSet())
        if (members == group.keys) return false
        saveFolders(groups.map { if (it.id == folderId) it.copy(keys = members) else it })
        if (key in dockKeys()) saveDock(dockKeys().filter { it != key })
        settings.hiddenApps = settings.hiddenApps - key
        previewOrder = null
        settings.order = currentOrder().filter { it != key }
        rebuild()
        return true
    }

    private fun renameFolder(app: AppInfo) {
        val id = folderId(app) ?: return
        val input = glassField(app.label)
        AlertDialog.Builder(this, R.style.Theme_Luncher_Dialog).setTitle("Folder name").setView(wrapField(input))
            .setPositiveButton("Save") { _, _ ->
                val name = input.text.toString().trim().take(40).ifEmpty { "Folder" }
                saveFolders(folders().map { if (it.id == id) it.copy(name = name) else it })
                rebuild()
            }.setNegativeButton("Cancel", null).show()
    }

    private fun ungroupFolder(app: AppInfo) {
        val group = folders().firstOrNull { it.id == folderId(app) } ?: return
        val order = currentOrder().toMutableList()
        val index = order.indexOf(app.key).let { if (it < 0) order.size else it }
        order.remove(app.key)
        order.addAll(index.coerceIn(0, order.size), group.keys.filter { it !in order })
        saveFolders(folders().filter { it.id != group.id })
        settings.hiddenApps = settings.hiddenApps - group.keys.toSet()
        previewOrder = null
        settings.order = order
        rebuild()
    }

    private fun removeFolderMember(app: AppInfo, key: String) {
        val group = folders().firstOrNull { it.id == folderId(app) } ?: return
        val remaining = group.keys.filter { it != key }
        val order = currentOrder().toMutableList()
        val index = order.indexOf(app.key).let { if (it < 0) order.size else it }
        if (remaining.size < 2) {
            order.remove(app.key)
            order.addAll(index.coerceIn(0, order.size), (remaining + key).filter { it !in order })
            saveFolders(folders().filter { it.id != group.id })
        } else {
            order.add((index + 1).coerceIn(0, order.size), key)
            saveFolders(folders().map { if (it.id == group.id) it.copy(keys = remaining) else it })
        }
        settings.hiddenApps = settings.hiddenApps - key
        previewOrder = null
        settings.order = order
        rebuild()
    }

    /** Commit removal only after the drag has a valid destination. */
    private fun detachFolderMemberForDrag(d: DragState): Boolean {
        val id = d.originFolderId ?: return true
        val groups = folders()
        val group = groups.firstOrNull { it.id == id } ?: return false
        val extraction = FolderExtraction.take(group.keys, d.app.key,
            folderComponent(id).flattenToString(), currentOrder()) ?: return false
        saveFolders(if (extraction.dissolve) groups.filter { it.id != id }
            else groups.map { if (it.id == id) it.copy(keys = extraction.remaining) else it })
        settings.hiddenApps = settings.hiddenApps - d.app.key
        previewOrder = null
        settings.order = extraction.order
        return true
    }

    private fun dropOnHome(d: DragState, rawX: Float, rawY: Float, onNewPage: Boolean = false) {
        val hit = gridHit(rawX, rawY, allowEdgeDrop = onNewPage)
        val targetApp = if (hit == null) null else hit.page.apps.getOrNull(hit.appIndex)?.first
        // The new page can still be laying out when the finger is released.
        val cell = hit?.cell ?: if (onNewPage) newPageCellAt(rawX, rawY) else null
        val targetSlot = cell?.let { slotIndexFor(pager.currentItem, it) }
        if (targetSlot == null) {
            previewOrder = null
            if (d.fromDock && folderId(d.app) == null) {
                // Pulled out of the dock onto open space: it leaves the dock (which shrinks to
                // fit) and lands in the first free spot on the Home Screen, like iOS.
                saveDock(dockKeys().filter { it != d.app.key })
                settings.hiddenApps = settings.hiddenApps - d.app.key
                settings.order = currentOrder().filter { it != d.app.key } + d.app.key
            } else {
                toast("Choose a free app space")
            }
            rebuild(); return
        }
        // Dropping back on the source folder leaves it unchanged.
        if (d.originFolderId != null && targetApp != null && folderId(targetApp) == d.originFolderId) {
            previewOrder = null
            rebuild(); return
        }
        if (!detachFolderMemberForDrag(d)) { previewOrder = null; rebuild(); return }
        if (hit != null && hit.centered && targetApp != null && putIntoFolder(d, targetApp)) return
        val order = currentOrder()
        // Free Icon Placement (feature 9) off: icons always fill in from the top, no gaps.
        val moved = if (targetApp == null && !settings.ios("freeplace"))
                order.filter { it != d.app.key && it != HomeGridOrder.EMPTY } + d.app.key
            else if (targetApp == null) HomeGridOrder.moveToEmpty(order, d.app.key, targetSlot)
            else HomeGridOrder.moveAround(order, d.app.key, targetApp.key, hit!!.localX > cellW() / 2f)
        if (d.fromDock) saveDock(dockKeys().filter { it != d.app.key })
        settings.hiddenApps = settings.hiddenApps - d.app.key
        previewOrder = null
        // Carried icons land right after the one you dropped, in the order you picked them.
        settings.order = if (carryOnDrop.isNotEmpty()) Ios.reorderStack(moved, d.app.key, carryOnDrop) else moved
        carryOnDrop = emptyList()
        rebuild()
    }

    /** Resolve a drop even if ViewPager2 has not attached the newly added page yet. */
    private fun newPageCellAt(rawX: Float, rawY: Float): Int? {
        val loc = IntArray(2)
        pager.getLocationOnScreen(loc)
        val width = cellW() * cols
        val x = rawX - loc[0] - dp(PAGE_PAD)
        val y = rawY - loc[1] - dp(6)
        if (x < -dp(28) || x >= width + dp(28) || y < 0 || y >= dp(CELL_H) * rowsPerPage()) return null
        val col = (x.coerceIn(0f, (width - 1).toFloat()) / cellW()).toInt()
        val row = (y / dp(CELL_H)).toInt()
        return row * cols + col
    }

    // ================================================================ gestures

    private fun onSwipeDown() {
        when (settings.swipeDown) {
            "search" -> openSearch()
            "notifications" -> openNotifications()
        }
    }

    private fun onSwipeUp() {
        when (settings.swipeUp) {
            "library" -> if (settings.libraryOn) pager.setCurrentItem(pages.size - 1, anim > 0f)
        }
    }

    private fun lockScreen() {
        if (Build.VERSION.SDK_INT >= 28 &&
            LuncherAccessibility.perform(AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN)
        ) return
        askForGestureHelper("Double-Tap to Lock")
    }

    private fun askForGestureHelper(feature: String) {
        showContextMenu(null, listOf(
            MenuItem("Turn on BLACKGATE LUNCHER Gestures for $feature…") {
                runCatching { startActivity(Intent(SysSettings.ACTION_ACCESSIBILITY_SETTINGS)) }
            },
            MenuItem("Not Now") {}
        ))
    }

    @SuppressLint("WrongConstant")
    private fun openNotifications() {
        if (LuncherAccessibility.perform(AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS)) return
        runCatching {
            val sbs = getSystemService("statusbar")
            val cls = Class.forName("android.app.StatusBarManager")
            cls.getMethod("expandNotificationsPanel").invoke(sbs)
        }.onFailure { openSearch() }
    }

    // ================================================================ App Switcher

    private fun openSwitcher() {
        // On the sideways Duo page, the switcher turns with it.
        if (::landscape.isInitialized && landscape.isShowing && settings.duoSwitcher) { landscape.openSwitcher(); return }
        val entries = switcherEntries()
        haptic(root, HapticFeedbackConstants.CONTEXT_CLICK)
        animateBlur(dp(24).toFloat(), dur(300))
        if (anim > 0f) {
            contentAnimate().scaleX(0.92f).scaleY(0.92f).alpha(0.6f).setDuration(dur(300)).setInterpolator(EASE).start()
        }
        switcher.show(entries, if (anim == 0f) 0.01f else anim, insetTop, insetBottom)
    }

    private fun switcherEntries(): List<AppSwitcher.Entry> {
        val byPkg = allApps.groupBy { it.packageName }
        val dismissed = { pkg: String -> prefs.getLong("sw_dismiss_$pkg", 0L) }
        if (SettingsActivity.usageAccessGranted(this)) {
            runCatching {
                val usm = getSystemService(UsageStatsManager::class.java)
                val end = System.currentTimeMillis()
                val stats = usm.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, end - 3L * 24 * 3600 * 1000, end)
                val last = HashMap<String, Long>()
                for (st in stats) {
                    if (st.lastTimeUsed <= 0L || st.totalTimeInForeground <= 0L) continue
                    if (st.packageName == packageName) continue
                    last[st.packageName] = maxOf(last[st.packageName] ?: 0L, st.lastTimeUsed)
                }
                return last.entries
                    .filter { (pkg, t) -> byPkg.containsKey(pkg) && t > dismissed(pkg) }
                    .sortedByDescending { it.value }
                    .take(15)
                    .mapNotNull { (pkg, t) -> byPkg[pkg]?.firstOrNull()?.let { AppSwitcher.Entry(it, t) } }
            }
        }
        val byKey = allApps.associateBy { it.key }
        return recentKeys().mapNotNull { k ->
            byKey[k]?.let { AppSwitcher.Entry(it, prefs.getLong("rt_$k", 0L)) }
        }
    }

    private fun dismissFromSwitcher(app: AppInfo) {
        prefs.edit()
            .putLong("sw_dismiss_${app.packageName}", System.currentTimeMillis())
            .putString(KEY_RECENT, recentKeys().filter { it != app.key }.joinToString("|"))
            .apply()
    }

    // ================================================================ Now Playing

    private fun hasNotificationAccess(): Boolean =
        NotificationManagerCompat.getEnabledListenerPackages(this).contains(packageName)

    private val listenerComponent by lazy { ComponentName(this, NotificationService::class.java) }

    private val sessionsListener = MediaSessionManager.OnActiveSessionsChangedListener { list -> pickSession(list) }

    private val mediaCallback = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) = updateMusic()
        override fun onPlaybackStateChanged(state: PlaybackState?) = updateMusic()
        override fun onSessionDestroyed() {
            mediaController?.unregisterCallback(this)
            mediaController = null
            updateMusic()
        }
    }

    private fun setupMedia() {
        if (!hasNotificationAccess()) {
            updateMusic()
            return
        }
        val msm = getSystemService(MediaSessionManager::class.java) ?: return
        runCatching {
            if (!mediaListening) {
                msm.addOnActiveSessionsChangedListener(sessionsListener, listenerComponent, mainHandler)
                mediaListening = true
            }
            pickSession(msm.getActiveSessions(listenerComponent))
        }
    }

    private fun pickSession(list: List<MediaController>?) {
        // Stay on the session you're controlling while it's still there and nothing else is playing
        // (a pause or a buffering blip must not hand the buttons to a different app's session).
        val cur = list?.firstOrNull { it.sessionToken == mediaController?.sessionToken }
        val playing = list?.firstOrNull { MediaPolicy.active(it.playbackState?.state) }
        val chosen = if (cur != null && (MediaPolicy.active(cur.playbackState?.state) || playing == null)) cur
            else playing ?: cur ?: list?.firstOrNull()
        if (chosen?.sessionToken != mediaController?.sessionToken) {
            mediaPending.clear()
            mediaController?.unregisterCallback(mediaCallback)
            mediaController = chosen
            chosen?.registerCallback(mediaCallback, mainHandler)
        }
        updateMusic()
    }

    private fun updateMusic() {
        refreshIslandMusic()
        val v = musicViews ?: return
        val c = mediaController
        val meta = c?.metadata
        when {
            !hasNotificationAccess() -> {
                v.body.visibility = View.INVISIBLE
                v.hint.visibility = View.VISIBLE
                v.hint.text = "Tap to show your music here"
                v.bg.setImageDrawable(null)
            }
            (c == null || meta == null) && settings.musicKeepLast && prefs.getString("last_song_title", null) != null -> {
                // Music stopped (or the phone just started): keep the last song, ready to resume.
                v.body.visibility = View.VISIBLE
                v.hint.visibility = View.GONE
                v.title.text = prefs.getString("last_song_title", "")
                v.artist.text = prefs.getString("last_song_artist", "")
                val art = lastSongArt()
                applyPlayerTone(art)
                if (art != null) { v.art.clearColorFilter(); v.art.setImageBitmap(art); v.bg.setImageBitmap(art) }
                else { v.art.setImageResource(R.drawable.ic_music); v.art.setColorFilter(0xB3FFFFFF.toInt()); v.bg.setImageDrawable(null) }
                val pkg = prefs.getString("last_song_pkg", null)
                v.source.text = pkg?.let { p -> runCatching { packageManager.getApplicationLabel(packageManager.getApplicationInfo(p, 0)) }.getOrNull() } ?: ""
                v.play.setImageResource(R.drawable.ic_play)
            }
            c == null || meta == null -> {
                v.body.visibility = View.INVISIBLE
                v.hint.visibility = View.VISIBLE
                v.hint.text = "Not Playing"
                v.bg.setImageDrawable(null)
            }
            else -> {
                v.body.visibility = View.VISIBLE
                v.hint.visibility = View.GONE
                v.title.text = meta.getString(MediaMetadata.METADATA_KEY_TITLE)
                    ?: meta.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE) ?: "Unknown"
                v.artist.text = meta.getString(MediaMetadata.METADATA_KEY_ARTIST)
                    ?: meta.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST) ?: ""
                val art = meta.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
                    ?: meta.getBitmap(MediaMetadata.METADATA_KEY_ART)
                    ?: meta.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
                applyPlayerTone(art)
                if (art != null) {
                    v.art.clearColorFilter()
                    v.art.setImageBitmap(art)
                    v.bg.setImageBitmap(art)
                } else {
                    v.art.setImageResource(R.drawable.ic_music)
                    v.art.setColorFilter(0xB3FFFFFF.toInt())
                    v.bg.setImageDrawable(null)
                }
                v.source.text = runCatching {
                    packageManager.getApplicationLabel(packageManager.getApplicationInfo(c.packageName, 0))
                }.getOrNull() ?: ""
                rememberSong(v.title.text.toString(), v.artist.text.toString(), c.packageName, art)
                // Same answer as the island (incl. a tap still waiting for the app to confirm).
                val playing = shownPlaying(c)
                v.play.setImageResource(if (playing) R.drawable.ic_pause else R.drawable.ic_play)
            }
        }
        // Vinyl player: the record spins only while music plays.
        vinylSpin?.let { a ->
            // Only what the app has confirmed (never spins on a tap that hasn't taken effect).
            val playing = MediaPolicy.active(mediaController?.playbackState?.state)
            if (playing) { if (a.isPaused) a.resume() else if (!a.isStarted) a.start() } else if (a.isRunning) a.pause()
        }
    }

    /** Remember the song so the widget can keep showing it after the music stops. */
    private fun rememberSong(title: String, artist: String, pkg: String, art: android.graphics.Bitmap?) {
        GilbertMemory.song(this, title, artist)
        val changed = prefs.getString("last_song_title", null) != title || prefs.getString("last_song_pkg", null) != pkg
        if (!changed) return
        prefs.edit().putString("last_song_title", title).putString("last_song_artist", artist).putString("last_song_pkg", pkg).apply()
        lastArtCache = art
        val f = java.io.File(filesDir, "last_song_art.png")
        if (art == null) { f.delete(); return }
        val copy = runCatching { android.graphics.Bitmap.createScaledBitmap(art, minOf(art.width, 400), minOf(art.height, 400), true) }.getOrNull() ?: return
        Thread { runCatching { f.outputStream().use { copy.compress(android.graphics.Bitmap.CompressFormat.PNG, 90, it) } } }.start()
    }
    private var lastArtCache: android.graphics.Bitmap? = null
    private fun lastSongArt(): android.graphics.Bitmap? = lastArtCache ?: runCatching {
        android.graphics.BitmapFactory.decodeFile(java.io.File(filesDir, "last_song_art.png").path)
    }.getOrNull()?.also { lastArtCache = it }

    /** Send a play / next / previous key to the phone's last music app (when no player is active). */
    private fun mediaKey(code: Int) {
        val am = getSystemService(android.media.AudioManager::class.java) ?: return
        runCatching {
            am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
            am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
        }
    }

    private fun togglePlay() {
        val c = mediaController ?: run {
            // Nothing active: resume the last song in its app.
            mediaKey(KeyEvent.KEYCODE_MEDIA_PLAY)
            musicViews?.play?.setImageResource(R.drawable.ic_pause)
            return
        }
        toggleOn(c)
    }

    /** A tap on Play/Pause that the music app hasn't confirmed yet (coalesces rapid taps). */
    private val mediaPending = MediaPolicy.Pending(2000L)
    private fun shownPlaying(c: MediaController) =
        mediaPending.shown(MediaPolicy.active(c.playbackState?.state), SystemClock.uptimeMillis())

    /**
     * Play/Pause sent once, to this exact session, using only what the app supports. The island and
     * widget show the wish straight away; if the app doesn't follow within 2 s they show the truth.
     */
    private fun toggleOn(c: MediaController) {
        val st = c.playbackState
        val want = mediaPending.tap(MediaPolicy.active(st?.state), SystemClock.uptimeMillis())
        runCatching {
            when (MediaPolicy.command(want, st?.actions ?: 0L)) {
                MediaPolicy.Cmd.PAUSE -> c.transportControls.pause()
                MediaPolicy.Cmd.PLAY -> c.transportControls.play()
                MediaPolicy.Cmd.STOP -> c.transportControls.stop()
                MediaPolicy.Cmd.BUTTON -> {
                    val code = if (want) KeyEvent.KEYCODE_MEDIA_PLAY else KeyEvent.KEYCODE_MEDIA_PAUSE
                    c.dispatchMediaButtonEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
                    c.dispatchMediaButtonEvent(KeyEvent(KeyEvent.ACTION_UP, code))
                }
            }
        }
        updateMusic()
        mainHandler.postDelayed({
            if (c.sessionToken == mediaController?.sessionToken &&
                mediaPending.timedOut(MediaPolicy.active(c.playbackState?.state), SystemClock.uptimeMillis())) {
                mediaPending.clear()
                toast(if (want) "The music app didn't start playing" else "The music app didn't pause")
                updateMusic()
            }
        }, 2100L)
    }

    private fun musicTapped(from: View) {
        when {
            !hasNotificationAccess() -> runCatching {
                startActivity(Intent(SysSettings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                toast("Turn on BLACKGATE LUNCHER to see music and badges")
            }
            mediaController != null -> {
                val launch = packageManager.getLaunchIntentForPackage(mediaController!!.packageName)
                if (launch != null) openIntent(launch, from)
            }
            settings.musicKeepLast && prefs.getString("last_song_pkg", null) != null -> {
                val launch = packageManager.getLaunchIntentForPackage(prefs.getString("last_song_pkg", null)!!)
                if (launch != null) openIntent(launch, from)
                else openIntent(Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_MUSIC), from)
            }
            else -> openIntent(Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_MUSIC), from)
        }
    }

    // ================================================================ photos

    private fun photoTapped(id: String, anchor: View) {
        if (prefs.getString("photo_$id", null) == null) pickPhoto(id) else showPhotoMenu(id, anchor)
    }

    @Suppress("DEPRECATION")
    private fun pickPhoto(id: String) {
        pendingPhotoId = id
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "image/*"
        }
        runCatching { startActivityForResult(i, REQ_PHOTO) }
            .onFailure { toast("No photo picker available") }
    }

    private fun showPhotoMenu(id: String, anchor: View) {
        val bw = prefs.getBoolean("photo_bw_$id", true)
        val items = mutableListOf(
            MenuItem("Choose Photo") { pickPhoto(id) },
            MenuItem(if (bw) "Show in Color" else "Black & White") {
                prefs.edit().putBoolean("photo_bw_$id", !bw).apply(); refreshPages()
            },
            MenuItem(if (prefs.getBoolean("photo_spatial_$id", true)) "Turn Off Spatial Scene" else "Turn On Spatial Scene") {
                prefs.edit().putBoolean("photo_spatial_$id", !prefs.getBoolean("photo_spatial_$id", true)).apply()
                refreshPages()
            }
        )
        if (prefs.getString("photo_$id", null) != null) {
            items += MenuItem("Remove Photo", destructive = true) {
                prefs.edit().remove("photo_$id").apply()
                photoCache.remove(id)
                refreshPages()
            }
        }
        items += MenuItem("Edit Home Screen") { enterEditMode() }
        showContextMenu(anchor, items)
    }

    private fun decodeSampled(uri: Uri, maxPx: Int): Bitmap? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= maxPx && bounds.outHeight / (sample * 2) >= maxPx) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
    }.getOrNull()

    // ================================================================ context menu (iOS-style)

    private class MenuItem(val title: String, val destructive: Boolean = false, val action: () -> Unit)

    /** Round button in the row at the top of an app's long-press menu. */
    private class MenuQuickAction(val title: String, val icon: Int, val destructive: Boolean = false, val action: () -> Unit)

    private fun showContextMenu(anchor: View?, items: List<MenuItem>, lift: Boolean = true, quick: List<MenuQuickAction> = emptyList(),
                                backdrop: Pair<Bitmap, IntArray>? = null, onClose: (() -> Unit)? = null) {
        if (menuLayer != null) dismissMenu(immediate = true)
        haptic(anchor ?: root)

        val layer = FrameLayout(this).apply {
            setBackgroundColor(Color.argb(if (backdrop != null) 150 else 70, 0, 0, 0))
            alpha = 0f
            isClickable = true
            setOnClickListener { dismissMenu() }
        }
        menuOnClose = onClose
        // An open folder stays visible behind the menu, so the two read as one screen.
        if (backdrop != null) runCatching {
            val rootLoc = IntArray(2); root.getLocationOnScreen(rootLoc)
            layer.addView(ImageView(this).apply { setImageBitmap(backdrop.first) },
                FrameLayout.LayoutParams(backdrop.first.width, backdrop.first.height).apply {
                    leftMargin = backdrop.second[0] - rootLoc[0]; topMargin = backdrop.second[1] - rootLoc[1]
                })
        }

        var anchorX = root.width / 2
        var anchorY = root.height / 2
        var anchorW = 0
        var anchorH = 0
        if (anchor != null && anchor.isAttachedToWindow && anchor.width > 0) {
            val loc = IntArray(2)
            val rootLoc = IntArray(2)
            anchor.getLocationOnScreen(loc)
            root.getLocationOnScreen(rootLoc)
            anchorX = loc[0] - rootLoc[0]
            anchorY = loc[1] - rootLoc[1]
            anchorW = anchor.width
            anchorH = anchor.height
            if (lift) runCatching {
                anchor.scaleX = 1f; anchor.scaleY = 1f; anchor.alpha = 1f
                val bmp = anchor.drawToBitmap()
                val preview = ImageView(this).apply {
                    setImageBitmap(bmp)
                    outlineProvider = roundedOutline(if (anchor.width > dp(iconDp + 10)) 22f else null)
                    clipToOutline = true
                    elevation = dp(12).toFloat()
                }
                layer.addView(preview, FrameLayout.LayoutParams(anchor.width, anchor.height).apply {
                    leftMargin = anchorX; topMargin = anchorY
                })
                if (anim > 0f) {
                    preview.animate().scaleX(1.08f).scaleY(1.08f).setDuration(dur(320)).setInterpolator(SPRING).start()
                }
            }
        }

        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = Glass.menu(this@MainActivity, 14f)
            outlineProvider = roundedOutline(14f)
            clipToOutline = true
            elevation = dp(16).toFloat()
        }
        if (quick.isNotEmpty()) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(dp(6), dp(10), dp(6), dp(8))
            }
            for (q in quick) {
                val tint = if (q.destructive) 0xFFFF453A.toInt() else Color.WHITE
                val cell = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER_HORIZONTAL
                    contentDescription = q.title
                    isClickable = true
                    background = android.graphics.drawable.RippleDrawable(
                        android.content.res.ColorStateList.valueOf(0x22FFFFFF), null, null
                    )
                    setOnClickListener {
                        dismissMenu()
                        mainHandler.postDelayed({ q.action() }, dur(140).coerceAtLeast(1))
                    }
                }
                cell.addView(ImageView(this).apply {
                    setImageResource(q.icon)
                    imageTintList = android.content.res.ColorStateList.valueOf(tint)
                    background = Glass.circle(if (q.destructive) 0x33FF453A else 0x26FFFFFF)
                    setPadding(dp(10), dp(10), dp(10), dp(10))
                }, LinearLayout.LayoutParams(dp(42), dp(42)))
                cell.addView(TextView(this).apply {
                    text = q.title
                    textSize = 11f
                    gravity = Gravity.CENTER
                    maxLines = 1
                    setTextColor(tint)
                }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = dp(4) })
                row.addView(cell, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            }
            panel.addView(row, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            if (items.isNotEmpty()) panel.addView(View(this).apply { setBackgroundColor(0x2EFFFFFF) },
                LinearLayout.LayoutParams(MATCH_PARENT, maxOf(1, dp(0.6f))))
        }
        items.forEachIndexed { i, item ->
            if (i > 0) panel.addView(View(this).apply { setBackgroundColor(0x2EFFFFFF) },
                LinearLayout.LayoutParams(MATCH_PARENT, maxOf(1, dp(0.6f))))
            panel.addView(TextView(this).apply {
                text = item.title
                textSize = 16f
                setTextColor(if (item.destructive) 0xFFFF453A.toInt() else Color.WHITE)
                setPadding(dp(16), dp(13), dp(16), dp(13))
                setOnClickListener {
                    dismissMenu()
                    mainHandler.postDelayed({ item.action() }, dur(140).coerceAtLeast(1))
                }
                background = android.graphics.drawable.RippleDrawable(
                    android.content.res.ColorStateList.valueOf(0x22FFFFFF), null, null
                )
            }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        }

        val menuW = dp(260)
        panel.measure(
            View.MeasureSpec.makeMeasureSpec(menuW, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        val menuH = panel.measuredHeight
        val gap = dp(12)
        val margin = dp(14)
        val hasAnchor = anchor != null && anchorW > 0
        val below = anchorY + anchorH + gap + menuH < root.height - dp(40)
        val top = if (!hasAnchor) (root.height - menuH) / 2
        else if (below) anchorY + anchorH + gap else (anchorY - gap - menuH).coerceAtLeast(margin)
        val left = if (!hasAnchor) (root.width - menuW) / 2
        else anchorX.coerceIn(margin, (root.width - menuW - margin).coerceAtLeast(margin))
        layer.addView(panel, FrameLayout.LayoutParams(menuW, WRAP_CONTENT).apply {
            leftMargin = left; topMargin = top
        })

        root.addView(layer, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        menuLayer = layer

        if (anim > 0f) {
            panel.pivotX = (anchorX + anchorW / 2f - left).coerceIn(0f, menuW.toFloat())
            panel.pivotY = if (below || !hasAnchor) 0f else menuH.toFloat()
            panel.alpha = 0f
            Motion.scaleTo(panel, 1f, Motion.BOUNCY, start = 0.4f)
            Motion.alphaTo(panel, 1f, Motion.SNAPPY)
            layer.animate().alpha(1f).setDuration(dur(200)).setInterpolator(EASE).start()
            contentAnimate().scaleX(0.97f).scaleY(0.97f).setDuration(dur(260)).setInterpolator(EASE).start()
        } else {
            layer.alpha = 1f
        }
        animateBlur(dp(22).toFloat(), dur(260))
    }

    private fun dismissMenu(immediate: Boolean = false) {
        val layer = menuLayer ?: return
        menuLayer = null
        menuOnClose?.let { cb ->
            menuOnClose = null
            mainHandler.postDelayed({ cb() }, dur(140).coerceAtLeast(1) + 30)
        }
        val fast = immediate || anim == 0f
        animateBlur(0f, if (fast) 1 else dur(220))
        contentAnimate().scaleX(1f).scaleY(1f).setDuration(if (fast) 1 else dur(260)).setInterpolator(EASE).start()
        if (fast) {
            root.removeView(layer)
            return
        }
        layer.animate().alpha(0f).setDuration(dur(180)).setInterpolator(EASE)
            .withEndAction { root.removeView(layer) }.start()
    }

    // ================================================================ search

    private lateinit var searchResultsView: CappedRecycler
    // Spotlight pop-up (Settings › Search · Focus · Extras › Spotlight Pop-Up): the field, results and
    // recent apps sit in one floating glass card, centred in the space above the keyboard.
    private lateinit var spotCard: LinearLayout
    // Holds the card plus the round ✕ that floats just off its top-right corner.
    private lateinit var spotWrap: FrameLayout
    private lateinit var spotClose: TextView
    private lateinit var spotTop: View
    private lateinit var spotBottom: View
    private lateinit var spotRecents: SpotlightRecents
    private lateinit var spotBar: SpotlightLogoBar
    private lateinit var searchCancel: TextView
    private var spotlightOn = false
    // Search motion: one progress value (0 Home … 1 open) drives Home, the dim layer and the card.
    private var searchP = 0f
    private var revealAnim: ValueAnimator? = null
    private var spotCascaded = false
    private lateinit var searchRow: View
    private lateinit var searchClearBtn: TextView
    private lateinit var spotBadges: HorizontalScrollView
    private lateinit var spotBadgeRow: LinearLayout
    private var cardOrderSpot: Boolean? = null
    // Swipe-to-Search tracking (0 idle, 1 watching, 2 dragging).
    private var sdState = 0
    private var sdOpening = true
    private var sdEither = false
    private var sdX = 0f; private var sdY = 0f; private var sdLockY = 0f; private var sdStartP = 0f
    private var sdVt: android.view.VelocityTracker? = null

    /** Search opening: the heading, then each row, fades up 14 dp — 22 ms apart, Apple ease. */
    private fun cascadeSearchRows() {
        searchHeader.alpha = 0f; searchHeader.translationY = dp(10).toFloat()
        searchHeader.animate().alpha(1f).translationY(0f).setStartDelay(dur(40)).setDuration(dur(300)).setInterpolator(EASE).start()
        searchResultsView.post {
            for (i in 0 until searchResultsView.childCount) {
                val v = searchResultsView.getChildAt(i)
                v.animate().cancel()
                v.alpha = 0f; v.translationY = dp(14).toFloat()
                v.animate().alpha(1f).translationY(0f).setStartDelay(dur(70L + 22L * i)).setDuration(dur(340))
                    .setInterpolator(EASE).start()
            }
        }
    }

    private fun markSearching(on: Boolean) {
        if (::island.isInitialized) island.setSearching(on)
        ToolsBar.current?.setSearching(on)
        searchingNow = on; tapZone?.setHidden(if (on) true else GameState.playing)
        updateGilbertMood()
    }

    /** Spotlight: everything ready at progress 0 (Home untouched), keyboard hidden until the field is tapped. */
    private fun prepareSpotlight() {
        markSearching(true)
        applySearchStyle(true)
        searchField.setText("")
        searchExtras.removeAllViews()
        calcRow.visibility = View.GONE
        refreshSpotRecents(); refreshSpotBadges()
        filterSearch("")
        searchResultsView.stopScroll(); searchResultsView.scrollToPosition(0)
        revealAnim?.cancel()
        Motion.cancel(content); content.animate().cancel()
        Motion.cancel(spotWrap); spotWrap.animate().cancel(); spotWrap.scaleX = 1f; spotWrap.scaleY = 1f
        searchOverlay.animate().cancel(); searchOverlay.alpha = 1f; searchOverlay.translationY = 0f
        appleKeys.visibility = View.GONE
        searchField.showSoftInputOnFocus = !settings.builtInKeyboard
        searchField.clearFocus(); spotCard.requestFocus()
        imm().hideSoftInputFromWindow(searchField.windowToken, 0)
        spotCascaded = false
        searchOverlay.visibility = View.VISIBLE
        searchOverlay.post { fitSpotlight() }
    }

    /** Poses Home, the dim layer and the card for progress [p] (see [SearchReveal]). */
    private fun applyReveal(p: Float) {
        searchP = p
        val dens = resources.displayMetrics.density
        content.alpha = SearchReveal.homeAlpha(p)
        val sc = SearchReveal.homeScale(p); content.scaleX = sc; content.scaleY = sc
        searchOverlay.setBackgroundColor(Color.argb((SearchReveal.dim(p) * 255).toInt(), 0, 0, 0))
        spotWrap.alpha = SearchReveal.panelAlpha(p)
        spotWrap.translationY = SearchReveal.panelLiftDp(p) * dens
        val ra = SearchReveal.rowAlpha(p); val rl = SearchReveal.rowLiftDp(p) * dens
        for (v in arrayOf<View>(spotBadges, spotBar, spotRecents)) { v.alpha = ra; v.translationY = rl }
        val ca = SearchReveal.remap(p, 0.5f, 1f)
        spotClose.alpha = ca; spotClose.scaleX = 0.6f + 0.4f * ca; spotClose.scaleY = spotClose.scaleX
        if (p >= 0.4f && !spotCascaded) {
            spotCascaded = true
            if (settings.searchCascade && anim > 0f) { if (useLogoBar()) spotBar.cascade { dur(it) } else spotRecents.cascade({ dur(it) }, EASE) }
        }
        if (p < 0.05f) spotCascaded = false
    }

    /** Eases from the current pose to [target] (1 open, 0 Home) — the same motion for every case. */
    private fun settleSearch(target: Float) {
        revealAnim?.cancel()
        val from = searchP
        if (anim == 0f || kotlin.math.abs(from - target) < 0.001f) { applyReveal(target); onSearchSettled(target); return }
        revealAnim = ValueAnimator.ofFloat(from, target).apply {
            duration = dur(SearchReveal.settleMs(from, target))
            interpolator = EASE
            addUpdateListener { applyReveal(it.animatedValue as Float) }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                var cancelled = false
                override fun onAnimationCancel(a: android.animation.Animator) { cancelled = true }
                override fun onAnimationEnd(a: android.animation.Animator) { if (!cancelled) onSearchSettled(target) }
            })
            start()
        }
    }

    private fun onSearchSettled(target: Float) {
        if (target >= 1f) {
            if (settings.searchKeyboardNow) { searchField.requestFocus(); showSearchKeyboard() }
        } else finishSpotlightClose()
    }

    private fun finishSpotlightClose() {
        revealAnim?.cancel(); revealAnim = null
        searchOverlay.visibility = View.GONE
        searchP = 0f
        content.alpha = 1f; content.scaleX = 1f; content.scaleY = 1f
        spotWrap.alpha = 1f; spotWrap.translationY = 0f
    }

    /** Shows the keyboard for the field: the launcher's own (Built-in Keyboard) or the phone's. */
    private fun showSearchKeyboard() {
        if (settings.builtInKeyboard) {
            imm().hideSoftInputFromWindow(searchField.windowToken, 0)
            if (appleKeys.visibility != View.VISIBLE) {
                applyKeyboardSize()
                appleKeys.reset(); appleKeys.visibility = View.VISIBLE
                if (anim > 0f) appleKeys.animateIn() else { appleKeys.alpha = 1f; appleKeys.translationY = 0f }
                searchOverlay.post { fitSpotlight() }
            }
        } else {
            appleKeys.visibility = View.GONE
            searchField.post { imm().showSoftInput(searchField, InputMethodManager.SHOW_IMPLICIT) }
        }
    }

    private fun hideSearchKeyboard() {
        imm().hideSoftInputFromWindow(searchField.windowToken, 0)
        if (::appleKeys.isInitialized && appleKeys.visibility == View.VISIBLE) {
            if (anim > 0f) appleKeys.animate().translationY(dp(80).toFloat()).alpha(0f).setDuration(dur(180)).setInterpolator(EASE)
                .withEndAction { appleKeys.visibility = View.GONE; fitSpotlight() }.start()
            else { appleKeys.visibility = View.GONE; fitSpotlight() }
        }
    }

    private fun inside(v: View, ev: MotionEvent): Boolean {
        if (v.visibility != View.VISIBLE || !v.isShown) return false
        val l = IntArray(2); v.getLocationOnScreen(l)
        return ev.rawX >= l[0] && ev.rawX <= l[0] + v.width && ev.rawY >= l[1] && ev.rawY <= l[1] + v.height
    }

    /**
     * Swipe-to-Search: after the touch slop, a downward swipe on Home drives the reveal (160 dp = fully
     * open); an upward swipe on the open card (not in the results or the app bar) drives it back. A new
     * touch during a settle picks it up from where it is. Release: fling ≥ 900 dp/s, else the 0.45 mark.
     */
    private fun handleSearchDrag(ev: MotionEvent): Boolean {
        if (!settings.spotlightSearch || !settings.searchDrag) return false
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                sdState = 0; sdVt?.recycle(); sdVt = null
                val shown = searchOverlay.visibility == View.VISIBLE && spotlightOn
                if (shown) {
                    sdEither = revealAnim?.isRunning == true
                    // Closing drags start on the card's header (badges + field) or outside the card; the
                    // results and app tiles keep their own scrolling and sliding.
                    val header = inside(searchRow, ev) || inside(spotBadges, ev) || !inside(spotCard, ev)
                    if (!sdEither && !header) return false
                    if (inside(searchResultsView, ev)) return false
                    sdOpening = false
                } else {
                    val wants = if (settings.searchSwipeUp) true else settings.swipeDown == "search"
                    if (!wants || overlayOpen() || editMode || drag != null || widgetDrag != null) return false
                    if (::island.isInitialized && island.hit(ev.rawX, ev.rawY)) return false
                    if (SmartStackView.touching) return false
                    if (pages.getOrNull(pager.currentItem) is Page.Library) return false
                    if (!settings.searchSwipeUp && settings.ios("nc") && ev.rawY < root.height * 0.22f) return false
                    // Upward: leave the system's bottom gesture strip alone.
                    if (settings.searchSwipeUp && ev.rawY > root.height - insetBottom - dp(24)) return false
                    sdOpening = true; sdEither = false
                }
                sdState = 1; sdX = ev.rawX; sdY = ev.rawY
                sdVt = android.view.VelocityTracker.obtain().also { it.addMovement(ev) }
                return false
            }
            MotionEvent.ACTION_MOVE -> {
                if (sdState == 0) return false
                sdVt?.addMovement(ev)
                if (sdState == 1) {
                    val dx = ev.rawX - sdX; val dy = ev.rawY - sdY
                    if (hypot(dx, dy) < android.view.ViewConfiguration.get(this).scaledTouchSlop) return false
                    val vertical = abs(dy) > abs(dx) * 1.3f
                    val sy = sdSign() * dy   // > 0 = towards open
                    val ok = vertical && (sdEither || (sdOpening && sy > 0) || (!sdOpening && sy < 0))
                    if (!ok) { sdState = 0; sdVt?.recycle(); sdVt = null; return false }
                    // Locked to the vertical axis: from here the finger drives Search.
                    sdState = 2; sdLockY = ev.rawY
                    cancelHomeHold()
                    val cancel = MotionEvent.obtain(ev).apply { action = MotionEvent.ACTION_CANCEL }
                    super.dispatchTouchEvent(cancel); cancel.recycle()
                    revealAnim?.cancel()
                    if (searchOverlay.visibility != View.VISIBLE || !spotlightOn) { prepareSpotlight(); applyReveal(0f) }
                    else { markSearching(true); if (sy < 0) hideSearchKeyboard() }
                    sdStartP = searchP
                }
                applyReveal(SearchReveal.progress(sdStartP, sdSign() * (ev.rawY - sdLockY) / resources.displayMetrics.density))
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val was = sdState; sdState = 0
                val vt = sdVt; sdVt = null
                if (was != 2) { vt?.recycle(); return false }
                val d = resources.displayMetrics.density
                vt?.addMovement(ev); vt?.computeCurrentVelocity(1000)
                val vy = sdSign() * (vt?.yVelocity ?: 0f) / d
                vt?.recycle()
                val target = if (ev.actionMasked == MotionEvent.ACTION_CANCEL) (if (searchP >= SearchReveal.OPEN_AT) 1f else 0f)
                    else SearchReveal.settleTarget(searchP, vy, sdSign() * (ev.rawY - sdLockY) / d)
                if (target >= 1f) { markSearching(true); settleSearch(1f) } else closeSearch()
                return true
            }
        }
        return sdState == 2
    }

    private var shownBadgePkgs = emptySet<String>()

    /** Search badges for [pkgs] count as seen (Settings › Search › Hide Seen Badges). */
    private fun markBadgesSeen(pkgs: Collection<String>) {
        if (!settings.spotlightBadgesHideSeen || pkgs.isEmpty()) return
        val counts = HashMap(NotificationService.counts)
        val seen = BadgeSeen.markSeen(BadgeSeen.parse(prefs.getString(KEY_BADGE_SEEN, "")), counts, pkgs)
        prefs.edit().putString(KEY_BADGE_SEEN, BadgeSeen.format(seen)).apply()
    }

    /** +1 when a downward swipe opens Search, −1 when Swipe Up Opens Search is on. */
    private fun sdSign() = if (settings.searchSwipeUp) -1f else 1f

    /** Apps with notifications right now, as small logos with counts (needs notification access). */
    private fun refreshSpotBadges() {
        spotBadgeRow.removeAllViews()
        if (!settings.spotlightBadges || !hasNotificationAccess()) { spotBadges.visibility = View.GONE; return }
        val byPkg = allApps.groupBy { it.packageName }
        val counts = HashMap(NotificationService.counts)
        val shown = if (settings.spotlightBadgesHideSeen) {
            val seen = BadgeSeen.reconcile(counts, BadgeSeen.parse(prefs.getString(KEY_BADGE_SEEN, "")))
            prefs.edit().putString(KEY_BADGE_SEEN, BadgeSeen.format(seen)).apply()
            BadgeSeen.visible(counts, seen)
        } else counts.filterValues { it > 0 }
        val items = shown.entries.sortedByDescending { it.value }
            .mapNotNull { e -> byPkg[e.key]?.firstOrNull()?.let { it to e.value } }.take(10)
        shownBadgePkgs = items.map { it.first.packageName }.toSet()
        spotBadges.visibility = if (items.isEmpty()) View.GONE else View.VISIBLE
        for ((i, pair) in items.withIndex()) {
            val (app, n) = pair
            val chip = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(5), dp(4), dp(9), dp(4))
                background = GradientDrawable().apply { cornerRadius = dp(14).toFloat(); setColor(0x24FFFFFF) }
                contentDescription = "${app.label}, $n notifications"
                setOnClickListener { v ->
                    // Opened: this badge is seen — it slips away, then the app opens.
                    markBadgesSeen(listOf(app.packageName))
                    val chip = this
                    if (anim > 0f) chip.animate().alpha(0f).scaleX(0.6f).scaleY(0.6f).setDuration(dur(160)).setInterpolator(EASE)
                        .withEndAction { (chip.parent as? android.view.ViewGroup)?.removeView(chip); if (spotBadgeRow.childCount == 0) spotBadges.visibility = View.GONE }.start()
                    launch(app, v)
                }
                setOnTouchListener(pressEffect(this, 0.92f))
            }
            chip.addView(ImageView(this).apply { setImageBitmap(app.icon) }, LinearLayout.LayoutParams(dp(20), dp(20)))
            chip.addView(TextView(this).apply {
                text = if (n > 99) "99+" else "$n"; setTextColor(Color.WHITE); textSize = 12f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL); setPadding(dp(6), 0, 0, 0)
            })
            spotBadgeRow.addView(chip, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { if (i > 0) leftMargin = dp(8) })
        }
    }

    /** Spotlight keeps app and web actions right under the field; extras (photos, settings…) follow. */
    private fun orderSearchCard(spot: Boolean) {
        if (cardOrderSpot == spot) return
        cardOrderSpot = spot
        val order = if (spot) listOf(spotBadges, searchRow, calcRow, searchHeader, searchResultsView, webRow, searchExtras, spotRecents, spotBar)
            else listOf(spotBadges, searchRow, calcRow, searchExtras, searchHeader, searchResultsView, webRow, spotRecents, spotBar)
        val params = order.associateWith { it.layoutParams }
        val lt = searchOverlay.layoutTransition; searchOverlay.layoutTransition = null
        spotCard.removeAllViews()
        for (v in order) spotCard.addView(v, params[v])
        searchOverlay.layoutTransition = lt
    }

    private fun openSearch() {
        if (settings.spotlightSearch) {
            if (searchOverlay.visibility == View.VISIBLE && spotlightOn) { markSearching(true); settleSearch(1f); return }
            prepareSpotlight()
            applyReveal(0f)
            settleSearch(1f)
            return
        }
        markSearching(true)
        applySearchStyle(false)
        searchField.setText("")
        // Start clean every time: nothing left over from the last search can shift the list.
        searchExtras.removeAllViews()
        calcRow.visibility = View.GONE
        filterSearch("")
        searchResultsView.stopScroll(); searchResultsView.scrollToPosition(0)
        searchOverlay.visibility = View.VISIBLE
        if (spotlightOn) refreshSpotRecents()
        if (anim > 0f && settings.searchCascade) { if (spotlightOn) { if (useLogoBar()) spotBar.cascade { dur(it) } else spotRecents.cascade({ dur(it) }, EASE) } else cascadeSearchRows() }
        if (anim > 0f && spotlightOn) {
            // Pops up in the middle: the card grows in from slightly smaller while Home blurs behind it.
            searchOverlay.alpha = 0f; searchOverlay.translationY = 0f
            searchOverlay.animate().alpha(1f).setDuration(dur(240)).setInterpolator(EASE).start()
            spotWrap.pivotX = (root.width / 2f); spotWrap.pivotY = 0f
            spotWrap.scaleX = 0.9f; spotWrap.scaleY = 0.9f; spotWrap.translationY = dp(18).toFloat()
            Motion.scaleTo(spotWrap, 1f, Motion.FLUID)
            spotWrap.animate().translationY(0f).setDuration(dur(420)).setInterpolator(EASE).start()
            // The ✕ pops in just after the card, with a small bounce.
            spotClose.scaleX = 0f; spotClose.scaleY = 0f; spotClose.alpha = 0f
            spotClose.postDelayed({ Motion.scaleTo(spotClose, 1f, Motion.BOUNCY); Motion.alphaTo(spotClose, 1f, Motion.FLUID) }, dur(140))
            // Home's apps and dock fade almost away (and blur) behind the card.
            contentAnimate().scaleX(0.92f).scaleY(0.92f).alpha(0.12f).setDuration(dur(340)).setInterpolator(EASE).start()
        } else if (anim > 0f) {
            searchOverlay.alpha = 0f
            searchOverlay.translationY = -dp(30).toFloat()
            searchOverlay.animate().alpha(1f).translationY(0f).setDuration(dur(320)).setInterpolator(EASE).start()
            contentAnimate().scaleX(0.94f).scaleY(0.94f).setDuration(dur(320)).setInterpolator(EASE).start()
        } else {
            searchOverlay.alpha = 1f
            searchOverlay.translationY = 0f
        }
        animateBlur(dp(26).toFloat(), dur(320), force = spotlightOn)
        if (spotlightOn && anim == 0f) { content.alpha = 0.12f; spotClose.scaleX = 1f; spotClose.scaleY = 1f; spotClose.alpha = 1f }
        val own = settings.builtInKeyboard
        searchField.showSoftInputOnFocus = !own
        searchField.requestFocus()
        if (own) {
            imm().hideSoftInputFromWindow(searchField.windowToken, 0)
            applyKeyboardSize()
            appleKeys.reset(); appleKeys.visibility = View.VISIBLE
            if (anim > 0f) appleKeys.animateIn() else { appleKeys.alpha = 1f; appleKeys.translationY = 0f }
        } else {
            appleKeys.visibility = View.GONE
            searchField.postDelayed({
                imm().showSoftInput(searchField, InputMethodManager.SHOW_IMPLICIT)
            }, 150)
        }
    }

    /** Key height, how high it sits and how wide it is (Settings › Search · Focus · Extras). */
    private fun applyKeyboardSize() {
        appleKeys.keyHeightDp = settings.kbKeyHeight.toFloat()
        (appleKeys.layoutParams as? LinearLayout.LayoutParams)?.let { lp ->
            val full = (root.width.takeIf { it > 0 } ?: resources.displayMetrics.widthPixels) - dp(12)
            val w = (full * settings.kbWidth / 100f).toInt()
            lp.width = w; lp.gravity = Gravity.CENTER_HORIZONTAL
            lp.marginStart = if (settings.kbWidth >= 100) -dp(10) else 0; lp.marginEnd = lp.marginStart
            if (settings.kbWidth >= 100) lp.width = LinearLayout.LayoutParams.MATCH_PARENT
            lp.bottomMargin = dp(settings.kbLift)
            appleKeys.layoutParams = lp
        }
    }

    private fun closeSearch(animate: Boolean = true) {
        markSearching(false)
        // Badges that were on screen have been seen: they won't come back until something new arrives.
        markBadgesSeen(shownBadgePkgs); shownBadgePkgs = emptySet()
        if (spotlightOn && searchOverlay.visibility == View.VISIBLE) {
            // Keyboard first, then the card lowers and fades while Home comes back — from the current pose.
            hideSearchKeyboard()
            searchField.clearFocus()
            if (!animate || anim == 0f) { revealAnim?.cancel(); applyReveal(0f); finishSpotlightClose() } else settleSearch(0f)
            return
        }
        imm().hideSoftInputFromWindow(searchField.windowToken, 0)
        searchField.clearFocus()
        if (::appleKeys.isInitialized && appleKeys.visibility == View.VISIBLE && animate && anim > 0f)
            appleKeys.animate().translationY(dp(80).toFloat()).alpha(0f).setDuration(dur(200)).setInterpolator(EASE).start()
        val fast = !animate || anim == 0f
        animateBlur(0f, if (fast) 1 else dur(260))
        if (fast) {
            searchOverlay.visibility = View.GONE
            content.scaleX = 1f; content.scaleY = 1f; content.alpha = 1f
            return
        }
        contentAnimate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(dur(300)).setInterpolator(EASE).start()
        if (spotlightOn) {
            Motion.cancel(spotWrap); Motion.cancel(spotClose)
            spotClose.animate().scaleX(0.4f).scaleY(0.4f).alpha(0f).setDuration(dur(150)).setInterpolator(EASE).start()
            spotWrap.animate().scaleX(0.94f).scaleY(0.94f).translationY(dp(10).toFloat()).setDuration(dur(220)).setInterpolator(EASE).start()
            searchOverlay.animate().alpha(0f).setDuration(dur(220)).setInterpolator(EASE)
                .withEndAction { searchOverlay.visibility = View.GONE; spotWrap.scaleX = 1f; spotWrap.scaleY = 1f; spotWrap.translationY = 0f }.start()
            return
        }
        searchOverlay.animate().alpha(0f).translationY(-dp(30).toFloat()).setDuration(dur(220))
            .setInterpolator(EASE).withEndAction { searchOverlay.visibility = View.GONE }.start()
    }

    private fun filterSearch(q: String) {
        // Gilbert reads along as you type, and smiles when there are results.
        if (::island.isInitialized && settings.gilbertEmotions && q.isNotEmpty()) {
            island.faceLookAt(((q.length % 8) / 3.5f) - 1f, 0.4f)
        }
        val query = q.trim()
        searchResults = if (query.isEmpty()) {
            val byKey = allApps.associateBy { it.key }
            val smart = if (settings.ios("siri")) siriSuggestions().mapNotNull { byKey[it] } else emptyList()
            val recents = (smart + recentKeys().mapNotNull { byKey[it] }).distinctBy { it.key }
            val recentSet = recents.map { it.key }.toSet()
            (recents + allApps.filter { it.key !in recentSet }).take(8)
        } else {
            allApps.filter { it.label.contains(query, true) }
                .sortedBy { !it.label.startsWith(query, true) }
        }
        searchHeader.text = if (query.isEmpty()) (if (settings.ios("siri")) "Siri Suggestions" else "Suggestions") else if (searchResults.isEmpty()) "" else "Apps"
        searchAdapter.submit(searchResults)

        val math = if (Calc.looksLikeMath(query)) Calc.eval(query) else null
        if (math != null) {
            calcRow.text = "= ${Calc.format(math)}"
            calcRow.visibility = View.VISIBLE
        } else {
            calcRow.visibility = View.GONE
        }
        // Shortcuts/settings/contacts wait until typing pauses for a moment (keeps typing smooth).
        pendingExtras = query
        mainHandler.removeCallbacks(extrasTask)
        mainHandler.postDelayed(extrasTask, 90)
        if (query.isNotEmpty() && math == null) {
            val site = SearchActions.webTarget(query)
            webRow.text = if (site != null) "Open $query" else "Search the web for “$query”"
            webRow.contentDescription = if (site != null) "Open website $query" else "Search the web for $query"
            webRow.visibility = View.VISIBLE
        } else {
            webRow.visibility = View.GONE
        }
        if (spotlightOn) {
            // Empty: just the field and the recent apps. Typing: the results take their place.
            val typing = query.isNotEmpty()
            val bar = useLogoBar()
            spotRecents.visibility = if (!typing && !bar && spotRecents.hasApps) View.VISIBLE else View.GONE
            spotBar.visibility = if (!typing && bar && spotBar.hasApps) View.VISIBLE else View.GONE
            searchHeader.visibility = if (typing && searchResults.isNotEmpty()) View.VISIBLE else View.GONE
            searchResultsView.visibility = if (typing) View.VISIBLE else View.GONE
            searchExtras.visibility = if (typing) View.VISIBLE else View.GONE
            fitSpotlight()
        } else searchExtras.visibility = View.VISIBLE
    }

    /** Switches Search between the classic full screen and the centred Spotlight card. */
    private fun applySearchStyle(spot: Boolean) {
        spotlightOn = spot
        fun lp(v: View, h: Int, w: Float) { (v.layoutParams as LinearLayout.LayoutParams).let { it.height = h; it.weight = w; v.layoutParams = it } }
        if (spot) {
            // The field stays anchored: a fixed gap above the card (set in fitSpotlight), the rest below.
            lp(spotTop, (lastSpotTop.takeIf { it > 0 } ?: dp(96)), 0f); lp(spotBottom, 0, 1f); lp(spotWrap, LinearLayout.LayoutParams.WRAP_CONTENT, 0f)
            (spotCard.layoutParams as FrameLayout.LayoutParams).let {
                it.height = FrameLayout.LayoutParams.WRAP_CONTENT; it.topMargin = dp(18); it.marginEnd = dp(18); it.marginStart = dp(2); spotCard.layoutParams = it }
            orderSearchCard(true)
            searchField.minHeight = dp(52)
            searchHeader.text = "Apps"
            // Rows keep their place by app; new ones fade in (120 ms), leaving ones fade out, moves glide.
            searchResultsView.itemAnimator = androidx.recyclerview.widget.DefaultItemAnimator().apply {
                addDuration = dur(120); removeDuration = dur(100); moveDuration = dur(180); changeDuration = 0
                supportsChangeAnimations = false
            }
            spotClose.visibility = View.VISIBLE; searchCancel.visibility = View.GONE
            lp(searchResultsView, LinearLayout.LayoutParams.WRAP_CONTENT, 0f)
            // A deep frosted card, so Home doesn't show through the field and logos.
            spotCard.background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0xEB2C2C2F.toInt(), 0xF0161618.toInt())).apply {
                cornerRadius = dp(28).toFloat(); setStroke(maxOf(1, dp(1)), 0x38FFFFFF) }
            spotCard.setPadding(dp(14), dp(14), dp(14), dp(14))
            spotCard.elevation = dp(18).toFloat()
            searchCancel.text = "✕"; searchCancel.textSize = 18f
            searchCancel.contentDescription = "Close Search"
            searchField.background = GradientDrawable().apply { cornerRadius = dp(22).toFloat(); setColor(0x33FFFFFF); setStroke(maxOf(1, dp(1) / 2), 0x40FFFFFF) }
            searchField.setPadding(dp(16), dp(13), dp(16), dp(13))
            // The card glides smoothly when the keyboard opens or closes, or results come and go.
            searchOverlay.layoutTransition = android.animation.LayoutTransition().apply {
                disableTransitionType(android.animation.LayoutTransition.APPEARING)
                disableTransitionType(android.animation.LayoutTransition.DISAPPEARING)
                enableTransitionType(android.animation.LayoutTransition.CHANGING)
                setDuration(dur(180)); setInterpolator(android.animation.LayoutTransition.CHANGING, EASE)
                setInterpolator(android.animation.LayoutTransition.CHANGE_APPEARING, EASE)
                setInterpolator(android.animation.LayoutTransition.CHANGE_DISAPPEARING, EASE)
            }
            searchOverlay.post { fitSpotlight() }
        } else {
            lp(spotTop, 0, 0f); lp(spotBottom, 0, 0f); lp(spotWrap, 0, 1f)
            orderSearchCard(false)
            searchField.minHeight = 0
            searchResultsView.itemAnimator = null
            spotBadges.visibility = View.GONE
            spotWrap.alpha = 1f
            (spotCard.layoutParams as FrameLayout.LayoutParams).let {
                it.height = FrameLayout.LayoutParams.MATCH_PARENT; it.topMargin = 0; it.marginEnd = 0; it.marginStart = 0; spotCard.layoutParams = it }
            spotClose.visibility = View.GONE; searchCancel.visibility = View.VISIBLE
            spotWrap.scaleX = 1f; spotWrap.scaleY = 1f; spotWrap.translationY = 0f
            lp(searchResultsView, 0, 1f)
            searchResultsView.maxH = 0
            spotCard.background = null; spotCard.setPadding(0, 0, 0, 0); spotCard.elevation = 0f
            spotCard.scaleX = 1f; spotCard.scaleY = 1f; spotCard.translationY = 0f
            searchOverlay.setBackgroundColor(0x99101012.toInt())
            searchOverlay.layoutTransition = null
            searchCancel.text = "Cancel"; searchCancel.textSize = 16f; searchCancel.contentDescription = null
            searchField.background = Glass.panel(this, 14f)
            searchField.setPadding(dp(14), dp(10), dp(14), dp(10))
            spotRecents.visibility = View.GONE; spotBar.visibility = View.GONE
            searchHeader.visibility = View.VISIBLE; searchResultsView.visibility = View.VISIBLE
        }
    }

    /** Keeps the results list short enough that the card always fits above the keyboard. */
    private var lastSpotTop = 0
    private fun fitSpotlight() {
        if (!spotlightOn || root.height == 0) return
        // Anchor: the card's top sits at a fixed spot (17 % down, below the status bar) whatever the
        // keyboard or the results do, so the field never jumps. Only the results area changes height.
        val top = maxOf(dp(8), (root.height * 0.17f).toInt() - searchOverlay.paddingTop)
        if (top != lastSpotTop) {
            lastSpotTop = top
            (spotTop.layoutParams as LinearLayout.LayoutParams).let { it.height = top; it.weight = 0f; spotTop.layoutParams = it }
        }
        val keys = if (::appleKeys.isInitialized && appleKeys.visibility == View.VISIBLE) appleKeys.height + dp(18) else 0
        val visible = root.height - searchOverlay.paddingTop - searchOverlay.paddingBottom - keys - top
        val chrome = dp(150) + (if (spotBadges.visibility == View.VISIBLE) dp(40) else 0) + (if (webRow.visibility == View.VISIBLE) dp(48) else 0)
        searchResultsView.maxH = SpotlightRules.resultsMax(visible, chrome, dp(120))
    }

    /** The last apps you opened (topped up from Siri Suggestions): Logo Bar or cards. */
    private fun refreshSpotRecents() {
        val byKey = allApps.associateBy { it.key }
        val smart = if (settings.ios("siri")) siriSuggestions().mapNotNull { byKey[it] } else emptyList()
        val picks = SpotlightRules.recentPicks(recentKeys().mapNotNull { byKey[it] }, smart + allApps.take(8))
        if (useLogoBar()) spotBar.show(picks, { a, v -> launch(a, v) }, { a, v -> showAppMenu(a, v) })
        else spotRecents.show(picks, { a, v -> launch(a, v) }, { a, v -> showAppMenu(a, v) }, { v -> pressEffect(v, 0.94f) })
    }

    private fun useLogoBar() = settings.spotlightRecentsStyle == "bar"

    private fun searchWeb(q: String) {
        val query = q.trim()
        if (query.isEmpty()) return
        val web = Intent(Intent.ACTION_WEB_SEARCH).putExtra(SearchManager.QUERY, query)
        val ok = runCatching { startActivity(web.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess ||
            runCatching {
                startActivity(
                    Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=" + Uri.encode(query)))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }.isSuccess
        if (ok) closeSearch(animate = false) else toast("No app can search the web")
    }

    /** Opens a typed website in the phone's browser; if nothing can open it, Search stays as it is. */
    private fun openSite(url: String) {
        val ok = runCatching {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.isSuccess
        if (ok) closeSearch(animate = false) else toast("No app can open this link")
    }

    private fun imm() = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager

    // ================================================================ actions

    private fun launch(app: AppInfo, from: View?) {
        if (editMode) return
        if (folderId(app) != null) {
            openFolder(app, from)
            return
        }
        // App Lock (feature 13): fingerprint first.
        if (settings.ios("applock") && app.key in settings.lockedApps) {
            AppLock.check(this, app.label) { launchNow(app, from) }
            return
        }
        launchNow(app, from)
    }

    private fun launchNow(app: AppInfo, from: View?) {
        val intent = Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_LAUNCHER)
            .setComponent(app.component)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        startWithAnimation(intent, from) {
            recordRecent(app)
            if (searchOverlay.visibility == View.VISIBLE) closeSearch(animate = false)
        }
    }

    /**
     * How apps open/close. "match" (default) follows your Page Swipe style so every animation in
     * the launcher feels like one family.
     */
    private fun launchStyle(): String = when (val l = settings.launchAnim) {
        "match" -> when (settings.pageEffect) {
            "fade", "flip" -> "fade"
            "stack", "flat", "roll", "cube" -> "slide"
            else -> "zoom"   // depth, zoom, card, tilt
        }
        else -> l
    }

    private fun launchOptions(from: View?): Bundle? {
        if (anim == 0f) return ActivityOptions.makeCustomAnimation(this, 0, 0).toBundle()
        return when (launchStyle()) {
            "zoom" -> from?.let { ActivityOptions.makeScaleUpAnimation(it, 0, 0, it.width, it.height).toBundle() }
            "fade" -> ActivityOptions.makeCustomAnimation(this, android.R.anim.fade_in, android.R.anim.fade_out).toBundle()
            "slide" -> ActivityOptions.makeCustomAnimation(this, R.anim.slide_up_in, R.anim.hold).toBundle()
            else -> ActivityOptions.makeCustomAnimation(this, 0, 0).toBundle()
        }
    }

    private fun startWithAnimation(intent: Intent, from: View?, onStarted: () -> Unit = {}) {
        runCatching { startActivity(intent, launchOptions(from)) }
            .onSuccess {
                lastLaunchView = from; lastLaunchAt = System.currentTimeMillis()
                onStarted()
                if (anim > 0f && launchStyle() == "zoom") {
                    contentAnimate().scaleX(1.12f).scaleY(1.12f).alpha(0f)
                        .setDuration(dur(320)).setInterpolator(EASE).withLayer().start()
                    animateBlur(dp(18).toFloat(), dur(300))
                    mainHandler.postDelayed({ if (isActive) restoreHome(animated = true) }, 900)
                }
            }
            .onFailure { toast("Can't open this") }
    }

    private fun openIntent(intent: Intent, from: View?) {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        startWithAnimation(intent, from)
    }

    private fun openCalendar(from: View?) =
        openIntent(Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_CALENDAR), from)

    private fun openSettings() {
        if (menuLayer != null) dismissMenu(immediate = true)
        runCatching { startActivity(Intent(this, SettingsActivity::class.java), launchOptions(null)) }
    }

    private fun showAppMenu(app: AppInfo, anchor: View, quickActions: Boolean = false, folder: AppInfo? = null) {
        if (folder != null) { showFolderMemberMenu(app, folder, anchor); return }
        if (folderId(app) != null) {
            showContextMenu(anchor, listOf(
                MenuItem("Open Folder") { openFolder(app) },
                MenuItem("Rename Folder") { renameFolder(app) },
                MenuItem("Ungroup Apps") { ungroupFolder(app) }
            ))
            return
        }
        val keys = dockKeys()
        val inDock = app.key in keys
        val hidden = app.key in settings.hiddenApps
        val items = mutableListOf(
            MenuItem("Edit Home Screen") { enterEditMode() },
            MenuItem(if (inDock) "Remove from Dock" else "Add to Dock") {
                if (inDock) setDock(keys - app.key)
                else if (keys.size >= cols) toast("Dock is full — remove an app from it first")
                else {
                    settings.hiddenApps = settings.hiddenApps - app.key
                    setDock(keys + app.key)
                }
            }
        )
        if (hidden) {
            items += MenuItem("Add to Home Screen") {
                settings.hiddenApps = settings.hiddenApps - app.key
                rebuild()
            }
        } else if (!inDock) {
            items += MenuItem("Remove from Home Screen") { removeFromHome(app, false) }
        }
        if (settings.ios("applock")) {
            val locked = app.key in settings.lockedApps
            items += MenuItem(if (locked) "Remove Fingerprint Lock" else "Require Fingerprint") {
                if (locked) AppLock.check(this, app.label) { settings.lockedApps = settings.lockedApps - app.key; toast("${app.label} unlocked") }
                else { settings.lockedApps = settings.lockedApps + app.key; toast("${app.label} now needs your fingerprint") }
            }
        }
        if (settings.ios("quickglass")) items.addAll(0, appShortcuts(app))
        val openInfo = {
            runCatching {
                startActivity(
                    Intent(SysSettings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${app.packageName}"))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }
            Unit
        }
        val uninstall = {
            // Android always shows its own confirmation before anything is removed.
            runCatching {
                startActivity(
                    Intent(Intent.ACTION_DELETE, Uri.parse("package:${app.packageName}"))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }.onFailure { toast("Android couldn't open the uninstall screen") }
            Unit
        }
        val canUninstall = isUninstallable(app.packageName)
        if (!quickActions) {
            items += MenuItem("App Info") { openInfo() }
            if (canUninstall) items += MenuItem("Delete App", destructive = true) { uninstall() }
            showContextMenu(anchor, items)
            return
        }
        // Long-press on the Home Screen / dock: quick actions sit on top, like iOS and Android.
        items.removeAll { it.title == "Edit Home Screen" || it.title == "Remove from Home Screen" }
        val quick = mutableListOf(MenuQuickAction("App Info", R.drawable.ic_qa_info) { openInfo() })
        if (canUninstall) quick += MenuQuickAction("Uninstall", R.drawable.ic_qa_trash, destructive = true) { uninstall() }
        if (inDock) quick += MenuQuickAction("Remove", R.drawable.ic_qa_remove) { setDock(keys - app.key) }
        else if (!hidden) quick += MenuQuickAction("Remove", R.drawable.ic_qa_remove) { removeFromHome(app, false) }
        quick += MenuQuickAction("Edit", R.drawable.ic_qa_edit) { enterEditMode() }
        showContextMenu(anchor, items, quick = quick)
    }

    /** Menu for an app inside a folder: same quick actions, and Remove takes it out of the folder. */
    private fun showFolderMemberMenu(app: AppInfo, folder: AppInfo, anchor: View, backdrop: Pair<Bitmap, IntArray>? = null) {
        // After the menu closes the folder comes back (in edit mode after Edit), unless you left for an app.
        var reopen = true
        var editAfter = false
        val items = mutableListOf<MenuItem>()
        if (settings.ios("quickglass")) items += appShortcuts(app).map { m -> MenuItem(m.title, m.destructive) { reopen = false; m.action() } }
        items += MenuItem("Open") { reopen = false; launch(app, null) }
        items += MenuItem("Remove from Folder") { removeFolderMember(folder, app.key) }
        if (settings.ios("applock")) {
            val locked = app.key in settings.lockedApps
            items += MenuItem(if (locked) "Remove Fingerprint Lock" else "Require Fingerprint") {
                if (locked) AppLock.check(this, app.label) { settings.lockedApps = settings.lockedApps - app.key; toast("${app.label} unlocked") }
                else { settings.lockedApps = settings.lockedApps + app.key; toast("${app.label} now needs your fingerprint") }
            }
        }
        val quick = mutableListOf(MenuQuickAction("App Info", R.drawable.ic_qa_info) {
            reopen = false
            runCatching {
                startActivity(Intent(SysSettings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${app.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            Unit
        })
        if (isUninstallable(app.packageName)) quick += MenuQuickAction("Uninstall", R.drawable.ic_qa_trash, destructive = true) {
            reopen = false
            runCatching {
                startActivity(Intent(Intent.ACTION_DELETE, Uri.parse("package:${app.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }.onFailure { toast("Android couldn't open the uninstall screen") }
            Unit
        }
        quick += MenuQuickAction("Remove", R.drawable.ic_qa_remove) { removeFolderMember(folder, app.key) }
        quick += MenuQuickAction("Edit", R.drawable.ic_qa_edit) { editAfter = true }
        showContextMenu(anchor, items, quick = quick, backdrop = backdrop, onClose = {
            if (reopen && !isFinishing) openFolder(folder, editing = editAfter, instant = true)
        })
    }

    /** System apps can't be uninstalled by the user (only their updates), so hide the button for them. */
    private fun isUninstallable(pkg: String): Boolean = runCatching {
        val info = packageManager.getApplicationInfo(pkg, 0)
        val system = (info.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM) != 0
        val updated = (info.flags and android.content.pm.ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
        !system || updated
    }.getOrDefault(true)

    private fun showHomeMenu(anchor: View) {
        val items = mutableListOf(
            MenuItem("Edit Home Screen") { enterEditMode() },
            MenuItem("Add Widgets…") { showRestoreWidgetsMenu(anchor) },
            MenuItem("Manage Pages…") { showPageMenu() },
            MenuItem("BLACKGATE LUNCHER Settings…") { openSettings() },
            MenuItem("Volume…") { showVolumePanel() },
            MenuItem("Visual Look Up") { visualLookUp() },
            MenuItem("Use Dark Glass Wallpaper") { applyGlassWallpaper() },
            MenuItem("Change Wallpaper…") {
                runCatching {
                    startActivity(Intent.createChooser(Intent(Intent.ACTION_SET_WALLPAPER), "Choose wallpaper"))
                }
            }
        )
        if (!hasNotificationAccess()) {
            items += MenuItem("Turn On Badges & Music") {
                runCatching { startActivity(Intent(SysSettings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
            }
        }
        showContextMenu(null, items)
    }

    // ================================================================ iOS 26-style extras

    private fun showVolumePanel() {
        if (menuLayer != null) dismissMenu(immediate = true)
        VolumePanel.show(this, root, insetBottom)
    }

    /** "Siri": swipe down on the island opens the chosen assistant (Google, Gemini or ChatGPT). */
    /** AI removed: swiping or holding the island no longer opens an assistant. */
    private fun openAssistant() {}

    /** Point the camera at something to search it (Google Lens), like Visual Intelligence. */
    private fun visualLookUp() {
        val lens = packageManager.getLaunchIntentForPackage("com.google.ar.lens")
        if (lens != null) { openIntent(lens, null); return }
        val ok = runCatching {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("googleapp://lens")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.isSuccess
        if (!ok) openIntent(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA), null)
    }

    /** Keep the island's music activity in sync with what's playing. */
    private val pausedToGilbert: Runnable = object : Runnable {
        override fun run() {
            if (!::island.isInitialized) return
            val st = mediaController?.playbackState?.state
            if (MediaPolicy.active(st)) return
            if (island.isExpanded() || overlayIsland?.isExpanded() == true) { mainHandler.postDelayed(this, 3000); return }
            island.remove("music")
        }
    }

    private fun refreshIslandMusic() {
        if (!::island.isInitialized) return
        val c = mediaController
        val meta = c?.metadata
        val state = c?.playbackState?.state
        if (c == null) { mainHandler.removeCallbacks(pausedToGilbert); island.remove("music"); return }
        val playing = shownPlaying(c)
        // Skipping, connecting, stopped… keep the activity (and an open player) — only a gone or
        // failed session removes it. That removal used to close the player mid-tap.
        if (meta == null || !MediaPolicy.keep(state)) {
            mainHandler.removeCallbacks(pausedToGilbert); island.remove("music"); return
        }
        // Nothing playing (paused): after a while the island goes back to resting.
        // (Not while you have the player open — you might be about to press play.)
        mainHandler.removeCallbacks(pausedToGilbert)
        // Paused music stays in the island (so you can press play again) for 10 minutes, like iPhone.
        if (!playing) mainHandler.postDelayed(pausedToGilbert, 10 * 60_000L)
        val title = meta.getString(MediaMetadata.METADATA_KEY_TITLE)
            ?: meta.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE) ?: "Now Playing"
        val artist = meta.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: ""
        val art = meta.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            ?: meta.getBitmap(MediaMetadata.METADATA_KEY_ART)
        val pkg = c.packageName
        // Settings › Island Services › Audio Sources
        if (settings.islandAudioMode == "chosen" && pkg !in settings.islandAudioApps) { island.remove("music"); return }
        val appIcon = allApps.firstOrNull { it.packageName == pkg }?.icon
        val duration = meta.getLong(MediaMetadata.METADATA_KEY_DURATION)
        val media = buildMedia(c, appIcon, duration, pkg)
        island.put(IslandActivity(
            "music", art, R.drawable.ic_music, Color.WHITE, title, artist, null, playing, IslandColors.fromArt(art, IslandAccent.color),
            media = media, open = { openMusicApp() }
        ))
    }

    // ================================================================ Island services

    private val ongoingTicker = object : Runnable {
        override fun run() {
            refreshOngoing()
        }
    }

    /** Mirror ongoing activities (navigation, clock, calls, recording, transfers, sport) into the island. */
    private fun refreshOngoing() {
        if (!::island.isInitialized) return
        mainHandler.removeCallbacks(ongoingTicker)
        val items = NotificationService.ongoing.values.filter { settings.islandAllows(it.type) }.takeLast(2)
        val wanted = items.map { "ongoing:${it.type}:${it.key}" }.toSet()
        for (id in island.ids()) if (id.startsWith("ongoing:") && id !in wanted) island.remove(id)
        var ticking = false
        for (o in items) {
            val app = allApps.firstOrNull { it.packageName == o.pkg }
            val accent = when (o.type) {
                "navigation" -> 0xFF64D2FF.toInt()
                "call" -> 0xFF30D158.toInt()
                "clock" -> IslandAccent.color
                "recording" -> 0xFFFF453A.toInt()
                "workout" -> 0xFFA7F432.toInt()
                "assistant" -> 0xFFBF5AF2.toInt()
                "delivery" -> 0xFFFFD60A.toInt()
                "live" -> if (ThemeEngine.colorful) ThemeEngine.accent else 0xFF0A84FF.toInt()
                else -> 0xFF0A84FF.toInt()
            }
            val acts = ArrayList<Pair<String, () -> Unit>>()
            for ((name, pi) in o.actions) acts += name to { IslandServices.send(this, pi) }
            o.contentIntent?.let { pi -> acts += "Open" to { IslandServices.send(this, pi) } }
            if (o.chronoBase > 0) ticking = true
            // AI voice: the app's name and a live waveform while it talks or listens.
            val ai = o.type == "assistant"
            val title = if (ai) IslandServices.aiPkgs[o.pkg] ?: app?.label ?: o.title else o.title
            val sub = if (ai) o.text.ifBlank { "Talking…" } else o.text
            val pct = if (o.progressMax > 0) o.progress.toFloat() / o.progressMax else -1f
            val accessory: ((Context) -> View)? = when {
                o.type == "recording" -> ({ ctx: Context -> PulseDotView(ctx) })
                pct >= 0f -> ({ ctx: Context -> ProgressRingView(ctx, accent, { pct }, tick = false) })
                else -> null
            }
            island.put(IslandActivity("ongoing:${o.type}:${o.key}", app?.icon, R.drawable.ic_bolt, accent,
                title, sub, if (ai) null else o.trailing(), ai, accent, acts.take(4), accessory = accessory,
                open = o.contentIntent?.let { pi -> { IslandServices.send(this, pi) } }))
        }
        if (ticking && (isActive || overlayIsland != null)) mainHandler.postDelayed(ongoingTicker, 1000)
    }

    /** Copy & go: when something useful was just copied, offer what to do with it. */
    private fun checkCopyAndGo() {
        if (!::island.isInitialized || !settings.island || !settings.islandAllows("copy")) return
        val c = IslandServices.checkClipboard(this) ?: return
        val acts = ArrayList<Pair<String, () -> Unit>>()
        fun go(i: Intent) {
            runCatching { startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                .onFailure { toast("No app can open this") }
        }
        val (title, icon) = when (c.kind) {
            "phone" -> {
                acts += "Call" to { go(IslandServices.dial(c.text)) }
                acts += "Message" to { go(IslandServices.sms(c.text)) }
                acts += "Save" to { go(IslandServices.saveContact(c.text)) }
                "Copied number" to "📞"
            }
            "meeting" -> {
                acts += "Join" to { go(IslandServices.open(c.text)) }
                acts += "Share" to { go(IslandServices.share(c.text)) }
                "Copied meeting" to "📅"
            }
            else -> {
                acts += "Open" to { go(IslandServices.open(c.text)) }
                acts += "Share" to { go(IslandServices.share(c.text)) }
                "Copied link" to "🔗"
            }
        }
        // Pinned services: send straight to your favourite apps.
        for (pkg in settings.islandPinned.take(2)) {
            val label = allApps.firstOrNull { it.packageName == pkg }?.label ?: continue
            acts += label to { go(IslandServices.share(c.text, pkg)) }
        }
        island.flash(IslandActivity("copy", null, R.drawable.ic_search, Color.WHITE,
            "$icon $title", c.text, null, false, 0xFF0A84FF.toInt(), acts.take(4)), 8000)
        haptic(root, HapticFeedbackConstants.CONTEXT_CLICK)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // Android only lets the app in front read the clipboard.
        if (hasFocus) mainHandler.postDelayed({ runCatching { checkCopyAndGo() } }, 350)
        // Landscape page: the status/nav bars come back when something takes focus; hide them again.
        if (hasFocus && ::landscape.isInitialized && landscape.isShowing) landscape.hideBars()
        // ODIN'S VAULT: the automatic pin request waits until the gate is focused and unlocked.
        if (hasFocus && vaultGateView != null) root.post { pinVaultGate() }
    }

    private var recordingCallback: android.media.AudioManager.AudioRecordingCallback? = null
    private var cameraCallback: android.hardware.camera2.CameraManager.AvailabilityCallback? = null
    private val camerasInUse = HashSet<String>()

    /** Microphone & camera in use: like the iPhone's orange/green dots, but in the island. */
    private fun startPrivacyWatch() {
        val am = getSystemService(android.media.AudioManager::class.java)
        val rc = object : android.media.AudioManager.AudioRecordingCallback() {
            override fun onRecordingConfigChanged(configs: MutableList<android.media.AudioRecordingConfiguration>?) {
                if (!::island.isInitialized) return
                // Our own "voice activation" listening isn't another app using the mic.
                if (!configs.isNullOrEmpty() && !VoiceService.running) island.put(IslandActivity("mic", null, R.drawable.ic_bolt,
                    0xFFFF9F0A.toInt(), "Microphone in use", "An app is recording audio", "●", true, 0xFFFF9F0A.toInt()))
                else island.remove("mic")
            }
        }
        runCatching { am.registerAudioRecordingCallback(rc, mainHandler); recordingCallback = rc }
        val cm = getSystemService(android.hardware.camera2.CameraManager::class.java)
        val cc = object : android.hardware.camera2.CameraManager.AvailabilityCallback() {
            override fun onCameraUnavailable(cameraId: String) { camerasInUse += cameraId; update() }
            override fun onCameraAvailable(cameraId: String) { camerasInUse -= cameraId; update() }
            fun update() {
                if (!::island.isInitialized) return
                if (camerasInUse.isNotEmpty()) island.put(IslandActivity("camera", null, R.drawable.ic_bolt,
                    0xFF30D158.toInt(), "Camera in use", "An app is using the camera", "●", false, 0xFF30D158.toInt()))
                else island.remove("camera")
            }
        }
        runCatching { cm.registerAvailabilityCallback(cc, mainHandler); cameraCallback = cc }
    }

    private fun stopPrivacyWatch() {
        recordingCallback?.let { cb -> runCatching { getSystemService(android.media.AudioManager::class.java).unregisterAudioRecordingCallback(cb) } }
        cameraCallback?.let { cb -> runCatching { getSystemService(android.hardware.camera2.CameraManager::class.java).unregisterAvailabilityCallback(cb) } }
    }

    private fun buildMedia(c: MediaController, appIcon: Bitmap?, duration: Long, pkg: String): IslandMedia {
        return IslandMedia(
            appIcon = appIcon,
            duration = duration,
            position = {
                val ps = c.playbackState
                if (ps == null) 0L else if (ps.state == PlaybackState.STATE_PLAYING)
                    ps.position + ((SystemClock.elapsedRealtime() - ps.lastPositionUpdateTime) * ps.playbackSpeed).toLong()
                else ps.position
            },
            playing = { shownPlaying(c) },
            outputIconRes = if (headphonesConnected()) R.drawable.ic_headphones else R.drawable.ic_speaker,
            // This song's own session — never whichever controller happens to be "current".
            onPlayPause = { toggleOn(c) },
            onPrev = { c.transportControls.skipToPrevious() },
            onNext = { c.transportControls.skipToNext() },
            onSeek = { pos -> c.transportControls.seekTo(pos) },
            onAdd = { addCurrentSong(c) },
            onOutput = { openMediaOutput(pkg) }
        )
    }

    /** The playing song for Control Center's music tile (null when nothing is playing). */
    private fun currentIslandMedia(): IslandMedia? {
        val c = mediaController ?: return null
        val meta = c.metadata ?: return null
        val pkg = c.packageName
        return buildMedia(c, allApps.firstOrNull { it.packageName == pkg }?.icon,
            meta.getLong(MediaMetadata.METADATA_KEY_DURATION), pkg)
    }

    private fun headphonesConnected(): Boolean = runCatching {
        getSystemService(android.media.AudioManager::class.java).getDevices(android.media.AudioManager.GET_DEVICES_OUTPUTS).any {
            it.type == android.media.AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                it.type == android.media.AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                it.type == android.media.AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                it.type == android.media.AudioDeviceInfo.TYPE_USB_HEADSET ||
                (Build.VERSION.SDK_INT >= 31 && it.type == android.media.AudioDeviceInfo.TYPE_BLE_HEADSET)
        }
    }.getOrDefault(false)

    /** ⊕: use the player's own "like / save" action when it has one, otherwise open the app. */
    private fun addCurrentSong(c: android.media.session.MediaController) {
        val words = listOf("like", "heart", "save", "add", "favo", "library", "collection", "thumbs_up", "thumb_up")
        val action = c.playbackState?.customActions?.firstOrNull { a ->
            val n = (a.action + " " + a.name).lowercase()
            words.any { n.contains(it) } && !n.contains("unlike") && !n.contains("remove")
        }
        if (action != null) {
            c.transportControls.sendCustomAction(action, null)
            toast("Added: ${action.name}")
        } else {
            packageManager.getLaunchIntentForPackage(c.packageName)?.let {
                runCatching { startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            }
        }
    }

    /** Opens Android's "play on" picker (speaker, headphones, cast) for the playing app. */
    private fun openMediaOutput(pkg: String) {
        val tries = listOf(
            Intent("com.android.settings.panel.action.MEDIA_OUTPUT")
                .putExtra("com.android.settings.panel.extra.PACKAGE_NAME", pkg),
            Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS)
        )
        for (i in tries) {
            val ok = runCatching { startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
            if (ok) return
        }
    }

    /** Spatial / extended wallpaper drawn by the launcher itself. */
    /** Floating Home Screen: the pages drift a few dp against the wallpaper's depth as you tilt. */
    private var floatListening = false
    private fun syncFloatingHome() {
        val want = !destroyed && settings.floatingHome && settings.spatialWallpaper && settings.spatialWallpaperUri != null &&
            settings.wallpaperDepth && anim > 0f
        // Same spring-smoothed motion as the wallpaper, every frame, so icons and picture move as one scene.
        if (want && !floatListening && ::spatialWall.isInitialized) {
            spatialWall.onMotion = { mx, my ->
                if (::pager.isInitialized) {
                    val k = dp(7) * (0.5f + settings.wallpaperDepthAmount / 100f)
                    pager.translationX = mx * k; pager.translationY = my * k * 0.6f
                }
            }
            floatListening = true
        }
        if (!want && floatListening) {
            if (::spatialWall.isInitialized) spatialWall.onMotion = null
            floatListening = false
            if (::pager.isInitialized) { pager.translationX = 0f; pager.translationY = 0f }
        }
    }

    private fun loadSpatialWallpaper() {
        if (!::spatialWall.isInitialized) return
        val uri = settings.spatialWallpaperUri
        syncFloatingHome()
        if (!settings.spatialWallpaper || uri == null) {
            spatialWall.visibility = View.GONE
            spatialWall.bitmap = null
            spatialWallUri = null
            return
        }
        spatialWall.extend = settings.extendWallpaper
        spatialWall.spatial = settings.wallpaperDepth && anim > 0f
        spatialWall.depth = 0.3f + settings.wallpaperDepthAmount / 100f * 1.1f
        spatialWall.layered = settings.wallpaperLayers
        spatialWall.smoothness = settings.wallpaperSmooth / 100f
        spatialWall.drift = settings.wallpaperDrift / 100f
        syncFloatingHome()
        spatialWall.rotate3d = false
        spatialWall.shiftRange = dp(16).toFloat()
        spatialWall.visibility = View.VISIBLE
        if (uri == spatialWallUri && spatialWall.bitmap != null) return
        spatialWallUri = uri
        val maxPx = maxOf(resources.displayMetrics.widthPixels, resources.displayMetrics.heightPixels)
        io.execute {
            val bmp = decodeSampled(Uri.parse(uri), maxPx / 2)
            mainHandler.post {
                if (bmp != null) {
                    spatialWall.alpha = 0f
                    spatialWall.bitmap = bmp
                    spatialWall.animate().alpha(1f).setDuration(dur(400)).start()
                } else toast("Couldn't open that wallpaper photo")
            }
        }
    }

    // ================================================================ Control Center, Focus, Timer, Library

    /** Start Timer card that pops up after you type "timer" and press Enter. */
    private fun showTimerPopup() {
        if (menuLayer != null) dismissMenu(immediate = true)
        val layer = FrameLayout(this).apply { setBackgroundColor(Color.argb(120, 0, 0, 0)); isClickable = true }
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(18), dp(16), dp(16))
            background = Glass.menu(this@MainActivity, 32f)
            isClickable = true
        }
        var closed = false
        lateinit var onTimer: () -> Unit
        fun close() {
            if (closed) return
            closed = true
            TimerState.remove(onTimer)
            animateBlur(0f, dur(220))
            layer.animate().alpha(0f).setDuration(dur(200)).withEndAction { root.removeView(layer) }.start()
        }
        // Close by itself once a timer starts (the countdown carries on in the island).
        val wasRunning = TimerState.running
        onTimer = { if (!wasRunning && TimerState.running) layer.postDelayed({ close() }, 450) }
        TimerState.add(onTimer)
        layer.setOnClickListener { close() }
        card.addView(TextView(this).apply {
            text = "Start Timer"; setTextColor(Color.WHITE); textSize = 22f
            typeface = Typeface.create("sans-serif", Typeface.BOLD); setPadding(dp(6), 0, 0, dp(4))
        })
        card.addView(TextView(this).apply {
            text = "Swipe the ruler to pick a time, then tap it to start."
            setTextColor(0x99FFFFFF.toInt()); textSize = 13f; setPadding(dp(6), 0, 0, dp(12))
        })
        card.addView(controlCenter.timerDial(), LinearLayout.LayoutParams(MATCH_PARENT, dp(96)))
        // Quick picks
        val chips = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for (m in listOf(1, 5, 10, 15, 30)) {
            chips.addView(TextView(this).apply {
                text = "${m}m"; gravity = Gravity.CENTER; setTextColor(Color.WHITE); textSize = 14f
                background = GradientDrawable().apply { cornerRadius = dp(14).toFloat(); setColor(0x26FFFFFF) }
                setOnClickListener { haptic(it, HapticFeedbackConstants.CONTEXT_CLICK); TimerState.start(this@MainActivity, m) }
            }, LinearLayout.LayoutParams(0, dp(40), 1f).apply { setMargins(dp(4), dp(12), dp(4), 0) })
        }
        card.addView(chips)
        layer.addView(card, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.CENTER).apply {
            setMargins(dp(14), 0, dp(14), 0)
        })
        root.addView(layer, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        animateBlur(dp(22).toFloat(), dur(260))
        haptic(root, HapticFeedbackConstants.CONTEXT_CLICK)
        layer.alpha = 0f
        layer.animate().alpha(1f).setDuration(dur(200)).start()
        card.alpha = 0f
        Motion.scaleTo(card, 1f, Motion.BOUNCY, start = 0.8f)
        Motion.alphaTo(card, 1f, Motion.SNAPPY)
    }

    private fun openControlCenter() {
        if (!::controlCenter.isInitialized) return
        if (menuLayer != null) dismissMenu(immediate = true)
        if (searchOverlay.visibility == View.VISIBLE) closeSearch(false)
        island.collapse(false)
        controlCenter.show(insetTop, insetBottom)
    }

    private fun currentMusic(): Triple<String, String, Bitmap?>? {
        val meta = mediaController?.metadata ?: return null
        val title = meta.getString(MediaMetadata.METADATA_KEY_TITLE)
            ?: meta.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE) ?: return null
        val art = meta.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART) ?: meta.getBitmap(MediaMetadata.METADATA_KEY_ART)
        return Triple(title, meta.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: "", art)
    }

    private fun badgesOn() = settings.badges && !Focus.hidesBadges(focusId)

    /** Each Focus keeps its own dock (copied from the normal dock the first time). */
    private fun dockPrefKey(): String {
        val id = focusId ?: return KEY_DOCK
        val key = "dock_focus_$id"
        if (!prefs.contains(key) && prefs.contains(KEY_DOCK)) {
            prefs.edit().putString(key, prefs.getString(KEY_DOCK, "")).apply()
        }
        return key
    }

    /** Rounded glass text field used by the launcher's dialogs (iOS style). */
    private fun glassField(value: String): EditText = EditText(this).apply {
        setText(value)
        setSingleLine()
        selectAll()
        setTextColor(Color.WHITE)
        setHintTextColor(0x80FFFFFF.toInt())
        textSize = 17f
        background = GradientDrawable().apply {
            cornerRadius = dp(12).toFloat()
            setColor(Color.argb(60, 255, 255, 255))
            setStroke(maxOf(1, dp(1)), Color.argb(60, 255, 255, 255))
        }
        setPadding(dp(14), dp(11), dp(14), dp(11))
    }

    private fun wrapField(field: View): View = FrameLayout(this).apply {
        setPadding(dp(20), dp(6), dp(20), dp(2))
        addView(field, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
    }

    private fun setFocus(id: String?) {
        Focus.set(this, id)
        prefs.edit().putBoolean("focus_auto", false).apply()
        applyFocusState(announce = true)
    }

    private fun applyFocusState(announce: Boolean) {
        focusId = Focus.current(this)?.id
        if (announce && settings.sideHud && settings.sideShowFocus && ::sideHud.isInitialized) {
            val f = Focus.current(this)
            if (f != null) sideHud.status(listOf(R.drawable.ic_cc_moon to f.color, R.drawable.ic_cc_person to 0xFFBF5AF2.toInt()), f.name.uppercase())
            else sideHud.status(listOf(R.drawable.ic_cc_moon to 0xFF8E8E93.toInt()), "FOCUS OFF")
        }
        restylePersistent()
        rebuild()
        haptic(root, HapticFeedbackConstants.CONFIRM)
        val f = Focus.current(this)
        pager.setCurrentItem(homePageIndex(), anim > 0f)
        applyFocusLock()
        if (announce && ::island.isInitialized) {
            island.flash(IslandActivity("focus", null, R.drawable.ic_bolt, f?.color ?: Color.WHITE,
                if (f == null) "Focus Off" else "${f.emoji} ${f.name}", f?.desc ?: "",
                if (f == null) null else "On", false, f?.color ?: Color.WHITE), 2500)
        }
        if (f != null && Focus.silences(this, f.id) && !Focus.hasDndAccess(this)) {
            toast("Allow Do Not Disturb access so ${f.name} can silence notifications")
        }
    }

    /** Focus sheet: pick a mode, its home page, notification silencing and the Sleep schedule. */
    private fun showFocusSheet() {
        if (menuLayer != null) dismissMenu(immediate = true)
        val layer = FrameLayout(this).apply {
            setBackgroundColor(Color.argb(120, 0, 0, 0)); isClickable = true
        }
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(18), dp(18), dp(16))
            background = Glass.menu(this@MainActivity, 30f)
            isClickable = true
        }
        fun close() {
            animateBlur(0f, dur(220))
            layer.animate().alpha(0f).setDuration(dur(200)).withEndAction { root.removeView(layer) }.start()
        }
        layer.setOnClickListener { close() }
        card.addView(TextView(this).apply {
            text = "Focus"; setTextColor(Color.WHITE); textSize = 26f
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
        })
        val cur = Focus.current(this)?.id
        for (m in Focus.modes) {
            val on = m.id == cur
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(12), dp(10), dp(12), dp(10))
                background = GradientDrawable().apply {
                    cornerRadius = dp(18).toFloat(); setColor(Color.argb(40, 255, 255, 255))
                    if (on) setStroke(dp(2), m.color)
                }
                setOnClickListener { close(); setFocus(if (on) null else m.id) }
            }
            row.addView(TextView(this).apply {
                text = m.emoji; textSize = 18f; gravity = Gravity.CENTER
                background = Glass.circle(m.color)
            }, LinearLayout.LayoutParams(dp(42), dp(42)))
            val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), 0, 0, 0) }
            texts.addView(TextView(this).apply {
                text = m.name; setTextColor(Color.WHITE); textSize = 16f
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            })
            texts.addView(TextView(this).apply { text = m.desc; setTextColor(0x99FFFFFF.toInt()); textSize = 12f })
            row.addView(texts, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            if (on) row.addView(TextView(this).apply { text = "On"; setTextColor(m.color); textSize = 15f })
            card.addView(row, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(10) })
        }
        if (cur != null) {
            val mode = Focus.modes.first { it.id == cur }
            card.addView(TextView(this).apply {
                text = "Home page for ${mode.name}"; setTextColor(0xB3FFFFFF.toInt()); textSize = 13f
                setPadding(dp(4), dp(16), 0, dp(6))
            })
            val pagesRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            val chosen = Focus.homePage(this, cur)
            for (pIdx in 0 until homePageCount().coerceIn(1, 6)) {
                pagesRow.addView(TextView(this).apply {
                    text = "${pIdx + 1}"; gravity = Gravity.CENTER; setTextColor(Color.WHITE); textSize = 15f
                    background = GradientDrawable().apply {
                        cornerRadius = dp(12).toFloat(); setColor(Color.argb(40, 255, 255, 255))
                        if (pIdx == chosen) setStroke(dp(2), mode.color)
                    }
                    setOnClickListener {
                        Focus.setHomePage(this@MainActivity, cur, pIdx); close()
                        pager.setCurrentItem(pIdx, anim > 0f); haptic(root, HapticFeedbackConstants.CONTEXT_CLICK)
                    }
                }, LinearLayout.LayoutParams(0, dp(44), 1f).apply { setMargins(dp(3), 0, dp(3), 0) })
            }
            card.addView(pagesRow)
            if (settings.ios("focuspages")) {
                val only = Focus.onlyPage(this, cur)
                card.addView(TextView(this).apply {
                    text = if (only) "📌 Staying on page ${chosen + 1} only · tap to allow all pages" else "📄 All pages · tap to stay on page ${chosen + 1} only"
                    setTextColor(Color.WHITE); textSize = 14f; setPadding(dp(4), dp(14), 0, dp(4))
                    setOnClickListener { Focus.setOnlyPage(this@MainActivity, cur, !only); close(); applyFocusLock() }
                })
            }
            val silence = Focus.silences(this, cur)
            card.addView(TextView(this).apply {
                text = if (silence) "🔕 Silencing notifications · tap to allow" else "🔔 Allowing notifications · tap to silence"
                setTextColor(Color.WHITE); textSize = 14f; setPadding(dp(4), dp(14), 0, dp(4))
                setOnClickListener {
                    Focus.setSilences(this@MainActivity, cur, !silence); close()
                    if (!silence && !Focus.hasDndAccess(this@MainActivity)) {
                        runCatching { startActivity(Focus.dndSettingsIntent()) }
                    }
                }
            })
        }
        val sched = Focus.sleepSchedule(this)
        card.addView(TextView(this).apply {
            text = if (sched) "🌙 Sleep schedule 10:30 PM–7 AM: On" else "🌙 Sleep schedule 10:30 PM–7 AM: Off"
            setTextColor(0xB3FFFFFF.toInt()); textSize = 13f; setPadding(dp(4), dp(10), 0, 0)
            setOnClickListener { Focus.setSleepSchedule(this@MainActivity, !sched); close() }
        })
        layer.addView(card, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.BOTTOM).apply {
            setMargins(dp(10), 0, dp(10), insetBottom + dp(10))
        })
        root.addView(layer, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        animateBlur(dp(22).toFloat(), dur(260))
        layer.alpha = 0f
        layer.animate().alpha(1f).setDuration(dur(200)).start()
        Motion.spring(card, androidx.dynamicanimation.animation.DynamicAnimation.TRANSLATION_Y, 0f, Motion.FLUID,
            start = dp(600).toFloat())
    }

    private fun showTimerPicker(anchor: View?) {
        val items = mutableListOf<MenuItem>()
        if (TimerState.running) items += MenuItem("Cancel Timer (${TimerState.format(TimerState.remaining)} left)", destructive = true) {
            TimerState.cancel(this)
        }
        for (m in listOf(1, 3, 5, 10, 15, 30, 60)) items += MenuItem(if (m == 60) "1 hour" else "$m minutes") {
            TimerState.start(this, m)
        }
        showContextMenu(anchor, items)
    }

    /** Live Activity: the running timer counts down in the Dynamic Island. */
    /** Tasks from the island: tick them off, or add one, without leaving what you're doing. */
    /** The Reminders sheet (checklist bubble, island Tasks, widget "Show all"). */
    private fun showTasksPanel(compose: Boolean = false) {
        if (menuLayer != null) dismissMenu(immediate = true)
        RemindersSheet(this) { refreshPages() }.show(startComposing = compose)
    }

    private fun refreshIslandTimer() {
        if (!::island.isInitialized) return
        if (TimerState.running || TimerState.paused) {
            timerWasRunning = true
            val paused = TimerState.paused
            val left = if (paused) TimerState.pausedLeft else TimerState.remaining
            val ring: (Context) -> View = { ctx -> ProgressRingView(ctx, IslandAccent.color, {
                val total = TimerState.total
                if (total <= 0) 0f else (if (TimerState.paused) TimerState.pausedLeft else TimerState.remaining).toFloat() / total
            }) }
            island.put(IslandActivity("timer", null, R.drawable.ic_qa_timer, IslandAccent.color, if (paused) "Paused" else "Timer",
                if (paused) "Paused · ${TimerState.format(left)} left" else "Ends in ${TimerState.format(left)}", TimerState.format(left),
                false, IslandAccent.color,
                if (paused) listOf("Resume" to { TimerState.resume(this) }, "Restart" to { TimerState.restart(this) }, "Cancel" to { TimerState.cancel(this) })
                else listOf("Pause" to { TimerState.pause(this) }, "+1 min" to {
                    TimerState.start(this, ((TimerState.remaining / 60000L).toInt() + 1).coerceAtLeast(1)) }, "Cancel" to { TimerState.cancel(this) }),
                accessory = ring, open = { showTimerPopup() }, custom = { timerRunningPanel(it) }, ringLeft = true,
                border = { val total = TimerState.total
                    if (total <= 0) 0f else (if (TimerState.paused) TimerState.pausedLeft else TimerState.remaining).toFloat() / total }))
        } else {
            island.remove("timer")
            val ranOut = TimerState.endAt != 0L && TimerState.remaining == 0L
            if (timerWasRunning && !ranOut) timerWasRunning = false
            if (timerWasRunning) {
                timerWasRunning = false
                haptic(root, HapticFeedbackConstants.CONFIRM)
                island.flash(IslandActivity("timerdone", null, R.drawable.ic_bolt, IslandAccent.color,
                    "Timer done", "", "00:00", false, IslandAccent.color), 4000)
            }
        }
    }

    /** New notifications appear briefly in the Dynamic Island (not during a silencing Focus). */
    private val lastIslandNote = HashMap<String, Long>()
    private fun showNotificationInIsland(pkg: String, title: String, text: String) {
        if (!::island.isInitialized) return
        if (settings.gilbertQuietInApp && !isActive && GameState.foreground == pkg) return
        val f = focusId
        // Messages still show during Do Not Disturb / Focus (Settings › Gilbert › Always Show Messages).
        val isMessage = NotificationService.lastChat[pkg] != null && title.isNotBlank()
        val dnd = runCatching { getSystemService(android.app.NotificationManager::class.java).currentInterruptionFilter }.getOrDefault(1) > 1
        if (!(isMessage && settings.alwaysShowMessages)) {
            if (f != null && Focus.silences(this, f)) return
            if (dnd && !settings.alwaysShowMessages) return
        }
        if (mediaController?.packageName == pkg) return
        val now = System.currentTimeMillis()
        if (now - (lastIslandNote[pkg] ?: 0L) < 4000L) return
        lastIslandNote[pkg] = now
        val app = allApps.firstOrNull { it.packageName == pkg }
        // Messages come out of the side island; the top island stays for music, timers and calls.
        if (settings.sideHud && settings.sideMessages && ::sideHud.isInitialized &&
            (settings.sideMsgMode == "all" || pkg in settings.sideMsgApps)) {
            val openApp = {
                if (app != null) runCatching {
                    startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setComponent(app.component)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED))
                }
                Unit
            }
            val chat = NotificationService.lastChat[pkg]
            sideHud.countNew()
            if (settings.sideChatCard && chat != null) {
                // Comes in as a small notification only; tap it to open the chat window
                // (it no longer jumps open by itself and covers what you're doing).
                sideHud.message(app?.icon, chat.title.ifBlank { title.ifBlank { app?.label ?: "Message" } }, text) {
                    sideHud.chat(app?.icon, app?.label ?: "Messages", chat) {
                        val pi = chat.open
                        if (pi != null) IslandServices.send(this, pi) else openApp()
                    }
                }
            } else sideHud.message(app?.icon, title.ifBlank { app?.label ?: "Message" }, text) { openApp() }
            return
        }
        // Top island (when messages aren't going to the side island): its own app filter applies.
        if (!settings.islandAllows("note")) return
        if (settings.islandNoteMode == "chosen" && pkg !in settings.islandNoteApps) return
        if (!settings.island || (!isActive && overlayIsland == null)) return
        island.flash(IslandActivity("note", app?.icon, R.drawable.ic_music, Color.WHITE,
            title.ifBlank { app?.label ?: "Notification" }, text, null, false, Color.WHITE,
            if (app != null) listOf("Open" to { launch(app, null) }) else emptyList(),
            open = if (app != null) ({ launch(app, null) }) else null), 4500)
        haptic(root, HapticFeedbackConstants.CONTEXT_CLICK)
    }

    /** App Library smart folders: 3 big icons + a mini cluster that opens the whole folder. */
    private fun buildLibraryFolders(): View {
        val groups = AppCategories.build(this, allApps, recentKeys())
        val grid = GridLayout(this).apply { columnCount = 2; clipChildren = false; useDefaultMargins = false }
        groups.forEachIndexed { index, (name, apps) ->
            val cell = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
            // A square glass card sized from the column it actually gets, with its four
            // quadrants laid out evenly, so the icons are centred on every screen width.
            val box = Quad2x2(this, pad = dp(12), gap = dp(10)).apply {
                background = Glass.panel(this@MainActivity, 26f)
            }
            val showBig = if (apps.size <= 4) apps.size else 3
            for (k in 0 until showBig) {
                val a = apps[k]
                val iv = ImageView(this).apply {
                    setImageBitmap(a.icon)
                    scaleType = ImageView.ScaleType.FIT_CENTER
                    outlineProvider = roundedOutline(); clipToOutline = true
                    contentDescription = a.label
                    setOnClickListener { launch(a, it) }
                    setOnLongClickListener { showAppMenu(a, it); true }
                }
                iv.setOnTouchListener(pressEffect(iv))
                box.addView(iv)
            }
            if (apps.size > 4) {
                // Fourth quadrant: four small icons in the same 2×2 rhythm; tap to open the group.
                val mini = Quad2x2(this, pad = dp(3), gap = dp(5)).apply {
                    contentDescription = "More in $name"
                    setOnClickListener { showLibraryFolder(name, apps) }
                }
                for (a in apps.drop(3).take(4)) {
                    mini.addView(ImageView(this).apply {
                        setImageBitmap(a.icon); scaleType = ImageView.ScaleType.FIT_CENTER
                        outlineProvider = roundedOutline(); clipToOutline = true
                        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                    })
                }
                mini.setOnTouchListener(pressEffect(mini))
                box.addView(mini)
            }
            val left = index % 2 == 0
            cell.addView(box, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
                // 16dp between the two columns; outer edges line up with the search field.
                if (left) marginEnd = dp(8) else marginStart = dp(8)
            })
            cell.addView(TextView(this).apply {
                text = name; setTextColor(Color.WHITE); textSize = 12f; gravity = Gravity.CENTER
                maxLines = 1; ellipsize = TextUtils.TruncateAt.END
                setShadowLayer(6f, 0f, 1f, 0x99000000.toInt()); setPadding(0, dp(6), 0, dp(12))
                setOnClickListener { showLibraryFolder(name, apps) }
            }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
                if (left) marginEnd = dp(8) else marginStart = dp(8)
            })
            grid.addView(cell, GridLayout.LayoutParams(GridLayout.spec(GridLayout.UNDEFINED),
                GridLayout.spec(GridLayout.UNDEFINED, 1f)).apply { width = 0 })
        }
        return grid
    }

    private fun showLibraryFolder(name: String, apps: List<AppInfo>) {
        haptic(root, HapticFeedbackConstants.CONTEXT_CLICK)
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = Glass.folder(this@MainActivity, 30f)
            setPadding(dp(16), dp(16), dp(16), dp(16))
        }
        panel.addView(TextView(this).apply {
            text = name; textSize = 20f; setTextColor(Color.WHITE)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        })
        val colsN = if (apps.size <= 4) 2 else 3
        val grid = RecyclerView(this).apply { layoutManager = GridLayoutManager(this@MainActivity, colsN) }
        panel.addView(grid, LinearLayout.LayoutParams(MATCH_PARENT,
            minOf(dp(108) * ((apps.size + colsN - 1) / colsN) + dp(8), (resources.displayMetrics.heightPixels * 0.6f).toInt())))
        val dialog = folderDialog(panel, if (apps.size <= 4) 0.66f else 0.88f)
        grid.adapter = AppListAdapter(true, { a, v -> dialog.dismiss(); launch(a, v) }, { a, v -> showAppMenu(a, v) })
            .apply { submit(apps) }
        if (anim > 0f) {
            panel.alpha = 0f
            Motion.scaleTo(panel, 1f, Motion.BOUNCY, start = 0.72f)
            Motion.alphaTo(panel, 1f, Motion.SNAPPY)
        }
    }

    /** Spotlight: quick actions, settings and contacts above the app results. */
    private var pendingExtras = ""
    private val extrasTask = Runnable { renderSearchExtras(pendingExtras) }

    private fun renderSearchExtras(query: String) {
        if (!::searchExtras.isInitialized) return
        searchExtras.removeAllViews()
        if (query.length < 2) return
        fun section(title: String) = searchExtras.addView(TextView(this).apply {
            text = title; setTextColor(0xB3FFFFFF.toInt()); textSize = 13f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL); setPadding(dp(4), dp(14), 0, dp(6))
        })
        fun row(icon: String, title: String, sub: String, onClick: () -> Unit) {
            val r = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(12), dp(9), dp(12), dp(9))
                background = Glass.panel(this@MainActivity, 16f)
            }
            r.addView(TextView(this).apply {
                text = icon; textSize = 18f; gravity = Gravity.CENTER; background = Glass.circle(0x33FFFFFF)
            }, LinearLayout.LayoutParams(dp(40), dp(40)))
            r.addView(TextView(this).apply {
                text = if (sub.isEmpty()) title else "$title\n$sub"; setTextColor(Color.WHITE); textSize = 15f
                setPadding(dp(12), 0, 0, 0)
            }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            r.setOnClickListener { haptic(r, HapticFeedbackConstants.CONTEXT_CLICK); closeSearch(false); onClick() }
            searchExtras.addView(r, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = dp(6) })
        }

        // Typing "timer" shows a Start Timer entry: tap it (or press Enter) to pop up the dial.
        val tq = query.trim().lowercase()
        if (tq.length >= 3 && ("timer".startsWith(tq) || tq.contains("timer"))) {
            section("Timer")
            row("⏱", "Start Timer", "Tap or press Enter to adjust the time") { showTimerPopup() }
            searchExtras.getChildAt(searchExtras.childCount - 1)?.let { r ->
                ((r as? LinearLayout)?.getChildAt(0))?.background = Glass.circle(IslandAccent.color)
            }
        }
        val shortcuts = SpotlightExtras.shortcuts(query, { m -> TimerState.start(this, m) }, { openControlCenter() },
            { id -> setFocus(id) })
        if (shortcuts.isNotEmpty()) { section("Shortcuts"); shortcuts.forEach { r -> row(r.icon, r.title, r.subtitle, r.action) } }
        val sets = SpotlightExtras.settings(query) { intent ->
            runCatching { startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        }
        if (sets.isNotEmpty()) { section("Settings"); sets.forEach { r -> row(r.icon, r.title, r.subtitle, r.action) } }
        if (settings.ios("spotlight")) {
            // Better Spotlight (feature 27): the launcher's own settings pages and your photos by name.
            val mine = launcherSettingsMatches(tq)
            if (mine.isNotEmpty()) { section("BLACKGATE LUNCHER"); mine.forEach { (t, page) -> row("⚙", t, "BLACKGATE LUNCHER Settings") {
                runCatching { startActivity(Intent(this, SettingsActivity::class.java).putExtra("page", page)) } } } }
            if (checkSelfPermission(android.Manifest.permission.READ_MEDIA_IMAGES) == android.content.pm.PackageManager.PERMISSION_GRANTED ||
                (Build.VERSION.SDK_INT < 33 && checkSelfPermission(android.Manifest.permission.READ_EXTERNAL_STORAGE) == android.content.pm.PackageManager.PERMISSION_GRANTED)) {
                io.execute {
                    val found = findPhotos(query)
                    mainHandler.post {
                        if (pendingExtras != query || isDestroyed || found.isEmpty()) return@post
                        section("Photos")
                        found.forEach { (name, uri) -> row("🖼", name, "Photos") {
                            runCatching { startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "image/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)) }
                        } }
                    }
                }
            }
        }
        if (SpotlightExtras.hasContactsPermission(this)) {
            // Look contacts up in the background, then add them if the query hasn't changed.
            io.execute {
                val people = runCatching { SpotlightExtras.contacts(this, query) }.getOrDefault(emptyList())
                mainHandler.post { if (pendingExtras == query && !isDestroyed) addContactRows(people, ::section, ::row) }
            }
        } else if (!prefs.getBoolean("asked_contacts", false)) {
            section("Contacts")
            row("👤", "Show contacts in Search", "Tap to allow") {
                prefs.edit().putBoolean("asked_contacts", true).apply()
                requestPermissions(arrayOf(android.Manifest.permission.READ_CONTACTS), 4400)
            }
        }
    }

    private fun addContactRows(
        people: List<SpotlightExtras.Contact>,
        section: (String) -> Unit,
        row: (String, String, String, () -> Unit) -> Unit
    ) {
        run {
            if (people.isNotEmpty()) {
                section("Contacts")
                for (c in people) row("👤", c.name, c.number ?: "") {
                    val num = c.number
                    runCatching {
                        startActivity(if (num != null) Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(num)))
                            else Intent(Intent.ACTION_VIEW, c.uri))
                    }
                }
            }
        }
    }

    private fun applyGlassWallpaper() {
        val m = resources.displayMetrics
        val w = m.widthPixels
        val h = (m.heightPixels * 1.1f).toInt()
        io.execute {
            val ok = runCatching {
                val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                val c = Canvas(bmp)
                c.drawColor(0xFF141416.toInt())
                val p = Paint(Paint.ANTI_ALIAS_FLAG)
                p.shader = RadialGradient(
                    w * 0.3f, h * 0.3f, w * 1.1f,
                    intArrayOf(0xFF8A8A8F.toInt(), 0xFF3C3C40.toInt(), 0x00000000),
                    floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP
                )
                c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
                p.shader = RadialGradient(
                    w * 0.85f, h * 0.78f, w * 0.85f,
                    intArrayOf(0xB06A6A6E.toInt(), 0x00000000), null, Shader.TileMode.CLAMP
                )
                c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
                WallpaperManager.getInstance(this).setBitmap(bmp, null, true, WallpaperManager.FLAG_SYSTEM)
            }.isSuccess
            mainHandler.post { toast(if (ok) "Wallpaper applied" else "Couldn't set wallpaper") }
        }
    }

    private fun isDefaultHome(): Boolean {
        val ri = packageManager.resolveActivity(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),
            PackageManager.MATCH_DEFAULT_ONLY
        )
        return ri?.activityInfo?.packageName == packageName
    }

    private fun openHomeSettings() {
        runCatching { startActivity(Intent(SysSettings.ACTION_HOME_SETTINGS)) }
            .onFailure { runCatching { startActivity(Intent(SysSettings.ACTION_SETTINGS)) } }
    }

    // ================================================================ receivers

    private fun registerReceivers() {
        runCatching { getSystemService(android.hardware.display.DisplayManager::class.java)
            .registerDisplayListener(rotationListener, android.os.Handler(android.os.Looper.getMainLooper())) }
        val pf = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addDataScheme("package")
        }
        ContextCompat.registerReceiver(this, packageReceiver, pf, ContextCompat.RECEIVER_EXPORTED)
        ContextCompat.registerReceiver(
            this, batteryReceiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED), ContextCompat.RECEIVER_EXPORTED
        )?.let { updateBattery(it) }
        ContextCompat.registerReceiver(this, islandSystemReceiver, IntentFilter().apply {
            addAction(android.os.PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
            addAction(android.app.NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
            addAction(android.bluetooth.BluetoothDevice.ACTION_ACL_CONNECTED)
            addAction(android.bluetooth.BluetoothDevice.ACTION_ACL_DISCONNECTED)
        }, ContextCompat.RECEIVER_EXPORTED)
        StopwatchState.load(this)
        StopwatchState.add(stopwatchListener)
        refreshIslandStopwatch()
    }

    private fun updateBattery(i: Intent) {
        val level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
        if (level >= 0 && scale > 0) batteryLevel = (level * 100f / scale).roundToInt()
        val status = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        batteryCharging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
        batteryRing?.let {
            it.level = batteryLevel
            it.charging = batteryCharging
        }
        batteryText?.text = "$batteryLevel%"
        if (::chargingRing.isInitialized && Ios.chargingRing(settings.ios("charging"), wasCharging, batteryCharging, isActive && !overlayOpen())) {
            chargingRing.level = batteryLevel; chargingRing.show()
        }
        if (!batteryCharging && ::standBy.isInitialized && standBy.isShowing) standBy.hide()
        else if (::standBy.isInitialized) standBy.refreshBattery()
        if (::island.isInitialized && wasCharging == false && batteryCharging) {
            if (settings.gilbertEmotions) island.faceReact("excited", 3000)
            if (settings.islandFace) { SoundFX.play(this, "happy"); island.say(listOf("Charging! ⚡ Thank you~", "Yay, power! 🔋", "Mmm, electricity 😋").random()) }
            if (!settings.islandChargingStay) island.flash(IslandActivity(
                "charging", null, R.drawable.ic_bolt, 0xFF30D158.toInt(), "Charging", "Battery $batteryLevel%",
                "$batteryLevel%", false, 0xFF30D158.toInt(),
                accessory = { ProgressRingView(it, 0xFF30D158.toInt(), { batteryLevel / 100f }, tick = false) }
            ), 4500)
        }
        if (::island.isInitialized) {
            val warnAt = listOf(20, 10, 5).firstOrNull { batteryLevel <= it }
            if (!batteryCharging && warnAt != null && lastLowWarn != warnAt) {
                lastLowWarn = warnAt
                haptic(root, HapticFeedbackConstants.LONG_PRESS)
                island.flash(IslandActivity("lowbattery", null, R.drawable.ic_cc_battery, 0xFFFF453A.toInt(), "Low Battery",
                    "$batteryLevel% remaining", "$batteryLevel%", false, 0xFFFF453A.toInt(),
                    accessory = { ProgressRingView(it, 0xFFFF453A.toInt(), { batteryLevel / 100f }, tick = false) }), 5000)
            }
            if (batteryCharging) lastLowWarn = null
            if (batteryCharging && batteryLevel >= 100 && !fullShown) {
                fullShown = true
                island.flash(IslandActivity("charged", null, R.drawable.ic_bolt, 0xFF30D158.toInt(), "Fully Charged",
                    "", "100%", false, 0xFF30D158.toInt()), 4000)
            }
            if (!batteryCharging) fullShown = false
        }
        // Settings › Dynamic Island › Keep Charging Shown: a persistent charging activity.
        if (::island.isInitialized) {
            if (!settings.islandChargingStay && chargingPinned) { chargingPinned = false; island.remove("charging") }
            if (settings.islandChargingStay && batteryCharging) chargingPinned = true
            if (settings.islandChargingStay && batteryCharging) island.put(IslandActivity("charging", null, R.drawable.ic_bolt,
                0xFF30D158.toInt(), "Charging", "Battery $batteryLevel%", "$batteryLevel%", false, 0xFF30D158.toInt(),
                accessory = { ProgressRingView(it, 0xFF30D158.toInt(), { batteryLevel / 100f }, tick = false) }))
            else if (settings.islandChargingStay && !batteryCharging) { chargingPinned = false; island.remove("charging") }
        }
        wasCharging = batteryCharging
    }
    private var lastLowWarn: Int? = null
    private var chargingPinned = false
    private var fullShown = false

    // ================================================================ iPhone features (Ios.kt)

    private fun setupIos() {
        val blur = { on: Boolean ->
            animateBlur(if (on) dp(24).toFloat() else 0f, dur(260))
            if (!on) sky?.postDelayed({ sky?.wake() }, 300)
        }
        nc = NotificationCenter(this, root, stage).apply {
            onBlur = blur
            appInfo = { pkg ->
                allApps.firstOrNull { it.packageName == pkg }?.let { it.icon to it.label }
                    ?: runCatching { null to packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString() }.getOrNull()
            }
            summary = { summaryItems() }
            onSummaryRead = { clearSummary() }
        }
        todayView = TodayView(this, root, stage).apply { onBlur = blur; cards = { todayCards() }; onEdit = { showWidgetGallery() } }
        sideClock = SideClock(this, root, stage).apply {
            slides = { settings.sideSlides }
            battery = { batteryLevel }; charging = { batteryCharging }
            animated = { settings.duoAnimations }
            onUserClose = { tilt.dismissed = true }
            // The sidebar, island and other floating parts step aside while the clock shows.
            onBlur = { on -> landscapeChrome(!on) }
        }
        standBy = StandBy(this, root, stage).apply { battery = { batteryLevel }; charging = { batteryCharging }; photo = { photoCache.values.firstOrNull() }; onUserClose = { tilt.dismissed = true } }
        lockCover = LockCover(this, root, stage).apply {
            onBlur = blur
            info = { listOfNotNull("⚡ $batteryLevel%", InfoData.weather?.let { "${it.temp}°" }).joinToString("  ·  ") }
        }
        chargingRing = ChargingRing(this, root, stage)
        landscape = LandscapeHome(this, root, stage).apply {
            apps = { pages.filterIsInstance<Page.Home>().flatMap { p -> p.apps.map { it.first } } }
            dock = { dockApps() }
            onLaunch = { a, v -> launch(a, v) }
            folderOf = { a ->
                folderId(a)?.let { id -> folders().firstOrNull { it.id == id } }?.let { g ->
                    val byKey = allApps.associateBy { it.key }
                    g.name to g.keys.mapNotNull { byKey[it] }
                }
            }
            onChrome = { show -> landscapeChrome(show) }
            battery = { batteryLevel }
            charging = { batteryCharging }
            photos = { photoCache.values.toList() }
            live = { if (::island.isInitialized && settings.island && settings.duoIsland) island.liveList() else emptyList() }
            islandOn = { settings.island && settings.duoIsland }
            editable = { settings.duoEditable }
            appleBar = { settings.duoAppleBar }
            animated = { settings.duoAnimations }
            lockAllowed = { settings.duoLockButton }
            switcherOn = { settings.duoSwitcher }
            hideNav = { settings.duoHideNav }
            ownRecents = { settings.duoOwnRecents }
            recents = { switcherEntries().map { it.app to it.lastUsed } }
            onRemoveRecent = { a -> dismissFromSwitcher(a) }
            locked = { settings.duoLockButton && settings.duoLock }
            onLock = { on -> settings.duoLock = on }
            searchApps = { allApps }
            onEditHome = { hide(immediate = true); tilt.dismissed = true; enterEditMode() }
        }
        stage.onEvict = { id -> if (id == "charging") chargingRing.hide(immediate = true) }
        orientationWatch = object : android.view.OrientationEventListener(this) {
            override fun onOrientationChanged(deg: Int) = onTilt(deg)
        }
        controlCenter.runControl = { id, v -> controlCenter.hide(); runShortcut(id, v) }
        applyIosSettings()
    }

    /**
     * Apple Fluid Motion: ask Android for the screen's fastest refresh rate (90/120 Hz phones) at the
     * current resolution, so every animation gets the most frames. Off = Android's own choice.
     */
    private fun applyRefreshRate() {
        runCatching {
            val lp = window.attributes
            val want = if (settings.appleMotion) {
                @Suppress("DEPRECATION") val d = if (Build.VERSION.SDK_INT >= 30) display else windowManager.defaultDisplay
                val cur = d?.mode
                d?.supportedModes?.filter { cur == null || (it.physicalWidth == cur.physicalWidth && it.physicalHeight == cur.physicalHeight) }
                    ?.maxByOrNull { it.refreshRate }?.modeId ?: 0
            } else 0
            if (lp.preferredDisplayModeId != want) { lp.preferredDisplayModeId = want; window.attributes = lp }
        }
    }

    /** Re-read every iPhone feature switch (called after Settings change). */
    private fun applyIosSettings() {
        Motion.bouncy = settings.ios("spring")
        Motion.fluid = settings.appleMotion
        applyRefreshRate()
        Glass.shine = settings.ios("shine")
        if (::island.isInitialized) {
            island.splitOn = settings.ios("split")
            island.liquidSplit = settings.islandLiquidSplit
            island.swipeCollapse = settings.islandSwipeCollapse
            IslandFrames.on = settings.islandFrameCheck
            island.keepOpenPanel = settings.islandKeepOpen
            vault?.sync()
            if (overlayRoot != null) syncLandDock()
            island.revealBySpace = settings.islandRevealSpace
            // The same functions drive the side bubble and the tap-to-peek on the resting island.
            val modes = if ((settings.ios("split") && settings.islandSideFns) || settings.islandPeek) sideModes() else emptyList()
            island.sideModes = if (settings.ios("split") && settings.islandSideFns) modes else emptyList()
            island.peekModes = if (settings.islandPeek) modes else emptyList()
            overlayIsland?.peekModes = island.peekModes
            island.morphOn = settings.ios("morph")
        }
        if (::controlCenter.isInitialized) {
            controlCenter.pagesOn = settings.ios("ccpages")
            controlCenter.resizeOn = settings.ios("ccresize")
            controlCenter.bounceIn = settings.ios("ccbounce")
        }
        if (!tiltWanted()) orientationWatch?.disable() else if (isActive) runCatching { orientationWatch?.enable() }
        if (!settings.ios("landscape") && ::landscape.isInitialized) landscape.hide(immediate = true)
        if (!settings.ios("standby") && ::standBy.isInitialized) standBy.hide(immediate = true)
        setupSky()
        applyFocusLock()
    }

    private fun openNc() {
        if (!::nc.isInitialized || overlayOpen()) return
        nc.topInset = insetTop; nc.bottomInset = insetBottom
        if (nc.show()) haptic(root, HapticFeedbackConstants.CLOCK_TICK)
    }

    private fun openToday() {
        if (!::todayView.isInitialized || overlayOpen()) return
        todayView.topInset = insetTop; todayView.bottomInset = insetBottom
        if (todayView.show()) haptic(root, HapticFeedbackConstants.CLOCK_TICK)
    }

    /** Today View cards: fresh each time it opens. */
    private fun todayCards(): List<View> {
        fun sized(v: View, h: Int) = FrameLayout(this).apply { addView(v, FrameLayout.LayoutParams(MATCH_PARENT, dp(h))) }
        val out = ArrayList<View>()
        val byKey = allApps.associateBy { it.key }
        val sugg = (siriSuggestions().mapNotNull { byKey[it] } + recentKeys().mapNotNull { byKey[it] }).distinctBy { it.key }.take(4)
        if (sugg.isNotEmpty()) {
            val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14), dp(12), dp(14), dp(12)) }
            col.addView(TextView(this).apply { text = "SIRI SUGGESTIONS"; textSize = 11f; setTextColor(0x99FFFFFF.toInt()); typeface = Typeface.create("sans-serif-medium", Typeface.BOLD) })
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for (a in sugg) row.addView(LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
                addView(ImageView(this@MainActivity).apply { setImageBitmap(a.icon) }, LinearLayout.LayoutParams(dp(54), dp(54)))
                addView(TextView(this@MainActivity).apply { text = a.label; textSize = 11f; setTextColor(Color.WHITE); maxLines = 1; gravity = Gravity.CENTER; ellipsize = TextUtils.TruncateAt.END })
                setOnClickListener { v -> todayView.hide(true); launch(a, v) }
            }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { topMargin = dp(8) })
            col.addView(row)
            out += col
        }
        InfoData.loadWeather(this); InfoData.refreshWeather(this)
        // Weather: the full card once there's data, otherwise one slim "tap to update" row (no empty box).
        out += if (InfoData.weather != null) sized(InfoViews.todayWeather(this), 150) else LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(16), dp(14), dp(16), dp(14))
            addView(TextView(this@MainActivity).apply { text = "⛅"; textSize = 26f }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginEnd = dp(12) })
            addView(TextView(this@MainActivity).apply {
                text = "Weather\nTap to update · needs location"; setTextColor(0xCCFFFFFF.toInt()); textSize = 14f
            })
            setOnClickListener { InfoData.refreshWeather(this@MainActivity, force = true); toast("Updating weather…") }
        }
        if (settings.ios("interactive")) out += IosWidgets.reminders(this, 4, onOpen = { todayView.hide(true); showTasksPanel() }) { todayView.hide(true); addReminder() }
        if (settings.ios("screentime")) out += IosWidgets.screenTime(this) { pkg -> allApps.firstOrNull { it.packageName == pkg }?.label }
        InfoData.startSteps(this)
        out += FrameLayout(this).apply { setPadding(dp(16), dp(14), dp(16), dp(14)); addView(InfoViews.stepsCard(this@MainActivity, compact = true)) }
        if (settings.ios("stocks")) out += IosWidgets.stocks(this, Ios.cleanTickers(settings.stockTickers)) { todayView.hide(true); editStocks() }
        return out
    }

    /** Zoom Back to Icon (feature 2): coming home, the Home Screen settles from the icon you opened. */
    private fun zoomBackToIcon() {
        val v = lastLaunchView
        lastLaunchView = null
        if (v == null || !v.isAttachedToWindow || !::content.isInitialized ||
            !Ios.zoomBack(settings.ios("zoomback"), anim > 0f, System.currentTimeMillis() - lastLaunchAt, overlayOpen(), editMode)) return
        val loc = IntArray(2); val cl = IntArray(2)
        v.getLocationOnScreen(loc); content.getLocationOnScreen(cl)
        content.animate().cancel()
        Motion.cancel(content)
        content.pivotX = loc[0] - cl[0] + v.width / 2f
        content.pivotY = loc[1] - cl[1] + v.height / 2f
        Motion.scaleTo(content, 1f, Motion.CALM, start = 1.1f)
        Motion.alphaTo(content, 1f, Motion.CALM, start = 0.55f)
        Motion.scaleTo(v, 1f, Motion.BOUNCY, start = 1.22f)
        if (currentBlur > 0f && menuLayer == null && searchOverlay.visibility != View.VISIBLE) animateBlur(0f, dur(320))
        // Put the pivot back once settled, so other animations zoom from the centre again.
        content.postDelayed({
            if (abs(content.scaleX - 1f) < 0.01f) { content.pivotX = content.width / 2f; content.pivotY = content.height / 2f }
        }, (900 * Motion.scale.coerceAtLeast(0.3f)).toLong())
    }

    /** Siri Suggestions (feature 28): apps you usually open around this time. */
    private fun siriSuggestions(): List<String> {
        val now = System.currentTimeMillis()
        val log = prefs.getString("launch_log", "").orEmpty().split('\n').mapNotNull { l ->
            val i = l.indexOf('|'); if (i <= 0) null else l.substring(0, i).toLongOrNull()?.let { Ios.Launch(l.substring(i + 1), it) }
        }
        val visible = allApps.map { it.key }.toSet()
        return Ios.suggest(log, now, 4, emptySet(), java.util.TimeZone.getDefault().getOffset(now).toLong()).filter { it in visible }
    }

    // ---- Scheduled Summary (feature 24)
    private fun holdForSummary(pkg: String, title: String, text: String) {
        val clean = { x: String -> x.replace('\t', ' ').replace('\n', ' ').take(200) }
        val q = (prefs.getString("summary_q", "").orEmpty().split('\n').filter { it.isNotBlank() } +
            "$pkg\t${clean(title)}\t${clean(text)}").takeLast(60)
        prefs.edit().putString("summary_q", q.joinToString("\n")).apply()
    }

    private fun summaryItems(): List<Triple<String, String, String>> {
        if (!prefs.getBoolean("summary_ready", false)) return emptyList()
        return prefs.getString("summary_q", "").orEmpty().split('\n').mapNotNull { l ->
            val p = l.split('\t'); if (p.size < 3) null
            else Triple(p[0], allApps.firstOrNull { it.packageName == p[0] }?.label ?: p[0], p[1].ifBlank { p[2] } + if (p[1].isNotBlank() && p[2].isNotBlank()) " — ${p[2]}" else "")
        }
    }

    private fun clearSummary() { prefs.edit().remove("summary_q").putBoolean("summary_ready", false).apply() }

    private fun checkSummary() {
        // The live sky follows the real weather (cheap check, every 10 s with the island info).
        sky?.let { v ->
            val want = Ios.sky(InfoData.weather?.code ?: 0, java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY))
            if (v.sky != want) v.sky = want else v.wake()
        }
        if (!settings.ios("summary")) return
        val now = System.currentTimeMillis()
        val nowMin = (now + java.util.TimeZone.getDefault().getOffset(now)) / 60_000L
        val last = prefs.getLong("summary_last", -1L)
        if (last < 0) { prefs.edit().putLong("summary_last", nowMin).apply(); return }
        if (!Ios.summaryDue(settings.summaryTimes, last, nowMin)) return
        prefs.edit().putLong("summary_last", nowMin).apply()
        val n = prefs.getString("summary_q", "").orEmpty().split('\n').count { it.isNotBlank() }
        if (n == 0) return
        prefs.edit().putBoolean("summary_ready", true).apply()
        if (::island.isInitialized) island.flash(IslandActivity("summary", null, R.drawable.ic_cc_bell, IslandAccent.color,
            "Your Summary", "$n notification${if (n == 1) "" else "s"} · pull down from the top", null, false, IslandAccent.color), 5000)
    }

    // ---- StandBy (feature 31): phone on its side while charging.
    private val tilt = Ios.TiltMachine()

    /** Phone angle → StandBy / Landscape Home (rules + tests in Ios.TiltMachine). */
    private fun onTilt(deg: Int) {
        // Never let a sideways screen take the launcher down (a crash makes the phone drop it as Home app).
        runCatching { onTiltInner(deg) }.onFailure { android.util.Log.w("Luncher", "tilt", it) }
    }

    private fun onTiltInner(deg: Int) {
        if (!::standBy.isInitialized || !::landscape.isInitialized || !::sideClock.isInitialized) return
        // Keep the machine in step with what's really on screen (a panel may have been closed by Back).
        tilt.showing = when { sideClock.isShowing || landscape.isShowing -> "landscape"; standBy.isShowing -> "standby"; else -> null }
        if (tilt.showing != null) tilt.showingTurn = when { sideClock.isShowing -> sideClock.turn; landscape.isShowing -> landscape.turn; else -> standBy.turn }
        val free = isActive && !editMode && drag == null && widgetDrag == null &&
            !(overlayOpen() && !landscape.isShowing && !standBy.isShowing && !sideClock.isShowing)
        // With the iPhone Duo landscape page on, sideways is always Duo (it shows charging itself).
        when (val t = tilt.feed(deg, System.currentTimeMillis(), batteryCharging, settings.ios("standby") && !settings.ios("landscape"),
            settings.ios("landscape"), autoRotateOn(), free)) {
            is Ios.Tilt.Hide -> {
                // "Stay in Duo" is on: the Duo page stays even with the phone upright (Back still closes it).
                if (landscape.isShowing && settings.duoLockButton && settings.duoLock) tilt.showing = "landscape"
                else { landscape.hide(); standBy.hide(); sideClock.hide() }
            }
            // iPhone Duo is retired: sideways now shows the Sideways Clock.
            is Ios.Tilt.Flip -> { landscape.hide(immediate = true); sideClock.hide(immediate = true); sideClock.turn = t.turn; sideClock.show() }
            is Ios.Tilt.ShowStandby -> { landscape.hide(immediate = true); sideClock.hide(immediate = true); standBy.turn = t.turn; standBy.show() }
            is Ios.Tilt.ShowLandscape -> { sideClock.turn = t.turn; sideClock.show() }
            else -> {}
        }
    }

    /** Hide (false) or bring back (true) the floating extras that would sit wrongly over the landscape page. */
    private fun landscapeChrome(show: Boolean) {
        FloatHold.set(!show)
        if (!show) {
            tapZone?.setHidden(true)
            ToolsBar.current?.setSearching(true)
            if (::sideHud.isInitialized) runCatching { sideHud.dismiss() }
            sidebar?.detach()
            if (::island.isInitialized) island.enabled = false
        } else {
            tapZone?.setHidden(GameState.playing || searchingNow)
            ToolsBar.current?.setSearching(false)
            if (::sideHud.isInitialized) runCatching { sideHud.rest() }
            setupSidebar()
            if (::island.isInitialized) island.enabled = settings.island
        }
    }

    /** Respect the phone's rotation lock, like the iPhone's Portrait Orientation Lock. */
    private fun autoRotateOn(): Boolean =
        runCatching { SysSettings.System.getInt(contentResolver, SysSettings.System.ACCELEROMETER_ROTATION) == 1 }.getOrDefault(true)

    private fun tiltWanted() = settings.ios("standby") || settings.ios("landscape")

    // ---- Live weather wallpaper (feature 33)
    private fun setupSky() {
        if (!::root.isInitialized) return
        if (!settings.ios("weatherwall")) { sky?.let { root.removeView(it) }; sky = null; return }
        val v = sky ?: SkyView(this).also { sky = it; root.addView(it, 1, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT)) }
        InfoData.loadWeather(this); InfoData.refreshWeather(this)
        v.sky = Ios.sky(InfoData.weather?.code ?: 0, java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY))
        val pm = getSystemService(android.os.PowerManager::class.java)
        v.fps = { Ios.skyFps(v.sky, isActive && stage.backgroundMayAnimate() && !overlayOpen() && drag == null, runCatching { pm.isPowerSaveMode }.getOrDefault(false)) }
        v.wake()
    }

    /** Focus Home Pages (feature 30): a Focus can keep you on its page. */
    private fun applyFocusLock() {
        if (!::pager.isInitialized) return
        val f = focusId
        val lock = f != null && settings.ios("focuspages") && Focus.onlyPage(this, f) && !editMode && drag == null
        pager.isUserInputEnabled = !lock
    }

    /** One place that runs a shortcut / control (Shortcuts widget, Control Center page 2). */
    private fun runShortcut(id: String, v: View?) {
        val task = Intent.FLAG_ACTIVITY_NEW_TASK
        fun start(i: Intent) = runCatching { startActivity(i.addFlags(task)) }.isSuccess
        when (id) {
            "torch" -> setTorch(!torchOn)
            "timer" -> showTimerPicker(v)
            "alarm" -> openIntent(Intent(AlarmClock.ACTION_SHOW_ALARMS), v)
            "camera", "qr" -> if (!start(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA))) toast("No camera app found")
            "calc" -> if (!start(Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_CALCULATOR))) toast("No calculator app found")
            "wifi" -> if (Build.VERSION.SDK_INT < 29 || !start(Intent(SysSettings.Panel.ACTION_WIFI))) start(Intent(SysSettings.ACTION_WIFI_SETTINGS))
            "bt" -> start(Intent(SysSettings.ACTION_BLUETOOTH_SETTINGS))
            "record" -> if (!start(Intent(MediaStore.Audio.Media.RECORD_SOUND_ACTION))) toast("No voice recorder app found")
            "cc" -> openControlCenter()
            "focus" -> showFocusSheet()
            "search" -> openSearch()
            "lock" -> lockScreen()
            "notes" -> addReminder()
            "today" -> openToday()
            "standby" -> if (::standBy.isInitialized && !overlayOpen()) { standBy.turn = -90f; standBy.show() }
            "settings" -> openSettings()
            "screen" -> if (!start(Intent("android.settings.DIGITAL_WELLBEING_SETTINGS"))) start(Intent(SysSettings.ACTION_USAGE_ACCESS_SETTINGS))
        }
    }

    private fun addReminder() = showTasksPanel(compose = true)

    private fun editStocks() {
        val input = glassField(settings.stockTickers).apply { hint = "AAPL, GOOGL, TSLA"; isSingleLine = true }
        AlertDialog.Builder(this, R.style.Theme_Luncher_Dialog).setTitle("Stocks (up to 4)").setView(wrapField(input))
            .setPositiveButton("Save") { _, _ ->
                val list = Ios.cleanTickers(input.text.toString())
                if (list.isNotEmpty()) {
                    settings.stockTickers = list.joinToString(",")
                    prefs.edit().remove("stk_time").apply()
                    refreshPages()
                }
            }.setNegativeButton("Cancel", null).show()
    }

    /** Glass Quick Actions (feature 14): the app's own shortcuts at the top of its menu. */
    private fun appShortcuts(app: AppInfo): List<MenuItem> = runCatching {
        val la = getSystemService(android.content.pm.LauncherApps::class.java)
        if (!la.hasShortcutHostPermission()) return emptyList()
        val q = android.content.pm.LauncherApps.ShortcutQuery().setPackage(app.packageName).setActivity(app.component)
            .setQueryFlags(android.content.pm.LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC or
                android.content.pm.LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST or android.content.pm.LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED)
        la.getShortcuts(q, android.os.Process.myUserHandle()).orEmpty().filter { it.isEnabled }.sortedBy { it.rank }.take(4).map { sc ->
            MenuItem(sc.shortLabel?.toString() ?: "Shortcut") { runCatching { la.startShortcut(sc, null, null) }.onFailure { toast("Can't open this shortcut") } }
        }
    }.getOrDefault(emptyList())

    /** Better Spotlight (feature 27): Apple Launcher's own settings pages. */
    private fun launcherSettingsMatches(q: String): List<Pair<String, String>> {
        if (q.length < 2) return emptyList()
        val pages = listOf(
            "iPhone Features" to "ios", "Appearance & Theme" to "look", "Wallpaper" to "look", "Home Screen & Widgets" to "home",
            "Dock" to "home", "App Library" to "home", "Dynamic Island" to "island", "Sidebar" to "sidebar",
            "Animations & Gestures" to "motion", "Sounds & Haptics" to "sound", "Notifications & Pop-ups" to "gilbert",
            "Backup & Transfer" to "backup", "General" to "general", "Control Centre" to "ios", "StandBy" to "ios", "App Lock" to "ios"
        )
        return pages.filter { (t, _) -> t.lowercase().split(' ', '&', '-').any { w -> w.isNotBlank() && w.startsWith(q) } || t.lowercase().startsWith(q) }
            .distinctBy { it.first }.take(3)
    }

    private fun findPhotos(q: String): List<Pair<String, android.net.Uri>> {
        if (q.trim().length < 3) return emptyList()
        val out = ArrayList<Pair<String, android.net.Uri>>()
        runCatching {
            contentResolver.query(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, arrayOf(MediaStore.Images.Media._ID, MediaStore.Images.Media.DISPLAY_NAME),
                "${MediaStore.Images.Media.DISPLAY_NAME} LIKE ?", arrayOf("%${q.trim()}%"), "${MediaStore.Images.Media.DATE_ADDED} DESC")?.use { c ->
                while (c.moveToNext() && out.size < 3) {
                    out += c.getString(1) to android.content.ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, c.getLong(0))
                }
            }
        }
        return out
    }

    // ================================================================ utils

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).roundToInt()
    private fun dp(v: Float): Int = (v * resources.displayMetrics.density).roundToInt()
    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
}
