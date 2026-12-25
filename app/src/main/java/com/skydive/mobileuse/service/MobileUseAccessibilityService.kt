package com.skydive.mobileuse.service

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.content.res.Configuration
import android.util.Log
import android.view.KeyEvent
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import com.skydive.mobileuse.accessibility.AccessibilityNodeAdapter
import com.skydive.mobileuse.accessibility.AppLaunchResolver
import com.skydive.mobileuse.accessibility.CapturedNodeTarget
import com.skydive.mobileuse.accessibility.DisplayBounds
import com.skydive.mobileuse.accessibility.GestureExecutor
import com.skydive.mobileuse.accessibility.PrunedTreeResult
import com.skydive.mobileuse.accessibility.UiTreePruner
import com.skydive.mobileuse.overlay.OverlayController
import com.skydive.mobileuse.perception.MlKitSomDetector
import com.skydive.mobileuse.runtime.AgentRuntimeHolder
import com.skydive.mobileuse.safety.HardwareKillSwitchDetector
import com.skydive.mobileuse.safety.SafetyActionExecutor
import com.skydive.mobileuse.safety.TouchOverrideDetector
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class KillSwitchState(
    val triggerCount: Int = 0,
    val lastSource: String? = null,
    val lastTimestampMs: Long = 0L,
)

/**
 * Phase 1 & 2 Accessibility Service Core.
 * Provides safe pruned UI tree snapshots (`rootInActiveWindow`), IME visibility detection,
 * coroutine-based gesture execution, and dual trusted TYPE_ACCESSIBILITY_OVERLAY windows.
 * MediaProjection and inference clients remain out of scope.
 */
class MobileUseAccessibilityService : AccessibilityService() {

    private val pruner = UiTreePruner()
    private val killSwitchDetector = HardwareKillSwitchDetector()
    val touchOverrideDetector = TouchOverrideDetector()

    @Volatile
    private var latestNodeTargets: Map<Int, CapturedNodeTarget> = emptyMap()

    val gestureExecutor: GestureExecutor by lazy {
        GestureExecutor(
            service = this,
            displayBoundsProvider = ::getDisplayBounds,
            targetLookup = { nodeId -> latestNodeTargets[nodeId] },
            onDispatchWindowChanged = { startMs, endMs, inFlight ->
                touchOverrideDetector.recordDispatchWindow(startMs, endMs, inFlight)
            },
        )
    }

    val overlayController: OverlayController by lazy {
        OverlayController(
            service = this,
            gestureExecutorProvider = { gestureExecutor },
        ).apply {
            onOwnOverlayTouchCallback = { eventTimeMs ->
                touchOverrideDetector.recordOwnOverlayTouch(eventTimeMs)
            }
            onExternalTouchDownCallback = { eventTimeMs, source ->
                evaluateTouchOverride(
                    source = source,
                    eventTimeMs = eventTimeMs,
                    eventPackage = null,
                    isOwnOverlayPackage = false,
                )
            }
        }
    }

    val safetyActionExecutor: SafetyActionExecutor by lazy {
        SafetyActionExecutor(
            gestureExecutorProvider = { gestureExecutor },
            confirmationPrompter = { decision -> overlayController.requestConfirmation(decision) },
            appPackageResolver = { appName -> AppLaunchResolver.findLaunchablePackage(this, appName) },
            appLauncher = { pkg -> AppLaunchResolver.launchPackage(this, pkg) },
        )
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        _isConnected.value = true
        killSwitchDetector.reset()
        AgentRuntimeHolder.getInstance(this).bindAccessibilityService(this)
        val bounds = getDisplayBounds()
        Log.d(
            TAG,
            "MobileUseAccessibilityService connected (Phase 6 Safety + KillSwitch) display=${bounds.widthPx}x${bounds.heightPx}@${bounds.densityDpi}dpi",
        )
    }

    override fun onKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN && event.action == KeyEvent.ACTION_DOWN) {
            val triggered = killSwitchDetector.onVolumeDownActionDown(
                eventTimeMs = event.eventTime,
                repeatCount = event.repeatCount,
            )
            if (triggered) {
                triggerEmergencyStop("Volume Down ×2")
                return true
            }
        }
        return false
    }

    fun triggerEmergencyStop(source: String) {
        Log.w("SafetyGate", "EMERGENCY STOP triggered by $source")
        _killSwitchState.update { current ->
            KillSwitchState(
                triggerCount = current.triggerCount + 1,
                lastSource = source,
                lastTimestampMs = System.currentTimeMillis(),
            )
        }
        overlayController.triggerEmergencyStopFromKillSwitch(source)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        overlayController.onConfigurationChanged()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val eventType = event.eventType
        val label = when (eventType) {
            AccessibilityEvent.TYPE_TOUCH_INTERACTION_START -> "TYPE_TOUCH_INTERACTION_START"
            AccessibilityEvent.TYPE_VIEW_CLICKED -> "TYPE_VIEW_CLICKED"
            AccessibilityEvent.TYPE_VIEW_LONG_CLICKED -> "TYPE_VIEW_LONG_CLICKED"
            AccessibilityEvent.TYPE_VIEW_CONTEXT_CLICKED -> "TYPE_VIEW_CONTEXT_CLICKED"
            else -> return
        }
        val eventPkg = event.packageName?.toString()
        val isOwnPackage = eventPkg == packageName
        evaluateTouchOverride(
            source = label,
            eventTimeMs = event.eventTime,
            eventPackage = eventPkg,
            isOwnOverlayPackage = isOwnPackage,
        )
    }

    private fun evaluateTouchOverride(
        source: String,
        eventTimeMs: Long,
        eventPackage: String?,
        isOwnOverlayPackage: Boolean,
    ) {
        val runtime = AgentRuntimeHolder.peek()
        val isRunning = runtime?.orchestrator?.state?.value?.isRunning == true
        val nearOwnOverlay = touchOverrideDetector.isNearOwnOverlayTouch(eventTimeMs)
        val external = touchOverrideDetector.isExternalUserTouch(
            eventTimeMs = eventTimeMs,
            eventTypeMatches = true,
            isOwnOverlayPackage = isOwnOverlayPackage,
        )
        if (isRunning) {
            Log.d(
                TAG,
                "TouchOverride event=$source pkg=${eventPackage ?: "n/a"} t=$eventTimeMs " +
                    "ownPkg=$isOwnOverlayPackage nearOwnOverlay=$nearOwnOverlay external=$external",
            )
        }
        if (external && isRunning) {
            runtime?.onExternalUserTouch(source)
        }
    }

    override fun onInterrupt() {
        Log.d(TAG, "MobileUseAccessibilityService interrupted")
    }

    override fun onUnbind(intent: Intent?): Boolean {
        Log.d(TAG, "MobileUseAccessibilityService unbound")
        overlayController.hideOverlays()
        clearActiveState()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        AgentRuntimeHolder.peek()?.onAccessibilityServiceDestroyed(this)
        MlKitSomDetector.close()
        overlayController.destroy()
        clearActiveState()
        super.onDestroy()
    }

    /**
     * Obtains screen bounds strictly via WindowMetrics and density via Configuration.densityDpi.
     * Never uses deprecated Display.getRealMetrics().
     */
    fun getDisplayBounds(): DisplayBounds {
        val wm = getSystemService(WindowManager::class.java)
        val rect = wm.currentWindowMetrics.bounds
        return DisplayBounds(
            widthPx = rect.width(),
            heightPx = rect.height(),
            densityDpi = resources.configuration.densityDpi,
        )
    }

    fun capturePrunedTree(logOutput: Boolean = true): PrunedTreeResult? {
        val root = try {
            rootInActiveWindow
        } catch (e: Exception) {
            Log.w(TAG, "rootInActiveWindow threw ${e.message}")
            return null
        }

        val display = getDisplayBounds()
        val imeVisible = AccessibilityNodeAdapter.isImeVisible(this)
        val rawTree = try {
            AccessibilityNodeAdapter.toRawTree(root)
        } finally {
            AccessibilityNodeAdapter.recycleIfLegacy(root)
        }

        val result = pruner.prune(
            root = rawTree,
            screenWidthPx = display.widthPx,
            screenHeightPx = display.heightPx,
            densityDpi = display.densityDpi,
            keyboardVisible = imeVisible,
        )
        latestNodeTargets = result.targets

        if (logOutput) {
            logChunked(
                "PrunedTree (visited=${result.visitedCount}, candidates=${result.candidateCount}, truncated=${result.truncated}):\n" +
                    UiTreePruner.formatObservationForLog(result.observation),
            )
        }
        return result
    }

    private fun clearActiveState() {
        latestNodeTargets = emptyMap()
        if (instance === this) {
            instance = null
        }
        _isConnected.value = false
    }

    private fun logChunked(message: String) {
        val chunkSize = 3500
        if (message.length <= chunkSize) {
            Log.d(TAG, message)
            return
        }
        var offset = 0
        var part = 1
        while (offset < message.length) {
            val end = (offset + chunkSize).coerceAtMost(message.length)
            Log.d(TAG, "[part $part] ${message.substring(offset, end)}")
            offset = end
            part += 1
        }
    }

    companion object {
        private const val TAG = "AccessibilityCore"

        private val _isConnected = MutableStateFlow(false)
        val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

        private val _killSwitchState = MutableStateFlow(KillSwitchState())
        val killSwitchState: StateFlow<KillSwitchState> = _killSwitchState.asStateFlow()

        @Volatile
        var instance: MobileUseAccessibilityService? = null
            private set
    }
}
