package com.drago.ascends

import com.drago.ascends.brain.BrainEvent
import com.drago.ascends.brain.BrainSessionConfig
import com.drago.ascends.brain.cloud.CloudOpenAiBrain
import com.drago.ascends.core.model.AgentAction
import com.drago.ascends.core.model.CloudApiPreset
import com.drago.ascends.core.model.EncodedScreenshotMeta
import com.drago.ascends.core.model.ScreenObservation
import com.drago.ascends.core.model.UiNodeSnapshot
import com.drago.ascends.orchestrator.TraceLogger
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CloudOpenAiBrainTest {

    private fun makeObservation(
        nodeCount: Int,
        base64: String? = "data:image/jpeg;base64,BBBB",
        secure: Boolean = false,
    ): ScreenObservation = ScreenObservation(
        timestampMs = 1000L,
        packageName = "com.android.launcher",
        screenWidthPx = 1220,
        screenHeightPx = 2712,
        densityDpi = 480,
        isContentSecureOrHidden = secure,
        nodes = List(nodeCount) { idx ->
            UiNodeSnapshot(id = idx, text = "Item $idx", isClickable = true)
        },
        screenshot = base64?.let {
            EncodedScreenshotMeta(widthPx = 540, heightPx = 1200, shortEdgePx = 540, base64Payload = it)
        },
    )

    @Test
    fun normalizesChatCompletionsUrlAcrossProviders() {
        assertEquals(
            "https://api.openai.com/v1/chat/completions",
            CloudOpenAiBrain.buildChatCompletionsUrl("https://api.openai.com/v1").getOrThrow().toString(),
        )
        assertEquals(
            "https://openrouter.ai/api/v1/chat/completions",
            CloudOpenAiBrain.buildChatCompletionsUrl("https://openrouter.ai/api/v1/").getOrThrow().toString(),
        )
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/openai/chat/completions",
            CloudOpenAiBrain.buildChatCompletionsUrl("https://generativelanguage.googleapis.com/v1beta/openai").getOrThrow().toString(),
        )
        assertEquals(
            "https://example.com/custom/chat/completions",
            CloudOpenAiBrain.buildChatCompletionsUrl("https://example.com/custom/chat/completions").getOrThrow().toString(),
        )
    }

    @Test
    fun sendsBearerHeaderNineToolsOpenAppJsonAndImageUrlGating() = runTest {
        val server = MockWebServer()
        server.enqueue(
            MockResponse().setResponseCode(200)
                .setHeader("Content-Type", "application/json")
                .setBody(
                    """
                    {
                      "choices": [{
                        "message": {
                          "role": "assistant",
                          "content": "",
                          "tool_calls": [{
                            "id": "call_open",
                            "type": "function",
                            "function": {
                              "name": "open_app",
                              "arguments": "{\"app_name\":\"YouTube\"}"
                            }
                          }]
                        }
                      }],
                      "usage": { "prompt_tokens": 90, "completion_tokens": 12 }
                    }
                    """.trimIndent(),
                ),
        )
        // Second turn with FLAG_SECURE must NOT attach image_url.
        server.enqueue(
            MockResponse().setResponseCode(200)
                .setHeader("Content-Type", "application/json")
                .setBody(
                    """
                    {
                      "choices": [{
                        "message": {
                          "role": "assistant",
                          "content": "",
                          "tool_calls": [{
                            "id": "call_done",
                            "type": "function",
                            "function": {
                              "name": "done",
                              "arguments": "{\"summary\":\"Done\"}"
                            }
                          }]
                        }
                      }]
                    }
                    """.trimIndent(),
                ),
        )
        server.start()

        val testSecret = "sk-test-super-secret-123456"
        try {
            val brain = CloudOpenAiBrain(logger = {})
            val events = mutableListOf<BrainEvent>()
            val collector = backgroundScope.launch(start = CoroutineStart.UNDISPATCHED) {
                brain.events.collect { events += it }
            }

            brain.startSession(
                BrainSessionConfig(
                    baseUrl = server.url("/v1").toString(),
                    modelId = "gpt-4o-mini",
                    visionModeEnabled = true,
                    apiKey = testSecret,
                ),
            )
            brain.runTurn("Open YouTube", makeObservation(nodeCount = 2, secure = false))
            brain.runTurn("Finish", makeObservation(nodeCount = 2, secure = true))
            testScheduler.advanceUntilIdle()

            val req1 = server.takeRequest()
            assertEquals("/v1/chat/completions", req1.path)
            assertEquals("Bearer $testSecret", req1.getHeader("Authorization"))
            val body1 = Json.parseToJsonElement(req1.body.readUtf8()).jsonObject
            assertEquals(9, body1["tools"]!!.jsonArray.size)
            val userContent1 = body1["messages"]!!.jsonArray[1].jsonObject["content"] as JsonArray
            assertEquals("image_url", userContent1[1].jsonObject["type"]!!.let { (it as JsonPrimitive).content })

            val req2 = server.takeRequest()
            val body2 = Json.parseToJsonElement(req2.body.readUtf8()).jsonObject
            // Static system prompt + tool schema prefix must stay identical across turns for Adaption caching.
            assertEquals(body1["tools"], body2["tools"])
            assertEquals(body1["messages"]!!.jsonArray[0], body2["messages"]!!.jsonArray[0])
            val msgs2 = body2["messages"]!!.jsonArray
            val assistantRecord = msgs2.firstOrNull {
                (it.jsonObject["role"] as? JsonPrimitive)?.content == "assistant"
            }?.jsonObject
            assertNotNull(assistantRecord)
            assertEquals("[Called tool: open_app]", (assistantRecord!!["content"] as JsonPrimitive).content)
            val latestUserContent = msgs2.last().jsonObject["content"]
            assertTrue("Expected text-only content under FLAG_SECURE, got $latestUserContent", latestUserContent is JsonPrimitive)
            assertFalse(latestUserContent.toString().contains("Item 0"))

            val actions = events.filterIsInstance<BrainEvent.ActionProposed>().map { it.action }
            assertEquals(listOf(AgentAction.OpenApp("YouTube"), AgentAction.Done("Done")), actions)

            collector.cancel()
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun parsesSseStreamingToolCallsCleanly() = runTest {
        val server = MockWebServer()
        val sse = buildString {
            appendLine("""data: {"choices":[{"delta":{"tool_calls":[{"index":0,"id":"c1","function":{"name":"tap_","arguments":"{\"node_"}}]}}]}""")
            appendLine("""data: {"choices":[{"delta":{"tool_calls":[{"index":0,"function":{"name":"node","arguments":"id\":3,\"label\":\"Wi-Fi\"}"}}]}}]}""")
            appendLine("""data: {"usage":{"prompt_tokens":50,"completion_tokens":8}}""")
            appendLine("""data: [DONE]""")
        }
        server.enqueue(
            MockResponse().setResponseCode(200)
                .setHeader("Content-Type", "text/event-stream")
                .setBody(sse),
        )
        server.start()

        try {
            val brain = CloudOpenAiBrain(logger = {})
            val events = mutableListOf<BrainEvent>()
            val collector = backgroundScope.launch(start = CoroutineStart.UNDISPATCHED) {
                brain.events.collect { events += it }
            }
            brain.startSession(BrainSessionConfig(baseUrl = server.url("/v1").toString(), modelId = "gemini-2.5-flash", apiKey = "AIzaSyFakeKey12345"))
            brain.runTurn("Tap Wi-Fi", makeObservation(5))
            testScheduler.advanceUntilIdle()

            val action = events.filterIsInstance<BrainEvent.ActionProposed>().single()
            assertEquals(AgentAction.TapNode(3, "Wi-Fi"), action.action)
            val telemetry = events.filterIsInstance<BrainEvent.TurnTelemetry>().single()
            assertEquals(50, telemetry.promptEvalCount)
            assertEquals(8, telemetry.evalCount)
            collector.cancel()
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun interruptedStreamingResponsesNeverProposeAnAction() = runTest {
        MockWebServer().use { server ->
            val partial = """data: {"choices":[{"delta":{"tool_calls":[{"index":0,"function":{"name":"tap_node","arguments":"{\"node_id\":3}"}}]}}]}"""
            server.enqueue(MockResponse().setHeader("Content-Type", "text/event-stream").setBody(partial + "\n"))
            server.start()
            val brain = CloudOpenAiBrain(logger = {})
            val events = mutableListOf<BrainEvent>()
            backgroundScope.launch(start = CoroutineStart.UNDISPATCHED) {
                brain.events.collect { events += it }
            }
            brain.startSession(BrainSessionConfig(baseUrl = server.url("/v1").toString(), apiKey = "mock"))
            brain.runTurn("Tap Wi-Fi", makeObservation(5))
            testScheduler.runCurrent()
            assertTrue(events.any { it is BrainEvent.Error })
            assertTrue(events.none { it is BrainEvent.ActionProposed })
        }
    }

    @Test
    fun neverLeaksApiKeyInErrorsOrTraceScrubber() = runTest {
        val secretKey = "sk-proj-TOPSECRET999888"
        val server = MockWebServer()
        server.enqueue(
            MockResponse().setResponseCode(401)
                .setBody("""{"error":{"message":"Incorrect API key provided: $secretKey with Bearer $secretKey"}}"""),
        )
        server.start()

        try {
            val brain = CloudOpenAiBrain(logger = {})
            val events = mutableListOf<BrainEvent>()
            val collector = backgroundScope.launch(start = CoroutineStart.UNDISPATCHED) {
                brain.events.collect { events += it }
            }
            brain.startSession(BrainSessionConfig(baseUrl = server.url("/v1").toString(), modelId = "gpt-4o-mini", apiKey = secretKey))
            brain.runTurn("Test 401", makeObservation(5))
            testScheduler.advanceUntilIdle()

            val error = events.filterIsInstance<BrainEvent.Error>().single()
            assertFalse("API key leaked in BrainEvent.Error: ${error.message}", error.message.contains(secretKey))
            assertTrue(error.message.contains("401"))
            assertFalse(error.message.contains("Incorrect API key provided"))

            val scrubbedTrace = TraceLogger.scrubSecretsAndMedia("err Bearer $secretKey key=AIzaSyAbCdEf123456")
            assertFalse(scrubbedTrace.contains(secretKey))
            assertFalse(scrubbedTrace.contains("AIzaSyAbCdEf123456"))
            assertTrue(scrubbedTrace.contains("[REDACTED_SECRET]"))
            collector.cancel()
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun rejectsUnencryptedOrAmbiguousRemoteEndpoints() {
        listOf(
            "http://api.example.com/v1",
            "http://localhost.example.com/v1",
            "http://127.0.0.1@remote.example/v1",
            "https://name:password@example.com/v1",
            "https://example.com/v1?key=private",
            "https://example.com/v1#fragment",
            "https://example.com/\r\nv1",
            "https://example.com\\@remote.example/v1",
        ).forEach { value ->
            assertTrue(value, CloudOpenAiBrain.buildChatCompletionsUrl(value).isFailure)
        }
        assertTrue(CloudOpenAiBrain.buildChatCompletionsUrl("http://localhost:5000/v1").isSuccess)
        assertTrue(CloudOpenAiBrain.buildChatCompletionsUrl("http://127.0.0.1:5000/v1").isSuccess)
    }

    @Test
    fun validatesKeyBeforeBuildingHeadersAndDoesNotFollowRedirectsOrMistakeHtmlForSuccess() = runTest {
        MockWebServer().use { server ->
            server.start()
            val endpoint = server.url("/v1").toString()
            val brain = CloudOpenAiBrain(logger = {})
            val badKey = "token\r\nInvalid: header"
            val rejected = brain.testConnection(endpoint, "demo", badKey)
            assertTrue(rejected.isFailure)
            assertFalse(rejected.exceptionOrNull().toString().contains("token"))
            assertEquals(0, server.requestCount)

            server.enqueue(MockResponse().setResponseCode(302).addHeader("Location", server.url("/login")))
            server.enqueue(MockResponse().setBody("<html>Sign in</html>"))
            server.enqueue(MockResponse().setBody("""{"choices":[{"message":{"content":"OK"}}]}"""))
            val key = "AQ.mock.key-with_underscore"
            assertTrue(brain.testConnection(endpoint, "demo", key).isFailure)
            assertEquals(1, server.requestCount)
            assertTrue(brain.testConnection(endpoint, "demo", key).isFailure)
            assertTrue(brain.testConnection(endpoint, "demo", key).isSuccess)
            assertEquals("Bearer $key", server.takeRequest().getHeader("Authorization"))
        }
    }

    @Test
    fun scrubsMultipleCredentialFormatsWithoutNeedingTheConfiguredKey() {
        val keys = listOf("AQ.mock.part-1_2-", "AIzaFake_Test-", "gsk_Fake_Key", "sk-fake-key", "Bearer custom.token")
        val result = CloudOpenAiBrain.scrubApiKey(keys.joinToString(", "), null)
        assertEquals(List(keys.size) { "[REDACTED_KEY]" }.joinToString(", "), result)
        assertFalse(BrainSessionConfig(apiKey = "private-value").toString().contains("private-value"))
    }

    @Test
    fun includesAdaptionPresetAndUpdatedGeminiDefault() {
        val gemini = CloudApiPreset.PRESETS.first { it.label == "Gemini" }
        assertEquals("gemini-3.5-flash-lite", gemini.defaultModel)
        assertEquals("https://generativelanguage.googleapis.com/v1beta/openai", gemini.baseUrl)

        val adaption = CloudApiPreset.PRESETS.first { it.label == "Adaption" }
        assertEquals("https://api.prod.adaptionlabs.ai/api/v1", adaption.baseUrl)
        assertEquals("qwen4-35b-a3b", adaption.defaultModel)
        assertEquals(
            "https://api.prod.adaptionlabs.ai/api/v1/chat/completions",
            CloudOpenAiBrain.buildChatCompletionsUrl(adaption.baseUrl).getOrThrow().toString(),
        )
    }
}
