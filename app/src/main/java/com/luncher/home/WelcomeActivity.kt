package com.luncher.home

import android.animation.ValueAnimator
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.luncher.home.SupportFlow.Step
import kotlin.math.cos
import kotlin.math.sin

/**
 * BLACKGATE LUNCHER first run: a 1.6 s shield intro (Skip any time), then John's optional Support screen
 * with two choices — "Maybe next time 😞" (quiet fade and lift) or "I will donate! 😁" (a small silver
 * particle bloom, Thank you!, then the payment QR when John's original QR is bundled). Both lead Home.
 * A tap on donate only records the choice; any payment happens separately in the payment app.
 * Also reachable from Settings › About (Support BLACKGATE / Replay Intro).
 */
class WelcomeActivity : Activity() {
    private lateinit var root: FrameLayout
    private var step = Step.INTRO
    private var fromSettings = false
    private var introAnim: ValueAnimator? = null
    private val ease = PathInterpolator(0.25f, 0.1f, 0.25f, 1f)
    private val scale: Float by lazy {
        val sys = if (ValueAnimator.areAnimatorsEnabled()) 1f else 0f
        Settings(this).animScale * sys
    }
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun ms(v: Long) = (v * scale).toLong()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // BLACKGATE lock system: no launcher screen opens while the independent gate is required.
        if (VaultGate.blockIfRequired(this)) return
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = 0xFF0B0B0D.toInt()
        fromSettings = intent.getBooleanExtra(EXTRA_SUPPORT, false)
        root = FrameLayout(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0xFF16171A.toInt(), 0xFF0B0B0D.toInt()))
        }
        setContentView(root)
        val saved = savedInstanceState?.getString(KEY_STEP)?.let { runCatching { Step.valueOf(it) }.getOrNull() }
        step = saved ?: if (fromSettings) Step.SUPPORT else Step.INTRO
        // Restored mid-intro (rotation): don't replay it, carry on to Support.
        if (saved == Step.INTRO) step = Step.SUPPORT
        render(animate = saved == null)
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putString(KEY_STEP, step.name)
    }

    override fun onDestroy() { introAnim?.cancel(); super.onDestroy() }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        val next = SupportFlow.back(step)
        if (next == Step.SUPPORT) { step = next; render(animate = true) } else leave(complete = !fromSettings)
    }

    private fun go(next: Step) {
        if (next == step) return   // repeat tap during a transition: ignored
        step = next
        if (step == Step.HOME) leave(complete = true) else render(animate = true)
    }

    private fun leave(complete: Boolean) {
        introAnim?.cancel()
        if (complete) markDone(this)
        if (!fromSettings) startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
        finish()
        overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
    }

    private fun render(animate: Boolean) {
        introAnim?.cancel()
        root.removeAllViews()
        when (step) {
            Step.INTRO -> intro()
            Step.SUPPORT -> support(animate)
            Step.DECLINED -> declined(animate)
            Step.DONATED -> donated(animate)
            Step.HOME -> leave(true)
        }
    }

    // ------------------------------------------------------------------ intro

    private fun intro() {
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER }
        val shield = ShieldView(this)
        col.addView(shield, LinearLayout.LayoutParams(dp(132), dp(158)))
        val word = TextView(this).apply {
            text = Brand.APP; setTextColor(0xFFF2F2F4.toInt()); textSize = 18f; letterSpacing = 0.18f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD); gravity = Gravity.CENTER
        }
        col.addView(word, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(26) })
        root.addView(col, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        root.addView(TextView(this).apply {
            text = "Skip"; setTextColor(0xCCFFFFFF.toInt()); textSize = 15f; gravity = Gravity.CENTER
            minWidth = dp(64); minHeight = dp(48); contentDescription = "Skip intro"
            setOnClickListener { go(SupportFlow.skipIntro(step)) }
        }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(48), Gravity.TOP or Gravity.END).apply { topMargin = dp(36); marginEnd = dp(12) })
        root.announceForAccessibility(Brand.APP)
        val d = resources.displayMetrics.density
        fun pose(t: Float) {
            val p = SupportFlow.introPose(t)
            shield.alpha = p[0]; shield.scaleX = p[1]; shield.scaleY = p[1]; shield.sweep = p[4]
            word.alpha = p[2]; word.translationY = p[3] * d
        }
        if (scale == 0f) { pose(SupportFlow.INTRO_MS.toFloat()); root.postDelayed({ if (step == Step.INTRO) go(Step.SUPPORT) }, 600); return }
        pose(0f)
        introAnim = ValueAnimator.ofFloat(0f, SupportFlow.INTRO_MS.toFloat()).apply {
            duration = SupportFlow.INTRO_MS   // the storyboard's own clock (not scaled; Skip is always there)
            interpolator = null
            addUpdateListener { pose(it.animatedValue as Float) }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                var cancelled = false
                override fun onAnimationCancel(a: android.animation.Animator) { cancelled = true }
                override fun onAnimationEnd(a: android.animation.Animator) {
                    if (cancelled || step != Step.INTRO) return
                    // Continuous handoff: everything fades and lifts slightly, then Support appears.
                    col.animate().alpha(0f).translationY(-dp(12).toFloat()).setDuration(220).setInterpolator(ease)
                        .withEndAction { if (step == Step.INTRO) go(SupportFlow.introDone(step)) }.start()
                }
            })
            start()
        }
    }

    // ------------------------------------------------------------------ support

    private fun page(): Pair<ScrollView, LinearLayout> {
        val scroll = ScrollView(this).apply { isFillViewport = true; isVerticalScrollBarEnabled = false }
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(20), dp(64), dp(20), dp(32))
        }
        scroll.addView(col)
        root.addView(scroll, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        return scroll to col
    }

    private fun card(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
        setPadding(dp(22), dp(26), dp(22), dp(22))
        background = GradientDrawable().apply { cornerRadius = dp(26).toFloat(); setColor(0xFF15171C.toInt()); setStroke(maxOf(1, dp(1)), 0x2EFFFFFF) }
    }

    private fun title(t: String, size: Float = 22f) = TextView(this).apply {
        text = t; setTextColor(Color.WHITE); textSize = size; gravity = Gravity.CENTER
        typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
    }

    private fun body(t: String) = TextView(this).apply {
        text = t; setTextColor(0xD9E6E8EE.toInt()); textSize = 15f; setLineSpacing(0f, 1.2f)
    }

    private fun button(t: String, primary: Boolean, onTap: () -> Unit) = TextView(this).apply {
        text = t; textSize = 16f; gravity = Gravity.CENTER_VERTICAL or Gravity.START
        typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        setTextColor(if (primary) 0xFF0E1116.toInt() else Color.WHITE)
        minHeight = dp(52); setPadding(dp(18), dp(12), dp(18), dp(12))
        background = GradientDrawable().apply { cornerRadius = dp(16).toFloat(); setColor(if (primary) 0xFFDCE6F7.toInt() else 0xFF262C36.toInt()) }
        isFocusable = true
        setOnClickListener { onTap() }
    }

    private fun shieldSmall(size: Int = 72) = ShieldView(this).also { it.sweep = 1f }.let { v ->
        v to LinearLayout.LayoutParams(dp(size), (dp(size) * 1.2f).toInt())
    }

    private fun support(animate: Boolean) {
        val (_, col) = page()
        val c = card()
        val (sh, shLp) = shieldSmall()
        c.addView(sh, shLp)
        c.addView(title("Support BLACKGATE"), lp(top = 14))
        c.addView(TextView(this).apply {
            text = "Built in six weeks  ·  Beta"; setTextColor(0xFFAFC3E0.toInt()); textSize = 13f; gravity = Gravity.CENTER
        }, lp(top = 4))
        c.addView(body(Brand.SUPPORT_MESSAGE), lp(top = 16))
        c.addView(button(Brand.DONATE, true) { go(SupportFlow.donate(step)) }, lp(top = 20, match = true))
        c.addView(button(Brand.DECLINE, false) { go(SupportFlow.decline(step)) }, lp(top = 10, match = true))
        links(c)
        col.addView(c, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        if (animate && scale > 0f) { c.alpha = 0f; c.translationY = dp(12).toFloat(); c.animate().alpha(1f).translationY(0f).setDuration(ms(260)).setInterpolator(ease).start() }
    }

    /** Website and Facebook, only when John has confirmed real https links (see [Brand]). */
    private fun links(c: LinearLayout) {
        for ((label, url) in listOf("BLACKGATE website" to Brand.WEBSITE_URL, "BLACKGATE Facebook page" to Brand.FACEBOOK_URL)) {
            val ok = Brand.verifiedLink(url) ?: continue
            c.addView(TextView(this).apply {
                text = label; setTextColor(0xFFAFC3E0.toInt()); textSize = 14f; minHeight = dp(48); gravity = Gravity.CENTER_VERTICAL
                setOnClickListener {
                    val opened = runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(ok)).addCategory(Intent.CATEGORY_BROWSABLE)) }.isSuccess
                    if (!opened) android.widget.Toast.makeText(this@WelcomeActivity, "No app can open this link", android.widget.Toast.LENGTH_SHORT).show()
                }
            }, lp(top = 6, match = true))
        }
    }

    private fun declined(animate: Boolean) {
        val (_, col) = page()
        val c = card()
        val (sh, shLp) = shieldSmall(64); sh.alpha = 0.7f
        c.addView(sh, shLp)
        c.addView(title(Brand.DECLINED_TITLE, 20f), lp(top = 16))
        c.addView(body("No worries — everything in the launcher is yours to use. You can find Support again in Settings › About.").apply { gravity = Gravity.CENTER }, lp(top = 10))
        c.addView(button(Brand.EXPLORE, true) { go(SupportFlow.explore(step)) }, lp(top = 20, match = true))
        col.addView(c, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.announceForAccessibility(Brand.DECLINED_TITLE)
        // Quiet: the card eases back in from 8 dp lower over ~220 ms.
        if (animate && scale > 0f) { c.alpha = 0f; c.translationY = dp(8).toFloat(); c.animate().alpha(1f).translationY(0f).setDuration(ms(210)).setInterpolator(ease).start() }
    }

    private fun donated(animate: Boolean) {
        val (_, col) = page()
        val c = card()
        val holder = FrameLayout(this)
        val (sh, _) = shieldSmall(72)
        holder.addView(sh, FrameLayout.LayoutParams(dp(72), (dp(72) * 1.2f).toInt(), Gravity.CENTER))
        val bloom = ParticleBloom(this)
        holder.addView(bloom, FrameLayout.LayoutParams(dp(180), dp(150), Gravity.CENTER))
        c.addView(holder, LinearLayout.LayoutParams(dp(180), dp(150)))
        c.addView(title(Brand.THANKS_TITLE), lp(top = 6))
        c.addView(body("Thank you for choosing to support BLACKGATE LUNCHER. Any payment happens in your payment app — this tap only records your choice.").apply { gravity = Gravity.CENTER }, lp(top = 10))
        val qrId = resources.getIdentifier("blackgate_qr", "drawable", packageName)
        if (qrId != 0) {
            // John's original Maya / InstaPay card, unaltered (recipient name stays visible). Tap = full screen.
            c.addView(ImageView(this).apply {
                setImageResource(qrId); adjustViewBounds = true; scaleType = ImageView.ScaleType.FIT_CENTER
                contentDescription = "Maya / InstaPay payment QR code. Double-tap to view full screen."
                setOnClickListener { showQrFull(qrId) }
            }, LinearLayout.LayoutParams(minOf(dp(300), resources.displayMetrics.widthPixels - dp(72)), ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(16) })
            c.addView(TextView(this).apply {
                text = "Scan with Maya, GCash or any InstaPay bank app. Tap the code to enlarge it for a screenshot."
                setTextColor(0x99FFFFFF.toInt()); textSize = 12f; gravity = Gravity.CENTER
            }, lp(top = 8, match = true))
        } else {
            c.addView(TextView(this).apply {
                text = "John's payment QR isn't in this build yet. You can come back to it any time from Settings › About › Support BLACKGATE."
                setTextColor(0x99FFFFFF.toInt()); textSize = 13f; gravity = Gravity.CENTER
            }, lp(top = 14, match = true))
        }
        c.addView(button(Brand.EXPLORE, true) { go(SupportFlow.explore(step)) }, lp(top = 20, match = true))
        links(c)
        col.addView(c, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.announceForAccessibility(Brand.THANKS_TITLE)
        if (animate && scale > 0f) {
            c.alpha = 0f; c.translationY = dp(10).toFloat()
            c.animate().alpha(1f).translationY(0f).setDuration(ms(280)).setInterpolator(ease).start()
            bloom.play(ms(300))
        }
    }

    /** The QR alone on black, as large as the screen allows; any tap or Back closes it. */
    private fun showQrFull(resId: Int) {
        val d = android.app.Dialog(this, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        val iv = ImageView(this).apply {
            setImageResource(resId); scaleType = ImageView.ScaleType.FIT_CENTER; setBackgroundColor(Color.BLACK)
            contentDescription = "Maya / InstaPay payment QR code, full screen. Tap to close."
            setOnClickListener { d.dismiss() }
        }
        d.setContentView(iv)
        d.window?.attributes = d.window?.attributes?.apply { screenBrightness = 1f }
        d.show()
    }

    private fun lp(top: Int = 0, match: Boolean = false) = LinearLayout.LayoutParams(
        if (match) ViewGroup.LayoutParams.MATCH_PARENT else ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(top) }

    companion object {
        private const val KEY_STEP = "bg_step"
        const val EXTRA_SUPPORT = "support"
        private const val PREF_DONE = "bg_welcome_done"

        fun isDone(ctx: Context) = ctx.getSharedPreferences("luncher", MODE_PRIVATE).getBoolean(PREF_DONE, false)
        fun markDone(ctx: Context) = ctx.getSharedPreferences("luncher", MODE_PRIVATE).edit().putBoolean(PREF_DONE, true).apply()

        /** A fresh install (not an update over an older build). */
        fun freshInstall(ctx: Context): Boolean = runCatching {
            val pi = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
            pi.firstInstallTime == pi.lastUpdateTime
        }.getOrDefault(false)
    }
}

/** John's white shield (from his artwork) with one silver light pass across it ([sweep] 0 → 1). */
class ShieldView(ctx: Context) : View(ctx) {
    var sweep = 0f
        set(v) { field = v; invalidate() }
    private val bmp: Bitmap? = runCatching { BitmapFactory.decodeResource(resources, R.drawable.blackgate_shield) }.getOrNull()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val light = Paint(Paint.ANTI_ALIAS_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP) }
    private val dst = RectF()

    init { contentDescription = "BLACKGATE shield"; setLayerType(LAYER_TYPE_HARDWARE, null) }

    override fun onDraw(c: Canvas) {
        val b = bmp ?: return
        val s = minOf(width / b.width.toFloat(), height / b.height.toFloat())
        val w = b.width * s; val h = b.height * s
        dst.set((width - w) / 2f, (height - h) / 2f, (width + w) / 2f, (height + h) / 2f)
        val save = c.saveLayer(0f, 0f, width.toFloat(), height.toFloat(), null)
        c.drawBitmap(b, Rect(0, 0, b.width, b.height), dst, paint)
        if (sweep in 0.001f..0.999f) {
            // A soft silver band moving diagonally across the outline, only where the shield is drawn.
            val x = -w + sweep * (width + 2 * w)
            light.shader = LinearGradient(x - w * 0.35f, 0f, x + w * 0.35f, height.toFloat(),
                intArrayOf(0x00C9D3E3, 0xCCC9D3E3.toInt(), 0x00C9D3E3), null, Shader.TileMode.CLAMP)
            c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), light)
        }
        c.restoreToCount(save)
    }
}

/** A small silver particle bloom around the shield (the donate acknowledgement). */
class ParticleBloom(ctx: Context) : View(ctx) {
    private var t = 1f
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val seeds = List(22) { i -> floatArrayOf((i * 137.5f) % 360f, 0.55f + ((i * 53) % 45) / 100f, 1.5f + (i % 4)) }

    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }

    fun play(durationMs: Long) {
        if (durationMs <= 0) return
        ValueAnimator.ofFloat(0f, 1f).apply {
            duration = durationMs; interpolator = PathInterpolator(0.2f, 0.7f, 0.3f, 1f)
            addUpdateListener { t = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    override fun onDraw(c: Canvas) {
        if (t >= 1f) return
        val d = resources.displayMetrics.density
        val cx = width / 2f; val cy = height / 2f; val r = minOf(width, height) / 2f
        for (s in seeds) {
            val a = Math.toRadians(s[0].toDouble())
            val dist = r * s[1] * t
            p.color = Color.argb(((1f - t) * 230).toInt(), 0xD8, 0xDE, 0xE8)
            c.drawCircle(cx + (cos(a) * dist).toFloat(), cy + (sin(a) * dist).toFloat(), s[2] * d * (1f - 0.4f * t), p)
        }
    }
}
