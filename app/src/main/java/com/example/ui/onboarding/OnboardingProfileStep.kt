package com.example.ui.onboarding

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.SecondarySlate
import com.example.ui.theme.SlateBorder

@Composable
internal fun SovereignServerConfigDialog(
    initialServerUrl: String,
    onSaveServerUrl: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var serverUrlInput by remember(initialServerUrl) {
        mutableStateOf(if (initialServerUrl.isBlank()) "https://api.cosmowhisper.com" else initialServerUrl)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(text = "Sovereign VPS Server", fontWeight = FontWeight.Bold, color = Color.White)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Enter your self-hosted Kin-Tracker server base URL (e.g. https://api.cosmowhisper.com or http://192.168.1.100:3000).",
                    fontSize = 12.sp,
                    color = Color.White.copy(alpha = 0.7f)
                )
                OutlinedTextField(
                    value = serverUrlInput,
                    onValueChange = { serverUrlInput = it },
                    label = { Text("Server URL", color = Color.White.copy(alpha = 0.6f)) },
                    placeholder = { Text("https://api.cosmowhisper.com") },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        focusedBorderColor = Color(0xFF10B981),
                        cursorColor = Color(0xFF10B981)
                    ),
                    modifier = Modifier.fillMaxWidth().testTag("onboarding_server_url_input")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val cleaned = serverUrlInput.trim().trimEnd('/')
                    val finalUrl = if (cleaned.isBlank()) "https://api.cosmowhisper.com" else cleaned
                    onSaveServerUrl(finalUrl)
                    onDismiss()
                },
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF10B981)),
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.testTag("onboarding_server_url_save_btn")
            ) {
                Text("Save", color = Color.White)
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(
                    onClick = {
                        serverUrlInput = "https://api.cosmowhisper.com"
                        onSaveServerUrl("https://api.cosmowhisper.com")
                        onDismiss()
                    }
                ) {
                    Text("Reset Default", color = Color.White.copy(alpha = 0.6f))
                }
                TextButton(onClick = onDismiss) {
                    Text("Cancel", color = Color.White.copy(alpha = 0.6f))
                }
            }
        },
        containerColor = Color(0xFF18181B),
        shape = RoundedCornerShape(16.dp)
    )
}

@Composable
internal fun OnboardingProfileStep(
    myName: String,
    onNameChange: (String) -> Unit,
    myEmoji: String,
    onEmojiChange: (String) -> Unit,
    myColor: String,
    onColorChange: (String) -> Unit,
    pulseScale: Float,
    serverUrl: String,
    onOpenServerConfig: () -> Unit,
    onContinue: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(32.dp)
            .verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(24.dp)
    ) {
        Spacer(Modifier.height(32.dp))

        Box(
            modifier = Modifier
                .size((80 * pulseScale).dp)
                .background(
                    Brush.radialGradient(listOf(Color(0xFF10B981), Color(0xFF059669), Color.Transparent)),
                    CircleShape
                )
                .border(2.dp, Color(0xFF10B981).copy(alpha = 0.6f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Text("📍", fontSize = 36.sp)
        }

        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                "Welcome to Pulse Tracker",
                color = Color.White,
                fontSize = 26.sp,
                fontWeight = FontWeight.Black,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "Real-time family location sharing.\nNo subscriptions. Sovereign VPS sync.",
                color = Color.White.copy(alpha = 0.55f),
                fontSize = 13.sp,
                textAlign = TextAlign.Center,
                lineHeight = 18.sp
            )
        }

        OutlinedTextField(
            value = myName,
            onValueChange = onNameChange,
            label = { Text("What's your name?", color = SecondarySlate) },
            placeholder = { Text("e.g. Mum, Dad, Louis…", color = SecondarySlate.copy(alpha = 0.5f)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth().testTag("onboarding_name_field"),
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = Color.White,
                unfocusedTextColor = Color.White,
                focusedBorderColor = Color(0xFF10B981),
                unfocusedBorderColor = SlateBorder,
                cursorColor = Color(0xFF10B981),
                focusedContainerColor = Color.White.copy(alpha = 0.04f),
                unfocusedContainerColor = Color.White.copy(alpha = 0.02f)
            )
        )

        Text(
            "Choose your icon",
            color = SecondarySlate,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.fillMaxWidth()
        )
        val emojiOptions = listOf("👨", "👩", "👦", "👧", "👴", "👵", "👨‍💻", "👩‍💻", "🧑", "🧒", "👶", "🐱")
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            emojiOptions.chunked(6).forEach { rowEmojis ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    rowEmojis.forEach { emo ->
                        Box(
                            modifier = Modifier
                                .size(42.dp)
                                .clip(CircleShape)
                                .background(
                                    if (myEmoji == emo) Color(0xFF10B981).copy(alpha = 0.25f)
                                    else Color.White.copy(alpha = 0.05f)
                                )
                                .border(
                                    if (myEmoji == emo) 2.dp else 1.dp,
                                    if (myEmoji == emo) Color(0xFF10B981) else SlateBorder,
                                    CircleShape
                                )
                                .clickable { onEmojiChange(emo) },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(emo, fontSize = 18.sp)
                        }
                    }
                }
            }
        }

        Text(
            "Pick your map colour",
            color = SecondarySlate,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.fillMaxWidth()
        )
        val colourOptions = listOf("#10B981", "#06B6D4", "#3B82F6", "#F59E0B", "#14B8A6", "#EF4444")
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            colourOptions.forEach { hex ->
                val col = Color(android.graphics.Color.parseColor(hex))
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(col)
                        .border(if (myColor == hex) 3.dp else 0.dp, Color.White, CircleShape)
                        .clickable { onColorChange(hex) },
                    contentAlignment = Alignment.Center
                ) {
                    if (myColor == hex) {
                        Icon(Icons.Default.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }

        Spacer(Modifier.height(8.dp))

        Button(
            onClick = onContinue,
            shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF10B981)),
            modifier = Modifier.fillMaxWidth().height(52.dp).testTag("onboarding_next_btn")
        ) {
            Text("Continue →", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Color.White)
        }

        SovereignServerShortcutButton(serverUrl = serverUrl, onClick = onOpenServerConfig)

        Spacer(Modifier.height(16.dp))
    }
}

@Composable
internal fun SovereignServerShortcutButton(
    serverUrl: String,
    onClick: () -> Unit
) {
    TextButton(onClick = onClick, modifier = Modifier.padding(top = 4.dp)) {
        val displayHost = remember(serverUrl) {
            val u = if (serverUrl.isBlank()) "api.cosmowhisper.com" else serverUrl
            u.removePrefix("https://").removePrefix("http://").trimEnd('/')
        }
        Text(
            text = "⚙️ Sovereign Server: $displayHost",
            fontSize = 11.sp,
            color = Color(0xFF10B981),
            fontWeight = FontWeight.Medium
        )
    }
}
