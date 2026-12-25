package com.skydive.mobileuse.core.modelhub

import java.util.Locale
import kotlinx.serialization.json.Json

/**
 * Pure-Kotlin helpers for parsing the extensible JSON catalog, validating download URLs,
 * checking device RAM eligibility, and merging side-loaded local `.litertlm` files.
 */
object ModelCatalogRepository {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    fun parseCatalog(rawJson: String): Result<ModelCatalog> = runCatching {
        val parsed = json.decodeFromString<ModelCatalog>(rawJson)
        val sanitized = parsed.models.filter { entry ->
            entry.id.isNotBlank() &&
                entry.displayName.isNotBlank() &&
                isSafeFileName(entry.fileName)
        }
        parsed.copy(models = sanitized)
    }

    fun isSafeFileName(fileName: String): Boolean {
        val clean = fileName.trim()
        if (clean.isEmpty()) return false
        if (clean.contains('/') || clean.contains('\\') || clean.contains("..")) return false
        return true
    }

    fun isValidDownloadUrl(url: String): Boolean {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return false
        return trimmed.startsWith("https://", ignoreCase = true)
    }

    fun canDirectDownload(entry: ModelCatalogEntry): Boolean =
        entry.enabledForDirectDownload && isValidDownloadUrl(entry.downloadUrl)

    fun evaluateRamEligibility(entry: ModelCatalogEntry, totalDeviceRamGb: Int): Pair<Boolean, String?> {
        if (totalDeviceRamGb <= 0) return true to null
        if (totalDeviceRamGb >= entry.minDeviceRamGb) return true to null
        return false to "Needs ~${entry.minDeviceRamGb} GB RAM (device has ~${totalDeviceRamGb} GB)"
    }

    fun filterByCategory(
        items: List<ModelItemState>,
        category: ModelCategory?,
    ): List<ModelItemState> = if (category == null) {
        items
    } else {
        items.filter { it.entry.category == category }
    }

    fun buildCustomLocalEntries(
        existingFileNames: Set<String>,
        localLitertlmFiles: List<Pair<String, Long>>,
    ): List<ModelCatalogEntry> {
        val known = existingFileNames.map { it.lowercase(Locale.ROOT) }.toSet()
        return localLitertlmFiles
            .filter { (name, _) ->
                name.endsWith(".${ModelCatalogEntry.FORMAT_LITERTLM}", ignoreCase = true) &&
                    name.lowercase(Locale.ROOT) !in known &&
                    isSafeFileName(name)
            }
            .sortedBy { it.first.lowercase(Locale.ROOT) }
            .map { (fileName, sizeBytes) ->
                val baseName = fileName.removeSuffix(".${ModelCatalogEntry.FORMAT_LITERTLM}")
                val safeId = "local-" + baseName.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9._-]+"), "-")
                ModelCatalogEntry(
                    id = safeId,
                    displayName = baseName,
                    family = "Custom Local",
                    parameterCountLabel = "Local file",
                    category = ModelCategory.AGENT_LLM,
                    description = "Detected locally inside the app's models directory.",
                    format = ModelCatalogEntry.FORMAT_LITERTLM,
                    downloadUrl = "",
                    fileName = fileName,
                    sizeBytes = sizeBytes,
                    estimatedPeakRamMb = 0,
                    minDeviceRamGb = 4,
                    supportsVision = false,
                    supportsToolCalling = true,
                    licenseName = "User-supplied",
                    enabledForDirectDownload = false,
                    tags = listOf("local", "custom"),
                )
            }
    }

    fun formatBytes(bytes: Long): String {
        if (bytes <= 0L) return "Size unknown"
        val kb = 1024.0
        val mb = kb * 1024.0
        val gb = mb * 1024.0
        return when {
            bytes >= gb -> String.format(Locale.US, "%.2f GB", bytes / gb)
            bytes >= mb -> String.format(Locale.US, "%.0f MB", bytes / mb)
            bytes >= kb -> String.format(Locale.US, "%.0f KB", bytes / kb)
            else -> "$bytes B"
        }
    }
}
