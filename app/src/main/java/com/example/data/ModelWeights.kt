package com.example.data

import androidx.annotation.Keep
import androidx.room.Entity
import androidx.room.PrimaryKey

@Keep
@Entity(tableName = "model_weights")
data class ModelWeights(
    @PrimaryKey val id: Int = 1, // Singleton row
    val baseDelayMinutes: Float = 15.0f, // intercept (how long to fall asleep after screen off, default 15 min)
    val weightLight: Float = 0.2f, // extra delay penalty per lux unit (e.g., brighter room = longer to sleep)
    val weightMotion: Float = 1.5f, // extra delay penalty per motion variance unit (moving phone = active)
    val userPersonalOffset: Float = 0.0f, // static correction offset for user's chronic offset
    val learningRate: Float = 0.05f, // gradient descent alpha
    val updateCount: Int = 0, // tracks training iterations
    val wakeDelayMinutes: Float = 0.0f // user's personal morning lay-in-bed offset
)
