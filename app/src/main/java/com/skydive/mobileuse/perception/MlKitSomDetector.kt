package com.skydive.mobileuse.perception

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.skydive.mobileuse.accessibility.CoordinateMapper
import com.skydive.mobileuse.core.model.SomMark
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * On-device ML Kit OCR Set-of-Mark detector for sparse/WebView/Canvas screens (Level 1).
 * Uses the unbundled Play Services text recognizer and never retains Bitmap references.
 */
object MlKitSomDetector {

    private const val TAG = "MlKitSom"
    const val DEFAULT_MAX_MARKS = 40
    private const val OCR_TIMEOUT_MS = 1500L
    private const val MAX_MARK_TEXT_CHARS = 80

    @Volatile
    private var recognizer: TextRecognizer? = null

    private fun getRecognizer(): TextRecognizer {
        recognizer?.let { return it }
        return synchronized(this) {
            recognizer ?: TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS).also {
                recognizer = it
            }
        }
    }

    suspend fun detectMarks(
        jpegBytes: ByteArray,
        maxMarks: Int = DEFAULT_MAX_MARKS,
    ): List<SomMark> = withContext(Dispatchers.Default) {
        if (jpegBytes.isEmpty()) return@withContext emptyList()
        var bitmap: Bitmap? = null
        try {
            bitmap = BitmapFactory.decodeByteArray(jpegBytes, 0, jpegBytes.size)
                ?: return@withContext emptyList()
            val width = bitmap.width
            val height = bitmap.height
            if (width <= 0 || height <= 0) return@withContext emptyList()

            val image = InputImage.fromBitmap(bitmap, 0)
            val resultText = withTimeoutOrNull(OCR_TIMEOUT_MS) {
                awaitRecognition(getRecognizer(), image)
            } ?: run {
                Log.w(TAG, "ML Kit OCR timed out after ${OCR_TIMEOUT_MS}ms; continuing without SoM marks")
                return@withContext emptyList()
            }

            val marks = extractNormalizedMarks(resultText, width, height, maxMarks)
            Log.d(TAG, "ML Kit OCR emitted ${marks.size} SoM mark(s) from ${width}x$height frame")
            marks
        } catch (e: Exception) {
            // Gracefully degrade when Play Services OCR module is still downloading or unavailable.
            Log.w(TAG, "ML Kit OCR unavailable: ${e.message ?: e.javaClass.simpleName}")
            emptyList()
        } finally {
            bitmap?.recycle()
        }
    }

    fun close() {
        synchronized(this) {
            try {
                recognizer?.close()
            } catch (_: Exception) {
                // Ignore close failures on shutdown.
            }
            recognizer = null
        }
    }

    private suspend fun awaitRecognition(
        client: TextRecognizer,
        image: InputImage,
    ): Text? = suspendCancellableCoroutine { cont ->
        client.process(image)
            .addOnSuccessListener { text ->
                if (cont.isActive) cont.resume(text)
            }
            .addOnFailureListener { e ->
                Log.w(TAG, "ML Kit OCR task failed: ${e.message ?: e.javaClass.simpleName}")
                if (cont.isActive) cont.resume(null)
            }
            .addOnCanceledListener {
                if (cont.isActive) cont.resume(null)
            }
    }

    private fun extractNormalizedMarks(
        text: Text,
        frameWidthPx: Int,
        frameHeightPx: Int,
        maxMarks: Int,
    ): List<SomMark> {
        data class RawMark(
            val text: String,
            val left: Int,
            val top: Int,
            val right: Int,
            val bottom: Int,
        )

        val candidates = mutableListOf<RawMark>()
        for (block in text.textBlocks) {
            for (line in block.lines) {
                val clean = line.text.replace('\n', ' ').trim()
                if (clean.isEmpty()) continue
                val box = line.boundingBox ?: continue
                if (box.width() < 6 || box.height() < 6) continue
                val norm = CoordinateMapper.normalizeBounds(
                    left = box.left,
                    top = box.top,
                    right = box.right,
                    bottom = box.bottom,
                    screenWidthPx = frameWidthPx,
                    screenHeightPx = frameHeightPx,
                )
                if (norm.right <= norm.left || norm.bottom <= norm.top) continue
                val truncated = if (clean.length > MAX_MARK_TEXT_CHARS) {
                    clean.take(MAX_MARK_TEXT_CHARS - 1) + "…"
                } else {
                    clean
                }
                candidates += RawMark(
                    text = truncated,
                    left = norm.left,
                    top = norm.top,
                    right = norm.right,
                    bottom = norm.bottom,
                )
            }
        }

        return candidates
            .sortedWith(compareBy<RawMark>({ it.top }, { it.left }))
            .take(maxMarks.coerceAtLeast(1))
            .mapIndexed { idx, mark ->
                SomMark(
                    id = idx + 1,
                    text = mark.text,
                    boundsLeft = mark.left,
                    boundsTop = mark.top,
                    boundsRight = mark.right,
                    boundsBottom = mark.bottom,
                )
            }
    }
}
