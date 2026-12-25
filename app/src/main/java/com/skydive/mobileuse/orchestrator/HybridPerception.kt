package com.skydive.mobileuse.orchestrator

import android.util.Log
import com.skydive.mobileuse.core.model.ScreenObservation
import com.skydive.mobileuse.perception.MlKitSomDetector
import com.skydive.mobileuse.perception.TreeRichnessScorer
import com.skydive.mobileuse.service.MobileUseAccessibilityService
import com.skydive.mobileuse.service.ScreenCaptureService

/**
 * Combines live pruned accessibility trees (Phase 1) with the single latest encoded 540 px JPEG
 * from [ScreenCaptureService] (Phase 3), escalating sparse/WebView/Canvas screens to Level 1
 * with on-device ML Kit OCR Set-of-Mark (`tap_som`) while respecting FLAG_SECURE.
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
        val level = TreeRichnessScorer.treeRichnessScore(pruned, sparseNodeThreshold)
        val latestFrame = captureState.lastFrame
        val shouldAttachImage = !isSecure &&
            latestFrame != null &&
            (visionModeEnabled || level == TreeRichnessScorer.LEVEL_1_VISUAL_SOM)

        val screenshotMeta = if (shouldAttachImage) {
            latestFrame.toEncodedScreenshotMeta(includeBase64 = true)
        } else {
            null
        }

        val combined = pruned.copy(
            isContentSecureOrHidden = isSecure,
            screenshot = screenshotMeta,
            perceptionLevel = level,
        )

        return CapturedPerception(
            observation = combined,
            isCaptureSecureOrHidden = isSecure,
            imageAttached = shouldAttachImage,
            imageSizeBytes = if (shouldAttachImage) latestFrame.sizeBytes else 0,
        )
    }

    override suspend fun enrichWithSom(
        captured: CapturedPerception,
        visionModeEnabled: Boolean,
        sparseNodeThreshold: Int,
    ): CapturedPerception {
        val obs = captured.observation
        val level = TreeRichnessScorer.treeRichnessScore(obs, sparseNodeThreshold)
        val labeledInteractive = TreeRichnessScorer.countLabeledClickableNodes(obs)
        val pkg = obs.packageName ?: "unknown"
        if (captured.isCaptureSecureOrHidden || level != TreeRichnessScorer.LEVEL_1_VISUAL_SOM) {
            Log.d(TAG, "level=$level labeledInteractive=$labeledInteractive somMarks=0 pkg=$pkg")
            return captured
        }
        val latestFrame = ScreenCaptureService.state.value.lastFrame
        if (latestFrame == null) {
            Log.d(TAG, "level=$level labeledInteractive=$labeledInteractive somMarks=0 pkg=$pkg")
            return captured
        }
        val marks = MlKitSomDetector.detectMarks(latestFrame.jpegBytes)
        Log.d(TAG, "level=$level labeledInteractive=$labeledInteractive somMarks=${marks.size} pkg=$pkg")
        return captured.copy(
            observation = obs.copy(
                somMarks = marks,
                perceptionLevel = level,
            ),
        )
    }

    companion object {
        private const val TAG = "MobileUse"
    }
}
