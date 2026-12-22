package com.skydive.mobileuse.audio

import android.content.Context
import android.util.Log
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Manages lazy one-time HTTPS download and zip-slip-safe extraction of
 * `vosk-model-small-en-us-0.15` (~40 MB) into `filesDir/vosk/vosk-model-small-en-us-0.15`.
 * Also detects pre-populated directories side-loaded via `adb push`.
 */
class VoskModelManager(
    context: Context,
    private val httpClient: OkHttpClient = defaultHttpClient(),
) {
    private val appContext = context.applicationContext
    private val voskRootDir = File(appContext.filesDir, VOSK_DIR_NAME)
    private val modelDir = File(voskRootDir, MODEL_FOLDER_NAME)
    private val readyMarker = File(modelDir, READY_MARKER_FILE)
    private val downloadMutex = Mutex()

    private val _state = MutableStateFlow(VoskModelState())
    val state: StateFlow<VoskModelState> = _state.asStateFlow()

    init {
        refreshStatus()
    }

    fun getModelDir(): File = modelDir

    fun isModelReady(): Boolean =
        (readyMarker.exists() && VoskModelValidator.hasRequiredModelDirs(modelDir)) ||
            VoskModelValidator.hasRequiredModelDirs(modelDir)

    fun refreshStatus(): VoskModelState {
        val next = if (isModelReady()) {
            VoskModelState(status = VoskModelStatus.READY, progressPercent = 100)
        } else if (_state.value.status == VoskModelStatus.DOWNLOADING ||
            _state.value.status == VoskModelStatus.UNPACKING
        ) {
            _state.value
        } else {
            VoskModelState(status = VoskModelStatus.MISSING, progressPercent = 0)
        }
        _state.value = next
        return next
    }

    suspend fun ensureModelReady(): Result<File> = withContext(Dispatchers.IO) {
        downloadMutex.withLock {
            if (isModelReady()) {
                writeReadyMarkerSafely()
                _state.value = VoskModelState(status = VoskModelStatus.READY, progressPercent = 100)
                return@withLock Result.success(modelDir)
            }

            if (!voskRootDir.exists() && !voskRootDir.mkdirs()) {
                val msg = "Failed to create directory: ${voskRootDir.absolutePath}"
                _state.value = VoskModelState(status = VoskModelStatus.ERROR, errorMessage = msg)
                return@withLock Result.failure(IOException(msg))
            }

            val tmpZip = File(voskRootDir, TMP_ZIP_NAME)
            val tmpExtractDir = File(voskRootDir, TMP_EXTRACT_DIR_NAME)

            try {
                if (tmpZip.exists()) tmpZip.delete()
                if (tmpExtractDir.exists()) tmpExtractDir.deleteRecursively()

                _state.value = VoskModelState(status = VoskModelStatus.DOWNLOADING, progressPercent = 0)
                Log.d(TAG, "Downloading Vosk model from $MODEL_DOWNLOAD_URL")

                val request = Request.Builder().url(MODEL_DOWNLOAD_URL).build()
                httpClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        throw IOException("HTTP ${response.code} downloading Vosk model")
                    }
                    val body = response.body ?: throw IOException("Empty response body downloading Vosk model")
                    val totalBytes = body.contentLength()
                    var downloadedBytes = 0L
                    var lastReportedPercent = -1

                    body.byteStream().use { input ->
                        FileOutputStream(tmpZip).use { output ->
                            val buf = ByteArray(DOWNLOAD_BUFFER_BYTES)
                            while (true) {
                                val read = input.read(buf)
                                if (read < 0) break
                                output.write(buf, 0, read)
                                downloadedBytes += read
                                if (totalBytes > 0L) {
                                    val pct = ((downloadedBytes * 100L) / totalBytes).toInt().coerceIn(0, 99)
                                    if (pct != lastReportedPercent && (pct - lastReportedPercent >= 2 || pct == 99)) {
                                        lastReportedPercent = pct
                                        _state.value = VoskModelState(
                                            status = VoskModelStatus.DOWNLOADING,
                                            progressPercent = pct,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                _state.value = VoskModelState(status = VoskModelStatus.UNPACKING, progressPercent = 100)
                Log.d(TAG, "Unpacking Vosk model into ${tmpExtractDir.absolutePath}")
                unpackZipSafely(tmpZip, tmpExtractDir)

                if (!VoskModelValidator.hasRequiredModelDirs(tmpExtractDir)) {
                    throw IOException("Unpacked Vosk model is missing required directories (am/conf/graph)")
                }

                if (modelDir.exists()) {
                    modelDir.deleteRecursively()
                }
                if (!tmpExtractDir.renameTo(modelDir)) {
                    // Fallback copy if rename crosses mount boundaries (unlikely within filesDir).
                    tmpExtractDir.copyRecursively(modelDir, overwrite = true)
                    tmpExtractDir.deleteRecursively()
                }

                writeReadyMarkerSafely()
                _state.value = VoskModelState(status = VoskModelStatus.READY, progressPercent = 100)
                Log.d(TAG, "Vosk model ready at ${modelDir.absolutePath}")
                Result.success(modelDir)
            } catch (e: Exception) {
                val msg = e.message?.takeIf { it.isNotBlank() } ?: "Vosk model download failed"
                Log.e(TAG, "Vosk model setup failed: $msg", e)
                _state.value = VoskModelState(status = VoskModelStatus.ERROR, errorMessage = msg)
                Result.failure(e)
            } finally {
                if (tmpZip.exists()) tmpZip.delete()
                if (tmpExtractDir.exists()) tmpExtractDir.deleteRecursively()
            }
        }
    }

    private fun unpackZipSafely(zipFile: File, destDir: File) {
        if (!destDir.mkdirs() && !destDir.exists()) {
            throw IOException("Failed to create temp extraction dir: ${destDir.absolutePath}")
        }
        val buf = ByteArray(DOWNLOAD_BUFFER_BYTES)
        ZipInputStream(BufferedInputStream(FileInputStream(zipFile))).use { zis ->
            while (true) {
                val entry = zis.nextEntry ?: break
                val stripped = VoskModelValidator.stripTopLevelFolder(entry.name, MODEL_FOLDER_NAME)
                if (stripped == null) {
                    zis.closeEntry()
                    continue
                }
                if (!VoskModelValidator.isSafeZipEntryPath(destDir, stripped)) {
                    throw SecurityException("Blocked unsafe zip entry path: ${entry.name}")
                }
                val outFile = File(destDir, stripped)
                if (entry.isDirectory) {
                    outFile.mkdirs()
                } else {
                    outFile.parentFile?.mkdirs()
                    FileOutputStream(outFile).use { fos ->
                        while (true) {
                            val count = zis.read(buf)
                            if (count < 0) break
                            fos.write(buf, 0, count)
                        }
                    }
                }
                zis.closeEntry()
            }
        }
    }

    private fun writeReadyMarkerSafely() {
        try {
            if (!readyMarker.exists()) {
                readyMarker.writeText("ready\n")
            }
        } catch (_: Exception) {
            // Directory structure validation alone also passes isModelReady().
        }
    }

    companion object {
        private const val TAG = "VoskVoice"
        const val VOSK_DIR_NAME = "vosk"
        const val MODEL_FOLDER_NAME = "vosk-model-small-en-us-0.15"
        const val MODEL_DOWNLOAD_URL =
            "https://alphacephei.com/vosk/models/vosk-model-small-en-us-0.15.zip"
        private const val READY_MARKER_FILE = ".ready"
        private const val TMP_ZIP_NAME = "tmp_model.zip"
        private const val TMP_EXTRACT_DIR_NAME = "tmp_extract"
        private const val DOWNLOAD_BUFFER_BYTES = 16 * 1024

        private fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(120, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }
}
