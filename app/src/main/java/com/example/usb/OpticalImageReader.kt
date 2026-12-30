package com.example.usb

import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import kotlin.math.min

/**
 * Random-access byte source used by streaming splitters (e.g. WIM -> SWM)
 * directly over an ISO/UDF extent map without copying multi-GB files to temp storage.
 */
interface SeekableByteSource {
    val size: Long
    fun readAt(offset: Long, dst: ByteArray, dstOffset: Int, len: Int): Int

    fun readExact(offset: Long, len: Int): ByteArray {
        val out = ByteArray(len)
        var done = 0
        while (done < len) {
            val r = readAt(offset + done, out, done, len - done)
            if (r <= 0) throw IllegalStateException("Unexpected EOF reading offset=${offset + done}")
            done += r
        }
        return out
    }
}

data class OpticalFileExtent(
    val byteOffset: Long,
    val lengthBytes: Long,
    val isSparseZeros: Boolean = false
)

data class OpticalFileEntry(
    val fullPath: String,
    val name: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val extents: List<OpticalFileExtent> = emptyList(),
    val inlineData: ByteArray? = null
)

interface OpticalImageReader {
    val volumeId: String
    val formatName: String
    fun open(): Boolean
    fun listAllEntries(maxEntries: Int = 25_000): List<OpticalFileEntry>
    fun streamFile(entry: OpticalFileEntry, chunkSize: Int = 65536, onChunk: (ByteArray, Int) -> Unit)
    fun openSeekableSource(entry: OpticalFileEntry): SeekableByteSource
}

class ExtentSeekableSource(
    private val channel: FileChannel,
    override val size: Long,
    private val extents: List<OpticalFileExtent>,
    private val inlineData: ByteArray?
) : SeekableByteSource {

    override fun readAt(offset: Long, dst: ByteArray, dstOffset: Int, len: Int): Int {
        if (offset < 0L || offset >= size || len <= 0) return -1
        val toCopyTotal = min(len.toLong(), size - offset).toInt()
        if (inlineData != null) {
            System.arraycopy(inlineData, offset.toInt(), dst, dstOffset, toCopyTotal)
            return toCopyTotal
        }

        var remaining = toCopyTotal
        var logicalPos = offset
        var outPos = dstOffset

        var extStart = 0L
        for (ext in extents) {
            val extEnd = extStart + ext.lengthBytes
            if (logicalPos < extEnd && remaining > 0) {
                val inExtOff = logicalPos - extStart
                val chunk = min(remaining.toLong(), extEnd - logicalPos).toInt()
                if (ext.isSparseZeros) {
                    java.util.Arrays.fill(dst, outPos, outPos + chunk, 0.toByte())
                } else {
                    val bb = ByteBuffer.wrap(dst, outPos, chunk)
                    var readPos = ext.byteOffset + inExtOff
                    while (bb.hasRemaining()) {
                        val n = channel.read(bb, readPos)
                        if (n < 0) break
                        readPos += n
                    }
                    if (bb.hasRemaining()) {
                        throw IllegalStateException("Truncated optical image read at offset $readPos")
                    }
                }
                logicalPos += chunk
                outPos += chunk
                remaining -= chunk
            }
            extStart = extEnd
            if (remaining <= 0) break
        }
        return toCopyTotal - remaining
    }
}

object OpticalReaderFactory {
    /**
     * Opens the authoritative optical filesystem reader for an ISO image.
     * Prefers UDF (ECMA-167) when present because modern Windows ISOs ship only a bridge stub in ISO9660.
     */
    fun openBestReader(channel: FileChannel): OpticalImageReader? {
        val udf = UdfReader(channel)
        if (udf.open()) return udf
        val iso = Iso9660Reader(channel)
        if (iso.open()) return iso
        return null
    }
}
