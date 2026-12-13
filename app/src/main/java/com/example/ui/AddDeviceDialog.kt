package com.example.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.FamilyMember
import com.example.ui.dialogs.CreateCircleSubView
import com.example.ui.dialogs.InviteToCircleTabContent
import com.example.ui.dialogs.JoinCircleTabContent
import com.example.ui.dialogs.RemoveFromCircleTabContent

@Composable
fun AddDeviceDialog(
    activeGroupPinCode: String,
    activeGroupName: String = "Family Circle",
    members: List<FamilyMember> = emptyList(),
    onJoinGroupWithPin: (String) -> Unit = {},
    onJoinGroupWithPinWithResult: ((String, (Boolean, String) -> Unit) -> Unit)? = null,
    onCreateGroupWithPin: (String) -> Unit = {},
    onDeleteMemberFromCircle: (FamilyMember) -> Unit = {},
    initialTab: Int = 0,
    onDismiss: () -> Unit
) {
    var selectedTab by remember { mutableStateOf(initialTab) }
    var showCreateCircleView by remember { mutableStateOf(false) }

    val pinCode = activeGroupPinCode.ifBlank { "Not set" }
    val inviteMessage = "Hey! Join our family circle on Kin-Tracker so we can stay connected on the live map.\n\n" +
        "1. Download and open Kin-Tracker\n" +
        "2. Tap 'Join a Circle'\n" +
        "3. Enter Circle Code: $pinCode"

    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {},
        containerColor = Color(0xFF1E232F),
        shape = RoundedCornerShape(24.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp)
            .border(BorderStroke(1.5.dp, Color(0xFF384358)), RoundedCornerShape(24.dp)),
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(Color(0xFF00E5FF).copy(alpha = 0.15f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("📱", fontSize = 20.sp)
                        }
                        Column {
                            Text("Family Circle", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                            Text(
                                text = "${activeGroupName.ifBlank { "Family Circle" }} • PIN: $pinCode",
                                color = Color(0xFF00E5FF),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }

                    IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
                        Icon(imageVector = Icons.Default.Close, contentDescription = "Close", tint = Color(0xFFB0BEC5))
                    }
                }

                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = Color(0xFF161922),
                    border = BorderStroke(1.dp, Color(0xFF2D3545))
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        AddDeviceTabButton(
                            label = "👥 Join",
                            selected = selectedTab == 0,
                            selectedBg = Color(0xFF2A3447),
                            selectedTextColor = Color.White,
                            modifier = Modifier.weight(1f),
                            onClick = { selectedTab = 0; showCreateCircleView = false }
                        )
                        AddDeviceTabButton(
                            label = "➕ Invite",
                            selected = selectedTab == 1,
                            selectedBg = Color(0xFF2A3447),
                            selectedTextColor = Color.White,
                            modifier = Modifier.weight(1f),
                            onClick = { selectedTab = 1; showCreateCircleView = false }
                        )
                        AddDeviceTabButton(
                            label = "🗑️ Remove",
                            selected = selectedTab == 2,
                            selectedBg = Color(0xFF3B1E22),
                            selectedTextColor = Color(0xFFFF5252),
                            modifier = Modifier.weight(1f),
                            onClick = { selectedTab = 2; showCreateCircleView = false }
                        )
                    }
                }

                when {
                    selectedTab == 0 && !showCreateCircleView -> JoinCircleTabContent(
                        onJoinGroupWithPin = onJoinGroupWithPin,
                        onJoinGroupWithPinWithResult = onJoinGroupWithPinWithResult,
                        onShowCreateCircle = { showCreateCircleView = true },
                        onDismiss = onDismiss
                    )
                    selectedTab == 0 && showCreateCircleView -> CreateCircleSubView(
                        onBack = { showCreateCircleView = false },
                        onCreateGroupWithPin = onCreateGroupWithPin,
                        onDismiss = onDismiss
                    )
                    selectedTab == 1 -> InviteToCircleTabContent(
                        pinCode = pinCode,
                        inviteMessage = inviteMessage
                    )
                    selectedTab == 2 -> RemoveFromCircleTabContent(
                        members = members,
                        onDeleteMemberFromCircle = onDeleteMemberFromCircle
                    )
                }
            }
        }
    )
}

@Composable
private fun AddDeviceTabButton(
    label: String,
    selected: Boolean,
    selectedBg: Color,
    selectedTextColor: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) selectedBg else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp, horizontal = 4.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = if (selected) selectedTextColor else Color(0xFF90A4AE),
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}
