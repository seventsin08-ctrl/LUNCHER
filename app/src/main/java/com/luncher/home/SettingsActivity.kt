package com.luncher.home

import android.app.Activity
import android.app.AppOpsManager
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.provider.Settings as SysSettings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import androidx.core.app.NotificationManagerCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import kotlin.math.roundToInt

/** iOS-style grouped settings screen for Luncher. */
class SettingsActivity : Activity() {

    private lateinit var s: Settings
    private lateinit var list: LinearLayout
    private var previewRow: LinearLayout? = null
    private var scrollY = 0
    private class Category(val id: String, val title: String, val color: Int, val icon: Int, val sections: List<String>)

    /** iOS-style Settings: a home page of colourful rows, each opening its own page. */
    private val categories = listOf(
        Category("setup", "Permissions & Setup", 0xFF34C759.toInt(), R.drawable.ic_cc_lock, listOf("PERMISSIONS")),
        Category("themes", "Themes", 0xFFBF5AF2.toInt(), R.drawable.ic_cc_contrast, listOf("THEMES")),
        Category("look", "Appearance", 0xFF0A84FF.toInt(), R.drawable.ic_cc_contrast, listOf("APPEARANCE", "THEME", "WALLPAPER")),
        Category("home", "Home Screen & Widgets", 0xFF5E5CE6.toInt(), R.drawable.ic_set_grid, listOf("APPS", "HOME SCREEN", "DOCK", "APP LIBRARY", "WIDGETS")),
        Category("island", "Dynamic Island", 0xFF1C1C1E.toInt(), R.drawable.ic_set_island,
            listOf("DYNAMIC ISLAND", "LANDSCAPE BEHAVIOR", "ISLAND TOOLS", "SIDE ISLAND", "CHAT WINDOW", "ISLAND CONTENT", "ISLAND SERVICES")),
        Category("vault", "BLACKGATE LOCK SYSTEM", 0xFF2C2C2E.toInt(), R.drawable.ic_cc_lock,
            listOf("BLACKGATE LOCK SYSTEM", "REALMS", "AUTOMATIC PROTECTION", "AUTHENTICATION", "PRIVACY & SUPPORT", "APPEARANCE ")),
        Category("sidebar", "Sidebar", 0xFFFF9F0A.toInt(), R.drawable.ic_set_sidebar, listOf("SIDEBAR")),
        Category("motion", "Animations & Gestures", 0xFFFF375F.toInt(), R.drawable.ic_set_hand, listOf("ANIMATIONS", "GESTURES")),
        Category("sound", "Sounds & Haptics", 0xFFFF453A.toInt(), R.drawable.ic_cc_bell, listOf("SOUNDS")),
        Category("phone", "Phone & Connections", 0xFF30D158.toInt(), R.drawable.ic_cc_wifi, listOf("PHONE & CONNECTIVITY", "CONNECTIONS")),
        Category("backup", "Backup & Transfer", 0xFF64D2FF.toInt(), R.drawable.ic_set_backup, listOf("BACKUP & TRANSFER")),
        if (Features.GILBERT) Category("gilbert", "Gilbert", 0xFFFF9F0A.toInt(), R.drawable.ic_set_island, listOf("GILBERT", "GILBERT · BRAIN & MEMORY", "NOTIFICATIONS · POP-UPS"))
            else Category("gilbert", "Notifications", 0xFFFF9F0A.toInt(), R.drawable.ic_set_island, listOf("NOTIFICATIONS · POP-UPS")),
        Category("ios", "iPhone Features", 0xFF0A84FF.toInt(), R.drawable.ic_set_island,
            listOf("ALL IPHONE FEATURES", "LOOK & MOTION", "HOME SCREEN · ICONS", "WIDGETS", "ISLAND · NOTIFICATIONS · CONTROL CENTRE", "SEARCH · FOCUS · EXTRAS")),
        Category("general", "General", 0xFF8E8E93.toInt(), R.drawable.ic_set_gear, listOf("GENERAL", "RESET"))
    )
    private val groups = listOf(listOf("setup"), listOf("vault"), listOf("ios"), listOf("themes", "look", "home", "island", "gilbert", "sidebar"), listOf("motion", "sound", "phone"), listOf("backup", "general"))
    /** null = the Settings home page. */
    private var page: String? = null
    private lateinit var scrollView: ScrollView
    private lateinit var navTitle: TextView
    private lateinit var navBack: View
    private lateinit var navBar: FrameLayout
    private var largeTitle: View? = null

    /** Hologram entrance: each card tilts in and flickers as it locks into place. */
    private fun holoIn() {
        val ease = Motion.ease()
        for (i in 0 until minOf(list.childCount, 14)) {
            val v = list.getChildAt(i)
            v.cameraDistance = 9000f * resources.displayMetrics.density
            v.alpha = 0f; v.rotationX = -22f; v.translationY = dp(14).toFloat()
            v.animate().alpha(1f).rotationX(0f).translationY(0f).setStartDelay(40L + i * 35L).setDuration(380)
                .setInterpolator(ease).withEndAction {
                    android.animation.ValueAnimator.ofFloat(1f, 0.6f, 1f, 0.8f, 1f).apply {
                        duration = 220; addUpdateListener { a -> v.alpha = a.animatedValue as Float }; start()
                    }
                }.start()
        }
    }

    private fun open(id: String?, forward: Boolean) {
        // ODIN'S VAULT settings and the realm manager are the owner's: never opened from a secondary realm.
        if (id == "vault" && !RealmStore.primaryActive(this)) return
        page = id
        build()
        scrollView.scrollTo(0, 0)
        // Slide like iOS: new page comes in from the right, going back comes from the left.
        val w = resources.displayMetrics.widthPixels.toFloat()
        list.translationX = if (forward) w * 0.35f else -w * 0.25f
        list.alpha = 0f
        list.animate().translationX(0f).alpha(1f).setDuration(260)
            .setInterpolator(Motion.ease()).start()
        if (holo) holoIn()
        updateNav()
        list.post { updatePreviewVisibility() }
    }

    @Deprecated("Back on the Settings home page closes Settings")
    override fun onBackPressed() {
        if (page != null) open(null, forward = false) else super.onBackPressed()
    }

    /** Fade the small centred title in once the big title scrolls away. */
    private fun updateNav() {
        if (!::navTitle.isInitialized) return
        navBack.visibility = if (page != null) View.VISIBLE else View.GONE
        navTitle.text = categories.firstOrNull { it.id == page }?.title ?: "Settings"
        val t = largeTitle
        val shown = t == null || scrollY > t.bottom - dp(10)
        navTitle.alpha = if (shown) 1f else 0f
        navBar.background = if (shown) GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
            if (holo) intArrayOf(0xF2020A12.toInt(), 0xCC020A12.toInt(), 0x00000000)
            else intArrayOf(0xF2000000.toInt(), 0xCC000000.toInt(), 0x00000000)) else null
    }

    private val holo get() = s.holoSettings
    private var hc = 0xFF64D2FF.toInt()
    /** Card background: glass panel with a glowing rim (hologram) or the plain dark card. */
    private fun cardBg(r: Float = dp(26).toFloat()): GradientDrawable = if (holo) GradientDrawable(
        GradientDrawable.Orientation.TL_BR, intArrayOf(Holo.alpha(hc, 0x2A), Holo.alpha(hc, 0x0C), Holo.alpha(hc, 0x1E))
    ).apply { cornerRadius = r; setStroke(maxOf(1, dp(1)), Holo.alpha(hc, 0x77)) }
        else GradientDrawable().apply { cornerRadius = r; setColor(0xFF1C1C1E.toInt()) }
    private fun sepColor() = if (holo) Holo.alpha(hc, 0x33) else 0xFF38383A.toInt()
    private fun chevColor() = if (holo) Holo.alpha(hc, 0xAA) else 0xFF5A5A5F.toInt()

    private fun iconSquare(res: Int, color: Int, size: Int = dp(30)) = FrameLayout(this).apply {
        background = if (holo) GradientDrawable().apply {
            cornerRadius = size * 0.26f; setColor(Holo.alpha(hc, 0x22)); setStroke(maxOf(1, dp(1)), Holo.alpha(hc, 0xAA))
        } else GradientDrawable().apply { cornerRadius = size * 0.26f; setColor(color) }
        addView(ImageView(this@SettingsActivity).apply { setImageResource(res); setColorFilter(if (holo) hc else Color.WHITE) },
            FrameLayout.LayoutParams((size * 0.62f).toInt(), (size * 0.62f).toInt(), Gravity.CENTER))
    }

    /** The Settings home page: launcher card on top, then grouped category rows. */
    private fun buildHome() {
        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
            background = cardBg()
        }
        head.addView(ImageView(this).apply {
            setImageDrawable(runCatching { packageManager.getApplicationIcon(packageName) }.getOrNull())
        }, LinearLayout.LayoutParams(dp(58), dp(58)))
        val ver = runCatching { packageManager.getPackageInfo(packageName, 0).versionName }.getOrNull() ?: ""
        head.addView(TextView(this).apply {
            text = "BLACKGATE LUNCHER\nVersion $ver · Home Screen, island, widgets & more"
            setTextColor(Color.WHITE); textSize = 15f; setPadding(dp(14), 0, 0, 0)
        }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        list.addView(head, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = dp(18) })
        // One switch for everything extra; the look of the Home Screen stays.
        val simple = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; background = cardBg() }
        toggle(simple, "Simple Mode", if (s.simpleMode)
            "On — just the normal Home Screen and the Dynamic Island. Sideways Clock, Sidebar, Side Island, Gilbert and pop-ups are off. " +
                "Turn off to bring everything back as it was"
            else "Only the normal Home Screen and the Dynamic Island: turns off the Sideways Clock, the Sidebar, Side Island, Gilbert and pop-ups in one go",
            s.simpleMode) { s.simpleMode = it; SoundFX.play(this, if (it) "close" else "open"); rebuild() }
        list.addView(simple, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = dp(12) })
        // Sideways Clock (replaced iPhone Duo): clock + timer halves, up to 3 slides you set up here.
        val duo = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; background = cardBg() }
        toggle(duo, "Sideways Clock", if (s.simpleMode) "Off while Simple Mode is on" else
            "Turn the phone sideways: a clock on one half, a timer on the other (needs Auto-rotate on)", s.ios("landscape")) {
            s.setIos("landscape", it); rebuild() }
        if (s.ios("landscape")) {
            val slides = s.sideSlides.toMutableList()
            fun pickKind(cur: String, done: (String) -> Unit) {
                val ids = SideClock.KINDS.keys.toList()
                android.app.AlertDialog.Builder(this).setTitle("Show on this half")
                    .setSingleChoiceItems(SideClock.KINDS.values.toTypedArray(), ids.indexOf(cur)) { d, i -> d.dismiss(); done(ids[i]) }
                    .show()
            }
            for ((i, sl) in slides.withIndex()) {
                info(duo, "Slide ${i + 1}")
                button(duo, "Left:  ${SideClock.KINDS[sl.first]}", 0xFF0A84FF.toInt()) {
                    pickKind(sl.first) { k -> slides[i] = k to sl.second; s.sideSlides = slides; rebuild() } }
                button(duo, "Right:  ${SideClock.KINDS[sl.second]}", 0xFF0A84FF.toInt()) {
                    pickKind(sl.second) { k -> slides[i] = sl.first to k; s.sideSlides = slides; rebuild() } }
                if (slides.size > 1) button(duo, "Remove Slide ${i + 1}", 0xFFFF453A.toInt()) {
                    slides.removeAt(i); s.sideSlides = slides; rebuild() }
            }
            if (slides.size < SideClock.MAX_SLIDES) button(duo, "Add Slide (${slides.size}/${SideClock.MAX_SLIDES})", 0xFF30D158.toInt()) {
                val next = listOf("analog" to "stopwatch", "date" to "battery", "clock" to "timer")[slides.size % 3]
                slides += next; s.sideSlides = slides; rebuild() }
            toggle(duo, "Animations", "The clock turns in smoothly when you tilt the phone", s.duoAnimations) { s.duoAnimations = it }
            info(duo, "Swipe left or right between slides. Turn the phone upright or press Back to leave.")
        }
        list.addView(duo, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = dp(12) })
        // Timer: launcher-owned "Timer done" alert + the widget's time adjuster.
        val tmr = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; background = cardBg() }
        toggle(tmr, "Timer Done Alert", "When a timer reaches 0, show a notification and buzz until you tap Stop or swipe it away. " +
            "Off = hand timers to your Clock app like before", s.timerDoneAlert) { on ->
            s.timerDoneAlert = on
            if (on) { TimerState.load(this) } else { TimerAlert.unschedule(this); TimerAlert.stop(this) }
        }
        toggle(tmr, "Timer Widget Adjuster", "Tap the Timer widget's ring to set any length, 1 minute to 3 hours", s.timerWidgetAdjust) { s.timerWidgetAdjust = it }
        if (android.os.Build.VERSION.SDK_INT >= 31 && getSystemService(android.app.AlarmManager::class.java)?.canScheduleExactAlarms() == false) {
            info(tmr, "Alarms & reminders is off for BLACKGATE, so a timer can ring up to a minute late while the launcher is in the background.")
            button(tmr, "Allow Alarms & Reminders…", 0xFF0A84FF.toInt()) {
                runCatching { startActivity(Intent(android.provider.Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, android.net.Uri.parse("package:$packageName"))) }
            }
        }
        if (getSystemService(android.app.NotificationManager::class.java)?.areNotificationsEnabled() == false)
            info(tmr, "Notifications are off for BLACKGATE: a finished timer only buzzes for about 10 seconds. Turn them on in Android Settings › Apps.")
        list.addView(tmr, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = dp(12) })
        val adj = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; background = cardBg() }
        button(adj, "Adjust the Features…", 0xFF0A84FF.toInt()) { rootFrame?.let { FeatureLayoutEditor.show(this, it, s) { rebuild() } } }
        info(adj, "Drag the Dynamic Island, Sidebar and Side Island on a live phone preview.")
        list.addView(adj, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = dp(18) })
        // Like iPhone's "Finish Setting Up": shows until everything the launcher needs is allowed.
        val missing = Setup.items(this).count { !it.allowed(this) }
        if (missing > 0) {
            val fin = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(18), dp(14), dp(14), dp(14))
                background = cardBg()
                setOnClickListener { open("setup", forward = true) }
            }
            fin.addView(title("Finish Setting Up"), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            fin.addView(TextView(this).apply {
                text = "$missing"; setTextColor(Color.WHITE); textSize = 14f; gravity = Gravity.CENTER
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0xFFFF3B30.toInt()) }
            }, LinearLayout.LayoutParams(dp(26), dp(26)).apply { marginEnd = dp(8) })
            fin.addView(ImageView(this).apply {
                setImageResource(R.drawable.ic_set_chevron); setColorFilter(chevColor()); rotation = 180f
            }, LinearLayout.LayoutParams(dp(16), dp(16)))
            list.addView(fin, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = dp(22) })
        }
        if (!RealmStore.primaryActive(this)) {
            val rc = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; background = cardBg() }
            info(rc, "You're in a realm. Its Home Screen, wallpaper, icons and hidden apps are its own; " +
                "BLACKGATE lock system settings belong to Primary.")
            button(rc, "Lock & Switch Realm", 0xFF0A84FF.toInt()) { lockAndSwitch() }
            list.addView(rc, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = dp(22) })
        }
        for (g in groups.map { gg -> gg.filter { it != "vault" || RealmStore.primaryActive(this) } }.filter { it.isNotEmpty() }) {
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = cardBg()
                clipToOutline = true
                outlineProvider = object : android.view.ViewOutlineProvider() {
                    override fun getOutline(view: View, outline: android.graphics.Outline) =
                        outline.setRoundRect(0, 0, view.width, view.height, dp(26).toFloat())
                }
            }
            for ((i, id) in g.withIndex()) {
                val c = categories.first { it.id == id }
                if (i > 0) card.addView(View(this).apply { setBackgroundColor(sepColor()) },
                    LinearLayout.LayoutParams(MATCH_PARENT, maxOf(1, dp(0.5f))).apply { marginStart = dp(60) })
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(16), dp(12), dp(14), dp(12))
                    background = android.graphics.drawable.RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), null,
                        android.graphics.drawable.ColorDrawable(Color.WHITE))
                    setOnClickListener { open(c.id, forward = true) }
                }
                row.addView(iconSquare(c.icon, c.color).apply {
                    if (!holo && c.color == 0xFF1C1C1E.toInt()) (background as GradientDrawable).setStroke(dp(1), 0x55FFFFFF)
                }, LinearLayout.LayoutParams(dp(30), dp(30)))
                row.addView(title(c.title), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginStart = dp(14) })
                row.addView(ImageView(this).apply {
                    setImageResource(R.drawable.ic_set_chevron); setColorFilter(chevColor()); rotation = 180f
                }, LinearLayout.LayoutParams(dp(16), dp(16)))
                card.addView(row, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            }
            list.addView(card, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = dp(22) })
        }
    }

    private var rootFrame: FrameLayout? = null
    private var islandPreview: IslandPreview? = null
    private var islandCard: View? = null
    private var islandMock: IslandPhoneMock? = null
    private var islandReadout: TextView? = null

    /** Show the island preview while the Dynamic Island settings are on screen. */
    private fun updatePreviewVisibility() {
        val p = islandPreview ?: return
        val card = islandCard
        if (card == null || !s.island || !card.isAttachedToWindow) { p.hide(); return }
        val r = android.graphics.Rect()
        val visible = card.getGlobalVisibleRect(r) && r.height() > dp(120)
        if (visible) p.show(s) else p.hide()
    }

    /** A live side island on this screen while you edit it. */
    private var sidePreview: SideHud? = null
    private fun previewSide() {
        ThemeEngine.resolve(this, s)
        val p = sidePreview ?: SideHud(this, s, preview = true).also { sidePreview = it }
        p.demo()
    }

    private fun previewChanged(replay: Boolean = false) {
        islandMock?.let { m -> if (m.isAttachedToWindow) { m.invalidate(); islandReadout?.text = m.readout() } }
        val p = islandPreview ?: return
        if (replay) p.replay(s) else { p.show(s); p.refresh(s) }
    }

    /** Reorder which live activity wins the main capsule (top = most important). */
    private fun editIslandPriorities() {
        val s = Settings(this)
        val order = IslandPriority.parse(s.islandPriority).toMutableList()
        val names = { order.mapIndexed { i, c -> "${i + 1}. ${IslandPriority.names[c] ?: c}" }.toTypedArray() }
        fun show() {
            android.app.AlertDialog.Builder(this)
                .setTitle("Tap one to move it up")
                .setItems(names()) { _, which ->
                    if (which > 0) { val c = order.removeAt(which); order.add(which - 1, c); s.islandPriority = order.joinToString(",") }
                    show()
                }
                .setPositiveButton("Done", null)
                .setNeutralButton("Reset") { _, _ -> s.islandPriority = IslandPriority.defaultOrder.joinToString(",") }
                .show()
        }
        show()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // ODIN'S VAULT: no launcher screen opens while the independent Vault gate is required.
        if (VaultGate.blockIfRequired(this)) return
        HighRefresh.apply(this)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        s = Settings(this)
        val scroll = ScrollView(this).apply {
            setBackgroundColor(Color.BLACK)
            isFillViewport = true
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(list, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        // The live island preview floats above the settings list.
        val frame = FrameLayout(this)
        rootFrame = frame
        ThemeEngine.resolve(this, s)
        hc = Holo.color()
        if (holo) {
            // Hologram backdrop (theme colour grid + scan line) behind the pages.
            frame.addView(HoloBackdropView(this, hc), FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            scroll.setBackgroundColor(Color.TRANSPARENT)
        }
        frame.addView(scroll, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        scrollView = scroll
        // iOS 26-style top bar: round glass back button and a small centred title.
        navBar = FrameLayout(this)
        navBack = FrameLayout(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL; setColor(0xCC2C2C2E.toInt()); setStroke(maxOf(1, dp(1)), if (holo) Holo.alpha(hc, 0xAA) else 0x33FFFFFF)
            }
            addView(ImageView(this@SettingsActivity).apply { setImageResource(R.drawable.ic_set_chevron); setColorFilter(Color.WHITE) },
                FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER))
            setOnClickListener { v -> v.animate().scaleX(0.88f).scaleY(0.88f).setDuration(80).withEndAction {
                v.animate().scaleX(1f).scaleY(1f).setDuration(160).start() }.start(); open(null, forward = false) }
            visibility = View.GONE
        }
        navTitle = TextView(this).apply {
            setTextColor(Color.WHITE); textSize = 17f; alpha = 0f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        }
        navBar.addView(navBack, FrameLayout.LayoutParams(dp(46), dp(46), Gravity.START or Gravity.BOTTOM).apply { setMargins(dp(14), 0, 0, dp(6)) })
        navBar.addView(navTitle, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.CENTER_HORIZONTAL or Gravity.BOTTOM).apply { bottomMargin = dp(18) })
        frame.addView(navBar, FrameLayout.LayoutParams(MATCH_PARENT, dp(110), Gravity.TOP))
        val preview = IslandPreview(this).apply { load(s) }
        frame.addView(preview, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        islandPreview = preview
        setContentView(frame)
        ViewCompat.setOnApplyWindowInsetsListener(scroll) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            list.setPadding(dp(16), bars.top + dp(8), dp(16), bars.bottom + dp(32))
            preview.statusTop = bars.top
            navBar.layoutParams = (navBar.layoutParams as FrameLayout.LayoutParams).apply { height = bars.top + dp(62) }
            preview.cutTop = insets.getInsets(WindowInsetsCompat.Type.displayCutout()).top
            insets
        }
        scroll.viewTreeObserver.addOnScrollChangedListener { scrollY = scroll.scrollY; updatePreviewVisibility(); updateNav() }
        build()
        scroll.post { updatePreviewVisibility() }
        intent?.getStringExtra("page")?.let { p -> if (categories.any { it.id == p }) open(p, forward = true) }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_SETUP) {
            if (guiding) { list.removeCallbacks(stepRun); list.postDelayed(stepRun, 500) } else rebuild()
            return
        }
        if (requestCode == REQ_MIC) {
            if (!VoiceService.hasMic(this)) s.voiceOn = false
            VoiceService.sync(this)
            rebuild()
        }
    }

    override fun onPause() {
        visible = false
        ToolsBar.settingsMode(null) // back to the tools bar
        sidePreview?.dismiss(); sidePreview = null
        // Apply sidebar changes (side, size, apps) right away, even over other apps.
        runCatching { SidebarService.sync(this) }
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        // ODIN'S VAULT: no launcher screen opens while the independent Vault gate is required.
        if (VaultGate.blockIfRequired(this)) return
        visible = true
        // The tools bar turns into ✕ while you're in here; tapping it closes Settings.
        ToolsBar.settingsMode { finish() }
        if (pendingRingtone != null && SysSettings.System.canWrite(this)) applyRingtone()
        // Permission rows may have changed while the user was in system settings.
        rebuild()
        if (guiding) { list.removeCallbacks(stepRun); list.postDelayed(stepRun, 500) }
    }

    private fun rebuild() {
        val sv = list.parent as? ScrollView
        val y = scrollY
        build()
        sv?.post { sv.scrollTo(0, y) }
    }

    private fun build() {
        list.removeAllViews()

        largeTitle = TextView(this).apply {
            text = categories.firstOrNull { it.id == page }?.title ?: "Settings"
            setTextColor(Color.WHITE)
            textSize = 34f
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            setPadding(dp(4), dp(52), 0, dp(14))
            if (holo) {
                text = text.toString().uppercase(); textSize = 26f; letterSpacing = 0.14f
                typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
                setShadowLayer(dp(10).toFloat(), 0f, 0f, hc)
            }
        }
        list.addView(largeTitle)
        if (page == null) { buildHome(); updateNav(); return }

        // ---------------- iPhone Features (1–35): every one has its own switch.
        val iosAll = section("ALL IPHONE FEATURES")
        if (iosAll.parent != null) {
            val on = Ios.ALL.count { if (it.id == "clearicons") s.iconStyle == "clear" else s.ios(it.id) }
            info(iosAll, "$on of ${Ios.ALL.size} on. They never cover each other: only one panel (Notification Centre, Today, " +
                "StandBy, lock page) shows at a time, nothing is added to your Home Screen unless you add it, and only one " +
                "always-moving animation runs at once.")
            button(iosAll, "Turn All On", 0xFF0A84FF.toInt()) { Ios.ALL.forEach { if (it.id != "clearicons") s.setIos(it.id, true) }; rebuild() }
            button(iosAll, "Turn All Off", 0xFFFF453A.toInt()) { Ios.ALL.forEach { if (it.id != "clearicons") s.setIos(it.id, false) }; rebuild() }
        }
        fun feature(card: LinearLayout, id: String) {
            val f = Ios.byId(id)
            if (id == "clearicons") {
                toggle(card, "${f.n}. ${f.title}", f.what, s.iconStyle == "clear") { s.iconStyle = if (it) "clear" else "dark" }
                return
            }
            toggle(card, "${f.n}. ${f.title}", f.what, s.ios(id)) { s.setIos(id, it) }
        }
        val iosLook = section("LOOK & MOTION")
        if (iosLook.parent != null) listOf("spring", "zoomback", "shine", "glassall", "clearicons", "morph", "ccbounce", "folders").forEach { feature(iosLook, it) }
        val iosHome = section("HOME SCREEN · ICONS")
        if (iosHome.parent != null) {
            listOf("freeplace", "jiggle", "stacking", "searchpill", "applock", "quickglass").forEach { feature(iosHome, it) }
            info(iosHome, "App Lock: hold an app icon › Require Fingerprint. Locked now: ${s.lockedApps.size}.")
            if (s.lockedApps.isNotEmpty()) button(iosHome, "Unlock All Apps", 0xFFFF453A.toInt()) { s.lockedApps = emptySet(); rebuild() }
        }
        val iosWidgets = section("WIDGETS")
        if (iosWidgets.parent != null) {
            listOf("xlwidget", "smartstack", "interactive", "screentime", "stocks", "shortcuts", "today").forEach { feature(iosWidgets, it) }
            info(iosWidgets, "Add the new widgets from Edit Home Screen › Add Widgets. Today View: swipe right on your first page.")
            button(iosWidgets, "Choose Shortcuts (${s.shortcutIds.size})…", 0xFF0A84FF.toInt()) {
                val all = IosWidgets.SHORTCUTS
                val picked = all.map { it.id in s.shortcutIds }.toBooleanArray()
                android.app.AlertDialog.Builder(this, R.style.Theme_Luncher_Dialog).setTitle("Shortcuts (up to 16)")
                    .setMultiChoiceItems(all.map { "${it.emoji}  ${it.label}" }.toTypedArray(), picked) { _, i, v -> picked[i] = v }
                    .setPositiveButton("Done") { _, _ -> s.shortcutIds = all.filterIndexed { i, _ -> picked[i] }.map { it.id }.take(16); rebuild() }
                    .setNegativeButton("Cancel", null).show()
            }
        }
        val iosIsland = section("ISLAND · NOTIFICATIONS · CONTROL CENTRE")
        if (iosIsland.parent != null) {
            listOf("split", "nc", "summary", "ccpages", "ccresize").forEach { feature(iosIsland, it) }
            info(iosIsland, "Notification Centre: pull down from the top of the Home Screen. Control Centre page 2: swipe sideways.")
            button(iosIsland, "Summary Apps (${s.summaryApps.size})…", 0xFF0A84FF.toInt()) {
                chooseApps("Scheduled Summary", launchableApps(), s.summaryApps) { s.summaryApps = it }
            }
            segment(iosIsland, "Summary Times", listOf("480,1080" to "8 AM · 6 PM", "420,720,1140" to "7 · 12 · 7 PM", "540" to "9 AM"),
                s.summaryTimes.joinToString(",").let { cur -> if (cur in setOf("480,1080", "420,720,1140", "540")) cur else "480,1080" }) {
                s.summaryTimes = it.split(',').map { x -> x.toInt() }
            }
        }
        val iosExtra = section("SEARCH · FOCUS · EXTRAS")
        if (iosExtra.parent != null) {
            listOf("spotlight", "siri", "glow", "focuspages", "standby", "charging", "weatherwall", "lockpage", "haptics", "landscape").forEach { feature(iosExtra, it) }
            toggle(iosExtra, "Spotlight Pop-Up", "Search opens as a floating glass card, with your last 3 apps underneath, while Home fades and dims behind it. " +
                "The field stays in place when you type or the keyboard opens. Off: the classic full-screen Search", s.spotlightSearch) { s.spotlightSearch = it }
            toggle(iosExtra, "Swipe Follows Finger", "Spotlight opens as you swipe down: Home fades and the card rises with your finger. " +
                "Let go past halfway (or flick) to open, otherwise it settles back. Swipe back on the card's top to close", s.searchDrag) { s.searchDrag = it }
            toggle(iosExtra, "Swipe Up Opens Search", "Search follows an upward swipe on Home instead of a downward one; drag the card's " +
                "top (badges and field) down to close. Takes the place of Swipe Up › App Library while on", s.searchSwipeUp) { s.searchSwipeUp = it }
            toggle(iosExtra, "Clear Button", "A ⊗ inside the search field once you type: clears the text and keeps typing", s.searchClear) { s.searchClear = it }
            toggle(iosExtra, "Smart Search Key", "The keyboard's Search key opens a website you typed (e.g. example.com), an app whose name matches " +
                "exactly or the only matching app — otherwise it searches the web. Off: it opens the first result", s.searchSmartGo) { s.searchSmartGo = it }
            toggle(iosExtra, "Keyboard Opens Right Away", "Off: the keyboard waits until you tap the field, so you see your recent apps first", s.searchKeyboardNow) { s.searchKeyboardNow = it }
            toggle(iosExtra, "Notification Badges", "Apps with notifications, as logos with counts, above the field (needs notification access)", s.spotlightBadges) { s.spotlightBadges = it }
            toggle(iosExtra, "Hide Seen Badges", "A badge disappears once you've seen it (when you close Search), tap it, or open that app — " +
                "it comes back only when new notifications arrive", s.spotlightBadgesHideSeen) { s.spotlightBadgesHideSeen = it }
            segment(iosExtra, "Spotlight Recent Apps", listOf("bar" to "Logo Bar", "cards" to "Cards"), s.spotlightRecentsStyle) { s.spotlightRecentsStyle = it }
            toggle(iosExtra, "Search Glide-In", "When Search opens, the suggestions glide up one after another", s.searchCascade) { s.searchCascade = it }
            toggle(iosExtra, "Built-in Keyboard", "Search uses an iPhone-style keyboard (🌐 switches to your phone's keyboard)", s.builtInKeyboard) { s.builtInKeyboard = it; rebuild() }
            if (s.builtInKeyboard) {
                slider(iosExtra, "Keyboard Key Height", 36, 68, s.kbKeyHeight, { "${it}" }) { s.kbKeyHeight = it }
                slider(iosExtra, "Keyboard Position (higher)", 0, 160, s.kbLift, { "${it}" }) { s.kbLift = it }
                slider(iosExtra, "Keyboard Width", 70, 100, s.kbWidth, { "$it%" }) { s.kbWidth = it }
            }
            info(iosExtra, "StandBy: turn the phone on its side while charging, on the Home Screen. Focus pages: open a Focus › Stay on page only.")
        }

        // ---------------- Permissions & Setup
        val perms = section("PERMISSIONS")
        if (perms.parent != null) {
            val items = Setup.items(this)
            val missingNow = items.count { !it.allowed(this) }
            info(perms, if (missingNow == 0) "Everything is set up ✓" else
                "$missingNow still needed. Tap one to go straight to the right screen, or tap Set Up All to go through them one by one.")
            if (missingNow > 0) button(perms, "Set Up All", 0xFF0A84FF.toInt()) {
                guiding = true; tried.clear(); nextSetupStep()
            }
            for (it in items) permRow(perms, it)
            if (Setup.isVivo) button(perms, "vivo: Allow Background Start…", 0xFF0A84FF.toInt()) { Setup.vivoBackground(this) }
        }

        val apps = section("APPS")
        button(apps, "Manage & uninstall apps…", 0xFF0A84FF.toInt()) {
            startActivity(Intent(this, ManageAppsActivity::class.java))
        }
        info(apps, "Select apps by icon and use Android's confirmation to uninstall them.")

        // ---------------- Themes (named looks + layouts; Default is a read-only recovery snapshot)
        val themes = section("THEMES")
        if (themes.parent != null) buildThemes(themes)

        // ---------------- Appearance
        val look = section("APPEARANCE")
        previewRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(8), dp(16), dp(8), dp(16))
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(0xFF6E6E73.toInt(), 0xFF2C2C30.toInt(), 0xFF141416.toInt())
            ).apply { cornerRadius = dp(12).toFloat() }
        }
        addRow(look, previewRow!!, pad = true)
        refreshPreview()
        segment(look, "Theme Presets", LauncherThemes.presets.map { it.id to it.label },
            LauncherThemes.matching(s.iconStyle, s.tint, s.glass, s.tintPanels).orEmpty()) { id ->
            val preset = LauncherThemes.presets.firstOrNull { it.id == id }
            if (preset != null) {
                s.iconStyle = preset.iconStyle
                s.tint = preset.tint
                s.glass = preset.glass
                s.tintPanels = preset.tintPanels
                rebuild()
            }
        }
        segment(look, "Icon Style", listOf(
            "clear" to "Glass", "tinted" to "Tinted", "dark" to "Dark", "light" to "Light", "color" to "Color"
        ), s.iconStyle) { s.iconStyle = it; rebuild() }
        segment(look, "More Icon Styles", listOf("mono" to "Monochrome", "frost" to "Frosted"),
            s.iconStyle) { s.iconStyle = it; rebuild() }
        info(look, "Glass gives icons a clear look. Color shows the original app icons.")
        swatches(look, "Accent Color", s.tint) { s.tint = it; rebuild() }

        // ---------------- Theme colours for the whole launcher
        val theme = section("THEME")
        segment(theme, "Colors From", listOf("wallpaper" to "Wallpaper", "system" to "Phone Theme",
            "custom" to "My Color", "mono" to "Mono"), s.themeSource) { s.themeSource = it; rebuild() }
        info(theme, when (s.themeSource) {
            "wallpaper" -> "The island, sliders and glass take their colour from your wallpaper and change when you change it."
            "system" -> "Uses your phone's own theme colour (Android 12+), otherwise the wallpaper."
            "custom" -> "Pick the colour below."
            else -> "Black, white and grey only, like the classic iPhone look."
        })
        // Featured colours, like the phone's own colour themes.
        val palettes = listOf("Coastal" to 0xFF0A84FF.toInt(), "Alpine" to 0xFF30D158.toInt(), "Trendy" to 0xFF64D2FF.toInt(),
            "Sunset" to 0xFFFF9F0A.toInt(), "Rose" to 0xFFFF375F.toInt(), "Lavender" to 0xFFBF5AF2.toInt(),
            "Gold" to 0xFFFFD60A.toInt(), "Mint" to 0xFF66D4CF.toInt())
        chips(theme, "Featured Colors", palettes.map { it.first to it.first },
            palettes.firstOrNull { s.themeSource == "custom" && it.second == s.themeColor }?.first ?: "",
            dot = { k -> palettes.firstOrNull { it.first == k }?.second }) { k ->
            s.themeColor = palettes.first { it.first == k }.second; s.themeSource = "custom"; rebuild()
        }
        if (s.themeSource == "custom") swatches(theme, "Theme Color", s.themeColor) { s.themeColor = it; rebuild() }
        toggle(theme, "Tint Glass, Dock & Widgets", "Blend the theme colour into see-through panels", s.themeSurfaces) {
            s.themeSurfaces = it
        }
        toggle(look, "Glass Effect", "See-through folders, widgets and dock", s.glass) { s.glass = it; rebuild() }
        slider(look, "Liquid Glass", 0, 100, s.glassClarity, {
            when { it < 34 -> "Frosted"; it < 67 -> "Balanced"; else -> "Clear" }
        }) { s.glassClarity = it }
        toggle(look, "Tint Widgets & Dock", "Use the accent color on glass panels", s.tintPanels) { s.tintPanels = it; rebuild() }
        slider(look, "Wallpaper Dimming", 0, 80, s.dim, { "$it%" }) { s.dim = it }
        button(look, "Restore Glass Look", 0xFF0A84FF.toInt()) {
            s.iconStyle = "clear"
            s.glass = true
            s.tintPanels = false
            rebuild()
        }
        button(look, "Dark Glass Wallpaper", 0xFF0A84FF.toInt()) {
            s.pendingEdit = false
            getSharedPreferences("luncher", MODE_PRIVATE).edit().putBoolean("s_apply_wallpaper", true).apply()
            finish()
        }
        button(look, "Choose Wallpaper…", 0xFF0A84FF.toInt()) {
            runCatching {
                startActivity(Intent.createChooser(Intent(Intent.ACTION_SET_WALLPAPER), "Choose wallpaper"))
            }
        }

        // ---------------- Home Screen
        val home = section("HOME SCREEN")
        chips(home, "Layout (columns × rows)", listOf("auto" to "Auto", "4x5" to "4×5", "4x6" to "4×6", "4x7" to "4×7",
            "5x6" to "5×6", "5x7" to "5×7"), if (s.rows == 0) (if (s.columns == 4) "auto" else "${s.columns}x6") else "${s.columns}x${s.rows}") {
            if (it == "auto") { s.columns = 4; s.rows = 0 }
            else { val (c, r) = it.split("x").map { n -> n.toInt() }; s.columns = c; s.rows = r }
        }
        slider(home, "Icon Size", 50, 86, s.iconSize, { "${it}" }) { s.iconSize = it }
        slider(home, "Rounded Corners", 0, 50, s.iconCorner, { when { it == 22 -> "Default"; it >= 48 -> "Circle"; it <= 4 -> "Square"; else -> "$it%" } }) { s.iconCorner = it }
        toggle(home, "Show App Names", null, s.showLabels) { s.showLabels = it }
        if (s.showLabels) slider(home, "App Name Size", 90, 150, s.labelSize, { if (it == 115) "Default" else "%.1f".format(it / 10f) }) { s.labelSize = it }
        toggle(home, "Notification Badges", null, s.badges) { s.badges = it }
        if (!hasNotificationAccess()) {
            button(home, "Allow Badges & Now Playing…", 0xFF0A84FF.toInt()) {
                runCatching { startActivity(Intent(SysSettings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
            }
        }
        button(home, "Edit Home Screen", 0xFF0A84FF.toInt()) {
            s.pendingEdit = true
            finish()
        }
        val hidden = s.hiddenApps
        if (hidden.isNotEmpty()) {
            button(home, "Show ${hidden.size} Hidden App${if (hidden.size == 1) "" else "s"}", 0xFF0A84FF.toInt()) {
                s.hiddenApps = emptySet()
                rebuild()
            }
        }
        button(home, "Reset Home Screen Layout", 0xFFFF453A.toInt()) {
            s.order = emptyList()
            s.hiddenWidgets = emptySet()
            getSharedPreferences("luncher", MODE_PRIVATE).edit().remove("widget_positions").remove("home_page_count").apply()
            rebuild()
        }

        // ---------------- Dock
        val dockSec = section("DOCK")
        toggle(dockSec, "Dock", "The bar of favourite apps at the bottom", s.dockOn) { s.dockOn = it; rebuild() }
        if (s.dockOn) {
            segment(dockSec, "Style", listOf("glass" to "Glass", "dark" to "Dark", "light" to "Light", "clear" to "Clear"), s.dockStyle) { s.dockStyle = it }
            slider(dockSec, "Roundness", 12, 40, s.dockRadius, { "$it" }) { s.dockRadius = it }
            slider(dockSec, "Icon Size", 70, 110, s.dockIconPct, { "$it%" }) { s.dockIconPct = it }
        }

        // ---------------- App Library
        val libSec = section("APP LIBRARY")
        toggle(libSec, "App Library", "The last page: every app in smart folders (swipe past your last Home Screen page)", s.libraryOn) {
            s.libraryOn = it; rebuild()
        }
        if (s.libraryOn) {
            segment(libSec, "Style", listOf("folders" to "Folders", "list" to "A–Z List"), s.libraryStyle) { s.libraryStyle = it }
            segment(libSec, "Title", listOf("App Library" to "App Library", "All Apps" to "All Apps", "Apps" to "Apps"),
                s.libraryTitle) { s.libraryTitle = it }
        }

        // ---------------- Widgets
        val widgets = section("WIDGETS")
        chips(widgets, "Music Player Style (${PlayerStyles.all.size})", PlayerStyles.all.map { it.key to it.name },
            PlayerStyles.playerStyle(s.musicStyle).key) { s.musicStyle = it }
        toggle(widgets, "Lyrics", "Live lyrics with a soft blur in the player widget and the island player", s.lyrics) { s.lyrics = it }
        if (s.lyrics) slider(widgets, "Lyrics Timing (ahead of the song)", 0, 30, s.lyricsLead / 100,
            { if (it == 0) "On the beat" else "%.1f s early".format(it / 10f) }) { s.lyricsLead = it * 100 }
        info(widgets, "Vinyl, Album, Disc, Poster and Minimal players in dark, light, glass, album-colour and theme-colour looks. " +
            "Every style has ⏮ ⏯ ⏭ buttons and live lyrics (from the free LRCLIB lyrics library, when the song is there).")
        toggle(widgets, "Photos", null, s.widgetEnabled("PHOTO")) { s.setWidgetEnabled("PHOTO", it) }
        toggle(widgets, "Clock & Calendar Icons", null, s.widgetEnabled("ICONS")) { s.setWidgetEnabled("ICONS", it) }
        toggle(widgets, "Calendar", null, s.widgetEnabled("CALENDAR")) { s.setWidgetEnabled("CALENDAR", it) }
        toggle(widgets, "Now Playing", null, s.widgetEnabled("MUSIC")) { s.setWidgetEnabled("MUSIC", it) }
        toggle(widgets, "Now Playing: Keep Last Song", "Stays on the Home Screen with your last song — even after the music " +
            "ends or the phone restarts — tap ▶ to carry on", s.musicKeepLast) { s.musicKeepLast = it }
        toggle(widgets, "Now Playing: Oblong Shape", "A long, fully rounded (pill) shape instead of a rounded square",
            s.musicOblong) { s.musicOblong = it }
        toggle(widgets, "Batteries", null, s.widgetEnabled("BATTERY")) { s.setWidgetEnabled("BATTERY", it) }
        if (s.hiddenWidgets.isNotEmpty()) {
            button(widgets, "Restore Removed Widgets", 0xFF0A84FF.toInt()) {
                s.hiddenWidgets = emptySet()
                rebuild()
            }
        }

        // ---------------- Animations
        val anim = section("ANIMATIONS")
        toggle(anim, "Apple Fluid Motion", "Every spring, slide and fade uses Apple-style motion (the calm, weighted feel of iPhone and Mac), " +
            "and the screen runs at its fastest refresh rate (90/120 Hz phones) for the smoothest frames. Uses a little more battery on fast screens",
            s.appleMotion) { s.appleMotion = it; Motion.fluid = it }
        toggle(anim, "Animations", "Turn off for instant, motion-free transitions", s.animations) {
            s.animations = it
            rebuild()
        }
        if (s.animations) {
            segment(anim, "Speed", listOf("slow" to "Slow", "normal" to "Normal", "fast" to "Fast", "instant" to "Instant"), s.animSpeed) {
                s.animSpeed = it
            }
            chips(anim, "Opening Apps", listOf(
                "match" to "Match Page Swipe", "zoom" to "Zoom", "fade" to "Fade", "slide" to "Slide Up", "none" to "None"
            ), s.launchAnim) { s.launchAnim = it }
            chips(anim, "Page Swipe Transition", listOf(
                "depth" to "Depth", "flat" to "Flat", "stack" to "Android", "cube" to "Cube", "roll" to "Roll",
                "flip" to "Flip", "card" to "Card", "tilt" to "Tilt", "zoom" to "Zoom", "fade" to "Fade"
            ), s.pageEffect) { s.pageEffect = it }
        }
        toggle(anim, "Blur Effects", if (Build.VERSION.SDK_INT >= 31) null else "Needs Android 12 or newer", s.blur) {
            s.blur = it
        }
        toggle(anim, "Haptic Feedback", null, s.haptics) { s.haptics = it }
        toggle(anim, "Droplet Effect", "While you drag an app, nearby apps and widgets dip like water; dropping it sends " +
            "a ripple across them", s.droplet) { s.droplet = it }
        toggle(anim, "Droplet Rings", "Also draw water circles around your finger (off = only the apps move)", s.dropletRings) {
            s.dropletRings = it; Droplet.rings = it }
        toggle(anim, "Smooth Drop", "When you let go of an app it glides into its new spot and settles, like iPhone",
            s.smoothDrop) { s.smoothDrop = it }

        // ---------------- Gestures
        val gest = section("GESTURES")
        segment(gest, "Swipe Down", listOf(
            "search" to "Search", "notifications" to "Notifications", "none" to "Off"
        ), s.swipeDown) { s.swipeDown = it }
        segment(gest, "Swipe Up", listOf("none" to "Off", "library" to "Library"), s.swipeUp) {
            s.swipeUp = it
            rebuild()
        }
        toggle(gest, "Double-Tap to Lock", "Double-tap an empty spot on the Home Screen", s.doubleTapLock) {
            s.doubleTapLock = it
            rebuild()
        }
        val needsHelper = s.doubleTapLock
        if (needsHelper || LuncherAccessibility.instance != null) {
            info(
                gest,
                if (LuncherAccessibility.instance != null) "Gesture helper is on ✓"
                else "Double-Tap to Lock needs the BLACKGATE LUNCHER Gestures helper."
            )
            if (LuncherAccessibility.instance == null) {
                button(gest, "Turn On BLACKGATE LUNCHER Gestures…", 0xFF0A84FF.toInt()) {
                    runCatching { startActivity(Intent(SysSettings.ACTION_ACCESSIBILITY_SETTINGS)) }
                }
            }
        }
        // ---------------- Wallpaper
        val wall = section("WALLPAPER")
        toggle(wall, "Spatial Wallpaper", "Your photo with a 3D depth effect that moves as you tilt the phone",
            s.spatialWallpaper) {
            s.spatialWallpaper = it
            if (it && s.spatialWallpaperUri == null) pickWallpaper()
            rebuild()
        }
        button(wall, if (s.spatialWallpaperUri == null) "Choose Photo…" else "Change Photo…", 0xFF0A84FF.toInt()) {
            pickWallpaper()
        }
        toggle(wall, "Extend", "Fill empty space around the photo instead of cropping it", s.extendWallpaper) {
            s.extendWallpaper = it
        }
        toggle(wall, "3D Depth Effect", "The picture moves as you tilt the phone", s.wallpaperDepth) { s.wallpaperDepth = it; rebuild() }
        if (s.wallpaperDepth) {
            toggle(wall, "Pop-Out Subject", "Finds what's in front in your photo (on the phone) and floats it above the background " +
                "with its own shadow. Photos without a clear subject keep the plain depth effect", s.wallpaperLayers) { s.wallpaperLayers = it }
            slider(wall, "Depth", 0, 100, s.wallpaperDepthAmount, { "$it%" }) { s.wallpaperDepthAmount = it }
            slider(wall, "Motion Smoothness", 0, 100, s.wallpaperSmooth, { if (it < 25) "Snappy" else if (it < 70) "Smooth" else "Silky" }) { s.wallpaperSmooth = it }
            slider(wall, "Gentle Drift", 0, 100, s.wallpaperDrift, { if (it == 0) "Off" else "$it%" }) { s.wallpaperDrift = it }
            info(wall, "Gentle Drift keeps the scene floating slowly even when you hold the phone still. Turn it to Off to save battery.")
            toggle(wall, "Floating Home Screen", "Apps and widgets hover slightly above the wallpaper as you tilt", s.floatingHome) { s.floatingHome = it }
        }

        // ---------------- Island
        val isl = section("DYNAMIC ISLAND")
        islandCard = isl
        islandPreview?.load(s)
        val pv = islandPreview
        toggle(isl, "Dynamic Island", "Live activities at the top: music, timers, charging. Swipe sideways to switch, long-press for volume", s.island) { s.island = it; updatePreviewVisibility() }
        toggle(isl, "Beat Animation", "The island pops to the beat and its bars follow the real music. Needs the Microphone permission " +
            "(it only listens to what the phone plays, nothing is recorded); without it the island gives a soft pulse", s.islandBeats) {
            s.islandBeats = it
            if (it && !Beats.allowed(this)) runCatching { requestPermissions(arrayOf(android.Manifest.permission.RECORD_AUDIO), 7710) }
        }
        info(isl, "While you edit, a preview island shows at the top of the screen.")
        toggle(isl, "Show Over Other Apps", "Keep the island on top while you use other apps", s.islandOverApps) { s.islandOverApps = it; rebuild() }
        if (s.islandOverApps && !HeadsetPopup.canShowOverApps(this)) {
            button(isl, "Allow Showing Over Other Apps…", 0xFF0A84FF.toInt()) {
                runCatching {
                    startActivity(Intent(SysSettings.ACTION_MANAGE_OVERLAY_PERMISSION, android.net.Uri.parse("package:$packageName")))
                }
            }
        }
        segment(isl, "Position", listOf("statusbar" to "In Status Bar", "below" to "Below Status Bar"),
            s.islandPlacement) { s.islandPlacement = it; pv?.placement = it; previewChanged() }
        toggle(isl, "Edge Light", "A thin light runs around the island in the activity's colour when something starts " +
            "(cyan navigation, green charging, red recording…)", s.islandEdge) { s.islandEdge = it }
        toggle(isl, "Custom Island Color", "Pick the colour the island uses for Timer, Stopwatch, its panels and the side bubble " +
            "(off: the standard orange). Very dark picks are brightened so they stay readable on the black island", s.islandAccentCustom) {
            s.islandAccentCustom = it; rebuild()
        }
        if (s.islandAccentCustom) swatches(isl, "Island Color", s.islandAccentColor, wheelTitle = "Island Color",
            wheelReset = IslandAccent.DEFAULT, island = true) { s.islandAccentColor = it; rebuild() }
        toggle(isl, "Keep Charging Shown", "Show charging in the island the whole time you're plugged in, instead of a short pop-up",
            s.islandChargingStay) { s.islandChargingStay = it }
        button(isl, "Activity Priorities…", 0xFF0A84FF.toInt()) { editIslandPriorities() }
        button(isl, "Island Demo — try every activity…", 0xFF30D158.toInt()) {
            startActivity(Intent(this, MainActivity::class.java).putExtra("island_demo", true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
        }
        toggle(isl, "Centre on Camera", "The island sits around the front camera: the camera is in the middle of the pill " +
            "(uses the camera position your phone reports, e.g. the vivo Y31d's front camera). You can still move it: " +
            "your adjustment is kept as a distance from the camera. Turn off to place it anywhere", s.islandOnCamera) {
            s.islandOnCamera = it; rebuild(); previewChanged()
        }
        toggle(isl, "Triple-tap to Hide", "Tap the island three times fast to hide it completely, touch area too, so it's " +
            "never in the way of a search bar (Pinterest…). It comes back when you go to the Home Screen, or after 30 minutes", s.islandTripleHide) {
            s.islandTripleHide = it
        }
        toggle(isl, "Lock Position", "Keep the island exactly where it is: holding it no longer moves it, on the Home Screen " +
            "or over other apps (holding it opens the volume instead). The arrows and sliders below still adjust it", s.islandLocked) {
            s.islandLocked = it; islandMock?.invalidate()
        }
        // ---- Exact phone preview: this phone's real screen, status bar and camera, drawn to scale.
        val mock = IslandPhoneMock(this, s)
        val camMode = s.islandOnCamera && mock.screen.camera != null
        val readout = subtitle(mock.readout()).apply { textSize = 11.5f; gravity = Gravity.CENTER; setPadding(dp(12), dp(6), dp(12), dp(4)) }
        var setUpDown: (Int) -> Unit = {}
        var setSide: (Int) -> Unit = {}
        val syncFromSettings = {
            readout.text = mock.readout()
            pv?.load(s); previewChanged()
            if (camMode) { setUpDown(s.islandCamDy); setSide(s.islandCamDx) } else { setUpDown(s.islandNudge); setSide(s.islandX) }
        }
        islandMock = mock; islandReadout = readout
        mock.onMoved = { done -> readout.text = mock.readout(); if (done) syncFromSettings() }
        val mockCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(12), 0, dp(6)) }
        mockCol.addView(title("Drag the island on your phone").apply { gravity = Gravity.CENTER })
        mockCol.addView(subtitle("Drawn to scale from this phone's own screen and camera").apply {
            textSize = 12f; gravity = Gravity.CENTER; setPadding(dp(12), dp(2), dp(12), dp(4)) })
        mockCol.addView(mock, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        mockCol.addView(readout, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        // Arrow buttons: move 1 dp at a time for exact placing.
        val arrows = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER; setPadding(0, dp(6), 0, dp(4)) }
        listOf("◀" to (-1 to 0), "▲" to (0 to -1), "▼" to (0 to 1), "▶" to (1 to 0)).forEach { (label, d) ->
            arrows.addView(TextView(this).apply {
                text = label; textSize = 16f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
                contentDescription = when (label) { "◀" -> "Move left"; "▶" -> "Move right"; "▲" -> "Move up"; else -> "Move down" }
                background = GradientDrawable().apply { cornerRadius = dp(12).toFloat(); setColor(0xFF2C2C2E.toInt()) }
                setOnClickListener { mock.nudge(d.first, d.second); syncFromSettings() }
                // Hold to keep moving.
                setOnLongClickListener { v ->
                    val r = object : Runnable { override fun run() {
                        if (!v.isPressed) return
                        mock.nudge(d.first, d.second); syncFromSettings(); v.postDelayed(this, 60)
                    } }
                    v.post(r); true
                }
            }, LinearLayout.LayoutParams(dp(54), dp(40)).apply { setMargins(dp(5), 0, dp(5), 0) })
        }
        mockCol.addView(arrows)
        addRow(isl, mockCol)
        if (camMode) {
            setUpDown = slider(isl, "Up / Down from Camera", IslandGeometry.CAM_DY_RANGE.first, IslandGeometry.CAM_DY_RANGE.last,
                s.islandCamDy, { if (it > 0) "+$it dp" else "$it dp" },
                live = { s.islandCamDy = it; mock.invalidate(); readout.text = mock.readout(); pv?.load(s); previewChanged() }) {
                s.islandCamDy = it; syncFromSettings() }
            setSide = slider(isl, "Left / Right from Camera", IslandGeometry.CAM_DX_RANGE.first, IslandGeometry.CAM_DX_RANGE.last,
                s.islandCamDx, { if (it > 0) "+$it dp" else "$it dp" },
                live = { s.islandCamDx = it; mock.invalidate(); readout.text = mock.readout(); pv?.load(s); previewChanged() }) {
                s.islandCamDx = it; syncFromSettings() }
            button(isl, "Snap Back onto the Camera", 0xFF0A84FF.toInt()) {
                s.islandCamDx = 0; s.islandCamDy = 0; mock.invalidate(); syncFromSettings()
            }
        } else {
            if (s.islandOnCamera) info(isl, "Your phone doesn't report where its front camera is, so the island is placed from the " +
                "top of the screen instead. Move it over the camera yourself.")
            setUpDown = slider(isl, "Move Up / Down", IslandGeometry.NUDGE_RANGE.first, IslandGeometry.NUDGE_RANGE.last,
                s.islandNudge.coerceIn(IslandGeometry.NUDGE_RANGE), { if (it > 0) "+$it dp" else "$it dp" },
                live = { s.islandNudge = it; mock.invalidate(); readout.text = mock.readout(); pv?.nudge = it; previewChanged() }) {
                s.islandNudge = it; syncFromSettings() }
            setSide = slider(isl, "Move Left / Right", IslandGeometry.X_RANGE.first, IslandGeometry.X_RANGE.last,
                s.islandX.coerceIn(IslandGeometry.X_RANGE), { if (it > 0) "+$it dp" else "$it dp" },
                live = { s.islandX = it; mock.invalidate(); readout.text = mock.readout(); pv?.x = it; previewChanged() }) {
                s.islandX = it; syncFromSettings() }
            button(isl, "Reset Island Position", 0xFF0A84FF.toInt()) {
                s.islandX = 0; s.islandNudge = 0; s.islandPlacement = "below"; rebuild(); previewChanged()
            }
        }
        info(isl, "Tip: you can also long-press the island on the Home Screen and drag it. It's saved the same way.")
        // Size presets, like the island on each device; the slider below fine-tunes it.
        val presets = listOf("100" to "14 Pro", "108" to "Air", "118" to "18 Pro Max", "132" to "iPad M5")
        segment(isl, "Island Size Preset", presets, presets.firstOrNull { it.first == s.islandScale.toString() }?.first ?: "") {
            s.islandScale = it.toInt(); pv?.scale = s.islandScale; previewChanged(replay = true); rebuild()
        }
        toggle(isl, "Tap to Peek", "Tap the resting island: it opens a little on Timer, Date, Tasks, Clock, Fitness and more. " +
            "Swipe it left or right to choose — your choice stays until you change it", s.islandPeek) { s.islandPeek = it }
        toggle(isl, "Keep What You Swipe To", "Swipe the island left or right to pick Calendar, Tasks, Timer, music… " +
            "and it stays on that one. Pop-ups still show for a moment, then it goes back to your pick", s.islandKeepSwipe) { s.islandKeepSwipe = it }
        toggle(isl, "Swipe Up to Close", "Push the open island upward: it follows your finger and closes when you let go. " +
            "A short or downward pull springs it back open", s.islandSwipeCollapse) { s.islandSwipeCollapse = it }
        toggle(isl, "Keep Open Panel", "The open island stays on the activity you opened or swiped to. New events, " +
            "timer ticks and microphone updates no longer swap it underneath you", s.islandKeepOpen) { s.islandKeepOpen = it }
        toggle(isl, "Reveal Rows As They Fit", "While the island opens, each row (ruler, buttons, lyrics) appears only once it " +
            "fits whole inside the shape, and can't be pressed before that. Off = the older timed fade-in", s.islandRevealSpace) { s.islandRevealSpace = it }
        toggle(isl, "Smoothness Check", "Measures how smoothly the island animates on this phone: open, close, split, " +
            "merge, switch and swipe. Results stay on the phone (below); nothing is sent anywhere", s.islandFrameCheck) {
            s.islandFrameCheck = it; IslandFrames.on = it; if (!it) IslandFrames.reset() }
        button(isl, "Smoothness Results…", 0xFF0A84FF.toInt()) {
            android.app.AlertDialog.Builder(this, R.style.Theme_Luncher_Dialog).setTitle("Island smoothness")
                .setMessage(if (s.islandFrameCheck) IslandFrames.report() else "Turn on Smoothness Check first, then use the island for a bit.")
                .setPositiveButton("OK", null)
                .setNeutralButton("Reset") { _, _ -> IslandFrames.reset() }.show()
        }
        toggle(isl, "Liquid Split", "When a second activity starts, its bubble stretches out of the island and pinches off; " +
            "when it ends it flows back in. Off: it simply fades in and out", s.islandLiquidSplit) { s.islandLiquidSplit = it }
        toggle(isl, "Liquid Rainbow", "Air Glass style: tilt your phone left or right and the rainbow and glass flow to " +
            "that side like water, on the Home Screen and over other apps", s.islandLiquid) { s.islandLiquid = it }
        toggle(isl, "Side Bubble Functions", "The round bubble beside the island, as tall as the island. Swipe it left or right " +
            "for Timer, Date, Tasks, Clock, Fitness, Weather, Battery and Stopwatch; tap to use it", s.islandSideFns) { s.islandSideFns = it }
        slider(isl, "Island Size", 60, 150, s.islandScale.coerceIn(60, 150), { "$it%" },
            live = { pv?.scale = it; s.islandScale = it; previewChanged() }) { s.islandScale = it; pv?.scale = it; previewChanged() }
        segment(isl, "Island Style", listOf("air" to "Air Glass", "lens" to "Lens", "black" to "Black", "glass" to "Glass", "outline" to "Outline", "color" to "Color"),
            s.islandStyle) {
            s.islandStyle = it; pv?.style = it
            // The small round glass lens replaces Gilbert's round face (both sit on the camera).
            if (it == "lens" && s.islandFace) {
                s.islandFace = false
                android.widget.Toast.makeText(this, "Lens style: Gilbert's round face is turned off (you can turn it back on)", android.widget.Toast.LENGTH_LONG).show()
                rebuild()
            }
            previewChanged(replay = true)
        }
        if (s.islandStyle == "air") info(isl, "Air Glass: the iPhone Air look — a dark glass bubble with a glossy bottom and a " +
            "rainbow light streak that glides across whenever the island changes. Opened panels stay dark glass so text is easy to read.")
        if (s.islandStyle == "lens") info(isl, "Lens: a small round liquid-glass bubble around the front camera. It grows into a pill when " +
            "something happens (music, timers, calls) and shrinks back to the lens after.")
        toggle(isl, "Privacy Dots", "Like iPhone: an orange dot in the island while any app uses the microphone, a green dot while " +
            "any app uses a camera. (Android doesn't tell apps about screen recording or location use, so those dots aren't shown.)",
            s.islandPrivacyDots) { s.islandPrivacyDots = it }
        segment(isl, "Pop-up Animation", listOf("3d" to "3D", "spring" to "Pop", "fade" to "Fade", "slide" to "Slide", "zoom" to "Zoom"),
            s.islandAnim) { s.islandAnim = it; pv?.anim = it; previewChanged(replay = true) }
        // ---------------- Side island: what it shows and how it behaves
        val side2 = section("SIDE ISLAND")
        toggle(side2, "Side Island", "A black shape that grows out of the left edge of the screen", s.sideHud) {
            s.sideHud = it; rebuild()
        }
        if (s.sideHud) {
            info(side2, "Choose what the side island shows:")
            toggle(side2, "Volume", "Volume buttons on the Home Screen show a slider here", s.sideShowVolume) { s.sideShowVolume = it }
            toggle(side2, "Silent & Ring", "When you switch between Ring, Vibrate and Silent", s.sideShowRinger) { s.sideShowRinger = it }
            toggle(side2, "Focus", "When a Focus mode turns on or off", s.sideShowFocus) { s.sideShowFocus = it }
            info(side2, "New messages and notifications now pop up in the top Dynamic Island.")
            toggle(side2, "Recent Apps", "An extension under the chat button: your recently used apps — scroll it and tap one " +
                "to switch apps quickly", s.sideRecents) { s.sideRecents = it }
            toggle(side2, "Headphones", "Your connected earbuds, AirPods, headset or wired headphones — with battery — " +
                "in the side island (tap it for Bluetooth settings)", s.sideDevice) { s.sideDevice = it }
            toggle(side2, "Temperature", "The phone's temperature in the side island", s.sideTemp) { s.sideTemp = it }
            segment(side2, "Temperature Unit", listOf("c" to "°C", "f" to "°F"), if (s.sideTempF) "f" else "c") { s.sideTempF = it == "f" }
            segment(side2, "Recent Apps Shown", listOf("1" to "1", "2" to "2", "3" to "3", "4" to "4", "5" to "5"),
                s.sideRecentsShown.toString()) { s.sideRecentsShown = it.toInt() }
            segment(side2, "Recent App Size", listOf("s" to "Small", "m" to "Medium", "l" to "Large"), s.sideRecentsSize) {
                s.sideRecentsSize = it
            }
            toggle(side2, "Always Show on Edge", "A slim sliver stays on the edge when nothing is showing", s.sideRest) {
                s.sideRest = it; rebuild()
            }
            if (s.sideRest) segment(side2, "Tap the Sliver For", listOf("volume" to "Volume Slider", "music" to "Play / Pause",
                "none" to "Nothing"), s.sideTap) { s.sideTap = it }
            info(side2, "Look & position — a preview shows on the edge while you change these. " +
                "Tip: long-press the side island (here or on the Home Screen) and drag it up or down.")
            segment(side2, "Edge", listOf("left" to "Left", "right" to "Right"), if (s.sideRight) "right" else "left") {
                s.sideRight = it == "right"; previewSide()
            }
            segment(side2, "Color", listOf("black" to "Black", "glass" to "Glass", "theme" to "Theme", "custom" to "Custom"),
                s.sideColor) { s.sideColor = it; previewSide(); rebuild() }
            if (s.sideColor == "custom") swatches(side2, "Custom Color", s.sideCustomColor) { s.sideCustomColor = it; previewSide() }
            slider(side2, "Visibility", 30, 100, s.sideOpacity, { "$it%" },
                live = { s.sideOpacity = it; sidePreview?.rest() }) { s.sideOpacity = it; previewSide() }
            slider(side2, "Position on Edge", 10, 80, s.sideY, { "$it%" },
                live = { s.sideY = it; sidePreview?.rest() }) { s.sideY = it; previewSide(); runCatching { SidebarService.sync(this) } }
            button(side2, "Preview Side Island", 0xFF0A84FF.toInt()) { previewSide() }
            segment(side2, "Stays For", listOf("1200" to "Short", "1800" to "Normal", "3500" to "Long"), s.sideMs.toString()) {
                s.sideMs = it.toInt()
            }
        }

        // ---------------- Chat window: photos, replies and the photo viewer
        val chatSec = section("CHAT WINDOW")
        toggle(chatSec, "Attachments", "Photos, videos, voice messages and files show as chips — Download saves them " +
            "(when the app shares the file), otherwise they open in the app",
            s.sideMedia) { s.sideMedia = it }
        toggle(chatSec, "Chat Button in Side Island", "Under the volume slider: the latest app's logo and a red count — " +
            "tap it for Message History (every app's chats under its logo), tap a chat to open its window", s.sideHistory) { s.sideHistory = it }
        button(chatSec, "Reset Window Sizes", 0xFF0A84FF.toInt()) {
            s.resetWinSizes()
            android.widget.Toast.makeText(this, "Chat and history windows are back to their normal size", android.widget.Toast.LENGTH_SHORT).show()
        }
        button(chatSec, "Open Message History", 0xFF0A84FF.toInt()) {
            NotificationService.loadHistory(this)
            ThemeEngine.resolve(this, s)
            val p = sidePreview ?: SideHud(this, s, preview = true).also { sidePreview = it }
            p.historyProvider = { NotificationService.chatHistory.values.toList() }
            p.appLookup = { pkg -> runCatching {
                val pm = packageManager
                val d = pm.getApplicationIcon(pkg)
                val b = android.graphics.Bitmap.createBitmap(96, 96, android.graphics.Bitmap.Config.ARGB_8888)
                val cv = android.graphics.Canvas(b); d.setBounds(0, 0, 96, 96); d.draw(cv)
                b to pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
            }.getOrNull() }
            p.openChat = { c -> packageManager.getLaunchIntentForPackage(c.pkg)?.let { runCatching { startActivity(it) } } }
            p.openHistory()
        }
        info(chatSec, "On the Home Screen or in any app: tap the side island's sliver, then the app logo under the volume slider.")
        toggle(chatSec, "Reply Box", "Answer from the chat window — works with any app that has Reply in its notifications " +
            "(Messenger, WhatsApp, Telegram, Instagram, SMS, Discord…)", s.sideReply) { s.sideReply = it }


        // ---------------- Dynamic Island › Landscape behaviour (over apps, phone sideways)
        val land = section("LANDSCAPE BEHAVIOR")
        if (land.parent != null) {
            toggle(land, "Dock on the Right", "Sideways over apps, the island waits as a small handle at the right edge " +
                "instead of a pill over your game or video. Swipe in from the handle to reveal it; swipe right to dock again.",
                s.islandLandDock) { s.islandLandDock = it }
            toggle(land, "Show Handle", "Off: nothing is visible while docked (turn the phone upright to use the island).",
                s.islandLandHandle) { s.islandLandHandle = it }
            toggle(land, "Tap Handle to Reveal", "Accessibility: a single tap on the handle reveals too (swipe still works). " +
                "TalkBack can always activate the handle.", s.islandLandTapReveal) { s.islandLandTapReveal = it }
            slider(land, "Compact Timeout", 2, 15, s.islandLandPeekSec, { "$it s" }) { s.islandLandPeekSec = it }
            slider(land, "Expanded Timeout", 4, 30, s.islandLandOpenSec, { "$it s" }) { s.islandLandOpenSec = it }
            val out = s.islandLandOptOut
            button(land, if (out.isEmpty()) "Hide in Specific Apps…" else "Hidden in ${out.size} app${if (out.size == 1) "" else "s"}…",
                0xFF0A84FF.toInt()) {
                chooseApps("Hide the dock in", launchableApps(), s.islandLandOptOut) { s.islandLandOptOut = it }
            }
            info(land, "Reduced motion: when Android's \"Remove animations\" is on, the dock moves without springs. " +
                "Updates never pop the dock open on their own, and touches outside the handle or panel always go to the app.")
        }

        // ---------------- ODIN'S VAULT (home-only inactivity lock; Android owns the lock and credentials)
        val vHead = section("BLACKGATE LOCK SYSTEM")
        if (vHead.parent != null) buildVault(vHead)
        val rHead = section("REALMS")
        if (rHead.parent != null) buildRealms(rHead)

        // What may appear in the island
        val content = section("ISLAND CONTENT")
        for ((type, label, sub) in listOf(
            Triple("music", "Now Playing", "Song, artwork and playback controls"),
            Triple("timer", "Timers", "Live countdown and “Timer done”"),
            Triple("torch", "Flashlight", "When the flashlight is on: tap to open its light control (strength if your phone supports it)"),
            Triple("charging", "Charging", "Battery level when you plug in"),
            Triple("focus", "Focus", "When a Focus mode turns on or off"),
            Triple("note", "Notifications", "New notifications pop up briefly")
        )) toggle(content, label, sub, s.islandAllows(type)) { s.setIslandAllows(type, it) }
        // Origin-island-style services
        val services = section("ISLAND SERVICES")
        for ((id, name, desc) in IslandServices.services)
            toggle(services, name, desc, s.islandAllows(id)) { s.setIslandAllows(id, it) }
        button(services, "Live Update Apps (${s.liveApps.size})…", 0xFF0A84FF.toInt()) {
            chooseApps("Live Update Apps", launchableApps(), s.liveApps) { chosen ->
                s.liveApps = chosen.toSet()
                IslandServices.liveApps = s.liveApps
                NotificationService.rescan()
            }
        }
        info(services, "Island services read your notifications, so they need Notification access (Settings › Permissions & Setup). The island only shows what each app's notification really says — no guessed times or scores.")
        button(services, "Pinned Services (${s.islandPinned.size})…", 0xFF0A84FF.toInt()) {
            val targets = IslandServices.shareTargets(this)
            chooseApps("Pinned Services", targets, s.islandPinned.toSet()) { chosen ->
                // Keep the order you already had, add new ones at the end.
                s.islandPinned = s.islandPinned.filter { it in chosen } + chosen.filter { it !in s.islandPinned }
            }
        }
        info(services, "Pinned services appear when you copy something, so you can send it straight to those apps.")
        segment(services, "Music Player Sources", listOf("all" to "All Apps", "chosen" to "Chosen Apps"),
            s.islandAudioMode) { s.islandAudioMode = it }
        button(services, "Manage Audio Sources (${s.islandAudioApps.size})…", 0xFF0A84FF.toInt()) {
            chooseApps("Audio Sources", launchableApps(), s.islandAudioApps,
                "Music & audio apps", AppPicker.musicPackages(this)) { chosen ->
                s.islandAudioApps = chosen
                if (chosen.isNotEmpty()) s.islandAudioMode = "chosen"
            }
        }

        segment(content, "Notifications from", listOf("all" to "All Apps", "chosen" to "Chosen Apps"),
            s.islandNoteMode) { s.islandNoteMode = it }
        button(content, "Choose Apps (${s.islandNoteApps.size})…", 0xFF0A84FF.toInt()) { chooseIslandApps() }
        segment(content, "Pop-up Length", listOf("2500" to "Short", "4500" to "Normal", "8000" to "Long"),
            s.islandPopupMs.toString()) { s.islandPopupMs = it.toInt() }

        segment(isl, "Island Info", listOf("off" to "Off", "cycle" to "All", "weather" to "Weather", "steps" to "Steps", "date" to "Date", "timer" to "Timer"),
            s.islandInfo) { s.islandInfo = it }
        info(isl, "Live info in the island when nothing else is playing: weather (tap for the temperature gauge), steps, " +
            "calories, the date, today's events and a Timer (tap it, pick minutes, done). “All” switches between them.")
        toggle(isl, "Always Show Island", "A small island stays at the top",
            s.islandAlways) { s.islandAlways = it; previewChanged() }

        // ---------------- Island tools bar (shown when nothing is playing)
        val tools = section("ISLAND TOOLS")
        toggle(tools, "Tools in the Island", "Hidden around the front camera; tap it and the island opens into your tools: " +
            "Flashlight, Brightness, Camera, Silent, Game Mode, Lock Screen and Settings. Hides while you search", s.islandTools) {
            s.islandTools = it; rebuild()
        }
        if (s.islandTools) {
            slider(tools, "Size", 60, 150, s.toolsScale, { "$it%" }) { s.toolsScale = it }
            segment(tools, "Color", listOf("black" to "Black", "glass" to "Glass", "theme" to "Theme", "white" to "White", "custom" to "Custom"),
                s.toolsColor) { s.toolsColor = it; rebuild() }
            if (s.toolsColor == "custom") swatches(tools, "Custom Color", s.toolsCustomColor) { s.toolsCustomColor = it }
            slider(tools, "Opacity", 40, 100, s.toolsOpacity, { "$it%" }) { s.toolsOpacity = it }
            segment(tools, "Shape", listOf("pill" to "Pill", "rounded" to "Rounded", "square" to "Square", "leaf" to "Leaf"),
                s.toolsShape) { s.toolsShape = it }
            toggle(tools, "Show Tap Spot", "A faint ring around the camera and a faint line to its left show where to tap " +
                "(needs the Accessibility Helper)", s.tapZoneHint) { s.tapZoneHint = it }
            slider(tools, "Tap Area ← Left / Right →", -60, 60, s.hotspotDx, { "${it}dp" }) { s.hotspotDx = it }
            slider(tools, "Tap Area ↑ Up / Down ↓", -40, 40, s.hotspotDy, { "${it}dp" }) { s.hotspotDy = it }
            info(tools, "Tap the camera area at the top to open the tools; they tuck back around the camera after a few seconds (or tap the island again).")
        }

        // ---------------- Gilbert: the living orb in the island
        val gil = section("GILBERT")
        toggle(gil, "Gilbert", "The living orb in the Dynamic Island: a sphere of particles that becomes a little face, " +
            "blinks, looks around and pops app logos when something arrives. Tap him for his card", s.islandFace) { s.islandFace = it; rebuild() }
        if (s.islandFace) {
            segment(gil, "Colours", listOf("ember" to "Ember", "ocean" to "Ocean", "aurora" to "Aurora", "rose" to "Rose", "mono" to "Mono", "theme" to "Wallpaper"),
                s.gilbertColors) { s.gilbertColors = it }
            segment(gil, "Face", listOf("orb" to "◉", "classic" to "°~°", "happy" to "^‿^", "dots" to "•‿•", "sleepy" to "-o-"), s.gilbertFace) { s.gilbertFace = it }
            slider(gil, "Size", 36, 64, s.gilbertSize, { "${it}dp" }) { s.gilbertSize = it }
            slider(gil, "Particles", 120, 360, s.gilbertDensity, { "$it" }) { s.gilbertDensity = it }
            slider(gil, "Speed", 40, 200, s.gilbertSpeed, { "$it%" }) { s.gilbertSpeed = it }
            toggle(gil, "Gilbert Talks", "Little check-ins in a bubble under the island: “Have you eaten?”, drink water, " +
                "battery and heat warnings, steps, weather, held notifications and more", s.gilbertTalk) { s.gilbertTalk = it }
            slider(gil, "Talks Every", 3, 60, s.gilbertTalkMin, { "$it min" }) { s.gilbertTalkMin = it }
            toggle(gil, "Emotions & Reactions", "Gilbert feels things: he watches with you during videos, bops to music, reads " +
                "along when you search, smiles at chats, gets sleepy at night, sad when the battery is low, excited when " +
                "charging, surprised at new messages — and his eyes follow your finger", s.gilbertEmotions) { s.gilbertEmotions = it }
        }
        val gilB = section("GILBERT · BRAIN & MEMORY")
        if (gilB.parent != null) {
            if (GilbertBrain.installed(this) && GilbertBrain.crashed(this))
                info(gilB, "⚠️ The current brain crashed the launcher, so it's switched off. Remove it and pick a smaller “q8” .task file (not “f32”).")
            info(gilB, if (GilbertBrain.installed(this)) "🧠 Brain on (${GilbertBrain.sizeMb(this)} MB). Gilbert chats freely — privately, on this phone, no internet needed."
                else "Memory mode: Gilbert already learns your songs, apps and who messages you, and answers from that. " +
                    "Add his brain (a small offline AI model, .task file ~500 MB) to chat about anything.")
            button(gilB, "Open Gilbert's Console", 0xFF0A84FF.toInt()) { GilbertLauncher.open(this) }
            toggle(gilB, "Gilbert's Voice", "In his console he greets you (good morning / afternoon), briefs you and talks you " +
                "through each window — a calm British voice. Uses the phone's text-to-speech (media volume)", s.gilbertSpeaks) { s.gilbertSpeaks = it }
            segment(gilB, "Call Me", listOf("auto" to "Name + sir", "sir" to "Sir", "boss" to "Boss", "name" to "My name"), s.gilbertTitle) { s.gilbertTitle = it }
            toggle(gilB, "Gilbert's Archive", "Saves every notification and chat (one file per day, 60 days) in Android/data/…/files/Gilbert Archive, " +
                "so Gilbert can search and answer about them. Stays on your phone", s.gilbertArchive) { s.gilbertArchive = it }
            info(gilB, "Archive: ${GilbertArchive.count(this)} messages over ${GilbertArchive.days(this).size} days")
            button(gilB, "Clear Archive", 0xFFFF453A.toInt()) { GilbertArchive.clear(this); rebuild() }
            if (!GilbertBrain.installed(this)) {
                button(gilB, "1. Get a Brain File (opens browser)…", 0xFF0A84FF.toInt()) {
                    runCatching { startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(GilbertBrain.DOWNLOAD_URL))) }
                }
                info(gilB, "Download a small “.task” model for phones — pick the “q8” one, NOT “f32” (too heavy). E.g. Qwen2.5-0.5B-Instruct q8 (~0.5 GB) or Qwen2.5-1.5B-Instruct q8 (~1.6 GB, smarter, slower). Then:")
                button(gilB, "2. Choose Brain File…", 0xFF0A84FF.toInt()) {
                    val i = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
                    runCatching { startActivityForResult(i, REQ_BRAIN) }
                }
            } else button(gilB, "Remove Brain", 0xFFFF453A.toInt()) { GilbertBrain.remove(this); rebuild() }
            info(gilB, "What Gilbert knows about you:\n" + GilbertMemory.profile(this))
            val facts = GilbertMemory.facts(this)
            if (facts.isNotEmpty()) {
                info(gilB, "Things you told him (tap to forget):")
                for (f in facts.take(20)) button(gilB, "✕  $f", 0xFFFF9F0A.toInt()) { GilbertMemory.removeFact(this, f); rebuild() }
            } else info(gilB, "Teach him: in the chat say “remember that my exam is Friday”, or just talk — “I'm a BSIT student”, “I love NF”.")
            button(gilB, "Forget Everything", 0xFFFF453A.toInt()) { GilbertMemory.forget(this); rebuild() }
        }
        val gilN = section("NOTIFICATIONS · POP-UPS")
        segment(gilN, "Notification Style", listOf("launcher" to "Launcher", "original" to "Original", "both" to "Both"), s.notifStyle) {
            s.notifStyle = it
        }
        info(gilN, "Launcher: messages pop out of the island / side island in the launcher's style. Original: only Android's own " +
            "banners (the launcher shows nothing). Both: you get both.")
        toggle(gilN, "Always Show Messages", "Messages from every chat app pop up even when the phone is on silent, vibrate or Calm Mode " +
            "(they just don't make a sound)", s.alwaysShowMessages) { s.alwaysShowMessages = it }
        toggle(gilN, "Quiet in the App You're Using", "No pop-ups or messages from an app while you have it open — " +
            "other apps still pop up as usual", s.gilbertQuietInApp) { s.gilbertQuietInApp = it }
        toggle(gilN, "Calm Mode", "Only your Priority apps pop up on screen; the rest wait quietly in your notifications and the side island's history", s.gilbertCalm) { s.gilbertCalm = it }
        slider(gilN, "Pop-ups per Minute (others)", 1, 10, s.gilbertMaxPerMin, { "$it" }) { s.gilbertMaxPerMin = it }
        button(gilN, "Priority Apps… (${s.gilbertPriority.size})", 0xFF0A84FF.toInt()) {
            chooseApps("Priority Apps", launchableApps(), s.gilbertPriority) { s.gilbertPriority = it; rebuild() }
        }
        button(gilN, "Quiet Apps… (${s.gilbertQuiet.size})", 0xFF0A84FF.toInt()) {
            chooseApps("Quiet Apps (always held)", launchableApps(), s.gilbertQuiet) { s.gilbertQuiet = it; rebuild() }
        }
        info(gilN, "Priority apps always pop up. Quiet apps never do — they wait in your notifications. Everything else pops up " +
            "only within the per-minute limit (or never, in Calm Mode with Priority apps chosen).")

        // ---------------- Sounds
        val snd = section("SOUNDS")
        toggle(snd, "Sound Effects", "Soft pops, ticks, Gilbert's chirps and the sparkly “hello” chime (silent when the phone is on silent)",
            s.soundFx) { s.soundFx = it; if (it) SoundFX.play(this, "success") }
        slider(snd, "Effects Volume", 10, 100, s.soundFxVolume, { "$it%" }) { s.soundFxVolume = it; SoundFX.play(this, "pop") }
        toggle(snd, "Sounds in Do Not Disturb", "Keep the effects (and Gilbert's chirps) playing while Do Not Disturb is on", s.soundsInDnd) { s.soundsInDnd = it }
        button(snd, "Use a Song as Ringtone…", 0xFF0A84FF.toInt()) { pickRingtone() }
        button(snd, "Sound & Vibration Settings…", 0xFF0A84FF.toInt()) {
            runCatching { startActivity(Intent(SysSettings.ACTION_SOUND_SETTINGS)) }
        }
        info(snd, "Long-press the Dynamic Island (or the Home Screen menu) for separate Ringtone, Notification, " +
            "Alarm and Media volume.")

        // ---------------- Phone & Connectivity shortcuts
        val phone = section("PHONE & CONNECTIVITY")
        button(phone, "Call Screening & Spam…", 0xFF0A84FF.toInt()) {
            runCatching { startActivity(Intent(android.telecom.TelecomManager.ACTION_SHOW_CALL_SETTINGS)) }
                .onFailure { runCatching { startActivity(Intent(SysSettings.ACTION_SETTINGS)) } }
        }
        button(phone, "Wi-Fi (switch to mobile data when weak)…", 0xFF0A84FF.toInt()) {
            runCatching { startActivity(Intent(SysSettings.ACTION_WIFI_SETTINGS)) }
        }
        button(phone, "Face & Fingerprint Unlock…", 0xFF0A84FF.toInt()) {
            runCatching { startActivity(Intent(SysSettings.ACTION_SECURITY_SETTINGS)) }
        }

        // ---------------- Connections
        val conn = section("CONNECTIONS")
        toggle(conn, "Headphone Pop-up",
            "Show a card with battery when AirPods-style, Bluetooth or wired headphones connect",
            s.headsetPopup) { s.headsetPopup = it }
        val overApps = HeadsetPopup.canShowOverApps(this)
        button(conn, if (overApps) "Pop-up shows over other apps ✓" else "Show Pop-up Over Other Apps…",
            if (overApps) 0xFF30D158.toInt() else 0xFF0A84FF.toInt()) {
            runCatching {
                startActivity(Intent(SysSettings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    android.net.Uri.parse("package:$packageName")))
            }
        }

        // ---------------- Sidebar
        val side = section("SIDEBAR")
        toggle(side, "Hide Islands While Gaming", "When a game is on screen, the side island and chat windows disappear and the " +
            "Dynamic Island fades away — it comes back for notifications and stays while music plays. Needs the Accessibility Helper", s.gameHide) { s.gameHide = it }
        toggle(side, "Small Window While Gaming", "Apps you open from the Sidebar during a game open in a small floating " +
            "window over it (if your phone supports small windows)", s.gameSmallWindow) { s.gameSmallWindow = it }
        segment(side, "Sidebar Columns", listOf("1" to "1 Column", "2" to "2 Columns"), s.sidebarCols.toString()) {
            s.sidebarCols = it.toInt(); SidebarService.sync(this)
        }
        toggle(side, "Sidebar", "A handle on the edge of the screen: swipe it in for your favourite apps", s.sidebarOn) {
            s.sidebarOn = it; rebuild()
        }
        if (s.sidebarOn) {
            button(side, "Choose Sidebar Apps (${s.sidebarApps.size})…", 0xFF0A84FF.toInt()) {
                chooseApps("Sidebar Apps", launchableApps(), s.sidebarApps.toSet()) { chosen ->
                    // Keep your order; newly picked apps go at the end.
                    s.sidebarApps = s.sidebarApps.filter { it in chosen } + chosen.filter { it !in s.sidebarApps }
                }
            }
            if (s.sidebarApps.size > 1) button(side, "Change Order…", 0xFF0A84FF.toInt()) { reorderSidebar() }
            slider(side, "Size", 60, 140, s.sidebarScale, { "$it%" }) { s.sidebarScale = it }
            slider(side, "Height", 35, 90, s.sidebarHeight, { "$it%" }) { s.sidebarHeight = it }
            toggle(side, "App Names", "Show names under the icons", s.sidebarLabels) { s.sidebarLabels = it }
            segment(side, "Side", listOf("left" to "Left Edge", "right" to "Right Edge"),
                if (s.sidebarRight) "right" else "left") { s.sidebarRight = it == "right" }
            toggle(side, "Show Over Other Apps", "Always there — inside any app, games and full-screen videos",
                s.sidebarOverApps) { s.sidebarOverApps = it; rebuild() }
            if (s.sidebarOverApps && !HeadsetPopup.canShowOverApps(this)) {
                button(side, "Allow Showing Over Other Apps…", 0xFF0A84FF.toInt()) {
                    runCatching { startActivity(Intent(SysSettings.ACTION_MANAGE_OVERLAY_PERMISSION, android.net.Uri.parse("package:$packageName"))) }
                }
            }
            if (s.sidebarOverApps) info(side, "Android shows a small “Sidebar is on” notification while it runs over other apps. " +
                "You can hide it by long-pressing the notification and turning off its category.")
            info(side, "Tip: tap or swipe the handle inward to open. Pinch the open sidebar to resize it. " +
                "Long-press the handle and drag to move it up or down.")
        }

        // ---------------- Hello screen
        val hel = section("HELLO SCREEN")
        segment(hel, "Hello Animation", listOf("logo" to "Logo Motion", "write" to "Handwritten"), s.helloStyle) { s.helloStyle = it }
        info(hel, "Logo Motion: on white, a ring unwinds, a fruit sweeps in, a leaf circles it and lands on top, then “hello” " +
            "appears. Handwritten: “hello” written in one pen stroke on slate.")
        button(hel, "Play Hello Now", 0xFF0A84FF.toInt()) {
            val host = window.decorView as android.widget.FrameLayout
            var v: HelloView? = null
            v = HelloView(this) { v?.let { host.removeView(it) } }
            host.addView(v, android.widget.FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        }

        // ---------------- Reset (starts again with the "hello" setup screen)
        val hello = section("RESET")
        info(hello, "Reset puts the launcher back to how it was when you first installed it: layout, folders, widgets, " +
            "island, theme and every setting. It starts again with the “hello” screen. Export your setup first if you want to keep it.")
        button(hello, "Reset Launcher…", 0xFFFF453A.toInt()) {
            android.app.AlertDialog.Builder(this, R.style.Theme_Luncher_Dialog)
                .setTitle("Reset BLACKGATE LUNCHER?")
                .setMessage("Everything goes back to the start. This can't be undone.")
                .setPositiveButton("Reset") { _, _ ->
                    val lp = getSharedPreferences("luncher", MODE_PRIVATE)
                    if (!RealmStore.primaryActive(this)) {
                        // In a realm, Reset only resets this realm's Home Screen (Vault and shared data stay).
                        val e = lp.edit(); for (k in lp.all.keys) if (Realms.isRealmKey(k)) e.remove(k)
                        e.commit(); restartLauncher(); return@setPositiveButton
                    }
                    lp.edit().clear().commit()
                    java.io.File(filesDir, "restored").deleteRecursively()
                    restartLauncher()
                }
                .setNegativeButton("Cancel", null)
                .show()
        }

        // ---------------- Backup & transfer (like moving to a new iPhone)
        val backup = section("BACKUP & TRANSFER")
        info(backup, "Save your whole setup to one file — Home Screen pages, folders, docks, widgets, photos, " +
            "3D wallpaper, icons, theme, island, Focus and every setting — then load it on a new phone or after reinstalling.")
        button(backup, "Export Launcher Setup…", 0xFF0A84FF.toInt()) {
            val day = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())
            val i = Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("application/zip").putExtra(Intent.EXTRA_TITLE, "AppleLauncher-setup-$day.zip")
            runCatching { startActivityForResult(i, REQ_EXPORT) }
        }
        button(backup, "Import Launcher Setup…", 0xFF0A84FF.toInt()) {
            val i = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("*/*").putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("application/zip", "application/octet-stream"))
            runCatching { startActivityForResult(i, REQ_IMPORT) }
        }
        info(backup, "Widgets that come from other apps need to be added again after importing; everything else comes back as it was.")

        // ---------------- About
        val about = section("GENERAL")
        button(about, "What's New", 0xFF0A84FF.toInt()) {
            val cur = runCatching { packageManager.getPackageInfo(packageName, 0).versionName?.toInt() }.getOrNull() ?: 0
            // Every update's notes, newest first.
            rootFrame?.let { WhatsNew.show(this, it, 0, cur) }
        }
        button(about, "Show “hello” Again", 0xFF0A84FF.toInt()) {
            getSharedPreferences("luncher", MODE_PRIVATE).edit().putBoolean("hello_force", true).apply()
            finish()
        }
        button(about, "Default Home App…", 0xFF0A84FF.toInt()) {
            runCatching { startActivity(Intent(SysSettings.ACTION_HOME_SETTINGS)) }
        }
        val version = runCatching { packageManager.getPackageInfo(packageName, 0).versionName }.getOrNull() ?: ""
        button(about, "Support BLACKGATE…", 0xFF0A84FF.toInt()) {
            startActivity(Intent(this, WelcomeActivity::class.java).putExtra(WelcomeActivity.EXTRA_SUPPORT, true))
        }
        button(about, "Replay Intro", 0xFF0A84FF.toInt()) { startActivity(Intent(this, WelcomeActivity::class.java)) }
        toggle(about, "First-Run Intro", "On a fresh install, the BLACKGATE shield intro and the optional Support screen open once " +
            "before Home", s.blackgateIntro) { s.blackgateIntro = it }
        info(about, "BLACKGATE LUNCHER $version")
    }

    // ================================================================ wallpaper & ringtone pickers

    @Suppress("DEPRECATION")
    private fun pickWallpaper() {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE); type = "image/*"
        }
        runCatching { startActivityForResult(i, REQ_WALLPAPER) }
    }

    private var pendingRingtone: android.net.Uri? = null

    @Suppress("DEPRECATION")
    private fun pickRingtone() {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE); type = "audio/*"
        }
        runCatching { startActivityForResult(i, REQ_RINGTONE) }
    }

    @Deprecated("Classic result API is fine here")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_VAULT_ADMIN || requestCode == REQ_VAULT_LOCKSET || requestCode == REQ_VAULT_BIO) {
            // Re-read what Android now reports (permission granted? screen lock set?).
            VaultSystem.changed?.invoke(); rebuild(); return
        }
        val uri = data?.data
        if (requestCode == REQ_THEME_IMG) { if (resultCode == RESULT_OK && uri != null) onThemeImage(uri); return }
        if (requestCode == REQ_REALM_WALL) { if (resultCode == RESULT_OK && uri != null) onPrimaryWallpaper(uri); return }
        if (resultCode != RESULT_OK || uri == null) return
        when (requestCode) {
            REQ_EXPORT -> {
                val toast = android.widget.Toast.makeText(this, "Exporting…", android.widget.Toast.LENGTH_SHORT)
                toast.show()
                Thread {
                    val r = Backup.export(this, uri)
                    runOnUiThread { android.widget.Toast.makeText(this, r.message, android.widget.Toast.LENGTH_LONG).show() }
                }.start()
            }
            REQ_BRAIN -> {
                val go = { force: Boolean ->
                    android.widget.Toast.makeText(this, "Adding Gilbert's brain… (this can take a minute or two)", android.widget.Toast.LENGTH_LONG).show()
                    GilbertBrain.install(this, uri, force) { ok, msg ->
                        android.widget.Toast.makeText(this, msg, android.widget.Toast.LENGTH_LONG).show()
                        if (ok) rebuild()
                    }
                }
                val (name, size) = GilbertBrain.describe(this, uri)
                if (GilbertBrain.isHeavy(name, size)) {
                    android.app.AlertDialog.Builder(this, R.style.Theme_Luncher_Dialog)
                        .setTitle("Heavy brain (${if (size > 0) "${size / 1_000_000} MB" else "f32"})")
                        .setMessage("This brain is very big for this phone. It may be slow or close the launcher while loading. " +
                            "If it does, Gilbert switches it off automatically and you can pick the smaller q8 file. Use it anyway?")
                        .setPositiveButton("Use Anyway") { _, _ -> go(true) }
                        .setNegativeButton("Cancel", null)
                        .show()
                } else go(false)
            }
            REQ_IMPORT -> {
                android.app.AlertDialog.Builder(this, R.style.Theme_Luncher_Dialog)
                    .setTitle("Import this setup?")
                    .setMessage("Your current Home Screen, folders, widgets and settings will be replaced. The launcher restarts afterwards.")
                    .setPositiveButton("Import") { _, _ ->
                        Thread {
                            val r = Backup.import(this, uri)
                            runOnUiThread {
                                android.widget.Toast.makeText(this, r.message, android.widget.Toast.LENGTH_LONG).show()
                                if (r.ok) restartLauncher()
                            }
                        }.start()
                    }
                    .setNegativeButton("Cancel", null)
                    .show()
            }
            REQ_WALLPAPER -> {
                runCatching { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
                s.spatialWallpaperUri = uri.toString()
                s.spatialWallpaper = true
                rebuild()
            }
            REQ_RINGTONE -> {
                pendingRingtone = uri
                runCatching { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
                if (!SysSettings.System.canWrite(this)) {
                    android.widget.Toast.makeText(this, "Allow “Modify system settings”, then come back",
                        android.widget.Toast.LENGTH_LONG).show()
                    runCatching {
                        startActivity(Intent(SysSettings.ACTION_MANAGE_WRITE_SETTINGS,
                            android.net.Uri.parse("package:$packageName")))
                    }
                } else applyRingtone()
            }
        }
    }

    private fun applyRingtone() {
        val src = pendingRingtone ?: return
        pendingRingtone = null
        val ok = runCatching {
            val name = runCatching {
                contentResolver.query(src, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
                    ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
            }.getOrNull() ?: "Ringtone.mp3"
            val values = android.content.ContentValues().apply {
                put(android.provider.MediaStore.Audio.Media.DISPLAY_NAME, name)
                put(android.provider.MediaStore.Audio.Media.MIME_TYPE, contentResolver.getType(src) ?: "audio/mpeg")
                put(android.provider.MediaStore.Audio.Media.IS_RINGTONE, true)
                if (Build.VERSION.SDK_INT >= 29) {
                    put(android.provider.MediaStore.Audio.Media.RELATIVE_PATH, android.os.Environment.DIRECTORY_RINGTONES)
                }
            }
            val dest = contentResolver.insert(android.provider.MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values)
                ?: error("no destination")
            contentResolver.openOutputStream(dest)?.use { out ->
                contentResolver.openInputStream(src)?.use { it.copyTo(out) }
            }
            android.media.RingtoneManager.setActualDefaultRingtoneUri(
                this, android.media.RingtoneManager.TYPE_RINGTONE, dest)
        }.isSuccess
        android.widget.Toast.makeText(this, if (ok) "Ringtone set" else "Couldn't set that song as ringtone",
            android.widget.Toast.LENGTH_SHORT).show()
    }

    private fun refreshPreview() {
        val row = previewRow ?: return
        row.removeAllViews()
        val pm = packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        @Suppress("DEPRECATION")
        val apps = pm.queryIntentActivities(intent, 0).filter { it.activityInfo.packageName != packageName }.take(5)
        val px = dp(52) * 2
        for (ri in apps) {
            val bmp = runCatching { IconFactory.render(ri.loadIcon(pm), px, s.iconStyle, s.tint) }.getOrNull() ?: continue
            row.addView(ImageView(this).apply { setImageBitmap(bmp) },
                LinearLayout.LayoutParams(dp(52), dp(52)).apply { setMargins(dp(6), 0, dp(6), 0) })
        }
    }

    // ================================================================ building blocks

    /** Start the Home Screen fresh so everything loads from the imported setup. */
    private fun restartLauncher() {
        val home = Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        list.postDelayed({
            startActivity(home)
            finishAffinity()
            // A clean process makes sure nothing from the old layout lingers in memory.
            android.os.Handler(mainLooper).postDelayed({ Runtime.getRuntime().exit(0) }, 600)
        }, 900)
    }

    /** Simple reorder: tap an app to move it to the top of the sidebar. */
    private fun reorderSidebar() {
        val all = launchableApps().toMap()
        val cur = s.sidebarApps.filter { it in all }
        android.app.AlertDialog.Builder(this, R.style.Theme_Luncher_Dialog)
            .setTitle("Tap an app to move it to the top")
            .setItems(cur.map { all[it] ?: it }.toTypedArray()) { _, i ->
                s.sidebarApps = listOf(cur[i]) + cur.filterIndexed { j, _ -> j != i }
                reorderSidebar()
            }
            .setPositiveButton("Done") { _, _ -> rebuild() }
            .show()
    }

    // ---------------- guided setup
    private var guiding = false
    /** One step at a time: coming back from a pop-up and from a screen can happen together. */
    private val stepRun = Runnable { if (guiding) nextSetupStep() }
    private val tried = HashSet<String>()

    /** Open the next permission that's still missing (each one only once per run). */
    private fun nextSetupStep() {
        val next = Setup.items(this).firstOrNull { !it.allowed(this) && it.id !in tried }
        if (next == null) {
            guiding = false
            val left = Setup.items(this).count { !it.allowed(this) }
            android.widget.Toast.makeText(this, if (left == 0) "All set ✓" else "Done — $left skipped", android.widget.Toast.LENGTH_SHORT).show()
            rebuild(); return
        }
        tried += next.id
        askFor(next)
    }

    private fun askFor(item: Setup.Item) {
        val p = item.runtime
        if (p != null) requestPermissions(arrayOf(p), REQ_SETUP) else item.open?.invoke(this)
    }

    private fun permRow(card: LinearLayout, item: Setup.Item) {
        val ok = item.allowed(this)
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(12), dp(14), dp(12))
            setOnClickListener { askFor(item) }
        }
        val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(title(item.title))
        texts.addView(subtitle(item.why))
        row.addView(texts, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        row.addView(TextView(this).apply {
            text = if (ok) "Allowed" else "Allow ›"
            textSize = 13f; gravity = Gravity.CENTER
            setTextColor(if (ok) 0xFF30D158.toInt() else Color.WHITE)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            background = GradientDrawable().apply {
                cornerRadius = dp(14).toFloat(); setColor(if (ok) 0x2230D158 else 0xFF0A84FF.toInt())
            }
            setPadding(dp(12), dp(6), dp(12), dp(6))
        }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginStart = dp(10) })
        addRow(card, row)
    }

    private fun launchableApps(): List<Pair<String, String>> {
        val main = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return packageManager.queryIntentActivities(main, 0)
            .map { it.activityInfo.packageName to it.loadLabel(packageManager).toString() }
            .filter { it.first != packageName }
            .distinctBy { it.first }
            .sortedBy { it.second.lowercase() }
    }

    /** Tick-list of apps; [onDone] gets the chosen package names, then the page refreshes. */
    private fun chooseApps(
        title: String,
        apps: List<Pair<String, String>>,
        current: Set<String>,
        featuredTitle: String? = null,
        featured: Set<String> = emptySet(),
        onDone: (Set<String>) -> Unit
    ) {
        AppPicker.show(this, title, apps.map { AppPicker.App(it.first, it.second) }, current, featuredTitle, featured) {
            onDone(it); recreate()
        }
    }

    /** Pick which apps' notifications may pop up in the Dynamic Island. */
    private fun chooseIslandApps() {
        chooseApps("Notifications", launchableApps(), s.islandNoteApps) { chosen ->
            s.islandNoteApps = chosen
            if (chosen.isNotEmpty()) s.islandNoteMode = "chosen"
        }
    }


    // ================================================================ ODIN'S VAULT settings

    private fun toast(t: String) = android.widget.Toast.makeText(this, t, android.widget.Toast.LENGTH_LONG).show()

    /**
     * Sensitive Vault changes need the EXISTING independent Vault code (never Android's PIN/biometric).
     * Cancel or a wrong code leaves everything unchanged. Before any Vault code exists (setup required)
     * there is nothing to check against, so changes apply directly.
     */
    private fun vaultAuth(title: String, @Suppress("UNUSED_PARAMETER") enabling: Boolean = false, apply: () -> Unit) {
        if (!VaultGate.enrolled(this)) { apply(); rebuild(); return }
        VaultDialogs.check(this, title) { ok ->
            if (ok) apply() else toast("Not changed")
            rebuild()
        }
    }

    private fun vaultStatus(): VaultState {
        if (!s.vaultEnabled) return VaultState.DISABLED
        if (!VaultSystem.readiness(this).ready) return VaultState.SETUP_REQUIRED
        return VaultState.READY
    }

    private fun vaultShowCode(code: String) {
        val d = android.app.Dialog(this, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        d.window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setPadding(dp(24), dp(24), dp(24), dp(24)); setBackgroundColor(0xFF050506.toInt()) }
        col.addView(TextView(this).apply { text = "New recovery code"; setTextColor(Color.WHITE); textSize = 24f; gravity = Gravity.CENTER })
        col.addView(subtitle("Write it down and keep it away from this phone. The old code no longer works. It won't be shown again.").apply { gravity = Gravity.CENTER },
            LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(8) })
        col.addView(TextView(this).apply { text = code; setTextColor(Color.WHITE); textSize = 22f; typeface = Typeface.MONOSPACE; gravity = Gravity.CENTER },
            LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(24) })
        col.addView(TextView(this).apply { text = "I've written it down"; setTextColor(Color.BLACK); textSize = 16f; gravity = Gravity.CENTER
            background = GradientDrawable().apply { cornerRadius = dp(24).toFloat(); setColor(Color.WHITE) }
            setOnClickListener { d.dismiss() } }, LinearLayout.LayoutParams(MATCH_PARENT, dp(52)).apply { topMargin = dp(28) })
        d.setContentView(col); d.setCancelable(false); d.show()
    }

    private fun buildVault(head: LinearLayout) {
        val st = vaultStatus()
        val ready = VaultSystem.readiness(this)
        val rs = VaultGate.recordState(this)
        val rec = VaultGate.record(this)
        // Status header: orb + state.
        val hdr = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
        }
        hdr.addView(VaultOrbHolder(this).apply { animate = s.vaultOrbAnim && st != VaultState.DISABLED; alpha = if (st == VaultState.DISABLED) 0.45f else 1f },
            LinearLayout.LayoutParams(dp(96), dp(96)))
        val ht = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), 0, 0, 0) }
        ht.addView(TextView(this).apply {
            text = if (st == VaultState.READY) "Watching" else st.label; setTextColor(Color.WHITE); textSize = 24f
            typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
        })
        ht.addView(subtitle(when (st) {
            VaultState.DISABLED -> "Off. Your phone locks only the way Android normally does."
            VaultState.SETUP_REQUIRED -> buildString {
                append("Needs: ")
                append(listOfNotNull(if (!ready.vaultCode) "a Vault code" else null,
                    if (!ready.deviceSecure) "a phone screen lock" else null,
                    if (!ready.lockAuthorized) "the lock permission" else null).joinToString(", "))
                append(". Until then the Vault isn't protecting anything.")
            }
            else -> "Two separate steps: your phone's own unlock, then your Vault code before Home appears. " +
                "Total time until lock: " + VaultTiming.format(s.vaultActivateSec + s.vaultWarningSec) + "."
        }))
        hdr.addView(ht, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        addRow(head, hdr)
        // Read before enabling: what it protects and how access comes back (text only; the enable flow is unchanged).
        if (!s.vaultEnabled) info(head, "Before you enable — ${Brand.LOCK} is in beta. This protects access inside ${Brand.APP} " +
            "(Home, widgets, Settings, search, StandBy, island controls) — not other apps or your files. For device-wide protection, " +
            "use Android Screen Lock. You regain access with your Vault code or your recovery code; if both are lost, the only reset is " +
            "Android Settings › Apps › ${Brand.APP} › Storage › Clear storage, which erases the launcher's settings.")
        toggle(head, "Enable Vault", "Home Screen only. After the phone locks, BLACKGATE LUNCHER stays sealed until you enter your " +
            "separate Vault code — even if someone knows your phone's PIN.", s.vaultEnabled) { on ->
            if (on && rs != VaultRecordState.OK) {
                // Explicit enrollment first; protection is claimed only once a Vault code exists.
                VaultDialogs.setup(this) { ok -> if (ok) { s.vaultEnabled = true; toast("Vault code saved. BLACKGATE lock system is on.") }; rebuild() }
            } else if (on) vaultAuth("Turn on BLACKGATE lock system") { s.vaultEnabled = true }
            else vaultAuth("Turn off BLACKGATE lock system") { s.vaultEnabled = false; VaultGate.disabled(this) }
        }
        if (s.vaultEnabled && !ready.vaultCode)
            button(head, "Set Up Vault Code…", 0xFF0A84FF.toInt()) { VaultDialogs.setup(this) { rebuild() } }
        if (s.vaultEnabled && !ready.deviceSecure)
            button(head, "Set a Phone Screen Lock…", 0xFF0A84FF.toInt()) { VaultSystem.openScreenLockSetup(this, REQ_VAULT_LOCKSET) }
        if (s.vaultEnabled && !ready.lockAuthorized)
            button(head, "Allow Locking the Screen…", 0xFF0A84FF.toInt()) { VaultSystem.requestLockPermission(this, REQ_VAULT_ADMIN) }

        // AUTOMATIC PROTECTION
        val auto = section("AUTOMATIC PROTECTION")
        val actOpts = VaultTiming.ACTIVATE_CHOICES.map { it.toString() to VaultTiming.format(it) } + ("custom" to "Custom…")
        val curAct = s.vaultActivateSec.let { if (it in VaultTiming.ACTIVATE_CHOICES) it.toString() else "custom" }
        chips(auto, "Activate After" + if (curAct == "custom") " · ${VaultTiming.format(s.vaultActivateSec)}" else "", actOpts, curAct) { k ->
            if (k == "custom") vaultCustomTime() else vaultAuth("Change BLACKGATE lock system timing") { s.vaultActivateSec = VaultTiming.clampActivate(k.toInt()) }
        }
        chips(auto, "Warning Countdown", VaultTiming.WARNING_CHOICES.map { it.toString() to "${it} s" }, s.vaultWarningSec.toString()) { k ->
            vaultAuth("Change BLACKGATE lock system warning") { s.vaultWarningSec = VaultTiming.clampWarning(k.toInt()) }
        }
        info(auto, "Total time until lock: ${VaultTiming.format(s.vaultActivateSec + s.vaultWarningSec)} of no touches on the Home Screen. " +
            "The warning shows a countdown with Keep Unlocked. Leaving the Home Screen cancels it; coming back starts fresh. " +
            "Every real phone lock (including the power button) also seals the Vault.")

        // AUTHENTICATION — layer 2 (the Vault's own code) and layer 1 (Android's lock, status only)
        val auth = section("AUTHENTICATION")
        info(auth, "Vault code: " + when (rs) {
            VaultRecordState.OK -> "${rec?.kind?.label ?: "Set"} (separate from your phone's lock)"
            VaultRecordState.NONE -> "Not set"
            VaultRecordState.DAMAGED -> "Unavailable (damaged)"
        })
        if (rs == VaultRecordState.OK) {
            button(auth, "Change Vault Code…", 0xFF0A84FF.toInt()) {
                VaultDialogs.check(this, "Enter your current Vault code") { ok ->
                    if (!ok) { toast("Not changed"); return@check }
                    VaultDialogs.setup(this) { changed ->
                        if (changed) { toast("Vault code changed. Enter the new code to continue."); VaultGate.blockIfRequired(this) } else rebuild()
                    }
                }
            }
            button(auth, "New Recovery Code…", 0xFF0A84FF.toInt()) {
                VaultDialogs.check(this, "Enter your Vault code") { ok ->
                    if (!ok) { toast("Not changed"); return@check }
                    VaultGate.newRecoveryCode(this) { code -> if (code != null) vaultShowCode(code) else toast("Couldn't make a new code. Nothing was changed.") }
                }
            }
        } else if (rs == VaultRecordState.NONE) {
            button(auth, "Set Up Vault Code…", 0xFF0A84FF.toInt()) { VaultDialogs.setup(this) { rebuild() } }
        }
        info(auth, "Your Vault code is checked only by BLACKGATE LUNCHER. Android's screen lock can't be read or compared by apps, " +
            "so pick something different. The recovery code you saved at setup is the way back in if you forget it.")
        if (rs == VaultRecordState.OK) {
            if (Build.VERSION.SDK_INT >= 28 && VaultGate.bioSupported(this)) {
                toggle(auth, "Unlock Vault with Biometrics", "Optional. Strong biometrics only, tied to a hardware key. " +
                    "Adding a new fingerprint or face to the phone switches this off until you turn it on again with your Vault code.",
                    VaultGate.bioEnabled(this)) { on ->
                    VaultDialogs.check(this, if (on) "Enter your Vault code to allow biometrics" else "Enter your Vault code") { ok ->
                        if (!ok) { toast("Not changed"); rebuild(); return@check }
                        if (on) VaultGate.bioEnable(this) { done, why -> toast(if (done) "Biometrics can now unlock the Vault" else "Biometrics not turned on: ${why ?: "cancelled"}"); rebuild() }
                        else { VaultGate.bioDisable(this); rebuild() }
                    }
                }
            } else info(auth, "Biometrics for the Vault: not available (needs a strong biometric set up on Android 9 or later). Use your Vault code.")
            if (VaultGate.bioInvalidated) info(auth, "Biometrics were switched off because the phone's biometrics changed. Turn them on again with your Vault code.")
        }
        info(auth, "Phone screen lock (layer 1): ${if (ready.deviceSecure) "Set" else "Not set"} · Biometrics enrolled on the phone: ${VaultSystem.biometricStatus(this)}")
        button(auth, if (ready.deviceSecure) "Phone Screen Lock Settings…" else "Set Up Phone Screen Lock…", 0xFF0A84FF.toInt()) {
            VaultSystem.openScreenLockSetup(this, REQ_VAULT_LOCKSET)
        }

        // PRIVACY & SUPPORT
        val priv = section("PRIVACY & SUPPORT")
        toggle(priv, "Hide Private Previews", "While locked, the floating island and launcher previews stay off the lock screen.",
            s.vaultHidePreviews) { on -> vaultAuth("Change BLACKGATE lock system privacy") { s.vaultHidePreviews = on } }
        info(priv, "Lock capability: ${if (ready.lockAuthorized) "Allowed (device admin: lock the screen only)" else "Not allowed"}" +
            "\nPhone screen lock: ${if (ready.deviceSecure) "Set" else "Not set"}" +
            "\nVault code: ${if (rs == VaultRecordState.OK) "Set" else "Not set"} · Failed tries: ${VaultGate.failures(this)}" +
            "\nEmergency access: System (Android's lock screen keeps Emergency call)" +
            "\nScope: protects BLACKGATE LUNCHER (Home, widgets, Settings, search, StandBy, island controls) — not other apps, " +
            "notifications or Android's own controls.")
        if (ready.lockAuthorized) button(priv, "Remove Lock Permission", 0xFFFF453A.toInt()) {
            vaultAuth("Remove BLACKGATE lock system lock permission") { VaultSystem.removeLockPermission(this) }
        } else button(priv, "Allow Locking the Screen…", 0xFF0A84FF.toInt()) { VaultSystem.requestLockPermission(this, REQ_VAULT_ADMIN) }
        toggle(priv, "Lock Again If Left Sealed", "If anyone leaves the Vault code screen without the code (another app, the " +
            "notification shade, unpinning…), after 2 seconds the Vault screen comes back and the phone locks again. " +
            "Never during a phone call, and never while you're typing on the Vault screen.", s.vaultEnforce) { on ->
            vaultAuth("Change BLACKGATE lock system enforcement") { s.vaultEnforce = on }
        }
        toggle(priv, "Pin While Sealed", "Shows \"Pin this screen\" on the Vault code screen. Pinned, swipe up, Recents and " +
            "the notification shade are blocked until the right Vault code. Android always keeps its own escape " +
            "(hold Back + Recents, or swipe up and hold) — turn on \"Ask for PIN before unpinning\" in Android's App pinning " +
            "settings so that escape goes to the phone's lock screen.", s.vaultPinGate) { on ->
            vaultAuth("Change BLACKGATE lock system pinning") { s.vaultPinGate = on }
        }
        toggle(priv, "Ask To Pin Automatically", "Off: pinning only happens when you tap \"Pin this screen\". On: the launcher " +
            "asks once each time the Vault seals. Android shows its own \"Pin app?\" every time an app pins itself — apps " +
            "can't skip it — so this is off by default. Lock Again If Left Sealed still protects either way.", s.vaultPinAuto) { on ->
            vaultAuth("Change BLACKGATE lock system pinning") { s.vaultPinAuto = on }
        }
        button(priv, "Android App Pinning Settings…", 0xFF0A84FF.toInt()) {
            runCatching { startActivity(Intent(android.provider.Settings.ACTION_SECURITY_SETTINGS)) }
        }
        if (rs == VaultRecordState.OK) button(priv, "Test Vault Code", 0xFF0A84FF.toInt()) { VaultDialogs.test(this) }
        button(priv, "Lock Now", 0xFFFF9F0A.toInt()) {
            android.app.AlertDialog.Builder(this, R.style.Theme_Luncher_Dialog)
                .setTitle("Lock the phone now?")
                .setMessage("Android locks the screen right away. After you unlock the phone, BLACKGATE LUNCHER asks for your Vault code.")
                .setPositiveButton("Lock Now") { _, _ -> vaultLockNow() }
                .setNegativeButton("Cancel", null).show()
        }
        info(priv, "Forgot both the Vault code and the recovery code? Android Settings › Apps › BLACKGATE LUNCHER › Storage › Clear storage " +
            "resets the Vault (and the launcher's own settings). The Vault never unseals itself.")

        // APPEARANCE (trailing space keeps this title distinct from the main Appearance page's section)
        val look = section("APPEARANCE ")
        segment(look, "Orb Style", listOf("clip" to "Real Clip", "glass" to "Glass Swirl", "numerals" to "Numerals", "off" to "Off"), s.vaultOrbStyle) {
            s.vaultOrbStyle = it; rebuild()
        }
        info(look, "Real Clip plays your glass-orb video, silent and looping. Glass Swirl draws it live. Off hides the orb.")
        toggle(look, "Orb Animation", "The orb moves: the glass swirl sways inside its sphere, or the numeric orb turns. " +
            "Off (or Android's Remove animations): a still orb.",
            s.vaultOrbAnim) { s.vaultOrbAnim = it; rebuild() }
        toggle(look, "Opening Animation", "After a correct Vault code the orb spins up, glows and dissolves into your Home screen. " +
            "Real Clip and Glass Swirl styles. It starts only after the Vault has opened and never delays or changes the check.",
            s.vaultFinale) { s.vaultFinale = it }
        toggle(look, "Haptics", "A light tap when the warning appears, on a wrong code and when the Vault opens.",
            s.vaultHaptics) { s.vaultHaptics = it }
    }

    private fun vaultLockNow() {
        // A durable Vault challenge first (so the gate holds even if Android refuses), then Android's lock.
        if (s.vaultEnabled) VaultGate.arm(this)
        val err = VaultSystem.lockNow(this)
        toast(if (err == null) "BLACKGATE lock system asked Android to lock" else "Couldn't lock the phone: $err" +
            if (s.vaultEnabled && VaultGate.enrolled(this)) ". The Vault code is still required." else "")
        if (s.vaultEnabled) VaultGate.blockIfRequired(this)
    }

    /** Custom inactivity time: 30 s, then 1–120 minutes. */
    private fun vaultCustomTime() {
        val steps = VaultTiming.CUSTOM_STEPS
        var idx = steps.indexOfFirst { it >= s.vaultActivateSec }.let { if (it < 0) steps.lastIndex else it }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(22), dp(12), dp(22), dp(4)) }
        val label = TextView(this).apply { setTextColor(Color.WHITE); textSize = 22f; gravity = Gravity.CENTER; text = VaultTiming.format(steps[idx]) }
        col.addView(label)
        col.addView(SeekBar(this).apply {
            max = steps.lastIndex; progress = idx
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar, p: Int, u: Boolean) { idx = p; label.text = VaultTiming.format(steps[p]) }
                override fun onStartTrackingTouch(sb: SeekBar) {}
                override fun onStopTrackingTouch(sb: SeekBar) {}
            })
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(12) })
        android.app.AlertDialog.Builder(this, R.style.Theme_Luncher_Dialog)
            .setTitle("Activate After").setView(col)
            .setPositiveButton("Set") { _, _ -> vaultAuth("Change BLACKGATE lock system timing") { s.vaultActivateSec = VaultTiming.clampActivate(steps[idx]) } }
            .setNegativeButton("Cancel") { _, _ -> rebuild() }.show()
    }

    private fun section(title: String): LinearLayout {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = cardBg()
        }
        // Sections that belong to another page are built but never shown.
        val cat = categories.firstOrNull { it.id == page } ?: return card
        if (title !in cat.sections) return card
        list.addView(TextView(this).apply {
            text = title
            setTextColor(if (holo) Holo.alpha(hc, 0xCC) else 0xFF8E8E93.toInt())
            textSize = 13f
            if (holo) { typeface = Typeface.create("monospace", Typeface.NORMAL); letterSpacing = 0.16f }
            setPadding(dp(18), dp(20), 0, dp(8))
        })
        list.addView(card, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        return card
    }

    private fun addRow(card: LinearLayout, v: View, pad: Boolean = false) {
        if (card.childCount > 0) {
            card.addView(View(this).apply { setBackgroundColor(sepColor()) },
                LinearLayout.LayoutParams(MATCH_PARENT, maxOf(1, dp(0.5f))).apply { marginStart = dp(16) })
        }
        if (pad) {
            val wrap = FrameLayout(this).apply { setPadding(dp(12), dp(12), dp(12), dp(12)) }
            wrap.addView(v, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            card.addView(wrap, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        } else {
            card.addView(v, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        }
    }

    private fun title(text: String) = TextView(this).apply {
        this.text = text
        setTextColor(Color.WHITE)
        textSize = 17f
    }

    private fun subtitle(text: String) = TextView(this).apply {
        this.text = text
        setTextColor(0xFF8E8E93.toInt())
        textSize = 13f
    }

    private fun toggle(card: LinearLayout, label: String, sub: String?, value: Boolean, onChange: (Boolean) -> Unit) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(11), dp(12), dp(11))
            minimumHeight = dp(48)
        }
        val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(title(label))
        if (sub != null) texts.addView(subtitle(sub))
        row.addView(texts, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        val sw = Switch(this).apply {
            isChecked = value
            thumbTintList = ColorStateList.valueOf(Color.WHITE)
            trackTintList = ColorStateList(
                arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                intArrayOf(if (holo) hc else 0xFF30D158.toInt(), if (holo) Holo.alpha(hc, 0x40) else 0xFF39393D.toInt())
            )
            setOnCheckedChangeListener { _, checked -> onChange(checked) }
        }
        row.addView(sw)
        row.setOnClickListener { sw.toggle() }
        addRow(card, row)
    }

    /** Scrollable row of choices (for lists too long for a segmented control). */
    private fun chips(card: LinearLayout, label: String, options: List<Pair<String, String>>, selected: String,
                      dot: ((String) -> Int?)? = null, onChange: (String) -> Unit) {
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(11), dp(16), dp(12)) }
        col.addView(title(label))
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        var current = selected
        val cells = ArrayList<TextView>()
        fun paint() = options.forEachIndexed { i, (k, _) ->
            val on = k == current
            cells[i].background = GradientDrawable().apply {
                cornerRadius = dp(16).toFloat(); setColor(if (on) 0xFF636366.toInt() else 0xFF2C2C2E.toInt())
                if (on) setStroke(maxOf(1, dp(2)), 0xFF0A84FF.toInt())
            }
        }
        for ((k, name) in options) {
            val tv = TextView(this).apply {
                text = name; setTextColor(Color.WHITE); textSize = 13f; gravity = Gravity.CENTER
                setPadding(dp(14), dp(8), dp(14), dp(8))
                dot?.invoke(k)?.let { c ->
                    setCompoundDrawablesRelativeWithIntrinsicBounds(GradientDrawable().apply {
                        shape = GradientDrawable.OVAL; setColor(c); setSize(dp(12), dp(12)) }, null, null, null)
                    compoundDrawablePadding = dp(7)
                }
                setOnClickListener { if (current != k) { current = k; paint(); SoundFX.play(this@SettingsActivity, "tick"); onChange(k) } }
            }
            cells += tv
            row.addView(tv, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginEnd = dp(8) })
        }
        paint()
        col.addView(android.widget.HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(row) },
            LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(8) })
        addRow(card, col)
    }

    private fun segment(
        card: LinearLayout,
        label: String,
        options: List<Pair<String, String>>,
        selected: String,
        onChange: (String) -> Unit
    ) {
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(11), dp(16), dp(12))
        }
        col.addView(title(label))
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(2), dp(2), dp(2), dp(2))
            background = GradientDrawable().apply {
                cornerRadius = dp(9).toFloat()
                setColor(0xFF2C2C2E.toInt())
            }
        }
        var current = selected
        val cells = ArrayList<TextView>()
        fun paint() {
            options.forEachIndexed { i, (key, _) ->
                val on = key == current
                cells[i].background = if (on) GradientDrawable().apply {
                    cornerRadius = dp(7).toFloat()
                    setColor(0xFF636366.toInt())
                } else null
                cells[i].typeface = Typeface.create("sans-serif-medium", if (on) Typeface.BOLD else Typeface.NORMAL)
            }
        }
        for ((key, name) in options) {
            val tv = TextView(this).apply {
                text = name
                setTextColor(Color.WHITE)
                textSize = 13f
                gravity = Gravity.CENTER
                maxLines = 1
                setPadding(dp(2), dp(7), dp(2), dp(7))
                setOnClickListener {
                    if (current != key) {
                        current = key
                        paint()
                        onChange(key)
                    }
                }
            }
            cells += tv
            bar.addView(tv, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        }
        paint()
        col.addView(bar, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(8) })
        addRow(card, col)
    }

    private fun slider(
        card: LinearLayout,
        label: String,
        min: Int,
        max: Int,
        value: Int,
        fmt: (Int) -> String,
        live: ((Int) -> Unit)? = null,
        onChange: (Int) -> Unit
    ): (Int) -> Unit {
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(11), dp(16), dp(8))
        }
        val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        head.addView(title(label), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        val valueText = subtitle(fmt(value)).apply { textSize = 15f }
        head.addView(valueText)
        col.addView(head)
        val bar = SeekBar(this).apply {
            this.max = max - min
            progress = value - min
            progressTintList = ColorStateList.valueOf(0xFF0A84FF.toInt())
            thumbTintList = ColorStateList.valueOf(Color.WHITE)
            progressBackgroundTintList = ColorStateList.valueOf(0xFF48484A.toInt())
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar, p: Int, fromUser: Boolean) {
                    valueText.text = fmt(p + min)
                    if (fromUser) live?.invoke(p + min)
                }
                override fun onStartTrackingTouch(sb: SeekBar) {}
                override fun onStopTrackingTouch(sb: SeekBar) = onChange(sb.progress + min)
            })
        }
        col.addView(bar, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(6) })
        addRow(card, col)
        // Lets the caller move the slider from elsewhere (e.g. after dragging in the phone preview).
        return { v -> bar.progress = (v - min).coerceIn(0, max - min) }
    }

    private fun swatches(card: LinearLayout, label: String, selected: Int, wheelTitle: String = label,
                         wheelReset: Int = Settings.TINTS.first(), island: Boolean = false, onChange: (Int) -> Unit) {
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(11), dp(16), dp(14))
        }
        col.addView(title(label))
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        var current = selected
        val dots = ArrayList<View>()
        var afterPaint: () -> Unit = {}
        fun paint() {
            afterPaint()
            Settings.TINTS.forEachIndexed { i, c ->
                dots[i].background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(c)
                    if (c == current) setStroke(dp(3), 0xFF0A84FF.toInt())
                    else setStroke(maxOf(1, dp(1)), 0x33FFFFFF)
                }
                dots[i].scaleX = if (c == current) 1.12f else 1f
                dots[i].scaleY = if (c == current) 1.12f else 1f
            }
        }
        for (c in Settings.TINTS) {
            val slot = FrameLayout(this)
            val v = View(this).apply {
                setOnClickListener {
                    current = c
                    paint()
                    onChange(c)
                }
            }
            slot.addView(v, FrameLayout.LayoutParams(dp(26), dp(26), Gravity.CENTER))
            dots += v
            row.addView(slot, LinearLayout.LayoutParams(0, dp(32), 1f))
        }
        // Colour wheel: any colour, not only the presets. The ring shows the current custom pick.
        val wheelSlot = FrameLayout(this)
        val wheelDot = View(this).apply {
            contentDescription = "$wheelTitle: colour wheel"
            setOnClickListener {
                ColorWheelView.show(this@SettingsActivity, wheelTitle, current, wheelReset, if (island) "Timer" else label, island) { c ->
                    current = c; paint(); onChange(c)
                }
            }
        }
        wheelSlot.addView(wheelDot, FrameLayout.LayoutParams(dp(30), dp(30), Gravity.CENTER))
        row.addView(wheelSlot, LinearLayout.LayoutParams(0, dp(32), 1f))
        fun paintWheel() {
            val hues = IntArray(7) { android.graphics.Color.HSVToColor(floatArrayOf(it * 60f, 0.85f, 1f)) }
            wheelDot.background = android.graphics.drawable.LayerDrawable(arrayOf(
                GradientDrawable().apply { shape = GradientDrawable.OVAL; gradientType = GradientDrawable.SWEEP_GRADIENT; colors = hues },
                GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(if (current in Settings.TINTS) 0 else current)
                    setStroke(if (current in Settings.TINTS) 0 else dp(3), 0xFFFFFFFF.toInt()) })).apply {
                if (current !in Settings.TINTS) setLayerInset(1, dp(5), dp(5), dp(5), dp(5)) }
        }
        afterPaint = { paintWheel() }
        paint()
        col.addView(row, LinearLayout.LayoutParams(MATCH_PARENT, dp(32)).apply { topMargin = dp(10) })
        addRow(card, col)
    }

    private fun button(card: LinearLayout, label: String, color: Int, onClick: () -> Unit) {
        val tv = TextView(this).apply {
            text = label
            setTextColor(color)
            textSize = 17f
            setPadding(dp(16), dp(13), dp(16), dp(13))
            setOnClickListener { onClick() }
        }
        addRow(card, tv)
    }

    private fun info(card: LinearLayout, text: String) {
        addRow(card, subtitle(text).apply { setPadding(dp(16), dp(12), dp(16), dp(12)) })
    }

    // ================================================================ Themes

    private fun buildThemes(card: LinearLayout) {
        ThemeStore.migrate(this)
        val active = ThemeStore.activeId(this)
        val list = ThemeStore.all(this)
        info(card, "A theme keeps how the launcher looks and where things are: wallpaper, icons, glass, island, " +
            "pages, folders, dock and widget places. Reminders, timers, BLACKGATE lock system, Focus, hidden apps and " +
            "permissions are yours and never change when you switch.")
        for (t in list) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(16), dp(11), dp(16), dp(11))
                minimumHeight = dp(48)
                isClickable = true; isFocusable = true
                setOnClickListener { themeActions(t) }
            }
            row.addView(title(t.name + if (t.id == active) "  ✓" else ""))
            row.addView(subtitle(when {
                t.readOnly -> "Recovery snapshot of your setup from when themes arrived · can't be edited"
                t.id == active -> "In use · changes you make are saved here"
                t.base == "black" || t.base == "burgundy" -> "Clean starter · ${t.base.replaceFirstChar { it.uppercase() }}"
                else -> "Theme"
            }))
            row.contentDescription = t.name + if (t.id == active) ", in use" else ""
            addRow(card, row)
        }
        button(card, "New Theme…", 0xFF0A84FF.toInt()) { showNewTheme() }
        button(card, "Duplicate Active Theme", 0xFF0A84FF.toInt()) {
            val c = ThemeStore.duplicateActive(this)
            android.widget.Toast.makeText(this, "Made “${c.name}”. Tap it to use it.", android.widget.Toast.LENGTH_SHORT).show()
            rebuild()
        }
        button(card, "Restore Default…", 0xFFFF9F0A.toInt()) {
            val wallNote = if (ThemeStore.defaultHasWallpaper(this)) "" else
                "\n\nAndroid doesn't let apps read the phone's wallpaper, so your current wallpaper stays as it is."
            android.app.AlertDialog.Builder(this, R.style.Theme_Luncher_Dialog)
                .setTitle("Restore Default?")
                .setMessage("Brings back your pages, folders, widget places, icons, island and look exactly as saved when themes " +
                    "arrived, as a new editable theme “Restored Default”. Your other themes stay. Reminders, timers and " +
                    "BLACKGATE lock system are not affected. The launcher restarts.$wallNote")
                .setPositiveButton("Restore") { _, _ -> applyTheme(ThemeStore.DEFAULT_ID) }
                .setNegativeButton("Cancel", null).show()
        }
    }

    private fun themeActions(t: ThemeStore.Theme) {
        val active = ThemeStore.activeId(this)
        val acts = ArrayList<Pair<String, () -> Unit>>()
        if (t.id != active) acts += (if (t.readOnly) "Restore This" else "Use This Theme") to {
            android.app.AlertDialog.Builder(this, R.style.Theme_Luncher_Dialog)
                .setTitle("Use “${t.name}”?")
                .setMessage("Your current theme is saved first, so you can switch back any time. The launcher restarts.")
                .setPositiveButton("Use") { _, _ -> applyTheme(t.id) }
                .setNegativeButton("Cancel", null).show()
        }
        if (!t.readOnly) acts += "Rename…" to {
            val input = android.widget.EditText(this).apply { setText(t.name); setSelection(text.length); setTextColor(Color.WHITE)
                filters = arrayOf(android.text.InputFilter.LengthFilter(40)); isSingleLine = true }
            android.app.AlertDialog.Builder(this, R.style.Theme_Luncher_Dialog).setTitle("Rename Theme").setView(input)
                .setPositiveButton("Save") { _, _ -> ThemeStore.rename(this, t.id, input.text.toString()); rebuild() }
                .setNegativeButton("Cancel", null).show()
        }
        if (!t.readOnly && t.id != active) acts += "Delete…" to {
            android.app.AlertDialog.Builder(this, R.style.Theme_Luncher_Dialog)
                .setTitle("Delete “${t.name}”?").setMessage("Only this theme is deleted. This can't be undone.")
                .setPositiveButton("Delete") { _, _ -> ThemeStore.delete(this, t.id); rebuild() }
                .setNegativeButton("Cancel", null).show()
        }
        if (acts.isEmpty()) {
            android.widget.Toast.makeText(this, "“${t.name}” is in use. Edits you make are saved to it.", android.widget.Toast.LENGTH_SHORT).show(); return
        }
        android.app.AlertDialog.Builder(this, R.style.Theme_Luncher_Dialog).setTitle(t.name)
            .setItems(acts.map { it.first }.toTypedArray()) { _, i -> acts[i].second() }
            .setNegativeButton("Cancel", null).show()
    }

    private fun applyTheme(id: String) {
        Thread {
            val ok = runCatching { ThemeStore.apply(this, id) }.getOrDefault(false)
            runOnUiThread {
                if (ok) { android.widget.Toast.makeText(this, "Theme applied — restarting the launcher", android.widget.Toast.LENGTH_SHORT).show(); restartLauncher() }
                else android.widget.Toast.makeText(this, "Couldn't switch theme — nothing was changed", android.widget.Toast.LENGTH_LONG).show()
            }
        }.start()
    }

    // New Theme: a preview sheet of the clean starter. Cancel changes nothing.
    private var starterTemplate = "black"
    private var starterImage: android.graphics.Bitmap? = null
    private var starterPreview: android.widget.ImageView? = null
    private var starterNote: TextView? = null

    private fun screenSize(): Pair<Int, Int> {
        val pt = android.graphics.Point()
        @Suppress("DEPRECATION") windowManager.defaultDisplay.getRealSize(pt)
        return minOf(pt.x, pt.y) to maxOf(pt.x, pt.y)
    }

    private fun refreshStarterPreview() {
        val iv = starterPreview ?: return
        val (w, h) = screenSize()
        val user = starterImage
        iv.setImageBitmap(user ?: StarterArt.draw(starterTemplate, w / 4, h / 4))
        starterNote?.text = if (user != null) "Your image" else
            "Original ${starterTemplate.replaceFirstChar { it.uppercase() }} artwork · clean layout · glass icons and dock · island at the top"
    }

    private fun showNewTheme() {
        starterTemplate = "black"; starterImage = null
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(8), dp(20), dp(4)) }
        val iv = android.widget.ImageView(this).apply {
            scaleType = android.widget.ImageView.ScaleType.CENTER_CROP; clipToOutline = true
            outlineProvider = object : android.view.ViewOutlineProvider() {
                override fun getOutline(v: View, o: android.graphics.Outline) { o.setRoundRect(0, 0, v.width, v.height, dp(18).toFloat()) }
            }
            contentDescription = "Preview of the new theme's wallpaper"
        }
        starterPreview = iv
        col.addView(iv, LinearLayout.LayoutParams(dp(150), dp(300)).apply { gravity = Gravity.CENTER_HORIZONTAL })
        val note = subtitle("").apply { gravity = Gravity.CENTER; setPadding(0, dp(8), 0, dp(8)) }
        starterNote = note; col.addView(note)
        val pick = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        fun chip(label: String, fn: () -> Unit) = TextView(this).apply {
            text = label; setTextColor(Color.WHITE); textSize = 15f; gravity = Gravity.CENTER; minHeight = dp(48)
            setPadding(dp(14), 0, dp(14), 0)
            background = GradientDrawable().apply { cornerRadius = dp(24).toFloat(); setColor(0xFF2C2C2E.toInt()) }
            setOnClickListener { fn() }
        }
        for ((id, label) in ThemeStore.starters) pick.addView(chip(label) { starterTemplate = id; starterImage = null; refreshStarterPreview() },
            LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { setMargins(dp(4), 0, dp(4), 0) })
        pick.addView(chip("My Image…") {
            val i = if (android.os.Build.VERSION.SDK_INT >= 33) Intent(android.provider.MediaStore.ACTION_PICK_IMAGES)
                else Intent(Intent.ACTION_GET_CONTENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE)
            runCatching { startActivityForResult(i, REQ_THEME_IMG) }
        }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { setMargins(dp(4), 0, dp(4), 0) })
        col.addView(pick)
        val name = android.widget.EditText(this).apply { hint = "Theme name"; setText("New Theme"); setTextColor(Color.WHITE)
            setHintTextColor(0xFF8E8E93.toInt()); isSingleLine = true; filters = arrayOf(android.text.InputFilter.LengthFilter(40)) }
        col.addView(name, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(8) })
        col.addView(subtitle("Starts from a clean layout — your current pages stay safe in your current theme. " +
            "Use Duplicate Active Theme instead to copy what you have now.").apply { setPadding(0, dp(8), 0, 0) })
        refreshStarterPreview()
        android.app.AlertDialog.Builder(this, R.style.Theme_Luncher_Dialog).setTitle("New Theme")
            .setView(android.widget.ScrollView(this).apply { addView(col) })
            .setPositiveButton("Create & Use") { _, _ -> createStarter(name.text.toString().trim().ifBlank { "New Theme" }) }
            .setNeutralButton("Create") { _, _ -> createStarter(name.text.toString().trim().ifBlank { "New Theme" }, use = false) }
            .setNegativeButton("Cancel") { _, _ -> starterImage = null }
            .setOnDismissListener { starterPreview = null; starterNote = null }
            .show()
    }

    private fun createStarter(name: String, use: Boolean = true) {
        val template = starterTemplate; val user = starterImage
        val (w, h) = screenSize()
        Thread {
            val ok = runCatching {
                val bmp = user ?: StarterArt.draw(template, w, h)
                val file = ThemeStore.storeWallpaper(this, bmp, "starter")
                val t = ThemeStore.createStarter(this, if (user != null) "image" else template, file, name)
                java.io.File(ThemeStore.mediaDir(this), file).delete()   // the theme keeps its own copy
                if (use) ThemeStore.apply(this, t.id) else true
            }.getOrDefault(false)
            runOnUiThread {
                starterImage = null
                if (!ok) { android.widget.Toast.makeText(this, "Couldn't create the theme — nothing was changed", android.widget.Toast.LENGTH_LONG).show(); return@runOnUiThread }
                if (use) restartLauncher() else rebuild()
            }
        }.start()
    }

    private fun onThemeImage(uri: android.net.Uri) {
        Thread {
            val bmp = runCatching {
                val (w, h) = screenSize()
                val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                contentResolver.openInputStream(uri)?.use { android.graphics.BitmapFactory.decodeStream(it, null, o) }
                var sample = 1
                while (o.outWidth / (sample * 2) >= w && o.outHeight / (sample * 2) >= h) sample *= 2
                contentResolver.openInputStream(uri)?.use {
                    android.graphics.BitmapFactory.decodeStream(it, null, android.graphics.BitmapFactory.Options().apply { inSampleSize = sample })
                }
            }.getOrNull()
            runOnUiThread {
                if (bmp == null) { android.widget.Toast.makeText(this, "Couldn't open that image", android.widget.Toast.LENGTH_SHORT).show(); return@runOnUiThread }
                starterImage = bmp; refreshStarterPreview()
            }
        }.start()
    }

    // ================================================================ ODIN'S VAULT › Realms (owner only)

    private fun lockAndSwitch() {
        if (!s.vaultEnabled || !VaultGate.enrolled(this)) { toast("BLACKGATE lock system is off"); return }
        VaultGate.arm(this)
        startActivity(Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        finish()
    }

    /** Every realm-management action needs a fresh Primary Vault code (Cancel or wrong code: nothing changes). */
    private fun ownerAuth(title: String, apply: () -> Unit) {
        if (!RealmStore.primaryActive(this) || !VaultGate.enrolled(this)) { toast("Only Primary can manage realms"); return }
        VaultDialogs.check(this, title) { ok -> if (ok && VaultGate.ownerSession()) apply() else { toast("Not changed"); rebuild() } }
    }

    private fun dot(color: Int) = View(this).apply {
        background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(color) }
    }

    private fun buildRealms(card: LinearLayout) {
        val rec = VaultGate.record(this)
        if (rec == null) { info(card, "Set up your Vault code first. Realms open with their own codes at the same Vault screen."); return }
        val realms = RealmStore.list(this)
        info(card, "One Vault screen, separate Home Screens. The code you type decides which realm opens — there's no " +
            "chooser and no hint. Each realm has its own wallpaper, icons, layout, hidden apps and Simple Mode settings. " +
            "Only Primary can manage realms or change BLACKGATE lock system.")
        fun realmRow(name: String, sub: String, color: Int, onClick: (() -> Unit)?) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(16), dp(11), dp(16), dp(11)); minimumHeight = dp(52)
                if (onClick != null) { isClickable = true; isFocusable = true; setOnClickListener { onClick() } }
                contentDescription = "$name, $sub"
            }
            row.addView(dot(color), LinearLayout.LayoutParams(dp(14), dp(14)))
            val t = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14), 0, 0, 0) }
            t.addView(title(name)); t.addView(subtitle(sub))
            row.addView(t, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            if (onClick != null) row.addView(ImageView(this).apply { setImageResource(R.drawable.ic_set_chevron); setColorFilter(chevColor()); rotation = 180f },
                LinearLayout.LayoutParams(dp(14), dp(14)))
            addRow(card, row)
        }
        realmRow("Primary", "Active · your original Home Screen · owner" +
            if (RealmStore.primaryHasWallpaper(this)) "" else " · no saved wallpaper", Realms.palette("brown").color, null)
        for (r in realms) {
            val sub = when {
                RealmStore.needsNewCode(this, r.id) -> "Needs a new code (the Vault code type changed)"
                !r.enabled -> "Off · its code doesn't open anything"
                else -> "On · opens with its own code"
            }
            realmRow(r.name, sub, r.color) { realmActions(r) }
        }
        for (r in realms) button(card, "Delete ${r.name}…", 0xFFFF453A.toInt()) { confirmDeleteRealm(r) }
        if (realms.size < Realms.MAX - 1) button(card, "Add Realm…", 0xFF0A84FF.toInt()) {
            ownerAuth("Add a realm") { showCreateRealm(rec.kind) }
        }
        button(card, if (RealmStore.primaryHasWallpaper(this)) "Primary Wallpaper…" else "Save Primary Wallpaper…", 0xFF0A84FF.toInt()) {
            ownerAuth("Choose Primary's wallpaper") {
                val i = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*")
                runCatching { startActivityForResult(i, REQ_REALM_WALL) }
            }
        }
        if (realms.isNotEmpty()) button(card, "Lock / Switch Now", 0xFF0A84FF.toInt()) { lockAndSwitch() }
        info(card, "Recovery: your recovery code always opens Primary. If a realm's code is forgotten, Primary can give it " +
            "a new one here and the realm keeps its layout. Deleting a realm deletes only its Home Screen setup — apps are " +
            "never uninstalled and Primary isn't touched.\n\nAndroid doesn't let apps read the current wallpaper, so save " +
            "Primary's wallpaper here to get it back when you return to Primary.\n\nLimits: realms are launcher profiles, " +
            "not Android users. Other apps, notifications, Android Settings, files and media are the same in every realm.")
    }

    private fun showCreateRealm(kind: VaultSecretKind) {
        val taken = RealmStore.list(this).map { it.template }
        val (sugName, sugPal) = Realms.suggestion(taken)
        var pal = sugPal
        var start = Realms.Start.LAYOUT
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(8), dp(20), 0) }
        val name = android.widget.EditText(this).apply { setText(sugName); setSelection(text.length); setTextColor(Color.WHITE)
            isSingleLine = true; filters = arrayOf(android.text.InputFilter.LengthFilter(24)); hint = "Realm name" }
        col.addView(name)
        col.addView(subtitle("Colour").apply { setPadding(0, dp(12), 0, dp(6)) })
        val chips = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun paintChips() {
            for (i in 0 until chips.childCount) {
                val c = chips.getChildAt(i); val p = Realms.palettes[i]
                (c.background as GradientDrawable).setStroke(dp(if (p.id == pal) 3 else 1), if (p.id == pal) Color.WHITE else 0x55FFFFFF)
            }
        }
        for (p in Realms.palettes) chips.addView(View(this).apply {
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(p.color) }
            contentDescription = p.label
            setOnClickListener { pal = p.id; paintChips() }
        }, LinearLayout.LayoutParams(dp(44), dp(44)).apply { marginEnd = dp(12) })
        paintChips()
        col.addView(chips)
        col.addView(subtitle("Start from").apply { setPadding(0, dp(12), 0, dp(6)) })
        val rg = android.widget.RadioGroup(this)
        fun radio(t: String) = android.widget.RadioButton(this).apply { text = t; setTextColor(Color.WHITE); id = View.generateViewId() }
        val same = radio("Same layout as Primary — pages, apps, folders, widgets, dock and wallpaper (recommended)")
        val cp = radio("Primary's look only (no apps, widgets or notes)")
        val blank = radio("Blank Home Screen (Simple Mode)")
        rg.addView(same); rg.addView(cp); rg.addView(blank); rg.check(same.id)
        rg.setOnCheckedChangeListener { _, id ->
            start = when (id) { cp.id -> Realms.Start.LOOK; blank.id -> Realms.Start.BLANK; else -> Realms.Start.LAYOUT }
        }
        col.addView(rg)
        android.app.AlertDialog.Builder(this, R.style.Theme_Luncher_Dialog)
            .setTitle("New Realm").setView(col)
            .setPositiveButton("Next") { _, _ ->
                val n = name.text.toString().trim()
                Realms.validName(n)?.let { toast(it); return@setPositiveButton }
                VaultDialogs.newRealmCode(this, kind, n) { bytes ->
                    if (bytes == null) { toast("No realm was added"); return@newRealmCode }
                    toast("Securing “$n”…")
                    val (w, h) = screenSize()
                    RealmStore.create(this, n, pal, start, kind, bytes, w, h) { err ->
                        if (err != null) toast(err) else toast("“$n” is ready. Lock and enter its code to open and arrange it.")
                        rebuild()
                    }
                }
            }
            .setNegativeButton("Cancel", null).show()
    }

    private fun realmActions(r: Realms.Realm) {
        val rec = VaultGate.record(this) ?: return
        val acts = ArrayList<Pair<String, () -> Unit>>()
        acts += "Rename…" to {
            val input = android.widget.EditText(this).apply { setText(r.name); setSelection(text.length); setTextColor(Color.WHITE)
                filters = arrayOf(android.text.InputFilter.LengthFilter(24)); isSingleLine = true }
            android.app.AlertDialog.Builder(this, R.style.Theme_Luncher_Dialog).setTitle("Rename Realm").setView(input)
                .setPositiveButton("Save") { _, _ ->
                    val n = input.text.toString()
                    Realms.validName(n)?.let { toast(it); return@setPositiveButton }
                    ownerAuth("Rename ${r.name}") { RealmStore.update(this, r.id, name = n); rebuild() }
                }.setNegativeButton("Cancel", null).show()
        }
        acts += "Colour…" to {
            android.app.AlertDialog.Builder(this, R.style.Theme_Luncher_Dialog).setTitle("Colour")
                .setItems(Realms.palettes.map { it.label }.toTypedArray()) { _, i ->
                    ownerAuth("Change ${r.name}") { RealmStore.update(this, r.id, color = Realms.palettes[i].color); rebuild() }
                }.setNegativeButton("Cancel", null).show()
        }
        acts += "Change Code…" to {
            ownerAuth("Change ${r.name}'s code") {
                VaultDialogs.newRealmCode(this, rec.kind, r.name) { bytes ->
                    if (bytes == null) { toast("Not changed"); return@newRealmCode }
                    toast("Securing…")
                    RealmStore.setCode(this, r.id, rec.kind, bytes) { err -> toast(err ?: "New code saved for “${r.name}”"); rebuild() }
                }
            }
        }
        acts += (if (r.enabled) "Turn Off" else "Turn On") to {
            ownerAuth(if (r.enabled) "Turn off ${r.name}" else "Turn on ${r.name}") { RealmStore.update(this, r.id, enabled = !r.enabled); rebuild() }
        }
        acts += "Use Primary's Layout…" to {
            android.app.AlertDialog.Builder(this, R.style.Theme_Luncher_Dialog)
                .setTitle("Give “${r.name}” Primary's layout?")
                .setMessage("${r.name}'s Home Screen is replaced with Primary's current pages, apps, folders, widgets, dock, icons " +
                    "and Island (and Primary's saved wallpaper, if any). Its code, name and colour stay. Primary isn't changed.")
                .setPositiveButton("Use Primary's Layout") { _, _ ->
                    ownerAuth("Change ${r.name}") {
                        toast(if (RealmStore.copyPrimaryLayout(this, r.id)) "“${r.name}” now has Primary's layout" else "Couldn't copy. Nothing was changed.")
                        rebuild()
                    }
                }.setNegativeButton("Cancel", null).show()
        }
        acts += "Delete Realm…" to { confirmDeleteRealm(r) }
        android.app.AlertDialog.Builder(this, R.style.Theme_Luncher_Dialog).setTitle(r.name)
            .setMessage("To arrange ${r.name}'s Home Screen, lock and enter its code.")
            .setItems(acts.map { it.first }.toTypedArray()) { _, i -> acts[i].second() }
            .setNegativeButton("Cancel", null).show()
    }

    private fun confirmDeleteRealm(r: Realms.Realm) {
        android.app.AlertDialog.Builder(this, R.style.Theme_Luncher_Dialog)
            .setTitle("Delete “${r.name}”?")
            .setMessage("Deletes ${r.name}'s code, layout, wallpaper and themes. Apps are not uninstalled and Primary isn't " +
                "changed. This can't be undone.")
            .setPositiveButton("Delete ${r.name}") { _, _ ->
                ownerAuth("Delete ${r.name}") {
                    toast(if (RealmStore.remove(this, r.id)) "“${r.name}” deleted" else "Couldn't delete. Nothing was changed."); rebuild()
                }
            }.setNegativeButton("Cancel", null).show()
    }

    private fun onPrimaryWallpaper(uri: android.net.Uri) {
        Thread {
            val bmp = runCatching {
                val (w, h) = screenSize()
                val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                contentResolver.openInputStream(uri)?.use { android.graphics.BitmapFactory.decodeStream(it, null, o) }
                var sample = 1
                while (o.outWidth / (sample * 2) >= w && o.outHeight / (sample * 2) >= h) sample *= 2
                contentResolver.openInputStream(uri)?.use {
                    android.graphics.BitmapFactory.decodeStream(it, null, android.graphics.BitmapFactory.Options().apply { inSampleSize = sample })
                }
            }.getOrNull()
            val ok = bmp != null && VaultGate.ownerSession() && RealmStore.setPrimaryWallpaper(this, bmp)
            runOnUiThread { toast(if (ok) "Primary's wallpaper saved" else "Couldn't use that image"); rebuild() }
        }.start()
    }

    // ================================================================ permission checks

    private fun hasNotificationAccess(): Boolean =
        NotificationManagerCompat.getEnabledListenerPackages(this).contains(packageName)

    private fun hasUsageAccess(): Boolean = usageAccessGranted(this)

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).roundToInt()
    private fun dp(v: Float): Int = (v * resources.displayMetrics.density).roundToInt()

    companion object {
        /** True while Settings is on screen (the floating island stays away then). */
        @Volatile var visible = false
        const val REQ_WALLPAPER = 5100
        const val REQ_RINGTONE = 5101
        const val REQ_EXPORT = 5102
        const val REQ_MIC = 5104
        const val REQ_SETUP = 5105
        const val REQ_IMPORT = 5103
        const val REQ_THEME_IMG = 5140
        const val REQ_REALM_WALL = 5141
        const val REQ_BRAIN = 5121
        const val REQ_VAULT_ADMIN = 5130
        const val REQ_VAULT_LOCKSET = 5131
        const val REQ_VAULT_BIO = 5132
        const val REQ_VAULT_AUTH = 5133

        fun usageAccessGranted(act: Activity): Boolean = runCatching {
            val ops = act.getSystemService(AppOpsManager::class.java)
            val mode = if (Build.VERSION.SDK_INT >= 29) {
                ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), act.packageName)
            } else {
                @Suppress("DEPRECATION")
                ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), act.packageName)
            }
            mode == AppOpsManager.MODE_ALLOWED
        }.getOrDefault(false)
    }
}
