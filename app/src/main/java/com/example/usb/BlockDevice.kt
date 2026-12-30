package com.example.usb

import java.io.Closeable
import java.security.MessageDigest
import java.util.TreeMap
import kotlin.math.min

/**
 * Sector-addressed block device abstraction implemented by USB Mass Storage SCSI sessions
 * as well as in-memory and file-backed virtual disks for automated verification.
 */
interface BlockDevice : Closeable {
    val blockSize: Int
    val totalBlocks: Long

    fun readSectors(lba: Long, blockCount: Int): ByteArray
    fun writeSectors(lba: Long, data: ByteArray)
    fun synchronizeCache()
}

/**
 * Wraps a [BlockDevice] to record SHA-256 digests of every written sector (and coalesced zero ranges)
 * below [skipRecordingFromLba], enabling genuine read-back verification against the underlying drive.
 */
class VerifyingBlockDevice(
    private val delegate: BlockDevice,
    private val skipRecordingFromLba: Long = Long.MAX_VALUE
) : BlockDevice by delegate {

    private val nonZeroDigests = TreeMap<Long, ByteArray>()
    private val zeroRanges = ArrayList<LongRange>()

    override fun writeSectors(lba: Long, data: ByteArray) {
        delegate.writeSectors(lba, data)

        val sectorSize = delegate.blockSize
        val count = data.size / sectorSize
        val md = MessageDigest.getInstance("SHA-256")
        var zeroRunStart = -1L

        for (i in 0 until count) {
            val sectorLba = lba + i.toLong()
            if (sectorLba >= skipRecordingFromLba) {
                if (zeroRunStart >= 0L) {
                    appendZeroRange(zeroRunStart, sectorLba - 1L)
                    zeroRunStart = -1L
                }
                continue
            }
            val off = i * sectorSize
            if (isAllZero(data, off, sectorSize)) {
                nonZeroDigests.remove(sectorLba)
                if (zeroRunStart < 0L) zeroRunStart = sectorLba
            } else {
                if (zeroRunStart >= 0L) {
                    appendZeroRange(zeroRunStart, sectorLba - 1L)
                    zeroRunStart = -1L
                }
                md.reset()
                md.update(data, off, sectorSize)
                nonZeroDigests[sectorLba] = md.digest()
            }
        }
        if (zeroRunStart >= 0L) {
            val lastWritten = lba + count.toLong() - 1L
            appendZeroRange(zeroRunStart, min(lastWritten, skipRecordingFromLba - 1L))
        }
    }

    fun verifyWrittenSectorsReadBack(isCancelled: () -> Boolean = { false }): Boolean {
        delegate.synchronizeCache()
        val sectorSize = delegate.blockSize
        val maxBatchSectors = 64

        // 1. Verify coalesced zeroed ranges (skipping LBAs later overwritten with non-zero data)
        for (range in zeroRanges) {
            var cur = range.first
            while (cur <= range.last) {
                if (isCancelled()) return false
                val batch = min(maxBatchSectors.toLong(), range.last - cur + 1L).toInt()
                val readBuf = delegate.readSectors(cur, batch)
                for (i in 0 until batch) {
                    val sectorLba = cur + i.toLong()
                    if (nonZeroDigests.containsKey(sectorLba)) continue
                    val off = i * sectorSize
                    if (!isAllZero(readBuf, off, sectorSize)) {
                        throw IllegalStateException(
                            "EVALIDATION: Read-back comparison failed at zeroed sector LBA $sectorLba."
                        )
                    }
                }
                cur += batch.toLong()
            }
        }

        // 2. Verify all non-zero metadata/payload sectors in contiguous batches
        if (nonZeroDigests.isNotEmpty()) {
            val lbas = nonZeroDigests.keys.toLongArray()
            val md = MessageDigest.getInstance("SHA-256")
            var idx = 0
            while (idx < lbas.size) {
                if (isCancelled()) return false
                val startLba = lbas[idx]
                var batch = 1
                while (idx + batch < lbas.size &&
                    batch < maxBatchSectors &&
                    lbas[idx + batch] == startLba + batch.toLong()
                ) {
                    batch++
                }
                val readBuf = delegate.readSectors(startLba, batch)
                for (i in 0 until batch) {
                    val sectorLba = startLba + i.toLong()
                    val expected = nonZeroDigests[sectorLba]!!
                    md.reset()
                    md.update(readBuf, i * sectorSize, sectorSize)
                    val actual = md.digest()
                    if (!actual.contentEquals(expected)) {
                        throw IllegalStateException(
                            "EVALIDATION: Read-back verification mismatch at sector LBA $sectorLba."
                        )
                    }
                }
                idx += batch
            }
        }

        return !isCancelled()
    }

    private fun appendZeroRange(start: Long, end: Long) {
        if (end < start) return
        val lastIdx = zeroRanges.lastIndex
        if (lastIdx >= 0 && zeroRanges[lastIdx].last + 1L == start) {
            zeroRanges[lastIdx] = zeroRanges[lastIdx].first..end
        } else {
            zeroRanges.add(start..end)
        }
    }

    private fun isAllZero(buf: ByteArray, offset: Int, len: Int): Boolean {
        for (i in offset until offset + len) {
            if (buf[i].toInt() != 0) return false
        }
        return true
    }
}
