package com.example.ui.dialogs

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.GlowingEmerald
import com.example.ui.theme.RadarCyan
import com.example.ui.theme.SecondarySlate
import com.example.ui.theme.SlateBorder
import com.example.ui.theme.TextSecondary

@Composable
internal fun JoinCircleTabContent(
    onJoinGroupWithPin: (String) -> Unit,
    onJoinGroupWithPinWithResult: ((String, (Boolean, String) -> Unit) -> Unit)?,
    onShowCreateCircle: () -> Unit,
    onDismiss: () -> Unit
) {
    var pinToJoinInput by remember { mutableStateOf("") }
    var isJoining by remember { mutableStateOf(false) }
    var joinErrorMessage by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            color = Color(0xFF161922),
            border = BorderStroke(1.dp, Color(0xFF2D3545))
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "CONNECT TO A FAMILY CIRCLE",
                    color = Color(0xFF00E5FF),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 1.sp
                )
                Text(
                    text = "Enter the 4-digit PIN (e.g. 1234) or 6-character invite code to connect instantly.",
                    color = Color(0xFFCFD8DC),
                    fontSize = 13.sp,
                    lineHeight = 18.sp
                )
            }
        }

        OutlinedTextField(
            value = pinToJoinInput,
            onValueChange = { input ->
                val clean = input.filter { it.isLetterOrDigit() || it == '-' }.uppercase()
                if (clean.length <= 10) {
                    pinToJoinInput = clean
                    joinErrorMessage = null
                }
            },
            label = { Text("Circle PIN or Invite Code", color = Color(0xFFB0BEC5), fontSize = 14.sp) },
            placeholder = { Text("e.g. 1234 or ABC-123", color = Color(0xFF78909C), fontSize = 14.sp) },
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth(),
            textStyle = TextStyle(fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Color.White),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = Color.White,
                unfocusedTextColor = Color.White,
                focusedBorderColor = Color(0xFF00E5FF),
                unfocusedBorderColor = Color(0xFF384358),
                focusedContainerColor = Color(0xFF161922),
                unfocusedContainerColor = Color(0xFF161922),
                focusedLabelColor = Color(0xFF00E5FF),
                unfocusedLabelColor = Color(0xFFB0BEC5)
            ),
            singleLine = true
        )

        val isValidCode = pinToJoinInput.trim().length >= 4
        Button(
            onClick = {
                if (isValidCode && !isJoining) {
                    val code = pinToJoinInput.trim()
                    if (onJoinGroupWithPinWithResult != null) {
                        isJoining = true
                        joinErrorMessage = null
                        onJoinGroupWithPinWithResult(code) { success, msg ->
                            isJoining = false
                            if (success) {
                                onDismiss()
                            } else {
                                joinErrorMessage = msg.ifBlank { "Could not connect to circle. Check PIN or connection." }
                            }
                        }
                    } else {
                        onJoinGroupWithPin(code)
                        onDismiss()
                    }
                }
            },
            enabled = isValidCode && !isJoining,
            colors = ButtonDefaults.buttonColors(
                containerColor = Color(0xFF00E5FF),
                disabledContainerColor = Color(0xFF263238)
            ),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(50.dp)
        ) {
            Text(
                text = if (isJoining) "Connecting..." else "Join Circle 👥",
                color = if (isValidCode && !isJoining) Color.Black else Color(0xFF78909C),
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold
            )
        }

        if (joinErrorMessage != null) {
            Text(
                text = joinErrorMessage!!,
                color = Color(0xFFFF5252),
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.fillMaxWidth()
            )
        }

        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(10.dp),
            color = Color.White.copy(alpha = 0.04f)
        ) {
            Row(
                modifier = Modifier.padding(10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.Top
            ) {
                Text("💡", fontSize = 12.sp)
                Text(
                    text = "Where do I find the PIN? Look at the top bar on your phone or family member's Kin-Tracker map.",
                    color = SecondarySlate,
                    fontSize = 10.sp,
                    lineHeight = 14.sp
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center
        ) {
            Text(
                text = "Want to create a brand new circle? ",
                color = SecondarySlate,
                fontSize = 11.sp
            )
            Text(
                text = "Create Circle",
                color = RadarCyan,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.clickable { onShowCreateCircle() }
            )
        }
    }
}

@Composable
internal fun CreateCircleSubView(
    onBack: () -> Unit,
    onCreateGroupWithPin: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var newCircleNameInput by remember { mutableStateOf("") }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = "CREATE A BRAND NEW CIRCLE",
            color = GlowingEmerald,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.sp
        )
        Text(
            text = "This creates a new isolated group and generates a new 4-digit PIN.",
            color = TextSecondary,
            fontSize = 11.sp
        )
        OutlinedTextField(
            value = newCircleNameInput,
            onValueChange = { newCircleNameInput = it },
            label = { Text("Circle Name") },
            placeholder = { Text("e.g. Smith Family") },
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth(),
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = Color.White,
                unfocusedTextColor = Color.White,
                focusedBorderColor = GlowingEmerald,
                unfocusedBorderColor = SlateBorder,
                focusedLabelColor = GlowingEmerald,
                unfocusedLabelColor = SecondarySlate
            ),
            singleLine = true
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = onBack,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.weight(1f).height(44.dp)
            ) {
                Text("Back", color = SecondarySlate, fontSize = 12.sp)
            }
            Button(
                onClick = {
                    val name = newCircleNameInput.ifBlank { "Family Circle" }
                    onCreateGroupWithPin(name)
                    onDismiss()
                },
                colors = ButtonDefaults.buttonColors(containerColor = GlowingEmerald),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.weight(1f).height(44.dp)
            ) {
                Text("Create 👑", color = Color.Black, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}
