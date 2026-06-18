package com.example.service

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.example.data.AppDatabase
import com.example.data.SleepRepository
import com.example.data.SleepSession
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Modern Jetpack WorkManager CoroutineWorker.
 * Runs in the background with highest battery efficiency to generate sleep estimates
 * using on-device ML heuristics.
 */
class SleepProcessingWorker(
    context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        Log.d("SleepProcessingWorker", "Starting asynchronous sleep processing via WorkManager")

        val screenOffTime = inputData.getLong("screen_off_time", 0L)
        val screenOnTime = inputData.getLong("screen_on_time", 0L)
        val ambientLight = inputData.getFloat("ambient_light", 0.5f)
        val deviceMotion = inputData.getFloat("device_motion", 0.05f)

        if (screenOffTime == 0L || screenOnTime == 0L) {
            Log.e("SleepProcessingWorker", "Invalid input timestamps. Stopping task execution.")
            return Result.failure()
        }

        try {
            val db = AppDatabase.getDatabase(applicationContext)
            val repository = SleepRepository(db.sleepDao())

            // Core AI model estimation
            val (estimatedBedtime, estimatedWakeTime) = repository.estimateSleepTime(
                screenOffTime = screenOffTime,
                screenOnTime = screenOnTime,
                ambientLight = ambientLight,
                deviceMovementCount = deviceMotion
            )

            // Dynamic date representation (keyed on screen-off bedtime date)
            val dateFormat = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
            val sessionDate = dateFormat.format(Date(screenOffTime))

            val session = SleepSession(
                date = sessionDate,
                screenOffTime = screenOffTime,
                screenOnTime = screenOnTime,
                ambientLight = ambientLight,
                deviceMovement = deviceMotion,
                estimatedBedtime = estimatedBedtime,
                estimatedWakeTime = estimatedWakeTime,
                actualBedtime = null,
                actualWakeTime = null,
                isCorrected = false
            )

            val insertedId = repository.insertSession(session)
            Log.d(
                "SleepProcessingWorker",
                "Sleep session estimated & persisted with ID $insertedId! Sleep interval: ${Date(estimatedBedtime)} to ${Date(estimatedWakeTime)}"
            )

            // Automate background Room database logic to delete old sensor logs and sleep sessions older than 180 days.
            try {
                repository.pruneOldSessions()
            } catch (e: Exception) {
                Log.e("SleepProcessingWorker", "Error executing automatic database pruning in worker", e)
            }

            // Try to sync to Health Connect automatically if permissions are active and global sync is toggled ON
            val prefs = applicationContext.getSharedPreferences("SomnoDetectPrefs", android.content.Context.MODE_PRIVATE)
            val syncEnabled = prefs.getBoolean("health_connect_sync_enabled", true)
            if (syncEnabled) {
                try {
                    if (HealthConnectManager.hasPermissions(applicationContext)) {
                        HealthConnectManager.writeSleepSession(
                            context = applicationContext,
                            startTimeMillis = estimatedBedtime,
                            endTimeMillis = estimatedWakeTime,
                            notes = "Estimated Sleep Session via SomnoDetect background tracking (auto-synced)"
                        )
                    }
                } catch (hce: Exception) {
                    Log.e("SleepProcessingWorker", "Failed to sync to Health Connect in background worker", hce)
                }
            } else {
                Log.d("SleepProcessingWorker", "Health Connect background sync disabled in settings preferences.")
            }

            return Result.success()
        } catch (e: Exception) {
            Log.e("SleepProcessingWorker", "Error estimating sleep in background worker", e)
            return Result.retry()
        }
    }
}
