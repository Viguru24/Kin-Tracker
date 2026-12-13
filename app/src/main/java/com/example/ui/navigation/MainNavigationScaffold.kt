package com.example.ui.navigation

import android.speech.tts.TextToSpeech
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.AlarmHelper
import com.example.data.FamilyMember
import com.example.data.SafeZone
import com.example.data.VoiceAnnouncementManager
import com.example.ui.*
import com.example.ui.map.AddSafeZoneDialog
import com.example.ui.theme.CosmicBlack
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

@Composable
fun MainScreen(
    viewModel: FamilyViewModel,
    textToSpeech: TextToSpeech?,
    shouldOpenNotificationHistoryFlow: StateFlow<Boolean> = MutableStateFlow(false),
    modifier: Modifier = Modifier
) {
    val members by viewModel.familyMembers.collectAsStateWithLifecycle()
    val locationTrails by viewModel.locationTrails.collectAsStateWithLifecycle()
    val snappedTripRoutes by viewModel.snappedTripRoutes.collectAsStateWithLifecycle()
    val routeTimeFilter by viewModel.routeTimeFilter.collectAsStateWithLifecycle()
    val logs by viewModel.activityLogs.collectAsStateWithLifecycle()
    val shoppingItems by viewModel.shoppingItems.collectAsStateWithLifecycle()

    val selectedMemberId by viewModel.selectedMemberId.collectAsStateWithLifecycle()
    val homeLat by viewModel.homeLatFlow.collectAsStateWithLifecycle()
    val homeLng by viewModel.homeLngFlow.collectAsStateWithLifecycle()
    val homeRadiusMeters by viewModel.homeRadiusFlow.collectAsStateWithLifecycle()
    val workLat by viewModel.workLatFlow.collectAsStateWithLifecycle()
    val workLng by viewModel.workLngFlow.collectAsStateWithLifecycle()
    val isWorkCalibrated by viewModel.isWorkCalibratedFlow.collectAsStateWithLifecycle()
    val workRadiusMeters by viewModel.workRadiusFlow.collectAsStateWithLifecycle()
    val isDepartureAlertsEnabled by viewModel.isDepartureAlertsEnabled.collectAsStateWithLifecycle()

    val safeZones by viewModel.safeZones.collectAsStateWithLifecycle()
    val memberWeatherDetailed by viewModel.memberWeatherDetailed.collectAsStateWithLifecycle()
    val isCircleDigestReset by viewModel.isCircleDigestReset.collectAsStateWithLifecycle()
    val isVoiceAnnouncementsEnabled by viewModel.isVoiceAnnouncementsEnabled.collectAsStateWithLifecycle()
    val notificationVolume by viewModel.notificationVolume.collectAsStateWithLifecycle()
    val proximityAlertDistanceMeters by viewModel.proximityAlertDistanceMeters.collectAsStateWithLifecycle()
    val activeRingingMembers by viewModel.activeRingingMembers.collectAsStateWithLifecycle()
    val isThisDeviceRinging by AlarmHelper.isRingingFlow.collectAsStateWithLifecycle()

    val isCloudSyncEnabled by viewModel.isCloudSyncEnabled.collectAsStateWithLifecycle()
    val isLocationPaused by viewModel.isLocationPaused.collectAsStateWithLifecycle()
    val groupSyncToken by viewModel.groupSyncToken.collectAsStateWithLifecycle()
    val myDeviceName by viewModel.myDeviceName.collectAsStateWithLifecycle()
    val myDeviceColor by viewModel.myDeviceColor.collectAsStateWithLifecycle()
    val myDeviceEmoji by viewModel.myDeviceEmoji.collectAsStateWithLifecycle()
    val myDevicePhone by viewModel.myDevicePhone.collectAsStateWithLifecycle()
    val cloudStatusText by viewModel.cloudStatusText.collectAsStateWithLifecycle()
    val ghostModeExpiryTime by viewModel.ghostModeExpiryTime.collectAsStateWithLifecycle()
    val availableUpdate by viewModel.availableUpdate.collectAsStateWithLifecycle()
    val updateDownloadProgress by viewModel.updateDownloadProgress.collectAsStateWithLifecycle()

    val groupPinMappings by viewModel.groupPinMappings.collectAsStateWithLifecycle()
    val activeGroupPinCode by viewModel.activeGroupPinCode.collectAsStateWithLifecycle()
    val activeGroupCreatorId by viewModel.activeGroupCreatorId.collectAsStateWithLifecycle()
    val myDeviceUUID by viewModel.myDeviceUUID.collectAsStateWithLifecycle()
    val serverUrl by viewModel.serverUrl.collectAsStateWithLifecycle()

    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    var isSettingsOpen by remember { mutableStateOf(false) }
    var isFamilyPopupOpen by remember { mutableStateOf(false) }
    var focusMemberNonce by remember { mutableStateOf(0) }
    var isShoppingListPopupOpen by remember { mutableStateOf(false) }
    var isFeedbackOpen by remember { mutableStateOf(false) }
    var showAddDeviceDialog by remember { mutableStateOf(false) }
    var showNotificationHistory by remember { mutableStateOf(false) }
    var isCircleDigestOpen by remember { mutableStateOf(false) }
    var editingSafeZone by remember { mutableStateOf<SafeZone?>(null) }
    var showAddSafeZoneDialog by remember { mutableStateOf(false) }

    val shouldOpenFromIntent by shouldOpenNotificationHistoryFlow.collectAsStateWithLifecycle()
    LaunchedEffect(shouldOpenFromIntent) {
        if (shouldOpenFromIntent) {
            showNotificationHistory = true
            if (shouldOpenNotificationHistoryFlow is MutableStateFlow) {
                shouldOpenNotificationHistoryFlow.value = false
            }
        }
    }

    val recentAlertCount = remember(logs) {
        val dayAgo = System.currentTimeMillis() - (24L * 60 * 60 * 1000)
        logs.count { it.timestamp >= dayAgo }
    }

    var activeAlertMessage by remember { mutableStateOf<String?>(null) }
    var activeSosOverlay by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        viewModel.uiEvents.collect { message ->
            val isDepartureAlert = message.contains("Departure Warning") || message.contains("has left") || message.contains("left the house")
            val isArrivalAlert = message.contains("Arrival Notice") || message.contains("has arrived")
            val isProximityAlert = message.contains("Approaching Alert") || message.contains("getting close") || message.contains("close to your location") || message.contains("minutes away") || message.contains("close to Home") || message.contains("arrived Home")

            if (isDepartureAlert || isArrivalAlert || isProximityAlert) {
                VoiceAnnouncementManager.announceIfEnabled(context, message)
            }
            if (message.contains("SOS ALERT") || message.contains("SOS BEACON")) {
                activeSosOverlay = message
                coroutineScope.launch {
                    delay(5000)
                    activeSosOverlay = null
                }
            } else {
                activeAlertMessage = message
                coroutineScope.launch {
                    delay(3500)
                    if (activeAlertMessage == message) activeAlertMessage = null
                }
            }
        }
    }

    BackHandler(enabled = isSettingsOpen || isFamilyPopupOpen || showNotificationHistory || isCircleDigestOpen || isShoppingListPopupOpen || showAddSafeZoneDialog) {
        when {
            showNotificationHistory -> showNotificationHistory = false
            isSettingsOpen -> isSettingsOpen = false
            isCircleDigestOpen -> isCircleDigestOpen = false
            isShoppingListPopupOpen -> isShoppingListPopupOpen = false
            showAddSafeZoneDialog -> showAddSafeZoneDialog = false
            isFamilyPopupOpen -> isFamilyPopupOpen = false
        }
    }

    val openWhatsApp: (FamilyMember) -> Unit = { member ->
        openWhatsAppForMember(context, member) { viewModel.triggerUIFeedback(it) }
    }
    val openGoogleMaps: (FamilyMember) -> Unit = { member ->
        openGoogleMapsForMember(context, member, { viewModel.selectedMemberId.value = it }) { viewModel.triggerUIFeedback(it) }
    }

    Box(modifier = modifier.fillMaxSize().background(CosmicBlack)) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsTopHeight(WindowInsets.statusBars)
                .background(Color(0xE60A0D14))
                .align(Alignment.TopCenter)
                .zIndex(98f)
        )

        RadarMap(
            members = members,
            selectedMemberId = selectedMemberId,
            onSelectMember = { viewModel.selectedMemberId.value = it },
            focusMemberNonce = focusMemberNonce,
            homeLat = homeLat,
            homeLng = homeLng,
            locationTrails = locationTrails,
            snappedTripRoutes = snappedTripRoutes,
            onRequestMemberTrailSnap = { viewModel.ensureMemberTrailSnapped(it) },
            onRequestTripRouteSnap = { viewModel.ensureTripRouteSnapped(it) },
            onTriggerSOS = { viewModel.triggerSOS() },
            onTriggerCheckIn = { viewModel.triggerCheckIn() },
            onSendReaction = { memberId, reaction -> viewModel.sendEmojiReaction(memberId, reaction) },
            onSettingsClick = { isSettingsOpen = true },
            onOpenNotificationHistory = { showNotificationHistory = true },
            recentAlertCount = recentAlertCount,
            onOpenWhatsApp = openWhatsApp,
            onOpenGoogleMaps = openGoogleMaps,
            onUpdateMember = { viewModel.updateFamilyMember(it) },
            onDeleteMember = { viewModel.deleteFamilyMember(it) },
            onTriggerAlarm = { viewModel.toggleFindMyPhone(it) },
            onToggleMemberTracking = { viewModel.toggleMemberTracking(it) },
            activeRingingMembers = activeRingingMembers,
            activeGroupCreatorId = activeGroupCreatorId,
            myDeviceUUID = myDeviceUUID,
            onKickMember = { memberId -> viewModel.kickGroupMember(memberId) },
            homeRadiusMeters = homeRadiusMeters,
            workLat = workLat,
            workLng = workLng,
            isWorkCalibrated = isWorkCalibrated,
            workRadiusMeters = workRadiusMeters,
            safeZones = safeZones,
            onAddSafeZone = { viewModel.addSafeZone(it) },
            onDeleteSafeZone = { viewModel.removeSafeZone(it) },
            memberWeatherDetailed = memberWeatherDetailed,
            isCircleDigestReset = isCircleDigestReset,
            onResetCircleDigest = { viewModel.resetCircleDigest() },
            groupPinMappings = groupPinMappings,
            activeGroupPinCode = activeGroupPinCode,
            onSwitchCircle = { pin -> viewModel.selectActiveCircle(pin) },
            routeTimeFilter = routeTimeFilter,
            onSelectRouteTimeFilter = { filter -> viewModel.setRouteTimeFilter(filter) },
            shoppingItems = shoppingItems,
            onOpenShoppingList = { isShoppingListPopupOpen = true },
            onJoinGroupWithPin = { pin -> viewModel.joinGroupWithPin(pin) },
            onJoinGroupWithPinWithResult = { pin, cb -> viewModel.joinGroupWithPin(pin, cb) },
            onCreateGroupWithPin = { name -> viewModel.createGroupWithPin(name) },
            isLocationPaused = isLocationPaused,
            onToggleLocationPaused = { viewModel.toggleLocationPaused(it) },
            isSettingsOpen = isSettingsOpen,
            bottomPadding = 0.dp,
            modifier = Modifier.fillMaxSize()
        )

        if (isThisDeviceRinging) {
            FindMyPhoneStopOverlay(onStopAlarm = { viewModel.stopLocalAlarm() })
        }

        if (activeRingingMembers.isNotEmpty()) {
            ActiveRingingBanner(
                members = members,
                activeRingingMembers = activeRingingMembers,
                onStopMemberAlarm = { viewModel.stopFindMyPhone(it) }
            )
        }

        FamilyQuickFocusFab(
            members = members,
            selectedMemberId = selectedMemberId,
            isFamilyPopupOpen = isFamilyPopupOpen,
            onTogglePopup = { isFamilyPopupOpen = !isFamilyPopupOpen },
            onSelectMember = { memberId ->
                isFamilyPopupOpen = false
                viewModel.selectedMemberId.value = memberId
                focusMemberNonce++
            },
            onOpenGoogleMaps = { member ->
                isFamilyPopupOpen = false
                openGoogleMaps(member)
            }
        )

        if (isShoppingListPopupOpen) {
            ShoppingListPopupDialog(
                shoppingItems = shoppingItems,
                members = members,
                onAddItem = { name, memberId, memberName -> viewModel.addShoppingItem(name, memberId, memberName) },
                onToggleItem = { item -> viewModel.toggleShoppingItem(item) },
                onDeleteItem = { item -> viewModel.deleteShoppingItem(item) },
                onDismiss = { isShoppingListPopupOpen = false }
            )
        }

        availableUpdate?.let { update ->
            OtaUpdateDialog(
                update = update,
                updateDownloadProgress = updateDownloadProgress,
                onStartDownload = { viewModel.startOtaUpdateDownload(update) },
                onDismiss = { viewModel.dismissUpdateDialog() }
            )
        }

        MainSettingsSheet(
            visible = isSettingsOpen,
            viewModel = viewModel,
            members = members,
            logs = logs,
            safeZones = safeZones,
            shoppingItems = shoppingItems,
            groupPinMappings = groupPinMappings,
            activeGroupPinCode = activeGroupPinCode,
            activeGroupCreatorId = activeGroupCreatorId,
            myDeviceName = myDeviceName,
            myDeviceColor = myDeviceColor,
            myDeviceEmoji = myDeviceEmoji,
            myDevicePhone = myDevicePhone,
            myDeviceUUID = myDeviceUUID,
            ghostModeExpiryTime = ghostModeExpiryTime,
            homeLat = homeLat,
            homeLng = homeLng,
            homeRadiusMeters = homeRadiusMeters,
            workLat = workLat,
            workLng = workLng,
            isWorkCalibrated = isWorkCalibrated,
            workRadiusMeters = workRadiusMeters,
            isDepartureAlertsEnabled = isDepartureAlertsEnabled,
            isVoiceAnnouncementsEnabled = isVoiceAnnouncementsEnabled,
            notificationVolume = notificationVolume,
            proximityAlertDistanceMeters = proximityAlertDistanceMeters,
            isLocationPaused = isLocationPaused,
            isCloudSyncEnabled = isCloudSyncEnabled,
            groupSyncToken = groupSyncToken,
            cloudStatusText = cloudStatusText,
            serverUrl = serverUrl,
            onCloseSettings = { isSettingsOpen = false },
            onOpenAddDevice = { showAddDeviceDialog = true },
            onOpenFeedback = { isFeedbackOpen = true },
            onOpenGoogleMaps = openGoogleMaps,
            onOpenCircleDigest = { isSettingsOpen = false; isCircleDigestOpen = true },
            onOpenShoppingList = { isSettingsOpen = false; isShoppingListPopupOpen = true },
            onOpenAddSafeZone = { isSettingsOpen = false; showAddSafeZoneDialog = true },
            onEditSafeZone = { z -> editingSafeZone = z; isSettingsOpen = false; showAddSafeZoneDialog = true }
        )

        if (isFeedbackOpen) {
            FeedbackDialog(
                onDismiss = { isFeedbackOpen = false },
                onFeedbackSubmitted = { viewModel.triggerUIFeedback("Thank you for your feedback! 🚀") }
            )
        }

        if (showNotificationHistory) {
            NotificationHistorySheet(
                logs = logs,
                onDismiss = { showNotificationHistory = false },
                onClearLogs = { viewModel.clearLogHistory() },
                onSelectMember = { memberId ->
                    viewModel.selectedMemberId.value = memberId
                    showNotificationHistory = false
                }
            )
        }

        if (showAddDeviceDialog) {
            val activeCircle = groupPinMappings.firstOrNull { it.pinCode == activeGroupPinCode }
            val activeCircleName = activeCircle?.groupName?.ifBlank { "Family Circle" } ?: "Family Circle"
            AddDeviceDialog(
                activeGroupPinCode = activeGroupPinCode,
                activeGroupName = activeCircleName,
                members = members,
                onJoinGroupWithPin = { pin -> viewModel.joinGroupWithPin(pin) },
                onJoinGroupWithPinWithResult = { pin, cb -> viewModel.joinGroupWithPin(pin, cb) },
                onCreateGroupWithPin = { name -> viewModel.createGroupWithPin(name) },
                onDeleteMemberFromCircle = { member -> viewModel.deleteFamilyMember(member.id) },
                onDismiss = { showAddDeviceDialog = false }
            )
        }

        if (isCircleDigestOpen) {
            CircleDigestDashboard(
                isReset = isCircleDigestReset,
                onReset = { viewModel.resetCircleDigest() },
                onDismiss = { isCircleDigestOpen = false }
            )
        }

        AddSafeZoneDialog(
            visible = showAddSafeZoneDialog,
            onDismiss = { showAddSafeZoneDialog = false; editingSafeZone = null },
            onAddSafeZone = { z -> if (editingSafeZone != null) viewModel.updateSafeZone(z) else viewModel.addSafeZone(z) },
            members = members,
            homeLat = homeLat,
            homeLng = homeLng,
            editingZone = editingSafeZone
        )

        FloatingAlertToast(
            activeAlertMessage = activeAlertMessage,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 10.dp)
                .zIndex(100f)
        )

        SosEmergencyOverlay(
            activeSosOverlay = activeSosOverlay,
            onDismiss = { activeSosOverlay = null },
            modifier = Modifier.fillMaxSize()
        )
    }
}
