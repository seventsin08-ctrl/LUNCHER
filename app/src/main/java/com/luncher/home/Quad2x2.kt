package com.luncher.home

import android.content.Context
import android.view.View
import android.view.ViewGroup

/**
 * A square box that lays out up to four children in an even 2×2 grid: equal padding on all
 * sides and the same gap between the columns and between the rows. Its size comes from the width
 * the parent gives it, so App Library cards stay centred and aligned on every screen size.
 */
class Quad2x2(context: Context, private val pad: Int, private val gap: Int) : ViewGroup(context) {

    /** Side length of one quadrant for a box of [size] px. Pure so it can be unit tested. */
    companion object {
        fun cellSize(size: Int, pad: Int, gap: Int): Int = ((size - 2 * pad - gap) / 2).coerceAtLeast(0)
        fun cellOffset(index: Int, pad: Int, gap: Int, cell: Int): Int = pad + index * (cell + gap)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val size = when (MeasureSpec.getMode(widthMeasureSpec)) {
            MeasureSpec.UNSPECIFIED -> suggestedMinimumWidth
            else -> MeasureSpec.getSize(widthMeasureSpec)
        }
        val cell = cellSize(size, pad, gap)
        val spec = MeasureSpec.makeMeasureSpec(cell, MeasureSpec.EXACTLY)
        for (i in 0 until childCount) getChildAt(i).measure(spec, spec)
        setMeasuredDimension(size, size)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val cell = cellSize(r - l, pad, gap)
        for (i in 0 until minOf(childCount, 4)) {
            val child = getChildAt(i)
            if (child.visibility == View.GONE) continue
            val x = cellOffset(i % 2, pad, gap, cell)
            val y = cellOffset(i / 2, pad, gap, cell)
            child.layout(x, y, x + cell, y + cell)
        }
    }
}
