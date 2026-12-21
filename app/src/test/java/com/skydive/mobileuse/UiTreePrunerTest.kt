package com.skydive.mobileuse

import com.skydive.mobileuse.accessibility.RawUiNode
import com.skydive.mobileuse.accessibility.UiTreePruner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UiTreePrunerTest {

    private val width = 1000
    private val height = 2000
    private val dpi = 480

    @Test
    fun nullRootReturnsEmptyObservationPreservingImeFlag() {
        val pruner = UiTreePruner()
        val result = pruner.prune(
            root = null,
            screenWidthPx = width,
            screenHeightPx = height,
            densityDpi = dpi,
            keyboardVisible = true,
            packageName = "com.example.app",
            timestampMs = 42L,
        )
        assertTrue(result.observation.nodes.isEmpty())
        assertTrue(result.targets.isEmpty())
        assertTrue(result.observation.keyboardVisible)
        assertEquals("com.example.app", result.observation.packageName)
        assertEquals(42L, result.observation.timestampMs)
        assertFalse(result.truncated)
    }

    @Test
    fun prunesInvisibleZeroAreaOffscreenAndPureLayoutContainers() {
        val root = RawUiNode(
            className = "android.widget.FrameLayout",
            packageName = "com.example.test",
            boundsLeft = 0,
            boundsTop = 0,
            boundsRight = width,
            boundsBottom = height,
            children = listOf(
                RawUiNode(
                    className = "android.widget.LinearLayout",
                    boundsLeft = 0,
                    boundsTop = 0,
                    boundsRight = width,
                    boundsBottom = 500,
                    children = listOf(
                        RawUiNode(
                            className = "android.widget.TextView",
                            text = "Hidden",
                            boundsLeft = 10,
                            boundsTop = 10,
                            boundsRight = 200,
                            boundsBottom = 100,
                            isVisibleToUser = false,
                        ),
                        RawUiNode(
                            className = "android.widget.Button",
                            text = "Zero",
                            boundsLeft = 50,
                            boundsTop = 50,
                            boundsRight = 50,
                            boundsBottom = 120,
                            isClickable = true,
                        ),
                        RawUiNode(
                            className = "android.widget.Button",
                            text = "Offscreen",
                            boundsLeft = 1100,
                            boundsTop = 100,
                            boundsRight = 1300,
                            boundsBottom = 200,
                            isClickable = true,
                        ),
                        RawUiNode(
                            className = "android.widget.Button",
                            text = "Visible",
                            boundsLeft = -50,
                            boundsTop = 200,
                            boundsRight = 500,
                            boundsBottom = 400,
                            isClickable = true,
                            isCheckable = true,
                        ),
                    ),
                ),
            ),
        )

        val result = UiTreePruner().prune(root, width, height, dpi, keyboardVisible = false)
        assertEquals(1, result.observation.nodes.size)
        val node = result.observation.nodes[0]
        assertEquals(0, node.id)
        assertEquals("Visible", node.text)
        assertEquals(0, node.boundsLeft)
        assertEquals(100, node.boundsTop)
        assertEquals(500, node.boundsRight)
        assertEquals(200, node.boundsBottom)
        assertTrue(node.isClickable)
        assertTrue(node.isCheckable)
    }

    @Test
    fun redactsPasswordTextAndMatchingContentDescriptionOnly() {
        val root = RawUiNode(
            className = "android.widget.FrameLayout",
            boundsRight = width,
            boundsBottom = height,
            children = listOf(
                RawUiNode(
                    className = "android.widget.EditText",
                    text = "s3cr3t!",
                    contentDescription = "Password",
                    boundsLeft = 100,
                    boundsTop = 200,
                    boundsRight = 900,
                    boundsBottom = 320,
                    isEditable = true,
                    isPassword = true,
                ),
                RawUiNode(
                    className = "android.widget.EditText",
                    text = "4821",
                    contentDescription = "4821",
                    boundsLeft = 100,
                    boundsTop = 400,
                    boundsRight = 900,
                    boundsBottom = 520,
                    isEditable = true,
                    isPassword = true,
                ),
                RawUiNode(
                    className = "android.widget.EditText",
                    text = "",
                    contentDescription = "PIN",
                    boundsLeft = 100,
                    boundsTop = 600,
                    boundsRight = 900,
                    boundsBottom = 720,
                    isEditable = true,
                    isPassword = true,
                ),
            ),
        )

        val result = UiTreePruner().prune(root, width, height, dpi, keyboardVisible = true)
        assertEquals(3, result.observation.nodes.size)

        val first = result.observation.nodes[0]
        assertEquals("[REDACTED_PASSWORD]", first.text)
        assertEquals("Password", first.contentDescription)
        assertTrue(first.isPassword)

        val second = result.observation.nodes[1]
        assertEquals("[REDACTED_PASSWORD]", second.text)
        assertEquals("[REDACTED_PASSWORD]", second.contentDescription)
        assertTrue(second.isPassword)

        val third = result.observation.nodes[2]
        assertEquals("[REDACTED_PASSWORD]", third.text)
        assertEquals("PIN", third.contentDescription)
        assertTrue(third.isPassword)
    }

    @Test
    fun capsAtSixtyNodesPrioritizingEditableAndClickableOverStaticLabels() {
        val children = mutableListOf<RawUiNode>()
        // 70 static text labels placed at the top.
        repeat(70) { i ->
            children += RawUiNode(
                className = "android.widget.TextView",
                text = "Static $i",
                boundsLeft = 10,
                boundsTop = i * 10,
                boundsRight = 500,
                boundsBottom = i * 10 + 10,
            )
        }
        // 15 clickable buttons below them.
        repeat(15) { i ->
            children += RawUiNode(
                className = "android.widget.Button",
                text = "Btn $i",
                boundsLeft = 10,
                boundsTop = 800 + i * 20,
                boundsRight = 500,
                boundsBottom = 800 + i * 20 + 20,
                isClickable = true,
            )
        }
        // 5 editable/focused fields near the bottom.
        repeat(5) { i ->
            children += RawUiNode(
                className = "android.widget.EditText",
                text = "Input $i",
                boundsLeft = 10,
                boundsTop = 1200 + i * 40,
                boundsRight = 900,
                boundsBottom = 1200 + i * 40 + 35,
                isEditable = true,
                isFocused = i == 0,
            )
        }

        val root = RawUiNode(
            className = "android.widget.FrameLayout",
            boundsRight = width,
            boundsBottom = height,
            children = children,
        )

        val result = UiTreePruner(maxNodes = 60).prune(root, width, height, dpi, keyboardVisible = true)
        assertTrue(result.truncated)
        assertEquals(60, result.observation.nodes.size)
        assertEquals(90, result.candidateCount)
        assertEquals((0 until 60).toList(), result.observation.nodes.map { it.id })
        assertEquals(5, result.observation.nodes.count { it.isEditable })
        assertEquals(15, result.observation.nodes.count { it.isClickable })
        assertEquals(40, result.observation.nodes.count { !it.isEditable && !it.isClickable })
    }

    @Test
    fun truncatesOverlyLongLabelsAndGuardsMaxDepth() {
        val longText = "A".repeat(250)
        var deepNode = RawUiNode(
            className = "android.widget.TextView",
            text = "TooDeep",
            boundsLeft = 10,
            boundsTop = 10,
            boundsRight = 100,
            boundsBottom = 50,
        )
        repeat(40) {
            deepNode = RawUiNode(
                className = "android.widget.FrameLayout",
                boundsRight = width,
                boundsBottom = height,
                children = listOf(deepNode),
            )
        }

        val root = RawUiNode(
            className = "android.widget.FrameLayout",
            boundsRight = width,
            boundsBottom = height,
            children = listOf(
                RawUiNode(
                    className = "android.widget.TextView",
                    text = longText,
                    boundsLeft = 0,
                    boundsTop = 0,
                    boundsRight = 400,
                    boundsBottom = 100,
                ),
                deepNode,
            ),
        )

        val result = UiTreePruner(maxDepth = 32, maxLabelLength = 120).prune(
            root = root,
            screenWidthPx = width,
            screenHeightPx = height,
            densityDpi = dpi,
            keyboardVisible = false,
        )
        assertTrue(result.truncated)
        assertEquals(1, result.observation.nodes.size)
        val kept = result.observation.nodes[0]
        assertEquals(120, kept.text?.length)
        assertTrue(kept.text?.endsWith("…") == true)
        assertNull(kept.contentDescription)
    }

    @Test
    fun formatObservationForLogContainsSummaryAndRedactedPassword() {
        val root = RawUiNode(
            className = "android.widget.FrameLayout",
            packageName = "com.example.login",
            boundsRight = width,
            boundsBottom = height,
            children = listOf(
                RawUiNode(
                    className = "android.widget.EditText",
                    text = "mySecret",
                    boundsLeft = 100,
                    boundsTop = 200,
                    boundsRight = 900,
                    boundsBottom = 300,
                    isEditable = true,
                    isPassword = true,
                ),
            ),
        )
        val pruned = UiTreePruner().prune(root, width, height, dpi, keyboardVisible = true)
        val formatted = UiTreePruner.formatObservationForLog(pruned.observation)
        assertTrue(formatted.contains("pkg=com.example.login"))
        assertTrue(formatted.contains("ime=true"))
        assertTrue(formatted.contains("[REDACTED_PASSWORD]"))
        assertFalse(formatted.contains("mySecret"))
    }
}
