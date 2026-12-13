package com.example.ui.viewmodel

import android.app.Application
import android.content.Context
import com.example.data.AppUpdateManager
import com.example.data.FamilyMember
import com.example.data.FamilyRepository
import com.example.data.GeoUtils
import com.example.data.GroupPinMapping
import com.example.data.IdentityUtils
import com.example.data.UpdateInfo
import com.example.data.sync.SyncResolutionHelper
import com.example.ui.CloudSyncManager
import com.example.ui.SimulationEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import java.io.File

internal class FamilyInitializer(
    private val application: Application,
    private val repository: FamilyRepository,
    private val scope: CoroutineScope,
    private val uiEvents: MutableSharedFlow<String>,
    private val cloudSyncManager: CloudSyncManager,
    private val simulationEngine: SimulationEngine,
    private val updateManager: AppUpdateManager,
    private val availableUpdate: MutableStateFlow<UpdateInfo?>,
    private val activeGroupPinCode: MutableStateFlow<String>,
    private val groupSyncToken: MutableStateFlow<String>,
    private val activeGroupCreatorId: MutableStateFlow<String>,
    private val isCloudSyncEnabled: MutableStateFlow<Boolean>,
    private val isWifeCloudSimulationEnabled: MutableStateFlow<Boolean>,
    private val myDeviceName: MutableStateFlow<String>,
    private val myDeviceColor: MutableStateFlow<String>,
    private val myDeviceEmoji: MutableStateFlow<String>,
    private val myDevicePhone: MutableStateFlow<String>,
    private val myDevicePhotoPath: MutableStateFlow<String>,
    private val myDeviceUUID: MutableStateFlow<String>,
    private val getHomeLat: () -> Double,
    private val getHomeLng: () -> Double,
    private val savePreferences: () -> Unit,
    private val autoProvisionGroupSync: () -> Unit
) {
    fun initializeData() {
        scope.launch {
            val homeLat = getHomeLat()
            val homeLng = getHomeLng()
            repository.ensureDefaultDataInserted(homeLat, homeLng)

            val storedPin = activeGroupPinCode.value
            val storedToken = groupSyncToken.value
            val storedCreator = activeGroupCreatorId.value

            if (storedPin.isNotBlank()) {
                if (repository.getGroupPinMappingByPin(storedPin) == null) {
                    repository.insertGroupPinMapping(
                        GroupPinMapping(
                            pinCode = storedPin,
                            groupToken = storedToken,
                            groupName = if (storedPin == "4666") "Family Circle" else "Joined Circle",
                            creatorId = storedCreator,
                            createdTimestamp = System.currentTimeMillis(),
                            isOwner = storedCreator == myDeviceUUID.value,
                            isActive = true
                        )
                    )
                } else {
                    repository.activateGroup(storedPin)
                }
            }

            repository.getActiveGroupPinMappingOnce()?.let { activeGroup ->
                groupSyncToken.value = activeGroup.groupToken
                activeGroupPinCode.value = activeGroup.pinCode
                activeGroupCreatorId.value = activeGroup.creatorId
                isCloudSyncEnabled.value = true
                savePreferences()
            }

            reconcileSafeZones()

            val prefs = application.getSharedPreferences("kintracker_prefs", Context.MODE_PRIVATE)
            val savedLocationSince = prefs.getLong("my_location_since", 0L)
            if (savedLocationSince == 0L) {
                prefs.edit().putLong("my_location_since", System.currentTimeMillis()).apply()
            }

            val current = repository.getFamilyMembersOnce()
            deduplicateMembersInDb(current)
            restoreContactsAndPhotos(current, homeLat, homeLng)
            ensureMeMemberSynced(current, homeLat, homeLng, savedLocationSince)

            simulationEngine.start()
            if (isCloudSyncEnabled.value) {
                if (groupSyncToken.value.isBlank()) {
                    autoProvisionGroupSync()
                } else {
                    cloudSyncManager.startCloudSyncLoop()
                    if (isWifeCloudSimulationEnabled.value) {
                        simulationEngine.startWifeCloudSimulationLoop()
                    }
                }
            }

            scope.launch {
                try {
                    val update = updateManager.checkForUpdates()
                    if (update != null) {
                        availableUpdate.value = update
                    }
                } catch (_: Exception) {}
            }
        }
    }

    private suspend fun reconcileSafeZones() {
        try {
            val existingZones = repository.getAllSafeZonesOnce()

            val rogueZones = existingZones.filter {
                it.id == "zone_oasis_academy_byron" ||
                    it.id == "zone_woodcote_school" ||
                    it.name.contains("Byron", ignoreCase = true) ||
                    (it.name.contains("Woodcote", ignoreCase = true) && it.name.contains("Primary", ignoreCase = true))
            }
            rogueZones.forEach { repository.deleteSafeZone(it) }

            val highSchoolMatch = existingZones.firstOrNull {
                it.id == "zone_woodcote_high_school" ||
                    (it.name.contains("Woodcote", ignoreCase = true) && it.name.contains("High", ignoreCase = true)) ||
                    it.name.contains("Woodcoat", ignoreCase = true)
            }
            if (highSchoolMatch == null) {
                repository.insertSafeZone(GeoUtils.DEFAULT_WOODCOTE_HIGH_SCHOOL)
            } else {
                val isLegacyCoord = Math.abs(highSchoolMatch.latitude - 51.3205711) < 0.001
                val newLat = if (isLegacyCoord) GeoUtils.DEFAULT_WOODCOTE_HIGH_SCHOOL.latitude else highSchoolMatch.latitude
                val newLng = if (isLegacyCoord) GeoUtils.DEFAULT_WOODCOTE_HIGH_SCHOOL.longitude else highSchoolMatch.longitude
                repository.insertSafeZone(
                    highSchoolMatch.copy(
                        latitude = newLat,
                        longitude = newLng,
                        radiusMeters = maxOf(highSchoolMatch.radiusMeters, 220.0)
                    )
                )
            }

            val metaPrefs = application.getSharedPreferences("safe_zone_sync_meta", Context.MODE_PRIVATE)
            for (seed in GeoUtils.INITIAL_SEEDED_WORKPLACES) {
                val present = existingZones.any { it.id == seed.id }
                if (!present && !SyncResolutionHelper.isSafeZoneDeleted(metaPrefs, seed.id)) {
                    repository.insertSafeZone(seed)
                }
            }
        } catch (_: Exception) {}
    }

    private suspend fun deduplicateMembersInDb(current: List<FamilyMember>) {
        val myCanonicalKey = IdentityUtils.getCanonicalPersonKey(myDeviceName.value, myDeviceUUID.value)
        val groupedByCanonical = current.groupBy { IdentityUtils.getCanonicalPersonKey(it.name, it.id) }
        for ((canonKey, group) in groupedByCanonical) {
            if (group.size > 1) {
                if (canonKey == myCanonicalKey || group.any { it.id == "me" }) {
                    for (stale in group) {
                        if (stale.id != "me") {
                            repository.deleteMember(stale)
                            repository.clearBreadcrumbsForMember(stale.id)
                        }
                    }
                } else {
                    val best = group.maxWithOrNull(
                        compareBy<FamilyMember> { it.id.startsWith("device_") }.thenBy { it.lastActive }
                    )
                    for (stale in group) {
                        if (stale.id != best?.id) {
                            repository.deleteMember(stale)
                            repository.clearBreadcrumbsForMember(stale.id)
                        }
                    }
                }
            }
        }
    }

    private suspend fun restoreContactsAndPhotos(
        current: List<FamilyMember>,
        homeLat: Double,
        homeLng: Double
    ) {
        val contactsPrefs = application.getSharedPreferences("kintracker_contacts", Context.MODE_PRIVATE)
        val deletedMembersPrefs = application.getSharedPreferences("deleted_members", Context.MODE_PRIVATE)

        val unblockKeywords = listOf(
            "deleted_eloise", "deleted_isabel", "deleted_annette",
            "deleted_member_eloise", "deleted_member_isabel", "deleted_member_annette"
        )
        deletedMembersPrefs.edit().apply {
            for (key in deletedMembersPrefs.all.keys) {
                if (unblockKeywords.any { key.equals(it, ignoreCase = true) }) {
                    remove(key)
                }
            }
            apply()
        }

        val roleRegex = Regex("\\s*\\((You|Wife|Dad|Mama|Daughter|Older Daughter|Younger Daughter|Sister|Son|Mom|Mother|Father)\\)", RegexOption.IGNORE_CASE)
        for (m in current) {
            val cleanKey = m.name.lowercase().replace(roleRegex, "").trim()
            val isKnownFamily = cleanKey.contains("isabel") || cleanKey.contains("annette") ||
                cleanKey.contains("dad") || cleanKey.contains("louis") || cleanKey.contains("eloise")

            if (!isKnownFamily) {
                if (deletedMembersPrefs.getBoolean("deleted_${m.id}", false) ||
                    deletedMembersPrefs.getBoolean("deleted_$cleanKey", false) ||
                    deletedMembersPrefs.getBoolean("deleted_member_${m.id}", false) ||
                    deletedMembersPrefs.getBoolean("deleted_member_$cleanKey", false)
                ) {
                    repository.deleteMember(m)
                    repository.clearBreadcrumbsForMember(m.id)
                    continue
                }
            }

            val filesDir = application.filesDir
            val fallbackPhoto = when {
                cleanKey.contains("isabel") -> contactsPrefs.getString("photo_isabel", "")?.takeIf { it.isNotBlank() } ?: File(filesDir, "profile_1780424521532.jpg").absolutePath
                cleanKey.contains("annette") -> contactsPrefs.getString("photo_annette", "")?.takeIf { it.isNotBlank() } ?: File(filesDir, "profile_1781086356923.jpg").absolutePath
                cleanKey.contains("dad") || cleanKey.contains("louis") -> contactsPrefs.getString("photo_dad", "")?.takeIf { it.isNotBlank() } ?: File(filesDir, "profile_1780170267190.jpg").absolutePath
                cleanKey.contains("eloise") -> contactsPrefs.getString("photo_eloise", "") ?: ""
                else -> ""
            }

            val fallbackPhone = when {
                cleanKey.contains("isabel") -> contactsPrefs.getString("phone_isabel", "") ?: "+447760477416"
                cleanKey.contains("annette") -> contactsPrefs.getString("phone_annette", "") ?: "+447803171262"
                cleanKey.contains("dad") || cleanKey.contains("louis") -> contactsPrefs.getString("phone_dad", "") ?: "+447802436159"
                cleanKey.contains("eloise") -> contactsPrefs.getString("phone_eloise", "") ?: ""
                else -> ""
            }

            val resolvedPhoto = when {
                m.photoPath.isNotBlank() -> m.photoPath
                contactsPrefs.getString("photo_$cleanKey", "")?.isNotBlank() == true -> contactsPrefs.getString("photo_$cleanKey", "")!!
                fallbackPhoto.isNotBlank() -> fallbackPhoto
                else -> ""
            }

            val resolvedPhoneNum = when {
                m.phoneNumber.isNotBlank() -> m.phoneNumber
                contactsPrefs.getString("phone_$cleanKey", "")?.isNotBlank() == true -> contactsPrefs.getString("phone_$cleanKey", "")!!
                fallbackPhone.isNotBlank() -> fallbackPhone
                else -> ""
            }

            val isIsabel = m.id == "isabel" || (cleanKey.contains("isabel") && !m.id.startsWith("device_"))
            var targetX = m.x
            var targetY = m.y
            var targetStatus = m.statusText

            if (isIsabel && (m.statusText.contains("Dance Class") || m.statusText.contains("At School") || (m.x == 0.0 && m.y == 0.0) || (Math.hypot(m.x - homeLng, m.y - homeLat) * 111.0 > 100.0))) {
                targetX = homeLng
                targetY = homeLat
                targetStatus = "At Home"
            }

            if (resolvedPhoto != m.photoPath || resolvedPhoneNum != m.phoneNumber || targetX != m.x || targetY != m.y) {
                repository.updateMember(
                    m.copy(
                        photoPath = resolvedPhoto,
                        phoneNumber = resolvedPhoneNum,
                        x = targetX,
                        y = targetY,
                        statusText = targetStatus
                    )
                )
            }
        }
    }

    private suspend fun ensureMeMemberSynced(
        current: List<FamilyMember>,
        homeLat: Double,
        homeLng: Double,
        savedLocationSince: Long
    ) {
        if (current.none { it.id == "me" }) {
            repository.insertFamilyMembers(
                listOf(
                    FamilyMember(
                        "me",
                        myDeviceName.value,
                        myDeviceColor.value,
                        homeLng,
                        homeLat,
                        100,
                        false,
                        0.0,
                        "Syncing GPS...",
                        false,
                        0,
                        myDeviceEmoji.value,
                        myDevicePhone.value,
                        myDevicePhotoPath.value,
                        locationSince = savedLocationSince
                    )
                )
            )
        } else {
            current.first { it.id == "me" }.let {
                val resolvedName = if (it.name.isNotBlank() && it.name != "Dad" && myDeviceName.value == "Dad") it.name else myDeviceName.value
                if (myDeviceName.value != resolvedName) {
                    myDeviceName.value = resolvedName
                    savePreferences()
                }
                val resolvedSince = if (it.locationSince > 0L) it.locationSince else savedLocationSince
                repository.updateMember(
                    it.copy(
                        name = myDeviceName.value,
                        avatarColorHex = myDeviceColor.value,
                        avatarEmoji = myDeviceEmoji.value,
                        phoneNumber = myDevicePhone.value,
                        photoPath = myDevicePhotoPath.value,
                        locationSince = resolvedSince
                    )
                )
            }
        }
    }

    fun cleanDuplicates() = scope.launch {
        val removed = cloudSyncManager.cleanupDuplicatesNow()
        purgeDeletedCacheAndRefresh()
        if (removed > 0) {
            uiEvents.emit("🧹 Cleaned $removed duplicate device(s) from circle!")
        } else {
            uiEvents.emit("✅ Circle is clean. No duplicates found.")
        }
    }

    fun purgeDeletedCacheAndRefresh() {
        scope.launch {
            val deletedMembersPrefs = application.getSharedPreferences("deleted_members", Context.MODE_PRIVATE)
            val allCurrent = repository.getFamilyMembersOnce()
            val myCloudIdVal = "device_" + myDeviceName.value.lowercase().replace("\\s".toRegex(), "") + "_" + myDeviceUUID.value

            deduplicateMembersInDb(allCurrent)

            val roleRegex = Regex("\\s*\\((You|Wife|Dad|Mama|Daughter|Older Daughter|Younger Daughter|Sister|Son|Mom|Mother|Father|Other Device)\\)", RegexOption.IGNORE_CASE)
            for (m in allCurrent) {
                if (m.id == "me" || m.id == myCloudIdVal || (myDeviceUUID.value.isNotBlank() && m.id.endsWith("_" + myDeviceUUID.value))) continue
                val cleanKey = m.name.lowercase().replace(roleRegex, "").trim()
                if (deletedMembersPrefs.getBoolean("deleted_${m.id}", false) ||
                    deletedMembersPrefs.getBoolean("deleted_member_${m.id}", false) ||
                    (cleanKey.isNotBlank() && (deletedMembersPrefs.getBoolean("deleted_$cleanKey", false) || deletedMembersPrefs.getBoolean("deleted_member_$cleanKey", false)))
                ) {
                    repository.deleteMember(m)
                    repository.clearBreadcrumbsForMember(m.id)
                }
            }
            uiEvents.emit("Radar cache cleaned & refreshed!")
        }
    }
}
