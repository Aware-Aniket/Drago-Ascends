package com.drago.ascends.core.security

import com.drago.ascends.core.network.ModelEndpoint

// Use the same parser as the HTTP client. Paths can change without crossing a trust boundary.
fun credentialOrigin(baseUrl: String): String? {
    val url = ModelEndpoint.cloudChat(baseUrl).getOrNull()?.takeIf { it.isHttps } ?: return null
    return url.newBuilder().encodedPath("/").build().toString().removeSuffix("/")
}
