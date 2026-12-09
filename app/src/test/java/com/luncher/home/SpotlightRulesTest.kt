package com.luncher.home

import org.junit.Assert.assertEquals
import org.junit.Test

class SpotlightRulesTest {
    @Test fun recentsFirstThenSuggestionsNoRepeatsMaxFour() {
        assertEquals(listOf("a", "b", "c", "d"), SpotlightRules.recentPicks(listOf("a", "b"), listOf("b", "c", "d", "e")))
        assertEquals(listOf("x"), SpotlightRules.recentPicks(emptyList(), listOf("x")))
        assertEquals(listOf("a", "b", "c", "d"), SpotlightRules.recentPicks(listOf("a", "b", "c", "d", "e"), emptyList()))
    }

    @Test fun resultsShrinkWithKeyboardButNeverBelowMinimum() {
        assertEquals(1000, SpotlightRules.resultsMax(1250, 250, 150))
        assertEquals(150, SpotlightRules.resultsMax(300, 250, 150))
    }

    @Test fun fingerPicksTheSlotUnderIt() {
        assertEquals(0, SpotlightRules.slotAt(10f, 400, 4))
        assertEquals(1, SpotlightRules.slotAt(100f, 400, 4))
        assertEquals(3, SpotlightRules.slotAt(399f, 400, 4))
        assertEquals(3, SpotlightRules.slotAt(900f, 400, 4))
        assertEquals(0, SpotlightRules.slotAt(-20f, 400, 4))
        assertEquals(-1, SpotlightRules.slotAt(10f, 0, 4))
    }
}
