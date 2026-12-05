package com.luncher.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** ODIN'S VAULT Realms: routing, isolation of keys, setup rules. Test codes only (never real owner codes). */
class RealmsTest {
    private val fast = KdfParams(8 * 1024, 1, 1)

    @Test fun realmKeysAreLookLayoutAndHiddenAppsButNeverVaultOrSharedData() {
        for (k in listOf("s_icon_style", "s_order", "widget_positions", "home_folders", "theme_active", "s_hidden_apps",
                "simple_was_s_sidebar", "s_simple", "s_icon_size")) assertTrue(k, Realms.isRealmKey(k))
        for (k in listOf("v_enabled", "v_activate_s", "realm_active", "reminders_v2", "s_version", "s_locked_apps",
                "timer_end_el", "gil_notes", "focus_mode", "pend_id")) assertFalse(k, Realms.isRealmKey(k))
    }

    @Test fun switchPlanTouchesOnlyRealmKeys() {
        val cur = mapOf<String, Any?>("s_icon_style" to "clear", "s_order" to "a|b", "v_enabled" to true, "reminders_v2" to "[]")
        val target = mapOf<String, Any?>("s_icon_style" to "tinted", "v_enabled" to false)
        val (removes, puts) = Realms.plan(cur, target)
        assertEquals(setOf("s_order"), removes)
        assertEquals(mapOf("s_icon_style" to "tinted"), puts)   // a snapshot can never carry Vault settings
    }

    @Test fun routeNeedsExactlyOneMatch() {
        assertEquals("r1", Realms.route(listOf("r1")))
        assertNull(Realms.route(emptyList()))
        assertNull(Realms.route(listOf("primary", "r2")))
    }

    @Test fun atMostThreeExtraRealmsWithStableIds() {
        assertEquals("r1", Realms.nextId(emptyList()))
        assertEquals("r2", Realms.nextId(listOf("r1", "r3")))
        assertNull(Realms.nextId(listOf("r1", "r2", "r3")))
        assertNotNull(Realms.validName(" "))
        assertNotNull(Realms.validName("x".repeat(25)))
        assertNull(Realms.validName("Emerald"))
    }

    @Test fun blankRealmIsSimpleModeWithNothingCopied() {
        val v = Realms.blankValues(Realms.palette("emerald"))
        assertEquals(true, v["s_simple"])
        for (k in Realms.simpleKeys) { assertEquals(false, v[k]); assertEquals(true, v["simple_was_$k"]) }
        assertFalse(v.containsKey("s_order")); assertFalse(v.containsKey("additional_widgets"))
        assertTrue(v.keys.all { Realms.isRealmKey(it) })
    }

    @Test fun copyAppearanceNeverCopiesPlacementsOrPrivateContent() {
        val src = mapOf<String, Any?>("s_icon_style" to "mono", "s_glass" to false, "s_order" to "a|b", "additional_widgets" to "x",
            "home_folders" to "f", "photo_1" to "content://p", "quote_text" to "q", "s_hidden_apps" to setOf("p"),
            "s_sidebar_apps" to "a", "v_enabled" to true, "s_sidebar" to true)
        val v = Realms.appearanceValues(src, Realms.palette("crimson"))
        assertEquals("mono", v["s_icon_style"]); assertEquals(false, v["s_glass"])
        for (k in listOf("s_order", "additional_widgets", "home_folders", "photo_1", "quote_text", "s_hidden_apps", "s_sidebar_apps", "v_enabled"))
            assertFalse(k, v.containsKey(k))
        assertEquals(true, v["s_simple"]); assertEquals(false, v["s_sidebar"]); assertEquals(true, v["simple_was_s_sidebar"])
    }

    @Test fun eachCodeOpensOnlyItsOwnRealm() {
        // Unrelated test codes, one record per realm, each with its own salt (as RealmStore stores them).
        val codes = mapOf("primary" to "583920", "r1" to "748215", "r2" to "306947")
        val recs = codes.mapValues { (_, c) ->
            VaultRecord.create(VaultSecretKind.PIN, VaultPolicy.canonicalPin(c), VaultKdf.random(32), null, null, 1, fast).first
        }
        assertEquals(3, recs.values.map { it.salt.toList() }.toSet().size)
        for ((id, c) in codes) {
            val hits = recs.filter { (_, r) -> r.verify(VaultPolicy.canonicalPin(c)) != null }.keys.toList()
            assertEquals(id, Realms.route(hits))
        }
        val wrong = recs.filter { (_, r) -> r.verify(VaultPolicy.canonicalPin("481516")) != null }.keys.toList()
        assertNull(Realms.route(wrong))
        // Same digits as a pattern are a different secret.
        assertNull(Realms.route(recs.filter { (_, r) -> r.verify(VaultPolicy.canonicalPattern(listOf(5, 8, 3, 9, 2))) != null }.keys.toList()))
    }

    @Test fun sameLayoutAsPrimaryCopiesEveryPlacementButNoSharedData() {
        val primary = mapOf<String, Any?>("s_order" to "a,b", "home_folders" to "[f]", "widget_positions" to "w", "additional_widgets" to "x",
            "s_hidden_apps" to "h", "s_icon_style" to "tinted", "s_simple" to false, "photo_7" to "content://p",
            ThemeStore.ACTIVE to "t1", Realms.ACTIVE_KEY to "primary", "v_lock" to true, "reminders" to "r")
        val v = Realms.layoutValues(primary)
        for (k in listOf("s_order", "home_folders", "widget_positions", "additional_widgets", "s_hidden_apps", "s_icon_style", "s_simple", "photo_7"))
            assertEquals(k, primary[k], v[k])
        assertFalse(ThemeStore.ACTIVE in v)
        assertFalse(Realms.ACTIVE_KEY in v)
        assertFalse("v_lock" in v)
        assertFalse("reminders" in v)
    }
}
