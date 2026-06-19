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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.sqrt

/**
 * Battery-Efficient Sleep Tracking Core Engine.
 *
 * Avoids constant sensor-polling. Registers dynamic sensor listeners ONLY on action screen-off 
 * and screen-on events for 10 seconds.
 * Relies on discrete raw block logging. Complex sleep merging happens at the repository level.
 */
object SleepTrackerManager {
    private const val TAG = "SleepTrackerManager"
    private const val PREFS_NAME = "SomnoDetectPrefs"
    private const val KEY_SCREEN_OFF_TIME = "screen_off_time"
    private const val KEY_AMBIENT_LIGHT = "ambient_light"
    private const val KEY_DEVICE_MOTION = "device_motion"

    private val mainScope = CoroutineScope(Dispatchers.Default)

    private fun getPrefs(context: Context): SharedPreferences {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    /**
     * Triggered on Intent.ACTION_SCREEN_OFF.
     * Starts a short 10-second capture of accelerometer and ambient light data.
     */
    fun onScreenOff(context: Context) {
        val appContext = context.applicationContext
        val prefs = getPrefs(appContext)

        val screenOffTimestamp = System.currentTimeMillis()
        prefs.edit().putLong(KEY_SCREEN_OFF_TIME, screenOffTimestamp).apply()
        Log.d(TAG, "Screen OFF detected at $screenOffTimestamp. Initiating brief battery-efficient sensor diagnostics...")

        val powerManager = appContext.getSystemService(Context.POWER_SERVICE) as android.os.PowerManager
        val wakeLock = powerManager.newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK, "SomnoDetect::SensorSweepWakeLock")
        wakeLock.acquire(15000L) // 15 seconds max safety timeout

        // Capture ambient light and movement for exactly 10 seconds, then immediately unregister
        mainScope.launch {
            try {
                val sensorManager = appContext.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
                if (sensorManager == null) {
                    Log.e(TAG, "SensorManager not available on this device.")
                    saveSensorReadings(appContext, 0f, 0f)
                    return@launch
                }

                val lightSensor = sensorManager.getDefaultSensor(Sensor.TYPE_LIGHT)
                val accelSensor = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

                val movementThreshold = prefs.getFloat("sensor_movement_threshold", 0.05f)
                val darknessThreshold = prefs.getFloat("sensor_darkness_threshold", 5.0f)

                val lightReadings = mutableListOf<Float>()
                var lastX = 0f; var lastY = 0f; var lastZ = 0f
                var totalMotionDelta = 0f; var motionReadingCounts = 0

                val sensorListener = object : SensorEventListener {
                    override fun onSensorChanged(event: SensorEvent?) {
                        if (event == null) return
                        when (event.sensor.type) {
                            Sensor.TYPE_LIGHT -> {
                                val lux = event.values.getOrNull(0) ?: 0f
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
                                    if (delta > movementThreshold) {
                                        totalMotionDelta += delta
                                        motionReadingCounts++
                                    }
                                }
                                lastX = x; lastY = y; lastZ = z
                            }
                        }
                    }
                    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
                }

                if (lightSensor != null) sensorManager.registerListener(sensorListener, lightSensor, SensorManager.SENSOR_DELAY_NORMAL)
                if (accelSensor != null) sensorManager.registerListener(sensorListener, accelSensor, SensorManager.SENSOR_DELAY_NORMAL)

                delay(10000)

                sensorManager.unregisterListener(sensorListener)
                Log.d(TAG, "Unregistered sensor listeners. Diagnostic complete.")

                val averageLight = if (lightReadings.isNotEmpty()) lightReadings.average().toFloat() else 0.5f
                val motionIndex = if (motionReadingCounts > 0) (totalMotionDelta / motionReadingCounts) else 0.05f

                Log.d(TAG, "Collected Screen Off metrics: Avg Light = $averageLight Lux, Motion Index = $motionIndex")
                saveSensorReadings(appContext, averageLight, motionIndex)
            } finally {
                if (wakeLock.isHeld) {
                    wakeLock.release()
                }
            }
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
     */
    fun onScreenOn(context: Context) {
        val screenOnTimestamp = System.currentTimeMillis()
        val prefs = getPrefs(context)
        val screenOffTimestamp = prefs.getLong(KEY_SCREEN_OFF_TIME, 0L)
        
        if (screenOffTimestamp == 0L) {
            Log.d(TAG, "Screen ON detected. No corresponding screen OFF found. Skipping.")
            return
        }

        val elapsedMs = screenOnTimestamp - screenOffTimestamp
        val elapsedMinutes = elapsedMs / (60 * 1000)

        // Clear tracking state so we don't double count
        prefs.edit().remove(KEY_SCREEN_OFF_TIME).apply()

        // Minimum Block Filter (45 mins). Shorter periods are ignored entirely.
        if (elapsedMinutes < 45) {
            Log.d(TAG, "Discarded sleep block: duration ($elapsedMinutes mins) is less than 45 mins.")
            return
        }

        Log.d(TAG, "Valid Sleep Block detected! Idle duration = $elapsedMinutes minutes. Capturing wake motion...")
        
        val appContext = context.applicationContext
        val ambientLight = prefs.getFloat(KEY_AMBIENT_LIGHT, 0.5f)
        val motionStart = prefs.getFloat(KEY_DEVICE_MOTION, 0.05f)

        // Run a discrete 10-second sensor sweep on screen ON to get the end-of-session wake-up snapshot
        mainScope.launch {
            val sensorManager = appContext.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
            var wakeMotionIndex = 0.05f

            if (sensorManager != null) {
                val accelSensor = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
                if (accelSensor != null) {
                    val movementThreshold = prefs.getFloat("sensor_movement_threshold", 0.05f)
                    var lastX = 0f; var lastY = 0f; var lastZ = 0f
                    var totalMotionDelta = 0f; var motionReadingCounts = 0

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
                                lastX = x; lastY = y; lastZ = z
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

                    wakeMotionIndex = if (motionReadingCounts > 0) (totalMotionDelta / motionReadingCounts) else 0.05f
                    Log.d(TAG, "Completed 10-second screen ON movement snapshot: wakeMotion = $wakeMotionIndex")
                }
            }

            // Dispatch to WorkManager
            val inputData = workDataOf(
                "screen_off_time" to screenOffTimestamp,
                "screen_on_time" to screenOnTimestamp,
                "ambient_light" to ambientLight,
                "device_motion" to motionStart,
                "wake_motion" to wakeMotionIndex
            )

            val workRequest = OneTimeWorkRequestBuilder<SleepProcessingWorker>()
                .setInputData(inputData)
                .build()

            try {
                WorkManager.getInstance(appContext).enqueue(workRequest)
                Log.d(TAG, "Enqueued SleepProcessingWorker to process raw sleep block.")
            } catch (e: Throwable) {
                Log.e(TAG, "WorkManager enqueue failed.", e)
            }
        }
    }

    /**
     * Recover state. Since we removed pending awake, we check for an abandoned screen_off_time.
     * If the service was killed during the night, the screen_on broadcast is missed.
     * When the user opens the app, this method detects the hanging session and manually forces a wake event!
     */
    fun restoreTrackerState(context: Context) {
        val prefs = getPrefs(context)
        val screenOffTime = prefs.getLong(KEY_SCREEN_OFF_TIME, 0L)
        if (screenOffTime > 0L) {
            Log.d(TAG, "Abandoned screen_off_time detected ($screenOffTime)! Forcing recovery onScreenOn event...")
            onScreenOn(context)
        }
    }
}
