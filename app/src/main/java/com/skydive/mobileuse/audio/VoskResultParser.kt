package com.skydive.mobileuse.audio

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Pure-Kotlin parser for Vosk JSON recognition results (zero Android deps, zero regexes).
 */
object VoskResultParser {
    private val json = Json { ignoreUnknownKeys = true }

    fun extractPartial(rawJson: String?): String = extractField(rawJson, "partial")

    fun extractText(rawJson: String?): String = extractField(rawJson, "text")

    private fun extractField(rawJson: String?, key: String): String {
        if (rawJson.isNullOrBlank()) return ""
        return try {
            val obj = json.parseToJsonElement(rawJson).jsonObject
            obj[key]?.jsonPrimitive?.content?.trim().orEmpty()
        } catch (_: Exception) {
            ""
        }
    }
}
