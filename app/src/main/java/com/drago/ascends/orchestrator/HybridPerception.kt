package com.drago.ascends.orchestrator

import android.util.Log
import com.drago.ascends.core.model.ScreenObservation
import com.drago.ascends.perception.MlKitSomDetector
import com.drago.ascends.perception.TreeRichnessScorer
import com.drago.ascends.safety.SafetyGateEngine
import com.drago.ascends.service.MobileUseAccessibilityService
import com.drago.ascends.service.ScreenCaptureService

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
        val combined = pruned.copy(
            isContentSecureOrHidden = isSecure,
            perceptionLevel = level,
        )

        return CapturedPerception(
            observation = combined,
            isCaptureSecureOrHidden = isSecure,
        )
    }

    override suspend fun enrichWithSom(
        captured: CapturedPerception,
        visionModeEnabled: Boolean,
        sparseNodeThreshold: Int,
    ): CapturedPerception {
        val obs = captured.observation
        val useOcr = obs.perceptionLevel == TreeRichnessScorer.LEVEL_1_VISUAL_SOM
        if ((!visionModeEnabled && !useOcr) || captured.isCaptureSecureOrHidden ||
            !SafetyGateEngine.canShareScreen(obs)
        ) return captured

        val window = MobileUseAccessibilityService.instance?.foregroundWindow ?: return captured
        val frame = ScreenCaptureService.state.value.frameFor(window, obs.packageName) ?: return captured
        // OCR may suspend. Attach only the exact JPEG whose marks we computed, and only while
        // its window and capture session are still current.
        val marks = if (useOcr) MlKitSomDetector.detectMarks(frame.jpegBytes) else emptyList()
        val current = ScreenCaptureService.state.value
        if (current.isContentSecureOrHidden || MobileUseAccessibilityService.instance?.foregroundWindow !== window) {
            return captured.copy(
                observation = obs.copy(isContentSecureOrHidden = true),
                isCaptureSecureOrHidden = true,
            )
        }
        if (current.frameFor(window, obs.packageName) !== frame) return captured
        Log.d(TAG, "level=${obs.perceptionLevel} somMarks=${marks.size}")
        return captured.copy(
            observation = obs.copy(
                somMarks = marks,
                screenshot = frame.toEncodedScreenshotMeta(includeBase64 = true),
            ),
            imageAttached = true,
            imageSizeBytes = frame.sizeBytes,
        )
    }

    companion object {
        private const val TAG = "MobileUse"
    }
}
