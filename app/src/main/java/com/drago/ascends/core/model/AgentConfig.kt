package com.drago.ascends.core.model

/**
 * Inter-gesture pacing presets controlling delay between consecutive executed actions.
 */
enum class GesturePacing(
    val delayMs: Long,
    val label: String,
    val description: String,
) {
    FAST(
        delayMs = 150L,
        label = "Fast (150 ms)",
        description = "Minimal delay between gestures for rapid execution.",
    ),
    SUPERVISED(
        delayMs = 1200L,
        label = "Supervised (1200 ms)",
        description = "Extra pause between gestures so you can inspect and intervene.",
    ),
}

enum class BrainProviderMode(
    val label: String,
    val chipLabel: String,
) {
    LOCAL_OLLAMA("Local Ollama", "Local"),
    CLOUD_API("Cloud API", "API"),
}

data class CloudApiPreset(
    val label: String,
    val baseUrl: String,
    val defaultModel: String,
) {
    companion object {
        val GEMINI = CloudApiPreset(
            label = "Gemini",
            baseUrl = "https://generativelanguage.googleapis.com/v1beta/openai",
            defaultModel = "gemini-3.5-flash-lite",
        )
        val PRESETS = listOf(
            GEMINI,
            CloudApiPreset(
                label = "Adaption",
                baseUrl = "https://api.prod.adaptionlabs.ai/api/v1",
                defaultModel = "qwen4-35b-a3b",
            ),
            CloudApiPreset(
                label = "OpenRouter",
                baseUrl = "https://openrouter.ai/api/v1",
                defaultModel = "google/gemini-2.5-flash",
            ),
            CloudApiPreset(
                label = "OpenAI",
                baseUrl = "https://api.openai.com/v1",
                defaultModel = "gpt-4o-mini",
            ),
            CloudApiPreset(
                label = "Groq",
                baseUrl = "https://api.groq.com/openai/v1",
                defaultModel = "meta-llama/llama-4-scout-17b-16e-instruct",
            ),
        )
        val DEFAULT = PRESETS.first()
    }
}

data class ServerConfig(
    val baseUrl: String = DEFAULT_OLLAMA_BASE_URL,
    val modelId: String = DEFAULT_MODEL_ID,
    val pacing: GesturePacing = GesturePacing.SUPERVISED,
    val providerMode: BrainProviderMode = BrainProviderMode.LOCAL_OLLAMA,
) {
    companion object {
        const val DEFAULT_OLLAMA_BASE_URL = "http://127.0.0.1:11434"
        const val DEFAULT_MODEL_ID = "qwen3.5:4b"
        val SUGGESTED_MODELS = listOf("qwen3.5:4b", "qwen3-vl:4b")
    }
}
