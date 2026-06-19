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
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import androidx.core.app.NotificationCompat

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
            
            // Fetch user preferences for daytime calculations
            val prefs = applicationContext.getSharedPreferences("SomnoDetectPrefs", Context.MODE_PRIVATE)
            val usualBedHour = prefs.getFloat("usual_bedtime_hour", 23f)
            val usualWakeHour = prefs.getFloat("usual_wake_hour", 7f)
            val minSleep = prefs.getFloat("minimum_sleep_hours", 6f)
            
            val calendar = java.util.Calendar.getInstance()
            calendar.timeInMillis = screenOffTime
            val hourOff = calendar.get(java.util.Calendar.HOUR_OF_DAY)
            
            // Determine if the screen off event occurred DEEP during their defined daytime (with a 2-hour buffer)
            val dayStart = (usualWakeHour + 2f) % 24f
            val dayEnd = if (usualBedHour - 2f < 0f) usualBedHour - 2f + 24f else usualBedHour - 2f
            
            val isDeepDaytime = if (dayEnd > dayStart) {
                hourOff >= dayStart && hourOff < dayEnd
            } else {
                hourOff >= dayStart || hourOff < dayEnd
            }

            if (lastSession != null) {
                val gapMs = screenOffTime - lastSession.screenOnTime
                
                // Merge conditions:
                // 1. Gap is < 45 minutes (was 2 hours, which was too aggressive and merged daytime usage)
                // 2. Wake motion of the LAST session was low (they didn't get out of bed)
                // 3. The new screen off event is NOT in deep daytime
                
                val isMiddleOfNightCheck = gapMs < (45 * 60 * 1000L) && lastSession.wakeMotion < 0.6f && !isDeepDaytime
                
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

            if (isDeepDaytime && blockDurationMs < 5 * 60 * 60 * 1000L) {
                Log.d("SleepProcessingWorker", "Discarded desk idle: Occurred safely deep outside usual sleep window (${usualBedHour} - ${usualWakeHour}) and duration < 5 hours.")
                return Result.success()
            } else if (ambientLight > 50f && blockDurationMs < 3 * 60 * 60 * 1000L) {
                // Secondary check for extremely bright environments + short duration
                Log.d("SleepProcessingWorker", "Discarded desk idle: High ambient light ($ambientLight lux) and duration < 3 hours.")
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
            
            val durationHours = session.estimatedDurationMinutes / 60f
            val isOptimal = durationHours >= minSleep
            sendMorningNotification(durationHours, isOptimal)

            return Result.success()
        } catch (e: Exception) {
            Log.e("SleepProcessingWorker", "Error estimating sleep in background worker", e)
            return Result.retry()
        }
    }

    private suspend fun syncToHealthConnect(startTime: Long, endTime: Long) {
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

    private fun sendMorningNotification(durationHours: Float, isOptimal: Boolean) {
        val notificationManager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        
        val hours = durationHours.toInt()
        val mins = ((durationHours - hours) * 60).toInt()
        val durationStr = "${hours}h ${mins}m"
        
        val title = "Good Morning!"
        val content = if (isOptimal) {
            "You slept for $durationStr. Optimal Recovery achieved."
        } else {
            "You slept for $durationStr. Insufficient Recovery."
        }
        
        // Launch main activity on tap
        val intent = Intent(applicationContext, Class.forName("com.example.MainActivity")).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
        }
        val pendingIntent = PendingIntent.getActivity(
            applicationContext, 0, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(applicationContext, "sleep_monitor_channel")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(content)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)

        notificationManager.notify(2002, builder.build())
    }
}
