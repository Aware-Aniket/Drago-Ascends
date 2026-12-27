package com.drago.ascends

import com.drago.ascends.audio.GeminiAudioTranscriber
import com.drago.ascends.audio.GeminiLiveTranscriber
import java.util.Base64
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.ByteString.Companion.encodeUtf8
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GeminiLiveTranscriberTest {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    @Test
    fun sendsHeaderAuthSetupJsonStreamsPcmChunksAndAssemblesTranscript() = runBlocking {
        val server = MockWebServer()
        val receivedFrames = java.util.Collections.synchronizedList(mutableListOf<String>())
        val setupCompleteSent = CompletableDeferred<Unit>()
        val allFramesCaptured = CompletableDeferred<Unit>()
        val serverHeaderKey = CompletableDeferred<String?>()
        val serverQueryKey = CompletableDeferred<String?>()

        server.enqueue(
            MockResponse().withWebSocketUpgrade(object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    serverHeaderKey.complete(response.request.header("x-goog-api-key"))
                    serverQueryKey.complete(response.request.url.queryParameter("key"))
                }

                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                    webSocket.close(1000, null)
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    receivedFrames.add(text)
                    val obj = json.parseToJsonElement(text).jsonObject
                    if (obj.containsKey("setup")) {
                        webSocket.send("""{"setupComplete":{}}""")
                        setupCompleteSent.complete(Unit)
                    } else if (obj["realtimeInput"]?.jsonObject?.get("audioStreamEnd")?.jsonPrimitive?.booleanOrNull == true) {
                        allFramesCaptured.complete(Unit)
                        // First segment as text frame, second segment as UTF-8 binary frame.
                        webSocket.send("""{"serverContent":{"inputTranscription":{"text":"  \"Open"}}}""")
                        webSocket.send(
                            """{"serverContent":{"inputTranscription":{"text":"YouTube\""},"turnComplete":true}}""".encodeUtf8(),
                        )
                    }
                }
            }),
        )
        server.start()
        try {
            val wsUrl = server.url("/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent")
                .toString()
                .replaceFirst("http://", "ws://")
            val transcriber = GeminiLiveTranscriber(wsUrl = wsUrl, utteranceTimeoutMs = 5000L)
            val fakeKey = "AIzaSyntheticLiveKey1234567890"
            // 2000 samples = 4000 bytes -> splits into 3200 + 800 byte chunks.
            val samples = ShortArray(2000) { idx -> (idx % 120).toShort() }

            val result = transcriber.transcribePcm(
                pcmSamples = samples,
                apiKey = fakeKey,
                modelId = "gemini-transcribe-live-1",
            )
            withTimeout(3000L) {
                setupCompleteSent.await()
                allFramesCaptured.await()
            }

            assertTrue("Expected success, got $result", result.isSuccess)
            assertEquals("Open YouTube", result.getOrNull())

            val req = server.takeRequest()
            assertNull("API key must NEVER appear in URL query string", req.requestUrl?.queryParameter("key"))
            assertEquals(fakeKey, req.getHeader("x-goog-api-key"))
            assertNull(serverQueryKey.await())

            // Verify setup frame schema.
            val setup = json.parseToJsonElement(receivedFrames.first()).jsonObject["setup"]!!.jsonObject
            assertEquals("models/gemini-transcribe-live-1", setup["model"]!!.jsonPrimitive.content)
            val modalities = setup["generationConfig"]!!.jsonObject["responseModalities"]!!.jsonArray
            assertEquals(listOf("TEXT"), modalities.map { it.jsonPrimitive.content })
            val langs = setup["inputAudioTranscription"]!!.jsonObject["languageCodes"]!!.jsonArray
            assertEquals(listOf("en-US"), langs.map { it.jsonPrimitive.content })

            // Verify two PCM chunks followed by audioStreamEnd: true.
            val audioFrames = receivedFrames.drop(1).map { json.parseToJsonElement(it).jsonObject }
            assertEquals(3, audioFrames.size)
            val fullBytes = GeminiLiveTranscriber.shortsToPcmBytes(samples)
            val chunk1 = audioFrames[0]["realtimeInput"]!!.jsonObject["audio"]!!.jsonObject
            val chunk2 = audioFrames[1]["realtimeInput"]!!.jsonObject["audio"]!!.jsonObject
            assertEquals("audio/pcm;rate=16000", chunk1["mimeType"]!!.jsonPrimitive.content)
            assertEquals(Base64.getEncoder().encodeToString(fullBytes.copyOfRange(0, 3200)), chunk1["data"]!!.jsonPrimitive.content)
            assertEquals(Base64.getEncoder().encodeToString(fullBytes.copyOfRange(3200, 4000)), chunk2["data"]!!.jsonPrimitive.content)
            assertEquals(true, audioFrames[2]["realtimeInput"]!!.jsonObject["audioStreamEnd"]!!.jsonPrimitive.booleanOrNull)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun returnsEmptyStringOnSilenceAndHandlesCancelActiveImmediately() = runBlocking {
        val server = MockWebServer()
        val cancelSocketOpened = CompletableDeferred<Unit>()
        // Response 1: silence -> turnComplete with no inputTranscription.
        server.enqueue(
            MockResponse().withWebSocketUpgrade(object : WebSocketListener() {
                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                    webSocket.close(1000, null)
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    val obj = json.parseToJsonElement(text).jsonObject
                    if (obj.containsKey("setup")) {
                        webSocket.send("""{"setupComplete":{}}""")
                    } else if (obj["realtimeInput"]?.jsonObject?.get("audioStreamEnd")?.jsonPrimitive?.booleanOrNull == true) {
                        webSocket.send("""{"serverContent":{"turnComplete":true}}""")
                    }
                }
            }),
        )
        // Response 2: hangs after setupComplete so cancelActive() aborts it cleanly.
        server.enqueue(
            MockResponse().withWebSocketUpgrade(object : WebSocketListener() {
                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                    webSocket.close(1000, null)
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    if (json.parseToJsonElement(text).jsonObject.containsKey("setup")) {
                        webSocket.send("""{"setupComplete":{}}""")
                        cancelSocketOpened.complete(Unit)
                    }
                }
            }),
        )
        server.start()
        try {
            val wsUrl = server.url("/ws/live").toString().replaceFirst("http://", "ws://")
            val transcriber = GeminiLiveTranscriber(wsUrl = wsUrl, utteranceTimeoutMs = 5000L)
            val samples = ShortArray(400) { 10 }

            val silenceRes = transcriber.transcribePcm(samples, apiKey = "AIzaSyntheticSilence12345678")
            assertTrue(silenceRes.isSuccess)
            assertEquals("", silenceRes.getOrNull())

            val pending = async {
                transcriber.transcribePcm(samples, apiKey = "AIzaSyntheticCancel123456789")
            }
            withTimeout(3000L) { cancelSocketOpened.await() }
            transcriber.cancelActive()
            val cancelRes = withTimeout(3000L) { pending.await() }
            assertTrue(cancelRes.isFailure)
            assertTrue(
                "Expected CancellationException on cancelActive(), got ${cancelRes.exceptionOrNull()}",
                cancelRes.exceptionOrNull() is CancellationException,
            )
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun scrubsSecretsClassifies404Vs429FallbackAndChecksRoutingHelper() = runBlocking {
        // Routing helper checks.
        assertTrue(GeminiLiveTranscriber.shouldUseLiveWs("gemini-transcribe-live-1"))
        assertTrue(GeminiLiveTranscriber.shouldUseLiveWs("gemini-3.5-transcribe-live"))
        assertFalse(GeminiLiveTranscriber.shouldUseLiveWs("gemini-3.5-flash-lite"))
        assertEquals("gemini-transcribe-live-1", GeminiLiveTranscriber.normalizeModelId("models/gemini-transcribe-live-1"))

        val server = MockWebServer()
        val fakeKey = "AIzaSyntheticLiveSecretXYZ123"
        // Response 1: HTTP 404 -> fallbackEligible = true.
        server.enqueue(MockResponse().setResponseCode(404).setBody("""{"error":"missing $fakeKey"}"""))
        // Response 2: HTTP 429 -> fallbackEligible = false (never storm REST on rate limit).
        server.enqueue(MockResponse().setResponseCode(429).setBody("""{"error":"quota hit for $fakeKey"}"""))
        // Response 3: in-band JSON error echoing key and AQ token -> scrubbed.
        server.enqueue(
            MockResponse().withWebSocketUpgrade(object : WebSocketListener() {
                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                    webSocket.close(1000, null)
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    if (json.parseToJsonElement(text).jsonObject.containsKey("setup")) {
                        webSocket.send(
                            """{"error":{"code":404,"status":"NOT_FOUND","message":"Model missing for $fakeKey and AQ.LiveSecretToken999"}}""",
                        )
                    }
                }
            }),
        )
        server.start()
        try {
            val wsUrl = server.url("/ws/live").toString().replaceFirst("http://", "ws://")
            val transcriber = GeminiLiveTranscriber(wsUrl = wsUrl, utteranceTimeoutMs = 5000L)
            val samples = ShortArray(200) { 1 }

            // Missing key check.
            val missing = transcriber.transcribePcm(samples, apiKey = "  ")
            assertEquals(GeminiAudioTranscriber.MISSING_KEY_MESSAGE, missing.exceptionOrNull()?.message)
            assertEquals(0, server.requestCount)

            val res404 = transcriber.transcribePcm(samples, apiKey = fakeKey)
            val err404 = res404.exceptionOrNull() as GeminiLiveTranscriber.LiveTranscriptionException
            assertEquals(404, err404.httpCode)
            assertTrue("404 must allow one-shot REST fallback", err404.fallbackEligible)
            assertFalse(err404.message!!.contains(fakeKey))

            val res429 = transcriber.transcribePcm(samples, apiKey = fakeKey)
            val err429 = res429.exceptionOrNull() as GeminiLiveTranscriber.LiveTranscriptionException
            assertEquals(429, err429.httpCode)
            assertFalse("429 must NOT fall back to REST", err429.fallbackEligible)
            assertFalse(err429.message!!.contains(fakeKey))

            val resInBand = transcriber.transcribePcm(samples, apiKey = fakeKey)
            val errInBand = resInBand.exceptionOrNull() as GeminiLiveTranscriber.LiveTranscriptionException
            assertTrue(errInBand.fallbackEligible)
            assertFalse(errInBand.message!!.contains(fakeKey))
            assertFalse(errInBand.message!!.contains("AQ.LiveSecretToken999"))
            assertTrue(errInBand.message!!.contains("404"))
            assertFalse(errInBand.message!!.contains("Model missing"))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun refusesUntrustedWebSocketsAndDisablesRedirectsForCredentialHeaders() = runBlocking {
        val samples = shortArrayOf(1, 2, 3)
        listOf("wss://other.example/live", "ws://generativelanguage.googleapis.com/live", "ws://localhost/?key=secret").forEach {
            val error = GeminiLiveTranscriber(wsUrl = it).transcribePcm(samples, "mock-key").exceptionOrNull()
            assertTrue(error is GeminiLiveTranscriber.LiveTranscriptionException && !error.fallbackEligible)
        }
        MockWebServer().use { server ->
            server.start()
            server.enqueue(MockResponse().setResponseCode(302).addHeader("Location", server.url("/other")))
            server.enqueue(MockResponse().setResponseCode(400))
            val client = GeminiLiveTranscriber(wsUrl = server.url("/live").toString().replaceFirst("http://", "ws://"))
            val failure = client.transcribePcm(samples, "mock-key").exceptionOrNull()
            assertTrue(failure is GeminiLiveTranscriber.LiveTranscriptionException && failure.httpCode == 302)
            assertEquals(1, server.requestCount)
        }
    }
}
