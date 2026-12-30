package com.example

import com.example.boot.BiosMbrAssembler
import com.example.usb.ClusterSizeChoice
import com.example.usb.ExFatFormatter
import com.example.usb.Fat32Formatter
import com.example.usb.FlashEngineKind
import com.example.usb.FlashMode
import com.example.usb.FlashOptions
import com.example.usb.ImageAnalyzer
import com.example.usb.ImageArchiveContainer
import com.example.usb.ImageKind
import com.example.usb.IsoCatalogDownloader
import com.example.usb.IsoChecksumCalculator
import com.example.usb.PartitionSchemeChoice
import com.example.usb.RufusBootSelection
import com.example.usb.RufusFileSystem
import com.example.usb.WindowsCustomOptions
import com.example.usb.WindowsUnattendBuilder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class RufusFeaturesTest {

    @Test
    fun `autounattend xml includes LabConfig, BypassNRO, BitLocker, ProtectYourPC, LocalAccount and Regional`() {
        val opts = WindowsCustomOptions(
            bypassTpmSecureBootRam = true,
            bypassMicrosoftAccount = true,
            disableBitLocker = true,
            disableDataCollection = true,
            createLocalUser = true,
            localUsername = "AdminUser",
            setRegionalOptions = true,
            regionalLocaleTag = "de-DE"
        )
        assertTrue(opts.hasAnyCustomization)
        val xml = WindowsUnattendBuilder.buildAutounattendXml(opts)

        assertTrue(xml.contains("""<?xml version="1.0" encoding="utf-8"?>"""))
        assertTrue(xml.contains("BypassTPMCheck"))
        assertTrue(xml.contains("BypassSecureBootCheck"))
        assertTrue(xml.contains("BypassRAMCheck"))
        assertTrue(xml.contains("BypassNRO"))
        assertTrue(xml.contains("PreventDeviceEncryption"))
        assertTrue(xml.contains("<ProtectYourPC>3</ProtectYourPC>"))
        assertTrue(xml.contains("<Name>AdminUser</Name>"))
        assertTrue(xml.contains("<Group>Administrators</Group>"))
        assertTrue(xml.contains("Microsoft-Windows-International-Core-WinPE"))
        assertTrue(xml.contains("Microsoft-Windows-International-Core"))
        assertTrue(xml.contains("<SystemLocale>de-DE</SystemLocale>"))
    }

    @Test
    fun `autorun inf formats extended volume label`() {
        val inf = WindowsUnattendBuilder.buildAutorunInf("RESCUE_USB")
        assertTrue(inf.contains("[AutoRun]"))
        assertTrue(inf.contains("LABEL=RESCUE_USB"))
    }

    @Test
    fun `smart engine recommendation picks Rufus for Windows and Linux ISOs, Etcher for compressed and raw images`() {
        val winRec = ImageAnalyzer.recommendEngine(
            detectedKind = ImageKind.WINDOWS_ISO,
            archiveContainer = ImageArchiveContainer.NONE,
            hasMbrBoot = true,
            hasGpt = false,
            hasLargeWim = true,
            sizeBytes = 6_000_000_000L,
            estimatedPayloadBytes = 6_000_000_000L
        )
        assertEquals(FlashEngineKind.RUFUS, winRec.recommendedEngine)
        assertEquals(FlashMode.WINDOWS_UEFI_FAT32, winRec.recommendedMode)
        assertTrue(winRec.reasons.any { it.contains("4 GiB") })

        val linuxHybridRec = ImageAnalyzer.recommendEngine(
            detectedKind = ImageKind.LINUX_HYBRID_ISO,
            archiveContainer = ImageArchiveContainer.NONE,
            hasMbrBoot = true,
            hasGpt = true,
            hasLargeWim = false,
            sizeBytes = 3_000_000_000L,
            estimatedPayloadBytes = 3_000_000_000L
        )
        assertEquals(FlashEngineKind.RUFUS, linuxHybridRec.recommendedEngine)
        assertEquals(FlashMode.RAW_DD, linuxHybridRec.recommendedMode)

        for (container in listOf(
            ImageArchiveContainer.XZ,
            ImageArchiveContainer.GZIP,
            ImageArchiveContainer.ZIP,
            ImageArchiveContainer.FIXED_VHD
        )) {
            val rec = ImageAnalyzer.recommendEngine(
                detectedKind = ImageKind.COMPRESSED_DISK_IMG,
                archiveContainer = container,
                hasMbrBoot = false,
                hasGpt = false,
                hasLargeWim = false,
                sizeBytes = 512_000_000L,
                estimatedPayloadBytes = 2_000_000_000L
            )
            assertEquals(FlashEngineKind.BALENA_ETCHER, rec.recommendedEngine)
            assertEquals(FlashMode.RAW_DD, rec.recommendedMode)
        }

        val rawRec = ImageAnalyzer.recommendEngine(
            detectedKind = ImageKind.RAW_DISK_IMG,
            archiveContainer = ImageArchiveContainer.NONE,
            hasMbrBoot = true,
            hasGpt = false,
            hasLargeWim = false,
            sizeBytes = 2_000_000_000L,
            estimatedPayloadBytes = 2_000_000_000L
        )
        assertEquals(FlashEngineKind.BALENA_ETCHER, rawRec.recommendedEngine)
    }

    @Test
    fun `item 4 - unsupported NTFS quick formatter is removed and only verified filesystems remain`() {
        assertEquals(
            setOf(RufusFileSystem.FAT32, RufusFileSystem.EXFAT),
            RufusFileSystem.entries.toSet()
        )
        assertFalse(RufusFileSystem.entries.any { it.name == "NTFS" })
    }

    @Test
    fun `rufus old bios fix and bios id force generate valid non-overlapping MBR`() {
        val mbr = BiosMbrAssembler.buildChainloadMbrSector(
            partStartLba = 2048L,
            partSectorCount = 2_000_000L,
            partitionType = 0x0C,
            forceBiosDriveId = true,
            addOldBiosFixes = true
        )
        assertEquals(512, mbr.size)
        assertEquals(0x55, mbr[510].toInt() and 0xFF)
        assertEquals(0xAA, mbr[511].toInt() and 0xFF)

        val bb = ByteBuffer.wrap(mbr).order(ByteOrder.LITTLE_ENDIAN)
        // Slot 1 active FAT32 LBA (0x0C), trimmed by 1 sector for slot 2
        assertEquals(0x80, mbr[446].toInt() and 0xFF)
        assertEquals(0x0C, mbr[446 + 4].toInt() and 0xFF)
        assertEquals(2048, bb.getInt(446 + 8))
        assertEquals(1_999_999, bb.getInt(446 + 12))

        // Slot 2 non-overlapping dummy partition (0x16, 1 sector immediately after slot 1)
        assertEquals(0x16, mbr[446 + 16 + 4].toInt() and 0xFF)
        assertEquals(2048 + 1_999_999, bb.getInt(446 + 16 + 8))
        assertEquals(1, bb.getInt(446 + 16 + 12))
    }

    @Test
    fun `item 6 - FreeDOS stub removed and FAT32 + exFAT MBR formats emit chainload MBR without Stage2 jump`() {
        assertFalse(FlashMode.entries.any { it.name.contains("FREEDOS") })
        assertFalse(RufusBootSelection.entries.any { it.name.contains("FREEDOS") })

        val stage2Jump = byteArrayOf(0xEA.toByte(), 0x00, 0x7E, 0x00, 0x00)
        val vbrChainJump = byteArrayOf(0xEA.toByte(), 0x00, 0x7C, 0x00, 0x00)
        val relocateCode = byteArrayOf(0xBE.toByte(), 0x00, 0x7C, 0xBF.toByte(), 0x00, 0x06)

        val fatDisk = InMemoryBlockDevice(totalBlocks = 70_000L, blockSize = 512)
        Fat32Formatter(fatDisk).formatFat32(volumeLabel = "TESTFAT", partitionScheme = PartitionSchemeChoice.MBR)
        val fatMbr = fatDisk.readSectors(0L, 1)
        assertFalse("FAT32 MBR must NOT jump to unwritten Stage-2 0x7E00", containsSubsequence(fatMbr, stage2Jump))
        assertTrue("FAT32 MBR must relocate to 0x0600", containsSubsequence(fatMbr, relocateCode))
        assertTrue("FAT32 MBR must chainload VBR at 0x0000:0x7C00", containsSubsequence(fatMbr, vbrChainJump))

        val exfatDisk = InMemoryBlockDevice(totalBlocks = 70_000L, blockSize = 512)
        ExFatFormatter(exfatDisk).formatExFat(volumeLabel = "TESTEXFAT", partitionScheme = PartitionSchemeChoice.MBR)
        val exfatMbr = exfatDisk.readSectors(0L, 1)
        assertFalse("exFAT MBR must NOT jump to unwritten Stage-2 0x7E00", containsSubsequence(exfatMbr, stage2Jump))
        assertTrue("exFAT MBR must relocate to 0x0600", containsSubsequence(exfatMbr, relocateCode))
        assertTrue("exFAT MBR must chainload VBR at 0x0000:0x7C00", containsSubsequence(exfatMbr, vbrChainJump))
    }

    private fun containsSubsequence(haystack: ByteArray, needle: ByteArray): Boolean {
        for (i in 0..(haystack.size - needle.size)) {
            if (haystack.sliceArray(i until i + needle.size).contentEquals(needle)) return true
        }
        return false
    }

    @Test
    fun `sha256 matches NIST vector`() {
        val actual = IsoChecksumCalculator.computeBytesSha256("abc".toByteArray(Charsets.US_ASCII))
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            actual
        )
    }

    @Test
    fun `official iso catalog and rufus plus etcher flash options defaults are well-formed`() {
        val catalog = IsoCatalogDownloader.officialCatalog
        assertTrue(catalog.size >= 5)
        assertTrue(catalog.all { it.url.startsWith("https://") && it.fileName.endsWith(".iso") })

        val defaults = FlashOptions()
        assertEquals(FlashEngineKind.RUFUS, defaults.engineKind)
        assertEquals(PartitionSchemeChoice.GPT, defaults.partitionScheme)
        assertEquals(RufusFileSystem.FAT32, defaults.fileSystem)
        assertEquals(ClusterSizeChoice.AUTO, defaults.clusterSize)
        assertEquals(0, defaults.persistenceSizeMb)
        assertTrue(defaults.verifyEtcherWrite)
        assertFalse(defaults.windowsOptions.hasAnyCustomization)
        assertTrue(FlashMode.entries.contains(FlashMode.NON_BOOTABLE_FORMAT))
    }
}
