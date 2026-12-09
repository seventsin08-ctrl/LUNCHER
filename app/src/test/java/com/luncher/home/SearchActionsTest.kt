package com.luncher.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SearchActionsTest {
    @Test fun websiteAddresses() {
        assertEquals("https://example.com", SearchActions.webTarget("example.com"))
        assertEquals("https://news.example.org/a?b=1", SearchActions.webTarget(" news.example.org/a?b=1 "))
        assertEquals("http://example.com", SearchActions.webTarget("http://example.com"))
        assertEquals("HTTPS://Example.com/x", SearchActions.webTarget("HTTPS://Example.com/x"))
        assertNull(SearchActions.webTarget("messenger"))
        assertNull(SearchActions.webTarget("1.5"))           // math, not a site
        assertNull(SearchActions.webTarget("hello world.com"))
        assertNull(SearchActions.webTarget("ftp://example.com"))
        assertNull(SearchActions.webTarget("https://"))
        assertNull(SearchActions.webTarget(""))
    }

    @Test fun searchKeyChoosesSiteExactSoleOrWeb() {
        assertEquals(SearchActions.Go.Site("https://example.com"), SearchActions.goAction("example.com", listOf("Example")))
        assertEquals(SearchActions.Go.App(1), SearchActions.goAction("messenger", listOf("Messages", "Messenger")))
        assertEquals(SearchActions.Go.App(0), SearchActions.goAction("calc", listOf("Calculator")))
        assertEquals(SearchActions.Go.Web("mes"), SearchActions.goAction(" mes ", listOf("Messages", "Messenger")))
        assertEquals(SearchActions.Go.Web("weather"), SearchActions.goAction("weather", emptyList()))
        assertEquals(SearchActions.Go.None, SearchActions.goAction("  ", listOf("A")))
    }
}
