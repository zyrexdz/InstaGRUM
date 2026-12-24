package com.instagrum.local.notifications

import android.content.Context
import android.os.Build
import android.os.PowerManager
import com.instagrum.local.model.AppState

/** Device-wide policy. Account-specific opt-outs always take precedence. */
enum class GrowthMode { SAVER, BALANCED, REALTIME }

object GrowthPower {
    private val quietScreens = setOf("create", "settings", "edit")
    const val PREFS = "growth_service"
    fun mode(context: Context): GrowthMode {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return when {
            prefs.getBoolean("enabled", false) -> GrowthMode.REALTIME
            prefs.getBoolean("saver", false) -> GrowthMode.SAVER
            else -> GrowthMode.BALANCED
        }
    }

    fun select(context: Context, choice: GrowthMode, eligible: Boolean): Boolean {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        fun persist(mode: GrowthMode) {
            prefs.edit().putBoolean("enabled", mode == GrowthMode.REALTIME)
                .putBoolean("saver", mode == GrowthMode.SAVER).apply()
        }
        persist(choice)
        val scheduler = LocalNotifications(context)
        try {
            if (choice == GrowthMode.REALTIME && eligible) GrowthService.start(context)
            else GrowthService.stop(context)
        } catch (ex: RuntimeException) {
            android.util.Log.w("InstaGRUM", "Service change restricted", ex)
            if (choice == GrowthMode.REALTIME) persist(GrowthMode.BALANCED)
        }
        try {
            scheduler.scheduleBackground(eligible)
        } catch (failure: IllegalStateException) {
            android.util.Log.w("InstaGRUM", "Periodic scheduling unavailable", failure)
            return false
        }
        return mode(context) == choice
    }

    fun constrained(context: Context): Boolean {
        val power = context.getSystemService(PowerManager::class.java) ?: return false
        return power.isPowerSaveMode || (Build.VERSION.SDK_INT >= 29 &&
            power.currentThermalStatus >= PowerManager.THERMAL_STATUS_MODERATE)
    }

    fun tickMs(state: AppState?, constrained: Boolean): Long? = when {
        state == null || !state.profileCreated || state.settings.paused || state.settings.frozen -> null
        state.activeLive != null -> if (constrained) 1_000L else 500L
        constrained || state.session.screen in quietScreens -> 2_000L
        else -> 1_000L
    }

    fun serviceMs(state: AppState?, constrained: Boolean): Long = when {
        constrained -> 300_000L
        state == null || !state.profileCreated || state.settings.paused || state.settings.frozen ||
            !state.settings.backgroundActivity -> 120_000L
        state.activeLive != null -> 15_000L
        else -> 60_000L
    }
}
