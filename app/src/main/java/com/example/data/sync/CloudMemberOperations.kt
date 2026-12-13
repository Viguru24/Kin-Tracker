package com.example.data.sync

import com.example.data.CloudMember
import com.example.data.FamilyMember
import com.example.data.FamilyRepository
import com.example.data.IdentityUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * Handles targeted cloud mutations for members, shopping items, and duplicate cleanup.
 */
internal class CloudMemberOperations(
    private val transport: CloudSyncTransport,
    private val repository: FamilyRepository,
    private val scope: CoroutineScope,
    private val uiEvents: MutableSharedFlow<String>,
    private val groupSyncToken: StateFlow<String>,
    private val myDeviceName: StateFlow<String>,
    private val myDeviceUUID: StateFlow<String>
) {
    suspend fun removeMemberFromCloud(memberId: String, memberName: String) {
        val token = groupSyncToken.value
        if (token.isBlank()) return
        try {
            val payload = transport.getGroupData(token) ?: return
            val updatedMembers = payload.members.toMutableMap()
            val myCloudId = SyncResolutionHelper.buildMyCloudId(myDeviceName.value, myDeviceUUID.value)

            val targetUuid = if (memberId.startsWith("device_") && memberId.contains("_")) memberId.substringAfterLast("_") else ""
            val cleanTargetName = memberName.lowercase().replace(
                Regex("\\s*\\((You|Wife|Dad|Mama|Daughter|Older Daughter|Younger Daughter|Sister|Son|Mom|Mother|Father|Other Device)\\)", RegexOption.IGNORE_CASE),
                ""
            ).trim()

            val keysToRemove = updatedMembers.filter { entry ->
                if (entry.key == myCloudId || (myDeviceUUID.value.isNotBlank() && entry.key.endsWith("_${myDeviceUUID.value}"))) {
                    return@filter false
                }
                val isExactMatch = entry.key == memberId || entry.value.id == memberId || entry.key.endsWith("_$memberId")
                val isUuidMatch = targetUuid.length >= 4 && (entry.key.endsWith("_$targetUuid") || entry.value.id.endsWith("_$targetUuid"))
                val isOldDuplicateName = cleanTargetName.isNotBlank() &&
                    entry.value.name.lowercase().trim() == cleanTargetName &&
                    (entry.key.contains("abc123") || entry.key.startsWith("mock_"))

                isExactMatch || isUuidMatch || isOldDuplicateName
            }.keys

            for (k in keysToRemove) {
                updatedMembers.remove(k)
            }

            val updatedPayload = payload.copy(
                lastUpdated = System.currentTimeMillis(),
                members = updatedMembers
            )
            transport.updateGroupData(token, updatedPayload)
        } catch (_: Exception) {}
    }

    fun renameDeviceInCircle(updated: FamilyMember) {
        scope.launch {
            val token = groupSyncToken.value
            if (token.isBlank()) return@launch
            try {
                val payload = transport.getGroupData(token) ?: return@launch
                val updatedMembers = payload.members.toMutableMap()

                val updatedTargetId = updated.id
                val updatedTargetUuid = if (updatedTargetId.startsWith("device_") && updatedTargetId.contains("_")) {
                    updatedTargetId.substringAfterLast("_")
                } else ""

                val targetEntry = updatedMembers.entries.firstOrNull {
                    it.key == updatedTargetId || it.value.id == updatedTargetId ||
                        (updatedTargetUuid.length >= 4 && (it.key.endsWith("_$updatedTargetUuid") || it.value.id.endsWith("_$updatedTargetUuid")))
                }

                val oldKey = targetEntry?.key ?: updatedTargetId
                val oldMember = targetEntry?.value

                val newCloudMember = oldMember?.copy(
                    name = updated.name,
                    avatarColorHex = updated.avatarColorHex.ifBlank { oldMember.avatarColorHex },
                    avatarEmoji = updated.avatarEmoji.ifBlank { oldMember.avatarEmoji },
                    lastActive = System.currentTimeMillis()
                ) ?: CloudMember(
                    id = oldKey,
                    name = updated.name,
                    avatarColorHex = updated.avatarColorHex,
                    x = updated.x,
                    y = updated.y,
                    batteryPercentage = updated.batteryPercentage,
                    isCharging = updated.isCharging,
                    speedMph = updated.speedMph,
                    statusText = updated.statusText,
                    isComingHome = updated.isComingHome,
                    etaMinutes = updated.etaMinutes,
                    lastActive = System.currentTimeMillis(),
                    avatarEmoji = updated.avatarEmoji
                )

                val newKey = if (updatedTargetUuid.length >= 4) {
                    SyncResolutionHelper.buildMyCloudId(updated.name, updatedTargetUuid)
                } else oldKey

                if (updatedTargetUuid.length >= 4) {
                    val toRemove = updatedMembers.filter {
                        it.key.endsWith("_$updatedTargetUuid") || it.value.id.endsWith("_$updatedTargetUuid")
                    }.keys
                    toRemove.forEach { updatedMembers.remove(it) }
                } else {
                    updatedMembers.remove(oldKey)
                }

                updatedMembers[newKey] = newCloudMember.copy(id = newKey)
                transport.updateGroupData(token, payload.copy(lastUpdated = System.currentTimeMillis(), members = updatedMembers))
                transport.renameMemberRest(token, oldKey, updated.name, updated.avatarColorHex, updated.avatarEmoji)
                uiEvents.emit("Renamed ${updated.name} across circle!")
            } catch (_: Exception) {}
        }
    }

    suspend fun removeShoppingItemFromCloud(itemName: String) {
        val token = groupSyncToken.value
        if (token.isBlank()) return
        try {
            val payload = transport.getGroupData(token) ?: return
            val cleanTarget = itemName.lowercase().replace("[^a-z0-9]".toRegex(), "").trim()
            val rawTarget = itemName.lowercase().trim()
            val delTime = System.currentTimeMillis()
            val updatedShopping = payload.shoppingItems.filter {
                val itNorm = it.name.lowercase().replace("[^a-z0-9]".toRegex(), "").trim()
                itNorm != cleanTarget && !it.name.equals(itemName, ignoreCase = true)
            }
            val updatedDeletions = payload.deletedShoppingItems.toMutableMap()
            updatedDeletions[cleanTarget] = delTime
            updatedDeletions[rawTarget] = delTime
            transport.updateGroupData(
                token,
                payload.copy(
                    lastUpdated = delTime,
                    shoppingItems = updatedShopping,
                    deletedShoppingItems = updatedDeletions
                )
            )
        } catch (_: Exception) {}
    }

    suspend fun unmarkShoppingItemDeletedInCloud(itemName: String) {
        val token = groupSyncToken.value
        if (token.isBlank()) return
        try {
            val payload = transport.getGroupData(token) ?: return
            val cleanTarget = itemName.lowercase().replace("[^a-z0-9]".toRegex(), "").trim()
            val rawTarget = itemName.lowercase().trim()
            if (payload.deletedShoppingItems.containsKey(cleanTarget) || payload.deletedShoppingItems.containsKey(rawTarget)) {
                val updatedDeletions = payload.deletedShoppingItems.toMutableMap()
                updatedDeletions.remove(cleanTarget)
                updatedDeletions.remove(rawTarget)
                transport.updateGroupData(
                    token,
                    payload.copy(lastUpdated = System.currentTimeMillis(), deletedShoppingItems = updatedDeletions)
                )
            }
        } catch (_: Exception) {}
    }

    suspend fun cleanupDuplicatesNow(): Int {
        val token = groupSyncToken.value
        if (token.isBlank()) return 0
        return try {
            val payload = transport.getGroupData(token) ?: return 0
            val updatedMembers = payload.members.toMutableMap()
            val beforeCount = updatedMembers.size
            val myCloudId = SyncResolutionHelper.buildMyCloudId(myDeviceName.value, myDeviceUUID.value)
            val myCanonicalKey = IdentityUtils.getCanonicalPersonKey(myDeviceName.value, myDeviceUUID.value)

            CloudMemberPayloadFilter.deduplicateByCanonicalIdentity(updatedMembers, myCloudId, myCanonicalKey)
            val mockKeys = updatedMembers.keys.filter { it.contains("abc123") || it.startsWith("mock_") }
            for (k in mockKeys) updatedMembers.remove(k)

            val removedCount = beforeCount - updatedMembers.size
            if (removedCount > 0) {
                transport.updateGroupData(token, payload.copy(lastUpdated = System.currentTimeMillis(), members = updatedMembers))
                val existingLocal = repository.getFamilyMembersOnce()
                for (localM in existingLocal) {
                    if (localM.id == "me") continue
                    if (localM.id == myCloudId || localM.id.endsWith("_${myDeviceUUID.value}")) continue
                    if (!updatedMembers.containsKey(localM.id)) {
                        repository.deleteMember(localM)
                        repository.clearBreadcrumbsForMember(localM.id)
                    }
                }
            }
            removedCount
        } catch (_: Exception) {
            0
        }
    }
}
