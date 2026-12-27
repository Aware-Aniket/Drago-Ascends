package com.drago.ascends

import com.drago.ascends.audio.GeminiAudioTranscriber
import com.drago.ascends.audio.PcmWavEncoder
import java.util.Base64
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GeminiAudioTranscriberTest {

    @Test
    fun sendsApiKeyHeaderAndWavInlineDataAndCleansTranscript() = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setBody(
                        """
                        {
                          "candidates": [
                            {
                              "content": {
                                "parts": [
                                  { "text": "  \"Open YouTube\"  " }
                                ]
                              }
                            }
                          ]
                        }
                        """.trimIndent(),
                    ),
            )
            val transcriber = GeminiAudioTranscriber(
                baseUrl = server.url("/").toString(),
            )
            val fakeKey = "AIzaSyntheticTestKey1234567890"
            val wav = PcmWavEncoder.encode(ByteArray(3200) { 1 })

            val result = transcriber.transcribeWav(
                wavBytes = wav,
                apiKey = fakeKey,
                modelId = "gemini-3.5-flash-lite",
            )
            assertTrue(result.isSuccess)
            assertEquals("Open YouTube", result.getOrNull())

            val req = server.takeRequest()
            assertEquals("POST", req.method)
            assertEquals("/v1beta/models/gemini-3.5-flash-lite:generateContent", req.path)
            assertNull("API key must NEVER be placed in URL query string", req.requestUrl?.queryParameter("key"))
            assertEquals(fakeKey, req.getHeader("x-goog-api-key"))

            val body = req.body.readUtf8()
            val expectedB64 = Base64.getEncoder().encodeToString(wav)
            assertTrue(body.contains("\"mimeType\":\"audio/wav\""))
            assertTrue(body.contains(expectedB64))
            assertTrue(body.contains("English device-control command"))
            assertTrue(body.contains("phone assistant"))
            assertTrue(body.contains("TV/video audio"))
            assertTrue(body.contains("side conversations"))
            assertTrue(body.contains("non-English chatter"))
            assertTrue(body.contains("muffled/unintelligible speech"))
            assertTrue(body.contains("Return an empty string"))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun handlesMissingKeyEmptyCandidateAndScrubsKeyFromHttpErrors() = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            val transcriber = GeminiAudioTranscriber(
                baseUrl = server.url("/").toString(),
            )
            val wav = PcmWavEncoder.encode(ByteArray(640) { 2 })

            val missing = transcriber.transcribeWav(wavBytes = wav, apiKey = "   ")
            assertTrue(missing.isFailure)
            assertEquals(GeminiAudioTranscriber.MISSING_KEY_MESSAGE, missing.exceptionOrNull()?.message)
            assertEquals(0, server.requestCount)

            val fakeKey = "AIzaSyntheticSecretKeyABCXYZ"
            server.enqueue(
                MockResponse()
                    .setResponseCode(429)
                    .setBody("""{"error":{"message":"Quota exceeded for key $fakeKey"}}"""),
            )
            val rateLimited = transcriber.transcribeWav(wavBytes = wav, apiKey = fakeKey)
            assertTrue(rateLimited.isFailure)
            val msg429 = rateLimited.exceptionOrNull()?.message.orEmpty()
            assertTrue(msg429.contains("429"))
            assertFalse(msg429.contains(fakeKey))

            server.enqueue(
                MockResponse()
                    .setResponseCode(500)
                    .setBody("""{"error":{"message":"Echo $fakeKey and AQ.SecretToken999"}}"""),
            )
            val err500 = transcriber.transcribeWav(wavBytes = wav, apiKey = fakeKey)
            val msg500 = err500.exceptionOrNull()?.message.orEmpty()
            assertFalse("Key must be scrubbed from error message", msg500.contains(fakeKey))
            assertFalse("AQ token must be scrubbed from error message", msg500.contains("AQ.SecretToken999"))
            assertTrue(msg500.contains("500"))
            assertFalse(msg500.contains("Echo"))

            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setBody("""{"candidates":[{"content":{"parts":[{"text":"   "}]}}]}"""),
            )
            val emptyRes = transcriber.transcribeWav(wavBytes = wav, apiKey = fakeKey)
            assertEquals("", emptyRes.getOrNull())
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun refusesUntrustedEndpointsUnsafeHeadersAndRedirectsWithoutSendingAnotherRequest() = runBlocking {
        val wav = PcmWavEncoder.encode(ByteArray(640))
        val model = GeminiAudioTranscriber.DEFAULT_MODEL_ID
        listOf("https://other.example", "http://generativelanguage.googleapis.com", "http://localhost/?key=secret").forEach {
            assertTrue(GeminiAudioTranscriber.buildGenerateContentUrl(it, model).isFailure)
        }
        MockWebServer().use { server ->
            server.start()
            val transcriber = GeminiAudioTranscriber(baseUrl = server.url("/").toString())
            val badKey = "mock\nsecret"
            assertTrue(transcriber.transcribeWav(wav, badKey).isFailure)
            assertEquals(0, server.requestCount)
            server.enqueue(MockResponse().setResponseCode(302).addHeader("Location", server.url("/other")))
            server.enqueue(MockResponse().setBody("{}"))
            val failure = transcriber.transcribeWav(wav, "test-key").exceptionOrNull()
            assertTrue(failure?.message?.contains("302") == true)
            assertEquals(1, server.requestCount)
        }
    }
}
