package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.AppSettings
import com.example.data.local.DownloadTaskEntity
import com.example.data.local.SavedImageEntity
import com.example.ui.components.AutoMarqueeText
import com.example.ui.components.ConfirmDestructiveDialog
import com.example.ui.components.HeroBannerCard
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusBadge
import com.example.ui.components.UsbDeviceSummaryRow
import com.example.ui.theme.EmeraldOk
import com.example.ui.theme.LocalGlassTheme
import com.example.ui.theme.LocalIsDarkTheme
import com.example.ui.theme.LocalLiquidBgBackdrop
import com.example.ui.theme.LocalListScrollingProvider
import com.example.ui.theme.LocalScaffoldContentPadding
import com.example.ui.theme.forgeCardBorder
import com.example.ui.theme.forgeCardColors
import com.example.ui.theme.forgeCardContainerColor
import com.example.ui.theme.forgeLiquidGlass
import com.example.ui.theme.isLiquidRefractionSupported
import com.example.ui.theme.liquidChromeTint
import com.example.ui.theme.liquidEdgeBorderColor
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberCombinedBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.example.usb.FlashEngineKind
import com.example.usb.FlashMode
import com.example.usb.FlashOptions
import com.example.usb.FlashProgressState
import com.example.usb.ImageAnalysisResult
import com.example.usb.ImageArchiveContainer
import com.example.usb.ImageChecksums
import com.example.usb.ImageKind
import com.example.usb.RufusBootSelection
import com.example.usb.RufusImageOption
import com.example.usb.UsbDeviceInfo
import com.example.usb.formatBytes
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FlasherScreen(
    isUsbHostSupported: Boolean,
    devices: List<UsbDeviceInfo>,
    selectedDeviceId: Int?,
    selectedImage: ImageAnalysisResult?,
    selectedFlashMode: FlashMode,
    flashOptions: FlashOptions,
    userOverrodeEngine: Boolean,
    isAnalyzingImage: Boolean,
    imageChecksums: ImageChecksums?,
    checksumProgress: Float?,
    downloadTasks: List<DownloadTaskEntity>,
    flashProgress: FlashProgressState,
    settings: AppSettings,
    savedImages: List<SavedImageEntity>,
    onRefreshUsb: () -> Unit,
    onSelectDevice: (Int) -> Unit,
    onRequestUsbPermission: (Int) -> Unit,
    onImagePicked: (Uri) -> Unit,
    onLoadSavedImage: (SavedImageEntity) -> Unit,
    onSelectFlashEngine: (FlashEngineKind) -> Unit,
    onApplyRecommendedEngine: () -> Unit,
    onSelectRufusBootSelection: (RufusBootSelection) -> Unit,
    onSelectRufusImageOption: (RufusImageOption) -> Unit,
    onUpdateFlashOptions: (FlashOptions) -> Unit,
    onComputeChecksums: () -> Unit,
    onOpenLinuxWizard: (openQueueTab: Boolean) -> Unit,
    onPauseDownloadTask: (String) -> Unit,
    onResumeDownloadTask: (String) -> Unit,
    onCancelDownloadTask: (String) -> Unit,
    onLoadCompletedDownload: (DownloadTaskEntity) -> Unit,
    onStartFlash: (UsbDeviceInfo, ImageAnalysisResult?) -> Unit,
    onAbortFlash: () -> Unit,
    onResetFlashState: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showConfirmDialog by remember { mutableStateOf(false) }

    val imagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) onImagePicked(uri)
    }

    val massStorageDevices = remember(devices) { devices.filter { it.isMassStorage } }
    val selectedDevice = remember(devices, selectedDeviceId) {
        devices.firstOrNull { it.deviceId == selectedDeviceId }
    }

    val isFlashing = flashProgress is FlashProgressState.Active
    val effectiveMode = if (flashOptions.engineKind == FlashEngineKind.BALENA_ETCHER) {
        FlashMode.RAW_DD
    } else {
        selectedFlashMode
    }
    val hasValidSource = when (flashOptions.engineKind) {
        FlashEngineKind.BALENA_ETCHER -> selectedImage != null
        FlashEngineKind.RUFUS -> selectedImage != null ||
            effectiveMode == FlashMode.NON_BOOTABLE_FORMAT
    }

    if (showConfirmDialog && selectedDevice != null && hasValidSource) {
        val targetLabel = when (effectiveMode) {
            FlashMode.NON_BOOTABLE_FORMAT -> "Non-Bootable Format (${flashOptions.partitionScheme.label} + ${flashOptions.fileSystem.label})"
            else -> selectedImage?.displayName ?: "OS Image"
        }
        val extraSummary = if (flashOptions.engineKind == FlashEngineKind.BALENA_ETCHER) {
            "Engine: balenaEtcher Pipeline"
        } else {
            "Engine: Rufus (${effectiveMode.label})"
        }
        ConfirmDestructiveDialog(
            title = "Erase & Write ${selectedDevice.productName}?",
            body = "All existing partitions and data on ${selectedDevice.productName} (VID:PID ${selectedDevice.vidPidHex}) will be permanently overwritten.\n\n" +
                "Operation: $targetLabel\n$extraSummary",
            confirmLabel = "Erase & Write",
            onConfirm = {
                showConfirmDialog = false
                onStartFlash(selectedDevice, selectedImage)
            },
            onDismiss = { showConfirmDialog = false }
        )
    }

    val listState = rememberLazyListState()
    val isGlass = LocalGlassTheme.current
    val isDark = LocalIsDarkTheme.current
    val layoutDirection = LocalLayoutDirection.current
    val scaffoldPadding = LocalScaffoldContentPadding.current
    val bgBackdrop = LocalLiquidBgBackdrop.current
    val listBackdrop = rememberLayerBackdrop()
    val ctaBackdrop = if (bgBackdrop != null) {
        rememberCombinedBackdrop(bgBackdrop, listBackdrop)
    } else {
        listBackdrop
    }
    val readyToFlash = hasValidSource &&
        selectedDevice != null &&
        selectedDevice.isMassStorage &&
        selectedDevice.hasPermission &&
        !isFlashing
    val needsPermissionCta = selectedDevice != null &&
        selectedDevice.isMassStorage &&
        !selectedDevice.hasPermission
    val ctaEnabled = needsPermissionCta || readyToFlash

    Box(modifier = modifier.fillMaxSize()) {
        CompositionLocalProvider(LocalListScrollingProvider provides { listState.isScrollInProgress }) {
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(
                    start = scaffoldPadding.calculateStartPadding(layoutDirection) + 14.dp,
                    top = scaffoldPadding.calculateTopPadding() + 14.dp,
                    end = scaffoldPadding.calculateEndPadding(layoutDirection) + 14.dp,
                    bottom = scaffoldPadding.calculateBottomPadding() + 86.dp
                ),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .fillMaxSize()
                    .then(if (isGlass) Modifier.layerBackdrop(listBackdrop) else Modifier)
            ) {
        item(key = "flasher_hero", contentType = "hero") {
            Column(modifier = Modifier.widthIn(max = 840.dp).fillMaxWidth()) {
                HeroBannerCard(
                    title = "USB Image Flasher",
                    subtitle = if (isUsbHostSupported) {
                        "Rufus & balenaEtcher Engines • SCSI BOT"
                    } else {
                        "USB Host API unavailable on this hardware"
                    },
                    badgeText = if (massStorageDevices.isNotEmpty()) {
                        "${massStorageDevices.size} Drive"
                    } else {
                        "No Drive"
                    },
                    badgeActive = massStorageDevices.any { it.hasPermission },
                    icon = Icons.Rounded.Bolt
                ) {
                    Spacer(Modifier.height(10.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        FilledTonalButton(
                            onClick = {
                                imagePicker.launch(
                                    arrayOf(
                                        "application/octet-stream",
                                        "application/x-iso9660-image",
                                        "*/*"
                                    )
                                )
                            },
                            enabled = !isFlashing,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("pick_image_button")
                        ) {
                            Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Pick File", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                        }
                        FilledTonalButton(
                            onClick = { onOpenLinuxWizard(false) },
                            enabled = !isFlashing,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("open_iso_downloader_btn")
                        ) {
                            Icon(Icons.Rounded.CloudDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Get ISO", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                        }
                        OutlinedButton(
                            onClick = onRefreshUsb,
                            enabled = !isFlashing,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                            modifier = Modifier.weight(0.85f).heightIn(min = 48.dp).testTag("rescan_usb_button")
                        ) {
                            Icon(Icons.Rounded.Refresh, contentDescription = "Scan USB Bus", modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Scan", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }

        if (downloadTasks.isNotEmpty()) {
            item(key = "flasher_download_queue", contentType = "queue_summary") {
                Column(modifier = Modifier.widthIn(max = 840.dp).fillMaxWidth()) {
                    FlasherDownloadQueueSummaryCard(
                        tasks = downloadTasks,
                        onPauseTask = onPauseDownloadTask,
                        onResumeTask = onResumeDownloadTask,
                        onCancelTask = onCancelDownloadTask,
                        onLoadIntoFlasher = onLoadCompletedDownload,
                        onOpenDownloadManager = { onOpenLinuxWizard(true) }
                    )
                }
            }
        }

        item(key = "flasher_progress", contentType = "progress") {
            AnimatedVisibility(visible = flashProgress !is FlashProgressState.Idle) {
                Column(modifier = Modifier.widthIn(max = 840.dp).fillMaxWidth()) {
                    FlashProgressCard(
                        state = flashProgress,
                        onAbort = onAbortFlash,
                        onDismiss = onResetFlashState
                    )
                }
            }
        }

        // Source Image & Analysis
        item(key = "flasher_source_header", contentType = "header") {
            Column(modifier = Modifier.widthIn(max = 840.dp).fillMaxWidth()) {
                SectionHeader(
                    title = "1. Source Image & Checksums",
                    subtitle = "Supports .iso, .img, .raw, .vhd, .gz, .xz, and .zip archives"
                )
            }
        }

        item(key = "flasher_source_card", contentType = "source_card") {
            Column(modifier = Modifier.widthIn(max = 840.dp).fillMaxWidth()) {

                if (isAnalyzingImage) {
                    Card(
                        shape = MaterialTheme.shapes.medium,
                        colors = forgeCardColors(),
                        border = forgeCardBorder(),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(16.dp)) {
                            CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.5.dp)
                            Spacer(Modifier.width(12.dp))
                            Text("Inspecting container, MBR/GPT, ISO9660 & OS payload...", style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                } else if (selectedImage == null) {
                    Card(
                        shape = MaterialTheme.shapes.medium,
                        colors = forgeCardColors(),
                        border = forgeCardBorder(),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.fillMaxWidth().padding(20.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Description,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(36.dp)
                            )
                            Spacer(Modifier.height(8.dp))
                            Text("No Image Selected", style = MaterialTheme.typography.titleMedium)
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "Pick an ISO/IMG/archive above, download Linux or Android images via OS Hunter, or choose Non-Bootable Format in Rufus Mode below.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                } else {
                    ImageAnalysisCard(
                        image = selectedImage,
                        checksums = imageChecksums,
                        checksumProgress = checksumProgress,
                        onComputeChecksums = onComputeChecksums
                    )
                }
            }
        }

        // Quick Recent Authorized Images
        if (savedImages.isNotEmpty() && !isFlashing) {
            item(key = "flasher_recent_header", contentType = "sub_header") {
                Column(modifier = Modifier.widthIn(max = 840.dp).fillMaxWidth()) {
                    Text(
                        text = "Recent Authorized Images",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            items(
                items = savedImages.take(3),
                key = { saved -> "recent_img_${saved.uri}" },
                contentType = { "recent_img" }
            ) { saved ->
                Surface(
                    onClick = { onLoadSavedImage(saved) },
                    shape = MaterialTheme.shapes.small,
                    border = forgeCardBorder(),
                    color = forgeCardContainerColor(),
                    modifier = Modifier.widthIn(max = 840.dp).fillMaxWidth()
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            AutoMarqueeText(
                                text = saved.displayName,
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                text = "${saved.osHint} • ${formatBytes(saved.sizeBytes)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        StatusBadge(
                            label = if (saved.bootable) "Bootable" else "Raw",
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    }
                }
            }
        }

        // Smart Engine Selector (Rufus vs balenaEtcher + Expandable Auto-Detection)
        item(key = "flasher_engine_header", contentType = "header") {
            Column(modifier = Modifier.widthIn(max = 840.dp).fillMaxWidth()) {
                SectionHeader(
                    title = "2. Flashing Engine",
                    subtitle = "Auto-detects the optimal tool or switch manually anytime"
                )
            }
        }
        item(key = "flasher_engine_selector", contentType = "engine_selector") {
            Column(modifier = Modifier.widthIn(max = 840.dp).fillMaxWidth()) {
                SmartEngineSelectorSection(
                    selectedEngine = flashOptions.engineKind,
                    selectedImage = selectedImage,
                    userOverrodeEngine = userOverrodeEngine,
                    enabled = !isFlashing,
                    onSelectEngine = onSelectFlashEngine,
                    onApplyRecommendation = onApplyRecommendedEngine
                )
            }
        }

        // Engine-specific Workspace (Rufus OR balenaEtcher)
        item(key = "flasher_engine_workspace_${flashOptions.engineKind.name}", contentType = "engine_workspace") {
            Column(modifier = Modifier.widthIn(max = 840.dp).fillMaxWidth()) {
                if (flashOptions.engineKind == FlashEngineKind.BALENA_ETCHER) {
                    EtcherWorkflowPanel(
                        selectedImage = selectedImage,
                        selectedDevice = selectedDevice,
                        options = flashOptions,
                        enabled = !isFlashing,
                        onUpdateOptions = onUpdateFlashOptions
                    )
                } else {
                    RufusDriveOptionsCard(
                        flashMode = selectedFlashMode,
                        selectedImage = selectedImage,
                        options = flashOptions,
                        enabled = !isFlashing,
                        onSelectBootSelection = onSelectRufusBootSelection,
                        onSelectImageOption = onSelectRufusImageOption,
                        onUpdateOptions = onUpdateFlashOptions
                    )
                }
            }
        }

        // Step 3: Target USB Flash Drive
        item(key = "flasher_target_header", contentType = "header") {
            Column(modifier = Modifier.widthIn(max = 840.dp).fillMaxWidth()) {
                SectionHeader(
                    title = "3. Target USB Flash Drive",
                    subtitle = "Connect flash drive via USB-C OTG adapter and grant hardware access"
                )
            }
        }

        if (massStorageDevices.isEmpty()) {
            item(key = "flasher_no_drive", contentType = "empty_state") {
                Column(modifier = Modifier.widthIn(max = 840.dp).fillMaxWidth()) {
                    Card(
                        shape = MaterialTheme.shapes.medium,
                        colors = forgeCardColors(),
                        border = forgeCardBorder(),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.fillMaxWidth().padding(20.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Usb,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(36.dp)
                            )
                            Spacer(Modifier.height(8.dp))
                            Text("No USB Mass Storage Drive Detected", style = MaterialTheme.typography.titleMedium)
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = if (devices.isEmpty()) {
                                    "Plug in a USB flash drive or SD card reader via OTG, then tap Scan."
                                } else {
                                    "${devices.size} non-storage USB device(s) detected on bus. Attach a Mass Storage drive and tap Scan."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        } else {
            items(
                items = massStorageDevices,
                key = { "usb_dev_${it.deviceId}" },
                contentType = { "usb_device" }
            ) { dev ->
                Column(modifier = Modifier.widthIn(max = 840.dp).fillMaxWidth()) {
                    UsbDeviceSummaryRow(
                        device = dev,
                        selected = dev.deviceId == selectedDeviceId,
                        onSelect = { onSelectDevice(dev.deviceId) },
                        onRequestPermission = { onRequestUsbPermission(dev.deviceId) }
                    )
                }
            }
        }
            }
        }

        // Floating liquid glass main action button kept outside listBackdrop (zero self-capture)
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(
                    start = scaffoldPadding.calculateStartPadding(layoutDirection) + 14.dp,
                    end = scaffoldPadding.calculateEndPadding(layoutDirection) + 14.dp,
                    bottom = scaffoldPadding.calculateBottomPadding() + 12.dp
                )
        ) {
            val ctaShape = RoundedCornerShape(28.dp)
            val refracting = isLiquidRefractionSupported()
            val ctaGlassTint = if (ctaEnabled) {
                MaterialTheme.colorScheme.primary.copy(
                    alpha = when {
                        refracting -> if (isDark) 0.78f else 0.86f
                        else -> if (isDark) 0.90f else 0.94f
                    }
                )
            } else {
                liquidChromeTint(
                    isDark = isDark,
                    refracting = refracting,
                    alphaDark = if (refracting) 0.78f else 0.90f,
                    alphaLight = if (refracting) 0.88f else 0.94f
                )
            }
            val ctaGlassBorder = if (ctaEnabled) {
                Color.White.copy(alpha = if (isDark) 0.36f else 0.72f)
            } else {
                liquidEdgeBorderColor(isDark)
            }
            val ctaModifier = Modifier
                .widthIn(max = 840.dp)
                .fillMaxWidth()
                .heightIn(min = 54.dp)
                .then(
                    if (isGlass) {
                        Modifier.forgeLiquidGlass(
                            shape = ctaShape,
                            backdrop = ctaBackdrop,
                            enabled = true,
                            isDark = isDark,
                            tintColor = ctaGlassTint,
                            borderColor = ctaGlassBorder,
                            blurRadius = 14.dp,
                            refractionHeight = 12.dp,
                            refractionAmount = 20.dp,
                            includeShadow = true
                        )
                    } else {
                        Modifier
                    }
                )
            val ctaColors = if (isGlass) {
                ButtonDefaults.buttonColors(
                    containerColor = Color.Transparent,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    disabledContainerColor = Color.Transparent,
                    disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    disabledContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            val ctaBorder = if (!isGlass && !ctaEnabled) {
                BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            } else {
                null
            }
            val ctaElevation = if (isGlass) {
                ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp)
            } else {
                ButtonDefaults.buttonElevation(
                    defaultElevation = 3.dp,
                    pressedElevation = 1.dp,
                    disabledElevation = 2.dp
                )
            }

            if (needsPermissionCta && selectedDevice != null) {
                Button(
                    onClick = { onRequestUsbPermission(selectedDevice.deviceId) },
                    shape = ctaShape,
                    colors = ctaColors,
                    border = ctaBorder,
                    elevation = ctaElevation,
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                    modifier = ctaModifier.testTag("request_target_usb_permission_btn")
                ) {
                    Icon(Icons.Rounded.VerifiedUser, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "Grant USB Access to ${selectedDevice.productName}",
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            } else {
                val ctaLabel = when {
                    isFlashing -> "Operation in Progress..."
                    !hasValidSource -> "Select an Image to Flash"
                    selectedDevice == null || !selectedDevice.isMassStorage -> "Connect a USB Drive"
                    flashOptions.engineKind == FlashEngineKind.BALENA_ETCHER -> "Flash! (balenaEtcher)"
                    effectiveMode == FlashMode.NON_BOOTABLE_FORMAT -> "Format USB Drive (${flashOptions.fileSystem.label})"
                    else -> "Start Rufus Flash"
                }
                Button(
                    onClick = {
                        if (selectedDevice != null && hasValidSource) {
                            if (settings.safeConfirmationRequired) {
                                showConfirmDialog = true
                            } else {
                                onStartFlash(selectedDevice, selectedImage)
                            }
                        }
                    },
                    enabled = readyToFlash,
                    shape = ctaShape,
                    colors = ctaColors,
                    border = ctaBorder,
                    elevation = ctaElevation,
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                    modifier = ctaModifier.testTag("start_flash_button")
                ) {
                    Icon(
                        imageVector = when {
                            readyToFlash || isFlashing -> Icons.Rounded.Bolt
                            !hasValidSource -> Icons.Rounded.Description
                            else -> Icons.Rounded.Usb
                        },
                        contentDescription = null
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = ctaLabel,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun ImageAnalysisCard(
    image: ImageAnalysisResult,
    checksums: ImageChecksums?,
    checksumProgress: Float?,
    onComputeChecksums: () -> Unit
) {
    Card(
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    AutoMarqueeText(
                        text = image.displayName,
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = "${image.osHint} • ${formatBytes(image.sizeBytes)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.width(8.dp))
                StatusBadge(
                    label = when {
                        image.archiveContainer != ImageArchiveContainer.NONE -> image.archiveContainer.label
                        image.detectedKind == ImageKind.WINDOWS_ISO -> "Windows ISO"
                        image.detectedKind == ImageKind.LINUX_HYBRID_ISO -> "Linux Hybrid"
                        image.detectedKind == ImageKind.RAW_DISK_IMG -> "Raw Disk"
                        else -> "ISO / Binary"
                    },
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                )
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = "Layout: ${image.partitionHint}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary
            )
            if (image.notes.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                image.notes.forEach { note ->
                    Text(
                        text = "• $note",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (image.hasLargeInstallWim && note.contains("4 GiB")) {
                            MaterialTheme.colorScheme.tertiary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }
            }
            ImageChecksumPanel(
                checksums = checksums,
                checksumProgress = checksumProgress,
                onComputeChecksums = onComputeChecksums
            )
        }
    }
}

@Composable
private fun FlashProgressCard(
    state: FlashProgressState,
    onAbort: () -> Unit,
    onDismiss: () -> Unit
) {
    Card(
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            when (state) {
                is FlashProgressState.Active -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                if (state.totalSteps > 1) {
                                    StatusBadge(
                                        label = "Step ${state.stepIndex}/${state.totalSteps}",
                                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                }
                                Text(state.phase, style = MaterialTheme.typography.titleMedium)
                            }
                            Text(
                                text = state.detail,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(
                            onClick = onAbort,
                            modifier = Modifier.testTag("abort_flash_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Cancel,
                                contentDescription = "Abort Flash",
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    if (state.progress > 0f) {
                        LinearProgressIndicator(
                            progress = { state.progress },
                            modifier = Modifier.fillMaxWidth().height(8.dp)
                        )
                    } else {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth().height(8.dp))
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "${(state.progress * 100).toInt()}% • ${formatBytes(state.bytesProcessed)} / ${formatBytes(state.totalBytes)}",
                            style = MaterialTheme.typography.labelMedium
                        )
                        Text(
                            text = String.format(Locale.US, "%.1f MB/s • ETA %ds", state.speedMbps, state.etaSeconds),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }

                is FlashProgressState.Completed -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = "Flash Completed",
                            tint = EmeraldOk,
                            modifier = Modifier.size(28.dp)
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Operation Completed Safely", style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = "${formatBytes(state.bytesWritten)} → ${state.targetDeviceName} " +
                                    String.format(Locale.US, "(%.1f MB/s)", state.averageSpeedMbps) +
                                    if (state.verified) " • Verified" else "",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        OutlinedButton(onClick = onDismiss) {
                            Text("Clear")
                        }
                    }
                    state.warnings.forEach { warn ->
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "• $warn",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.tertiary
                        )
                    }
                }

                is FlashProgressState.Failed -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.ErrorOutline,
                            contentDescription = "Flash Failed",
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(28.dp)
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Flash Failed", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.error)
                            Text(state.reason, style = MaterialTheme.typography.bodySmall)
                        }
                        OutlinedButton(
                            onClick = onDismiss,
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)
                        ) {
                            Text("Dismiss")
                        }
                    }
                }

                FlashProgressState.Cancelled -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Operation Aborted by User", style = MaterialTheme.typography.titleMedium)
                        OutlinedButton(onClick = onDismiss) { Text("Dismiss") }
                    }
                }

                FlashProgressState.Idle -> Unit
            }
        }
    }
}
