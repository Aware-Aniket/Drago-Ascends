package com.drago.ascends.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drago.ascends.R
import com.drago.ascends.ui.theme.AstralCyan
import com.drago.ascends.ui.theme.DragoTextPrimary
import com.drago.ascends.ui.theme.DragoTextSecondary
import com.drago.ascends.ui.theme.GlassSurface
import com.drago.ascends.ui.theme.HairlineRim
import com.drago.ascends.ui.theme.MoltenAmber
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

enum class DragoHeroMode {
    IDLE,
    AWAKENING,
    ACTIVE,
}

@Composable
fun DragoStatusPill(
    label: String,
    accentColor: Color,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(999.dp),
        color = accentColor.copy(alpha = 0.09f),
        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.26f)),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(accentColor),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = accentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
fun DragoGlassCard(
    modifier: Modifier = Modifier,
    borderColor: Color = HairlineRim,
    containerColor: Color = GlassSurface,
    cornerRadius: Dp = 16.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(cornerRadius),
        color = containerColor,
        border = BorderStroke(1.dp, borderColor),
    ) {
        Column(content = content)
    }
}

@Composable
fun DragoHeaderBar(
    title: String,
    statusLabel: String,
    statusColor: Color,
    onSettingsClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge.copy(
                fontSize = 21.sp,
                fontWeight = FontWeight.Bold,
            ),
            color = DragoTextPrimary,
            modifier = Modifier.weight(1f).semantics { heading() },
        )
        DragoStatusPill(label = statusLabel, accentColor = statusColor, modifier = Modifier.widthIn(max = 124.dp))
        Spacer(modifier = Modifier.width(4.dp))
        IconButton(onClick = onSettingsClick) {
            Icon(
                painterResource(R.drawable.ic_drago_gear),
                contentDescription = "Settings",
                tint = DragoTextSecondary,
                modifier = Modifier.size(23.dp),
            )
        }
    }
}

@Composable
fun <T> DragoSegmentedToggle(
    options: List<Pair<T, String>>,
    selected: T,
    accentColor: Color,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = GlassSurface,
        border = BorderStroke(1.dp, HairlineRim),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .selectableGroup()
                .padding(3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            options.forEach { (value, label) ->
                val isSelected = value == selected
                val bg by animateColorAsState(
                    targetValue = if (isSelected) accentColor.copy(alpha = 0.14f) else Color.Transparent,
                    animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing),
                    label = "segBg",
                )
                val border by animateColorAsState(
                    targetValue = if (isSelected) accentColor else Color.Transparent,
                    animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing),
                    label = "segBorder",
                )
                val textColor by animateColorAsState(
                    targetValue = if (isSelected) accentColor else DragoTextSecondary,
                    animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing),
                    label = "segText",
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(9.dp))
                        .background(bg)
                        .border(1.2.dp, border, RoundedCornerShape(9.dp))
                        .selectable(selected = isSelected, role = Role.RadioButton) { onSelect(value) }
                        .padding(horizontal = 3.dp, vertical = 6.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp),
                        color = textColor,
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}

/**
 * Applies a soft radial alpha fade mask so dark obsidian artwork melts seamlessly
 * into `#0A0B0F` with zero visible rectangular image border.
 */
fun Modifier.radialFeatherMask(
    innerStop: Float = 0.62f,
    outerStop: Float = 0.99f,
): Modifier = this
    .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
    .drawWithContent {
        drawContent()
        drawRect(
            brush = Brush.radialGradient(
                colorStops = arrayOf(
                    0.0f to Color.Black,
                    innerStop to Color.Black,
                    outerStop to Color.Transparent,
                ),
                center = Offset(size.width / 2f, size.height / 2f),
                radius = size.minDimension * 0.5f,
            ),
            blendMode = BlendMode.DstIn,
        )
    }

/** Keep sprite geometry relative to the stage so the animation also fits compact screens. */
@Composable
fun DragoRuneHero(
    mode: DragoHeroMode,
    accentColor: Color,
    awakeningProgress: Float,
    onTap: () -> Unit,
    actionLabel: String,
    stageSize: Dp,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (isPressed) 0.955f else 1f,
        animationSpec = spring(dampingRatio = 0.65f, stiffness = 520f),
        label = "heroPress",
    )

    val infinite = rememberInfiniteTransition(label = "dragoHero")
    val runeRotate by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 28_000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "runeRotate",
    )
    val floatOffsetDp by infinite.animateFloat(
        initialValue = -4f,
        targetValue = 4f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 3200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "floatY",
    )
    val breatheScale by infinite.animateFloat(
        initialValue = 0.99f,
        targetValue = 1.022f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 3200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "breathe",
    )
    val auraPulse by infinite.animateFloat(
        initialValue = 0.78f,
        targetValue = 1.12f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "aura",
    )
    val sonarPhase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2400, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "sonar",
    )
    val shimmerPhase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2800, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "shimmer",
    )

    // Pre-computed deterministic spark vectors (32 ember & cyan particles).
    val sparks = remember {
        List(32) { i ->
            val angleDeg = (i * 11.25) + ((i % 5) * 3.2 - 6.4)
            val speed = 0.48f + ((i * 37) % 10) * 0.058f
            val sizeDp = 1.8f + ((i * 13) % 4) * 0.65f
            Triple(angleDeg * PI / 180.0, speed, sizeDp)
        }
    }

    val scale = stageSize / 332.dp
    Box(
        modifier = modifier
            .size(stageSize)
            .clipToBounds()
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
            }
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button,
                onClick = onTap,
            ),
        contentAlignment = Alignment.Center,
    ) {
        // Layer 1: Ambient aura, golden rune ring, sonar rings & shockwave behind dragon.
        Canvas(modifier = Modifier.fillMaxSize()) {
            val c = Offset(size.width / 2f, size.height / 2f)
            val baseR = size.minDimension * 0.34f

            val auraColor = when (mode) {
                DragoHeroMode.IDLE -> MoltenAmber
                DragoHeroMode.AWAKENING -> AstralCyan
                DragoHeroMode.ACTIVE -> accentColor
            }
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        auraColor.copy(alpha = 0.28f * auraPulse.coerceAtMost(1.05f)),
                        auraColor.copy(alpha = 0.08f),
                        Color.Transparent,
                    ),
                    center = c,
                    radius = (size.minDimension * 0.47f * auraPulse).coerceAtMost(size.minDimension * 0.50f),
                ),
                radius = (size.minDimension * 0.47f * auraPulse).coerceAtMost(size.minDimension * 0.50f),
                center = c,
            )

            when (mode) {
                DragoHeroMode.IDLE -> {
                    // Rotating golden rune ring.
                    drawCircle(
                        color = MoltenAmber.copy(alpha = 0.58f),
                        radius = baseR,
                        center = c,
                        style = Stroke(width = 2.dp.toPx()),
                    )
                    drawCircle(
                        color = MoltenAmber.copy(alpha = 0.30f),
                        radius = baseR * 0.855f,
                        center = c,
                        style = Stroke(width = 1.2.dp.toPx()),
                    )
                    rotate(degrees = runeRotate, pivot = c) {
                        for (i in 0 until 24) {
                            val angle = (i * 15.0) * PI / 180.0
                            val r1 = baseR * 0.875f
                            val r2 = baseR * if (i % 3 == 0) 0.985f else 0.945f
                            drawLine(
                                color = MoltenAmber.copy(alpha = if (i % 3 == 0) 0.78f else 0.36f),
                                start = Offset(c.x + (r1 * cos(angle)).toFloat(), c.y + (r1 * sin(angle)).toFloat()),
                                end = Offset(c.x + (r2 * cos(angle)).toFloat(), c.y + (r2 * sin(angle)).toFloat()),
                                strokeWidth = (if (i % 3 == 0) 2.2.dp else 1.2.dp).toPx(),
                                cap = StrokeCap.Round,
                            )
                        }
                    }
                }

                DragoHeroMode.AWAKENING -> {
                    val p = awakeningProgress.coerceIn(0f, 1f)
                    // Expanding Astral Cyan -> Molten Amber shockwave ring.
                    val waveR = baseR * (0.45f + 1.15f * p)
                    drawCircle(
                        brush = Brush.sweepGradient(
                            colors = listOf(AstralCyan, MoltenAmber, AstralCyan),
                            center = c,
                        ),
                        radius = waveR,
                        center = c,
                        style = Stroke(width = (5.5.dp * (1f - 0.65f * p)).toPx()),
                        alpha = (1f - p * 0.85f).coerceIn(0f, 1f),
                    )
                    drawCircle(
                        color = AstralCyan.copy(alpha = (0.65f * (1f - p)).coerceIn(0f, 1f)),
                        radius = baseR * (0.72f + 0.55f * p),
                        center = c,
                        style = Stroke(width = 2.dp.toPx()),
                    )
                }

                DragoHeroMode.ACTIVE -> {
                    // 3 staggered concentric Astral Cyan sonar rings softly expanding outward.
                    for (i in 0 until 3) {
                        val phase = (sonarPhase + i / 3f) % 1f
                        val ringR = baseR * (0.62f + 0.72f * phase)
                        val ringAlpha = ((1f - phase) * 0.58f).coerceIn(0f, 0.58f)
                        drawCircle(
                            color = accentColor.copy(alpha = ringAlpha),
                            radius = ringR,
                            center = c,
                            style = Stroke(width = (2.4.dp * (1f - 0.45f * phase)).toPx()),
                        )
                    }
                    // Crisp inner anchor halo.
                    drawCircle(
                        color = accentColor.copy(alpha = 0.42f),
                        radius = baseR * 0.90f,
                        center = c,
                        style = Stroke(width = 1.6.dp.toPx()),
                    )
                }
            }
        }

        // Layer 2: Dragon artwork blended seamlessly onto #0A0B0F via radial edge mask.
        val dragonRes = when (mode) {
            DragoHeroMode.IDLE -> R.drawable.drago_hero_idle
            DragoHeroMode.AWAKENING, DragoHeroMode.ACTIVE -> R.drawable.drago_hero_active
        }

        Image(
            painter = painterResource(dragonRes),
            contentDescription = actionLabel,
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .size(stageSize * if (mode == DragoHeroMode.IDLE) 0.69f else 0.78f)
                .graphicsLayer {
                    val overshootScale = if (mode == DragoHeroMode.AWAKENING) {
                        val p = awakeningProgress.coerceIn(0f, 1f)
                        if (p < 0.45f) 0.94f + (p / 0.45f) * 0.12f else 1.06f - ((p - 0.45f) / 0.55f) * 0.06f
                    } else {
                        breatheScale
                    }
                    scaleX = overshootScale
                    scaleY = overshootScale
                    translationY = if (mode == DragoHeroMode.AWAKENING) {
                        -8.dp.toPx() * (1f - awakeningProgress * 0.4f)
                    } else {
                        floatOffsetDp.dp.toPx()
                    }
                }
                .radialFeatherMask(innerStop = 0.76f, outerStop = 0.99f),
        )

        // Layer 3: Photorealistic steel / ember chain WebP sprites over the dragon stage.
        // Sprite orientations: left->right horizontal; corner angles point inward toward center.
        val cornerSpecs = remember {
            listOf(
                Triple(-1f, -1f, 44f),   // Top-left pointing down-right
                Triple(1f, -1f, 136f),   // Top-right pointing down-left
                Triple(-1f, 1f, -44f),   // Bottom-left pointing up-right
                Triple(1f, 1f, -136f),   // Bottom-right pointing up-left
            )
        }
        when (mode) {
            DragoHeroMode.IDLE -> {
                val tensionPull = if (isPressed) 5f else 0f
                cornerSpecs.forEach { (sx, sy, rot) ->
                    Image(
                        painter = painterResource(R.drawable.drago_chain_segment),
                        contentDescription = null,
                        contentScale = ContentScale.FillWidth,
                        modifier = Modifier
                            .width(118.dp * scale)
                            .graphicsLayer {
                                val distPx = (152.dp * scale).toPx() - tensionPull.dp.toPx()
                                translationX = sx * distPx * 0.78f
                                translationY = sy * distPx * 0.78f
                                rotationZ = rot
                                scaleX = if (isPressed) 1.03f else 1f
                                scaleY = if (isPressed) 1.03f else 1f
                                alpha = 0.68f + 0.12f * sin(shimmerPhase * 2f * PI).toFloat()
                            },
                    )
                }
            }

            DragoHeroMode.AWAKENING -> {
                val p = awakeningProgress.coerceIn(0f, 1f)
                val easeOut = 1f - (1f - p) * (1f - p)
                cornerSpecs.forEachIndexed { idx, (sx, sy, rot) ->
                    val spinSign = if (idx % 2 == 0) 1f else -1f
                    // Broken glowing ember chain halves retracting toward corners with gravity drop.
                    Image(
                        painter = painterResource(R.drawable.drago_chain_broken_ember),
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .width(102.dp * scale)
                            .graphicsLayer {
                                val baseDist = (104.dp * scale).toPx()
                                val flyOut = (48.dp * scale).toPx() * easeOut
                                val gravity = (22.dp * scale).toPx() * p * p
                                translationX = sx * (baseDist + flyOut) * 0.82f
                                translationY = sy * (baseDist + flyOut) * 0.82f + gravity
                                rotationZ = rot + spinSign * p * 18f
                                alpha = (1f - p * 0.45f).coerceIn(0.45f, 1f)
                            },
                    )
                    // Detached spinning steel shard flung outward from break point.
                    Image(
                        painter = painterResource(R.drawable.drago_chain_segment),
                        contentDescription = null,
                        contentScale = ContentScale.FillWidth,
                        modifier = Modifier
                            .width(56.dp * scale)
                            .graphicsLayer {
                                val shardDist = ((72.dp + 76.dp * easeOut) * scale).toPx()
                                val gravity = (38.dp * scale).toPx() * p * p
                                translationX = sx * shardDist * 0.70f
                                translationY = sy * shardDist * 0.65f + gravity
                                rotationZ = rot + spinSign * p * 260f
                                scaleX = 1f - 0.25f * p
                                scaleY = 1f - 0.25f * p
                                alpha = (1f - p * 1.1f).coerceIn(0f, 1f)
                            },
                    )
                }
            }

            DragoHeroMode.ACTIVE -> {
                cornerSpecs.forEach { (sx, sy, rot) ->
                    Image(
                        painter = painterResource(R.drawable.drago_chain_broken_ember),
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .width(82.dp * scale)
                            .graphicsLayer {
                                val distPx = (148.dp * scale).toPx()
                                translationX = sx * distPx * 0.84f
                                translationY = sy * distPx * 0.84f
                                rotationZ = rot
                                alpha = 0.82f + 0.18f * sin(shimmerPhase * 2f * PI).toFloat()
                            },
                    )
                }
            }
        }

        // Layer 4: Spark burst & cyan->amber energy breath arc during Awakening (awakening only).
        if (mode == DragoHeroMode.AWAKENING) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val c = Offset(size.width / 2f, size.height / 2f)
                val baseR = size.minDimension * 0.34f
                val p = awakeningProgress.coerceIn(0f, 1f)
                val easeOut = 1f - (1f - p) * (1f - p)
                val gravity = (28.dp * scale).toPx() * p * p

                // 32 ember & cyan spark particles bursting outward from the break points.
                sparks.forEachIndexed { idx, (rad, speed, sizeDp) ->
                    val dist = baseR * (0.35f + speed * 1.15f * easeOut)
                    val pt = Offset(
                        c.x + (dist * cos(rad)).toFloat(),
                        c.y + (dist * sin(rad)).toFloat() + gravity * 0.45f,
                    )
                    val sparkAlpha = (1f - p * 0.88f).coerceIn(0f, 1f)
                    drawCircle(
                        color = if (idx % 2 == 0) MoltenAmber else AstralCyan,
                        radius = (sizeDp.dp * (1f - 0.35f * p)).toPx(),
                        center = pt,
                        alpha = sparkAlpha,
                    )
                }

                // Cyan -> Amber energy breath arc sweeping right toward floating pill dock.
                val arcEnd = Offset(size.width * (0.58f + 0.42f * easeOut), c.y + size.height * 0.04f)
                val arcPath = Path().apply {
                    moveTo(c.x + 12.dp.toPx(), c.y - 20.dp.toPx())
                    quadraticTo(
                        c.x + 76.dp.toPx(),
                        c.y - 82.dp.toPx() * (1f - 0.35f * easeOut),
                        arcEnd.x,
                        arcEnd.y,
                    )
                }
                drawPath(
                    path = arcPath,
                    brush = Brush.linearGradient(
                        colors = listOf(AstralCyan, MoltenAmber),
                        start = c,
                        end = arcEnd,
                    ),
                    style = Stroke(width = (8.dp * (1f - 0.35f * easeOut)).toPx(), cap = StrokeCap.Round),
                    alpha = 0.35f * (1f - p * 0.3f),
                )
                drawPath(
                    path = arcPath,
                    brush = Brush.linearGradient(
                        colors = listOf(AstralCyan, MoltenAmber),
                        start = c,
                        end = arcEnd,
                    ),
                    style = Stroke(width = (4.dp * (1f - 0.25f * easeOut)).toPx(), cap = StrokeCap.Round),
                    alpha = 0.92f * (1f - p * 0.25f),
                )
            }
        }
    }
}

/**
 * Animated sweeping ring indicator used while a task is running.
 */
@Composable
fun DragoActiveStepRing(
    color: Color = AstralCyan,
    size: Dp = 14.dp,
) {
    val infinite = rememberInfiniteTransition(label = "stepSweep")
    val angle by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "sweepAngle",
    )
    Canvas(modifier = Modifier.size(size)) {
        drawCircle(
            color = color.copy(alpha = 0.25f),
            radius = this.size.minDimension / 2f - 1.dp.toPx(),
            style = Stroke(width = 2.dp.toPx()),
        )
        rotate(degrees = angle) {
            drawArc(
                color = color,
                startAngle = -90f,
                sweepAngle = 140f,
                useCenter = false,
                style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round),
            )
        }
    }
}
