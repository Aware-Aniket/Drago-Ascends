package com.skydive.mobileuse.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Actions that an [com.skydive.mobileuse.brain.AgentBrain] can propose against the device UI.
 * Every proposed action must pass through the SafetyGateEngine before execution (Phase 4+).
 */
@Serializable
sealed interface AgentAction {

    @Serializable
    @SerialName("tap_node")
    data class TapNode(
        val nodeId: Int,
        val label: String? = null,
    ) : AgentAction

    @Serializable
    @SerialName("tap_xy")
    data class TapXY(
        val x: Float,
        val y: Float,
        val normalized: Boolean = false,
    ) : AgentAction

    @Serializable
    @SerialName("tap_som")
    data class TapSom(
        val markId: Int,
        val label: String? = null,
    ) : AgentAction

    @Serializable
    @SerialName("type_text")
    data class TypeText(
        val text: String,
        val nodeId: Int? = null,
        val clearExisting: Boolean = false,
        val submit: Boolean = false,
    ) : AgentAction

    @Serializable
    @SerialName("swipe")
    data class Swipe(
        val startX: Float,
        val startY: Float,
        val endX: Float,
        val endY: Float,
        val durationMs: Long = 300L,
        val normalized: Boolean = false,
    ) : AgentAction

    @Serializable
    @SerialName("scroll")
    data class Scroll(
        val direction: ScrollDirection,
        val nodeId: Int? = null,
        val amount: Float = 0.7f,
    ) : AgentAction

    @Serializable
    @SerialName("global_action")
    data class GlobalAction(
        val actionType: GlobalActionType,
    ) : AgentAction

    @Serializable
    @SerialName("open_app")
    data class OpenApp(
        val appName: String,
    ) : AgentAction

    @Serializable
    @SerialName("annotate_screen")
    data class AnnotateScreen(
        val annotations: List<ScreenAnnotation>,
        val durationMs: Long = 1500L,
    ) : AgentAction

    @Serializable
    @SerialName("wait")
    data class Wait(
        val durationMs: Long,
    ) : AgentAction

    @Serializable
    @SerialName("done")
    data class Done(
        val summary: String,
        val success: Boolean = true,
    ) : AgentAction
}

@Serializable
enum class ScrollDirection {
    @SerialName("up")
    UP,

    @SerialName("down")
    DOWN,

    @SerialName("left")
    LEFT,

    @SerialName("right")
    RIGHT,
}

@Serializable
enum class GlobalActionType {
    @SerialName("back")
    BACK,

    @SerialName("home")
    HOME,

    @SerialName("recents")
    RECENTS,

    @SerialName("notifications")
    NOTIFICATIONS,

    @SerialName("quick_settings")
    QUICK_SETTINGS,
}

@Serializable
enum class AnnotationShape {
    @SerialName("box")
    BOX,

    @SerialName("circle")
    CIRCLE,

    @SerialName("arrow")
    ARROW,

    @SerialName("highlight")
    HIGHLIGHT,
}

@Serializable
data class ScreenAnnotation(
    val shape: AnnotationShape,
    val startX: Float,
    val startY: Float,
    val endX: Float = startX,
    val endY: Float = startY,
    val label: String? = null,
    val colorHex: String? = null,
)
