package com.luncher.home

import android.app.Notification
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Which island activity an ongoing notification becomes — only from real notification fields. */
class LiveSourceTest {
    private fun d(pkg: String, cat: String? = null, ongoing: Boolean = true, words: String = "", max: Int = 0,
                  promoted: Boolean = false, chosen: Set<String> = emptySet(), clock: Boolean = false, nav: Boolean = false) =
        IslandServices.decide(pkg, cat, ongoing, words, max, promoted, chosen, false, clock, nav)

    @Test fun deliveryAndRidesAreRecognised() {
        assertEquals("delivery", d("com.grabtaxi.passenger"))
        assertEquals("delivery", d("com.global.foodpanda.android", max = 0))
        assertNull(d("com.grabtaxi.passenger", ongoing = false))
    }

    @Test fun specificKindsWinOverGeneric() {
        assertEquals("call", d("x.y", cat = Notification.CATEGORY_CALL, promoted = true))
        assertEquals("navigation", d("x.y", nav = true, promoted = true))
        assertEquals("progress", d("x.y", max = 100, promoted = true))
    }

    @Test fun genericLiveOnlyWhenPromotedOrChosen() {
        assertEquals("live", d("x.y", promoted = true))
        assertEquals("live", d("x.y", chosen = setOf("x.y")))
        assertNull(d("x.y"))
        assertNull(d("x.y", ongoing = false, chosen = setOf("x.y")))
    }

    @Test fun deliveryRanksWithNavigation() {
        assertEquals("navigation", IslandPriority.categoryOf("ongoing:delivery:k", false))
        assertEquals("notification", IslandPriority.categoryOf("ongoing:live:k", false))
    }
}
