package com.skydive.mobileuse.accessibility

import com.skydive.mobileuse.core.model.ScreenObservation
import com.skydive.mobileuse.core.model.UiNodeSnapshot

/**
 * Pure-Kotlin immutable representation of a node read from AccessibilityNodeInfo.
 * Keeps [UiTreePruner] 100% JVM unit-testable without Robolectric or framework mocks.
 */
data class RawUiNode(
    val className: String? = null,
    val text: String? = null,
    val contentDescription: String? = null,
    val viewIdResourceName: String? = null,
    val packageName: String? = null,
    val boundsLeft: Int = 0,
    val boundsTop: Int = 0,
    val boundsRight: Int = 0,
    val boundsBottom: Int = 0,
    val isVisibleToUser: Boolean = true,
    val isClickable: Boolean = false,
    val isLongClickable: Boolean = false,
    val isEditable: Boolean = false,
    val isScrollable: Boolean = false,
    val isFocusable: Boolean = false,
    val isFocused: Boolean = false,
    val isEnabled: Boolean = true,
    val isPassword: Boolean = false,
    val isCheckable: Boolean = false,
    val children: List<RawUiNode> = emptyList(),
)

/**
 * Lightweight target metadata retained for the most recent observation capture only.
 * Never retains AccessibilityNodeInfo references across captures.
 */
data class CapturedNodeTarget(
    val id: Int,
    val pixelBounds: PixelBounds,
    val normalizedBounds: PixelBounds,
    val viewIdResourceName: String?,
    val className: String?,
    val text: String?,
    val isPassword: Boolean,
)

data class PrunedTreeResult(
    val observation: ScreenObservation,
    val targets: Map<Int, CapturedNodeTarget>,
    val visitedCount: Int,
    val candidateCount: Int,
    val truncated: Boolean,
)

/**
 * Prunes raw accessibility trees into a compact, bounded [ScreenObservation] (max 60 nodes)
 * with 0..1000 normalized coordinates, priority ranking, and strict password redaction.
 */
class UiTreePruner(
    private val maxNodes: Int = MAX_NODES,
    private val maxDepth: Int = MAX_DEPTH,
    private val maxVisitedNodes: Int = MAX_VISITED_NODES,
    private val maxLabelLength: Int = MAX_LABEL_LENGTH,
) {

    private data class Candidate(
        val traversalIndex: Int,
        val priorityTier: Int,
        val pixelBounds: PixelBounds,
        val normalizedBounds: PixelBounds,
        val className: String?,
        val text: String?,
        val contentDescription: String?,
        val viewIdResourceName: String?,
        val isClickable: Boolean,
        val isEditable: Boolean,
        val isScrollable: Boolean,
        val isFocused: Boolean,
        val isEnabled: Boolean,
        val isPassword: Boolean,
        val isCheckable: Boolean,
    )

    fun prune(
        root: RawUiNode?,
        screenWidthPx: Int,
        screenHeightPx: Int,
        densityDpi: Int,
        keyboardVisible: Boolean,
        packageName: String? = null,
        activityName: String? = null,
        isContentSecureOrHidden: Boolean = false,
        timestampMs: Long = System.currentTimeMillis(),
    ): PrunedTreeResult {
        val resolvedPackage = packageName ?: root?.packageName
        if (root == null) {
            return PrunedTreeResult(
                observation = ScreenObservation(
                    timestampMs = timestampMs,
                    packageName = resolvedPackage,
                    activityName = activityName,
                    screenWidthPx = screenWidthPx,
                    screenHeightPx = screenHeightPx,
                    densityDpi = densityDpi,
                    keyboardVisible = keyboardVisible,
                    isContentSecureOrHidden = isContentSecureOrHidden,
                    nodes = emptyList(),
                ),
                targets = emptyMap(),
                visitedCount = 0,
                candidateCount = 0,
                truncated = false,
            )
        }

        val candidates = mutableListOf<Candidate>()
        var visitedCount = 0
        var truncated = false

        fun visit(node: RawUiNode, depth: Int) {
            if (visitedCount >= maxVisitedNodes) {
                truncated = true
                return
            }
            if (depth > maxDepth) {
                truncated = true
                return
            }
            visitedCount += 1

            // Skip invisible subtrees, except always inspect children of depth-0 root.
            if (!node.isVisibleToUser && depth > 0) {
                return
            }

            if (node.isVisibleToUser) {
                val clipped = CoordinateMapper.clipToScreen(
                    left = node.boundsLeft,
                    top = node.boundsTop,
                    right = node.boundsRight,
                    bottom = node.boundsBottom,
                    screenWidthPx = screenWidthPx,
                    screenHeightPx = screenHeightPx,
                )
                if (!clipped.isEmpty) {
                    val sanitizedText = sanitizeText(node)
                    val sanitizedDesc = sanitizeContentDescription(node)
                    val isInteractive = node.isClickable ||
                        node.isLongClickable ||
                        node.isEditable ||
                        node.isScrollable ||
                        node.isCheckable ||
                        node.isFocused
                    val hasMeaningfulLabel = !sanitizedText.isNullOrBlank() ||
                        !sanitizedDesc.isNullOrBlank() ||
                        node.isPassword

                    if (isInteractive || hasMeaningfulLabel) {
                        val normalized = CoordinateMapper.normalizeBounds(
                            left = clipped.left,
                            top = clipped.top,
                            right = clipped.right,
                            bottom = clipped.bottom,
                            screenWidthPx = screenWidthPx,
                            screenHeightPx = screenHeightPx,
                        )
                        candidates += Candidate(
                            traversalIndex = candidates.size,
                            priorityTier = computePriorityTier(node),
                            pixelBounds = clipped,
                            normalizedBounds = normalized,
                            className = node.className,
                            text = sanitizedText,
                            contentDescription = sanitizedDesc,
                            viewIdResourceName = node.viewIdResourceName,
                            isClickable = node.isClickable || node.isLongClickable,
                            isEditable = node.isEditable,
                            isScrollable = node.isScrollable,
                            isFocused = node.isFocused,
                            isEnabled = node.isEnabled,
                            isPassword = node.isPassword,
                            isCheckable = node.isCheckable,
                        )
                    }
                }
            }

            for (child in node.children) {
                if (visitedCount >= maxVisitedNodes) {
                    truncated = true
                    break
                }
                visit(child, depth + 1)
            }
        }

        visit(root, depth = 0)

        val selected = if (candidates.size > maxNodes) {
            truncated = true
            candidates
                .sortedWith(compareBy<Candidate>({ it.priorityTier }, { it.traversalIndex }))
                .take(maxNodes)
        } else {
            candidates
        }

        val ordered = selected.sortedWith(
            compareBy<Candidate>(
                { it.normalizedBounds.top },
                { it.normalizedBounds.left },
                { it.traversalIndex },
            ),
        )

        val snapshots = ArrayList<UiNodeSnapshot>(ordered.size)
        val targets = LinkedHashMap<Int, CapturedNodeTarget>(ordered.size)

        ordered.forEachIndexed { index, candidate ->
            snapshots += UiNodeSnapshot(
                id = index,
                className = candidate.className,
                text = candidate.text,
                contentDescription = candidate.contentDescription,
                viewIdResourceName = candidate.viewIdResourceName,
                boundsLeft = candidate.normalizedBounds.left,
                boundsTop = candidate.normalizedBounds.top,
                boundsRight = candidate.normalizedBounds.right,
                boundsBottom = candidate.normalizedBounds.bottom,
                isClickable = candidate.isClickable,
                isEditable = candidate.isEditable,
                isScrollable = candidate.isScrollable,
                isFocused = candidate.isFocused,
                isEnabled = candidate.isEnabled,
                isPassword = candidate.isPassword,
                isCheckable = candidate.isCheckable,
            )
            targets[index] = CapturedNodeTarget(
                id = index,
                pixelBounds = candidate.pixelBounds,
                normalizedBounds = candidate.normalizedBounds,
                viewIdResourceName = candidate.viewIdResourceName,
                className = candidate.className,
                text = candidate.text,
                isPassword = candidate.isPassword,
            )
        }

        return PrunedTreeResult(
            observation = ScreenObservation(
                timestampMs = timestampMs,
                packageName = resolvedPackage,
                activityName = activityName,
                screenWidthPx = screenWidthPx,
                screenHeightPx = screenHeightPx,
                densityDpi = densityDpi,
                keyboardVisible = keyboardVisible,
                isContentSecureOrHidden = isContentSecureOrHidden,
                nodes = snapshots,
            ),
            targets = targets,
            visitedCount = visitedCount,
            candidateCount = candidates.size,
            truncated = truncated,
        )
    }

    private fun computePriorityTier(node: RawUiNode): Int = when {
        node.isEditable || node.isFocused || node.isPassword -> 0
        node.isClickable || node.isLongClickable || node.isCheckable -> 1
        node.isScrollable -> 2
        else -> 3
    }

    private fun sanitizeText(node: RawUiNode): String? {
        if (node.isPassword) return REDACTED_PASSWORD
        val raw = node.text?.trim()
        if (raw.isNullOrEmpty()) return null
        return truncateLabel(raw)
    }

    private fun sanitizeContentDescription(node: RawUiNode): String? {
        val rawDesc = node.contentDescription?.trim()
        if (rawDesc.isNullOrEmpty()) return null
        // On password nodes, redact contentDescription ONLY if it matches the raw password text,
        // preserving descriptive accessibility labels like "PIN" or "Password".
        if (node.isPassword) {
            val rawText = node.text?.trim()
            if (!rawText.isNullOrEmpty() && rawDesc.equals(rawText, ignoreCase = false)) {
                return REDACTED_PASSWORD
            }
        }
        return truncateLabel(rawDesc)
    }

    private fun truncateLabel(value: String): String {
        if (value == REDACTED_PASSWORD || value.length <= maxLabelLength) return value
        return value.take(maxLabelLength - 1) + "…"
    }

    companion object {
        const val MAX_NODES = 60
        const val MAX_DEPTH = 32
        const val MAX_VISITED_NODES = 1000
        const val MAX_LABEL_LENGTH = 120
        const val REDACTED_PASSWORD = "[REDACTED_PASSWORD]"

        fun formatObservationForLog(observation: ScreenObservation): String {
            val header = buildString {
                append("pkg=").append(observation.packageName ?: "unknown")
                append(" screen=").append(observation.screenWidthPx).append('x').append(observation.screenHeightPx)
                append(" dpi=").append(observation.densityDpi)
                append(" ime=").append(observation.keyboardVisible)
                append(" level=").append(observation.perceptionLevel)
                append(" nodes=").append(observation.nodes.size)
                if (observation.somMarks.isNotEmpty()) {
                    append(" som=").append(observation.somMarks.size)
                }
            }
            val somSection = if (observation.somMarks.isNotEmpty()) {
                buildString {
                    appendLine()
                    appendLine("SoM OCR Marks (call tap_som with mark_id):")
                    observation.somMarks.forEach { mark ->
                        append('[').append(mark.id).append("] \"")
                            .append(mark.text.replace('\n', ' '))
                            .append("\" (")
                            .append(mark.boundsLeft).append(',')
                            .append(mark.boundsTop).append(',')
                            .append(mark.boundsRight).append(',')
                            .append(mark.boundsBottom)
                            .append(')')
                            .appendLine()
                    }
                }.trimEnd()
            } else {
                ""
            }
            if (observation.nodes.isEmpty()) {
                return "$header\n(no visible/interactive nodes)$somSection"
            }
            return buildString {
                appendLine(header)
                observation.nodes.forEach { node ->
                    val shortClass = node.className?.substringAfterLast('.') ?: "View"
                    val flags = buildList {
                        if (node.isClickable) add("click")
                        if (node.isEditable) add("edit")
                        if (node.isScrollable) add("scroll")
                        if (node.isCheckable) add("check")
                        if (node.isFocused) add("focus")
                        if (node.isPassword) add("pwd")
                        if (!node.isEnabled) add("disabled")
                    }.joinToString(",")
                    append('[').append(node.id).append("] ").append(shortClass)
                    if (!node.text.isNullOrBlank()) {
                        append(" \"").append(node.text.replace('\n', ' ')).append('"')
                    }
                    if (!node.contentDescription.isNullOrBlank()) {
                        append(" desc=\"").append(node.contentDescription.replace('\n', ' ')).append('"')
                    }
                    append(" (")
                        .append(node.boundsLeft).append(',')
                        .append(node.boundsTop).append(',')
                        .append(node.boundsRight).append(',')
                        .append(node.boundsBottom)
                        .append(')')
                    if (flags.isNotEmpty()) {
                        append(" [").append(flags).append(']')
                    }
                    appendLine()
                }
                if (somSection.isNotEmpty()) {
                    append(somSection)
                }
            }.trimEnd()
        }
    }
}
