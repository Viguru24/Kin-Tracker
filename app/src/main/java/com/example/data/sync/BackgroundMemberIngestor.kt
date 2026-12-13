package com.example.data.sync

import android.content.Context
import android.content.SharedPreferences
import android.location.Location
import com.example.data.AppConfig
import com.example.data.CloudGroupPayload
import com.example.data.CloudMember
import com.example.data.FamilyMember
import com.example.data.FamilyRepository
import com.example.data.GeoUtils
import com.example.data.GeofenceMonitor
import com.example.data.IdentityUtils
import com.example.data.RailwayTransitDetector
import com.example.data.SafeZone
import com.example.data.TelemetryWebSocketManager
import com.example.data.TransitClassifier

/**
 * Ingests incoming circle members during background sync, resolves geofence/safe-zone
 * states, prunes server-removed members, and runs [GeofenceMonitor] alerts.
 */
internal object BackgroundMemberIngestor {

    suspend fun ingestAndEvaluateGeofences(
        context: Context,
        repository: FamilyRepository,
        prefs: SharedPreferences,
        deletedMembersPrefs: SharedPreferences,
        payload: CloudGroupPayload?,
        syncedCustomSafeZones: List<SafeZone>,
        myCloudId: String,
        dUuid: String,
        myName: String,
        prefsHomeLat: Double,
        prefsHomeLng: Double,
        liveServerFetchSuccess: Boolean,
        location: Location
    ) {
        val contactsPrefs = context.getSharedPreferences("kintracker_contacts", Context.MODE_PRIVATE)
        val existingLocal = repository.getFamilyMembersOnce()
        val evaluatedMembers = mutableListOf<FamilyMember>()

        existingLocal.firstOrNull { it.id == "me" }?.let { evaluatedMembers.add(it) }

        val homeRadiusSetting = prefs.getFloat("homeRadiusMeters", AppConfig.DEFAULT_HOME_RADIUS_METERS.toFloat()).toDouble()

        payload?.members?.values?.forEach { cloudM ->
            if (cloudM.id == myCloudId || (dUuid.length >= 4 && cloudM.id.endsWith("_$dUuid"))) return@forEach
            if (cloudM.id.contains("abc123") || cloudM.id.startsWith("mock_")) return@forEach

            val cleanKey = cloudM.name.lowercase().trim()
                .replace(
                    Regex("\\s*\\((You|Wife|Dad|Mama|Daughter|Older Daughter|Younger Daughter|Sister|Son|Mom|Mother|Father)\\)", RegexOption.IGNORE_CASE),
                    ""
                )
                .trim()

            if (deletedMembersPrefs.getBoolean("deleted_${cloudM.id}", false) ||
                deletedMembersPrefs.getBoolean("deleted_$cleanKey", false) ||
                deletedMembersPrefs.getBoolean("deleted_member_${cloudM.id}", false) ||
                deletedMembersPrefs.getBoolean("deleted_member_$cleanKey", false)
            ) {
                return@forEach
            }

            val mappedMember = mapAndPersistMember(
                repository = repository,
                prefs = prefs,
                contactsPrefs = contactsPrefs,
                cloudM = cloudM,
                cleanKey = cleanKey,
                myName = myName,
                existingLocal = existingLocal,
                syncedCustomSafeZones = syncedCustomSafeZones,
                prefsHomeLat = prefsHomeLat,
                prefsHomeLng = prefsHomeLng,
                homeRadiusSetting = homeRadiusSetting
            )
            evaluatedMembers.add(mappedMember)
        }

        val isSimMode = prefs.getBoolean("isSimulationModeEnabled", false)
        val serverRemovedLocal = SyncResolutionHelper.findServerRemovedLocalMembers(
            existingLocal = existingLocal,
            cloudMembers = payload?.members ?: emptyMap(),
            myCloudId = myCloudId,
            myDeviceUuid = dUuid,
            liveServerFetchSuccess = liveServerFetchSuccess,
            isSimulationMode = isSimMode
        )
        for (stale in serverRemovedLocal) {
            repository.deleteMember(stale)
            repository.clearBreadcrumbsForMember(stale.id)
        }

        payload?.let { p ->
            if (p.completedTrips.isNotEmpty()) {
                TelemetryWebSocketManager.updateCompletedTrips(p.completedTrips)
            }
            if (p.recentAlerts.isNotEmpty()) {
                TelemetryWebSocketManager.processServerAlerts(
                    context = context,
                    repository = repository,
                    alerts = p.recentAlerts,
                    myDeviceName = myName,
                    myDeviceUUID = dUuid
                )
            }
        }

        GeofenceMonitor.evaluateGeofences(context, repository, prefs, evaluatedMembers, location)
    }

    private suspend fun mapAndPersistMember(
        repository: FamilyRepository,
        prefs: SharedPreferences,
        contactsPrefs: SharedPreferences,
        cloudM: CloudMember,
        cleanKey: String,
        myName: String,
        existingLocal: List<FamilyMember>,
        syncedCustomSafeZones: List<SafeZone>,
        prefsHomeLat: Double,
        prefsHomeLng: Double,
        homeRadiusSetting: Double
    ): FamilyMember {
        val isLocallyPaused = prefs.getBoolean("is_member_paused_${cloudM.id}", false) ||
            prefs.getBoolean("is_member_paused_$cleanKey", false)
        val isMemberLocPaused = cloudM.isLocationPaused || isLocallyPaused || cloudM.statusText.contains("Paused", ignoreCase = true)

        val locallyEditedName = contactsPrefs.getString("edited_name_${cloudM.id}", "")?.trim()?.takeIf { it.isNotBlank() }
        val resolvedName = when {
            !locallyEditedName.isNullOrBlank() -> locallyEditedName
            cloudM.name.trim().equals(myName.trim(), ignoreCase = true) -> "${cloudM.name} (Other Device)"
            else -> cloudM.name
        }

        val matchingLocal = existingLocal.firstOrNull { it.id == cloudM.id }
        val hasNewerLocal = matchingLocal != null && matchingLocal.lastActive > cloudM.lastActive &&
            matchingLocal.x != 0.0 && matchingLocal.y != 0.0
        val effX = if (hasNewerLocal) matchingLocal!!.x else cloudM.x
        val effY = if (hasNewerLocal) matchingLocal!!.y else cloudM.y
        val effLastActive = if (hasNewerLocal) matchingLocal!!.lastActive else cloudM.lastActive

        val wasMemberAtHome = matchingLocal?.statusText?.contains("At Home", ignoreCase = true) == true
        val effSpeed = if (hasNewerLocal) matchingLocal!!.speedMph else cloudM.speedMph
        val effStatus = if (hasNewerLocal) matchingLocal!!.statusText else cloudM.statusText
        val isMemberAtHome = GeoUtils.isMemberConsideredAtHome(
            lat = effY,
            lng = effX,
            homeLat = prefsHomeLat,
            homeLng = prefsHomeLng,
            homeRadiusMeters = homeRadiusSetting,
            wasAlreadyAtHome = wasMemberAtHome,
            incomingStatusText = effStatus,
            speedMph = effSpeed
        )

        val prevOrCurrentStatus = if (matchingLocal?.statusText?.startsWith("At ", ignoreCase = true) == true) {
            matchingLocal.statusText
        } else cloudM.statusText
        val matchedSafeZone = GeoUtils.matchSafeZone(
            lat = effY,
            lng = effX,
            customZones = syncedCustomSafeZones,
            currentStatusText = prevOrCurrentStatus,
            speedMph = cloudM.speedMph
        )
        val isMemberAtSafeZone = matchedSafeZone != null && !isMemberAtHome
        val isStationaryInBarrier = (isMemberAtHome || isMemberAtSafeZone) && cloudM.speedMph < 3.5

        val finalStatus = when {
            isMemberLocPaused -> "⏸️ Paused (Home Sleep)"
            isMemberAtHome && isStationaryInBarrier -> "At Home (Live GPS)"
            isMemberAtSafeZone && isStationaryInBarrier -> "At ${matchedSafeZone!!.name}"
            else -> cloudM.statusText
        }
        val finalX = when {
            isMemberAtHome && isStationaryInBarrier -> prefsHomeLng
            isMemberAtSafeZone && isStationaryInBarrier -> matchedSafeZone!!.longitude
            else -> effX
        }
        val finalY = when {
            isMemberAtHome && isStationaryInBarrier -> prefsHomeLat
            isMemberAtSafeZone && isStationaryInBarrier -> matchedSafeZone!!.latitude
            else -> effY
        }
        val finalSpeedMph = if (isMemberLocPaused || isStationaryInBarrier) 0.0 else cloudM.speedMph
        val isMoving = if (isStationaryInBarrier) false else (finalSpeedMph >= 1.2)

        val physicalDistKm = if (matchingLocal != null && matchingLocal.x != 0.0 && matchingLocal.y != 0.0 && effX != 0.0 && effY != 0.0) {
            Math.hypot(
                (matchingLocal.x - effX) * 111.0 * Math.cos(Math.toRadians(effY)),
                (matchingLocal.y - effY) * 111.0
            )
        } else 0.0

        val wasMemberAtThisSafeZone = matchedSafeZone != null && matchingLocal?.statusText?.contains("At ${matchedSafeZone.name}", ignoreCase = true) == true
        val isSamePlace = (isMemberAtHome && wasMemberAtHome) || (isMemberAtSafeZone && wasMemberAtThisSafeZone)
        val hasRelocated = !isSamePlace || physicalDistKm > 0.15

        val now = System.currentTimeMillis()
        val finalLocationSince = if (isMoving) {
            0L
        } else if (hasRelocated) {
            if (cloudM.locationSince > 0L && cloudM.locationSince <= now + 60_000L &&
                (matchingLocal == null || matchingLocal.lastActive <= 0L || cloudM.locationSince >= matchingLocal.lastActive - 120_000L)
            ) {
                minOf(cloudM.locationSince, now)
            } else now
        } else {
            when {
                matchingLocal != null && matchingLocal.locationSince > 0L -> matchingLocal.locationSince
                cloudM.locationSince > 0L && cloudM.locationSince <= now + 60_000L -> minOf(cloudM.locationSince, now)
                else -> now
            }
        }

        val resolvedColor = contactsPrefs.getString("color_${cloudM.id}", "")?.takeIf { it.isNotBlank() }
            ?: contactsPrefs.getString("color_$cleanKey", "")?.takeIf { it.isNotBlank() }
            ?: cloudM.avatarColorHex.takeIf { it.isNotBlank() }
            ?: matchingLocal?.avatarColorHex ?: "#0061A4"

        val resolvedEmoji = contactsPrefs.getString("emoji_${cloudM.id}", "")?.takeIf { it.isNotBlank() }
            ?: contactsPrefs.getString("emoji_$cleanKey", "")?.takeIf { it.isNotBlank() }
            ?: IdentityUtils.sanitizeAvatarEmoji(cloudM.avatarEmoji, resolvedName, cloudM.id)

        val locallyEditedPhoto = contactsPrefs.getString("photo_${cloudM.id}", "")?.takeIf { it.isNotBlank() }
            ?: contactsPrefs.getString("photo_$cleanKey", "")?.takeIf { it.isNotBlank() }
        val resolvedPhoto = matchingLocal?.photoPath?.takeIf { it.isNotBlank() } ?: locallyEditedPhoto ?: ""

        val mappedMember = FamilyMember(
            id = cloudM.id,
            name = resolvedName,
            avatarColorHex = resolvedColor,
            x = finalX,
            y = finalY,
            batteryPercentage = cloudM.batteryPercentage,
            isCharging = cloudM.isCharging,
            speedMph = finalSpeedMph,
            statusText = finalStatus,
            isComingHome = if (isMemberLocPaused || isStationaryInBarrier) false else cloudM.isComingHome,
            etaMinutes = if (isMemberLocPaused || isStationaryInBarrier) 0 else cloudM.etaMinutes,
            avatarEmoji = resolvedEmoji,
            phoneNumber = matchingLocal?.phoneNumber ?: "",
            photoPath = resolvedPhoto,
            lastActive = effLastActive,
            locationSince = finalLocationSince,
            isLocationPaused = isMemberLocPaused
        )

        if (matchingLocal != null) {
            repository.updateMember(mappedMember)
        } else {
            repository.insertFamilyMembers(listOf(mappedMember))
        }
        if (mappedMember.x != 0.0 && mappedMember.y != 0.0) {
            TransitClassifier.observeSample(
                memberId = mappedMember.id,
                lat = mappedMember.y,
                lng = mappedMember.x,
                reportedSpeedMph = mappedMember.speedMph,
                statusText = mappedMember.statusText,
                isRailway = RailwayTransitDetector.isMemberOnRailway(mappedMember.id),
                cloudTransitMode = cloudM.transitMode
            )
            RailwayTransitDetector.checkRailwayCorridorAsync(
                memberId = mappedMember.id,
                lat = mappedMember.y,
                lng = mappedMember.x,
                speedMph = mappedMember.speedMph
            )
        }
        return mappedMember
    }
}
