package com.example.data

import android.util.Log
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.firstOrNull
import kotlin.math.max
import kotlin.math.min

class SleepRepository(private val sleepDao: SleepDao) {

    val allSessions: Flow<List<SleepSession>> = sleepDao.getAllSessions()
    val latestSession: Flow<SleepSession?> = sleepDao.getLatestSession()
    val modelWeightsFlow: Flow<ModelWeights?> = sleepDao.getModelWeightsFlow()

    suspend fun getWeights(): ModelWeights {
        return sleepDao.getModelWeights() ?: ModelWeights().also {
            sleepDao.insertWeights(it)
        }
    }

    suspend fun insertSession(session: SleepSession): Long {
        return sleepDao.insertSession(session)
    }

    /**
     * Automatically prunes sleep sessions and their raw sensor indicators older than 180 days.
     * Keeps database lightweight and prevents infinite growth. Does not touch AI Model Weights.
     */
    suspend fun pruneOldSessions() {
        val hundredEightyDaysAgo = System.currentTimeMillis() - (180L * 24 * 60 * 60 * 1000L)
        sleepDao.deleteSessionsOlderThan(hundredEightyDaysAgo)
        Log.d("SleepRepository", "Database Pruning completed: removed sessions older than 180 days.")
    }

    suspend fun updateSession(session: SleepSession) {
        sleepDao.updateSession(session)
    }

    /**
     * Estimates sleep bedtime based on current model weights and captured screen characteristics.
     * Respects battery limits by performing light, stateless arithmetic calculations.
     */
    suspend fun estimateSleepTime(
        screenOffTime: Long,
        screenOnTime: Long,
        ambientLight: Float,
        deviceMovementCount: Float
    ): Pair<Long, Long> {
        val w = getWeights()
        
        // Bedtime = screen off + base delay + weight * light lux + weight * motion variance
        val lightContribution = w.weightLight * min(ambientLight, 100f) // Soft cap light impact
        val motionContribution = w.weightMotion * min(deviceMovementCount, 15f) // Soft cap motion impact
        val totalDelayMinutes = w.baseDelayMinutes + lightContribution + motionContribution + w.userPersonalOffset
        
        // Constrain total delay to realistic limits (at least 2 mins, max 3 hours)
        val constrainedDelayMinutes = max(2f, min(totalDelayMinutes, 180f))
        val delayMillis = (constrainedDelayMinutes * 60 * 1000).toLong()
        
        val estimatedBedtime = screenOffTime + delayMillis
        
        // Wake-up is very highly correlated with first screen interaction, minus learned wake delay
        val wakeDelayMillis = (max(0f, min(w.wakeDelayMinutes, 120f)) * 60 * 1000).toLong()
        val estimatedWakeTime = screenOnTime - wakeDelayMillis
        
        return Pair(estimatedBedtime, estimatedWakeTime)
    }

    /**
     * Performs an on-device Supervised Local Machine Learning Update (Delta Correction / Gradient Descent).
     *
     * Computes the error between estimated bedtime and actual user ground truth, then updates coefficients
     * to minimize mean squared error (MSE) locally and privately. Runs instantly and uses no network/CPU overhead,
     * maintaining extreme battery safety on the Galaxy S24 Ultra.
     */
    suspend fun trainModelOnCorrection(
        sessionId: Long,
        actualBedtime: Long,
        actualWakeTime: Long
    ) {
        val session = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            sleepDao.getLatestSessionSync()
        } ?: return
        if (session.id != sessionId) return

        val weights = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            getWeights()
        }
        val lr = weights.learningRate

        // Target elapsed time in minutes from screen off to actual sleep
        val elapsedActualMinutes = ((actualBedtime - session.screenOffTime) / (60 * 1000)).toFloat()
        
        // Predicted elapsed minutes based on model inputs (excluding userPersonalOffset first, or on entire estimate)
        val lightFeature = min(session.ambientLight, 100f)
        val motionFeature = min(session.deviceMovement, 15f)
        val predictedMinutes = weights.baseDelayMinutes + 
                (weights.weightLight * lightFeature) + 
                (weights.weightMotion * motionFeature) + 
                weights.userPersonalOffset

        // Prediction Error (Error = Actual - Predicted)
        val error = elapsedActualMinutes - predictedMinutes

        Log.d("SleepAI", "Training Model on feedback. Actual delay: ${elapsedActualMinutes}m, Predicted: ${predictedMinutes}m, Error: ${error}m")

        // Gradient descent step to update parameters: weight = weight + (learningRate * error * feature)
        var newBaseDelay = weights.baseDelayMinutes + (lr * error * 0.5f) // Bias / base intercept
        var newWeightLight = weights.weightLight + (lr * error * (lightFeature / 100.0f))
        var newWeightMotion = weights.weightMotion + (lr * error * (motionFeature / 10.0f))
        var newPersonalOffset = weights.userPersonalOffset + (lr * error * 0.3f)

        // Enforce physical constraints so parameters remain stable & plausible
        newBaseDelay = max(2.0f, min(newBaseDelay, 90.0f)) // Bedtime delay bounded between 2 min and 1.5 hours
        newWeightLight = max(0.0f, min(newWeightLight, 8.0f)) // Positive impact (brighter room = longer time to sleep)
        newWeightMotion = max(0.0f, min(newWeightMotion, 15.0f)) // Positive impact (more movement = longer time to sleep)
        newPersonalOffset = max(-120.0f, min(newPersonalOffset, 120.0f)) // General adjustment within 2 hours

        // Wake Delay Training (Actual Wake time is usually BEFORE screen turns on)
        val elapsedWakeMinutes = ((session.screenOnTime - actualWakeTime) / (60 * 1000)).toFloat()
        val wakeError = elapsedWakeMinutes - weights.wakeDelayMinutes
        var newWakeDelay = weights.wakeDelayMinutes + (lr * wakeError * 0.3f)
        newWakeDelay = max(0.0f, min(newWakeDelay, 120.0f)) // Max 2 hours lying in bed

        val updatedWeights = weights.copy(
            baseDelayMinutes = newBaseDelay,
            weightLight = newWeightLight,
            weightMotion = newWeightMotion,
            userPersonalOffset = newPersonalOffset,
            wakeDelayMinutes = newWakeDelay,
            updateCount = weights.updateCount + 1
        )

        // Save updated weights and session via Dispatchers.IO
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            sleepDao.insertWeights(updatedWeights)
            
            // Save the session as corrected
            val updatedSession = session.copy(
                actualBedtime = actualBedtime,
                actualWakeTime = actualWakeTime,
                isCorrected = true
            )
            sleepDao.updateSession(updatedSession)
        }

        Log.d("SleepAI", "AI weights configured. BaseDelay: $newBaseDelay, WeightLight: $newWeightLight, WeightMotion: $newWeightMotion, UserOffset: $newPersonalOffset")
    }

    /**
     * Insert a template mockup session if no sessions exist, aiding design visualization and tests
     */
    suspend fun insertMockupSessionsIfEmpty() {
        val count = sleepDao.getSessionsCountSync()
        if (count == 0) {
            val now = System.currentTimeMillis()
            val dayMillis = 24 * 60 * 60 * 1000L
            
            // Yesterdays sleep: screenOff at 11:15 PM, screenOn at 7:05 AM
            val yesterdayScreenOff = now - dayMillis - (7 * 60 + 45) * 60 * 1000L
            val yesterdayScreenOn = now - dayMillis
            val estPair = estimateSleepTime(yesterdayScreenOff, yesterdayScreenOn, 1.2f, 0.4f)
            
            sleepDao.insertSession(
                SleepSession(
                    date = "2026-05-23",
                    screenOffTime = yesterdayScreenOff,
                    screenOnTime = yesterdayScreenOn,
                    ambientLight = 1.2f,
                    deviceMovement = 0.4f,
                    wakeMotion = 0.8f,
                    estimatedBedtime = estPair.first,
                    estimatedWakeTime = estPair.second,
                    actualBedtime = null,
                    actualWakeTime = null,
                    isCorrected = false
                )
            )
        }
    }
}
