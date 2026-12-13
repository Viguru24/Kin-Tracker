package com.example.data.sync

import android.content.SharedPreferences
import com.example.data.CloudMember
import com.example.data.FamilyMember
import com.example.data.FamilyRepository
import com.example.data.IdentityUtils

/**
 * Pure and repository-backed helpers for deduplicating cloud members, purging
 * rogue/mock/deleted entries, preserving newest timestamps, and pruning stale local records.
 */
internal object CloudMemberPayloadFilter {

    private val KNOWN_FAMILY_KEYWORDS = listOf(
        "isabel", "eloise", "annette", "dad", "louis", "wife",
        "daughter", "mama", "mom", "mother", "tab", "tablet"
    )
    private const val STALE_THRESHOLD_MS = 7 * 24 * 3600 * 1000L

    fun isRogueForeignMember(member: CloudMember): Boolean {
        val id = member.id
        val nameLower = member.name.lowercase()
        return id.contains("f76748") || id.contains("b6663c") ||
            nameLower.contains("maryam") ||
            (member.y != 0.0 && (member.y < 49.0 || member.y > 61.0 || member.x < -11.0 || member.x > 3.0))
    }

    fun isMockMember(id: String, name: String): Boolean {
        return id.contains("abc123") || id.startsWith("mock_") ||
            id.startsWith("device_test_") || name.lowercase().trim() == "test explorer"
    }

    fun deduplicateByCanonicalIdentity(
        members: MutableMap<String, CloudMember>,
        myCloudId: String,
        myCanonicalKey: String
    ) {
        val membersByCanonical = members.values.groupBy {
            IdentityUtils.getCanonicalPersonKey(it.name, it.id)
        }
        for ((canonKey, list) in membersByCanonical) {
            if (list.size <= 1) continue
            if (canonKey == myCanonicalKey) {
                for (stale in list) {
                    if (stale.id != myCloudId) {
                        members.remove(stale.id)
                    }
                }
            } else {
                val newest = list.maxWithOrNull(
                    compareBy<CloudMember> { it.id.startsWith("device_") }.thenBy { it.lastActive }
                )
                for (stale in list) {
                    if (stale.id != newest?.id) {
                        members.remove(stale.id)
                    }
                }
            }
        }
    }

    fun filterDisallowedEntries(
        members: MutableMap<String, CloudMember>,
        myCloudId: String,
        myDeviceUuid: String,
        deletedMembersPrefs: SharedPreferences
    ) {
        val keysToRemove = members.filter { entry ->
            val entryId = entry.key
            val entryName = entry.value.name.lowercase().trim()
            val isMyDevice = entryId == myCloudId || entryId.endsWith("_$myDeviceUuid")
            if (isMyDevice) return@filter false

            val isExplicitlyDeleted = deletedMembersPrefs.getBoolean("deleted_$entryId", false) ||
                deletedMembersPrefs.getBoolean("deleted_member_$entryId", false)
            val isOldMock = isMockMember(entryId, entry.value.name)
            val isKnownFamily = KNOWN_FAMILY_KEYWORDS.any { entryName.contains(it) } ||
                entryId.contains("isabel") || entryId.contains("eloise") || entryId.contains("tab")
            val isStaleUnknown = !isKnownFamily &&
                (System.currentTimeMillis() - entry.value.lastActive) > STALE_THRESHOLD_MS

            isExplicitlyDeleted || isOldMock || isStaleUnknown || isRogueForeignMember(entry.value)
        }.keys

        for (k in keysToRemove) {
            members.remove(k)
        }
    }

    fun preserveNewerLocalTimestamps(
        members: MutableMap<String, CloudMember>,
        existingLocal: List<FamilyMember>,
        myCloudId: String
    ) {
        for ((k, cloudM) in members) {
            if (k == myCloudId) continue
            if (cloudM.statusText == "🚨 ALARM" || cloudM.alarmRequestedAt > 0L) continue
            val localM = existingLocal.firstOrNull { it.id == k }
            if (localM != null && localM.lastActive > cloudM.lastActive && localM.x != 0.0 && localM.y != 0.0) {
                members[k] = cloudM.copy(
                    x = localM.x,
                    y = localM.y,
                    speedMph = localM.speedMph,
                    statusText = localM.statusText,
                    lastActive = localM.lastActive
                )
            }
        }
    }

    suspend fun pruneRemovedLocalMembers(
        repository: FamilyRepository,
        existingLocal: List<FamilyMember>,
        cloudMembers: Map<String, CloudMember>,
        myCloudId: String,
        myDeviceUuid: String,
        deletedMembersPrefs: SharedPreferences,
        liveServerFetchSuccess: Boolean,
        isSimulationMode: Boolean
    ) {
        val validCloudIds = cloudMembers.keys.toSet()
        val validCloudUuids = validCloudIds.mapNotNull {
            if (it.contains("_")) it.substringAfterLast("_").takeIf { u -> u.length >= 4 } else null
        }.toSet()
        val serverRemovedIds = SyncResolutionHelper.findServerRemovedLocalMembers(
            existingLocal = existingLocal,
            cloudMembers = cloudMembers,
            myCloudId = myCloudId,
            myDeviceUuid = myDeviceUuid,
            liveServerFetchSuccess = liveServerFetchSuccess,
            isSimulationMode = isSimulationMode
        ).map { it.id }.toSet()

        for (localM in existingLocal) {
            if (localM.id == "me") continue
            if (localM.id == myCloudId || localM.id.endsWith("_$myDeviceUuid")) continue

            val localUuid = if (localM.id.contains("_")) localM.id.substringAfterLast("_") else ""
            val isExplicitlyDeleted = deletedMembersPrefs.getBoolean("deleted_${localM.id}", false) ||
                deletedMembersPrefs.getBoolean("deleted_member_${localM.id}", false)

            val localCanonKey = IdentityUtils.getCanonicalPersonKey(localM.name, localM.id)
            val isNotInCloud = !validCloudIds.contains(localM.id)
            val hasReplacementInCloud = (localUuid.length >= 4 && validCloudUuids.contains(localUuid)) ||
                cloudMembers.values.any { IdentityUtils.getCanonicalPersonKey(it.name, it.id) == localCanonKey }

            if (isExplicitlyDeleted ||
                serverRemovedIds.contains(localM.id) ||
                (isNotInCloud && hasReplacementInCloud) ||
                (isNotInCloud && (localM.id.contains("abc123") || localM.id.startsWith("mock_")))
            ) {
                repository.deleteMember(localM)
                repository.clearBreadcrumbsForMember(localM.id)
            }
        }
    }

    fun isWorkNearSchool(workLat: Double, workLng: Double): Boolean {
        return Math.hypot((workLat - 51.33016) * 111.0, (workLng - (-0.14228)) * 111.0) < 0.6 ||
            Math.hypot((workLat - 51.3280) * 111.0, (workLng - (-0.1405)) * 111.0) < 0.6
    }
}
