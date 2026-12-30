package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.SettingsApplications
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.ui.components.StatusBadge
import com.example.ui.theme.EmeraldOk
import com.example.ui.theme.forgeCardBorder
import com.example.ui.theme.forgeCardColors
import com.example.ui.theme.forgeLiquidDialogContainerColor
import com.example.usb.ClusterSizeChoice
import com.example.usb.FlashMode
import com.example.usb.FlashOptions
import com.example.usb.ImageAnalysisResult
import com.example.usb.ImageChecksums
import com.example.usb.ImageKind
import com.example.usb.PartitionSchemeChoice
import com.example.usb.RufusBootSelection
import com.example.usb.RufusFileSystem
import com.example.usb.RufusImageOption
import com.example.usb.WindowsCustomOptions
import com.example.usb.formatBytes
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun ImageChecksumPanel(
    checksums: ImageChecksums?,
    checksumProgress: Float?,
    onComputeChecksums: () -> Unit
) {
    val clipboardManager = LocalClipboardManager.current
    var expectedHashInput by remember { mutableStateOf("") }

    Column(modifier = Modifier.fillMaxWidth()) {
        if (checksumProgress != null) {
            Spacer(Modifier.height(10.dp))
            LinearProgressIndicator(progress = { checksumProgress }, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(4.dp))
            Text(
                text = "Computing MD5 / SHA-1 / SHA-256 / SHA-512 (${(checksumProgress * 100).toInt()}%)...",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else if (checksums == null) {
            Spacer(Modifier.height(10.dp))
            OutlinedButton(
                onClick = onComputeChecksums,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("compute_checksums_btn")
            ) {
                Icon(Icons.Rounded.Fingerprint, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Verify Checksums (MD5 / SHA-1 / SHA-256 / SHA-512)")
            }
        } else {
            Spacer(Modifier.height(10.dp))
            Card(
                shape = MaterialTheme.shapes.small,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Verified Hashes (${formatBytes(checksums.bytesHashed)} in ${checksums.durationMs} ms)",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    HashRow("MD5", checksums.md5) { clipboardManager.setText(AnnotatedString(checksums.md5)) }
                    HashRow("SHA-1", checksums.sha1) { clipboardManager.setText(AnnotatedString(checksums.sha1)) }
                    HashRow("SHA-256", checksums.sha256) { clipboardManager.setText(AnnotatedString(checksums.sha256)) }
                    HashRow("SHA-512", checksums.sha512) { clipboardManager.setText(AnnotatedString(checksums.sha512)) }

                    OutlinedTextField(
                        value = expectedHashInput,
                        onValueChange = { expectedHashInput = it },
                        label = { Text("Compare Expected Hash (Paste MD5/SHA-1/SHA-256/512)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("expected_hash_input")
                    )

                    val needle = expectedHashInput.trim().lowercase()
                    if (needle.isNotEmpty()) {
                        val matchedAlgo = when (needle) {
                            checksums.md5 -> "MD5"
                            checksums.sha1 -> "SHA-1"
                            checksums.sha256 -> "SHA-256"
                            checksums.sha512 -> "SHA-512"
                            else -> null
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = if (matchedAlgo != null) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline,
                                contentDescription = null,
                                tint = if (matchedAlgo != null) EmeraldOk else MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = if (matchedAlgo != null) {
                                    "Exact $matchedAlgo checksum match!"
                                } else {
                                    "Does not match computed MD5, SHA-1, SHA-256, or SHA-512."
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = if (matchedAlgo != null) EmeraldOk else MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HashRow(label: String, value: String, onCopy: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                text = value,
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        IconButton(onClick = onCopy) {
            Icon(Icons.Rounded.ContentCopy, contentDescription = "Copy $label", modifier = Modifier.size(16.dp))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RufusDriveOptionsCard(
    flashMode: FlashMode,
    selectedImage: ImageAnalysisResult?,
    options: FlashOptions,
    enabled: Boolean,
    onSelectBootSelection: (RufusBootSelection) -> Unit,
    onSelectImageOption: (RufusImageOption) -> Unit,
    onUpdateOptions: (FlashOptions) -> Unit
) {
    var driveAdvancedExpanded by remember { mutableStateOf(false) }
    var formatAdvancedExpanded by remember { mutableStateOf(false) }
    var showWueDialog by remember { mutableStateOf(false) }

    if (showWueDialog) {
        WindowsUserExperienceDialog(
            windowsOptions = options.windowsOptions,
            onSave = { updated ->
                onUpdateOptions(options.copy(windowsOptions = updated))
                showWueDialog = false
            },
            onDismiss = { showWueDialog = false }
        )
    }

    val imageKind = selectedImage?.detectedKind
    val showPartitionAndFormat = flashMode != FlashMode.RAW_DD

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
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Tune, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Rufus Drive Properties & Format", style = MaterialTheme.typography.titleMedium)
                }
                StatusBadge(
                    label = "Rufus Mode",
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }

            // 1. Boot Selection
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Boot Selection", style = MaterialTheme.typography.titleSmall)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    RufusBootSelection.entries.forEach { sel ->
                        FilterChip(
                            selected = options.bootSelection == sel,
                            onClick = { if (enabled) onSelectBootSelection(sel) },
                            enabled = enabled,
                            label = { Text(sel.label) },
                            modifier = Modifier.testTag("rufus_boot_${sel.name.lowercase()}")
                        )
                    }
                }
            }

            // 2. Image Option (for Windows or Linux/Optical ISOs when DISK_OR_ISO)
            if (options.bootSelection == RufusBootSelection.DISK_OR_ISO && selectedImage != null) {
                if (imageKind == ImageKind.WINDOWS_ISO) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Image Option", style = MaterialTheme.typography.titleSmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            listOf(RufusImageOption.STANDARD_WINDOWS, RufusImageOption.WINDOWS_TO_GO).forEach { opt ->
                                FilterChip(
                                    selected = options.imageOption == opt,
                                    onClick = { if (enabled) onSelectImageOption(opt) },
                                    enabled = enabled,
                                    label = {
                                        Text(
                                            if (opt == RufusImageOption.STANDARD_WINDOWS) "Standard Windows" else "Windows To Go",
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    },
                                    modifier = Modifier.weight(1f).testTag("rufus_img_opt_${opt.name.lowercase()}")
                                )
                            }
                        }
                    }
                } else if (selectedImage.supportsIsoAndDdChoice) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Image Write Mode", style = MaterialTheme.typography.titleSmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            listOf(RufusImageOption.ISO_EXTRACT, RufusImageOption.DD_IMAGE).forEach { opt ->
                                FilterChip(
                                    selected = options.imageOption == opt,
                                    onClick = { if (enabled) onSelectImageOption(opt) },
                                    enabled = enabled,
                                    label = {
                                        Text(
                                            if (opt == RufusImageOption.ISO_EXTRACT) "ISO Image Mode" else "DD Image Mode",
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    },
                                    modifier = Modifier.weight(1f).testTag("rufus_img_opt_${opt.name.lowercase()}")
                                )
                            }
                        }
                    }
                }

                if (selectedImage.hasLargeInstallWim && flashMode == FlashMode.WINDOWS_UEFI_FAT32) {
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.45f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(10.dp)) {
                            Icon(Icons.Rounded.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "install.wim (${formatBytes(selectedImage.installWimSizeBytes)}) exceeds FAT32's 4 GiB limit and will be automatically split into install.swm parts during flashing (non-solid WIM).",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onTertiaryContainer
                            )
                        }
                    }
                }
            }

            // 3. Windows User Experience Card (when Windows ISO extraction)
            if (options.bootSelection == RufusBootSelection.DISK_OR_ISO &&
                imageKind == ImageKind.WINDOWS_ISO &&
                flashMode == FlashMode.WINDOWS_UEFI_FAT32
            ) {
                val activeCount = listOf(
                    options.windowsOptions.bypassTpmSecureBootRam,
                    options.windowsOptions.bypassMicrosoftAccount,
                    options.windowsOptions.disableDataCollection,
                    options.windowsOptions.disableBitLocker,
                    options.windowsOptions.createLocalUser,
                    options.windowsOptions.setRegionalOptions
                ).count { it }

                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f),
                    border = forgeCardBorder(),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth().padding(12.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Windows User Experience", style = MaterialTheme.typography.titleSmall)
                            Text(
                                text = if (activeCount == 0) {
                                    "Unmodified Windows Setup (no autounattend.xml)"
                                } else {
                                    "$activeCount Rufus bypass / OOBE option(s) enabled"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        FilledTonalButton(
                            onClick = { showWueDialog = true },
                            enabled = enabled,
                            modifier = Modifier.heightIn(min = 48.dp).testTag("open_wue_dialog_btn")
                        ) {
                            Icon(Icons.Rounded.SettingsApplications, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Customize")
                        }
                    }
                }
            }

            // 4. Partition Scheme & Advanced Drive Properties
            if (showPartitionAndFormat) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Partition Scheme & Target System", style = MaterialTheme.typography.titleSmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        PartitionSchemeChoice.entries.forEach { scheme ->
                            FilterChip(
                                selected = options.partitionScheme == scheme,
                                onClick = {
                                    if (enabled) {
                                        onUpdateOptions(options.copy(partitionScheme = scheme))
                                    }
                                },
                                enabled = enabled,
                                label = { Text("${scheme.label} (${scheme.targetHint})") },
                                modifier = Modifier.weight(1f).testTag("scheme_${scheme.name.lowercase()}")
                            )
                        }
                    }

                    val effectiveScheme = options.partitionScheme
                    if (effectiveScheme == PartitionSchemeChoice.MBR) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .clickable { driveAdvancedExpanded = !driveAdvancedExpanded }
                                .testTag("toggle_advanced_drive_props_btn")
                        ) {
                            Text("Advanced Drive Properties (MBR)", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                            Icon(
                                imageVector = if (driveAdvancedExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                contentDescription = "Toggle advanced drive properties"
                            )
                        }
                        AnimatedVisibility(visible = driveAdvancedExpanded) {
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                CheckOptionRow(
                                    label = "Add fixes for old BIOSes (extra partition & alignment)",
                                    checked = options.addOldBiosFixes,
                                    enabled = enabled,
                                    tag = "rufus_old_bios_fix_check"
                                ) { onUpdateOptions(options.copy(addOldBiosFixes = it)) }
                                CheckOptionRow(
                                    label = "Use Rufus MBR with BIOS ID (0x80)",
                                    checked = options.rufusMbrBiosId,
                                    enabled = enabled,
                                    tag = "rufus_mbr_bios_id_check"
                                ) { onUpdateOptions(options.copy(rufusMbrBiosId = it)) }
                            }
                        }
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

                // 5. Format Options
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Format Options", style = MaterialTheme.typography.titleSmall)

                    OutlinedTextField(
                        value = options.volumeLabel,
                        onValueChange = { txt ->
                            if (enabled) onUpdateOptions(options.copy(volumeLabel = txt.take(11)))
                        },
                        label = { Text("Volume Label") },
                        enabled = enabled,
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("volume_label_input")
                    )

                    Text("File System", style = MaterialTheme.typography.labelMedium)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        val isNonBootable = flashMode == FlashMode.NON_BOOTABLE_FORMAT
                        RufusFileSystem.entries.forEach { fs ->
                            val allowed = isNonBootable || fs == RufusFileSystem.FAT32
                            val selected = if (isNonBootable) options.fileSystem == fs else fs == RufusFileSystem.FAT32
                            FilterChip(
                                selected = selected,
                                onClick = {
                                    if (enabled && allowed) {
                                        onUpdateOptions(options.copy(fileSystem = fs))
                                    }
                                },
                                enabled = enabled && allowed,
                                label = {
                                    Text(if (fs == RufusFileSystem.FAT32) "FAT32 (Large)" else fs.label)
                                },
                                modifier = Modifier.testTag("rufus_fs_${fs.name.lowercase()}")
                            )
                        }
                    }

                    Text("Cluster Size", style = MaterialTheme.typography.labelMedium)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        ClusterSizeChoice.entries.forEach { cs ->
                            FilterChip(
                                selected = options.clusterSize == cs,
                                onClick = { if (enabled) onUpdateOptions(options.copy(clusterSize = cs)) },
                                enabled = enabled,
                                label = { Text(cs.label) }
                            )
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clickable { formatAdvancedExpanded = !formatAdvancedExpanded }
                            .testTag("toggle_advanced_format_opts_btn")
                    ) {
                        Text("Advanced Format Options", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                        Icon(
                            imageVector = if (formatAdvancedExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            contentDescription = "Toggle advanced format options"
                        )
                    }

                    AnimatedVisibility(visible = formatAdvancedExpanded) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Quick Format", style = MaterialTheme.typography.bodySmall)
                                    Text(
                                        text = "Disable to zero prior filesystem signatures before formatting.",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Switch(
                                    checked = options.quickFormat,
                                    onCheckedChange = { onUpdateOptions(options.copy(quickFormat = it)) },
                                    enabled = enabled,
                                    modifier = Modifier.testTag("rufus_quick_format_switch")
                                )
                            }

                            if (options.fileSystem == RufusFileSystem.FAT32 || flashMode != FlashMode.NON_BOOTABLE_FORMAT) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("Create Extended Label & Icon (autorun.inf)", style = MaterialTheme.typography.bodySmall)
                                        Text(
                                            text = "Writes autorun.inf with custom volume label metadata.",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Switch(
                                        checked = options.createExtendedLabelIcon,
                                        onCheckedChange = { onUpdateOptions(options.copy(createExtendedLabelIcon = it)) },
                                        enabled = enabled,
                                        modifier = Modifier.testTag("extended_label_switch")
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 6. Quick Sample Bad Blocks Test (pre-write verification sweep)
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Quick Sample Bad Blocks Test (Pre-Flash)", style = MaterialTheme.typography.titleSmall)
                Text(
                    text = "Writes then reads back position-dependent patterns across all blocks (≤64 MB) or a 16 MB sample (256 × 64 KB) on larger drives.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(0 to "Off", 1 to "1 Pass", 2 to "2 Passes", 3 to "3 Passes", 4 to "4 Passes").forEach { (passes, label) ->
                        FilterChip(
                            selected = options.badBlocksPasses == passes,
                            onClick = { if (enabled) onUpdateOptions(options.copy(badBlocksPasses = passes)) },
                            enabled = enabled,
                            label = { Text(label) },
                            modifier = Modifier.testTag("rufus_bad_blocks_$passes")
                        )
                    }
                }
            }

            // 7. Linux Persistent Storage Slider (when RAW_DD + non-Windows image)
            if (flashMode == FlashMode.RAW_DD && imageKind != ImageKind.WINDOWS_ISO) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "Linux Persistent Partition: " +
                            if (options.persistenceSizeMb == 0) "0 MB (Disabled)" else "${options.persistenceSizeMb} MB (ext2 casper-rw)",
                        style = MaterialTheme.typography.titleSmall
                    )
                    Slider(
                        value = options.persistenceSizeMb.toFloat(),
                        onValueChange = { raw ->
                            val snapped = ((raw / 256f).roundToInt() * 256).coerceIn(0, 4096)
                            onUpdateOptions(options.copy(persistenceSizeMb = snapped))
                        },
                        valueRange = 0f..4096f,
                        steps = 15,
                        enabled = enabled,
                        modifier = Modifier.fillMaxWidth().testTag("persistence_slider")
                    )
                    Text(
                        text = "Appends an ext2 persistence partition in trailing free space for Ubuntu/Debian live sessions.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WindowsUserExperienceDialog(
    windowsOptions: WindowsCustomOptions,
    onSave: (WindowsCustomOptions) -> Unit,
    onDismiss: () -> Unit
) {
    var draft by remember { mutableStateOf(windowsOptions) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = forgeLiquidDialogContainerColor(MaterialTheme.colorScheme.surfaceContainerHigh),
        title = { Text("Windows User Experience") },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.verticalScroll(rememberScrollState())
            ) {
                Text(
                    text = "Generates autounattend.xml at the root of the Windows installation USB.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                CheckOptionRow(
                    label = "Remove requirement for 4GB+ RAM, Secure Boot & TPM 2.0",
                    checked = draft.bypassTpmSecureBootRam,
                    enabled = true,
                    tag = "win_bypass_tpm_check"
                ) { draft = draft.copy(bypassTpmSecureBootRam = it) }

                CheckOptionRow(
                    label = "Remove requirement for an online Microsoft account",
                    checked = draft.bypassMicrosoftAccount,
                    enabled = true,
                    tag = "win_bypass_msa_check"
                ) { draft = draft.copy(bypassMicrosoftAccount = it) }

                CheckOptionRow(
                    label = "Disable data collection (Skip privacy questions)",
                    checked = draft.disableDataCollection,
                    enabled = true,
                    tag = "win_disable_privacy_check"
                ) { draft = draft.copy(disableDataCollection = it) }

                CheckOptionRow(
                    label = "Disable BitLocker automatic device encryption",
                    checked = draft.disableBitLocker,
                    enabled = true,
                    tag = "win_disable_bitlocker_check"
                ) { draft = draft.copy(disableBitLocker = it) }

                CheckOptionRow(
                    label = "Create a local administrator account",
                    checked = draft.createLocalUser,
                    enabled = true,
                    tag = "win_create_user_check"
                ) { draft = draft.copy(createLocalUser = it) }

                if (draft.createLocalUser) {
                    OutlinedTextField(
                        value = draft.localUsername,
                        onValueChange = { draft = draft.copy(localUsername = it) },
                        label = { Text("Local Account Username") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("win_local_username_input")
                    )
                }

                CheckOptionRow(
                    label = "Set regional options (Windows Setup & system locale)",
                    checked = draft.setRegionalOptions,
                    enabled = true,
                    tag = "win_regional_options_check"
                ) { draft = draft.copy(setRegionalOptions = it) }

                if (draft.setRegionalOptions) {
                    OutlinedTextField(
                        value = draft.regionalLocaleTag,
                        onValueChange = { draft = draft.copy(regionalLocaleTag = it) },
                        label = { Text("Locale Tag (blank = device default: ${Locale.getDefault().toLanguageTag()})") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("win_regional_tag_input")
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        listOf("en-US", "en-GB", "de-DE", "fr-FR", "es-ES", "ja-JP").forEach { tag ->
                            FilterChip(
                                selected = draft.regionalLocaleTag == tag,
                                onClick = { draft = draft.copy(regionalLocaleTag = tag) },
                                label = { Text(tag) }
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            FilledTonalButton(onClick = { onSave(draft) }, modifier = Modifier.testTag("save_wue_dialog_btn")) {
                Text("OK")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@Composable
private fun CheckOptionRow(
    label: String,
    checked: Boolean,
    enabled: Boolean,
    tag: String,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(enabled = enabled) { onCheckedChange(!checked) }
    ) {
        Checkbox(
            checked = checked,
            onCheckedChange = onCheckedChange,
            enabled = enabled,
            modifier = Modifier.testTag(tag)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.weight(1f)
        )
    }
}
