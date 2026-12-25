package com.skydive.mobileuse

import com.skydive.mobileuse.core.model.ScreenObservation
import com.skydive.mobileuse.core.model.UiNodeSnapshot
import com.skydive.mobileuse.perception.TreeRichnessScorer
import org.junit.Assert.assertEquals
import org.junit.Test

class TreeRichnessScorerTest {

    private fun clickableNode(
        id: Int,
        text: String? = "Button $id",
        desc: String? = null,
        viewId: String? = null,
        enabled: Boolean = true,
    ) = UiNodeSnapshot(
        id = id,
        className = "android.widget.Button",
        text = text,
        contentDescription = desc,
        viewIdResourceName = viewId,
        boundsLeft = 0,
        boundsTop = id * 100,
        boundsRight = 500,
        boundsBottom = id * 100 + 80,
        isClickable = true,
        isEnabled = enabled,
    )

    @Test
    fun level0WhenFourOrMoreEnabledLabeledInteractiveNodesExist() {
        val obs = ScreenObservation(
            timestampMs = 1L,
            packageName = "com.android.settings",
            nodes = listOf(
                clickableNode(0, text = "Wi-Fi"),
                clickableNode(1, text = null, desc = "Bluetooth"),
                clickableNode(2, text = null, viewId = "com.android.settings:id/display_row"),
                UiNodeSnapshot(id = 3, text = "Search", isEditable = true, isEnabled = true),
            ),
        )
        assertEquals(4, TreeRichnessScorer.countLabeledClickableNodes(obs))
        assertEquals(TreeRichnessScorer.LEVEL_0_TREE_ONLY, TreeRichnessScorer.treeRichnessScore(obs))
    }

    @Test
    fun level1ForSparseWebViewCanvasOrUnlabeledDisabledTrees() {
        val emptyWebView = ScreenObservation(timestampMs = 1L, packageName = "com.android.chrome", nodes = emptyList())
        assertEquals(TreeRichnessScorer.LEVEL_1_VISUAL_SOM, TreeRichnessScorer.treeRichnessScore(emptyWebView))

        val unlabeledButtons = ScreenObservation(
            timestampMs = 1L,
            packageName = "com.example.canvas",
            nodes = listOf(
                clickableNode(0, text = null, desc = null, viewId = null),
                clickableNode(1, text = "   ", desc = null, viewId = null),
                clickableNode(2, text = "Disabled", enabled = false),
                clickableNode(3, text = "One"),
                clickableNode(4, text = "Two"),
                clickableNode(5, text = "Three"),
            ),
        )
        assertEquals(3, TreeRichnessScorer.countLabeledClickableNodes(unlabeledButtons))
        assertEquals(TreeRichnessScorer.LEVEL_1_VISUAL_SOM, TreeRichnessScorer.treeRichnessScore(unlabeledButtons))
    }
}
