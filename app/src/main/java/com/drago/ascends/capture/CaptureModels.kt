package com.drago.ascends.capture

import android.util.Base64
import com.drago.ascends.core.model.EncodedScreenshotMeta

enum class CaptureServiceState(val label: String) {
    STOPPED("Stopped"),
    STARTING("Starting"),
    ACTIVE("Active"),
    PAUSED_SECURE("Paused (Secure)"),
    ERROR("Error"),
}

enum class FrameEmitReason {
    FIRST_FRAME,
    TRANSITION,
    KEYFRAME,
    FORCED_AFTER_RESUME,
    SKIP_SECURE_HIDDEN,
    SKIP_BLACK_FRAME,
    SKIP_RATE_LIMITED,
    SKIP_UNCHANGED,
}

data class NormalizedRect(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
) {
    fun containsNormalized(x: Float, y: Float): Boolean =
        x >= left && x <= right && y >= top && y <= bottom
}

enum class VisualSettleOutcome {
    SETTLED,
    POST_ACTION_NO_OP,
}

data class VisualSettleResult(
    val outcome: VisualSettleOutcome,
    val elapsedMs: Long,
    val reason: String,
)

data class SampledFrameSignature(
    val timestampMs: Long,
    val dHash64: Long,
    val roiLuma: IntArray? = null,
    val isBlackFrame: Boolean = false,
)

data class ScaledSize(
    val widthPx: Int,
    val heightPx: Int,
    val densityDpi: Int,
) {
    val shortEdgePx: Int get() = minOf(widthPx, heightPx)
}

data class FrameDiffDecision(
    val shouldEmit: Boolean,
    val reason: FrameEmitReason,
    val diffScore: Float,
)

/** A new instance on every window transition, including returns to the same activity. */
class CaptureWindow(val packageName: String, val activityName: String, val openedAtMs: Long)

/** Single encoded JPEG frame snapshot (no Bitmap reference retained). */
class CapturedFrame(
    val sequence: Long,
    val timestampMs: Long,
    val widthPx: Int,
    val heightPx: Int,
    val shortEdgePx: Int,
    val jpegBytes: ByteArray,
    val diffScore: Float,
    val reason: FrameEmitReason,
    val window: CaptureWindow? = null,
) {
    val sizeBytes: Int get() = jpegBytes.size

    fun toEncodedScreenshotMeta(includeBase64: Boolean = false): EncodedScreenshotMeta =
        EncodedScreenshotMeta(
            widthPx = widthPx,
            heightPx = heightPx,
            shortEdgePx = shortEdgePx,
            mimeType = "image/jpeg",
            base64Payload = if (includeBase64) {
                Base64.encodeToString(jpegBytes, Base64.NO_WRAP)
            } else {
                null
            },
        )
}

data class ScreenCaptureState(
    val serviceState: CaptureServiceState = CaptureServiceState.STOPPED,
    val targetWidthPx: Int = 0,
    val targetHeightPx: Int = 0,
    val targetDensityDpi: Int = 0,
    val isContentSecureOrHidden: Boolean = false,
    val pausedByBlackFrame: Boolean = false,
    val totalFramesAcquired: Long = 0L,
    val framesEmitted: Long = 0L,
    val framesSkippedRate: Long = 0L,
    val framesSkippedUnchanged: Long = 0L,
    val framesSkippedSecure: Long = 0L,
    val framesSkippedBlack: Long = 0L,
    val lastDiffScore: Float = 0f,
    val lastEmitReason: FrameEmitReason? = null,
    val lastJpegSizeBytes: Int = 0,
    val lastEmitTimestampMs: Long = 0L,
    val lastFrame: CapturedFrame? = null,
    val statusMessage: String = "Idle",
    val errorMessage: String? = null,
) {
    val shareableFrame: CapturedFrame?
        get() = lastFrame?.takeIf {
            serviceState == CaptureServiceState.ACTIVE && !isContentSecureOrHidden && !pausedByBlackFrame
        }

    /** Never carry a cached JPEG across a window switch or allow it to outlive screen sharing. */
    fun frameFor(window: CaptureWindow?, packageName: String?): CapturedFrame? =
        shareableFrame?.takeIf { window != null && it.window === window && window.packageName == packageName }
}
