package com.drago.ascends

import com.drago.ascends.brain.laptop.MobileUseToolSchema
import com.drago.ascends.brain.laptop.ToolParseResult
import com.drago.ascends.core.model.AgentAction
import com.drago.ascends.core.model.AnnotationShape
import com.drago.ascends.core.model.GlobalActionType
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MobileUseToolSchemaTest {

    @Test
    fun rejectsNonFiniteCoordinatesAndMalformedExplicitTargets() {
        listOf("NaN", "-Infinity", "Infinity", "1e100").forEach { x ->
            val args = buildJsonObject { put("x", x); put("y", 40) }
            assertTrue(MobileUseToolSchema.parseToolCall("tap_xy", args) is ToolParseResult.Invalid)
        }
        listOf("NaN", "-1", "2.5", "2147483648", "invalid").forEach { id ->
            val args = buildJsonObject { put("node_id", id); put("text", "Hi") }
            assertTrue(MobileUseToolSchema.parseToolCall("tap_node", args) is ToolParseResult.Invalid)
            assertTrue(MobileUseToolSchema.parseToolCall("type_text", args) is ToolParseResult.Invalid)
        }
    }

    @Test
    fun buildsAllNineValidFunctionToolSchemas() {
        val tools = MobileUseToolSchema.buildToolsJson()
        assertEquals(9, tools.size)

        val names = tools.map { elem ->
            val obj = elem.jsonObject
            assertEquals("function", (obj["type"] as JsonPrimitive).content)
            val fn = obj["function"]!!.jsonObject
            val params = fn["parameters"]!!.jsonObject
            assertEquals("object", (params["type"] as JsonPrimitive).content)
            assertNotNull(params["properties"])
            assertNotNull(params["required"])
            (fn["name"] as JsonPrimitive).content
        }
        assertEquals(MobileUseToolSchema.ALL_TOOL_NAMES, names)
    }

    @Test
    fun parsesAllSevenToolCallVariantsAndStringEncodedArguments() {
        // tap_node
        val tapNode = MobileUseToolSchema.parseToolCall(
            "tap_node",
            buildJsonObject { put("node_id", 2); put("label", "Wi-Fi") },
            callId = "c1",
        ) as ToolParseResult.Parsed
        assertEquals(AgentAction.TapNode(2, "Wi-Fi"), tapNode.action)
        assertEquals("c1", tapNode.callId)

        // tap_xy (double-encoded JSON string + clamping)
        val tapXy = MobileUseToolSchema.parseToolCall(
            "tap_xy",
            JsonPrimitive("""{"x": 1200, "y": -50}"""),
        ) as ToolParseResult.Parsed
        assertEquals(AgentAction.TapXY(1000f, 0f, normalized = true), tapXy.action)

        // type_text (numeric string node_id)
        val typeText = MobileUseToolSchema.parseToolCall(
            "type_text",
            buildJsonObject {
                put("text", "hello")
                put("node_id", "4")
                put("clear_existing", true)
                put("submit", true)
            },
        ) as ToolParseResult.Parsed
        assertEquals(AgentAction.TypeText("hello", 4, clearExisting = true, submit = true), typeText.action)

        // swipe
        val swipe = MobileUseToolSchema.parseToolCall(
            "swipe",
            buildJsonObject {
                put("start_x", 500)
                put("start_y", 800)
                put("end_x", 500)
                put("end_y", 200)
                put("duration_ms", 400)
            },
        ) as ToolParseResult.Parsed
        assertEquals(AgentAction.Swipe(500f, 800f, 500f, 200f, 400L, normalized = true), swipe.action)

        // press_global
        val global = MobileUseToolSchema.parseToolCall(
            "press_global",
            buildJsonObject { put("action", "quick_settings") },
        ) as ToolParseResult.Parsed
        assertEquals(AgentAction.GlobalAction(GlobalActionType.QUICK_SETTINGS), global.action)

        // open_app
        val openApp = MobileUseToolSchema.parseToolCall(
            "open_app",
            buildJsonObject { put("app_name", "  YouTube  ") },
        ) as ToolParseResult.Parsed
        assertEquals(AgentAction.OpenApp("YouTube"), openApp.action)

        // annotate_circle mapped to ScreenAnnotation(CIRCLE, x-r, y-r, x+r, y+r) clamped to 0..1000
        val circle = MobileUseToolSchema.parseToolCall(
            "annotate_circle",
            buildJsonObject {
                put("x", 20)
                put("y", 990)
                put("radius", 50)
                put("label", "Corner")
            },
        ) as ToolParseResult.Parsed
        val annotate = circle.action as AgentAction.AnnotateScreen
        assertEquals(1, annotate.annotations.size)
        val ann = annotate.annotations[0]
        assertEquals(AnnotationShape.CIRCLE, ann.shape)
        assertEquals(0f, ann.startX, 0.001f)
        assertEquals(940f, ann.startY, 0.001f)
        assertEquals(70f, ann.endX, 0.001f)
        assertEquals(1000f, ann.endY, 0.001f)
        assertEquals("Corner", ann.label)

        // done
        val done = MobileUseToolSchema.parseToolCall(
            "done",
            buildJsonObject { put("summary", "Wi-Fi enabled"); put("success", true) },
        ) as ToolParseResult.Parsed
        assertEquals(AgentAction.Done("Wi-Fi enabled", true), done.action)
    }

    @Test
    fun handlesMalformedUnknownAndMissingParametersDefensively() {
        assertTrue(MobileUseToolSchema.parseToolCall("unknown_tool", buildJsonObject {}) is ToolParseResult.Invalid)
        assertTrue(MobileUseToolSchema.parseToolCall("tap_node", buildJsonObject {}) is ToolParseResult.Invalid)
        assertTrue(MobileUseToolSchema.parseToolCall("tap_xy", JsonPrimitive("{not json")) is ToolParseResult.Invalid)
        assertTrue(MobileUseToolSchema.parseToolCall("press_global", buildJsonObject { put("action", "explode") }) is ToolParseResult.Invalid)
        assertTrue(MobileUseToolSchema.parseToolCall("open_app", buildJsonObject { put("app_name", "   ") }) is ToolParseResult.Invalid)
        assertTrue(MobileUseToolSchema.parseToolCall("open_app", buildJsonObject {}) is ToolParseResult.Invalid)
        assertTrue(MobileUseToolSchema.parseToolCall("done", null) is ToolParseResult.Invalid)
    }

    @Test
    fun parsesContentJsonFallbackAndIgnoresPlainProse() {
        assertNull(MobileUseToolSchema.parseContentFallbackToolCall("Just regular assistant text."))

        val fenced = MobileUseToolSchema.parseContentFallbackToolCall(
            """
            Sure, tapping Wi-Fi now.
            ```json
            {"name":"tap_node","arguments":{"node_id":2,"label":"Wi-Fi"}}
            ```
            """.trimIndent(),
        )
        assertTrue(fenced is ToolParseResult.Parsed)
        assertEquals(AgentAction.TapNode(2, "Wi-Fi"), (fenced as ToolParseResult.Parsed).action)

        val malformed = MobileUseToolSchema.parseContentFallbackToolCall("""{"name":"tap_node","arguments":broken}""")
        assertTrue(malformed is ToolParseResult.Invalid)
    }

    @Test
    fun systemInstructionCoversTutorVsActionAndRequiredParams() {
        val sys = MobileUseToolSchema.DEFAULT_SYSTEM_INSTRUCTION
        assertTrue(
            sys.contains(
                "After calling `annotate_circle` to highlight an element for the user, call `done` on the next turn so you do not keep re-circling the same element.",
            ),
        )
        assertTrue(sys.contains("Use `annotate_circle` ONLY when the user asks a tutor/highlight question"))
        assertTrue(sys.contains("NEVER `annotate_circle`"))
        assertTrue(sys.contains("open_app(app_name)"))
        assertTrue(sys.contains("tap_som(mark_id)"))
        assertTrue(sys.contains("ALL required parameters"))
    }

    @Test
    fun parsesTapSomAndRejectsNonPositiveOrMissingMarkId() {
        val valid = MobileUseToolSchema.parseToolCall(
            "tap_som",
            buildJsonObject { put("mark_id", 3); put("label", "Play") },
        ) as ToolParseResult.Parsed
        assertEquals(AgentAction.TapSom(markId = 3, label = "Play"), valid.action)

        val zero = MobileUseToolSchema.parseToolCall("tap_som", buildJsonObject { put("mark_id", 0) })
        assertTrue(zero is ToolParseResult.Invalid)

        val neg = MobileUseToolSchema.parseToolCall("tap_som", buildJsonObject { put("mark_id", -2) })
        assertTrue(neg is ToolParseResult.Invalid)

        val missing = MobileUseToolSchema.parseToolCall("tap_som", buildJsonObject {})
        assertTrue(missing is ToolParseResult.Invalid)
    }
}
