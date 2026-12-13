package com.example.ui.navigation

import android.graphics.BitmapFactory
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.example.data.FamilyMember
import com.example.data.ShoppingItem
import com.example.data.UpdateInfo
import com.example.ui.ShoppingListControls
import com.example.ui.theme.*
import java.io.File

@Composable
internal fun FindMyPhoneStopOverlay(onStopAlarm: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xD909090B))
            .zIndex(250f)
            .clickable(enabled = true) {},
        contentAlignment = Alignment.Center
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.88f)
                .widthIn(max = 360.dp),
            shape = RoundedCornerShape(24.dp),
            color = Color(0xFF121215),
            border = BorderStroke(2.dp, Color(0xFFEF4444)),
            shadowElevation = 24.dp
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Text("🚨", fontSize = 48.sp)
                Text(
                    text = "FIND MY PHONE",
                    color = Color(0xFFEF4444),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 1.5.sp
                )
                Text(
                    text = "This device is ringing!",
                    color = Color.White,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold
                )
                Button(
                    onClick = onStopAlarm,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFFEF4444),
                        contentColor = Color.White
                    ),
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(72.dp)
                ) {
                    Text(
                        text = "STOP",
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Black,
                        letterSpacing = 2.sp
                    )
                }
            }
        }
    }
}

@Composable
internal fun BoxScope.ActiveRingingBanner(
    members: List<FamilyMember>,
    activeRingingMembers: Set<String>,
    onStopMemberAlarm: (String) -> Unit
) {
    val ringingNames = members.filter { activeRingingMembers.contains(it.id) || activeRingingMembers.contains(it.name) }
        .joinToString(", ") { it.name }
        .ifEmpty { "Phone" }
    Surface(
        modifier = Modifier
            .align(Alignment.TopCenter)
            .statusBarsPadding()
            .padding(top = 54.dp, start = 16.dp, end = 16.dp)
            .zIndex(99f),
        shape = RoundedCornerShape(20.dp),
        color = Color(0xF0E53935),
        border = BorderStroke(1.5.dp, Color(0xFFFF8A80)),
        shadowElevation = 8.dp
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("🚨", fontSize = 16.sp, maxLines = 1, softWrap = false)
            Text(
                text = "Ringing $ringingNames loudly...",
                color = Color.White,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
            Button(
                onClick = { activeRingingMembers.forEach { onStopMemberAlarm(it) } },
                colors = ButtonDefaults.buttonColors(containerColor = Color.White),
                shape = RoundedCornerShape(14.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                modifier = Modifier.height(28.dp)
            ) {
                Text(
                    text = "🔕 Stop Ringing",
                    color = Color(0xFFD32F2F),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    }
}

@Composable
internal fun BoxScope.FamilyQuickFocusFab(
    members: List<FamilyMember>,
    selectedMemberId: String?,
    isFamilyPopupOpen: Boolean,
    onTogglePopup: () -> Unit,
    onSelectMember: (String) -> Unit,
    onOpenGoogleMaps: (FamilyMember) -> Unit
) {
    Column(
        modifier = Modifier
            .align(Alignment.BottomStart)
            .navigationBarsPadding()
            .padding(start = 16.dp, bottom = 24.dp)
            .zIndex(75f),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.Bottom
        ) {
            Column(
                horizontalAlignment = Alignment.Start,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                AnimatedVisibility(
                    visible = isFamilyPopupOpen,
                    enter = slideInVertically(initialOffsetY = { it }) + fadeIn(),
                    exit = slideOutVertically(targetOffsetY = { it }) + fadeOut()
                ) {
                    Column(
                        modifier = Modifier
                            .heightIn(max = 340.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val orderedPopupMembers = listOfNotNull(members.firstOrNull { it.id == "me" }) +
                            members.filter { it.id != "me" }
                        orderedPopupMembers.forEach { member ->
                            SubFamilyBubble(
                                member = member,
                                labelText = getMemberPopupLabel(member, isMe = member.id == "me"),
                                isSelected = selectedMemberId == member.id,
                                onOpenGoogleMaps = { onOpenGoogleMaps(member) },
                                onClick = { onSelectMember(member.id) }
                            )
                        }
                    }
                }

                FloatingActionButton(
                    onClick = onTogglePopup,
                    containerColor = CosmicSlateCard,
                    contentColor = RadarCyan,
                    shape = CircleShape,
                    modifier = Modifier.size(46.dp).border(1.dp, SlateBorder, CircleShape),
                    elevation = FloatingActionButtonDefaults.elevation(4.dp)
                ) {
                    Text("👤", fontSize = 18.sp)
                }
            }
        }
    }
}

private fun getMemberPopupLabel(m: FamilyMember, isMe: Boolean): String {
    val cleanName = m.name.replace(
        Regex("\\s*\\((You|Wife|Dad|Mama|Daughter|Older Daughter|Younger Daughter)\\)", RegexOption.IGNORE_CASE),
        ""
    ).trim()
    if (isMe) return "$cleanName (You)"
    val lower = cleanName.lowercase()
    return when {
        lower.contains("louis") || lower.contains("dad") -> "$cleanName (Dad)"
        lower.contains("annette") || lower.contains("wife") || lower.contains("mom") || lower.contains("mama") || lower.contains("mum") -> "$cleanName (Wife)"
        lower.contains("isabel") || lower.contains("eloise") || lower.contains("daughter") -> "$cleanName (Daughter)"
        else -> cleanName
    }
}

@Composable
internal fun ShoppingListPopupDialog(
    shoppingItems: List<ShoppingItem>,
    members: List<FamilyMember>,
    onAddItem: (String, String, String) -> Unit,
    onToggleItem: (ShoppingItem) -> Unit,
    onDeleteItem: (ShoppingItem) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Close", color = RadarCyan, fontWeight = FontWeight.Bold)
            }
        },
        title = null,
        text = {
            Box(modifier = Modifier.fillMaxWidth().height(420.dp)) {
                val listState = rememberScrollState()
                Column(modifier = Modifier.fillMaxSize().verticalScroll(listState)) {
                    ShoppingListControls(
                        shoppingItems = shoppingItems,
                        familyMembers = members,
                        onAddItem = onAddItem,
                        onToggleItem = onToggleItem,
                        onDeleteItem = onDeleteItem
                    )
                }
            }
        },
        containerColor = CosmicSlateCard,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.padding(16.dp)
    )
}

@Composable
internal fun OtaUpdateDialog(
    update: UpdateInfo,
    updateDownloadProgress: Float?,
    onStartDownload: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = { if (updateDownloadProgress == null) onDismiss() },
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("🚀", fontSize = 20.sp)
                Text("Kin-Tracker Update v${update.versionName}", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 18.sp)
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(text = update.releaseNotes, color = TextSecondary, fontSize = 14.sp)
                if (updateDownloadProgress != null) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        LinearProgressIndicator(
                            progress = { updateDownloadProgress },
                            modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)),
                            color = RadarCyan,
                            trackColor = Color.White.copy(alpha = 0.1f)
                        )
                        Text(
                            text = "Downloading... ${(updateDownloadProgress * 100).toInt()}%",
                            color = RadarCyan,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onStartDownload,
                enabled = updateDownloadProgress == null,
                colors = ButtonDefaults.buttonColors(containerColor = RadarCyan)
            ) {
                Text(
                    text = if (updateDownloadProgress != null) "Downloading..." else "Update Now",
                    color = Color.Black,
                    fontWeight = FontWeight.Bold
                )
            }
        },
        dismissButton = {
            if (updateDownloadProgress == null) {
                TextButton(onClick = onDismiss) {
                    Text("Later", color = TextSecondary)
                }
            }
        },
        containerColor = CosmicSlateCard,
        shape = RoundedCornerShape(20.dp),
        modifier = Modifier.padding(16.dp)
    )
}

@Composable
fun SubFamilyBubble(
    member: FamilyMember,
    labelText: String,
    isSelected: Boolean = false,
    onOpenGoogleMaps: (() -> Unit)? = null,
    onClick: () -> Unit
) {
    val color = try {
        Color(android.graphics.Color.parseColor(member.avatarColorHex))
    } catch (_: Exception) {
        Color(0xFF00E5FF)
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier
            .widthIn(max = 280.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick)
            .background(if (isSelected) PrimaryCosmic else CosmicSlateCard, CircleShape)
            .border(1.5.dp, if (isSelected) RadarCyan else SlateBorder, CircleShape)
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .testTag("sub_family_bubble_${member.id}")
    ) {
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(CircleShape)
                .background(color, CircleShape)
                .border(1.dp, Color.White, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            if (member.photoPath.isNotBlank() && File(member.photoPath).exists()) {
                val bitmap = remember(member.photoPath) {
                    try { BitmapFactory.decodeFile(member.photoPath) } catch (_: Exception) { null }
                }
                if (bitmap != null) {
                    Image(
                        bitmap = bitmap.asImageBitmap(),
                        contentDescription = "Profile Photo",
                        modifier = Modifier.fillMaxSize().clip(CircleShape),
                        contentScale = ContentScale.Crop
                    )
                } else {
                    Text(text = member.avatarEmoji.ifBlank { member.name.take(1).uppercase() }, fontSize = 14.sp)
                }
            } else {
                Text(text = member.avatarEmoji.ifBlank { member.name.take(1).uppercase() }, fontSize = 14.sp)
            }
        }
        Text(
            text = labelText,
            color = TextPrimary,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false)
        )
        Surface(
            modifier = Modifier
                .clip(CircleShape)
                .clickable { onOpenGoogleMaps?.invoke() ?: onClick() }
                .semantics { contentDescription = "Open ${member.name} in Google Maps" }
                .testTag("sub_family_google_maps_${member.id}"),
            color = Color.White.copy(alpha = 0.08f),
            shape = CircleShape,
            border = BorderStroke(1.dp, SlateBorder.copy(alpha = 0.6f))
        ) {
            Text(text = "🗺️", fontSize = 12.sp, modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp))
        }
    }
}
