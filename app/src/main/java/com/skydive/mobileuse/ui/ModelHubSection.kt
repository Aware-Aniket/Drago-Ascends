package com.skydive.mobileuse.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.skydive.mobileuse.core.model.BrainProviderMode
import com.skydive.mobileuse.core.modelhub.ModelCatalogRepository
import com.skydive.mobileuse.core.modelhub.ModelCategory
import com.skydive.mobileuse.core.modelhub.ModelDownloadStatus
import com.skydive.mobileuse.core.modelhub.ModelItemState
import com.skydive.mobileuse.runtime.AgentRuntimeHolder
import com.skydive.mobileuse.ui.theme.LocalStatusPalette

/**
 * AI Edge Gallery–inspired downloadable Model Hub card (reference prototype).
 * Driven entirely by [model_catalog.json] (or an optional remote JSON URL) so maintainers can
 * add any open-weight LiteRT-LM model—including sub-1B / million-parameter agentic models.
 */
@Composable
fun OnDeviceModelHubCard(
    activeProviderMode: BrainProviderMode,
    onUseOnDeviceMode: () -> Unit,
) {
    val context = LocalContext.current
    val runtime = remember(context) { AgentRuntimeHolder.getInstance(context) }
    val hub by runtime.modelHubState.collectAsStateWithLifecycle()
    val palette = LocalStatusPalette.current

    var expanded by rememberSaveable { mutableStateOf(false) }
    var selectedCategory by rememberSaveable { mutableStateOf<ModelCategory?>(null) }
    var showAdvanced by rememberSaveable { mutableStateOf(false) }
    var catalogUrlDraft by remember(hub.customCatalogUrl) { mutableStateOf(hub.customCatalogUrl) }
    var hfTokenDraft by remember { mutableStateOf("") }

    val filteredItems = remember(hub.items, selectedCategory) {
        ModelCatalogRepository.filterByCategory(hub.items, selectedCategory)
    }
    val readyCount = hub.items.count { it.status == ModelDownloadStatus.READY }

    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "On-Device Model Hub",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = buildString {
                            append("LiteRT-LM · ")
                            append(if (readyCount > 0) "$readyCount ready" else "Download offline models")
                            if (hub.deviceRamGb > 0) append(" · ~${hub.deviceRamGb} GB RAM")
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    text = if (expanded) "Hide" else "Browse",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold,
                )
            }

            AnimatedVisibility(visible = expanded) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Reference prototype: catalog is JSON-driven so new Gemma, Qwen, or sub-1B agentic .litertlm models can be added without UI rewrites. Free storage: ${ModelCatalogRepository.formatBytes(hub.freeStorageBytes)}.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    hub.statusMessage?.let { msg ->
                        DiagnosticBanner(
                            text = msg,
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                        )
                    }

                    // Category filter chips
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        FilterChip(
                            selected = selectedCategory == null,
                            onClick = { selectedCategory = null },
                            label = { Text("All (${hub.items.size})") },
                        )
                        ModelCategory.entries.forEach { cat ->
                            val count = hub.items.count { it.entry.category == cat }
                            FilterChip(
                                selected = selectedCategory == cat,
                                onClick = { selectedCategory = if (selectedCategory == cat) null else cat },
                                label = { Text("${cat.label} ($count)") },
                            )
                        }
                    }

                    // Model cards
                    filteredItems.forEach { item ->
                        ModelEntryCard(
                            item = item,
                            isActiveBrain = item.isSelected && activeProviderMode == BrainProviderMode.ON_DEVICE_LITERTLM,
                            onDownload = { runtime.modelManager.downloadModel(item.entry.id) },
                            onCancel = { runtime.modelManager.cancelDownload(item.entry.id) },
                            onDelete = { runtime.modelManager.deleteModel(item.entry.id) },
                            onUse = {
                                runtime.modelManager.selectModel(item.entry.id)
                                onUseOnDeviceMode()
                            },
                            onOpenLicense = { url ->
                                try {
                                    context.startActivity(
                                        Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        },
                                    )
                                } catch (_: Exception) {
                                }
                            },
                        )
                    }

                    // Advanced / Extensible Catalog & Gated Token Controls
                    TextButton(
                        onClick = { showAdvanced = !showAdvanced },
                        modifier = Modifier.align(Alignment.Start),
                    ) {
                        Text(if (showAdvanced) "Hide custom catalog & local import" else "Custom catalog URL / HF token / local files")
                    }

                    AnimatedVisibility(visible = showAdvanced) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = "Catalog source: ${hub.catalogSource}\nLocal folder: ${hub.modelsDirPath}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            OutlinedButton(
                                onClick = { runtime.modelManager.refreshLocalModels() },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text("Rescan local .litertlm files")
                            }
                            OutlinedTextField(
                                value = catalogUrlDraft,
                                onValueChange = { catalogUrlDraft = it },
                                label = { Text("Remote model_catalog.json URL (HTTPS)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Button(
                                    onClick = { runtime.modelManager.refreshRemoteCatalog(catalogUrlDraft) },
                                    enabled = !hub.refreshingCatalog,
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Text(if (hub.refreshingCatalog) "Loading…" else "Fetch Catalog")
                                }
                                OutlinedButton(
                                    onClick = { runtime.modelManager.loadBundledCatalog() },
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Text("Use Bundled")
                                }
                            }
                            OutlinedTextField(
                                value = hfTokenDraft,
                                onValueChange = { hfTokenDraft = it },
                                label = { Text("Optional HF token (in-memory only, gated models)") },
                                visualTransformation = PasswordVisualTransformation(),
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                OutlinedButton(
                                    onClick = { runtime.modelManager.setHfToken(hfTokenDraft) },
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Text(if (hub.hasHfToken) "Update Token" else "Set Token")
                                }
                                if (hub.hasHfToken) {
                                    OutlinedButton(
                                        onClick = {
                                            hfTokenDraft = ""
                                            runtime.modelManager.setHfToken(null)
                                        },
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        Text("Clear")
                                    }
                                }
                            }
                        }
                    }

                    if (!hub.items.any { it.status == ModelDownloadStatus.READY }) {
                        DiagnosticBanner(
                            text = "Tip: You can also side-load any .litertlm file (e.g. via adb push) into ${hub.modelsDirPath} and tap Rescan.",
                            containerColor = palette.warnContainer,
                            contentColor = palette.warnContent,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ModelEntryCard(
    item: ModelItemState,
    isActiveBrain: Boolean,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    onDelete: () -> Unit,
    onUse: () -> Unit,
    onOpenLicense: (String) -> Unit,
) {
    val palette = LocalStatusPalette.current
    val entry = item.entry

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (entry.recommended) "★ ${entry.displayName}" else entry.displayName,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = buildString {
                            if (entry.parameterCountLabel.isNotBlank()) {
                                append(entry.parameterCountLabel)
                                append(" · ")
                            }
                            append(ModelCatalogRepository.formatBytes(item.totalBytes))
                            if (entry.estimatedPeakRamMb > 0) {
                                append(" · ~${entry.estimatedPeakRamMb} MB peak")
                            }
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (isActiveBrain) {
                    StatusChip(
                        label = "Active",
                        containerColor = palette.okContainer,
                        contentColor = palette.okContent,
                        dotColor = palette.okDot,
                    )
                }
            }

            // Capability pills
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                MiniTag(entry.family)
                if (entry.supportsVision) MiniTag("Vision")
                if (entry.supportsToolCalling) MiniTag("Tools")
                if (entry.supportsThinking) MiniTag("Thinking")
                if (entry.requiresHfToken) MiniTag("Gated")
            }

            if (entry.description.isNotBlank()) {
                Text(
                    text = entry.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (entry.licenseUrl.isNotBlank()) {
                Text(
                    text = "Model card & license (${entry.licenseName})",
                    style = MaterialTheme.typography.labelSmall.copy(textDecoration = TextDecoration.Underline),
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.clickable { onOpenLicense(entry.licenseUrl) },
                )
            }

            item.ramWarning?.let { warning ->
                DiagnosticBanner(
                    text = warning,
                    containerColor = palette.warnContainer,
                    contentColor = palette.warnContent,
                )
            }

            item.errorMessage?.let { err ->
                DiagnosticBanner(
                    text = err,
                    containerColor = palette.errorContainer,
                    contentColor = palette.errorContent,
                )
            }

            if (item.status == ModelDownloadStatus.DOWNLOADING || item.status == ModelDownloadStatus.VERIFYING) {
                LinearProgressIndicator(
                    progress = { (item.progressPercent / 100f).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    text = if (item.status == ModelDownloadStatus.VERIFYING) {
                        "Verifying download…"
                    } else {
                        "${item.progressPercent}% · ${ModelCatalogRepository.formatBytes(item.downloadedBytes)} / ${ModelCatalogRepository.formatBytes(item.totalBytes)}"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                when (item.status) {
                    ModelDownloadStatus.READY -> {
                        Button(
                            onClick = onUse,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(if (isActiveBrain) "Using On-Device" else "Use Model")
                        }
                        OutlinedButton(onClick = onDelete) {
                            Text("Delete")
                        }
                    }
                    ModelDownloadStatus.DOWNLOADING, ModelDownloadStatus.VERIFYING -> {
                        OutlinedButton(
                            onClick = onCancel,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Cancel")
                        }
                    }
                    ModelDownloadStatus.IMPORT_ONLY -> {
                        OutlinedButton(
                            onClick = onDownload,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Import .litertlm locally")
                        }
                    }
                    ModelDownloadStatus.NOT_DOWNLOADED, ModelDownloadStatus.FAILED -> {
                        Button(
                            onClick = onDownload,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Spacer(modifier = Modifier.width(2.dp))
                            Text(
                                if (item.status == ModelDownloadStatus.FAILED) {
                                    "Retry Download"
                                } else {
                                    "Download (${ModelCatalogRepository.formatBytes(entry.sizeBytes)})"
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MiniTag(text: String) {
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}
