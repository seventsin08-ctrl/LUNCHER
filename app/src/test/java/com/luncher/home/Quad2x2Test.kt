package com.luncher.home

import org.junit.Assert.assertEquals
import org.junit.Test

class Quad2x2Test {
    @Test fun quadrantsAreCentredWithEqualMargins() {
        for (size in listOf(300, 326, 357, 412, 520)) {
            val pad = 24; val gap = 20
            val cell = Quad2x2.cellSize(size, pad, gap)
            val leftMargin = Quad2x2.cellOffset(0, pad, gap, cell)
            val rightMargin = size - (Quad2x2.cellOffset(1, pad, gap, cell) + cell)
            // Integer rounding may leave at most 1px of difference between the two sides.
            assertEquals("size $size", leftMargin.toDouble(), rightMargin.toDouble(), 1.0)
            assertEquals(gap, Quad2x2.cellOffset(1, pad, gap, cell) - (leftMargin + cell))
        }
    }

    @Test fun neverNegative() {
        assertEquals(0, Quad2x2.cellSize(10, 12, 10))
    }
}
