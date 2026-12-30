package com.example.usb

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.UUID
import java.util.zip.CRC32
import kotlin.math.ceil
import kotlin.math.min

/**
 * Pure Kotlin GPT + exFAT Formatter writing directly over USB Mass Storage SCSI WRITE(10).
 * Supports drives > 32 GiB and files > 4 GiB.
 */
class ExFatFormatter(
    private val device: BlockDevice,
    private val totalBlocks: Long = device.totalBlocks,
    private val blockSize: Int = device.blockSize
) {
    companion object {
        private const val PART_START_LBA = 2048L
    }

    fun formatGptExFat(volumeLabel: String = "USBFORGE") {
        formatExFat(volumeLabel = volumeLabel, partitionScheme = PartitionSchemeChoice.GPT)
    }

    fun formatExFat(
        volumeLabel: String = "USBFORGE",
        partitionScheme: PartitionSchemeChoice = PartitionSchemeChoice.GPT,
        clusterSizeKb: Int = 0,
        addOldBiosFixes: Boolean = false,
        rufusMbrBiosId: Boolean = false
    ) {
        require(blockSize == 512) { "exFAT formatter requires 512-byte sectors (got $blockSize)" }
        require(totalBlocks > 65536L) { "Drive too small for exFAT formatting" }

        val lastUsableLba = when {
            partitionScheme == PartitionSchemeChoice.GPT -> totalBlocks - 34L
            addOldBiosFixes -> totalBlocks - 2L
            else -> totalBlocks - 1L
        }
        val partSectorCount = lastUsableLba - PART_START_LBA + 1L
        val totalBytes = partSectorCount * blockSize.toLong()

        val sectorsPerClusterShift = when (clusterSizeKb) {
            4 -> 3
            8 -> 4
            16 -> 5
            32 -> 6
            64 -> 7
            else -> when {
                totalBytes <= 256L * 1024L * 1024L -> 3
                totalBytes <= 32L * 1024L * 1024L * 1024L -> 6
                else -> 8
            }
        }
        val sectorsPerCluster = 1 shl sectorsPerClusterShift
        val clusterSize = sectorsPerCluster * blockSize

        val fatOffsetSectors = 24L
        val approxClusters = (partSectorCount - fatOffsetSectors) / sectorsPerCluster
        val fatLengthSectors = ((approxClusters + 2L) * 4L + blockSize - 1L) / blockSize
        val clusterHeapOffsetSectors = alignUp(fatOffsetSectors + fatLengthSectors, sectorsPerCluster.toLong())
        val clusterCount = ((partSectorCount - clusterHeapOffsetSectors) / sectorsPerCluster).coerceAtLeast(16L)

        // Allocation bitmap takes ceil(clusterCount / 8) bytes
        val bitmapBytes = (clusterCount + 7L) / 8L
        val bitmapClusters = ((bitmapBytes + clusterSize - 1L) / clusterSize).toInt().coerceAtLeast(1)

        // Minimal compressed Up-case table (512 bytes)
        val upcaseBytes = buildMinimalUpcaseTable()
        val upcaseChecksum = exfatTableChecksum(upcaseBytes)
        val upcaseClusters = ((upcaseBytes.size + clusterSize - 1) / clusterSize).coerceAtLeast(1)

        val bitmapStartCluster = 2L
        val upcaseStartCluster = bitmapStartCluster + bitmapClusters
        val rootStartCluster = upcaseStartCluster + upcaseClusters

        // 1. Write Protective MBR + GPT or Legacy MBR (0x07)
        if (partitionScheme == PartitionSchemeChoice.GPT) {
            writeGptMicrosoftBasicData(PART_START_LBA, lastUsableLba, volumeLabel)
        } else {
            val mbrSectors = if (addOldBiosFixes) partSectorCount + 1L else partSectorCount
            val mbr = com.example.boot.BiosMbrAssembler.buildChainloadMbrSector(
                partStartLba = PART_START_LBA,
                partSectorCount = mbrSectors,
                partitionType = 0x07,
                forceBiosDriveId = rufusMbrBiosId,
                addOldBiosFixes = addOldBiosFixes
            )
            device.writeSectors(0L, mbr)
        }

        // 2. Build Main Boot Region (12 sectors: 0..10 + sector 11 checksum)
        val bootRegion = ByteArray(12 * blockSize)
        val vbr = ByteBuffer.wrap(bootRegion, 0, blockSize).slice().order(ByteOrder.LITTLE_ENDIAN)
        bootRegion[0] = 0xEB.toByte()
        bootRegion[1] = 0x76.toByte()
        bootRegion[2] = 0x90.toByte()
        "EXFAT   ".toByteArray(Charsets.US_ASCII).copyInto(bootRegion, 3)
        vbr.putLong(64, PART_START_LBA)
        vbr.putLong(72, partSectorCount)
        vbr.putInt(80, fatOffsetSectors.toInt())
        vbr.putInt(84, fatLengthSectors.toInt())
        vbr.putInt(88, clusterHeapOffsetSectors.toInt())
        vbr.putInt(92, clusterCount.toInt())
        vbr.putInt(96, rootStartCluster.toInt())
        vbr.putInt(100, (System.currentTimeMillis() and 0xFFFFFFFFL).toInt())
        vbr.putShort(104, 0x0100) // FileSystemRevision 1.00
        vbr.putShort(106, 0)      // VolumeFlags
        bootRegion[108] = 9       // BytesPerSectorShift (512)
        bootRegion[109] = sectorsPerClusterShift.toByte()
        bootRegion[110] = 1       // NumberOfFats
        bootRegion[111] = 0x80.toByte() // DriveSelect
        bootRegion[112] = 1       // PercentInUse
        bootRegion[510] = 0x55.toByte()
        bootRegion[511] = 0xAA.toByte()

        // Extended boot sector signatures on sectors 1..8
        for (sec in 1..8) {
            val base = sec * blockSize
            bootRegion[base + 510] = 0x55.toByte()
            bootRegion[base + 511] = 0xAA.toByte()
        }

        // Compute VBR Boot Checksum across sectors 0..10 (skipping bytes 106, 107, 112)
        val vbrChecksum = computeExfatBootChecksum(bootRegion, 11 * blockSize)
        val sumBuf = ByteBuffer.wrap(bootRegion, 11 * blockSize, blockSize).slice().order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until blockSize / 4) {
            sumBuf.putInt(vbrChecksum)
        }

        // Write Main Boot Region (LBA PART_START_LBA) and Backup Boot Region (+12)
        writeLargeBuffer(PART_START_LBA, bootRegion)
        writeLargeBuffer(PART_START_LBA + 12L, bootRegion)

        // 3. Zero FAT and write chains for Bitmap, Up-case, and Root Dir
        val fatZeroBytes = (fatLengthSectors * blockSize).toInt().coerceAtMost(8 * 1024 * 1024)
        zeroSectors(PART_START_LBA + fatOffsetSectors, fatLengthSectors)
        val fatHeader = ByteArray(blockSize)
        val fatBb = ByteBuffer.wrap(fatHeader).order(ByteOrder.LITTLE_ENDIAN)
        fatBb.putInt(0, 0xFFFFFFF8.toInt())
        fatBb.putInt(4, -1)
        // Mark bitmap cluster chain
        for (c in 0 until bitmapClusters) {
            val cl = (bitmapStartCluster + c).toInt()
            val next = if (c + 1 < bitmapClusters) cl + 1 else -1
            if (cl * 4 + 4 <= fatHeader.size) fatBb.putInt(cl * 4, next)
        }
        // Mark upcase cluster chain
        for (c in 0 until upcaseClusters) {
            val cl = (upcaseStartCluster + c).toInt()
            val next = if (c + 1 < upcaseClusters) cl + 1 else -1
            if (cl * 4 + 4 <= fatHeader.size) fatBb.putInt(cl * 4, next)
        }
        // Mark root dir cluster
        val rootCl = rootStartCluster.toInt()
        if (rootCl * 4 + 4 <= fatHeader.size) fatBb.putInt(rootCl * 4, -1)
        device.writeSectors(PART_START_LBA + fatOffsetSectors, fatHeader)

        // 4. Write Allocation Bitmap at cluster 2
        val heapStartLba = PART_START_LBA + clusterHeapOffsetSectors
        val totalUsedClusters = bitmapClusters + upcaseClusters + 1
        val bitmapClusterBuf = ByteArray(bitmapClusters * clusterSize)
        for (bitIdx in 0 until totalUsedClusters) {
            bitmapClusterBuf[bitIdx / 8] = (bitmapClusterBuf[bitIdx / 8].toInt() or (1 shl (bitIdx % 8))).toByte()
        }
        writeLargeBuffer(heapStartLba + (bitmapStartCluster - 2L) * sectorsPerCluster, bitmapClusterBuf)

        // 5. Write Up-case Table
        val upcaseBuf = ByteArray(upcaseClusters * clusterSize)
        upcaseBytes.copyInto(upcaseBuf, 0)
        writeLargeBuffer(heapStartLba + (upcaseStartCluster - 2L) * sectorsPerCluster, upcaseBuf)

        // 6. Write Root Directory entries (Volume Label 0x83, Allocation Bitmap 0x81, Up-case 0x82)
        val rootBuf = ByteArray(clusterSize)
        val cleanLabel = volumeLabel.uppercase(Locale.US).ifBlank { "USBFORGE" }.take(11)
        // Entry 0: Volume Label (0x83)
        rootBuf[0] = 0x83.toByte()
        rootBuf[1] = cleanLabel.length.toByte()
        for (i in cleanLabel.indices) {
            val ch = cleanLabel[i].code
            rootBuf[2 + i * 2] = (ch and 0xFF).toByte()
            rootBuf[3 + i * 2] = ((ch ushr 8) and 0xFF).toByte()
        }
        // Entry 1: Allocation Bitmap (0x81)
        val bmOff = 32
        rootBuf[bmOff] = 0x81.toByte()
        ByteBuffer.wrap(rootBuf, bmOff, 32).slice().order(ByteOrder.LITTLE_ENDIAN).apply {
            putInt(20, bitmapStartCluster.toInt())
            putLong(24, bitmapBytes)
        }
        // Entry 2: Up-case Table (0x82)
        val ucOff = 64
        rootBuf[ucOff] = 0x82.toByte()
        ByteBuffer.wrap(rootBuf, ucOff, 32).slice().order(ByteOrder.LITTLE_ENDIAN).apply {
            putInt(4, upcaseChecksum)
            putInt(20, upcaseStartCluster.toInt())
            putLong(24, upcaseBytes.size.toLong())
        }

        writeLargeBuffer(heapStartLba + (rootStartCluster - 2L) * sectorsPerCluster, rootBuf)
        device.synchronizeCache()
    }

    private fun buildMinimalUpcaseTable(): ByteArray {
        val table = ByteArray(512)
        val bb = ByteBuffer.wrap(table).order(ByteOrder.LITTLE_ENDIAN)
        for (cp in 0 until 256) {
            val upper = if (cp in 'a'.code..'z'.code) cp - 32 else cp
            bb.putShort(cp * 2, upper.toShort())
        }
        return table
    }

    private fun exfatTableChecksum(data: ByteArray): Int {
        var checksum = 0
        for (b in data) {
            checksum = Integer.rotateRight(checksum, 1) + (b.toInt() and 0xFF)
        }
        return checksum
    }

    private fun computeExfatBootChecksum(data: ByteArray, length: Int): Int {
        var checksum = 0
        for (i in 0 until length) {
            if (i == 106 || i == 107 || i == 112) continue
            checksum = Integer.rotateRight(checksum, 1) + (data[i].toInt() and 0xFF)
        }
        return checksum
    }

    private fun writeGptMicrosoftBasicData(partStart: Long, partEnd: Long, label: String) {
        val mbr = ByteArray(512)
        val mbrBuf = ByteBuffer.wrap(mbr).order(ByteOrder.LITTLE_ENDIAN)
        mbr[446 + 4] = 0xEE.toByte()
        mbrBuf.putInt(446 + 8, 1)
        mbrBuf.putInt(446 + 12, (totalBlocks - 1L).coerceAtMost(0xFFFFFFFFL).toInt())
        mbr[510] = 0x55.toByte()
        mbr[511] = 0xAA.toByte()
        device.writeSectors(0L, mbr)

        val entriesBytes = ByteArray(128 * 128)
        val basicGuid = uuidToMixedEndianBytes(UUID.fromString("EBD0A0A2-B9E5-4433-87C0-68B6B72699C7"))
        val partGuid = uuidToMixedEndianBytes(UUID.randomUUID())
        basicGuid.copyInto(entriesBytes, 0)
        partGuid.copyInto(entriesBytes, 16)
        val eb = ByteBuffer.wrap(entriesBytes).order(ByteOrder.LITTLE_ENDIAN)
        eb.putLong(32, partStart)
        eb.putLong(40, partEnd)
        val nameChars = label.take(35)
        for (i in nameChars.indices) eb.putShort(56 + i * 2, nameChars[i].code.toShort())

        val entriesCrc = crc32(entriesBytes)
        val diskGuid = uuidToMixedEndianBytes(UUID.randomUUID())

        val pHdr = buildGptHeader(1L, totalBlocks - 1L, PART_START_LBA, partEnd, diskGuid, 2L, entriesCrc)
        device.writeSectors(1L, pHdr)
        device.writeSectors(2L, entriesBytes)

        val bHdr = buildGptHeader(totalBlocks - 1L, 1L, PART_START_LBA, partEnd, diskGuid, totalBlocks - 33L, entriesCrc)
        device.writeSectors(totalBlocks - 33L, entriesBytes)
        device.writeSectors(totalBlocks - 1L, bHdr)
    }

    private fun buildGptHeader(
        currentLba: Long,
        backupLba: Long,
        firstUsable: Long,
        lastUsable: Long,
        diskGuid: ByteArray,
        entriesLba: Long,
        entriesCrc: Int
    ): ByteArray {
        val hdr = ByteArray(512)
        val bb = ByteBuffer.wrap(hdr).order(ByteOrder.LITTLE_ENDIAN)
        "EFI PART".toByteArray(Charsets.US_ASCII).copyInto(hdr, 0)
        bb.putInt(8, 0x00010000)
        bb.putInt(12, 92)
        bb.putLong(24, currentLba)
        bb.putLong(32, backupLba)
        bb.putLong(40, firstUsable)
        bb.putLong(48, lastUsable)
        diskGuid.copyInto(hdr, 56)
        bb.putLong(72, entriesLba)
        bb.putInt(80, 128)
        bb.putInt(84, 128)
        bb.putInt(88, entriesCrc)
        bb.putInt(16, crc32(hdr, 0, 92))
        return hdr
    }

    private fun writeLargeBuffer(startLba: Long, data: ByteArray) {
        val chunkBytes = 65536
        var offset = 0
        var lba = startLba
        while (offset < data.size) {
            val len = min(chunkBytes, data.size - offset)
            val slice = data.copyOfRange(offset, offset + len)
            device.writeSectors(lba, slice)
            offset += len
            lba += (len / blockSize)
        }
    }

    private fun zeroSectors(startLba: Long, sectorCount: Long) {
        val chunkSectors = 128
        val zeros = ByteArray(chunkSectors * blockSize)
        var remaining = sectorCount
        var lba = startLba
        while (remaining > 0L) {
            val count = min(chunkSectors.toLong(), remaining).toInt()
            val buf = if (count == chunkSectors) zeros else ByteArray(count * blockSize)
            device.writeSectors(lba, buf)
            lba += count
            remaining -= count
        }
    }

    private fun alignUp(value: Long, alignment: Long): Long {
        val rem = value % alignment
        return if (rem == 0L) value else value + (alignment - rem)
    }

    private fun uuidToMixedEndianBytes(uuid: UUID): ByteArray {
        val out = ByteArray(16)
        val bb = ByteBuffer.wrap(out)
        bb.order(ByteOrder.LITTLE_ENDIAN)
        bb.putInt((uuid.mostSignificantBits ushr 32).toInt())
        bb.putShort(((uuid.mostSignificantBits ushr 16) and 0xFFFF).toShort())
        bb.putShort((uuid.mostSignificantBits and 0xFFFF).toShort())
        bb.order(ByteOrder.BIG_ENDIAN)
        bb.putLong(uuid.leastSignificantBits)
        return out
    }

    private fun crc32(data: ByteArray, offset: Int = 0, len: Int = data.size): Int {
        val crc = CRC32()
        crc.update(data, offset, len)
        return crc.value.toInt()
    }
}
