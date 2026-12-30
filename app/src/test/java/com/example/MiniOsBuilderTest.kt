package com.example

import com.example.boot.BiosMbrAssembler
import com.example.boot.ElToritoIsoBuilder
import com.example.boot.FolderIsoItem
import com.example.boot.MiniOsImageBuilder
import com.example.boot.PeEfiAssembler
import com.example.logs.AppLogBuffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

class MiniOsBuilderTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun sampleIsos(): List<FolderIsoItem> = listOf(
        FolderIsoItem(
            documentUriString = "content://com.android.externalstorage.documents/tree/primary%3AISOs/document/primary%3AISOs%2Fubuntu-24.04.iso",
            displayName = "ubuntu-24.04-desktop-amd64.iso",
            sizeBytes = 5_700_000_000L,
            resolvedLocalPath = "/storage/emulated/0/ISOs/ubuntu-24.04-desktop-amd64.iso",
            osCategory = "Ubuntu",
            supportsBios = true,
            supportsUefi = true,
            recommendedCdrom = false
        ),
        FolderIsoItem(
            documentUriString = "content://com.android.externalstorage.documents/tree/primary%3AISOs/document/primary%3AISOs%2FWin11_24H2.iso",
            displayName = "Win11_24H2_English_x64.iso",
            sizeBytes = 5_400_000_000L,
            resolvedLocalPath = "/storage/emulated/0/ISOs/Win11_24H2_English_x64.iso",
            osCategory = "Windows",
            supportsBios = true,
            supportsUefi = true,
            recommendedCdrom = true
        )
    )

    @Test
    fun mbrSector_hasBootableFat32PartitionAnd55AASignature() {
        val mbr = BiosMbrAssembler.buildMbrSector(partStartLba = 2048L, partSectorCount = 79872L)
        assertEquals(512, mbr.size)
        assertEquals(0x55, mbr[510].toInt() and 0xFF)
        assertEquals(0xAA, mbr[511].toInt() and 0xFF)

        // Partition 1 at offset 446 + non-zero CHS geometry
        assertEquals(0x80, mbr[446].toInt() and 0xFF)
        assertTrue((mbr[447].toInt() and 0xFF) != 0 || (mbr[448].toInt() and 0xFF) != 0)
        assertEquals(0x0C, mbr[450].toInt() and 0xFF)
        assertTrue((mbr[451].toInt() and 0xFF) != 0 || (mbr[452].toInt() and 0xFF) != 0)
        val bb = ByteBuffer.wrap(mbr, 454, 8).slice().order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(2048, bb.getInt(0))
        assertEquals(79872, bb.getInt(4))
    }

    @Test
    fun stage2Menu_is8192BytesAndContainsCatalogEntries() {
        val stage2 = BiosMbrAssembler.buildStage2Menu(sampleIsos())
        assertEquals(BiosMbrAssembler.STAGE2_BYTES, stage2.size)
        assertEquals(8192, stage2.size)
        val ascii = String(stage2, Charsets.US_ASCII)
        assertTrue(ascii.contains("USBFORGE MINI-OS v2.0"))
        assertTrue(ascii.contains("ubuntu-24.04-desktop-amd64.iso"))
        assertTrue(ascii.contains("Win11_24H2_English_x64.iso"))
        assertTrue(ascii.contains("APM Shutdown"))

        val emptyStage2 = BiosMbrAssembler.buildStage2Menu(emptyList())
        assertEquals(8192, emptyStage2.size)
        val emptyAscii = String(emptyStage2, Charsets.US_ASCII)
        assertTrue(emptyAscii.contains("Hardware Boot Verified"))
    }

    @Test
    fun peEfiBinaries_haveValidPeHeadersAndEfiSubsystem() {
        val isos = sampleIsos()

        val x64 = PeEfiAssembler.buildBootX64Efi(isos)
        verifyPeHeader(x64, expectedMachine = 0x8664, expectedMagic = 0x020B)
        val x64Utf16 = String(x64, Charsets.UTF_16LE)
        assertTrue(x64Utf16.contains("USBFORGE MINI-OS v2.0"))
        assertTrue(x64Utf16.contains("ubuntu-24.04-desktop-amd64.iso"))

        val ia32 = PeEfiAssembler.buildBootIa32Efi(isos)
        verifyPeHeader(ia32, expectedMachine = 0x014C, expectedMagic = 0x010B)
        assertTrue(String(ia32, Charsets.UTF_16LE).contains("Win11_24H2_English_x64.iso"))

        val aa64 = PeEfiAssembler.buildBootAa64Efi(isos)
        verifyPeHeader(aa64, expectedMachine = 0xAA64, expectedMagic = 0x020B)
        assertTrue(String(aa64, Charsets.UTF_16LE).contains("UEFI ARM64"))
    }

    @Test
    fun hybridMiniOsImage_containsMbrStage2AndFat32EfiBootFiles() {
        val outFile = tempFolder.newFile("usbforge_minios_hybrid.img")
        val result = MiniOsImageBuilder.buildHybridImageToFile(
            outFile = outFile,
            folderDisplayName = "/ISOs",
            entries = sampleIsos()
        )

        assertEquals(40L * 1024L * 1024L, result.sizeBytes)
        assertEquals(2, result.isoCount)
        assertTrue(outFile.exists())

        RandomAccessFile(outFile, "r").use { raf ->
            // Verify LBA 0 MBR
            val mbr = ByteArray(512)
            raf.seek(0L)
            raf.readFully(mbr)
            assertEquals(0x55, mbr[510].toInt() and 0xFF)
            assertEquals(0xAA, mbr[511].toInt() and 0xFF)

            // Verify LBA 2048 FAT32 VBR
            val vbr = ByteArray(512)
            raf.seek(2048L * 512L)
            raf.readFully(vbr)
            assertEquals("FAT32   ", String(vbr, 82, 8, Charsets.US_ASCII))
            assertEquals(0x55, vbr[510].toInt() and 0xFF)
            assertEquals(0xAA, vbr[511].toInt() and 0xFF)

            // Verify LBA 2049 FSInfo signature
            val fsi = ByteArray(512)
            raf.seek(2049L * 512L)
            raf.readFully(fsi)
            val fsiMagic = ByteBuffer.wrap(fsi, 0, 4).slice().order(ByteOrder.LITTLE_ENDIAN).getInt(0)
            assertEquals(0x41615252, fsiMagic)

            // Verify BOOTX64, BOOTIA32, BOOTAA64 and CATALOG TXT directory/content markers exist in image
            val fullBytes = outFile.readBytes()
            val textView = String(fullBytes, Charsets.ISO_8859_1)
            assertTrue(textView.contains("BOOTX64 EFI"))
            assertTrue(textView.contains("BOOTIA32EFI"))
            assertTrue(textView.contains("BOOTAA64EFI"))
            assertTrue(textView.contains("CATALOG TXT"))
            assertTrue(textView.contains("Source Phone Folder: /ISOs"))
        }
    }

    private fun verifyPeHeader(pe: ByteArray, expectedMachine: Int, expectedMagic: Int) {
        assertTrue(pe.size >= 512)
        assertEquals('M'.code.toByte(), pe[0])
        assertEquals('Z'.code.toByte(), pe[1])
        val bb = ByteBuffer.wrap(pe).order(ByteOrder.LITTLE_ENDIAN)
        val peOff = bb.getInt(0x3C)
        assertEquals('P'.code.toByte(), pe[peOff])
        assertEquals('E'.code.toByte(), pe[peOff + 1])
        val coff = peOff + 4
        assertEquals(expectedMachine, bb.getShort(coff).toInt() and 0xFFFF)
        val opt = coff + 20
        assertEquals(expectedMagic, bb.getShort(opt).toInt() and 0xFFFF)
        assertEquals(10, bb.getShort(opt + 68).toInt() and 0xFFFF)
    }

    @Test
    fun elToritoCdromIso_withZeroExternalIsos_hasValidIso9660AndElToritoCatalog() {
        val isoFile = tempFolder.newFile("usbforge_test_cdrom.iso")
        val res = ElToritoIsoBuilder.buildIsoFromCatalog(
            isoFile = isoFile,
            folderDisplayName = "Built-In Instant Boot Drive",
            entries = emptyList()
        )
        assertEquals(2048L * 2048L, res.sizeBytes)
        assertEquals(0, res.isoCount)

        RandomAccessFile(isoFile, "r").use { raf ->
            // LBA 16 Primary Volume Descriptor: type 1 + "CD001"
            val pvd = ByteArray(2048)
            raf.seek(16L * 2048L)
            raf.readFully(pvd)
            assertEquals(1, pvd[0].toInt() and 0xFF)
            assertEquals("CD001", String(pvd, 1, 5, Charsets.US_ASCII))

            // LBA 17 El Torito Boot Record: type 0 + "CD001" + "EL TORITO SPECIFICATION"
            val bootRec = ByteArray(2048)
            raf.seek(17L * 2048L)
            raf.readFully(bootRec)
            assertEquals(0, bootRec[0].toInt() and 0xFF)
            assertEquals("CD001", String(bootRec, 1, 5, Charsets.US_ASCII))
            assertTrue(String(bootRec, 7, 23, Charsets.US_ASCII).startsWith("EL TORITO SPECIFICATION"))

            // LBA 22 El Torito Catalog: header=1, 0x55AA signature, bootable BIOS (0x88, loadSeg=0x07C0, count>=12) + UEFI (0xEF)
            val catalog = ByteArray(2048)
            raf.seek(22L * 2048L)
            raf.readFully(catalog)
            val catBb = ByteBuffer.wrap(catalog).order(ByteOrder.LITTLE_ENDIAN)
            assertEquals(0x01, catalog[0].toInt() and 0xFF)
            assertEquals(0x55, catalog[30].toInt() and 0xFF)
            assertEquals(0xAA, catalog[31].toInt() and 0xFF)
            assertEquals(0x88, catalog[32].toInt() and 0xFF)
            assertEquals(0x07C0, catBb.getShort(34).toInt() and 0xFFFF)
            assertTrue((catBb.getShort(38).toInt() and 0xFFFF) >= 10)
            assertEquals(0xEF, catalog[65].toInt() and 0xFF)
        }
    }

    @Test
    fun appLogBuffer_recordsAndDumpsTimestampedLines() {
        AppLogBuffer.clear()
        AppLogBuffer.log("RootProbe", "su test line")
        val dumped = AppLogBuffer.dump()
        assertEquals(1, dumped.size)
        assertTrue(dumped.first().contains("[RootProbe] su test line"))
    }
}
