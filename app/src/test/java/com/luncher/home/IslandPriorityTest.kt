package com.luncher.home

import org.junit.Assert.assertEquals
import org.junit.Test

class IslandPriorityTest {
    private data class A(val id: String, val media: Boolean = false)
    private fun sorted(items: List<A>, transient: Set<String> = emptySet(), order: List<String> = IslandPriority.defaultOrder) =
        IslandPriority.sort(items, { it.id }, { it.media }, transient, order).map { it.id }

    @Test fun categories() {
        assertEquals("music", IslandPriority.categoryOf("music", true))
        assertEquals("call", IslandPriority.categoryOf("ongoing:call:k1", false))
        assertEquals("navigation", IslandPriority.categoryOf("ongoing:navigation:k", false))
        assertEquals("recording", IslandPriority.categoryOf("demo:screenrec", false))
        assertEquals("timer", IslandPriority.categoryOf("timer", false))
        assertEquals("fitness", IslandPriority.categoryOf("demo:cycling", false))
        assertEquals("charging", IslandPriority.categoryOf("charging", false))
        assertEquals("alert", IslandPriority.categoryOf("lowbattery", false))
        assertEquals("incoming", IslandPriority.categoryOf("demo:incoming", false))
        assertEquals("notification", IslandPriority.categoryOf("note", false))
    }

    @Test fun defaultOrderPutsCallsAndNavigationOverMusic() {
        val items = listOf(A("music", true), A("timer"), A("ongoing:navigation:x"), A("charging"), A("ongoing:call:y"))
        assertEquals(listOf("ongoing:call:y", "ongoing:navigation:x", "timer", "music", "charging"), sorted(items))
    }

    @Test fun popUpTakesMainCapsuleThenPreviousReturns() {
        val items = listOf(A("music", true), A("note"))
        assertEquals("note", sorted(items, transient = setOf("note")).first())
        assertEquals("music", sorted(items).first())
    }

    @Test fun userOrderWins() {
        val items = listOf(A("music", true), A("timer"))
        assertEquals("music", sorted(items, order = listOf("music", "timer")).first())
        // Unknown names are ignored; missing categories keep their default place.
        assertEquals(listOf("music", "timer"), IslandPriority.parse("music, nonsense ,timer").take(2))
        assertEquals(IslandPriority.defaultOrder, IslandPriority.parse(""))
    }

    @Test fun equalPriorityKeepsArrivalOrder() {
        val items = listOf(A("note"), A("ringer"), A("focus"))
        assertEquals(listOf("note", "ringer", "focus"), sorted(items))
    }

    @Test fun stopwatchFormat() {
        assertEquals("00:05", StopwatchState.format(5_400))
        assertEquals("1:01:01", StopwatchState.format(3_661_000))
    }
}
