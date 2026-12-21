package com.skydive.mobileuse.accessibility

import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.os.Build
import android.util.Log
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import kotlin.math.abs

/**
 * Thin Android framework adapter converting live [AccessibilityNodeInfo] trees into pure-Kotlin
 * [RawUiNode] trees, detecting IME visibility, and freshly re-resolving nodes for actions.
 */
object AccessibilityNodeAdapter {

    private const val TAG = "AccessibilityCore"
    private const val BOUNDS_TOLERANCE_PX = 24

    fun toRawTree(
        root: AccessibilityNodeInfo?,
        maxDepth: Int = UiTreePruner.MAX_DEPTH,
        maxVisited: Int = UiTreePruner.MAX_VISITED_NODES,
    ): RawUiNode? {
        if (root == null) return null
        var visited = 0

        fun convert(node: AccessibilityNodeInfo, depth: Int): RawUiNode? {
            if (visited >= maxVisited || depth > maxDepth) return null
            visited += 1

            return try {
                val bounds = Rect()
                node.getBoundsInScreen(bounds)
                val childCount = node.childCount
                val children = if (depth < maxDepth && childCount > 0 && visited < maxVisited) {
                    val list = ArrayList<RawUiNode>(childCount.coerceAtMost(32))
                    for (i in 0 until childCount) {
                        if (visited >= maxVisited) break
                        val child = try {
                            node.getChild(i)
                        } catch (_: IllegalStateException) {
                            null
                        } ?: continue
                        try {
                            convert(child, depth + 1)?.let { list += it }
                        } finally {
                            recycleIfLegacy(child)
                        }
                    }
                    list
                } else {
                    emptyList()
                }

                RawUiNode(
                    className = node.className?.toString(),
                    text = node.text?.toString(),
                    contentDescription = node.contentDescription?.toString(),
                    viewIdResourceName = node.viewIdResourceName,
                    packageName = node.packageName?.toString(),
                    boundsLeft = bounds.left,
                    boundsTop = bounds.top,
                    boundsRight = bounds.right,
                    boundsBottom = bounds.bottom,
                    isVisibleToUser = node.isVisibleToUser,
                    isClickable = node.isClickable,
                    isLongClickable = node.isLongClickable,
                    isEditable = node.isEditable,
                    isScrollable = node.isScrollable,
                    isFocusable = node.isFocusable,
                    isFocused = node.isFocused,
                    isEnabled = node.isEnabled,
                    isPassword = node.isPassword,
                    isCheckable = node.isCheckable,
                    children = children,
                )
            } catch (e: IllegalStateException) {
                Log.w(TAG, "Skipped stale AccessibilityNodeInfo at depth=$depth: ${e.message}")
                null
            }
        }

        return convert(root, depth = 0)
    }

    /**
     * Checks interactive accessibility windows for a visible input method (soft keyboard).
     * Requires `flagRetrieveInteractiveWindows` in accessibility_service_config.xml.
     */
    fun isImeVisible(service: AccessibilityService): Boolean {
        return try {
            val rect = Rect()
            service.windows.orEmpty().any { window ->
                if (window.type != AccessibilityWindowInfo.TYPE_INPUT_METHOD) return@any false
                window.getBoundsInScreen(rect)
                rect.width() > 0 && rect.height() > 0
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to inspect windows for IME visibility: ${e.message}")
            false
        }
    }

    /**
     * Freshly resolves a live [AccessibilityNodeInfo] matching [target] inside [root].
     * Caller owns the returned node (recycle on API < 33 when done).
     */
    fun resolveLiveNode(
        root: AccessibilityNodeInfo?,
        target: CapturedNodeTarget,
        requireEditable: Boolean = false,
    ): AccessibilityNodeInfo? {
        if (root == null) return null
        val targetBounds = target.pixelBounds
        var bestNode: AccessibilityNodeInfo? = null
        var bestScore = Int.MIN_VALUE
        var visited = 0

        fun search(node: AccessibilityNodeInfo, depth: Int) {
            if (visited >= UiTreePruner.MAX_VISITED_NODES || depth > UiTreePruner.MAX_DEPTH) return
            visited += 1

            try {
                if (node.isVisibleToUser) {
                    val rect = Rect()
                    node.getBoundsInScreen(rect)
                    val delta = abs(rect.left - targetBounds.left) +
                        abs(rect.top - targetBounds.top) +
                        abs(rect.right - targetBounds.right) +
                        abs(rect.bottom - targetBounds.bottom)

                    val viewIdMatches = !target.viewIdResourceName.isNullOrEmpty() &&
                        node.viewIdResourceName == target.viewIdResourceName
                    val classMatches = !target.className.isNullOrEmpty() &&
                        node.className?.toString() == target.className
                    val textMatches = !target.isPassword &&
                        !target.text.isNullOrEmpty() &&
                        node.text?.toString()?.trim()?.startsWith(target.text.removeSuffix("…")) == true
                    val editableOk = !requireEditable || node.isEditable

                    if (editableOk && delta <= BOUNDS_TOLERANCE_PX * 4) {
                        var score = (BOUNDS_TOLERANCE_PX * 4) - delta
                        if (viewIdMatches) score += 200
                        if (textMatches) score += 120
                        if (classMatches) score += 40
                        if (node.isClickable && !requireEditable) score += 30
                        if (node.isPassword == target.isPassword) score += 20
                        if (score > bestScore) {
                            bestNode?.let { if (it !== root) recycleIfLegacy(it) }
                            bestNode = node
                            bestScore = score
                        }
                    }
                }

                val childCount = node.childCount
                for (i in 0 until childCount) {
                    if (visited >= UiTreePruner.MAX_VISITED_NODES) break
                    val child = try {
                        node.getChild(i)
                    } catch (_: IllegalStateException) {
                        null
                    } ?: continue
                    search(child, depth + 1)
                    if (child !== bestNode) {
                        recycleIfLegacy(child)
                    }
                }
            } catch (_: IllegalStateException) {
                // Window changed mid-search; ignore stale node.
            }
        }

        search(root, depth = 0)
        return bestNode
    }

    @Suppress("DEPRECATION")
    fun recycleIfLegacy(node: AccessibilityNodeInfo?) {
        if (node != null && Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            try {
                node.recycle()
            } catch (_: IllegalStateException) {
                // Already recycled.
            }
        }
    }
}
