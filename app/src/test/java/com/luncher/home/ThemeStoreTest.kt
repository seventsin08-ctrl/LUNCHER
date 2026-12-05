package com.luncher.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeStoreTest {
    @Test fun lookAndLayoutBelongToTheTheme() {
        for (k in listOf("s_icon_style", "s_glass", "s_isl_land_dy", "s_order", "widget_positions", "additional_widgets",
                "home_folders", "photo_w1", "photo_bw_w1", "quote_x", "world_zones_3"))
            assertTrue(k, ThemeStore.isThemeKey(k))
    }

    @Test fun vaultRemindersTimersAndPrivacyNeverBelongToATheme() {
        for (k in listOf("v_enabled", "v_enforce", "v_pin_gate", "pend_id", "t_fail", "t_until", "bio_ct",
                "reminders_v2", "ios_reminders", "timer_end_el", "timer_paused", "s_hidden_apps", "s_locked_apps",
                "s_version", "theme_active", "focus_auto", "hello_done", "asked_contacts", "mig_202_simple", "unknown_key"))
            assertFalse(k, ThemeStore.isThemeKey(k))
    }

    @Test fun switchingRemovesOnlyThemeKeysAndKeepsGlobalData() {
        val current = mapOf<String, Any?>("s_icon_style" to "dark", "s_order" to "a,b", "v_enabled" to true,
            "reminders_v2" to "[...]", "timer_end_el" to 99L)
        val target = mapOf<String, Any?>("s_icon_style" to "clear")
        val (removes, puts) = ThemeStore.plan(current, target)
        assertEquals(setOf("s_order"), removes)
        assertEquals(mapOf("s_icon_style" to "clear"), puts)
    }

    @Test fun aThemeFileCanNeverWriteGlobalKeys() {
        val target = mapOf<String, Any?>("s_glass" to true, "v_enabled" to false, "reminders_v2" to "[]", "theme_active" to "x")
        val (_, puts) = ThemeStore.plan(emptyMap(), target)
        assertEquals(setOf("s_glass"), puts.keys)
    }

    @Test fun switchingAtoBandBackRestoresA() {
        val a = mapOf<String, Any?>("s_icon_style" to "dark", "s_order" to "a,b", "widget_positions" to "w")
        val b = mapOf<String, Any?>("s_icon_style" to "clear")
        fun applyTo(prefs: MutableMap<String, Any?>, t: Map<String, Any?>) {
            val (rm, put) = ThemeStore.plan(prefs, t); rm.forEach { prefs.remove(it) }; prefs.putAll(put)
        }
        val prefs = (a + mapOf("v_enabled" to true, "reminders_v2" to "keep")).toMutableMap()
        applyTo(prefs, b); applyTo(prefs, a)
        assertEquals(a + mapOf("v_enabled" to true, "reminders_v2" to "keep"), prefs)
    }
}
