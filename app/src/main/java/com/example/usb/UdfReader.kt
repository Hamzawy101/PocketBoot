package com.example.usb

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import kotlin.math.min

/**
 * Pure Kotlin ECMA-167 / OSTA UDF (1.02 / 2.01 / 2.50 / 2.60) reader over FileChannel.
 * Parses Anchor Volume Descriptor Pointer, Volume Descriptor Sequence, Partition Maps
 * (Type 1 Physical & Type 2 Metadata Partition), File Set Descriptor, File Entries (FE/EFE),
 * short/long/extended allocation descriptors, continuation extents, and >4 GiB multi-extent files.
 */
class UdfReader(private val channel: FileChannel) : OpticalImageReader {

    companion object {
        private const val SECTOR_SIZE = 2048L
        private const val TAG_PVD = 1
        private const val TAG_AVDP = 2
        private const val TAG_PARTITION = 5
        private const val TAG_LVD = 6
        private const val TAG_TD = 8
        private const val TAG_FSD = 256
        private const val TAG_FID = 257
        private const val TAG_AED = 258
        private const val TAG_FE = 261
        private const val TAG_EFE = 266
    }

    private data class PartitionDescriptorInfo(
        val partitionNumber: Int,
        val startLba: Long,
        val lengthBlocks: Long
    )

    private sealed class PartitionMapTarget {
        data class Physical(val physicalPartitionNumber: Int) : PartitionMapTarget()
        data class Metadata(
            val physicalPartitionNumber: Int,
            val metadataFileBlock: Long
        ) : PartitionMapTarget()
    }

    private data class LongAd(
        val lengthBytes: Long,
        val extentType: Int,
        val blockNum: Long,
        val partitionRef: Int
    )

    private data class ParsedFileEntry(
        val fileType: Int,
        val infoLength: Long,
        val extents: List<OpticalFileExtent>,
        val inlineData: ByteArray?
    )

    override var volumeId: String = ""
        private set

    override val formatName: String = "UDF (ECMA-167)"

    private var logicalBlockSize: Long = SECTOR_SIZE
    private val partitions = HashMap<Int, PartitionDescriptorInfo>()
    private val partitionMaps = ArrayList<PartitionMapTarget>()
    private val metadataExtentsCache = HashMap<Int, List<OpticalFileExtent>>()
    private var rootIcb: LongAd? = null

    override fun open(): Boolean {
        partitions.clear()
        partitionMaps.clear()
        metadataExtentsCache.clear()
        rootIcb = null

        val fileSize = runCatching { channel.size() }.getOrDefault(0L)
        if (fileSize < 257L * SECTOR_SIZE) return false

        val totalSectors = fileSize / SECTOR_SIZE
        val avdpCandidates = listOf(256L, totalSectors - 257L, totalSectors - 1L)
            .filter { it >= 0L && (it + 1L) * SECTOR_SIZE <= fileSize }

        var mainVdsLoc = -1L
        var mainVdsLen = 0L
        for (candLba in avdpCandidates) {
            val sec = readPhysicalSectors(candLba, 1)
            if (readTagId(sec) == TAG_AVDP) {
                val bb = ByteBuffer.wrap(sec).order(ByteOrder.LITTLE_ENDIAN)
                mainVdsLen = bb.getInt(16).toLong() and 0xFFFFFFFFL
                mainVdsLoc = bb.getInt(20).toLong() and 0xFFFFFFFFL
                if (mainVdsLen > 0L && mainVdsLoc > 0L) break
            }
        }
        if (mainVdsLoc <= 0L || mainVdsLen <= 0L) return false

        val vdsSectors = ((mainVdsLen + SECTOR_SIZE - 1L) / SECTOR_SIZE).toInt().coerceIn(1, 256)
        var fsdLoc: LongAd? = null
        var pvdVolId = ""
        var lvdVolId = ""

        for (i in 0 until vdsSectors) {
            val sec = readPhysicalSectors(mainVdsLoc + i.toLong(), 1)
            when (readTagId(sec)) {
                TAG_TD -> break
                TAG_PVD -> {
                    pvdVolId = decodeOstaDString(sec, 24, 32).trim()
                }
                TAG_PARTITION -> {
                    val bb = ByteBuffer.wrap(sec).order(ByteOrder.LITTLE_ENDIAN)
                    val partNum = bb.getShort(22).toInt() and 0xFFFF
                    val startLba = bb.getInt(188).toLong() and 0xFFFFFFFFL
                    val lengthBlocks = bb.getInt(192).toLong() and 0xFFFFFFFFL
                    partitions[partNum] = PartitionDescriptorInfo(partNum, startLba, lengthBlocks)
                }
                TAG_LVD -> {
                    val bb = ByteBuffer.wrap(sec).order(ByteOrder.LITTLE_ENDIAN)
                    lvdVolId = decodeOstaDString(sec, 84, 128).trim()
                    val blkSize = bb.getInt(212).toLong() and 0xFFFFFFFFL
                    if (blkSize in 512L..65536L) logicalBlockSize = blkSize
                    fsdLoc = parseLongAd(sec, 248)
                    val mapTableLen = bb.getInt(264).coerceIn(0, 1500)
                    val numMaps = bb.getInt(268).coerceIn(0, 32)
                    parsePartitionMaps(sec, 440, mapTableLen, numMaps)
                }
            }
        }

        if (partitions.isEmpty() || fsdLoc == null) return false
        volumeId = lvdVolId.ifBlank { pvdVolId }

        val fsdBytes = readLogicalExtent(fsdLoc.partitionRef, fsdLoc.blockNum, logicalBlockSize.toInt())
        if (readTagId(fsdBytes) != TAG_FSD) return false
        val rootAd = parseLongAd(fsdBytes, 400)
        if (rootAd.lengthBytes == 0L) return false
        rootIcb = rootAd
        return true
    }

    override fun listAllEntries(maxEntries: Int): List<OpticalFileEntry> {
        val root = rootIcb ?: return emptyList()
        val result = ArrayList<OpticalFileEntry>()
        val queue = ArrayDeque<Pair<String, LongAd>>()
        queue.add("" to root)

        while (queue.isNotEmpty() && result.size < maxEntries) {
            val (dirPath, dirIcb) = queue.removeFirst()
            val dirEntry = readFileEntry(dirIcb) ?: continue
            if (dirEntry.fileType != 4) continue // 4 = directory

            val dirBytes = readEntryBytes(dirEntry, maxBytes = 16 * 1024 * 1024)
            var off = 0
            while (off + 38 <= dirBytes.size && result.size < maxEntries) {
                val tag = readTagId(dirBytes, off)
                if (tag != TAG_FID) break
                val characteristics = dirBytes[off + 18].toInt() and 0xFF
                val idLen = dirBytes[off + 19].toInt() and 0xFF
                val childIcb = parseLongAd(dirBytes, off + 20)
                val implUseLen = ((dirBytes[off + 36].toInt() and 0xFF) or
                    ((dirBytes[off + 37].toInt() and 0xFF) shl 8))
                val nameStart = off + 38 + implUseLen
                val totalLen = 38 + implUseLen + idLen
                val paddedLen = ((totalLen + 3) / 4) * 4
                if (off + totalLen > dirBytes.size) break

                val isDeleted = (characteristics and 0x04) != 0
                val isParent = (characteristics and 0x08) != 0
                val isDir = (characteristics and 0x02) != 0

                if (!isDeleted && !isParent && idLen > 0) {
                    val name = decodeOstaCs0(dirBytes, nameStart, idLen).trim('\u0000')
                    if (name.isNotEmpty() && name != "." && name != "..") {
                        val fullPath = if (dirPath.isEmpty()) name else "$dirPath/$name"
                        val childFe = readFileEntry(childIcb)
                        if (childFe != null) {
                            val optEntry = OpticalFileEntry(
                                fullPath = fullPath,
                                name = name,
                                isDirectory = isDir || childFe.fileType == 4,
                                sizeBytes = childFe.infoLength,
                                extents = childFe.extents,
                                inlineData = childFe.inlineData
                            )
                            result.add(optEntry)
                            if (optEntry.isDirectory) {
                                queue.add(fullPath to childIcb)
                            }
                        }
                    }
                }
                off += paddedLen.coerceAtLeast(4)
            }
        }
        return result
    }

    override fun streamFile(entry: OpticalFileEntry, chunkSize: Int, onChunk: (ByteArray, Int) -> Unit) {
        if (entry.isDirectory || entry.sizeBytes <= 0L) return
        val source = openSeekableSource(entry)
        val buf = ByteArray(chunkSize)
        var pos = 0L
        while (pos < entry.sizeBytes) {
            val n = source.readAt(pos, buf, 0, chunkSize)
            if (n <= 0) break
            onChunk(buf, n)
            pos += n
        }
    }

    override fun openSeekableSource(entry: OpticalFileEntry): SeekableByteSource {
        return ExtentSeekableSource(channel, entry.sizeBytes, entry.extents, entry.inlineData)
    }

    private fun parsePartitionMaps(sec: ByteArray, tableStart: Int, tableLen: Int, numMaps: Int) {
        var pos = tableStart
        val end = min(sec.size, tableStart + tableLen)
        repeat(numMaps) {
            if (pos + 2 > end) return
            val mapType = sec[pos].toInt() and 0xFF
            val mapLen = sec[pos + 1].toInt() and 0xFF
            if (mapLen <= 0 || pos + mapLen > end) return

            if (mapType == 1 && mapLen >= 6) {
                val partNum = (sec[pos + 4].toInt() and 0xFF) or ((sec[pos + 5].toInt() and 0xFF) shl 8)
                partitionMaps.add(PartitionMapTarget.Physical(partNum))
            } else if (mapType == 2 && mapLen >= 64) {
                val partTypeId = String(sec, pos + 5, 23, Charsets.US_ASCII).trim('\u0000')
                val bb = ByteBuffer.wrap(sec, pos, mapLen).slice().order(ByteOrder.LITTLE_ENDIAN)
                val partNum = bb.getShort(38).toInt() and 0xFFFF
                if (partTypeId.contains("Metadata")) {
                    val metaFileBlock = bb.getInt(40).toLong() and 0xFFFFFFFFL
                    partitionMaps.add(PartitionMapTarget.Metadata(partNum, metaFileBlock))
                } else {
                    // Fallback physical partition number for Sparable/Virtual Type 2
                    val fallbackPartNum = bb.getShort(38).toInt() and 0xFFFF
                    partitionMaps.add(PartitionMapTarget.Physical(fallbackPartNum))
                }
            }
            pos += mapLen
        }
    }

    private fun resolvePhysicalByteOffset(partitionRef: Int, blockNum: Long): Long {
        val target = partitionMaps.getOrNull(partitionRef)
            ?: PartitionMapTarget.Physical(partitionRef)
        return when (target) {
            is PartitionMapTarget.Physical -> {
                val p = partitions[target.physicalPartitionNumber]
                    ?: partitions.values.firstOrNull()
                    ?: throw IllegalStateException("Missing UDF partition $partitionRef")
                (p.startLba + blockNum) * logicalBlockSize
            }
            is PartitionMapTarget.Metadata -> {
                val metaExtents = metadataExtentsCache.getOrPut(partitionRef) {
                    val p = partitions[target.physicalPartitionNumber]
                        ?: throw IllegalStateException("Missing backing UDF partition ${target.physicalPartitionNumber}")
                    val feBytes = readBytesAt((p.startLba + target.metadataFileBlock) * logicalBlockSize, logicalBlockSize.toInt())
                    val fe = parseFileEntryBytes(feBytes, target.physicalPartitionNumber, physicalDirect = true)
                        ?: throw IllegalStateException("Invalid UDF Metadata File Entry")
                    fe.extents
                }
                val targetMetaByte = blockNum * logicalBlockSize
                var acc = 0L
                for (ext in metaExtents) {
                    if (targetMetaByte < acc + ext.lengthBytes) {
                        return ext.byteOffset + (targetMetaByte - acc)
                    }
                    acc += ext.lengthBytes
                }
                throw IllegalStateException("UDF metadata block $blockNum out of metadata file range")
            }
        }
    }

    private fun readLogicalExtent(partitionRef: Int, blockNum: Long, len: Int): ByteArray {
        val byteOffset = resolvePhysicalByteOffset(partitionRef, blockNum)
        return readBytesAt(byteOffset, len)
    }

    private fun readFileEntry(icb: LongAd): ParsedFileEntry? {
        val bytes = readLogicalExtent(icb.partitionRef, icb.blockNum, logicalBlockSize.toInt())
        return parseFileEntryBytes(bytes, icb.partitionRef, physicalDirect = false)
    }

    private fun parseFileEntryBytes(
        bytes: ByteArray,
        defaultPartRef: Int,
        physicalDirect: Boolean
    ): ParsedFileEntry? {
        val tag = readTagId(bytes)
        if (tag != TAG_FE && tag != TAG_EFE) return null

        val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val fileType = bytes[16 + 11].toInt() and 0xFF
        val icbFlags = bb.getShort(16 + 18).toInt() and 0xFFFF
        val adType = icbFlags and 0x07
        val infoLength = bb.getLong(56)

        val eaLenOffset = if (tag == TAG_FE) 168 else 208
        val adLenOffset = if (tag == TAG_FE) 172 else 212
        val adBaseOffset = if (tag == TAG_FE) 176 else 216
        val eaLen = bb.getInt(eaLenOffset)
        val adLen = bb.getInt(adLenOffset)
        val adStart = adBaseOffset + eaLen
        if (adStart < 0 || adStart > bytes.size) return null

        if (adType == 3) {
            val inlineLen = min(infoLength.toInt().coerceAtLeast(0), (bytes.size - adStart).coerceAtLeast(0))
            val inline = bytes.copyOfRange(adStart, adStart + inlineLen)
            return ParsedFileEntry(fileType, infoLength, emptyList(), inline)
        }

        val extents = ArrayList<OpticalFileExtent>()
        parseAllocationDescriptors(
            adSource = bytes,
            startOffset = adStart,
            length = min(adLen, bytes.size - adStart),
            adType = adType,
            defaultPartRef = defaultPartRef,
            physicalDirect = physicalDirect,
            outExtents = extents
        )
        return ParsedFileEntry(fileType, infoLength, extents, null)
    }

    private fun parseAllocationDescriptors(
        adSource: ByteArray,
        startOffset: Int,
        length: Int,
        adType: Int,
        defaultPartRef: Int,
        physicalDirect: Boolean,
        outExtents: MutableList<OpticalFileExtent>
    ) {
        val step = when (adType) {
            0 -> 8   // short_ad
            1 -> 16  // long_ad
            2 -> 20  // ext_ad
            else -> return
        }
        var off = startOffset
        val end = min(adSource.size, startOffset + length)
        val bb = ByteBuffer.wrap(adSource).order(ByteOrder.LITTLE_ENDIAN)

        while (off + step <= end) {
            val rawLen = bb.getInt(off).toLong() and 0xFFFFFFFFL
            val extType = ((rawLen ushr 30) and 0x3L).toInt()
            val byteLen = rawLen and 0x3FFFFFFFL
            if (byteLen == 0L) break

            val blockNum: Long
            val partRef: Int
            when (adType) {
                0 -> {
                    blockNum = bb.getInt(off + 4).toLong() and 0xFFFFFFFFL
                    partRef = defaultPartRef
                }
                1 -> {
                    blockNum = bb.getInt(off + 4).toLong() and 0xFFFFFFFFL
                    partRef = bb.getShort(off + 8).toInt() and 0xFFFF
                }
                else -> {
                    blockNum = bb.getInt(off + 12).toLong() and 0xFFFFFFFFL
                    partRef = bb.getShort(off + 16).toInt() and 0xFFFF
                }
            }

            if (extType == 3) {
                // Continuation extent (Allocation Extent Descriptor tag 258)
                val nextAdBlock = if (physicalDirect) {
                    val p = partitions[partRef] ?: break
                    readBytesAt((p.startLba + blockNum) * logicalBlockSize, byteLen.toInt().coerceAtMost(65536))
                } else {
                    readLogicalExtent(partRef, blockNum, byteLen.toInt().coerceAtMost(65536))
                }
                if (readTagId(nextAdBlock) == TAG_AED && nextAdBlock.size >= 24) {
                    val aedBb = ByteBuffer.wrap(nextAdBlock).order(ByteOrder.LITTLE_ENDIAN)
                    val aedLen = aedBb.getInt(20)
                    parseAllocationDescriptors(
                        adSource = nextAdBlock,
                        startOffset = 24,
                        length = min(aedLen, nextAdBlock.size - 24),
                        adType = adType,
                        defaultPartRef = partRef,
                        physicalDirect = physicalDirect,
                        outExtents = outExtents
                    )
                }
                break
            } else {
                val isSparse = (extType == 1 || extType == 2)
                val byteOffset = if (isSparse) {
                    0L
                } else if (physicalDirect) {
                    val p = partitions[partRef]
                        ?: throw IllegalStateException("Missing UDF partition $partRef")
                    (p.startLba + blockNum) * logicalBlockSize
                } else {
                    resolvePhysicalByteOffset(partRef, blockNum)
                }
                outExtents.add(OpticalFileExtent(byteOffset, byteLen, isSparse))
            }
            off += step
        }
    }

    private fun readEntryBytes(entry: ParsedFileEntry, maxBytes: Int): ByteArray {
        val target = min(entry.infoLength, maxBytes.toLong()).toInt()
        if (entry.inlineData != null) {
            return entry.inlineData.copyOf(min(target, entry.inlineData.size))
        }
        val out = ByteArray(target)
        val src = ExtentSeekableSource(channel, entry.infoLength, entry.extents, null)
        var done = 0
        while (done < target) {
            val n = src.readAt(done.toLong(), out, done, target - done)
            if (n <= 0) break
            done += n
        }
        return if (done == target) out else out.copyOf(done)
    }

    private fun parseLongAd(buf: ByteArray, offset: Int): LongAd {
        val bb = ByteBuffer.wrap(buf, offset, 16).slice().order(ByteOrder.LITTLE_ENDIAN)
        val rawLen = bb.getInt(0).toLong() and 0xFFFFFFFFL
        val extType = ((rawLen ushr 30) and 0x3L).toInt()
        val lenBytes = rawLen and 0x3FFFFFFFL
        val blockNum = bb.getInt(4).toLong() and 0xFFFFFFFFL
        val partRef = bb.getShort(8).toInt() and 0xFFFF
        return LongAd(lenBytes, extType, blockNum, partRef)
    }

    private fun readTagId(buf: ByteArray, offset: Int = 0): Int {
        if (offset + 16 > buf.size) return -1
        return (buf[offset].toInt() and 0xFF) or ((buf[offset + 1].toInt() and 0xFF) shl 8)
    }

    private fun decodeOstaDString(buf: ByteArray, offset: Int, fieldLen: Int): String {
        if (offset + fieldLen > buf.size || fieldLen < 2) return ""
        val actualLen = (buf[offset + fieldLen - 1].toInt() and 0xFF).coerceAtMost(fieldLen - 1)
        return decodeOstaCs0(buf, offset, actualLen)
    }

    private fun decodeOstaCs0(buf: ByteArray, offset: Int, len: Int): String {
        if (len <= 0 || offset + len > buf.size) return ""
        val compressionId = buf[offset].toInt() and 0xFF
        val dataStart = offset + 1
        val dataLen = len - 1
        if (dataLen <= 0) return ""
        return when (compressionId) {
            8 -> String(buf, dataStart, dataLen, Charsets.ISO_8859_1)
            16 -> String(buf, dataStart, dataLen and 0xFFFE, Charsets.UTF_16BE)
            else -> String(buf, dataStart, dataLen, Charsets.US_ASCII)
        }
    }

    private fun readPhysicalSectors(lba: Long, count: Int): ByteArray {
        return readBytesAt(lba * SECTOR_SIZE, count * SECTOR_SIZE.toInt())
    }

    private fun readBytesAt(offset: Long, len: Int): ByteArray {
        val out = ByteArray(len)
        val bb = ByteBuffer.wrap(out)
        var pos = offset
        while (bb.hasRemaining()) {
            val n = channel.read(bb, pos)
            if (n < 0) break
            pos += n
        }
        return if (bb.hasRemaining()) out.copyOf(bb.position()) else out
    }
}
