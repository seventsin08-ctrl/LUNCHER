package com.luncher.home

import org.junit.Assert.assertEquals
import org.junit.Test

class PanelRevealTest {
    @Test fun rowHiddenUntilItFitsWhole() {
        assertEquals(0f, PanelReveal.rowAlpha(100f, 120, 10f), 0f)   // cut off: hidden
        assertEquals(0f, PanelReveal.rowAlpha(120f, 120, 10f), 0f)   // just fits: starts
        assertEquals(0.5f, PanelReveal.rowAlpha(125f, 120, 10f), 1e-4f)
        assertEquals(1f, PanelReveal.rowAlpha(200f, 120, 10f), 0f)
    }

    @Test fun openPanelStaysOnUsersChoice() {
        // Microphone arrives while Calendar is open: Calendar stays.
        assertEquals("cal", PanelReveal.openPanel("cal", listOf("mic", "cal"), "mic"))
        // Calendar ended: falls back to the normal choice.
        assertEquals("mic", PanelReveal.openPanel("cal", listOf("mic"), "mic"))
        assertEquals("mic", PanelReveal.openPanel(null, listOf("mic"), "mic"))
    }
}
