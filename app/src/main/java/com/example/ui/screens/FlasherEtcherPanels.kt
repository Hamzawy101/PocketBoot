package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Card
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.ui.components.AutoMarqueeText
import com.example.ui.components.StatusBadge
import com.example.ui.theme.EmeraldOk
import com.example.ui.theme.forgeCardBorder
import com.example.ui.theme.forgeCardColors
import com.example.ui.theme.forgeCardContainerColor
import com.example.usb.FlashEngineKind
import com.example.usb.FlashOptions
import com.example.usb.ImageAnalysisResult
import com.example.usb.ImageArchiveContainer
import com.example.usb.ImageKind
import com.example.usb.UsbDeviceInfo
import com.example.usb.formatBytes

@Composable
fun SmartEngineSelectorSection(
    selectedEngine: FlashEngineKind,
    selectedImage: ImageAnalysisResult?,
    userOverrodeEngine: Boolean,
    enabled: Boolean,
    onSelectEngine: (FlashEngineKind) -> Unit,
    onApplyRecommendation: () -> Unit
) {
    var reasoningExpanded by remember(selectedImage?.uriString) {
        mutableStateOf(selectedImage != null)
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            FlashEngineKind.entries.forEach { engine ->
                val isSelected = selectedEngine == engine
                val isRecommended = selectedImage?.recommendedEngine == engine
                val shortTitle = if (engine == FlashEngineKind.RUFUS) "Rufus" else "balenaEtcher"
                val icon = if (engine == FlashEngineKind.RUFUS) Icons.Rounded.Build else Icons.Rounded.Layers

                Card(
                    onClick = { if (enabled) onSelectEngine(engine) },
                    shape = MaterialTheme.shapes.medium,
                    border = forgeCardBorder(
                        defaultBorder = BorderStroke(
                            width = if (isSelected) 1.5.dp else 1.dp,
                            color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                        ),
                        highlighted = isSelected
                    ),
                    colors = forgeCardColors(
                        defaultContainerColor = if (isSelected) {
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f)
                        } else {
                            MaterialTheme.colorScheme.surface
                        },
                        highlighted = isSelected
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 68.dp)
                        .testTag("engine_${engine.name.lowercase()}")
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.fillMaxWidth().padding(12.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = icon,
                                    contentDescription = null,
                                    tint = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = shortTitle,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (isRecommended) {
                                Text(
                                    text = "Suggested",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = EmeraldOk
                                )
                            }
                        }
                        Text(
                            text = if (engine == FlashEngineKind.RUFUS) {
                                "Boot modes, GPT/MBR & Windows tweaks"
                            } else {
                                "3-step .gz/.xz/.zip stream + SHA-256 verify"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        if (selectedImage != null && selectedImage.recommendationHeadline.isNotBlank()) {
            Card(
                shape = MaterialTheme.shapes.medium,
                colors = forgeCardColors(
                    defaultContainerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.26f)
                ),
                border = forgeCardBorder(
                    defaultBorder = BorderStroke(
                        1.dp,
                        if (userOverrodeEngine) MaterialTheme.colorScheme.tertiary.copy(alpha = 0.6f) else EmeraldOk.copy(alpha = 0.45f)
                    )
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clickable { reasoningExpanded = !reasoningExpanded }
                            .testTag("smart_recommendation_toggle")
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                            Icon(
                                imageVector = Icons.Rounded.AutoAwesome,
                                contentDescription = null,
                                tint = if (userOverrodeEngine) MaterialTheme.colorScheme.tertiary else EmeraldOk,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Smart Auto-Detection",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = selectedImage.recommendationHeadline,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                        Icon(
                            imageVector = if (reasoningExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            contentDescription = "Toggle engine recommendation details"
                        )
                    }

                    AnimatedVisibility(visible = reasoningExpanded) {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.padding(top = 6.dp)
                        ) {
                            selectedImage.recommendationReasons.forEach { reason ->
                                Text(
                                    text = "• $reason",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (userOverrodeEngine) {
                                Spacer(Modifier.height(2.dp))
                                FilledTonalButton(
                                    onClick = onApplyRecommendation,
                                    enabled = enabled,
                                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("apply_recommended_engine_btn")
                                ) {
                                    Text("Switch Back to ${selectedImage.recommendedEngine.label}")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EtcherWorkflowPanel(
    selectedImage: ImageAnalysisResult?,
    selectedDevice: UsbDeviceInfo?,
    options: FlashOptions,
    enabled: Boolean,
    onUpdateOptions: (FlashOptions) -> Unit
) {
    Card(
        shape = MaterialTheme.shapes.medium,
        colors = forgeCardColors(),
        border = forgeCardBorder(),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(14.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("balenaEtcher 3-Step Pipeline", style = MaterialTheme.typography.titleMedium)
                StatusBadge(
                    label = "Etcher Mode",
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }

            // Step 1: Select Image
            Surface(
                shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.surfaceVariant,
                border = forgeCardBorder(),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Storage, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Step 1 • Flash from File", style = MaterialTheme.typography.titleSmall)
                    }
                    if (selectedImage == null) {
                        Text(
                            text = "Pick an .iso, .img, .raw, .vhd, .gz, .xz, or .zip image at the top.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        AutoMarqueeText(
                            text = selectedImage.displayName,
                            style = MaterialTheme.typography.bodyMedium
                        )
                        val payloadStr = if (selectedImage.estimatedPayloadBytes > 0L) {
                            formatBytes(selectedImage.estimatedPayloadBytes)
                        } else {
                            "Streaming size"
                        }
                        val innerNote = selectedImage.innerEntryName?.let { " → Entry: $it" } ?: ""
                        Text(
                            text = "${selectedImage.archiveContainer.label}$innerNote • Payload: $payloadStr",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (selectedImage.detectedKind == ImageKind.WINDOWS_ISO) {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
                                Icon(Icons.Rounded.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = "Windows ISOs generally require Rufus ISO extraction mode to boot on UEFI/BIOS PCs.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.tertiary
                                )
                            }
                        }
                    }
                }
            }

            // Step 2: Target Guard
            Surface(
                shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.surfaceVariant,
                border = forgeCardBorder(),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Usb, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Step 2 • Target Drive Safety Check", style = MaterialTheme.typography.titleSmall)
                    }
                    if (selectedDevice == null) {
                        Text(
                            text = "Connect and select a removable USB flash drive below.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        Text(
                            text = "Selected: ${selectedDevice.productName} (VID:PID ${selectedDevice.vidPidHex})",
                            style = MaterialTheme.typography.bodySmall
                        )
                        Text(
                            text = "Removable Mass Storage BOT interface verified. Phone internal storage is isolated.",
                            style = MaterialTheme.typography.labelSmall,
                            color = EmeraldOk
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Unlock Large Drive Guard (>256 GB)", style = MaterialTheme.typography.labelMedium)
                                Text(
                                    text = "Safety lock prevents accidentally wiping large external USB SSDs.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = options.allowLargeDriveEtcher,
                                onCheckedChange = { onUpdateOptions(options.copy(allowLargeDriveEtcher = it)) },
                                enabled = enabled,
                                modifier = Modifier.testTag("etcher_large_drive_switch")
                            )
                        }
                    }
                }
            }

            // Step 3: Flash & Verify
            Surface(
                shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.surfaceVariant,
                border = forgeCardBorder(),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Shield, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Step 3 • Write & Post-Flash Validation", style = MaterialTheme.typography.titleSmall)
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Validate Write (SHA-256 Read-Back)", style = MaterialTheme.typography.bodySmall)
                            Text(
                                text = if (selectedImage?.archiveContainer != ImageArchiveContainer.NONE &&
                                    selectedImage?.archiveContainer != null
                                ) {
                                    "Decompresses on-the-fly, flushes SCSI cache, then compares target SHA-256."
                                } else {
                                    "Reads back written sectors and verifies SHA-256 digest against source stream."
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = options.verifyEtcherWrite,
                            onCheckedChange = { onUpdateOptions(options.copy(verifyEtcherWrite = it)) },
                            enabled = enabled,
                            modifier = Modifier.testTag("etcher_verify_switch")
                        )
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf("1. Decompress & Write", "2. Cache Sync", "3. SHA-256 Verify").forEach { stage ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = EmeraldOk, modifier = Modifier.size(14.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(stage, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
    }
}
