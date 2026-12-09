package com.luncher.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TimerAlertTest {
    private val end = 1_000_000L

    @Test fun firesAtTheDeadline() {
        assertTrue(TimerAlert.Rules.shouldFire(end, 0L, end))
        assertTrue(TimerAlert.Rules.shouldFire(end, 0L, end + 30_000L))
        // The ticker may land a hair early (rounding to the second).
        assertTrue(TimerAlert.Rules.shouldFire(end, 0L, end - 1_000L))
    }

    @Test fun neverTwiceForTheSameCountdown() {
        assertFalse(TimerAlert.Rules.shouldFire(end, end, end + 1_000L))
        // A new countdown (different deadline) fires again.
        assertTrue(TimerAlert.Rules.shouldFire(end + 60_000L, end, end + 60_000L))
    }

    @Test fun notEarlyNotStaleNotWithoutTimer() {
        assertFalse(TimerAlert.Rules.shouldFire(end, 0L, end - 10_000L))
        assertFalse(TimerAlert.Rules.shouldFire(end, 0L, end + TimerAlert.Rules.STALE_MS + 1))
        assertFalse(TimerAlert.Rules.shouldFire(0L, 0L, end))
    }

    @Test fun buzzPatternRepeatsOnAndOff() {
        assertEquals(3, TimerAlert.PATTERN.size)
        assertEquals(0L, TimerAlert.PATTERN[0])
        assertTrue(TimerAlert.PATTERN[1] > 0 && TimerAlert.PATTERN[2] > 0)
    }

    @Test fun adjusterClampsAndLabels() {
        assertEquals(1, TimerWidget.clampMinutes(0))
        assertEquals(1, TimerWidget.clampMinutes(-4))
        assertEquals(180, TimerWidget.clampMinutes(500))
        assertEquals("05:00", TimerWidget.label(5))
        assertEquals("45:00", TimerWidget.label(45))
        assertEquals("1:30:00", TimerWidget.label(90))
        assertEquals("3:00:00", TimerWidget.label(180))
    }
}
