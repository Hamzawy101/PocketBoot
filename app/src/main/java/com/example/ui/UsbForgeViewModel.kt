package com.example.ui

import android.Manifest
import android.app.Application
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.UsbForgeApplication
import com.example.boot.ElToritoIsoBuilder
import com.example.boot.FolderIsoItem
import com.example.boot.IsoLibraryScanner
import com.example.boot.MiniOsBuildResult
import com.example.boot.MiniOsImageBuilder
import com.example.data.local.AppSettings
import com.example.data.local.DownloadTaskEntity
import com.example.data.local.DownloadTaskStatus
import com.example.data.local.FlashHistoryEntity
import com.example.data.local.SavedImageEntity
import com.example.data.repository.DownloadCompletionNotice
import com.example.logs.DiagnosticsLogCollector
import com.example.permissions.PermissionMatrixState
import com.example.permissions.PersistedSafGrant
import com.example.root.GadgetMountRequest
import com.example.root.RootProbeResult
import com.example.root.StagedBootImage
import com.example.service.IsoDownloadService
import com.example.service.UsbFlashService
import com.example.usb.DistroCatalogEntry
import com.example.usb.DistroMatchResult
import com.example.usb.DownloadableIsoEntry
import com.example.usb.FlashEngineKind
import com.example.usb.FlashMode
import com.example.usb.FlashOptions
import com.example.usb.FlashProgressState
import com.example.usb.ImageAnalysisResult
import com.example.usb.ImageAnalyzer
import com.example.usb.ImageChecksums
import com.example.usb.ImageKind
import com.example.usb.IsoCatalogDownloader
import com.example.usb.IsoChecksumCalculator
import com.example.usb.IsoDownloadProgress
import com.example.usb.LinuxDistroCatalog
import com.example.usb.MirrorSyncState
import com.example.usb.OsFamilyGroup
import com.example.usb.PartitionSchemeChoice
import com.example.usb.PcHardwarePreset
import com.example.usb.RemoteMirrorSyncEngine
import com.example.usb.RufusBootSelection
import com.example.usb.RufusFileSystem
import com.example.usb.RufusImageOption
import com.example.usb.UsbDeviceInfo
import com.example.usb.WizardFilterCriteria
import com.example.usb.formatBytes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

class UsbForgeViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as UsbForgeApplication
    private val usbManager = app.usbDeviceManager
    private val flashEngine = app.flashEngine
    private val rootController = app.rootGadgetController
    private val historyRepo = app.historyRepository
    private val downloadQueueRepo = app.downloadQueueRepository
    private val settingsRepo = app.settingsRepository

    val isUsbHostSupported: StateFlow<Boolean> = usbManager.isUsbHostSupported
    val usbDevices: StateFlow<List<UsbDeviceInfo>> = usbManager.devices
    val lastPermissionEvent: StateFlow<String?> = usbManager.lastPermissionEvent
    val flashProgress: StateFlow<FlashProgressState> = flashEngine.progressState
    val rootProbe: StateFlow<RootProbeResult> = rootController.probeResult
    val stagedImages: StateFlow<List<StagedBootImage>> = rootController.stagedImages
    val rootStatusMessage: StateFlow<String?> = rootController.statusMessage
    val rootStatusEvent: StateFlow<StatusEvent?> = rootController.statusEvent

    val settings: StateFlow<AppSettings> = settingsRepo.settingsFlow.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        AppSettings()
    )

    val flashHistory: StateFlow<List<FlashHistoryEntity>> = historyRepo.flashHistory.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        emptyList()
    )

    val savedImages: StateFlow<List<SavedImageEntity>> = historyRepo.savedImages.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        emptyList()
    )

    val downloadTasks: StateFlow<List<DownloadTaskEntity>> = downloadQueueRepo.tasks.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        emptyList()
    )

    val downloadCompletionNotice: StateFlow<DownloadCompletionNotice?> = downloadQueueRepo.completionNotice

    private val _selectedDeviceId = MutableStateFlow<Int?>(null)
    val selectedDeviceId: StateFlow<Int?> = _selectedDeviceId.asStateFlow()

    private val _selectedImage = MutableStateFlow<ImageAnalysisResult?>(null)
    val selectedImage: StateFlow<ImageAnalysisResult?> = _selectedImage.asStateFlow()

    private val _selectedFlashMode = MutableStateFlow(FlashMode.RAW_DD)
    val selectedFlashMode: StateFlow<FlashMode> = _selectedFlashMode.asStateFlow()

    private val _flashOptions = MutableStateFlow(FlashOptions())
    val flashOptions: StateFlow<FlashOptions> = _flashOptions.asStateFlow()

    private val _userOverrodeEngine = MutableStateFlow(false)
    val userOverrodeEngine: StateFlow<Boolean> = _userOverrodeEngine.asStateFlow()

    private val _isAnalyzingImage = MutableStateFlow(false)
    val isAnalyzingImage: StateFlow<Boolean> = _isAnalyzingImage.asStateFlow()

    private val _imageChecksums = MutableStateFlow<ImageChecksums?>(null)
    val imageChecksums: StateFlow<ImageChecksums?> = _imageChecksums.asStateFlow()

    private val _checksumProgress = MutableStateFlow<Float?>(null)
    val checksumProgress: StateFlow<Float?> = _checksumProgress.asStateFlow()

    private val _isoDownloadProgress = MutableStateFlow<IsoDownloadProgress?>(null)
    val isoDownloadProgress: StateFlow<IsoDownloadProgress?> = _isoDownloadProgress.asStateFlow()

    private val _isoDownloadStatus = MutableStateFlow<String?>(null)
    val isoDownloadStatus: StateFlow<String?> = _isoDownloadStatus.asStateFlow()

    private val _wizardCriteria = MutableStateFlow(WizardFilterCriteria())
    val wizardCriteria: StateFlow<WizardFilterCriteria> = _wizardCriteria.asStateFlow()

    private val _syncedCatalogTick = MutableStateFlow(0)

    private val _mirrorSyncState = MutableStateFlow(MirrorSyncState())
    val mirrorSyncState: StateFlow<MirrorSyncState> = _mirrorSyncState.asStateFlow()

    val wizardMatches: StateFlow<List<DistroMatchResult>> = combine(
        _wizardCriteria,
        _syncedCatalogTick
    ) { criteria, _ ->
        LinuxDistroCatalog.evaluate(criteria)
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        LinuxDistroCatalog.evaluate(WizardFilterCriteria())
    )

    val osFamilyGroups: StateFlow<List<OsFamilyGroup>> = combine(
        _wizardCriteria,
        _syncedCatalogTick
    ) { criteria, _ ->
        LinuxDistroCatalog.groupByFamily(criteria)
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        LinuxDistroCatalog.groupByFamily(WizardFilterCriteria())
    )

    private val _downloadFolderUri = MutableStateFlow<String?>(null)
    val downloadFolderUri: StateFlow<String?> = _downloadFolderUri.asStateFlow()

    private val _downloadFolderDisplayName = MutableStateFlow<String?>(null)
    val downloadFolderDisplayName: StateFlow<String?> = _downloadFolderDisplayName.asStateFlow()

    private val _downloadFolderWritable = MutableStateFlow(false)
    val downloadFolderWritable: StateFlow<Boolean> = _downloadFolderWritable.asStateFlow()

    private val _permissionMatrix = MutableStateFlow(PermissionMatrixState())
    val permissionMatrix: StateFlow<PermissionMatrixState> = _permissionMatrix.asStateFlow()

    private val _stagingProgress = MutableStateFlow<Float?>(null)
    val stagingProgress: StateFlow<Float?> = _stagingProgress.asStateFlow()

    private val _selectedGadgetPath = MutableStateFlow<String?>(null)
    val selectedGadgetPath: StateFlow<String?> = _selectedGadgetPath.asStateFlow()

    // --- Phone ISO Folder & Mini-OS Boot Studio State ---
    private val _selectedIsoFolderUri = MutableStateFlow<String?>(null)
    val selectedIsoFolderUri: StateFlow<String?> = _selectedIsoFolderUri.asStateFlow()

    private val _folderDisplayName = MutableStateFlow<String?>(null)
    val folderDisplayName: StateFlow<String?> = _folderDisplayName.asStateFlow()

    private val _folderIsoItems = MutableStateFlow<List<FolderIsoItem>>(emptyList())
    val folderIsoItems: StateFlow<List<FolderIsoItem>> = _folderIsoItems.asStateFlow()

    private val _isScanningIsoFolder = MutableStateFlow(false)
    val isScanningIsoFolder: StateFlow<Boolean> = _isScanningIsoFolder.asStateFlow()

    private val _isoFolderError = MutableStateFlow<String?>(null)
    val isoFolderError: StateFlow<String?> = _isoFolderError.asStateFlow()

    private val _miniOsBuildResult = MutableStateFlow<MiniOsBuildResult?>(null)
    val miniOsBuildResult: StateFlow<MiniOsBuildResult?> = _miniOsBuildResult.asStateFlow()

    private val _isBuildingMiniOs = MutableStateFlow(false)
    val isBuildingMiniOs: StateFlow<Boolean> = _isBuildingMiniOs.asStateFlow()

    private val _isProbingRoot = MutableStateFlow(false)
    val isProbingRoot: StateFlow<Boolean> = _isProbingRoot.asStateFlow()

    private val _isCollectingLogs = MutableStateFlow(false)
    val isCollectingLogs: StateFlow<Boolean> = _isCollectingLogs.asStateFlow()

    private val _diagnosticsLogPreview = MutableStateFlow<String?>(null)
    val diagnosticsLogPreview: StateFlow<String?> = _diagnosticsLogPreview.asStateFlow()

    private val _appStatusMessage = MutableStateFlow<String?>(null)
    val appStatusMessage: StateFlow<String?> = _appStatusMessage.asStateFlow()

    private val _pendingShareIntent = MutableStateFlow<Intent?>(null)
    val pendingShareIntent: StateFlow<Intent?> = _pendingShareIntent.asStateFlow()

    init {
        usbManager.startMonitoring()
        refreshPermissionMatrix()
        probeRootEnvironment()
        viewModelScope.launch {
            downloadQueueRepo.recoverInterruptedTasks()
        }
        viewModelScope.launch(Dispatchers.IO) {
            val cached = RemoteMirrorSyncEngine.loadCachedOutcome(app.filesDir)
            if (cached != null && cached.discoveredEntries.isNotEmpty()) {
                LinuxDistroCatalog.updateSyncedEntries(cached.discoveredEntries)
                _syncedCatalogTick.value += 1
                _mirrorSyncState.value = MirrorSyncState(
                    isSyncing = false,
                    lastSyncedAtMs = cached.syncedAtMs,
                    syncedReposCount = cached.syncedReposCount,
                    totalReposCount = RemoteMirrorSyncEngine.REPO_COUNT,
                    discoveredEntriesCount = cached.discoveredEntries.size,
                    failedRepos = cached.failedRepos,
                    statusSummary = "Cached ${cached.discoveredEntries.size} mirror builds (${cached.syncedReposCount} repos)"
                )
            }
        }

        viewModelScope.launch {
            usbDevices.collect { devices ->
                val currentId = _selectedDeviceId.value
                if (currentId == null || devices.none { it.deviceId == currentId }) {
                    val preferred = devices.firstOrNull { it.isMassStorage } ?: devices.firstOrNull()
                    _selectedDeviceId.value = preferred?.deviceId
                }
            }
        }

        viewModelScope.launch {
            settingsRepo.settingsFlow.collect { appSettings ->
                val persistedFolder = appSettings.selectedIsoFolderUri
                if (persistedFolder != null && _selectedIsoFolderUri.value != persistedFolder) {
                    _selectedIsoFolderUri.value = persistedFolder
                    scanIsoFolderInternal(Uri.parse(persistedFolder))
                } else if (persistedFolder == null && _selectedIsoFolderUri.value != null) {
                    _selectedIsoFolderUri.value = null
                    _folderDisplayName.value = null
                    _folderIsoItems.value = emptyList()
                }

                val dlFolder = appSettings.downloadFolderUri
                _downloadFolderUri.value = dlFolder
                _downloadFolderDisplayName.value = dlFolder?.let {
                    IsoLibraryScanner.getFolderDisplayName(Uri.parse(it))
                }
                _downloadFolderWritable.value = dlFolder != null && hasPersistedWriteGrant(dlFolder)
            }
        }
    }

    override fun onCleared() {
        usbManager.stopMonitoring()
        super.onCleared()
    }

    fun refreshUsbBus() {
        usbManager.refreshDevices()
        refreshPermissionMatrix()
    }

    fun selectDevice(deviceId: Int) {
        if (_selectedDeviceId.value != deviceId) {
            _selectedDeviceId.value = deviceId
            _flashOptions.value = _flashOptions.value.copy(allowLargeDriveEtcher = false)
        }
    }

    fun requestUsbPermission(deviceId: Int) {
        usbManager.requestPermission(deviceId)
    }

    fun clearPermissionEvent() {
        usbManager.clearPermissionEvent()
    }

    fun refreshPermissionMatrix() {
        val resolver = app.contentResolver
        val safList = resolver.persistedUriPermissions.map { perm ->
            PersistedSafGrant(
                uri = perm.uri,
                uriLabel = perm.uri.lastPathSegment ?: perm.uri.toString(),
                isRead = perm.isReadPermission,
                isWrite = perm.isWritePermission,
                persistedTime = perm.persistedTime
            )
        }.sortedByDescending { it.persistedTime }

        val needsNotifPrompt = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
        val hasNotif = if (needsNotifPrompt) {
            ContextCompat.checkSelfPermission(
                app,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }

        _permissionMatrix.value = PermissionMatrixState(
            hasUsbHostFeature = isUsbHostSupported.value,
            hasNotificationPermission = hasNotif,
            requiresNotificationRuntimePrompt = needsNotifPrompt,
            safGrants = safList
        )
    }

    fun revokeSafPermission(uri: Uri) {
        runCatching {
            app.contentResolver.releasePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }
        runCatching {
            app.contentResolver.releasePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
        }
        refreshPermissionMatrix()
    }

    fun onImagePicked(uri: Uri) {
        viewModelScope.launch {
            _isAnalyzingImage.value = true
            _imageChecksums.value = null
            _checksumProgress.value = null
            runCatching {
                app.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            refreshPermissionMatrix()

            val analysis = withContext(Dispatchers.IO) {
                ImageAnalyzer.analyzeUri(app, uri)
            }
            _selectedImage.value = analysis
            _userOverrodeEngine.value = false
            _selectedFlashMode.value = analysis.recommendedMode

            val rawNameForLabel = analysis.innerEntryName ?: analysis.displayName
            val defaultLabel = rawNameForLabel
                .substringBeforeLast('.')
                .uppercase(Locale.US)
                .replace(Regex("[^A-Z0-9_-]"), "_")
                .take(11)
                .ifBlank { "USBFORGE" }

            val defaultImageOption = when {
                analysis.detectedKind == ImageKind.WINDOWS_ISO -> RufusImageOption.STANDARD_WINDOWS
                analysis.recommendedMode == FlashMode.WINDOWS_UEFI_FAT32 -> RufusImageOption.ISO_EXTRACT
                else -> RufusImageOption.DD_IMAGE
            }

            _flashOptions.value = _flashOptions.value.copy(
                engineKind = analysis.recommendedEngine,
                bootSelection = RufusBootSelection.DISK_OR_ISO,
                imageOption = defaultImageOption,
                fileSystem = RufusFileSystem.FAT32,
                volumeLabel = defaultLabel,
                persistenceSizeMb = 0,
                allowLargeDriveEtcher = false
            )

            historyRepo.saveAnalyzedImage(
                SavedImageEntity(
                    uri = analysis.uriString,
                    displayName = analysis.displayName,
                    sizeBytes = analysis.sizeBytes,
                    detectedKind = analysis.detectedKind.label,
                    osHint = analysis.osHint,
                    partitionHint = analysis.partitionHint,
                    bootable = analysis.bootable,
                    hasLargeWim = analysis.hasLargeInstallWim,
                    recommendedMode = analysis.recommendedMode.name
                )
            )
            _isAnalyzingImage.value = false
        }
    }

    fun loadSavedImage(saved: SavedImageEntity) {
        onImagePicked(Uri.parse(saved.uri))
    }

    fun setFlashEngine(engine: FlashEngineKind, isUserOverride: Boolean = true) {
        val currentImg = _selectedImage.value
        _userOverrodeEngine.value = isUserOverride && currentImg != null && engine != currentImg.recommendedEngine
        if (engine == FlashEngineKind.BALENA_ETCHER) {
            _selectedFlashMode.value = FlashMode.RAW_DD
            _flashOptions.value = _flashOptions.value.copy(engineKind = engine)
        } else {
            val restoredMode = when (_flashOptions.value.bootSelection) {
                RufusBootSelection.NON_BOOTABLE -> FlashMode.NON_BOOTABLE_FORMAT
                RufusBootSelection.DISK_OR_ISO -> currentImg?.recommendedMode ?: FlashMode.WINDOWS_UEFI_FAT32
            }
            _selectedFlashMode.value = restoredMode
            _flashOptions.value = _flashOptions.value.copy(engineKind = engine)
        }
    }

    fun applyRecommendedEngine() {
        val img = _selectedImage.value ?: return
        _userOverrodeEngine.value = false
        _selectedFlashMode.value = img.recommendedMode
        val opt = when {
            img.detectedKind == ImageKind.WINDOWS_ISO -> RufusImageOption.STANDARD_WINDOWS
            img.recommendedMode == FlashMode.WINDOWS_UEFI_FAT32 -> RufusImageOption.ISO_EXTRACT
            else -> RufusImageOption.DD_IMAGE
        }
        _flashOptions.value = _flashOptions.value.copy(
            engineKind = img.recommendedEngine,
            bootSelection = RufusBootSelection.DISK_OR_ISO,
            imageOption = opt
        )
    }

    fun setRufusBootSelection(selection: RufusBootSelection) {
        val img = _selectedImage.value
        when (selection) {
            RufusBootSelection.NON_BOOTABLE -> {
                _selectedFlashMode.value = FlashMode.NON_BOOTABLE_FORMAT
                _flashOptions.value = _flashOptions.value.copy(
                    engineKind = FlashEngineKind.RUFUS,
                    bootSelection = selection,
                    volumeLabel = _flashOptions.value.volumeLabel.ifBlank { "USBFORGE" }
                )
            }
            RufusBootSelection.DISK_OR_ISO -> {
                val nextMode = img?.recommendedMode ?: FlashMode.WINDOWS_UEFI_FAT32
                val nextImgOpt = when {
                    img?.detectedKind == ImageKind.WINDOWS_ISO -> RufusImageOption.STANDARD_WINDOWS
                    nextMode == FlashMode.WINDOWS_UEFI_FAT32 -> RufusImageOption.ISO_EXTRACT
                    else -> RufusImageOption.DD_IMAGE
                }
                _selectedFlashMode.value = nextMode
                _flashOptions.value = _flashOptions.value.copy(
                    engineKind = FlashEngineKind.RUFUS,
                    bootSelection = selection,
                    imageOption = nextImgOpt,
                    fileSystem = RufusFileSystem.FAT32
                )
            }
        }
    }

    fun setRufusImageOption(option: RufusImageOption) {
        val mode = when (option) {
            RufusImageOption.STANDARD_WINDOWS,
            RufusImageOption.WINDOWS_TO_GO,
            RufusImageOption.ISO_EXTRACT -> FlashMode.WINDOWS_UEFI_FAT32
            RufusImageOption.DD_IMAGE -> FlashMode.RAW_DD
        }
        _selectedFlashMode.value = mode
        _flashOptions.value = _flashOptions.value.copy(
            engineKind = FlashEngineKind.RUFUS,
            bootSelection = RufusBootSelection.DISK_OR_ISO,
            imageOption = option,
            fileSystem = RufusFileSystem.FAT32
        )
    }

    fun updateFlashOptions(options: FlashOptions) {
        _flashOptions.value = options
    }

    fun computeSelectedImageChecksums() {
        val img = _selectedImage.value ?: return
        if (_checksumProgress.value != null) return
        viewModelScope.launch {
            _checksumProgress.value = 0f
            val res = IsoChecksumCalculator.computeAll(
                context = app,
                uri = Uri.parse(img.uriString),
                totalBytesHint = img.sizeBytes
            ) { pct ->
                _checksumProgress.value = pct
            }
            _checksumProgress.value = null
            res.onSuccess { sums ->
                _imageChecksums.value = sums
            }.onFailure { err ->
                _isoDownloadStatus.value = err.message ?: "Checksum calculation failed"
            }
        }
    }

    fun cancelIsoDownload() {
        IsoCatalogDownloader.requestCancel()
    }

    fun clearIsoDownloadStatus() {
        _isoDownloadStatus.value = null
    }

    // --- Linux Distribution Finder Wizard & Multi-ISO Download Manager ---

    private fun hasPersistedWriteGrant(treeUriStr: String): Boolean {
        return app.contentResolver.persistedUriPermissions.any { perm ->
            perm.uri.toString() == treeUriStr && perm.isReadPermission && perm.isWritePermission
        }
    }

    fun selectWizardPreset(preset: PcHardwarePreset) {
        val currentQuery = _wizardCriteria.value.searchQuery
        _wizardCriteria.value = LinuxDistroCatalog.applyPreset(preset).copy(searchQuery = currentQuery)
    }

    fun updateWizardCriteria(transform: (WizardFilterCriteria) -> WizardFilterCriteria) {
        _wizardCriteria.value = transform(_wizardCriteria.value)
    }

    fun resetWizardCriteria() {
        _wizardCriteria.value = WizardFilterCriteria()
    }

    fun refreshOsMirrors() {
        if (_mirrorSyncState.value.isSyncing) return
        viewModelScope.launch {
            _mirrorSyncState.value = _mirrorSyncState.value.copy(
                isSyncing = true,
                statusSummary = "Syncing Linux & Android mirror feeds..."
            )
            val outcome = RemoteMirrorSyncEngine.syncAllMirrors(app.filesDir)
            if (outcome.discoveredEntries.isNotEmpty()) {
                LinuxDistroCatalog.updateSyncedEntries(outcome.discoveredEntries)
                _syncedCatalogTick.value += 1
            }
            val summary = if (outcome.syncedReposCount > 0) {
                "Synced ${outcome.discoveredEntries.size} builds from ${outcome.syncedReposCount}/${RemoteMirrorSyncEngine.REPO_COUNT} repos"
            } else {
                "Mirror sync failed offline; using built-in curated catalog"
            }
            _mirrorSyncState.value = MirrorSyncState(
                isSyncing = false,
                lastSyncedAtMs = outcome.syncedAtMs,
                syncedReposCount = outcome.syncedReposCount,
                totalReposCount = RemoteMirrorSyncEngine.REPO_COUNT,
                discoveredEntriesCount = outcome.discoveredEntries.size,
                failedRepos = outcome.failedRepos,
                statusSummary = summary
            )
            _appStatusMessage.value = summary
        }
    }

    fun onDownloadFolderSelected(uri: Uri) {
        viewModelScope.launch {
            runCatching {
                app.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            }
            refreshPermissionMatrix()
            val uriStr = uri.toString()
            settingsRepo.setDownloadFolderUri(uriStr)
            _downloadFolderUri.value = uriStr
            _downloadFolderDisplayName.value = IsoLibraryScanner.getFolderDisplayName(uri)
            _downloadFolderWritable.value = hasPersistedWriteGrant(uriStr)
        }
    }

    fun useBootCatalogFolderForDownloads(): Boolean {
        val bootUri = _selectedIsoFolderUri.value ?: return false
        if (!hasPersistedWriteGrant(bootUri)) return false
        viewModelScope.launch {
            settingsRepo.setDownloadFolderUri(bootUri)
            _downloadFolderUri.value = bootUri
            _downloadFolderDisplayName.value = IsoLibraryScanner.getFolderDisplayName(Uri.parse(bootUri))
            _downloadFolderWritable.value = true
        }
        return true
    }

    fun enqueueDistroDownload(entry: DistroCatalogEntry, overrideFolderUri: Uri? = null): Boolean {
        val targetUriStr = overrideFolderUri?.toString() ?: _downloadFolderUri.value
        if (targetUriStr.isNullOrBlank()) return false
        if (overrideFolderUri == null && !hasPersistedWriteGrant(targetUriStr)) return false

        viewModelScope.launch {
            downloadQueueRepo.enqueueDistro(entry, Uri.parse(targetUriStr))
            ContextCompat.startForegroundService(app, IsoDownloadService.createStartQueueIntent(app))
        }
        return true
    }

    fun pauseDownloadTask(taskId: String) {
        viewModelScope.launch {
            val task = downloadQueueRepo.getTask(taskId)
            if (task?.taskStatus == DownloadTaskStatus.DOWNLOADING) {
                app.startService(IsoDownloadService.createPauseTaskIntent(app, taskId))
            } else {
                downloadQueueRepo.markPaused(taskId)
            }
        }
    }

    fun resumeDownloadTask(taskId: String) {
        ContextCompat.startForegroundService(app, IsoDownloadService.createResumeTaskIntent(app, taskId))
    }

    fun cancelDownloadTask(taskId: String) {
        viewModelScope.launch {
            val task = downloadQueueRepo.getTask(taskId)
            if (task?.taskStatus == DownloadTaskStatus.DOWNLOADING ||
                task?.taskStatus == DownloadTaskStatus.VERIFYING ||
                task?.taskStatus == DownloadTaskStatus.EXPORTING
            ) {
                app.startService(IsoDownloadService.createCancelTaskIntent(app, taskId))
            } else {
                downloadQueueRepo.markCancelledAndRemoveStaging(taskId)
            }
        }
    }

    fun removeDownloadTask(taskId: String) {
        viewModelScope.launch {
            val task = downloadQueueRepo.getTask(taskId)
            if (task?.taskStatus?.isActiveOrPending == true) {
                cancelDownloadTask(taskId)
            }
            downloadQueueRepo.removeTask(taskId)
        }
    }

    fun pauseAllDownloads() {
        app.startService(IsoDownloadService.createPauseAllIntent(app))
    }

    fun resumeAllDownloads() {
        ContextCompat.startForegroundService(app, IsoDownloadService.createResumeAllIntent(app))
    }

    fun clearFinishedDownloads() {
        viewModelScope.launch {
            downloadQueueRepo.clearFinished()
        }
    }

    fun loadCompletedDownloadIntoFlasher(task: DownloadTaskEntity) {
        val uriStr = task.exportedFileUri ?: return
        onImagePicked(Uri.parse(uriStr))
    }

    fun clearDownloadCompletionNotice() {
        downloadQueueRepo.clearCompletionNotice()
    }

    fun startFlash(device: UsbDeviceInfo, image: ImageAnalysisResult?) {
        val opts = _flashOptions.value
        val mode = if (opts.engineKind == FlashEngineKind.BALENA_ETCHER) {
            FlashMode.RAW_DD
        } else {
            _selectedFlashMode.value
        }

        val targetImage = when {
            mode == FlashMode.NON_BOOTABLE_FORMAT -> ImageAnalysisResult(
                uriString = "internal://format",
                displayName = "${opts.volumeLabel.ifBlank { "USBFORGE" }} (${opts.fileSystem.label})",
                sizeBytes = 1024L * 1024L,
                detectedKind = ImageKind.RAW_DISK_IMG,
                osHint = "Non-Bootable Format",
                partitionHint = "${opts.partitionScheme.label} + ${opts.fileSystem.label}",
                bootable = false,
                hasLargeInstallWim = false,
                installWimSizeBytes = 0L,
                recommendedMode = FlashMode.NON_BOOTABLE_FORMAT,
                notes = emptyList()
            )
            image != null -> image
            else -> return
        }

        val intent = UsbFlashService.createStartIntent(app, device, targetImage, mode, opts)
        ContextCompat.startForegroundService(app, intent)
    }

    fun abortFlash() {
        flashEngine.requestCancel()
    }

    fun resetFlashState() {
        flashEngine.resetState()
    }

    // --- Rooted Phone USB Gadget Boot Drive & Diagnostics ---

    fun probeRootEnvironment() {
        if (_isProbingRoot.value) return
        viewModelScope.launch {
            _isProbingRoot.value = true
            rootController.probeEnvironment(allowInteractivePrompt = true)
            _isProbingRoot.value = false
        }
    }

    fun requestRootAccess() {
        if (_isProbingRoot.value) return
        viewModelScope.launch {
            _isProbingRoot.value = true
            rootController.requestRootAccess()
            _isProbingRoot.value = false
        }
    }

    fun connectAsBootableDriveWithoutIso(asCdrom: Boolean, readOnly: Boolean = true) {
        if (_isBuildingMiniOs.value || _isProbingRoot.value) return
        viewModelScope.launch {
            _isBuildingMiniOs.value = true
            _isoFolderError.value = null
            val folderLabel = _folderDisplayName.value ?: "Built-In Instant Boot Drive"
            val entries = _folderIsoItems.value
            val buildRes = runCatching {
                if (asCdrom) {
                    ElToritoIsoBuilder.buildTestCdromIso(app, folderLabel, entries)
                } else {
                    MiniOsImageBuilder.buildHybridImage(app, folderLabel, entries)
                }
            }
            _isBuildingMiniOs.value = false

            val built = buildRes.getOrElse { err ->
                _isoFolderError.value = err.message ?: "Failed to prepare instant bootable image"
                return@launch
            }
            _miniOsBuildResult.value = built
            rootController.refreshStagedImages()
            _selectedGadgetPath.value = built.imagePath

            _isProbingRoot.value = true
            rootController.mountImageAsBootableDrive(
                GadgetMountRequest(
                    backingFilePath = built.imagePath,
                    cdromMode = asCdrom,
                    readOnly = readOnly || asCdrom,
                    removable = true
                )
            )
            _isProbingRoot.value = false
        }
    }

    fun collectAndSaveLogsToUri(destUri: Uri) {
        if (_isCollectingLogs.value) return
        viewModelScope.launch {
            _isCollectingLogs.value = true
            val report = DiagnosticsLogCollector.collectFullReport(
                context = app,
                rootController = rootController,
                rootProbe = rootProbe.value,
                usbDevices = usbDevices.value,
                flashHistory = flashHistory.value
            )
            val res = DiagnosticsLogCollector.saveLogsToUri(app, destUri, report)
            _isCollectingLogs.value = false
            res.onSuccess { bytes ->
                _appStatusMessage.value = "Saved diagnostics log (${formatBytes(bytes)})"
            }.onFailure { err ->
                _appStatusMessage.value = err.message ?: "Failed to save diagnostics log"
            }
        }
    }

    fun generateDiagnosticsPreview() {
        if (_isCollectingLogs.value) return
        viewModelScope.launch {
            _isCollectingLogs.value = true
            val report = DiagnosticsLogCollector.collectFullReport(
                context = app,
                rootController = rootController,
                rootProbe = rootProbe.value,
                usbDevices = usbDevices.value,
                flashHistory = flashHistory.value
            )
            _isCollectingLogs.value = false
            _diagnosticsLogPreview.value = report
        }
    }

    fun clearDiagnosticsPreview() {
        _diagnosticsLogPreview.value = null
    }

    fun shareDiagnosticsLogs() {
        if (_isCollectingLogs.value) return
        viewModelScope.launch {
            _isCollectingLogs.value = true
            val report = DiagnosticsLogCollector.collectFullReport(
                context = app,
                rootController = rootController,
                rootProbe = rootProbe.value,
                usbDevices = usbDevices.value,
                flashHistory = flashHistory.value
            )
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    val cacheFile = File(app.cacheDir, "pocketboot_diagnostics.txt")
                    cacheFile.writeText(report, Charsets.UTF_8)
                    val uri = FileProvider.getUriForFile(app, "${app.packageName}.fileprovider", cacheFile)
                    Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_STREAM, uri)
                        putExtra(Intent.EXTRA_SUBJECT, "PocketBoot Diagnostics Log")
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                }
            }
            _isCollectingLogs.value = false
            res.onSuccess { intent ->
                _pendingShareIntent.value = intent
            }.onFailure { err ->
                _appStatusMessage.value = err.message ?: "Failed to prepare log share"
            }
        }
    }

    fun clearPendingShareIntent() {
        _pendingShareIntent.value = null
    }

    fun clearAppStatusMessage() {
        _appStatusMessage.value = null
    }

    fun stageUriForGadget(uri: Uri) {
        viewModelScope.launch {
            _stagingProgress.value = 0f
            val res = rootController.resolveOrStageUri(uri) { pct ->
                _stagingProgress.value = pct
            }
            _stagingProgress.value = null
            res.onSuccess { staged ->
                _selectedGadgetPath.value = staged.absolutePath
            }
        }
    }

    fun selectGadgetImagePath(path: String) {
        _selectedGadgetPath.value = path
    }

    fun mountSelectedGadget(cdromMode: Boolean, readOnly: Boolean) {
        val path = _selectedGadgetPath.value ?: return
        viewModelScope.launch {
            rootController.mountImageAsBootableDrive(
                GadgetMountRequest(
                    backingFilePath = path,
                    cdromMode = cdromMode,
                    readOnly = readOnly,
                    removable = true
                )
            )
        }
    }

    fun unmountGadgetAndRestore() {
        viewModelScope.launch {
            rootController.unmountAndRestoreUsb()
        }
    }

    fun createBlankVirtualDisk(name: String, sizeMb: Int) {
        viewModelScope.launch {
            val res = rootController.createBlankVirtualDisk(name, sizeMb)
            res.onSuccess { created ->
                _selectedGadgetPath.value = created.absolutePath
            }
        }
    }

    fun deleteStagedImage(path: String) {
        viewModelScope.launch {
            if (_selectedGadgetPath.value == path) {
                _selectedGadgetPath.value = null
            }
            rootController.deleteStagedImage(path)
        }
    }

    fun clearRootStatusMessage() {
        rootController.clearStatusMessage()
    }

    // --- Phone ISO Folder & Mini-OS Hybrid Boot Studio ---

    fun onIsoFolderSelected(uri: Uri) {
        viewModelScope.launch {
            runCatching {
                app.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            refreshPermissionMatrix()
            val uriStr = uri.toString()
            _selectedIsoFolderUri.value = uriStr
            settingsRepo.setSelectedIsoFolderUri(uriStr)
            scanIsoFolderInternal(uri)
        }
    }

    fun rescanIsoFolder() {
        val uriStr = _selectedIsoFolderUri.value ?: return
        viewModelScope.launch {
            scanIsoFolderInternal(Uri.parse(uriStr))
        }
    }

    fun clearIsoFolder() {
        viewModelScope.launch {
            settingsRepo.setSelectedIsoFolderUri(null)
            _selectedIsoFolderUri.value = null
            _folderDisplayName.value = null
            _folderIsoItems.value = emptyList()
            _isoFolderError.value = null
        }
    }

    private suspend fun scanIsoFolderInternal(treeUri: Uri) {
        _isScanningIsoFolder.value = true
        _isoFolderError.value = null
        _folderDisplayName.value = IsoLibraryScanner.getFolderDisplayName(treeUri)
        val res = withContext(Dispatchers.IO) {
            runCatching { IsoLibraryScanner.scanFolder(app, treeUri) }
        }
        _isScanningIsoFolder.value = false
        res.onSuccess { items ->
            _folderIsoItems.value = items
        }.onFailure { err ->
            _folderIsoItems.value = emptyList()
            _isoFolderError.value = err.message ?: "Unable to read ISO folder. Please re-select it."
        }
    }

    fun bootFolderIso(item: FolderIsoItem, cdromMode: Boolean, readOnly: Boolean) {
        viewModelScope.launch {
            _isoFolderError.value = null
            val resolvedPath = item.resolvedLocalPath?.takeIf { path ->
                val f = File(path)
                f.exists() && f.canRead()
            }
            val backingPath = if (resolvedPath != null) {
                resolvedPath
            } else {
                _stagingProgress.value = 0f
                val stageRes = rootController.resolveOrStageUri(Uri.parse(item.documentUriString)) { pct ->
                    _stagingProgress.value = pct
                }
                _stagingProgress.value = null
                val staged = stageRes.getOrElse { err ->
                    _isoFolderError.value = err.message ?: "Failed to stage ${item.displayName}"
                    return@launch
                }
                staged.absolutePath
            }

            _selectedGadgetPath.value = backingPath
            rootController.mountImageAsBootableDrive(
                GadgetMountRequest(
                    backingFilePath = backingPath,
                    cdromMode = cdromMode,
                    readOnly = readOnly || cdromMode,
                    removable = true
                )
            )
        }
    }

    fun buildMiniOsImage(onBuilt: ((MiniOsBuildResult) -> Unit)? = null) {
        if (_isBuildingMiniOs.value) return
        viewModelScope.launch {
            _isBuildingMiniOs.value = true
            _isoFolderError.value = null
            val folderLabel = _folderDisplayName.value ?: "No Phone ISO Folder Selected"
            val entries = _folderIsoItems.value
            val res = runCatching {
                MiniOsImageBuilder.buildHybridImage(app, folderLabel, entries)
            }
            _isBuildingMiniOs.value = false
            res.onSuccess { built ->
                _miniOsBuildResult.value = built
                rootController.refreshStagedImages()
                _selectedGadgetPath.value = built.imagePath
                onBuilt?.invoke(built)
            }.onFailure { err ->
                _isoFolderError.value = err.message ?: "Failed to build Mini-OS boot image"
            }
        }
    }

    fun mountMiniOsAsGadget(cdromMode: Boolean, readOnly: Boolean) {
        val current = _miniOsBuildResult.value
        if (current != null && File(current.imagePath).exists()) {
            viewModelScope.launch {
                _selectedGadgetPath.value = current.imagePath
                rootController.mountImageAsBootableDrive(
                    GadgetMountRequest(
                        backingFilePath = current.imagePath,
                        cdromMode = cdromMode,
                        readOnly = readOnly || cdromMode,
                        removable = true
                    )
                )
            }
        } else {
            buildMiniOsImage { built ->
                viewModelScope.launch {
                    rootController.mountImageAsBootableDrive(
                        GadgetMountRequest(
                            backingFilePath = built.imagePath,
                            cdromMode = cdromMode,
                            readOnly = readOnly || cdromMode,
                            removable = true
                        )
                    )
                }
            }
        }
    }

    fun loadMiniOsInFlasher(onNavigateToFlasher: () -> Unit) {
        val existing = _miniOsBuildResult.value
        if (existing != null && File(existing.imagePath).exists()) {
            onImagePicked(Uri.fromFile(File(existing.imagePath)))
            onNavigateToFlasher()
        } else {
            buildMiniOsImage { built ->
                onImagePicked(Uri.fromFile(File(built.imagePath)))
                onNavigateToFlasher()
            }
        }
    }

    fun clearIsoFolderError() {
        _isoFolderError.value = null
    }

    // --- Settings & History ---

    fun setVerifyAfterFlash(enabled: Boolean) {
        viewModelScope.launch { settingsRepo.setVerifyAfterFlash(enabled) }
    }

    fun setAutoSyncCache(enabled: Boolean) {
        viewModelScope.launch { settingsRepo.setAutoSyncCache(enabled) }
    }

    fun setWriteBufferKb(kb: Int) {
        viewModelScope.launch { settingsRepo.setWriteBufferKb(kb) }
    }

    fun setSafeConfirmationRequired(required: Boolean) {
        viewModelScope.launch { settingsRepo.setSafeConfirmationRequired(required) }
    }

    fun setUseDynamicColor(enabled: Boolean) {
        viewModelScope.launch { settingsRepo.setUseDynamicColor(enabled) }
    }

    fun setThemeMode(mode: String) {
        viewModelScope.launch { settingsRepo.setThemeMode(mode) }
    }

    fun setGlassThemeEnabled(enabled: Boolean) {
        viewModelScope.launch { settingsRepo.setGlassThemeEnabled(enabled) }
    }

    fun setUiElementScale(scale: Float) {
        viewModelScope.launch { settingsRepo.setUiElementScale(scale) }
    }

    fun setFontScaleMultiplier(scale: Float) {
        viewModelScope.launch { settingsRepo.setFontScaleMultiplier(scale) }
    }

    fun setMarqueeSpeedDpPerSec(dpPerSec: Int) {
        viewModelScope.launch { settingsRepo.setMarqueeSpeedDpPerSec(dpPerSec) }
    }

    fun setDetailedPopupsEnabled(enabled: Boolean) {
        viewModelScope.launch { settingsRepo.setDetailedPopupsEnabled(enabled) }
    }

    fun deleteHistoryItem(id: Long) {
        viewModelScope.launch { historyRepo.deleteHistoryItem(id) }
    }

    fun clearHistory() {
        viewModelScope.launch { historyRepo.clearHistory() }
    }
}
