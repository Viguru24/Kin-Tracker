package com.example.data.sync

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import com.example.data.CloudGroupPayload
import com.example.data.CloudMember
import com.example.data.FamilyMember
import com.example.data.FamilyRepository
import com.example.data.IdentityUtils
import com.example.data.InertialActivityDetector
import com.example.data.RailwayTransitDetector
import com.example.data.RoomAudioStreamManager
import com.example.data.TransitClassifier
import com.example.data.TransitMode
import kotlinx.coroutines.flow.MutableSharedFlow

/**
 * Builds the local device's [CloudMember] snapshot, merges calibration/member/shopping/safe-zone
 * state into an outgoing [CloudGroupPayload], and evaluates PUT throttling signatures.
 */
internal class CloudPayloadBuilder(
    private val application: Application,
    private val repository: FamilyRepository,
    private val uiEvents: MutableSharedFlow<String>,
    private val getHomeLat: () -> Double,
    private val getHomeLng: () -> Double,
    private val isHomeCalibrated: () -> Boolean,
    private val setHomeCalibrated: (Double, Double) -> Unit,
    private val getWorkLat: () -> Double,
    private val getWorkLng: () -> Double,
    private val isWorkCalibrated: () -> Boolean,
    private val setWorkCalibrated: (Double, Double) -> Unit,
    private val getHomeRadius: () -> Double,
    private val getWorkRadius: () -> Double,
    private val setHomeRadius: (Double) -> Unit,
    private val getMyActiveStatusText: (String) -> String
) {
    fun buildSelfCloudMember(
        myCloudId: String,
        myName: String,
        myColor: String,
        meMember: FamilyMember,
        lastActiveTimestamp: Long,
        ghostModeExpiryTimeMs: Long,
        prefs: SharedPreferences
    ): CloudMember {
        val isLocPaused = prefs.getBoolean("isLocationPaused", prefs.getBoolean("is_location_paused", false))
        val isGhostMode = System.currentTimeMillis() < ghostModeExpiryTimeMs
        val selfEffectiveSpeedMph = if (isGhostMode || isLocPaused) 0.0 else meMember.speedMph
        val selfEffectiveStatus = if (isLocPaused) {
            "⏸️ Paused (Battery Saver)"
        } else if (isGhostMode) {
            "Ghost Mode Active (Location Paused)"
        } else {
            getMyActiveStatusText(meMember.statusText)
        }
        val selfTransitMode = if (
            isGhostMode || isLocPaused ||
            selfEffectiveStatus.startsWith("At Home", ignoreCase = true) ||
            (selfEffectiveStatus.startsWith("At ", ignoreCase = true) && selfEffectiveSpeedMph < 3.5)
        ) {
            TransitMode.STATIONARY
        } else {
            TransitClassifier.observeSample(
                memberId = "me",
                lat = meMember.y,
                lng = meMember.x,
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
            x = if (isGhostMode) 0.0 else meMember.x,
            y = if (isGhostMode) 0.0 else meMember.y,
            batteryPercentage = meMember.batteryPercentage,
            isCharging = meMember.isCharging,
            speedMph = selfEffectiveSpeedMph,
            statusText = selfEffectiveStatus,
            isComingHome = if (isGhostMode || isLocPaused) false else meMember.isComingHome,
            etaMinutes = if (isGhostMode || isLocPaused) 0 else meMember.etaMinutes,
            lastActive = lastActiveTimestamp,
            avatarEmoji = meMember.avatarEmoji,
            locationSince = meMember.locationSince,
            localIp = RoomAudioStreamManager.getLocalIpAddress(application),
            isAudioTransmitter = RoomAudioStreamManager.isTransmitterActive.value,
            isLocationPaused = isLocPaused,
            transitMode = selfTransitMode.name
        )
    }

    suspend fun buildOutgoingPayload(
        payload: CloudGroupPayload?,
        myCloudId: String,
        myName: String,
        myDeviceUuid: String,
        myCloudMember: CloudMember,
        lastActiveTimestamp: Long,
        shoppingSyncResult: ShoppingSyncResult,
        safeZoneSyncResult: SafeZoneSyncResult
    ): CloudGroupPayload {
        if (payload == null) {
            return CloudGroupPayload(
                homeLat = getHomeLat(),
                homeLng = getHomeLng(),
                isHomeCalibrated = isHomeCalibrated(),
                workLat = getWorkLat(),
                workLng = getWorkLng(),
                isWorkCalibrated = isWorkCalibrated(),
                homeRadiusMeters = getHomeRadius(),
                workRadiusMeters = getWorkRadius(),
                lastUpdated = lastActiveTimestamp,
                members = mapOf(myCloudId to myCloudMember),
                shoppingItems = shoppingSyncResult.finalItems,
                deletedShoppingItems = shoppingSyncResult.mergedDeletions,
                safeZones = safeZoneSyncResult.finalZones,
                deletedSafeZones = safeZoneSyncResult.mergedDeletions,
                completedTrips = emptyList()
            )
        }

        if (payload.isHomeCalibrated && payload.homeLat != 0.0 && payload.homeLng != 0.0) {
            val distDiff = Math.hypot((payload.homeLng - getHomeLng()) * 111.0, (payload.homeLat - getHomeLat()) * 111.0)
            if (!isHomeCalibrated() || distDiff > 0.03) {
                setHomeCalibrated(payload.homeLat, payload.homeLng)
                uiEvents.emit("Synced common Home coordinates from cloud group!")
            }
        }
        if (payload.homeRadiusMeters in 35.0..500.0 && kotlin.math.abs(payload.homeRadiusMeters - getHomeRadius()) >= 1.0) {
            setHomeRadius(payload.homeRadiusMeters)
        }
        if (CloudMemberPayloadFilter.isWorkNearSchool(payload.workLat, payload.workLng)) {
            if (isWorkCalibrated()) setWorkCalibrated(0.0, 0.0)
        } else if (payload.isWorkCalibrated && payload.workLat != 0.0 && payload.workLng != 0.0) {
            val distDiff = Math.hypot((payload.workLng - getWorkLng()) * 111.0, (payload.workLat - getWorkLat()) * 111.0)
            if (!isWorkCalibrated() || distDiff > 0.03) {
                setWorkCalibrated(payload.workLat, payload.workLng)
                uiEvents.emit("Synced common Work coordinates from cloud group!")
            }
        }

        val updatedMembers = payload.members.toMutableMap()
        val deletedMembersPrefs = application.getSharedPreferences("deleted_members", Context.MODE_PRIVATE)
        val myCanonicalKey = IdentityUtils.getCanonicalPersonKey(myName, myDeviceUuid)
        CloudMemberPayloadFilter.deduplicateByCanonicalIdentity(updatedMembers, myCloudId, myCanonicalKey)
        CloudMemberPayloadFilter.filterDisallowedEntries(updatedMembers, myCloudId, myDeviceUuid, deletedMembersPrefs)
        CloudMemberPayloadFilter.preserveNewerLocalTimestamps(updatedMembers, repository.getFamilyMembersOnce(), myCloudId)
        updatedMembers[myCloudId] = myCloudMember

        return payload.copy(
            homeLat = if (payload.isHomeCalibrated) payload.homeLat else getHomeLat(),
            homeLng = if (payload.isHomeCalibrated) payload.homeLng else getHomeLng(),
            isHomeCalibrated = payload.isHomeCalibrated || isHomeCalibrated(),
            workLat = if (payload.isWorkCalibrated) payload.workLat else getWorkLat(),
            workLng = if (payload.isWorkCalibrated) payload.workLng else getWorkLng(),
            isWorkCalibrated = payload.isWorkCalibrated || isWorkCalibrated(),
            homeRadiusMeters = getHomeRadius(),
            workRadiusMeters = getWorkRadius(),
            lastUpdated = lastActiveTimestamp,
            members = updatedMembers,
            shoppingItems = shoppingSyncResult.finalItems,
            deletedShoppingItems = shoppingSyncResult.mergedDeletions,
            safeZones = safeZoneSyncResult.finalZones,
            deletedSafeZones = safeZoneSyncResult.mergedDeletions,
            completedTrips = emptyList()
        )
    }

    fun computePutSignature(
        myCloudMember: CloudMember,
        shoppingSyncResult: ShoppingSyncResult,
        safeZoneSyncResult: SafeZoneSyncResult
    ): String {
        return listOf(
            myCloudMember.name,
            myCloudMember.avatarColorHex,
            myCloudMember.avatarEmoji,
            myCloudMember.batteryPercentage / 5,
            myCloudMember.isCharging,
            myCloudMember.statusText,
            myCloudMember.isComingHome,
            myCloudMember.isLocationPaused,
            myCloudMember.isAudioTransmitter,
            myCloudMember.localIp,
            myCloudMember.transitMode,
            shoppingSyncResult.finalItems.size,
            shoppingSyncResult.mergedDeletions.size,
            safeZoneSyncResult.finalZones.size,
            safeZoneSyncResult.finalZones.maxOfOrNull { it.updatedAt } ?: 0L,
            safeZoneSyncResult.mergedDeletions.size
        ).joinToString("|")
    }
}
