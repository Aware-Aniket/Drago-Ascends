package com.drago.ascends.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.SecureFlagPolicy
import com.drago.ascends.R
import com.drago.ascends.core.model.BrainProviderMode
import com.drago.ascends.core.model.CloudApiPreset
import com.drago.ascends.core.model.ServerConfig
import com.drago.ascends.core.network.ModelEndpoint
import com.drago.ascends.core.network.OllamaPingResult
import com.drago.ascends.core.security.credentialOrigin
import com.drago.ascends.ui.theme.CrimsonSoft
import com.drago.ascends.ui.theme.DragoTextSecondary
import com.drago.ascends.ui.theme.EmeraldAct
import com.drago.ascends.ui.theme.GlassSurface
import com.drago.ascends.ui.theme.MoltenAmber

internal fun presetForUrl(url: String): CloudApiPreset? =
    CloudApiPreset.PRESETS.firstOrNull { it.baseUrl == url.trim().trimEnd('/') }

/** Test drafts without changing the active connection. Only Save commits a new provider. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun AiConnectionSheet(
    uiState: DashboardUiState,
    geminiVoiceOnly: Boolean,
    onDismiss: () -> Unit,
    onSaveProvider: (BrainProviderMode, String, String) -> Unit,
    onSaveCloudApiKey: (String, String) -> Boolean,
    onClearCloudApiKey: (String) -> Unit,
    onTestCloudApi: (String, String, String) -> Unit,
    onPingOllama: (String, String) -> Unit,
) {
    val gemini = CloudApiPreset.GEMINI
    var mode by remember(geminiVoiceOnly) {
        mutableStateOf(if (geminiVoiceOnly) BrainProviderMode.CLOUD_API else uiState.providerMode)
    }
    var cloudUrl by remember(geminiVoiceOnly) { mutableStateOf(if (geminiVoiceOnly) gemini.baseUrl else uiState.cloudBaseUrl) }
    var cloudModel by remember(geminiVoiceOnly) { mutableStateOf(if (geminiVoiceOnly) gemini.defaultModel else uiState.cloudModelId) }
    var localUrl by remember { mutableStateOf(uiState.baseUrl) }
    var localModel by remember { mutableStateOf(uiState.modelId) }
    val isCloud = mode == BrainProviderMode.CLOUD_API
    val url = (if (isCloud) cloudUrl else localUrl).trim()
    val model = (if (isCloud) cloudModel else localModel).trim()
    val preset = remember(cloudUrl) { presetForUrl(cloudUrl) }
    var editUrl by remember { mutableStateOf(preset == null) }
    val origin = remember(mode, url) { if (isCloud) credentialOrigin(url) else null }
    val saved = origin != null && origin in uiState.savedKeyOrigins
    // Never carry an unsaved credential across hosts or into Android's saved state.
    var draftKey by remember(origin) { mutableStateOf("") }
    var confirmRemoval by remember(origin) { mutableStateOf(false) }
    var saveFailed by remember(url, draftKey) { mutableStateOf(false) }
    var showResult by remember(mode, url, model, draftKey, saved) { mutableStateOf(false) }
    val busy = showResult && if (isCloud) {
        uiState.apiTestState == ApiTestUiState.Testing
    } else {
        uiState.pingState == PingUiState.Pinging
    }
    val urlError = remember(isCloud, url) {
        when {
            isCloud -> ModelEndpoint.cloudChat(url).exceptionOrNull()?.message
                ?: if (origin == null) "Enter an HTTPS base URL." else null
            '?' in url || '#' in url -> "Remove query parameters and fragments from the server URL."
            else -> ModelEndpoint.ollama(url, "tags").exceptionOrNull()?.message
        }
    }
    val invalidKey = draftKey.trim().any { it !in '!'..'~' }
    val canSubmit = urlError == null && model.isNotBlank() && !busy &&
        (!isCloud || (!invalidKey && (saved || draftKey.isNotBlank())))

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = GlassSurface,
        properties = ModalBottomSheetProperties(securePolicy = SecureFlagPolicy.SecureOn),
    ) {
        val focus = LocalFocusManager.current
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = if (geminiVoiceOnly) "Gemini voice" else "AI connection",
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f).semantics { heading() },
                )
                TextButton(onClick = onDismiss) { Text("Cancel", color = DragoTextSecondary) }
            }

            if (!geminiVoiceOnly) {
                DragoSegmentedToggle(
                    options = listOf(
                        BrainProviderMode.CLOUD_API to "Cloud API",
                        BrainProviderMode.LOCAL_OLLAMA to "Local Ollama",
                    ),
                    selected = mode,
                    accentColor = MoltenAmber,
                    onSelect = {
                        focus.clearFocus()
                        mode = it
                    },
                )
            }

            if (isCloud) {
                if (!geminiVoiceOnly) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CloudApiPreset.PRESETS.forEach { choice ->
                            FilterChip(
                                selected = !editUrl && choice == preset,
                                label = { Text(choice.label) },
                                onClick = {
                                    focus.clearFocus()
                                    cloudUrl = choice.baseUrl
                                    cloudModel = choice.defaultModel
                                    editUrl = false
                                },
                            )
                        }
                        FilterChip(
                            selected = editUrl,
                            label = { Text("Custom") },
                            onClick = { editUrl = true },
                        )
                    }
                    if (editUrl) {
                        UrlField(cloudUrl, { cloudUrl = it }, "API base URL", urlError)
                    }
                    ModelField(cloudModel) { cloudModel = it }
                }
                Text(
                    text = if (geminiVoiceOnly) {
                        "Gemini receives your voice commands for transcription. Your task provider stays the same."
                    } else {
                        "This provider receives your commands, visible screen text and any screenshots you share."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                )
                CompositionLocalProvider(LocalSaveableStateRegistry provides null) {
                    OutlinedTextField(
                        value = draftKey,
                        onValueChange = { draftKey = it },
                        label = { Text(if (saved) "Replace API key (optional)" else "API key") },
                        leadingIcon = {
                            Icon(painterResource(R.drawable.ic_drago_lock), contentDescription = null)
                        },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Password,
                            autoCorrectEnabled = false,
                            imeAction = ImeAction.Done,
                        ),
                        singleLine = true,
                        isError = invalidKey,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                    )
                }
                Text(
                    text = when {
                        invalidKey -> "Remove spaces or unsupported characters from the key."
                        origin == null -> "Enter the provider’s HTTPS URL before adding a key."
                        saved && draftKey.isBlank() -> "Using the encrypted key for $origin"
                        else -> "The key goes only to $origin. Save to encrypt it on this device."
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = if (invalidKey) CrimsonSoft else DragoTextSecondary,
                )
            } else {
                Text(
                    "Run Ollama on your computer. For USB, forward the port with adb reverse tcp:11434 tcp:11434.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                UrlField(localUrl, { localUrl = it }, "Server URL", urlError)
                ModelField(localModel) { localModel = it }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ServerConfig.SUGGESTED_MODELS.forEach { choice ->
                        FilterChip(
                            selected = model == choice,
                            onClick = { localModel = choice },
                            label = { Text(choice) },
                        )
                    }
                    TextButton(onClick = {
                        localUrl = ServerConfig.DEFAULT_OLLAMA_BASE_URL
                        localModel = ServerConfig.DEFAULT_MODEL_ID
                    }) { Text("Reset defaults") }
                }
            }

            if (saveFailed) {
                ConnectionNotice("Couldn’t encrypt this key. Check your device lock and try again.", CrimsonSoft)
            } else if (showResult) {
                if (isCloud) CloudTestResult(uiState.apiTestState) else ServerTestResult(uiState.pingState)
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (!geminiVoiceOnly) {
                    OutlinedButton(
                        modifier = Modifier.weight(1f).heightIn(min = 50.dp),
                        enabled = canSubmit,
                        onClick = {
                            focus.clearFocus()
                            saveFailed = false
                            showResult = true
                            if (isCloud) {
                                onTestCloudApi(url, model, draftKey.trim())
                            } else {
                                onPingOllama(url, model)
                            }
                        },
                    ) {
                        if (busy) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        } else {
                            Text(if (isCloud) "Test API" else "Test server")
                        }
                    }
                }
                Button(
                    modifier = Modifier.weight(1f).heightIn(min = 50.dp),
                    enabled = canSubmit,
                    onClick = {
                        focus.clearFocus()
                        if (isCloud && draftKey.isNotBlank() && !onSaveCloudApiKey(url, draftKey.trim())) {
                            saveFailed = true
                        } else {
                            draftKey = ""
                            if (!geminiVoiceOnly) onSaveProvider(mode, url, model)
                            onDismiss()
                        }
                    },
                ) {
                    Text(if (isCloud && (!saved || draftKey.isNotBlank())) "Save key" else "Save")
                }
            }
            if (saved) {
                TextButton(onClick = { confirmRemoval = true }, enabled = !busy) {
                    Text("Remove saved key", color = CrimsonSoft)
                }
            }
        }
    }

    if (confirmRemoval) {
        AlertDialog(
            onDismissRequest = { confirmRemoval = false },
            title = { Text("Remove saved key?") },
            text = { Text("You’ll need to enter a new key to use $origin again.") },
            dismissButton = {
                TextButton(onClick = { confirmRemoval = false }) { Text("Cancel") }
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmRemoval = false
                    draftKey = ""
                    onClearCloudApiKey(url)
                }) { Text("Remove", color = CrimsonSoft) }
            },
        )
    }
}

@Composable
private fun UrlField(value: String, onChange: (String) -> Unit, label: String, error: String?) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false),
        singleLine = true,
        isError = error != null,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
    )
    if (error != null) {
        Text(error, color = CrimsonSoft, style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun ModelField(value: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text("Model ID") },
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
        singleLine = true,
        isError = value.isBlank(),
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
    )
}

@Composable
private fun CloudTestResult(state: ApiTestUiState) {
    when (state) {
        ApiTestUiState.Idle -> Unit
        ApiTestUiState.Testing -> ConnectionNotice("Testing connection…", MoltenAmber)
        is ApiTestUiState.Success -> ConnectionNotice(state.message, EmeraldAct)
        is ApiTestUiState.Failure -> ConnectionNotice(state.message, CrimsonSoft)
    }
}

@Composable
private fun ServerTestResult(state: PingUiState) {
    when (state) {
        PingUiState.Idle -> Unit
        PingUiState.Pinging -> ConnectionNotice("Checking Ollama…", MoltenAmber)
        is PingUiState.Completed -> when (val result = state.result) {
            is OllamaPingResult.Failure -> ConnectionNotice(result.message, CrimsonSoft)
            is OllamaPingResult.Success -> {
                val selected = if (result.targetModelFound) "Model ready" else "Selected model missing"
                val installed = result.models.joinToString().ifEmpty { "No models installed" }
                ConnectionNotice(
                    "$selected · ${result.latencyMs} ms\n$installed",
                    if (result.targetModelFound) EmeraldAct else MoltenAmber,
                )
            }
        }
    }
}

@Composable
private fun ConnectionNotice(message: String, color: Color) {
    Surface(
        color = color.copy(alpha = 0.1f),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
    ) {
        Text(
            message,
            modifier = Modifier.padding(12.dp),
            style = MaterialTheme.typography.bodyMedium,
            color = color,
        )
    }
}
