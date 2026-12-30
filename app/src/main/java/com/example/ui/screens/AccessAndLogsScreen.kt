package com.example.ui.screens

import android.Manifest
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.local.AppSettings
import com.example.data.local.FlashHistoryEntity
import com.example.permissions.PermissionMatrixState
import com.example.root.RootProbeResult
import com.example.ui.components.AutoMarqueeText
import com.example.ui.components.HeroBannerCard
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusBadge
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.ui.platform.LocalLayoutDirection
import com.example.ui.theme.EmeraldOk
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalListScrollingProvider
import com.example.ui.theme.LocalScaffoldContentPadding
import com.example.ui.theme.forgeCardBorder
import com.example.ui.theme.forgeCardColors
import com.example.ui.theme.forgeLiquidDialogContainerColor
import com.example.usb.UsbDeviceInfo
import com.example.usb.formatBytes
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AccessAndLogsScreen(
    permissionMatrix: PermissionMatrixState,
    usbDevices: List<UsbDeviceInfo>,
    rootProbe: RootProbeResult,
    isProbingRoot: Boolean,
    isCollectingLogs: Boolean,
    diagnosticsLogPreview: String?,
    settings: AppSettings,
    flashHistory: List<FlashHistoryEntity>,
    onRefreshPermissions: () -> Unit,
    onRequestRoot: () -> Unit,
    onSaveLogsToUri: (Uri) -> Unit,
    onPreviewLogs: () -> Unit,
    onDismissLogPreview: () -> Unit,
    onShareLogs: () -> Unit,
    onRequestUsbPermission: (Int) -> Unit,
    onRevokeSafUri: (Uri) -> Unit,
    onSetVerifyAfterFlash: (Boolean) -> Unit,
    onSetAutoSyncCache: (Boolean) -> Unit,
    onSetWriteBufferKb: (Int) -> Unit,
    onSetSafeConfirmation: (Boolean) -> Unit,
    onSetThemeMode: (String) -> Unit,
    onSetDynamicColor: (Boolean) -> Unit,
    onSetGlassThemeEnabled: (Boolean) -> Unit,
    onSetUiElementScale: (Float) -> Unit,
    onSetFontScaleMultiplier: (Float) -> Unit,
    onSetMarqueeSpeedDpPerSec: (Int) -> Unit,
    onSetDetailedPopupsEnabled: (Boolean) -> Unit,
    onDeleteHistoryItem: (Long) -> Unit,
    onClearHistory: () -> Unit,
    modifier: Modifier = Modifier
) {
    val notificationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ ->
        onRefreshPermissions()
    }

    val saveLogsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        if (uri != null) onSaveLogsToUri(uri)
    }

    if (diagnosticsLogPreview != null) {
        AlertDialog(
            onDismissRequest = onDismissLogPreview,
            containerColor = forgeLiquidDialogContainerColor(MaterialTheme.colorScheme.surfaceContainerHigh),
            title = { Text("Diagnostics Log Preview") },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp)
                        .verticalScroll(rememberScrollState())
                        .horizontalScroll(rememberScrollState())
                ) {
                    Text(
                        text = diagnosticsLogPreview,
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                        saveLogsLauncher.launch("usbforge_logs_$stamp.txt")
                    },
                    modifier = Modifier.testTag("dialog_save_logs_btn")
                ) {
                    Text("Save .txt")
                }
            },
            dismissButton = {
                TextButton(onClick = onDismissLogPreview) { Text("Close") }
            }
        )
    }

    var showPerDeviceAccess by remember(usbDevices.size) { mutableStateOf(usbDevices.isNotEmpty()) }
    var showSafGrants by remember(permissionMatrix.safGrants.size) { mutableStateOf(permissionMatrix.safGrants.isNotEmpty()) }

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
        item(key = "access_hero", contentType = "hero") {
            Column(modifier = Modifier.widthIn(max = 840.dp).fillMaxWidth()) {
                val allUsbAuthorized = usbDevices.isNotEmpty() && usbDevices.all { it.hasPermission }
                HeroBannerCard(
                    title = "Setup & App Hub",
                    subtitle = "Hardware access, diagnostics logs, visual theme & flash settings",
                    badgeText = if (allUsbAuthorized || (usbDevices.isEmpty() && permissionMatrix.hasNotificationPermission)) {
                        "Healthy"
                    } else {
                        "Review"
                    },
                    badgeActive = permissionMatrix.hasUsbHostFeature && permissionMatrix.hasNotificationPermission,
                    icon = Icons.Rounded.Tune
                ) {
                    Spacer(Modifier.height(10.dp))
                    FilledTonalButton(
                        onClick = onRefreshPermissions,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("refresh_permissions_btn")
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Refresh Permissions & Status", maxLines = 1, softWrap = false)
                    }
                }
            }
        }

        // 1. Diagnostics & Support Logs
        item(key = "access_logs_header", contentType = "header") {
            Column(modifier = Modifier.widthIn(max = 840.dp).fillMaxWidth()) {
                SectionHeader(
                    title = "Diagnostics & Support Logs",
                    subtitle = "Save, view, or share root probes, ConfigFS gadget state, and system telemetry (.txt)"
                )
            }
        }
        item(key = "access_logs_card", contentType = "card") {
            Column(modifier = Modifier.widthIn(max = 840.dp).fillMaxWidth()) {
                Card(
                    shape = MaterialTheme.shapes.medium,
                    colors = forgeCardColors(),
                    border = forgeCardBorder(BorderStroke(1.dp, MaterialTheme.colorScheme.outline)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(14.dp)
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Button(
                                onClick = {
                                    val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                                    saveLogsLauncher.launch("usbforge_logs_$stamp.txt")
                                },
                                enabled = !isCollectingLogs,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                                modifier = Modifier.weight(1.1f).heightIn(min = 48.dp).testTag("save_logs_txt_btn")
                            ) {
                                if (isCollectingLogs) {
                                    CircularProgressIndicator(
                                        strokeWidth = 2.dp,
                                        color = MaterialTheme.colorScheme.onPrimary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                } else {
                                    Icon(Icons.Rounded.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                                }
                                Spacer(Modifier.width(4.dp))
                                Text("Save .txt", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                            }
                            FilledTonalButton(
                                onClick = onPreviewLogs,
                                enabled = !isCollectingLogs,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                                modifier = Modifier.weight(0.95f).heightIn(min = 48.dp).testTag("preview_logs_btn")
                            ) {
                                Icon(Icons.Rounded.Visibility, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("View", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                            }
                            OutlinedButton(
                                onClick = onShareLogs,
                                enabled = !isCollectingLogs,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                                modifier = Modifier.weight(0.95f).heightIn(min = 48.dp).testTag("share_logs_btn")
                            ) {
                                Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Share", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }

        // 2. Permissions & Hardware Access
        item(key = "access_perms_header", contentType = "header") {
            Column(modifier = Modifier.widthIn(max = 840.dp).fillMaxWidth()) {
                SectionHeader(
                    title = "Permissions & Hardware Access",
                    subtitle = "USB Host OTG support, notification alerts, root status, and folder grants"
                )
            }
        }
        item(key = "access_perms_card", contentType = "card") {
            Column(modifier = Modifier.widthIn(max = 840.dp).fillMaxWidth()) {
                Card(
                    shape = MaterialTheme.shapes.medium,
                    colors = forgeCardColors(),
                    border = forgeCardBorder(),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.padding(14.dp)
                    ) {
                        PermissionRow(
                            title = "USB Host Controller (OTG)",
                            subtitle = if (permissionMatrix.hasUsbHostFeature) {
                                "Hardware USB Host OTG API supported"
                            } else {
                                "Device does not advertise USB Host feature"
                            },
                            granted = permissionMatrix.hasUsbHostFeature
                        )
                        PermissionRow(
                            title = "Background & Progress Alerts",
                            subtitle = if (permissionMatrix.hasNotificationPermission) {
                                "Live flash and ISO download notifications enabled"
                            } else {
                                "Grant notification access for background flash & download alerts"
                            },
                            granted = permissionMatrix.hasNotificationPermission,
                            actionLabel = if (!permissionMatrix.hasNotificationPermission && permissionMatrix.requiresNotificationRuntimePrompt) {
                                "Allow"
                            } else null,
                            onAction = {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                    notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                }
                            }
                        )
                        PermissionRow(
                            title = "Root (su) & Kernel USB Gadget",
                            subtitle = if (rootProbe.isRooted) {
                                if (settings.detailedPopupsEnabled) {
                                    "${rootProbe.uidOutput} • ${rootProbe.gadgetBackend.label}"
                                } else {
                                    val mgr = rootProbe.detectedRootManagerName ?: rootProbe.suImplementationHint
                                    "Root active via $mgr • ${rootProbe.gadgetBackend.label}"
                                }
                            } else {
                                buildString {
                                    append(rootProbe.suImplementationHint)
                                    if (settings.detailedPopupsEnabled && rootProbe.rootActionGuidance != null) {
                                        append("\n")
                                        append(rootProbe.rootActionGuidance)
                                    }
                                }
                            },
                            granted = rootProbe.isRooted,
                            actionLabel = if (!rootProbe.isRooted) {
                                if (isProbingRoot) "Wait..." else "Request Root"
                            } else {
                                "Re-Check"
                            },
                            onAction = onRequestRoot
                        )
                    }
                }
            }
        }

        // Attached USB Device Authorization (Collapsible)
        item(key = "access_usb_devices_card", contentType = "card") {
            Column(modifier = Modifier.widthIn(max = 840.dp).fillMaxWidth()) {
                Card(
                    shape = MaterialTheme.shapes.medium,
                    colors = forgeCardColors(),
                    border = forgeCardBorder(),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .clickable { showPerDeviceAccess = !showPerDeviceAccess }
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Attached USB Device Access", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    text = if (usbDevices.isEmpty()) "No OTG devices connected" else "${usbDevices.size} connected device(s)",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Icon(
                                imageVector = if (showPerDeviceAccess) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                contentDescription = "Toggle USB device authorizations"
                            )
                        }
                        AnimatedVisibility(visible = showPerDeviceAccess) {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.padding(top = 8.dp)
                            ) {
                                if (usbDevices.isEmpty()) {
                                    Text(
                                        text = "No USB drives or adapters currently attached to the OTG port.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                } else {
                                    usbDevices.forEach { dev ->
                                        PermissionRow(
                                            title = "${dev.productName} (${dev.vidPidHex})",
                                            subtitle = "${dev.classLabel} • ${dev.deviceName}",
                                            granted = dev.hasPermission,
                                            actionLabel = if (!dev.hasPermission) "Grant" else null,
                                            onAction = { onRequestUsbPermission(dev.deviceId) }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Persisted SAF Folder & File Grants (Collapsible)
        item(key = "access_saf_grants_card", contentType = "card") {
            Column(modifier = Modifier.widthIn(max = 840.dp).fillMaxWidth()) {
                Card(
                    shape = MaterialTheme.shapes.medium,
                    colors = forgeCardColors(),
                    border = forgeCardBorder(),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .clickable { showSafGrants = !showSafGrants }
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Saved Folder & File Grants", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    text = if (permissionMatrix.safGrants.isEmpty()) "No saved folder or file grants" else "${permissionMatrix.safGrants.size} persisted folder/file grant(s)",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Icon(
                                imageVector = if (showSafGrants) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                contentDescription = "Toggle persisted storage grants"
                            )
                        }
                        AnimatedVisibility(visible = showSafGrants) {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.padding(top = 8.dp)
                            ) {
                                if (permissionMatrix.safGrants.isEmpty()) {
                                    Text(
                                        text = "No persisted ISO folders or document URIs granted yet.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                } else {
                                    permissionMatrix.safGrants.forEach { grant ->
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                AutoMarqueeText(
                                                    text = grant.uriLabel,
                                                    style = MaterialTheme.typography.titleSmall
                                                )
                                                Text(
                                                    text = "Access: " + listOfNotNull(
                                                        if (grant.isRead) "READ" else null,
                                                        if (grant.isWrite) "WRITE" else null
                                                    ).joinToString("/"),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                            Spacer(Modifier.width(8.dp))
                                            OutlinedButton(
                                                onClick = { onRevokeSafUri(grant.uri) },
                                                modifier = Modifier.testTag("revoke_saf_btn")
                                            ) {
                                                Text("Revoke", maxLines = 1, softWrap = false)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // 3. Appearance & Visual Theme
        item(key = "access_appearance_header", contentType = "header") {
            Column(modifier = Modifier.widthIn(max = 840.dp).fillMaxWidth()) {
                SectionHeader(
                    title = "Appearance & Visual Theme",
                    subtitle = "Color scheme, liquid glass chrome surfaces, and wallpaper accents"
                )
            }
        }
        item(key = "access_appearance_card", contentType = "card") {
            Column(modifier = Modifier.widthIn(max = 840.dp).fillMaxWidth()) {
                Card(
                    shape = MaterialTheme.shapes.medium,
                    colors = forgeCardColors(),
                    border = forgeCardBorder(),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                        modifier = Modifier.padding(14.dp)
                    ) {
                        Column {
                            Text("Color Mode", style = MaterialTheme.typography.titleSmall)
                            Text(
                                text = "Choose dark obsidian, bright light, or match your device setting.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.height(6.dp))
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                listOf(
                                    "DARK" to "Obsidian Dark",
                                    "LIGHT" to "Light",
                                    "SYSTEM" to "System"
                                ).forEach { (key, label) ->
                                    FilterChip(
                                        selected = settings.themeMode == key,
                                        onClick = { onSetThemeMode(key) },
                                        label = { Text(label) }
                                    )
                                }
                            }
                        }

                        SettingSwitchRow(
                            title = "Liquid Glass Chrome",
                            subtitle = if (settings.glassThemeEnabled) {
                                "On — Liquid glass top bar, navigation, dialogs, and main action button (refraction on Android 13+; plain translucency below). Cards stay solid."
                            } else {
                                "Off — Standard solid surfaces for maximum speed & compatibility."
                            },
                            checked = settings.glassThemeEnabled,
                            onCheckedChange = onSetGlassThemeEnabled,
                            tag = "setting_glass_theme_switch"
                        )

                        SettingSwitchRow(
                            title = "Material You Dynamic Color",
                            subtitle = "Android 12+ — Blend accent colors from your system wallpaper instead of Electric Teal.",
                            checked = settings.useDynamicColor,
                            onCheckedChange = onSetDynamicColor,
                            tag = "setting_dynamic_color_switch"
                        )
                    }
                }
            }
        }

        // 4. Layout, Text & Pop-Up Behavior
        item(key = "access_layout_header", contentType = "header") {
            Column(modifier = Modifier.widthIn(max = 840.dp).fillMaxWidth()) {
                SectionHeader(
                    title = "Layout, Text & Alert Behavior",
                    subtitle = "Scale UI elements, tune font size (50%–175%), adjust filename scrolling & alert detail"
                )
            }
        }
        item(key = "access_layout_card", contentType = "card") {
            Column(modifier = Modifier.widthIn(max = 840.dp).fillMaxWidth()) {
                Card(
                    shape = MaterialTheme.shapes.medium,
                    colors = forgeCardColors(),
                    border = forgeCardBorder(),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                        modifier = Modifier.padding(14.dp)
                    ) {
                        Column {
                            val sizePct = (settings.uiElementScale * 100).roundToInt()
                            Text("Interface Element Size ($sizePct%)", style = MaterialTheme.typography.titleSmall)
                            Text(
                                text = "Scales buttons, cards, icons, spacing, and navigation bars across the whole app.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.height(6.dp))
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                listOf(
                                    0.85f to "Compact",
                                    1.0f to "Standard",
                                    1.15f to "Large",
                                    1.28f to "XL"
                                ).forEach { (scale, label) ->
                                    FilterChip(
                                        selected = abs(settings.uiElementScale - scale) < 0.03f,
                                        onClick = { onSetUiElementScale(scale) },
                                        label = { Text(label) },
                                        modifier = Modifier.testTag("ui_scale_${label.lowercase()}")
                                    )
                                }
                            }
                        }

                        Column {
                            val fontPct = (settings.fontScaleMultiplier * 100).roundToInt()
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Text Font Size ($fontPct%)", style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        text = "Slide smoothly from 50% to 175% without changing button proportions.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (abs(settings.fontScaleMultiplier - 1.0f) >= 0.02f) {
                                    TextButton(
                                        onClick = { onSetFontScaleMultiplier(1.0f) },
                                        modifier = Modifier.testTag("font_scale_reset_btn")
                                    ) {
                                        Text("Reset 100%", fontWeight = FontWeight.SemiBold)
                                    }
                                }
                            }
                            Slider(
                                value = settings.fontScaleMultiplier.coerceIn(0.50f, 1.75f),
                                onValueChange = { raw ->
                                    val snapped = ((raw * 20f).roundToInt() / 20f).coerceIn(0.50f, 1.75f)
                                    onSetFontScaleMultiplier(snapped)
                                },
                                valueRange = 0.50f..1.75f,
                                steps = 24,
                                modifier = Modifier.fillMaxWidth().testTag("font_scale_slider")
                            )
                            Row(
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("50%", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text("100%", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text("175%", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }

                        Column {
                            val speedLabel = when {
                                settings.marqueeSpeedDpPerSec <= 0 -> "Off (Ellipsis)"
                                settings.marqueeSpeedDpPerSec <= 20 -> "Slow (${settings.marqueeSpeedDpPerSec} dp/s)"
                                settings.marqueeSpeedDpPerSec <= 38 -> "Normal (${settings.marqueeSpeedDpPerSec} dp/s)"
                                else -> "Fast (${settings.marqueeSpeedDpPerSec} dp/s)"
                            }
                            Text("Long Title & Filename Scrolling", style = MaterialTheme.typography.titleSmall)
                            Text(
                                text = "Scrolls long distro names and ISO filenames automatically • $speedLabel",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.height(6.dp))
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                listOf(
                                    0 to "Off",
                                    18 to "Slow",
                                    30 to "Normal",
                                    54 to "Fast"
                                ).forEach { (speed, label) ->
                                    FilterChip(
                                        selected = settings.marqueeSpeedDpPerSec == speed,
                                        onClick = { onSetMarqueeSpeedDpPerSec(speed) },
                                        label = { Text(label) },
                                        modifier = Modifier.testTag("marquee_speed_${label.lowercase()}")
                                    )
                                }
                            }
                            Slider(
                                value = settings.marqueeSpeedDpPerSec.toFloat(),
                                onValueChange = { v -> onSetMarqueeSpeedDpPerSec(v.roundToInt()) },
                                valueRange = 0f..80f,
                                modifier = Modifier.fillMaxWidth().testTag("marquee_speed_slider")
                            )
                            Surface(
                                shape = MaterialTheme.shapes.extraSmall,
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
                                    Text(
                                        text = "Live Marquee Preview:",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    AutoMarqueeText(
                                        text = "Tiny Core Linux 17.x — Plus / CorePlus Live USB & Rescue Suite (TinyCore-current.iso)",
                                        style = MaterialTheme.typography.titleSmall,
                                        overrideSpeedDpPerSec = settings.marqueeSpeedDpPerSec
                                    )
                                }
                            }
                        }

                        SettingSwitchRow(
                            title = "Detailed Pop-Up Alerts",
                            subtitle = if (settings.detailedPopupsEnabled) {
                                "On — Include root UID, SELinux context, UDC controller & checksum technical details."
                            } else {
                                "Off — Show concise, straight-to-the-point pop-up summaries (Recommended)."
                            },
                            checked = settings.detailedPopupsEnabled,
                            onCheckedChange = onSetDetailedPopupsEnabled,
                            tag = "setting_detailed_popups_switch"
                        )
                    }
                }
            }
        }

        // 5. USB Flash Engine & Write Safety
        item(key = "access_engine_header", contentType = "header") {
            Column(modifier = Modifier.widthIn(max = 840.dp).fillMaxWidth()) {
                SectionHeader(
                    title = "USB Flash Engine & Write Safety",
                    subtitle = "Block verification, drive cache flushing, erase guards, and transfer buffer size"
                )
            }
        }
        item(key = "access_engine_card", contentType = "card") {
            Column(modifier = Modifier.widthIn(max = 840.dp).fillMaxWidth()) {
                Card(
                    shape = MaterialTheme.shapes.medium,
                    colors = forgeCardColors(),
                    border = forgeCardBorder(),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.padding(14.dp)
                    ) {
                        SettingSwitchRow(
                            title = "Verify Written Image Blocks",
                            subtitle = "Re-reads flashed sectors after raw writes and checks them byte-for-byte against the source image.",
                            checked = settings.verifyAfterFlash,
                            onCheckedChange = onSetVerifyAfterFlash,
                            tag = "setting_verify_switch"
                        )
                        SettingSwitchRow(
                            title = "Flush USB Drive Cache (SCSI Sync)",
                            subtitle = "Issues a SCSI SYNCHRONIZE CACHE command so the flash controller commits all buffered data.",
                            checked = settings.autoSyncCache,
                            onCheckedChange = onSetAutoSyncCache,
                            tag = "setting_sync_switch"
                        )
                        SettingSwitchRow(
                            title = "Erase Confirmation Guard",
                            subtitle = "Require explicit confirmation before flashing, wiping, or formatting a target USB drive.",
                            checked = settings.safeConfirmationRequired,
                            onCheckedChange = onSetSafeConfirmation,
                            tag = "setting_confirm_switch"
                        )

                        Column {
                            Text("USB Write Buffer Size", style = MaterialTheme.typography.titleSmall)
                            Text(
                                text = "Larger buffers speed up USB 3.0 drives; 32–64 KB is safest for older flash controllers.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.height(6.dp))
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                listOf(16, 32, 64, 128).forEach { kb ->
                                    FilterChip(
                                        selected = settings.writeBufferKb == kb,
                                        onClick = { onSetWriteBufferKb(kb) },
                                        label = { Text("$kb KB") }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // 6. Recent Flash History
        item(key = "access_history_header", contentType = "header") {
            Column(modifier = Modifier.widthIn(max = 840.dp).fillMaxWidth()) {
                SectionHeader(
                    title = "Recent Flash Operations",
                    subtitle = "Local log of completed and cancelled USB image writes",
                    trailing = if (flashHistory.isNotEmpty()) {
                        {
                            TextButton(onClick = onClearHistory) {
                                Text("Clear All")
                            }
                        }
                    } else null
                )
            }
        }

        if (flashHistory.isEmpty()) {
            item(key = "access_history_empty", contentType = "empty_state") {
                Column(modifier = Modifier.widthIn(max = 840.dp).fillMaxWidth()) {
                    Card(
                        shape = MaterialTheme.shapes.medium,
                        colors = forgeCardColors(),
                        border = forgeCardBorder(),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(16.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.History,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.width(12.dp))
                            Text(
                                text = "No flash operations recorded yet.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                }
            }
        } else {
            items(
                items = flashHistory,
                key = { "hist_${it.id}" },
                contentType = { "history_item" }
            ) { entry ->
                Column(modifier = Modifier.widthIn(max = 840.dp).fillMaxWidth()) {
                    HistoryItemCard(entry = entry, onDelete = { onDeleteHistoryItem(entry.id) })
                }
            }
            item(key = "access_bottom_spacer", contentType = "spacer") { Spacer(Modifier.height(16.dp)) }
        }
    }
    }
}

@Composable
private fun PermissionRow(
    title: String,
    subtitle: String,
    granted: Boolean,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.width(8.dp))
        if (actionLabel != null && onAction != null) {
            FilledTonalButton(onClick = onAction) {
                Text(actionLabel)
            }
        } else {
            StatusBadge(
                label = if (granted) "Granted" else "Unavailable",
                containerColor = if (granted) EmeraldOk.copy(alpha = 0.16f) else MaterialTheme.colorScheme.surfaceVariant,
                contentColor = if (granted) EmeraldOk else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun SettingSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    tag: String
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.width(12.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(tag)
        )
    }
}

@Composable
private fun HistoryItemCard(
    entry: FlashHistoryEntity,
    onDelete: () -> Unit
) {
    val dateStr = SimpleDateFormat("MMM dd, HH:mm", Locale.US).format(Date(entry.timestamp))
    val isOk = entry.status == "SUCCESS"
    Card(
        shape = MaterialTheme.shapes.medium,
        colors = forgeCardColors(),
        border = forgeCardBorder(),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.padding(12.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AutoMarqueeText(
                        text = entry.imageName,
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Spacer(Modifier.width(8.dp))
                    StatusBadge(
                        label = entry.status,
                        containerColor = if (isOk) EmeraldOk.copy(alpha = 0.16f) else MaterialTheme.colorScheme.errorContainer,
                        contentColor = if (isOk) EmeraldOk else MaterialTheme.colorScheme.onErrorContainer
                    )
                }
                Text(
                    text = "${entry.targetDeviceName} (${entry.targetVidPid}) • $dateStr",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = if (isOk) {
                        String.format(
                            Locale.US,
                            "%s written @ %.1f MB/s%s",
                            formatBytes(entry.bytesWritten),
                            entry.averageSpeedMbps,
                            if (entry.verified) " • Verified" else ""
                        )
                    } else {
                        entry.errorMessage ?: entry.flashMode
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (isOk) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                )
            }
            IconButton(onClick = onDelete) {
                Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = "Delete log entry",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
