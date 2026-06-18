package com.example.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.util.Log

/**
 * System intent BroadcastReceiver.
 *
 * Listens for ACTION_SCREEN_OFF and ACTION_SCREEN_ON. Triggers highly optimized sensor
 * tracking and WorkManager dispatch flows to capture sleep events.
 */
class SleepDetectionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context?, intent: Intent?) {
        if (context == null || intent == null) return
        
        Log.d("SleepDetectionReceiver", "Received action intent: ${intent.action}")

        when (intent.action) {
            Intent.ACTION_SCREEN_OFF -> {
                SleepTrackerManager.onScreenOff(context)
            }
            Intent.ACTION_SCREEN_ON -> {
                SleepTrackerManager.onScreenOn(context)
            }
        }
    }

    companion object {
        private const val TAG = "SleepDetectionReceiver"
        private var isRegistered = false
        private var receiverInstance: SleepDetectionReceiver? = null

        /**
         * Safely registers the dynamic receiver on the Application Context to bypass Android 8.0+
         * background execution constraints.
         */
        fun register(context: Context) {
            if (isRegistered) {
                Log.d(TAG, "SleepDetectionReceiver is already registered. Skipping.")
                return
            }

            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_SCREEN_ON)
            }

            val appContext = context.applicationContext
            val receiver = SleepDetectionReceiver()
            
            try {
                // For Android 14+ / targetSdk 34+, we explicitly declare whether the receiver is exported or not.
                // Since this receiver listens ONLY to system broadcasts (ACTION_SCREEN_OFF/ACTION_SCREEN_ON), 
                // we register it as RECEIVER_EXPORTED to allow external system-level intents to be received safely.
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        appContext.registerReceiver(
                            receiver,
                            filter,
                            Context.RECEIVER_EXPORTED
                        )
                    } else {
                        appContext.registerReceiver(receiver, filter)
                    }
                } else {
                    appContext.registerReceiver(receiver, filter)
                }
                receiverInstance = receiver
                isRegistered = true
                Log.d(TAG, "SleepDetectionReceiver dynamically registered on Application Context successfully.")
            } catch (e: Exception) {
                Log.e(TAG, "Failed standard dynamic receiver registration, trying fallback to RECEIVER_NOT_EXPORTED", e)
                try {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        appContext.registerReceiver(
                            receiver,
                            filter,
                            Context.RECEIVER_NOT_EXPORTED
                        )
                        receiverInstance = receiver
                        isRegistered = true
                        Log.d(TAG, "SleepDetectionReceiver dynamically registered on Application Context as NOT_EXPORTED successfully.")
                    } else {
                        appContext.registerReceiver(receiver, filter)
                        receiverInstance = receiver
                        isRegistered = true
                        Log.d(TAG, "SleepDetectionReceiver dynamically registered on Application Context via legacy fallback successfully.")
                    }
                } catch (ex: Exception) {
                    Log.e(TAG, "Fell back entirely on dynamic registration failure", ex)
                }
            }
        }

        /**
         * Safely unregisters the receiver to prevent memory leaks if needed.
         */
        fun unregister(context: Context) {
            if (!isRegistered || receiverInstance == null) return

            try {
                context.applicationContext.unregisterReceiver(receiverInstance)
                receiverInstance = null
                isRegistered = false
                Log.d(TAG, "SleepDetectionReceiver dynamically unregistered successfully.")
            } catch (e: Exception) {
                Log.e(TAG, "Failed to unregister SleepDetectionReceiver", e)
            }
        }
    }
}
