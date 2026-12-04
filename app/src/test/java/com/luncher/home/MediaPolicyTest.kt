package com.luncher.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaPolicyTest {
    private val all = MediaPolicy.ACTION_PLAY or MediaPolicy.ACTION_PAUSE or MediaPolicy.ACTION_PLAY_PAUSE or MediaPolicy.ACTION_STOP

    @Test fun bufferingCountsAsPlayingSoPauseSendsPause() {
        // The bug: buffering music + tap Pause used to send PLAY.
        assertTrue(MediaPolicy.active(MediaPolicy.BUFFERING))
        val wantPlaying = !MediaPolicy.active(MediaPolicy.BUFFERING)
        assertEquals(MediaPolicy.Cmd.PAUSE, MediaPolicy.command(wantPlaying, all))
    }

    @Test fun transitionalStatesKeepThePlayerOpen() {
        for (s in listOf(MediaPolicy.SKIP_PREV, MediaPolicy.SKIP_NEXT, MediaPolicy.CONNECTING, MediaPolicy.STOPPED, MediaPolicy.PAUSED))
            assertTrue("state $s", MediaPolicy.keep(s))
        assertFalse(MediaPolicy.keep(MediaPolicy.NONE)); assertFalse(MediaPolicy.keep(MediaPolicy.ERROR)); assertFalse(MediaPolicy.keep(null))
    }

    @Test fun onlySupportedCommands() {
        assertEquals(MediaPolicy.Cmd.BUTTON, MediaPolicy.command(false, MediaPolicy.ACTION_PLAY_PAUSE))
        assertEquals(MediaPolicy.Cmd.STOP, MediaPolicy.command(false, MediaPolicy.ACTION_STOP))
        assertEquals(MediaPolicy.Cmd.PLAY, MediaPolicy.command(true, all))
    }

    @Test fun rapidTapsCoalesceAndTimeoutShowsTruth() {
        val p = MediaPolicy.Pending(2000)
        assertFalse(p.tap(confirmedActive = true, now = 0))      // pause
        assertFalse(p.shown(true, 100))                           // shows paused while waiting
        assertTrue(p.tap(confirmedActive = true, now = 200))     // tapped again: back to play
        assertTrue(p.shown(true, 300))                            // matches the app: pending cleared
        assertFalse(p.tap(true, 400))
        assertTrue(p.timedOut(true, 2500))
        assertTrue(p.shown(true, 2500))                           // app never paused: show the truth
    }
}
