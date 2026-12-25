package com.skydive.mobileuse.core.model

import kotlinx.serialization.Serializable

/**
 * Lightweight, serializable snapshot of the current device screen sent to an AgentBrain.
 * Never retains uncompressed Bitmap instances to respect the 3.00 GB RSS ceiling.
 */
@Serializable
data class ScreenObservation(
    val timestampMs: Long,
    val packageName: String? = null,
    val activityName: String? = null,
    val screenWidthPx: Int = 0,
    val screenHeightPx: Int = 0,
    val densityDpi: Int = 0,
    val keyboardVisible: Boolean = false,
    val isContentSecureOrHidden: Boolean = false,
    val nodes: List<UiNodeSnapshot> = emptyList(),
    val screenshot: EncodedScreenshotMeta? = null,
    val somMarks: List<SomMark> = emptyList(),
    val perceptionLevel: Int = 0,
)

@Serializable
data class SomMark(
    val id: Int,
    val text: String,
    val boundsLeft: Int,
    val boundsTop: Int,
    val boundsRight: Int,
    val boundsBottom: Int,
) {
    val centerX: Float get() = (boundsLeft + boundsRight) / 2f
    val centerY: Float get() = (boundsTop + boundsBottom) / 2f
}

@Serializable
data class UiNodeSnapshot(
    val id: Int,
    val className: String? = null,
    val text: String? = null,
    val contentDescription: String? = null,
    val viewIdResourceName: String? = null,
    val boundsLeft: Int = 0,
    val boundsTop: Int = 0,
    val boundsRight: Int = 0,
    val boundsBottom: Int = 0,
    val isClickable: Boolean = false,
    val isEditable: Boolean = false,
    val isScrollable: Boolean = false,
    val isFocused: Boolean = false,
    val isEnabled: Boolean = true,
    val isPassword: Boolean = false,
    val isCheckable: Boolean = false,
)

@Serializable
data class EncodedScreenshotMeta(
    val widthPx: Int,
    val heightPx: Int,
    val shortEdgePx: Int,
    val mimeType: String = "image/jpeg",
    val base64Payload: String? = null,
)
