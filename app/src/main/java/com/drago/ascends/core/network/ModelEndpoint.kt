package com.drago.ascends.core.network

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** Keep probes and inference on the same, explicitly configured origin. */
internal object ModelEndpoint {
    private val loopback = setOf("127.0.0.1", "localhost")

    private fun parse(raw: String): HttpUrl {
        val value = raw.trim()
        require(value.startsWith("https://", true) || value.startsWith("http://", true)) {
            "Enter a full URL beginning with https://."
        }
        require(value.none { it.isWhitespace() || it.isISOControl() || it == '\\' }) {
            "Remove spaces, line breaks and backslashes from the URL."
        }
        val url = requireNotNull(value.toHttpUrlOrNull()) { "Enter a valid server URL." }
        require(url.isHttps || url.host in loopback) {
            "Use HTTPS for remote servers. HTTP is available only on 127.0.0.1 or localhost."
        }
        require(url.username.isEmpty() && url.password.isEmpty()) {
            "Remove credentials from the URL."
        }
        return url
    }

    fun cloudChat(raw: String): Result<HttpUrl> = runCatching {
        val base = parse(raw)
        require(base.query == null && base.fragment == null) {
            "Use a base URL without query parameters or a fragment. Enter the key separately."
        }
        val path = base.encodedPath.trimEnd('/')
        val endpoint = if (path.endsWith("/chat/completions", ignoreCase = true)) path else "$path/chat/completions"
        base.newBuilder().encodedPath(endpoint).build()
    }

    /** The voice key is separate from custom AI providers. Never send it to another host. */
    fun gemini(raw: String, webSocket: Boolean = false): HttpUrl? {
        val value = raw.trim()
        val httpUrl = when {
            !webSocket -> value
            value.startsWith("wss://", true) -> "https://" + value.drop(6)
            value.startsWith("ws://", true) -> "http://" + value.drop(5)
            else -> return null
        }
        val url = runCatching { parse(httpUrl) }.getOrNull() ?: return null
        if (url.query != null || url.fragment != null) return null
        if (url.host in loopback) return url
        return url.takeIf { it.isHttps && it.host == "generativelanguage.googleapis.com" && it.port == 443 }
    }

    fun ollama(raw: String, method: String): Result<HttpUrl> = runCatching {
        val base = parse(raw)
        val path = base.encodedPath.trimEnd('/')
        val prefix = when {
            path.endsWith("/v1", ignoreCase = true) -> path.dropLast(3)
            path.endsWith("/api/chat") || path.endsWith("/api/tags") -> path.dropLast(9)
            else -> path
        }
        base.newBuilder().query(null).fragment(null).encodedPath("$prefix/api/$method").build()
    }
}
