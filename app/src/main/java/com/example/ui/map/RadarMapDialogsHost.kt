package com.example.ui.map

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.example.data.FamilyMember
import com.example.data.GroupPinMapping
import com.example.data.SafeZone
import com.example.data.ShoppingItem
import com.example.ui.AddDeviceDialog
import com.example.ui.BatteryStatusDialog
import com.example.ui.CircleDigestDashboard
import com.example.ui.MapContextMenu
import com.example.ui.MemberDeleteDialog
import com.example.ui.MemberEditDialog
import com.example.ui.theme.CosmicSlateCard
import com.example.ui.theme.RadarCyan
import com.example.ui.theme.TextPrimary

@Composable
internal fun ShoppingListTickerPill(
    shoppingItems: List<ShoppingItem>,
    onOpenShoppingList: () -> Unit
) {
    val activeItemsText = remember(shoppingItems) {
        shoppingItems.filter { !it.isChecked }.joinToString("   •   ") { it.name }
    }
    if (activeItemsText.isNotBlank()) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .height(34.dp)
                .clip(RoundedCornerShape(17.dp))
                .border(BorderStroke(1.dp, RadarCyan.copy(alpha = 0.5f)), RoundedCornerShape(17.dp))
                .clickable { onOpenShoppingList() }
                .zIndex(40f),
            color = CosmicSlateCard,
            shadowElevation = 4.dp
        ) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("🛒", fontSize = 13.sp)
                Text(
                    text = "Need: $activeItemsText",
                    color = TextPrimary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    modifier = Modifier
                        .weight(1f)
                        .basicMarquee(iterations = Int.MAX_VALUE)
                )
            }
        }
    }
}

@Composable
internal fun RadarMapDialogsHost(
    members: List<FamilyMember>,
    homeLat: Double,
    homeLng: Double,
    myDeviceUUID: String,
    activeGroupCreatorId: String,
    isRouteTrailEnabled: Boolean,
    onToggleRouteTrail: () -> Unit,
    activeRingingMembers: Set<String>,
    memberForContextMenu: FamilyMember?,
    onDismissContextMenu: () -> Unit,
    onOpenWhatsApp: (FamilyMember) -> Unit,
    onOpenGoogleMaps: (FamilyMember) -> Unit,
    onTriggerSOS: () -> Unit,
    onSendReaction: (String, String) -> Unit,
    onTriggerAlarm: (String) -> Unit,
    onToggleMemberTracking: (String) -> Unit,
    onKickMember: (String) -> Unit,
    memberToEdit: FamilyMember?,
    onEditMember: (FamilyMember) -> Unit,
    onDismissEditMember: () -> Unit,
    onUpdateMember: (FamilyMember) -> Unit,
    memberToDelete: FamilyMember?,
    onRequestDeleteMember: (FamilyMember) -> Unit,
    onDismissDeleteMember: () -> Unit,
    onDeleteMember: (String) -> Unit,
    showBatteryDialogForMember: FamilyMember?,
    onDismissBatteryDialog: () -> Unit,
    zoneToDelete: SafeZone?,
    onDismissDeleteZone: () -> Unit,
    onDeleteSafeZone: (SafeZone) -> Unit,
    showAddZoneDialog: Boolean,
    onDismissAddZone: () -> Unit,
    onAddSafeZone: (SafeZone) -> Unit,
    isDigestOpen: Boolean,
    isCircleDigestReset: Boolean,
    onResetCircleDigest: () -> Unit,
    onDismissDigest: () -> Unit,
    showAddDeviceDialog: Boolean,
    addDeviceInitialTab: Int,
    onDismissAddDevice: () -> Unit,
    groupPinMappings: List<GroupPinMapping>,
    activeGroupPinCode: String,
    onJoinGroupWithPin: (String) -> Unit,
    onJoinGroupWithPinWithResult: ((String, (Boolean, String) -> Unit) -> Unit)?,
    onCreateGroupWithPin: (String) -> Unit,
    showCircleSwitcher: Boolean,
    onDismissCircleSwitcher: () -> Unit,
    onSwitchCircle: (String) -> Unit,
    onOpenAddDeviceTab: (Int) -> Unit
) {
    memberForContextMenu?.let { member ->
        MapContextMenu(
            member = member,
            myDeviceUUID = myDeviceUUID,
            activeGroupCreatorId = activeGroupCreatorId,
            isRouteTrailEnabled = isRouteTrailEnabled,
            onToggleRouteTrail = onToggleRouteTrail,
            isRinging = activeRingingMembers.contains(member.id) || activeRingingMembers.contains(member.name),
            onDismiss = onDismissContextMenu,
            onOpenWhatsApp = onOpenWhatsApp,
            onOpenGoogleMaps = onOpenGoogleMaps,
            onTriggerSOS = onTriggerSOS,
            onSendReaction = onSendReaction,
            onTriggerAlarm = onTriggerAlarm,
            onToggleTracking = onToggleMemberTracking,
            onKickMember = onKickMember,
            onEditMember = onEditMember,
            onDeleteMember = onRequestDeleteMember
        )
    }

    showBatteryDialogForMember?.let { member ->
        BatteryStatusDialog(member = member, onDismiss = onDismissBatteryDialog)
    }

    memberToEdit?.let { member ->
        MemberEditDialog(member = member, onDismiss = onDismissEditMember, onSave = onUpdateMember)
    }

    memberToDelete?.let { member ->
        MemberDeleteDialog(
            member = member,
            onDismiss = onDismissDeleteMember,
            onConfirm = {
                onDeleteMember(member.id)
                onDismissDeleteMember()
            }
        )
    }

    DeleteSafeZoneDialog(zone = zoneToDelete, onDismiss = onDismissDeleteZone, onConfirmDelete = onDeleteSafeZone)

    AddSafeZoneDialog(
        visible = showAddZoneDialog,
        onDismiss = onDismissAddZone,
        onAddSafeZone = onAddSafeZone,
        members = members,
        homeLat = homeLat,
        homeLng = homeLng
    )

    if (isDigestOpen) {
        CircleDigestDashboard(
            isReset = isCircleDigestReset,
            onReset = onResetCircleDigest,
            onDismiss = onDismissDigest
        )
    }

    if (showAddDeviceDialog) {
        val activeCircle = groupPinMappings.firstOrNull { it.pinCode == activeGroupPinCode }
        val activeCircleName = activeCircle?.groupName?.ifBlank { "Family Circle" } ?: "Family Circle"
        AddDeviceDialog(
            activeGroupPinCode = activeGroupPinCode,
            activeGroupName = activeCircleName,
            members = members,
            onJoinGroupWithPin = onJoinGroupWithPin,
            onJoinGroupWithPinWithResult = onJoinGroupWithPinWithResult,
            onCreateGroupWithPin = onCreateGroupWithPin,
            onDeleteMemberFromCircle = { member -> onDeleteMember(member.id) },
            initialTab = addDeviceInitialTab,
            onDismiss = onDismissAddDevice
        )
    }

    CircleSwitcherOverlay(
        visible = showCircleSwitcher,
        onDismiss = onDismissCircleSwitcher,
        groupPinMappings = groupPinMappings,
        activeGroupPinCode = activeGroupPinCode,
        memberCount = members.size,
        onSwitchCircle = onSwitchCircle,
        onOpenAddDeviceTab = onOpenAddDeviceTab
    )
}
