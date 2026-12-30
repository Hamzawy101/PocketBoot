package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ClearAll
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.DownloadTaskEntity
import com.example.data.local.DownloadTaskStatus
import com.example.data.local.DownloadVerificationStatus
import com.example.ui.components.AutoMarqueeText
import com.example.ui.components.StatusBadge
import com.example.ui.theme.AmberWarn
import com.example.ui.theme.CyanAccent
import com.example.ui.theme.EmeraldOk
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.forgeCardBorder
import com.example.ui.theme.forgeCardColors
import com.example.usb.DownloadMath
import com.example.usb.formatBytes

@Composable
fun RememberedFolderBanner(
    folderDisplayName: String?,
    folderWritable: Boolean,
    bootFolderUri: String?,
    currentDownloadFolderUri: String?,
    onChangeFolder: () -> Unit,
    onUseBootFolder: () -> Unit,
    modifier: Modifier = Modifier
) {
    val hasValidFolder = !folderDisplayName.isNullOrBlank() && folderWritable
    Surface(
        shape = MaterialTheme.shapes.small,
        color = if (hasValidFolder) {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
        } else {
            MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.35f)
        },
        border = BorderStroke(
            width = 1.dp,
            color = if (hasValidFolder) MaterialTheme.colorScheme.outlineVariant else AmberWarn
        ),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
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
                        imageVector = Icons.Rounded.FolderOpen,
                        contentDescription = null,
                        tint = if (hasValidFolder) MaterialTheme.colorScheme.primary else AmberWarn,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (hasValidFolder) "Save Folder (Remembered)" else "Choose ISO Save Folder",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        AutoMarqueeText(
                            text = if (hasValidFolder) {
                                folderDisplayName ?: "Selected Folder"
                            } else {
                                "Tap Select to pick once and save all ISOs here"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            fontFamily = if (hasValidFolder) JetBrainsMonoFontFamily else null
                        )
                    }
                }
                Spacer(Modifier.width(8.dp))
                FilledTonalButton(
                    onClick = onChangeFolder,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    modifier = Modifier.heightIn(min = 48.dp).testTag("change_download_folder_btn")
                ) {
                    Text(
                        text = if (hasValidFolder) "Change" else "Select",
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }

            if (bootFolderUri != null && bootFolderUri != currentDownloadFolderUri) {
                Spacer(Modifier.height(4.dp))
                TextButton(
                    onClick = onUseBootFolder,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    modifier = Modifier.heightIn(min = 40.dp).testTag("use_boot_folder_for_downloads_btn")
                ) {
                    Text(
                        text = "Use Mini-OS Boot ISO Folder Instead",
                        style = MaterialTheme.typography.labelLarge,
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
fun FlasherDownloadQueueSummaryCard(
    tasks: List<DownloadTaskEntity>,
    onPauseTask: (String) -> Unit,
    onResumeTask: (String) -> Unit,
    onCancelTask: (String) -> Unit,
    onLoadIntoFlasher: (DownloadTaskEntity) -> Unit,
    onOpenDownloadManager: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (tasks.isEmpty()) return
    val active = tasks.firstOrNull { it.taskStatus.isActiveOrPending }
    val pausedCount = tasks.count { it.taskStatus == DownloadTaskStatus.PAUSED || it.taskStatus == DownloadTaskStatus.FAILED }
    val queuedCount = tasks.count { it.taskStatus == DownloadTaskStatus.QUEUED }
    val latestCompleted = tasks.firstOrNull { it.taskStatus == DownloadTaskStatus.COMPLETED }

    val activeAccent = when {
        active != null -> MaterialTheme.colorScheme.primary
        pausedCount > 0 -> AmberWarn
        else -> EmeraldOk
    }
    Card(
        shape = MaterialTheme.shapes.medium,
        border = forgeCardBorder(
            defaultBorder = BorderStroke(1.dp, activeAccent),
            highlighted = true,
            accentColor = activeAccent
        ),
        colors = forgeCardColors(),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    Icon(
                        imageVector = Icons.Rounded.CloudDownload,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "ISO Download Manager",
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                TextButton(
                    onClick = onOpenDownloadManager,
                    modifier = Modifier.heightIn(min = 48.dp).testTag("open_queue_manager_from_flasher_btn")
                ) {
                    Text("Queue (${tasks.size})", maxLines = 1, softWrap = false)
                }
            }

            if (active != null) {
                AutoMarqueeText(
                    text = active.fileName,
                    style = MaterialTheme.typography.titleSmall,
                    fontFamily = JetBrainsMonoFontFamily
                )
                if (active.totalBytes > 0L && active.taskStatus == DownloadTaskStatus.DOWNLOADING) {
                    LinearProgressIndicator(progress = { active.progressFraction }, modifier = Modifier.fillMaxWidth())
                } else {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
                val progressText = buildString {
                    append(formatBytes(active.bytesDownloaded))
                    if (active.totalBytes > 0L) append(" / ${formatBytes(active.totalBytes)}")
                    if (active.taskStatus == DownloadTaskStatus.DOWNLOADING) {
                        append(" • ${DownloadMath.formatSpeed(active.speedBytesPerSec)}")
                        append(" • ETA ${DownloadMath.formatEta(active.etaSeconds)}")
                    } else {
                        append(" • ${active.statusDetail.orEmpty()}")
                    }
                    if (queuedCount > 0) append(" • +$queuedCount queued")
                }
                Text(
                    text = progressText,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    FilledTonalButton(
                        onClick = { onPauseTask(active.taskId) },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("flasher_pause_active_btn")
                    ) {
                        Icon(Icons.Rounded.Pause, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Pause", maxLines = 1, softWrap = false)
                    }
                    OutlinedButton(
                        onClick = { onCancelTask(active.taskId) },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("flasher_cancel_active_btn")
                    ) {
                        Icon(Icons.Rounded.Cancel, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Cancel", maxLines = 1, softWrap = false)
                    }
                }
            } else if (pausedCount > 0) {
                val target = tasks.first { it.taskStatus == DownloadTaskStatus.PAUSED || it.taskStatus == DownloadTaskStatus.FAILED }
                Text(
                    text = "${target.fileName} (${target.statusDetail ?: "Paused"})",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    FilledTonalButton(
                        onClick = { onResumeTask(target.taskId) },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                    ) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Resume", maxLines = 1, softWrap = false)
                    }
                    OutlinedButton(
                        onClick = onOpenDownloadManager,
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                    ) {
                        Text("Manage Queue", maxLines = 1, softWrap = false)
                    }
                }
            } else if (latestCompleted != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        AutoMarqueeText(
                            text = latestCompleted.fileName,
                            style = MaterialTheme.typography.titleSmall,
                            fontFamily = JetBrainsMonoFontFamily
                        )
                        Text(
                            text = latestCompleted.statusDetail ?: "Saved & ready to flash",
                            style = MaterialTheme.typography.labelSmall,
                            color = EmeraldOk,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Button(
                        onClick = { onLoadIntoFlasher(latestCompleted) },
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        modifier = Modifier.heightIn(min = 48.dp).testTag("flasher_load_completed_iso_btn")
                    ) {
                        Text("Load ISO", maxLines = 1, softWrap = false)
                    }
                }
            }
        }
    }
}

@Composable
fun DownloadQueueControlsBar(
    tasks: List<DownloadTaskEntity>,
    onPauseAll: () -> Unit,
    onResumeAll: () -> Unit,
    onClearFinished: () -> Unit,
    modifier: Modifier = Modifier
) {
    val hasActive = tasks.any { it.taskStatus == DownloadTaskStatus.QUEUED || it.taskStatus == DownloadTaskStatus.DOWNLOADING }
    val hasResumable = tasks.any { it.taskStatus == DownloadTaskStatus.PAUSED || it.taskStatus == DownloadTaskStatus.FAILED }
    val hasFinished = tasks.any { it.taskStatus.isTerminal }

    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier.fillMaxWidth()
    ) {
        OutlinedButton(
            onClick = onPauseAll,
            enabled = hasActive,
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("queue_pause_all_btn")
        ) {
            Icon(Icons.Rounded.Pause, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text("Pause All", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
        }
        FilledTonalButton(
            onClick = onResumeAll,
            enabled = hasResumable,
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("queue_resume_all_btn")
        ) {
            Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text("Resume", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
        }
        OutlinedButton(
            onClick = onClearFinished,
            enabled = hasFinished,
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("queue_clear_finished_btn")
        ) {
            Icon(Icons.Rounded.ClearAll, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text("Clear", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DownloadQueueTaskCard(
    task: DownloadTaskEntity,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onCancel: () -> Unit,
    onRemove: () -> Unit,
    onLoadIntoFlasher: () -> Unit,
    modifier: Modifier = Modifier
) {
    val clipboard = LocalClipboardManager.current
    val status = task.taskStatus
    val shaStatus = task.shaVerificationStatus

    val (badgeLabel, badgeContainer, badgeContent) = when (status) {
        DownloadTaskStatus.QUEUED -> Triple("Queued", MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.colorScheme.onSecondaryContainer)
        DownloadTaskStatus.DOWNLOADING -> Triple("Downloading", MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer)
        DownloadTaskStatus.PAUSED -> Triple("Paused", MaterialTheme.colorScheme.tertiaryContainer, MaterialTheme.colorScheme.onTertiaryContainer)
        DownloadTaskStatus.VERIFYING -> Triple("SHA-256 Check", MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.colorScheme.onSecondaryContainer)
        DownloadTaskStatus.EXPORTING -> Triple("Saving ISO", MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer)
        DownloadTaskStatus.COMPLETED -> Triple("Ready", EmeraldOk.copy(alpha = 0.2f), EmeraldOk)
        DownloadTaskStatus.FAILED -> Triple("Failed", MaterialTheme.colorScheme.errorContainer, MaterialTheme.colorScheme.onErrorContainer)
        DownloadTaskStatus.CANCELLED -> Triple("Cancelled", MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.colorScheme.onSurfaceVariant)
    }

    val taskAccent = when (status) {
        DownloadTaskStatus.DOWNLOADING, DownloadTaskStatus.VERIFYING, DownloadTaskStatus.EXPORTING -> MaterialTheme.colorScheme.primary
        DownloadTaskStatus.COMPLETED -> EmeraldOk.copy(alpha = 0.7f)
        DownloadTaskStatus.FAILED -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.outlineVariant
    }
    Card(
        shape = MaterialTheme.shapes.medium,
        colors = forgeCardColors(),
        border = forgeCardBorder(
            defaultBorder = BorderStroke(1.dp, taskAccent),
            highlighted = status == DownloadTaskStatus.DOWNLOADING || status == DownloadTaskStatus.COMPLETED || status == DownloadTaskStatus.FAILED,
            accentColor = taskAccent
        ),
        modifier = modifier.fillMaxWidth().testTag("download_task_card_${task.entryId}")
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    AutoMarqueeText(
                        text = task.title,
                        style = MaterialTheme.typography.titleSmall
                    )
                    AutoMarqueeText(
                        text = task.fileName,
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = JetBrainsMonoFontFamily,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.width(8.dp))
                StatusBadge(label = badgeLabel, containerColor = badgeContainer, contentColor = badgeContent)
            }

            if (status == DownloadTaskStatus.DOWNLOADING || status == DownloadTaskStatus.PAUSED ||
                status == DownloadTaskStatus.VERIFYING || status == DownloadTaskStatus.EXPORTING
            ) {
                if (task.totalBytes > 0L && (status == DownloadTaskStatus.DOWNLOADING || status == DownloadTaskStatus.PAUSED)) {
                    LinearProgressIndicator(progress = { task.progressFraction }, modifier = Modifier.fillMaxWidth())
                } else if (status == DownloadTaskStatus.DOWNLOADING || status == DownloadTaskStatus.VERIFYING || status == DownloadTaskStatus.EXPORTING) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    val totalStr = if (task.totalBytes > 0L) formatBytes(task.totalBytes) else "..."
                    Text(
                        text = "${formatBytes(task.bytesDownloaded)} / $totalStr",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = JetBrainsMonoFontFamily,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (status == DownloadTaskStatus.DOWNLOADING) {
                        Text(
                            text = DownloadMath.formatSpeed(task.speedBytesPerSec),
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = JetBrainsMonoFontFamily,
                            color = CyanAccent
                        )
                        Text(
                            text = "ETA ${DownloadMath.formatEta(task.etaSeconds)}",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = JetBrainsMonoFontFamily,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (task.retryCount > 0) {
                        Text(
                            text = "Retry ${task.retryCount}/${DownloadMath.RETRY_DELAYS_MS.size}",
                            style = MaterialTheme.typography.labelSmall,
                            color = AmberWarn
                        )
                    }
                }
            }

            task.statusDetail?.takeIf { it.isNotBlank() }?.let { detail ->
                Text(
                    text = detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (status == DownloadTaskStatus.FAILED) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (task.computedSha256 != null) {
                Surface(
                    shape = MaterialTheme.shapes.extraSmall,
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Icon(
                            imageVector = when (shaStatus) {
                                DownloadVerificationStatus.VERIFIED -> Icons.Rounded.VerifiedUser
                                DownloadVerificationStatus.MISMATCH -> Icons.Rounded.ErrorOutline
                                else -> Icons.Rounded.WarningAmber
                            },
                            contentDescription = null,
                            tint = when (shaStatus) {
                                DownloadVerificationStatus.VERIFIED -> EmeraldOk
                                DownloadVerificationStatus.MISMATCH -> MaterialTheme.colorScheme.error
                                else -> AmberWarn
                            },
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = when (shaStatus) {
                                    DownloadVerificationStatus.VERIFIED -> "SHA-256 Verified (Official Match)"
                                    DownloadVerificationStatus.MISMATCH -> "SHA-256 Mismatch Detected"
                                    else -> "NOT verified (no checksum available; local SHA-256 only)"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = when (shaStatus) {
                                    DownloadVerificationStatus.VERIFIED -> EmeraldOk
                                    DownloadVerificationStatus.MISMATCH -> MaterialTheme.colorScheme.error
                                    else -> AmberWarn
                                }
                            )
                            Text(
                                text = task.computedSha256,
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = JetBrainsMonoFontFamily,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(onClick = { clipboard.setText(AnnotatedString(task.computedSha256)) }) {
                            Icon(Icons.Rounded.ContentCopy, contentDescription = "Copy SHA-256", modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                when (status) {
                    DownloadTaskStatus.QUEUED, DownloadTaskStatus.DOWNLOADING -> {
                        FilledTonalButton(
                            onClick = onPause,
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("pause_task_btn_${task.entryId}")
                        ) {
                            Icon(Icons.Rounded.Pause, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Pause", maxLines = 1, softWrap = false)
                        }
                        OutlinedButton(
                            onClick = onCancel,
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("cancel_task_btn_${task.entryId}")
                        ) {
                            Icon(Icons.Rounded.Cancel, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Cancel", maxLines = 1, softWrap = false)
                        }
                    }
                    DownloadTaskStatus.PAUSED, DownloadTaskStatus.FAILED -> {
                        FilledTonalButton(
                            onClick = onResume,
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("resume_task_btn_${task.entryId}")
                        ) {
                            Icon(
                                imageVector = if (status == DownloadTaskStatus.FAILED) Icons.Rounded.Refresh else Icons.Rounded.PlayArrow,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(if (status == DownloadTaskStatus.FAILED) "Retry" else "Resume", maxLines = 1, softWrap = false)
                        }
                        OutlinedButton(
                            onClick = onCancel,
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("cancel_task_btn_${task.entryId}")
                        ) {
                            Icon(Icons.Rounded.Cancel, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Cancel", maxLines = 1, softWrap = false)
                        }
                    }
                    DownloadTaskStatus.COMPLETED -> {
                        Button(
                            onClick = onLoadIntoFlasher,
                            enabled = task.exportedFileUri != null,
                            modifier = Modifier.weight(1.3f).heightIn(min = 48.dp).testTag("load_downloaded_iso_btn_${task.entryId}")
                        ) {
                            Icon(Icons.Rounded.Bolt, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Load in Flasher", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                        }
                        OutlinedButton(
                            onClick = onRemove,
                            modifier = Modifier.weight(0.7f).heightIn(min = 48.dp).testTag("remove_task_btn_${task.entryId}")
                        ) {
                            Icon(Icons.Rounded.DeleteOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Clear", maxLines = 1, softWrap = false)
                        }
                    }
                    DownloadTaskStatus.CANCELLED -> {
                        FilledTonalButton(
                            onClick = onResume,
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        ) {
                            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Restart", maxLines = 1, softWrap = false)
                        }
                        OutlinedButton(
                            onClick = onRemove,
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        ) {
                            Icon(Icons.Rounded.DeleteOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Remove", maxLines = 1, softWrap = false)
                        }
                    }
                    DownloadTaskStatus.VERIFYING, DownloadTaskStatus.EXPORTING -> {
                        OutlinedButton(
                            onClick = {},
                            enabled = false,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        ) {
                            Text(
                                text = if (status == DownloadTaskStatus.VERIFYING) "Computing SHA-256..." else "Saving to Folder...",
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }
            }
        }
    }
}
