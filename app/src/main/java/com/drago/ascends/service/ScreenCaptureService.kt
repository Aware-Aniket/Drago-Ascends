package com.drago.ascends.service

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.SystemClock
import android.util.Log
import android.view.WindowManager
import com.drago.ascends.MainActivity
import com.drago.ascends.capture.CaptureScaler
import com.drago.ascends.capture.CaptureServiceState
import com.drago.ascends.capture.CapturedFrame
import com.drago.ascends.capture.FrameDiffer
import com.drago.ascends.capture.FrameEmitReason
import com.drago.ascends.capture.SampledFrameSignature
import com.drago.ascends.capture.ScaledSize
import com.drago.ascends.capture.ScreenCaptureState
import com.drago.ascends.overlay.OverlayController
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Android 14-17 compliant event-driven MediaProjection foreground service.
 *
 * Strict invariants:
 * - Calls startForeground(..., FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION) before getMediaProjection().
 * - Never stores or reuses consent Intent tokens; never calls createVirtualDisplay() twice per token.
 * - Registers MediaProjection.Callback strictly BEFORE createVirtualDisplay().
 * - Handles onStop() and onCapturedContentVisibilityChanged() (FLAG_SECURE pause).
 * - Uses WindowMetrics + Configuration.densityDpi (never deprecated Display.getRealMetrics()).
 * - Always closes ImageReader frames and recycles temporary Bitmaps in try/finally blocks.
 */
class ScreenCaptureService : Service() {

    private val frameDiffer = FrameDiffer(
        gridSize = FrameDiffer.DEFAULT_GRID_SIZE,
        minEmitIntervalMs = FrameDiffer.DEFAULT_MIN_EMIT_INTERVAL_MS,
        diffThreshold = FrameDiffer.DEFAULT_DIFF_THRESHOLD,
        keyframeIntervalMs = FrameDiffer.DEFAULT_KEYFRAME_INTERVAL_MS,
    )

    private var captureThread: HandlerThread? = null
    private var captureHandler: Handler? = null
    private var mediaProjection: MediaProjection? = null
    private var projectionCallback: MediaProjection.Callback? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null

    @Volatile
    private var virtualDisplayCreated = false

    @Volatile
    private var pausedBySystemVisibility = false

    @Volatile
    private var pausedByBlackFrame = false

    @Volatile
    private var isContentSecureOrHidden = false

    @Volatile
    private var forceEmitOnResume = false

    @Volatile
    private var isStopping = false

    private var frameSequence = 0L
    private var scaledSize = ScaledSize(0, 0, 0)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ensureNotificationChannel()

        when (intent?.action) {
            ACTION_STOP -> {
                Log.d(TAG, "ACTION_STOP received")
                stopCaptureAndSelf("Stopped by user")
                return START_NOT_STICKY
            }
            ACTION_START -> {
                // Must enter foreground with mediaProjection type BEFORE getMediaProjection().
                try {
                    startForegroundCompat(buildNotification("Starting screen sharing…"))
                } catch (e: RuntimeException) {
                    failAndStop("Android did not allow screen sharing. Request access again.")
                    return START_NOT_STICKY
                }

                val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
                val consentData = extractConsentIntent(intent)
                if (resultCode != Activity.RESULT_OK || consentData == null) {
                    val msg = "Invalid or missing MediaProjection consent result."
                    Log.w(TAG, msg)
                    failAndStop(msg)
                    return START_NOT_STICKY
                }

                // Clear the extra immediately so the token is never retained on the service Intent.
                intent.removeExtra(EXTRA_RESULT_DATA)
                try {
                    startCaptureSession(resultCode, consentData)
                } catch (e: RuntimeException) {
                    failAndStop("Unable to set up screen sharing. Request access again.")
                }
                return START_NOT_STICKY
            }
            else -> {
                Log.w(TAG, "ScreenCaptureService started without valid action; stopping")
                stopSelf(startId)
                return START_NOT_STICKY
            }
        }
    }

    override fun onDestroy() {
        isStopping = true
        teardownResources()
        _state.update {
            if (it.serviceState == CaptureServiceState.ERROR) it
            else it.copy(serviceState = CaptureServiceState.STOPPED, lastFrame = null, isContentSecureOrHidden = false)
        }
        super.onDestroy()
    }

    private fun startCaptureSession(resultCode: Int, consentData: Intent) {
        if (mediaProjection != null || virtualDisplayCreated) {
            Log.w(TAG, "Capture session already active; refusing duplicate createVirtualDisplay on one token")
            return
        }

        isStopping = false
        pausedBySystemVisibility = false
        pausedByBlackFrame = false
        isContentSecureOrHidden = false
        forceEmitOnResume = false
        frameSequence = 0L
        frameDiffer.reset()
        _latestSignature.value = null

        val bounds = getWindowMetricsScaledSize()
        scaledSize = bounds
        if (bounds.widthPx <= 0 || bounds.heightPx <= 0) {
            failAndStop("Display bounds unavailable via WindowMetrics.")
            return
        }

        _state.update {
            ScreenCaptureState(
                serviceState = CaptureServiceState.STARTING,
                targetWidthPx = bounds.widthPx,
                targetHeightPx = bounds.heightPx,
                targetDensityDpi = bounds.densityDpi,
                statusMessage = "Initializing ${bounds.widthPx}×${bounds.heightPx} capture…",
            )
        }

        val thread = HandlerThread("DragoCaptureThread").apply { start() }
        val handler = Handler(thread.looper)
        captureThread = thread
        captureHandler = handler

        val projectionManager = getSystemService(MediaProjectionManager::class.java)
        val projection = try {
            projectionManager.getMediaProjection(resultCode, consentData)
        } catch (e: SecurityException) {
            Log.e(TAG, "getMediaProjection denied: ${e.message}", e)
            failAndStop("MediaProjection denied: ${e.message ?: "SecurityException"}")
            return
        } catch (e: Exception) {
            Log.e(TAG, "getMediaProjection failed: ${e.message}", e)
            failAndStop("Failed to obtain MediaProjection: ${e.message ?: "error"}")
            return
        }

        if (projection == null) {
            failAndStop("MediaProjectionManager returned null.")
            return
        }
        mediaProjection = projection

        // NON-NEGOTIABLE: Register MediaProjection.Callback strictly BEFORE createVirtualDisplay().
        val callback = object : MediaProjection.Callback() {
            override fun onStop() {
                if (isStopping) return
                Log.d(TAG, "MediaProjection.Callback.onStop() invoked by system")
                stopCaptureAndSelf("Stopped by system (status-bar chip / screen lock)")
            }

            override fun onCapturedContentVisibilityChanged(isVisible: Boolean) {
                Log.d(TAG, "onCapturedContentVisibilityChanged(isVisible=$isVisible)")
                handleVisibilityChanged(isVisible)
            }

            override fun onCapturedContentResize(width: Int, height: Int) {
                Log.d(TAG, "onCapturedContentResize(width=$width, height=$height)")
            }
        }
        projectionCallback = callback
        projection.registerCallback(callback, handler)
        Log.d(TAG, "MediaProjection.Callback registered prior to createVirtualDisplay()")

        val reader = ImageReader.newInstance(
            bounds.widthPx,
            bounds.heightPx,
            PixelFormat.RGBA_8888,
            IMAGE_READER_MAX_IMAGES,
        )
        reader.setOnImageAvailableListener(::onImageAvailable, handler)
        imageReader = reader

        if (virtualDisplayCreated) {
            failAndStop("Refusing duplicate createVirtualDisplay() call.")
            return
        }

        try {
            val vd = projection.createVirtualDisplay(
                VIRTUAL_DISPLAY_NAME,
                bounds.widthPx,
                bounds.heightPx,
                bounds.densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                reader.surface,
                null,
                handler,
            )
            virtualDisplay = vd
            virtualDisplayCreated = true
            updateNotification("Event-driven capture active (${bounds.widthPx}×${bounds.heightPx}, <= 1 FPS)")
            _state.update {
                it.copy(
                    serviceState = CaptureServiceState.ACTIVE,
                    isContentSecureOrHidden = false,
                    statusMessage = "Capturing ${bounds.widthPx}×${bounds.heightPx} @ ${bounds.densityDpi} dpi",
                    errorMessage = null,
                )
            }
            Log.d(
                TAG,
                "VirtualDisplay created once: ${bounds.widthPx}x${bounds.heightPx}@${bounds.densityDpi}dpi (shortEdge=$TARGET_SHORT_EDGE_PX, jpegQ=$JPEG_QUALITY)",
            )
        } catch (e: Exception) {
            Log.e(TAG, "createVirtualDisplay failed: ${e.message}", e)
            failAndStop("createVirtualDisplay failed: ${e.message ?: "error"}")
        }
    }

    private fun handleVisibilityChanged(isVisible: Boolean) {
        if (isStopping) return
        if (!isVisible) {
            pausedBySystemVisibility = true
            isContentSecureOrHidden = true
            forceEmitOnResume = false
            updateNotification("Paused — secure or hidden content (FLAG_SECURE)")
            _state.update {
                it.copy(
                    serviceState = CaptureServiceState.PAUSED_SECURE,
                    lastFrame = null,
                    isContentSecureOrHidden = true,
                    statusMessage = "Paused — FLAG_SECURE / hidden content",
                )
            }
        } else {
            val wasHidden = pausedBySystemVisibility
            pausedBySystemVisibility = false
            if (!pausedByBlackFrame) {
                isContentSecureOrHidden = false
                if (wasHidden) {
                    forceEmitOnResume = true
                }
                updateNotification("Event-driven capture active (${scaledSize.widthPx}×${scaledSize.heightPx}, <= 1 FPS)")
                _state.update {
                    it.copy(
                        serviceState = CaptureServiceState.ACTIVE,
                        isContentSecureOrHidden = false,
                        statusMessage = "Capturing ${scaledSize.widthPx}×${scaledSize.heightPx} @ ${scaledSize.densityDpi} dpi",
                    )
                }
            }
        }
    }

    private fun onImageAvailable(reader: ImageReader) {
        if (isStopping) return
        val image = try {
            reader.acquireLatestImage()
        } catch (e: IllegalStateException) {
            Log.w(TAG, "acquireLatestImage failed: ${e.message}")
            return
        } ?: return

        try {
            processAcquiredImage(image)
        } catch (e: Exception) {
            Log.w(TAG, "Frame processing failed: ${e.message}")
        } finally {
            // NON-NEGOTIABLE: Always close every ImageReader frame immediately.
            image.close()
        }
    }

    private fun processAcquiredImage(image: Image) {
        val nowMs = SystemClock.elapsedRealtime()
        // Ignore transition frames which can still contain the previous activity.
        val window = MobileUseAccessibilityService.instance?.foregroundWindow
            ?.takeIf { nowMs - it.openedAtMs >= 350L }
        if (pausedBySystemVisibility) {
            _state.update {
                it.copy(
                    totalFramesAcquired = it.totalFramesAcquired + 1L,
                    framesSkippedSecure = it.framesSkippedSecure + 1L,
                    lastEmitReason = FrameEmitReason.SKIP_SECURE_HIDDEN,
                )
            }
            return
        }

        val planes = image.planes
        if (planes.isEmpty()) return
        val plane = planes[0]
        val buffer = plane.buffer
        val width = image.width
        val height = image.height
        val rowStride = plane.rowStride
        val pixelStride = plane.pixelStride
        if (width <= 0 || height <= 0 || pixelStride < 3) return

        // Exclude PR #5's edge-docked handle / pill bounds so overlay animations never cause false diffs.
        val excludedMask = FrameDiffer.buildExclusionMask(
            gridSize = FrameDiffer.DEFAULT_GRID_SIZE,
            excludedRects = OverlayController.exclusionRects.value,
        )

        // Zero Bitmap allocations for skipped frames: sample 16x16 luma directly from ByteBuffer.
        val lumaGrid = extractLumaFromBuffer(buffer, width, height, rowStride, pixelStride)
        val decision = frameDiffer.evaluate(
            currentLuma = lumaGrid,
            timestampMs = nowMs,
            isSecureOrHidden = false,
            forceEmit = forceEmitOnResume || (window != null && _state.value.lastFrame?.window !== window),
            excludedMask = excludedMask,
        )

        if (decision.reason == FrameEmitReason.SKIP_BLACK_FRAME) {
            if (!pausedByBlackFrame) {
                Log.w(TAG, "Black frame detected (>60% luma < 2); pausing frame transmission (FLAG_SECURE guard)")
                updateNotification("Paused — black or secure frame")
            }
            pausedByBlackFrame = true
            isContentSecureOrHidden = true
            _latestSignature.value = SampledFrameSignature(
                timestampMs = nowMs,
                dHash64 = 0L,
                roiLuma = null,
                isBlackFrame = true,
            )
            _state.update { current ->
                current.copy(
                    serviceState = CaptureServiceState.PAUSED_SECURE,
                    isContentSecureOrHidden = true,
                    pausedByBlackFrame = true,
                    lastFrame = null,
                    totalFramesAcquired = current.totalFramesAcquired + 1L,
                    framesSkippedSecure = current.framesSkippedSecure + 1L,
                    framesSkippedBlack = current.framesSkippedBlack + 1L,
                    lastDiffScore = 0f,
                    lastEmitReason = FrameEmitReason.SKIP_BLACK_FRAME,
                    statusMessage = "Paused — black or secure frame",
                )
            }
            return
        }

        // Non-black frame arrived: auto-resume if previously paused strictly by black-frame detection.
        if (pausedByBlackFrame) {
            pausedByBlackFrame = false
            isContentSecureOrHidden = pausedBySystemVisibility
            forceEmitOnResume = !pausedBySystemVisibility
            if (!pausedBySystemVisibility) {
                Log.d(TAG, "Black frame cleared; resuming frame transmission")
                updateNotification("Event-driven capture active (${scaledSize.widthPx}×${scaledSize.heightPx}, <= 1 FPS)")
                _state.update {
                    it.copy(
                        serviceState = CaptureServiceState.ACTIVE,
                        isContentSecureOrHidden = false,
                        pausedByBlackFrame = false,
                        statusMessage = "Capturing ${scaledSize.widthPx}×${scaledSize.heightPx} @ ${scaledSize.densityDpi} dpi",
                    )
                }
            }
        }

        // Publish compact 64-bit dHash + optional 160x160 ROI luma for closed-loop visual settle (zero Bitmaps).
        val dHash = computeDHashFromBuffer(buffer, width, height, rowStride, pixelStride)
        val roiTarget = activeRoiTarget
        val roiLuma = if (roiTarget != null) {
            computeRoiFromBuffer(buffer, width, height, rowStride, pixelStride, roiTarget.first, roiTarget.second)
        } else {
            null
        }
        _latestSignature.value = SampledFrameSignature(
            timestampMs = nowMs,
            dHash64 = dHash,
            roiLuma = roiLuma,
            isBlackFrame = false,
        )

        if (!decision.shouldEmit) {
            _state.update { current ->
                current.copy(
                    totalFramesAcquired = current.totalFramesAcquired + 1L,
                    framesSkippedRate = current.framesSkippedRate +
                        if (decision.reason == FrameEmitReason.SKIP_RATE_LIMITED) 1L else 0L,
                    framesSkippedUnchanged = current.framesSkippedUnchanged +
                        if (decision.reason == FrameEmitReason.SKIP_UNCHANGED) 1L else 0L,
                    lastDiffScore = decision.diffScore,
                    lastEmitReason = decision.reason,
                )
            }
            return
        }

        if (decision.reason == FrameEmitReason.FORCED_AFTER_RESUME ||
            decision.reason == FrameEmitReason.FIRST_FRAME
        ) {
            forceEmitOnResume = false
        }

        val jpegBytes = encodePlaneToJpeg(buffer, width, height, rowStride, pixelStride) ?: return
        val sequence = ++frameSequence
        val frame = CapturedFrame(
            sequence = sequence,
            timestampMs = System.currentTimeMillis(),
            widthPx = width,
            heightPx = height,
            shortEdgePx = minOf(width, height),
            jpegBytes = jpegBytes,
            diffScore = decision.diffScore,
            reason = decision.reason,
            window = window,
        )

        _state.update { current ->
            if (isStopping || current.serviceState != CaptureServiceState.ACTIVE) return@update current
            current.copy(
                totalFramesAcquired = current.totalFramesAcquired + 1L,
                framesEmitted = current.framesEmitted + 1L,
                lastDiffScore = decision.diffScore,
                lastEmitReason = decision.reason,
                lastJpegSizeBytes = jpegBytes.size,
                lastEmitTimestampMs = frame.timestampMs,
                // Retain only the single latest JPEG frame — never a history list or Bitmaps.
                lastFrame = frame,
            )
        }
        Log.d(
            TAG,
            "Emitted frame #$sequence reason=${decision.reason} diff=${"%.3f".format(decision.diffScore)} jpeg=${jpegBytes.size / 1024}KB (${width}x$height)",
        )
    }

    private fun extractLumaFromBuffer(
        buffer: ByteBuffer,
        width: Int,
        height: Int,
        rowStride: Int,
        pixelStride: Int,
    ): IntArray {
        val limit = buffer.limit()
        return FrameDiffer.computeLumaGrid(width, height, FrameDiffer.DEFAULT_GRID_SIZE) { x, y ->
            sampleLumaAt(buffer, limit, rowStride, pixelStride, x, y)
        }
    }

    private fun computeDHashFromBuffer(
        buffer: ByteBuffer,
        width: Int,
        height: Int,
        rowStride: Int,
        pixelStride: Int,
    ): Long {
        val limit = buffer.limit()
        val gray9x8 = FrameDiffer.computeRectLumaGrid(
            width = width,
            height = height,
            gridCols = FrameDiffer.DHASH_WIDTH,
            gridRows = FrameDiffer.DHASH_HEIGHT,
        ) { x, y ->
            sampleLumaAt(buffer, limit, rowStride, pixelStride, x, y)
        }
        return FrameDiffer.computeDHash64(gray9x8)
    }

    private fun computeRoiFromBuffer(
        buffer: ByteBuffer,
        width: Int,
        height: Int,
        rowStride: Int,
        pixelStride: Int,
        normX: Float,
        normY: Float,
    ): IntArray {
        val limit = buffer.limit()
        return FrameDiffer.computeRoiLumaGrid(
            width = width,
            height = height,
            centerNormX = normX,
            centerNormY = normY,
            roiSizePx = FrameDiffer.DEFAULT_ROI_SIZE_PX,
            gridSize = FrameDiffer.DEFAULT_ROI_GRID_SIZE,
        ) { x, y ->
            sampleLumaAt(buffer, limit, rowStride, pixelStride, x, y)
        }
    }

    private fun sampleLumaAt(
        buffer: ByteBuffer,
        limit: Int,
        rowStride: Int,
        pixelStride: Int,
        x: Int,
        y: Int,
    ): Int {
        val offset = y * rowStride + x * pixelStride
        if (offset + 2 >= limit) return 0
        // Absolute indexed reads avoid mutating buffer.position().
        return FrameDiffer.rgbToLuma(
            r = buffer.get(offset).toInt() and 0xFF,
            g = buffer.get(offset + 1).toInt() and 0xFF,
            b = buffer.get(offset + 2).toInt() and 0xFF,
        )
    }

    private fun encodePlaneToJpeg(
        buffer: ByteBuffer,
        width: Int,
        height: Int,
        rowStride: Int,
        pixelStride: Int,
    ): ByteArray? {
        val rowPadding = rowStride - pixelStride * width
        val bufferWidth = if (rowPadding > 0 && pixelStride > 0) {
            width + rowPadding / pixelStride
        } else {
            width
        }

        var paddedBitmap: Bitmap? = null
        var croppedBitmap: Bitmap? = null
        return try {
            buffer.rewind()
            val expectedPaddedBytes = bufferWidth.toLong() * height.toLong() * pixelStride.toLong()
            val sourceBitmap = if (rowPadding == 0 || buffer.remaining().toLong() >= expectedPaddedBytes) {
                paddedBitmap = Bitmap.createBitmap(bufferWidth, height, Bitmap.Config.ARGB_8888)
                paddedBitmap.copyPixelsFromBuffer(buffer)
                if (bufferWidth != width) {
                    croppedBitmap = Bitmap.createBitmap(paddedBitmap, 0, 0, width, height)
                    croppedBitmap
                } else {
                    paddedBitmap
                }
            } else {
                // Qualcomm/Adreno drivers may omit trailing padding bytes on the final row.
                val rowBytes = ByteArray(width * pixelStride)
                val compactBuffer = ByteBuffer.allocateDirect(width * height * pixelStride)
                val limit = buffer.limit()
                for (y in 0 until height) {
                    val srcOffset = y * rowStride
                    val copyLen = (limit - srcOffset).coerceIn(0, rowBytes.size)
                    if (copyLen == 0) break
                    buffer.position(srcOffset)
                    buffer.get(rowBytes, 0, copyLen)
                    compactBuffer.put(rowBytes, 0, rowBytes.size)
                }
                compactBuffer.rewind()
                croppedBitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                croppedBitmap.copyPixelsFromBuffer(compactBuffer)
                croppedBitmap
            }

            val output = ByteArrayOutputStream()
            val ok = sourceBitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, output)
            if (ok) output.toByteArray() else null
        } catch (e: Exception) {
            Log.w(TAG, "JPEG encode failed: ${e.message}")
            null
        } finally {
            croppedBitmap?.recycle()
            paddedBitmap?.recycle()
        }
    }

    /**
     * Strictly uses WindowMetrics + Configuration.densityDpi (never Display.getRealMetrics()).
     */
    private fun getWindowMetricsScaledSize(): ScaledSize {
        val wm = getSystemService(WindowManager::class.java)
        val rect = wm.currentWindowMetrics.bounds
        return CaptureScaler.scaleToShortEdge(
            widthPx = rect.width(),
            heightPx = rect.height(),
            densityDpi = resources.configuration.densityDpi,
            targetShortEdgePx = TARGET_SHORT_EDGE_PX,
        )
    }

    private fun stopCaptureAndSelf(reason: String) {
        if (isStopping) return
        isStopping = true
        Log.d(TAG, "Stopping ScreenCaptureService: $reason")
        teardownResources()
        _state.update { current ->
            current.copy(
                serviceState = CaptureServiceState.STOPPED,
                lastFrame = null,
                isContentSecureOrHidden = false,
                statusMessage = reason,
                errorMessage = null,
            )
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun failAndStop(errorMessage: String) {
        isStopping = true
        Log.e(TAG, "ScreenCaptureService error: $errorMessage")
        teardownResources()
        _state.update { current ->
            current.copy(
                serviceState = CaptureServiceState.ERROR,
                isContentSecureOrHidden = false,
                statusMessage = "Error",
                errorMessage = errorMessage,
                lastFrame = null,
            )
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun teardownResources() {
        val vd = virtualDisplay
        virtualDisplay = null
        virtualDisplayCreated = false
        try {
            vd?.release()
        } catch (e: Exception) {
            Log.w(TAG, "VirtualDisplay.release ignored: ${e.message}")
        }

        val reader = imageReader
        imageReader = null
        try {
            reader?.setOnImageAvailableListener(null, null)
            reader?.close()
        } catch (e: Exception) {
            Log.w(TAG, "ImageReader.close ignored: ${e.message}")
        }

        val projection = mediaProjection
        val callback = projectionCallback
        mediaProjection = null
        projectionCallback = null
        if (projection != null) {
            try {
                if (callback != null) {
                    projection.unregisterCallback(callback)
                }
            } catch (e: Exception) {
                Log.w(TAG, "unregisterCallback ignored: ${e.message}")
            }
            try {
                projection.stop()
            } catch (e: Exception) {
                Log.w(TAG, "MediaProjection.stop ignored: ${e.message}")
            }
        }

        val thread = captureThread
        captureThread = null
        captureHandler = null
        thread?.quitSafely()
        frameDiffer.reset()
        pausedBySystemVisibility = false
        pausedByBlackFrame = false
        isContentSecureOrHidden = false
        forceEmitOnResume = false
        activeRoiTarget = null
        _latestSignature.value = null
    }

    private fun startForegroundCompat(notification: Notification) {
        startForeground(
            NOTIFICATION_ID,
            notification,
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION,
        )
    }

    private fun ensureNotificationChannel() {
        val nm = getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Screen Capture",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "Ongoing notification while Drago Ascends event-driven screen capture is active."
            setShowBadge(false)
        }
        nm.createNotificationChannel(channel)
    }

    private fun buildNotification(text: String): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, ScreenCaptureService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_camera)
            .setContentTitle("Drago Ascends Screen Capture")
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openAppIntent)
            .addAction(
                Notification.Action.Builder(
                    null,
                    "Stop",
                    stopIntent,
                ).build(),
            )
            .build()
    }

    private fun updateNotification(text: String) {
        try {
            val nm = getSystemService(NotificationManager::class.java)
            nm.notify(NOTIFICATION_ID, buildNotification(text))
        } catch (e: Exception) {
            Log.w(TAG, "Failed to update notification: ${e.message}")
        }
    }

    @Suppress("DEPRECATION")
    private fun extractConsentIntent(intent: Intent): Intent? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
        } else {
            intent.getParcelableExtra(EXTRA_RESULT_DATA)
        }

    companion object {
        private const val TAG = "MediaProj"
        private const val CHANNEL_ID = "drago_ascends_screen_capture"
        private const val NOTIFICATION_ID = 3001
        private const val VIRTUAL_DISPLAY_NAME = "DragoCapture"
        private const val IMAGE_READER_MAX_IMAGES = 2

        const val TARGET_SHORT_EDGE_PX = CaptureScaler.DEFAULT_SHORT_EDGE_PX
        const val JPEG_QUALITY = 65

        const val ACTION_START = "com.drago.ascends.capture.ACTION_START"
        const val ACTION_STOP = "com.drago.ascends.capture.ACTION_STOP"
        const val EXTRA_RESULT_CODE = "com.drago.ascends.capture.EXTRA_RESULT_CODE"
        const val EXTRA_RESULT_DATA = "com.drago.ascends.capture.EXTRA_RESULT_DATA"

        private val _state = MutableStateFlow(ScreenCaptureState())
        val state: StateFlow<ScreenCaptureState> = _state.asStateFlow()

        private val _latestSignature = MutableStateFlow<SampledFrameSignature?>(null)
        val latestSignature: StateFlow<SampledFrameSignature?> = _latestSignature.asStateFlow()

        @Volatile
        var activeRoiTarget: Pair<Float, Float>? = null
    }
}
