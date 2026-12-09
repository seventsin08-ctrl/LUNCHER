package com.luncher.home

/**
 * BLACKGATE LUNCHER identity: the names and John's support copy in one place. The Android install
 * identity (applicationId, signing key, components, preference keys) is unchanged, so updates install
 * over the existing launcher and keep its data.
 */
object Brand {
    const val APP = "BLACKGATE LUNCHER"
    const val LOCK = "BLACKGATE lock system"
    const val LOCK_CAPS = "BLACKGATE LOCK SYSTEM"

    const val SUPPORT_MESSAGE = "This launcher took me 6 weeks to create, and I hope you like it!\n\n" +
        "If you'd like to support me, a small donation helps me polish BLACKGATE LUNCHER and create more " +
        "projects like this. The launcher is still in beta, and your support helps me make it better for " +
        "your Android device.\n\nThank you!\n— John"

    const val DONATE = "I will donate! 😁"
    const val DECLINE = "Maybe next time 😞"
    const val DECLINED_TITLE = "Okay!! Explore the luncher now!"
    const val THANKS_TITLE = "Thank you!"
    const val EXPLORE = "Explore the launcher"

    /**
     * Official links: shown only once John confirms them (an empty value hides the link). Kept here so
     * they can be filled in without touching the screens.
     */
    const val WEBSITE_URL = "https://blackgate-p6k1.onrender.com/"
    const val FACEBOOK_URL = "https://www.facebook.com/share/1CgtTmzmJ4/"

    /** Only real https links are offered. */
    fun verifiedLink(url: String): String? = url.trim().takeIf { it.startsWith("https://") && it.length > "https://".length + 3 }
}

/**
 * First-run journey: Intro → Support → (Declined | Donated) → Home. Pure state rules, unit-tested.
 * Back from a choice returns to Support; Back from Support goes Home on first run (completing it) or to the
 * caller when Support was opened from Settings.
 */
object SupportFlow {
    enum class Step { INTRO, SUPPORT, DECLINED, DONATED, HOME }

    fun skipIntro(s: Step) = if (s == Step.INTRO) Step.SUPPORT else s
    fun introDone(s: Step) = skipIntro(s)
    fun decline(s: Step) = if (s == Step.SUPPORT) Step.DECLINED else s   // ignores repeat taps mid-transition
    fun donate(s: Step) = if (s == Step.SUPPORT) Step.DONATED else s
    fun explore(s: Step) = if (s == Step.DECLINED || s == Step.DONATED) Step.HOME else s

    /** Where Back goes; HOME means leave the screen. */
    fun back(s: Step): Step = when (s) {
        Step.DECLINED, Step.DONATED -> Step.SUPPORT
        else -> Step.HOME
    }

    /** First-run is complete only once the user actually continues to Home. */
    fun completes(s: Step) = s == Step.HOME

    /** The 1.6 s intro, as (alpha, scale) of the shield and (alpha, liftDp) of the wordmark at [ms]. */
    fun introPose(ms: Float): FloatArray {
        fun clamp01(v: Float) = v.coerceIn(0f, 1f)
        fun ease(v: Float) = 1f - (1f - v) * (1f - v) * (1f - v)
        val shieldA = clamp01(ms / 180f)
        val grow = ease(clamp01((ms - 180f) / 470f))
        val scale = 0.96f + 0.04f * grow
        val word = ease(clamp01((ms - 650f) / 450f))
        val sweep = clamp01((ms - 180f) / 470f)     // the single silver pass across the outline
        return floatArrayOf(shieldA, scale, word, 10f * (1f - word), sweep)
    }
    const val INTRO_MS = 1600L
}
