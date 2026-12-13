package com.example.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.example.ui.onboarding.OnboardingChooseFlowStep
import com.example.ui.onboarding.OnboardingCreatedStep
import com.example.ui.onboarding.OnboardingJoinStep
import com.example.ui.onboarding.OnboardingProfileStep
import com.example.ui.onboarding.SovereignServerConfigDialog

@Composable
fun OnboardingScreen(
    viewModel: FamilyViewModel,
    onComplete: () -> Unit
) {
    var step by remember { mutableIntStateOf(0) }
    var myName by remember { mutableStateOf("") }
    var myEmoji by remember { mutableStateOf("👤") }
    var myColor by remember { mutableStateOf("#10B981") }
    var joinToken by remember { mutableStateOf("") }
    var chosenFlow by remember { mutableStateOf("") }

    val activeGroupPinCode by viewModel.activeGroupPinCode.collectAsState()
    val serverUrl by viewModel.serverUrl.collectAsState()
    var showServerConfigDialog by remember { mutableStateOf(false) }

    val infiniteTransition = rememberInfiniteTransition(label = "pulse")
    val pulseScale by infiniteTransition.animateFloat(
        initialValue = 0.95f,
        targetValue = 1.05f,
        animationSpec = infiniteRepeatable(
            tween(1200, easing = FastOutSlowInEasing),
            RepeatMode.Reverse
        ),
        label = "pulse_scale"
    )

    if (showServerConfigDialog) {
        SovereignServerConfigDialog(
            initialServerUrl = serverUrl,
            onSaveServerUrl = { viewModel.updateServerUrl(it) },
            onDismiss = { showServerConfigDialog = false }
        )
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(listOf(Color(0xFF09090B), Color(0xFF121215), Color(0xFF09090B)))
            ),
        contentAlignment = Alignment.Center
    ) {
        AnimatedContent(
            targetState = step,
            transitionSpec = {
                slideInHorizontally { it } + fadeIn() togetherWith
                    slideOutHorizontally { -it } + fadeOut()
            },
            label = "onboarding_step"
        ) { currentStep ->
            when (currentStep) {
                0 -> OnboardingProfileStep(
                    myName = myName,
                    onNameChange = { myName = it },
                    myEmoji = myEmoji,
                    onEmojiChange = { myEmoji = it },
                    myColor = myColor,
                    onColorChange = { myColor = it },
                    pulseScale = pulseScale,
                    serverUrl = serverUrl,
                    onOpenServerConfig = { showServerConfigDialog = true },
                    onContinue = {
                        val finalName = myName.trim().ifBlank { "My Device" }
                        viewModel.signInUser(finalName, "")
                        viewModel.myDeviceName.value = finalName
                        viewModel.myDeviceEmoji.value = myEmoji
                        viewModel.myDeviceColor.value = myColor
                        step = 1
                    }
                )
                1 -> OnboardingChooseFlowStep(
                    serverUrl = serverUrl,
                    onOpenServerConfig = { showServerConfigDialog = true },
                    onCreateCircle = { groupName ->
                        chosenFlow = "create"
                        viewModel.createGroupWithPin(groupName)
                        step = 2
                    },
                    onSelectJoinFlow = {
                        chosenFlow = "join"
                        step = 2
                    },
                    onBack = { step = 0 }
                )
                2 -> if (chosenFlow == "create") {
                    OnboardingCreatedStep(
                        activeGroupPinCode = activeGroupPinCode,
                        onOpenMap = {
                            viewModel.completeOnboarding()
                            onComplete()
                        },
                        onBack = { step = 1 }
                    )
                } else {
                    OnboardingJoinStep(
                        joinToken = joinToken,
                        onJoinTokenChange = { joinToken = it },
                        onSubmitJoin = {
                            if (joinToken.trim().length >= 4) {
                                viewModel.joinGroupWithPin(joinToken.trim()) { success, _ ->
                                    if (success) {
                                        viewModel.completeOnboarding()
                                        onComplete()
                                    }
                                }
                            }
                        },
                        onBack = { step = 1 }
                    )
                }
            }
        }

        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 52.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            listOf(0, 1, 2).forEach { i ->
                Box(
                    modifier = Modifier
                        .size(if (step == i) 22.dp else 7.dp, 7.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(
                            if (step >= i) Color(0xFF10B981) else Color.White.copy(alpha = 0.2f)
                        )
                )
            }
        }
    }
}
