package com.skydive.mobileuse.overlay

/**
 * High-level runtime visual state rendered inside the floating ControlPillView.
 * Uses pure ARGB integer constants so models remain 100% JVM unit-testable.
 */
enum class OverlayVisualState(
    val shortLabel: String,
    val colorArgb: Int,
) {
    IDLE("IDLE", 0xFF94A3B8.toInt()),
    LISTENING("LISTEN", 0xFF38BDF8.toInt()),
    THINKING("THINK", 0xFFA78BFA.toInt()),
    ACTING("ACT", 0xFF4ADE80.toInt()),
    PAUSED("PAUSED", 0xFFFBBF24.toInt()),
    STOPPED("STOP", 0xFFF87171.toInt()),
}

enum class CaptionPosition {
    TOP,
    BOTTOM,
}

data class PillOffset(
    val x: Int,
    val y: Int,
)

data class SafeInsetsPx(
    val left: Int = 0,
    val top: Int = 0,
    val right: Int = 0,
    val bottom: Int = 0,
)

data class ArrowHeadPoints(
    val leftX: Float,
    val leftY: Float,
    val rightX: Float,
    val rightY: Float,
)

enum class DockEdge {
    LEFT,
    RIGHT,
}

enum class PillDockMode {
    COLLAPSED,
    EXPANDED,
}

enum class HandleReleaseAction {
    STAY_DOCKED,
    EXPAND,
    SWITCH_EDGE,
}

data class OverlaySnapshotState(
    val isAttached: Boolean = false,
    val visualState: OverlayVisualState = OverlayVisualState.IDLE,
    val dockEdge: DockEdge = DockEdge.RIGHT,
    val dockMode: PillDockMode = PillDockMode.COLLAPSED,
    val micMuted: Boolean = false,
    val micTapCount: Int = 0,
    val stopCount: Int = 0,
    val textCommandCount: Int = 0,
    val activeAnnotationCount: Int = 0,
    val captionVisible: Boolean = false,
    val lastEvent: String = "Overlays detached",
)
