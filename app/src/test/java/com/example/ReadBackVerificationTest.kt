package com.example

import com.example.usb.BlockDevice
import com.example.usb.FlashOptions
import com.example.usb.PartitionSchemeChoice
import com.example.usb.RufusFileSystem
import com.example.usb.UsbFlashEngine
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

class ReadBackVerificationTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `item 8a - non-bootable format returns verified=false without read-back and verified=true only when read-back matches`() {
        for (fs in listOf(RufusFileSystem.FAT32, RufusFileSystem.EXFAT)) {
            val cleanDisk = InMemoryBlockDevice(totalBlocks = 70_000L, blockSize = 512)
            val opts = FlashOptions(
                partitionScheme = PartitionSchemeChoice.GPT,
                fileSystem = fs,
                volumeLabel = "VERIFY_T"
            )

            // 1. Verification disabled -> MUST NOT claim verified = true
            val unverified = UsbFlashEngine.formatNonBootableWithVerification(
                device = cleanDisk,
                options = opts,
                verifyAfterFlash = false
            )
            assertFalse("$fs format with verification off must report verified=false", unverified.second)

            // 2. Verification enabled on healthy disk -> read-back passes -> verified = true
            val verified = UsbFlashEngine.formatNonBootableWithVerification(
                device = InMemoryBlockDevice(totalBlocks = 70_000L, blockSize = 512),
                options = opts,
                verifyAfterFlash = true
            )
            assertTrue("$fs format with passing read-back must report verified=true", verified.second)

            // 3. Silently corrupting drive -> read-back comparison catches corruption with EVALIDATION
            val corruptDisk = CorruptingReadBlockDevice(
                delegate = InMemoryBlockDevice(totalBlocks = 70_000L, blockSize = 512),
                corruptAtLba = 2048L // corrupt VBR on read-back!
            )
            var threwEvalidation = false
            try {
                UsbFlashEngine.formatNonBootableWithVerification(
                    device = corruptDisk,
                    options = opts,
                    verifyAfterFlash = true
                )
            } catch (e: IllegalStateException) {
                threwEvalidation = e.message?.contains("EVALIDATION", ignoreCase = true) == true
            }
            assertTrue("$fs corrupt read-back must throw EVALIDATION", threwEvalidation)
        }
    }

    @Test
    fun `item 8b - ISO FAT32 deploy sets verified=false if skipped and throws EVALIDATION on file read-back corruption`() {
        val isoFile = tempFolder.newFile("verify_iso.iso")
        val payload = ByteArray(16_384) { (it * 5 + 3).toByte() }
        buildMinimalIso9660(isoFile, fileName = "BOOTMGR.EFI", content = payload)

        // 1. verifyAfterFlash = false -> verified = false
        RandomAccessFile(isoFile, "r").use { raf ->
            val disk = InMemoryBlockDevice(totalBlocks = 70_000L, blockSize = 512)
            val res = UsbFlashEngine.deployOpticalImageToFat32(
                channel = raf.channel,
                device = disk,
                imageDisplayName = "verify_iso.iso",
                targetDeviceName = "TestUSB",
                options = FlashOptions(partitionScheme = PartitionSchemeChoice.MBR),
                verifyAfterFlash = false
            )
            assertFalse("ISO deploy without verification must report verified=false", res.verified)
        }

        // 2. verifyAfterFlash = true on healthy disk -> verified = true
        RandomAccessFile(isoFile, "r").use { raf ->
            val disk = InMemoryBlockDevice(totalBlocks = 70_000L, blockSize = 512)
            val res = UsbFlashEngine.deployOpticalImageToFat32(
                channel = raf.channel,
                device = disk,
                imageDisplayName = "verify_iso.iso",
                targetDeviceName = "TestUSB",
                options = FlashOptions(partitionScheme = PartitionSchemeChoice.MBR),
                verifyAfterFlash = true
            )
            assertTrue("ISO deploy with matching read-back must report verified=true", res.verified)
        }

        // 3. Silent bit flip inside file payload cluster -> caught by file SHA-256 read-back verification!
        val layout = com.example.usb.Fat32Formatter.estimatePartitionLayout(
            totalBlocks = 70_000L,
            blockSize = 512,
            partitionScheme = PartitionSchemeChoice.MBR,
            clusterSizeKb = 0,
            addOldBiosFixes = false
        )
        val dataStartLba = 2048L + 32L + (2L * layout.fatSizeSectors)
        val fakeDisk = InMemoryBlockDevice(totalBlocks = 70_000L, blockSize = 512)
        // Corrupt the first non-zero file data cluster write (>= dataStartLba) on read-back
        val corruptDataDisk = FirstHighLbaCorruptingBlockDevice(
            delegate = fakeDisk,
            minTargetLba = dataStartLba
        )
        RandomAccessFile(isoFile, "r").use { raf ->
            var threwEvalidation = false
            try {
                UsbFlashEngine.deployOpticalImageToFat32(
                    channel = raf.channel,
                    device = corruptDataDisk,
                    imageDisplayName = "verify_iso.iso",
                    targetDeviceName = "TestUSB",
                    options = FlashOptions(partitionScheme = PartitionSchemeChoice.MBR),
                    verifyAfterFlash = true
                )
            } catch (e: IllegalStateException) {
                threwEvalidation = e.message?.contains("EVALIDATION", ignoreCase = true) == true
            }
            assertTrue("Corrupted file cluster must throw EVALIDATION on read-back", threwEvalidation)
        }
    }

    private class CorruptingReadBlockDevice(
        private val delegate: BlockDevice,
        private val corruptAtLba: Long
    ) : BlockDevice by delegate {
        override fun readSectors(lba: Long, blockCount: Int): ByteArray {
            val out = delegate.readSectors(lba, blockCount)
            if (corruptAtLba in lba until (lba + blockCount)) {
                val off = ((corruptAtLba - lba) * delegate.blockSize).toInt()
                out[off] = (out[off].toInt() xor 0xFF).toByte()
            }
            return out
        }
    }

    private class FirstHighLbaCorruptingBlockDevice(
        private val delegate: BlockDevice,
        private val minTargetLba: Long
    ) : BlockDevice by delegate {
        private var chosenLba: Long = -1L

        override fun writeSectors(lba: Long, data: ByteArray) {
            delegate.writeSectors(lba, data)
            if (chosenLba < 0L && lba >= minTargetLba && data.any { it.toInt() != 0 }) {
                chosenLba = lba
            }
        }

        override fun readSectors(lba: Long, blockCount: Int): ByteArray {
            val out = delegate.readSectors(lba, blockCount)
            if (chosenLba in lba until (lba + blockCount)) {
                val off = ((chosenLba - lba) * delegate.blockSize).toInt()
                out[off] = (out[off].toInt() xor 0x01).toByte()
            }
            return out
        }
    }

    private fun buildMinimalIso9660(target: java.io.File, fileName: String, content: ByteArray) {
        val sec = 2048
        val rootLba = 20
        val fileLba = 21
        val fileSectors = (content.size + sec - 1) / sec
        RandomAccessFile(target, "rw").use { raf ->
            raf.setLength(((fileLba + fileSectors + 4) * sec).toLong())
            val pvd = ByteArray(sec)
            pvd[0] = 1
            "CD001".toByteArray(Charsets.US_ASCII).copyInto(pvd, 1)
            "TEST_ISO".padEnd(32, ' ').toByteArray(Charsets.US_ASCII).copyInto(pvd, 40)
            ByteBuffer.wrap(pvd).order(ByteOrder.LITTLE_ENDIAN).apply {
                putInt(156 + 2, rootLba)
                putInt(156 + 10, sec)
            }
            raf.seek(16L * sec)
            raf.write(pvd)

            val term = ByteArray(sec).apply {
                this[0] = 255.toByte()
                "CD001".toByteArray(Charsets.US_ASCII).copyInto(this, 1)
            }
            raf.seek(17L * sec)
            raf.write(term)

            val rootDir = ByteArray(sec)
            val idBytes = fileName.toByteArray(Charsets.US_ASCII)
            val recLen = ((33 + idBytes.size + 1) / 2) * 2
            val bb = ByteBuffer.wrap(rootDir).order(ByteOrder.LITTLE_ENDIAN)
            rootDir[0] = recLen.toByte()
            bb.putInt(2, fileLba)
            bb.putInt(10, content.size)
            rootDir[25] = 0
            rootDir[32] = idBytes.size.toByte()
            idBytes.copyInto(rootDir, 33)
            raf.seek(rootLba.toLong() * sec)
            raf.write(rootDir)

            raf.seek(fileLba.toLong() * sec)
            raf.write(content)
        }
    }
}
