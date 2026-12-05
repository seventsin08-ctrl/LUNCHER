package com.luncher.home

import com.luncher.home.IslandPresentation.Look
import org.junit.Assert.assertEquals
import org.junit.Test

class IslandPresentationTest {
    private fun d(sealed: Boolean = false, side: Boolean = false, dock: Boolean = true, out: Boolean = false) =
        IslandPresentation.decide(sealed, side, dock, out)

    @Test fun portraitShowsTheTopIsland() = assertEquals(Look.TOP, d())

    @Test fun landscapeShowsOnlyTheDock() = assertEquals(Look.DOCK, d(side = true))

    @Test fun sealedVaultHidesEverySurfaceInBothOrientations() {
        assertEquals(Look.NONE, d(sealed = true))
        assertEquals(Look.NONE, d(sealed = true, side = true))
        assertEquals(Look.NONE, d(sealed = true, side = true, dock = false))
    }

    @Test fun optedOutAppSidewaysShowsNothingNotTheTopIsland() = assertEquals(Look.NONE, d(side = true, out = true))

    @Test fun optOutOnlyMattersSideways() = assertEquals(Look.TOP, d(out = true))

    @Test fun dockTurnedOffKeepsTheClassicIsland() = assertEquals(Look.TOP, d(side = true, dock = false))

    @Test fun failedDockNeverFallsBackToTheTopIsland() {
        assertEquals(Look.NONE, IslandPresentation.afterAttach(Look.DOCK, dockAttached = false))
        assertEquals(Look.DOCK, IslandPresentation.afterAttach(Look.DOCK, dockAttached = true))
        assertEquals(Look.TOP, IslandPresentation.afterAttach(Look.TOP, dockAttached = false))
    }

    @Test fun repeatedRotationsAlternateCleanly() {
        var side = false
        repeat(20) {
            side = !side
            assertEquals(if (side) Look.DOCK else Look.TOP, d(side = side))
        }
    }
}
