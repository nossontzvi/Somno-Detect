package com.example.service

import android.content.Context
import android.content.SharedPreferences
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.util.Log
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.example.data.AppDatabase
import com.example.data.SleepRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.sqrt

/**
 * Battery-Efficient Sleep Tracking Core Engine.
 *
 * Avoids constant sensor-polling. Registers dynamic sensor listeners ONLY on action screen-off events,
 * and collects analytics for exactly 10 seconds before automatically unregistering.
 * Respects performance standards on the high-end Samsung Galaxy S24 Ultra Running One UI 6 & Android 14/15.
 */
object SleepTrackerManager {
    private const val TAG = "SleepTrackerManager"
    private const val PREFS_NAME = "SomnoDetectPrefs"
    private const val KEY_SCREEN_OFF_TIME = "screen_off_time"
    private const val KEY_AMBIENT_LIGHT = "ambient_light"
    private const val KEY_DEVICE_MOTION = "device_motion"
    private const val KEY_PENDING_WAKE_TIME = "pending_wake_time"

    private val mainScope = CoroutineScope(Dispatchers.Default)
    private var pendingAwakeJob: kotlinx.coroutines.Job? = null

    private fun getPrefs(context: Context): SharedPreferences {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    /**
     * Triggered on Intent.ACTION_SCREEN_OFF.
     * Starts a short 10-second capture of accelerometer and ambient light data.
     * Cancels pending wake up timer if within grace period.
     */
    fun onScreenOff(context: Context) {
        val appContext = context.applicationContext
        val prefs = getPrefs(appContext)
        val pendingWakeTime = prefs.getLong(KEY_PENDING_WAKE_TIME, 0L)

        if (pendingWakeTime != 0L) {
            // Cancel grace period timer: user locked screen again inside 20 minutes
            pendingAwakeJob?.cancel()
            prefs.edit().remove(KEY_PENDING_WAKE_TIME).apply()
            Log.d(TAG, "Screen OFF detected within 20-minute grace period. Continuing active sleep session. Cleared pending awake.")
            return
        }

        val screenOffTimestamp = System.currentTimeMillis()
        prefs.edit().putLong(KEY_SCREEN_OFF_TIME, screenOffTimestamp).apply()
        Log.d(TAG, "Screen OFF detected at $screenOffTimestamp. Initiating brief battery-efficient sensor diagnostics...")

        // Capture ambient light and movement for exactly 10 seconds, then immediately unregister
        mainScope.launch {
            val sensorManager = appContext.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
            if (sensorManager == null) {
                Log.e(TAG, "SensorManager not available on this device.")
                saveSensorReadings(appContext, 0f, 0f)
                return@launch
            }

            val lightSensor = sensorManager.getDefaultSensor(Sensor.TYPE_LIGHT)
            val accelSensor = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

            val prefs = appContext.getSharedPreferences("SomnoDetectPrefs", Context.MODE_PRIVATE)
            val movementThreshold = prefs.getFloat("sensor_movement_threshold", 0.05f)
            val darknessThreshold = prefs.getFloat("sensor_darkness_threshold", 5.0f)

            Log.d(TAG, "Starting calibration limits. Movement Threshold: $movementThreshold G, Darkness Threshold: $darknessThreshold Lux")

            val lightReadings = mutableListOf<Float>()
            var lastX = 0f
            var lastY = 0f
            var lastZ = 0f
            var totalMotionDelta = 0f
            var motionReadingCounts = 0

            val sensorListener = object : SensorEventListener {
                override fun onSensorChanged(event: SensorEvent?) {
                    if (event == null) return
                    when (event.sensor.type) {
                        Sensor.TYPE_LIGHT -> {
                            val lux = event.values.getOrNull(0) ?: 0f
                            // Apply baseline Darkness threshold filter
                            val adjustedLux = if (lux < darknessThreshold) 0f else lux
                            lightReadings.add(adjustedLux)
                        }
                        Sensor.TYPE_ACCELEROMETER -> {
                            val x = event.values.getOrNull(0) ?: 0f
                            val y = event.values.getOrNull(1) ?: 0f
                            val z = event.values.getOrNull(2) ?: 0f
                            
                            if (lastX != 0f || lastY != 0f || lastZ != 0f) {
                                val dx = x - lastX
                                val dy = y - lastY
                                val dz = z - lastZ
                                val delta = sqrt(dx * dx + dy * dy + dz * dz)
                                // Filter out low-level vibration noise from restless pets/vibrations
                                if (delta > movementThreshold) {
                                    totalMotionDelta += delta
                                    motionReadingCounts++
                                }
                            }
                            lastX = x
                            lastY = y
                            lastZ = z
                        }
                    }
                }

                override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
            }

            // Register sensor listeners with SENSOR_DELAY_NORMAL (extremely low battery consumption)
            if (lightSensor != null) {
                sensorManager.registerListener(sensorListener, lightSensor, SensorManager.SENSOR_DELAY_NORMAL)
            }
            if (accelSensor != null) {
                sensorManager.registerListener(sensorListener, accelSensor, SensorManager.SENSOR_DELAY_NORMAL)
            }

            // Let sensors sample for only 10 seconds to satisfy the battery-efficient rule
            delay(10000)

            // UNREGISTER IMMEDIATELY. Sensor listener is completely offline now.
            sensorManager.unregisterListener(sensorListener)
            Log.d(TAG, "Unregistered sensor listeners. Diagnostic complete.")

            // Process collected values
            val averageLight = if (lightReadings.isNotEmpty()) lightReadings.average().toFloat() else 0.5f // Default low lux at night
            val motionIndex = if (motionReadingCounts > 0) (totalMotionDelta / motionReadingCounts) else 0.05f

            Log.d(TAG, "Collected Screen Off metrics: Avg Light = $averageLight Lux, Motion Index = $motionIndex (variance delta)")
            saveSensorReadings(appContext, averageLight, motionIndex)
        }
    }

    private fun saveSensorReadings(context: Context, avgLight: Float, motionIndex: Float) {
        getPrefs(context).edit()
            .putFloat(KEY_AMBIENT_LIGHT, avgLight)
            .putFloat(KEY_DEVICE_MOTION, motionIndex)
            .apply()
    }

    /**
     * Triggered on Intent.ACTION_SCREEN_ON.
     * Starts a 20-minute grace period timer ("Pending Awake" state) to debounce brief midnight interactions.
     * Also triggers a dynamic 10-second sensor snapshot at the end of the session to estimate wake motion.
     * Remove continuous overnight accelerometer polling. Calculate the Restfulness Index ONLY using the discrete 10-second sensor snapshots at the start and end of the session.
     */
    fun onScreenOn(context: Context) {
        val screenOnTimestamp = System.currentTimeMillis()
        val prefs = getPrefs(context)
        val screenOffTimestamp = prefs.getLong(KEY_SCREEN_OFF_TIME, 0L)
        
        if (screenOffTimestamp == 0L) {
            Log.d(TAG, "Screen ON detected. No corresponding screen OFF found. Skipping.")
            return
        }

        Log.d(TAG, "Screen ON detected. Entering 'Pending Awake' grace state for 20 minutes (Debounce Mode).")
        
        // Persist pending awake trigger to support reboot/crash recovery
        prefs.edit().putLong(KEY_PENDING_WAKE_TIME, screenOnTimestamp).apply()

        pendingAwakeJob?.cancel()
        pendingAwakeJob = mainScope.launch {
            // Wait for 20 minutes Grace Period (1200000ms)
            delay(20 * 60 * 1000L)
            
            // Grace period expired! Officially finalize the sleep session
            finalizeSleepSession(context, screenOnTimestamp)
        }

        // Run a discrete 10-second sensor sweep on screen ON to get the end-of-session wake-up snapshot
        val appContext = context.applicationContext
        mainScope.launch {
            val sensorManager = appContext.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
            if (sensorManager == null) {
                return@launch
            }
            val accelSensor = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
            if (accelSensor != null) {
                val movementThreshold = prefs.getFloat("sensor_movement_threshold", 0.05f)
                var lastX = 0f
                var lastY = 0f
                var lastZ = 0f
                var totalMotionDelta = 0f
                var motionReadingCounts = 0

                val sensorListener = object : SensorEventListener {
                    override fun onSensorChanged(event: SensorEvent?) {
                        if (event == null) return
                        if (event.sensor.type == Sensor.TYPE_ACCELEROMETER) {
                            val x = event.values.getOrNull(0) ?: 0f
                            val y = event.values.getOrNull(1) ?: 0f
                            val z = event.values.getOrNull(2) ?: 0f
                            if (lastX != 0f || lastY != 0f || lastZ != 0f) {
                                val dx = x - lastX
                                val dy = y - lastY
                                val dz = z - lastZ
                                val delta = sqrt(dx * dx + dy * dy + dz * dz)
                                if (delta > movementThreshold) {
                                    totalMotionDelta += delta
                                    motionReadingCounts++
                                }
                            }
                            lastX = x
                            lastY = y
                            lastZ = z
                        }
                    }
                    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
                }

                try {
                    sensorManager.registerListener(sensorListener, accelSensor, SensorManager.SENSOR_DELAY_NORMAL)
                    delay(10000)
                } catch (e: Exception) {
                    Log.e(TAG, "Error sampling screen-on accelerometer", e)
                } finally {
                    sensorManager.unregisterListener(sensorListener)
                }

                val motionIndex = if (motionReadingCounts > 0) (totalMotionDelta / motionReadingCounts) else 0.05f
                prefs.edit().putFloat("device_motion_end", motionIndex).apply()
                Log.d(TAG, "Completed 10-second screen ON movement snapshot: $motionIndex")
            }
        }
    }

    /**
     * Clean and finalize the sleep session.
     * Prevents negative math bugs by discarding sessions shorter than 45 minutes total.
     */
    fun finalizeSleepSession(context: Context, finalScreenOnTime: Long) {
        val prefs = getPrefs(context)
        val screenOffTimestamp = prefs.getLong(KEY_SCREEN_OFF_TIME, 0L)
        
        if (screenOffTimestamp == 0L) {
            Log.d(TAG, "Cannot finalize sleep session: No screen-off stamp exists.")
            return
        }

        val elapsedMs = finalScreenOnTime - screenOffTimestamp
        val elapsedMinutes = elapsedMs / (60 * 1000)

        // Reset tracking states in shared preferences
        prefs.edit()
            .remove(KEY_SCREEN_OFF_TIME)
            .remove(KEY_PENDING_WAKE_TIME)
            .apply()

        Log.d(TAG, "Finalizing sleep session: Idle duration = $elapsedMinutes minutes.")

        // Minimum Sleep Validation Filter
        val isMinSleepEnabled = prefs.getBoolean("enable_minimum_sleep", true)
        if (isMinSleepEnabled) {
            val minimumSleepHours = prefs.getFloat("minimum_sleep_hours", 6.0f)
            val minSleepMinutes = (minimumSleepHours * 60).toLong()
            if (elapsedMinutes < minSleepMinutes) {
                Log.d(TAG, "Discarded sleep session: total duration ($elapsedMinutes mins) is less than configured minimum (${minSleepMinutes} mins).")
                return
            }
        } else {
            if (elapsedMinutes < 45) {
                Log.d(TAG, "Discarded sleep session: total duration ($elapsedMinutes mins) is less than 45 minutes (likely a daytime phone lock).")
                return
            }
        }

        val ambientLight = prefs.getFloat(KEY_AMBIENT_LIGHT, 0.5f)
        val motionStart = prefs.getFloat(KEY_DEVICE_MOTION, 0.05f)
        val motionEnd = prefs.getFloat("device_motion_end", 0.05f)

        // Calculate combined Restfulness Index ONLY using the discrete 10-second sensor snapshots at the start and end of the session
        val deviceMotion = (motionStart + motionEnd) / 2f
        prefs.edit().remove("device_motion_end").apply()

        // Distribute processing asynchronously in modern WorkManager to satisfy requirements
        val inputData = workDataOf(
            "screen_off_time" to screenOffTimestamp,
            "screen_on_time" to finalScreenOnTime,
            "ambient_light" to ambientLight,
            "device_motion" to deviceMotion
        )

        val workRequest = OneTimeWorkRequestBuilder<SleepProcessingWorker>()
            .setInputData(inputData)
            .build()

        try {
            WorkManager.getInstance(context.applicationContext).enqueue(workRequest)
            Log.d(TAG, "Enqueued SleepProcessingWorker to estimate sleep with WorkManager.")
        } catch (e: Throwable) {
            Log.e(TAG, "WorkManager enqueue failed. Falling back to direct coroutine processing.", e)
            val appContext = context.applicationContext
            mainScope.launch {
                try {
                    val db = AppDatabase.getDatabase(appContext)
                    val repository = SleepRepository(db.sleepDao())
                    val (estimatedBedtime, estimatedWakeTime) = repository.estimateSleepTime(
                        screenOffTime = screenOffTimestamp,
                        screenOnTime = finalScreenOnTime,
                        ambientLight = ambientLight,
                        deviceMovementCount = deviceMotion
                    )
                    val dateFormat = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.getDefault())
                    val sessionDate = dateFormat.format(java.util.Date(screenOffTimestamp))
                    val session = com.example.data.SleepSession(
                        date = sessionDate,
                        screenOffTime = screenOffTimestamp,
                        screenOnTime = finalScreenOnTime,
                        ambientLight = ambientLight,
                        deviceMovement = deviceMotion,
                        estimatedBedtime = estimatedBedtime,
                        estimatedWakeTime = estimatedWakeTime,
                        actualBedtime = null,
                        actualWakeTime = null,
                        isCorrected = false
                    )
                    repository.insertSession(session)
                    repository.pruneOldSessions()
                    Log.d(TAG, "Fallback processing completed. Session recorded successfully.")
                } catch (ex: Throwable) {
                    Log.e(TAG, "Failed fallback direct coroutine processing", ex)
                }
            }
        }
    }

    /**
     * Automatically recovers pending awake timer state on reboot or app start.
     */
    fun restoreTrackerState(context: Context) {
        val prefs = getPrefs(context)
        val screenOffTime = prefs.getLong(KEY_SCREEN_OFF_TIME, 0L)
        val pendingWakeTime = prefs.getLong(KEY_PENDING_WAKE_TIME, 0L)

        if (screenOffTime != 0L && pendingWakeTime != 0L) {
            val now = System.currentTimeMillis()
            val elapsedSinceWake = now - pendingWakeTime
            val gracePeriodMs = 20 * 60 * 1000L

            if (elapsedSinceWake >= gracePeriodMs) {
                // Timer already expired while database was offline, process immediately
                Log.d(TAG, "Restored state: Grace period expired during offline/reboot. Finalizing session now.")
                finalizeSleepSession(context, pendingWakeTime)
            } else {
                // Resume countdown for remaining milliseconds
                val remainingMs = gracePeriodMs - elapsedSinceWake
                Log.d(TAG, "Restored state: Grace period active. Countdown remaining: ${remainingMs / 1000} seconds.")
                pendingAwakeJob?.cancel()
                pendingAwakeJob = mainScope.launch {
                    delay(remainingMs)
                    finalizeSleepSession(context, pendingWakeTime)
                }
            }
        }
    }
}
