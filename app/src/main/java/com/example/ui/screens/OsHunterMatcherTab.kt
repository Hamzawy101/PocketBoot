package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.DownloadTaskEntity
import com.example.ui.components.AutoMarqueeText
import com.example.ui.theme.LocalListScrollingProvider
import com.example.ui.theme.forgeCardBorder
import com.example.ui.theme.forgeCardColors
import com.example.ui.theme.scaledDp
import com.example.usb.BootFirmwareSupport
import com.example.usb.CpuArchitecture
import com.example.usb.DesktopEnvironmentChoice
import com.example.usb.DistroCatalogEntry
import com.example.usb.DistroCategory
import com.example.usb.DistroMatchResult
import com.example.usb.OsPlatformFilter
import com.example.usb.PcHardwarePreset
import com.example.usb.RamRequirementTier
import com.example.usb.WizardFilterCriteria

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OsHunterMatcherTab(
    criteria: WizardFilterCriteria,
    matches: List<DistroMatchResult>,
    downloadTasks: List<DownloadTaskEntity>,
    onSelectPreset: (PcHardwarePreset) -> Unit,
    onUpdateCriteria: ((WizardFilterCriteria) -> WizardFilterCriteria) -> Unit,
    onResetCriteria: () -> Unit,
    onQueueDistro: (DistroCatalogEntry) -> Unit,
    onOpenQueueTab: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tasksByEntryId = remember(downloadTasks) {
        downloadTasks.groupBy { it.entryId }.mapValues { (_, list) -> list.first() }
    }
    var showFineTune by remember { mutableStateOf(false) }

    val listState = rememberLazyListState()
    CompositionLocalProvider(LocalListScrollingProvider provides { listState.isScrollInProgress }) {
    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(scaledDp(12.dp)),
        verticalArrangement = Arrangement.spacedBy(scaledDp(10.dp)),
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier.fillMaxSize()
    ) {
        // 1. Compact Horizontal Quick PC Presets
        item(key = "matcher_presets", contentType = "presets") {
            Column(modifier = Modifier.widthIn(max = 840.dp).fillMaxWidth()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("1-Tap Target PC Profiles", style = MaterialTheme.typography.titleMedium)
                    }
                    TextButton(
                        onClick = onResetCriteria,
                        modifier = Modifier.heightIn(min = 48.dp).testTag("wizard_reset_btn")
                    ) {
                        Icon(Icons.Rounded.RestartAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Reset", maxLines = 1, softWrap = false)
                    }
                }

                Spacer(Modifier.height(6.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                ) {
                    PcHardwarePreset.entries.forEach { preset ->
                        val selected = criteria.preset == preset
                        Surface(
                            onClick = { onSelectPreset(preset) },
                            shape = MaterialTheme.shapes.small,
                            color = if (selected) {
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                            } else {
                                MaterialTheme.colorScheme.surface
                            },
                            border = BorderStroke(
                                width = if (selected) 1.5.dp else 1.dp,
                                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                            ),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("preset_${preset.name.lowercase()}")
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                            ) {
                                Text(
                                    text = preset.label,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    softWrap = false
                                )
                                Text(
                                    text = preset.subtitle,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    }
                }
            }
        }

        // 2. Compact Spec Tuner Card (Collapsible for 1-screen compactness)
        item(key = "matcher_spec_tuner", contentType = "tuner") {
            Column(modifier = Modifier.widthIn(max = 840.dp).fillMaxWidth()) {
                Card(
                    shape = MaterialTheme.shapes.medium,
                    colors = forgeCardColors(),
                    border = forgeCardBorder(),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(scaledDp(12.dp)), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .clickable { showFineTune = !showFineTune }
                                .testTag("matcher_finetune_toggle")
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                Icon(Icons.Rounded.Tune, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Customize Hardware & Needs", style = MaterialTheme.typography.titleSmall)
                                    AutoMarqueeText(
                                        text = "${criteria.platformFilter.label} • ${criteria.architecture.shortLabel} • ${criteria.ramTier.shortLabel} • ${criteria.firmware.shortLabel}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Icon(
                                imageVector = if (showFineTune) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                contentDescription = "Toggle custom hardware specs"
                            )
                        }

                        AnimatedVisibility(visible = showFineTune) {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                                Text("OS Family Platform", style = MaterialTheme.typography.labelMedium)
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    OsPlatformFilter.entries.forEach { plat ->
                                        FilterChip(
                                            selected = criteria.platformFilter == plat,
                                            onClick = { onUpdateCriteria { it.copy(preset = PcHardwarePreset.CUSTOM, platformFilter = plat) } },
                                            label = { Text(plat.label) },
                                            modifier = Modifier.heightIn(min = 48.dp)
                                        )
                                    }
                                }

                                Text("CPU Architecture", style = MaterialTheme.typography.labelMedium)
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    CpuArchitecture.entries.forEach { arch ->
                                        FilterChip(
                                            selected = criteria.architecture == arch,
                                            onClick = { onUpdateCriteria { it.copy(preset = PcHardwarePreset.CUSTOM, architecture = arch) } },
                                            label = { Text(arch.shortLabel) },
                                            modifier = Modifier.heightIn(min = 48.dp).testTag("arch_${arch.name.lowercase()}")
                                        )
                                    }
                                }

                                Text("Available RAM", style = MaterialTheme.typography.labelMedium)
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    RamRequirementTier.entries.forEach { ram ->
                                        FilterChip(
                                            selected = criteria.ramTier == ram,
                                            onClick = { onUpdateCriteria { it.copy(preset = PcHardwarePreset.CUSTOM, ramTier = ram) } },
                                            label = { Text(ram.shortLabel) },
                                            modifier = Modifier.heightIn(min = 48.dp).testTag("ram_${ram.name.lowercase()}")
                                        )
                                    }
                                }

                                Text("Boot Firmware", style = MaterialTheme.typography.labelMedium)
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    BootFirmwareSupport.entries.forEach { fw ->
                                        FilterChip(
                                            selected = criteria.firmware == fw,
                                            onClick = { onUpdateCriteria { it.copy(preset = PcHardwarePreset.CUSTOM, firmware = fw) } },
                                            label = { Text(fw.shortLabel) },
                                            modifier = Modifier.heightIn(min = 48.dp).testTag("firmware_${fw.name.lowercase()}")
                                        )
                                    }
                                }

                                Text("Use Case Categories", style = MaterialTheme.typography.labelMedium)
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    DistroCategory.entries.forEach { cat ->
                                        val selected = cat in criteria.categories
                                        FilterChip(
                                            selected = selected,
                                            onClick = {
                                                onUpdateCriteria { cur ->
                                                    val next = if (cat in cur.categories) cur.categories - cat else cur.categories + cat
                                                    cur.copy(preset = PcHardwarePreset.CUSTOM, categories = next)
                                                }
                                            },
                                            label = { Text(cat.shortLabel) },
                                            modifier = Modifier.heightIn(min = 48.dp).testTag("cat_${cat.name.lowercase()}")
                                        )
                                    }
                                }

                                Text("Preferred UI / Desktop", style = MaterialTheme.typography.labelMedium)
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    DesktopEnvironmentChoice.entries.forEach { de ->
                                        FilterChip(
                                            selected = criteria.desktop == de,
                                            onClick = { onUpdateCriteria { it.copy(preset = PcHardwarePreset.CUSTOM, desktop = de) } },
                                            label = { Text(de.shortLabel) },
                                            modifier = Modifier.heightIn(min = 48.dp).testTag("de_${de.name.lowercase()}")
                                        )
                                    }
                                }

                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                ) {
                                    Text("Live USB Persistence Ready", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                                    Switch(
                                        checked = criteria.requirePersistence,
                                        onCheckedChange = { checked ->
                                            onUpdateCriteria { it.copy(preset = PcHardwarePreset.CUSTOM, requirePersistence = checked) }
                                        },
                                        modifier = Modifier.testTag("wizard_persistence_switch")
                                    )
                                }

                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                ) {
                                    Text("Low-RAM Rescue Focus", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                                    Switch(
                                        checked = criteria.requireLowRamRescue,
                                        onCheckedChange = { checked ->
                                            onUpdateCriteria { it.copy(preset = PcHardwarePreset.CUSTOM, requireLowRamRescue = checked) }
                                        },
                                        modifier = Modifier.testTag("wizard_rescue_switch")
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // 3. Top Matches Header + Fallback toggle
        item(key = "matcher_results_header", contentType = "header") {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.widthIn(max = 840.dp).fillMaxWidth()
            ) {
                Text(
                    text = "${matches.size} Best-Fit OS Recommendations",
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                FilterChip(
                    selected = criteria.showAllFallback,
                    onClick = { onUpdateCriteria { it.copy(showAllFallback = !it.showAllFallback) } },
                    label = { Text(if (criteria.showAllFallback) "All" else "Include Near", maxLines = 1, softWrap = false) },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("wizard_show_all_chip")
                )
            }
        }

        items(
            items = matches,
            key = { "matcher_${it.entry.id}" },
            contentType = { "match_card" }
        ) { match ->
            Column(modifier = Modifier.widthIn(max = 840.dp).fillMaxWidth()) {
                Card(
                    shape = MaterialTheme.shapes.medium,
                    colors = forgeCardColors(),
                    border = forgeCardBorder(),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(6.dp)) {
                        Text(
                            text = match.entry.familyDisplayName,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                        )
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
}
