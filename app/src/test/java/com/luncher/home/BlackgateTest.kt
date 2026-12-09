package com.luncher.home

import com.luncher.home.SupportFlow.Step
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BlackgateTest {
    @Test fun supportJourneys() {
        // Intro → Support → Declined → Home
        var s = Step.INTRO
        s = SupportFlow.skipIntro(s); assertEquals(Step.SUPPORT, s)
        s = SupportFlow.decline(s); assertEquals(Step.DECLINED, s)
        assertEquals(Step.DECLINED, SupportFlow.donate(s))          // a second tap mid-transition does nothing
        assertEquals(Step.SUPPORT, SupportFlow.back(s))             // Back from a choice → Support
        s = SupportFlow.explore(s); assertEquals(Step.HOME, s); assertTrue(SupportFlow.completes(s))
        // Intro → Support → Donated → Home
        s = SupportFlow.donate(SupportFlow.introDone(Step.INTRO)); assertEquals(Step.DONATED, s)
        assertEquals(Step.HOME, SupportFlow.explore(s))
        // Explore isn't offered on Support itself; Back from Support leaves.
        assertEquals(Step.SUPPORT, SupportFlow.explore(Step.SUPPORT))
        assertEquals(Step.HOME, SupportFlow.back(Step.SUPPORT))
        assertFalse(SupportFlow.completes(Step.SUPPORT))
    }

    @Test fun introStoryboard() {
        val start = SupportFlow.introPose(0f)
        assertEquals(0f, start[0], 1e-4f); assertEquals(0.96f, start[1], 1e-4f); assertEquals(0f, start[2], 1e-4f)
        val shieldIn = SupportFlow.introPose(180f)
        assertEquals(1f, shieldIn[0], 1e-4f); assertEquals(0f, shieldIn[2], 1e-4f)    // wordmark waits until 650 ms
        val grown = SupportFlow.introPose(650f)
        assertEquals(1f, grown[1], 1e-4f); assertEquals(10f, grown[3], 1e-4f)
        val end = SupportFlow.introPose(1600f)
        assertEquals(1f, end[2], 1e-4f); assertEquals(0f, end[3], 1e-4f)
    }

    @Test fun linksOnlyWhenRealHttps() {
        assertNull(Brand.verifiedLink(""))
        assertNull(Brand.verifiedLink("http://example.com"))
        assertNull(Brand.verifiedLink("https://"))
        assertEquals("https://example.com", Brand.verifiedLink(" https://example.com "))
        // John's real links are configured and pass the https-only check; no tracking params.
        assertEquals("https://blackgate-p6k1.onrender.com/", Brand.verifiedLink(Brand.WEBSITE_URL))
        assertEquals("https://www.facebook.com/share/1CgtTmzmJ4/", Brand.verifiedLink(Brand.FACEBOOK_URL))
        assertFalse(Brand.WEBSITE_URL.contains("fbclid"))
    }

    @Test fun badgesHideOnceSeen() {
        val counts = mapOf("a" to 2, "b" to 1)
        var seen = BadgeSeen.parse("")
        assertEquals(counts, BadgeSeen.visible(counts, seen))
        seen = BadgeSeen.markSeen(seen, counts, listOf("a", "b"))        // Search closed while both showed
        assertTrue(BadgeSeen.visible(counts, seen).isEmpty())
        val more = mapOf("a" to 3, "b" to 1)                               // one new for a
        assertEquals(mapOf("a" to 1), BadgeSeen.visible(more, seen))
        val cleared = mapOf("a" to 3)                                      // b's notifications cleared
        seen = BadgeSeen.reconcile(cleared, seen)
        assertEquals(mapOf("a" to 2), seen)
        assertEquals(mapOf("b" to 1), BadgeSeen.visible(mapOf("a" to 2, "b" to 1), seen))   // b is new again later
        assertEquals(seen, BadgeSeen.parse(BadgeSeen.format(seen)))
        assertEquals(mapOf("com.x.y" to 4), BadgeSeen.parse("com.x.y:4|bad|:3"))
    }
}
