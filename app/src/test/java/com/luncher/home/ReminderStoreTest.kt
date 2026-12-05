package com.luncher.home

import org.junit.Assert.assertEquals
import org.junit.Test

class ReminderStoreTest {
    @Test fun oneTitlePerLineInOrderWithDuplicatesKept() =
        assertEquals(listOf("Call back", "Plan tomorrow", "Call back"), ReminderStore.parseLines("Call back\n\n  Plan tomorrow \nCall back\n"))

    @Test fun tooLongLinesAreReportedByPosition() {
        val lines = listOf("ok", "x".repeat(ReminderStore.MAX_TITLE + 1), "fine")
        assertEquals(listOf(2), ReminderStore.tooLong(lines))
    }

    @Test fun roomNeverNegative() {
        assertEquals(ReminderStore.MAX_ITEMS, ReminderStore.room(0))
        assertEquals(0, ReminderStore.room(ReminderStore.MAX_ITEMS + 3))
    }

    @Test fun legacyListMigratesInOrderWithStatesAndUniqueIds() {
        val r = ReminderStore.legacyParse("0|Call back\n0|Plan tomorrow\n1|Drink water")
        assertEquals(listOf("Call back", "Plan tomorrow", "Drink water"), r.map { it.title })
        assertEquals(listOf(false, false, true), r.map { it.done })
        assertEquals(3, r.map { it.id }.toSet().size)
    }

    @Test fun sixRapidAddsKeepTheirOrder() {
        val typed = (1..6).map { "Task $it" }
        assertEquals(typed, ReminderStore.parseLines(typed.joinToString("\n")))
    }
}
