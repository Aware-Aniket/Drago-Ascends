package com.skydive.mobileuse

import com.skydive.mobileuse.brain.BrainSessionConfig
import com.skydive.mobileuse.core.model.AgentAction
import com.skydive.mobileuse.core.model.AnnotationShape
import com.skydive.mobileuse.core.model.EncodedScreenshotMeta
import com.skydive.mobileuse.core.model.GesturePacing
import com.skydive.mobileuse.core.model.GlobalActionType
import com.skydive.mobileuse.core.model.RiskLevel
import com.skydive.mobileuse.core.model.SafetyDecision
import com.skydive.mobileuse.core.model.ScreenAnnotation
import com.skydive.mobileuse.core.model.ScreenObservation
import com.skydive.mobileuse.core.model.ScrollDirection
import com.skydive.mobileuse.core.model.ServerConfig
import com.skydive.mobileuse.core.model.UiNodeSnapshot
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentModelsSerializationTest {

    private val json = Json { encodeDefaults = true }

    @Test
    fun allAgentActionsRoundTrip() {
        val actions: List<AgentAction> = listOf(
            AgentAction.TapNode(nodeId = 7, label = "Send"),
            AgentAction.TapXY(x = 0.5f, y = 0.25f, normalized = true),
            AgentAction.TypeText(text = "hello", nodeId = 3, clearExisting = true, submit = true),
            AgentAction.Swipe(startX = 100f, startY = 800f, endX = 100f, endY = 200f, durationMs = 250L),
            AgentAction.Scroll(direction = ScrollDirection.DOWN, nodeId = 12, amount = 0.8f),
            AgentAction.GlobalAction(actionType = GlobalActionType.BACK),
            AgentAction.OpenApp(appName = "YouTube"),
            AgentAction.AnnotateScreen(
                annotations = listOf(
                    ScreenAnnotation(
                        shape = AnnotationShape.BOX,
                        startX = 0.1f,
                        startY = 0.2f,
                        endX = 0.4f,
                        endY = 0.5f,
                        label = "Confirm",
                        colorHex = "#38BDF8",
                    ),
                ),
                durationMs = 2000L,
            ),
            AgentAction.Wait(durationMs = 500L),
            AgentAction.Done(summary = "Completed task", success = true),
        )

        actions.forEach { action ->
            val encoded = json.encodeToString<AgentAction>(action)
            val decoded = json.decodeFromString<AgentAction>(encoded)
            assertEquals(action, decoded)
        }
    }

    @Test
    fun screenObservationAndNewFieldsRoundTrip() {
        val defaultObs = ScreenObservation(timestampMs = 1000L)
        assertFalse(defaultObs.keyboardVisible)
        assertFalse(defaultObs.isContentSecureOrHidden)

        val defaultNode = UiNodeSnapshot(id = 1)
        assertFalse(defaultNode.isPassword)
        assertFalse(defaultNode.isCheckable)

        val fullObs = ScreenObservation(
            timestampMs = 123456L,
            packageName = "com.example.bank",
            activityName = ".LoginActivity",
            screenWidthPx = 1220,
            screenHeightPx = 2712,
            densityDpi = 480,
            keyboardVisible = true,
            isContentSecureOrHidden = true,
            nodes = listOf(
                UiNodeSnapshot(
                    id = 1,
                    className = "android.widget.EditText",
                    text = "••••",
                    isEditable = true,
                    isPassword = true,
                    isFocused = true,
                ),
                UiNodeSnapshot(
                    id = 2,
                    className = "android.widget.CheckBox",
                    contentDescription = "Remember device",
                    isClickable = true,
                    isCheckable = true,
                ),
            ),
            screenshot = EncodedScreenshotMeta(
                widthPx = 540,
                heightPx = 1200,
                shortEdgePx = 540,
            ),
        )

        val encoded = json.encodeToString(fullObs)
        val decoded = json.decodeFromString<ScreenObservation>(encoded)
        assertEquals(fullObs, decoded)
        assertTrue(decoded.keyboardVisible)
        assertTrue(decoded.isContentSecureOrHidden)
        assertTrue(decoded.nodes[0].isPassword)
        assertTrue(decoded.nodes[1].isCheckable)
    }

    @Test
    fun allSafetyDecisionsRoundTrip() {
        val decisions: List<SafetyDecision> = listOf(
            SafetyDecision.Allow(reason = "Read-only navigation"),
            SafetyDecision.RequireConfirmation(
                reason = "Financial transfer detected",
                summary = "Send funds?",
                riskLevel = RiskLevel.HIGH,
            ),
            SafetyDecision.Block(reason = "Password field targeted", ruleId = "NO_PWD_TYPE"),
        )

        decisions.forEach { decision ->
            val encoded = json.encodeToString<SafetyDecision>(decision)
            val decoded = json.decodeFromString<SafetyDecision>(encoded)
            assertEquals(decision, decoded)
        }
    }

    @Test
    fun pacingAndDefaultConfigsMatchSpec() {
        assertEquals(150L, GesturePacing.FAST.delayMs)
        assertEquals(1200L, GesturePacing.SUPERVISED.delayMs)

        val defaults = ServerConfig()
        assertEquals("http://127.0.0.1:11434", defaults.baseUrl)
        assertEquals("qwen3.5:4b", defaults.modelId)
        assertEquals(GesturePacing.SUPERVISED, defaults.pacing)
        assertEquals(listOf("qwen3.5:4b", "qwen3-vl:4b"), ServerConfig.SUGGESTED_MODELS)

        val brainConfig = BrainSessionConfig()
        assertEquals("", brainConfig.systemPrompt)
    }
}
