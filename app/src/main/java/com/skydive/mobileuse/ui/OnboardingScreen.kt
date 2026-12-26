package com.skydive.mobileuse.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.skydive.mobileuse.R
import com.skydive.mobileuse.ui.theme.AstralCyan
import com.skydive.mobileuse.ui.theme.DragoTextPrimary
import com.skydive.mobileuse.ui.theme.DragoTextSecondary
import com.skydive.mobileuse.ui.theme.EmeraldAct
import com.skydive.mobileuse.ui.theme.HairlineRim
import com.skydive.mobileuse.ui.theme.MoltenAmber
import com.skydive.mobileuse.ui.theme.MoltenAmberBright
import com.skydive.mobileuse.ui.theme.ObsidianVoid

/**
 * First-run Onboarding matching `295632896_1798251674250099.png` (zero Gemini sparkle).
 */
@Composable
fun OnboardingScreen(
    uiState: DashboardUiState,
    onRequestAudioPermission: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onContinue: () -> Unit,
    onSkip: () -> Unit,
) {
    val entrance = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        entrance.animateTo(1f, animationSpec = tween(durationMillis = 420, easing = FastOutSlowInEasing))
    }
    val infinite = rememberInfiniteTransition(label = "onboardingGlow")
    val glowPulse by infinite.animateFloat(
        initialValue = 0.85f,
        targetValue = 1.15f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "glowPulse",
    )
    val ctaGlow by infinite.animateFloat(
        initialValue = 0.90f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1900, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "ctaGlow",
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianVoid)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 24.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Top 3-dot pager indicator (amber active dot).
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(top = 8.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(MoltenAmber),
            )
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(Color(0xFF252B3B)),
            )
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(Color(0xFF252B3B)),
            )
        }

        Spacer(modifier = Modifier.weight(0.6f))

        // Hero dragon head shield crest with subtle breathing amber/cyan radial glow.
        Box(
            modifier = Modifier
                .size(228.dp)
                .graphicsLayer {
                    alpha = entrance.value
                    translationY = (1f - entrance.value) * 32f
                    val s = 0.94f + 0.06f * entrance.value
                    scaleX = s
                    scaleY = s
                },
            contentAlignment = Alignment.Center,
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val c = Offset(size.width / 2f, size.height / 2f)
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            MoltenAmber.copy(alpha = 0.24f * glowPulse.coerceAtMost(1f)),
                            AstralCyan.copy(alpha = 0.12f),
                            Color.Transparent,
                        ),
                        center = c,
                        radius = (size.minDimension * 0.48f * glowPulse).coerceAtMost(size.minDimension * 0.56f),
                    ),
                    radius = (size.minDimension * 0.48f * glowPulse).coerceAtMost(size.minDimension * 0.56f),
                    center = c,
                )
            }
            Image(
                painter = painterResource(R.drawable.drago_crest_onboarding),
                contentDescription = "Drago guardian shield crest",
                modifier = Modifier
                    .size(214.dp)
                    .radialFeatherMask(innerStop = 0.74f, outerStop = 0.99f),
            )
        }

        Spacer(modifier = Modifier.height(14.dp))

        Text(
            text = "Meet Drago.",
            style = MaterialTheme.typography.displaySmall.copy(fontSize = 36.sp),
            color = DragoTextPrimary,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(10.dp))
        Text(
            text = "Your private, hands-free Android guardian. Local by default, auto-pauses on sensitive screens.",
            style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp),
            color = DragoTextSecondary,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 8.dp),
        )

        Spacer(modifier = Modifier.height(28.dp))

        // Grouped checklist card with HairlineRim dividers.
        DragoGlassCard {
            OnboardingCheckRow(
                title = if (uiState.audioPermissionGranted) "Microphone ready" else "Enable Microphone",
                subtitle = "Offline Vosk · Zero chimes",
                leading = {
                    if (uiState.audioPermissionGranted) {
                        Box(
                            modifier = Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .border(1.8.dp, EmeraldAct, CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_drago_check),
                                contentDescription = null,
                                tint = EmeraldAct,
                                modifier = Modifier.size(14.dp),
                            )
                        }
                    } else {
                        Box(
                            modifier = Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .border(2.dp, MoltenAmber, CircleShape)
                                .background(MoltenAmber.copy(alpha = 0.2f)),
                        )
                    }
                },
                trailingText = if (uiState.audioPermissionGranted) null else "Grant",
                onClick = if (uiState.audioPermissionGranted) null else onRequestAudioPermission,
            )

            HorizontalDivider(thickness = 1.dp, color = HairlineRim)

            val a11yReady = uiState.accessibilityEnabled && uiState.diagnostic.serviceBound
            OnboardingCheckRow(
                title = if (a11yReady) "Accessibility active" else "Enable Accessibility",
                subtitle = if (a11yReady) "Bound and ready" else null,
                leading = {
                    if (a11yReady) {
                        Box(
                            modifier = Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .border(1.8.dp, EmeraldAct, CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_drago_check),
                                contentDescription = null,
                                tint = EmeraldAct,
                                modifier = Modifier.size(14.dp),
                            )
                        }
                    } else {
                        Box(
                            modifier = Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .border(2.dp, MoltenAmber, CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(14.dp)
                                    .clip(CircleShape)
                                    .background(MoltenAmber),
                            )
                        }
                    }
                },
                trailingText = if (a11yReady) null else "Turn on",
                onClick = if (a11yReady) null else onOpenAccessibilitySettings,
            )

            HorizontalDivider(thickness = 1.dp, color = HairlineRim)

            OnboardingCheckRow(
                title = "Auto-pause protection",
                subtitle = "UPI, passwords & Vol-Down ×2",
                leading = {
                    Icon(
                        painter = painterResource(R.drawable.ic_drago_shield),
                        contentDescription = null,
                        tint = DragoTextSecondary,
                        modifier = Modifier.size(22.dp),
                    )
                },
                trailingText = null,
                onClick = null,
            )
        }

        Spacer(modifier = Modifier.weight(1f))

        // Full-width glowing MoltenAmber pill CTA with subtle ambient pulse.
        Box(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.92f)
                    .height(54.dp)
                    .graphicsLayer { alpha = 0.35f * ctaGlow }
                    .background(
                        Brush.radialGradient(listOf(MoltenAmber, Color.Transparent)),
                        shape = RoundedCornerShape(999.dp),
                    ),
            )
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .clickable(onClick = onContinue),
                shape = RoundedCornerShape(999.dp),
                color = Color.Transparent,
                shadowElevation = 10.dp,
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(listOf(MoltenAmberBright, MoltenAmber)),
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "Continue",
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp,
                        ),
                        color = ObsidianVoid,
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        TextButton(onClick = onSkip) {
            Text(
                text = "Skip for now",
                style = MaterialTheme.typography.bodyMedium,
                color = DragoTextSecondary,
            )
        }
    }
}

@Composable
private fun OnboardingCheckRow(
    title: String,
    subtitle: String?,
    leading: @Composable () -> Unit,
    trailingText: String?,
    onClick: (() -> Unit)?,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 18.dp, vertical = 15.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(modifier = Modifier.size(26.dp), contentAlignment = Alignment.Center) {
            leading()
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium.copy(fontSize = 15.5.sp),
                color = DragoTextPrimary,
            )
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.5.sp),
                    color = DragoTextSecondary,
                )
            }
        }
        if (trailingText != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = trailingText,
                    style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.5.sp),
                    color = MoltenAmber,
                )
                Icon(
                    painter = painterResource(R.drawable.ic_drago_chevron_right),
                    contentDescription = null,
                    tint = MoltenAmber,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}
