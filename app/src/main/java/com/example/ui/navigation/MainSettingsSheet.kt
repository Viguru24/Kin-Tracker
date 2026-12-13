package com.example.ui.navigation

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.example.BuildConfig
import com.example.data.*
import com.example.ui.FamilyViewModel
import com.example.ui.SettingsHub
import com.example.ui.theme.*

@Composable
internal fun MainSettingsSheet(
    visible: Boolean,
    viewModel: FamilyViewModel,
    members: List<FamilyMember>,
    logs: List<ActivityLog>,
    safeZones: List<SafeZone>,
    shoppingItems: List<ShoppingItem>,
    groupPinMappings: List<GroupPinMapping>,
    activeGroupPinCode: String,
    activeGroupCreatorId: String,
    myDeviceName: String,
    myDeviceColor: String,
    myDeviceEmoji: String,
    myDevicePhone: String,
    myDeviceUUID: String,
    ghostModeExpiryTime: Long,
    homeLat: Double,
    homeLng: Double,
    homeRadiusMeters: Double,
    workLat: Double,
    workLng: Double,
    isWorkCalibrated: Boolean,
    workRadiusMeters: Double,
    isDepartureAlertsEnabled: Boolean,
    isVoiceAnnouncementsEnabled: Boolean,
    notificationVolume: Int,
    proximityAlertDistanceMeters: Int,
    isLocationPaused: Boolean,
    isCloudSyncEnabled: Boolean,
    groupSyncToken: String,
    cloudStatusText: String,
    serverUrl: String,
    onCloseSettings: () -> Unit,
    onOpenAddDevice: () -> Unit,
    onOpenFeedback: () -> Unit,
    onOpenGoogleMaps: (FamilyMember) -> Unit,
    onOpenCircleDigest: () -> Unit,
    onOpenShoppingList: () -> Unit,
    onOpenAddSafeZone: () -> Unit,
    onEditSafeZone: (SafeZone) -> Unit
) {
    AnimatedVisibility(
        visible = visible,
        enter = slideInVertically(initialOffsetY = { it }) + fadeIn(),
        exit = slideOutVertically(targetOffsetY = { it }) + fadeOut(),
        modifier = Modifier
            .fillMaxSize()
            .zIndex(90f)
    ) {
        Surface(modifier = Modifier.fillMaxSize(), color = CosmicBlack) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(top = 12.dp, start = 16.dp, end = 16.dp, bottom = 16.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.weight(1f).padding(end = 6.dp)
                    ) {
                        Text("⚙️", fontSize = 16.sp, maxLines = 1, softWrap = false)
                        Text(
                            text = "Circle Settings",
                            color = TextPrimary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        Surface(
                            color = RadarCyan.copy(alpha = 0.15f),
                            shape = RoundedCornerShape(6.dp),
                            border = BorderStroke(1.dp, RadarCyan.copy(alpha = 0.4f)),
                            modifier = Modifier.clickable { viewModel.checkForAppUpdatesManually() }
                        ) {
                            Text(
                                text = "v${BuildConfig.VERSION_NAME} • Update",
                                color = RadarCyan,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                    Button(
                        onClick = onCloseSettings,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color(0xFF059669),
                            contentColor = Color.White
                        ),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                        shape = RoundedCornerShape(20.dp),
                        modifier = Modifier
                            .height(36.dp)
                            .testTag("close_settings_button")
                    ) {
                        Text(
                            text = "◀  Map",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }

                val settingsScrollState = rememberScrollState()
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(settingsScrollState),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    SettingsHub(
                        myDeviceName = myDeviceName,
                        myDeviceColorHex = myDeviceColor,
                        myDeviceEmoji = myDeviceEmoji,
                        myDevicePhone = myDevicePhone,
                        onUpdateProfile = { name, color, emoji, phone, photoPath ->
                            viewModel.updateMyDeviceProfile(name, color, emoji, phone, photoPath)
                        },
                        ghostModeExpiryTime = ghostModeExpiryTime,
                        onToggleGhostMode = { enabled -> viewModel.toggleGhostMode(enabled) },
                        activeGroupPinCode = activeGroupPinCode,
                        groupPinMappings = groupPinMappings,
                        members = members,
                        myDeviceUUID = myDeviceUUID,
                        activeGroupCreatorId = activeGroupCreatorId,
                        onJoinGroupWithPin = { pin -> viewModel.joinGroupWithPin(pin) },
                        onCreateGroupWithPin = { name -> viewModel.createGroupWithPin(name) },
                        onDeleteGroupPinFromHistory = { mapping -> viewModel.deleteGroupPinFromHistory(mapping) },
                        onKickMember = { memberId -> viewModel.kickGroupMember(memberId) },
                        onUpdateActiveGroupSettings = { newName, newPin -> viewModel.updateActiveGroupSettings(newName, newPin) },
                        onSelectActiveCircle = { pin -> viewModel.selectActiveCircle(pin) },
                        onOpenAddDevice = onOpenAddDevice,
                        homeLat = homeLat,
                        homeLng = homeLng,
                        homeRadiusMeters = homeRadiusMeters,
                        onUpdateHomeRadius = { viewModel.updateHomeRadius(it) },
                        onCalibrateHome = { viewModel.setHomeToCurrentLocation() },
                        workLat = workLat,
                        workLng = workLng,
                        isWorkCalibrated = isWorkCalibrated,
                        workRadiusMeters = workRadiusMeters,
                        onUpdateWorkRadius = { viewModel.updateWorkRadius(it) },
                        onCalibrateWork = { viewModel.setWorkToCurrentLocation() },
                        onClearWork = { viewModel.clearWorkLocation() },
                        isDepartureAlertsEnabled = isDepartureAlertsEnabled,
                        onToggleDepartureAlerts = { viewModel.toggleDepartureAlerts(it) },
                        isVoiceAnnouncementsEnabled = isVoiceAnnouncementsEnabled,
                        onToggleVoiceAnnouncements = { viewModel.toggleVoiceAnnouncements(it) },
                        notificationVolume = notificationVolume,
                        onUpdateNotificationVolume = { viewModel.updateNotificationVolume(it) },
                        onTestNotificationSound = { viewModel.playNotificationPreview() },
                        proximityAlertDistanceMeters = proximityAlertDistanceMeters,
                        onUpdateProximityAlertDistance = { viewModel.updateProximityAlertDistance(it) },
                        isLocationPaused = isLocationPaused,
                        onToggleLocationPaused = { viewModel.toggleLocationPaused(it) },
                        isCloudSyncEnabled = isCloudSyncEnabled,
                        groupSyncToken = groupSyncToken,
                        cloudStatusText = cloudStatusText,
                        onToggleCloudSync = { enabled ->
                            viewModel.toggleCloudSync(enabled, groupSyncToken, myDeviceName, myDeviceColor, myDeviceEmoji, myDevicePhone)
                        },
                        activityLogs = logs,
                        onClearLogs = { viewModel.clearLogHistory() },
                        onOpenFeedback = onOpenFeedback,
                        onCleanDuplicates = { viewModel.cleanDuplicates() },
                        onDeleteMember = { member -> viewModel.deleteFamilyMember(member.id) },
                        onToggleMemberTracking = { memberId -> viewModel.toggleMemberTracking(memberId) },
                        onUpdateMember = { member -> viewModel.updateFamilyMember(member) },
                        onOpenGoogleMaps = onOpenGoogleMaps,
                        onSelectTrip = { trip ->
                            TelemetryWebSocketManager.selectTrip(trip)
                            onCloseSettings()
                        },
                        onOpenCircleDigest = onOpenCircleDigest,
                        onOpenShoppingList = onOpenShoppingList,
                        onOpenAddSafeZone = onOpenAddSafeZone,
                        safeZones = safeZones,
                        onEditSafeZone = onEditSafeZone,
                        onDeleteSafeZone = { z -> viewModel.removeSafeZone(z) },
                        shoppingActiveCount = shoppingItems.count { !it.isChecked },
                        serverUrl = serverUrl,
                        onUpdateServerUrl = { newUrl -> viewModel.updateServerUrl(newUrl) },
                        onLoadTrips = { viewModel.loadCompletedTripsOnDemand() }
                    )
                }
            }
        }
    }
}
