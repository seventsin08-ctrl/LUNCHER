package com.luncher.home

import org.junit.Assert.assertTrue
import org.junit.Test

/** The iPhone Duo landscape page never overlaps itself and stays on screen. */
class DuoLayoutTest {
    private val screens = listOf(Triple(1570, 720, 2f), Triple(1600, 720, 2f), Triple(2400, 1080, 2.75f), Triple(1280, 720, 2f))

    @Test fun halvesNeverOverlapTheHinge() {
        for ((w, h, d) in screens) for (dock in listOf(true, false)) {
            val g = Ios.duoLayout(w, h, d, true, dock)
            assertTrue(g.clockLeft + g.clockW <= g.hinge)
            assertTrue(g.side + g.photoW < g.clockLeft)
            assertTrue(g.rightLeft > g.hinge)
        }
    }

    @Test fun rightHalfFitsBesideTheDock() {
        for ((w, h, d) in screens) {
            val g = Ios.duoLayout(w, h, d, true, true)
            assertTrue(g.rightLeft + g.gridW <= g.dockLeft)
            assertTrue(g.rightLeft + g.widgetW * 2 <= g.dockLeft)
            assertTrue(g.dockLeft + g.dockW <= w)
        }
    }

    @Test fun everythingInsideTheScreenHeight() {
        for ((w, h, d) in screens) {
            val g = Ios.duoLayout(w, h, d, true, true)
            assertTrue(g.top + g.contentH <= h)
            assertTrue(g.gridTop + g.gridH <= h)
            assertTrue(g.rows >= 1 && g.cols >= 3)
            assertTrue(g.dockSlots * (58 * d) <= g.contentH)
        }
    }
}

/** Every full-screen layer must use an id the Stage knows (an unknown id crashed the launcher in 214). */
class SideClockIdTest {
    @org.junit.Test fun sideClockIdIsRegistered() {
        Ios.byId("landscape")
        org.junit.Assert.assertTrue(SideClock.KINDS.containsKey("timer"))
    }
}
