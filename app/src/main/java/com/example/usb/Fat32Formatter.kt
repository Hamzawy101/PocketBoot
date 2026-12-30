package com.example.usb

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.Locale
import java.util.UUID
import java.util.zip.CRC32
import kotlin.math.min

/**
 * Pure Kotlin GPT + FAT32 UEFI Bootable Partition Formatter and Streaming Writer
 * writing directly over SCSI WRITE(10) blocks without root.
 */
class Fat32Formatter(
    private val device: BlockDevice,
    private val totalBlocks: Long = device.totalBlocks,
    private val blockSize: Int = device.blockSize
) {
    data class PartitionLayoutEstimate(
        val sectorsPerCluster: Int,
        val clusterSizeBytes: Int,
        val fatSizeSectors: Long,
        val totalClusters: Long,
        val usableClusters: Long,
        val usableDataBytes: Long
    )

    companion object {
        private const val PART_START_LBA = 2048L // 1 MiB aligned
        private const val RESERVED_SECTORS = 32
        private const val NUM_FATS = 2
        private const val EOC = 0x0FFFFFFF
        private const val BAD_CLUSTER = 0x0FFFFFF7
        private const val ROOT_CLUSTER = 2L
        private const val FAT_CACHE_MAX_SECTORS = 48

        fun estimatePartitionLayout(
            totalBlocks: Long,
            blockSize: Int = 512,
            partitionScheme: PartitionSchemeChoice = PartitionSchemeChoice.GPT,
            clusterSizeKb: Int = 0,
            addOldBiosFixes: Boolean = false
        ): PartitionLayoutEstimate {
            require(blockSize == 512) { "FAT32 formatter requires 512-byte logical sectors (got $blockSize)" }
            require(totalBlocks > 65536L) { "Drive too small for FAT32 boot partition" }

            val lastUsableLba = when {
                partitionScheme == PartitionSchemeChoice.GPT -> totalBlocks - 34L
                addOldBiosFixes -> totalBlocks - 2L
                else -> totalBlocks - 1L
            }
            val partSectorCount = (lastUsableLba - PART_START_LBA + 1L)
            val totalMb = (partSectorCount * 512L) / (1024L * 1024L)
            val spc = when (clusterSizeKb) {
                4 -> 8
                8 -> 16
                16 -> 32
                32 -> 64
                64 -> 128
                else -> when {
                    totalMb <= 8192L -> 8    // 4 KB
                    totalMb <= 16384L -> 16  // 8 KB
                    else -> 32               // 16 KB (supports Large FAT32 > 32 GB)
                }
            }
            val tmpVal1 = partSectorCount - RESERVED_SECTORS
            val tmpVal2 = (256L * spc) + NUM_FATS
            val fatSectors = ((tmpVal1 + (tmpVal2 / 2L) - 1L) / (tmpVal2 / 2L)).coerceAtLeast(1L)
            val dataSectors = partSectorCount - RESERVED_SECTORS - (NUM_FATS * fatSectors)
            val totalClusters = (dataSectors / spc).coerceAtLeast(0L)
            val usableClusters = (totalClusters - 1L).coerceAtLeast(0L) // cluster 2 is root dir
            val clusterSizeBytes = spc * blockSize
            return PartitionLayoutEstimate(
                sectorsPerCluster = spc,
                clusterSizeBytes = clusterSizeBytes,
                fatSizeSectors = fatSectors,
                totalClusters = totalClusters,
                usableClusters = usableClusters,
                usableDataBytes = usableClusters * clusterSizeBytes.toLong()
            )
        }
    }

    private var partSectorCount: Long = 0L
    private var sectorsPerCluster: Int = 8 // 4 KB clusters (up to 32 GB+ nicely)
    private var fatSizeSectors: Long = 0L
    private var fat1StartLba: Long = 0L
    private var fat2StartLba: Long = 0L
    private var dataStartLba: Long = 0L
    private var totalClusters: Long = 0L

    private var nextFreeCluster: Long = 3L
    private val fatTableCache = LinkedHashMap<Long, IntArray>(64, 0.75f, true)
    private val flushedFatSectors = HashSet<Long>()

    private data class DirRecord(
        val name83: ByteArray,
        val longName: String,
        val attr: Int,
        val firstCluster: Long,
        val sizeBytes: Long
    )

    private data class WrittenFileDigest(
        val path: String,
        val startCluster: Long,
        val sizeBytes: Long,
        val expectedSha256: String
    )

    private val dirEntries = HashMap<Long, MutableList<DirRecord>>()
    private val dirParents = HashMap<Long, Long>()
    private val writtenFileDigests = LinkedHashMap<String, WrittenFileDigest>()

    fun formatGptFat32(volumeLabel: String = "USBFORGE") {
        formatFat32(
            volumeLabel = volumeLabel,
            partitionScheme = PartitionSchemeChoice.GPT,
            clusterSizeKb = 0
        )
    }

    fun formatFat32(
        volumeLabel: String = "USBFORGE",
        partitionScheme: PartitionSchemeChoice = PartitionSchemeChoice.GPT,
        clusterSizeKb: Int = 0,
        addOldBiosFixes: Boolean = false,
        rufusMbrBiosId: Boolean = false
    ) {
        require(blockSize == 512) { "FAT32 formatter requires 512-byte logical sectors (got $blockSize)" }
        require(totalBlocks > 65536L) { "Drive too small for FAT32 boot partition" }

        val lastUsableLba = when {
            partitionScheme == PartitionSchemeChoice.GPT -> totalBlocks - 34L
            addOldBiosFixes -> totalBlocks - 2L
            else -> totalBlocks - 1L
        }
        partSectorCount = (lastUsableLba - PART_START_LBA + 1L)
        val totalMb = (partSectorCount * 512L) / (1024L * 1024L)
        sectorsPerCluster = when (clusterSizeKb) {
            4 -> 8
            8 -> 16
            16 -> 32
            32 -> 64
            64 -> 128
            else -> when {
                totalMb <= 8192L -> 8    // 4 KB
                totalMb <= 16384L -> 16  // 8 KB
                else -> 32               // 16 KB (supports Large FAT32 > 32 GB)
            }
        }

        // Compute FAT size
        val tmpVal1 = partSectorCount - RESERVED_SECTORS
        val tmpVal2 = (256L * sectorsPerCluster) + NUM_FATS
        fatSizeSectors = (tmpVal1 + (tmpVal2 / 2L) - 1L) / (tmpVal2 / 2L)
        if (fatSizeSectors < 1L) fatSizeSectors = 1L

        fat1StartLba = PART_START_LBA + RESERVED_SECTORS
        fat2StartLba = fat1StartLba + fatSizeSectors
        dataStartLba = fat2StartLba + fatSizeSectors
        val dataSectors = partSectorCount - RESERVED_SECTORS - (NUM_FATS * fatSizeSectors)
        totalClusters = dataSectors / sectorsPerCluster

        // 1. Write GPT or Active MBR Partition Table
        if (partitionScheme == PartitionSchemeChoice.GPT) {
            writeGptTables(PART_START_LBA, lastUsableLba, volumeLabel)
        } else {
            val mbrSectors = if (addOldBiosFixes) partSectorCount + 1L else partSectorCount
            writeMbrTable(PART_START_LBA, mbrSectors, addOldBiosFixes, rufusMbrBiosId)
        }

        // 2. Write FAT32 Volume Boot Record (VBR) & Backup Boot Sector & FSInfo
        writeFat32BootSectors(volumeLabel)

        fatTableCache.clear()
        flushedFatSectors.clear()
        dirEntries.clear()
        dirParents.clear()
        writtenFileDigests.clear()

        // 3. Zero-initialize FAT1 and FAT2 in 64KB chunks
        zeroRange(fat1StartLba, NUM_FATS * fatSizeSectors)

        // 4. Initialize reserved FAT entries 0, 1, and Root Dir Cluster 2
        setFatEntry(0L, 0x0FFFFFF8)
        setFatEntry(1L, EOC)
        setFatEntry(ROOT_CLUSTER, EOC)
        nextFreeCluster = 3L

        // Initialize empty root cluster on disk
        val rootClusterBytes = ByteArray(sectorsPerCluster * blockSize)
        writeClusterData(ROOT_CLUSTER, rootClusterBytes)
        dirEntries[ROOT_CLUSTER] = mutableListOf()
        dirParents[ROOT_CLUSTER] = ROOT_CLUSTER
    }

    fun createDirectoryPath(path: String): Long {
        val parts = path.split('/').filter { it.isNotBlank() }
        var currentCluster = ROOT_CLUSTER
        for (part in parts) {
            val existing = dirEntries.getOrPut(currentCluster) { mutableListOf() }
                .firstOrNull { it.longName.equals(part, ignoreCase = true) && (it.attr and 0x10) != 0 }
            if (existing != null) {
                currentCluster = existing.firstCluster
            } else {
                val newCluster = allocateCluster()
                val emptyDir = ByteArray(sectorsPerCluster * blockSize)
                // Write '.' and '..' entries
                writeDotEntries(emptyDir, newCluster, currentCluster)
                writeClusterData(newCluster, emptyDir)
                dirEntries[newCluster] = mutableListOf()
                dirParents[newCluster] = currentCluster

                val list = dirEntries.getOrPut(currentCluster) { mutableListOf() }
                val short83 = generateUnique83(part, isDir = true, existing = list)
                list.add(DirRecord(short83, part, 0x10, newCluster, 0L))
                currentCluster = newCluster
            }
        }
        return currentCluster
    }

    fun writeFileFromStream(
        isoReader: Iso9660Reader,
        entry: Iso9660Reader.IsoEntry,
        onBytesProgress: (Long) -> Unit
    ) {
        writeFileFromReader(isoReader, entry.toOpticalEntry(), onBytesProgress)
    }

    fun writeFileFromReader(
        reader: OpticalImageReader,
        entry: OpticalFileEntry,
        onBytesProgress: (Long) -> Unit
    ) {
        writeStreamFile(
            fullPath = entry.fullPath,
            expectedSizeBytes = entry.sizeBytes,
            onBytesProgress = onBytesProgress
        ) { emit ->
            reader.streamFile(entry, chunkSize = 65536, onChunk = emit)
        }
    }

    fun writeStreamFile(
        fullPath: String,
        expectedSizeBytes: Long,
        onBytesProgress: (Long) -> Unit = {},
        producer: (emit: (ByteArray, Int) -> Unit) -> Unit
    ) {
        val cleanPath = fullPath.trimStart('/')
        val parentPath = cleanPath.substringBeforeLast('/', "")
        val fileName = cleanPath.substringAfterLast('/')
        val dirCluster = if (parentPath.isEmpty()) ROOT_CLUSTER else createDirectoryPath(parentPath)
        val list = dirEntries.getOrPut(dirCluster) { mutableListOf() }
        list.removeAll { it.longName.equals(fileName, ignoreCase = true) }

        if (expectedSizeBytes == 0L) {
            val short83 = generateUnique83(fileName, isDir = false, existing = list)
            list.add(DirRecord(short83, fileName, 0x20, 0L, 0L))
            return
        }

        val clusterSize = sectorsPerCluster * blockSize
        var firstCluster = 0L
        var prevCluster = 0L
        val clusterBuf = ByteArray(clusterSize)
        var clusterBufPos = 0
        var totalWritten = 0L
        val fileDigest = MessageDigest.getInstance("SHA-256")

        producer { buf, len ->
            if (len <= 0) return@producer
            fileDigest.update(buf, 0, len)
            totalWritten += len
            var srcOffset = 0
            while (srcOffset < len) {
                val copyLen = min(clusterSize - clusterBufPos, len - srcOffset)
                System.arraycopy(buf, srcOffset, clusterBuf, clusterBufPos, copyLen)
                clusterBufPos += copyLen
                srcOffset += copyLen

                if (clusterBufPos == clusterSize) {
                    val c = allocateCluster()
                    if (firstCluster == 0L) firstCluster = c
                    if (prevCluster != 0L) setFatEntry(prevCluster, c.toInt())
                    prevCluster = c
                    writeClusterData(c, clusterBuf)
                    clusterBufPos = 0
                    onBytesProgress(clusterSize.toLong())
                }
            }
        }

        if (clusterBufPos > 0) {
            java.util.Arrays.fill(clusterBuf, clusterBufPos, clusterSize, 0.toByte())
            val c = allocateCluster()
            if (firstCluster == 0L) firstCluster = c
            if (prevCluster != 0L) setFatEntry(prevCluster, c.toInt())
            prevCluster = c
            writeClusterData(c, clusterBuf)
            onBytesProgress(clusterBufPos.toLong())
        }

        if (prevCluster != 0L) {
            setFatEntry(prevCluster, EOC)
        }

        val finalSize = if (expectedSizeBytes > 0L) expectedSizeBytes else totalWritten
        val short83 = generateUnique83(fileName, isDir = false, existing = list)
        list.add(DirRecord(short83, fileName, 0x20, firstCluster, finalSize))
        val shaHex = fileDigest.digest().joinToString("") { String.format(Locale.US, "%02x", it) }
        writtenFileDigests[cleanPath.lowercase(Locale.US)] = WrittenFileDigest(cleanPath, firstCluster, finalSize, shaHex)
    }

    fun writeByteArrayFile(fullPath: String, bytes: ByteArray) {
        val cleanPath = fullPath.trimStart('/')
        val parentPath = cleanPath.substringBeforeLast('/', "")
        val fileName = cleanPath.substringAfterLast('/')
        val dirCluster = if (parentPath.isEmpty()) ROOT_CLUSTER else createDirectoryPath(parentPath)
        val list = dirEntries.getOrPut(dirCluster) { mutableListOf() }
        list.removeAll { it.longName.equals(fileName, ignoreCase = true) }

        if (bytes.isEmpty()) {
            val short83 = generateUnique83(fileName, isDir = false, existing = list)
            list.add(DirRecord(short83, fileName, 0x20, 0L, 0L))
            val emptySha = MessageDigest.getInstance("SHA-256").digest().joinToString("") { String.format(Locale.US, "%02x", it) }
            writtenFileDigests[cleanPath.lowercase(Locale.US)] = WrittenFileDigest(cleanPath, 0L, 0L, emptySha)
            return
        }

        val clusterSize = sectorsPerCluster * blockSize
        var firstCluster = 0L
        var prevCluster = 0L
        var offset = 0
        while (offset < bytes.size) {
            val slice = ByteArray(clusterSize)
            val copyLen = min(clusterSize, bytes.size - offset)
            System.arraycopy(bytes, offset, slice, 0, copyLen)
            val c = allocateCluster()
            if (firstCluster == 0L) firstCluster = c
            if (prevCluster != 0L) setFatEntry(prevCluster, c.toInt())
            prevCluster = c
            writeClusterData(c, slice)
            offset += copyLen
        }
        if (prevCluster != 0L) setFatEntry(prevCluster, EOC)
        val short83 = generateUnique83(fileName, isDir = false, existing = list)
        list.add(DirRecord(short83, fileName, 0x20, firstCluster, bytes.size.toLong()))
        val shaHex = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { String.format(Locale.US, "%02x", it) }
        writtenFileDigests[cleanPath.lowercase(Locale.US)] = WrittenFileDigest(cleanPath, firstCluster, bytes.size.toLong(), shaHex)
    }

    fun flushAllMetadata() {
        // 1. Write all directory clusters (including LFN entries)
        val clusterSize = sectorsPerCluster * blockSize
        for ((dirCluster, records) in dirEntries) {
            val parentCluster = dirParents[dirCluster] ?: ROOT_CLUSTER
            val rawBytes = encodeDirectoryRecords(records, dirCluster, parentCluster, clusterSize)
            val neededClusters = ((rawBytes.size + clusterSize - 1) / clusterSize).coerceAtLeast(1)
            var currentCluster = dirCluster
            var offset = 0
            for (i in 0 until neededClusters) {
                val slice = ByteArray(clusterSize)
                val copyLen = min(clusterSize, rawBytes.size - offset)
                if (copyLen > 0) {
                    System.arraycopy(rawBytes, offset, slice, 0, copyLen)
                }
                writeClusterData(currentCluster, slice)
                offset += copyLen
                if (i + 1 < neededClusters) {
                    val nextC = allocateCluster()
                    setFatEntry(currentCluster, nextC.toInt())
                    currentCluster = nextC
                } else {
                    setFatEntry(currentCluster, EOC)
                }
            }
        }

        // 2. Flush cached FAT sectors to both FAT1 and FAT2
        for ((fatSectorIndex, entries) in fatTableCache) {
            flushFatSector(fatSectorIndex, entries)
        }
        fatTableCache.clear()

        // 3. Update FSInfo free cluster count
        updateFsInfo()
        device.synchronizeCache()
    }

    /**
     * Reads back FAT1/FAT2 tables and every written file's cluster chain directly from [device]
     * and compares each file's SHA-256 digest against the bytes streamed during formatting.
     */
    fun verifyWrittenFilesReadBack(isCancelled: () -> Boolean = { false }): Boolean {
        device.synchronizeCache()
        val entriesPerSector = blockSize / 4
        val clusterSize = sectorsPerCluster * blockSize
        val fatReadCache = object : LinkedHashMap<Long, IntArray>(64, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, IntArray>?): Boolean = size > 64
        }

        fun readFatEntry(cluster: Long): Int {
            val secIdx = cluster / entriesPerSector
            val cached = fatReadCache[secIdx]
            val arr = if (cached != null) {
                cached
            } else {
                val f1 = device.readSectors(fat1StartLba + secIdx, 1)
                val f2 = device.readSectors(fat2StartLba + secIdx, 1)
                if (!f1.contentEquals(f2)) {
                    throw IllegalStateException("EVALIDATION: FAT1/FAT2 mismatch at FAT sector $secIdx.")
                }
                val bb = ByteBuffer.wrap(f1).order(ByteOrder.LITTLE_ENDIAN)
                IntArray(entriesPerSector) { bb.getInt() and 0x0FFFFFFF }.also { fatReadCache[secIdx] = it }
            }
            return arr[(cluster % entriesPerSector).toInt()]
        }

        val md = MessageDigest.getInstance("SHA-256")
        for (file in writtenFileDigests.values) {
            if (isCancelled()) return false
            if (file.sizeBytes == 0L) continue

            md.reset()
            var remaining = file.sizeBytes
            var c = file.startCluster
            val expectedClusters = (file.sizeBytes + clusterSize.toLong() - 1L) / clusterSize.toLong()
            var visited = 0L

            while (remaining > 0L) {
                if (isCancelled()) return false
                if (c < 2L || c >= totalClusters + 2L || visited > expectedClusters) {
                    throw IllegalStateException(
                        "EVALIDATION: Corrupted FAT cluster chain for '${file.path}' at cluster $c."
                    )
                }
                val lba = dataStartLba + (c - 2L) * sectorsPerCluster.toLong()
                val clusterData = device.readSectors(lba, sectorsPerCluster)
                val take = min(clusterSize.toLong(), remaining).toInt()
                md.update(clusterData, 0, take)
                remaining -= take
                visited++

                val next = readFatEntry(c)
                if (remaining > 0L) {
                    if (next >= 0x0FFFFFF8 || next < 2) {
                        throw IllegalStateException(
                            "EVALIDATION: Premature EOF in FAT chain for '${file.path}' (remaining $remaining bytes)."
                        )
                    }
                    c = next.toLong()
                } else {
                    if (next < 0x0FFFFFF8) {
                        throw IllegalStateException(
                            "EVALIDATION: Missing EOC in FAT chain for '${file.path}' at final cluster $c."
                        )
                    }
                }
            }

            val actualSha = md.digest().joinToString("") { String.format(Locale.US, "%02x", it) }
            if (!actualSha.equals(file.expectedSha256, ignoreCase = true)) {
                throw IllegalStateException(
                    "EVALIDATION: Read-back mismatch on '${file.path}' (expected ${file.expectedSha256.take(12)}..., got ${actualSha.take(12)}...)."
                )
            }
        }

        return !isCancelled()
    }

    private fun allocateCluster(): Long {
        val c = nextFreeCluster++
        if (c >= totalClusters + 2L) {
            throw IllegalStateException("Target USB drive ran out of FAT32 clusters")
        }
        setFatEntry(c, EOC)
        return c
    }

    private fun setFatEntry(cluster: Long, value: Int) {
        val entriesPerSector = blockSize / 4
        val fatSector = cluster / entriesPerSector
        val entryOffset = (cluster % entriesPerSector).toInt()
        val arr = loadOrCreateFatSector(fatSector, entriesPerSector)
        arr[entryOffset] = value and 0x0FFFFFFF
    }

    private fun loadOrCreateFatSector(fatSector: Long, entriesPerSector: Int): IntArray {
        val cached = fatTableCache[fatSector]
        if (cached != null) return cached

        if (fatTableCache.size >= FAT_CACHE_MAX_SECTORS) {
            val eldest = fatTableCache.entries.iterator().next()
            flushFatSector(eldest.key, eldest.value)
            fatTableCache.remove(eldest.key)
        }

        val arr = if (flushedFatSectors.contains(fatSector)) {
            val raw = device.readSectors(fat1StartLba + fatSector, 1)
            val bb = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
            IntArray(entriesPerSector) { bb.getInt() }
        } else {
            IntArray(entriesPerSector)
        }
        fatTableCache[fatSector] = arr
        return arr
    }

    private fun flushFatSector(fatSectorIndex: Long, entries: IntArray) {
        val buf = ByteBuffer.allocate(blockSize).order(ByteOrder.LITTLE_ENDIAN)
        for (v in entries) buf.putInt(v)
        val bytes = buf.array()
        device.writeSectors(fat1StartLba + fatSectorIndex, bytes)
        device.writeSectors(fat2StartLba + fatSectorIndex, bytes)
        flushedFatSectors.add(fatSectorIndex)
    }

    private fun writeClusterData(cluster: Long, data: ByteArray) {
        val lba = dataStartLba + (cluster - 2L) * sectorsPerCluster.toLong()
        device.writeSectors(lba, data)
    }

    private fun writeDotEntries(buf: ByteArray, selfCluster: Long, parentCluster: Long) {
        val pCluster = if (parentCluster == ROOT_CLUSTER) 0L else parentCluster
        writeShortEntryBytes(buf, 0, ".          ".toByteArray(Charsets.US_ASCII), 0x10, selfCluster, 0L)
        writeShortEntryBytes(buf, 32, "..         ".toByteArray(Charsets.US_ASCII), 0x10, pCluster, 0L)
    }

    private fun encodeDirectoryRecords(
        records: List<DirRecord>,
        selfCluster: Long,
        parentCluster: Long,
        clusterSize: Int
    ): ByteArray {
        val out = ArrayList<Byte>()
        if (selfCluster != ROOT_CLUSTER) {
            val dots = ByteArray(64)
            writeDotEntries(dots, selfCluster, parentCluster)
            for (b in dots) out.add(b)
        }

        for (rec in records) {
            val checksum = shortNameChecksum(rec.name83)
            val lfnCount = (rec.longName.length + 12) / 13
            for (seq in lfnCount downTo 1) {
                val lfnEntry = ByteArray(32)
                lfnEntry[0] = (seq or if (seq == lfnCount) 0x40 else 0x00).toByte()
                lfnEntry[11] = 0x0F // LFN attribute
                lfnEntry[12] = 0x00
                lfnEntry[13] = checksum
                lfnEntry[26] = 0x00
                lfnEntry[27] = 0x00
                val startChar = (seq - 1) * 13
                val charOffsets = intArrayOf(1, 3, 5, 7, 9, 14, 16, 18, 20, 22, 24, 28, 30)
                for (k in 0 until 13) {
                    val idx = startChar + k
                    val code = when {
                        idx < rec.longName.length -> rec.longName[idx].code
                        idx == rec.longName.length -> 0x0000
                        else -> 0xFFFF
                    }
                    lfnEntry[charOffsets[k]] = (code and 0xFF).toByte()
                    lfnEntry[charOffsets[k] + 1] = ((code ushr 8) and 0xFF).toByte()
                }
                for (b in lfnEntry) out.add(b)
            }
            val shortBuf = ByteArray(32)
            writeShortEntryBytes(shortBuf, 0, rec.name83, rec.attr, rec.firstCluster, rec.sizeBytes)
            for (b in shortBuf) out.add(b)
        }
        val arr = out.toByteArray()
        val paddedLen = ((arr.size + clusterSize - 1) / clusterSize).coerceAtLeast(1) * clusterSize
        return arr.copyOf(paddedLen)
    }

    private fun writeShortEntryBytes(
        dst: ByteArray,
        off: Int,
        name83: ByteArray,
        attr: Int,
        cluster: Long,
        size: Long
    ) {
        System.arraycopy(name83, 0, dst, off, 11)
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

    private fun generateUnique83(longName: String, isDir: Boolean, existing: List<DirRecord>): ByteArray {
        val clean = longName.uppercase(Locale.US)
        val dotIdx = if (isDir) -1 else clean.lastIndexOf('.')
        val baseRaw = (if (dotIdx > 0) clean.substring(0, dotIdx) else clean)
            .filter { it in 'A'..'Z' || it in '0'..'9' || it == '_' || it == '-' }
            .ifEmpty { "FILE" }
        val extRaw = (if (dotIdx > 0 && dotIdx + 1 < clean.length) clean.substring(dotIdx + 1) else "")
            .filter { it in 'A'..'Z' || it in '0'..'9' }
            .take(3)

        var suffix = 1
        while (true) {
            val prefix = if (baseRaw.length <= 8 && suffix == 1) {
                baseRaw
            } else {
                val tag = "~$suffix"
                baseRaw.take(8 - tag.length) + tag
            }
            val candidate = ByteArray(11) { ' '.code.toByte() }
            for (i in prefix.indices) candidate[i] = prefix[i].code.toByte()
            for (i in extRaw.indices) candidate[8 + i] = extRaw[i].code.toByte()
            if (existing.none { it.name83.contentEquals(candidate) }) {
                return candidate
            }
            suffix++
        }
    }

    private fun shortNameChecksum(name83: ByteArray): Byte {
        var sum = 0
        for (i in 0 until 11) {
            sum = ((if ((sum and 1) != 0) 0x80 else 0) + (sum ushr 1) + (name83[i].toInt() and 0xFF)) and 0xFF
        }
        return sum.toByte()
    }

    private fun writeMbrTable(
        partStart: Long,
        sectorCount: Long,
        addOldBiosFixes: Boolean,
        rufusMbrBiosId: Boolean
    ) {
        val mbr = com.example.boot.BiosMbrAssembler.buildChainloadMbrSector(
            partStartLba = partStart,
            partSectorCount = sectorCount,
            partitionType = 0x0C,
            forceBiosDriveId = rufusMbrBiosId,
            addOldBiosFixes = addOldBiosFixes
        )
        device.writeSectors(0L, mbr)
    }

    private fun writeGptTables(partStart: Long, partEnd: Long, label: String) {
        // Protective MBR at LBA 0
        val mbr = ByteArray(512)
        val mbrBuf = ByteBuffer.wrap(mbr).order(ByteOrder.LITTLE_ENDIAN)
        mbr[446 + 4] = 0xEE.toByte() // GPT Protective
        mbrBuf.putInt(446 + 8, 1)
        val pmbrSectors = (totalBlocks - 1L).coerceAtMost(0xFFFFFFFFL).toInt()
        mbrBuf.putInt(446 + 12, pmbrSectors)
        mbr[510] = 0x55.toByte()
        mbr[511] = 0xAA.toByte()
        device.writeSectors(0L, mbr)

        // Build 128 GPT Partition Entries (16384 bytes = 32 sectors)
        val entriesBytes = ByteArray(128 * 128)
        // Microsoft Basic Data GUID (EBD0A0A2-B9E5-4433-87C0-68B6B72699C7)
        val basicDataGuid = uuidToMixedEndianBytes(UUID.fromString("EBD0A0A2-B9E5-4433-87C0-68B6B72699C7"))
        val uniquePartGuid = uuidToMixedEndianBytes(UUID.randomUUID())
        System.arraycopy(basicDataGuid, 0, entriesBytes, 0, 16)
        System.arraycopy(uniquePartGuid, 0, entriesBytes, 16, 16)
        val eb = ByteBuffer.wrap(entriesBytes).order(ByteOrder.LITTLE_ENDIAN)
        eb.putLong(32, partStart)
        eb.putLong(40, partEnd)
        eb.putLong(48, 0L)
        val nameChars = label.take(35)
        for (i in nameChars.indices) {
            eb.putShort(56 + i * 2, nameChars[i].code.toShort())
        }
        val entriesCrc = crc32(entriesBytes)
        val diskGuid = uuidToMixedEndianBytes(UUID.randomUUID())

        // Primary GPT Header (LBA 1) & Entries (LBA 2..33)
        val primaryHdr = buildGptHeader(
            currentLba = 1L,
            backupLba = totalBlocks - 1L,
            firstUsable = PART_START_LBA,
            lastUsable = partEnd,
            diskGuid = diskGuid,
            entriesLba = 2L,
            entriesCrc = entriesCrc
        )
        device.writeSectors(1L, primaryHdr)
        device.writeSectors(2L, entriesBytes)

        // Backup GPT Entries & Backup GPT Header at end of disk
        val backupEntriesLba = totalBlocks - 33L
        val backupHdr = buildGptHeader(
            currentLba = totalBlocks - 1L,
            backupLba = 1L,
            firstUsable = PART_START_LBA,
            lastUsable = partEnd,
            diskGuid = diskGuid,
            entriesLba = backupEntriesLba,
            entriesCrc = entriesCrc
        )
        device.writeSectors(backupEntriesLba, entriesBytes)
        device.writeSectors(totalBlocks - 1L, backupHdr)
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
        System.arraycopy("EFI PART".toByteArray(Charsets.US_ASCII), 0, hdr, 0, 8)
        bb.putInt(8, 0x00010000)
        bb.putInt(12, 92)
        bb.putInt(16, 0)
        bb.putLong(24, currentLba)
        bb.putLong(32, backupLba)
        bb.putLong(40, firstUsable)
        bb.putLong(48, lastUsable)
        System.arraycopy(diskGuid, 0, hdr, 56, 16)
        bb.putLong(72, entriesLba)
        bb.putInt(80, 128)
        bb.putInt(84, 128)
        bb.putInt(88, entriesCrc)
        val hdrCrc = crc32(hdr, 0, 92)
        bb.putInt(16, hdrCrc)
        return hdr
    }

    private fun writeFat32BootSectors(label: String) {
        val vbr = ByteArray(512)
        val bb = ByteBuffer.wrap(vbr).order(ByteOrder.LITTLE_ENDIAN)
        vbr[0] = 0xEB.toByte()
        vbr[1] = 0x58.toByte()
        vbr[2] = 0x90.toByte()
        System.arraycopy("MSDOS5.0".toByteArray(Charsets.US_ASCII), 0, vbr, 3, 8)
        bb.putShort(11, blockSize.toShort())
        vbr[13] = sectorsPerCluster.toByte()
        bb.putShort(14, RESERVED_SECTORS.toShort())
        vbr[16] = NUM_FATS.toByte()
        vbr[21] = 0xF8.toByte()
        bb.putShort(24, 63.toShort())
        bb.putShort(26, 255.toShort())
        bb.putInt(28, PART_START_LBA.toInt())
        bb.putInt(32, partSectorCount.toInt())
        bb.putInt(36, fatSizeSectors.toInt())
        bb.putShort(40, 0)
        bb.putShort(42, 0)
        bb.putInt(44, ROOT_CLUSTER.toInt())
        bb.putShort(48, 1) // FSInfo sector
        bb.putShort(50, 6) // Backup boot sector
        vbr[64] = 0x80.toByte()
        vbr[66] = 0x29.toByte()
        bb.putInt(67, (System.currentTimeMillis() and 0xFFFFFFFFL).toInt())
        val label11 = label.uppercase(Locale.US).padEnd(11, ' ').take(11).toByteArray(Charsets.US_ASCII)
        System.arraycopy(label11, 0, vbr, 71, 11)
        System.arraycopy("FAT32   ".toByteArray(Charsets.US_ASCII), 0, vbr, 82, 8)
        vbr[510] = 0x55.toByte()
        vbr[511] = 0xAA.toByte()

        device.writeSectors(PART_START_LBA, vbr)
        device.writeSectors(PART_START_LBA + 6L, vbr)
        updateFsInfo()
    }

    private fun updateFsInfo() {
        val fsi = ByteArray(512)
        val bb = ByteBuffer.wrap(fsi).order(ByteOrder.LITTLE_ENDIAN)
        bb.putInt(0, 0x41615252)
        bb.putInt(484, 0x61417272)
        val freeCount = (totalClusters - (nextFreeCluster - 2L)).coerceAtLeast(0L).toInt()
        bb.putInt(488, freeCount)
        bb.putInt(492, nextFreeCluster.toInt())
        fsi[510] = 0x55.toByte()
        fsi[511] = 0xAA.toByte()
        device.writeSectors(PART_START_LBA + 1L, fsi)
        device.writeSectors(PART_START_LBA + 7L, fsi)
    }

    private fun zeroRange(startLba: Long, sectorCount: Long) {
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
