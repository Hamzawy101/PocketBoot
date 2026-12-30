package com.example

import com.example.usb.ImageAnalyzer
import com.example.usb.ImageArchiveContainer
import com.example.usb.Iso9660Reader
import com.example.usb.formatBytes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

class UsbBinaryParsersTest {

    @Test
    fun formatBytes_formatsUnitsAccurately() {
        assertEquals("0 B", formatBytes(0L))
        assertEquals("512 B", formatBytes(512L))
        assertEquals("1.00 KB", formatBytes(1024L))
        assertEquals("4.00 GB", formatBytes(4L * 1024L * 1024L * 1024L))
    }

    @Test
    fun imageAnalyzer_detectsCompressedContainersByMagicAndExtension() {
        assertEquals(
            ImageArchiveContainer.GZIP,
            ImageAnalyzer.detectContainer(byteArrayOf(0x1F, 0x8B.toByte(), 0x08, 0x00), "raspbian.img")
        )
        assertEquals(
            ImageArchiveContainer.XZ,
            ImageAnalyzer.detectContainer(
                byteArrayOf(0xFD.toByte(), 0x37, 0x7A, 0x58, 0x5A, 0x00),
                "armbian.bin"
            )
        )
        assertEquals(
            ImageArchiveContainer.ZIP,
            ImageAnalyzer.detectContainer(byteArrayOf(0x50, 0x4B, 0x03, 0x04), "haos.zip")
        )
        assertEquals(
            ImageArchiveContainer.NONE,
            ImageAnalyzer.detectContainer(byteArrayOf(0x00, 0x00, 0x00, 0x00), "ubuntu-24.04.iso")
        )
    }

    @Test
    fun imageAnalyzer_detectsFixedVhdFooter() {
        val validFooter = ByteArray(512)
        "conectix".toByteArray(Charsets.US_ASCII).copyInto(validFooter, 0)
        ByteBuffer.wrap(validFooter).order(ByteOrder.BIG_ENDIAN).putInt(60, 2) // Fixed VHD = 2
        assertTrue(ImageAnalyzer.isFixedVhdFooter(validFooter))

        val dynamicVhd = validFooter.copyOf()
        ByteBuffer.wrap(dynamicVhd).order(ByteOrder.BIG_ENDIAN).putInt(60, 3) // Dynamic VHD != Fixed
        assertFalse(ImageAnalyzer.isFixedVhdFooter(dynamicVhd))
        assertFalse(ImageAnalyzer.isFixedVhdFooter(ByteArray(128)))
    }

    @Test
    fun iso9660Reader_parsesPvdAndStreamsFile() {
        val tempIso = File.createTempFile("test_ubuntu", ".iso")
        tempIso.deleteOnExit()

        // Create minimal ISO9660 image:
        // LBA 16: PVD, LBA 17: Terminator, LBA 18: Root Dir, LBA 19: BOOT.CFG payload
        val sectorSize = 2048
        val image = ByteArray(20 * sectorSize)

        // LBA 16: Primary Volume Descriptor
        val pvdOff = 16 * sectorSize
        image[pvdOff] = 1
        "CD001".toByteArray(Charsets.US_ASCII).copyInto(image, pvdOff + 1)
        "UBUNTU_24_04".padEnd(32, ' ').toByteArray(Charsets.US_ASCII).copyInto(image, pvdOff + 40)
        val pvdBb = ByteBuffer.wrap(image, pvdOff, sectorSize).slice().order(ByteOrder.LITTLE_ENDIAN)
        pvdBb.putInt(156 + 2, 18) // root extent LBA
        pvdBb.putInt(156 + 10, sectorSize) // root data length

        // LBA 17: Volume Descriptor Set Terminator
        val termOff = 17 * sectorSize
        image[termOff] = 255.toByte()
        "CD001".toByteArray(Charsets.US_ASCII).copyInto(image, termOff + 1)

        // LBA 18: Root directory containing "BOOT.CFG;1" pointing to LBA 19
        val rootOff = 18 * sectorSize
        val fileName = "BOOT.CFG;1".toByteArray(Charsets.US_ASCII)
        val recLen = 33 + fileName.size + (if ((33 + fileName.size) % 2 == 1) 1 else 0)
        val payloadText = "linux /casper/vmlinuz\n".toByteArray(Charsets.US_ASCII)
        val recBb = ByteBuffer.wrap(image, rootOff, recLen).slice().order(ByteOrder.LITTLE_ENDIAN)
        image[rootOff] = recLen.toByte()
        recBb.putInt(2, 19)
        recBb.putInt(10, payloadText.size)
        image[rootOff + 25] = 0x00 // file
        image[rootOff + 32] = fileName.size.toByte()
        fileName.copyInto(image, rootOff + 33)

        // LBA 19: File payload
        payloadText.copyInto(image, 19 * sectorSize)

        tempIso.writeBytes(image)

        RandomAccessFile(tempIso, "r").use { raf ->
            val reader = Iso9660Reader(raf.channel)
            assertTrue(reader.open())
            assertEquals("UBUNTU_24_04", reader.volumeId)
            val entries = reader.listAllEntries()
            assertEquals(1, entries.size)
            assertEquals("BOOT.CFG", entries[0].name)

            val streamed = mutableListOf<Byte>()
            reader.streamFile(entries[0]) { buf, len ->
                for (i in 0 until len) streamed.add(buf[i])
            }
            assertEquals(String(payloadText, Charsets.US_ASCII), String(streamed.toByteArray(), Charsets.US_ASCII))
        }
    }
}
