package com.skydive.mobileuse.orchestrator

import com.skydive.mobileuse.core.model.ScreenObservation
import com.skydive.mobileuse.service.MobileUseAccessibilityService
import com.skydive.mobileuse.service.ScreenCaptureService

/**
 * Combines live pruned accessibility trees (Phase 1) with the single latest encoded 540 px JPEG
 * from [ScreenCaptureService] (Phase 3), respecting FLAG_SECURE and sparse-tree gating.
 */
class HybridPerceptionProvider : PerceptionProvider {

    override fun capture(
        visionModeEnabled: Boolean,
        sparseNodeThreshold: Int,
    ): CapturedPerception {
        val pruned = MobileUseAccessibilityService.instance
            ?.capturePrunedTree(logOutput = false)
            ?.observation
            ?: ScreenObservation(
                timestampMs = System.currentTimeMillis(),
                packageName = "unknown",
                nodes = emptyList(),
            )

        val captureState = ScreenCaptureService.state.value
        val isSecure = captureState.isContentSecureOrHidden || pruned.isContentSecureOrHidden
        val latestFrame = captureState.lastFrame
        val shouldAttachImage = !isSecure &&
            latestFrame != null &&
            (visionModeEnabled || pruned.nodes.size < sparseNodeThreshold)

        val screenshotMeta = if (shouldAttachImage) {
            latestFrame.toEncodedScreenshotMeta(includeBase64 = true)
        } else {
            null
        }

        val combined = pruned.copy(
            isContentSecureOrHidden = isSecure,
            screenshot = screenshotMeta,
        )

        return CapturedPerception(
            observation = combined,
            isCaptureSecureOrHidden = isSecure,
            imageAttached = shouldAttachImage,
            imageSizeBytes = if (shouldAttachImage) latestFrame.sizeBytes else 0,
        )
    }
}
