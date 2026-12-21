package com.skydive.mobileuse

import com.skydive.mobileuse.audio.VoiceClassification
import com.skydive.mobileuse.audio.VoiceCommandClassifier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceCommandClassifierTest {

    @Test
    fun matchesStandaloneFillerRepeatedAndLeadingEmergencyStopPhrases() {
        val stopUtterances = listOf(
            "stop",
            "STOP!",
            "okay stop",
            "please stop it",
            "stop now",
            "stop everything",
            "wait wait",
            "Wait, wait!",
            "hold on",
            "cancel",
            "cancel that",
            "abort",
            "abort now",
            "freeze",
            "never mind",
            "nevermind",
            "shut up",
            "quiet",
            "be quiet",
            "pause",
            "stop talking",
            "hey wait a second",
            "uh stop stop",
            "hold on please stop right now",
        )
        stopUtterances.forEach { utterance ->
            val res = VoiceCommandClassifier.classify(utterance)
            assertTrue("Expected EmergencyStop for '$utterance', got $res", res is VoiceClassification.EmergencyStop)
        }
    }

    @Test
    fun doesNotFalsePositiveOnNormalSearchAndActionCommands() {
        val normalCommands = listOf(
            "",
            "   ",
            "search stop motion",
            "search youtube for stop motion animation",
            "open stop watch",
            "find the nearest bus stop",
            "play don't stop believing",
            "open YouTube",
            "open Settings",
            "where is Wi-Fi",
            "cancel culture documentary",
            "stop motion tutorial",
            "search quiet hours in settings",
            "pause music please",
            "tap the wait button",
        )
        normalCommands.forEach { utterance ->
            val res = VoiceCommandClassifier.classify(utterance)
            assertEquals("Expected Command for '$utterance'", VoiceClassification.Command, res)
        }
    }
}
