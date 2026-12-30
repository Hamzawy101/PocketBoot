package com.example.usb

import java.util.Locale

data class UsbEndpointInfo(
    val address: Int,
    val direction: String,
    val type: String,
    val maxPacketSize: Int
)

data class UsbInterfaceInfo(
    val id: Int,
    val interfaceClass: Int,
    val interfaceSubclass: Int,
    val interfaceProtocol: Int,
    val classLabel: String,
    val isMassStorageBot: Boolean,
    val endpoints: List<UsbEndpointInfo>
)

data class UsbDeviceInfo(
    val deviceId: Int,
    val deviceName: String,
    val productName: String,
    val manufacturerName: String,
    val serialNumber: String?,
    val vendorId: Int,
    val productId: Int,
    val deviceClass: Int,
    val deviceSubclass: Int,
    val deviceProtocol: Int,
    val usbVersion: String,
    val classLabel: String,
    val interfaces: List<UsbInterfaceInfo>,
    val hasPermission: Boolean,
    val isMassStorage: Boolean,
    val massStorageInterfaceId: Int?,
    val bulkInEndpointAddress: Int?,
    val bulkOutEndpointAddress: Int?
) {
    val vidPidHex: String
        get() = String.format(Locale.US, "%04X:%04X", vendorId, productId)
}

data class ScsiDriveInfo(
    val vendor: String,
    val product: String,
    val revision: String,
    val totalBlocks: Long,
    val blockSize: Int,
    val totalBytes: Long,
    val isReady: Boolean,
    val senseSummary: String
)

enum class FlashEngineKind(val label: String, val subtitle: String) {
    RUFUS(
        label = "Rufus Engine",
        subtitle = "Full control: Boot modes, MBR/GPT, BIOS fixes, Windows OOBE tweaks & persistence"
    ),
    BALENA_ETCHER(
        label = "balenaEtcher Engine",
        subtitle = "3-step safety pipeline: Streaming .gz/.xz/.zip decompression & byte-for-byte SHA-256 verify"
    )
}

enum class ImageArchiveContainer(val label: String) {
    NONE("Raw / Uncompressed"),
    GZIP("GZip (.gz)"),
    XZ("XZ (.xz)"),
    ZIP("ZIP Archive (.zip)"),
    FIXED_VHD("Microsoft Fixed VHD (.vhd)")
}

enum class ImageKind(val label: String) {
    LINUX_HYBRID_ISO("Linux Hybrid ISO (ISOHYBRID)"),
    WINDOWS_ISO("Windows Installation ISO"),
    RAW_DISK_IMG("Raw Bootable Disk Image (.img/.raw)"),
    COMPRESSED_DISK_IMG("Compressed OS Image (.gz/.xz/.zip)"),
    EL_TORITO_ISO("Standard Optical ISO9660/UDF"),
    UNKNOWN("Unrecognized Binary / Raw Image")
}

enum class FlashMode(val label: String, val subtitle: String) {
    RAW_DD(
        label = "Raw Block Flash (dd)",
        subtitle = "Sector-for-sector write. Ideal for Linux ISOHYBRID, Raspberry Pi, and compressed .img archives."
    ),
    WINDOWS_UEFI_FAT32(
        label = "ISO File Extraction",
        subtitle = "Formats GPT or MBR partition table and extracts ISO bootloader & OS payload files cleanly."
    ),
    NON_BOOTABLE_FORMAT(
        label = "Non-Bootable Format",
        subtitle = "Formats the USB drive cleanly (FAT32 or exFAT) without installing a bootloader."
    )
}

enum class RufusBootSelection(val label: String) {
    DISK_OR_ISO("Disk or ISO image"),
    NON_BOOTABLE("Non bootable")
}

enum class RufusImageOption(val label: String) {
    STANDARD_WINDOWS("Standard Windows installation"),
    WINDOWS_TO_GO("Windows To Go"),
    ISO_EXTRACT("ISO Image mode (Recommended for UEFI)"),
    DD_IMAGE("DD Image mode (Sector-for-sector)")
}

enum class RufusFileSystem(val label: String, val hint: String) {
    FAT32("FAT32", "Universal & UEFI (Large >32 GB supported)"),
    EXFAT("exFAT", "Supports files >4 GB")
}

enum class PartitionSchemeChoice(val label: String, val targetHint: String) {
    GPT("GPT", "UEFI (Non-CSM)"),
    MBR("MBR", "BIOS or UEFI-CSM")
}

enum class ClusterSizeChoice(val kb: Int, val label: String) {
    AUTO(0, "Default"),
    KB_4(4, "4 KB"),
    KB_8(8, "8 KB"),
    KB_16(16, "16 KB"),
    KB_32(32, "32 KB"),
    KB_64(64, "64 KB")
}

data class FlashOptions(
    val engineKind: FlashEngineKind = FlashEngineKind.RUFUS,
    val bootSelection: RufusBootSelection = RufusBootSelection.DISK_OR_ISO,
    val imageOption: RufusImageOption = RufusImageOption.ISO_EXTRACT,
    val partitionScheme: PartitionSchemeChoice = PartitionSchemeChoice.GPT,
    val fileSystem: RufusFileSystem = RufusFileSystem.FAT32,
    val clusterSize: ClusterSizeChoice = ClusterSizeChoice.AUTO,
    val volumeLabel: String = "USBFORGE",
    val quickFormat: Boolean = true,
    val badBlocksPasses: Int = 0,
    val addOldBiosFixes: Boolean = false,
    val rufusMbrBiosId: Boolean = false,
    val createExtendedLabelIcon: Boolean = false,
    val persistenceSizeMb: Int = 0,
    val verifyEtcherWrite: Boolean = true,
    val allowLargeDriveEtcher: Boolean = false,
    val windowsOptions: WindowsCustomOptions = WindowsCustomOptions()
)

data class ImageAnalysisResult(
    val uriString: String,
    val displayName: String,
    val sizeBytes: Long,
    val detectedKind: ImageKind,
    val osHint: String,
    val partitionHint: String,
    val bootable: Boolean,
    val hasLargeInstallWim: Boolean,
    val installWimSizeBytes: Long,
    val recommendedMode: FlashMode,
    val notes: List<String>,
    val archiveContainer: ImageArchiveContainer = ImageArchiveContainer.NONE,
    val innerEntryName: String? = null,
    val estimatedPayloadBytes: Long = sizeBytes,
    val recommendedEngine: FlashEngineKind = FlashEngineKind.RUFUS,
    val recommendationHeadline: String = "",
    val recommendationReasons: List<String> = emptyList(),
    val supportsIsoAndDdChoice: Boolean = false
)

sealed class FlashProgressState {
    data object Idle : FlashProgressState()
    data class Active(
        val phase: String,
        val detail: String,
        val progress: Float,
        val bytesProcessed: Long,
        val totalBytes: Long,
        val speedMbps: Double,
        val etaSeconds: Long,
        val targetDeviceName: String,
        val imageName: String,
        val stepIndex: Int = 1,
        val totalSteps: Int = 1
    ) : FlashProgressState()

    data class Completed(
        val imageName: String,
        val targetDeviceName: String,
        val bytesWritten: Long,
        val averageSpeedMbps: Double,
        val durationMs: Long,
        val verified: Boolean,
        val warnings: List<String> = emptyList()
    ) : FlashProgressState()

    data class Failed(
        val imageName: String,
        val targetDeviceName: String,
        val reason: String
    ) : FlashProgressState()

    data object Cancelled : FlashProgressState()
}

fun formatBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val units = arrayOf("B", "KB", "MB", "GB", "TB")
    var value = bytes.toDouble()
    var idx = 0
    while (value >= 1024.0 && idx < units.lastIndex) {
        value /= 1024.0
        idx++
    }
    return if (idx == 0) {
        "$bytes B"
    } else {
        String.format(Locale.US, "%.2f %s", value, units[idx])
    }
}
