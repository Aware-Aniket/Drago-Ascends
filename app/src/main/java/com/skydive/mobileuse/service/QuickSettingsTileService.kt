package com.skydive.mobileuse.service

import android.Manifest
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.util.Log
import android.view.accessibility.AccessibilityManager
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.skydive.mobileuse.MainActivity
import com.skydive.mobileuse.R
import com.skydive.mobileuse.audio.VoicePhase
import com.skydive.mobileuse.runtime.AgentRuntimeHolder

class QuickSettingsTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        renderTile()
    }

    override fun onClick() {
        super.onClick()
        if (QuickSettingsVoiceService.isSessionActive()) {
            startService(
                Intent(this, QuickSettingsVoiceService::class.java)
                    .setAction(QuickSettingsVoiceService.ACTION_STOP),
            )
        } else if (hasRequiredSetup()) {
            launchVoiceEntryActivity()
        } else if (hasAudioPermission() && isAccessibilityServiceEnabled() && !isAccessibilityServiceBound()) {
            openAppForAccessibilityReconnect()
        } else {
            openAppForSetup()
        }
        renderTile()
    }

    private fun launchVoiceEntryActivity() {
        try {
            val intent = Intent(this, QuickSettingsVoiceEntryActivity::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val pendingIntent = android.app.PendingIntent.getActivity(
                    this,
                    1,
                    intent,
                    android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE,
                )
                startActivityAndCollapse(pendingIntent)
            } else {
                @Suppress("DEPRECATION")
                startActivityAndCollapse(intent)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Unable to open the Quick Settings voice handoff", e)
            Toast.makeText(this, "Drago Ascends could not start listening.", Toast.LENGTH_LONG).show()
        }
    }

    private fun renderTile() {
        val tile = qsTile ?: return
        val ready = hasRequiredSetup()
        val needsReconnect = hasAudioPermission() && isAccessibilityServiceEnabled() && !isAccessibilityServiceBound()
        val runtime = AgentRuntimeHolder.peek()
        val voiceState = runtime?.voiceState?.value
        val voiceActive = QuickSettingsVoiceService.isRunning || voiceState?.continuousMode == true
        val listening = voiceActive &&
            (voiceState?.phase == VoicePhase.LISTENING ||
                voiceState?.voskAudioStreamOpen == true)
        val processing = voiceActive &&
            (voiceState?.phase == VoicePhase.THINKING || voiceState?.phase == VoicePhase.SPEAKING)
        val taskRunning = runtime?.orchestrator?.state?.value?.isRunning == true
        val active = voiceActive || taskRunning
        tile.state = when {
            active -> Tile.STATE_ACTIVE
            else -> Tile.STATE_INACTIVE
        }
        tile.label = getString(R.string.quick_settings_tile_label)
        tile.subtitle = when {
            listening -> "Listening · tap to stop"
            processing -> "Voice active · tap to stop"
            voiceActive -> "Starting voice…"
            taskRunning -> "Agent running · tap to stop"
            needsReconnect -> "Reconnect Accessibility"
            ready -> "Tap to start listening"
            else -> "Open app to set up"
        }
        tile.contentDescription = tile.subtitle
        tile.updateTile()
    }

    private fun hasAudioPermission(): Boolean = ContextCompat.checkSelfPermission(
        this,
        Manifest.permission.RECORD_AUDIO,
    ) == PackageManager.PERMISSION_GRANTED

    private fun isAccessibilityServiceBound(): Boolean =
        MobileUseAccessibilityService.isConnected.value &&
            MobileUseAccessibilityService.instance != null

    private fun hasRequiredSetup(): Boolean =
        hasAudioPermission() && isAccessibilityServiceEnabled() && isAccessibilityServiceBound()

    private fun isAccessibilityServiceEnabled(): Boolean {
        val expected = ComponentName(this, MobileUseAccessibilityService::class.java)
        val manager = getSystemService(AccessibilityManager::class.java)
        val enabledByManager = manager
            ?.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
            ?.any { info ->
                val service = info.resolveInfo?.serviceInfo ?: return@any false
                service.packageName == expected.packageName && service.name == expected.className
            } == true
        if (enabledByManager) return true

        val enabledServices = Settings.Secure.getString(
            contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
        ) ?: return false
        val expectedFlat = expected.flattenToString()
        val expectedShort = expected.flattenToShortString()
        return enabledServices.split(':').any { entry ->
            entry.equals(expectedFlat, ignoreCase = true) ||
                entry.equals(expectedShort, ignoreCase = true)
        }
    }

    private fun openAppForAccessibilityReconnect() {
        val intent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val pendingIntent = android.app.PendingIntent.getActivity(
                this,
                2,
                intent,
                android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE,
            )
            startActivityAndCollapse(pendingIntent)
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
        Toast.makeText(
            this,
            "Drago Ascends Accessibility isn't connected — toggle it OFF → ON in Settings.",
            Toast.LENGTH_LONG,
        ).show()
    }

    private fun openAppForSetup() {
        val intent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val pendingIntent = android.app.PendingIntent.getActivity(
                this,
                0,
                intent,
                android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE,
            )
            startActivityAndCollapse(pendingIntent)
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
        Toast.makeText(this, "Grant microphone permission and enable Drago Ascends Accessibility.", Toast.LENGTH_LONG)
            .show()
    }

    companion object {
        private const val TAG = "QuickSettingsTile"
    }
}
