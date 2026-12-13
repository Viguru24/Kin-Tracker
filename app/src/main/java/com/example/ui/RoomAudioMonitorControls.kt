package com.example.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.example.data.AudioTransmitterService
import com.example.data.FamilyMember
import com.example.data.RoomAudioStreamManager
import com.example.ui.audio.AudioDecibelWaveMeter
import com.example.ui.audio.AudioDiagnosticsPanel
import com.example.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

@Composable
fun RoomAudioMonitorControls(
    members: List<FamilyMember> = emptyList(),
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current

    val isTransmitterActive by RoomAudioStreamManager.isTransmitterActive.collectAsState()
    val isListening by RoomAudioStreamManager.isListening.collectAsState()
    val activeListeningId by RoomAudioStreamManager.activeListeningMemberId.collectAsState()
    val decibels by RoomAudioStreamManager.currentDecibels.collectAsState()
    val statusMessage by RoomAudioStreamManager.statusMessage.collectAsState()
    val activeTransmitters by RoomAudioStreamManager.activeTransmittingMembers.collectAsState()
    val transmitterLocalIp by RoomAudioStreamManager.transmitterLocalIp.collectAsState()
    val latestDiscoveredIp by RoomAudioStreamManager.latestDiscoveredIp.collectAsState()
    val activeConnectionsCount by RoomAudioStreamManager.activeConnectionsCount.collectAsState()
    val bytesReceived by RoomAudioStreamManager.bytesReceived.collectAsState()
    val activeTransport by RoomAudioStreamManager.activeTransport.collectAsState()
    val lastError by RoomAudioStreamManager.lastError.collectAsState()
    val diagnosticLog by RoomAudioStreamManager.diagnosticLog.collectAsState()

    val fallbackMemberIp = remember(members, activeTransmitters) {
        // Prioritize a member that is actively transmitting audio
        members.firstOrNull { it.id != "me" && RoomAudioStreamManager.isMemberTransmitting(it.id, it.name) && !RoomAudioStreamManager.getMemberIp(it.id, it.name).isNullOrBlank() }
            ?.let { RoomAudioStreamManager.getMemberIp(it.id, it.name) }
            ?: members.firstOrNull { it.id != "me" && !RoomAudioStreamManager.getMemberIp(it.id, it.name).isNullOrBlank() }
                ?.let { RoomAudioStreamManager.getMemberIp(it.id, it.name) } ?: ""
    }
    val autoDetectedIp = if (latestDiscoveredIp.isNotBlank()) latestDiscoveredIp else fallbackMemberIp

    // Re-check on every recomposition so it reflects the real state after the
    // system permission dialog closes — 'remember' alone wouldn't catch that.
    var hasMicPermission by remember { mutableStateOf(false) }
    hasMicPermission = ContextCompat.checkSelfPermission(
        context, Manifest.permission.RECORD_AUDIO
    ) == PackageManager.PERMISSION_GRANTED

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasMicPermission = granted
        if (granted) {
            AudioTransmitterService.startService(context)
        } else {
            RoomAudioStreamManager.appendDiagLog("❌ Microphone permission DENIED — cannot broadcast")
        }
    }

    val otherMembers = remember(members) {
        members.filter { it.id != "me" }
    }

    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = CosmicSlateCard),
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, SlateBorder)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Header
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .background(Color(0xFFEFF3FA), CircleShape)
                        .border(1.dp, Color(0xFFDCE2EF), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Text("🎧", fontSize = 18.sp)
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Family Circle Audio",
                        color = Color(0xFF1E2430),
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Live sovereign audio feed linked via VPS backend",
                        color = Color(0xFF5A6275),
                        fontSize = 11.sp
                    )
                }
                if (statusMessage.isNotBlank() && statusMessage != "Idle" && statusMessage != "Transmitter Stopped" && statusMessage != "Stopped Listening") {
                    Surface(
                        color = Color(0xFFE8F1FC),
                        shape = RoundedCornerShape(6.dp),
                        border = BorderStroke(1.dp, Color(0xFFBFDBFE))
                    ) {
                        Text(
                            text = statusMessage.take(28),
                            color = RadarCyan,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
            }

            HorizontalDivider(color = DividerGray)

            // ─────────────────────────────────────────────────────────────
            // 1. FAMILY MEMBERS AUDIO LIST (e.g. Eloise, Isabel, Annette)
            // ─────────────────────────────────────────────────────────────
            if (otherMembers.isEmpty()) {
                Text(
                    text = "No other family members linked yet.",
                    color = Color(0xFF6B7280),
                    fontSize = 12.sp,
                    modifier = Modifier.padding(vertical = 8.dp)
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    otherMembers.forEach { member ->
                        val isListeningToThisMember = isListening && activeListeningId == member.id
                        val isTransmitting = remember(activeTransmitters, member.id, member.name) {
                            RoomAudioStreamManager.isMemberTransmitting(member.id, member.name)
                        }
                        val memberFirstName = member.name.replace(
                            Regex("\\s*\\((You|Wife|Dad|Mama|Daughter|Older Daughter|Younger Daughter|Sister|Son|Mom|Mother|Father)\\)", RegexOption.IGNORE_CASE),
                            ""
                        ).trim().ifBlank { member.name }

                        val memberIp = RoomAudioStreamManager.getMemberIp(member.id, member.name)

                        // Rich grey styling avoiding pitch black
                        val cardBg = when {
                            isListeningToThisMember -> Color(0xFFF0FDF4)
                            isTransmitting -> Color(0xFFF4F7FC)
                            else -> Color(0xFFF7F8FA)
                        }
                        val cardBorder = when {
                            isListeningToThisMember -> GlowingEmerald
                            isTransmitting -> RadarCyan.copy(alpha = 0.5f)
                            else -> Color(0xFFE5E7EB)
                        }

                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            color = cardBg,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, cardBorder)
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        modifier = Modifier.weight(1f).padding(end = 8.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(38.dp)
                                                .background(Color(0xFFE9ECF2), CircleShape)
                                                .border(1.dp, Color(0xFFD1D6E2), CircleShape),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = if (member.avatarEmoji.isNotBlank()) member.avatarEmoji else memberFirstName.take(1).uppercase(),
                                                fontSize = 17.sp
                                            )
                                        }

                                        Column(modifier = Modifier.weight(1f, fill = false)) {
                                            Text(
                                                text = memberFirstName,
                                                color = Color(0xFF1E2430),
                                                fontSize = 14.sp,
                                                fontWeight = FontWeight.Bold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                when {
                                                    isListeningToThisMember -> {
                                                        Box(modifier = Modifier.size(6.dp).background(Color(0xFFE53935), CircleShape))
                                                        Text(
                                                            text = "Live Audio Stream Active",
                                                            color = GlowingEmerald,
                                                            fontSize = 11.sp,
                                                            fontWeight = FontWeight.SemiBold,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis
                                                        )
                                                    }
                                                    isTransmitting -> {
                                                        Box(modifier = Modifier.size(6.dp).background(GlowingEmerald, CircleShape))
                                                        Text(
                                                            text = "Broadcasting Live" + if (!memberIp.isNullOrBlank()) " • $memberIp" else "",
                                                            color = GlowingEmerald,
                                                            fontSize = 11.sp,
                                                            fontWeight = FontWeight.SemiBold,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis
                                                        )
                                                    }
                                                    else -> {
                                                        Text(
                                                            text = if (!memberIp.isNullOrBlank()) "Standby • IP: $memberIp" else "Standby (Tap to connect)",
                                                            color = Color(0xFF5A6275),
                                                            fontSize = 11.sp,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }

                                    if (isListeningToThisMember) {
                                        Button(
                                            onClick = { RoomAudioStreamManager.stopListening() },
                                            colors = ButtonDefaults.buttonColors(containerColor = ErrorRed),
                                            shape = RoundedCornerShape(8.dp),
                                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                            modifier = Modifier.height(34.dp)
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                Text("⏹️", fontSize = 11.sp)
                                                Text("Stop", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                                            }
                                        }
                                    } else {
                                        Button(
                                            onClick = {
                                                RoomAudioStreamManager.startListeningToMember(context, member.id, member.name)
                                            },
                                            colors = ButtonDefaults.buttonColors(
                                                containerColor = if (isTransmitting) PrimaryCosmic else Color(0xFF334155)
                                            ),
                                            shape = RoundedCornerShape(8.dp),
                                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                            modifier = Modifier.height(34.dp)
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                Text("🎧", fontSize = 11.sp)
                                                Text(
                                                    text = if (isTransmitting) "Listen Live" else "Listen",
                                                    color = Color.White,
                                                    fontWeight = FontWeight.Bold,
                                                    fontSize = 11.sp
                                                )
                                            }
                                        }
                                    }
                                }

                                if (isListeningToThisMember) {
                                    AudioDecibelWaveMeter(decibels = decibels)
                                }
                            }
                        }
                    }
                }
            }

            // ─────────────────────────────────────────────────────────────
            // 2. BROADCAST MY AUDIO (Leave this phone transmitting)
            // ─────────────────────────────────────────────────────────────
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = if (isTransmitterActive) Color(0xFFF0FDF4) else Color(0xFFF7F8FA),
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, if (isTransmitterActive) GlowingEmerald else Color(0xFFE5E7EB))
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .background(if (isTransmitterActive) Color(0xFFD1FAE5) else Color(0xFFE9ECF2), CircleShape)
                                    .border(1.dp, if (isTransmitterActive) Color(0xFFA7F3D0) else Color(0xFFD1D6E2), CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(if (isTransmitterActive) "🎙️" else "🔕", fontSize = 16.sp)
                            }
                            Column {
                                Text(
                                    text = "Broadcast My Audio to Family",
                                    color = Color(0xFF1E2430),
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = if (isTransmitterActive) "🟢 Active — Broadcasting to VPS & Family Circle" else "Enable if leaving this phone to be monitored",
                                    color = if (isTransmitterActive) GlowingEmerald else Color(0xFF5A6275),
                                    fontSize = 11.sp
                                )
                            }
                        }

                        Switch(
                            checked = isTransmitterActive,
                            onCheckedChange = { enable ->
                                if (enable) {
                                    if (!hasMicPermission) {
                                        permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                    } else {
                                        AudioTransmitterService.startService(context)
                                    }
                                } else {
                                    AudioTransmitterService.stopService(context)
                                }
                            },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color.White,
                                checkedTrackColor = GlowingEmerald,
                                uncheckedThumbColor = Color.White,
                                uncheckedTrackColor = Color(0xFFCBD5E1)
                            )
                        )
                    }

                    if (!hasMicPermission) {
                        Spacer(modifier = Modifier.height(10.dp))
                        Surface(
                            color = Color(0xFFFFFBEB),
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, Color(0xFFFDE68A)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = "⚠️ Microphone permission is required to broadcast audio.",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color(0xFF92400E)
                                )
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Button(
                                        onClick = { permissionLauncher.launch(Manifest.permission.RECORD_AUDIO) },
                                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFD97706)),
                                        shape = RoundedCornerShape(6.dp),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                    ) {
                                        Text("Grant Permission", fontSize = 11.sp, color = Color.White)
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                                data = Uri.fromParts("package", context.packageName, null)
                                            }
                                            context.startActivity(intent)
                                        },
                                        shape = RoundedCornerShape(6.dp),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                    ) {
                                        Text("App Settings", fontSize = 11.sp, color = Color(0xFF92400E))
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // ─────────────────────────────────────────────────────────────
            // 3. AUDIO DIAGNOSTICS PANEL
            // ─────────────────────────────────────────────────────────────
            AudioDiagnosticsPanel(
                isTransmitterActive = isTransmitterActive,
                isListening = isListening,
                transmitterLocalIp = transmitterLocalIp,
                autoDetectedIp = autoDetectedIp,
                activeTransport = activeTransport,
                bytesReceived = bytesReceived,
                lastError = lastError,
                diagnosticLog = diagnosticLog,
                activeConnectionsCount = activeConnectionsCount,
                context = context
            )

            // Sovereign VPS indicator footer
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text("🔒", fontSize = 10.sp)
                Text(
                    text = "VPS Audio Bridge: api.cosmowhisper.com • Port 18884 Sovereign P2P",
                    color = Color(0xFF6B7280),
                    fontSize = 10.sp
                )
            }
        }
    }
}
