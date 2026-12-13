package com.example.ui

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.*
import com.example.ui.viewmodel.FamilyInitializer
import com.example.ui.viewmodel.FamilyLocationUpdater
import com.example.ui.viewmodel.FamilyPreferencesDelegate
import com.example.ui.viewmodel.FamilyShoppingDelegate
import com.example.ui.viewmodel.FamilyTrailDelegate
import com.example.ui.viewmodel.FamilyWeatherDelegate
import com.example.ui.viewmodel.MemberActionsDelegate
import com.example.ui.viewmodel.deduplicateAndSortFamilyMembers
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.util.Locale

class FamilyViewModel(application: Application) : AndroidViewModel(application) {

    data class WeatherInfo(
        val emoji: String,
        val temp: Double,
        val windSpeed: Double,
        val description: String,
        val minTempNight: Double = 0.0,
        val maxTempDay: Double = 0.0
    )

    private val repository: FamilyRepository
    val familyMembers: StateFlow<List<FamilyMember>>
    val activityLogs: StateFlow<List<ActivityLog>>
    val groupPinMappings: StateFlow<List<GroupPinMapping>>
    val safeZones: StateFlow<List<SafeZone>>
    val shoppingItems: StateFlow<List<ShoppingItem>>

    val activeGroupCreatorId = MutableStateFlow("")
    val activeGroupPinCode = MutableStateFlow("")

    private val _uiEvents = MutableSharedFlow<String>(extraBufferCapacity = 64)
    val uiEvents: SharedFlow<String> = _uiEvents.asSharedFlow()

    val selectedMemberId = MutableStateFlow<String?>(null)
    val isSimulationPaused = MutableStateFlow(false)
    val routeTimeFilter = MutableStateFlow("today") // "today", "7days", "30days"

    val isCloudSyncEnabled = MutableStateFlow(true)
    val isLocationPaused = MutableStateFlow(false)
    val groupSyncToken = MutableStateFlow("")
    val activeRingingMembers = MutableStateFlow<Set<String>>(emptySet())
    val ghostModeExpiryTime = MutableStateFlow(0L)
    val myDeviceName = MutableStateFlow("Dad")
    val myDeviceColor = MutableStateFlow("#10B981")
    val myDeviceEmoji = MutableStateFlow("👨")
    val myDevicePhone = MutableStateFlow("+447802436159")
    val myDevicePhotoPath = MutableStateFlow("")
    val myDeviceUUID = MutableStateFlow("")
    val cloudStatusText = MutableStateFlow("Local / offline tracking mode")
    val isSimulationModeEnabled = MutableStateFlow(false)
    val isWifeCloudSimulationEnabled = MutableStateFlow(false)
    val hasCompletedOnboarding = MutableStateFlow(false)
    val serverUrl = MutableStateFlow(AppConfig.getServerUrl(application))
    val isCircleDigestReset = MutableStateFlow(false)
    val isVoiceAnnouncementsEnabled = MutableStateFlow(false)
    val notificationVolume = MutableStateFlow(80)
    val proximityAlertDistanceMeters = MutableStateFlow(400)

    val updateManager = AppUpdateManager(application)
    val availableUpdate = MutableStateFlow<UpdateInfo?>(null)
    val updateDownloadProgress = MutableStateFlow<Float?>(null)

    val isMySosAlertActive = MutableStateFlow(false)
    val myActiveReaction = MutableStateFlow<String?>(null)
    var myReactionExpirationTime = 0L
    val isMyCheckInTriggered = MutableStateFlow(false)
    var myCheckInExpirationTime = 0L

    val isUserSignedIn = MutableStateFlow(true)
    val userDisplayName = MutableStateFlow("")
    val userEmail = MutableStateFlow("")

    val homeLatFlow = MutableStateFlow(AppConfig.DEFAULT_HOME_LAT)
    val homeLngFlow = MutableStateFlow(AppConfig.DEFAULT_HOME_LNG)
    val homeRadiusFlow = MutableStateFlow(AppConfig.DEFAULT_HOME_RADIUS_METERS)
    var homeLat: Double get() = homeLatFlow.value; set(value) { homeLatFlow.value = value }
    var homeLng: Double get() = homeLngFlow.value; set(value) { homeLngFlow.value = value }
    var homeRadiusMeters: Double get() = homeRadiusFlow.value; set(value) { homeRadiusFlow.value = value }
    var isHomeCalibrated = true

    val workLatFlow = MutableStateFlow(0.0)
    val workLngFlow = MutableStateFlow(0.0)
    val isWorkCalibratedFlow = MutableStateFlow(false)
    val workRadiusFlow = MutableStateFlow(AppConfig.DEFAULT_WORK_RADIUS_METERS)
    var workLat: Double get() = workLatFlow.value; set(value) { workLatFlow.value = value }
    var workLng: Double get() = workLngFlow.value; set(value) { workLngFlow.value = value }
    var isWorkCalibrated: Boolean get() = isWorkCalibratedFlow.value; set(value) { isWorkCalibratedFlow.value = value }
    var workRadiusMeters: Double get() = workRadiusFlow.value; set(value) { workRadiusFlow.value = value }

    val isDepartureAlertsEnabled = MutableStateFlow(true)

    @Volatile
    private var lastLocalHomeRadiusUpdateMs: Long = 0L

    private val simulationEngine: SimulationEngine
    private val cloudSyncManager: CloudSyncManager
    private val proximityEngine: ProximityEngine
    private val trailDelegate: FamilyTrailDelegate
    private val weatherDelegate: FamilyWeatherDelegate
    private val prefsDelegate: FamilyPreferencesDelegate
    private val initializer: FamilyInitializer
    private val memberActions: MemberActionsDelegate
    private val locationUpdater: FamilyLocationUpdater
    private val shoppingDelegate: FamilyShoppingDelegate

    val locationTrails: StateFlow<Map<String, List<Pair<Double, Double>>>>
    val snappedTripRoutes: StateFlow<Map<String, List<Pair<Double, Double>>>>
    val memberWeatherDetailed: StateFlow<Map<String, WeatherInfo>>
    val memberWeather: StateFlow<Map<String, String>>

    init {
        val database = AppDatabase.getDatabase(application)
        repository = FamilyRepository(database.familyDao())
        proximityEngine = ProximityEngine(repository, _uiEvents)

        familyMembers = combine(
            repository.familyMembers,
            myDeviceName,
            myDeviceUUID
        ) { list, myNameStr, myUuidStr ->
            deduplicateAndSortFamilyMembers(list, myNameStr, myUuidStr)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

        activityLogs = repository.activityLogs.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
        groupPinMappings = repository.groupPinMappings.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
        safeZones = repository.safeZones.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
        shoppingItems = repository.shoppingItems.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

        lateinit var savePrefsAction: () -> Unit

        cloudSyncManager = CloudSyncManager(
            repository, viewModelScope, application, _uiEvents, isCloudSyncEnabled, groupSyncToken, cloudStatusText,
            familyMembers, myDeviceName, myDeviceColor, myDeviceUUID, ghostModeExpiryTime, activeGroupCreatorId, activeGroupPinCode,
            { homeLat }, { homeLng }, { isHomeCalibrated }, { lat, lng -> homeLat = lat; homeLng = lng; isHomeCalibrated = true; savePrefsAction() },
            isSimulationModeEnabled, { getMyActiveStatusText(it) }, { savePrefsAction() },
            { workLat }, { workLng }, { isWorkCalibrated }, { lat, lng -> workLat = lat; workLng = lng; isWorkCalibrated = true; savePrefsAction() },
            { homeRadiusMeters }, { workRadiusMeters },
            { radius ->
                if (System.currentTimeMillis() - lastLocalHomeRadiusUpdateMs > 15_000L) {
                    homeRadiusMeters = radius
                    savePrefsAction()
                }
            }
        )

        simulationEngine = SimulationEngine(
            repository, viewModelScope, _uiEvents, isSimulationPaused, isSimulationModeEnabled,
            isWifeCloudSimulationEnabled, groupSyncToken, cloudSyncManager, familyMembers,
            { homeLat }, { homeLng }, { savePrefsAction() }
        )

        prefsDelegate = FamilyPreferencesDelegate(
            application, repository, viewModelScope, _uiEvents, cloudSyncManager, familyMembers, safeZones,
            isUserSignedIn, userDisplayName, userEmail, myDeviceName, myDeviceColor, myDeviceEmoji,
            myDevicePhone, myDevicePhotoPath, myDeviceUUID, groupSyncToken, activeGroupPinCode, activeGroupCreatorId,
            serverUrl, isCloudSyncEnabled, isLocationPaused, ghostModeExpiryTime, isSimulationModeEnabled,
            isWifeCloudSimulationEnabled, hasCompletedOnboarding, isCircleDigestReset, isVoiceAnnouncementsEnabled,
            notificationVolume, isDepartureAlertsEnabled, proximityAlertDistanceMeters,
            homeLatFlow, homeLngFlow, homeRadiusFlow, { isHomeCalibrated }, { isHomeCalibrated = it },
            workLatFlow, workLngFlow, isWorkCalibratedFlow, workRadiusFlow,
            { lastLocalHomeRadiusUpdateMs = System.currentTimeMillis() }
        )
        savePrefsAction = { prefsDelegate.savePreferences() }

        trailDelegate = FamilyTrailDelegate(
            repository, viewModelScope, familyMembers, routeTimeFilter, { homeLat }, { homeLng }
        )
        locationTrails = trailDelegate.locationTrails
        snappedTripRoutes = trailDelegate.snappedTripRoutes

        weatherDelegate = FamilyWeatherDelegate(viewModelScope, familyMembers)
        memberWeatherDetailed = weatherDelegate.memberWeatherDetailed
        memberWeather = weatherDelegate.memberWeather

        initializer = FamilyInitializer(
            application, repository, viewModelScope, _uiEvents, cloudSyncManager, simulationEngine,
            updateManager, availableUpdate, activeGroupPinCode, groupSyncToken, activeGroupCreatorId,
            isCloudSyncEnabled, isWifeCloudSimulationEnabled, myDeviceName, myDeviceColor, myDeviceEmoji,
            myDevicePhone, myDevicePhotoPath, myDeviceUUID, { homeLat }, { homeLng }, savePrefsAction,
            { autoProvisionGroupSync() }
        )

        memberActions = MemberActionsDelegate(
            application, repository, viewModelScope, _uiEvents, cloudSyncManager, familyMembers,
            selectedMemberId, groupSyncToken, activeRingingMembers, ghostModeExpiryTime, isLocationPaused,
            isMySosAlertActive, myActiveReaction, { myReactionExpirationTime = it },
            isMyCheckInTriggered, { myCheckInExpirationTime = it },
            myDeviceName, myDeviceColor, myDeviceEmoji, myDevicePhone, myDevicePhotoPath, myDeviceUUID,
            { homeLat }, { homeLng }, savePrefsAction
        )

        locationUpdater = FamilyLocationUpdater(
            application, repository, viewModelScope, _uiEvents, cloudSyncManager, proximityEngine,
            familyMembers, safeZones, proximityAlertDistanceMeters, myDeviceUUID, myDeviceName,
            { homeLat }, { homeLng }, { homeRadiusMeters }, { isHomeCalibrated },
            { lat, lng, calibrated -> homeLat = lat; homeLng = lng; isHomeCalibrated = calibrated }
        )

        shoppingDelegate = FamilyShoppingDelegate(application, repository, viewModelScope, cloudSyncManager)

        prefsDelegate.loadPreferences()
        trailDelegate.setupLocationTrails()
        locationUpdater.setupCircleProximityMonitoring()
        locationUpdater.setupSafeZoneGeofences()
        weatherDelegate.setupWeatherTracking()
        initializer.initializeData()
    }

    private fun getMyActiveStatusText(baseStatus: String): String {
        if (isMySosAlertActive.value) return "🚨 EMERGENCY SOS ACTIVE! distress beacon triggered!"
        myActiveReaction.value?.let { if (System.currentTimeMillis() < myReactionExpirationTime) return "💬 Reaction: $it" }
        if (isMyCheckInTriggered.value && System.currentTimeMillis() < myCheckInExpirationTime) return "📍 Checked in safely at Home base!"
        return baseStatus
    }

    fun setRouteTimeFilter(filter: String) = trailDelegate.setRouteTimeFilter(filter)
    fun ensureMemberTrailSnapped(memberId: String) = trailDelegate.ensureMemberTrailSnapped(memberId)
    fun ensureTripRouteSnapped(trip: CloudCompletedTrip) = trailDelegate.ensureTripRouteSnapped(trip)

    fun checkForAppUpdatesManually() {
        viewModelScope.launch {
            try {
                _uiEvents.emit("Checking for updates...")
                val update = updateManager.checkForUpdates()
                if (update != null) {
                    availableUpdate.value = update
                    _uiEvents.emit("Update available: v${update.versionName}")
                } else {
                    _uiEvents.emit("You are on the latest version (v${updateManager.currentVersionName})")
                }
            } catch (_: Exception) {
                _uiEvents.emit("Could not reach update server")
            }
        }
    }

    fun startOtaUpdateDownload(update: UpdateInfo) {
        viewModelScope.launch {
            updateDownloadProgress.value = 0.01f
            val success = updateManager.downloadAndInstallUpdate(update.apkUrl) { progress ->
                updateDownloadProgress.value = progress
            }
            updateDownloadProgress.value = null
            if (!success) {
                _uiEvents.emit("Failed to download update. Please try again.")
            }
        }
    }

    fun dismissUpdateDialog() {
        availableUpdate.value = null
        updateDownloadProgress.value = null
    }

    fun triggerUIFeedback(message: String) { viewModelScope.launch { _uiEvents.emit(message) } }

    fun toggleVoiceAnnouncements(enabled: Boolean) {
        isVoiceAnnouncementsEnabled.value = enabled
        prefsDelegate.savePreferences()
    }

    fun addShoppingItem(name: String, memberId: String, memberName: String) = shoppingDelegate.addShoppingItem(name, memberId, memberName)
    fun toggleShoppingItem(item: ShoppingItem) = shoppingDelegate.toggleShoppingItem(item)
    fun deleteShoppingItem(item: ShoppingItem) = shoppingDelegate.deleteShoppingItem(item)

    fun updateNotificationVolume(volume: Int) {
        val clamped = volume.coerceIn(0, 100)
        notificationVolume.value = clamped
        AlertNotificationHelper.setNotificationVolume(getApplication(), clamped)
        prefsDelegate.savePreferences()
    }

    fun playNotificationPreview() {
        AlertNotificationHelper.playNotificationPreview(getApplication(), notificationVolume.value)
    }

    fun setWorkToCurrentLocation() = prefsDelegate.setWorkToCurrentLocation()
    fun setWorkLocation(lat: Double, lng: Double, radius: Double = AppConfig.DEFAULT_WORK_RADIUS_METERS) = prefsDelegate.setWorkLocation(lat, lng, radius)
    fun clearWorkLocation() = prefsDelegate.clearWorkLocation()
    fun updateHomeRadius(radiusMeters: Double) = prefsDelegate.updateHomeRadius(radiusMeters)
    fun updateWorkRadius(radiusMeters: Double) = prefsDelegate.updateWorkRadius(radiusMeters)
    fun setHomeToCurrentLocation() = prefsDelegate.setHomeToCurrentLocation()
    fun saveCustomHome(lat: Double, lng: Double) = prefsDelegate.saveCustomHome(lat, lng)

    fun toggleDepartureAlerts(enabled: Boolean) {
        isDepartureAlertsEnabled.value = enabled
        prefsDelegate.savePreferences()
        viewModelScope.launch {
            val status = if (enabled) "ENABLED" else "DISABLED"
            _uiEvents.emit("Building Departure Warnings $status")
        }
    }

    fun updateProximityAlertDistance(meters: Int) {
        proximityAlertDistanceMeters.value = meters
        prefsDelegate.savePreferences()
        viewModelScope.launch {
            val label = if (meters >= 1000) "${String.format(Locale.US, "%.1f", meters / 1000.0)}km" else "${meters}m"
            _uiEvents.emit("Proximity warning distance set to $label")
        }
    }

    fun toggleSimulationMode(enabled: Boolean) {
        viewModelScope.launch {
            isSimulationModeEnabled.value = enabled
            prefsDelegate.savePreferences()
            if (enabled) {
                repository.ensureDefaultDataInserted(homeLat, homeLng)
                _uiEvents.emit("GPS Simulation Mode activated.")
            } else {
                _uiEvents.emit("Live GPS & Real Tracking active.")
            }
        }
    }

    fun signInUser(name: String, email: String) {
        viewModelScope.launch {
            userDisplayName.value = name
            userEmail.value = email
            isUserSignedIn.value = true
            myDeviceName.value = name
            repository.getFamilyMembersOnce().firstOrNull { it.id == "me" }?.let { repository.updateMember(it.copy(name = name)) }
            prefsDelegate.savePreferences()
            _uiEvents.emit("Signed in successfully as $name")
        }
    }

    fun signOutUser() {
        viewModelScope.launch {
            isUserSignedIn.value = false
            prefsDelegate.savePreferences()
            _uiEvents.emit("Signed out successfully from Pulse Tracker")
        }
    }

    fun completeOnboarding() {
        hasCompletedOnboarding.value = true
        prefsDelegate.savePreferences()
    }

    fun orderHeadingHome(memberId: String) = memberActions.orderHeadingHome(memberId)
    fun sendAway(memberId: String, destName: String) = memberActions.sendAway(memberId, destName)
    fun instantCheckInAtHome(memberId: String) = memberActions.instantCheckInAtHome(memberId)
    fun pingMember(memberId: String) = memberActions.pingMember(memberId)
    fun addNewMember(name: String, relationType: String, hexColor: String, avatarEmoji: String) = memberActions.addNewMember(name, relationType, hexColor, avatarEmoji)
    fun updateFamilyMember(updated: FamilyMember) = memberActions.updateFamilyMember(updated)
    fun deleteFamilyMember(memberId: String) = memberActions.deleteFamilyMember(memberId)
    fun cleanDuplicates() = initializer.cleanDuplicates()
    fun purgeDeletedCacheAndRefresh() = initializer.purgeDeletedCacheAndRefresh()
    fun clearLogHistory() { viewModelScope.launch { repository.clearLogs(); _uiEvents.emit("Activity log cleared successfully") } }
    fun triggerSOS() = memberActions.triggerSOS()
    fun triggerCheckIn() = memberActions.triggerCheckIn()
    fun toggleGhostMode(enabled: Boolean) = memberActions.toggleGhostMode(enabled)
    fun toggleLocationPaused(paused: Boolean) = memberActions.toggleLocationPaused(paused)
    fun toggleMemberTracking(memberId: String) = memberActions.toggleMemberTracking(memberId)
    fun triggerFindMyPhone(memberId: String) = memberActions.triggerFindMyPhone(memberId)
    fun stopFindMyPhone(memberId: String, isAutoTimeout: Boolean = false) = memberActions.stopFindMyPhone(memberId, isAutoTimeout)
    fun toggleFindMyPhone(memberId: String) = memberActions.toggleFindMyPhone(memberId)
    fun stopLocalAlarm() = memberActions.stopLocalAlarm()
    fun sendEmojiReaction(memberId: String, emoji: String) = memberActions.sendEmojiReaction(memberId, emoji)

    fun updateUserLocation(lat: Double, lng: Double, speed: Float, batteryLevel: Int, isCharging: Boolean) =
        locationUpdater.updateUserLocation(lat, lng, speed, batteryLevel, isCharging)
    fun triggerManualGpsMockPreset(presetIndex: Int) = locationUpdater.triggerManualGpsMockPreset(presetIndex)

    fun toggleCloudSync(e: Boolean, t: String, n: String, c: String, em: String, p: String) {
        val cleanName = n.trim().ifBlank { myDeviceName.value }
        myDeviceName.value = cleanName
        myDeviceColor.value = c
        myDeviceEmoji.value = em
        myDevicePhone.value = p
        viewModelScope.launch {
            repository.getFamilyMembersOnce().firstOrNull { it.id == "me" }?.let {
                repository.updateMember(it.copy(name = cleanName, avatarColorHex = c, avatarEmoji = em, phoneNumber = p, photoPath = if (myDevicePhotoPath.value.isNotBlank()) myDevicePhotoPath.value else it.photoPath))
            }
            cloudSyncManager.syncMyProfileToCloud()
        }
        prefsDelegate.savePreferences()
        cloudSyncManager.toggleCloudSync(e, t, myDeviceName, myDeviceColor, myDeviceEmoji, myDevicePhone)
    }

    fun updateMyDeviceProfile(name: String, colorHex: String, emoji: String, phone: String = "", photoPath: String = "") {
        val cleanName = name.trim().ifBlank { myDeviceName.value }
        myDeviceName.value = cleanName
        myDeviceColor.value = colorHex
        myDeviceEmoji.value = emoji
        if (phone.isNotBlank()) myDevicePhone.value = phone
        if (photoPath.isNotBlank()) myDevicePhotoPath.value = photoPath
        viewModelScope.launch {
            repository.getFamilyMembersOnce().firstOrNull { it.id == "me" }?.let {
                repository.updateMember(
                    it.copy(
                        name = cleanName,
                        avatarColorHex = colorHex,
                        avatarEmoji = emoji,
                        phoneNumber = if (phone.isNotBlank()) phone else it.phoneNumber,
                        photoPath = if (photoPath.isNotBlank()) photoPath else it.photoPath
                    )
                )
            }
            cloudSyncManager.syncMyProfileToCloud()
        }
        prefsDelegate.savePreferences()
    }

    fun generateNewGroupKey() = cloudSyncManager.generateNewGroupKey()
    fun createGroupWithPin(name: String) = cloudSyncManager.createGroupWithPin(name)
    fun joinGroupWithPin(pin: String, onResult: (Boolean, String) -> Unit = { _, _ -> }) = cloudSyncManager.joinGroupWithPin(pin, onResult)

    fun selectActiveCircle(pin: String) = viewModelScope.launch {
        repository.activateGroup(pin)
        repository.getGroupPinMappingByPin(pin)?.let { mapping ->
            activeGroupPinCode.value = mapping.pinCode
            activeGroupCreatorId.value = mapping.creatorId
            groupSyncToken.value = mapping.groupToken
            isCloudSyncEnabled.value = true
            cloudSyncManager.toggleCloudSync(true, mapping.groupToken, myDeviceName, myDeviceColor, myDeviceEmoji, myDevicePhone)
            prefsDelegate.savePreferences()
        }
    }

    fun updateActiveGroupSettings(n: String, p: String) = cloudSyncManager.updateActiveGroupSettings(n, p)
    fun kickGroupMember(id: String) = cloudSyncManager.kickGroupMember(id)
    fun deleteGroupPinFromHistory(m: GroupPinMapping) = viewModelScope.launch {
        repository.deleteGroupPinMapping(m)
        _uiEvents.emit("PIN ${m.pinCode} removed from history.")
    }

    fun autoProvisionGroupSync() {
        viewModelScope.launch {
            cloudStatusText.value = "Auto-Pairing Active..."
            val token = if (groupSyncToken.value.isNotBlank()) {
                cloudSyncManager.convertToValidToken(groupSyncToken.value)
            } else {
                cloudSyncManager.convertToValidToken(userEmail.value).also {
                    cloudSyncManager.updateGroupData(it, CloudGroupPayload(homeLat, homeLng, isHomeCalibrated, System.currentTimeMillis()))
                }
            }
            groupSyncToken.value = token
            isCloudSyncEnabled.value = true
            if (myDeviceName.value in setOf("You", "You (GPS)")) myDeviceName.value = "My Device"
            repository.getFamilyMembersOnce().firstOrNull { it.id == "me" }?.let {
                repository.updateMember(it.copy(name = myDeviceName.value, avatarColorHex = myDeviceColor.value))
            }
            prefsDelegate.savePreferences()
            cloudStatusText.value = "Live Map Connected"
            _uiEvents.emit("Map sharing connected successfully!")
            cloudSyncManager.startCloudSyncLoop()
        }
    }

    fun updateServerUrl(newUrl: String) {
        AppConfig.setServerUrl(getApplication(), newUrl)
        serverUrl.value = AppConfig.getServerUrl(getApplication())
        cloudSyncManager.triggerSyncNow()
        viewModelScope.launch {
            _uiEvents.emit("Server URL updated: ${serverUrl.value}")
        }
    }

    fun toggleWifeCloudSimulation(enabled: Boolean) = simulationEngine.toggleWifeCloudSimulation(enabled)
    fun loadCompletedTripsOnDemand() = cloudSyncManager.fetchCompletedTripsNow()
    fun fetchWeatherForCoordinates(memberId: String, lat: Double, lng: Double) = weatherDelegate.fetchWeatherForCoordinates(memberId, lat, lng)
    fun addSafeZone(zone: SafeZone) = locationUpdater.addSafeZone(zone)
    fun updateSafeZone(zone: SafeZone) = locationUpdater.updateSafeZone(zone)
    fun removeSafeZone(zone: SafeZone) = locationUpdater.removeSafeZone(zone)

    fun resetCircleDigest() {
        viewModelScope.launch {
            isCircleDigestReset.value = true
            prefsDelegate.savePreferences()
            repository.insertLog(ActivityLog(memberId = "system", memberName = "System", actionText = "cleared circle diagnostics digest charts", iconName = "away"))
            _uiEvents.emit("Weekly Travel Circle Digest reset successfully.")
        }
    }
}
