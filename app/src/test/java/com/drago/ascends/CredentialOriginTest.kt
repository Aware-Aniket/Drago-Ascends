package com.drago.ascends

import com.drago.ascends.core.model.CloudApiPreset
import com.drago.ascends.core.security.credentialOrigin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CredentialOriginTest {
    @Test fun canonicalizesHostAndDefaultPortButSeparatesProviders() {
        assertEquals("https://example.org", credentialOrigin(" HTTPS://EXAMPLE.ORG:443/v1/ "))
        assertNotEquals(credentialOrigin("https://example.org"), credentialOrigin("https://example.org:8443"))
        val origins = CloudApiPreset.PRESETS.mapNotNull { credentialOrigin(it.baseUrl) }
        assertEquals(CloudApiPreset.PRESETS.size, origins.distinct().size)
        assertEquals("https://generativelanguage.googleapis.com", credentialOrigin(CloudApiPreset.GEMINI.baseUrl))
    }

    @Test fun rejectsInsecureAndAmbiguousInputs() {
        listOf(
            "http://example.org", "http://localhost", "https://name:pass@example.org",
            "https://example.org/?key=test", "https://example.org/#fragment", "not a URL",
        ).forEach { assertNull(it, credentialOrigin(it)) }
    }
}
