package com.example.data.sync

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import com.example.data.ActivityLog
import com.example.data.CloudMember
import com.example.data.FamilyMember
import com.example.data.FamilyRepository
import com.example.data.GeoUtils
import com.example.data.IdentityUtils
import com.example.data.RailwayTransitDetector
import com.example.data.RoomAudioStreamManager
import com.example.data.SafeZone
import com.example.data.TransitClassifier
import kotlinx.coroutines.flow.MutableSharedFlow
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Resolves incoming [CloudMember] snapshots into local [FamilyMember] records,
 * handling contact metadata, barrier hysteresis, speed/arrival derivation,
 * activity logs, and transit classification.
 */
internal class CloudMemberIngestor(
    private val application: Application,
    private val repository: FamilyRepository,
    private val uiEvents: MutableSharedFlow<String>
) {
    private val lastProcessedReaction = ConcurrentHashMap<String, String>()
    private val lastProcessedCheckIn = ConcurrentHashMap<String, String>()

    suspend fun ingestCloudMembers(
        incomingCloudMembers: Collection<CloudMember>,
        existingLocal: List<FamilyMember>,
        myCloudId: String,
        myDeviceUuid: String,
        myName: String,
        homeLat: Double,
        homeLng: Double,
        homeRadiusMeters: Double
    ) {
        for (localM in existingLocal) {
            if (localM.id.startsWith("mock_")) {
                repository.deleteMember(localM)
            }
        }

        val deletedMembersPrefs = application.getSharedPreferences("deleted_members", Context.MODE_PRIVATE)
        val contactsPrefs = application.getSharedPreferences("kintracker_contacts", Context.MODE_PRIVATE)
        val kPrefs = application.getSharedPreferences("kintracker_prefs", Context.MODE_PRIVATE)
        val customSafeZones = try { repository.getAllSafeZonesOnce() } catch (_: Exception) { emptyList() }
        val myCanonicalKey = IdentityUtils.getCanonicalPersonKey(myName, myDeviceUuid)

        for (cloudM in incomingCloudMembers) {
            if (cloudM.id.contains("abc123") || cloudM.id.startsWith("mock_")) continue

            if (CloudMemberPayloadFilter.isRogueForeignMember(cloudM)) {
                purgeRogueLocal(existingLocal, cloudM, deletedMembersPrefs)
                continue
            }

            val cloudCanonKey = IdentityUtils.getCanonicalPersonKey(cloudM.name, cloudM.id)
            val isSelfOrDuplicateOfMe = cloudM.id == myCloudId ||
                (myDeviceUuid.length >= 4 && cloudM.id.endsWith("_$myDeviceUuid")) ||
                cloudCanonKey == myCanonicalKey

            if (isSelfOrDuplicateOfMe) {
                purgeSelfDuplicates(existingLocal, cloudM, myDeviceUuid, myCanonicalKey)
                continue
            }

            RoomAudioStreamManager.registerMemberAudioState(
                memberId = cloudM.id,
                ip = cloudM.localIp,
                isTransmitting = cloudM.isAudioTransmitter,
                memberName = cloudM.name
            )

            val cleanKey = stripRoleSuffix(cloudM.name)
            val isCurrentDevice = cloudM.id == myCloudId ||
                (myDeviceUuid.isNotBlank() && cloudM.id.endsWith("_$myDeviceUuid"))
            if (!isCurrentDevice && isExplicitlyDeleted(deletedMembersPrefs, cloudM.id, cleanKey)) {
                continue
            }

            ingestSingleMember(
                cloudM = cloudM,
                cleanKey = cleanKey,
                cloudCanonKey = cloudCanonKey,
                existingLocal = existingLocal,
                contactsPrefs = contactsPrefs,
                kPrefs = kPrefs,
                customSafeZones = customSafeZones,
                homeLat = homeLat,
                homeLng = homeLng,
                homeRadiusMeters = homeRadiusMeters
            )
        }
    }

    private suspend fun purgeRogueLocal(
        existingLocal: List<FamilyMember>,
        cloudM: CloudMember,
        deletedMembersPrefs: SharedPreferences
    ) {
        val rogueLocal = existingLocal.filter {
            it.id == cloudM.id || it.name.lowercase().contains("maryam") ||
                it.id.contains("f76748") || it.id.contains("b6663c")
        }
        rogueLocal.forEach {
            repository.deleteMember(it)
            repository.clearBreadcrumbsForMember(it.id)
        }
        deletedMembersPrefs.edit().putBoolean("deleted_${cloudM.id}", true).apply()
    }

    private suspend fun purgeSelfDuplicates(
        existingLocal: List<FamilyMember>,
        cloudM: CloudMember,
        myDeviceUuid: String,
        myCanonicalKey: String
    ) {
        val staleLocalDups = existingLocal.filter {
            it.id != "me" && (
                it.id == cloudM.id ||
                    it.id.endsWith("_$myDeviceUuid") ||
                    IdentityUtils.getCanonicalPersonKey(it.name, it.id) == myCanonicalKey
                )
        }
        staleLocalDups.forEach {
            repository.deleteMember(it)
            repository.clearBreadcrumbsForMember(it.id)
        }
    }

    private fun stripRoleSuffix(name: String): String {
        return name.lowercase()
            .replace(
                Regex(
                    "\\s*\\((You|Wife|Dad|Mama|Daughter|Older Daughter|Younger Daughter|Sister|Son|Mom|Mother|Father|Other Device)\\)",
                    RegexOption.IGNORE_CASE
                ),
                ""
            )
            .trim()
    }

    private fun isExplicitlyDeleted(prefs: SharedPreferences, id: String, cleanKey: String): Boolean {
        return prefs.getBoolean("deleted_$id", false) ||
            prefs.getBoolean("deleted_$cleanKey", false) ||
            prefs.getBoolean("deleted_member_$id", false) ||
            prefs.getBoolean("deleted_member_$cleanKey", false)
    }

    private suspend fun ingestSingleMember(
        cloudM: CloudMember,
        cleanKey: String,
        cloudCanonKey: String,
        existingLocal: List<FamilyMember>,
        contactsPrefs: SharedPreferences,
        kPrefs: SharedPreferences,
        customSafeZones: List<SafeZone>,
        homeLat: Double,
        homeLng: Double,
        homeRadiusMeters: Double
    ) {
        val cloudDeviceUuid = if (cloudM.id.startsWith("device_") && cloudM.id.contains("_")) {
            cloudM.id.substringAfterLast("_")
        } else ""
        val matchingLocal = existingLocal.firstOrNull { it.id == cloudM.id }
            ?: existingLocal.firstOrNull {
                cloudDeviceUuid.length >= 4 && it.id.startsWith("device_") && it.id.endsWith("_$cloudDeviceUuid")
            }
        val matchingByName = existingLocal.firstOrNull {
            it.id != "me" && it.id != cloudM.id &&
                IdentityUtils.getCanonicalPersonKey(it.name, it.id) == cloudCanonKey
        }

        val (resolvedPhone, resolvedPhoto) = resolveAndCacheContactInfo(
            cloudM, cleanKey, matchingLocal, matchingByName, contactsPrefs
        )

        val isOffline = (System.currentTimeMillis() - cloudM.lastActive) > 60_000
        if (!isOffline && matchingLocal != null) {
            emitStatusActivityIfChanged(cloudM, matchingLocal)
        }

        val hasNewerLocalData = matchingLocal != null &&
            matchingLocal.lastActive > cloudM.lastActive &&
            matchingLocal.x != 0.0 && matchingLocal.y != 0.0
        val targetMemberX = if (hasNewerLocalData) matchingLocal!!.x else cloudM.x
        val targetMemberY = if (hasNewerLocalData) matchingLocal!!.y else cloudM.y
        val targetLastActive = if (hasNewerLocalData) matchingLocal!!.lastActive else cloudM.lastActive

        val wasMemberAtHome = matchingLocal?.statusText?.contains("At Home", ignoreCase = true) == true
        val effSpeed = if (hasNewerLocalData) matchingLocal!!.speedMph else cloudM.speedMph
        val effStatus = if (hasNewerLocalData) matchingLocal!!.statusText else cloudM.statusText
        val isMemberAtHome = GeoUtils.isMemberConsideredAtHome(
            lat = targetMemberY,
            lng = targetMemberX,
            homeLat = homeLat,
            homeLng = homeLng,
            homeRadiusMeters = homeRadiusMeters,
            wasAlreadyAtHome = wasMemberAtHome,
            incomingStatusText = effStatus,
            speedMph = effSpeed
        )

        val prevOrCurrentStatus = if (matchingLocal?.statusText?.startsWith("At ", ignoreCase = true) == true) {
            matchingLocal.statusText
        } else cloudM.statusText
        val matchedSafeZone = GeoUtils.matchSafeZone(
            lat = targetMemberY,
            lng = targetMemberX,
            customZones = customSafeZones,
            currentStatusText = prevOrCurrentStatus,
            speedMph = cloudM.speedMph
        )
        val isMemberAtSafeZone = matchedSafeZone != null && !isMemberAtHome
        val isStationaryInBarrier = (isMemberAtHome || isMemberAtSafeZone) && cloudM.speedMph < 3.5

        val wasInBarrier = wasMemberAtHome || (matchingLocal?.statusText?.startsWith("At ", ignoreCase = true) == true)
        val wasMemberAtThisSafeZone = matchedSafeZone != null &&
            matchingLocal?.statusText?.contains("At ${matchedSafeZone.name}", ignoreCase = true) == true
        val isSamePlace = (isMemberAtHome && wasMemberAtHome) || (isMemberAtSafeZone && wasMemberAtThisSafeZone)

        val physicalDistKm = if (matchingLocal != null && matchingLocal.x != 0.0 && matchingLocal.y != 0.0 &&
            targetMemberX != 0.0 && targetMemberY != 0.0
        ) {
            Math.hypot(
                (matchingLocal.x - targetMemberX) * 111.0 * Math.cos(Math.toRadians(targetMemberY)),
                (matchingLocal.y - targetMemberY) * 111.0
            )
        } else 0.0

        val movedDistanceKm = if (isSamePlace && physicalDistKm <= 0.15) 0.0 else physicalDistKm
        val timeDeltaSec = if (matchingLocal != null && matchingLocal.lastActive > 0L && targetLastActive > matchingLocal.lastActive) {
            (targetLastActive - matchingLocal.lastActive) / 1000.0
        } else 0.0

        val derivedSpeedMph = if (!isStationaryInBarrier && !isSamePlace && timeDeltaSec in 1.0..300.0 && movedDistanceKm > 0.025) {
            (movedDistanceKm / timeDeltaSec) * 3600.0 * 0.621371
        } else 0.0

        val resolvedSpeedMph = when {
            isStationaryInBarrier -> 0.0
            cloudM.speedMph >= 0.6 -> cloudM.speedMph
            derivedSpeedMph >= 0.8 -> Math.round(derivedSpeedMph * 10.0) / 10.0
            else -> 0.0
        }
        val isMoving = if (isStationaryInBarrier) false else (resolvedSpeedMph >= 1.2 || derivedSpeedMph >= 1.5)
        val hasStatusTransitioned = (isMemberAtHome != wasMemberAtHome) ||
            (isMemberAtSafeZone != wasMemberAtThisSafeZone) ||
            (!isMemberAtHome && !isMemberAtSafeZone && wasInBarrier) ||
            (physicalDistKm > 0.15)

        val locationSince = computeLocationSince(
            isMoving, isSamePlace, hasStatusTransitioned, physicalDistKm, cloudM.locationSince, matchingLocal
        )

        val isLocallyPaused = kPrefs.getBoolean("is_member_paused_${cloudM.id}", false) ||
            kPrefs.getBoolean("is_member_paused_$cleanKey", false)
        val isMemberLocPaused = cloudM.isLocationPaused || isLocallyPaused || cloudM.statusText.contains("Paused", ignoreCase = true)
        val finalStatus = when {
            isMemberLocPaused -> "⏸️ Paused (Home Sleep)"
            isMemberAtHome && isStationaryInBarrier -> "At Home (Live GPS)"
            isMemberAtSafeZone && isStationaryInBarrier -> "At ${matchedSafeZone!!.name}"
            else -> cloudM.statusText
        }
        val finalSpeedMph = if (isMemberLocPaused || isStationaryInBarrier) 0.0 else resolvedSpeedMph
        val finalComingHome = if (isMemberLocPaused || isStationaryInBarrier) false else cloudM.isComingHome
        val finalEta = if (isMemberLocPaused || isStationaryInBarrier) 0 else cloudM.etaMinutes
        val finalX = if (isMemberAtHome && isStationaryInBarrier) homeLng
        else if (isMemberAtSafeZone && isStationaryInBarrier) matchedSafeZone!!.longitude else targetMemberX
        val finalY = if (isMemberAtHome && isStationaryInBarrier) homeLat
        else if (isMemberAtSafeZone && isStationaryInBarrier) matchedSafeZone!!.latitude else targetMemberY

        val resolvedName = resolveAndPersistName(cloudM, contactsPrefs)
        val finalEmoji = resolveEmoji(cloudM, cleanKey, resolvedName, matchingLocal, matchingByName, contactsPrefs)
        val resolvedColor = contactsPrefs.getString("color_${cloudM.id}", "")?.takeIf { it.isNotBlank() }
            ?: contactsPrefs.getString("color_$cleanKey", "")?.takeIf { it.isNotBlank() }
            ?: cloudM.avatarColorHex.takeIf { it.isNotBlank() }
            ?: matchingLocal?.avatarColorHex ?: "#0061A4"

        val mappedLocal = FamilyMember(
            id = cloudM.id, name = resolvedName, avatarColorHex = resolvedColor,
            x = finalX, y = finalY, batteryPercentage = cloudM.batteryPercentage,
            isCharging = cloudM.isCharging, speedMph = finalSpeedMph,
            statusText = finalStatus, isComingHome = finalComingHome,
            etaMinutes = finalEta, avatarEmoji = finalEmoji,
            phoneNumber = if (matchingLocal?.phoneNumber?.isNotBlank() == true) matchingLocal.phoneNumber else resolvedPhone,
            photoPath = if (matchingLocal?.photoPath?.isNotBlank() == true) matchingLocal.photoPath else resolvedPhoto,
            lastActive = targetLastActive,
            locationSince = locationSince,
            isLocationPaused = isMemberLocPaused
        )

        if (matchingByName != null && matchingByName.id != cloudM.id) {
            repository.deleteMember(matchingByName)
            repository.clearBreadcrumbsForMember(matchingByName.id)
        }
        if (matchingLocal != null && matchingLocal.id != cloudM.id) {
            repository.deleteMember(matchingLocal)
            repository.clearBreadcrumbsForMember(matchingLocal.id)
        }
        repository.updateMember(mappedLocal)
        if (mappedLocal.x != 0.0 && mappedLocal.y != 0.0) {
            repository.recordBreadcrumbThrottled(mappedLocal.id, mappedLocal.y, mappedLocal.x, mappedLocal.speedMph)
            TransitClassifier.observeSample(
                memberId = mappedLocal.id,
                lat = mappedLocal.y,
                lng = mappedLocal.x,
                reportedSpeedMph = mappedLocal.speedMph,
                statusText = mappedLocal.statusText,
                isRailway = RailwayTransitDetector.isMemberOnRailway(mappedLocal.id),
                cloudTransitMode = cloudM.transitMode
            )
            RailwayTransitDetector.checkRailwayCorridorAsync(
                memberId = mappedLocal.id,
                lat = mappedLocal.y,
                lng = mappedLocal.x,
                speedMph = mappedLocal.speedMph
            )
        }
    }

    private fun resolveAndCacheContactInfo(
        cloudM: CloudMember,
        cleanKey: String,
        matchingLocal: FamilyMember?,
        matchingByName: FamilyMember?,
        contactsPrefs: SharedPreferences
    ): Pair<String, String> {
        val filesDir = application.filesDir
        val isKnownFamilyMember = cleanKey.contains("isabel") || cleanKey.contains("annette") ||
            cleanKey.contains("dad") || cleanKey.contains("louis") || cleanKey.contains("eloise")
        val fallbackPhoto = when {
            cleanKey.contains("isabel") -> contactsPrefs.getString("photo_isabel", "")?.takeIf { it.isNotBlank() }
                ?: File(filesDir, "profile_1780424521532.jpg").absolutePath
            cleanKey.contains("annette") -> contactsPrefs.getString("photo_annette", "")?.takeIf { it.isNotBlank() }
                ?: File(filesDir, "profile_1781086356923.jpg").absolutePath
            cleanKey.contains("eloise") -> contactsPrefs.getString("photo_eloise", "")?.takeIf { it.isNotBlank() } ?: ""
            cleanKey.contains("dad") || cleanKey.contains("louis") -> contactsPrefs.getString("photo_dad", "")?.takeIf { it.isNotBlank() }
                ?: File(filesDir, "profile_1780170267190.jpg").absolutePath
            else -> ""
        }
        val fallbackPhone = when {
            cleanKey.contains("isabel") -> contactsPrefs.getString("phone_isabel", "") ?: "+447760477416"
            cleanKey.contains("annette") -> contactsPrefs.getString("phone_annette", "") ?: "+447803171262"
            cleanKey.contains("eloise") -> contactsPrefs.getString("phone_eloise", "") ?: ""
            cleanKey.contains("dad") || cleanKey.contains("louis") -> contactsPrefs.getString("phone_dad", "") ?: "+447802436159"
            else -> ""
        }

        val nameLower = cloudM.name.lowercase().trim()
        val resolvedPhone = when {
            matchingLocal?.phoneNumber?.isNotBlank() == true -> matchingLocal.phoneNumber
            matchingByName?.phoneNumber?.isNotBlank() == true -> matchingByName.phoneNumber
            contactsPrefs.getString("phone_$cleanKey", "")?.isNotBlank() == true -> contactsPrefs.getString("phone_$cleanKey", "")!!
            contactsPrefs.getString("phone_$nameLower", "")?.isNotBlank() == true -> contactsPrefs.getString("phone_$nameLower", "")!!
            fallbackPhone.isNotBlank() -> fallbackPhone
            else -> ""
        }
        val resolvedPhoto = when {
            matchingLocal?.photoPath?.isNotBlank() == true -> matchingLocal.photoPath
            matchingByName?.photoPath?.isNotBlank() == true -> matchingByName.photoPath
            contactsPrefs.getString("photo_$cleanKey", "")?.isNotBlank() == true -> contactsPrefs.getString("photo_$cleanKey", "")!!
            contactsPrefs.getString("photo_$nameLower", "")?.isNotBlank() == true -> contactsPrefs.getString("photo_$nameLower", "")!!
            isKnownFamilyMember && fallbackPhoto.isNotBlank() -> fallbackPhoto
            else -> ""
        }

        if (resolvedPhone.isNotBlank() || resolvedPhoto.isNotBlank()) {
            contactsPrefs.edit().apply {
                if (resolvedPhone.isNotBlank()) {
                    putString("phone_$cleanKey", resolvedPhone)
                    putString("phone_$nameLower", resolvedPhone)
                }
                if (resolvedPhoto.isNotBlank()) {
                    putString("photo_$cleanKey", resolvedPhoto)
                    putString("photo_$nameLower", resolvedPhoto)
                }
                apply()
            }
        }
        return resolvedPhone to resolvedPhoto
    }

    private suspend fun emitStatusActivityIfChanged(cloudM: CloudMember, matchingLocal: FamilyMember) {
        val currentStatus = cloudM.statusText
        if (matchingLocal.statusText == currentStatus) return
        if (currentStatus.contains("🚨 EMERGENCY SOS ACTIVE")) {
            repository.insertLog(ActivityLog(memberId = cloudM.id, memberName = cloudM.name, actionText = "🚨 Triggered EMERGENCY SOS ALERT distress beacon!", iconName = "critical"))
            uiEvents.emit("🚨 SOS ALERT: ${cloudM.name} triggered SOS panic button!")
        } else if (currentStatus.startsWith("💬 Reaction: ")) {
            if (lastProcessedReaction[cloudM.id] != currentStatus) {
                lastProcessedReaction[cloudM.id] = currentStatus
                repository.insertLog(ActivityLog(memberId = cloudM.id, memberName = cloudM.name, actionText = "sent reaction: ${currentStatus.substringAfter("Reaction: ")}", iconName = "check_in"))
                uiEvents.emit("${cloudM.name} sent reaction: ${currentStatus.substringAfter("Reaction: ")}")
            }
        } else if (currentStatus.contains("📍 Checked in safely")) {
            if (lastProcessedCheckIn[cloudM.id] != currentStatus) {
                lastProcessedCheckIn[cloudM.id] = currentStatus
                repository.insertLog(ActivityLog(memberId = cloudM.id, memberName = cloudM.name, actionText = "📍 checked in safely at Home base", iconName = "check_in"))
                uiEvents.emit("📍 ${cloudM.name} checked in safely at Home!")
            }
        }
    }

    private fun computeLocationSince(
        isMoving: Boolean,
        isSamePlace: Boolean,
        hasStatusTransitioned: Boolean,
        physicalDistKm: Double,
        remoteSince: Long,
        matchingLocal: FamilyMember?
    ): Long {
        if (isMoving) return 0L
        val now = System.currentTimeMillis()
        return when {
            isSamePlace && !hasStatusTransitioned && matchingLocal != null && matchingLocal.locationSince > 0L ->
                matchingLocal.locationSince
            remoteSince > 0L && remoteSince <= now + 60_000L &&
                (matchingLocal == null || matchingLocal.lastActive <= 0L || remoteSince >= matchingLocal.lastActive - 120_000L || !hasStatusTransitioned) ->
                minOf(remoteSince, now)
            hasStatusTransitioned || physicalDistKm > 0.15 -> now
            matchingLocal != null && matchingLocal.locationSince > 0L && physicalDistKm <= 0.08 ->
                matchingLocal.locationSince
            else -> now
        }
    }

    private fun resolveAndPersistName(cloudM: CloudMember, contactsPrefs: SharedPreferences): String {
        val locallyEditedName = contactsPrefs.getString("edited_name_${cloudM.id}", "")?.trim()?.takeIf { it.isNotBlank() }
        val resolvedName = locallyEditedName ?: cloudM.name
        if (resolvedName.isNotBlank()) {
            contactsPrefs.edit().putString("edited_name_${cloudM.id}", resolvedName).apply()
        }
        return resolvedName
    }

    private fun resolveEmoji(
        cloudM: CloudMember,
        cleanKey: String,
        resolvedName: String,
        matchingLocal: FamilyMember?,
        matchingByName: FamilyMember?,
        contactsPrefs: SharedPreferences
    ): String {
        val fallbackEmoji = when {
            cleanKey.contains("dad") || cleanKey.contains("louis") -> "👨"
            cleanKey.contains("isabel") -> "👩‍🎓"
            cleanKey.contains("annette") -> "👩"
            cleanKey.contains("eloise") -> "👧"
            else -> ""
        }
        val rawEmoji = when {
            cloudM.avatarEmoji.isNotBlank() -> cloudM.avatarEmoji
            matchingLocal?.avatarEmoji?.isNotBlank() == true -> matchingLocal.avatarEmoji
            matchingByName?.avatarEmoji?.isNotBlank() == true -> matchingByName.avatarEmoji
            fallbackEmoji.isNotBlank() -> fallbackEmoji
            else -> ""
        }
        val sanitized = IdentityUtils.sanitizeAvatarEmoji(rawEmoji, resolvedName, cloudM.id)
        val locallyEditedEmoji = contactsPrefs.getString("emoji_${cloudM.id}", "")?.takeIf { it.isNotBlank() }
            ?: contactsPrefs.getString("emoji_$cleanKey", "")?.takeIf { it.isNotBlank() }
        return locallyEditedEmoji ?: sanitized
    }
}
