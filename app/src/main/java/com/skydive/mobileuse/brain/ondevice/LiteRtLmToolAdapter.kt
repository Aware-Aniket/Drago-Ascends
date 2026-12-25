package com.skydive.mobileuse.brain.ondevice

import com.skydive.mobileuse.brain.laptop.MobileUseToolSchema
import com.skydive.mobileuse.brain.laptop.ToolParseResult
import com.skydive.mobileuse.core.model.ScreenObservation
import com.skydive.mobileuse.safety.PromptSanitizer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject

/**
 * Pure-Kotlin helper adapting [MobileUseToolSchema] and [ScreenObservation] for on-device
 * LiteRT-LM models (including compact sub-1B agentic models).
 */
object LiteRtLmToolAdapter {

    /**
     * Converts [MobileUseToolSchema.buildToolsJson] OpenAI-style entries into flat OpenAPI tool
     * JSON strings expected by LiteRT-LM's `OpenApiTool.getToolDescriptionJsonString()`.
     */
    fun buildOpenApiToolDefinitions(): List<Pair<String, String>> {
        val toolsArray = MobileUseToolSchema.buildToolsJson()
        return toolsArray.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val fn = (obj["function"] as? JsonObject) ?: obj
            val name = (fn["name"] as? JsonPrimitive)?.content ?: return@mapNotNull null
            name to fn.toString()
        }
    }

    /**
     * Formats an observation safely inside `<untrusted_screen_ui_data>` tags using [PromptSanitizer]
     * so on-device models obey the exact same prompt-injection boundary as laptop/cloud brains.
     */
    fun buildTurnPrompt(userGoal: String, observation: ScreenObservation, maxNodes: Int = 40): String {
        val compactNodes = observation.nodes.take(maxNodes).joinToString("\n") { node ->
            val label = node.text?.takeIf { it.isNotBlank() }
                ?: node.contentDescription?.takeIf { it.isNotBlank() }
                ?: node.viewIdResourceName?.substringAfterLast('/')
                ?: ""
            val flags = buildList {
                if (node.isClickable) add("click")
                if (node.isEditable) add("edit")
                if (node.isScrollable) add("scroll")
                if (node.isFocused) add("focus")
            }.joinToString(",")
            val bounds = "(${node.boundsLeft},${node.boundsTop}-${node.boundsRight},${node.boundsBottom})"
            val classLabel = node.className?.substringAfterLast('.')?.ifBlank { "View" } ?: "View"
            "[${node.id}] $classLabel \"$label\" $bounds${if (flags.isNotEmpty()) " {$flags}" else ""}"
        }
        val rawTree = buildString {
            appendLine("package=${observation.packageName ?: "unknown"}")
            appendLine("screen=${observation.screenWidthPx}x${observation.screenHeightPx}")
            appendLine("keyboardVisible=${observation.keyboardVisible}")
            if (observation.isContentSecureOrHidden) {
                appendLine("FLAG_SECURE=true (visual content hidden)")
            }
            if (compactNodes.isNotBlank()) {
                appendLine("nodes:")
                append(compactNodes)
            } else {
                append("nodes: (none)")
            }
        }
        val sanitizedBlock = PromptSanitizer.wrapUntrustedUiData(rawTree)
        return buildString {
            appendLine("User goal: ${userGoal.trim()}")
            appendLine()
            appendLine(sanitizedBlock)
            appendLine()
            append("Propose EXACTLY ONE tool call to advance the goal, or call `done` if complete.")
        }
    }

    /**
     * Parses a LiteRT-LM native tool call (name + arbitrary Kotlin map) into a [ToolParseResult].
     */
    fun parseNativeToolCall(
        toolName: String,
        arguments: Map<String, Any?>,
        callId: String? = null,
    ): ToolParseResult = MobileUseToolSchema.parseToolCall(
        toolName = toolName,
        rawArguments = mapToJsonObject(arguments),
        callId = callId,
    )

    /**
     * Falls back to raw JSON text parsing when compact models emit JSON instead of native tool calls.
     */
    fun parseFallbackText(text: String): ToolParseResult =
        MobileUseToolSchema.parseContentFallbackToolCall(text)
            ?: ToolParseResult.Invalid(
                reason = "Response did not contain a tool call or JSON action fallback.",
                rawSnippet = text.take(180),
            )

    fun mapToJsonObject(map: Map<String, Any?>): JsonObject = buildJsonObject {
        for ((key, value) in map) {
            put(key, anyToJsonElement(value))
        }
    }

    private fun anyToJsonElement(value: Any?): JsonElement = when (value) {
        null -> JsonNull
        is JsonElement -> value
        is Boolean -> JsonPrimitive(value)
        is Int -> JsonPrimitive(value)
        is Long -> JsonPrimitive(value)
        is Float -> JsonPrimitive(value)
        is Double -> JsonPrimitive(value)
        is Number -> JsonPrimitive(value)
        is String -> JsonPrimitive(value)
        is Map<*, *> -> buildJsonObject {
            for ((k, v) in value) {
                if (k != null) put(k.toString(), anyToJsonElement(v))
            }
        }
        is Iterable<*> -> buildJsonArray {
            for (item in value) {
                add(anyToJsonElement(item))
            }
        }
        else -> JsonPrimitive(value.toString())
    }
}
