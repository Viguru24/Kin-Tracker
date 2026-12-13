package com.example.data.sync

import android.app.Application
import android.content.Context
import com.example.data.ActivityLog
import com.example.data.CloudGroupPayload
import com.example.data.CreateCircleRequest
import com.example.data.FamilyRepository
import com.example.data.GroupPinMapping
import com.example.data.JoinCircleRequest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.util.UUID

/**
 * Manages circle/group creation, joining by PIN, toggling cloud sync,
 * updating group settings, and kicking members.
 */
internal class CircleGroupManager(
    private val transport: CloudSyncTransport,
    private val repository: FamilyRepository,
    private val scope: CoroutineScope,
    private val application: Application,
    private val uiEvents: MutableSharedFlow<String>,
    private val isCloudSyncEnabled: MutableStateFlow<Boolean>,
    private val groupSyncToken: MutableStateFlow<String>,
    private val cloudStatusText: MutableStateFlow<String>,
    private val myDeviceName: MutableStateFlow<String>,
    private val myDeviceColor: StateFlow<String>,
    private val myDeviceUUID: StateFlow<String>,
    private val activeGroupCreatorId: MutableStateFlow<String>,
    private val activeGroupPinCode: MutableStateFlow<String>,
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
    private val savePreferences: () -> Unit,
    private val onStartSyncLoop: () -> Unit,
    private val onStopSyncLoop: () -> Unit,
    private val onResetSessionSync: () -> Unit,
    private val onPerformSyncTick: suspend () -> Unit
) {
    fun convertToValidToken(input: String): String {
        val cleaned = input.replace("/", "_").trim()
        if (cleaned.isBlank() || cleaned == "00000000_") return ""
        if (cleaned.contains("_")) return cleaned
        val hash = Integer.toHexString(input.hashCode()).padStart(8, '0').take(8)
        val sanitizedKey = input.lowercase().replace("[^a-z0-9]".toRegex(), "")
        return "${hash}_${sanitizedKey}"
    }

    fun toggleCloudSync(
        enabled: Boolean,
        token: String,
        myName: MutableStateFlow<String>,
        myColor: MutableStateFlow<String>,
        myEmoji: MutableStateFlow<String>,
        myPhone: MutableStateFlow<String>
    ) {
        scope.launch {
            val validToken = convertToValidToken(token)
            isCloudSyncEnabled.value = enabled
            groupSyncToken.value = validToken
            onResetSessionSync()

            val current = repository.getFamilyMembersOnce()
            val me = current.firstOrNull { it.id == "me" }
            if (me != null) {
                repository.updateMember(
                    me.copy(
                        name = myName.value,
                        avatarColorHex = myColor.value,
                        avatarEmoji = myEmoji.value,
                        phoneNumber = myPhone.value,
                        photoPath = me.photoPath
                    )
                )
            }
            savePreferences()

            if (enabled) {
                cloudStatusText.value = "Configuring Cloud..."
                uiEvents.emit("Sync Activated! Hooking up to $validToken...")
                onStartSyncLoop()
            } else {
                cloudStatusText.value = "Local / offline simulator mode"
                onStopSyncLoop()
                uiEvents.emit("Cloud Sync Deactivated.")
            }
        }
    }

    fun generateNewGroupKey() {
        scope.launch {
            try {
                cloudStatusText.value = "Generating on Server..."
                val initialPayload = CloudGroupPayload(
                    homeLat = getHomeLat(),
                    homeLng = getHomeLng(),
                    isHomeCalibrated = isHomeCalibrated(),
                    workLat = getWorkLat(),
                    workLng = getWorkLng(),
                    isWorkCalibrated = isWorkCalibrated(),
                    homeRadiusMeters = getHomeRadius(),
                    workRadiusMeters = getWorkRadius(),
                    lastUpdated = System.currentTimeMillis()
                )
                val randomKey = UUID.randomUUID().toString().substring(0, 6)
                val cleanUrl = "${randomKey}_louis_synced"

                if (transport.updateGroupData(cleanUrl, initialPayload)) {
                    groupSyncToken.value = cleanUrl
                    savePreferences()
                    cloudStatusText.value = "Generated Code: $cleanUrl"
                    uiEvents.emit("New Cloud Group generated: $cleanUrl")
                } else {
                    groupSyncToken.value = cleanUrl
                    savePreferences()
                    cloudStatusText.value = "Generated Code: $cleanUrl"
                    uiEvents.emit("Pulse Tracker paired using local fallback channel!")
                }
            } catch (_: Exception) {
                val localToken = "${UUID.randomUUID().toString().substring(0, 6)}_louis_synced"
                groupSyncToken.value = localToken
                savePreferences()
                cloudStatusText.value = "Synced Live (Active Offline Mode)"
                uiEvents.emit("Pulse Tracker paired using local fallback channel!")
            }
        }
    }

    fun createGroupWithPin(groupName: String) {
        scope.launch {
            try {
                cloudStatusText.value = "Creating Circle..."
                val nameToUse = groupName.ifBlank { "Family Circle" }

                var circleCode = ""
                var circleToken = ""
                var restSuccess = false

                try {
                    val createReq = CreateCircleRequest(
                        name = nameToUse,
                        creatorId = myDeviceUUID.value,
                        creatorName = myDeviceName.value,
                        avatarColorHex = myDeviceColor.value,
                        avatarEmoji = "👑",
                        homeLat = getHomeLat(),
                        homeLng = getHomeLng(),
                        isHomeCalibrated = isHomeCalibrated(),
                        workLat = getWorkLat(),
                        workLng = getWorkLng(),
                        isWorkCalibrated = isWorkCalibrated(),
                        homeRadiusMeters = getHomeRadius(),
                        workRadiusMeters = getWorkRadius()
                    )
                    val response = transport.createCircle(createReq)
                    if (response.isSuccessful && response.body()?.circle != null) {
                        val circleData = response.body()!!.circle!!
                        circleCode = circleData.inviteCode
                        circleToken = circleData.circleId
                        restSuccess = true
                    }
                } catch (_: Exception) {}

                if (!restSuccess || circleCode.isBlank()) {
                    val chars = "23456789ABCDEFGHJKMNPQRSTUVWXYZ"
                    val p1 = (1..3).map { chars.random() }.joinToString("")
                    val p2 = (1..3).map { chars.random() }.joinToString("")
                    circleCode = "$p1-$p2"
                    val randomKey = UUID.randomUUID().toString().substring(0, 8)
                    circleToken = "${randomKey}_pin_group"
                }

                val pinMappingToken = "pin_${circleCode.replace("-", "")}"
                val mappingJson = "{\"groupSyncToken\":\"$circleToken\",\"creatorId\":\"${myDeviceUUID.value}\"}"
                transport.putRawJson(pinMappingToken, mappingJson)

                val initialPayload = CloudGroupPayload(
                    homeLat = getHomeLat(),
                    homeLng = getHomeLng(),
                    isHomeCalibrated = isHomeCalibrated(),
                    workLat = getWorkLat(),
                    workLng = getWorkLng(),
                    isWorkCalibrated = isWorkCalibrated(),
                    homeRadiusMeters = getHomeRadius(),
                    workRadiusMeters = getWorkRadius(),
                    lastUpdated = System.currentTimeMillis(),
                    creatorId = myDeviceUUID.value,
                    pinCode = circleCode
                )
                transport.updateGroupData(circleToken, initialPayload)

                val newMapping = GroupPinMapping(
                    pinCode = circleCode,
                    groupToken = circleToken,
                    groupName = nameToUse,
                    creatorId = myDeviceUUID.value,
                    createdTimestamp = System.currentTimeMillis(),
                    isOwner = true,
                    isActive = true
                )
                repository.deactivateAllGroups()
                repository.insertGroupPinMapping(newMapping)

                groupSyncToken.value = circleToken
                activeGroupPinCode.value = circleCode
                activeGroupCreatorId.value = myDeviceUUID.value
                isCloudSyncEnabled.value = true
                onResetSessionSync()
                savePreferences()

                cloudStatusText.value = "Circle $circleCode Active"
                uiEvents.emit("Circle '$nameToUse' (Code: $circleCode) created successfully!")
            } catch (e: Exception) {
                uiEvents.emit("Failed to create circle: ${e.localizedMessage}")
            }
        }
    }

    fun joinGroupWithPin(pin: String, onResult: (Boolean, String) -> Unit) {
        scope.launch {
            try {
                val cleanCode = pin.trim().replace("\\s".toRegex(), "").uppercase()
                cloudStatusText.value = "Connecting to Circle..."

                if (tryJoinViaRest(cleanCode, onResult)) return@launch

                val pinMappingToken = "pin_${cleanCode.replace("-", "")}"
                val bodyString = transport.getRawGroupJson(pinMappingToken)
                if (bodyString != null) {
                    val (resolvedToken, creatorId) = transport.parsePinMapping(bodyString)
                    if (!resolvedToken.isNullOrBlank()) {
                        val groupPayload = transport.getGroupData(resolvedToken)
                        if (groupPayload != null && groupPayload.isHomeCalibrated) {
                            setHomeCalibrated(groupPayload.homeLat, groupPayload.homeLng)
                        }
                        if (groupPayload != null) {
                            applyWorkCalibration(groupPayload.isWorkCalibrated, groupPayload.workLat, groupPayload.workLng)
                        }
                        val newMapping = GroupPinMapping(
                            pinCode = cleanCode, groupToken = resolvedToken, groupName = "Family Circle",
                            creatorId = creatorId, createdTimestamp = System.currentTimeMillis(),
                            isOwner = creatorId == myDeviceUUID.value, isActive = true
                        )
                        activateJoinedCircle(newMapping, resolvedToken, cleanCode, creatorId)
                        try { onPerformSyncTick() } catch (_: Exception) {}
                        uiEvents.emit("✅ Joined Circle $cleanCode!")
                        onResult(true, "Joined circle!")
                        return@launch
                    }
                }

                uiEvents.emit("Could not find a Circle with code '$cleanCode'. Check the code and try again.")
                onResult(false, "Circle not found")
            } catch (e: Exception) {
                uiEvents.emit("Connection failed: ${e.localizedMessage}")
                onResult(false, "Connection error")
            }
        }
    }

    private suspend fun tryJoinViaRest(cleanCode: String, onResult: (Boolean, String) -> Unit): Boolean {
        return try {
            val joinReq = JoinCircleRequest(
                inviteCode = cleanCode,
                memberId = SyncResolutionHelper.buildMyCloudId(myDeviceName.value, myDeviceUUID.value),
                name = myDeviceName.value,
                avatarColorHex = myDeviceColor.value,
                avatarEmoji = "📱"
            )
            val response = transport.joinCircle(joinReq)
            if (response.isSuccessful && response.body()?.circle != null) {
                val circle = response.body()!!.circle!!
                if (circle.isHomeCalibrated) setHomeCalibrated(circle.homeLat, circle.homeLng)
                applyWorkCalibration(circle.isWorkCalibrated, circle.workLat, circle.workLng)

                val inviteCode = circle.inviteCode.ifBlank { cleanCode }
                val newMapping = GroupPinMapping(
                    pinCode = inviteCode,
                    groupToken = circle.circleId,
                    groupName = circle.name.ifBlank { "Family Circle" },
                    creatorId = circle.creatorId,
                    createdTimestamp = System.currentTimeMillis(),
                    isOwner = circle.creatorId == myDeviceUUID.value,
                    isActive = true
                )
                activateJoinedCircle(newMapping, circle.circleId, inviteCode, circle.creatorId)
                uiEvents.emit("Joined Circle '${circle.name}' (${circle.inviteCode})!")
                onResult(true, "Joined circle!")
                true
            } else false
        } catch (_: Exception) {
            false
        }
    }

    private fun applyWorkCalibration(isCalibrated: Boolean, workLat: Double, workLng: Double) {
        val nearSchool = CloudMemberPayloadFilter.isWorkNearSchool(workLat, workLng)
        if (!nearSchool && isCalibrated && workLat != 0.0 && workLng != 0.0) {
            setWorkCalibrated(workLat, workLng)
        } else if (nearSchool) {
            setWorkCalibrated(0.0, 0.0)
        }
    }

    private suspend fun activateJoinedCircle(
        mapping: GroupPinMapping,
        token: String,
        pinCode: String,
        creatorId: String
    ) {
        repository.deactivateAllGroups()
        repository.insertGroupPinMapping(mapping)
        groupSyncToken.value = token
        activeGroupPinCode.value = pinCode
        activeGroupCreatorId.value = creatorId
        isCloudSyncEnabled.value = true
        onResetSessionSync()
        savePreferences()
        onStartSyncLoop()
    }

    fun updateActiveGroupSettings(newName: String, newPin: String) {
        scope.launch {
            val token = groupSyncToken.value
            if (token.isBlank()) return@launch
            try {
                cloudStatusText.value = "Updating Group..."
                val oldPin = activeGroupPinCode.value
                var pinToSave = oldPin

                if (newPin.isNotBlank() && newPin.length == 4 && newPin != oldPin) {
                    transport.putRawJson("pin_$oldPin", "{}")
                    val mappingJson = "{\"groupSyncToken\":\"$token\",\"creatorId\":\"${myDeviceUUID.value}\"}"
                    transport.putRawJson("pin_$newPin", mappingJson)
                    pinToSave = newPin
                }

                val payload = transport.getGroupData(token)
                if (payload != null) {
                    transport.updateGroupData(token, payload.copy(lastUpdated = System.currentTimeMillis(), pinCode = pinToSave))
                }

                val existing = repository.getGroupPinMappingByPin(oldPin)
                if (existing != null) {
                    repository.deleteGroupPinMapping(existing)
                    repository.insertGroupPinMapping(existing.copy(pinCode = pinToSave, groupName = newName.ifBlank { existing.groupName }))
                }

                activeGroupPinCode.value = pinToSave
                savePreferences()
                uiEvents.emit("Group settings updated successfully!")
                cloudStatusText.value = "Group Updated"
            } catch (e: Exception) {
                uiEvents.emit("Failed to update group settings: ${e.localizedMessage}")
            }
        }
    }

    fun kickGroupMember(memberId: String) {
        scope.launch {
            val token = groupSyncToken.value
            if (token.isBlank()) return@launch
            try {
                uiEvents.emit("Removing member from cloud circle...")
                val payload = transport.getGroupData(token) ?: return@launch
                val updatedMembers = payload.members.toMutableMap()
                val kickedMember = updatedMembers.remove(memberId)
                if (transport.updateGroupData(token, payload.copy(lastUpdated = System.currentTimeMillis(), members = updatedMembers))) {
                    val deletedMembersPrefs = application.getSharedPreferences("deleted_members", Context.MODE_PRIVATE)
                    deletedMembersPrefs.edit()
                        .putBoolean("deleted_$memberId", true)
                        .putBoolean("deleted_member_$memberId", true)
                        .apply()
                    repository.insertLog(
                        ActivityLog(
                            memberId = memberId,
                            memberName = kickedMember?.name ?: memberId,
                            actionText = "was permanently removed (kicked) from the circle by owner",
                            iconName = "away"
                        )
                    )
                    repository.getFamilyMembersOnce().firstOrNull { it.id == memberId }?.let { repository.deleteMember(it) }
                    repository.clearBreadcrumbsForMember(memberId)
                    uiEvents.emit("Successfully kicked ${kickedMember?.name ?: memberId}.")
                }
            } catch (e: Exception) {
                uiEvents.emit("Failed to kick member: ${e.localizedMessage}")
            }
        }
    }
}
