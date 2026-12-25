package com.skydive.mobileuse.core.modelhub

import android.app.ActivityManager
import android.content.Context
import android.os.StatFs
import android.util.Log
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Manages the extensible on-device model catalog, resumable HTTPS downloads into `filesDir/models`,
 * optional SHA-256 verification, custom side-loaded `.litertlm` discovery, and selected model state.
 *
 * Reference prototype: downloads large weights outside the APK and supports optional in-memory
 * Hugging Face Bearer tokens for gated repos (never persisted to logs or trace files).
 */
class OnDeviceModelManager(
    context: Context,
    private val httpClient: OkHttpClient = defaultHttpClient(),
) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val managerScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val modelsDir = File(appContext.filesDir, MODELS_DIR_NAME).apply { mkdirs() }
    private val activeJobs = ConcurrentHashMap<String, Job>()
    private val activeCalls = ConcurrentHashMap<String, Call>()

    @Volatile
    private var hfBearerToken: String? = null

    @Volatile
    private var catalogSourceLabel: String = "Bundled catalog"

    @Volatile
    private var loadedCatalogEntries: List<ModelCatalogEntry> = emptyList()

    private val _state = MutableStateFlow(
        ModelHubSnapshot(
            deviceRamGb = readTotalDeviceRamGb(),
            freeStorageBytes = readFreeStorageBytes(),
            modelsDirPath = modelsDir.absolutePath,
            selectedModelId = prefs.getString(KEY_SELECTED_MODEL_ID, null),
            customCatalogUrl = prefs.getString(KEY_CUSTOM_CATALOG_URL, "").orEmpty(),
        ),
    )
    val state: StateFlow<ModelHubSnapshot> = _state.asStateFlow()

    init {
        loadBundledCatalog()
    }

    fun getModelsDir(): File = modelsDir

    fun getSelectedModelPath(): String? = _state.value.selectedReadyModel?.localPath

    fun getSelectedModelItem(): ModelItemState? = _state.value.selectedReadyModel

    fun setHfToken(token: String?) {
        val clean = token?.trim()?.takeIf { it.isNotEmpty() }
        hfBearerToken = clean
        _state.update {
            it.copy(
                hasHfToken = clean != null,
                statusMessage = if (clean != null) {
                    "HF token set in memory for gated model downloads."
                } else {
                    "HF token cleared."
                },
            )
        }
    }

    fun setCustomCatalogUrl(url: String) {
        val clean = url.trim()
        prefs.edit().putString(KEY_CUSTOM_CATALOG_URL, clean).apply()
        _state.update { it.copy(customCatalogUrl = clean) }
    }

    fun refreshLocalModels() {
        val merged = buildItemList(loadedCatalogEntries, preserveInFlightFrom = _state.value.items)
        val currentSelected = _state.value.selectedModelId
        val resolvedSelected = when {
            currentSelected != null && merged.any { it.entry.id == currentSelected } -> currentSelected
            else -> merged.firstOrNull { it.status == ModelDownloadStatus.READY }?.entry?.id
        }
        if (resolvedSelected != currentSelected) {
            prefs.edit().putString(KEY_SELECTED_MODEL_ID, resolvedSelected).apply()
        }
        _state.update {
            it.copy(
                catalogSource = catalogSourceLabel,
                deviceRamGb = readTotalDeviceRamGb(),
                freeStorageBytes = readFreeStorageBytes(),
                selectedModelId = resolvedSelected,
                items = merged.map { item -> item.copy(isSelected = item.entry.id == resolvedSelected) },
            )
        }
    }

    fun loadBundledCatalog() {
        val raw = try {
            appContext.assets.open(BUNDLED_CATALOG_ASSET).bufferedReader().use { it.readText() }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to read bundled $BUNDLED_CATALOG_ASSET: ${e.message}", e)
            _state.update { it.copy(statusMessage = "Failed to load bundled catalog: ${e.message}") }
            return
        }
        ModelCatalogRepository.parseCatalog(raw)
            .onSuccess { catalog ->
                loadedCatalogEntries = catalog.models
                catalogSourceLabel = "Bundled catalog (${catalog.models.size})"
                refreshLocalModels()
            }
            .onFailure { err ->
                Log.e(TAG, "Failed to parse $BUNDLED_CATALOG_ASSET: ${err.message}", err)
                _state.update { it.copy(statusMessage = "Invalid bundled catalog JSON: ${err.message}") }
            }
    }

    fun refreshRemoteCatalog(urlOverride: String? = null) {
        val targetUrl = (urlOverride ?: _state.value.customCatalogUrl).trim()
        if (!ModelCatalogRepository.isValidDownloadUrl(targetUrl)) {
            _state.update { it.copy(statusMessage = "Enter a valid https:// catalog JSON URL first.") }
            return
        }
        setCustomCatalogUrl(targetUrl)
        managerScope.launch {
            _state.update { it.copy(refreshingCatalog = true, statusMessage = "Fetching remote catalog…") }
            try {
                val req = Request.Builder().url(targetUrl).build()
                val bodyText = httpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        throw IOException("HTTP ${resp.code} fetching catalog")
                    }
                    resp.body?.string() ?: throw IOException("Empty catalog response")
                }
                val parsed = ModelCatalogRepository.parseCatalog(bodyText).getOrThrow()
                if (parsed.models.isEmpty()) {
                    throw IOException("Remote catalog contained 0 valid models.")
                }
                loadedCatalogEntries = parsed.models
                catalogSourceLabel = "Remote catalog (${parsed.models.size})"
                refreshLocalModels()
                _state.update {
                    it.copy(
                        refreshingCatalog = false,
                        statusMessage = "Loaded ${parsed.models.size} models from remote catalog.",
                    )
                }
            } catch (e: Exception) {
                Log.w(TAG, "Remote catalog refresh failed: ${e.message}")
                _state.update {
                    it.copy(
                        refreshingCatalog = false,
                        statusMessage = "Catalog refresh failed: ${e.message ?: "error"}",
                    )
                }
            }
        }
    }

    fun selectModel(modelId: String) {
        val item = _state.value.items.firstOrNull { it.entry.id == modelId } ?: return
        prefs.edit().putString(KEY_SELECTED_MODEL_ID, modelId).apply()
        _state.update { snapshot ->
            snapshot.copy(
                selectedModelId = modelId,
                statusMessage = if (item.status == ModelDownloadStatus.READY) {
                    "Selected ${item.entry.displayName} for on-device inference."
                } else {
                    "Selected ${item.entry.displayName} (download required before running)."
                },
                items = snapshot.items.map { it.copy(isSelected = it.entry.id == modelId) },
            )
        }
    }

    fun downloadModel(modelId: String) {
        val targetItem = _state.value.items.firstOrNull { it.entry.id == modelId } ?: return
        val entry = targetItem.entry
        if (!ModelCatalogRepository.canDirectDownload(entry)) {
            updateItem(modelId) {
                it.copy(
                    status = ModelDownloadStatus.IMPORT_ONLY,
                    errorMessage = "Direct URL not configured. Import ${entry.fileName} into models/.",
                )
            }
            return
        }
        if (entry.requiresHfToken && hfBearerToken.isNullOrBlank()) {
            _state.update {
                it.copy(statusMessage = "${entry.displayName} is gated — enter an optional HF token above or import manually.")
            }
        }
        if (activeJobs[modelId]?.isActive == true) return

        val job = managerScope.launch {
            runResumableDownload(entry)
        }
        activeJobs[modelId] = job
    }

    fun cancelDownload(modelId: String) {
        activeCalls.remove(modelId)?.cancel()
        activeJobs.remove(modelId)?.cancel()
        updateItem(modelId) {
            it.copy(
                status = ModelDownloadStatus.NOT_DOWNLOADED,
                errorMessage = "Download cancelled (partial file kept for resume).",
            )
        }
        _state.update { it.copy(statusMessage = "Cancelled download for $modelId.") }
    }

    fun deleteModel(modelId: String) {
        cancelDownload(modelId)
        val item = _state.value.items.firstOrNull { it.entry.id == modelId } ?: return
        val targetFile = File(modelsDir, item.entry.fileName)
        val partFile = File(modelsDir, "${item.entry.fileName}.part")
        if (targetFile.exists()) targetFile.delete()
        if (partFile.exists()) partFile.delete()
        refreshLocalModels()
        _state.update { it.copy(statusMessage = "Deleted ${item.entry.displayName}.") }
    }

    private suspend fun runResumableDownload(entry: ModelCatalogEntry) = withContext(Dispatchers.IO) {
        val finalFile = File(modelsDir, entry.fileName)
        val partFile = File(modelsDir, "${entry.fileName}.part")

        if (finalFile.exists() && finalFile.length() > 0L) {
            updateItem(entry.id) {
                it.copy(
                    status = ModelDownloadStatus.READY,
                    progressPercent = 100,
                    downloadedBytes = finalFile.length(),
                    totalBytes = finalFile.length(),
                    localPath = finalFile.absolutePath,
                    errorMessage = null,
                )
            }
            return@withContext
        }

        val freeBytes = readFreeStorageBytes()
        if (entry.sizeBytes > 0L && freeBytes > 0L && freeBytes < entry.sizeBytes) {
            val msg = "Low storage: need ${ModelCatalogRepository.formatBytes(entry.sizeBytes)}, " +
                "free ${ModelCatalogRepository.formatBytes(freeBytes)}."
            updateItem(entry.id) { it.copy(status = ModelDownloadStatus.FAILED, errorMessage = msg) }
            _state.update { it.copy(statusMessage = msg) }
            return@withContext
        }

        var existingBytes = if (partFile.exists()) partFile.length() else 0L
        updateItem(entry.id) {
            it.copy(
                status = ModelDownloadStatus.DOWNLOADING,
                downloadedBytes = existingBytes,
                totalBytes = entry.sizeBytes,
                progressPercent = if (entry.sizeBytes > 0L) {
                    ((existingBytes * 100L) / entry.sizeBytes).toInt().coerceIn(0, 99)
                } else {
                    0
                },
                errorMessage = null,
            )
        }

        try {
            val requestBuilder = Request.Builder().url(entry.downloadUrl)
            hfBearerToken?.let { token ->
                requestBuilder.header("Authorization", "Bearer $token")
            }
            if (existingBytes > 0L) {
                requestBuilder.header("Range", "bytes=$existingBytes-")
            }

            val call = httpClient.newCall(requestBuilder.build())
            activeCalls[entry.id] = call

            call.execute().use { response ->
                if (response.code == 401 || response.code == 403) {
                    throw IOException("HTTP ${response.code}: Model requires license acceptance / Hugging Face token.")
                }
                if (response.code == 416) {
                    // Existing .part file already complete or past remote EOF; restart cleanly.
                    partFile.delete()
                    existingBytes = 0L
                    throw IOException("Partial file range mismatch; retry download.")
                }
                if (!response.isSuccessful && response.code != 206) {
                    throw IOException("HTTP ${response.code} downloading ${entry.displayName}")
                }
                val body = response.body ?: throw IOException("Empty download response body.")
                val append = response.code == 206 && existingBytes > 0L
                val totalBytes = when {
                    append && body.contentLength() > 0L -> existingBytes + body.contentLength()
                    body.contentLength() > 0L -> body.contentLength()
                    else -> entry.sizeBytes
                }
                var downloaded = if (append) existingBytes else 0L
                var lastPct = -1

                FileOutputStream(partFile, append).use { output ->
                    body.byteStream().use { input ->
                        val buffer = ByteArray(DOWNLOAD_BUFFER_BYTES)
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            output.write(buffer, 0, read)
                            downloaded += read
                            if (totalBytes > 0L) {
                                val pct = ((downloaded * 100L) / totalBytes).toInt().coerceIn(0, 99)
                                if (pct != lastPct && (pct - lastPct >= 1 || pct == 99)) {
                                    lastPct = pct
                                    updateItem(entry.id) {
                                        it.copy(
                                            status = ModelDownloadStatus.DOWNLOADING,
                                            progressPercent = pct,
                                            downloadedBytes = downloaded,
                                            totalBytes = totalBytes,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            updateItem(entry.id) { it.copy(status = ModelDownloadStatus.VERIFYING, progressPercent = 99) }
            val expectedSha = entry.sha256?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
            if (expectedSha != null) {
                val actualSha = computeSha256(partFile)
                if (actualSha != expectedSha) {
                    partFile.delete()
                    throw IOException("SHA-256 verification failed.")
                }
            }

            if (finalFile.exists()) finalFile.delete()
            if (!partFile.renameTo(finalFile)) {
                partFile.copyTo(finalFile, overwrite = true)
                partFile.delete()
            }

            updateItem(entry.id) {
                it.copy(
                    status = ModelDownloadStatus.READY,
                    progressPercent = 100,
                    downloadedBytes = finalFile.length(),
                    totalBytes = finalFile.length(),
                    localPath = finalFile.absolutePath,
                    errorMessage = null,
                )
            }
            if (_state.value.selectedModelId == null) {
                selectModel(entry.id)
            }
            _state.update {
                it.copy(
                    freeStorageBytes = readFreeStorageBytes(),
                    statusMessage = "${entry.displayName} is ready for offline use.",
                )
            }
            Log.d(TAG, "Downloaded model ${entry.id} -> ${finalFile.absolutePath} (${finalFile.length()} bytes)")
        } catch (_: CancellationException) {
            Log.d(TAG, "Download cancelled for ${entry.id}")
        } catch (e: Exception) {
            val msg = e.message?.takeIf { it.isNotBlank() } ?: "Download failed"
            Log.w(TAG, "Download failed for ${entry.id}: $msg")
            updateItem(entry.id) {
                it.copy(
                    status = ModelDownloadStatus.FAILED,
                    errorMessage = msg,
                )
            }
            _state.update { it.copy(statusMessage = "${entry.displayName}: $msg") }
        } finally {
            activeCalls.remove(entry.id)
            activeJobs.remove(entry.id)
        }
    }

    private fun buildItemList(
        catalogEntries: List<ModelCatalogEntry>,
        preserveInFlightFrom: List<ModelItemState>,
    ): List<ModelItemState> {
        val ramGb = readTotalDeviceRamGb()
        val inFlightById = preserveInFlightFrom
            .filter { it.status == ModelDownloadStatus.DOWNLOADING || it.status == ModelDownloadStatus.VERIFYING }
            .associateBy { it.entry.id }

        val localFiles = modelsDir.listFiles()
            ?.filter { it.isFile && it.name.endsWith(".${ModelCatalogEntry.FORMAT_LITERTLM}", ignoreCase = true) }
            ?.map { it.name to it.length() }
            .orEmpty()

        val customEntries = ModelCatalogRepository.buildCustomLocalEntries(
            existingFileNames = catalogEntries.map { it.fileName }.toSet(),
            localLitertlmFiles = localFiles,
        )

        return (catalogEntries + customEntries).map { entry ->
            val inFlight = inFlightById[entry.id]
            if (inFlight != null) {
                return@map inFlight.copy(entry = entry)
            }
            val file = File(modelsDir, entry.fileName)
            val partFile = File(modelsDir, "${entry.fileName}.part")
            val (ramEligible, ramWarning) = ModelCatalogRepository.evaluateRamEligibility(entry, ramGb)
            val isReady = file.exists() && file.length() > 0L
            val status = when {
                isReady -> ModelDownloadStatus.READY
                ModelCatalogRepository.canDirectDownload(entry) -> ModelDownloadStatus.NOT_DOWNLOADED
                else -> ModelDownloadStatus.IMPORT_ONLY
            }
            val downloadedBytes = when {
                isReady -> file.length()
                partFile.exists() -> partFile.length()
                else -> 0L
            }
            val progressPct = when {
                isReady -> 100
                entry.sizeBytes > 0L && downloadedBytes > 0L ->
                    ((downloadedBytes * 100L) / entry.sizeBytes).toInt().coerceIn(0, 99)
                else -> 0
            }
            ModelItemState(
                entry = entry,
                status = status,
                progressPercent = progressPct,
                downloadedBytes = downloadedBytes,
                totalBytes = if (isReady) file.length() else entry.sizeBytes,
                localPath = if (isReady) file.absolutePath else null,
                isCustomLocalFile = customEntries.any { it.id == entry.id },
                ramEligible = ramEligible,
                ramWarning = ramWarning,
                isSelected = entry.id == _state.value.selectedModelId,
            )
        }
    }

    private fun updateItem(modelId: String, transform: (ModelItemState) -> ModelItemState) {
        _state.update { snapshot ->
            snapshot.copy(
                items = snapshot.items.map { item ->
                    if (item.entry.id == modelId) transform(item) else item
                },
            )
        }
    }

    private fun readTotalDeviceRamGb(): Int = try {
        val am = appContext.getSystemService(ActivityManager::class.java)
        val info = ActivityManager.MemoryInfo()
        am.getMemoryInfo(info)
        ((info.totalMem / (1024.0 * 1024.0 * 1024.0)) + 0.3).toInt().coerceAtLeast(1)
    } catch (_: Exception) {
        0
    }

    private fun readFreeStorageBytes(): Long = try {
        val stat = StatFs(modelsDir.absolutePath)
        stat.availableBytes
    } catch (_: Exception) {
        0L
    }

    private fun computeSha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buf = ByteArray(DOWNLOAD_BUFFER_BYTES)
            while (true) {
                val read = input.read(buf)
                if (read < 0) break
                digest.update(buf, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    companion object {
        private const val TAG = "ModelHub"
        private const val PREFS_NAME = "skydive_model_hub"
        private const val KEY_SELECTED_MODEL_ID = "selected_model_id"
        private const val KEY_CUSTOM_CATALOG_URL = "custom_catalog_url"
        private const val MODELS_DIR_NAME = "models"
        private const val BUNDLED_CATALOG_ASSET = "model_catalog.json"
        private const val DOWNLOAD_BUFFER_BYTES = 64 * 1024

        private fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(120, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }
}
