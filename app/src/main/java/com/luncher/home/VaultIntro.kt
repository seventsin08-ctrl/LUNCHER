package com.luncher.home

import android.app.Activity
import android.app.Dialog
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

/**
 * ODIN'S VAULT "Test Vault" screen: the numeric orb, "Verify your identity" and a button that hands
 * over to Android's own authentication (biometric or the device PIN/pattern/password).
 *
 * The outlined boxes are a non-interactive preview of the look only. This screen never collects,
 * checks or stores a credential: Android owns the real entry. A success is shown only when Android's
 * prompt reports success; cancel/failure says so and changes nothing.
 */
object VaultIntro {

    fun show(act: Activity, settings: Settings, req: Int, onRealLockTest: () -> Unit) {
        val d = Dialog(act, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        val dm = act.resources.displayMetrics
        fun dp(v: Int) = (v * dm.density).toInt()
        val motion = Motion.scale > 0f

        val root = FrameLayout(act).apply { setBackgroundColor(0xFF050506.toInt()) }
        val col = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(24), dp(56), dp(24), dp(28))
        }
        root.addView(col, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))

        col.addView(TextView(act).apply {
            text = "ODIN'S VAULT"; setTextColor(0x99FFFFFF.toInt()); textSize = 12f; letterSpacing = 0.22f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        })

        // Orb: 60% of the width (spec 54–64%), capped for short landscape-ish screens.
        val size = minOf((dm.widthPixels * 0.60f).toInt(), (dm.heightPixels * 0.40f).toInt())
        val orb = VaultOrbView(act).apply { animate = settings.vaultOrbAnim }
        col.addView(orb, LinearLayout.LayoutParams(size, size).apply { topMargin = dp(28) })

        val heading = TextView(act).apply {
            text = "Verify your identity"; setTextColor(Color.WHITE); textSize = 28f; gravity = Gravity.CENTER
            typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
        }
        col.addView(heading, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = dp(28) })
        val sub = TextView(act).apply {
            text = "Android checks your face, fingerprint or screen lock. The launcher never sees it."
            setTextColor(0x99FFFFFF.toInt()); textSize = 14f; gravity = Gravity.CENTER
        }
        col.addView(sub, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(8) })

        // Look-only preview of a code entry: six outlined boxes (not focusable, not typeable).
        val boxes = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        }
        repeat(6) {
            boxes.addView(View(act).apply {
                background = GradientDrawable().apply { cornerRadius = dp(8).toFloat(); setStroke(maxOf(1, dp(1)), 0x55FFFFFF) }
            }, LinearLayout.LayoutParams(dp(30), dp(38)).apply { marginStart = dp(5); marginEnd = dp(5) })
        }
        col.addView(boxes, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = dp(22) })
        col.addView(TextView(act).apply {
            text = "Preview only — the real entry is Android's own screen"
            setTextColor(0x66FFFFFF); textSize = 11f; gravity = Gravity.CENTER
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(6) })

        col.addView(View(act), LinearLayout.LayoutParams(1, 0, 1f))

        val go = TextView(act).apply {
            text = "Continue with device security"; setTextColor(Color.BLACK); textSize = 16f; gravity = Gravity.CENTER
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            background = GradientDrawable().apply { cornerRadius = dp(26).toFloat(); setColor(Color.WHITE) }
        }
        col.addView(go, LinearLayout.LayoutParams(MATCH_PARENT, dp(52)))
        val real = TextView(act).apply {
            text = "Run a real lock test…"; setTextColor(0xCCFFFFFF.toInt()); textSize = 15f; gravity = Gravity.CENTER
        }
        col.addView(real, LinearLayout.LayoutParams(MATCH_PARENT, dp(48)).apply { topMargin = dp(6) })
        val close = TextView(act).apply {
            text = "Close"; setTextColor(0x99FFFFFF.toInt()); textSize = 15f; gravity = Gravity.CENTER
        }
        col.addView(close, LinearLayout.LayoutParams(MATCH_PARENT, dp(48)))

        var busy = false
        go.setOnClickListener {
            if (busy) return@setOnClickListener
            busy = true
            orb.mode = VaultOrbView.Mode.VERIFY
            heading.text = "Verification"
            VaultSystem.verify(act, "Test ODIN'S VAULT", req) { ok, why ->
                busy = false
                if (ok) {
                    orb.mode = VaultOrbView.Mode.SUCCESS
                    heading.text = "Unsealed"
                    sub.text = "Android confirmed it's you. This was a test: nothing was locked or changed."
                    if (settings.vaultHaptics) orb.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY)
                } else {
                    orb.mode = VaultOrbView.Mode.REST
                    heading.text = "Not verified"
                    sub.text = (why ?: "Cancelled") + ". Nothing was changed."
                }
            }
        }
        real.setOnClickListener {
            android.app.AlertDialog.Builder(act, R.style.Theme_Luncher_Dialog)
                .setTitle("Lock the phone now?")
                .setMessage("This asks Android to lock the screen right away, exactly as the Vault would. " +
                    "You'll unlock with your normal screen lock (Android may ask for the PIN/pattern instead of biometrics).")
                .setPositiveButton("Lock now") { _, _ -> d.dismiss(); onRealLockTest() }
                .setNegativeButton("Cancel", null).show()
        }
        close.setOnClickListener { d.dismiss() }

        d.setContentView(root)
        d.window?.apply {
            setBackgroundDrawable(ColorDrawable(0xFF050506.toInt()))
            setLayout(MATCH_PARENT, MATCH_PARENT)
            addFlags(WindowManager.LayoutParams.FLAG_SECURE)   // no screenshots/recents thumbnail of this screen
        }
        d.show()
        // Intro: 260 ms fade + slight scale (spec 220–320 ms), skipped with reduced motion.
        if (motion) {
            col.alpha = 0f; orb.scaleX = 0.94f; orb.scaleY = 0.94f
            col.animate().alpha(1f).setDuration((260 * Motion.scale).toLong()).start()
            orb.animate().scaleX(1f).scaleY(1f).setDuration((300 * Motion.scale).toLong())
                .setInterpolator(android.view.animation.PathInterpolator(0.2f, 0.9f, 0.1f, 1f)).start()
        }
        orb.mode = VaultOrbView.Mode.FOCUS
        orb.postDelayed({ if (orb.mode == VaultOrbView.Mode.FOCUS) orb.mode = VaultOrbView.Mode.REST }, 600)
    }
}
