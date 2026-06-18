package com.example.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log

/**
 * System BroadcastReceiver listening for device boots/reboots.
 *
 * Automatically restores dynamic battery-efficient sleep tracking listeners relative to the S24 Ultra ecosystem,
 * avoiding passive tracking losses when the device updates or clears memory.
 */
class SleepBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context?, intent: Intent?) {
        if (context == null || intent == null) return
        Log.d("SleepBootReceiver", "Boot broadcast received: ${intent.action}. Re-initializing dynamic system monitors.")
        
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) {
            SleepMonitoringService.startService(context)
            SleepTrackerManager.restoreTrackerState(context)
        }
    }
}
