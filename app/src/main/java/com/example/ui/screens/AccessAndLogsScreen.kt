package com.example.ui.screens

import android.Manifest
import android.net.Uri
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.local.AppSettings
import com.example.data.local.FlashHistoryEntity
import com.example.permissions.PermissionMatrixState
import com.example.root.RootProbeResult
import com.example.ui.theme.EmeraldOk
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalListScrollingProvider
import com.example.ui.theme.LocalScaffoldContentPadding
import com.example.ui.theme.forgeCardBorder
import com.example.ui.theme.forgeCardColors
import com.example.ui.theme.forgeLiquidDialogContainerColor
import com.example.usb.UsbDeviceInfo
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

private enum class SetupCategory(
    val title: String,
    val detailSubtitle: String,
    val icon: ImageVector,
    val testTag: String
) {
    APPEARANCE(
        title = "Appearance & Theme",
        detailSubtitle = "Theme mode, Liquid Glass chrome, and wallpaper accents",
        icon = Icons.Rounded.Palette,
        testTag = "setup_option_appearance"
    ),
    DISPLAY(
        title = "Display, Text & Alerts",
        detailSubtitle = "Interface scaling, text size, scrolling speed, and alert verbosity",
        icon = Icons.Rounded.TextFields,
        testTag = "setup_option_display"
    ),
    ENGINE(
        title = "Flash Engine & Safety",
        detailSubtitle = "Verification, cache sync, erase guard, and USB write buffer",
        icon = Icons.Rounded.Bolt,
        testTag = "setup_option_engine"
    ),
    PERMISSIONS(
        title = "Permissions & Access",
        detailSubtitle = "System capabilities, root access, USB devices, and saved folders",
        icon = Icons.Rounded.VerifiedUser,
        testTag = "setup_option_permissions"
    ),
    DIAGNOSTICS(
        title = "Diagnostics & Logs",
        detailSubtitle = "Inspect, export, or share PocketBoot telemetry reports",
        icon = Icons.Rounded.Description,
        testTag = "setup_option_diagnostics"
    ),
    HISTORY(
        title = "Flash History",
        detailSubtitle = "Review and manage completed or failed flash operations",
        icon = Icons.Rounded.History,
        testTag = "setup_option_history"
    )
}

@Composable
private fun SetupCategory.badgeColors(): Pair<Color, Color> = when (this) {
    SetupCategory.APPEARANCE ->
        MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
    SetupCategory.DISPLAY ->
        MaterialTheme.colorScheme.tertiaryContainer to MaterialTheme.colorScheme.onTertiaryContainer
    SetupCategory.ENGINE ->
        EmeraldOk.copy(alpha = 0.16f) to EmeraldOk
    SetupCategory.PERMISSIONS ->
        MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
    SetupCategory.DIAGNOSTICS ->
        MaterialTheme.colorScheme.primary.copy(alpha = 0.14f) to MaterialTheme.colorScheme.primary
    SetupCategory.HISTORY ->
        MaterialTheme.colorScheme.surfaceVariant to MaterialTheme.colorScheme.onSurfaceVariant
}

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

    val launchSaveLogs: () -> Unit = {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        saveLogsLauncher.launch("pocketboot_logs_$stamp.txt")
    }

    val requestNotificationPermission: () -> Unit = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            onRefreshPermissions()
        }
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
                    onClick = launchSaveLogs,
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

    val layoutDirection = LocalLayoutDirection.current
    val scaffoldPadding = LocalScaffoldContentPadding.current

    var selectedCategory by rememberSaveable { mutableStateOf<SetupCategory?>(null) }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val isTwoPane = maxWidth >= 720.dp

        BackHandler(enabled = !isTwoPane && selectedCategory != null) {
            selectedCategory = null
        }

        val buildSubtitle: (SetupCategory) -> String = { category ->
            categorySubtitle(
                category = category,
                settings = settings,
                permissionMatrix = permissionMatrix,
                usbDevices = usbDevices,
                rootProbe = rootProbe,
                isCollectingLogs = isCollectingLogs,
                historyCount = flashHistory.size
            )
        }

        if (isTwoPane) {
            val activeCategory = selectedCategory ?: SetupCategory.APPEARANCE
            Row(modifier = Modifier.fillMaxSize()) {
                val listScroll = rememberScrollState()
                CompositionLocalProvider(LocalListScrollingProvider provides { listScroll.isScrollInProgress }) {
                    Column(
                        modifier = Modifier
                            .width(320.dp)
                            .fillMaxHeight()
                            .verticalScroll(listScroll)
                            .padding(
                                start = scaffoldPadding.calculateStartPadding(layoutDirection) + 14.dp,
                                top = scaffoldPadding.calculateTopPadding() + 14.dp,
                                end = 12.dp,
                                bottom = scaffoldPadding.calculateBottomPadding() + 14.dp
                            )
                    ) {
                        SetupCategoryList(
                            selectedCategory = activeCategory,
                            highlightSelection = true,
                            subtitleFor = buildSubtitle,
                            onSelectCategory = { selectedCategory = it }
                        )
                    }
                }

                VerticalDivider(
                    thickness = 1.dp,
                    color = MaterialTheme.colorScheme.outlineVariant,
                    modifier = Modifier
                        .fillMaxHeight()
                        .padding(
                            top = scaffoldPadding.calculateTopPadding(),
                            bottom = scaffoldPadding.calculateBottomPadding()
                        )
                )

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                ) {
                    Crossfade(
                        targetState = activeCategory,
                        animationSpec = tween(durationMillis = 200),
                        label = "setup_detail_crossfade"
                    ) { category ->
                        SetupCategoryDetailPane(
                            category = category,
                            showBackButton = false,
                            onBack = { selectedCategory = null },
                            contentPadding = PaddingValues(
                                start = 16.dp,
                                top = scaffoldPadding.calculateTopPadding() + 14.dp,
                                end = scaffoldPadding.calculateEndPadding(layoutDirection) + 14.dp,
                                bottom = scaffoldPadding.calculateBottomPadding() + 14.dp
                            ),
                            permissionMatrix = permissionMatrix,
                            usbDevices = usbDevices,
                            rootProbe = rootProbe,
                            isProbingRoot = isProbingRoot,
                            isCollectingLogs = isCollectingLogs,
                            settings = settings,
                            flashHistory = flashHistory,
                            onRefreshPermissions = onRefreshPermissions,
                            onRequestNotificationPermission = requestNotificationPermission,
                            onRequestRoot = onRequestRoot,
                            onSaveLogs = launchSaveLogs,
                            onPreviewLogs = onPreviewLogs,
                            onShareLogs = onShareLogs,
                            onRequestUsbPermission = onRequestUsbPermission,
                            onRevokeSafUri = onRevokeSafUri,
                            onSetVerifyAfterFlash = onSetVerifyAfterFlash,
                            onSetAutoSyncCache = onSetAutoSyncCache,
                            onSetWriteBufferKb = onSetWriteBufferKb,
                            onSetSafeConfirmation = onSetSafeConfirmation,
                            onSetThemeMode = onSetThemeMode,
                            onSetDynamicColor = onSetDynamicColor,
                            onSetGlassThemeEnabled = onSetGlassThemeEnabled,
                            onSetUiElementScale = onSetUiElementScale,
                            onSetFontScaleMultiplier = onSetFontScaleMultiplier,
                            onSetMarqueeSpeedDpPerSec = onSetMarqueeSpeedDpPerSec,
                            onSetDetailedPopupsEnabled = onSetDetailedPopupsEnabled,
                            onDeleteHistoryItem = onDeleteHistoryItem,
                            onClearHistory = onClearHistory
                        )
                    }
                }
            }
        } else {
            AnimatedContent(
                targetState = selectedCategory,
                transitionSpec = {
                    if (targetState != null && initialState == null) {
                        (slideInHorizontally(tween(220)) { it / 5 } + fadeIn(tween(200))) togetherWith
                            (slideOutHorizontally(tween(180)) { -it / 6 } + fadeOut(tween(150)))
                    } else {
                        (slideInHorizontally(tween(220)) { -it / 6 } + fadeIn(tween(200))) togetherWith
                            (slideOutHorizontally(tween(180)) { it / 5 } + fadeOut(tween(150)))
                    }
                },
                label = "setup_phone_navigation",
                modifier = Modifier.fillMaxSize()
            ) { category ->
                val panePadding = PaddingValues(
                    start = scaffoldPadding.calculateStartPadding(layoutDirection) + 14.dp,
                    top = scaffoldPadding.calculateTopPadding() + 14.dp,
                    end = scaffoldPadding.calculateEndPadding(layoutDirection) + 14.dp,
                    bottom = scaffoldPadding.calculateBottomPadding() + 14.dp
                )
                if (category == null) {
                    val listScroll = rememberScrollState()
                    CompositionLocalProvider(LocalListScrollingProvider provides { listScroll.isScrollInProgress }) {
                        Box(
                            contentAlignment = Alignment.TopCenter,
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(listScroll)
                                .padding(panePadding)
                        ) {
                            SetupCategoryList(
                                selectedCategory = null,
                                highlightSelection = false,
                                subtitleFor = buildSubtitle,
                                onSelectCategory = { selectedCategory = it },
                                modifier = Modifier.widthIn(max = 600.dp)
                            )
                        }
                    }
                } else {
                    SetupCategoryDetailPane(
                        category = category,
                        showBackButton = true,
                        onBack = { selectedCategory = null },
                        contentPadding = panePadding,
                        permissionMatrix = permissionMatrix,
                        usbDevices = usbDevices,
                        rootProbe = rootProbe,
                        isProbingRoot = isProbingRoot,
                        isCollectingLogs = isCollectingLogs,
                        settings = settings,
                        flashHistory = flashHistory,
                        onRefreshPermissions = onRefreshPermissions,
                        onRequestNotificationPermission = requestNotificationPermission,
                        onRequestRoot = onRequestRoot,
                        onSaveLogs = launchSaveLogs,
                        onPreviewLogs = onPreviewLogs,
                        onShareLogs = onShareLogs,
                        onRequestUsbPermission = onRequestUsbPermission,
                        onRevokeSafUri = onRevokeSafUri,
                        onSetVerifyAfterFlash = onSetVerifyAfterFlash,
                        onSetAutoSyncCache = onSetAutoSyncCache,
                        onSetWriteBufferKb = onSetWriteBufferKb,
                        onSetSafeConfirmation = onSetSafeConfirmation,
                        onSetThemeMode = onSetThemeMode,
                        onSetDynamicColor = onSetDynamicColor,
                        onSetGlassThemeEnabled = onSetGlassThemeEnabled,
                        onSetUiElementScale = onSetUiElementScale,
                        onSetFontScaleMultiplier = onSetFontScaleMultiplier,
                        onSetMarqueeSpeedDpPerSec = onSetMarqueeSpeedDpPerSec,
                        onSetDetailedPopupsEnabled = onSetDetailedPopupsEnabled,
                        onDeleteHistoryItem = onDeleteHistoryItem,
                        onClearHistory = onClearHistory
                    )
                }
            }
        }
    }
}

@Composable
private fun SetupCategoryList(
    selectedCategory: SetupCategory?,
    highlightSelection: Boolean,
    subtitleFor: (SetupCategory) -> String,
    onSelectCategory: (SetupCategory) -> Unit,
    modifier: Modifier = Modifier
) {
    val categories = SetupCategory.entries
    Card(
        shape = MaterialTheme.shapes.large,
        colors = forgeCardColors(),
        border = forgeCardBorder(),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            categories.forEachIndexed { index, category ->
                val isSelected = highlightSelection && selectedCategory == category
                val (badgeBg, badgeFg) = category.badgeColors()
                val rowBg = if (isSelected) {
                    MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f)
                } else {
                    Color.Transparent
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 68.dp)
                        .padding(horizontal = if (highlightSelection) 6.dp else 0.dp, vertical = if (highlightSelection) 2.dp else 0.dp)
                        .clip(RoundedCornerShape(if (highlightSelection) 14.dp else 0.dp))
                        .background(rowBg)
                        .clickable { onSelectCategory(category) }
                        .padding(horizontal = 14.dp, vertical = 12.dp)
                        .testTag(category.testTag)
                ) {
                    SetupIconBadge(
                        icon = category.icon,
                        containerColor = badgeBg,
                        contentColor = badgeFg
                    )
                    Spacer(Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = category.title,
                            style = MaterialTheme.typography.titleSmall.copy(
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium
                            ),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = subtitleFor(category),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                        contentDescription = null,
                        tint = if (isSelected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                        },
                        modifier = Modifier.size(22.dp)
                    )
                }
                if (index < categories.lastIndex && !isSelected && !(highlightSelection && selectedCategory == categories[index + 1])) {
                    HorizontalDivider(
                        thickness = 0.5.dp,
                        color = MaterialTheme.colorScheme.outlineVariant,
                        modifier = Modifier.padding(start = 68.dp, end = 16.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun SetupCategoryDetailPane(
    category: SetupCategory,
    showBackButton: Boolean,
    onBack: () -> Unit,
    contentPadding: PaddingValues,
    permissionMatrix: PermissionMatrixState,
    usbDevices: List<UsbDeviceInfo>,
    rootProbe: RootProbeResult,
    isProbingRoot: Boolean,
    isCollectingLogs: Boolean,
    settings: AppSettings,
    flashHistory: List<FlashHistoryEntity>,
    onRefreshPermissions: () -> Unit,
    onRequestNotificationPermission: () -> Unit,
    onRequestRoot: () -> Unit,
    onSaveLogs: () -> Unit,
    onPreviewLogs: () -> Unit,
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
    onClearHistory: () -> Unit
) {
    val layoutDirection = LocalLayoutDirection.current
    val (badgeBg, badgeFg) = category.badgeColors()

    if (category == SetupCategory.HISTORY) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(
                    start = contentPadding.calculateStartPadding(layoutDirection),
                    top = contentPadding.calculateTopPadding(),
                    end = contentPadding.calculateEndPadding(layoutDirection)
                )
        ) {
            SetupDetailHeader(
                title = category.title,
                subtitle = category.detailSubtitle,
                icon = category.icon,
                badgeContainer = badgeBg,
                badgeContent = badgeFg,
                showBackButton = showBackButton,
                onBack = onBack,
                modifier = Modifier.widthIn(max = 840.dp).align(Alignment.CenterHorizontally)
            )
            Spacer(Modifier.height(14.dp))
            Box(
                contentAlignment = Alignment.TopCenter,
                modifier = Modifier.weight(1f).fillMaxWidth()
            ) {
                Box(modifier = Modifier.widthIn(max = 840.dp).fillMaxSize()) {
                    FlashHistoryDetail(
                        flashHistory = flashHistory,
                        onDeleteHistoryItem = onDeleteHistoryItem,
                        onClearHistory = onClearHistory,
                        contentPadding = PaddingValues(bottom = contentPadding.calculateBottomPadding())
                    )
                }
            }
        }
    } else {
        val scrollState = rememberScrollState()
        CompositionLocalProvider(LocalListScrollingProvider provides { scrollState.isScrollInProgress }) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(scrollState)
                    .padding(contentPadding)
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    modifier = Modifier.widthIn(max = 840.dp).fillMaxWidth()
                ) {
                    SetupDetailHeader(
                        title = category.title,
                        subtitle = category.detailSubtitle,
                        icon = category.icon,
                        badgeContainer = badgeBg,
                        badgeContent = badgeFg,
                        showBackButton = showBackButton,
                        onBack = onBack
                    )
                    when (category) {
                        SetupCategory.APPEARANCE -> AppearanceSettingsDetail(
                            settings = settings,
                            onSetThemeMode = onSetThemeMode,
                            onSetGlassThemeEnabled = onSetGlassThemeEnabled,
                            onSetDynamicColor = onSetDynamicColor
                        )
                        SetupCategory.DISPLAY -> DisplayAndAlertsDetail(
                            settings = settings,
                            onSetUiElementScale = onSetUiElementScale,
                            onSetFontScaleMultiplier = onSetFontScaleMultiplier,
                            onSetMarqueeSpeedDpPerSec = onSetMarqueeSpeedDpPerSec,
                            onSetDetailedPopupsEnabled = onSetDetailedPopupsEnabled
                        )
                        SetupCategory.ENGINE -> FlashEngineSettingsDetail(
                            settings = settings,
                            onSetVerifyAfterFlash = onSetVerifyAfterFlash,
                            onSetAutoSyncCache = onSetAutoSyncCache,
                            onSetSafeConfirmation = onSetSafeConfirmation,
                            onSetWriteBufferKb = onSetWriteBufferKb
                        )
                        SetupCategory.PERMISSIONS -> PermissionsAndAccessDetail(
                            permissionMatrix = permissionMatrix,
                            usbDevices = usbDevices,
                            rootProbe = rootProbe,
                            isProbingRoot = isProbingRoot,
                            detailedPopupsEnabled = settings.detailedPopupsEnabled,
                            onRefreshPermissions = onRefreshPermissions,
                            onRequestNotificationPermission = onRequestNotificationPermission,
                            onRequestRoot = onRequestRoot,
                            onRequestUsbPermission = onRequestUsbPermission,
                            onRevokeSafUri = onRevokeSafUri
                        )
                        SetupCategory.DIAGNOSTICS -> DiagnosticsLogsDetail(
                            isCollectingLogs = isCollectingLogs,
                            onSaveLogs = onSaveLogs,
                            onPreviewLogs = onPreviewLogs,
                            onShareLogs = onShareLogs
                        )
                        SetupCategory.HISTORY -> Unit
                    }
                }
            }
        }
    }
}

private fun categorySubtitle(
    category: SetupCategory,
    settings: AppSettings,
    permissionMatrix: PermissionMatrixState,
    usbDevices: List<UsbDeviceInfo>,
    rootProbe: RootProbeResult,
    isCollectingLogs: Boolean,
    historyCount: Int
): String = when (category) {
    SetupCategory.APPEARANCE -> {
        val theme = when (settings.themeMode) {
            "LIGHT" -> "Light"
            "SYSTEM" -> "System"
            else -> "Obsidian Dark"
        }
        val surface = if (settings.glassThemeEnabled) "Liquid Glass" else "Solid"
        val accent = if (settings.useDynamicColor) " • Dynamic color" else ""
        "$theme • $surface$accent"
    }
    SetupCategory.DISPLAY -> {
        val uiPct = (settings.uiElementScale * 100).roundToInt()
        val fontPct = (settings.fontScaleMultiplier * 100).roundToInt()
        val alerts = if (settings.detailedPopupsEnabled) "Detailed alerts" else "Concise alerts"
        "UI $uiPct% • Text $fontPct% • $alerts"
    }
    SetupCategory.ENGINE -> {
        val verify = if (settings.verifyAfterFlash) "Verify on" else "Verify off"
        val sync = if (settings.autoSyncCache) " • SCSI Sync" else ""
        "$verify$sync • ${settings.writeBufferKb} KB buffer"
    }
    SetupCategory.PERMISSIONS -> {
        val root = if (rootProbe.isRooted) "Root active" else "No root"
        val usbCount = "${usbDevices.size} USB"
        val grants = "${permissionMatrix.safGrants.size} grant${if (permissionMatrix.safGrants.size == 1) "" else "s"}"
        "$root • $usbCount • $grants"
    }
    SetupCategory.DIAGNOSTICS -> {
        if (isCollectingLogs) "Collecting diagnostics report..."
        else "Save, preview, or share .txt telemetry"
    }
    SetupCategory.HISTORY -> {
        when (historyCount) {
            0 -> "No operations recorded"
            1 -> "1 flash operation"
            else -> "$historyCount flash operations"
        }
    }
}
