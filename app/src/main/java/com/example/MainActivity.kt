package com.example

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.ui.StatusNotificationFormatter
import com.example.ui.UsbForgeViewModel
import com.example.ui.components.AppStatusNotification
import com.example.ui.components.StatusNotificationPopup
import com.example.ui.screens.AccessAndLogsScreen
import com.example.ui.screens.FlasherScreen
import com.example.ui.screens.GadgetDriveScreen
import com.example.ui.screens.LinuxFinderWizardOverlay
import com.example.ui.theme.ForgeGlassBackdrop
import com.example.ui.theme.LocalGlassTheme
import com.example.ui.theme.LocalIsDarkTheme
import com.example.ui.theme.LocalLiquidBackdrop
import com.example.ui.theme.LocalLiquidBgBackdrop
import com.example.ui.theme.LocalScaffoldContentPadding
import com.example.ui.theme.USBForgeTheme
import com.example.ui.theme.forgeLiquidGlass
import com.example.ui.theme.isLiquidRefractionSupported
import com.example.ui.theme.liquidChromeTint
import com.example.ui.theme.liquidEdgeBorderColor
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop

private const val ROUTE_FLASHER = "flasher"
private const val ROUTE_GADGET = "gadget"
private const val ROUTE_ACCESS = "access"

private data class NavDestinationItem(
    val route: String,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

class MainActivity : ComponentActivity() {

    private val vm: UsbForgeViewModel by lazy {
        ViewModelProvider(this)[UsbForgeViewModel::class.java]
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val settings by vm.settings.collectAsStateWithLifecycle()
            val darkTheme = when (settings.themeMode) {
                "DARK" -> true
                "LIGHT" -> false
                else -> isSystemInDarkTheme()
            }

            USBForgeTheme(
                darkTheme = darkTheme,
                dynamicColor = settings.useDynamicColor,
                glassThemeEnabled = settings.glassThemeEnabled,
                uiElementScale = settings.uiElementScale,
                fontScaleMultiplier = settings.fontScaleMultiplier,
                marqueeSpeedDpPerSec = settings.marqueeSpeedDpPerSec,
                detailedPopupsEnabled = settings.detailedPopupsEnabled
            ) {
                UsbForgeAppRoot(viewModel = vm)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        vm.refreshUsbBus()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UsbForgeAppRoot(viewModel: UsbForgeViewModel = viewModel()) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: ROUTE_FLASHER
    var showLinuxWizard by remember { mutableStateOf(false) }
    var wizardStartInQueueTab by remember { mutableStateOf(false) }

    val destinations = remember {
        listOf(
            NavDestinationItem(
                route = ROUTE_FLASHER,
                labelRes = R.string.nav_flasher,
                selectedIcon = Icons.Rounded.Bolt,
                unselectedIcon = Icons.Outlined.Bolt,
                testTag = "nav_tab_flasher"
            ),
            NavDestinationItem(
                route = ROUTE_GADGET,
                labelRes = R.string.nav_gadget,
                selectedIcon = Icons.Rounded.Storage,
                unselectedIcon = Icons.Outlined.Storage,
                testTag = "nav_tab_gadget"
            ),
            NavDestinationItem(
                route = ROUTE_ACCESS,
                labelRes = R.string.nav_access,
                selectedIcon = Icons.Rounded.Tune,
                unselectedIcon = Icons.Outlined.Tune,
                testTag = "nav_tab_access"
            )
        )
    }

    val navigateTo: (String) -> Unit = remember(navController) {
        { route ->
            navController.navigate(route) {
                popUpTo(navController.graph.findStartDestination().id) {
                    saveState = true
                }
                launchSingleTop = true
                restoreState = true
            }
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp
        val isGlass = LocalGlassTheme.current
        val isDark = LocalIsDarkTheme.current
        val layoutDirection = LocalLayoutDirection.current
        val bgBackdrop = rememberLayerBackdrop()
        val contentBackdrop = rememberLayerBackdrop()
        val refracting = isGlass && isLiquidRefractionSupported()

        val chromeTint = liquidChromeTint(
            isDark = isDark,
            refracting = refracting,
            alphaDark = if (refracting) 0.52f else 0.80f,
            alphaLight = if (refracting) 0.72f else 0.88f
        )
        val navPillShape = RoundedCornerShape(28.dp)
        val railShape = RoundedCornerShape(24.dp)

        CompositionLocalProvider(
            LocalLiquidBgBackdrop provides if (isGlass) bgBackdrop else null,
            LocalLiquidBackdrop provides if (isGlass) contentBackdrop else null
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                Scaffold(
                    contentWindowInsets = WindowInsets.safeDrawing,
                    containerColor = if (isGlass) Color.Transparent else MaterialTheme.colorScheme.background,
                    topBar = {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .forgeLiquidGlass(
                                    shape = RoundedCornerShape(bottomStart = 20.dp, bottomEnd = 20.dp),
                                    backdrop = contentBackdrop,
                                    enabled = isGlass,
                                    isDark = isDark,
                                    tintColor = chromeTint,
                                    blurRadius = 16.dp,
                                    refractionHeight = 10.dp,
                                    refractionAmount = 16.dp,
                                    highlightAlpha = if (isDark) 0.34f else 0.55f,
                                    includeShadow = false
                                )
                        ) {
                            TopAppBar(
                                title = {
                                    Text(
                                        text = stringResource(R.string.app_name),
                                        style = MaterialTheme.typography.headlineSmall
                                    )
                                },
                                colors = TopAppBarDefaults.topAppBarColors(
                                    containerColor = if (isGlass) {
                                        Color.Transparent
                                    } else {
                                        MaterialTheme.colorScheme.background
                                    },
                                    titleContentColor = MaterialTheme.colorScheme.onBackground
                                )
                            )
                        }
                    },
                    bottomBar = {
                        if (!useRail) {
                            if (isGlass) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .windowInsetsPadding(
                                            WindowInsets.navigationBars.union(WindowInsets.displayCutout)
                                        )
                                        .padding(horizontal = 12.dp, vertical = 8.dp)
                                ) {
                                    NavigationBar(
                                        containerColor = Color.Transparent,
                                        tonalElevation = 0.dp,
                                        windowInsets = WindowInsets(0, 0, 0, 0),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .forgeLiquidGlass(
                                                shape = navPillShape,
                                                backdrop = contentBackdrop,
                                                enabled = true,
                                                isDark = isDark,
                                                tintColor = chromeTint,
                                                blurRadius = 18.dp,
                                                refractionHeight = 14.dp,
                                                refractionAmount = 22.dp,
                                                includeShadow = true
                                            )
                                    ) {
                                        destinations.forEach { dest ->
                                            val selected = currentRoute == dest.route
                                            val label = stringResource(dest.labelRes)
                                            NavigationBarItem(
                                                selected = selected,
                                                onClick = { navigateTo(dest.route) },
                                                colors = NavigationBarItemDefaults.colors(
                                                    indicatorColor = MaterialTheme.colorScheme.primary.copy(
                                                        alpha = if (isDark) 0.24f else 0.20f
                                                    ),
                                                    selectedIconColor = MaterialTheme.colorScheme.primary,
                                                    selectedTextColor = MaterialTheme.colorScheme.primary,
                                                    unselectedIconColor = MaterialTheme.colorScheme.onSurface,
                                                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                                ),
                                                icon = {
                                                    Icon(
                                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                                        contentDescription = label
                                                    )
                                                },
                                                label = { Text(label) },
                                                modifier = Modifier.testTag(dest.testTag)
                                            )
                                        }
                                    }
                                }
                            } else {
                                NavigationBar(
                                    containerColor = MaterialTheme.colorScheme.surface
                                ) {
                                    destinations.forEach { dest ->
                                        val selected = currentRoute == dest.route
                                        val label = stringResource(dest.labelRes)
                                        NavigationBarItem(
                                            selected = selected,
                                            onClick = { navigateTo(dest.route) },
                                            icon = {
                                                Icon(
                                                    imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                                    contentDescription = label
                                                )
                                            },
                                            label = { Text(label) },
                                            modifier = Modifier.testTag(dest.testTag)
                                        )
                                    }
                                }
                            }
                        }
                    }
                ) { innerPadding ->
                    val contentLayerModifier = if (isGlass) {
                        Modifier
                            .fillMaxSize()
                            .layerBackdrop(contentBackdrop)
                    } else {
                        Modifier.fillMaxSize()
                    }
                    val railStartInset = if (useRail && isGlass) 92.dp else 0.dp
                    val passedPadding = if (isGlass) {
                        PaddingValues(
                            start = innerPadding.calculateStartPadding(layoutDirection) + railStartInset,
                            top = innerPadding.calculateTopPadding(),
                            end = innerPadding.calculateEndPadding(layoutDirection),
                            bottom = innerPadding.calculateBottomPadding()
                        )
                    } else {
                        PaddingValues(0.dp)
                    }

                    Box(modifier = contentLayerModifier) {
                        if (isGlass) {
                            ForgeGlassBackdrop(
                                modifier = Modifier
                                    .matchParentSize()
                                    .layerBackdrop(bgBackdrop)
                            )
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .let { base -> if (isGlass) base else base.padding(innerPadding) }
                        ) {
                            if (useRail && !isGlass) {
                                NavigationRail(
                                    containerColor = MaterialTheme.colorScheme.surface
                                ) {
                                    destinations.forEach { dest ->
                                        val selected = currentRoute == dest.route
                                        val label = stringResource(dest.labelRes)
                                        NavigationRailItem(
                                            selected = selected,
                                            onClick = { navigateTo(dest.route) },
                                            icon = {
                                                Icon(
                                                    imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                                    contentDescription = label
                                                )
                                            },
                                            label = { Text(label) },
                                            modifier = Modifier.testTag(dest.testTag)
                                        )
                                    }
                                }
                            }

                            CompositionLocalProvider(LocalScaffoldContentPadding provides passedPadding) {
                                NavHost(
                                    navController = navController,
                                    startDestination = ROUTE_FLASHER,
                                    modifier = Modifier.weight(1f).fillMaxSize()
                                ) {
                                    composable(ROUTE_FLASHER) {
                                        FlasherRoute(
                                            viewModel = viewModel,
                                            onOpenLinuxWizard = { openQueue ->
                                                wizardStartInQueueTab = openQueue
                                                showLinuxWizard = true
                                            }
                                        )
                                    }

                                    composable(ROUTE_GADGET) {
                                        GadgetRoute(
                                            viewModel = viewModel,
                                            onNavigateToFlasher = { navigateTo(ROUTE_FLASHER) }
                                        )
                                    }

                                    composable(ROUTE_ACCESS) {
                                        AccessRoute(viewModel = viewModel)
                                    }
                                }
                            }
                        }
                    }
                }

                // Floating liquid glass NavigationRail kept outside contentBackdrop (zero self-capture)
                if (useRail && isGlass) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .fillMaxHeight()
                            .windowInsetsPadding(WindowInsets.statusBars.union(WindowInsets.navigationBars))
                            .padding(start = 8.dp, top = 72.dp, bottom = 12.dp)
                    ) {
                        NavigationRail(
                            containerColor = Color.Transparent,
                            windowInsets = WindowInsets(0, 0, 0, 0),
                            modifier = Modifier
                                .fillMaxHeight()
                                .forgeLiquidGlass(
                                    shape = railShape,
                                    backdrop = contentBackdrop,
                                    enabled = true,
                                    isDark = isDark,
                                    tintColor = chromeTint,
                                    blurRadius = 18.dp,
                                    refractionHeight = 12.dp,
                                    refractionAmount = 20.dp,
                                    includeShadow = true
                                )
                        ) {
                            destinations.forEach { dest ->
                                val selected = currentRoute == dest.route
                                val label = stringResource(dest.labelRes)
                                NavigationRailItem(
                                    selected = selected,
                                    onClick = { navigateTo(dest.route) },
                                    colors = NavigationRailItemDefaults.colors(
                                        indicatorColor = MaterialTheme.colorScheme.primary.copy(
                                            alpha = if (isDark) 0.24f else 0.20f
                                        ),
                                        selectedIconColor = MaterialTheme.colorScheme.primary,
                                        selectedTextColor = MaterialTheme.colorScheme.primary,
                                        unselectedIconColor = MaterialTheme.colorScheme.onSurface,
                                        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                    ),
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                            contentDescription = label
                                        )
                                    },
                                    label = { Text(label) },
                                    modifier = Modifier.testTag(dest.testTag)
                                )
                            }
                        }
                    }
                }

                if (showLinuxWizard) {
                    OsHunterWizardRoute(
                        viewModel = viewModel,
                        initialOpenQueueTab = wizardStartInQueueTab,
                        onDismiss = {
                            showLinuxWizard = false
                            wizardStartInQueueTab = false
                        }
                    )
                }

                AppNotificationHost(viewModel = viewModel)
            }
        }
    }
}

@Composable
private fun FlasherRoute(
    viewModel: UsbForgeViewModel,
    onOpenLinuxWizard: (openQueueTab: Boolean) -> Unit
) {
    val isUsbHostSupported by viewModel.isUsbHostSupported.collectAsStateWithLifecycle()
    val usbDevices by viewModel.usbDevices.collectAsStateWithLifecycle()
    val selectedDeviceId by viewModel.selectedDeviceId.collectAsStateWithLifecycle()
    val selectedImage by viewModel.selectedImage.collectAsStateWithLifecycle()
    val selectedFlashMode by viewModel.selectedFlashMode.collectAsStateWithLifecycle()
    val flashOptions by viewModel.flashOptions.collectAsStateWithLifecycle()
    val userOverrodeEngine by viewModel.userOverrodeEngine.collectAsStateWithLifecycle()
    val isAnalyzingImage by viewModel.isAnalyzingImage.collectAsStateWithLifecycle()
    val imageChecksums by viewModel.imageChecksums.collectAsStateWithLifecycle()
    val checksumProgress by viewModel.checksumProgress.collectAsStateWithLifecycle()
    val downloadTasks by viewModel.downloadTasks.collectAsStateWithLifecycle()
    val flashProgress by viewModel.flashProgress.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val savedImages by viewModel.savedImages.collectAsStateWithLifecycle()

    FlasherScreen(
        isUsbHostSupported = isUsbHostSupported,
        devices = usbDevices,
        selectedDeviceId = selectedDeviceId,
        selectedImage = selectedImage,
        selectedFlashMode = selectedFlashMode,
        flashOptions = flashOptions,
        userOverrodeEngine = userOverrodeEngine,
        isAnalyzingImage = isAnalyzingImage,
        imageChecksums = imageChecksums,
        checksumProgress = checksumProgress,
        downloadTasks = downloadTasks,
        flashProgress = flashProgress,
        settings = settings,
        savedImages = savedImages,
        onRefreshUsb = viewModel::refreshUsbBus,
        onSelectDevice = viewModel::selectDevice,
        onRequestUsbPermission = viewModel::requestUsbPermission,
        onImagePicked = viewModel::onImagePicked,
        onLoadSavedImage = viewModel::loadSavedImage,
        onSelectFlashEngine = { engine -> viewModel.setFlashEngine(engine, isUserOverride = true) },
        onApplyRecommendedEngine = viewModel::applyRecommendedEngine,
        onSelectRufusBootSelection = viewModel::setRufusBootSelection,
        onSelectRufusImageOption = viewModel::setRufusImageOption,
        onUpdateFlashOptions = viewModel::updateFlashOptions,
        onComputeChecksums = viewModel::computeSelectedImageChecksums,
        onOpenLinuxWizard = onOpenLinuxWizard,
        onPauseDownloadTask = viewModel::pauseDownloadTask,
        onResumeDownloadTask = viewModel::resumeDownloadTask,
        onCancelDownloadTask = viewModel::cancelDownloadTask,
        onLoadCompletedDownload = viewModel::loadCompletedDownloadIntoFlasher,
        onStartFlash = viewModel::startFlash,
        onAbortFlash = viewModel::abortFlash,
        onResetFlashState = viewModel::resetFlashState
    )
}

@Composable
private fun GadgetRoute(
    viewModel: UsbForgeViewModel,
    onNavigateToFlasher: () -> Unit
) {
    val rootProbe by viewModel.rootProbe.collectAsStateWithLifecycle()
    val stagedImages by viewModel.stagedImages.collectAsStateWithLifecycle()
    val selectedGadgetPath by viewModel.selectedGadgetPath.collectAsStateWithLifecycle()
    val stagingProgress by viewModel.stagingProgress.collectAsStateWithLifecycle()
    val selectedIsoFolderUri by viewModel.selectedIsoFolderUri.collectAsStateWithLifecycle()
    val folderDisplayName by viewModel.folderDisplayName.collectAsStateWithLifecycle()
    val folderIsoItems by viewModel.folderIsoItems.collectAsStateWithLifecycle()
    val isScanningIsoFolder by viewModel.isScanningIsoFolder.collectAsStateWithLifecycle()
    val isoFolderError by viewModel.isoFolderError.collectAsStateWithLifecycle()
    val miniOsBuildResult by viewModel.miniOsBuildResult.collectAsStateWithLifecycle()
    val isBuildingMiniOs by viewModel.isBuildingMiniOs.collectAsStateWithLifecycle()
    val isProbingRoot by viewModel.isProbingRoot.collectAsStateWithLifecycle()
    val isCollectingLogs by viewModel.isCollectingLogs.collectAsStateWithLifecycle()

    GadgetDriveScreen(
        rootProbe = rootProbe,
        stagedImages = stagedImages,
        selectedGadgetPath = selectedGadgetPath,
        stagingProgress = stagingProgress,
        selectedIsoFolderUri = selectedIsoFolderUri,
        folderDisplayName = folderDisplayName,
        folderIsoItems = folderIsoItems,
        isScanningIsoFolder = isScanningIsoFolder,
        isoFolderError = isoFolderError,
        miniOsBuildResult = miniOsBuildResult,
        isBuildingMiniOs = isBuildingMiniOs,
        isProbingRoot = isProbingRoot,
        isCollectingLogs = isCollectingLogs,
        onProbeRoot = viewModel::probeRootEnvironment,
        onRequestRoot = viewModel::requestRootAccess,
        onQuickConnectBootDrive = { asCdrom ->
            viewModel.connectAsBootableDriveWithoutIso(asCdrom = asCdrom)
        },
        onSaveLogsToUri = viewModel::collectAndSaveLogsToUri,
        onPickIsoFolder = viewModel::onIsoFolderSelected,
        onRescanIsoFolder = viewModel::rescanIsoFolder,
        onClearIsoFolder = viewModel::clearIsoFolder,
        onBootFolderIso = viewModel::bootFolderIso,
        onBuildMiniOs = { viewModel.buildMiniOsImage() },
        onMountMiniOs = viewModel::mountMiniOsAsGadget,
        onFlashMiniOs = {
            viewModel.loadMiniOsInFlasher(onNavigateToFlasher)
        },
        onStageUri = viewModel::stageUriForGadget,
        onSelectPath = viewModel::selectGadgetImagePath,
        onMountDrive = viewModel::mountSelectedGadget,
        onUnmountRestore = viewModel::unmountGadgetAndRestore,
        onCreateBlankDisk = viewModel::createBlankVirtualDisk,
        onDeleteStaged = viewModel::deleteStagedImage
    )
}

@Composable
private fun AccessRoute(viewModel: UsbForgeViewModel) {
    val permissionMatrix by viewModel.permissionMatrix.collectAsStateWithLifecycle()
    val usbDevices by viewModel.usbDevices.collectAsStateWithLifecycle()
    val rootProbe by viewModel.rootProbe.collectAsStateWithLifecycle()
    val isProbingRoot by viewModel.isProbingRoot.collectAsStateWithLifecycle()
    val isCollectingLogs by viewModel.isCollectingLogs.collectAsStateWithLifecycle()
    val diagnosticsLogPreview by viewModel.diagnosticsLogPreview.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val flashHistory by viewModel.flashHistory.collectAsStateWithLifecycle()

    AccessAndLogsScreen(
        permissionMatrix = permissionMatrix,
        usbDevices = usbDevices,
        rootProbe = rootProbe,
        isProbingRoot = isProbingRoot,
        isCollectingLogs = isCollectingLogs,
        diagnosticsLogPreview = diagnosticsLogPreview,
        settings = settings,
        flashHistory = flashHistory,
        onRefreshPermissions = viewModel::refreshPermissionMatrix,
        onRequestRoot = viewModel::requestRootAccess,
        onSaveLogsToUri = viewModel::collectAndSaveLogsToUri,
        onPreviewLogs = viewModel::generateDiagnosticsPreview,
        onDismissLogPreview = viewModel::clearDiagnosticsPreview,
        onShareLogs = viewModel::shareDiagnosticsLogs,
        onRequestUsbPermission = viewModel::requestUsbPermission,
        onRevokeSafUri = viewModel::revokeSafPermission,
        onSetVerifyAfterFlash = viewModel::setVerifyAfterFlash,
        onSetAutoSyncCache = viewModel::setAutoSyncCache,
        onSetWriteBufferKb = viewModel::setWriteBufferKb,
        onSetSafeConfirmation = viewModel::setSafeConfirmationRequired,
        onSetThemeMode = viewModel::setThemeMode,
        onSetDynamicColor = viewModel::setUseDynamicColor,
        onSetGlassThemeEnabled = viewModel::setGlassThemeEnabled,
        onSetUiElementScale = viewModel::setUiElementScale,
        onSetFontScaleMultiplier = viewModel::setFontScaleMultiplier,
        onSetMarqueeSpeedDpPerSec = viewModel::setMarqueeSpeedDpPerSec,
        onSetDetailedPopupsEnabled = viewModel::setDetailedPopupsEnabled,
        onDeleteHistoryItem = viewModel::deleteHistoryItem,
        onClearHistory = viewModel::clearHistory
    )
}

@Composable
private fun OsHunterWizardRoute(
    viewModel: UsbForgeViewModel,
    initialOpenQueueTab: Boolean,
    onDismiss: () -> Unit
) {
    val wizardCriteria by viewModel.wizardCriteria.collectAsStateWithLifecycle()
    val wizardMatches by viewModel.wizardMatches.collectAsStateWithLifecycle()
    val osFamilyGroups by viewModel.osFamilyGroups.collectAsStateWithLifecycle()
    val mirrorSyncState by viewModel.mirrorSyncState.collectAsStateWithLifecycle()
    val downloadTasks by viewModel.downloadTasks.collectAsStateWithLifecycle()
    val downloadFolderUri by viewModel.downloadFolderUri.collectAsStateWithLifecycle()
    val downloadFolderDisplayName by viewModel.downloadFolderDisplayName.collectAsStateWithLifecycle()
    val downloadFolderWritable by viewModel.downloadFolderWritable.collectAsStateWithLifecycle()
    val selectedIsoFolderUri by viewModel.selectedIsoFolderUri.collectAsStateWithLifecycle()

    LinuxFinderWizardOverlay(
        criteria = wizardCriteria,
        matches = wizardMatches,
        familyGroups = osFamilyGroups,
        mirrorSyncState = mirrorSyncState,
        downloadTasks = downloadTasks,
        downloadFolderUri = downloadFolderUri,
        downloadFolderDisplayName = downloadFolderDisplayName,
        downloadFolderWritable = downloadFolderWritable,
        bootFolderUri = selectedIsoFolderUri,
        initialOpenQueueTab = initialOpenQueueTab,
        onSelectPreset = viewModel::selectWizardPreset,
        onUpdateCriteria = viewModel::updateWizardCriteria,
        onResetCriteria = viewModel::resetWizardCriteria,
        onRefreshMirrors = viewModel::refreshOsMirrors,
        onDownloadFolderSelected = viewModel::onDownloadFolderSelected,
        onUseBootFolder = { viewModel.useBootCatalogFolderForDownloads() },
        onQueueDistro = { entry, overrideUri ->
            viewModel.enqueueDistroDownload(entry, overrideUri)
        },
        onPauseTask = viewModel::pauseDownloadTask,
        onResumeTask = viewModel::resumeDownloadTask,
        onCancelTask = viewModel::cancelDownloadTask,
        onRemoveTask = viewModel::removeDownloadTask,
        onPauseAll = viewModel::pauseAllDownloads,
        onResumeAll = viewModel::resumeAllDownloads,
        onClearFinished = viewModel::clearFinishedDownloads,
        onLoadCompletedIntoFlasher = viewModel::loadCompletedDownloadIntoFlasher,
        onDismiss = onDismiss
    )
}

@Composable
private fun AppNotificationHost(viewModel: UsbForgeViewModel) {
    val notificationQueue = remember { mutableStateListOf<AppStatusNotification>() }
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val pendingShareIntent by viewModel.pendingShareIntent.collectAsStateWithLifecycle()
    val lastPermissionEvent by viewModel.lastPermissionEvent.collectAsStateWithLifecycle()
    val rootStatusEvent by viewModel.rootStatusEvent.collectAsStateWithLifecycle()
    val rootStatusMessage by viewModel.rootStatusMessage.collectAsStateWithLifecycle()
    val appStatusMessage by viewModel.appStatusMessage.collectAsStateWithLifecycle()
    val isoDownloadStatus by viewModel.isoDownloadStatus.collectAsStateWithLifecycle()
    val downloadCompletionNotice by viewModel.downloadCompletionNotice.collectAsStateWithLifecycle()
    val downloadFolderUri by viewModel.downloadFolderUri.collectAsStateWithLifecycle()
    val selectedIsoFolderUri by viewModel.selectedIsoFolderUri.collectAsStateWithLifecycle()
    val isoFolderError by viewModel.isoFolderError.collectAsStateWithLifecycle()
    val rootContext = LocalContext.current

    LaunchedEffect(pendingShareIntent) {
        val shareIntent = pendingShareIntent
        if (shareIntent != null) {
            runCatching {
                rootContext.startActivity(Intent.createChooser(shareIntent, "Share Diagnostics Log"))
            }
            viewModel.clearPendingShareIntent()
        }
    }

    LaunchedEffect(lastPermissionEvent, settings.detailedPopupsEnabled) {
        val msg = lastPermissionEvent
        if (msg != null) {
            notificationQueue.add(
                StatusNotificationFormatter.classifyUsbPermission(msg).toNotification(settings.detailedPopupsEnabled)
            )
            viewModel.clearPermissionEvent()
        }
    }

    LaunchedEffect(rootStatusEvent, rootStatusMessage, settings.detailedPopupsEnabled) {
        val ev = rootStatusEvent
        val msg = rootStatusMessage
        if (ev != null) {
            notificationQueue.add(ev.toNotification(settings.detailedPopupsEnabled))
            viewModel.clearRootStatusMessage()
        } else if (msg != null) {
            notificationQueue.add(
                StatusNotificationFormatter.classifyAppStatus(msg).toNotification(settings.detailedPopupsEnabled)
            )
            viewModel.clearRootStatusMessage()
        }
    }

    LaunchedEffect(appStatusMessage, settings.detailedPopupsEnabled) {
        val msg = appStatusMessage
        if (msg != null) {
            notificationQueue.add(
                StatusNotificationFormatter.classifyAppStatus(msg).toNotification(settings.detailedPopupsEnabled)
            )
            viewModel.clearAppStatusMessage()
        }
    }

    LaunchedEffect(isoDownloadStatus, settings.detailedPopupsEnabled) {
        val msg = isoDownloadStatus
        if (msg != null) {
            notificationQueue.add(
                StatusNotificationFormatter.classifyIsoStatus(msg).toNotification(settings.detailedPopupsEnabled)
            )
            viewModel.clearIsoDownloadStatus()
        }
    }

    LaunchedEffect(downloadCompletionNotice, settings.detailedPopupsEnabled) {
        val notice = downloadCompletionNotice
        if (notice != null) {
            notificationQueue.add(
                StatusNotificationFormatter.classifyDownloadNotice(notice).toNotification(settings.detailedPopupsEnabled)
            )
            if (notice.isSuccess && downloadFolderUri != null && downloadFolderUri == selectedIsoFolderUri) {
                viewModel.rescanIsoFolder()
            }
            viewModel.clearDownloadCompletionNotice()
        }
    }

    LaunchedEffect(isoFolderError, settings.detailedPopupsEnabled) {
        val err = isoFolderError
        if (err != null) {
            notificationQueue.add(
                StatusNotificationFormatter.classifyIsoStatus("Error: $err").copy(
                    title = "ISO / Mini-OS Error",
                    detailedMessage = err
                ).toNotification(settings.detailedPopupsEnabled)
            )
            viewModel.clearIsoFolderError()
        }
    }

    notificationQueue.firstOrNull()?.let { activeNotification ->
        StatusNotificationPopup(
            notification = activeNotification,
            onDismiss = {
                if (notificationQueue.isNotEmpty()) {
                    notificationQueue.removeAt(0)
                }
            }
        )
    }
}
