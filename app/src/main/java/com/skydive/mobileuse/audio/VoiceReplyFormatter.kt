package com.skydive.mobileuse.audio

import com.skydive.mobileuse.core.model.AgentAction

/**
 * Pure-Kotlin helpers for formatting concise spoken replies and mapping SpeechRecognizer errors
 * without Android framework dependencies (100% JVM unit-testable).
 */
object VoiceReplyFormatter {

    // Mirror SpeechRecognizer.ERROR_* integer constants so JVM unit tests avoid android.jar stubs.
    const val ERROR_NETWORK_TIMEOUT = 1
    const val ERROR_NETWORK = 2
    const val ERROR_AUDIO = 3
    const val ERROR_SERVER = 4
    const val ERROR_CLIENT = 5
    const val ERROR_SPEECH_TIMEOUT = 6
    const val ERROR_NO_MATCH = 7
    const val ERROR_RECOGNIZER_BUSY = 8
    const val ERROR_INSUFFICIENT_PERMISSIONS = 9
    const val ERROR_TOO_MANY_REQUESTS = 10
    const val ERROR_SERVER_DISCONNECTED = 11
    const val ERROR_LANGUAGE_NOT_SUPPORTED = 12
    const val ERROR_LANGUAGE_UNAVAILABLE = 13

    private const val DEFAULT_MAX_CHARS = 220

    fun formatSpokenReply(
        assistantText: String?,
        proposedAction: AgentAction?,
        maxChars: Int = DEFAULT_MAX_CHARS,
    ): String {
        val cleanText = assistantText?.trim().orEmpty()
        if (cleanText.isNotEmpty() && !looksLikeJsonPayload(cleanText)) {
            return truncate(cleanText, maxChars)
        }

        val actionSummary = when (proposedAction) {
            is AgentAction.TapNode -> {
                val target = proposedAction.label?.trim()?.takeIf { it.isNotEmpty() }
                if (target != null) "Tapping $target." else "Tapping item ${proposedAction.nodeId}."
            }
            is AgentAction.TapSom -> {
                val target = proposedAction.label?.trim()?.takeIf { it.isNotEmpty() }
                if (target != null) "Tapping $target." else "Tapping mark ${proposedAction.markId}."
            }
            is AgentAction.TapXY ->
                "Tapping screen at ${proposedAction.x.toInt()} by ${proposedAction.y.toInt()}."
            is AgentAction.TypeText ->
                // Never read back raw typed text (could contain sensitive user input).
                "Typing text."
            is AgentAction.Swipe -> "Swiping on screen."
            is AgentAction.Scroll -> "Scrolling ${proposedAction.direction.name.lowercase()}."
            is AgentAction.GlobalAction ->
                "Pressing ${proposedAction.actionType.name.lowercase().replace('_', ' ')}."
            is AgentAction.OpenApp ->
                "Opening ${proposedAction.appName}."
            is AgentAction.AnnotateScreen -> "Highlighting that on screen."
            is AgentAction.Wait -> "Waiting briefly."
            is AgentAction.Done -> proposedAction.summary.trim().ifEmpty { "Done." }
            null -> "Done."
        }
        return truncate(actionSummary, maxChars)
    }

    fun mapSpeechErrorCode(errorCode: Int): String = when (errorCode) {
        ERROR_NETWORK_TIMEOUT -> "Speech recognition network timeout."
        ERROR_NETWORK -> "Speech recognition network error."
        ERROR_AUDIO -> "Microphone audio capture error."
        ERROR_SERVER -> "Speech recognition service error."
        ERROR_CLIENT -> "Speech recognizer client error."
        ERROR_SPEECH_TIMEOUT -> "No speech detected."
        ERROR_NO_MATCH -> "Could not recognize speech. Please try again."
        ERROR_RECOGNIZER_BUSY -> "Speech recognizer is busy."
        ERROR_INSUFFICIENT_PERMISSIONS -> "RECORD_AUDIO permission is required."
        ERROR_TOO_MANY_REQUESTS -> "Too many recognition requests."
        ERROR_SERVER_DISCONNECTED -> "Speech recognition service disconnected."
        ERROR_LANGUAGE_NOT_SUPPORTED -> "Offline language not supported."
        ERROR_LANGUAGE_UNAVAILABLE -> "Offline speech pack unavailable."
        else -> "Speech recognition error (code $errorCode)."
    }

    fun shouldSuppressSttForSpeak(
        ttsMuted: Boolean,
        ttsReady: Boolean,
    ): Boolean = !ttsMuted && ttsReady

    fun shouldFallbackToOnlineStt(
        errorCode: Int,
        currentlyUsingOffline: Boolean,
    ): Boolean = currentlyUsingOffline && errorCode in setOf(
        ERROR_LANGUAGE_UNAVAILABLE,
        ERROR_LANGUAGE_NOT_SUPPORTED,
        ERROR_SERVER_DISCONNECTED,
    )

    private fun looksLikeJsonPayload(text: String): Boolean =
        (text.startsWith('{') && text.endsWith('}')) ||
            (text.startsWith('[') && text.endsWith(']')) ||
            text.startsWith("```")

    private fun truncate(text: String, maxChars: Int): String {
        val safeMax = maxChars.coerceAtLeast(16)
        if (text.length <= safeMax) return text
        return text.take(safeMax - 1).trimEnd() + "…"
    }
}
