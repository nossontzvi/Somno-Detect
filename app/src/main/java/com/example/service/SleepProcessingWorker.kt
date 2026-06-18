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
 * Processes valid sleep block candidates and intelligently merges them or discards them.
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
        val wakeMotion = inputData.getFloat("wake_motion", 0.05f)

        if (screenOffTime == 0L || screenOnTime == 0L) {
            Log.e("SleepProcessingWorker", "Invalid input timestamps. Stopping task execution.")
            return Result.failure()
        }

        try {
            val db = AppDatabase.getDatabase(applicationContext)
            val repository = SleepRepository(db.sleepDao())

            val lastSession = db.sleepDao().getLatestSessionSync()
            
            // AI model estimation for the base block
            val (estimatedBedtime, estimatedWakeTime) = repository.estimateSleepTime(
                screenOffTime = screenOffTime,
                screenOnTime = screenOnTime,
                ambientLight = ambientLight,
                deviceMovementCount = deviceMotion
            )

            val dateFormat = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
            val sessionDate = dateFormat.format(Date(screenOffTime))

            if (lastSession != null) {
                val gapMs = screenOffTime - lastSession.screenOnTime
                
                // Merge conditions:
                // 1. Gap is < 2 hours
                // 2. Wake motion of the LAST session was low (they didn't get out of bed)
                // 3. Same calendar day (approx)
                
                val isMiddleOfNightCheck = gapMs < (2 * 60 * 60 * 1000L) && lastSession.wakeMotion < 0.6f
                
                if (isMiddleOfNightCheck) {
                    Log.d("SleepProcessingWorker", "Middle-of-night check detected! Merging with previous session.")
                    val updatedSession = lastSession.copy(
                        screenOnTime = screenOnTime,
                        wakeMotion = wakeMotion,
                        estimatedWakeTime = estimatedWakeTime // Extend the wake time
                    )
                    db.sleepDao().updateSession(updatedSession)
                    
                    syncToHealthConnect(updatedSession.estimatedBedtime, updatedSession.estimatedWakeTime)
                    return Result.success()
                }
            }

            // Not a merge. Check if it's a daytime desk idle that we should reject.
            val blockDurationMs = screenOnTime - screenOffTime
            if (ambientLight > 50f && blockDurationMs < 5 * 60 * 60 * 1000L) {
                // To safely detect daytime, we could check hour of day, but light + short duration is a good proxy.
                Log.d("SleepProcessingWorker", "Discarded desk idle: High ambient light ($ambientLight lux) and duration < 5 hours.")
                return Result.success()
            }

            // Valid new session
            val session = SleepSession(
                date = sessionDate,
                screenOffTime = screenOffTime,
                screenOnTime = screenOnTime,
                ambientLight = ambientLight,
                deviceMovement = deviceMotion,
                wakeMotion = wakeMotion,
                estimatedBedtime = estimatedBedtime,
                estimatedWakeTime = estimatedWakeTime,
                actualBedtime = null,
                actualWakeTime = null,
                isCorrected = false
            )

            val insertedId = repository.insertSession(session)
            Log.d("SleepProcessingWorker", "New Sleep session persisted with ID $insertedId!")

            try {
                repository.pruneOldSessions()
            } catch (e: Exception) {
                Log.e("SleepProcessingWorker", "Error executing automatic database pruning", e)
            }

            syncToHealthConnect(estimatedBedtime, estimatedWakeTime)

            return Result.success()
        } catch (e: Exception) {
            Log.e("SleepProcessingWorker", "Error estimating sleep in background worker", e)
            return Result.retry()
        }
    }

    private fun syncToHealthConnect(startTime: Long, endTime: Long) {
        val prefs = applicationContext.getSharedPreferences("SomnoDetectPrefs", Context.MODE_PRIVATE)
        val syncEnabled = prefs.getBoolean("health_connect_sync_enabled", true)
        if (syncEnabled) {
            try {
                if (HealthConnectManager.hasPermissions(applicationContext)) {
                    HealthConnectManager.writeSleepSession(
                        context = applicationContext,
                        startTimeMillis = startTime,
                        endTimeMillis = endTime,
                        notes = "Estimated Sleep Session via SomnoDetect"
                    )
                }
            } catch (hce: Exception) {
                Log.e("SleepProcessingWorker", "Failed to sync to Health Connect", hce)
            }
        }
    }
}
