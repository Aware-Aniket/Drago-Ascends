package com.drago.ascends.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drago.ascends.R
import com.drago.ascends.ui.theme.DragoTextPrimary
import com.drago.ascends.ui.theme.DragoTextSecondary
import com.drago.ascends.ui.theme.EmeraldAct
import com.drago.ascends.ui.theme.HairlineRim
import com.drago.ascends.ui.theme.MoltenAmber
import com.drago.ascends.ui.theme.ObsidianVoid

@Composable
internal fun OnboardingScreen(
    uiState: DashboardUiState,
    onRequestAudioPermission: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onConnect: () -> Unit,
    onSkip: () -> Unit,
) {
    val entrance = remember { Animatable(0f) }
    LaunchedEffect(Unit) { entrance.animateTo(1f, tween(420)) }
    val bound = uiState.accessibilityEnabled && uiState.diagnostic.serviceBound
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianVoid)
            .background(Brush.verticalGradient(listOf(MoltenAmber.copy(alpha = 0.06f), Color.Transparent)))
            .safeDrawingPadding(),
        contentAlignment = Alignment.Center,
    ) {
        val crestSize = (maxHeight * 0.28f).coerceIn(116.dp, 222.dp)
        Column(
            modifier = Modifier
                .widthIn(max = 480.dp)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 22.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Image(
                painter = painterResource(R.drawable.drago_crest_onboarding),
                contentDescription = null,
                modifier = Modifier
                    .size(crestSize)
                    .graphicsLayer {
                        alpha = entrance.value
                        translationY = (1f - entrance.value) * 14.dp.toPx()
                    }
                    .radialFeatherMask(innerStop = 0.74f),
            )
            Text(
                text = "Drago Ascends",
                style = MaterialTheme.typography.displaySmall,
                color = DragoTextPrimary,
                textAlign = TextAlign.Center,
                modifier = Modifier.semantics { heading() },
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = "Type or say what you need. Drago reads the screen and works across your Android apps.",
                style = MaterialTheme.typography.bodyLarge,
                color = DragoTextSecondary,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(22.dp))
            DragoGlassCard {
                PermissionRow(
                    icon = R.drawable.ic_drago_shield,
                    title = "Accessibility",
                    description = when {
                        bound -> "Drago can read and interact with apps."
                        uiState.accessibilityEnabled -> "Service disconnected. Review in Android settings."
                        else -> "Enable Drago Ascends to let it read the screen and perform actions."
                    },
                    granted = bound,
                    onClick = onOpenAccessibilitySettings,
                )
                HorizontalDivider(Modifier.padding(start = 64.dp), color = HairlineRim)
                PermissionRow(
                    icon = R.drawable.ic_mic_on,
                    title = "Microphone",
                    description = if (uiState.audioPermissionGranted) {
                        "Available for voice commands."
                    } else {
                        "Optional. You can always type instead."
                    },
                    granted = uiState.audioPermissionGranted,
                    onClick = onRequestAudioPermission,
                )
            }
            Spacer(Modifier.height(18.dp))
            Text(
                text = "When you run a task, your chosen AI provider receives your command and screen context.",
                style = MaterialTheme.typography.bodyMedium,
                color = DragoTextSecondary,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(20.dp))
            Button(
                onClick = onConnect,
                modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp),
                shape = RoundedCornerShape(16.dp),
            ) {
                Text(
                    text = "Connect AI",
                    color = ObsidianVoid,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                )
                Icon(
                    painterResource(R.drawable.ic_drago_arrow_forward),
                    contentDescription = null,
                    modifier = Modifier.padding(start = 8.dp).size(20.dp),
                )
            }
            TextButton(onClick = onSkip, modifier = Modifier.fillMaxWidth()) {
                Text("Explore first", color = DragoTextSecondary)
            }
        }
    }
}

@Composable
private fun PermissionRow(
    icon: Int,
    title: String,
    description: String,
    granted: Boolean,
    onClick: () -> Unit,
) {
    val tint = if (granted) EmeraldAct else MoltenAmber
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (granted) Modifier.semantics(mergeDescendants = true) {} else {
                Modifier.clickable(role = Role.Button, onClick = onClick)
            })
            .padding(horizontal = 14.dp, vertical = 15.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier.size(38.dp).background(tint.copy(alpha = 0.1f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(painterResource(icon), contentDescription = null, tint = tint, modifier = Modifier.size(19.dp))
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(description, style = MaterialTheme.typography.bodyMedium, color = DragoTextSecondary)
        }
        Icon(
            painterResource(if (granted) R.drawable.ic_drago_check else R.drawable.ic_drago_chevron_right),
            contentDescription = if (granted) "Granted" else "Set up",
            tint = tint,
            modifier = Modifier.size(22.dp),
        )
    }
}
