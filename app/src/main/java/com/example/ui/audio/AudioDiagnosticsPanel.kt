package com.example.ui.audio

import android.content.Context
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.RoomAudioStreamManager
import com.example.ui.theme.ActiveAmber
import com.example.ui.theme.ErrorRed
import com.example.ui.theme.GlowingEmerald
import com.example.ui.theme.RadarCyan
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlin.math.sin

@Composable
internal fun AudioDecibelWaveMeter(decibels: Float) {
    val infiniteTransition = rememberInfiniteTransition(label = "wave_anim")
    val pulse by infiniteTransition.animateFloat(
        initialValue = 0.85f,
        targetValue = 1.15f,
        animationSpec = infiniteRepeatable(
            animation = tween(600, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse_anim"
    )

    val normalizedDb = (decibels / 100f).coerceIn(0.05f, 1f)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(0xFFEBF0F6), RoundedCornerShape(10.dp))
            .border(BorderStroke(1.dp, Color(0xFFD5DFEC)), RoundedCornerShape(10.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .background(if (decibels > 65f) ActiveAmber else GlowingEmerald, CircleShape)
                )
                Text(
                    text = if (decibels > 70f) "Loud Noise / Activity" else if (decibels > 45f) "Rustling / Quiet Sound" else "Quiet 😴",
                    color = Color(0xFF1E2430),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                )
            }
            Text(
                text = "${decibels.toInt()} dB",
                color = RadarCyan,
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(16.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            for (i in 0 until 18) {
                val heightFactor = ((sin(i * 0.45 + decibels * 0.1) + 1.0) / 2.0).toFloat()
                val barHeight = (16f * normalizedDb * heightFactor * pulse).coerceIn(2f, 16f)
                val barColor = when {
                    decibels > 70f -> ErrorRed
                    decibels > 50f -> ActiveAmber
                    else -> GlowingEmerald
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(barHeight.dp)
                        .background(barColor, RoundedCornerShape(1.dp))
                )
            }
        }
    }
}

@Composable
internal fun AudioDiagnosticsPanel(
    isTransmitterActive: Boolean,
    isListening: Boolean,
    transmitterLocalIp: String,
    autoDetectedIp: String,
    activeTransport: String,
    bytesReceived: Long,
    lastError: String,
    diagnosticLog: List<String>,
    activeConnectionsCount: Int,
    context: Context
) {
    var manualIp by remember { mutableStateOf(autoDetectedIp) }
    val coroutineScope = rememberCoroutineScope()
    var isScanning by remember { mutableStateOf(false) }

    LaunchedEffect(autoDetectedIp) {
        if (autoDetectedIp.isNotBlank() && (manualIp.isBlank() || manualIp == "127.0.0.1")) {
            manualIp = autoDetectedIp
        }
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = Color(0xFFF0F4FF),
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, Color(0xFFCDD6F4))
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "🔬 Audio Diagnostics",
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = Color(0xFF1E2430)
            )

            if (isTransmitterActive) {
                Surface(
                    color = Color(0xFFECFDF5),
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, Color(0xFF86EFAC))
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "📡 This device is broadcasting",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFF15803D)
                        )
                        Text(
                            text = if (transmitterLocalIp.isNotBlank()) transmitterLocalIp else "Resolving IP…",
                            fontSize = 24.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = Color(0xFF166534),
                            fontFamily = FontFamily.Monospace
                        )
                        Text(
                            text = "Listeners on Wi-Fi will automatically connect to this IP",
                            fontSize = 10.sp,
                            color = Color(0xFF15803D)
                        )
                        if (activeConnectionsCount > 0) {
                            Text(
                                text = "✅ $activeConnectionsCount listener(s) connected and receiving",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Color(0xFF15803D)
                            )
                        } else {
                            Text(
                                text = "⏳ Waiting for a listener to connect…",
                                fontSize = 11.sp,
                                color = Color(0xFF6B7280)
                            )
                        }
                    }
                }
            }

            if (!isTransmitterActive) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "📲 Audio Receiver Connection",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color(0xFF1E2430)
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = manualIp,
                            onValueChange = { manualIp = it },
                            placeholder = { Text("e.g. 192.168.1.157", fontSize = 12.sp, color = Color(0xFF64748B)) },
                            modifier = Modifier.weight(1f),
                            singleLine = true,
                            shape = RoundedCornerShape(8.dp),
                            textStyle = TextStyle(
                                fontFamily = FontFamily.Monospace,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFF0F172A)
                            ),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedTextColor = Color(0xFF0F172A),
                                unfocusedTextColor = Color(0xFF0F172A),
                                focusedContainerColor = Color.White,
                                unfocusedContainerColor = Color.White,
                                cursorColor = Color(0xFF10B981),
                                focusedBorderColor = Color(0xFF10B981),
                                unfocusedBorderColor = Color(0xFF94A3B8),
                                focusedPlaceholderColor = Color(0xFF64748B),
                                unfocusedPlaceholderColor = Color(0xFF64748B)
                            )
                        )
                        Button(
                            onClick = {
                                val ip = manualIp.trim()
                                if (ip.isNotBlank()) {
                                    RoomAudioStreamManager.stopListening()
                                    RoomAudioStreamManager.registerMemberIp("manual_$ip", ip, ip, isTransmitting = true)
                                    RoomAudioStreamManager.startListeningToMember(
                                        context = context,
                                        memberId = "manual_$ip",
                                        memberName = ip,
                                        port = RoomAudioStreamManager.DEFAULT_PORT
                                    )
                                }
                            },
                            enabled = manualIp.trim().isNotBlank() && !isListening,
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF10B981)),
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp)
                        ) {
                            Text("▶", color = Color.White, fontSize = 16.sp)
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (manualIp.isNotBlank()) {
                            Text(
                                text = "✨ IP detected: $manualIp",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Color(0xFF15803D)
                            )
                        } else {
                            Text(
                                text = "Auto-detecting transmitter on Wi-Fi…",
                                fontSize = 10.sp,
                                color = Color(0xFF64748B)
                            )
                        }

                        TextButton(
                            onClick = {
                                isScanning = true
                                coroutineScope.launch(Dispatchers.IO) {
                                    val found = RoomAudioStreamManager.discoverActiveBeaconIp(context)
                                    if (!found.isNullOrBlank()) {
                                        manualIp = found
                                        RoomAudioStreamManager.registerMemberIp("manual_$found", found, found, isTransmitting = true)
                                    }
                                    isScanning = false
                                }
                            },
                            enabled = !isScanning && !isListening,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = if (isScanning) "Scanning…" else "🔍 Re-scan Wi-Fi",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFF10B981)
                            )
                        }
                    }
                }

                if (isListening) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            color = if (activeTransport.contains("Cloud") || activeTransport.contains("Relay")) Color(0xFFEEF2FF) else Color(0xFFDCFCE7),
                            shape = RoundedCornerShape(6.dp),
                            border = BorderStroke(1.dp, if (activeTransport.contains("Cloud") || activeTransport.contains("Relay")) Color(0xFFC7D2FE) else Color(0xFF86EFAC))
                        ) {
                            Text(
                                text = if (activeTransport.contains("Cloud") || activeTransport.contains("Relay")) "☁️ VPS Cloud Relay (Cellular)" else "📶 Direct Wi-Fi (LAN)",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (activeTransport.contains("Cloud") || activeTransport.contains("Relay")) Color(0xFF4338CA) else Color(0xFF15803D),
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }

                        Text(
                            text = if (bytesReceived > 0) "${bytesReceived / 1024} KB received ✓" else "Connecting…",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (bytesReceived > 0) Color(0xFF16A34A) else Color(0xFF64748B)
                        )
                    }
                }
            }

            if (lastError.isNotBlank()) {
                Surface(
                    color = Color(0xFFFEE2E2),
                    shape = RoundedCornerShape(6.dp),
                    border = BorderStroke(1.dp, Color(0xFFFCA5A5))
                ) {
                    Text(
                        text = "⚠️ $lastError",
                        fontSize = 10.sp,
                        color = Color(0xFFDC2626),
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            if (diagnosticLog.isNotEmpty()) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = Color(0xFF0F172A),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(8.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        diagnosticLog.forEach { line ->
                            Text(
                                text = line,
                                fontSize = 9.sp,
                                color = when {
                                    line.contains("ERROR") || line.contains("FAILED") || line.contains("error") -> Color(0xFFFC8181)
                                    line.contains("✓") || line.contains("connected") || line.contains("GRANTED") -> Color(0xFF86EFAC)
                                    line.contains("TRANSMITTER") -> Color(0xFFFBBF24)
                                    else -> Color(0xFF94A3B8)
                                },
                                fontFamily = FontFamily.Monospace
                            )
                        }
                    }
                }
            }
        }
    }
}
