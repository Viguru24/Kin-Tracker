package com.example.data

import android.content.Context
import android.content.SharedPreferences
import android.location.Location
import com.example.data.sync.BackgroundMemberIngestor
import com.example.data.sync.BackgroundSyncThrottleHelper
import com.example.data.sync.CloudMemberPayloadFilter
import com.example.data.sync.SyncResolutionHelper
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.Locale
import java.util.UUID

object BackgroundSyncProcessor {
    private val cloudService = CloudSyncService.create()
    private val moshi = Moshi.Builder().add(KotlinJsonAdapterFactory()).build()
    private val payloadAdapter = moshi.adapter(CloudGroupPayload::class.java)

    @Volatile private var lastSyncTimestamp = 0L
    @Volatile private var lastSyncLat = 0.0
    @Volatile private var lastSyncLng = 0.0
    @Volatile private var lastSyncBattery = -1
    @Volatile private var lastSyncCharging: Boolean? = null
    @Volatile private var lastSyncStatus = ""

    suspend fun processLocationUpdate(context: Context, location: Location, forceSync: Boolean = false) {
        val database = AppDatabase.getDatabase(context.applicationContext)
        val repository = FamilyRepository(database.familyDao())
        val (batteryPct, isCharging) = BackgroundSyncThrottleHelper.readBatteryStatus(context)

        val prefs = context.getSharedPreferences("kintracker_prefs", Context.MODE_PRIVATE)
        val homeLat = prefs.getFloat("homeLat", AppConfig.DEFAULT_HOME_LAT.toFloat()).toDouble()
        val homeLng = prefs.getFloat("homeLng", AppConfig.DEFAULT_HOME_LNG.toFloat()).toDouble()

        val me = repository.getFamilyMembersOnce().firstOrNull { it.id == "me" } ?: return

        val xDistanceKm = (location.longitude - homeLng) * 111.0 * Math.cos(Math.toRadians(homeLat))
        val yDistanceKm = (location.latitude - homeLat) * 111.0
        val distanceTotalKm = Math.hypot(xDistanceKm, yDistanceKm)
        val distanceMeters = distanceTotalKm * 1000.0
        val accuracyMeters = if (location.hasAccuracy()) location.accuracy.toDouble() else 20.0
        val speedMph = Math.round((location.speed * 2.23694f) * 10.0) / 10.0
        val homeRadiusSetting = prefs.getFloat("homeRadiusMeters", AppConfig.DEFAULT_HOME_RADIUS_METERS.toFloat()).toDouble()
        val wasAtHome = me.statusText.contains("At Home", ignoreCase = true)
        val isAtHome = (homeLat != 0.0 || homeLng != 0.0) && GeoUtils.isDistanceWithinHomeGeofence(
            distanceMeters = distanceMeters,
            homeRadiusMeters = homeRadiusSetting,
            wasAlreadyAtHome = wasAtHome,
            speedMph = speedMph,
            accuracyMeters = accuracyMeters
        )
        val customSafeZones = try { repository.getAllSafeZonesOnce() } catch (_: Exception) { emptyList() }
        val matchedSelfZone = if (!isAtHome) {
            GeoUtils.matchSafeZone(
                lat = location.latitude,
                lng = location.longitude,
                customZones = customSafeZones,
                currentStatusText = me.statusText,
                speedMph = speedMph
            )
        } else null
        val isAtSafeZone = matchedSelfZone != null && !isAtHome && speedMph < 3.5

        val status = when {
            isAtHome -> "At Home (Live GPS)"
            isAtSafeZone -> "At ${matchedSelfZone!!.name}"
            else -> "Live GPS tracking (${String.format(Locale.US, "%.2f", distanceTotalKm)} km away)"
        }
        val resolvedSelfX = when {
            isAtHome -> homeLng
            isAtSafeZone -> matchedSelfZone!!.longitude
            else -> location.longitude
        }
        val resolvedSelfY = when {
            isAtHome -> homeLat
            isAtSafeZone -> matchedSelfZone!!.latitude
            else -> location.latitude
        }
        val resolvedSelfSpeed = if (isAtHome || isAtSafeZone) 0.0 else speedMph

        repository.updateMember(
            me.copy(
                x = resolvedSelfX,
                y = resolvedSelfY,
                batteryPercentage = batteryPct,
                isCharging = isCharging,
                speedMph = resolvedSelfSpeed,
                statusText = status
            )
        )
        repository.recordBreadcrumbThrottled(
            memberId = "me",
            latitude = resolvedSelfY,
            longitude = resolvedSelfX,
            speedMph = resolvedSelfSpeed
        )
        if (!isAtHome && !isAtSafeZone) {
            InertialActivityDetector.maybeSampleBurst(context, speedMph)
            RailwayTransitDetector.checkRailwayCorridorAsync("me", location.latitude, location.longitude, speedMph)
        }

        backgroundCloudSync(context, repository, prefs, location, batteryPct, isCharging, speedMph, status, forceSync)
    }

    private suspend fun backgroundCloudSync(
        context: Context,
        repository: FamilyRepository,
        prefs: SharedPreferences,
        location: Location,
        batteryPct: Int,
        isCharging: Boolean,
        speedMph: Double,
        status: String,
        forceSync: Boolean = false
    ) {
        if (BackgroundLocationService.isInForeground && !forceSync) return
        val isCloudSyncEnabled = prefs.getBoolean("isCloudSyncEnabled", true)
        val token = resolveActiveSyncToken(repository, prefs)
        if (!isCloudSyncEnabled || !SyncResolutionHelper.isValidSyncToken(token)) return

        if (!forceSync && BackgroundSyncThrottleHelper.shouldSkipSyncForBattery(
                context, location, batteryPct, isCharging, speedMph, status,
                lastSyncTimestamp, lastSyncLat, lastSyncLng, lastSyncBattery, lastSyncCharging, lastSyncStatus
            )
        ) {
            return
        }

        val myName = prefs.getString("myDeviceName", "Dad") ?: "Dad"
        val myColor = prefs.getString("myDeviceColor", "#10B981") ?: "#10B981"
        val myEmoji = prefs.getString("myDeviceEmoji", "👨") ?: "👨"
        var dUuid = prefs.getString("myDeviceUUID", "") ?: ""
        if (dUuid.isBlank()) {
            dUuid = UUID.randomUUID().toString().substring(0, 6)
            prefs.edit().putString("myDeviceUUID", dUuid).apply()
        }

        try {
            val lastActiveTimestamp = System.currentTimeMillis()
            val myCloudId = SyncResolutionHelper.buildMyCloudId(myName, dUuid)

            val response = cloudService.getGroupData(token)
            var payload: CloudGroupPayload? = null
            var fetchSuccess = false
            var liveServerFetchSuccess = false

            if (response.isSuccessful) {
                val jsonString = response.body()?.string() ?: ""
                if (jsonString.isNotBlank() && jsonString != "null" && jsonString != "{}") {
                    try { payload = payloadAdapter.fromJson(jsonString) } catch (_: Exception) {}
                }
                fetchSuccess = true
                liveServerFetchSuccess = (payload != null)
            } else if (response.code() == 404) {
                fetchSuccess = true
            }
            if (!fetchSuccess) return

            syncAlarmState(context, payload, myCloudId, dUuid, myName, lastActiveTimestamp)

            val myEntry = payload?.members?.values?.firstOrNull {
                SyncResolutionHelper.isMyCloudEntry(it, myCloudId, dUuid, myName)
            }
            if (myEntry != null && myEntry.name.isNotBlank() && !myEntry.name.trim().equals(myName.trim(), ignoreCase = false)) {
                val newSyncedName = myEntry.name.trim()
                prefs.edit().putString("myDeviceName", newSyncedName).apply()
                repository.getFamilyMembersOnce().firstOrNull { it.id == "me" }?.let {
                    repository.updateMember(it.copy(name = newSyncedName))
                }
            }
            if (myEntry != null && myEntry.isLocationPaused) {
                prefs.edit().putBoolean("isLocationPaused", true).putBoolean("is_location_paused", true).apply()
                BackgroundLocationService.stopService(context)
                return
            }

            val prefsHomeLat = prefs.getFloat("homeLat", AppConfig.DEFAULT_HOME_LAT.toFloat()).toDouble()
            val prefsHomeLng = prefs.getFloat("homeLng", AppConfig.DEFAULT_HOME_LNG.toFloat()).toDouble()
            val customSafeZones = try { repository.getAllSafeZonesOnce() } catch (_: Exception) { emptyList() }
            val myCloudMember = buildSelfCloudMember(
                context, prefs, location, status, speedMph, batteryPct, isCharging,
                myCloudId, myName, myColor, myEmoji, lastActiveTimestamp, prefsHomeLat, prefsHomeLng, customSafeZones
            )

            val deletionPrefs = context.getSharedPreferences("shopping_deletions", Context.MODE_PRIVATE)
            val shoppingSyncResult = SyncResolutionHelper.syncShoppingListWithDatabase(
                repository = repository,
                deletionPrefs = deletionPrefs,
                incomingShoppingItems = payload?.shoppingItems ?: emptyList(),
                incomingDeletions = payload?.deletedShoppingItems ?: emptyMap()
            )
            val safeZoneMetaPrefs = context.getSharedPreferences("safe_zone_sync_meta", Context.MODE_PRIVATE)
            val safeZoneSyncResult = SyncResolutionHelper.syncSafeZonesWithDatabase(
                repository = repository,
                metaPrefs = safeZoneMetaPrefs,
                incomingZones = payload?.safeZones ?: emptyList(),
                incomingDeletions = payload?.deletedSafeZones ?: emptyMap()
            )
            val syncedCustomSafeZones = try { repository.getAllSafeZonesOnce() } catch (_: Exception) { customSafeZones }

            val updatedMembers = payload?.members?.toMutableMap() ?: mutableMapOf()
            payload?.members?.values?.forEach { cloudM ->
                RoomAudioStreamManager.registerMemberAudioState(cloudM.id, cloudM.localIp, cloudM.isAudioTransmitter, cloudM.name)
            }

            val deletedMembersPrefs = context.getSharedPreferences("deleted_members", Context.MODE_PRIVATE)
            val keysToRemove = updatedMembers.filter { entry ->
                val entryId = entry.key
                val isMyOldDeviceKey = entryId != myCloudId && entryId.endsWith("_$dUuid")
                val isOldMock = entryId.contains("abc123") || entryId.startsWith("mock_")
                val isExplicitlyDeleted = entryId != myCloudId && !entryId.endsWith("_$dUuid") &&
                    (deletedMembersPrefs.getBoolean("deleted_$entryId", false) ||
                        deletedMembersPrefs.getBoolean("deleted_member_$entryId", false))
                isMyOldDeviceKey || isExplicitlyDeleted || isOldMock
            }.keys
            keysToRemove.forEach { updatedMembers.remove(it) }

            CloudMemberPayloadFilter.preserveNewerLocalTimestamps(updatedMembers, repository.getFamilyMembersOnce(), myCloudId)
            updatedMembers[myCloudId] = myCloudMember

            val newPayload = payload?.copy(
                lastUpdated = lastActiveTimestamp,
                members = updatedMembers,
                shoppingItems = shoppingSyncResult.finalItems,
                deletedShoppingItems = shoppingSyncResult.mergedDeletions,
                safeZones = safeZoneSyncResult.finalZones,
                deletedSafeZones = safeZoneSyncResult.mergedDeletions,
                completedTrips = emptyList()
            ) ?: CloudGroupPayload(
                homeLat = prefsHomeLat,
                homeLng = prefsHomeLng,
                isHomeCalibrated = true,
                lastUpdated = lastActiveTimestamp,
                members = mapOf(myCloudId to myCloudMember),
                shoppingItems = shoppingSyncResult.finalItems,
                deletedShoppingItems = shoppingSyncResult.mergedDeletions,
                safeZones = safeZoneSyncResult.finalZones,
                deletedSafeZones = safeZoneSyncResult.mergedDeletions,
                completedTrips = emptyList()
            )

            val payloadJson = payloadAdapter.toJson(newPayload)
            cloudService.updateGroupData(token, payloadJson.toRequestBody("application/json".toMediaTypeOrNull()))

            lastSyncTimestamp = lastActiveTimestamp
            lastSyncLat = location.latitude
            lastSyncLng = location.longitude
            lastSyncBattery = batteryPct
            lastSyncCharging = isCharging
            lastSyncStatus = status

            BackgroundMemberIngestor.ingestAndEvaluateGeofences(
                context = context,
                repository = repository,
                prefs = prefs,
                deletedMembersPrefs = deletedMembersPrefs,
                payload = payload,
                syncedCustomSafeZones = syncedCustomSafeZones,
                myCloudId = myCloudId,
                dUuid = dUuid,
                myName = myName,
                prefsHomeLat = prefsHomeLat,
                prefsHomeLng = prefsHomeLng,
                liveServerFetchSuccess = liveServerFetchSuccess,
                location = location
            )
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private suspend fun resolveActiveSyncToken(repository: FamilyRepository, prefs: SharedPreferences): String {
        var token = prefs.getString("groupSyncToken", "") ?: ""
        if (token.isBlank()) {
            val activeGroup = repository.getActiveGroupPinMappingOnce()
            if (activeGroup != null && activeGroup.groupToken.isNotBlank()) {
                token = activeGroup.groupToken
                prefs.edit().putString("groupSyncToken", token).putString("activeGroupPinCode", activeGroup.pinCode).apply()
            }
        }
        return token
    }

    private fun syncAlarmState(
        context: Context,
        payload: CloudGroupPayload?,
        myCloudId: String,
        dUuid: String,
        myName: String,
        nowMs: Long
    ) {
        val matchesMe = payload?.members?.values?.let { members ->
            SyncResolutionHelper.shouldTriggerLocalAlarm(members, myCloudId, dUuid, myName, nowMs)
        } ?: false
        if (matchesMe) {
            AlarmHelper.triggerAlarm(context)
        } else if (AlarmHelper.isRinging) {
            AlarmHelper.stopAlarm()
        }
    }

    private fun buildSelfCloudMember(
        context: Context,
        prefs: SharedPreferences,
        location: Location,
        status: String,
        speedMph: Double,
        batteryPct: Int,
        isCharging: Boolean,
        myCloudId: String,
        myName: String,
        myColor: String,
        myEmoji: String,
        lastActiveTimestamp: Long,
        prefsHomeLat: Double,
        prefsHomeLng: Double,
        customSafeZones: List<SafeZone>
    ): CloudMember {
        val distMeters = GeoUtils.distanceMeters(location.latitude, location.longitude, prefsHomeLat, prefsHomeLng)
        val homeRadiusSetting = prefs.getFloat("homeRadiusMeters", AppConfig.DEFAULT_HOME_RADIUS_METERS.toFloat()).toDouble()
        val accuracyMeters = if (location.hasAccuracy()) location.accuracy.toDouble() else 20.0
        val isAtHome = (prefsHomeLat != 0.0 || prefsHomeLng != 0.0) && GeoUtils.isDistanceWithinHomeGeofence(
            distanceMeters = distMeters,
            homeRadiusMeters = homeRadiusSetting,
            wasAlreadyAtHome = status.contains("At Home", ignoreCase = true),
            speedMph = speedMph,
            accuracyMeters = accuracyMeters
        )
        val matchedSelfZone = if (!isAtHome) {
            GeoUtils.matchSafeZone(
                lat = location.latitude,
                lng = location.longitude,
                customZones = customSafeZones,
                currentStatusText = status,
                speedMph = speedMph
            )
        } else null
        val isAtSafeZone = matchedSelfZone != null && !isAtHome && speedMph < 3.5

        val targetX = when {
            isAtHome -> prefsHomeLng
            isAtSafeZone -> matchedSelfZone!!.longitude
            else -> location.longitude
        }
        val targetY = when {
            isAtHome -> prefsHomeLat
            isAtSafeZone -> matchedSelfZone!!.latitude
            else -> location.latitude
        }
        val resolvedLocationSince = BackgroundSyncThrottleHelper.resolveStationaryAnchor(
            prefs, targetX, targetY, isAtHome, isAtSafeZone, speedMph
        )

        val isGhostMode = System.currentTimeMillis() < prefs.getLong("ghostModeExpiryTime", 0L)
        val isLocPaused = prefs.getBoolean("isLocationPaused", prefs.getBoolean("is_location_paused", false))
        val selfEffectiveSpeedMph = if (isGhostMode || isAtHome || isAtSafeZone || isLocPaused) 0.0 else speedMph
        val selfEffectiveStatus = if (isLocPaused) {
            "⏸️ Paused (Battery Saver)"
        } else if (isGhostMode) {
            "Ghost Mode Active (Location Paused)"
        } else status
        val selfTransitMode = if (isAtHome || isAtSafeZone || isLocPaused || isGhostMode) {
            TransitMode.STATIONARY
        } else {
            TransitClassifier.observeSample(
                memberId = "me",
                lat = targetY,
                lng = targetX,
                reportedSpeedMph = selfEffectiveSpeedMph,
                statusText = selfEffectiveStatus,
                isRailway = RailwayTransitDetector.isMemberOnRailway("me"),
                inertialHint = InertialActivityDetector.getRecentHint()
            )
        }

        return CloudMember(
            id = myCloudId,
            name = myName,
            avatarColorHex = myColor,
            x = if (isGhostMode) 0.0 else targetX,
            y = if (isGhostMode) 0.0 else targetY,
            batteryPercentage = batteryPct,
            isCharging = isCharging,
            speedMph = selfEffectiveSpeedMph,
            statusText = selfEffectiveStatus,
            isComingHome = false,
            etaMinutes = 0,
            lastActive = lastActiveTimestamp,
            avatarEmoji = myEmoji,
            locationSince = resolvedLocationSince,
            localIp = RoomAudioStreamManager.getLocalIpAddress(context),
            isAudioTransmitter = RoomAudioStreamManager.isTransmitterActive.value,
            isLocationPaused = isLocPaused,
            transitMode = selfTransitMode.name
        )
    }

    /**
     * Lightweight, unthrottled alarm check used when a real-time WebSocket update arrives
     * while the app is backgrounded/locked/stationary so Find My Phone rings within <1s.
     */
    suspend fun checkRemoteAlarmNow(context: Context) {
        val appCtx = context.applicationContext
        val prefs = appCtx.getSharedPreferences("kintracker_prefs", Context.MODE_PRIVATE)
        if (!prefs.getBoolean("isCloudSyncEnabled", true)) return

        var token = prefs.getString("groupSyncToken", "") ?: ""
        if (token.isBlank()) {
            try {
                val database = AppDatabase.getDatabase(appCtx)
                val repository = FamilyRepository(database.familyDao())
                val activeGroup = repository.getActiveGroupPinMappingOnce()
                if (activeGroup != null && activeGroup.groupToken.isNotBlank()) {
                    token = activeGroup.groupToken
                }
            } catch (_: Exception) {}
        }
        if (!SyncResolutionHelper.isValidSyncToken(token)) return

        val myName = prefs.getString("myDeviceName", "Dad") ?: "Dad"
        val dUuid = prefs.getString("myDeviceUUID", "") ?: ""
        val myCloudId = SyncResolutionHelper.buildMyCloudId(myName, dUuid)

        try {
            val response = cloudService.getGroupData(token)
            if (!response.isSuccessful) return
            val jsonString = response.body()?.string() ?: return
            if (jsonString.isBlank() || jsonString == "null" || jsonString == "{}") return
            val payload = payloadAdapter.fromJson(jsonString) ?: return
            syncAlarmState(appCtx, payload, myCloudId, dUuid, myName, System.currentTimeMillis())
        } catch (_: Exception) {}
    }
}
