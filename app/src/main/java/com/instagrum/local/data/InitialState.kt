package com.instagrum.local.data

import com.instagrum.local.model.*
import com.instagrum.local.simulation.GrowthPresets

object InitialState {
    fun create(now: Long) = AppState(
        schemaVersion = 2,
        profile = Profile(), settings = GrowthPresets.settings(GrowthPreset.NORMAL),
        lastSavedAt = now, lastSimulationAt = now, profileCreated = false
    )

    fun migrate(state: AppState): AppState {

        val base = if (state.schemaVersion < 2) state.copy(
            schemaVersion = 2,
            settings = state.settings.copy(backgroundActivity = true)
        ) else state
        // Never auto-launch media, camera, or live playback on a cold start.
        // Keep drafts and ordinary settings navigation intact.
        if (base.profileCreated) {
            val session = base.session
            val safe = if (session.screen == "settings") UiSession(screen = "settings") else UiSession()
            return base.copy(session = safe, settings = base.settings.validated())
        }
        return base.copy(
            settings = GrowthPresets.settings(GrowthPreset.NORMAL, base.settings),
            session = UiSession(), activeLive = null,
        )
    }
}
