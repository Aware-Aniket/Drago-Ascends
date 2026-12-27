package com.drago.ascends

import android.Manifest
import android.accessibilityservice.AccessibilityServiceInfo
import android.app.Activity
import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.media.AudioAttributes
import android.media.SoundPool
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.util.Log
import android.view.WindowManager
import android.view.accessibility.AccessibilityManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.drago.ascends.overlay.OverlayController
import com.drago.ascends.service.MobileUseAccessibilityService
import com.drago.ascends.service.QuickSettingsTileService
import com.drago.ascends.service.QuickSettingsVoiceService
import com.drago.ascends.service.ScreenCaptureService
import com.drago.ascends.ui.DashboardScreen
import com.drago.ascends.ui.DashboardViewModel
import com.drago.ascends.ui.theme.DragoTheme

class MainActivity : ComponentActivity() {

    private val viewModel: DashboardViewModel by viewModels()
    private var qsTileStatus by mutableStateOf<String?>(null)
    private var soundPool: SoundPool? = null
    @Volatile
    private var chainBreakSoundId: Int = 0
    @Volatile
    private var chainBreakLoaded: Boolean = false

    private val requestAudioPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        Log.d(TAG, "RECORD_AUDIO permission result: granted=$granted")
        viewModel.onAudioPermissionResult(granted)
        refreshSystemStatus()
    }

    private val requestNotificationsPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        Log.d(TAG, "POST_NOTIFICATIONS permission result: granted=$granted")
        viewModel.onNotificationsPermissionResult(granted)
        refreshSystemStatus()
    }

    private val requestScreenCapture = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        val data = result.data
        if (result.resultCode == Activity.RESULT_OK && data != null) {
            // Single-use consent Intent: forward immediately to ScreenCaptureService and never store it.
            val startIntent = Intent(this, ScreenCaptureService::class.java).apply {
                action = ScreenCaptureService.ACTION_START
                putExtra(ScreenCaptureService.EXTRA_RESULT_CODE, result.resultCode)
                putExtra(ScreenCaptureService.EXTRA_RESULT_DATA, data)
            }
            try {
                ContextCompat.startForegroundService(this, startIntent)
            } catch (e: RuntimeException) {
                Log.w("MediaProj", "Could not start screen capture", e)
                Toast.makeText(this, "Could not start screen sharing. Try again from Home.", Toast.LENGTH_LONG).show()
            }
        } else {
            Log.d("MediaProj", "MediaProjection consent cancelled (resultCode=${result.resultCode})")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val darkBars = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(statusBarStyle = darkBars, navigationBarStyle = darkBars)
        if (viewModel.uiState.value.flagSecureDemoEnabled) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
        Log.d(TAG, "MainActivity created (SDK ${Build.VERSION.SDK_INT})")
        initChainBreakSoundPool()
        refreshSystemStatus()
        consumeOverlayIntent(intent)

        setContent {
            DragoTheme {
                val lifecycleOwner = LocalLifecycleOwner.current
                DisposableEffect(lifecycleOwner) {
                    val observer = LifecycleEventObserver { _, event ->
                        if (event == Lifecycle.Event.ON_RESUME) {
                            refreshSystemStatus()
                        }
                    }
                    lifecycleOwner.lifecycle.addObserver(observer)
                    onDispose {
                        lifecycleOwner.lifecycle.removeObserver(observer)
                    }
                }

                val uiState by viewModel.uiState.collectAsStateWithLifecycle()
                DashboardScreen(
                    uiState = uiState,
                    onOpenAccessibilitySettings = ::openAccessibilitySettings,
                    onRequestAudioPermission = {
                        requestAudioPermission.launch(Manifest.permission.RECORD_AUDIO)
                    },
                    onRequestNotificationsPermission = ::requestNotificationsIfRequired,
                    onOpenAppSettings = ::openAppDetailsSettings,
                    qsTileStatus = qsTileStatus,
                    onAddQuickSettingsTile = ::requestAddQuickSettingsTile,
                    onBaseUrlChanged = viewModel::onBaseUrlChanged,
                    onModelIdChanged = viewModel::onModelIdChanged,
                    onPingOllama = viewModel::pingLaptopOllama,
                    onProviderModeSelected = viewModel::onProviderModeSelected,
                    onCloudBaseUrlChanged = viewModel::onCloudBaseUrlChanged,
                    onCloudModelIdChanged = viewModel::onCloudModelIdChanged,
                    onSaveCloudApiKey = viewModel::saveCloudApiKey,
                    onClearCloudApiKey = viewModel::clearCloudApiKey,
                    onTestCloudApi = viewModel::testCloudApiConnection,
                    onPacingSelected = viewModel::onPacingSelected,
                    onDumpPrunedTree = viewModel::triggerDumpPrunedTreeWithDelay,
                    onSelfTapTargetClicked = viewModel::onSelfTapTargetClicked,
                    onTestSelfTap = viewModel::triggerTestSelfTap,
                    onResetStuckTouch = viewModel::triggerResetStuckTouch,
                    onToggleOverlays = viewModel::toggleOverlays,
                    onShowTestCircle = viewModel::showTestCircle,
                    onShowTestArrow = viewModel::showTestArrow,
                    onShowTestTapRipple = viewModel::showTestTapRipple,
                    onShowTestCaption = viewModel::showTestCaption,
                    onClearOverlayAnnotations = viewModel::clearOverlayAnnotations,
                    onToggleOverlayMicMute = viewModel::toggleOverlayMicMuted,
                    onSetOverlayVisualState = viewModel::setOverlayVisualState,
                    onOpenTextCommandSheet = viewModel::openTextCommandSheet,
                    onDismissTextCommandSheet = viewModel::dismissTextCommandSheet,
                    onTextCommandDraftChanged = viewModel::onTextCommandDraftChanged,
                    onSubmitTextCommand = viewModel::submitTextCommand,
                    onStartScreenCapture = ::launchScreenCaptureConsent,
                    onStopScreenCapture = ::stopScreenCaptureService,
                    onFlagSecureDemoToggled = ::applyFlagSecureDemo,
                    onBenchmarkThinkToggled = viewModel::onBenchmarkThinkToggled,
                    onBenchmarkVisionToggled = viewModel::onBenchmarkVisionToggled,
                    onBenchmarkSparseToggled = viewModel::onBenchmarkSparseToggled,
                    onBenchmarkGoalChanged = viewModel::onBenchmarkGoalChanged,
                    onRunBenchmark = viewModel::runLaptopBrainBenchmark,
                    onCancelBenchmark = viewModel::cancelLaptopBrainBenchmark,
                    onSpeakOrBargeIn = { startVoiceIfPermitted(useOrchestratorWhenIdle = false) },
                    onOrchestratorSpeakOrSteer = { startVoiceIfPermitted(useOrchestratorWhenIdle = true) },
                    onStopVoiceLoopback = { viewModel.stopVoiceLoopback("Interrupt button") },
                    onTestSpokenReply = viewModel::speakSampleReplyForInterruptTest,
                    onPreferOfflineSttToggled = viewModel::onPreferOfflineSttToggled,
                    onTtsMutedToggled = viewModel::onTtsMutedToggled,
                    onTestSafetyAllow = viewModel::testSafetyAllowSafe,
                    onTestSafetyBlockPassword = viewModel::testSafetyBlockPassword,
                    onTestSafetyBlockUpi = viewModel::testSafetyBlockUpi,
                    onTestSafetyAmberModal = viewModel::testSafetyAmberModalPay,
                    onTestPromptSanitizer = viewModel::testPromptSanitizer,
                    onOrchestratorGoalChanged = viewModel::onOrchestratorGoalChanged,
                    onOrchestratorThinkToggled = viewModel::onOrchestratorThinkToggled,
                    onOrchestratorVisionToggled = viewModel::onOrchestratorVisionToggled,
                    onOrchestratorSpeakToggled = viewModel::onOrchestratorSpeakToggled,
                    onSilentActionNarrationToggled = viewModel::onSilentActionNarrationToggled,
                    onContinuousVoiceModeToggled = ::toggleContinuousVoiceIfPermitted,
                    onContinuousEngineModeSelected = viewModel::onContinuousEngineModeSelected,
                    onCloudSttModelIdChanged = viewModel::onCloudSttModelIdChanged,
                    onVadSensitivitySelected = viewModel::onVadSensitivitySelected,
                    onVoskSpeechGateToggled = viewModel::onVoskSpeechGateToggled,
                    onContinuousMidTaskModeSelected = viewModel::onContinuousMidTaskModeSelected,
                    onOpenDiagnosticsForApiKey = viewModel::onOpenDiagnosticsForApiKey,
                    onDownloadVoskModel = viewModel::onDownloadVoskModel,
                    onClearOrchestratorQueue = viewModel::clearOrchestratorQueue,
                    onStartOrchestratorTask = viewModel::startOrchestratorTask,
                    onStopOrchestratorTask = { viewModel.stopOrchestratorTask("Stop Task button") },
                    onViewLatestTrace = viewModel::viewLatestTracePreview,
                    onClearTraces = viewModel::clearAllTraces,
                    onSubmitDirectCommand = viewModel::submitDirectCommand,
                    onCompleteOnboarding = viewModel::completeOnboarding,
                    onReplayOnboarding = viewModel::replayOnboarding,
                    onSoundEffectsToggled = viewModel::onSoundEffectsToggled,
                    onPlayChainBreakSfx = ::playChainBreakSfx,
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        consumeOverlayIntent(intent)
    }

    private fun consumeOverlayIntent(intent: Intent?) {
        if (intent?.getBooleanExtra(OverlayController.EXTRA_OPEN_TEXT_COMMAND_SHEET, false) == true) {
            intent.removeExtra(OverlayController.EXTRA_OPEN_TEXT_COMMAND_SHEET)
            viewModel.openTextCommandSheet()
        }
    }

    private fun refreshSystemStatus() {
        val accessibilityEnabled = isAccessibilityServiceEnabled(this)
        val audioGranted = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED
        val notificationsRuntimeRequired = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
        val notificationsGranted = if (notificationsRuntimeRequired) {
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }

        viewModel.updateSystemStatus(
            accessibilityEnabled = accessibilityEnabled,
            audioGranted = audioGranted,
            notificationsGranted = notificationsGranted,
            notificationsRuntimeRequired = notificationsRuntimeRequired,
        )
    }

    private fun requestNotificationsIfRequired() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            requestNotificationsPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    private fun requestAddQuickSettingsTile() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            val msg = "Requires Android 13+. Add Drago Ascends via Quick Settings → Edit."
            qsTileStatus = msg
            Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
            return
        }
        val statusBarManager = getSystemService(StatusBarManager::class.java)
        if (statusBarManager == null) {
            val msg = "StatusBarManager unavailable. Add Drago Ascends via Control Center → Edit."
            qsTileStatus = msg
            Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
            return
        }
        try {
            statusBarManager.requestAddTileService(
                ComponentName(this, QuickSettingsTileService::class.java),
                getString(R.string.quick_settings_tile_label),
                Icon.createWithResource(this, R.drawable.ic_tile_voice),
                mainExecutor,
            ) { resultCode ->
                val msg = when (resultCode) {
                    StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED ->
                        "Quick Settings tile added"
                    StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED ->
                        "Quick Settings tile already added"
                    StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_NOT_ADDED ->
                        "Tile request dismissed"
                    else ->
                        "Could not add tile (code $resultCode). Try Control Center → Edit."
                }
                qsTileStatus = msg
                Log.d(TAG, "requestAddTileService result=$resultCode ($msg)")
                Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
            }
        } catch (e: Exception) {
            val msg = "Unable to request tile: ${e.message ?: e.javaClass.simpleName}"
            qsTileStatus = msg
            Log.w(TAG, msg, e)
            Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
        }
    }

    private fun toggleContinuousVoiceIfPermitted(enabled: Boolean) {
        if (!enabled) {
            viewModel.setContinuousVoiceMode(false)
            return
        }
        val granted = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            if (!MobileUseAccessibilityService.isConnected.value) {
                Toast.makeText(this, "Connect Accessibility before starting voice.", Toast.LENGTH_LONG).show()
                return
            }
            try {
                QuickSettingsVoiceService.startFromVisibleActivity(this)
            } catch (e: RuntimeException) {
                Toast.makeText(this, "Could not start listening. Check microphone access.", Toast.LENGTH_LONG).show()
            }
        } else {
            Log.d(TAG, "Requesting RECORD_AUDIO before enabling continuous voice mode")
            requestAudioPermission.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    private fun startVoiceIfPermitted(useOrchestratorWhenIdle: Boolean = false) {
        val granted = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            viewModel.startVoiceOrBargeIn(useOrchestratorWhenIdle = useOrchestratorWhenIdle)
        } else {
            Log.d(TAG, "Requesting RECORD_AUDIO before starting SpeechRecognizer")
            requestAudioPermission.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    private fun launchScreenCaptureConsent() {
        val manager = getSystemService(MediaProjectionManager::class.java)
        requestScreenCapture.launch(manager.createScreenCaptureIntent())
    }

    private fun stopScreenCaptureService() {
        val stopIntent = Intent(this, ScreenCaptureService::class.java).apply {
            action = ScreenCaptureService.ACTION_STOP
        }
        startService(stopIntent)
    }

    private fun applyFlagSecureDemo(enabled: Boolean) {
        if (enabled) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
        viewModel.onFlagSecureDemoToggled(enabled)
    }

    private fun openAccessibilitySettings() {
        val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
        startActivity(intent)
    }

    private fun openAppDetailsSettings() {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", packageName, null)
        }
        startActivity(intent)
    }

    private fun isAccessibilityServiceEnabled(context: Context): Boolean {
        val expectedComponent = ComponentName(context, MobileUseAccessibilityService::class.java)
        val am = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager
        val enabledByManager = am
            ?.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
            ?.any { info ->
                val serviceInfo = info.resolveInfo?.serviceInfo ?: return@any false
                serviceInfo.packageName == expectedComponent.packageName &&
                    serviceInfo.name == expectedComponent.className
            } == true
        if (enabledByManager) return true

        val enabledServices = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
        ) ?: return false

        val expectedFlat = expectedComponent.flattenToString()
        val expectedShort = expectedComponent.flattenToShortString()
        return enabledServices.split(':').any { entry ->
            entry.equals(expectedFlat, ignoreCase = true) ||
                entry.equals(expectedShort, ignoreCase = true)
        }
    }

    override fun onDestroy() {
        soundPool?.setOnLoadCompleteListener(null)
        soundPool?.release()
        soundPool = null
        chainBreakLoaded = false
        chainBreakSoundId = 0
        super.onDestroy()
    }

    private fun initChainBreakSoundPool() {
        try {
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            val pool = SoundPool.Builder()
                .setMaxStreams(1)
                .setAudioAttributes(attrs)
                .build()
            pool.setOnLoadCompleteListener { _, sampleId, status ->
                if (sampleId == chainBreakSoundId && status == 0) {
                    chainBreakLoaded = true
                }
            }
            chainBreakSoundId = pool.load(this, R.raw.chain_break, 1)
            soundPool = pool
        } catch (e: Exception) {
            Log.w(TAG, "SoundPool init skipped: ${e.message}")
        }
    }

    private fun playChainBreakSfx() {
        if (!viewModel.uiState.value.soundEffectsEnabled) return
        if (hasPlayedChainBreakThisLaunch) {
            Log.d(TAG, "Chain-break SFX skipped (already played this app launch)")
            return
        }
        val pool = soundPool ?: return
        if (!chainBreakLoaded || chainBreakSoundId == 0) return
        try {
            hasPlayedChainBreakThisLaunch = pool.play(chainBreakSoundId, 0.85f, 0.85f, 1, 0, 1.0f) != 0
        } catch (e: Exception) {
            Log.w(TAG, "SoundPool play skipped: ${e.message}")
        }
    }

    companion object {
        private const val TAG = "MobileUse"

        @Volatile
        private var hasPlayedChainBreakThisLaunch: Boolean = false
    }
}
