package com.drago.ascends

import com.drago.ascends.core.network.OllamaHealthClient
import com.drago.ascends.brain.laptop.LaptopOllamaBrain
import com.drago.ascends.core.network.OllamaPingResult
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OllamaHealthClientTest {

    @Test
    fun buildTagsUrlNormalizesBaseUrls() {
        assertEquals(
            "http://127.0.0.1:11434/api/tags",
            OllamaHealthClient.buildTagsUrl("http://127.0.0.1:11434").getOrThrow().toString(),
        )
        assertEquals(
            "http://127.0.0.1:11434/api/tags",
            OllamaHealthClient.buildTagsUrl("http://127.0.0.1:11434/").getOrThrow().toString(),
        )
        assertEquals(
            "http://127.0.0.1:11434/api/tags",
            OllamaHealthClient.buildTagsUrl("http://127.0.0.1:11434/v1").getOrThrow().toString(),
        )
        assertEquals(
            "http://127.0.0.1:11434/api/tags",
            OllamaHealthClient.buildTagsUrl("  http://127.0.0.1:11434/v1/  ").getOrThrow().toString(),
        )
        assertEquals(
            "https://192.168.1.42:11434/api/tags",
            OllamaHealthClient.buildTagsUrl("https://192.168.1.42:11434/v1?foo=bar#baz").getOrThrow().toString(),
        )
    }

    @Test
    fun probeAndChatUseTheSameTransportAndPrefix() {
        listOf("http://192.168.1.42:11434", "http://localhost.evil", "https://user:private@host").forEach {
            assertTrue(OllamaHealthClient.buildTagsUrl(it).isFailure)
            assertTrue(LaptopOllamaBrain.buildChatUrl(it).isFailure)
        }
        val base = "https://server.example/prefix"
        listOf("", "/v1", "/api/tags/", "/api/chat").forEach { suffix ->
            assertEquals("$base/api/tags", OllamaHealthClient.buildTagsUrl(base + suffix).getOrThrow().toString())
            assertEquals("$base/api/chat", LaptopOllamaBrain.buildChatUrl(base + suffix).getOrThrow().toString())
        }
    }

    @Test
    fun buildTagsUrlRejectsInvalidInputs() {
        assertTrue(OllamaHealthClient.buildTagsUrl("").isFailure)
        assertTrue(OllamaHealthClient.buildTagsUrl("   ").isFailure)
        assertTrue(OllamaHealthClient.buildTagsUrl("ftp://127.0.0.1:11434").isFailure)
        assertTrue(OllamaHealthClient.buildTagsUrl("not a url").isFailure)
    }

    @Test
    fun targetModelMatchingAvoidsFalsePrefixMatches() {
        val models = listOf("qwen3.5:4b-instruct", "gemma4:e2b", "llama3:latest")
        assertFalse(OllamaHealthClient.isTargetModelPresent(models, "qwen3.5:4b"))
        assertTrue(OllamaHealthClient.isTargetModelPresent(models, "qwen3.5:4b-instruct"))
        assertTrue(OllamaHealthClient.isTargetModelPresent(models, "LLAMA3"))
        assertFalse(OllamaHealthClient.isTargetModelPresent(models, ""))
    }

    @Test
    fun pingTagsReturnsSuccessWhenTargetModelInstalled() = runTest {
        val server = MockWebServer()
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """
                    {
                      "models": [
                        {
                          "name": "qwen3.5:4b",
                          "model": "qwen3.5:4b",
                          "size": 3324173934,
                          "details": { "family": "qwen35", "parameter_size": "4.2B" },
                          "capabilities": ["completion", "vision", "tools", "thinking"]
                        }
                      ]
                    }
                    """.trimIndent(),
                ),
        )
        server.start()
        try {
            val client = OllamaHealthClient()
            val result = client.pingTags(server.url("/v1").toString(), "qwen3.5:4b")
            val request = server.takeRequest()
            assertEquals("/api/tags", request.path)

            assertTrue(result is OllamaPingResult.Success)
            val success = result as OllamaPingResult.Success
            assertEquals(listOf("qwen3.5:4b"), success.models)
            assertTrue(success.targetModelFound)
            assertTrue(success.latencyMs >= 0L)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun pingTagsReportsTargetModelMissing() = runTest {
        val server = MockWebServer()
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"models":[{"name":"qwen3.5:4b"}]}"""),
        )
        server.start()
        try {
            val client = OllamaHealthClient()
            val result = client.pingTags(server.url("/").toString(), "qwen3-vl:4b")
            assertTrue(result is OllamaPingResult.Success)
            val success = result as OllamaPingResult.Success
            assertFalse(success.targetModelFound)
            assertEquals("qwen3-vl:4b", success.targetModel)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun pingTagsReportsHttpErrorAndMalformedJson() = runTest {
        val server = MockWebServer()
        server.enqueue(MockResponse().setResponseCode(500).setBody("boom"))
        server.enqueue(MockResponse().setResponseCode(200).setBody("{not valid json"))
        server.start()
        try {
            val client = OllamaHealthClient()
            val errorResult = client.pingTags(server.url("/").toString(), "qwen3.5:4b")
            assertTrue(errorResult is OllamaPingResult.Failure)
            assertEquals(500, (errorResult as OllamaPingResult.Failure).httpCode)

            val parseFailure = client.pingTags(server.url("/").toString(), "qwen3.5:4b")
            assertTrue(parseFailure is OllamaPingResult.Failure)
            assertTrue((parseFailure as OllamaPingResult.Failure).message.contains("Invalid JSON"))
        } finally {
            server.shutdown()
        }
    }
}
