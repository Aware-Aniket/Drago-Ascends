package com.skydive.mobileuse.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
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
                    label = "segBg",
                )
                val border by animateColorAsState(
                    targetValue = if (isSelected) accentColor else Color.Transparent,
                    label = "segBorder",
                )
                val textColor by animateColorAsState(
                    targetValue = if (isSelected) accentColor else DragoTextSecondary,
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
        label = "swTrack",
    )
    val rimColor by animateColorAsState(
        targetValue = if (checked) accentColor else Color(0xFF333C52),
        label = "swRim",
    )
    val thumbColor by animateColorAsState(
        targetValue = if (checked) accentColor else Color(0xFF475569),
        label = "swThumb",
    )
    val thumbOffset by animateDpAsState(
        targetValue = if (checked) 22.dp else 3.dp,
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
 * Centerpiece Drago hero stage supporting all 3 Home states cleanly in pure vector + Canvas:
 *  - IDLE: Resting coiled dragon inside golden rune circle crossed by 4 dark chains.
 *  - AWAKENING: Shattering chains, cyan/amber spark burst, dragon breathing arc toward right edge.
 *  - ACTIVE: Concentric Astral Cyan rings with 4 broken ember-tipped corner chains.
 */
@Composable
fun DragoRuneHero(
    mode: DragoHeroMode,
    accentColor: Color,
    awakeningProgress: Float,
    onTap: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val infinite = rememberInfiniteTransition(label = "dragoHero")
    val slowRotate by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 48_000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "runeRotate",
    )
    val breatheScale by infinite.animateFloat(
        initialValue = 0.985f,
        targetValue = 1.03f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "breathe",
    )
    val pulseRing by infinite.animateFloat(
        initialValue = 0.92f,
        targetValue = 1.08f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "pulseRing",
    )

    val stageSize = 310.dp
    Box(
        modifier = modifier
            .size(stageSize)
            .clickable(onClick = onTap),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val c = Offset(size.width / 2f, size.height / 2f)
            val baseR = size.minDimension * 0.34f

            // Ambient radial halo
            val auraColor = when (mode) {
                DragoHeroMode.IDLE -> MoltenAmber
                DragoHeroMode.AWAKENING -> AstralCyan
                DragoHeroMode.ACTIVE -> accentColor
            }
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(auraColor.copy(alpha = 0.24f), auraColor.copy(alpha = 0.06f), Color.Transparent),
                    center = c,
                    radius = size.minDimension * 0.48f,
                ),
                radius = size.minDimension * 0.48f,
                center = c,
            )

            when (mode) {
                DragoHeroMode.IDLE -> {
                    // Golden rune circle with rotating tick marks & rune dashes.
                    drawCircle(
                        color = MoltenAmber.copy(alpha = 0.55f),
                        radius = baseR,
                        center = c,
                        style = Stroke(width = 2.dp.toPx()),
                    )
                    drawCircle(
                        color = MoltenAmber.copy(alpha = 0.32f),
                        radius = baseR * 0.85f,
                        center = c,
                        style = Stroke(width = 1.2.dp.toPx()),
                    )
                    rotate(degrees = slowRotate, pivot = c) {
                        for (i in 0 until 24) {
                            val angle = (i * 15.0) * PI / 180.0
                            val r1 = baseR * 0.875f
                            val r2 = baseR * if (i % 3 == 0) 0.985f else 0.945f
                            drawLine(
                                color = MoltenAmber.copy(alpha = if (i % 3 == 0) 0.72f else 0.38f),
                                start = Offset(c.x + (r1 * cos(angle)).toFloat(), c.y + (r1 * sin(angle)).toFloat()),
                                end = Offset(c.x + (r2 * cos(angle)).toFloat(), c.y + (r2 * sin(angle)).toFloat()),
                                strokeWidth = (if (i % 3 == 0) 2.dp else 1.2.dp).toPx(),
                                cap = StrokeCap.Round,
                            )
                        }
                    }
                    // 4 diagonal dark armored chains binding the rune circle.
                    drawDiagonalChain(from = Offset(0f, 0f), to = Offset(c.x - baseR * 0.62f, c.y - baseR * 0.62f), ember = false)
                    drawDiagonalChain(from = Offset(size.width, 0f), to = Offset(c.x + baseR * 0.62f, c.y - baseR * 0.62f), ember = false)
                    drawDiagonalChain(from = Offset(0f, size.height), to = Offset(c.x - baseR * 0.62f, c.y + baseR * 0.62f), ember = false)
                    drawDiagonalChain(from = Offset(size.width, size.height), to = Offset(c.x + baseR * 0.62f, c.y + baseR * 0.62f), ember = false)
                }

                DragoHeroMode.AWAKENING -> {
                    val p = awakeningProgress.coerceIn(0f, 1f)
                    val ringR = baseR * (0.95f + 0.14f * p)
                    drawCircle(
                        brush = Brush.sweepGradient(
                            colors = listOf(AstralCyan, MoltenAmber, AstralCyan),
                            center = c,
                        ),
                        radius = ringR,
                        center = c,
                        style = Stroke(width = (2.6.dp).toPx()),
                    )
                    // Chains shattering outward from center.
                    val retract = 0.25f * p
                    drawDiagonalChain(from = Offset(0f, 0f), to = Offset(c.x - baseR * (0.72f + retract), c.y - baseR * (0.72f + retract)), ember = true)
                    drawDiagonalChain(from = Offset(size.width, 0f), to = Offset(c.x + baseR * (0.72f + retract), c.y - baseR * (0.72f + retract)), ember = true)
                    drawDiagonalChain(from = Offset(0f, size.height), to = Offset(c.x - baseR * (0.72f + retract), c.y + baseR * (0.72f + retract)), ember = true)
                    drawDiagonalChain(from = Offset(size.width, size.height), to = Offset(c.x + baseR * (0.72f + retract), c.y + baseR * (0.72f + retract)), ember = true)

                    // Cyan -> Amber energy breath arc sweeping right toward edge dock.
                    val arcEnd = Offset(size.width * (0.58f + 0.42f * p), c.y + size.height * 0.05f)
                    val arcPath = Path().apply {
                        moveTo(c.x + 12.dp.toPx(), c.y - 22.dp.toPx())
                        quadraticTo(c.x + 70.dp.toPx(), c.y - 78.dp.toPx() * (1f - p * 0.3f), arcEnd.x, arcEnd.y)
                    }
                    drawPath(
                        path = arcPath,
                        brush = Brush.linearGradient(
                            colors = listOf(AstralCyan, MoltenAmber),
                            start = c,
                            end = arcEnd,
                        ),
                        style = Stroke(width = (6.dp * (1f - 0.3f * p)).toPx(), cap = StrokeCap.Round),
                        alpha = 0.9f,
                    )
                    // Spark particles bursting outward.
                    for (i in 0 until 14) {
                        val ang = (i * 25.7 + 12.0) * PI / 180.0
                        val r = baseR * (0.55f + 0.52f * p)
                        val pt = Offset(c.x + (r * cos(ang)).toFloat(), c.y + (r * sin(ang)).toFloat())
                        drawCircle(
                            color = if (i % 2 == 0) MoltenAmber else AstralCyan,
                            radius = (2.8.dp * (1f - 0.35f * p)).toPx(),
                            center = pt,
                            alpha = (1f - 0.4f * p).coerceIn(0f, 1f),
                        )
                    }
                }

                DragoHeroMode.ACTIVE -> {
                    // Concentric glowing Astral Cyan rings (matches 105800224_1798251683798876.png).
                    drawCircle(
                        color = accentColor.copy(alpha = 0.16f),
                        radius = baseR * 1.18f * pulseRing,
                        center = c,
                        style = Stroke(width = 1.4.dp.toPx()),
                    )
                    drawCircle(
                        color = accentColor.copy(alpha = 0.65f),
                        radius = baseR * 0.96f,
                        center = c,
                        style = Stroke(width = 2.6.dp.toPx()),
                    )
                    drawCircle(
                        color = accentColor.copy(alpha = 0.35f),
                        radius = baseR * 0.80f,
                        center = c,
                        style = Stroke(width = 1.5.dp.toPx()),
                    )
                    // 4 broken ember-tipped chains tucked in the 4 corners.
                    val inset = 22.dp.toPx()
                    val stub = 42.dp.toPx()
                    drawDiagonalChain(from = Offset(inset, inset), to = Offset(inset + stub, inset + stub), ember = true)
                    drawDiagonalChain(from = Offset(size.width - inset, inset), to = Offset(size.width - inset - stub, inset + stub), ember = true)
                    drawDiagonalChain(from = Offset(inset, size.height - inset), to = Offset(inset + stub, size.height - inset - stub), ember = true)
                    drawDiagonalChain(from = Offset(size.width - inset, size.height - inset), to = Offset(size.width - inset - stub, size.height - inset - stub), ember = true)
                }
            }
        }

        // Crisp dragon vector centered inside the rune/ring stage.
        val dragonRes = when (mode) {
            DragoHeroMode.IDLE -> R.drawable.ic_drago_resting
            DragoHeroMode.AWAKENING, DragoHeroMode.ACTIVE -> R.drawable.ic_drago_active
        }
        val dragonScale = when (mode) {
            DragoHeroMode.IDLE -> breatheScale
            DragoHeroMode.AWAKENING -> 0.95f + 0.14f * awakeningProgress
            DragoHeroMode.ACTIVE -> breatheScale
        }
        Image(
            painter = painterResource(dragonRes),
            contentDescription = when (mode) {
                DragoHeroMode.IDLE -> "Tap Drago to start hands-free voice listening"
                DragoHeroMode.AWAKENING -> "Drago awakening"
                DragoHeroMode.ACTIVE -> "Drago active — tap to pause or stop listening"
            },
            modifier = Modifier
                .size(if (mode == DragoHeroMode.IDLE) 196.dp else 212.dp)
                .graphicsLayer {
                    scaleX = dragonScale
                    scaleY = dragonScale
                },
        )
    }
}

private fun DrawScope.drawDiagonalChain(
    from: Offset,
    to: Offset,
    ember: Boolean,
) {
    val dx = to.x - from.x
    val dy = to.y - from.y
    val links = 4
    for (i in 0 until links) {
        val t0 = i.toFloat() / links
        val t1 = (i + 0.8f) / links
        val p0 = Offset(from.x + dx * t0, from.y + dy * t0)
        val p1 = Offset(from.x + dx * t1, from.y + dy * t1)
        val angle = kotlin.math.atan2(dy, dx) * (180.0 / PI)
        val mid = Offset((p0.x + p1.x) / 2f, (p0.y + p1.y) / 2f)
        val linkLen = kotlin.math.hypot(p1.x - p0.x, p1.y - p0.y).coerceAtLeast(10f)
        rotate(degrees = angle.toFloat(), pivot = mid) {
            drawRoundRect(
                color = Color(0xFF10131B),
                topLeft = Offset(mid.x - linkLen / 2f, mid.y - 4.5.dp.toPx()),
                size = Size(linkLen, 9.dp.toPx()),
                cornerRadius = CornerRadius(5.dp.toPx(), 5.dp.toPx()),
            )
            drawRoundRect(
                color = if (ember && i == links - 1) MoltenAmber else Color(0xFF475569),
                topLeft = Offset(mid.x - linkLen / 2f, mid.y - 4.5.dp.toPx()),
                size = Size(linkLen, 9.dp.toPx()),
                cornerRadius = CornerRadius(5.dp.toPx(), 5.dp.toPx()),
                style = Stroke(width = 1.6.dp.toPx()),
            )
        }
    }
    if (ember) {
        drawCircle(color = MoltenAmber.copy(alpha = 0.45f), radius = 10.dp.toPx(), center = to)
        drawCircle(color = MoltenAmber, radius = 3.2.dp.toPx(), center = to)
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

fun dragoStatusColorFor(label: String): Color = when {
    label.equals("Listening", true) || label.equals("Awakening", true) -> AstralCyan
    label.equals("Thinking", true) -> AmethystThink
    label.equals("Acting", true) || label.equals("Ready", true) -> EmeraldAct
    label.equals("Paused", true) || label.equals("Confirm", true) -> MoltenAmber
    label.equals("Stopped", true) || label.equals("Error", true) -> Color(0xFFEF4444)
    else -> ObsidianVoid
}
