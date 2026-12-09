package com.luncher.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchRevealTest {
    @Test fun travelMapsToProgress() {
        assertEquals(0f, SearchReveal.progress(0f, 0f), 1e-6f)
        assertEquals(0.5f, SearchReveal.progress(0f, 80f), 1e-6f)
        assertEquals(1f, SearchReveal.progress(0f, 400f), 1e-6f)
        assertEquals(0.25f, SearchReveal.progress(0.75f, -80f), 1e-6f)   // interrupted settle reverses from current pose
        assertEquals(0f, SearchReveal.progress(0.2f, -400f), 1e-6f)
    }

    @Test fun posesMatchStoryboard() {
        assertEquals(1f, SearchReveal.homeAlpha(0f), 1e-6f); assertEquals(0.12f, SearchReveal.homeAlpha(1f), 1e-5f)
        assertEquals(1f, SearchReveal.homeScale(0f), 1e-6f); assertEquals(0.97f, SearchReveal.homeScale(1f), 1e-5f)
        assertEquals(0f, SearchReveal.dim(0f), 1e-6f); assertEquals(0.58f, SearchReveal.dim(1f), 1e-5f)
        assertEquals(0f, SearchReveal.panelAlpha(0.12f), 1e-6f); assertEquals(1f, SearchReveal.panelAlpha(0.72f), 1e-6f)
        assertEquals(56f, SearchReveal.panelLiftDp(0f), 1e-4f); assertEquals(0f, SearchReveal.panelLiftDp(1f), 1e-4f)
        assertEquals(0f, SearchReveal.rowAlpha(0.4f), 1e-6f); assertEquals(1f, SearchReveal.rowAlpha(0.95f), 1e-6f)
        assertTrue(SearchReveal.rowLiftDp(0f) <= 12f); assertEquals(0f, SearchReveal.rowLiftDp(1f), 1e-4f)
    }

    @Test fun releaseRules() {
        assertEquals(1f, SearchReveal.settleTarget(0.45f, 0f, 72f), 0f)
        assertEquals(0f, SearchReveal.settleTarget(0.44f, 0f, 70f), 0f)
        assertEquals(1f, SearchReveal.settleTarget(0.2f, 950f, 30f), 0f)     // fling after 24 dp opens
        assertEquals(0f, SearchReveal.settleTarget(0.1f, 950f, 10f), 0f)     // too little travel for a fling
        assertEquals(0f, SearchReveal.settleTarget(0.8f, -950f, -30f), 0f)   // upward fling closes
    }

    @Test fun settleTimesStayInRange() {
        for (from in listOf(0f, 0.3f, 0.7f, 1f)) {
            val open = SearchReveal.settleMs(from, 1f); assertTrue(open in 140L..240L)
            val close = SearchReveal.settleMs(from, 0f); assertTrue(close in 140L..220L)
        }
        assertEquals(240L, SearchReveal.settleMs(0f, 1f)); assertEquals(220L, SearchReveal.settleMs(1f, 0f))
    }
}
