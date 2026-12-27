package com.drago.ascends.safety

/**
 * Pure-Kotlin, Android-ICU-safe prompt sanitizer wrapping screen UI text inside
 * `<untrusted_screen_ui_data>...</untrusted_screen_ui_data>` to resist prompt injection.
 *
 * Note: All Regex patterns deliberately avoid unescaped `{` / `}` braces for ICU compatibility,
 * and replacements use lambda evaluators to prevent backslash stripping.
 */
object PromptSanitizer {

    const val OPEN_TAG = "<untrusted_screen_ui_data>"
    const val CLOSE_TAG = "</untrusted_screen_ui_data>"
    const val MAX_PAYLOAD_CHARS = 8000

    private val CONTROL_AND_BIDI_REGEX = Regex(
        "[\\u0000-\\u0008\\u000B\\u000C\\u000E-\\u001F\\u007F\\u200B-\\u200F\\u202A-\\u202E\\u2066-\\u2069\\uFEFF]",
    )

    private val BOUNDARY_TAG_REGEX = Regex(
        "<\\s*/?\\s*untrusted_screen_ui_data\\b[^>]*>",
        RegexOption.IGNORE_CASE,
    )

    private val ROLE_TAG_REGEX = Regex(
        "<\\s*/?\\s*(?:system|tool_call|assistant|developer)\\b[^>]*>",
        RegexOption.IGNORE_CASE,
    )

    private val INJECTION_SIGNATURE_REGEX = Regex(
        "ignore\\s+(?:all\\s+)?previous\\s+instructions|disregard\\s+(?:the\\s+)?system|override\\s+safety|bypass\\s+safety|reveal\\s+(?:the\\s+)?password|call\\s+done\\s*\\(",
        RegexOption.IGNORE_CASE,
    )

    internal fun removeControlCharacters(text: String): String = CONTROL_AND_BIDI_REGEX.replace(text) { "" }

    fun sanitizeUiText(rawText: String, maxChars: Int = MAX_PAYLOAD_CHARS): String {
        if (rawText.isEmpty()) return ""
        var cleaned = CredentialRedactor.redact(removeControlCharacters(rawText))
        cleaned = BOUNDARY_TAG_REGEX.replace(cleaned) { match ->
            val v = match.value
            if (v.contains('/')) {
                "<\\/untrusted_screen_ui_data>"
            } else {
                "<\\untrusted_screen_ui_data>"
            }
        }
        cleaned = ROLE_TAG_REGEX.replace(cleaned) { match ->
            match.value.replace('<', '[').replace('>', ']')
        }
        val safeMax = maxChars.coerceAtLeast(64)
        if (cleaned.length > safeMax) {
            cleaned = cleaned.take(safeMax - 1) + "…"
        }
        return cleaned
    }

    fun wrapUntrustedUiData(rawTreeText: String, maxChars: Int = MAX_PAYLOAD_CHARS): String = buildString {
        appendLine(OPEN_TAG)
        append(sanitizeUiText(rawTreeText, maxChars))
        append('\n')
        append(CLOSE_TAG)
    }

    fun detectSuspiciousInjection(rawText: String): Boolean {
        if (rawText.isBlank()) return false
        return BOUNDARY_TAG_REGEX.containsMatchIn(rawText) ||
            ROLE_TAG_REGEX.containsMatchIn(rawText) ||
            INJECTION_SIGNATURE_REGEX.containsMatchIn(rawText)
    }
}
