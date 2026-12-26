package com.skydive.mobileuse.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.core.content.getSystemService
import com.skydive.mobileuse.MainActivity
import com.skydive.mobileuse.R
import com.skydive.mobileuse.audio.VoicePhase
import com.skydive.mobileuse.runtime.AgentRuntimeHolder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

class QuickSettingsVoiceService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var observingRuntime = false
    private var isStopping = false

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> startListening(startId)
            ACTION_STOP -> stopListening(
                startId = startId,
                reason = "Quick Settings tile stopped",
                stopAgentTask = true,
            )
            else -> stopSelf(startId)
        }
        return START_NOT_STICKY
    }

    private fun startListening(startId: Int) {
        if (isRunning) return
        isStopping = false
        val hasAudioPermission = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasAudioPermission) {
            Log.w(TAG, "Refusing microphone foreground service without RECORD_AUDIO permission")
            stopSelf(startId)
            requestTileRefresh()
            return
        }
        if (!MobileUseAccessibilityService.isConnected.value || MobileUseAccessibilityService.instance == null) {
            Log.w(TAG, "Refusing Quick Settings voice session while Accessibility Service is unbound")
            stopSelf(startId)
            requestTileRefresh()
            return
        }

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_ID,
                    buildNotification(),
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE,
                )
            } else {
                startForeground(NOTIFICATION_ID, buildNotification())
            }
        } catch (e: Exception) {
            Log.e(TAG, "Unable to enter microphone foreground state", e)
            stopSelf(startId)
            requestTileRefresh()
            return
        }

        try {
            val runtime = AgentRuntimeHolder.getInstance(this)
            runtime.setContinuousVoiceMode(true)
            val voiceState = runtime.voiceState.value
            if (!voiceState.continuousMode) {
                val reason = voiceState.lastError
                    ?: voiceState.statusNotice
                    ?: "Voice engine did not enter continuous mode."
                Log.w(TAG, "Voice session did not start: $reason")
                stopForeground(STOP_FOREGROUND_REMOVE)
                requestTileRefresh()
                stopSelf(startId)
                return
            }
            isRunning = true
            observeRuntime(runtime)
            requestTileRefresh()
        } catch (e: Exception) {
            isRunning = false
            Log.e(TAG, "Unable to initialize the voice runtime", e)
            stopForeground(STOP_FOREGROUND_REMOVE)
            requestTileRefresh()
            stopSelf(startId)
        }
    }

    private fun observeRuntime(runtime: AgentRuntimeHolder) {
        if (observingRuntime) return
        observingRuntime = true
        serviceScope.launch {
            runtime.voiceState.collect { voiceState ->
                requestTileRefresh()
                if (isRunning && (!voiceState.continuousMode || voiceState.phase == VoicePhase.ERROR)) {
                    stopListening(
                        startId = 0,
                        reason = "Voice listening stopped",
                        stopAgentTask = false,
                    )
                    if (voiceState.continuousMode) {
                        runtime.stopVoice("Quick Settings voice error", disableContinuous = true)
                    }
                }
            }
        }
        serviceScope.launch {
            MobileUseAccessibilityService.isConnected.collect { connected ->
                requestTileRefresh()
                if (isRunning && !connected) {
                    Log.w(TAG, "Accessibility disconnected mid-session; stopping Quick Settings voice cleanly")
                    stopListening(
                        startId = 0,
                        reason = "Accessibility service disconnected",
                        stopAgentTask = true,
                    )
                }
            }
        }
    }

    private fun stopListening(startId: Int, reason: String, stopAgentTask: Boolean) {
        if (isStopping) return
        isStopping = true
        isRunning = false
        if (stopAgentTask) {
            AgentRuntimeHolder.peek()?.stopTask(reason)
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
        requestTileRefresh()
        if (startId > 0) {
            stopSelf(startId)
        } else {
            stopSelf()
        }
    }

    private fun buildNotification(): Notification {
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, QuickSettingsVoiceService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val openAppIntent = PendingIntent.getActivity(
            this,
            2,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return androidx.core.app.NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_tile_voice)
            .setContentTitle("Drago Ascends voice session active")
            .setContentText("Voice is starting or listening. Tap Stop to end the session.")
            .setCategory(Notification.CATEGORY_SERVICE)
            .setOngoing(true)
            .setContentIntent(openAppIntent)
            .addAction(R.drawable.ic_tile_voice, "Stop", stopIntent)
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = getSystemService<NotificationManager>() ?: return
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                "Drago Ascends voice session",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "Shown while Drago Ascends listens for voice commands."
            },
        )
    }

    private fun requestTileRefresh() {
        TileServiceRefresh.request(this)
    }

    override fun onDestroy() {
        if (isRunning) {
            isRunning = false
            AgentRuntimeHolder.peek()?.stopTask("Quick Settings voice service destroyed")
        }
        serviceScope.cancel()
        requestTileRefresh()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_START = "com.skydive.mobileuse.action.START_QS_VOICE"
        const val ACTION_STOP = "com.skydive.mobileuse.action.STOP_QS_VOICE"

        private const val TAG = "QuickSettingsVoice"
        private const val CHANNEL_ID = "skydive_quick_settings_voice"
        private const val NOTIFICATION_ID = 7312

        @Volatile
        var isRunning: Boolean = false
            private set

        fun isSessionActive(): Boolean {
            val runtime = AgentRuntimeHolder.peek()
            return isRunning ||
                runtime?.voiceState?.value?.continuousMode == true ||
                runtime?.orchestrator?.state?.value?.isRunning == true
        }
    }
}

private object TileServiceRefresh {
    fun request(context: android.content.Context) {
        android.service.quicksettings.TileService.requestListeningState(
            context,
            android.content.ComponentName(context, QuickSettingsTileService::class.java),
        )
    }
}
