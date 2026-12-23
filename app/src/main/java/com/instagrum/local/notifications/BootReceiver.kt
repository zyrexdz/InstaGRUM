package com.instagrum.local.notifications

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        val enabled = context
            .getSharedPreferences("growth_service", Context.MODE_PRIVATE)
            .getBoolean("enabled", false)
        if (enabled) try {
            GrowthService.start(context)
        } catch (failure: IllegalStateException) {
            android.util.Log.w("InstaGRUM", "Background start restricted", failure)
        }
    }
}
