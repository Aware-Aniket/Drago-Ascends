package com.skydive.mobileuse.ui.theme

import androidx.compose.ui.graphics.Color

// Drago Design System — Locked Dark Palette
val ObsidianVoid = Color(0xFF080A0F)
val GlassSurface = Color(0xFF10131B)
val GlassElevated = Color(0xFF151A25)
val HairlineRim = Color(0xFF252B3B)
val MoltenAmber = Color(0xFFF59E0B)
val MoltenAmberBright = Color(0xFFFBBF24)
val AstralCyan = Color(0xFF22D3EE)
val EmeraldAct = Color(0xFF34D399)
val AmethystThink = Color(0xFFA78BFA)
val CrimsonStop = Color(0xFFEF4444)
val CrimsonSoft = Color(0xFFF87171)

val DragoTextPrimary = Color(0xFFF8FAFC)
val DragoTextSecondary = Color(0xFF94A3B8)
val DragoTextMuted = Color(0xFF64748B)

// Semantic status containers matching the obsidian palette
val StatusOkContainerDark = Color(0xFF0E2A24)
val StatusOkOnContainerDark = Color(0xFF6EE7B7)
val StatusOkDotDark = EmeraldAct

val StatusWarnContainerDark = Color(0xFF2B1F0B)
val StatusWarnOnContainerDark = Color(0xFFFCD34D)
val StatusWarnDotDark = MoltenAmber

val StatusErrorContainerDark = Color(0xFF2E1215)
val StatusErrorOnContainerDark = Color(0xFFFCA5A5)
val StatusErrorDotDark = CrimsonStop

// Keep light-name aliases pointed to dark tokens so legacy cards stay cohesive.
val StatusOkContainerLight = StatusOkContainerDark
val StatusOkOnContainerLight = StatusOkOnContainerDark
val StatusOkDotLight = StatusOkDotDark
val StatusWarnContainerLight = StatusWarnContainerDark
val StatusWarnOnContainerLight = StatusWarnOnContainerDark
val StatusWarnDotLight = StatusWarnDotDark
val StatusErrorContainerLight = StatusErrorContainerDark
val StatusErrorOnContainerLight = StatusErrorOnContainerDark
val StatusErrorDotLight = StatusErrorDotDark
