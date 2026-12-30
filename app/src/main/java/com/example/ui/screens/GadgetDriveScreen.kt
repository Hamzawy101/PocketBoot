package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddCircleOutline
import androidx.compose.material.icons.rounded.AdminPanelSettings
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DesktopWindows
import androidx.compose.material.icons.rounded.DiscFull
import androidx.compose.material.icons.rounded.Eject
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.boot.FolderIsoItem
import com.example.boot.MiniOsBuildResult
import com.example.root.GadgetBackend
import com.example.root.RootProbeResult
import com.example.root.StagedBootImage
import com.example.ui.components.AutoMarqueeText
import com.example.ui.components.HeroBannerCard
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusBadge
import com.example.ui.theme.AmberWarn
import com.example.ui.theme.CyanAccent
import com.example.ui.theme.ElectricTeal
import com.example.ui.theme.EmeraldOk
import com.example.ui.theme.JetBrainsMonoFontFamily
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.ui.platform.LocalLayoutDirection
import com.example.ui.theme.LocalListScrollingProvider
import com.example.ui.theme.LocalScaffoldContentPadding
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.SlateOutline
import com.example.ui.theme.SlateSurface
import com.example.ui.theme.SlateSurfaceVariant
import com.example.ui.theme.TextPrimaryDark
import com.example.ui.theme.TextSecondaryDark
import com.example.ui.theme.forgeCardBorder
import com.example.ui.theme.forgeCardColors
import com.example.ui.theme.forgeLiquidDialogContainerColor
import com.example.usb.formatBytes
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GadgetDriveScreen(
    rootProbe: RootProbeResult,
    stagedImages: List<StagedBootImage>,
    selectedGadgetPath: String?,
    stagingProgress: Float?,
    selectedIsoFolderUri: String?,
    folderDisplayName: String?,
    folderIsoItems: List<FolderIsoItem>,
    isScanningIsoFolder: Boolean,
    isoFolderError: String?,
    miniOsBuildResult: MiniOsBuildResult?,
    isBuildingMiniOs: Boolean,
    isProbingRoot: Boolean,
    isCollectingLogs: Boolean,
    onProbeRoot: () -> Unit,
    onRequestRoot: () -> Unit,
    onQuickConnectBootDrive: (asCdrom: Boolean) -> Unit,
    onSaveLogsToUri: (Uri) -> Unit,
    onPickIsoFolder: (Uri) -> Unit,
    onRescanIsoFolder: () -> Unit,
    onClearIsoFolder: () -> Unit,
    onBootFolderIso: (item: FolderIsoItem, cdromMode: Boolean, readOnly: Boolean) -> Unit,
    onBuildMiniOs: () -> Unit,
    onMountMiniOs: (cdromMode: Boolean, readOnly: Boolean) -> Unit,
    onFlashMiniOs: () -> Unit,
    onStageUri: (Uri) -> Unit,
    onSelectPath: (String) -> Unit,
    onMountDrive: (cdromMode: Boolean, readOnly: Boolean) -> Unit,
    onUnmountRestore: () -> Unit,
    onCreateBlankDisk: (name: String, sizeMb: Int) -> Unit,
    onDeleteStaged: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var cdromMode by remember { mutableStateOf(true) }
    var readOnlyMode by remember { mutableStateOf(true) }
    var showCreateDiskDialog by remember { mutableStateOf(false) }
    var showMiniOsPreview by remember { mutableStateOf(false) }
    var showLogs by remember { mutableStateOf(false) }
    var showManualControls by remember { mutableStateOf(false) }
    var showRootDetails by remember { mutableStateOf(false) }

    val imagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) onStageUri(uri)
    }

    val folderPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) onPickIsoFolder(uri)
    }

    val logsSaveLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        if (uri != null) onSaveLogsToUri(uri)
    }

    val canGadget = rootProbe.isRooted && rootProbe.gadgetBackend != GadgetBackend.NONE

    if (showCreateDiskDialog) {
        CreateVirtualDiskDialog(
            onCreate = { name, sizeMb ->
                showCreateDiskDialog = false
                onCreateBlankDisk(name, sizeMb)
            },
            onDismiss = { showCreateDiskDialog = false }
        )
    }

    if (showMiniOsPreview) {
        MiniOsBootPreviewDialog(
            folderName = folderDisplayName ?: "No Phone ISO Folder Selected",
            entries = folderIsoItems,
            canGadget = canGadget,
            onBootFromPreview = { item, asCdrom, readOnly ->
                showMiniOsPreview = false
                onBootFolderIso(item, asCdrom, readOnly)
            },
            onDismiss = { showMiniOsPreview = false }
        )
    }

    val listState = rememberLazyListState()
    val layoutDirection = LocalLayoutDirection.current
    val scaffoldPadding = LocalScaffoldContentPadding.current
    CompositionLocalProvider(LocalListScrollingProvider provides { listState.isScrollInProgress }) {
    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(
            start = scaffoldPadding.calculateStartPadding(layoutDirection) + 14.dp,
            top = scaffoldPadding.calculateTopPadding() + 14.dp,
            end = scaffoldPadding.calculateEndPadding(layoutDirection) + 14.dp,
            bottom = scaffoldPadding.calculateBottomPadding() + 14.dp
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier.fillMaxSize()
    ) {
        item(key = "gadget_hero", contentType = "hero") {
            Column(modifier = Modifier.widthIn(max = 840.dp).fillMaxWidth()) {
                HeroBannerCard(
                    title = "Bootable Phone Drive",
                    subtitle = if (rootProbe.isRooted) {
                        "${rootProbe.gadgetBackend.label} • UDC: ${rootProbe.udcName ?: "None"} (${rootProbe.udcState})"
                    } else {
                        "Root (su) needed for USB Gadget • Mini-OS & Flasher work without root"
                    },
                    badgeText = when {
                        rootProbe.isGadgetBound && rootProbe.activeMountedFile != null -> "Mounted"
                        canGadget -> "Root Ready"
                        rootProbe.isRooted -> "No UDC"
                        else -> "No Root"
                    },
                    badgeActive = canGadget,
                    icon = Icons.Rounded.Storage
                ) {
                    Spacer(Modifier.height(10.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(MaterialTheme.shapes.extraSmall)
                            .clickable { showRootDetails = !showRootDetails }
                            .padding(vertical = 4.dp)
                    ) {
                        Text(
                            text = "Mgr: ${rootProbe.detectedRootManagerName ?: "su"} • SELinux: ${rootProbe.selinuxMode} • USB: ${rootProbe.activeUsbConfig}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Icon(
                            imageVector = if (showRootDetails) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            contentDescription = "Toggle root environment details",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    AnimatedVisibility(visible = showRootDetails) {
                        Text(
                            text = "UID: ${rootProbe.uidOutput}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (!rootProbe.isRooted) {
                            Button(
                                onClick = onRequestRoot,
                                enabled = !isProbingRoot,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("request_root_btn")
                            ) {
                                if (isProbingRoot) {
                                    CircularProgressIndicator(
                                        strokeWidth = 2.dp,
                                        color = MaterialTheme.colorScheme.onPrimary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                } else {
                                    Icon(Icons.Rounded.AdminPanelSettings, contentDescription = null, modifier = Modifier.size(18.dp))
                                }
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = if (isProbingRoot) "Probing..." else "Request Root",
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        } else {
                            FilledTonalButton(
                                onClick = onProbeRoot,
                                enabled = !isProbingRoot,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("probe_root_btn")
                            ) {
                                Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = "Re-Probe",
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        if (!rootProbe.isRooted && rootProbe.detectedRootManagerPkg != null) {
                            OutlinedButton(
                                onClick = {
                                    runCatching {
                                        val intent = context.packageManager.getLaunchIntentForPackage(rootProbe.detectedRootManagerPkg)
                                        if (intent != null) context.startActivity(intent)
                                    }
                                },
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("open_root_manager_btn")
                            ) {
                                Icon(Icons.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = rootProbe.detectedRootManagerName ?: "Root App",
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        if (rootProbe.isRooted) {
                            OutlinedButton(
                                onClick = onUnmountRestore,
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.tertiary),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("unmount_restore_btn")
                            ) {
                                Icon(Icons.Rounded.Eject, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = "Restore USB",
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }

        // Active Mounted LUN Banner (shown only when kernel UDC + symlink + LUN are truly bound)
        if (rootProbe.isGadgetBound && rootProbe.activeMountedFile != null) {
            item(key = "gadget_active_mount", contentType = "card") {
                Column(modifier = Modifier.widthIn(max = 840.dp).fillMaxWidth()) {
                    Card(
                        shape = MaterialTheme.shapes.medium,
                        border = forgeCardBorder(
                            defaultBorder = BorderStroke(1.5.dp, EmeraldOk),
                            highlighted = true,
                            accentColor = EmeraldOk
                        ),
                        colors = forgeCardColors(
                            defaultContainerColor = EmeraldOk.copy(alpha = 0.1f),
                            highlighted = true
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("USB Gadget Emulation Active", style = MaterialTheme.typography.titleMedium, color = EmeraldOk)
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    StatusBadge(
                                        label = rootProbe.activeGadgetName?.uppercase(Locale.US) ?: "CONFIGFS",
                                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                                    )
                                    StatusBadge(
                                        label = if (rootProbe.activeCdromMode) "CD-ROM" else if (rootProbe.activeReadOnly) "USB-RO" else "USB-RW",
                                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                }
                            }
                            Spacer(Modifier.height(4.dp))
                            AutoMarqueeText(
                                text = "LUN Backing File: ${rootProbe.activeMountedFile}",
                                style = MaterialTheme.typography.labelMedium
                            )
                            Text(
                                text = "UDC: ${rootProbe.udcName ?: "none"} (${rootProbe.udcState}) • USB 2.0 Mode • ${if (rootProbe.activeReadOnly) "Read-Only" else "Read/Write"}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = if (rootProbe.udcState == "configured") {
                                    "Host PC enumerated this virtual drive! Open your PC BIOS/UEFI Boot Menu (F12 / F11 / F2) to boot."
                                } else {
                                    "Connect USB cable directly to PC USB port (avoid unpowered hubs), then tap Refresh USB Link."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = if (rootProbe.udcState == "configured") EmeraldOk else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.height(10.dp))
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                OutlinedButton(
                                    onClick = onProbeRoot,
                                    enabled = !isProbingRoot,
                                    modifier = Modifier.weight(1f).testTag("refresh_usb_link_btn")
                                ) {
                                    Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Refresh USB Link")
                                }
                                Button(
                                    onClick = onUnmountRestore,
                                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                                    modifier = Modifier.weight(1f).testTag("eject_gadget_btn")
                                ) {
                                    Icon(Icons.Rounded.Eject, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Unmount & Restore")
                                }
                            }
                        }
                    }
                }
            }
        }

        // Quick Test: Instant Connect as Bootable Drive (No External ISO Needed)
        item(key = "gadget_quick_connect", contentType = "card") {
            Column(modifier = Modifier.widthIn(max = 840.dp).fillMaxWidth()) {
                Card(
                    shape = MaterialTheme.shapes.medium,
                    border = forgeCardBorder(
                        defaultBorder = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)),
                        highlighted = true
                    ),
                    colors = forgeCardColors(
                        defaultContainerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.22f),
                        highlighted = true
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                Icon(
                                    imageVector = Icons.Rounded.Usb,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = "Quick Boot Test (No ISO)",
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            StatusBadge(
                                label = "1-Tap Test",
                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                        Text(
                            text = "Test PC BIOS/UEFI detection right away using PocketBoot's built-in Mini-OS v2.0.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Button(
                                onClick = { onQuickConnectBootDrive(false) },
                                enabled = !isBuildingMiniOs && !isProbingRoot,
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("instant_connect_usb_btn")
                            ) {
                                Icon(Icons.Rounded.Storage, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("USB Drive", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                            }
                            FilledTonalButton(
                                onClick = { onQuickConnectBootDrive(true) },
                                enabled = !isBuildingMiniOs && !isProbingRoot,
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("instant_connect_cdrom_btn")
                            ) {
                                Icon(Icons.Rounded.Album, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("CD-ROM", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }

        // Phone ISO Folder Boot Menu
        item(key = "gadget_folder_picker", contentType = "card") {
            Column(modifier = Modifier.widthIn(max = 840.dp).fillMaxWidth()) {
                SectionHeader(
                    title = "ISO Folder Catalog",
                    subtitle = "Boot any .iso / .img directly as CD-ROM or Read-Only USB"
                )
                Spacer(Modifier.height(8.dp))
                Card(
                    shape = MaterialTheme.shapes.medium,
                    colors = forgeCardColors(),
                    border = forgeCardBorder(),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            FilledTonalButton(
                                onClick = { folderPicker.launch(null) },
                                modifier = Modifier.weight(1f).testTag("pick_iso_folder_btn")
                            ) {
                                Icon(Icons.Rounded.CreateNewFolder, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(if (selectedIsoFolderUri == null) "Select ISO Folder" else "Change Folder")
                            }
                            if (selectedIsoFolderUri != null) {
                                IconButton(
                                    onClick = onRescanIsoFolder,
                                    modifier = Modifier.testTag("rescan_iso_folder_btn")
                                ) {
                                    Icon(Icons.Rounded.Refresh, contentDescription = "Rescan ISO folder")
                                }
                                IconButton(
                                    onClick = onClearIsoFolder,
                                    modifier = Modifier.testTag("clear_iso_folder_btn")
                                ) {
                                    Icon(
                                        Icons.Rounded.Close,
                                        contentDescription = "Clear ISO folder",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }

                        if (folderDisplayName != null) {
                            Spacer(Modifier.height(8.dp))
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = "Folder: $folderDisplayName",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                StatusBadge(
                                    label = "${folderIsoItems.size} image(s)",
                                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                                )
                            }
                        }

                        if (isScanningIsoFolder) {
                            Spacer(Modifier.height(10.dp))
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "Scanning folder & inspecting MBR / GPT / ISO9660 headers...",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        if (isoFolderError != null) {
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = isoFolderError,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }

                        if (stagingProgress != null) {
                            Spacer(Modifier.height(10.dp))
                            LinearProgressIndicator(
                                progress = { stagingProgress },
                                modifier = Modifier.fillMaxWidth()
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "Staging image to kernel-readable storage (${(stagingProgress * 100).toInt()}%)...",
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                    }
                }
            }
        }

        if (selectedIsoFolderUri != null && folderIsoItems.isEmpty() && !isScanningIsoFolder) {
            item(key = "gadget_folder_empty", contentType = "empty_state") {
                Column(modifier = Modifier.widthIn(max = 840.dp).fillMaxWidth()) {
                    Card(
                        shape = MaterialTheme.shapes.medium,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.fillMaxWidth().padding(18.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.DiscFull,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(30.dp)
                            )
                            Spacer(Modifier.height(6.dp))
                            Text("No .iso or .img Files Found in Folder", style = MaterialTheme.typography.titleSmall)
                            Text(
                                text = "Place Linux, Windows, or Rescue .iso/.img files inside $folderDisplayName and tap Rescan.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        } else if (folderIsoItems.isNotEmpty()) {
            itemsIndexed(folderIsoItems, key = { _, it -> it.documentUriString }) { index, item ->
                val isCurrentlyMounted = rootProbe.activeMountedFile != null &&
                    (rootProbe.activeMountedFile == item.resolvedLocalPath ||
                        rootProbe.activeMountedFile.endsWith("/${item.displayName}"))
                Column(modifier = Modifier.widthIn(max = 840.dp).fillMaxWidth()) {
                    Card(
                        shape = MaterialTheme.shapes.medium,
                        border = BorderStroke(
                            width = if (isCurrentlyMounted) 1.5.dp else 1.dp,
                            color = if (isCurrentlyMounted) EmeraldOk else MaterialTheme.colorScheme.outlineVariant
                        ),
                        colors = CardDefaults.cardColors(
                            containerColor = if (isCurrentlyMounted) {
                                EmeraldOk.copy(alpha = 0.08f)
                            } else {
                                MaterialTheme.colorScheme.surface
                            }
                        ),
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
                                        text = item.displayName,
                                        style = MaterialTheme.typography.titleSmall
                                    )
                                    Text(
                                        text = "${item.osCategory} • ${formatBytes(item.sizeBytes)} • Best: ${if (item.recommendedCdrom) "CD-ROM" else "USB-RO"}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    if (item.supportsBios) {
                                        StatusBadge(
                                            label = "BIOS",
                                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                                        )
                                    }
                                    if (item.supportsUefi) {
                                        StatusBadge(
                                            label = "UEFI",
                                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                                        )
                                    }
                                }
                            }

                            Spacer(Modifier.height(10.dp))
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                FilledTonalButton(
                                    onClick = { onBootFolderIso(item, true, true) },
                                    enabled = stagingProgress == null,
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("boot_iso_cdrom_$index")
                                ) {
                                    Icon(Icons.Rounded.Album, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("CD-ROM", style = MaterialTheme.typography.labelLarge, maxLines = 1, softWrap = false)
                                }
                                OutlinedButton(
                                    onClick = { onBootFolderIso(item, false, true) },
                                    enabled = stagingProgress == null,
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("boot_iso_usbro_$index")
                                ) {
                                    Icon(Icons.Rounded.Lock, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("USB-RO", style = MaterialTheme.typography.labelLarge, maxLines = 1, softWrap = false)
                                }
                                OutlinedButton(
                                    onClick = { onBootFolderIso(item, false, false) },
                                    enabled = stagingProgress == null,
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("boot_iso_usbrw_$index")
                                ) {
                                    Icon(Icons.Rounded.Storage, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("USB-RW", style = MaterialTheme.typography.labelLarge, maxLines = 1, softWrap = false)
                                }
                            }
                        }
                    }
                }
            }
        }

        // Custom Hybrid BIOS + UEFI Mini-OS Studio Card
        item(key = "gadget_minios_studio", contentType = "card") {
            Column(modifier = Modifier.widthIn(max = 840.dp).fillMaxWidth()) {
                SectionHeader(
                    title = "Mini-OS Boot Studio",
                    subtitle = "Hybrid disk with BIOS MBR + UEFI x64 / IA32 / ARM64 boot menu"
                )
                Spacer(Modifier.height(8.dp))
                Card(
                    shape = MaterialTheme.shapes.medium,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.14f)
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.DesktopWindows,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = "PocketBoot Mini-OS v2.0",
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            StatusBadge(
                                label = if (miniOsBuildResult != null) formatBytes(miniOsBuildResult.sizeBytes) else "40 MB Hybrid",
                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }

                        Text(
                            text = "BIOS VGA + UEFI GOP/ARM64 • ${folderIsoItems.size} cataloged ISO(s)",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        if (miniOsBuildResult != null) {
                            Text(
                                text = "Built: ${miniOsBuildResult.imageName} (${miniOsBuildResult.isoCount} entries)",
                                style = MaterialTheme.typography.labelMedium,
                                color = EmeraldOk
                            )
                        }

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Button(
                                onClick = onBuildMiniOs,
                                enabled = !isBuildingMiniOs,
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("build_minios_btn")
                            ) {
                                if (isBuildingMiniOs) {
                                    CircularProgressIndicator(
                                        strokeWidth = 2.dp,
                                        color = MaterialTheme.colorScheme.onPrimary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                } else {
                                    Icon(Icons.Rounded.Build, contentDescription = null, modifier = Modifier.size(18.dp))
                                }
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = if (miniOsBuildResult == null) "Build Mini-OS" else "Rebuild",
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            OutlinedButton(
                                onClick = { showMiniOsPreview = true },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("preview_minios_btn")
                            ) {
                                Icon(Icons.Rounded.Visibility, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Preview GUI", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                            }
                        }

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            FilledTonalButton(
                                onClick = { onMountMiniOs(false, true) },
                                enabled = canGadget && !isBuildingMiniOs,
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("mount_minios_gadget_btn")
                            ) {
                                Icon(Icons.Rounded.Storage, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Mount Drive", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                            }
                            FilledTonalButton(
                                onClick = onFlashMiniOs,
                                enabled = !isBuildingMiniOs,
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("flash_minios_usb_btn")
                            ) {
                                Icon(Icons.Rounded.Bolt, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Flash USB", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }

        // Non-rooted honest hardware diagnostic explanation
        if (!rootProbe.isRooted) {
            item(key = "gadget_root_notice", contentType = "notice") {
                Column(modifier = Modifier.widthIn(max = 840.dp).fillMaxWidth()) {
                    Card(
                        shape = MaterialTheme.shapes.medium,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.45f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "Root Diagnosis: ${rootProbe.suImplementationHint}",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.error
                            )
                            if (rootProbe.rootActionGuidance != null) {
                                Text(
                                    text = rootProbe.rootActionGuidance,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            Text(
                                text = "Kernel USB Gadget mode requires UID 0 (Magisk / KernelSU / APatch) to configure `/config/usb_gadget`. Without root, you can still build & preview the Mini-OS image and flash external USB drives via USB Host.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        // Single-File Staging & Virtual Disk Builder
        item(key = "gadget_staging_actions", contentType = "actions") {
            Column(modifier = Modifier.widthIn(max = 840.dp).fillMaxWidth()) {
                SectionHeader(
                    title = "Staged Boot Images & Virtual Disks",
                    subtitle = "App-staged ISO/IMG files & Mini-OS builds ready for kernel f_mass_storage"
                )
                Spacer(Modifier.height(10.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    FilledTonalButton(
                        onClick = { imagePicker.launch(arrayOf("*/*")) },
                        enabled = stagingProgress == null,
                        modifier = Modifier.weight(1f).testTag("stage_gadget_iso_btn")
                    ) {
                        Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Pick Single ISO")
                    }
                    OutlinedButton(
                        onClick = { showCreateDiskDialog = true },
                        enabled = stagingProgress == null,
                        modifier = Modifier.weight(1f).testTag("create_virtual_disk_btn")
                    ) {
                        Icon(Icons.Rounded.AddCircleOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("New Blank .img")
                    }
                }
            }
        }

        if (stagedImages.isEmpty() && selectedGadgetPath == null) {
            item(key = "gadget_staged_empty", contentType = "empty_state") {
                Column(modifier = Modifier.widthIn(max = 840.dp).fillMaxWidth()) {
                    Card(
                        shape = MaterialTheme.shapes.medium,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.fillMaxWidth().padding(18.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.DiscFull,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(30.dp)
                            )
                            Spacer(Modifier.height(6.dp))
                            Text("No Staged or Selected Boot Image", style = MaterialTheme.typography.titleSmall)
                            Text(
                                text = "Select an ISO folder above, build the Mini-OS image, or stage a single ISO/IMG.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        } else {
            items(stagedImages, key = { it.absolutePath }) { item ->
                val isSelected = selectedGadgetPath == item.absolutePath
                Column(modifier = Modifier.widthIn(max = 840.dp).fillMaxWidth()) {
                    Card(
                        onClick = { onSelectPath(item.absolutePath) },
                        shape = MaterialTheme.shapes.medium,
                        border = BorderStroke(
                            width = if (isSelected) 1.5.dp else 1.dp,
                            color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                        ),
                        colors = CardDefaults.cardColors(
                            containerColor = if (isSelected) {
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.22f)
                            } else {
                                MaterialTheme.colorScheme.surface
                            }
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.padding(12.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(item.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    text = "${formatBytes(item.sizeBytes)} • ${item.absolutePath}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            IconButton(onClick = { onDeleteStaged(item.absolutePath) }) {
                                Icon(
                                    imageVector = Icons.Rounded.DeleteOutline,
                                    contentDescription = "Delete staged image",
                                    tint = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }
                }
            }
        }

        // Manual Emulation Parameters & Mount Trigger (Collapsible to keep screen tidy)
        item(key = "gadget_manual_mount", contentType = "card") {
            Column(modifier = Modifier.widthIn(max = 840.dp).fillMaxWidth()) {
                Card(
                    shape = MaterialTheme.shapes.medium,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .clip(MaterialTheme.shapes.small)
                                .clickable { showManualControls = !showManualControls }
                                .testTag("toggle_manual_gadget_btn")
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Manual Gadget Mount Controls", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    text = selectedGadgetPath?.substringAfterLast('/') ?: "Custom CD-ROM / Read-Only flags",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (selectedGadgetPath != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Icon(
                                imageVector = if (showManualControls) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                contentDescription = "Toggle manual mount controls"
                            )
                        }

                        AnimatedVisibility(visible = showManualControls) {
                            Column(modifier = Modifier.padding(top = 10.dp)) {
                                Row(
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("Optical CD-ROM Mode", style = MaterialTheme.typography.titleSmall)
                                        Text(
                                            text = "Recommended for .iso installers; off for USB drive.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Switch(
                                        checked = cdromMode,
                                        onCheckedChange = {
                                            cdromMode = it
                                            if (it) readOnlyMode = true
                                        },
                                        modifier = Modifier.testTag("gadget_cdrom_switch")
                                    )
                                }
                                Spacer(Modifier.height(8.dp))
                                Row(
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("Read-Only Protection", style = MaterialTheme.typography.titleSmall)
                                        Text(
                                            text = "Prevents target PC from altering mounted image.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Switch(
                                        checked = readOnlyMode || cdromMode,
                                        onCheckedChange = { if (!cdromMode) readOnlyMode = it },
                                        enabled = !cdromMode,
                                        modifier = Modifier.testTag("gadget_ro_switch")
                                    )
                                }
                                Spacer(Modifier.height(10.dp))
                                Button(
                                    onClick = { onMountDrive(cdromMode, readOnlyMode) },
                                    enabled = canGadget && selectedGadgetPath != null,
                                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("mount_gadget_btn")
                                ) {
                                    Icon(Icons.Rounded.Storage, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = if (cdromMode) "Mount USB CD-ROM" else "Mount USB Drive",
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Expandable Kernel & Root Command Audit Log + .txt Export
        item(key = "gadget_logs_section", contentType = "logs") {
            Column(modifier = Modifier.widthIn(max = 840.dp).fillMaxWidth()) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    OutlinedButton(
                        onClick = { showLogs = !showLogs },
                        modifier = Modifier.weight(1f).testTag("toggle_root_logs_btn")
                    ) {
                        Icon(Icons.Rounded.Terminal, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (showLogs) "Hide Probe Log" else "Probe Log (${rootProbe.diagnosticsLog.size})")
                    }
                    FilledTonalButton(
                        onClick = {
                            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                            logsSaveLauncher.launch("usbforge_logs_$stamp.txt")
                        },
                        enabled = !isCollectingLogs,
                        modifier = Modifier.weight(1f).testTag("gadget_export_logs_btn")
                    ) {
                        Icon(Icons.Rounded.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (isCollectingLogs) "Collecting..." else "Save Logs (.txt)")
                    }
                }
                AnimatedVisibility(visible = showLogs) {
                    Card(
                        shape = MaterialTheme.shapes.medium,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            if (rootProbe.diagnosticsLog.isEmpty()) {
                                Text("No probe commands logged yet.", style = MaterialTheme.typography.labelSmall)
                            } else {
                                rootProbe.diagnosticsLog.forEach { line ->
                                    Text(
                                        text = line,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }
    }
}

@Composable
private fun MiniOsBootPreviewDialog(
    folderName: String,
    entries: List<FolderIsoItem>,
    canGadget: Boolean,
    onBootFromPreview: (item: FolderIsoItem, cdromMode: Boolean, readOnly: Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    var selectedIdx by remember { mutableIntStateOf(0) }
    var firmwareMode by remember { mutableStateOf("BIOS x86 VGA") }
    var showGuide by remember { mutableStateOf(false) }
    val firmwareModes = listOf("BIOS x86 VGA", "UEFI x64 GOP", "UEFI IA32", "UEFI ARM64")
    val visibleEntries = entries.take(9)
    val safeSelected = visibleEntries.getOrNull(selectedIdx)

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Card(
            shape = MaterialTheme.shapes.large,
            border = BorderStroke(1.5.dp, ElectricTeal),
            colors = CardDefaults.cardColors(containerColor = ObsidianBg),
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .widthIn(max = 720.dp)
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                // Top Electric Teal Banner (matches VGA 0x30 bar / GOP 5px bar)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(MaterialTheme.shapes.extraSmall)
                        .background(ElectricTeal)
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = "USBFORGE MINI-OS v2.0",
                        fontFamily = JetBrainsMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp,
                        color = ObsidianBg
                    )
                    Text(
                        text = if (firmwareMode.startsWith("BIOS")) "$firmwareMode  [DL 80h]" else firmwareMode,
                        fontFamily = JetBrainsMonoFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 11.sp,
                        color = ObsidianBg
                    )
                }

                Spacer(Modifier.height(8.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Phone Folder: $folderName",
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 11.sp,
                        color = TextSecondaryDark,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close preview", tint = TextPrimaryDark)
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    firmwareModes.forEach { mode ->
                        FilterChip(
                            selected = firmwareMode == mode,
                            onClick = { firmwareMode = mode },
                            label = {
                                Text(
                                    text = mode.replace("UEFI ", ""),
                                    fontFamily = JetBrainsMonoFontFamily,
                                    fontSize = 10.sp,
                                    maxLines = 1
                                )
                            }
                        )
                    }
                }

                Spacer(Modifier.height(6.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(MaterialTheme.shapes.medium)
                        .background(SlateSurface)
                        .border(1.dp, SlateOutline, MaterialTheme.shapes.medium)
                        .padding(10.dp)
                ) {
                    Column {
                        Text(
                            text = "#   IMAGE FILENAME                OS       SIZE     MODE",
                            fontFamily = JetBrainsMonoFontFamily,
                            fontSize = 10.sp,
                            color = CyanAccent
                        )
                        HorizontalDivider(color = SlateOutline, modifier = Modifier.padding(vertical = 6.dp))

                        if (visibleEntries.isEmpty()) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(MaterialTheme.shapes.small)
                                    .background(SlateSurfaceVariant)
                                    .padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = "[OK] Hardware Boot Verified!",
                                    fontFamily = JetBrainsMonoFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.sp,
                                    color = EmeraldOk
                                )
                                Text(
                                    text = "Your PC firmware detected & booted PocketBoot Mini-OS.\n" +
                                        "Next: Pick an ISO folder in app, tap CD-ROM/USB-RO,\n" +
                                        "then press [R] on PC to boot your selected OS.",
                                    fontFamily = JetBrainsMonoFontFamily,
                                    fontSize = 11.sp,
                                    color = TextSecondaryDark
                                )
                            }
                        } else {
                            LazyColumn(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(190.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                itemsIndexed(
                                    items = visibleEntries,
                                    key = { idx, item -> "preview_${idx}_${item.documentUriString}" }
                                ) { idx, item ->
                                    val isRowSelected = idx == selectedIdx
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(MaterialTheme.shapes.small)
                                            .background(if (isRowSelected) ElectricTeal else SlateSurfaceVariant)
                                            .clickable { selectedIdx = idx }
                                            .padding(horizontal = 8.dp, vertical = 8.dp)
                                    ) {
                                        Text(
                                            text = "${if (isRowSelected) "▶" else " "} [${idx + 1}] ${item.displayName}",
                                            fontFamily = JetBrainsMonoFontFamily,
                                            fontWeight = if (isRowSelected) FontWeight.Bold else FontWeight.Normal,
                                            fontSize = 11.sp,
                                            color = if (isRowSelected) ObsidianBg else TextPrimaryDark,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            text = "${item.osCategory.take(6)} ${formatBytes(item.sizeBytes)} ${if (item.recommendedCdrom) "CD" else "RO"}",
                                            fontFamily = JetBrainsMonoFontFamily,
                                            fontSize = 10.sp,
                                            color = if (isRowSelected) ObsidianBg else TextSecondaryDark
                                        )
                                    }
                                }
                            }
                        }

                        HorizontalDivider(color = SlateOutline, modifier = Modifier.padding(vertical = 6.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = if (showGuide) {
                                    "HOT-SWAP: Tap ISO on phone -> Press [R] on PC"
                                } else {
                                    "[1-9/Up/Dn] Pick  [Enter] Hint  [H] Guide  [B] HDD  [R] Reboot  [S] Off"
                                },
                                fontFamily = JetBrainsMonoFontFamily,
                                fontSize = 9.5.sp,
                                color = if (showGuide) EmeraldOk else AmberWarn,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(
                                onClick = { showGuide = !showGuide },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = if (showGuide) "[H] Hide" else "[H] Help",
                                    fontFamily = JetBrainsMonoFontFamily,
                                    fontSize = 10.sp,
                                    color = CyanAccent
                                )
                            }
                        }
                    }
                }

                if (safeSelected != null) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = if (canGadget) {
                            "Hot-Swap Selected ISO via USB Gadget:"
                        } else {
                            "Preview Only (Root su needed to hot-swap LUN):"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = TextSecondaryDark
                    )
                    Spacer(Modifier.height(6.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Button(
                            onClick = { onBootFromPreview(safeSelected, true, true) },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("preview_boot_cdrom_btn")
                        ) {
                            Text("Boot CD-ROM", maxLines = 1, softWrap = false)
                        }
                        OutlinedButton(
                            onClick = { onBootFromPreview(safeSelected, false, true) },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("preview_boot_usbro_btn")
                        ) {
                            Text("Boot USB-RO", maxLines = 1, softWrap = false)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CreateVirtualDiskDialog(
    onCreate: (name: String, sizeMb: Int) -> Unit,
    onDismiss: () -> Unit
) {
    var name by remember { mutableStateOf("boot_hdd") }
    var selectedSizeMb by remember { mutableIntStateOf(512) }
    val sizes = listOf(128, 512, 1024, 2048)

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = forgeLiquidDialogContainerColor(MaterialTheme.colorScheme.surfaceContainerHigh),
        title = { Text("Create Blank Virtual Hard Drive") },
        text = {
            Column {
                Text(
                    text = "Creates a raw .img file with an initialized MBR boot signature inside app storage for USB Gadget emulation.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Image Filename") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("virtual_disk_name_input")
                )
                Spacer(Modifier.height(12.dp))
                Text("Capacity", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    sizes.forEach { mb ->
                        FilterChip(
                            selected = selectedSizeMb == mb,
                            onClick = { selectedSizeMb = mb },
                            label = {
                                Text(if (mb >= 1024) "${mb / 1024} GB" else "$mb MB")
                            }
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onCreate(name, selectedSizeMb) },
                modifier = Modifier.testTag("confirm_create_disk_btn")
            ) {
                Text("Create .img")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
