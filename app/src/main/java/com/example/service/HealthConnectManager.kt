package com.example.service

import android.content.Context
import android.util.Log
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.SleepSessionRecord
import java.time.Instant
import java.time.ZoneId

object HealthConnectManager {

    val permissions = setOf(
        HealthPermission.getWritePermission(SleepSessionRecord::class)
    )

    fun isAvailable(context: Context): Boolean {
        return try {
            val status = HealthConnectClient.getSdkStatus(context)
            status == HealthConnectClient.SDK_AVAILABLE
        } catch (e: Throwable) {
            false
        }
    }

    suspend fun hasPermissions(context: Context): Boolean {
        if (!isAvailable(context)) return false
        return try {
            val client = HealthConnectClient.getOrCreate(context)
            val granted = client.permissionController.getGrantedPermissions()
            granted.containsAll(permissions)
        } catch (e: Throwable) {
            false
        }
    }

    suspend fun writeSleepSession(
        context: Context,
        startTimeMillis: Long,
        endTimeMillis: Long,
        notes: String = "Estimated sleep by SomnoDetect"
    ): Boolean {
        if (!isAvailable(context)) {
            Log.e("HealthConnect", "Health Connect is not available on this device")
            return false
        }
        if (!hasPermissions(context)) {
            Log.e("HealthConnect", "Health Connect permissions are not granted")
            return false
        }
        return try {
            Log.d("HealthConnect", "Writing Sleep Session record: $startTimeMillis to $endTimeMillis")
            val client = HealthConnectClient.getOrCreate(context)
            val startTime = Instant.ofEpochMilli(startTimeMillis)
            val endTime = Instant.ofEpochMilli(endTimeMillis)
            val startOffset = ZoneId.systemDefault().rules.getOffset(startTime)
            val endOffset = ZoneId.systemDefault().rules.getOffset(endTime)

            val record = SleepSessionRecord(
                startTime = startTime,
                startZoneOffset = startOffset,
                endTime = endTime,
                endZoneOffset = endOffset,
                title = "Sleep Session",
                notes = notes
            )
            client.insertRecords(listOf(record))
            Log.d("HealthConnect", "Successfully wrote Sleep Session to Health Connect")
            true
        } catch (e: Throwable) {
            Log.e("HealthConnect", "Failed to write sleep session to Health Connect", e)
            false
        }
    }
}
