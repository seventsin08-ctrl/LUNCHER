package com.luncher.home

/**
 * One set of rules for "is this music playing?" and "what does the pause button send?", used by
 * the island, the Now Playing widget and the session picker, so they can never disagree.
 *
 * Before: the button only treated STATE_PLAYING as playing, while the island treated BUFFERING as
 * playing too — so tapping Pause on a buffering/streaming song sent PLAY (music kept going), and
 * transitional states (skipping, connecting, stopped) removed the island activity, closing the open
 * player ("it goes back"). Pure ints (PlaybackState values) so it is unit-tested.
 */
object MediaPolicy {
    // android.media.session.PlaybackState values (copied: this file stays Android-free for tests).
    const val NONE = 0; const val STOPPED = 1; const val PAUSED = 2; const val PLAYING = 3
    const val FAST_FORWARDING = 4; const val REWINDING = 5; const val BUFFERING = 6; const val ERROR = 7
    const val CONNECTING = 8; const val SKIP_PREV = 9; const val SKIP_NEXT = 10; const val SKIP_QUEUE = 11

    const val ACTION_STOP = 1L; const val ACTION_PAUSE = 2L; const val ACTION_PLAY = 4L; const val ACTION_PLAY_PAUSE = 512L

    /** Audio is (or is about to be) coming out: Pause should stop it. */
    fun active(state: Int?): Boolean = state in setOf(PLAYING, BUFFERING, CONNECTING, FAST_FORWARDING, REWINDING, SKIP_PREV, SKIP_NEXT, SKIP_QUEUE)

    /** Keep the music activity (and an open player) through these; only NONE/ERROR/no state drop it. */
    fun keep(state: Int?): Boolean = active(state) || state == PAUSED || state == STOPPED

    enum class Cmd { PAUSE, PLAY, STOP, BUTTON }

    /**
     * What one tap sends. [wantPlaying] = what the user is asking for (the opposite of what they see).
     * Uses only actions the app says it supports; BUTTON = a play/pause key sent to that same session.
     */
    fun command(wantPlaying: Boolean, actions: Long): Cmd {
        fun has(a: Long) = actions and a != 0L
        return if (wantPlaying) when {
            has(ACTION_PLAY) -> Cmd.PLAY
            else -> Cmd.BUTTON
        } else when {
            has(ACTION_PAUSE) -> Cmd.PAUSE
            has(ACTION_PLAY_PAUSE) -> Cmd.BUTTON
            has(ACTION_STOP) -> Cmd.STOP
            else -> Cmd.BUTTON
        }
    }

    /**
     * Pending tap: until the app confirms (or [timeoutMs] passes) the button shows what you asked for;
     * after that it shows the app's real state — never a faked pause.
     */
    class Pending(private val timeoutMs: Long = 2000L) {
        var want: Boolean? = null; private set
        private var at = 0L
        /** The state a new tap should ask for, given what is shown now. Rapid taps coalesce to the last wish. */
        fun tap(confirmedActive: Boolean, now: Long): Boolean {
            val shown = shown(confirmedActive, now)
            want = !shown; at = now
            return want!!
        }
        fun shown(confirmedActive: Boolean, now: Long): Boolean {
            val w = want ?: return confirmedActive
            if (w == confirmedActive || now - at > timeoutMs) { want = null; return confirmedActive }
            return w
        }
        /** True when the last wish timed out without the app following it. */
        fun timedOut(confirmedActive: Boolean, now: Long): Boolean = want != null && want != confirmedActive && now - at > timeoutMs
        fun clear() { want = null }
    }
}
