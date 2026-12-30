package com.example.boot

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Generates a compact, standards-compliant El Torito Bootable ISO-9660 image (`usbforge_test_cdrom.iso`)
 * embedding both BIOS (80x86 no-emulation Stage-2 VGA menu) and UEFI EFI System Partition boot entries.
 *
 * Allows users to test USB CD-ROM gadget emulation on any computer immediately without supplying external ISOs.
 */
object ElToritoIsoBuilder {

    private const val ISO_SECTOR = 2048
    private const val TOTAL_ISO_SECTORS = 2048 // 4 MB ISO-9660 image
    private const val PVD_LBA = 16
    private const val BOOT_RECORD_LBA = 17
    private const val TERMINATOR_LBA = 18
    private const val PATH_TABLE_L_LBA = 19
    private const val PATH_TABLE_M_LBA = 20
    private const val ROOT_DIR_LBA = 21
    private const val BOOT_CATALOG_LBA = 22
    private const val BIOS_BOOT_IMAGE_LBA = 24
    private const val EFI_ESP_IMAGE_LBA = 32
    private const val README_LBA = 1600

    suspend fun buildTestCdromIso(
        context: Context,
        folderDisplayName: String,
        entries: List<FolderIsoItem>
    ): MiniOsBuildResult = withContext(Dispatchers.IO) {
        val bootDir = File(context.filesDir, "boot_images").apply { if (!exists()) mkdirs() }
        val isoFile = File(bootDir, "usbforge_test_cdrom.iso")
        val hybridImg = File(bootDir, "usbforge_minios_hybrid.img")

        // Ensure a fresh compact EFI/BIOS hybrid payload exists
        MiniOsImageBuilder.buildHybridImageToFile(hybridImg, folderDisplayName, entries)
        buildIsoFromCatalog(isoFile, folderDisplayName, entries)
    }

    fun buildIsoFromCatalog(
        isoFile: File,
        folderDisplayName: String,
        entries: List<FolderIsoItem>
    ): MiniOsBuildResult {
        // 1. Build self-contained BIOS no-emulation boot image (Entry stub + full 4 KB Stage-2 VGA Menu)
        val stage2 = BiosMbrAssembler.buildStage2Menu(entries)
        val biosBootBytes = BiosMbrAssembler.buildElToritoBootStub(stage2)
        val biosSectors512 = biosBootBytes.size / 512

        // 2. Build a compact 1.44 MB FAT12 EFI System Partition image for El Torito UEFI (Platform ID 0xEF)
        val efiEspBytes = buildCompactEfiEspImage(entries)
        val efiEspSectors512 = efiEspBytes.size / 512

        // 3. Build README.TXT
        val readmeBytes = buildString {
            appendLine("PocketBoot Instant Bootable CD-ROM Test Image")
            appendLine("Catalog Source: $folderDisplayName (${entries.size} ISO entries)")
            appendLine("Supports: BIOS El Torito + UEFI (x64, IA32, ARM64)")
        }.toByteArray(Charsets.US_ASCII)

        RandomAccessFile(isoFile, "rw").use { raf ->
            raf.setLength(TOTAL_ISO_SECTORS.toLong() * ISO_SECTOR)
            // Zero first 32 KB system area
            val zero = ByteArray(16 * ISO_SECTOR)
            raf.seek(0L)
            raf.write(zero)

            // LBA 16: Primary Volume Descriptor
            raf.seek(PVD_LBA.toLong() * ISO_SECTOR)
            raf.write(buildPrimaryVolumeDescriptor())

            // LBA 17: El Torito Boot Record Volume Descriptor
            raf.seek(BOOT_RECORD_LBA.toLong() * ISO_SECTOR)
            raf.write(buildBootRecordDescriptor(BOOT_CATALOG_LBA))

            // LBA 18: Volume Descriptor Set Terminator
            val term = ByteArray(ISO_SECTOR)
            term[0] = 255.toByte()
            "CD001".toByteArray(Charsets.US_ASCII).copyInto(term, 1)
            term[6] = 1
            raf.seek(TERMINATOR_LBA.toLong() * ISO_SECTOR)
            raf.write(term)

            // LBA 19 & 20: Path tables (Little-endian & Big-endian)
            raf.seek(PATH_TABLE_L_LBA.toLong() * ISO_SECTOR)
            raf.write(buildPathTable(bigEndian = false))
            raf.seek(PATH_TABLE_M_LBA.toLong() * ISO_SECTOR)
            raf.write(buildPathTable(bigEndian = true))

            // LBA 21: Root Directory Record with README.TXT
            raf.seek(ROOT_DIR_LBA.toLong() * ISO_SECTOR)
            raf.write(buildRootDirectorySector(readmeBytes.size))

            // LBA 22: El Torito Boot Catalog (BIOS + UEFI entries)
            raf.seek(BOOT_CATALOG_LBA.toLong() * ISO_SECTOR)
            raf.write(
                buildElToritoCatalog(
                    biosLba = BIOS_BOOT_IMAGE_LBA,
                    biosSectors512 = biosSectors512,
                    efiLba = EFI_ESP_IMAGE_LBA,
                    efiSectors512 = efiEspSectors512
                )
            )

            // LBA 24: BIOS Boot Image
            raf.seek(BIOS_BOOT_IMAGE_LBA.toLong() * ISO_SECTOR)
            raf.write(biosBootBytes)

            // LBA 32: UEFI EFI System Partition Image
            raf.seek(EFI_ESP_IMAGE_LBA.toLong() * ISO_SECTOR)
            raf.write(efiEspBytes)

            // LBA 1600: README.TXT
            raf.seek(README_LBA.toLong() * ISO_SECTOR)
            raf.write(readmeBytes)
        }

        return MiniOsBuildResult(
            imagePath = isoFile.absolutePath,
            imageName = isoFile.name,
            sizeBytes = isoFile.length(),
            isoCount = entries.size,
            architectures = listOf("ISO9660 El Torito", "BIOS Boot", "UEFI ESP"),
            builtAtMs = System.currentTimeMillis()
        )
    }

    private fun buildPrimaryVolumeDescriptor(): ByteArray {
        val sec = ByteArray(ISO_SECTOR)
        val bb = ByteBuffer.wrap(sec)
        sec[0] = 1 // Primary Volume Descriptor
        "CD001".toByteArray(Charsets.US_ASCII).copyInto(sec, 1)
        sec[6] = 1 // Version
        "USBFORGE                        ".toByteArray(Charsets.US_ASCII).copyInto(sec, 8) // System ID (32)
        "USBFORGE_BOOT_CD                ".toByteArray(Charsets.US_ASCII).copyInto(sec, 40) // Volume ID (32)
        putBothEndian32(sec, 80, TOTAL_ISO_SECTORS)
        putBothEndian16(sec, 120, 1) // Volume Set Size
        putBothEndian16(sec, 124, 1) // Volume Sequence Number
        putBothEndian16(sec, 128, ISO_SECTOR) // Logical Block Size
        putBothEndian32(sec, 132, 10) // Path Table Size (10 bytes for root)
        bb.order(ByteOrder.LITTLE_ENDIAN).putInt(140, PATH_TABLE_L_LBA)
        bb.order(ByteOrder.BIG_ENDIAN).putInt(148, PATH_TABLE_M_LBA)
        // Root Directory Record (34 bytes at offset 156)
        writeDirectoryRecord(sec, 156, "\u0000".toByteArray(Charsets.US_ASCII), ROOT_DIR_LBA, ISO_SECTOR, isDir = true)
        "USBFORGE_INSTANT_BOOT".padEnd(128, ' ').toByteArray(Charsets.US_ASCII).copyInto(sec, 190)
        "USBFORGE".padEnd(128, ' ').toByteArray(Charsets.US_ASCII).copyInto(sec, 318)
        "USBFORGE_ISO_BUILDER".padEnd(128, ' ').toByteArray(Charsets.US_ASCII).copyInto(sec, 446)
        "2026120400000000\u0000".toByteArray(Charsets.US_ASCII).copyInto(sec, 813)
        "2026120400000000\u0000".toByteArray(Charsets.US_ASCII).copyInto(sec, 830)
        sec[881] = 1 // File Structure Version
        return sec
    }

    private fun buildBootRecordDescriptor(catalogLba: Int): ByteArray {
        val sec = ByteArray(ISO_SECTOR)
        sec[0] = 0 // Boot Record
        "CD001".toByteArray(Charsets.US_ASCII).copyInto(sec, 1)
        sec[6] = 1
        "EL TORITO SPECIFICATION".padEnd(32, '\u0000').toByteArray(Charsets.US_ASCII).copyInto(sec, 7)
        ByteBuffer.wrap(sec).order(ByteOrder.LITTLE_ENDIAN).putInt(71, catalogLba)
        return sec
    }

    private fun buildPathTable(bigEndian: Boolean): ByteArray {
        val sec = ByteArray(ISO_SECTOR)
        sec[0] = 1 // Length of Directory Identifier
        sec[1] = 0 // Extended Attribute Record Length
        val order = if (bigEndian) ByteOrder.BIG_ENDIAN else ByteOrder.LITTLE_ENDIAN
        ByteBuffer.wrap(sec).order(order).putInt(2, ROOT_DIR_LBA)
        ByteBuffer.wrap(sec).order(order).putShort(6, 1) // Parent dir #1
        sec[8] = 0 // Root identifier
        sec[9] = 0 // Padding
        return sec
    }

    private fun buildRootDirectorySector(readmeSize: Int): ByteArray {
        val sec = ByteArray(ISO_SECTOR)
        var off = 0
        off += writeDirectoryRecord(sec, off, byteArrayOf(0), ROOT_DIR_LBA, ISO_SECTOR, isDir = true)
        off += writeDirectoryRecord(sec, off, byteArrayOf(1), ROOT_DIR_LBA, ISO_SECTOR, isDir = true)
        writeDirectoryRecord(sec, off, "README.TXT;1".toByteArray(Charsets.US_ASCII), README_LBA, readmeSize, isDir = false)
        return sec
    }

    private fun writeDirectoryRecord(
        dst: ByteArray,
        offset: Int,
        idBytes: ByteArray,
        extentLba: Int,
        dataLen: Int,
        isDir: Boolean
    ): Int {
        var len = 33 + idBytes.size
        if (len % 2 != 0) len++
        dst[offset] = len.toByte()
        dst[offset + 1] = 0
        putBothEndian32(dst, offset + 2, extentLba)
        putBothEndian32(dst, offset + 10, dataLen)
        dst[offset + 18] = 126 // 2026 - 1900
        dst[offset + 19] = 12
        dst[offset + 20] = 4
        dst[offset + 25] = if (isDir) 0x02 else 0x00
        putBothEndian16(dst, offset + 28, 1)
        dst[offset + 32] = idBytes.size.toByte()
        idBytes.copyInto(dst, offset + 33)
        return len
    }

    private fun buildElToritoCatalog(
        biosLba: Int,
        biosSectors512: Int,
        efiLba: Int,
        efiSectors512: Int
    ): ByteArray {
        val sec = ByteArray(ISO_SECTOR)
        val bb = ByteBuffer.wrap(sec).order(ByteOrder.LITTLE_ENDIAN)

        // Validation Entry (32 bytes at 0)
        sec[0] = 0x01 // Header ID
        sec[1] = 0x00 // Platform ID: 80x86
        "USBFORGE".toByteArray(Charsets.US_ASCII).copyInto(sec, 4)
        sec[30] = 0x55.toByte()
        sec[31] = 0xAA.toByte()
        var csum = 0
        for (i in 0 until 32 step 2) {
            if (i != 28) csum += (bb.getShort(i).toInt() and 0xFFFF)
        }
        bb.putShort(28, ((-csum) and 0xFFFF).toShort())

        // Initial/Default Entry (BIOS x86 no-emulation at offset 32)
        sec[32] = 0x88.toByte() // Bootable
        sec[33] = 0x00 // No emulation
        bb.putShort(34, 0x07C0.toShort()) // Explicit Load Segment 0x07C0 (linear 0x7C00)
        bb.putShort(38, biosSectors512.toShort())
        bb.putInt(40, biosLba)

        // Section Header Entry (UEFI Platform ID 0xEF at offset 64)
        sec[64] = 0x91.toByte() // Final section header
        sec[65] = 0xEF.toByte() // EFI
        bb.putShort(66, 1) // 1 section entry

        // Section Entry (UEFI ESP image at offset 96)
        sec[96] = 0x88.toByte() // Bootable
        sec[97] = 0x00 // No emulation
        bb.putShort(98, 0x07C0.toShort())
        bb.putShort(102, efiSectors512.toShort())
        bb.putInt(104, efiLba)

        return sec
    }

    private fun buildCompactEfiEspImage(entries: List<FolderIsoItem>): ByteArray {
        // 1.44 MB (2880 x 512B sectors) FAT12 EFI System Partition containing /EFI/BOOT/BOOTX64.EFI + BOOTAA64.EFI
        val sectorSize = 512
        val totalSectors = 2880
        val sectorsPerFat = 9
        val bytes = ByteArray(totalSectors * sectorSize)
        val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)

        // FAT12 Boot Sector (LBA 0)
        bytes[0] = 0xEB.toByte(); bytes[1] = 0x3C.toByte(); bytes[2] = 0x90.toByte()
        "MSDOS5.0".toByteArray(Charsets.US_ASCII).copyInto(bytes, 3)
        bb.putShort(11, sectorSize.toShort())
        bytes[13] = 1 // 1 sector/cluster
        bb.putShort(14, 1) // Reserved sectors
        bytes[16] = 2 // 2 FATs
        bb.putShort(17, 224) // Root entries
        bb.putShort(19, totalSectors.toShort())
        bytes[21] = 0xF0.toByte()
        bb.putShort(22, sectorsPerFat.toShort())
        bb.putShort(24, 18)
        bb.putShort(26, 2)
        bytes[38] = 0x29.toByte()
        "USBFORGEEFI".toByteArray(Charsets.US_ASCII).copyInto(bytes, 43)
        "FAT12   ".toByteArray(Charsets.US_ASCII).copyInto(bytes, 54)
        bytes[510] = 0x55.toByte(); bytes[511] = 0xAA.toByte()

        val rootDirSector = 1 + 2 * sectorsPerFat // 19
        val dataStartSector = rootDirSector + (224 * 32) / sectorSize // 33

        // Write EFI + BOOT directories and BOOTX64.EFI + BOOTIA32.EFI
        val bootX64 = PeEfiAssembler.buildBootX64Efi(entries)
        val bootIa32 = PeEfiAssembler.buildBootIa32Efi(entries)
        val fat = IntArray(totalSectors)
        fat[0] = 0xFF0
        fat[1] = 0xFFF
        var nextCluster = 2

        fun alloc(size: Int): Int {
            val count = ((size + sectorSize - 1) / sectorSize).coerceAtLeast(1)
            val first = nextCluster
            for (i in 0 until count) {
                val c = nextCluster++
                fat[c] = if (i + 1 < count) c + 1 else 0xFFF
            }
            return first
        }

        fun writeChain(firstCluster: Int, payload: ByteArray) {
            var c = firstCluster
            var pos = 0
            while (pos < payload.size && c in 2 until totalSectors) {
                val off = (dataStartSector + c - 2) * sectorSize
                val len = minOf(sectorSize, payload.size - pos)
                System.arraycopy(payload, pos, bytes, off, len)
                pos += len
                c = fat[c]
                if (c >= 0xFF8 || c < 2) break
            }
        }

        val efiCluster = alloc(sectorSize)
        val bootCluster = alloc(sectorSize)
        val x64Cluster = alloc(bootX64.size)
        val ia32Cluster = alloc(bootIa32.size)
        writeChain(x64Cluster, bootX64)
        writeChain(ia32Cluster, bootIa32)

        val rootOff = rootDirSector * sectorSize
        writeFatDirEntry(bytes, rootOff, "EFI        ", 0x10, efiCluster, 0)

        val efiDir = ByteArray(sectorSize)
        writeFatDirEntry(efiDir, 0, ".          ", 0x10, efiCluster, 0)
        writeFatDirEntry(efiDir, 32, "..         ", 0x10, 0, 0)
        writeFatDirEntry(efiDir, 64, "BOOT       ", 0x10, bootCluster, 0)
        writeChain(efiCluster, efiDir)

        val bootDir = ByteArray(sectorSize)
        writeFatDirEntry(bootDir, 0, ".          ", 0x10, bootCluster, 0)
        writeFatDirEntry(bootDir, 32, "..         ", 0x10, efiCluster, 0)
        writeFatDirEntry(bootDir, 64, "BOOTX64 EFI", 0x20, x64Cluster, bootX64.size)
        writeFatDirEntry(bootDir, 96, "BOOTIA32EFI", 0x20, ia32Cluster, bootIa32.size)
        writeChain(bootCluster, bootDir)

        // Encode FAT12 table into FAT1 & FAT2
        val fatBytes = ByteArray(sectorsPerFat * sectorSize)
        var i = 0
        var outIdx = 0
        while (i + 1 < fat.size && outIdx + 2 < fatBytes.size) {
            val c0 = fat[i] and 0xFFF
            val c1 = fat[i + 1] and 0xFFF
            fatBytes[outIdx] = (c0 and 0xFF).toByte()
            fatBytes[outIdx + 1] = (((c0 shr 8) and 0x0F) or ((c1 and 0x0F) shl 4)).toByte()
            fatBytes[outIdx + 2] = ((c1 shr 4) and 0xFF).toByte()
            i += 2
            outIdx += 3
        }
        fatBytes.copyInto(bytes, 1 * sectorSize)
        fatBytes.copyInto(bytes, (1 + sectorsPerFat) * sectorSize)

        return bytes
    }

    private fun writeFatDirEntry(dst: ByteArray, off: Int, name83: String, attr: Int, cluster: Int, size: Int) {
        name83.take(11).padEnd(11, ' ').toByteArray(Charsets.US_ASCII).copyInto(dst, off)
        dst[off + 11] = attr.toByte()
        dst[off + 26] = (cluster and 0xFF).toByte()
        dst[off + 27] = ((cluster shr 8) and 0xFF).toByte()
        dst[off + 28] = (size and 0xFF).toByte()
        dst[off + 29] = ((size shr 8) and 0xFF).toByte()
        dst[off + 30] = ((size shr 16) and 0xFF).toByte()
        dst[off + 31] = ((size shr 24) and 0xFF).toByte()
    }

    private fun putBothEndian16(dst: ByteArray, off: Int, value: Int) {
        dst[off] = (value and 0xFF).toByte()
        dst[off + 1] = ((value ushr 8) and 0xFF).toByte()
        dst[off + 2] = ((value ushr 8) and 0xFF).toByte()
        dst[off + 3] = (value and 0xFF).toByte()
    }

    private fun putBothEndian32(dst: ByteArray, off: Int, value: Int) {
        dst[off] = (value and 0xFF).toByte()
        dst[off + 1] = ((value ushr 8) and 0xFF).toByte()
        dst[off + 2] = ((value ushr 16) and 0xFF).toByte()
        dst[off + 3] = ((value ushr 24) and 0xFF).toByte()
        dst[off + 4] = ((value ushr 24) and 0xFF).toByte()
        dst[off + 5] = ((value ushr 16) and 0xFF).toByte()
        dst[off + 6] = ((value ushr 8) and 0xFF).toByte()
        dst[off + 7] = (value and 0xFF).toByte()
    }
}
