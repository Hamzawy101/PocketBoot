package com.example.usb

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import java.util.Locale

/**
 * Pure Kotlin ISO9660 (ECMA-119 + Joliet UTF-16BE) reader over FileChannel.
 * Used to inspect OS installation ISOs (Linux & Windows) and stream files for UEFI FAT32 deployment.
 */
class Iso9660Reader(private val channel: FileChannel) : OpticalImageReader {

    data class IsoEntry(
        val fullPath: String,
        val name: String,
        val isDirectory: Boolean,
        val extentLba: Long,
        val sizeBytes: Long
    ) {
        fun toOpticalEntry(): OpticalFileEntry = OpticalFileEntry(
            fullPath = fullPath,
            name = name,
            isDirectory = isDirectory,
            sizeBytes = sizeBytes,
            extents = if (!isDirectory && sizeBytes > 0L) {
                listOf(OpticalFileExtent(extentLba * SECTOR_SIZE, sizeBytes))
            } else {
                emptyList()
            }
        )
    }

    companion object {
        private const val SECTOR_SIZE = 2048L
    }

    override var volumeId: String = ""
        private set

    override val formatName: String
        get() = if (isJoliet) "ISO9660/Joliet" else "ISO9660"

    private var rootExtentLba: Long = 0L
    private var rootSizeBytes: Long = 0L
    private var isJoliet: Boolean = false

    override fun open(): Boolean {
        val sector = ByteBuffer.allocate(SECTOR_SIZE.toInt())
        var pvdRootLba = 0L
        var pvdRootSize = 0L
        var pvdVolId = ""

        var jolietRootLba = 0L
        var jolietRootSize = 0L
        var jolietVolId = ""

        for (lba in 16L..32L) {
            sector.clear()
            val pos = lba * SECTOR_SIZE
            if (pos + SECTOR_SIZE > channel.size()) break
            channel.position(pos)
            if (readFully(sector) < SECTOR_SIZE) break
            val arr = sector.array()
            val type = arr[0].toInt() and 0xFF
            val stdId = String(arr, 1, 5, Charsets.US_ASCII)
            if (stdId != "CD001") break

            if (type == 1) {
                pvdVolId = String(arr, 40, 32, Charsets.US_ASCII).trim()
                val bb = ByteBuffer.wrap(arr).order(ByteOrder.LITTLE_ENDIAN)
                pvdRootLba = bb.getInt(156 + 2).toLong() and 0xFFFFFFFFL
                pvdRootSize = bb.getInt(156 + 10).toLong() and 0xFFFFFFFFL
            } else if (type == 2) {
                val esc0 = arr[88].toInt() and 0xFF
                val esc1 = arr[89].toInt() and 0xFF
                val esc2 = arr[90].toInt() and 0xFF
                if (esc0 == 0x25 && esc1 == 0x2F && (esc2 == 0x40 || esc2 == 0x43 || esc2 == 0x45)) {
                    jolietVolId = String(arr, 40, 32, Charsets.UTF_16BE).trim('\u0000', ' ')
                    val bb = ByteBuffer.wrap(arr).order(ByteOrder.LITTLE_ENDIAN)
                    jolietRootLba = bb.getInt(156 + 2).toLong() and 0xFFFFFFFFL
                    jolietRootSize = bb.getInt(156 + 10).toLong() and 0xFFFFFFFFL
                }
            } else if (type == 255) {
                break
            }
        }

        return when {
            jolietRootLba > 0L -> {
                isJoliet = true
                volumeId = jolietVolId.ifBlank { pvdVolId }
                rootExtentLba = jolietRootLba
                rootSizeBytes = jolietRootSize
                true
            }
            pvdRootLba > 0L -> {
                isJoliet = false
                volumeId = pvdVolId
                rootExtentLba = pvdRootLba
                rootSizeBytes = pvdRootSize
                true
            }
            else -> false
        }
    }

    override fun listAllEntries(maxEntries: Int): List<OpticalFileEntry> {
        return listAllIsoEntries(maxEntries).map { it.toOpticalEntry() }
    }

    fun listAllIsoEntries(maxEntries: Int = 20_000): List<IsoEntry> {
        if (rootExtentLba <= 0L) return emptyList()
        val result = mutableListOf<IsoEntry>()
        val queue = ArrayDeque<Pair<String, Pair<Long, Long>>>()
        queue.add("" to (rootExtentLba to rootSizeBytes))

        while (queue.isNotEmpty() && result.size < maxEntries) {
            val (dirPath, loc) = queue.removeFirst()
            val (lba, size) = loc
            val dirBytes = readBytes(lba * SECTOR_SIZE, size.toInt().coerceAtMost(8 * 1024 * 1024))
            var offset = 0
            while (offset < dirBytes.size) {
                val recLen = dirBytes[offset].toInt() and 0xFF
                if (recLen == 0) {
                    val nextSector = ((offset / SECTOR_SIZE.toInt()) + 1) * SECTOR_SIZE.toInt()
                    if (nextSector >= dirBytes.size) break
                    offset = nextSector
                    continue
                }
                if (offset + recLen > dirBytes.size || recLen < 34) break

                val bb = ByteBuffer.wrap(dirBytes, offset, recLen).slice().order(ByteOrder.LITTLE_ENDIAN)
                val extentLba = bb.getInt(2).toLong() and 0xFFFFFFFFL
                val dataLen = bb.getInt(10).toLong() and 0xFFFFFFFFL
                val flags = dirBytes[offset + 25].toInt() and 0xFF
                val idLen = dirBytes[offset + 32].toInt() and 0xFF

                if (idLen > 0 && offset + 33 + idLen <= dirBytes.size) {
                    val rawId = dirBytes.copyOfRange(offset + 33, offset + 33 + idLen)
                    val isDotOrDotDot = idLen == 1 && (rawId[0].toInt() == 0 || rawId[0].toInt() == 1)
                    if (!isDotOrDotDot) {
                        var name = if (isJoliet) {
                            String(rawId, Charsets.UTF_16BE)
                        } else {
                            String(rawId, Charsets.US_ASCII)
                        }
                        val semiIdx = name.indexOf(';')
                        if (semiIdx >= 0) name = name.substring(0, semiIdx)
                        name = name.trim('\u0000')
                        val isDir = (flags and 0x02) != 0
                        val fullPath = if (dirPath.isEmpty()) name else "$dirPath/$name"
                        val entry = IsoEntry(
                            fullPath = fullPath,
                            name = name,
                            isDirectory = isDir,
                            extentLba = extentLba,
                            sizeBytes = dataLen
                        )
                        result.add(entry)
                        if (isDir && extentLba > 0L && dataLen > 0L) {
                            queue.add(fullPath to (extentLba to dataLen))
                        }
                    }
                }
                offset += recLen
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

    fun streamFile(entry: IsoEntry, chunkSize: Int = 65536, onChunk: (ByteArray, Int) -> Unit) {
        streamFile(entry.toOpticalEntry(), chunkSize, onChunk)
    }

    override fun openSeekableSource(entry: OpticalFileEntry): SeekableByteSource {
        return ExtentSeekableSource(channel, entry.sizeBytes, entry.extents, entry.inlineData)
    }

    private fun readBytes(offset: Long, length: Int): ByteArray {
        val buf = ByteBuffer.allocate(length)
        channel.position(offset)
        val read = readFully(buf)
        return if (read == length) buf.array() else buf.array().copyOf(read)
    }

    private fun readFully(dst: ByteBuffer): Int {
        var total = 0
        while (dst.hasRemaining()) {
            val n = channel.read(dst)
            if (n < 0) break
            total += n
        }
        return total
    }

    fun findEntryIgnoreCase(entries: List<IsoEntry>, path: String): IsoEntry? {
        val target = path.lowercase(Locale.US).trimStart('/')
        return entries.firstOrNull { it.fullPath.lowercase(Locale.US) == target }
    }
}
