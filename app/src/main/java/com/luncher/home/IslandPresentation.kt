package com.luncher.home

/**
 * The single authority for what the over-apps Dynamic Island shows (pure, unit-tested).
 *
 * Every caller — rotation, games coming and going, the foreground app changing, settings, the
 * Vault, re-attaching the overlay — asks [decide] and applies the result. Activity data (timer
 * ticks, music, steps, notifications) is not an input: an update can never change which surface
 * is on screen, so it can never bring the top-centre island back while sideways.
 */
object IslandPresentation {
    enum class Look {
        /** Nothing at all: no island, no dock, no previews (Vault sealed / app opted out sideways). */
        NONE,
        /** The upright island at the top (portrait, or landscape with the dock turned off). */
        TOP,
        /** Sideways: only the right-edge dock; the top-centre island is fully suppressed. */
        DOCK
    }

    /**
     * @param sealed ODIN'S VAULT is sealed / awaiting its own code (or previews are private on the lock screen)
     * @param sideways the display is wider than tall right now (either landscape direction)
     * @param dockOn Settings › Landscape › dock (the user's toggle)
     * @param optedOut the app in front is on the "Hide the dock in" list
     */
    fun decide(sealed: Boolean, sideways: Boolean, dockOn: Boolean, optedOut: Boolean): Look = when {
        sealed -> Look.NONE
        !sideways -> Look.TOP
        !dockOn -> Look.TOP          // the user chose the classic island sideways
        optedOut -> Look.NONE        // dock hidden in this app: and no top-centre island either
        else -> Look.DOCK
    }

    /** A dock that couldn't be added (window refused) never falls back to the top-centre island. */
    fun afterAttach(wanted: Look, dockAttached: Boolean): Look =
        if (wanted == Look.DOCK && !dockAttached) Look.NONE else wanted
}
