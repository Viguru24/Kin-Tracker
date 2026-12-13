package com.example.ui.viewmodel

import android.app.Application
import android.content.Context
import android.location.Location
import com.example.data.ActivityLog
import com.example.data.FamilyMember
import com.example.data.FamilyRepository
import com.example.data.GeoUtils
import com.example.data.GeofenceMonitor
import com.example.data.SafeZone
import com.example.data.sync.SyncResolutionHelper
import com.example.ui.CloudSyncManager
import com.example.ui.ProximityEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.util.Locale

internal class FamilyLocationUpdater(
    private val application: Application,
    private val repository: FamilyRepository,
    private val scope: CoroutineScope,
    private val uiEvents: MutableSharedFlow<String>,
    private val cloudSyncManager: CloudSyncManager,
    private val proximityEngine: ProximityEngine,
    private val familyMembers: StateFlow<List<FamilyMember>>,
    private val safeZones: StateFlow<List<SafeZone>>,
    private val proximityAlertDistanceMeters: MutableStateFlow<Int>,
    private val myDeviceUUID: MutableStateFlow<String>,
    private val myDeviceName: MutableStateFlow<String>,
    private val getHomeLat: () -> Double,
    private val getHomeLng: () -> Double,
    private val getHomeRadiusMeters: () -> Double,
    private val getIsHomeCalibrated: () -> Boolean,
    private val setHomeCoords: (Double, Double, Boolean) -> Unit
) {
    fun setupCircleProximityMonitoring() {
        scope.launch {
            familyMembers.collect { membersList ->
                proximityEngine.evaluateProximity(
                    membersList = membersList,
                    homeLat = getHomeLat(),
                    homeLng = getHomeLng(),
                    proximityThresholdMeters = proximityAlertDistanceMeters.value,
                    myDeviceUUID = myDeviceUUID.value,
                    myDeviceName = myDeviceName.value
                )
            }
        }
    }

    fun setupSafeZoneGeofences() {
        scope.launch {
            val kPrefs = application.getSharedPreferences("kintracker_prefs", Context.MODE_PRIVATE)
            familyMembers.collect { members ->
                if (members.isEmpty()) return@collect
                val me = members.firstOrNull { it.id == "me" }
                val myLoc = if (me != null && me.x != 0.0 && me.y != 0.0) {
                    Location("GPS").apply {
                        latitude = me.y
                        longitude = me.x
                    }
                } else null

                GeofenceMonitor.evaluateGeofences(
                    context = application,
                    repository = repository,
                    prefs = kPrefs,
                    members = members,
                    myLocation = myLoc,
                    onUiEvent = { alertMsg ->
                        scope.launch {
                            uiEvents.emit(alertMsg)
                        }
                    }
                )
            }
        }
    }

    fun updateUserLocation(lat: Double, lng: Double, speed: Float, batteryLevel: Int, isCharging: Boolean) {
        scope.launch {
            val me = repository.getFamilyMembersOnce().firstOrNull { it.id == "me" }
                ?: familyMembers.value.firstOrNull { it.id == "me" }
                ?: return@launch
            val homeLat = getHomeLat()
            val homeLng = getHomeLng()
            val homeRadiusMeters = getHomeRadiusMeters()
            val distTotalKm = GeoUtils.fastDistanceKm(lat, lng, homeLat, homeLng)
            val currentSpeedMph = Math.round((speed * 2.23694f) * 10.0) / 10.0
            val isAtHome = GeoUtils.isWithinHomeGeofence(
                lat = lat,
                lng = lng,
                homeLat = homeLat,
                homeLng = homeLng,
                homeRadiusMeters = homeRadiusMeters,
                wasAlreadyAtHome = me.statusText.contains("At Home", ignoreCase = true),
                speedMph = currentSpeedMph
            )

            val matchedSafeZone = if (!isAtHome) {
                GeoUtils.matchSafeZone(
                    lat = lat,
                    lng = lng,
                    customZones = safeZones.value,
                    currentStatusText = me.statusText,
                    speedMph = currentSpeedMph
                )
            } else null
            val isAtSafeZone = matchedSafeZone != null && !isAtHome && currentSpeedMph < 3.5

            val targetX = when {
                isAtHome -> homeLng
                isAtSafeZone -> matchedSafeZone!!.longitude
                else -> lng
            }
            val targetY = when {
                isAtHome -> homeLat
                isAtSafeZone -> matchedSafeZone!!.latitude
                else -> lat
            }

            val prefs = application.getSharedPreferences("kintracker_prefs", Context.MODE_PRIVATE)
            val savedLocationSince = prefs.getLong("my_location_since", 0L)
            val anchorLat = prefs.getFloat("anchor_lat", 0f).toDouble()
            val anchorLng = prefs.getFloat("anchor_lng", 0f).toDouble()

            val distFromAnchorKm = if (anchorLat != 0.0 && anchorLng != 0.0) {
                Math.hypot((targetX - anchorLng) * 111.0 * Math.cos(Math.toRadians(targetY)), (targetY - anchorLat) * 111.0)
            } else 0.0

            val isMoving = if (isAtHome || isAtSafeZone) false else (currentSpeedMph >= 1.2 || distFromAnchorKm > 0.15)
            val now = System.currentTimeMillis()

            val resolvedLocationSince = if (isMoving) {
                prefs.edit()
                    .putLong("my_location_since", 0L)
                    .putFloat("anchor_lat", targetY.toFloat())
                    .putFloat("anchor_lng", targetX.toFloat())
                    .apply()
                0L
            } else if (isAtHome || isAtSafeZone) {
                if (savedLocationSince > 0L && distFromAnchorKm <= 0.20 && anchorLat != 0.0) {
                    savedLocationSince
                } else {
                    prefs.edit()
                        .putLong("my_location_since", now)
                        .putFloat("anchor_lat", targetY.toFloat())
                        .putFloat("anchor_lng", targetX.toFloat())
                        .apply()
                    now
                }
            } else if (distFromAnchorKm > 0.10 || savedLocationSince == 0L || anchorLat == 0.0) {
                prefs.edit()
                    .putLong("my_location_since", now)
                    .putFloat("anchor_lat", targetY.toFloat())
                    .putFloat("anchor_lng", targetX.toFloat())
                    .apply()
                now
            } else {
                savedLocationSince
            }

            val resolvedStatusText = when {
                isAtHome -> "At Home (Live GPS)"
                isAtSafeZone -> "At ${matchedSafeZone!!.name}"
                else -> "Live GPS tracking (${String.format(Locale.US, "%.2f", distTotalKm)} km away)"
            }

            repository.updateMember(
                me.copy(
                    x = targetX,
                    y = targetY,
                    batteryPercentage = batteryLevel,
                    isCharging = isCharging,
                    speedMph = if (isAtHome || isAtSafeZone) 0.0 else currentSpeedMph,
                    statusText = resolvedStatusText,
                    lastActive = System.currentTimeMillis(),
                    locationSince = resolvedLocationSince
                )
            )
        }
    }

    fun triggerManualGpsMockPreset(presetIndex: Int) {
        scope.launch {
            if (!getIsHomeCalibrated()) {
                setHomeCoords(37.7749, -122.4194, true)
            }
            val homeLat = getHomeLat()
            val homeLng = getHomeLng()
            val scale = 111000.0
            val cosLat = Math.cos(Math.toRadians(homeLat))
            var tLat = homeLat
            var tLng = homeLng
            var spd = 0f
            var st = "At Home"
            when (presetIndex) {
                1 -> { tLat = homeLat + (300.0 / scale); spd = 1.4f; st = "Walking (300m North)" }
                2 -> { tLng = homeLng + (1200.0 / (scale * cosLat)); spd = 11.2f; st = "Driving (1.2 km East)" }
                3 -> { tLat = homeLat - (2500.0 / scale); tLng = homeLng - (2500.0 / (scale * cosLat)); spd = 20.1f; st = "Away at Commute (3.5 km Southwest)" }
            }
            updateUserLocation(tLat, tLng, spd, 92, false)
            uiEvents.emit("Mock GPS Preset applied: $st")
        }
    }

    private fun safeZoneMetaPrefs() = application.getSharedPreferences("safe_zone_sync_meta", Context.MODE_PRIVATE)

    fun addSafeZone(zone: SafeZone) {
        scope.launch {
            repository.insertSafeZone(zone)
            SyncResolutionHelper.recordSafeZoneUpsert(safeZoneMetaPrefs(), zone.id)
            cloudSyncManager.triggerSyncNow(pullOnly = false, bypassThrottle = true)
            repository.insertLog(ActivityLog(memberId = "system", memberName = "System", actionText = "created safe zone: ${zone.name}", iconName = "check_in"))
            uiEvents.emit("Safe Zone ${zone.name} created successfully.")
        }
    }

    fun updateSafeZone(zone: SafeZone) {
        scope.launch {
            repository.insertSafeZone(zone)
            SyncResolutionHelper.recordSafeZoneUpsert(safeZoneMetaPrefs(), zone.id)
            cloudSyncManager.triggerSyncNow(pullOnly = false, bypassThrottle = true)
            uiEvents.emit("Safe Zone ${zone.name} updated.")
        }
    }

    fun removeSafeZone(zone: SafeZone) {
        scope.launch {
            repository.deleteSafeZone(zone)
            SyncResolutionHelper.recordSafeZoneDeletion(safeZoneMetaPrefs(), zone.id)
            cloudSyncManager.triggerSyncNow(pullOnly = false, bypassThrottle = true)
            repository.insertLog(ActivityLog(memberId = "system", memberName = "System", actionText = "deleted safe zone: ${zone.name}", iconName = "away"))
            uiEvents.emit("Safe Zone ${zone.name} deleted.")
        }
    }
}
