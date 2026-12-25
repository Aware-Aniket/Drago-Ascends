package com.skydive.mobileuse.perception

import com.skydive.mobileuse.core.model.ScreenObservation
import com.skydive.mobileuse.core.model.UiNodeSnapshot

/**
 * Pure-Kotlin perception escalation scorer (zero Android imports, JVM unit-testable).
 *
 * Level 0 ([LEVEL_0_TREE_ONLY]): >= 4 enabled, labeled interactive nodes -> tree-only fast path
 * (0 visual tokens, 0 OCR overhead).
 * Level 1 ([LEVEL_1_VISUAL_SOM]): sparse tree, WebView, Canvas, or unlabeled UI -> attach 540 px
 * JPEG and run on-device ML Kit OCR to emit numbered Set-of-Mark targets `[1..N]`.
 */
object TreeRichnessScorer {

    const val LEVEL_0_TREE_ONLY = 0
    const val LEVEL_1_VISUAL_SOM = 1
    const val DEFAULT_RICH_CLICKABLE_MIN = 4

    fun isLabeledClickable(node: UiNodeSnapshot): Boolean {
        if (!node.isEnabled) return false
        val isInteractive = node.isClickable || node.isEditable || node.isCheckable
        if (!isInteractive) return false
        val hasText = !node.text.isNullOrBlank()
        val hasDesc = !node.contentDescription.isNullOrBlank()
        val hasViewId = !node.viewIdResourceName?.substringAfterLast('/').isNullOrBlank()
        return hasText || hasDesc || hasViewId
    }

    fun countLabeledClickableNodes(obs: ScreenObservation): Int =
        obs.nodes.count(::isLabeledClickable)

    private val OPAQUE_SURFACE_SUFFIXES = listOf(
        "WebView",
        "SurfaceView",
        "GLSurfaceView",
        "FlutterView",
    )

    fun hasOpaqueCanvasNode(obs: ScreenObservation): Boolean =
        obs.nodes.any { node ->
            val simpleName = node.className?.substringAfterLast('.')?.trim().orEmpty()
            simpleName.isNotEmpty() && OPAQUE_SURFACE_SUFFIXES.any { suffix ->
                simpleName.endsWith(suffix, ignoreCase = true)
            }
        }

    fun treeRichnessScore(
        obs: ScreenObservation,
        richClickableThreshold: Int = DEFAULT_RICH_CLICKABLE_MIN,
    ): Int {
        if (hasOpaqueCanvasNode(obs)) {
            return LEVEL_1_VISUAL_SOM
        }
        val threshold = richClickableThreshold.coerceAtLeast(1)
        return if (countLabeledClickableNodes(obs) >= threshold) {
            LEVEL_0_TREE_ONLY
        } else {
            LEVEL_1_VISUAL_SOM
        }
    }
}
