package com.example.ui.dialogs

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.FamilyMember
import com.example.ui.theme.*

@Composable
internal fun InviteToCircleTabContent(
    pinCode: String,
    inviteMessage: String
) {
    val context = LocalContext.current
    val clipboardManager = LocalClipboardManager.current
    var isCopied by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            color = Color(0xFF161922),
            border = BorderStroke(1.5.dp, Color(0xFF00E5FF).copy(alpha = 0.5f))
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "CIRCLE INVITE PIN",
                    color = Color(0xFFB0BEC5),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.5.sp
                )
                Text(
                    text = pinCode,
                    color = Color(0xFF00E5FF),
                    fontSize = 42.sp,
                    fontWeight = FontWeight.Black,
                    fontFamily = FontFamily.Monospace,
                    letterSpacing = 4.sp
                )
                Text(
                    text = "Share this PIN with family members to connect their device instantly.",
                    color = Color(0xFFCFD8DC),
                    fontSize = 13.sp,
                    textAlign = TextAlign.Center
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color(0xFF161922), RoundedCornerShape(14.dp))
                .border(BorderStroke(1.dp, Color(0xFF2D3545)), RoundedCornerShape(14.dp))
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "HOW TO CONNECT THE OTHER DEVICE:",
                color = Color(0xFF00E5FF),
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.8.sp
            )

            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    modifier = Modifier.size(24.dp).clip(CircleShape).background(Color(0xFF00E5FF).copy(alpha = 0.2f)),
                    contentAlignment = Alignment.Center
                ) {
                    Text("1", color = Color(0xFF00E5FF), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
                Text("Open Kin-Tracker on their phone.", color = Color.White, fontSize = 13.sp)
            }

            Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    modifier = Modifier.size(18.dp).clip(CircleShape).background(PrimaryCosmic),
                    contentAlignment = Alignment.Center
                ) {
                    Text("2", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                }
                Text("Tap 'Join a Circle' in the menu or setup screen.", color = TextPrimary, fontSize = 11.sp)
            }

            Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    modifier = Modifier.size(18.dp).clip(CircleShape).background(GlowingEmerald),
                    contentAlignment = Alignment.Center
                ) {
                    Text("3", color = Color.Black, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                }
                Text("Enter Code $pinCode to link live instantly!", color = GlowingEmerald, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = {
                    try {
                        clipboardManager.setText(AnnotatedString(inviteMessage))
                        val intent = Intent(Intent.ACTION_VIEW).apply {
                            data = Uri.parse("https://api.whatsapp.com/send?text=" + Uri.encode(inviteMessage))
                            flags = Intent.FLAG_ACTIVITY_NEW_TASK
                        }
                        context.startActivity(intent)
                    } catch (_: Exception) {
                        clipboardManager.setText(AnnotatedString(inviteMessage))
                        isCopied = true
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF25D366)),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.weight(1f).height(44.dp)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("💬", fontSize = 13.sp)
                    Text("Share via WhatsApp", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
            }

            Button(
                onClick = {
                    clipboardManager.setText(AnnotatedString(inviteMessage))
                    isCopied = true
                },
                colors = ButtonDefaults.buttonColors(containerColor = if (isCopied) GlowingEmerald else Color(0xFF202638)),
                border = BorderStroke(1.dp, if (isCopied) GlowingEmerald else SlateBorder),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.height(44.dp)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.ContentCopy,
                        contentDescription = "Copy",
                        tint = if (isCopied) Color.Black else RadarCyan,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = if (isCopied) "Copied! ✓" else "Copy PIN",
                        color = if (isCopied) Color.Black else Color.White,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

@Composable
internal fun RemoveFromCircleTabContent(
    members: List<FamilyMember>,
    onDeleteMemberFromCircle: (FamilyMember) -> Unit
) {
    val otherMembers = members.filter { it.id != "me" }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 380.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            color = Color(0xFF2A1518),
            border = BorderStroke(1.dp, Color(0xFFE53935).copy(alpha = 0.35f))
        ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "REMOVE DEVICES FROM THIS CIRCLE",
                    color = Color(0xFFFF5252),
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.sp
                )
                Text(
                    text = "Permanently delete duplicate, stale, or old devices from your live circle radar.",
                    color = TextSecondary,
                    fontSize = 11.sp,
                    lineHeight = 15.sp
                )
            }
        }

        if (otherMembers.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "No other devices in this circle to remove.",
                    color = TextSecondary,
                    fontSize = 12.sp
                )
            }
        } else {
            Column(
                modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                otherMembers.forEach { member ->
                    var showConfirmDelete by remember(member.id) { mutableStateOf(false) }
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        color = Color(0xFF181C2A),
                        border = BorderStroke(1.dp, SlateBorder)
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(36.dp)
                                            .clip(CircleShape)
                                            .background(
                                                try {
                                                    Color(android.graphics.Color.parseColor(member.avatarColorHex))
                                                } catch (_: Exception) {
                                                    PrimaryCosmic
                                                }
                                            ),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(member.avatarEmoji.ifEmpty { "👤" }, fontSize = 16.sp)
                                    }
                                    Column {
                                        Text(member.name, color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                        Text(
                                            text = "${if (member.isCharging) "⚡" else "🔋"} ${member.batteryPercentage}% • ${member.statusText}",
                                            color = if (member.batteryPercentage <= 20) Color(0xFFE53935) else TextSecondary,
                                            fontSize = 10.sp
                                        )
                                    }
                                }
                            }

                            if (!showConfirmDelete) {
                                Button(
                                    onClick = { showConfirmDelete = true },
                                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF371B1E)),
                                    border = BorderStroke(1.dp, Color(0xFFE53935).copy(alpha = 0.5f)),
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Text("🗑️", fontSize = 12.sp)
                                        Text("Delete from Circle", color = Color(0xFFFF5252), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                            } else {
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(
                                        onClick = { showConfirmDelete = false },
                                        shape = RoundedCornerShape(8.dp),
                                        border = BorderStroke(1.dp, SlateBorder),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text("Cancel", color = SecondarySlate, fontSize = 11.sp)
                                    }
                                    Button(
                                        onClick = {
                                            onDeleteMemberFromCircle(member)
                                            showConfirmDelete = false
                                        },
                                        colors = ButtonDefaults.buttonColors(containerColor = ErrorRed),
                                        shape = RoundedCornerShape(8.dp),
                                        modifier = Modifier.weight(1.2f)
                                    ) {
                                        Text("Confirm Delete", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
