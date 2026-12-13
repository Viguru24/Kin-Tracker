package com.example.data.sync

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import com.example.data.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

class CloudSyncManager(
    private val repository: FamilyRepository,
    private val scope: CoroutineScope,
    private val application: Application,
    private val uiEvents: MutableSharedFlow<String>,
    private val isCloudSyncEnabled: MutableStateFlow<Boolean>,
    private val groupSyncToken: MutableStateFlow<String>,
    private val cloudStatusText: MutableStateFlow<String>,
    private val familyMembers: StateFlow<List<FamilyMember>>,
    private val myDeviceName: MutableStateFlow<String>,
    private val myDeviceColor: StateFlow<String>,
    private val myDeviceUUID: StateFlow<String>,
    private val ghostModeExpiryTime: StateFlow<Long>,
    private val activeGroupCreatorId: MutableStateFlow<String>,
    private val activeGroupPinCode: MutableStateFlow<String>,
    private val getHomeLat: () -> Double,
    private val getHomeLng: () -> Double,
    private val isHomeCalibrated: () -> Boolean,
    private val setHomeCalibrated: (Double, Double) -> Unit,
    private val isSimulationModeEnabled: StateFlow<Boolean>,
    private val getMyActiveStatusText: (String) -> String,
    private val savePreferences: () -> Unit,
    private val getWorkLat: () -> Double = { 0.0 },
    private val getWorkLng: () -> Double = { 0.0 },
    private val isWorkCalibrated: () -> Boolean = { false },
    private val setWorkCalibrated: (Double, Double) -> Unit = { _, _ -> },
    private val getHomeRadius: () -> Double = { AppConfig.DEFAULT_HOME_RADIUS_METERS },
    private val getWorkRadius: () -> Double = { AppConfig.DEFAULT_WORK_RADIUS_METERS },
    private val setHomeRadius: (Double) -> Unit = {}
) {
    private val transport = CloudSyncTransport()
    private val memberIngestor = CloudMemberIngestor(application, repository, uiEvents)
    private val payloadBuilder = CloudPayloadBuilder(
        application, repository, uiEvents,
        getHomeLat, getHomeLng, isHomeCalibrated, setHomeCalibrated,
        getWorkLat, getWorkLng, isWorkCalibrated, setWorkCalibrated,
        getHomeRadius, getWorkRadius, setHomeRadius, getMyActiveStatusText
    )
    private val memberOps = CloudMemberOperations(
        transport, repository, scope, uiEvents, groupSyncToken, myDeviceName, myDeviceUUID
    )
    private val circleGroupManager = CircleGroupManager(
        transport = transport,
        repository = repository,
        scope = scope,
        application = application,
        uiEvents = uiEvents,
        isCloudSyncEnabled = isCloudSyncEnabled,
        groupSyncToken = groupSyncToken,
        cloudStatusText = cloudStatusText,
        myDeviceName = myDeviceName,
        myDeviceColor = myDeviceColor,
        myDeviceUUID = myDeviceUUID,
        activeGroupCreatorId = activeGroupCreatorId,
        activeGroupPinCode = activeGroupPinCode,
        getHomeLat = getHomeLat,
        getHomeLng = getHomeLng,
        isHomeCalibrated = isHomeCalibrated,
        setHomeCalibrated = setHomeCalibrated,
        getWorkLat = getWorkLat,
        getWorkLng = getWorkLng,
        isWorkCalibrated = isWorkCalibrated,
        setWorkCalibrated = setWorkCalibrated,
        getHomeRadius = getHomeRadius,
        getWorkRadius = getWorkRadius,
        savePreferences = savePreferences,
        onStartSyncLoop = { startCloudSyncLoop() },
        onStopSyncLoop = { cloudSyncJob?.cancel() },
        onResetSessionSync = { hasSuccessfullySyncedThisSession = false },
        onPerformSyncTick = { performCloudSyncTick() }
    )

    private var cloudSyncJob: Job? = null
    private var hasSuccessfullySyncedThisSession = false
    private var lastTriggerSyncTime = 0L
    private val isSyncTickInProgress = AtomicBoolean(false)
    @Volatile private var lastPutTimestamp = 0L
    @Volatile private var lastPutLat = 0.0
    @Volatile private var lastPutLng = 0.0
    @Volatile private var lastPutSignature = ""

    init {
        RoomAudioStreamManager.onTransmitterToggled = {
            triggerSyncNow(pullOnly = false)
        }
    }

    fun triggerSyncNow(pullOnly: Boolean = false, bypassThrottle: Boolean = false) {
        val now = System.currentTimeMillis()
        if (pullOnly && now - lastPutTimestamp < 2500L) return
        val minInterval = if (bypassThrottle) 2000L else 10000L
        if (now - lastTriggerSyncTime < minInterval) return
        lastTriggerSyncTime = now
        scope.launch {
            if (isCloudSyncEnabled.value && groupSyncToken.value.isNotBlank()) {
                performCloudSyncTick(pullOnly = pullOnly)
            }
        }
    }

    fun fetchCompletedTripsNow() {
        val token = groupSyncToken.value
        if (token.isBlank()) return
        scope.launch { transport.fetchCompletedTripsNow(token) }
    }

    fun startCloudSyncLoop() {
        cloudSyncJob?.cancel()
        TelemetryWebSocketManager.onRealtimeMemberUpdated = {
            triggerSyncNow(pullOnly = true, bypassThrottle = true)
        }
        cloudSyncJob = scope.launch {
            while (isActive) {
                if (isCloudSyncEnabled.value && groupSyncToken.value.isNotBlank()) {
                    TelemetryWebSocketManager.connect(
                        context = application,
                        repository = repository,
                        token = groupSyncToken.value,
                        myDeviceName = myDeviceName.value,
                        myDeviceUUID = myDeviceUUID.value,
                        onUiEvent = { event -> scope.launch { uiEvents.emit(event) } }
                    )
                    performCloudSyncTick(pullOnly = !BackgroundLocationService.isInForeground)
                }
                if (BackgroundLocationService.isInForeground) {
                    delay(30_000L)
                } else {
                    for (i in 0 until 10) {
                        delay(30_000L)
                        if (BackgroundLocationService.isInForeground) break
                    }
                }
            }
        }
    }

    fun stopCloudSyncLoop() {
        cloudSyncJob?.cancel()
        TelemetryWebSocketManager.disconnect()
    }

    private suspend fun performCloudSyncTick(pullOnly: Boolean = false) {
        if (!isSyncTickInProgress.compareAndSet(false, true)) return
        val token = groupSyncToken.value
        if (!SyncResolutionHelper.isValidSyncToken(token)) {
            cloudStatusText.value = "Not in a circle"
            isSyncTickInProgress.set(false)
            return
        }
        val myName = myDeviceName.value
        val myColor = myDeviceColor.value
        val meMember = familyMembers.value.firstOrNull { it.id == "me" }
        if (meMember == null) {
            isSyncTickInProgress.set(false)
            return
        }

        RoomAudioStreamManager.setCircleContext(circleId = token, deviceName = myName, deviceId = meMember.id)

        try {
            cloudStatusText.value = "Syncing with Cloud..."
            val fetchResult = transport.fetchGroupPayload(token)
            if (!fetchResult.fetchSuccess) {
                cloudStatusText.value = "Synced Live (Active Offline Mode)"
                return
            }

            val payload = fetchResult.payload
            val lastActiveTimestamp = System.currentTimeMillis()
            val myCloudId = SyncResolutionHelper.buildMyCloudId(myName, myDeviceUUID.value)

            payload?.let { handleIncomingPayloadMeta(it, myCloudId, myName) }
            syncAlarmState(payload, myCloudId, myName, lastActiveTimestamp)

            val prefs = application.getSharedPreferences("kintracker_prefs", Context.MODE_PRIVATE)
            val myEntry = payload?.members?.values?.firstOrNull {
                SyncResolutionHelper.isMyCloudEntry(it, myCloudId, myDeviceUUID.value, myName)
            }
            applyRemoteSelfOverrides(myEntry, myName, prefs)

            val myCloudMember = payloadBuilder.buildSelfCloudMember(
                myCloudId, myName, myColor, meMember, lastActiveTimestamp, ghostModeExpiryTime.value, prefs
            )

            val deletionPrefs = application.getSharedPreferences("shopping_deletions", Context.MODE_PRIVATE)
            val shoppingSyncResult = SyncResolutionHelper.syncShoppingListWithDatabase(
                repository, deletionPrefs, payload?.shoppingItems ?: emptyList(), payload?.deletedShoppingItems ?: emptyMap()
            )
            val safeZoneMetaPrefs = application.getSharedPreferences("safe_zone_sync_meta", Context.MODE_PRIVATE)
            val safeZoneSyncResult = SyncResolutionHelper.syncSafeZonesWithDatabase(
                repository, safeZoneMetaPrefs, payload?.safeZones ?: emptyList(), payload?.deletedSafeZones ?: emptyMap()
            )

            val newPayload = payloadBuilder.buildOutgoingPayload(
                payload, myCloudId, myName, myDeviceUUID.value, myCloudMember, lastActiveTimestamp, shoppingSyncResult, safeZoneSyncResult
            )
            val payloadJson = transport.toJson(newPayload)
            val putSuccessful = maybePutPayload(
                token, payload, payloadJson, myCloudMember, lastActiveTimestamp,
                shoppingSyncResult, safeZoneSyncResult, pullOnly, fetchResult.fetchSuccess
            )
            transport.cacheMockPayload(token, payloadJson)

            val existingLocal = repository.getFamilyMembersOnce()
            memberIngestor.ingestCloudMembers(
                newPayload.members.values, existingLocal, myCloudId, myDeviceUUID.value, myName,
                getHomeLat(), getHomeLng(), getHomeRadius()
            )

            val deletedMembersPrefs = application.getSharedPreferences("deleted_members", Context.MODE_PRIVATE)
            CloudMemberPayloadFilter.pruneRemovedLocalMembers(
                repository, existingLocal, newPayload.members, myCloudId, myDeviceUUID.value,
                deletedMembersPrefs, fetchResult.liveServerFetchSuccess, isSimulationModeEnabled.value
            )

            val activeOtherCount = newPayload.members.values.count { it.id != myCloudId }
            cloudStatusText.value = if (fetchResult.fetchSuccess && putSuccessful) {
                "Synced Live ($activeOtherCount connected blips)"
            } else {
                "Synced Live (Active Offline Mode, $activeOtherCount blips)"
            }
        } catch (e: Exception) {
            val isNetworkIssue = e is java.net.UnknownHostException || e is java.net.ConnectException ||
                e is java.net.SocketTimeoutException || e is java.io.IOException ||
                e.message?.contains("Unable to resolve host", ignoreCase = true) == true
            cloudStatusText.value = if (isNetworkIssue) "Synced Live (Active Offline Mode)" else "Sync Offline: ${e.localizedMessage}"
        } finally {
            isSyncTickInProgress.set(false)
        }
    }

    private suspend fun handleIncomingPayloadMeta(p: CloudGroupPayload, myCloudId: String, myName: String) {
        activeGroupCreatorId.value = p.creatorId
        activeGroupPinCode.value = p.pinCode
        if (p.completedTrips.isNotEmpty()) {
            TelemetryWebSocketManager.updateCompletedTrips(p.completedTrips)
        }
        if (p.recentAlerts.isNotEmpty()) {
            TelemetryWebSocketManager.processServerAlerts(
                context = application,
                repository = repository,
                alerts = p.recentAlerts,
                myDeviceName = myName,
                myDeviceUUID = myDeviceUUID.value,
                onUiEvent = { event -> scope.launch { uiEvents.emit(event) } }
            )
        }
        if (p.members.containsKey(myCloudId)) {
            hasSuccessfullySyncedThisSession = true
        }
    }

    private fun syncAlarmState(payload: CloudGroupPayload?, myCloudId: String, myName: String, nowMs: Long) {
        val matchesMe = payload?.members?.values?.let { members ->
            SyncResolutionHelper.shouldTriggerLocalAlarm(members, myCloudId, myDeviceUUID.value, myName, nowMs)
        } ?: false
        if (matchesMe) {
            AlarmHelper.triggerAlarm(application)
        } else if (AlarmHelper.isRinging) {
            AlarmHelper.stopAlarm()
        }
    }

    private suspend fun applyRemoteSelfOverrides(
        myEntry: CloudMember?,
        myName: String,
        prefs: SharedPreferences
    ) {
        if (myEntry != null && myEntry.name.isNotBlank() && !myEntry.name.trim().equals(myName.trim(), ignoreCase = false)) {
            val newSyncedName = myEntry.name.trim()
            myDeviceName.value = newSyncedName
            prefs.edit().putString("myDeviceName", newSyncedName).apply()
            repository.getFamilyMembersOnce().firstOrNull { it.id == "me" }?.let {
                repository.updateMember(it.copy(name = newSyncedName))
            }
            savePreferences()
            uiEvents.emit("📱 Device name updated to '$newSyncedName' by circle!")
        }
        val currentLocPaused = prefs.getBoolean("isLocationPaused", prefs.getBoolean("is_location_paused", false))
        if (myEntry != null && myEntry.isLocationPaused != currentLocPaused) {
            prefs.edit()
                .putBoolean("isLocationPaused", myEntry.isLocationPaused)
                .putBoolean("is_location_paused", myEntry.isLocationPaused)
                .apply()
            if (myEntry.isLocationPaused) {
                BackgroundLocationService.stopService(application)
                uiEvents.emit("⏸️ Location tracking paused remotely.")
            } else {
                BackgroundLocationService.startService(application)
                uiEvents.emit("🛰️ Location tracking resumed remotely.")
            }
        }
    }

    private suspend fun maybePutPayload(
        token: String,
        payload: CloudGroupPayload?,
        payloadJson: String,
        myCloudMember: CloudMember,
        lastActiveTimestamp: Long,
        shoppingSyncResult: ShoppingSyncResult,
        safeZoneSyncResult: SafeZoneSyncResult,
        pullOnly: Boolean,
        fetchSuccess: Boolean
    ): Boolean {
        val distMovedM = if (lastPutLat != 0.0 || lastPutLng != 0.0) {
            val dx = (myCloudMember.x - lastPutLng) * 111000.0 * Math.cos(Math.toRadians(myCloudMember.y))
            val dy = (myCloudMember.y - lastPutLat) * 111000.0
            Math.hypot(dx, dy)
        } else 999.0
        val currentSignature = payloadBuilder.computePutSignature(myCloudMember, shoppingSyncResult, safeZoneSyncResult)
        val shouldPut = !pullOnly && (
            payload == null ||
                !hasSuccessfullySyncedThisSession ||
                (lastActiveTimestamp - lastPutTimestamp) >= 15 * 60 * 1000L ||
                distMovedM >= 20.0 ||
                currentSignature != lastPutSignature
            )

        var putSuccessful = !shouldPut && fetchSuccess
        if (shouldPut && transport.putGroupPayloadJson(token, payloadJson)) {
            putSuccessful = true
            lastPutTimestamp = lastActiveTimestamp
            lastPutLat = myCloudMember.y
            lastPutLng = myCloudMember.x
            lastPutSignature = currentSignature
        }
        return putSuccessful
    }

    fun toggleCloudSync(
        enabled: Boolean,
        token: String,
        myName: MutableStateFlow<String>,
        myColor: MutableStateFlow<String>,
        myEmoji: MutableStateFlow<String>,
        myPhone: MutableStateFlow<String>
    ) = circleGroupManager.toggleCloudSync(enabled, token, myName, myColor, myEmoji, myPhone)

    fun convertToValidToken(input: String): String = circleGroupManager.convertToValidToken(input)

    suspend fun updateGroupData(token: String, payload: CloudGroupPayload): Boolean =
        transport.updateGroupData(token, payload)

    suspend fun getGroupData(token: String): CloudGroupPayload? =
        transport.getGroupData(token)

    suspend fun removeMemberFromCloud(memberId: String, memberName: String) =
        memberOps.removeMemberFromCloud(memberId, memberName)

    fun syncMyProfileToCloud() {
        scope.launch {
            if (!isCloudSyncEnabled.value || groupSyncToken.value.isBlank()) return@launch
            try {
                performCloudSyncTick()
            } catch (_: Exception) {}
        }
    }

    fun renameDeviceInCircle(updated: FamilyMember) = memberOps.renameDeviceInCircle(updated)

    suspend fun removeShoppingItemFromCloud(itemName: String) =
        memberOps.removeShoppingItemFromCloud(itemName)

    suspend fun unmarkShoppingItemDeletedInCloud(itemName: String) =
        memberOps.unmarkShoppingItemDeletedInCloud(itemName)

    fun generateNewGroupKey() = circleGroupManager.generateNewGroupKey()

    fun createGroupWithPin(groupName: String) = circleGroupManager.createGroupWithPin(groupName)

    fun joinGroupWithPin(pin: String, onResult: (Boolean, String) -> Unit) =
        circleGroupManager.joinGroupWithPin(pin, onResult)

    fun updateActiveGroupSettings(newName: String, newPin: String) =
        circleGroupManager.updateActiveGroupSettings(newName, newPin)

    fun kickGroupMember(memberId: String) = circleGroupManager.kickGroupMember(memberId)

    suspend fun cleanupDuplicatesNow(): Int = memberOps.cleanupDuplicatesNow()
}
