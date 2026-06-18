package com.example.data

import androidx.annotation.Keep
import androidx.room.Entity
import androidx.room.PrimaryKey

@Keep
@Entity(tableName = "sleep_sessions")
data class SleepSession(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val date: String, // format: "yyyy-MM-dd"
    val screenOffTime: Long, // timestamp
    val screenOnTime: Long, // timestamp
    val ambientLight: Float, // ambient light lux level at screen off
    val deviceMovement: Float, // motion/shaking level (variance of accelerometer) at screen off
    val wakeMotion: Float = 0f, // motion/shaking level at screen on (used to detect if user got out of bed)
    val estimatedBedtime: Long, // AI-estimated bedtime timestamp
    val estimatedWakeTime: Long, // AI-estimated wake time timestamp
    val actualBedtime: Long? = null, // ground-truth bedtime entered by user
    val actualWakeTime: Long? = null, // ground-truth wake time entered by user
    val isCorrected: Boolean = false // user clicked edit and saved ground-truth
) {
    val estimatedDurationMinutes: Int
        get() = ((estimatedWakeTime - estimatedBedtime) / (1000 * 60)).toInt()

    val actualDurationMinutes: Int?
        get() = if (actualBedtime != null && actualWakeTime != null) {
            ((actualWakeTime!! - actualBedtime!!) / (1000 * 60)).toInt()
        } else {
            null
        }
}
