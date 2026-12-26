package com.skydive.mobileuse.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.skydive.mobileuse.R
import com.skydive.mobileuse.ui.theme.AmethystThink
import com.skydive.mobileuse.ui.theme.AstralCyan
import com.skydive.mobileuse.ui.theme.DragoTextPrimary
import com.skydive.mobileuse.ui.theme.DragoTextSecondary
import com.skydive.mobileuse.ui.theme.EmeraldAct
import com.skydive.mobileuse.ui.theme.GlassSurface
import com.skydive.mobileuse.ui.theme.HairlineRim
import com.skydive.mobileuse.ui.theme.MoltenAmber
import com.skydive.mobileuse.ui.theme.ObsidianVoid
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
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
        color = accentColor.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.55f)),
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
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge.copy(
                fontSize = 21.sp,
                fontWeight = FontWeight.Bold,
            ),
            color = DragoTextPrimary,
            modifier = Modifier.weight(1f),
        )
        DragoStatusPill(label = statusLabel, accentColor = statusColor)
        Spacer(modifier = Modifier.width(10.dp))
        Surface(
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .clickable(onClick = onSettingsClick),
            shape = CircleShape,
            color = GlassSurface,
            border = BorderStroke(1.dp, HairlineRim),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    painter = painterResource(R.drawable.ic_drago_gear),
                    contentDescription = "Open Settings",
                    tint = DragoTextSecondary,
                    modifier = Modifier.size(19.dp),
                )
            }
        }
    }
}

@Composable
fun DragoPrivacyPill(
    text: String,
    accentColor: Color = EmeraldAct,
    borderColor: Color = HairlineRim,
    containerColor: Color = GlassSurface,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(999.dp),
        color = containerColor,
        border = BorderStroke(1.dp, borderColor),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_drago_shield),
                contentDescription = null,
                tint = accentColor,
                modifier = Modifier.size(15.dp),
            )
            Text(
                text = text,
                style = MaterialTheme.typography.labelMedium,
                color = if (borderColor == HairlineRim) DragoTextSecondary else accentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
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
                .padding(3.dp),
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
                        .height(40.dp)
                        .clip(RoundedCornerShape(9.dp))
                        .background(bg)
                        .border(1.2.dp, border, RoundedCornerShape(9.dp))
                        .clickable { onSelect(value) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp),
                        color = textColor,
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
fun DragoSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    accentColor: Color = AstralCyan,
    modifier: Modifier = Modifier,
) {
    val trackColor by animateColorAsState(
        targetValue = if (checked) accentColor.copy(alpha = 0.25f) else Color(0xFF141824),
        animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing),
        label = "swTrack",
    )
    val rimColor by animateColorAsState(
        targetValue = if (checked) accentColor else Color(0xFF333C52),
        animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing),
        label = "swRim",
    )
    val thumbColor by animateColorAsState(
        targetValue = if (checked) accentColor else Color(0xFF475569),
        animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing),
        label = "swThumb",
    )
    val thumbOffset by animateDpAsState(
        targetValue = if (checked) 22.dp else 3.dp,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 520f),
        label = "swThumbOff",
    )

    Box(
        modifier = modifier
            .width(48.dp)
            .height(28.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(trackColor)
            .border(1.2.dp, rimColor, RoundedCornerShape(999.dp))
            .clickable { onCheckedChange(!checked) },
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            modifier = Modifier
                .offset(x = thumbOffset)
                .size(21.dp)
                .clip(CircleShape)
                .background(thumbColor.copy(alpha = 0.25f))
                .border(1.5.dp, thumbColor, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(11.dp)
                    .clip(CircleShape)
                    .background(if (checked) thumbColor else Color(0xFF334155)),
            )
        }
    }
}

/**
 * Applies a soft radial alpha fade mask so dark obsidian artwork melts seamlessly
 * into `#080A0F` with zero visible rectangular image border.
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

/**
 * Studio-grade 60 fps Drago hero stage supporting all 3 Home states:
 *  - IDLE: floating/breathing dragon, rotating 28 s golden rune ring, pulsing amber aura,
 *    4 shimmering diagonal steel chains, spring press feedback (0.96x).
 *  - AWAKENING (~850 ms): dragon overshoot pop, chains physically snapping & flying apart,
 *    32 ember/cyan sparks, expanding shockwave ring, cyan->amber breath arc right toward pill.
 *  - ACTIVE: hovering spread-wing dragon, 3 staggered expanding cyan sonar rings,
 *    4 glowing ember-tipped broken corner chain stubs.
 */
@Composable
fun DragoRuneHero(
    mode: DragoHeroMode,
    accentColor: Color,
    awakeningProgress: Float,
    onTap: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (isPressed) 0.955f else 1f,
        animationSpec = spring(dampingRatio = 0.65f, stiffness = 520f),
        label = "heroPress",
    )

    val infinite = rememberInfiniteTransition(label = "dragoHero60")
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

    val stageSize = 326.dp
    Box(
        modifier = modifier
            .size(stageSize)
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
            }
            .clickable(
                interactionSource = interactionSource,
                indication = null,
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

        // Layer 2: Dragon artwork blended seamlessly onto #080A0F via radial edge mask.
        val dragonRes = when (mode) {
            DragoHeroMode.IDLE -> R.drawable.drago_hero_idle
            DragoHeroMode.AWAKENING, DragoHeroMode.ACTIVE -> R.drawable.drago_hero_active
        }
        val overshootScale = if (mode == DragoHeroMode.AWAKENING) {
            val p = awakeningProgress.coerceIn(0f, 1f)
            when {
                p < 0.45f -> 0.94f + (p / 0.45f) * 0.12f // 0.94 -> 1.06 overshoot
                else -> 1.06f - ((p - 0.45f) / 0.55f) * 0.06f // 1.06 -> 1.00 settle
            }
        } else {
            breatheScale
        }
        Image(
            painter = painterResource(dragonRes),
            contentDescription = when (mode) {
                DragoHeroMode.IDLE -> "Tap Drago to start hands-free voice listening"
                DragoHeroMode.AWAKENING -> "Drago awakening"
                DragoHeroMode.ACTIVE -> "Drago active — tap to pause or stop listening"
            },
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .size(if (mode == DragoHeroMode.IDLE) 216.dp else 238.dp)
                .graphicsLayer {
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

        // Layer 3: Dynamic metallic chains, shattering shards, spark burst & breath arc OVER dragon.
        Canvas(modifier = Modifier.fillMaxSize()) {
            val c = Offset(size.width / 2f, size.height / 2f)
            val baseR = size.minDimension * 0.34f
            val cornerMargin = 8.dp.toPx()

            when (mode) {
                DragoHeroMode.IDLE -> {
                    val tension = if (isPressed) 0.57f else 0.62f
                    val shimmer = if (isPressed) 1f else (0.55f + 0.45f * sin(shimmerPhase * 2f * PI).toFloat())
                    drawSteelChain(
                        from = Offset(cornerMargin, cornerMargin),
                        to = Offset(c.x - baseR * tension, c.y - baseR * tension),
                        ember = false,
                        shimmer = shimmer,
                    )
                    drawSteelChain(
                        from = Offset(size.width - cornerMargin, cornerMargin),
                        to = Offset(c.x + baseR * tension, c.y - baseR * tension),
                        ember = false,
                        shimmer = shimmer,
                    )
                    drawSteelChain(
                        from = Offset(cornerMargin, size.height - cornerMargin),
                        to = Offset(c.x - baseR * tension, c.y + baseR * tension),
                        ember = false,
                        shimmer = shimmer,
                    )
                    drawSteelChain(
                        from = Offset(size.width - cornerMargin, size.height - cornerMargin),
                        to = Offset(c.x + baseR * tension, c.y + baseR * tension),
                        ember = false,
                        shimmer = shimmer,
                    )
                }

                DragoHeroMode.AWAKENING -> {
                    val p = awakeningProgress.coerceIn(0f, 1f)
                    val easeOut = 1f - (1f - p) * (1f - p)
                    val gravity = 28.dp.toPx() * p * p
                    val retract = 0.34f * easeOut
                    val chainAlpha = (1f - p * 0.72f).coerceIn(0.2f, 1f)

                    // 4 snapped chains retracting toward the corners with slight gravity drop.
                    drawSteelChain(
                        from = Offset(cornerMargin, cornerMargin),
                        to = Offset(c.x - baseR * (0.72f + retract), c.y - baseR * (0.72f + retract) + gravity),
                        ember = true,
                        shimmer = 1f,
                        alpha = chainAlpha,
                    )
                    drawSteelChain(
                        from = Offset(size.width - cornerMargin, cornerMargin),
                        to = Offset(c.x + baseR * (0.72f + retract), c.y - baseR * (0.72f + retract) + gravity),
                        ember = true,
                        shimmer = 1f,
                        alpha = chainAlpha,
                    )
                    drawSteelChain(
                        from = Offset(cornerMargin, size.height - cornerMargin),
                        to = Offset(c.x - baseR * (0.72f + retract), c.y + baseR * (0.72f + retract) + gravity * 0.6f),
                        ember = true,
                        shimmer = 1f,
                        alpha = chainAlpha,
                    )
                    drawSteelChain(
                        from = Offset(size.width - cornerMargin, size.height - cornerMargin),
                        to = Offset(c.x + baseR * (0.72f + retract), c.y + baseR * (0.72f + retract) + gravity * 0.6f),
                        ember = true,
                        shimmer = 1f,
                        alpha = chainAlpha,
                    )

                    // Flying spinning broken center link shards.
                    val shardDirs = listOf(
                        Offset(-1f, -0.8f),
                        Offset(1f, -0.9f),
                        Offset(-0.9f, 0.75f),
                        Offset(1f, 0.8f),
                    )
                    shardDirs.forEachIndexed { idx, dir ->
                        val shardCenter = Offset(
                            c.x + dir.x * baseR * (0.55f + 0.52f * easeOut),
                            c.y + dir.y * baseR * (0.55f + 0.42f * easeOut) + gravity * 1.15f,
                        )
                        rotate(degrees = (if (idx % 2 == 0) 1f else -1f) * p * 320f, pivot = shardCenter) {
                            drawRoundRect(
                                color = MoltenAmber.copy(alpha = (1f - p).coerceIn(0f, 1f)),
                                topLeft = Offset(shardCenter.x - 7.dp.toPx(), shardCenter.y - 3.dp.toPx()),
                                size = Size(14.dp.toPx(), 6.dp.toPx()),
                                cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx()),
                                style = Stroke(width = 2.dp.toPx()),
                            )
                        }
                    }

                    // 32 ember & cyan spark particles bursting outward.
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

                DragoHeroMode.ACTIVE -> {
                    // 4 broken ember-tipped chain stubs tucked cleanly into the 4 corners.
                    val inset = 16.dp.toPx()
                    val stub = 44.dp.toPx()
                    val emberPulse = 0.72f + 0.28f * sin(shimmerPhase * 2f * PI).toFloat()
                    drawSteelChain(Offset(inset, inset), Offset(inset + stub, inset + stub), ember = true, shimmer = emberPulse)
                    drawSteelChain(Offset(size.width - inset, inset), Offset(size.width - inset - stub, inset + stub), ember = true, shimmer = emberPulse)
                    drawSteelChain(Offset(inset, size.height - inset), Offset(inset + stub, size.height - inset - stub), ember = true, shimmer = emberPulse)
                    drawSteelChain(Offset(size.width - inset, size.height - inset), Offset(size.width - inset - stub, size.height - inset - stub), ember = true, shimmer = emberPulse)
                }
            }
        }
    }
}

private fun DrawScope.drawSteelChain(
    from: Offset,
    to: Offset,
    ember: Boolean,
    shimmer: Float = 0.7f,
    alpha: Float = 1f,
) {
    val dx = to.x - from.x
    val dy = to.y - from.y
    val links = 4
    for (i in 0 until links) {
        val t0 = i.toFloat() / links
        val t1 = (i + 0.84f) / links
        val p0 = Offset(from.x + dx * t0, from.y + dy * t0)
        val p1 = Offset(from.x + dx * t1, from.y + dy * t1)
        val angle = kotlin.math.atan2(dy, dx) * (180.0 / PI)
        val mid = Offset((p0.x + p1.x) / 2f, (p0.y + p1.y) / 2f)
        val linkLen = hypot(p1.x - p0.x, p1.y - p0.y).coerceAtLeast(10f)
        val isTip = ember && i == links - 1
        rotate(degrees = angle.toFloat(), pivot = mid) {
            drawRoundRect(
                color = Color(0xFF0C0F16).copy(alpha = alpha),
                topLeft = Offset(mid.x - linkLen / 2f, mid.y - 4.8.dp.toPx()),
                size = Size(linkLen, 9.6.dp.toPx()),
                cornerRadius = CornerRadius(5.dp.toPx(), 5.dp.toPx()),
            )
            drawRoundRect(
                color = (if (isTip) MoltenAmber else Color(0xFF475569).copy(alpha = 0.78f + 0.22f * shimmer)).copy(alpha = alpha),
                topLeft = Offset(mid.x - linkLen / 2f, mid.y - 4.8.dp.toPx()),
                size = Size(linkLen, 9.6.dp.toPx()),
                cornerRadius = CornerRadius(5.dp.toPx(), 5.dp.toPx()),
                style = Stroke(width = 1.9.dp.toPx()),
            )
        }
    }
    if (ember) {
        drawCircle(
            color = MoltenAmber.copy(alpha = 0.42f * shimmer * alpha),
            radius = 12.dp.toPx(),
            center = to,
        )
        drawCircle(
            color = MoltenAmber.copy(alpha = alpha),
            radius = 3.4.dp.toPx(),
            center = to,
        )
    }
}

@Composable
fun DragoDashedCircle(
    color: Color,
    size: Dp = 14.dp,
) {
    Canvas(modifier = Modifier.size(size)) {
        drawCircle(
            color = color,
            radius = this.size.minDimension / 2f - 1.dp.toPx(),
            style = Stroke(
                width = 1.4.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f)),
            ),
        )
    }
}

/**
 * Animated sweeping ring indicator used on the active Step Timeline row.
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

fun dragoStatusColorFor(label: String): Color = when {
    label.equals("Listening", true) || label.equals("Awakening", true) -> AstralCyan
    label.equals("Thinking", true) -> AmethystThink
    label.equals("Acting", true) || label.equals("Ready", true) -> EmeraldAct
    label.equals("Paused", true) || label.equals("Confirm", true) -> MoltenAmber
    label.equals("Stopped", true) || label.equals("Error", true) -> Color(0xFFEF4444)
    else -> ObsidianVoid
}
