package com.drago.ascends.safety

/** Shared, Android-ICU-compatible detection for provider errors, screen data and local traces. */
internal object CredentialRedactor {
    private val credential = Regex(
        """\b(?:(?:sk-|AIza|gsk_)[A-Za-z0-9_-]+|AQ\.[A-Za-z0-9_.-]+|Bearer\s+[^\s"',]+|x-goog-api-key\s*[:=]\s*[^\s"',]+)""",
        RegexOption.IGNORE_CASE,
    )

    fun containsSecret(text: String): Boolean = credential.containsMatchIn(text)

    fun redact(text: String, marker: String = "[REDACTED_SECRET]", apiKey: String? = null): String {
        val key = apiKey?.trim().orEmpty()
        val scrubbed = if (key.isEmpty()) text else text.replace(key, marker)
        return credential.replace(scrubbed) { marker }
    }
}
