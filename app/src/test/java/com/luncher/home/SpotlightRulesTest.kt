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
}
