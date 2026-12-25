package com.skydive.mobileuse

import com.skydive.mobileuse.audio.ContinuousEngineMode
import com.skydive.mobileuse.audio.VoiceReplyFormatter
import com.skydive.mobileuse.audio.VoiceState
import com.skydive.mobileuse.audio.VoskModelStatus
import com.skydive.mobileuse.core.model.AgentAction
import com.skydive.mobileuse.core.model.AnnotationShape
import com.skydive.mobileuse.core.model.GlobalActionType
import com.skydive.mobileuse.core.model.ScreenAnnotation
import com.skydive.mobileuse.core.model.ScrollDirection
import com.skydive.mobileuse.orchestrator.OrchestratorConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceReplyFormatterTest {

    @Test
    fun prefersPlainAssistantTextAndTruncatesLongReplies() {
        assertEquals(
            "Opening Wi-Fi settings now.",
            VoiceReplyFormatter.formatSpokenReply(
                assistantText = "  Opening Wi-Fi settings now.  ",
                proposedAction = AgentAction.TapNode(2, "Wi-Fi"),
            ),
        )

        val longText = "A".repeat(300)
        val formatted = VoiceReplyFormatter.formatSpokenReply(longText, null, maxChars = 60)
        assertEquals(60, formatted.length)
        assertTrue(formatted.endsWith("…"))
    }

    @Test
    fun skipsJsonLikeAssistantTextAndFormatsEveryActionSafely() {
        assertEquals(
            "Tapping Wi-Fi.",
            VoiceReplyFormatter.formatSpokenReply(
                assistantText = """{"name":"tap_node","arguments":{"node_id":2}}""",
                proposedAction = AgentAction.TapNode(2, "Wi-Fi"),
            ),
        )
        assertEquals(
            "Tapping item 5.",
            VoiceReplyFormatter.formatSpokenReply(null, AgentAction.TapNode(5, null)),
        )
        assertEquals(
            "Tapping screen at 500 by 300.",
            VoiceReplyFormatter.formatSpokenReply(null, AgentAction.TapXY(500f, 300f, true)),
        )

        // TypeText must never read sensitive text aloud.
        val typeReply = VoiceReplyFormatter.formatSpokenReply(null, AgentAction.TypeText("secret123"))
        assertEquals("Typing text.", typeReply)
        assertFalse(typeReply.contains("secret123"))

        assertEquals(
            "Swiping on screen.",
            VoiceReplyFormatter.formatSpokenReply(null, AgentAction.Swipe(0f, 800f, 0f, 200f)),
        )
        assertEquals(
            "Scrolling down.",
            VoiceReplyFormatter.formatSpokenReply(null, AgentAction.Scroll(ScrollDirection.DOWN)),
        )
        assertEquals(
            "Pressing quick settings.",
            VoiceReplyFormatter.formatSpokenReply(null, AgentAction.GlobalAction(GlobalActionType.QUICK_SETTINGS)),
        )
        assertEquals(
            "Opening YouTube.",
            VoiceReplyFormatter.formatSpokenReply(null, AgentAction.OpenApp("YouTube")),
        )
        assertEquals(
            "Highlighting that on screen.",
            VoiceReplyFormatter.formatSpokenReply(
                null,
                AgentAction.AnnotateScreen(listOf(ScreenAnnotation(AnnotationShape.CIRCLE, 100f, 100f))),
            ),
        )
        assertEquals(
            "Waiting briefly.",
            VoiceReplyFormatter.formatSpokenReply(null, AgentAction.Wait(500L)),
        )
        assertEquals(
            "All set.",
            VoiceReplyFormatter.formatSpokenReply(null, AgentAction.Done("All set.")),
        )
        assertEquals("Done.", VoiceReplyFormatter.formatSpokenReply(null, null))
    }

    @Test
    fun mapsSpeechErrorsAndControlsOfflineFallbackPolicy() {
        assertTrue(VoiceReplyFormatter.mapSpeechErrorCode(VoiceReplyFormatter.ERROR_NO_MATCH).contains("recognize", true))
        assertTrue(VoiceReplyFormatter.mapSpeechErrorCode(VoiceReplyFormatter.ERROR_INSUFFICIENT_PERMISSIONS).contains("RECORD_AUDIO"))
        assertTrue(VoiceReplyFormatter.mapSpeechErrorCode(VoiceReplyFormatter.ERROR_LANGUAGE_UNAVAILABLE).contains("Offline", true))
        assertTrue(VoiceReplyFormatter.mapSpeechErrorCode(999).contains("999"))

        assertTrue(
            VoiceReplyFormatter.shouldFallbackToOnlineStt(
                VoiceReplyFormatter.ERROR_LANGUAGE_UNAVAILABLE,
                currentlyUsingOffline = true,
            ),
        )
        assertTrue(
            VoiceReplyFormatter.shouldFallbackToOnlineStt(
                VoiceReplyFormatter.ERROR_LANGUAGE_NOT_SUPPORTED,
                currentlyUsingOffline = true,
            ),
        )
        assertFalse(
            VoiceReplyFormatter.shouldFallbackToOnlineStt(
                VoiceReplyFormatter.ERROR_LANGUAGE_UNAVAILABLE,
                currentlyUsingOffline = false,
            ),
        )
        assertFalse(
            VoiceReplyFormatter.shouldFallbackToOnlineStt(
                VoiceReplyFormatter.ERROR_NO_MATCH,
                currentlyUsingOffline = true,
            ),
        )
    }

    @Test
    fun defaultsTtsMutedOffVoskStreamingAndNeverSuppressesSttWhenMuted() {
        val defaultState = VoiceState()
        assertEquals(3, ContinuousEngineMode.entries.size)
        assertEquals(ContinuousEngineMode.VOSK_STREAMING, defaultState.continuousEngineMode)
        assertEquals(VoskModelStatus.MISSING, defaultState.voskModelStatus)
        assertEquals(VoiceState.CLOUD_STT_LIVE_MODEL_ID, defaultState.cloudSttModelId)
        assertEquals("gemini-transcribe-live-1", VoiceState.CLOUD_STT_LIVE_MODEL_ID)
        assertEquals("gemini-3.5-flash-lite", VoiceState.DEFAULT_REST_CLOUD_STT_MODEL_ID)
        assertTrue(defaultState.ttsMuted)
        assertFalse(OrchestratorConfig().speakReplies)
        assertFalse(VoiceReplyFormatter.shouldSuppressSttForSpeak(ttsMuted = true, ttsReady = true))
        assertFalse(VoiceReplyFormatter.shouldSuppressSttForSpeak(ttsMuted = true, ttsReady = false))
        assertFalse(VoiceReplyFormatter.shouldSuppressSttForSpeak(ttsMuted = false, ttsReady = false))
        assertTrue(VoiceReplyFormatter.shouldSuppressSttForSpeak(ttsMuted = false, ttsReady = true))
    }
}
