package com.example.boot

import android.content.Context
import com.example.usb.formatBytes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import kotlin.math.min

data class MiniOsBuildResult(
    val imagePath: String,
    val imageName: String,
    val sizeBytes: Long,
    val isoCount: Int,
    val architectures: List<String>,
    val builtAtMs: Long
)

/**
 * Generates a real Hybrid BIOS (x86 16-bit MBR + Stage-2 VGA Menu) + UEFI (x64, IA32, ARM64)
 * FAT32 bootable disk image (`usbforge_minios_hybrid.img`) populated with the user's selected ISO folder catalog.
 */
object MiniOsImageBuilder {

    private const val SECTOR_SIZE = 512
    private const val TOTAL_IMAGE_MB = 40
    private const val TOTAL_SECTORS = (TOTAL_IMAGE_MB * 1024L * 1024L) / SECTOR_SIZE // 81920 sectors
    private const val PART_START_LBA = 2048L
    private const val RESERVED_SECTORS = 32
    private const val SECTORS_PER_CLUSTER = 1 // 512B clusters -> ~79,235 clusters (>= 65525 FAT32 spec)
    private const val NUM_FATS = 2
    private const val ROOT_CLUSTER = 2L

    suspend fun buildHybridImage(
        context: Context,
        folderDisplayName: String,
        entries: List<FolderIsoItem>
    ): MiniOsBuildResult = withContext(Dispatchers.IO) {
        val bootDir = File(context.filesDir, "boot_images").apply { if (!exists()) mkdirs() }
        val outFile = File(bootDir, "usbforge_minios_hybrid.img")
        buildHybridImageToFile(outFile, folderDisplayName, entries)
    }

    fun buildHybridImageToFile(
        outFile: File,
        folderDisplayName: String,
        entries: List<FolderIsoItem>
    ): MiniOsBuildResult {
        val bootX64 = PeEfiAssembler.buildBootX64Efi(entries)
        val bootIa32 = PeEfiAssembler.buildBootIa32Efi(entries)
        val bootAa64 = PeEfiAssembler.buildBootAa64Efi(entries)
        val catalogTxt = buildCatalogText(folderDisplayName, entries).toByteArray(Charsets.UTF_8)

        val partSectorCount = TOTAL_SECTORS - PART_START_LBA
        val mbr = BiosMbrAssembler.buildMbrSector(PART_START_LBA, partSectorCount)
        val stage2 = BiosMbrAssembler.buildStage2Menu(entries)

        val tmpVal1 = partSectorCount - RESERVED_SECTORS
        val tmpVal2 = (256L * SECTORS_PER_CLUSTER) + NUM_FATS
        val fatSizeSectors = ((tmpVal1 + (tmpVal2 / 2L) - 1L) / (tmpVal2 / 2L)).coerceAtLeast(1L)
        val fat1Lba = PART_START_LBA + RESERVED_SECTORS
        val fat2Lba = fat1Lba + fatSizeSectors
        val dataStartLba = fat2Lba + fatSizeSectors
        val clusterSize = SECTORS_PER_CLUSTER * SECTOR_SIZE

        // Build clean 8 MB image file
        RandomAccessFile(outFile, "rw").use { raf ->
            raf.setLength(TOTAL_SECTORS * SECTOR_SIZE)

            // 1. Write BIOS MBR (LBA 0) & Stage-2 VGA Menu (LBA 1..8)
            raf.seek(0L)
            raf.write(mbr)
            raf.seek(SECTOR_SIZE.toLong())
            raf.write(stage2)

            // 2. Write FAT32 VBR + Backup VBR + FSInfo
            val vbr = buildFat32Vbr(partSectorCount, fatSizeSectors)
            raf.seek(PART_START_LBA * SECTOR_SIZE)
            raf.write(vbr)
            raf.seek((PART_START_LBA + 6L) * SECTOR_SIZE)
            raf.write(vbr)

            // 3. Allocate clusters in memory FAT
            val maxClusters = ((partSectorCount - RESERVED_SECTORS - NUM_FATS * fatSizeSectors) / SECTORS_PER_CLUSTER).toInt()
            val fat = IntArray(maxClusters + 4)
            fat[0] = 0x0FFFFFF8
            fat[1] = 0x0FFFFFFF
            var nextCluster = 2

            fun allocChain(byteLen: Int): Long {
                if (byteLen <= 0) return 0L
                val count = ((byteLen + clusterSize - 1) / clusterSize).coerceAtLeast(1)
                val first = nextCluster
                for (i in 0 until count) {
                    val c = nextCluster++
                    fat[c] = if (i + 1 < count) c + 1 else 0x0FFFFFFF
                }
                return first.toLong()
            }

            fun writeClusterChain(startCluster: Long, bytes: ByteArray) {
                var c = startCluster
                var offset = 0
                while (offset < bytes.size && c >= 2L) {
                    val lba = dataStartLba + (c - 2L) * SECTORS_PER_CLUSTER
                    val slice = ByteArray(clusterSize)
                    val copyLen = min(clusterSize, bytes.size - offset)
                    System.arraycopy(bytes, offset, slice, 0, copyLen)
                    raf.seek(lba * SECTOR_SIZE)
                    raf.write(slice)
                    offset += copyLen
                    val next = fat[c.toInt()]
                    if (next >= 0x0FFFFFF8 || next < 2) break
                    c = next.toLong()
                }
            }

            // Root (2), EFI (3), EFI/BOOT (4), USBFORGE (5)
            val rootCluster = allocChain(clusterSize)
            val efiCluster = allocChain(clusterSize)
            val bootCluster = allocChain(clusterSize)
            val usbforgeCluster = allocChain(clusterSize)

            val x64Cluster = allocChain(bootX64.size)
            val ia32Cluster = allocChain(bootIa32.size)
            val aa64Cluster = allocChain(bootAa64.size)
            val catCluster = allocChain(catalogTxt.size)

            writeClusterChain(x64Cluster, bootX64)
            writeClusterChain(ia32Cluster, bootIa32)
            writeClusterChain(aa64Cluster, bootAa64)
            writeClusterChain(catCluster, catalogTxt)

            // Write Directories
            val rootDir = buildDirCluster(
                clusterSize,
                selfCluster = null,
                parentCluster = null,
                entries = listOf(
                    FatDirItem("EFI        ", 0x10, efiCluster, 0L),
                    FatDirItem("USBFORGE   ", 0x10, usbforgeCluster, 0L)
                )
            )
            val efiDir = buildDirCluster(
                clusterSize,
                selfCluster = efiCluster,
                parentCluster = 0L,
                entries = listOf(FatDirItem("BOOT       ", 0x10, bootCluster, 0L))
            )
            val bootDirBytes = buildDirCluster(
                clusterSize,
                selfCluster = bootCluster,
                parentCluster = efiCluster,
                entries = listOf(
                    FatDirItem("BOOTX64 EFI", 0x20, x64Cluster, bootX64.size.toLong()),
                    FatDirItem("BOOTIA32EFI", 0x20, ia32Cluster, bootIa32.size.toLong()),
                    FatDirItem("BOOTAA64EFI", 0x20, aa64Cluster, bootAa64.size.toLong())
                )
            )
            val usbforgeDir = buildDirCluster(
                clusterSize,
                selfCluster = usbforgeCluster,
                parentCluster = 0L,
                entries = listOf(FatDirItem("CATALOG TXT", 0x20, catCluster, catalogTxt.size.toLong()))
            )

            writeClusterChain(rootCluster, rootDir)
            writeClusterChain(efiCluster, efiDir)
            writeClusterChain(bootCluster, bootDirBytes)
            writeClusterChain(usbforgeCluster, usbforgeDir)

            // Flush FAT1 and FAT2
            val fatBytes = ByteArray(fatSizeSectors.toInt() * SECTOR_SIZE)
            val fatBb = ByteBuffer.wrap(fatBytes).order(ByteOrder.LITTLE_ENDIAN)
            for (i in 0 until min(fat.size, fatBytes.size / 4)) {
                fatBb.putInt(i * 4, fat[i])
            }
            raf.seek(fat1Lba * SECTOR_SIZE)
            raf.write(fatBytes)
            raf.seek(fat2Lba * SECTOR_SIZE)
            raf.write(fatBytes)

            // Write FSInfo
            val fsi = buildFsInfo((maxClusters - nextCluster).coerceAtLeast(0), nextCluster)
            raf.seek((PART_START_LBA + 1L) * SECTOR_SIZE)
            raf.write(fsi)
            raf.seek((PART_START_LBA + 7L) * SECTOR_SIZE)
            raf.write(fsi)
        }

        return MiniOsBuildResult(
            imagePath = outFile.absolutePath,
            imageName = outFile.name,
            sizeBytes = outFile.length(),
            isoCount = entries.size,
            architectures = listOf("BIOS x86 MBR", "UEFI x64", "UEFI IA32", "UEFI ARM64"),
            builtAtMs = System.currentTimeMillis()
        )
    }

    private data class FatDirItem(
        val name83: String,
        val attr: Int,
        val cluster: Long,
        val size: Long
    )

    private fun buildDirCluster(
        clusterSize: Int,
        selfCluster: Long?,
        parentCluster: Long?,
        entries: List<FatDirItem>
    ): ByteArray {
        val buf = ByteArray(clusterSize)
        var off = 0
        if (selfCluster != null && parentCluster != null) {
            writeShortEntry(buf, off, ".          ", 0x10, selfCluster, 0L)
            off += 32
            writeShortEntry(buf, off, "..         ", 0x10, parentCluster, 0L)
            off += 32
        }
        for (item in entries) {
            if (off + 32 > buf.size) break
            writeShortEntry(buf, off, item.name83, item.attr, item.cluster, item.size)
            off += 32
        }
        return buf
    }

    private fun writeShortEntry(
        dst: ByteArray,
        off: Int,
        name83: String,
        attr: Int,
        cluster: Long,
        size: Long
    ) {
        name83.take(11).padEnd(11, ' ').toByteArray(Charsets.US_ASCII).copyInto(dst, off)
        dst[off + 11] = attr.toByte()
        dst[off + 20] = ((cluster ushr 16) and 0xFF).toByte()
        dst[off + 21] = ((cluster ushr 24) and 0xFF).toByte()
        dst[off + 26] = (cluster and 0xFF).toByte()
        dst[off + 27] = ((cluster ushr 8) and 0xFF).toByte()
        dst[off + 28] = (size and 0xFF).toByte()
        dst[off + 29] = ((size ushr 8) and 0xFF).toByte()
        dst[off + 30] = ((size ushr 16) and 0xFF).toByte()
        dst[off + 31] = ((size ushr 24) and 0xFF).toByte()
    }

    private fun buildFat32Vbr(partSectorCount: Long, fatSizeSectors: Long): ByteArray {
        val vbr = ByteArray(512)
        val bb = ByteBuffer.wrap(vbr).order(ByteOrder.LITTLE_ENDIAN)
        vbr[0] = 0xEB.toByte()
        vbr[1] = 0x58.toByte()
        vbr[2] = 0x90.toByte()
        "MSDOS5.0".toByteArray(Charsets.US_ASCII).copyInto(vbr, 3)
        bb.putShort(11, SECTOR_SIZE.toShort())
        vbr[13] = SECTORS_PER_CLUSTER.toByte()
        bb.putShort(14, RESERVED_SECTORS.toShort())
        vbr[16] = NUM_FATS.toByte()
        vbr[21] = 0xF8.toByte()
        bb.putShort(24, 63.toShort())
        bb.putShort(26, 255.toShort())
        bb.putInt(28, PART_START_LBA.toInt())
        bb.putInt(32, partSectorCount.toInt())
        bb.putInt(36, fatSizeSectors.toInt())
        bb.putInt(44, ROOT_CLUSTER.toInt())
        bb.putShort(48, 1)
        bb.putShort(50, 6)
        vbr[64] = 0x80.toByte()
        vbr[66] = 0x29.toByte()
        bb.putInt(67, (System.currentTimeMillis() and 0xFFFFFFFFL).toInt())
        "USBFORGE   ".toByteArray(Charsets.US_ASCII).copyInto(vbr, 71)
        "FAT32   ".toByteArray(Charsets.US_ASCII).copyInto(vbr, 82)
        vbr[510] = 0x55.toByte()
        vbr[511] = 0xAA.toByte()
        return vbr
    }

    private fun buildFsInfo(freeClusters: Int, nextFree: Int): ByteArray {
        val fsi = ByteArray(512)
        val bb = ByteBuffer.wrap(fsi).order(ByteOrder.LITTLE_ENDIAN)
        bb.putInt(0, 0x41615252)
        bb.putInt(484, 0x61417272)
        bb.putInt(488, freeClusters)
        bb.putInt(492, nextFree)
        fsi[510] = 0x55.toByte()
        fsi[511] = 0xAA.toByte()
        return fsi
    }

    private fun buildCatalogText(folderName: String, entries: List<FolderIsoItem>): String {
        val sb = StringBuilder()
        sb.appendLine("PocketBoot Mini-OS Boot Catalog")
        sb.appendLine("Source Phone Folder: $folderName")
        sb.appendLine("Architectures: BIOS x86 MBR | UEFI x64 | UEFI IA32 | UEFI ARM64")
        sb.appendLine("------------------------------------------------------------")
        if (entries.isEmpty()) {
            sb.appendLine("(No ISO/IMG files present in selected folder)")
        } else {
            entries.forEachIndexed { idx, item ->
                val mode = if (item.recommendedCdrom) "CD-ROM" else "USB-RO"
                sb.appendLine(
                    String.format(
                        Locale.US,
                        "%02d. %-36s | %-14s | %-10s | %s",
                        idx + 1,
                        item.displayName,
                        item.osCategory,
                        formatBytes(item.sizeBytes),
                        mode
                    )
                )
            }
        }
        return sb.toString()
    }
}
