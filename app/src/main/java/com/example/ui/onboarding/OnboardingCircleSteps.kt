package com.example.ui.onboarding

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.RadarCyan
import com.example.ui.theme.SecondarySlate
import com.example.ui.theme.SlateBorder

@Composable
internal fun OnboardingChooseFlowStep(
    serverUrl: String,
    onOpenServerConfig: () -> Unit,
    onCreateCircle: (String) -> Unit,
    onSelectJoinFlow: () -> Unit,
    onBack: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 24.dp, vertical = 32.dp)
            .verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        Spacer(Modifier.height(48.dp))

        Text("👨‍👩‍👧‍👦", fontSize = 56.sp)

        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                "Set up your\nFamily Circle",
                color = Color.White,
                fontSize = 28.sp,
                fontWeight = FontWeight.Black,
                textAlign = TextAlign.Center,
                lineHeight = 34.sp
            )
            Spacer(Modifier.height(10.dp))
            Text(
                "Everyone in your circle shares live locations with each other using a unique Family Key.",
                color = Color.White.copy(alpha = 0.55f),
                fontSize = 13.sp,
                textAlign = TextAlign.Center,
                lineHeight = 18.sp
            )
        }

        var showCreateNameField by remember { mutableStateOf(false) }
        var groupNameInput by remember { mutableStateOf("") }

        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(enabled = !showCreateNameField) { showCreateNameField = true }
                .testTag("onboarding_create_btn"),
            shape = RoundedCornerShape(20.dp),
            color = Color(0xFF10B981).copy(alpha = 0.12f),
            border = BorderStroke(1.5.dp, Color(0xFF10B981))
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("✨", fontSize = 32.sp)
                    Column {
                        Text("Create a Family Circle", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                        Text(
                            "I'm the first one — I'll invite everyone else",
                            color = Color.White.copy(alpha = 0.6f),
                            fontSize = 12.sp,
                            lineHeight = 16.sp
                        )
                    }
                }

                if (showCreateNameField) {
                    OutlinedTextField(
                        value = groupNameInput,
                        onValueChange = { groupNameInput = it },
                        label = { Text("Group / Circle Name", color = SecondarySlate) },
                        placeholder = { Text("e.g. My Family Group", color = SecondarySlate.copy(alpha = 0.5f)) },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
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

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { onCreateCircle(groupNameInput.trim().ifBlank { "Family Circle" }) },
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF10B981)),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f).height(38.dp)
                        ) {
                            Text("Create Circle 👑", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }

                        TextButton(
                            onClick = { showCreateNameField = false },
                            modifier = Modifier.height(38.dp)
                        ) {
                            Text("Cancel", color = SecondarySlate, fontSize = 11.sp)
                        }
                    }
                }
            }
        }

        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onSelectJoinFlow)
                .testTag("onboarding_join_btn"),
            shape = RoundedCornerShape(20.dp),
            color = Color(0xFF06B6D4).copy(alpha = 0.12f),
            border = BorderStroke(1.5.dp, Color(0xFF06B6D4))
        ) {
            Row(
                modifier = Modifier.padding(20.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("🔗", fontSize = 32.sp)
                Column {
                    Text("Join a Family Circle", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    Text(
                        "I have a Family Key from someone in my circle",
                        color = Color.White.copy(alpha = 0.6f),
                        fontSize = 12.sp,
                        lineHeight = 16.sp
                    )
                }
            }
        }

        SovereignServerShortcutButton(serverUrl = serverUrl, onClick = onOpenServerConfig)

        TextButton(onClick = onBack) {
            Text("← Back", color = SecondarySlate, fontSize = 12.sp)
        }
    }
}

@Composable
internal fun OnboardingCreatedStep(
    activeGroupPinCode: String,
    onOpenMap: () -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 24.dp, vertical = 32.dp)
            .verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        Spacer(Modifier.height(48.dp))

        Text("🎉", fontSize = 56.sp)

        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                "Your Family Circle\nis ready!",
                color = Color.White,
                fontSize = 26.sp,
                fontWeight = FontWeight.Black,
                textAlign = TextAlign.Center,
                lineHeight = 32.sp
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "Share this 4-digit PIN with everyone you want in your circle. They'll tap \"Join a Family Circle\" and enter it to join instantly.",
                color = Color.White.copy(alpha = 0.55f),
                fontSize = 13.sp,
                textAlign = TextAlign.Center,
                lineHeight = 18.sp
            )
        }

        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = Color.White.copy(alpha = 0.06f),
            border = BorderStroke(1.5.dp, Color(0xFF10B981).copy(alpha = 0.5f))
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    "Your Circle Invite Code",
                    color = SecondarySlate,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace
                )
                Text(
                    activeGroupPinCode.ifBlank { "—" },
                    color = Color(0xFF10B981),
                    fontSize = 32.sp,
                    fontWeight = FontWeight.Black,
                    fontFamily = FontFamily.Monospace,
                    textAlign = TextAlign.Center
                )
            }
        }

        val onboardCode = activeGroupPinCode.ifBlank { "" }
        Button(
            enabled = onboardCode.isNotBlank(),
            onClick = {
                try {
                    val inviteText = "Hey! Join our family circle on Kin-Tracker so we can stay connected on the live map.\n\n1. Download and open Kin-Tracker\n2. Tap 'Join a Circle'\n3. Enter Circle Code: $onboardCode"
                    clipboard.setText(AnnotatedString(inviteText))
                    val intent = Intent(
                        Intent.ACTION_VIEW,
                        Uri.parse("https://api.whatsapp.com/send?text=" + Uri.encode(inviteText))
                    )
                    context.startActivity(intent)
                } catch (_: Exception) {
                    clipboard.setText(AnnotatedString(onboardCode))
                }
            },
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF25D366)),
            modifier = Modifier.fillMaxWidth().height(50.dp)
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("💬", fontSize = 16.sp)
                Text("Share Code via WhatsApp", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Color.White)
            }
        }

        OutlinedButton(
            onClick = { clipboard.setText(AnnotatedString(onboardCode)) },
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, SlateBorder),
            modifier = Modifier.fillMaxWidth().height(44.dp)
        ) {
            Text("📋  Copy Code Only", fontSize = 13.sp, color = SecondarySlate)
        }

        Spacer(Modifier.height(8.dp))

        Button(
            onClick = onOpenMap,
            shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF10B981)),
            modifier = Modifier.fillMaxWidth().height(52.dp).testTag("onboarding_open_map_btn")
        ) {
            Text("Open My Map →", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Color.White)
        }

        TextButton(onClick = onBack) {
            Text("← Back", color = SecondarySlate, fontSize = 12.sp)
        }
    }
}

@Composable
internal fun OnboardingJoinStep(
    joinToken: String,
    onJoinTokenChange: (String) -> Unit,
    onSubmitJoin: () -> Unit,
    onBack: () -> Unit
) {
    val clipboard = LocalClipboardManager.current

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 24.dp, vertical = 32.dp)
            .verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        Spacer(Modifier.height(48.dp))

        Text("👥", fontSize = 56.sp)

        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                "Join Your\nFamily Circle",
                color = Color.White,
                fontSize = 26.sp,
                fontWeight = FontWeight.Black,
                textAlign = TextAlign.Center,
                lineHeight = 32.sp
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "Ask the person who created the circle to send you their PIN or invite code, then enter it below.",
                color = Color.White.copy(alpha = 0.55f),
                fontSize = 13.sp,
                textAlign = TextAlign.Center,
                lineHeight = 18.sp
            )
        }

        OutlinedTextField(
            value = joinToken,
            onValueChange = { input ->
                val clean = input.filter { it.isLetterOrDigit() || it == '-' }.uppercase()
                if (clean.length <= 10) onJoinTokenChange(clean)
            },
            label = { Text("Circle PIN or Invite Code", color = SecondarySlate) },
            placeholder = { Text("e.g. 1234 or ABC-123", color = SecondarySlate.copy(alpha = 0.5f)) },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth().testTag("onboarding_join_key_field"),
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

        TextButton(
            onClick = {
                val fromClip = clipboard.getText()?.text ?: ""
                val clean = fromClip.filter { it.isLetterOrDigit() || it == '-' }.uppercase().take(10)
                if (clean.isNotBlank()) onJoinTokenChange(clean)
            }
        ) {
            Text("📋  Paste Code from clipboard", color = RadarCyan, fontSize = 12.sp)
        }

        val canJoin = joinToken.trim().length >= 4
        Button(
            onClick = onSubmitJoin,
            enabled = canJoin,
            shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = Color(0xFF10B981),
                disabledContainerColor = SlateBorder
            ),
            modifier = Modifier.fillMaxWidth().height(52.dp).testTag("onboarding_join_submit_btn")
        ) {
            Text("Join Circle & Open Map →", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Color.White)
        }

        TextButton(onClick = onBack) {
            Text("← Back", color = SecondarySlate, fontSize = 12.sp)
        }
    }
}
