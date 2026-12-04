package com.luncher.home

import org.junit.Assert.assertEquals
import org.junit.Test

class FrameStatsTest {
    @Test fun countsLateFramesAgainstTheBudget() {
        val s = FrameStats()
        val b = 8_333_333L // 120 Hz
        repeat(18) { s.add(b, b) }
        s.add(b * 2, b)            // one dropped frame
        s.add(b * 3 / 2, b)        // within slack: on time
        assertEquals(20, s.frames)
        assertEquals(95, s.onTimePct())
        assertEquals(16.7f, s.longestMs(), 0.1f)
    }
    @Test fun emptyIsPerfect() { assertEquals(100, FrameStats().onTimePct()) }
}
