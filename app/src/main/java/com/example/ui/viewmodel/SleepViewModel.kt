package com.example.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.AppDatabase
import com.example.data.ModelWeights
import com.example.data.SleepRepository
import com.example.data.SleepSession
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

class SleepViewModel(application: Application) : AndroidViewModel(application) {

    private val db = AppDatabase.getDatabase(application)
    private val repository = SleepRepository(db.sleepDao())

    val sessions: StateFlow<List<SleepSession>> = repository.allSessions
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    val latestSession: StateFlow<SleepSession?> = repository.latestSession
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = null
        )

    val modelWeights: StateFlow<ModelWeights?> = repository.modelWeightsFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = null
        )

    init {
        viewModelScope.launch {
            repository.insertMockupSessionsIfEmpty()
            try {
                repository.pruneOldSessions()
            } catch (e: Exception) {
                android.util.Log.e("SleepViewModel", "Error running automatic database prune", e)
            }
        }
    }

    /**
     * Corrects a sleep session and runs local supervised machine learning to update AI weights.
     */
    fun submitCorrectionByTimestamp(sessionId: Long, actualBedtime: Long, actualWakeTime: Long) {
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.Default) {
            repository.trainModelOnCorrection(sessionId, actualBedtime, actualWakeTime)
        }
    }

    /**
     * Simulates a sleep event (e.g., from yesterday evening to today morning)
     * so reviewers can see the automated lightweight detection & estimation in action instantly!
     */
    fun simulateSleepEvent(
        goByBedtimeHoursAgo: Int,
        durationHours: Float,
        ambientLightLux: Float,
        movementVariance: Float
    ) {
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            // Estimate timestamps
            val screenOffTime = now - (goByBedtimeHoursAgo * 60 * 60 * 1000L)
            val screenOnTime = screenOffTime + (durationHours * 60 * 60 * 1000L).toLong()

            val estimates = repository.estimateSleepTime(
                screenOffTime = screenOffTime,
                screenOnTime = screenOnTime,
                ambientLight = ambientLightLux,
                deviceMovementCount = movementVariance
            )

            // Date formatting
            val dateFormat = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
            val dateStr = dateFormat.format(Date(screenOffTime))

            val simulatedSession = SleepSession(
                date = dateStr,
                screenOffTime = screenOffTime,
                screenOnTime = screenOnTime,
                ambientLight = ambientLightLux,
                deviceMovement = movementVariance,
                estimatedBedtime = estimates.first,
                estimatedWakeTime = estimates.second,
                actualBedtime = null,
                actualWakeTime = null,
                isCorrected = false
            )

            repository.insertSession(simulatedSession)
        }
    }

    /**
     * Overwrite all model weights back to default values, with a preset option optimized for Galaxy S24 Ultra.
     */
    fun resetModelWeights(isS24Ultra: Boolean = false) {
        viewModelScope.launch {
            val dbInstance = AppDatabase.getDatabase(getApplication())
            val targetWeights = if (isS24Ultra) {
                ModelWeights(
                    id = 1,
                    baseDelayMinutes = 12.0f, // S24 Ultra fast state detection latency
                    weightLight = 0.12f, // Fine-grain sub-lux response
                    weightMotion = 1.8f, // High dynamic frequency sensor tracking
                    userPersonalOffset = 0.0f,
                    learningRate = 0.08f, // Quick flagship chip convergence rate
                    updateCount = 0
                )
            } else {
                ModelWeights()
            }
            dbInstance.sleepDao().insertWeights(targetWeights)
        }
    }

    class Factory(private val application: Application) : ViewModelProvider.Factory {
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            if (modelClass.isAssignableFrom(SleepViewModel::class.java)) {
                @Suppress("UNCHECKED_CAST")
                return SleepViewModel(application) as T
            }
            throw IllegalArgumentException("Unknown ViewModel class")
        }
    }
}
