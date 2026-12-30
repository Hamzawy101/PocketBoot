package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.FolderSpecial
import androidx.compose.material.icons.rounded.Queue
import androidx.compose.material.icons.rounded.TravelExplore
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import com.example.data.local.DownloadTaskEntity
import com.example.ui.components.AutoMarqueeText
import androidx.compose.foundation.shape.RoundedCornerShape
import com.example.ui.theme.ForgeGlassBackdrop
import com.example.ui.theme.LocalGlassTheme
import com.example.ui.theme.LocalIsDarkTheme
import com.example.ui.theme.LocalListScrollingProvider
import com.example.ui.theme.forgeCardBorder
import com.example.ui.theme.forgeCardColors
import com.example.ui.theme.forgeLiquidGlass
import com.example.ui.theme.isLiquidRefractionSupported
import com.example.ui.theme.liquidChromeTint
import com.example.ui.theme.liquidEdgeBorderColor
import com.example.ui.theme.scaledDp
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.example.usb.DistroCatalogEntry
import com.example.usb.DistroMatchResult
import com.example.usb.MirrorSyncState
import com.example.usb.OsFamilyGroup
import com.example.usb.PcHardwarePreset
import com.example.usb.WizardFilterCriteria

/**
 * Compact, edge-to-edge full-screen OS Hunter overlay hosted cleanly inside safe window bounds
 * so Android gesture navigation pills and status bars never clip interactive controls.
 */
@Composable
fun LinuxFinderWizardOverlay(
    criteria: WizardFilterCriteria,
    matches: List<DistroMatchResult>,
    familyGroups: List<OsFamilyGroup>,
    mirrorSyncState: MirrorSyncState,
    downloadTasks: List<DownloadTaskEntity>,
    downloadFolderUri: String?,
    downloadFolderDisplayName: String?,
    downloadFolderWritable: Boolean,
    bootFolderUri: String?,
    initialOpenQueueTab: Boolean = false,
    onSelectPreset: (PcHardwarePreset) -> Unit,
    onUpdateCriteria: ((WizardFilterCriteria) -> WizardFilterCriteria) -> Unit,
    onResetCriteria: () -> Unit,
    onRefreshMirrors: () -> Unit,
    onDownloadFolderSelected: (Uri) -> Unit,
    onUseBootFolder: () -> Unit,
    onQueueDistro: (DistroCatalogEntry, Uri?) -> Unit,
    onPauseTask: (String) -> Unit,
    onResumeTask: (String) -> Unit,
    onCancelTask: (String) -> Unit,
    onRemoveTask: (String) -> Unit,
    onPauseAll: () -> Unit,
    onResumeAll: () -> Unit,
    onClearFinished: () -> Unit,
    onLoadCompletedIntoFlasher: (DownloadTaskEntity) -> Unit,
    onDismiss: () -> Unit
) {
    BackHandler(onBack = onDismiss)
    val isGlass = LocalGlassTheme.current
    Surface(
        color = if (isGlass) Color.Transparent else MaterialTheme.colorScheme.background,
        modifier = Modifier.fillMaxSize()
    ) {
        OsHunterScaffold(
                criteria = criteria,
                matches = matches,
                familyGroups = familyGroups,
                mirrorSyncState = mirrorSyncState,
                downloadTasks = downloadTasks,
                downloadFolderUri = downloadFolderUri,
                downloadFolderDisplayName = downloadFolderDisplayName,
                downloadFolderWritable = downloadFolderWritable,
                bootFolderUri = bootFolderUri,
                initialOpenQueueTab = initialOpenQueueTab,
                onSelectPreset = onSelectPreset,
                onUpdateCriteria = onUpdateCriteria,
                onResetCriteria = onResetCriteria,
                onRefreshMirrors = onRefreshMirrors,
                onDownloadFolderSelected = onDownloadFolderSelected,
                onUseBootFolder = onUseBootFolder,
                onQueueDistro = onQueueDistro,
                onPauseTask = onPauseTask,
                onResumeTask = onResumeTask,
                onCancelTask = onCancelTask,
                onRemoveTask = onRemoveTask,
                onPauseAll = onPauseAll,
                onResumeAll = onResumeAll,
                onClearFinished = onClearFinished,
                onLoadCompletedIntoFlasher = onLoadCompletedIntoFlasher,
                onDismiss = onDismiss
            )
    }
}

@Composable
fun LinuxFinderWizardDialog(
    criteria: WizardFilterCriteria,
    matches: List<DistroMatchResult>,
    familyGroups: List<OsFamilyGroup>,
    mirrorSyncState: MirrorSyncState,
    downloadTasks: List<DownloadTaskEntity>,
    downloadFolderUri: String?,
    downloadFolderDisplayName: String?,
    downloadFolderWritable: Boolean,
    bootFolderUri: String?,
    initialOpenQueueTab: Boolean = false,
    onSelectPreset: (PcHardwarePreset) -> Unit,
    onUpdateCriteria: ((WizardFilterCriteria) -> WizardFilterCriteria) -> Unit,
    onResetCriteria: () -> Unit,
    onRefreshMirrors: () -> Unit,
    onDownloadFolderSelected: (Uri) -> Unit,
    onUseBootFolder: () -> Unit,
    onQueueDistro: (DistroCatalogEntry, Uri?) -> Unit,
    onPauseTask: (String) -> Unit,
    onResumeTask: (String) -> Unit,
    onCancelTask: (String) -> Unit,
    onRemoveTask: (String) -> Unit,
    onPauseAll: () -> Unit,
    onResumeAll: () -> Unit,
    onClearFinished: () -> Unit,
    onLoadCompletedIntoFlasher: (DownloadTaskEntity) -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .padding(8.dp)
        ) {
            Surface(
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.background,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier
                    .widthIn(max = 880.dp)
                    .fillMaxSize()
            ) {
                OsHunterScaffold(
                    criteria = criteria,
                    matches = matches,
                    familyGroups = familyGroups,
                    mirrorSyncState = mirrorSyncState,
                    downloadTasks = downloadTasks,
                    downloadFolderUri = downloadFolderUri,
                    downloadFolderDisplayName = downloadFolderDisplayName,
                    downloadFolderWritable = downloadFolderWritable,
                    bootFolderUri = bootFolderUri,
                    initialOpenQueueTab = initialOpenQueueTab,
                    onSelectPreset = onSelectPreset,
                    onUpdateCriteria = onUpdateCriteria,
                    onResetCriteria = onResetCriteria,
                    onRefreshMirrors = onRefreshMirrors,
                    onDownloadFolderSelected = onDownloadFolderSelected,
                    onUseBootFolder = onUseBootFolder,
                    onQueueDistro = onQueueDistro,
                    onPauseTask = onPauseTask,
                    onResumeTask = onResumeTask,
                    onCancelTask = onCancelTask,
                    onRemoveTask = onRemoveTask,
                    onPauseAll = onPauseAll,
                    onResumeAll = onResumeAll,
                    onClearFinished = onClearFinished,
                    onLoadCompletedIntoFlasher = onLoadCompletedIntoFlasher,
                    onDismiss = onDismiss
                )
            }
        }
    }
}

@Composable
private fun OsHunterScaffold(
    criteria: WizardFilterCriteria,
    matches: List<DistroMatchResult>,
    familyGroups: List<OsFamilyGroup>,
    mirrorSyncState: MirrorSyncState,
    downloadTasks: List<DownloadTaskEntity>,
    downloadFolderUri: String?,
    downloadFolderDisplayName: String?,
    downloadFolderWritable: Boolean,
    bootFolderUri: String?,
    initialOpenQueueTab: Boolean,
    onSelectPreset: (PcHardwarePreset) -> Unit,
    onUpdateCriteria: ((WizardFilterCriteria) -> WizardFilterCriteria) -> Unit,
    onResetCriteria: () -> Unit,
    onRefreshMirrors: () -> Unit,
    onDownloadFolderSelected: (Uri) -> Unit,
    onUseBootFolder: () -> Unit,
    onQueueDistro: (DistroCatalogEntry, Uri?) -> Unit,
    onPauseTask: (String) -> Unit,
    onResumeTask: (String) -> Unit,
    onCancelTask: (String) -> Unit,
    onRemoveTask: (String) -> Unit,
    onPauseAll: () -> Unit,
    onResumeAll: () -> Unit,
    onClearFinished: () -> Unit,
    onLoadCompletedIntoFlasher: (DownloadTaskEntity) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var showQueueTab by remember(initialOpenQueueTab) { mutableStateOf(initialOpenQueueTab) }
    var activeTab by remember { mutableIntStateOf(0) } // 0 = Full Catalog, 1 = Guided Matcher
    var pendingEntryAfterFolder by remember { mutableStateOf<DistroCatalogEntry?>(null) }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ -> }

    val folderPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        val pending = pendingEntryAfterFolder
        pendingEntryAfterFolder = null
        if (uri != null) {
            onDownloadFolderSelected(uri)
            if (pending != null) {
                onQueueDistro(pending, uri)
                showQueueTab = true
            }
        }
    }

    val requestQueueOrPickFolder: (DistroCatalogEntry) -> Unit = { entry ->
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        if (downloadFolderUri != null && downloadFolderWritable) {
            onQueueDistro(entry, null)
        } else {
            pendingEntryAfterFolder = entry
            folderPickerLauncher.launch(null)
        }
    }

    val activeTaskCount = remember(downloadTasks) {
        downloadTasks.count { it.taskStatus.isActiveOrPending }
    }
    val totalEditions = remember(familyGroups) { familyGroups.sumOf { it.matches.size } }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isCompactWidth = maxWidth < 400.dp
        val isGlass = LocalGlassTheme.current
        val isDark = LocalIsDarkTheme.current
        val wizardBackdrop = rememberLayerBackdrop()
        val refracting = isGlass && isLiquidRefractionSupported()
        val wizardChromeTint = liquidChromeTint(
            isDark = isDark,
            refracting = refracting,
            alphaDark = if (refracting) 0.56f else 0.82f,
            alphaLight = if (refracting) 0.72f else 0.88f
        )

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            containerColor = if (isGlass) Color.Transparent else MaterialTheme.colorScheme.background,
            topBar = {
                Surface(
                    color = if (isGlass) Color.Transparent else MaterialTheme.colorScheme.surface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .forgeLiquidGlass(
                            shape = RoundedCornerShape(bottomStart = 20.dp, bottomEnd = 20.dp),
                            backdrop = wizardBackdrop,
                            enabled = isGlass,
                            isDark = isDark,
                            tintColor = wizardChromeTint,
                            blurRadius = 16.dp,
                            refractionHeight = 10.dp,
                            refractionAmount = 16.dp,
                            highlightAlpha = if (isDark) 0.34f else 0.55f,
                            includeShadow = false
                        )
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(
                                    horizontal = scaledDp(if (isCompactWidth) 10.dp else 14.dp),
                                    vertical = scaledDp(6.dp)
                                )
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.TravelExplore,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(scaledDp(22.dp))
                                )
                                Spacer(Modifier.width(scaledDp(8.dp)))
                                Column(modifier = Modifier.weight(1f)) {
                                    AutoMarqueeText(
                                        text = if (showQueueTab) "OS Hunter Queue" else "OS Hunter",
                                        style = if (isCompactWidth) {
                                            MaterialTheme.typography.titleMedium
                                        } else {
                                            MaterialTheme.typography.titleLarge
                                        }
                                    )
                                    AutoMarqueeText(
                                        text = if (showQueueTab) {
                                            "${downloadTasks.size} queued • Range resume & SHA-256"
                                        } else {
                                            "Linux & Android Catalog • ${familyGroups.size} families ($totalEditions builds)"
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Spacer(Modifier.width(6.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                FilledTonalButton(
                                    onClick = { showQueueTab = !showQueueTab },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("toggle_wizard_queue_btn")
                                ) {
                                    Icon(
                                        imageVector = if (showQueueTab) Icons.Rounded.TravelExplore else Icons.Rounded.Queue,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Text(
                                        text = if (showQueueTab) {
                                            "Catalog"
                                        } else if (activeTaskCount > 0) {
                                            "Queue ($activeTaskCount)"
                                        } else {
                                            "Queue (${downloadTasks.size})"
                                        },
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                                IconButton(
                                    onClick = onDismiss,
                                    modifier = Modifier
                                        .size(48.dp)
                                        .testTag("close_wizard_dialog_btn")
                                ) {
                                    Icon(Icons.Rounded.Close, contentDescription = "Close OS Hunter")
                                }
                            }
                        }

                        if (!showQueueTab) {
                            OsHunterTwoTabBar(
                                activeTab = activeTab,
                                familyCount = familyGroups.size,
                                matchCount = matches.size,
                                onSelectTab = { activeTab = it }
                            )
                        }
                        if (!isGlass) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        }
                    }
                }
            }
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .then(if (isGlass) Modifier.layerBackdrop(wizardBackdrop) else Modifier)
            ) {
                if (isGlass) {
                    ForgeGlassBackdrop(modifier = Modifier.matchParentSize())
                }
                val bodyModifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .imePadding()

                if (showQueueTab) {
                DownloadQueueTabContent(
                    tasks = downloadTasks,
                    folderDisplayName = downloadFolderDisplayName,
                    folderWritable = downloadFolderWritable,
                    bootFolderUri = bootFolderUri,
                    currentDownloadFolderUri = downloadFolderUri,
                    onChangeFolder = {
                        pendingEntryAfterFolder = null
                        folderPickerLauncher.launch(null)
                    },
                    onUseBootFolder = onUseBootFolder,
                    onPauseTask = onPauseTask,
                    onResumeTask = onResumeTask,
                    onCancelTask = onCancelTask,
                    onRemoveTask = onRemoveTask,
                    onPauseAll = onPauseAll,
                    onResumeAll = onResumeAll,
                    onClearFinished = onClearFinished,
                    onLoadCompletedIntoFlasher = { task ->
                        onLoadCompletedIntoFlasher(task)
                        onDismiss()
                    },
                    onFindDistros = {
                        showQueueTab = false
                        activeTab = 0
                    },
                    modifier = bodyModifier
                )
            } else {
                AnimatedContent(
                    targetState = activeTab,
                    label = "os_hunter_tab_anim",
                    modifier = bodyModifier
                ) { tab ->
                    if (tab == 0) {
                        OsHunterCatalogTab(
                            criteria = criteria,
                            familyGroups = familyGroups,
                            mirrorSyncState = mirrorSyncState,
                            downloadTasks = downloadTasks,
                            downloadFolderUri = downloadFolderUri,
                            downloadFolderDisplayName = downloadFolderDisplayName,
                            downloadFolderWritable = downloadFolderWritable,
                            bootFolderUri = bootFolderUri,
                            onUpdateCriteria = onUpdateCriteria,
                            onResetCriteria = onResetCriteria,
                            onRefreshMirrors = onRefreshMirrors,
                            onChangeFolder = {
                                pendingEntryAfterFolder = null
                                folderPickerLauncher.launch(null)
                            },
                            onUseBootFolder = onUseBootFolder,
                            onQueueDistro = requestQueueOrPickFolder,
                            onOpenQueueTab = { showQueueTab = true }
                        )
                    } else {
                        OsHunterMatcherTab(
                            criteria = criteria,
                            matches = matches,
                            downloadTasks = downloadTasks,
                            onSelectPreset = onSelectPreset,
                            onUpdateCriteria = onUpdateCriteria,
                            onResetCriteria = onResetCriteria,
                            onQueueDistro = requestQueueOrPickFolder,
                            onOpenQueueTab = { showQueueTab = true }
                        )
                    }
                }
            }
            }
        }
    }
}

@Composable
private fun OsHunterTwoTabBar(
    activeTab: Int,
    familyCount: Int,
    matchCount: Int,
    onSelectTab: (Int) -> Unit
) {
    val tabs = listOf(
        Triple(0, Icons.Rounded.FolderSpecial, "Full Catalog ($familyCount)"),
        Triple(1, Icons.Rounded.AutoAwesome, "Guided Matcher ($matchCount)")
    )
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = scaledDp(12.dp), vertical = scaledDp(6.dp))
    ) {
        tabs.forEach { (idx, icon, label) ->
            val selected = activeTab == idx
            Surface(
                onClick = { onSelectTab(idx) },
                shape = MaterialTheme.shapes.small,
                color = if (selected) {
                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.48f)
                } else {
                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
                },
                border = BorderStroke(
                    width = if (selected) 1.5.dp else 1.dp,
                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                ),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("os_hunter_tab_$idx")
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp)
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    AutoMarqueeText(
                        text = label,
                        style = MaterialTheme.typography.labelLarge,
                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }
    }
}

@Composable
private fun DownloadQueueTabContent(
    tasks: List<DownloadTaskEntity>,
    folderDisplayName: String?,
    folderWritable: Boolean,
    bootFolderUri: String?,
    currentDownloadFolderUri: String?,
    onChangeFolder: () -> Unit,
    onUseBootFolder: () -> Unit,
    onPauseTask: (String) -> Unit,
    onResumeTask: (String) -> Unit,
    onCancelTask: (String) -> Unit,
    onRemoveTask: (String) -> Unit,
    onPauseAll: () -> Unit,
    onResumeAll: () -> Unit,
    onClearFinished: () -> Unit,
    onLoadCompletedIntoFlasher: (DownloadTaskEntity) -> Unit,
    onFindDistros: () -> Unit,
    modifier: Modifier = Modifier
) {
    val listState = rememberLazyListState()
    CompositionLocalProvider(LocalListScrollingProvider provides { listState.isScrollInProgress }) {
    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(scaledDp(12.dp)),
        verticalArrangement = Arrangement.spacedBy(scaledDp(10.dp)),
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier.fillMaxSize()
    ) {
        item(key = "queue_folder_banner", contentType = "banner") {
            Column(modifier = Modifier.widthIn(max = 840.dp).fillMaxWidth()) {
                RememberedFolderBanner(
                    folderDisplayName = folderDisplayName,
                    folderWritable = folderWritable,
                    bootFolderUri = bootFolderUri,
                    currentDownloadFolderUri = currentDownloadFolderUri,
                    onChangeFolder = onChangeFolder,
                    onUseBootFolder = onUseBootFolder
                )
            }
        }

        if (tasks.isNotEmpty()) {
            item(key = "queue_controls_bar", contentType = "controls") {
                Column(modifier = Modifier.widthIn(max = 840.dp).fillMaxWidth()) {
                    DownloadQueueControlsBar(
                        tasks = tasks,
                        onPauseAll = onPauseAll,
                        onResumeAll = onResumeAll,
                        onClearFinished = onClearFinished
                    )
                }
            }
            items(
                items = tasks,
                key = { "dl_task_${it.taskId}" },
                contentType = { "download_task" }
            ) { task ->
                Column(modifier = Modifier.widthIn(max = 840.dp).fillMaxWidth()) {
                    DownloadQueueTaskCard(
                        task = task,
                        onPause = { onPauseTask(task.taskId) },
                        onResume = { onResumeTask(task.taskId) },
                        onCancel = { onCancelTask(task.taskId) },
                        onRemove = { onRemoveTask(task.taskId) },
                        onLoadIntoFlasher = { onLoadCompletedIntoFlasher(task) }
                    )
                }
            }
        } else {
            item(key = "queue_empty_state", contentType = "empty_state") {
                Column(modifier = Modifier.widthIn(max = 840.dp).fillMaxWidth()) {
                    Card(
                        shape = MaterialTheme.shapes.medium,
                        colors = forgeCardColors(),
                        border = forgeCardBorder(),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.fillMaxWidth().padding(28.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CloudDownload,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(38.dp)
                            )
                            Spacer(Modifier.height(10.dp))
                            Text("Download Queue Is Empty", style = MaterialTheme.typography.titleMedium)
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "Use OS Hunter to browse Linux & Android distributions and queue ISOs with automatic resume and SHA-256 verification.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                            Spacer(Modifier.height(12.dp))
                            Button(
                                onClick = onFindDistros,
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Icon(Icons.Rounded.TravelExplore, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Browse OS Catalog", maxLines = 1, softWrap = false)
                            }
                        }
                    }
                }
            }
        }
    }
    }
}
