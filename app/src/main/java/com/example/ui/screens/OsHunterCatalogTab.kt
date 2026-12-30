package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Queue
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.DownloadTaskEntity
import com.example.ui.components.AutoMarqueeText
import com.example.ui.components.StatusBadge
import com.example.ui.theme.AmberWarn
import com.example.ui.theme.CyanAccent
import com.example.ui.theme.EmeraldOk
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalListScrollingProvider
import com.example.ui.theme.forgeCardBorder
import com.example.ui.theme.forgeCardColors
import com.example.ui.theme.scaledDp
import com.example.usb.BootFirmwareSupport
import com.example.usb.CpuArchitecture
import com.example.usb.DistroCatalogEntry
import com.example.usb.DistroMatchResult
import com.example.usb.MirrorSyncState
import com.example.usb.OsFamilyGroup
import com.example.usb.OsPlatform
import com.example.usb.OsPlatformFilter
import com.example.usb.PcHardwarePreset
import com.example.usb.RamRequirementTier
import com.example.usb.WizardFilterCriteria
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun OsHunterCatalogTab(
    criteria: WizardFilterCriteria,
    familyGroups: List<OsFamilyGroup>,
    mirrorSyncState: MirrorSyncState,
    downloadTasks: List<DownloadTaskEntity>,
    downloadFolderUri: String?,
    downloadFolderDisplayName: String?,
    downloadFolderWritable: Boolean,
    bootFolderUri: String?,
    onUpdateCriteria: ((WizardFilterCriteria) -> WizardFilterCriteria) -> Unit,
    onResetCriteria: () -> Unit,
    onRefreshMirrors: () -> Unit,
    onChangeFolder: () -> Unit,
    onUseBootFolder: () -> Unit,
    onQueueDistro: (DistroCatalogEntry) -> Unit,
    onOpenQueueTab: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tasksByEntryId = remember(downloadTasks) {
        downloadTasks.groupBy { it.entryId }.mapValues { (_, list) -> list.first() }
    }
    val expandedFamilyState = remember { mutableStateMapOf<String, Boolean>() }

    val listState = rememberLazyListState()
    CompositionLocalProvider(LocalListScrollingProvider provides { listState.isScrollInProgress }) {
    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(scaledDp(12.dp)),
        verticalArrangement = Arrangement.spacedBy(scaledDp(10.dp)),
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier.fillMaxSize()
    ) {
        item(key = "catalog_folder_banner", contentType = "banner") {
            Column(modifier = Modifier.widthIn(max = 840.dp).fillMaxWidth()) {
                RememberedFolderBanner(
                    folderDisplayName = downloadFolderDisplayName,
                    folderWritable = downloadFolderWritable,
                    bootFolderUri = bootFolderUri,
                    currentDownloadFolderUri = downloadFolderUri,
                    onChangeFolder = onChangeFolder,
                    onUseBootFolder = onUseBootFolder
                )
            }
        }

        // Compact Search & Inline Filter Strip split into granular items
        item(key = "catalog_search_bar", contentType = "search") {
            OutlinedTextField(
                value = criteria.searchQuery,
                onValueChange = { q -> onUpdateCriteria { it.copy(searchQuery = q) } },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                trailingIcon = {
                    if (criteria.searchQuery.isNotBlank()) {
                        IconButton(
                            onClick = { onUpdateCriteria { it.copy(searchQuery = "") } },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(Icons.Rounded.Close, contentDescription = "Clear search")
                        }
                    }
                },
                placeholder = { Text("Search Ubuntu, Bliss OS, Android 13, 32-bit, rescue...") },
                singleLine = true,
                modifier = Modifier.widthIn(max = 840.dp).fillMaxWidth().testTag("wizard_search_input")
            )
        }

        item(key = "catalog_filter_bar", contentType = "filters") {
            Column(modifier = Modifier.widthIn(max = 840.dp).fillMaxWidth()) {
                InlineCompactFilterBar(
                    criteria = criteria,
                    onUpdateCriteria = onUpdateCriteria,
                    onResetCriteria = onResetCriteria
                )
            }
        }

        item(key = "catalog_mirror_strip", contentType = "mirror_strip") {
            Column(modifier = Modifier.widthIn(max = 840.dp).fillMaxWidth()) {
                MirrorSyncStatusStrip(
                    syncState = mirrorSyncState,
                    familyCount = familyGroups.size,
                    editionCount = familyGroups.sumOf { it.matches.size },
                    onRefreshMirrors = onRefreshMirrors
                )
            }
        }

        if (familyGroups.isEmpty()) {
            item(key = "catalog_empty", contentType = "empty_state") {
                Column(modifier = Modifier.widthIn(max = 840.dp).fillMaxWidth()) {
                    Card(
                        shape = MaterialTheme.shapes.medium,
                        colors = forgeCardColors(),
                        border = forgeCardBorder(),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.fillMaxWidth().padding(24.dp)
                        ) {
                            Text("No OS Families Matched", style = MaterialTheme.typography.titleMedium)
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = "Try clearing the search box or resetting your OS/architecture filters.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.height(10.dp))
                            OutlinedButton(
                                onClick = onResetCriteria,
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Icon(Icons.Rounded.RestartAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Reset Filters")
                            }
                        }
                    }
                }
            }
        } else {
            items(
                items = familyGroups,
                key = { "family_${it.familyId}" },
                contentType = { "os_family" }
            ) { group ->
                val autoExpand = criteria.searchQuery.isNotBlank() && familyGroups.size <= 3
                val isExpanded = expandedFamilyState[group.familyId] ?: autoExpand
                Column(modifier = Modifier.widthIn(max = 840.dp).fillMaxWidth()) {
                    OsFamilyExpandableCard(
                        group = group,
                        expanded = isExpanded,
                        tasksByEntryId = tasksByEntryId,
                        onToggleExpand = {
                            expandedFamilyState[group.familyId] = !isExpanded
                        },
                        onQueueDistro = onQueueDistro,
                        onOpenQueueTab = onOpenQueueTab
                    )
                }
            }
        }
    }
    }
}

@Composable
private fun InlineCompactFilterBar(
    criteria: WizardFilterCriteria,
    onUpdateCriteria: ((WizardFilterCriteria) -> WizardFilterCriteria) -> Unit,
    onResetCriteria: () -> Unit
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
    ) {
        OsPlatformFilter.entries.forEach { plat ->
            FilterChip(
                selected = criteria.platformFilter == plat,
                onClick = {
                    onUpdateCriteria { it.copy(preset = PcHardwarePreset.CUSTOM, platformFilter = plat) }
                },
                label = { Text(plat.label, maxLines = 1, softWrap = false) },
                modifier = Modifier.heightIn(min = 48.dp).testTag("filter_platform_${plat.name.lowercase()}")
            )
        }

        // Cycle CPU architecture chip
        FilterChip(
            selected = criteria.architecture != CpuArchitecture.ANY,
            onClick = {
                val all = CpuArchitecture.entries
                val next = all[(all.indexOf(criteria.architecture) + 1) % all.size]
                onUpdateCriteria { it.copy(preset = PcHardwarePreset.CUSTOM, architecture = next) }
            },
            label = {
                Text(
                    text = if (criteria.architecture == CpuArchitecture.ANY) "CPU: Any" else "CPU: ${criteria.architecture.shortLabel}",
                    maxLines = 1,
                    softWrap = false
                )
            },
            modifier = Modifier.heightIn(min = 48.dp).testTag("filter_cycle_arch")
        )

        // Cycle RAM tier chip
        FilterChip(
            selected = criteria.ramTier != RamRequirementTier.STANDARD,
            onClick = {
                val all = RamRequirementTier.entries
                val next = all[(all.indexOf(criteria.ramTier) + 1) % all.size]
                onUpdateCriteria { it.copy(preset = PcHardwarePreset.CUSTOM, ramTier = next) }
            },
            label = {
                Text(
                    text = "RAM: ${criteria.ramTier.shortLabel}",
                    maxLines = 1,
                    softWrap = false
                )
            },
            modifier = Modifier.heightIn(min = 48.dp).testTag("filter_cycle_ram")
        )

        // Cycle Firmware chip
        FilterChip(
            selected = criteria.firmware != BootFirmwareSupport.ANY,
            onClick = {
                val all = BootFirmwareSupport.entries
                val next = all[(all.indexOf(criteria.firmware) + 1) % all.size]
                onUpdateCriteria { it.copy(preset = PcHardwarePreset.CUSTOM, firmware = next) }
            },
            label = {
                Text(
                    text = if (criteria.firmware == BootFirmwareSupport.ANY) "Boot: Any" else criteria.firmware.shortLabel,
                    maxLines = 1,
                    softWrap = false
                )
            },
            modifier = Modifier.heightIn(min = 48.dp).testTag("filter_cycle_firmware")
        )

        val hasNonDefault = criteria.platformFilter != OsPlatformFilter.ALL ||
            criteria.architecture != CpuArchitecture.ANY ||
            criteria.ramTier != RamRequirementTier.STANDARD ||
            criteria.firmware != BootFirmwareSupport.ANY ||
            criteria.categories.isNotEmpty() ||
            criteria.requirePersistence ||
            criteria.requireLowRamRescue ||
            criteria.searchQuery.isNotBlank()

        if (hasNonDefault) {
            TextButton(
                onClick = onResetCriteria,
                modifier = Modifier.heightIn(min = 48.dp).testTag("catalog_reset_filters_btn")
            ) {
                Icon(Icons.Rounded.RestartAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Reset", maxLines = 1, softWrap = false)
            }
        }
    }
}

@Composable
private fun MirrorSyncStatusStrip(
    syncState: MirrorSyncState,
    familyCount: Int,
    editionCount: Int,
    onRefreshMirrors: () -> Unit
) {
    val timeLabel = remember(syncState.lastSyncedAtMs) {
        val ts = syncState.lastSyncedAtMs
        if (ts == null || ts <= 0L) {
            "Built-in multi-repo catalog"
        } else {
            val fmt = SimpleDateFormat("HH:mm", Locale.US)
            "Synced ${fmt.format(Date(ts))} • ${syncState.syncedReposCount}/${syncState.totalReposCount} repos"
        }
    }

    Surface(
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "$familyCount OS families • $editionCount builds sorted by best fit",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = if (syncState.isSyncing) {
                        syncState.statusSummary ?: "Querying upstream repositories..."
                    } else {
                        timeLabel
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(8.dp))
            TextButton(
                onClick = onRefreshMirrors,
                enabled = !syncState.isSyncing,
                modifier = Modifier.heightIn(min = 48.dp).testTag("sync_mirrors_btn")
            ) {
                if (syncState.isSyncing) {
                    CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                } else {
                    Icon(Icons.Rounded.Sync, contentDescription = null, modifier = Modifier.size(16.dp))
                }
                Spacer(Modifier.width(4.dp))
                Text(if (syncState.isSyncing) "Syncing" else "Sync Mirrors", maxLines = 1, softWrap = false)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OsFamilyExpandableCard(
    group: OsFamilyGroup,
    expanded: Boolean,
    tasksByEntryId: Map<String, DownloadTaskEntity>,
    onToggleExpand: () -> Unit,
    onQueueDistro: (DistroCatalogEntry) -> Unit,
    onOpenQueueTab: () -> Unit
) {
    val isAndroid = group.platform == OsPlatform.ANDROID
    val accent = when {
        !group.hasExactMatch -> AmberWarn
        isAndroid -> EmeraldOk
        else -> MaterialTheme.colorScheme.primary
    }

    Card(
        shape = MaterialTheme.shapes.medium,
        border = forgeCardBorder(
            defaultBorder = BorderStroke(
                width = if (expanded) 1.4.dp else 1.dp,
                color = if (expanded) accent else MaterialTheme.colorScheme.outlineVariant
            ),
            highlighted = expanded || !group.hasExactMatch,
            accentColor = accent
        ),
        colors = forgeCardColors(highlighted = expanded),
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize()
            .testTag("os_family_card_${group.familyId}")
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Tappable family header
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
                    .clickable(onClick = onToggleExpand)
                    .padding(horizontal = scaledDp(12.dp), vertical = scaledDp(10.dp))
                    .testTag("os_family_toggle_${group.familyId}")
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = if (isAndroid) {
                            EmeraldOk.copy(alpha = 0.16f)
                        } else {
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                        },
                        modifier = Modifier.size(38.dp)
                    ) {
                        Icon(
                            imageVector = if (isAndroid) Icons.Rounded.Android else Icons.Rounded.Terminal,
                            contentDescription = group.platform.label,
                            tint = if (isAndroid) EmeraldOk else MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(8.dp)
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        AutoMarqueeText(
                            text = group.familyName,
                            style = MaterialTheme.typography.titleMedium
                        )
                        val archSummary = group.architectures.joinToString("/") { it.shortLabel }
                        val repoSummary = group.repoSources.firstOrNull() ?: "Upstream"
                        AutoMarqueeText(
                            text = "${group.versionSpan} • $archSummary • $repoSummary",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Spacer(Modifier.width(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    StatusBadge(
                        label = "${group.matches.size} ${if (group.matches.size == 1) "ISO" else "ISOs"}",
                        containerColor = if (group.hasExactMatch) {
                            MaterialTheme.colorScheme.secondaryContainer
                        } else {
                            AmberWarn.copy(alpha = 0.18f)
                        },
                        contentColor = if (group.hasExactMatch) {
                            MaterialTheme.colorScheme.onSecondaryContainer
                        } else {
                            AmberWarn
                        }
                    )
                    Icon(
                        imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = if (expanded) "Collapse ${group.familyName}" else "Expand ${group.familyName}",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            AnimatedVisibility(visible = expanded) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 10.dp, end = 10.dp, bottom = 12.dp)
                ) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    group.matches.forEach { match ->
                        OsEditionCard(
                            match = match,
                            existingTask = tasksByEntryId[match.entry.id],
                            onQueue = { onQueueDistro(match.entry) },
                            onOpenQueue = onOpenQueueTab
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OsEditionCard(
    match: DistroMatchResult,
    existingTask: DownloadTaskEntity?,
    onQueue: () -> Unit,
    onOpenQueue: () -> Unit
) {
    val entry = match.entry
    var showDetails by remember(entry.id) { mutableStateOf(false) }
    var summaryExpanded by remember(entry.id) { mutableStateOf(false) }
    var whyFitsExpanded by remember(entry.id) { mutableStateOf(false) }

    Surface(
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.34f),
        border = BorderStroke(
            width = 1.dp,
            color = if (match.isStrictMatch) {
                MaterialTheme.colorScheme.outlineVariant
            } else {
                AmberWarn.copy(alpha = 0.65f)
            }
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("distro_match_card_${entry.id}")
    ) {
        Column(
            modifier = Modifier.padding(scaledDp(10.dp)),
            verticalArrangement = Arrangement.spacedBy(scaledDp(6.dp))
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    AutoMarqueeText(
                        text = "${entry.version} — ${entry.edition}",
                        style = MaterialTheme.typography.titleSmall
                    )
                    AutoMarqueeText(
                        text = entry.fileName,
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = JetBrainsMonoFontFamily,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.width(8.dp))
                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    StatusBadge(
                        label = if (match.isStrictMatch) "${match.score}% Fit" else "${match.score}% Near",
                        containerColor = if (match.isStrictMatch) EmeraldOk.copy(alpha = 0.2f) else AmberWarn.copy(alpha = 0.2f),
                        contentColor = if (match.isStrictMatch) EmeraldOk else AmberWarn
                    )
                    StatusBadge(
                        label = entry.approxSizeLabel,
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
            }

            // Expandable description
            Row(
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.extraSmall)
                    .clickable { summaryExpanded = !summaryExpanded }
                    .animateContentSize()
                    .padding(vertical = 2.dp)
                    .testTag("distro_summary_toggle_${entry.id}")
            ) {
                Text(
                    text = entry.summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = if (summaryExpanded) Int.MAX_VALUE else 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(4.dp))
                Icon(
                    imageVector = if (summaryExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = if (summaryExpanded) "Collapse summary" else "Expand summary",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp)
                )
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (entry.androidVersionLabel != null) {
                    SpecTagChip(entry.androidVersionLabel, EmeraldOk)
                }
                SpecTagChip(entry.architecture.shortLabel, CyanAccent)
                SpecTagChip("${entry.minRamMb} MB+ RAM", MaterialTheme.colorScheme.onSurfaceVariant)
                SpecTagChip(entry.desktop.shortLabel, MaterialTheme.colorScheme.onSurfaceVariant)
                SpecTagChip(entry.repoName, MaterialTheme.colorScheme.primary)
                if (entry.isMirrorDiscovered) {
                    SpecTagChip("Live Feed", EmeraldOk)
                }
            }

            if (match.warnings.isNotEmpty() || match.matchReasons.isNotEmpty()) {
                val hasWarnings = match.warnings.isNotEmpty()
                val headerLabel = if (hasWarnings) {
                    "Note: ${match.warnings.joinToString(" • ")}"
                } else {
                    "Why it fits: ${match.matchReasons.joinToString(" • ")}"
                }
                val accentColor = if (hasWarnings) AmberWarn else EmeraldOk

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(MaterialTheme.shapes.extraSmall)
                        .clickable { whyFitsExpanded = !whyFitsExpanded }
                        .animateContentSize()
                        .padding(vertical = 2.dp)
                        .testTag("distro_why_fits_toggle_${entry.id}")
                ) {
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
                                imageVector = if (hasWarnings) Icons.Rounded.WarningAmber else Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = accentColor,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(Modifier.width(5.dp))
                            Text(
                                text = headerLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (hasWarnings) AmberWarn else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = if (whyFitsExpanded) Int.MAX_VALUE else 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Icon(
                            imageVector = if (whyFitsExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            contentDescription = "Toggle fit details",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    if (whyFitsExpanded && hasWarnings && match.matchReasons.isNotEmpty()) {
                        Spacer(Modifier.height(3.dp))
                        Text(
                            text = "Matching specs: ${match.matchReasons.joinToString(" • ")}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            AnimatedVisibility(visible = showDetails) {
                Surface(
                    shape = MaterialTheme.shapes.extraSmall,
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.7f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Repository: ${entry.repoName}", style = MaterialTheme.typography.labelSmall)
                        Text("Mirror URL: ${entry.url}", style = MaterialTheme.typography.labelSmall, fontFamily = JetBrainsMonoFontFamily)
                        Text(
                            text = when {
                                entry.expectedSha256 != null -> "Pinned SHA-256: ${entry.expectedSha256.take(16)}..."
                                entry.checksumUrl != null -> "SHA-256 Checksum: Verified from upstream manifest"
                                else -> "SHA-256 Checksum: Computed after download"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text("Homepage: ${entry.homepageUrl}", style = MaterialTheme.typography.labelSmall, color = CyanAccent)
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                val activeInQueue = existingTask != null && existingTask.taskStatus.isActiveOrPending
                Button(
                    onClick = { if (activeInQueue) onOpenQueue() else onQueue() },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                    modifier = Modifier.weight(1.3f).heightIn(min = 48.dp).testTag("queue_distro_btn_${entry.id}")
                ) {
                    Icon(
                        imageVector = if (activeInQueue) Icons.Rounded.Queue else Icons.Rounded.CloudDownload,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = if (activeInQueue) {
                            "In Queue (${(existingTask!!.progressFraction * 100).toInt()}%)"
                        } else {
                            "Queue & Download"
                        },
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                OutlinedButton(
                    onClick = { showDetails = !showDetails },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                    modifier = Modifier.weight(0.7f).heightIn(min = 48.dp).testTag("distro_info_btn_${entry.id}")
                ) {
                    Icon(Icons.Rounded.Info, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(if (showDetails) "Hide" else "Info", maxLines = 1, softWrap = false)
                }
            }
        }
    }
}

@Composable
fun SpecTagChip(label: String, tint: Color) {
    Surface(
        shape = MaterialTheme.shapes.extraSmall,
        color = tint.copy(alpha = 0.12f),
        border = BorderStroke(1.dp, tint.copy(alpha = 0.35f))
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = tint,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
        )
    }
}
