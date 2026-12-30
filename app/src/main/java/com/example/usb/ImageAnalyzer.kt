package com.example.usb

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import org.tukaani.xz.XZInputStream
import java.io.InputStream
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.zip.GZIPInputStream
import java.util.zip.ZipInputStream
import kotlin.math.min

object ImageAnalyzer {

    data class SmartRecommendation(
        val recommendedEngine: FlashEngineKind,
        val recommendedMode: FlashMode,
        val headline: String,
        val reasons: List<String>
    )

    fun analyzeUri(context: Context, uri: Uri): ImageAnalysisResult {
        val resolver = context.contentResolver
        var displayName = if (uri.scheme == "file") {
            uri.lastPathSegment ?: "disk_image.img"
        } else {
            "disk_image.iso"
        }
        var sizeBytes = 0L

        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (nameIdx >= 0) displayName = cursor.getString(nameIdx) ?: displayName
                if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) sizeBytes = cursor.getLong(sizeIdx)
            }
        }

        val notes = mutableListOf<String>()
        var hasMbrBoot = false
        var hasGpt = false
        var hasIso9660 = false
        var hasUdf = false
        var volumeId = ""
        var isWindowsIso = false
        var hasLargeWim = false
        var installWimSize = 0L
        var archiveContainer = ImageArchiveContainer.NONE
        var innerEntryName: String? = null
        var estimatedPayloadBytes = sizeBytes

        resolver.openFileDescriptor(uri, "r")?.use { pfd ->
            if (sizeBytes <= 0L) {
                sizeBytes = pfd.statSize.coerceAtLeast(0L)
                estimatedPayloadBytes = sizeBytes
            }
            FileInputStream(pfd.fileDescriptor).use { fis ->
                val ch = fis.channel
                val headerSize = sizeBytes.coerceAtMost(65536L).toInt().coerceAtLeast(512)
                val headerBuf = ByteBuffer.allocate(headerSize)
                ch.position(0L)
                while (headerBuf.hasRemaining()) {
                    if (ch.read(headerBuf) < 0) break
                }
                val header = headerBuf.array()

                // Detect archive or VHD container first
                archiveContainer = detectContainer(header, displayName)
                if (archiveContainer == ImageArchiveContainer.NONE && sizeBytes >= 512L) {
                    // Check Microsoft Fixed VHD tail footer ("conectix")
                    val footerBuf = ByteBuffer.allocate(512)
                    ch.position(sizeBytes - 512L)
                    while (footerBuf.hasRemaining()) {
                        if (ch.read(footerBuf) < 0) break
                    }
                    val footer = footerBuf.array()
                    if (isFixedVhdFooter(footer)) {
                        archiveContainer = ImageArchiveContainer.FIXED_VHD
                        val bb = ByteBuffer.wrap(footer).order(ByteOrder.BIG_ENDIAN)
                        val diskSize = bb.getLong(48)
                        if (diskSize > 0L) estimatedPayloadBytes = diskSize
                        notes.add("Microsoft Fixed VHD container detected (${formatBytes(estimatedPayloadBytes)} virtual disk).")
                    }
                }

                // If GZIP / XZ / ZIP archive, peek first 64 KB of decompressed stream
                val effectiveHeader: ByteArray = when (archiveContainer) {
                    ImageArchiveContainer.GZIP -> {
                        // RFC 1952 ISIZE is only 32 bits (wraps modulo 4 GiB), so never trust it for size or fit checks.
                        estimatedPayloadBytes = -1L
                        val peeked = runCatching {
                            resolver.openInputStream(uri)?.use { raw ->
                                GZIPInputStream(raw).use { gz -> readUpTo(gz, 65536) }
                            }
                        }.getOrNull()
                        if (peeked != null && peeked.isNotEmpty()) {
                            notes.add("GZip compressed image stream ready for on-the-fly flashing (uncompressed size unknown; gzip ISIZE wraps at 4 GiB).")
                            peeked
                        } else header
                    }
                    ImageArchiveContainer.XZ -> {
                        estimatedPayloadBytes = -1L
                        val peeked = runCatching {
                            resolver.openInputStream(uri)?.use { raw ->
                                XZInputStream(raw).use { xz -> readUpTo(xz, 65536) }
                            }
                        }.getOrNull()
                        if (peeked != null && peeked.isNotEmpty()) {
                            notes.add("XZ compressed image stream ready for on-the-fly flashing.")
                            peeked
                        } else header
                    }
                    ImageArchiveContainer.ZIP -> {
                        val zipPeek = runCatching {
                            resolver.openInputStream(uri)?.use { raw ->
                                ZipInputStream(raw).use { zis ->
                                    var entry = zis.nextEntry
                                    while (entry != null && entry.isDirectory) {
                                        entry = zis.nextEntry
                                    }
                                    if (entry != null) {
                                        innerEntryName = entry.name.substringAfterLast('/')
                                        if (entry.size > 0L) estimatedPayloadBytes = entry.size
                                        val bytes = readUpTo(zis, 65536)
                                        Triple(innerEntryName, entry.size, bytes)
                                    } else null
                                }
                            }
                        }.getOrNull()
                        if (zipPeek != null) {
                            notes.add("ZIP archive entry '${zipPeek.first}'${if (zipPeek.second > 0) " (${formatBytes(zipPeek.second)})" else ""} ready to stream.")
                            zipPeek.third
                        } else header
                    }
                    ImageArchiveContainer.FIXED_VHD,
                    ImageArchiveContainer.NONE -> header
                }

                if (effectiveHeader.size >= 512 &&
                    (effectiveHeader[510].toInt() and 0xFF) == 0x55 &&
                    (effectiveHeader[511].toInt() and 0xFF) == 0xAA
                ) {
                    hasMbrBoot = true
                }
                if (effectiveHeader.size >= 520 &&
                    String(effectiveHeader, 512, 8, Charsets.US_ASCII) == "EFI PART"
                ) {
                    hasGpt = true
                }

                if (effectiveHeader.size >= 0x8006 &&
                    effectiveHeader[0x8001] == 'C'.code.toByte() &&
                    effectiveHeader[0x8002] == 'D'.code.toByte() &&
                    effectiveHeader[0x8003] == '0'.code.toByte() &&
                    effectiveHeader[0x8004] == '0'.code.toByte() &&
                    effectiveHeader[0x8005] == '1'.code.toByte()
                ) {
                    hasIso9660 = true
                    volumeId = String(effectiveHeader, 0x8028, 32, Charsets.US_ASCII).trim()
                }

                if (archiveContainer == ImageArchiveContainer.NONE) {
                    val reader = OpticalReaderFactory.openBestReader(ch)
                    if (reader != null) {
                        hasUdf = reader is UdfReader
                        if (reader.volumeId.isNotBlank()) volumeId = reader.volumeId
                        val entries = reader.listAllEntries(maxEntries = 10_000)
                        val lowerPaths = entries.associateBy { it.fullPath.lowercase(Locale.US) }

                        val winBootMgr = lowerPaths.containsKey("bootmgr") || lowerPaths.containsKey("bootmgr.efi")
                        val wimEntry = lowerPaths["sources/install.wim"] ?: lowerPaths["sources/install.esd"]
                        val efiBoot = lowerPaths.containsKey("efi/boot/bootx64.efi") || lowerPaths.containsKey("efi/boot/bootaa64.efi")

                        if (winBootMgr || wimEntry != null || volumeId.contains("WIN", ignoreCase = true) ||
                            volumeId.contains("CCCOMA", ignoreCase = true) || volumeId.contains("ESD-ISO", ignoreCase = true)
                        ) {
                            isWindowsIso = true
                            if (wimEntry != null) {
                                installWimSize = wimEntry.sizeBytes
                                if (installWimSize > WimSplitter.FAT32_MAX_FILE_BYTES) {
                                    hasLargeWim = true
                                    notes.add(
                                        "Detected ${wimEntry.name} (${formatBytes(installWimSize)}) in ${reader.formatName} — will automatically split into install.swm parts for UEFI FAT32."
                                    )
                                } else {
                                    notes.add("Detected ${wimEntry.name} (${formatBytes(installWimSize)}) in ${reader.formatName} compatible with UEFI FAT32.")
                                }
                            }
                            if (efiBoot) {
                                notes.add("Contains UEFI bootloader (EFI/BOOT) for GPT FAT32 booting.")
                            }
                        } else if (hasMbrBoot || hasGpt) {
                            notes.add("Hybrid MBR/GPT + ${reader.formatName} layout detected — supports both Rufus ISO/DD modes and balenaEtcher.")
                        } else {
                            notes.add("Standard optical ${reader.formatName} layout without hybrid MBR boot sector.")
                        }
                    }
                }
            }
        }

        val hasOpticalFs = hasIso9660 || hasUdf
        val effectiveName = innerEntryName ?: displayName
        val lowerName = effectiveName.lowercase(Locale.US)
        val detectedKind = when {
            archiveContainer == ImageArchiveContainer.GZIP ||
                archiveContainer == ImageArchiveContainer.XZ ||
                archiveContainer == ImageArchiveContainer.ZIP -> ImageKind.COMPRESSED_DISK_IMG
            isWindowsIso -> ImageKind.WINDOWS_ISO
            hasOpticalFs && (hasMbrBoot || hasGpt) -> ImageKind.LINUX_HYBRID_ISO
            hasOpticalFs -> ImageKind.EL_TORITO_ISO
            (hasMbrBoot || hasGpt) && !lowerName.endsWith(".iso") -> ImageKind.RAW_DISK_IMG
            lowerName.endsWith(".img") || lowerName.endsWith(".raw") || lowerName.endsWith(".vhd") -> ImageKind.RAW_DISK_IMG
            else -> ImageKind.UNKNOWN
        }

        val osHint = when {
            isWindowsIso -> detectWindowsVersion(volumeId, effectiveName)
            hasOpticalFs -> detectLinuxDistro(volumeId, effectiveName)
            detectedKind == ImageKind.COMPRESSED_DISK_IMG -> "Compressed Disk / OS Image (${archiveContainer.label})"
            detectedKind == ImageKind.RAW_DISK_IMG -> "ARM / Embedded / Raw Disk Image"
            else -> "Binary Disk Image"
        }

        val partitionHint = buildString {
            if (archiveContainer != ImageArchiveContainer.NONE) append("${archiveContainer.label} • ")
            if (hasGpt) append("GPT ")
            if (hasMbrBoot) append("MBR ")
            if (hasUdf) append("UDF ")
            if (hasIso9660) append("ISO9660")
            if (isEmpty()) append("Raw / Unpartitioned")
        }.trim()

        val rec = recommendEngine(
            detectedKind = detectedKind,
            archiveContainer = archiveContainer,
            hasMbrBoot = hasMbrBoot,
            hasGpt = hasGpt,
            hasLargeWim = hasLargeWim,
            sizeBytes = sizeBytes,
            estimatedPayloadBytes = estimatedPayloadBytes
        )

        return ImageAnalysisResult(
            uriString = uri.toString(),
            displayName = displayName,
            sizeBytes = sizeBytes,
            detectedKind = detectedKind,
            osHint = osHint,
            partitionHint = partitionHint,
            bootable = hasMbrBoot || hasGpt || isWindowsIso || archiveContainer != ImageArchiveContainer.NONE,
            hasLargeInstallWim = hasLargeWim,
            installWimSizeBytes = installWimSize,
            recommendedMode = rec.recommendedMode,
            notes = notes,
            archiveContainer = archiveContainer,
            innerEntryName = innerEntryName,
            estimatedPayloadBytes = estimatedPayloadBytes,
            recommendedEngine = rec.recommendedEngine,
            recommendationHeadline = rec.headline,
            recommendationReasons = rec.reasons,
            supportsIsoAndDdChoice = detectedKind == ImageKind.LINUX_HYBRID_ISO || detectedKind == ImageKind.EL_TORITO_ISO
        )
    }

    fun recommendEngine(
        detectedKind: ImageKind,
        archiveContainer: ImageArchiveContainer,
        hasMbrBoot: Boolean,
        hasGpt: Boolean,
        hasLargeWim: Boolean,
        sizeBytes: Long,
        estimatedPayloadBytes: Long
    ): SmartRecommendation {
        return when {
            archiveContainer == ImageArchiveContainer.GZIP ||
                archiveContainer == ImageArchiveContainer.XZ ||
                archiveContainer == ImageArchiveContainer.ZIP ||
                archiveContainer == ImageArchiveContainer.FIXED_VHD -> {
                SmartRecommendation(
                    recommendedEngine = FlashEngineKind.BALENA_ETCHER,
                    recommendedMode = FlashMode.RAW_DD,
                    headline = "balenaEtcher Engine suggested for ${archiveContainer.label}",
                    reasons = listOf(
                        "On-the-fly streaming decompression writes directly to USB without filling phone storage.",
                        "Preserves pre-built partition tables inside raw/embedded OS images.",
                        "Runs automatic full byte-for-byte & SHA-256 read-back verification after flashing."
                    )
                )
            }

            detectedKind == ImageKind.WINDOWS_ISO -> {
                val reasons = mutableListOf(
                    "Windows ISO installer requires extracted UEFI/BIOS boot files rather than raw ISO9660 sector copy.",
                    "Rufus configures GPT (UEFI) or MBR (Legacy BIOS-CSM), cluster size, and Windows User Experience bypasses (autounattend.xml)."
                )
                if (hasLargeWim) {
                    reasons.add("Warning: install.wim exceeds FAT32's 4 GiB per-file limit; review Rufus format options before flashing.")
                }
                SmartRecommendation(
                    recommendedEngine = FlashEngineKind.RUFUS,
                    recommendedMode = FlashMode.WINDOWS_UEFI_FAT32,
                    headline = "Rufus Engine suggested for Windows ISO",
                    reasons = reasons
                )
            }

            detectedKind == ImageKind.RAW_DISK_IMG -> {
                SmartRecommendation(
                    recommendedEngine = FlashEngineKind.BALENA_ETCHER,
                    recommendedMode = FlashMode.RAW_DD,
                    headline = "balenaEtcher Engine suggested for raw disk image",
                    reasons = listOf(
                        "Raw .img/.raw images already contain complete partition tables and bootloaders.",
                        "balenaEtcher performs a safe sector write plus mandatory read-back verification to detect bad or counterfeit flash cells."
                    )
                )
            }

            detectedKind == ImageKind.LINUX_HYBRID_ISO -> {
                SmartRecommendation(
                    recommendedEngine = FlashEngineKind.RUFUS,
                    recommendedMode = FlashMode.RAW_DD,
                    headline = "Rufus Engine suggested for Linux Hybrid ISO",
                    reasons = listOf(
                        "ISOHYBRID layout detected (${if (hasGpt) "GPT + " else ""}${if (hasMbrBoot) "MBR + " else ""}ISO9660).",
                        "Rufus lets you switch between DD Raw Image mode (with optional ext2 casper-rw persistence) and ISO File-Extraction mode for older BIOS PCs.",
                        "balenaEtcher is also safe here if you want streamlined DD flashing with automatic SHA-256 verification."
                    )
                )
            }

            detectedKind == ImageKind.EL_TORITO_ISO -> {
                SmartRecommendation(
                    recommendedEngine = FlashEngineKind.RUFUS,
                    recommendedMode = FlashMode.WINDOWS_UEFI_FAT32,
                    headline = "Rufus Engine suggested for Optical ISO9660",
                    reasons = listOf(
                        "Standard optical ISO9660 lacks an MBR/GPT disk boot sector, so raw DD may fail to boot on USB.",
                        "Rufus ISO extraction writes a real MBR/GPT + FAT32 partition table so UEFI/BIOS firmware detects the stick."
                    )
                )
            }

            else -> {
                val payloadDesc = if (estimatedPayloadBytes > 0L) formatBytes(estimatedPayloadBytes) else formatBytes(sizeBytes)
                SmartRecommendation(
                    recommendedEngine = FlashEngineKind.BALENA_ETCHER,
                    recommendedMode = FlashMode.RAW_DD,
                    headline = "balenaEtcher Engine suggested for raw binary ($payloadDesc)",
                    reasons = listOf(
                        "No Windows installer or ISO9660 catalog was detected at standard offsets.",
                        "Raw sector flashing with byte-exact verification ensures exact bit-for-bit reproduction."
                    )
                )
            }
        }
    }

    fun detectContainer(header: ByteArray, fileName: String): ImageArchiveContainer {
        val lower = fileName.lowercase(Locale.US)
        if (header.size >= 2 && (header[0].toInt() and 0xFF) == 0x1F && (header[1].toInt() and 0xFF) == 0x8B) {
            return ImageArchiveContainer.GZIP
        }
        if (header.size >= 6 &&
            (header[0].toInt() and 0xFF) == 0xFD &&
            header[1] == 0x37.toByte() &&
            header[2] == 0x7A.toByte() &&
            header[3] == 0x58.toByte() &&
            header[4] == 0x5A.toByte() &&
            header[5] == 0x00.toByte()
        ) {
            return ImageArchiveContainer.XZ
        }
        if (header.size >= 4 &&
            header[0] == 0x50.toByte() &&
            header[1] == 0x4B.toByte() &&
            (header[2] == 0x03.toByte() || header[2] == 0x05.toByte())
        ) {
            return ImageArchiveContainer.ZIP
        }
        return when {
            lower.endsWith(".gz") -> ImageArchiveContainer.GZIP
            lower.endsWith(".xz") -> ImageArchiveContainer.XZ
            lower.endsWith(".zip") -> ImageArchiveContainer.ZIP
            else -> ImageArchiveContainer.NONE
        }
    }

    fun isFixedVhdFooter(footer: ByteArray): Boolean {
        if (footer.size < 512) return false
        val cookie = String(footer, 0, 8, Charsets.US_ASCII)
        if (cookie != "conectix") return false
        val diskType = ByteBuffer.wrap(footer).order(ByteOrder.BIG_ENDIAN).getInt(60)
        return diskType == 2
    }

    private fun readUpTo(stream: InputStream, maxBytes: Int): ByteArray {
        val out = ByteArray(maxBytes)
        var total = 0
        while (total < maxBytes) {
            val read = stream.read(out, total, min(8192, maxBytes - total))
            if (read <= 0) break
            total += read
        }
        return if (total == out.size) out else out.copyOf(total)
    }

    private fun detectWindowsVersion(volId: String, name: String): String {
        val combined = "$volId $name".uppercase(Locale.US)
        return when {
            combined.contains("11") || combined.contains("24H2") || combined.contains("23H2") -> "Microsoft Windows 11 Installer"
            combined.contains("10") || combined.contains("22H2") -> "Microsoft Windows 10 Installer"
            combined.contains("SERVER") -> "Windows Server Installer"
            else -> "Microsoft Windows ISO (${volId.ifBlank { "UDF/ISO9660" }})"
        }
    }

    private fun detectLinuxDistro(volId: String, name: String): String {
        val combined = "$volId $name".uppercase(Locale.US)
        return when {
            combined.contains("UBUNTU") -> "Ubuntu Linux"
            combined.contains("FEDORA") -> "Fedora Linux"
            combined.contains("ARCH") -> "Arch Linux"
            combined.contains("DEBIAN") -> "Debian GNU/Linux"
            combined.contains("KALI") -> "Kali Linux"
            combined.contains("MINT") -> "Linux Mint"
            combined.contains("MANJARO") -> "Manjaro Linux"
            combined.contains("NIXOS") -> "NixOS"
            combined.contains("PROXMOX") -> "Proxmox VE"
            combined.contains("VENTOY") -> "Ventoy Multiboot"
            volId.isNotBlank() -> "Linux / Live Media ($volId)"
            else -> "Linux / Unix Bootable ISO"
        }
    }
}
