package com.skydive.mobileuse.core.modelhub

import kotlinx.serialization.Serializable

@Serializable
enum class ModelCategory(val label: String) {
    SMALL_AGENTIC("Sub-1B Agentic"),
    AGENT_LLM("Text LLM"),
    AGENT_VLM("Vision + Text"),
}

@Serializable
enum class ModelAccelerator(val label: String) {
    GPU("GPU"),
    CPU("CPU"),
    NPU("NPU"),
}

/**
 * Extensible catalog entry describing any downloadable or locally imported on-device model.
 * Mirrors the flexible allowlist concept used by Google AI Edge Gallery so maintainers can
 * add Gemma, Qwen, FunctionGemma, LFM, or sub-1B custom agentic models strictly via JSON.
 */
@Serializable
data class ModelCatalogEntry(
    val id: String,
    val displayName: String,
    val family: String = "Custom",
    val parameterCountLabel: String = "",
    val category: ModelCategory = ModelCategory.AGENT_LLM,
    val description: String = "",
    val format: String = FORMAT_LITERTLM,
    val downloadUrl: String = "",
    val fileName: String,
    val sizeBytes: Long = 0L,
    val estimatedPeakRamMb: Int = 0,
    val minDeviceRamGb: Int = 4,
    val supportsVision: Boolean = false,
    val supportsToolCalling: Boolean = true,
    val supportsThinking: Boolean = false,
    val requiresHfToken: Boolean = false,
    val defaultTopK: Int = 40,
    val defaultTopP: Double = 0.95,
    val defaultTemperature: Double = 0.2,
    val defaultMaxTokens: Int = 1024,
    val preferredAccelerator: ModelAccelerator = ModelAccelerator.GPU,
    val licenseName: String = "Unknown",
    val licenseUrl: String = "",
    val recommended: Boolean = false,
    val enabledForDirectDownload: Boolean = true,
    val sha256: String? = null,
    val tags: List<String> = emptyList(),
) {
    companion object {
        const val FORMAT_LITERTLM = "litertlm"
    }
}

@Serializable
data class ModelCatalog(
    val schemaVersion: Int = 1,
    val catalogNote: String = "",
    val models: List<ModelCatalogEntry> = emptyList(),
)

enum class ModelDownloadStatus(val label: String) {
    NOT_DOWNLOADED("Not downloaded"),
    IMPORT_ONLY("Import local file"),
    DOWNLOADING("Downloading"),
    VERIFYING("Verifying"),
    READY("Ready"),
    FAILED("Error"),
}

data class ModelItemState(
    val entry: ModelCatalogEntry,
    val status: ModelDownloadStatus = ModelDownloadStatus.NOT_DOWNLOADED,
    val progressPercent: Int = 0,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = entry.sizeBytes,
    val localPath: String? = null,
    val isCustomLocalFile: Boolean = false,
    val ramEligible: Boolean = true,
    val ramWarning: String? = null,
    val isSelected: Boolean = false,
    val errorMessage: String? = null,
)

data class ModelHubSnapshot(
    val catalogSource: String = "Bundled catalog",
    val customCatalogUrl: String = "",
    val deviceRamGb: Int = 0,
    val freeStorageBytes: Long = 0L,
    val modelsDirPath: String = "",
    val selectedModelId: String? = null,
    val hasHfToken: Boolean = false,
    val refreshingCatalog: Boolean = false,
    val statusMessage: String? = null,
    val items: List<ModelItemState> = emptyList(),
) {
    val selectedReadyModel: ModelItemState?
        get() = items.firstOrNull { it.entry.id == selectedModelId && it.status == ModelDownloadStatus.READY }
            ?: items.firstOrNull { it.status == ModelDownloadStatus.READY }
}
