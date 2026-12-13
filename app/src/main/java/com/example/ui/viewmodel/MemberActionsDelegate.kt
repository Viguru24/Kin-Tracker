package com.example.ui.viewmodel

import android.app.Application
import android.content.Context
import com.example.data.ActivityLog
import com.example.data.AlarmHelper
import com.example.data.CloudMember
import com.example.data.FamilyMember
import com.example.data.FamilyRepository
import com.example.ui.CloudSyncManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlin.math.hypot
import kotlin.random.Random

internal class MemberActionsDelegate(
    private val application: Application,
    private val repository: FamilyRepository,
    private val scope: CoroutineScope,
    private val uiEvents: MutableSharedFlow<String>,
    private val cloudSyncManager: CloudSyncManager,
    private val familyMembers: StateFlow<List<FamilyMember>>,
    private val selectedMemberId: MutableStateFlow<String?>,
    private val groupSyncToken: MutableStateFlow<String>,
    private val activeRingingMembers: MutableStateFlow<Set<String>>,
    private val ghostModeExpiryTime: MutableStateFlow<Long>,
    private val isLocationPaused: MutableStateFlow<Boolean>,
    private val isMySosAlertActive: MutableStateFlow<Boolean>,
    private val myActiveReaction: MutableStateFlow<String?>,
    private val setMyReactionExpirationTime: (Long) -> Unit,
    private val isMyCheckInTriggered: MutableStateFlow<Boolean>,
    private val setMyCheckInExpirationTime: (Long) -> Unit,
    private val myDeviceName: MutableStateFlow<String>,
    private val myDeviceColor: MutableStateFlow<String>,
    private val myDeviceEmoji: MutableStateFlow<String>,
    private val myDevicePhone: MutableStateFlow<String>,
    private val myDevicePhotoPath: MutableStateFlow<String>,
    private val myDeviceUUID: MutableStateFlow<String>,
    private val getHomeLat: () -> Double,
    private val getHomeLng: () -> Double,
    private val savePreferences: () -> Unit
) {
    private val roleStripRegex = Regex(
        "\\s*\\((You|Wife|Dad|Mama|Daughter|Older Daughter|Younger Daughter|Sister|Son|Mom|Mother|Father|Other Device)\\)",
        RegexOption.IGNORE_CASE
    )

    fun orderHeadingHome(memberId: String) {
        scope.launch {
            val m = familyMembers.value.firstOrNull { it.id == memberId } ?: return@launch
            if (m.isComingHome) return@launch
            val distKm = hypot(m.x - getHomeLng(), m.y - getHomeLat()) * 111.0
            if (distKm < 0.05) {
                uiEvents.emit("${m.name} is already at Home!")
                return@launch
            }
            val startSpeed = when (m.id) { "eloise" -> 3.0; "isabel" -> 12.0; "louis" -> 70.0; else -> 35.0 }
            val startStatus = when (m.id) { "eloise" -> "Walking from School"; "isabel" -> "Biking from High School"; "louis" -> "Commuting via Train"; else -> "On the way home" }
            repository.updateMember(m.copy(isComingHome = true, speedMph = startSpeed, statusText = startStatus, etaMinutes = (distKm * 1.5).toInt().coerceAtLeast(2)))
            repository.insertLog(ActivityLog(memberId = m.id, memberName = m.name, actionText = "started heading back Home", iconName = "home"))
            uiEvents.emit("Notified ${m.name} to come Home.")
        }
    }

    fun sendAway(memberId: String, destName: String) {
        scope.launch {
            val m = familyMembers.value.firstOrNull { it.id == memberId } ?: return@launch
            val angle = Random.nextDouble(0.0, 2 * Math.PI)
            val dist = Random.nextDouble(0.7, 1.4)
            val newX = getHomeLng() + (dist * Math.cos(angle) * 0.01)
            val newY = getHomeLat() + (dist * Math.sin(angle) * 0.01)
            val speed = when (m.id) { "eloise" -> 3.2; "isabel" -> 11.5; "louis" -> 68.0; else -> 32.0 }
            repository.updateMember(m.copy(x = newX, y = newY, isComingHome = false, speedMph = speed, statusText = destName, etaMinutes = (dist * 20).toInt().coerceAtLeast(10)))
            repository.insertLog(ActivityLog(memberId = m.id, memberName = m.name, actionText = "went to $destName", iconName = "away"))
            uiEvents.emit("${m.name} sent to $destName")
        }
    }

    fun instantCheckInAtHome(memberId: String) {
        scope.launch {
            val m = familyMembers.value.firstOrNull { it.id == memberId } ?: return@launch
            repository.updateMember(m.copy(x = getHomeLng(), y = getHomeLat(), isComingHome = false, speedMph = 0.0, statusText = "At Home", etaMinutes = 0))
            repository.insertLog(ActivityLog(memberId = m.id, memberName = m.name, actionText = "checked in: arrived Home instantly", iconName = "check_in"))
            uiEvents.emit("${m.name} is now at Home!")
        }
    }

    fun pingMember(memberId: String) {
        scope.launch {
            val m = familyMembers.value.firstOrNull { it.id == memberId } ?: return@launch
            repository.insertLog(ActivityLog(memberId = m.id, memberName = m.name, actionText = "received check-in request ping", iconName = "check_in"))
            uiEvents.emit("Sent Status Request Ping to ${m.name}")
        }
    }

    fun addNewMember(name: String, relationType: String, hexColor: String, avatarEmoji: String) {
        scope.launch {
            val angle = Random.nextDouble(0.0, 2 * Math.PI)
            val dist = Random.nextDouble(0.6, 1.3)
            val mId = name.lowercase().replace("\\s".toRegex(), "") + "_" + Random.nextInt(100, 999)
            val prefs = application.getSharedPreferences("kintracker_contacts", Context.MODE_PRIVATE)
            val cleanName = name.lowercase().trim()
            val savedPhone = prefs.getString("phone_$cleanName", "") ?: ""
            val savedPhoto = prefs.getString("photo_$cleanName", "") ?: ""
            val newMember = FamilyMember(
                mId,
                name,
                hexColor,
                getHomeLng() + (dist * Math.cos(angle) * 0.01),
                getHomeLat() + (dist * Math.sin(angle) * 0.01),
                Random.nextInt(40, 95),
                false,
                4.5,
                "At $relationType",
                false,
                (dist * 20).toInt().coerceAtLeast(10),
                avatarEmoji,
                savedPhone,
                savedPhoto
            )
            repository.insertFamilyMembers(listOf(newMember))
            repository.insertLog(ActivityLog(memberId = mId, memberName = name, actionText = "added to track list ($relationType)", iconName = "check_in"))
            uiEvents.emit("$name joined the radar tracking circle!")
        }
    }

    fun updateFamilyMember(updated: FamilyMember) {
        scope.launch {
            repository.updateMember(updated)
            if (updated.name.isNotBlank()) {
                val prefs = application.getSharedPreferences("kintracker_contacts", Context.MODE_PRIVATE)
                val cleanName = updated.name.lowercase().trim()
                prefs.edit().apply {
                    if (updated.phoneNumber.isNotBlank()) putString("phone_$cleanName", updated.phoneNumber)
                    if (updated.photoPath.isNotBlank()) {
                        putString("photo_$cleanName", updated.photoPath)
                        putString("photo_${updated.id}", updated.photoPath)
                    }
                    if (updated.avatarColorHex.isNotBlank()) {
                        putString("color_$cleanName", updated.avatarColorHex)
                        putString("color_${updated.id}", updated.avatarColorHex)
                    }
                    if (updated.avatarEmoji.isNotBlank()) {
                        putString("emoji_$cleanName", updated.avatarEmoji)
                        putString("emoji_${updated.id}", updated.avatarEmoji)
                    }
                    if (updated.id != "me") putString("edited_name_${updated.id}", updated.name)
                    apply()
                }
            }
            val isMyDevice = updated.id == "me" ||
                updated.id == myDeviceUUID.value ||
                updated.id.endsWith("_" + myDeviceUUID.value) ||
                updated.name.equals(myDeviceName.value, ignoreCase = true)
            if (isMyDevice) {
                myDeviceName.value = updated.name
                myDeviceColor.value = updated.avatarColorHex
                myDeviceEmoji.value = updated.avatarEmoji
                myDevicePhone.value = updated.phoneNumber
                if (updated.photoPath.isNotBlank()) myDevicePhotoPath.value = updated.photoPath
                repository.getFamilyMembersOnce().firstOrNull { it.id == "me" }?.let {
                    repository.updateMember(
                        it.copy(
                            name = updated.name,
                            avatarColorHex = updated.avatarColorHex,
                            avatarEmoji = updated.avatarEmoji,
                            phoneNumber = updated.phoneNumber,
                            photoPath = if (updated.photoPath.isNotBlank()) updated.photoPath else it.photoPath
                        )
                    )
                }
                savePreferences()
                cloudSyncManager.syncMyProfileToCloud()
            } else {
                cloudSyncManager.renameDeviceInCircle(updated)
            }
            repository.insertLog(ActivityLog(memberId = updated.id, memberName = updated.name, actionText = "updated tracker details", iconName = "check_in"))
            uiEvents.emit("${updated.name}'s tracker details updated!")
        }
    }

    fun deleteFamilyMember(memberId: String) {
        val cleanId = memberId.lowercase().trim()
        val prefs = application.getSharedPreferences("deleted_members", Context.MODE_PRIVATE)
        val initialEditor = prefs.edit()
            .putBoolean("deleted_$cleanId", true)
            .putBoolean("deleted_member_$cleanId", true)
            .putBoolean("deleted_$memberId", true)
            .putBoolean("deleted_member_$memberId", true)
            .putLong("deleted_time_$cleanId", System.currentTimeMillis())

        if (memberId.contains("other device", ignoreCase = true) || memberId.contains("dad_other", ignoreCase = true) || memberId.contains("dad's other", ignoreCase = true)) {
            initialEditor.putBoolean("deleted_dad's other device", true)
            initialEditor.putBoolean("deleted_member_dad's other device", true)
        }
        initialEditor.apply()

        val kPrefs = application.getSharedPreferences("kintracker_prefs", Context.MODE_PRIVATE)
        kPrefs.edit()
            .remove("is_member_paused_$cleanId")
            .remove("is_member_paused_$memberId")
            .apply()

        scope.launch {
            val myCloudIdVal = "device_" + myDeviceName.value.lowercase().replace("\\s".toRegex(), "") + "_" + myDeviceUUID.value
            val isSelf = memberId == "me" || memberId == myDeviceUUID.value || memberId == myCloudIdVal
            if (isSelf) {
                uiEvents.emit("Cannot remove your own active device.")
                return@launch
            }

            val allCurrent = repository.getFamilyMembersOnce()
            val target = allCurrent.firstOrNull { it.id == memberId }
                ?: allCurrent.firstOrNull { it.name.contains(memberId, ignoreCase = true) }
            val targetName = target?.name ?: memberId
            val cleanName = targetName.lowercase().replace(roleStripRegex, "").trim()

            val editor = prefs.edit()
            val isCommonRole = cleanName in setOf("you", "dad", "louis", "wife", "mama", "mom", "mother", "daughter", "son", "isabel", "annette", "eloise")
            if (!isCommonRole && cleanName.isNotBlank()) {
                editor.putBoolean("deleted_$cleanName", true)
                editor.putBoolean("deleted_member_$cleanName", true)
            }
            if (!isCommonRole && targetName.isNotBlank()) {
                editor.putBoolean("deleted_${targetName.lowercase()}", true)
                editor.putBoolean("deleted_member_${targetName.lowercase()}", true)
            }
            editor.apply()

            for (m in allCurrent) {
                if (m.id == "me" || m.id == myCloudIdVal || (myDeviceUUID.value.isNotBlank() && m.id.endsWith("_" + myDeviceUUID.value))) continue
                val matchesExactId = m.id == memberId || m.id == cleanId
                val matchesTargetId = target != null && m.id == target.id
                if (matchesExactId || matchesTargetId) {
                    repository.deleteMember(m)
                    repository.clearBreadcrumbsForMember(m.id)
                }
            }

            cloudSyncManager.removeMemberFromCloud(memberId, targetName)

            repository.clearBreadcrumbsForMember(memberId)
            if (target != null && target.id != memberId) repository.clearBreadcrumbsForMember(target.id)

            repository.insertLog(ActivityLog(memberId = "system", memberName = "System", actionText = "removed tracker of $targetName", iconName = "away"))
            if (selectedMemberId.value == memberId || selectedMemberId.value == target?.id) selectedMemberId.value = null
            uiEvents.emit("$targetName removed from radar circle.")
        }
    }

    fun triggerSOS() {
        scope.launch {
            isMySosAlertActive.value = !isMySosAlertActive.value
            val action = if (isMySosAlertActive.value) "🚨 Triggered EMERGENCY SOS ALERT distress beacon!" else "🟢 Emergency SOS distress beacon cleared"
            repository.insertLog(ActivityLog(memberId = "me", memberName = myDeviceName.value, actionText = action, iconName = if (isMySosAlertActive.value) "critical" else "home"))
            uiEvents.emit(if (isMySosAlertActive.value) "🚨 SOS BEACON SENT! Distress alert active on family channels." else "🟢 SOS distress beacon cleared.")
        }
    }

    fun triggerCheckIn() {
        scope.launch {
            isMyCheckInTriggered.value = true
            setMyCheckInExpirationTime(System.currentTimeMillis() + 15000)
            repository.insertLog(ActivityLog(memberId = "me", memberName = myDeviceName.value, actionText = "📍 checked in safely and shared live coordinates", iconName = "check_in"))
            uiEvents.emit("📍 Shared safe check-in status with family circle.")
        }
    }

    fun toggleGhostMode(enabled: Boolean) {
        scope.launch {
            ghostModeExpiryTime.value = if (enabled) System.currentTimeMillis() + 8 * 60 * 60 * 1000L else 0L
            savePreferences()
            val action = if (enabled) "entered Ghost Mode (location paused for 8 hours)" else "exited Ghost Mode (resumed live location sharing)"
            repository.insertLog(ActivityLog(memberId = "me", memberName = myDeviceName.value, actionText = action, iconName = if (enabled) "check_in" else "home"))
            uiEvents.emit(if (enabled) "Ghost Mode activated. Location sharing paused for 8 hours." else "Ghost Mode deactivated. Resumed live tracking.")
        }
    }

    fun toggleLocationPaused(paused: Boolean) {
        scope.launch {
            isLocationPaused.value = paused
            savePreferences()
            val action = if (paused) "paused my device (removed from screen)" else "un-paused my device (restored to screen)"
            repository.insertLog(ActivityLog(memberId = "me", memberName = myDeviceName.value, actionText = action, iconName = if (paused) "visibility_off" else "home"))
            uiEvents.emit(if (paused) "⏸️ My device paused: removed from screen." else "👁️ My device un-paused: restored to screen.")
        }
    }

    fun toggleMemberTracking(memberId: String) = scope.launch {
        val myNameVal = myDeviceName.value
        val myCloudIdVal = "device_" + myNameVal.lowercase().replace("\\s".toRegex(), "") + "_" + myDeviceUUID.value
        if (memberId == "me" || memberId == myCloudIdVal || (memberId.equals(myNameVal, ignoreCase = true) && !memberId.contains("other device", ignoreCase = true))) {
            toggleLocationPaused(!isLocationPaused.value)
            return@launch
        }

        val kPrefs = application.getSharedPreferences("kintracker_prefs", Context.MODE_PRIVATE)
        val cleanId = memberId.lowercase().trim()
        val currentlyPaused = kPrefs.getBoolean("is_member_paused_$cleanId", kPrefs.getBoolean("is_member_paused_$memberId", false))
        val targetPaused = !currentlyPaused

        kPrefs.edit()
            .putBoolean("is_member_paused_$memberId", targetPaused)
            .putBoolean("is_member_paused_$cleanId", targetPaused)
            .apply()

        if (targetPaused && selectedMemberId.value == memberId) {
            selectedMemberId.value = null
        }

        val token = groupSyncToken.value
        val allCurrent = repository.getFamilyMembersOnce()
        val localTarget = familyMembers.value.firstOrNull { it.id == memberId || it.name.equals(memberId, ignoreCase = true) }
            ?: allCurrent.firstOrNull { it.id == memberId || it.name.equals(memberId, ignoreCase = true) }
        val targetIdToPause = localTarget?.id ?: memberId
        val targetName = localTarget?.name ?: memberId
        kPrefs.edit()
            .putBoolean("is_member_paused_$targetIdToPause", targetPaused)
            .apply()

        localTarget?.let {
            repository.updateMember(
                it.copy(
                    isLocationPaused = targetPaused,
                    statusText = if (targetPaused) "⏸️ Paused (Hidden)" else "Stationary"
                )
            )
        }

        val actionMsg = if (targetPaused) "paused $targetName (removed from screen)" else "un-paused $targetName (restored to screen)"
        repository.insertLog(ActivityLog(memberId = "me", memberName = myDeviceName.value, actionText = actionMsg, iconName = if (targetPaused) "visibility_off" else "home"))
        uiEvents.emit(if (targetPaused) "⏸️ Paused $targetName: removed from screen." else "👁️ Un-paused $targetName: restored to screen.")

        if (token.isNotBlank()) {
            cloudSyncManager.getGroupData(token)?.let { payload ->
                val updatedMembers = payload.members.toMutableMap()
                val targetEntry = updatedMembers.entries.firstOrNull {
                    it.key == memberId || it.value.id == memberId || it.value.name.equals(memberId, ignoreCase = true)
                }
                if (targetEntry != null) {
                    val targetKey = targetEntry.key
                    val target = targetEntry.value
                    val newStatus = if (targetPaused) "⏸️ Paused (Hidden)" else "Stationary"
                    updatedMembers[targetKey] = target.copy(
                        isLocationPaused = targetPaused,
                        statusText = newStatus,
                        speedMph = if (targetPaused) 0.0 else target.speedMph
                    )
                    cloudSyncManager.updateGroupData(token, payload.copy(lastUpdated = System.currentTimeMillis(), members = updatedMembers))
                }
            }
        }
    }

    private fun findCloudMemberEntry(
        members: Map<String, CloudMember>,
        memberId: String,
        targetName: String
    ): Map.Entry<String, CloudMember>? {
        val cleanTarget = targetName.lowercase().replace(roleStripRegex, "").trim()
        val cleanId = memberId.lowercase().replace("device_", "").replace("member_", "").trim()
        return members.entries.firstOrNull { entry ->
            val m = entry.value
            val cleanEntryName = m.name.lowercase().replace(roleStripRegex, "").trim()
            val cleanEntryId = m.id.lowercase().replace("device_", "").replace("member_", "").trim()

            entry.key == memberId || m.id == memberId ||
                m.name.equals(memberId, ignoreCase = true) ||
                m.name.equals(targetName, ignoreCase = true) ||
                (cleanTarget.isNotBlank() && cleanEntryName == cleanTarget) ||
                (cleanId.isNotBlank() && cleanEntryId == cleanId)
        }
    }

    fun triggerFindMyPhone(memberId: String) = scope.launch {
        val token = groupSyncToken.value
        activeRingingMembers.value = activeRingingMembers.value + memberId
        val localTarget = familyMembers.value.firstOrNull { it.id == memberId || it.name.equals(memberId, ignoreCase = true) }
        val targetName = localTarget?.name ?: memberId

        uiEvents.emit("🚨 Ringing $targetName's phone loudly...")

        cloudSyncManager.getGroupData(token)?.let { payload ->
            val updatedMembers = payload.members.toMutableMap()
            val targetEntry = findCloudMemberEntry(updatedMembers, memberId, targetName)
            if (targetEntry != null) {
                val targetKey = targetEntry.key
                val target = targetEntry.value
                val now = System.currentTimeMillis()
                updatedMembers[targetKey] = target.copy(statusText = "🚨 ALARM", alarmRequestedAt = now, lastActive = now)
                cloudSyncManager.updateGroupData(token, payload.copy(lastUpdated = System.currentTimeMillis(), members = updatedMembers))
                activeRingingMembers.value = activeRingingMembers.value + target.id + target.name + targetKey
            }
        }

        scope.launch {
            delay(20000L)
            if (activeRingingMembers.value.contains(memberId)) {
                stopFindMyPhone(memberId, isAutoTimeout = true)
            }
        }
    }

    fun stopFindMyPhone(memberId: String, isAutoTimeout: Boolean = false) = scope.launch {
        val token = groupSyncToken.value
        activeRingingMembers.value = activeRingingMembers.value - memberId
        val localTarget = familyMembers.value.firstOrNull { it.id == memberId || it.name.equals(memberId, ignoreCase = true) }
        val targetName = localTarget?.name ?: memberId

        cloudSyncManager.getGroupData(token)?.let { payload ->
            val updatedMembers = payload.members.toMutableMap()
            val targetEntry = findCloudMemberEntry(updatedMembers, memberId, targetName)
            if (targetEntry != null) {
                val targetKey = targetEntry.key
                val target = targetEntry.value
                activeRingingMembers.value = activeRingingMembers.value - target.id - target.name - targetKey
                if (target.statusText == "🚨 ALARM" || target.alarmRequestedAt > 0L) {
                    val now = System.currentTimeMillis()
                    updatedMembers[targetKey] = target.copy(statusText = "Stationary", alarmRequestedAt = 0L, lastActive = now)
                    cloudSyncManager.updateGroupData(token, payload.copy(lastUpdated = System.currentTimeMillis(), members = updatedMembers))
                }
                if (!isAutoTimeout) {
                    uiEvents.emit("🔕 Stopped ringing ${target.name}'s phone.")
                }
            }
        }
    }

    fun toggleFindMyPhone(memberId: String) {
        val isCurrentlyRinging = activeRingingMembers.value.any { it == memberId || memberId.contains(it) }
        if (isCurrentlyRinging) {
            stopFindMyPhone(memberId)
        } else {
            triggerFindMyPhone(memberId)
        }
    }

    fun stopLocalAlarm() {
        AlarmHelper.stopAlarm()
        val token = groupSyncToken.value
        if (token.isBlank() || token == "00000000_") return
        scope.launch {
            val myUuid = myDeviceUUID.value
            val myName = myDeviceName.value.trim()
            cloudSyncManager.getGroupData(token)?.let { payload ->
                val updatedMembers = payload.members.toMutableMap()
                val myEntry = updatedMembers.entries.firstOrNull { entry ->
                    (myUuid.length >= 4 && (entry.key.endsWith("_$myUuid") || entry.value.id.endsWith("_$myUuid"))) ||
                        entry.value.name.trim().equals(myName, ignoreCase = true)
                }
                if (myEntry != null && (myEntry.value.statusText == "🚨 ALARM" || myEntry.value.alarmRequestedAt > 0L)) {
                    val now = System.currentTimeMillis()
                    updatedMembers[myEntry.key] = myEntry.value.copy(statusText = "Stationary", alarmRequestedAt = 0L, lastActive = now)
                    cloudSyncManager.updateGroupData(token, payload.copy(lastUpdated = now, members = updatedMembers))
                }
            }
        }
    }

    fun sendEmojiReaction(memberId: String, emoji: String) {
        scope.launch {
            val m = familyMembers.value.firstOrNull { it.id == memberId } ?: return@launch
            myActiveReaction.value = "$emoji (to ${m.name})"
            setMyReactionExpirationTime(System.currentTimeMillis() + 12000)
            repository.insertLog(ActivityLog(memberId = "me", memberName = myDeviceName.value, actionText = "sent reaction '$emoji' to ${m.name}", iconName = "check_in"))
            uiEvents.emit("Sent reaction $emoji to ${m.name}!")
        }
    }
}
