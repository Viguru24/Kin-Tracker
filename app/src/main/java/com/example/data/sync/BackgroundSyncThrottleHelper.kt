package com.example.data.sync

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.location.Location
import android.net.ConnectivityManager
import android.os.BatteryManager

/**
 * Battery-reading, adaptive cellular/Wi-Fi sync throttling, and stationary anchor
 * helpers for [com.example.data.BackgroundSyncProcessor].
 */
internal object BackgroundSyncThrottleHelper {

    fun readBatteryStatus(context: Context): Pair<Int, Boolean> {
        var batteryPct = 85
        var isCharging = false
        try {
            val batteryStatusIntent = context.registerReceiver(
                null,
                IntentFilter(Intent.ACTION_BATTERY_CHANGED)
            )
            if (batteryStatusIntent != null) {
                val level = batteryStatusIntent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                val scale = batteryStatusIntent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
                if (level >= 0 && scale > 0) {
                    batteryPct = level * 100 / scale
                }
                val status = batteryStatusIntent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
                isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                    status == BatteryManager.BATTERY_STATUS_FULL
            }
        } catch (_: Exception) {}
        return batteryPct to isCharging
    }

    fun shouldSkipSyncForBattery(
        context: Context,
        location: Location,
        batteryPct: Int,
        isCharging: Boolean,
        speedMph: Double,
        status: String,
        lastSyncTimestamp: Long,
        lastSyncLat: Double,
        lastSyncLng: Double,
        lastSyncBattery: Int,
        lastSyncCharging: Boolean?,
        lastSyncStatus: String
    ): Boolean {
        val now = System.currentTimeMillis()
        val timeSinceLastSync = now - lastSyncTimestamp

        val distMovedM = if (lastSyncLat != 0.0 && lastSyncLng != 0.0) {
            val x = (location.longitude - lastSyncLng) * 111000.0 * Math.cos(Math.toRadians(location.latitude))
            val y = (location.latitude - lastSyncLat) * 111000.0
            Math.hypot(x, y)
        } else 999.0

        val isMetered = try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            cm?.isActiveNetworkMetered == true
        } catch (_: Exception) {
            false
        }

        val hasStatusCategoryChanged = extractStatusCategory(status) != extractStatusCategory(lastSyncStatus)
        val isUserMovingFast = speedMph >= 0.8 || distMovedM >= 25.0

        val minMovingInterval = if (isMetered) 15_000L else 10_000L
        val isMovingThrottled = isUserMovingFast && timeSinceLastSync < minMovingInterval

        val minStationaryDist = if (isMetered) 30.0 else 25.0
        val hasMovedSignificantly = if (isUserMovingFast) distMovedM >= 15.0 else distMovedM >= minStationaryDist

        val hasBatteryChangedSignificantly = lastSyncBattery == -1 ||
            Math.abs(batteryPct - lastSyncBattery) >= 5 ||
            isCharging != lastSyncCharging
        val isHeartbeatDue = timeSinceLastSync >= 15 * 60 * 1000L

        if (!hasStatusCategoryChanged && !hasBatteryChangedSignificantly && !isHeartbeatDue) {
            if (!hasMovedSignificantly || isMovingThrottled) {
                return true
            }
        }
        return false
    }

    private fun extractStatusCategory(s: String): String {
        return when {
            s.startsWith("At Home") -> "HOME"
            s.startsWith("At ") -> s
            s.startsWith("Live GPS tracking") -> "TRANSIT"
            s.contains("Paused") -> "PAUSED"
            s.contains("ALARM") -> "ALARM"
            else -> s
        }
    }

    fun resolveStationaryAnchor(
        prefs: SharedPreferences,
        targetX: Double,
        targetY: Double,
        isAtHome: Boolean,
        isAtSafeZone: Boolean,
        speedMph: Double
    ): Long {
        val savedLocationSince = prefs.getLong("my_location_since", 0L)
        val anchorLat = prefs.getFloat("anchor_lat", 0f).toDouble()
        val anchorLng = prefs.getFloat("anchor_lng", 0f).toDouble()
        val distFromAnchorKm = if (anchorLat != 0.0 && anchorLng != 0.0) {
            Math.hypot(
                (targetX - anchorLng) * 111.0 * Math.cos(Math.toRadians(targetY)),
                (targetY - anchorLat) * 111.0
            )
        } else 0.0
        val isMoving = if (isAtHome || isAtSafeZone) false else (speedMph >= 1.2 || distFromAnchorKm > 0.15)
        val now = System.currentTimeMillis()

        if (isMoving) {
            prefs.edit()
                .putLong("my_location_since", 0L)
                .putFloat("anchor_lat", targetY.toFloat())
                .putFloat("anchor_lng", targetX.toFloat())
                .apply()
            return 0L
        }

        val shouldResetAnchor = if (isAtHome || isAtSafeZone) {
            !(savedLocationSince > 0L && distFromAnchorKm <= 0.20 && anchorLat != 0.0)
        } else {
            distFromAnchorKm > 0.10 || savedLocationSince == 0L || anchorLat == 0.0
        }

        return if (shouldResetAnchor) {
            prefs.edit()
                .putLong("my_location_since", now)
                .putFloat("anchor_lat", targetY.toFloat())
                .putFloat("anchor_lng", targetX.toFloat())
                .apply()
            now
        } else {
            savedLocationSince
        }
    }
}
