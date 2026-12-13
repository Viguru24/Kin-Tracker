package com.example.ui.viewmodel

import android.app.Application
import android.content.Context
import android.provider.Settings
import com.example.data.ActivityLog
import com.example.data.AlertNotificationHelper
import com.example.data.AppConfig
import com.example.data.FamilyMember
import com.example.data.FamilyRepository
import com.example.data.GeoUtils
import com.example.data.SafeZone
import com.example.ui.CloudSyncManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.security.MessageDigest
import java.util.Locale
import java.util.UUID
import kotlin.math.hypot

internal class FamilyPreferencesDelegate(
    private val application: Application,
    private val repository: FamilyRepository,
    private val scope: CoroutineScope,
    private val uiEvents: MutableSharedFlow<String>,
    private val cloudSyncManager: CloudSyncManager,
    private val familyMembers: StateFlow<List<FamilyMember>>,
    private val safeZones: StateFlow<List<SafeZone>>,
    private val isUserSignedIn: MutableStateFlow<Boolean>,
    private val userDisplayName: MutableStateFlow<String>,
    private val userEmail: MutableStateFlow<String>,
    private val myDeviceName: MutableStateFlow<String>,
    private val myDeviceColor: MutableStateFlow<String>,
    private val myDeviceEmoji: MutableStateFlow<String>,
    private val myDevicePhone: MutableStateFlow<String>,
    private val myDevicePhotoPath: MutableStateFlow<String>,
    private val myDeviceUUID: MutableStateFlow<String>,
    private val groupSyncToken: MutableStateFlow<String>,
    private val activeGroupPinCode: MutableStateFlow<String>,
    private val activeGroupCreatorId: MutableStateFlow<String>,
    private val serverUrl: MutableStateFlow<String>,
    private val isCloudSyncEnabled: MutableStateFlow<Boolean>,
    private val isLocationPaused: MutableStateFlow<Boolean>,
    private val ghostModeExpiryTime: MutableStateFlow<Long>,
    private val isSimulationModeEnabled: MutableStateFlow<Boolean>,
    private val isWifeCloudSimulationEnabled: MutableStateFlow<Boolean>,
    private val hasCompletedOnboarding: MutableStateFlow<Boolean>,
    private val isCircleDigestReset: MutableStateFlow<Boolean>,
    private val isVoiceAnnouncementsEnabled: MutableStateFlow<Boolean>,
    private val notificationVolume: MutableStateFlow<Int>,
    private val isDepartureAlertsEnabled: MutableStateFlow<Boolean>,
    private val proximityAlertDistanceMeters: MutableStateFlow<Int>,
    private val homeLatFlow: MutableStateFlow<Double>,
    private val homeLngFlow: MutableStateFlow<Double>,
    private val homeRadiusFlow: MutableStateFlow<Double>,
    private val getIsHomeCalibrated: () -> Boolean,
    private val setIsHomeCalibrated: (Boolean) -> Unit,
    private val workLatFlow: MutableStateFlow<Double>,
    private val workLngFlow: MutableStateFlow<Double>,
    private val isWorkCalibratedFlow: MutableStateFlow<Boolean>,
    private val workRadiusFlow: MutableStateFlow<Double>,
    private val onLocalHomeRadiusUpdated: () -> Unit
) {
    fun savePreferences() {
        val prefs = application.getSharedPreferences("kintracker_prefs", Context.MODE_PRIVATE)
        prefs.edit().apply {
            putBoolean("isUserSignedIn", isUserSignedIn.value)
            putString("userDisplayName", userDisplayName.value)
            putString("userEmail", userEmail.value)
            putString("myDeviceName", myDeviceName.value)
            putString("myDeviceColor", myDeviceColor.value)
            putString("myDeviceEmoji", myDeviceEmoji.value)
            putString("myDeviceUUID", myDeviceUUID.value)
            putString("groupSyncToken", groupSyncToken.value)
            putBoolean("isCloudSyncEnabled", isCloudSyncEnabled.value)
            putBoolean("isLocationPaused", isLocationPaused.value)
            putBoolean("is_location_paused", isLocationPaused.value)
            putLong("ghostModeExpiryTime", ghostModeExpiryTime.value)
            putBoolean("isSimulationModeEnabled", isSimulationModeEnabled.value)
            putBoolean("isWifeCloudSimulationEnabled", isWifeCloudSimulationEnabled.value)
            putBoolean("hasCompletedOnboarding", hasCompletedOnboarding.value)
            putBoolean("isCircleDigestReset", isCircleDigestReset.value)
            putBoolean("isVoiceAnnouncementsEnabled", isVoiceAnnouncementsEnabled.value)
            putInt("notificationVolume", notificationVolume.value)
            putBoolean("isDepartureAlertsEnabled", isDepartureAlertsEnabled.value)
            putFloat("homeLat", homeLatFlow.value.toFloat())
            putFloat("homeLng", homeLngFlow.value.toFloat())
            putBoolean("isHomeCalibrated", getIsHomeCalibrated())
            putFloat("homeRadiusMeters", homeRadiusFlow.value.toFloat())
            putFloat("workLat", workLatFlow.value.toFloat())
            putFloat("workLng", workLngFlow.value.toFloat())
            putBoolean("isWorkCalibrated", isWorkCalibratedFlow.value)
            putFloat("workRadiusMeters", workRadiusFlow.value.toFloat())
            putString("myDevicePhone", myDevicePhone.value)
            putString("myDevicePhotoPath", myDevicePhotoPath.value)
            putString("activeGroupPinCode", activeGroupPinCode.value)
            putString("activeGroupCreatorId", activeGroupCreatorId.value)
            apply()
        }
    }

    fun loadPreferences() {
        val prefs = application.getSharedPreferences("kintracker_prefs", Context.MODE_PRIVATE)
        isUserSignedIn.value = prefs.getBoolean("isUserSignedIn", true)
        userDisplayName.value = prefs.getString("userDisplayName", "") ?: ""
        userEmail.value = prefs.getString("userEmail", "") ?: ""
        myDeviceName.value = prefs.getString("myDeviceName", "Dad") ?: "Dad"
        myDeviceColor.value = prefs.getString("myDeviceColor", "#10B981") ?: "#10B981"
        myDeviceEmoji.value = prefs.getString("myDeviceEmoji", "👨") ?: "👨"
        myDevicePhone.value = prefs.getString("myDevicePhone", "+447802436159") ?: "+447802436159"
        myDevicePhotoPath.value = prefs.getString("myDevicePhotoPath", "") ?: ""

        val hasSavedPrefs = prefs.contains("groupSyncToken") || prefs.contains("activeGroupPinCode")
        activeGroupPinCode.value = if (hasSavedPrefs) (prefs.getString("activeGroupPinCode", "") ?: "") else ""
        activeGroupCreatorId.value = prefs.getString("activeGroupCreatorId", "") ?: ""

        var dUuid = prefs.getString("myDeviceUUID", "") ?: ""
        if (dUuid.isBlank()) {
            val androidId = try {
                Settings.Secure.getString(application.contentResolver, Settings.Secure.ANDROID_ID)
            } catch (_: Exception) { "" }
            dUuid = if (!androidId.isNullOrBlank()) {
                val md5 = MessageDigest.getInstance("MD5").digest(androidId.toByteArray())
                md5.take(3).joinToString("") { "%02x".format(it) }
            } else {
                UUID.randomUUID().toString().substring(0, 6)
            }
            prefs.edit().putString("myDeviceUUID", dUuid).apply()
        }
        myDeviceUUID.value = dUuid

        val savedToken = if (hasSavedPrefs) (prefs.getString("groupSyncToken", "") ?: "") else ""
        serverUrl.value = AppConfig.getServerUrl(application)
        groupSyncToken.value = cloudSyncManager.convertToValidToken(savedToken)

        isCloudSyncEnabled.value = prefs.getBoolean("isCloudSyncEnabled", true)
        ghostModeExpiryTime.value = prefs.getLong("ghostModeExpiryTime", 0L)
        isLocationPaused.value = prefs.getBoolean("isLocationPaused", prefs.getBoolean("is_location_paused", false))
        isSimulationModeEnabled.value = prefs.getBoolean("isSimulationModeEnabled", false)
        isWifeCloudSimulationEnabled.value = prefs.getBoolean("isWifeCloudSimulationEnabled", false)
        hasCompletedOnboarding.value = prefs.getBoolean("hasCompletedOnboarding", false) || groupSyncToken.value.isNotBlank()
        isCircleDigestReset.value = prefs.getBoolean("isCircleDigestReset", false)
        isVoiceAnnouncementsEnabled.value = prefs.getBoolean("isVoiceAnnouncementsEnabled", false)
        notificationVolume.value = AlertNotificationHelper.getNotificationVolume(application)
        isDepartureAlertsEnabled.value = prefs.getBoolean("isDepartureAlertsEnabled", true)
        proximityAlertDistanceMeters.value = prefs.getInt("proximityAlertDistanceMeters", 400)
        homeLatFlow.value = prefs.getFloat("homeLat", AppConfig.DEFAULT_HOME_LAT.toFloat()).toDouble()
        homeLngFlow.value = prefs.getFloat("homeLng", AppConfig.DEFAULT_HOME_LNG.toFloat()).toDouble()
        setIsHomeCalibrated(prefs.getBoolean("isHomeCalibrated", true))
        homeRadiusFlow.value = prefs.getFloat("homeRadiusMeters", AppConfig.DEFAULT_HOME_RADIUS_METERS.toFloat()).toDouble()
        workLatFlow.value = prefs.getFloat("workLat", AppConfig.DEFAULT_WORK_LAT.toFloat()).toDouble()
        workLngFlow.value = prefs.getFloat("workLng", AppConfig.DEFAULT_WORK_LNG.toFloat()).toDouble()
        isWorkCalibratedFlow.value = prefs.getBoolean("isWorkCalibrated", false)
        workRadiusFlow.value = prefs.getFloat("workRadiusMeters", AppConfig.DEFAULT_WORK_RADIUS_METERS.toFloat()).toDouble()
    }

    fun setHomeToCurrentLocation() {
        scope.launch {
            val me = familyMembers.value.firstOrNull { it.id == "me" }
            if (me == null || (me.y == 0.0 && me.x == 0.0)) {
                uiEvents.emit("Waiting for GPS signal — please try again in a moment.")
                return@launch
            }

            val initialLat = me.y
            val initialLng = me.x
            homeLatFlow.value = initialLat
            homeLngFlow.value = initialLng
            setIsHomeCalibrated(true)
            savePreferences()
            uiEvents.emit("🏠 Home locked instantly to current GPS baseline! Refining accuracy in background...")

            scope.launch(Dispatchers.Default) {
                val samples = mutableListOf(Pair(initialLat, initialLng))
                repeat(7) {
                    delay(1000)
                    familyMembers.value.firstOrNull { it.id == "me" }?.let {
                        if (it.y != 0.0 && it.x != 0.0) {
                            samples.add(Pair(it.y, it.x))
                            homeLatFlow.value = samples.map { s -> s.first }.average()
                            homeLngFlow.value = samples.map { s -> s.second }.average()
                            savePreferences()
                        }
                    }
                }

                val maxDevM = samples.maxOf { (lat, lng) ->
                    hypot(lat - homeLatFlow.value, lng - homeLngFlow.value) * 111000.0
                }.toInt()
                val accStr = when {
                    maxDevM < 5 -> "±${maxDevM}m (excellent)"
                    maxDevM < 15 -> "±${maxDevM}m (good)"
                    else -> "±${maxDevM}m"
                }

                withContext(Dispatchers.Main) {
                    uiEvents.emit("✨ Telemetry Calibrated: Averaged ${samples.size} GPS readings — refined precision: $accStr")
                    repository.insertLog(
                        ActivityLog(
                            memberId = "me",
                            memberName = me.name,
                            actionText = "locked Home to refined averaged GPS fix (${String.format(Locale.US, "%.6f", homeLatFlow.value)}, ${String.format(Locale.US, "%.6f", homeLngFlow.value)}) — $accStr",
                            iconName = "home"
                        )
                    )
                }
            }
        }
    }

    fun saveCustomHome(lat: Double, lng: Double) {
        scope.launch {
            homeLatFlow.value = lat
            homeLngFlow.value = lng
            setIsHomeCalibrated(true)
            savePreferences()
            uiEvents.emit("Manual Home saved successfully!")
            repository.insertLog(
                ActivityLog(
                    memberId = "me",
                    memberName = familyMembers.value.firstOrNull { it.id == "me" }?.name ?: myDeviceName.value,
                    actionText = "updated manual Home landmarks to (${String.format(Locale.US, "%.5f", lat)}, ${String.format(Locale.US, "%.5f", lng)})",
                    iconName = "home"
                )
            )
        }
    }

    private fun isNearSchoolOrHome(lat: Double, lng: Double): Boolean {
        val zones = safeZones.value + listOf(GeoUtils.DEFAULT_WOODCOTE_HIGH_SCHOOL)
        val homeLat = homeLatFlow.value
        val homeLng = homeLngFlow.value
        val homeRadiusMeters = homeRadiusFlow.value
        return zones.any { z ->
            (z.iconName.equals("school", ignoreCase = true) || z.name.contains("school", ignoreCase = true)) &&
                GeoUtils.distanceMeters(lat, lng, z.latitude, z.longitude) <= maxOf(z.radiusMeters, 160.0) + 200.0
        } || (homeLat != 0.0 && GeoUtils.distanceMeters(lat, lng, homeLat, homeLng) <= (homeRadiusMeters + 150.0))
    }

    fun setWorkToCurrentLocation() {
        scope.launch {
            val me = familyMembers.value.firstOrNull { it.id == "me" }
            if (me == null || me.x == 0.0 || me.y == 0.0) {
                uiEvents.emit("⚠️ GPS lock required to calibrate Work location.")
                return@launch
            }
            if (isNearSchoolOrHome(me.y, me.x)) {
                uiEvents.emit("⚠️ Cannot set Work location within 400m of School or Home.")
                return@launch
            }
            workLatFlow.value = me.y
            workLngFlow.value = me.x
            isWorkCalibratedFlow.value = true
            savePreferences()
            uiEvents.emit("💼 Work Area set to current GPS: ${String.format(Locale.US, "%.4f, %.4f", workLatFlow.value, workLngFlow.value)}")
        }
    }

    fun setWorkLocation(lat: Double, lng: Double, radius: Double = AppConfig.DEFAULT_WORK_RADIUS_METERS) {
        if (isNearSchoolOrHome(lat, lng)) {
            scope.launch {
                uiEvents.emit("⚠️ Cannot set Work location within 400m of School or Home.")
            }
            return
        }
        workLatFlow.value = lat
        workLngFlow.value = lng
        workRadiusFlow.value = radius
        isWorkCalibratedFlow.value = true
        savePreferences()
        scope.launch {
            uiEvents.emit("💼 Work Area updated.")
        }
    }

    fun clearWorkLocation() {
        workLatFlow.value = 0.0
        workLngFlow.value = 0.0
        isWorkCalibratedFlow.value = false
        savePreferences()
        scope.launch {
            uiEvents.emit("Work Area cleared.")
        }
    }

    fun updateHomeRadius(radiusMeters: Double) {
        onLocalHomeRadiusUpdated()
        homeRadiusFlow.value = radiusMeters
        savePreferences()
    }

    fun updateWorkRadius(radiusMeters: Double) {
        workRadiusFlow.value = radiusMeters
        savePreferences()
    }
}
