package com.luncher.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The revised Realms spec (Island repair): one geometry source, target sizes and motion budgets. */
class IslandSpecTest {
    @Test fun idleCapsuleInTargetRange() {
        assertTrue(IslandGeometry.PILL_W_DP in 72..96)
        assertTrue(IslandGeometry.IDLE_H_DP in 28..34)
    }

    @Test fun compactWidthClampedToSingleRange() {
        assertEquals(120, IslandGeometry.compactWidthDp(40))
        assertEquals(140, IslandGeometry.compactWidthDp(140))
        assertEquals(160, IslandGeometry.compactWidthDp(400))
        assertTrue(IslandGeometry.COMPACT_H_DP in 30..36)
    }

    @Test fun satelliteSizeAndGap() {
        assertTrue(IslandGeometry.SATELLITE_DP in 30..36)
        assertTrue(IslandGeometry.SATELLITE_GAP_DP in 6..8)
    }

    @Test fun motionBudgets() {
        assertTrue(IslandGeometry.MS_IDLE_TO_COMPACT in 180..240)
        assertTrue(IslandGeometry.MS_EXPAND in 240..320)
        assertTrue(IslandGeometry.MS_COLLAPSE in 180..260)
        assertTrue(IslandGeometry.MS_SPLIT_MERGE in 240..320)
        assertTrue(IslandGeometry.MS_THEME_CROSSFADE in 180..240)
    }

    @Test fun stateMatrixDedupesById() {
        data class A(val id: String, val v: Int)
        // idle → one activity → same id updated twice → a second activity: never two entries per id.
        val states = listOf(
            emptyList(),
            listOf(A("cal", 1)),
            listOf(A("cal", 1), A("cal", 2)),
            listOf(A("cal", 2), A("task", 1), A("cal", 3)))
        val out = states.map { IslandGeometry.dedupeById(it) { a -> a.id } }
        assertEquals(listOf(0, 1, 1, 2), out.map { it.size })
        assertEquals(A("cal", 2), out[2].single())
        assertEquals(listOf("task", "cal"), out[3].map { it.id })
        assertEquals(3, out[3].last().v)
    }
}
