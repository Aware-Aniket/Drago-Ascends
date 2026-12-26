package com.skydive.mobileuse.service

import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.skydive.mobileuse.audio.ContinuousEngineMode
import com.skydive.mobileuse.audio.VoicePhase
import com.skydive.mobileuse.runtime.AgentRuntimeHolder
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

class QuickSettingsVoiceEntryActivity : ComponentActivity() {

    private var startRequested = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setBackgroundDrawableResource(android.R.color.transparent)
    }

    override fun onResume() {
        super.onResume()
        if (startRequested) return
        startRequested = true

        try {
            ContextCompat.startForegroundService(
                this,
                Intent(this, QuickSettingsVoiceService::class.java)
                    .setAction(QuickSettingsVoiceService.ACTION_START),
            )
        } catch (e: Exception) {
            Log.e(TAG, "Unable to start Quick Settings voice session", e)
            Toast.makeText(this, "Drago Ascends could not start listening.", Toast.LENGTH_LONG).show()
            finish()
            return
        }

        lifecycleScope.launch {
            val voiceState = withTimeoutOrNull(START_TIMEOUT_MS) {
                AgentRuntimeHolder.getInstance(this@QuickSettingsVoiceEntryActivity)
                    .voiceState
                    .first { state ->
                        state.continuousMode ||
                            state.phase == VoicePhase.ERROR ||
                            (state.continuousEngineMode == ContinuousEngineMode.CLOUD_STT_API &&
                                !state.cloudSttHasApiKey)
                    }
            }
            if (voiceState == null) {
                Toast.makeText(
                    this@QuickSettingsVoiceEntryActivity,
                    "Drago Ascends could not start listening.",
                    Toast.LENGTH_LONG,
                ).show()
            } else if (voiceState.phase == VoicePhase.ERROR) {
                Toast.makeText(
                    this@QuickSettingsVoiceEntryActivity,
                    "Drago Ascends could not start listening.",
                    Toast.LENGTH_LONG,
                ).show()
            } else if (!voiceState.continuousMode &&
                voiceState.continuousEngineMode == ContinuousEngineMode.CLOUD_STT_API &&
                !voiceState.cloudSttHasApiKey
            ) {
                Toast.makeText(
                    this@QuickSettingsVoiceEntryActivity,
                    "API Voice needs a saved Gemini API key. Configure it in Drago Ascends or switch to Local Vosk.",
                    Toast.LENGTH_LONG,
                ).show()
            }
            finish()
        }
    }

    companion object {
        private const val TAG = "QuickSettingsVoiceEntry"
        private const val START_TIMEOUT_MS = 5000L
    }
}
