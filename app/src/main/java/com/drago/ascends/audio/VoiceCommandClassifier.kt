package com.drago.ascends.audio

sealed interface VoiceClassification {
    data class EmergencyStop(val matchedPhrase: String) : VoiceClassification
    data object Command : VoiceClassification
}

/**
 * Pure-Kotlin classifier checking partial and final STT transcripts for emergency stop phrases.
 * Deliberately conservative so normal queries like "search stop motion" or "find bus stop"
 * are not misclassified as emergency aborts.
 *
 * All Regex patterns avoid `{` / `}` braces for Android ICU compatibility.
 */
object VoiceCommandClassifier {

    private val PUNCT_REGEX = Regex("[.,!?;:\"'`()\\-—]+")
    private val COLLAPSE_WS_REGEX = Regex("\\s+")
    private val LEADING_FILLER_REGEX = Regex("^(?:(?:ok|okay|hey|yo|uh|um|please)\\s+)+")

    private val STANDALONE_STOP_PHRASES = setOf(
        "stop",
        "stop it",
        "stop now",
        "stop that",
        "stop everything",
        "stop agent",
        "stop drago",
        "stop drago ascends",
        "stop talking",
        "stop speaking",
        "wait",
        "wait wait",
        "wait a second",
        "wait a minute",
        "hold on",
        "hold up",
        "cancel",
        "cancel that",
        "cancel it",
        "cancel this",
        "cancel everything",
        "abort",
        "abort now",
        "freeze",
        "never mind",
        "nevermind",
        "shut up",
        "quiet",
        "be quiet",
        "pause",
        "pause it",
        "pause now",
    )

    private val REPEATED_STOP_REGEX = Regex(
        "\\b(stop\\s+stop|wait\\s+wait|cancel\\s+cancel|abort\\s+abort|hold\\s+on\\s+hold\\s+on|quiet\\s+quiet|pause\\s+pause)\\b",
    )

    private val LEADING_STOP_PREFIX_REGEX = Regex(
        "^(stop\\s+(now|it|that|this|everything|the\\s+task|the\\s+agent|talking|speaking|right\\s+now)|abort\\b|cancel\\s+(that|it|this|the\\s+task|everything|now)|freeze\\b|never\\s*mind\\b|shut\\s+up\\b|hold\\s+on\\b)",
    )

    fun classify(transcript: String): VoiceClassification {
        val normalized = normalize(transcript)
        if (normalized.isEmpty()) return VoiceClassification.Command

        val withoutFillers = LEADING_FILLER_REGEX.replace(normalized, "").trim()
        if (withoutFillers in STANDALONE_STOP_PHRASES) {
            return VoiceClassification.EmergencyStop(withoutFillers)
        }

        val repeated = REPEATED_STOP_REGEX.find(normalized)?.value
        if (repeated != null) {
            return VoiceClassification.EmergencyStop(repeated)
        }

        val leading = LEADING_STOP_PREFIX_REGEX.find(withoutFillers)?.value
        if (leading != null) {
            return VoiceClassification.EmergencyStop(leading)
        }

        return VoiceClassification.Command
    }

    fun normalize(raw: String): String {
        val lowered = raw.lowercase()
        val noPunct = PUNCT_REGEX.replace(lowered, " ")
        return COLLAPSE_WS_REGEX.replace(noPunct, " ").trim()
    }
}
