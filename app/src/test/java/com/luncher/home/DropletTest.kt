package com.luncher.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DropletTest {
    @Test fun pressureFadesWithDistance() {
        assertEquals(1f, Droplet.strength(0f, 100f), 1e-6f)
        assertEquals(0f, Droplet.strength(100f, 100f), 1e-6f)
        assertEquals(0f, Droplet.strength(250f, 100f), 1e-6f)
        assertTrue(Droplet.strength(20f, 100f) > Droplet.strength(60f, 100f))
    }

    @Test fun squishIsSubtle() {
        assertEquals(0.93f, Droplet.pressedScale(1f), 1e-6f)
        assertEquals(1f, Droplet.pressedScale(0f), 1e-6f)
        assertEquals(0.93f, Droplet.pressedScale(5f), 1e-6f) // clamped
    }

    @Test fun waveTravelsOutward() {
        assertTrue(Droplet.waveDelay(300f, 3f) > Droplet.waveDelay(60f, 3f))
        assertEquals(420L, Droplet.waveDelay(100000f, 3f))
    }
}
