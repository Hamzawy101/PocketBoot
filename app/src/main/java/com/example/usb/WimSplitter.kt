package com.example.usb

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.min

/**
 * Pure Kotlin MS-WIM splitter that validates and streams non-solid `install.wim` files > 4 GiB
 * into FAT32-compatible `install.swm`, `install2.swm`, ... parts without temp-file duplication.
 */
object WimSplitter {

    const val FAT32_MAX_FILE_BYTES = 4_294_967_295L
    const val DEFAULT_MAX_PART_BYTES = 3_800L * 1024L * 1024L // ~3.71 GiB per .swm part

    private val WIM_MAGIC = "MSWIM\u0000\u0000\u0000".toByteArray(Charsets.US_ASCII)
    private const val WIM_HEADER_SIZE = 208
    private const val RESHDR_DISK_SIZE = 50L

    private const val FLAG_HEADER_WRITE_IN_PROGRESS = 0x00000004
    private const val FLAG_HEADER_SPANNED = 0x00000008
    private const val FLAG_HEADER_COMPRESS_LZMS = 0x00080000

    private const val RESHDR_FLAG_FREE = 0x01
    private const val RESHDR_FLAG_METADATA = 0x02
    private const val RESHDR_FLAG_COMPRESSED = 0x04
    private const val RESHDR_FLAG_SOLID = 0x10

    data class ResHdrShort(
        val compressedSize: Long,
        val flags: Int,
        val offset: Long,
        val originalSize: Long
    )

    data class ResEntry(
        val index: Int,
        val shortHdr: ResHdrShort,
        val origPartNumber: Int,
        val refCount: Int,
        val sha1: ByteArray,
        var assignedPart: Int = 1,
        var newOffset: Long = 0L
    )

    data class WimPartPlan(
        val partNumber: Int,
        val fileName: String,
        val resourceIndices: List<Int>,
        val exactSizeBytes: Long
    )

    data class WimSplitPlan(
        val totalParts: Int,
        val parts: List<WimPartPlan>,
        val rawHeader: ByteArray,
        val entries: List<ResEntry>,
        val xmlBytes: ByteArray,
        val xmlFlags: Int,
        val xmlOrigSize: Long,
        val bootMetaEntryIndex: Int?,
        val extraBootMetaHdr: ResHdrShort?
    ) {
        val totalOutputBytes: Long get() = parts.sumOf { it.exactSizeBytes }
    }

    fun swmPartFileName(baseFileName: String, partNumber: Int): String {
        val stem = baseFileName.substringBeforeLast('.').ifBlank { "install" }
        return if (partNumber == 1) "$stem.swm" else "$stem$partNumber.swm"
    }

    fun planSplit(
        source: SeekableByteSource,
        baseFileName: String = "install.wim",
        maxPartBytes: Long = DEFAULT_MAX_PART_BYTES
    ): WimSplitPlan {
        require(maxPartBytes in (64L * 1024L)..FAT32_MAX_FILE_BYTES) {
            "Invalid maxPartBytes: $maxPartBytes"
        }
        if (source.size < WIM_HEADER_SIZE) {
            throw IllegalStateException("$baseFileName is truncated (${source.size} bytes).")
        }

        val rawHeader = source.readExact(0L, WIM_HEADER_SIZE)
        for (i in WIM_MAGIC.indices) {
            if (rawHeader[i] != WIM_MAGIC[i]) {
                throw IllegalStateException("$baseFileName does not have a valid MSWIM header.")
            }
        }
        val hb = ByteBuffer.wrap(rawHeader).order(ByteOrder.LITTLE_ENDIAN)
        val cbSize = hb.getInt(8)
        if (cbSize != WIM_HEADER_SIZE) {
            throw IllegalStateException("Unsupported WIM header size $cbSize in $baseFileName.")
        }
        val dwFlags = hb.getInt(16)
        val usPartNumber = hb.getShort(40).toInt() and 0xFFFF
        val usTotalParts = hb.getShort(42).toInt() and 0xFFFF
        if (usTotalParts > 1 || (dwFlags and FLAG_HEADER_SPANNED) != 0) {
            throw IllegalStateException("$baseFileName is already a spanned/split WIM (part $usPartNumber/$usTotalParts).")
        }
        if ((dwFlags and FLAG_HEADER_COMPRESS_LZMS) != 0) {
            throw IllegalStateException(
                "$baseFileName uses LZMS solid compression and cannot be split into .swm parts without full recompression."
            )
        }

        val rhOffsetTable = parseResHdrShort(rawHeader, 48)
        val rhXmlData = parseResHdrShort(rawHeader, 72)
        val rhBootMetadata = parseResHdrShort(rawHeader, 96)

        if (rhOffsetTable.compressedSize <= 0L || rhOffsetTable.compressedSize % RESHDR_DISK_SIZE != 0L) {
            throw IllegalStateException("Invalid WIM lookup table in $baseFileName (size=${rhOffsetTable.compressedSize}).")
        }
        if ((rhOffsetTable.flags and RESHDR_FLAG_COMPRESSED) != 0) {
            throw IllegalStateException("Compressed WIM offset table is not supported in $baseFileName.")
        }
        if (rhOffsetTable.compressedSize > 128L * 1024L * 1024L) {
            throw IllegalStateException("WIM lookup table too large (${rhOffsetTable.compressedSize} bytes).")
        }

        val tableBytes = source.readExact(rhOffsetTable.offset, rhOffsetTable.compressedSize.toInt())
        val entryCount = (rhOffsetTable.compressedSize / RESHDR_DISK_SIZE).toInt()
        val entries = ArrayList<ResEntry>(entryCount)

        for (i in 0 until entryCount) {
            val off = i * RESHDR_DISK_SIZE.toInt()
            val sh = parseResHdrShort(tableBytes, off)
            if ((sh.flags and RESHDR_FLAG_FREE) != 0 || sh.compressedSize == 0L) continue
            if ((sh.flags and RESHDR_FLAG_SOLID) != 0) {
                throw IllegalStateException(
                    "$baseFileName contains solid-compressed resource blocks and cannot be split into .swm parts without recompression."
                )
            }
            val tb = ByteBuffer.wrap(tableBytes, off, RESHDR_DISK_SIZE.toInt()).slice().order(ByteOrder.LITTLE_ENDIAN)
            val partNum = tb.getShort(24).toInt() and 0xFFFF
            val refCount = tb.getInt(26)
            val sha1 = tableBytes.copyOfRange(off + 30, off + 50)
            entries.add(ResEntry(entries.size, sh, partNum, refCount, sha1))
        }

        val xmlBytes = if (rhXmlData.compressedSize > 0L && rhXmlData.compressedSize <= 32L * 1024L * 1024L) {
            source.readExact(rhXmlData.offset, rhXmlData.compressedSize.toInt())
        } else {
            ByteArray(0)
        }

        val bootMetaEntryIdx = if (rhBootMetadata.compressedSize > 0L) {
            entries.indexOfFirst {
                it.shortHdr.offset == rhBootMetadata.offset &&
                    it.shortHdr.compressedSize == rhBootMetadata.compressedSize
            }.takeIf { it >= 0 }
        } else null
        val extraBootMeta = if (rhBootMetadata.compressedSize > 0L && bootMetaEntryIdx == null) rhBootMetadata else null

        val allLookupBytes = entries.size.toLong() * RESHDR_DISK_SIZE
        val part1Overhead = WIM_HEADER_SIZE.toLong() + allLookupBytes + xmlBytes.size.toLong() + (extraBootMeta?.compressedSize ?: 0L)
        if (part1Overhead > maxPartBytes) {
            throw IllegalStateException(
                "$baseFileName metadata + lookup table ($part1Overhead bytes) exceeds FAT32 split part limit ($maxPartBytes bytes)."
            )
        }

        val metadataEntries = entries.filter { (it.shortHdr.flags and RESHDR_FLAG_METADATA) != 0 }
        val dataEntries = entries.filter { (it.shortHdr.flags and RESHDR_FLAG_METADATA) == 0 }

        val metadataTotal = metadataEntries.sumOf { it.shortHdr.compressedSize }
        if (part1Overhead + metadataTotal > maxPartBytes) {
            throw IllegalStateException(
                "$baseFileName image metadata (${part1Overhead + metadataTotal} bytes) exceeds FAT32 split part limit."
            )
        }

        val partResourceLists = ArrayList<MutableList<Int>>()
        // Part 1 starts with all metadata entries
        val part1List = mutableListOf<Int>()
        var part1DataUsed = metadataTotal
        metadataEntries.forEach {
            it.assignedPart = 1
            part1List.add(it.index)
        }
        partResourceLists.add(part1List)

        var currentPart = 1
        var currentList = part1List
        var currentFixedOverhead = part1Overhead
        var currentDataBytes = part1DataUsed

        for (entry in dataEntries) {
            val sz = entry.shortHdr.compressedSize
            val singleMinSize = WIM_HEADER_SIZE.toLong() + RESHDR_DISK_SIZE + xmlBytes.size.toLong() + sz
            if (singleMinSize > FAT32_MAX_FILE_BYTES) {
                throw IllegalStateException(
                    "A single resource inside $baseFileName (${formatBytes(sz)}) exceeds FAT32's 4 GiB file limit and cannot be split."
                )
            }
            val projectedPartBytes = if (currentPart == 1) {
                currentFixedOverhead + currentDataBytes + sz
            } else {
                WIM_HEADER_SIZE.toLong() + (currentList.size + 1L) * RESHDR_DISK_SIZE + xmlBytes.size.toLong() + currentDataBytes + sz
            }
            if (projectedPartBytes <= maxPartBytes) {
                entry.assignedPart = currentPart
                currentList.add(entry.index)
                currentDataBytes += sz
            } else {
                currentPart++
                currentList = mutableListOf(entry.index)
                partResourceLists.add(currentList)
                entry.assignedPart = currentPart
                currentDataBytes = sz
            }
        }

        // Compute deterministic offsets inside every .swm part
        val totalParts = partResourceLists.size
        val partPlans = ArrayList<WimPartPlan>(totalParts)
        for (pIdx in 0 until totalParts) {
            val pNum = pIdx + 1
            val resIndices = partResourceLists[pIdx]
            var cursor = WIM_HEADER_SIZE.toLong()
            if (pNum == 1 && extraBootMeta != null) {
                cursor += extraBootMeta.compressedSize
            }
            for (idx in resIndices) {
                val e = entries[idx]
                e.newOffset = cursor
                cursor += e.shortHdr.compressedSize
            }
            val lookupBytesInThisPart = if (pNum == 1) {
                entries.size.toLong() * RESHDR_DISK_SIZE
            } else {
                resIndices.size.toLong() * RESHDR_DISK_SIZE
            }
            val exactSize = cursor + lookupBytesInThisPart + xmlBytes.size.toLong()
            if (exactSize > FAT32_MAX_FILE_BYTES) {
                throw IllegalStateException("Planned split part $pNum exceeds FAT32 4 GiB limit ($exactSize bytes).")
            }
            partPlans.add(
                WimPartPlan(
                    partNumber = pNum,
                    fileName = swmPartFileName(baseFileName, pNum),
                    resourceIndices = resIndices,
                    exactSizeBytes = exactSize
                )
            )
        }

        return WimSplitPlan(
            totalParts = totalParts,
            parts = partPlans,
            rawHeader = rawHeader,
            entries = entries,
            xmlBytes = xmlBytes,
            xmlFlags = rhXmlData.flags,
            xmlOrigSize = rhXmlData.originalSize,
            bootMetaEntryIndex = bootMetaEntryIdx,
            extraBootMetaHdr = extraBootMeta
        )
    }

    fun streamPart(
        source: SeekableByteSource,
        plan: WimSplitPlan,
        part: WimPartPlan,
        chunkSize: Int = 65536,
        emit: (ByteArray, Int) -> Unit
    ) {
        val header = plan.rawHeader.copyOf()
        val hb = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
        val origFlags = hb.getInt(16)
        val newFlags = (origFlags and FLAG_HEADER_WRITE_IN_PROGRESS.inv()) or FLAG_HEADER_SPANNED
        hb.putInt(16, newFlags)
        hb.putShort(40, part.partNumber.toShort())
        hb.putShort(42, plan.totalParts.toShort())

        var dataEnd = WIM_HEADER_SIZE.toLong()
        if (part.partNumber == 1 && plan.extraBootMetaHdr != null) {
            dataEnd += plan.extraBootMetaHdr.compressedSize
        }
        for (idx in part.resourceIndices) {
            dataEnd += plan.entries[idx].shortHdr.compressedSize
        }

        val lookupEntries = if (part.partNumber == 1) {
            plan.entries
        } else {
            part.resourceIndices.map { plan.entries[it] }
        }
        val lookupSize = lookupEntries.size.toLong() * RESHDR_DISK_SIZE
        val xmlOffset = dataEnd + lookupSize

        // rhOffsetTable (48..71)
        writeResHdrShort(header, 48, lookupSize, 0, dataEnd, lookupSize)
        // rhXmlData (72..95)
        if (plan.xmlBytes.isNotEmpty()) {
            writeResHdrShort(header, 72, plan.xmlBytes.size.toLong(), plan.xmlFlags, xmlOffset, plan.xmlOrigSize)
        } else {
            writeResHdrShort(header, 72, 0L, 0, 0L, 0L)
        }

        // rhBootMetadata (96..119) & dwBootIndex (120..123)
        if (part.partNumber == 1) {
            val bootIdxEntry = plan.bootMetaEntryIndex?.let { plan.entries[it] }
            if (bootIdxEntry != null) {
                writeResHdrShort(
                    header,
                    96,
                    bootIdxEntry.shortHdr.compressedSize,
                    bootIdxEntry.shortHdr.flags,
                    bootIdxEntry.newOffset,
                    bootIdxEntry.shortHdr.originalSize
                )
            } else if (plan.extraBootMetaHdr != null) {
                writeResHdrShort(
                    header,
                    96,
                    plan.extraBootMetaHdr.compressedSize,
                    plan.extraBootMetaHdr.flags,
                    WIM_HEADER_SIZE.toLong(),
                    plan.extraBootMetaHdr.originalSize
                )
            }
        } else {
            writeResHdrShort(header, 96, 0L, 0, 0L, 0L)
            hb.putInt(120, 0)
        }
        // Clear integrity table (124..147)
        writeResHdrShort(header, 124, 0L, 0, 0L, 0L)

        // 1. Emit 208-byte Header
        emit(header, header.size)

        // 2. Stream resource blobs verbatim
        val copyBuf = ByteArray(chunkSize)
        if (part.partNumber == 1 && plan.extraBootMetaHdr != null) {
            copySourceSlice(source, plan.extraBootMetaHdr.offset, plan.extraBootMetaHdr.compressedSize, copyBuf, emit)
        }
        for (idx in part.resourceIndices) {
            val entry = plan.entries[idx]
            copySourceSlice(source, entry.shortHdr.offset, entry.shortHdr.compressedSize, copyBuf, emit)
        }

        // 3. Emit Lookup Table entries (50 bytes each)
        val tableBuf = ByteArray((lookupEntries.size * RESHDR_DISK_SIZE.toInt()).coerceAtLeast(0))
        for (i in lookupEntries.indices) {
            val entry = lookupEntries[i]
            val off = i * RESHDR_DISK_SIZE.toInt()
            writeResHdrShort(
                tableBuf,
                off,
                entry.shortHdr.compressedSize,
                entry.shortHdr.flags,
                entry.newOffset,
                entry.shortHdr.originalSize
            )
            val eb = ByteBuffer.wrap(tableBuf, off, RESHDR_DISK_SIZE.toInt()).slice().order(ByteOrder.LITTLE_ENDIAN)
            eb.putShort(24, entry.assignedPart.toShort())
            eb.putInt(26, entry.refCount)
            entry.sha1.copyInto(tableBuf, off + 30)
        }
        if (tableBuf.isNotEmpty()) emit(tableBuf, tableBuf.size)

        // 4. Emit XML metadata
        if (plan.xmlBytes.isNotEmpty()) {
            emit(plan.xmlBytes, plan.xmlBytes.size)
        }
    }

    private fun copySourceSlice(
        source: SeekableByteSource,
        startOffset: Long,
        length: Long,
        buf: ByteArray,
        emit: (ByteArray, Int) -> Unit
    ) {
        var remaining = length
        var pos = startOffset
        while (remaining > 0L) {
            val toRead = min(remaining, buf.size.toLong()).toInt()
            val n = source.readAt(pos, buf, 0, toRead)
            if (n <= 0) throw IllegalStateException("Unexpected EOF copying WIM resource at offset $pos")
            emit(buf, n)
            pos += n
            remaining -= n
        }
    }

    private fun parseResHdrShort(buf: ByteArray, off: Int): ResHdrShort {
        val bb = ByteBuffer.wrap(buf, off, 24).slice().order(ByteOrder.LITTLE_ENDIAN)
        val sizeAndFlags = bb.getLong(0)
        val flags = ((sizeAndFlags ushr 56) and 0xFFL).toInt()
        val size = sizeAndFlags and 0x00FFFFFFFFFFFFFFL
        val offset = bb.getLong(8)
        val origSize = bb.getLong(16)
        return ResHdrShort(size, flags, offset, origSize)
    }

    private fun writeResHdrShort(
        dst: ByteArray,
        off: Int,
        compressedSize: Long,
        flags: Int,
        offset: Long,
        originalSize: Long
    ) {
        val sizeAndFlags = (compressedSize and 0x00FFFFFFFFFFFFFFL) or ((flags.toLong() and 0xFFL) shl 56)
        val bb = ByteBuffer.wrap(dst, off, 24).slice().order(ByteOrder.LITTLE_ENDIAN)
        bb.putLong(0, sizeAndFlags)
        bb.putLong(8, offset)
        bb.putLong(16, originalSize)
    }
}
