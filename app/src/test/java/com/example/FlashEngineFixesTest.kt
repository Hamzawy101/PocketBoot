package com.example

import com.example.data.local.DownloadVerificationStatus
import com.example.usb.BlockDevice
import com.example.usb.DownloadMath
import com.example.usb.FlashMode
import com.example.usb.ImageAnalysisResult
import com.example.usb.ImageArchiveContainer
import com.example.usb.ImageKind
import com.example.usb.UsbFlashEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.util.Locale
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import org.tukaani.xz.LZMA2Options
import org.tukaani.xz.XZInputStream
import org.tukaani.xz.XZOutputStream

class FlashEngineFixesTest {

    @Test
    fun `item 5a - streamInputToDeviceWithDigest zero fills unused tail of final sector`() {
        val blockSize = 512
        val chunkSize = 1024 // 2 sectors per write
        // 1024 bytes of 0xAA + 100 bytes of 0xBB -> final sector bytes 100..511 must be 0x00, NOT stale 0xAA!
        val inputBytes = ByteArray(1024) { 0xAA.toByte() } + ByteArray(100) { 0xBB.toByte() }
        val dev = InMemoryBlockDevice(totalBlocks = 16L, blockSize = blockSize)

        val (written, sha) = UsbFlashEngine.streamInputToDeviceWithDigest(
            inputStream = ByteArrayInputStream(inputBytes),
            device = dev,
            totalBlocks = dev.totalBlocks,
            blockSize = blockSize,
            writeBufferBytes = chunkSize,
            totalBytesHint = inputBytes.size.toLong(),
            isExactSizeKnown = true
        )

        assertEquals(inputBytes.size.toLong(), written)
        val expectedSha = MessageDigest.getInstance("SHA-256").digest(inputBytes)
            .joinToString("") { String.format(Locale.US, "%02x", it) }
        assertEquals(expectedSha, sha)

        val finalSector = dev.readSectors(2L, 1)
        for (i in 0 until 100) {
            assertEquals("Payload byte $i mismatch", 0xBB.toByte(), finalSector[i])
        }
        for (i in 100 until 512) {
            assertEquals("Unused tail byte $i must be zero-filled, not stale buffer data", 0.toByte(), finalSector[i])
        }
    }

    @Test
    fun `item 5b - streamInputToDeviceWithDigest fails on short read when exact size is known`() {
        val dev = InMemoryBlockDevice(totalBlocks = 16L, blockSize = 512)
        var failed = false
        try {
            UsbFlashEngine.streamInputToDeviceWithDigest(
                inputStream = ByteArrayInputStream(ByteArray(1024) { 0x11 }),
                device = dev,
                totalBlocks = dev.totalBlocks,
                blockSize = 512,
                writeBufferBytes = 512,
                totalBytesHint = 4096L,
                isExactSizeKnown = true
            )
        } catch (e: IllegalStateException) {
            failed = e.message.orEmpty().contains("Short read", ignoreCase = true)
        }
        assertTrue("Short read against known image size must fail", failed)
    }

    @Test
    fun `item 5c - streamInputToDeviceWithDigest ignores wrapped gzip ISIZE hint when exact size is unknown`() {
        val dev = InMemoryBlockDevice(totalBlocks = 16L, blockSize = 512)
        val payload = ByteArray(1536) { 0x42 }
        // Even if hint differs (like gzip's 32-bit wrapped ISIZE), isExactSizeKnown=false must succeed.
        val (written, _) = UsbFlashEngine.streamInputToDeviceWithDigest(
            inputStream = ByteArrayInputStream(payload),
            device = dev,
            totalBlocks = dev.totalBlocks,
            blockSize = 512,
            writeBufferBytes = 512,
            totalBytesHint = 10_000_000L,
            isExactSizeKnown = false
        )
        assertEquals(payload.size.toLong(), written)
    }

    @Test
    fun `item 6 - validateImageBeforeDestructiveStep blocks unreadable and oversized images before erase`() {
        val rawImg = ImageAnalysisResult(
            uriString = "content://test/ubuntu.iso",
            displayName = "ubuntu.iso",
            sizeBytes = 4_000_000_000L,
            detectedKind = ImageKind.LINUX_HYBRID_ISO,
            osHint = "Ubuntu",
            partitionHint = "ISO9660",
            bootable = true,
            hasLargeInstallWim = false,
            installWimSizeBytes = 0L,
            recommendedMode = FlashMode.RAW_DD,
            notes = emptyList(),
            estimatedPayloadBytes = 4_000_000_000L
        )

        var probed = false
        var sizeRejected = false
        try {
            UsbFlashEngine.validateImageBeforeDestructiveStep(
                image = rawImg,
                flashMode = FlashMode.RAW_DD,
                driveTotalBytes = 2_000_000_000L,
                probeImageReadable = { probed = true }
            )
        } catch (_: IllegalStateException) {
            sizeRejected = true
        }
        assertTrue("Oversized image must be rejected before probing/erasing", sizeRejected)
        assertFalse("Should fail on capacity before reading stream", probed)

        var unreadableRejected = false
        try {
            UsbFlashEngine.validateImageBeforeDestructiveStep(
                image = rawImg,
                flashMode = FlashMode.RAW_DD,
                driveTotalBytes = 16_000_000_000L,
                probeImageReadable = { error("Permission revoked") }
            )
        } catch (e: IllegalStateException) {
            unreadableRejected = e.message.orEmpty().contains("Permission revoked")
        }
        assertTrue("Unreadable image must fail before any destructive step", unreadableRejected)

        // GZip image must NOT be rejected using untrusted wrapped ISIZE
        val gzImg = rawImg.copy(
            displayName = "disk.img.gz",
            sizeBytes = 500_000_000L,
            archiveContainer = ImageArchiveContainer.GZIP,
            estimatedPayloadBytes = 2_000_000_000L
        )
        var gzProbed = false
        UsbFlashEngine.validateImageBeforeDestructiveStep(
            image = gzImg,
            flashMode = FlashMode.RAW_DD,
            driveTotalBytes = 1_000_000_000L,
            probeImageReadable = { gzProbed = true }
        )
        assertTrue("GZip should still be readability-probed without rejecting on ISIZE", gzProbed)

        // NON_BOOTABLE_FORMAT has no image and should pass immediately
        var formatProbed = false
        UsbFlashEngine.validateImageBeforeDestructiveStep(
            image = rawImg,
            flashMode = FlashMode.NON_BOOTABLE_FORMAT,
            driveTotalBytes = 1_000L,
            probeImageReadable = { formatProbed = true }
        )
        assertFalse(formatProbed)
    }

    @Test
    fun `item 7a - bad blocks test catches fake capacity drive aliasing distant LBAs`() {
        // Fake 128 MB drive whose physical storage wraps every 16 MB (32768 sectors)
        val fakeDrive = AliasingFakeCapacityDevice(reportedBlocks = 262_144L, realBlocks = 32_768L, blockSize = 512)
        var caughtFake = false
        var errMsg = ""
        try {
            UsbFlashEngine.runBadBlocksVerification(
                device = fakeDrive,
                totalBlocks = fakeDrive.totalBlocks,
                blockSize = 512,
                passes = 1
            )
        } catch (e: IllegalStateException) {
            caughtFake = true
            errMsg = e.message.orEmpty()
        }
        assertTrue("Write-all-then-read-back with position-dependent patterns must catch fake capacity drive", caughtFake)
        assertTrue("Error should describe mismatch: $errMsg", errMsg.contains("fake/aliased", ignoreCase = true))
    }

    @Test
    fun `item 7b - bad blocks summary honestly labels large drive sweep as Quick sample test with exact amount`() {
        // 128 MiB drive (> 64 MiB threshold) -> sampled 256 x 64 KB = 16 MB (12.50%)
        val dev = InMemoryBlockDevice(totalBlocks = 262_144L, blockSize = 512)
        val summary = UsbFlashEngine.runBadBlocksVerification(
            device = dev,
            totalBlocks = dev.totalBlocks,
            blockSize = 512,
            passes = 1
        )
        assertTrue(summary.isSampled)
        assertEquals(256, summary.sampleCount)
        assertEquals(16L * 1024L * 1024L, summary.bytesTested)
        assertTrue(
            "Description must say Quick sample test and tested percentage: ${summary.description}",
            summary.description.contains("Quick sample test", ignoreCase = true) &&
                summary.description.contains("12.50%")
        )
    }

    @Test
    fun `item 9 - downloads without fetched checksum are clearly labeled NOT verified`() {
        val detail = DownloadMath.formatCompletionStatusDetail(
            DownloadVerificationStatus.COMPUTED_ONLY,
            "ISOs"
        )
        val summary = DownloadMath.formatCompletionShaSummary(
            DownloadVerificationStatus.COMPUTED_ONLY,
            "abcdef0123456789"
        )
        val verifiedDetail = DownloadMath.formatCompletionStatusDetail(
            DownloadVerificationStatus.VERIFIED,
            "ISOs"
        )
        assertTrue("Unverified detail must say NOT verified: $detail", detail.contains("NOT verified"))
        assertTrue("Unverified summary must say NOT verified: $summary", summary.contains("NOT verified"))
        assertTrue("Verified detail must say Verified: $verifiedDetail", verifiedDetail.contains("Verified"))
    }

    @Test
    fun `item 2 - computeStreamProgress uses compressed bytes consumed for gz and xz`() {
        val rawPayload = ByteArray(256 * 1024) { (it * 31).toByte() }
        // Compress via GZIP
        val gzOut = ByteArrayOutputStream()
        GZIPOutputStream(gzOut).use { it.write(rawPayload) }
        val gzBytes = gzOut.toByteArray()

        // Compress via XZ
        val xzOut = ByteArrayOutputStream()
        XZOutputStream(xzOut, LZMA2Options(1)).use { it.write(rawPayload) }
        val xzBytes = xzOut.toByteArray()

        // Verify mid-stream compressed snapshot reports fraction & ETA based on compressed bytes, NOT uncompressed!
        val midGz = UsbFlashEngine.computeStreamProgress(
            writtenBytes = 128L * 1024L,
            totalHintBytes = -1L,
            compressedReadBytes = gzBytes.size.toLong() / 2L,
            compressedTotalBytes = gzBytes.size.toLong(),
            elapsedSeconds = 2.0
        )
        assertTrue(midGz.isCompressedProgress)
        assertEquals(0.5f, midGz.fraction, 0.02f)
        assertEquals(gzBytes.size.toLong(), midGz.totalBytes)
        assertEquals(gzBytes.size.toLong() / 2L, midGz.processedBytes)

        // End-of-stream XZ snapshot reaches 1.0f cleanly
        val endXz = UsbFlashEngine.computeStreamProgress(
            writtenBytes = rawPayload.size.toLong(),
            totalHintBytes = -1L,
            compressedReadBytes = xzBytes.size.toLong(),
            compressedTotalBytes = xzBytes.size.toLong(),
            elapsedSeconds = 1.0
        )
        assertTrue(endXz.isCompressedProgress)
        assertEquals(1.0f, endXz.fraction, 0.001f)
        assertEquals(0L, endXz.etaSeconds)

        // Verify raw decompression integrity works with both containers
        val gzDecompressed = GZIPInputStream(ByteArrayInputStream(gzBytes)).readBytes()
        assertEquals(rawPayload.size, gzDecompressed.size)
        val xzDecompressed = XZInputStream(ByteArrayInputStream(xzBytes)).readBytes()
        assertEquals(rawPayload.size, xzDecompressed.size)
    }

    private class AliasingFakeCapacityDevice(
        private val reportedBlocks: Long,
        private val realBlocks: Long,
        override val blockSize: Int = 512
    ) : BlockDevice {
        private val backing = HashMap<Long, ByteArray>()
        override val totalBlocks: Long get() = reportedBlocks

        override fun readSectors(lba: Long, blockCount: Int): ByteArray {
            val out = ByteArray(blockCount * blockSize)
            for (i in 0 until blockCount) {
                val physical = (lba + i) % realBlocks
                val sector = backing[physical]
                if (sector != null) {
                    sector.copyInto(out, i * blockSize)
                }
            }
            return out
        }

        override fun writeSectors(lba: Long, data: ByteArray) {
            val count = data.size / blockSize
            for (i in 0 until count) {
                val physical = (lba + i) % realBlocks
                backing[physical] = data.copyOfRange(i * blockSize, (i + 1) * blockSize)
            }
        }

        override fun synchronizeCache() {}
        override fun close() {}
    }
}
