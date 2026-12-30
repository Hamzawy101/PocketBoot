package com.example

import com.example.usb.Ext2PersistenceFormatter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

class Ext2PersistenceFormatterTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `item 5a - multi-group Debian persistence partition passes e2fsck with persistence label and conf`() {
        // 450 MiB total -> 4 MiB fake ISO MBR + ~430 MiB trailing ext2 (4 block groups: 0, 1, 2, 3)
        val totalBlocks = 921_600L // 450 MiB @ 512B sectors
        val diskFile = tempFolder.newFile("debian_disk.img")
        FileBackedBlockDevice(diskFile, totalBlocks).use { dev ->
            seedDirtyHybridMbrAndTrailingGarbage(dev, imageBlocks = 8192L)

            val profile = Ext2PersistenceFormatter.resolveProfile("Debian GNU/Linux", "debian-live-12.5.0-amd64-xfce.iso")
            assertEquals(Ext2PersistenceFormatter.PersistenceProfile.DEBIAN, profile)

            val res = Ext2PersistenceFormatter.createPersistencePartition(
                device = dev,
                imageSizeBytes = 8192L * 512L,
                requestedPersistenceMb = 420,
                profile = profile
            )
            assertNotNull(res)
            res!!
            assertEquals("persistence", res.volumeLabel)
            assertTrue(res.wrotePersistenceConf)
            assertEquals(4, res.groupCount) // groups 0, 1 (backup SB), 2 (no backup SB), 3 (power-of-3 backup SB)

            // Verify superblock label & root directory contains persistence.conf with "/ union\n"
            val sbSector = dev.readSectors(res.startLba + 2L, 1)
            val label = String(sbSector, 120, 16, Charsets.US_ASCII).trimEnd('\u0000')
            assertEquals("persistence", label)

            val confContent = readConfBlockFromRoot(dev, res.startLba)
            assertEquals("/ union\n", confContent)

            // Extract partition and run real e2fsck -fn
            val partFile = tempFolder.newFile("debian_part.ext2")
            extractPartitionToFile(diskFile, res.startLba, res.sectorCount, partFile)
            runE2fsckAndAssertClean(partFile)
        }
    }

    @Test
    fun `item 5b - multi-group Ubuntu persistence uses casper-rw or writable without persistence_conf and passes e2fsck`() {
        val totalBlocks = 655_360L // 320 MiB -> multi-group (3 groups @ 128 MiB/group)
        val legacyFile = tempFolder.newFile("ubuntu18_disk.img")
        FileBackedBlockDevice(legacyFile, totalBlocks).use { dev ->
            seedDirtyHybridMbrAndTrailingGarbage(dev, imageBlocks = 4096L)

            val profile18 = Ext2PersistenceFormatter.resolveProfile("Ubuntu Linux", "ubuntu-18.04.6-desktop-amd64.iso")
            assertEquals(Ext2PersistenceFormatter.PersistenceProfile.UBUNTU_CASPER, profile18)

            val res = Ext2PersistenceFormatter.createPersistencePartition(
                device = dev,
                imageSizeBytes = 4096L * 512L,
                requestedPersistenceMb = 290,
                profile = profile18
            )!!
            assertEquals("casper-rw", res.volumeLabel)
            assertFalse(res.wrotePersistenceConf)
            assertTrue(res.groupCount >= 2)

            val rootNames = readRootEntryNames(dev, res.startLba)
            assertTrue(rootNames.contains("lost+found"))
            assertFalse("Ubuntu casper-rw must not include Debian persistence.conf", rootNames.contains("persistence.conf"))

            val partFile = tempFolder.newFile("ubuntu18_part.ext2")
            extractPartitionToFile(legacyFile, res.startLba, res.sectorCount, partFile)
            runE2fsckAndAssertClean(partFile)
        }

        val modernFile = tempFolder.newFile("ubuntu24_disk.img")
        FileBackedBlockDevice(modernFile, totalBlocks).use { dev ->
            seedDirtyHybridMbrAndTrailingGarbage(dev, imageBlocks = 4096L)

            val profile24 = Ext2PersistenceFormatter.resolveProfile("Ubuntu Linux", "ubuntu-24.04.2-desktop-amd64.iso")
            assertEquals(Ext2PersistenceFormatter.PersistenceProfile.UBUNTU_WRITABLE, profile24)

            val res = Ext2PersistenceFormatter.createPersistencePartition(
                device = dev,
                imageSizeBytes = 4096L * 512L,
                requestedPersistenceMb = 290,
                profile = profile24
            )!!
            assertEquals("writable", res.volumeLabel)
            assertFalse(res.wrotePersistenceConf)

            val partFile = tempFolder.newFile("ubuntu24_part.ext2")
            extractPartitionToFile(modernFile, res.startLba, res.sectorCount, partFile)
            runE2fsckAndAssertClean(partFile)
        }
    }

    @Test
    fun `item 8 - GPT isohybrid ISO gets valid GPT persistence entry with updated primary and backup headers and CRCs`() {
        val totalBlocks = 655_360L // 320 MiB @ 512B sectors
        val isoEndLba = 16_384L // 8 MiB isohybrid ISO with protective MBR + GPT
        val diskFile = tempFolder.newFile("ubuntu_gpt_disk.img")
        FileBackedBlockDevice(diskFile, totalBlocks).use { dev ->
            seedIsohybridGptDisk(dev, isoLastLba = isoEndLba - 1L)

            val res = Ext2PersistenceFormatter.createPersistencePartition(
                device = dev,
                imageSizeBytes = isoEndLba * 512L,
                requestedPersistenceMb = 280,
                profile = Ext2PersistenceFormatter.PersistenceProfile.UBUNTU_WRITABLE
            )
            assertNotNull(res)
            res!!
            assertTrue("GPT isohybrid ISO must update GPT, not only MBR", res.usedGpt)
            assertEquals("writable", res.volumeLabel)
            assertTrue("Persistence partition must start after existing GPT ISO partition", res.startLba >= isoEndLba)

            // Verify protective MBR slot 0 remains type 0xEE and covers full disk
            val mbr = dev.readSectors(0L, 1)
            assertEquals(0xEE, mbr[446 + 4].toInt() and 0xFF)
            val protSize = ByteBuffer.wrap(mbr).order(ByteOrder.LITTLE_ENDIAN).getInt(446 + 12).toLong() and 0xFFFFFFFFL
            assertEquals(totalBlocks - 1L, protSize)

            // Verify Primary GPT Header (LBA 1) CRC32, backupLBA, and partition entry array CRC32
            val lastDiskLba = totalBlocks - 1L
            val primaryHdr = dev.readSectors(1L, 1)
            val pBb = ByteBuffer.wrap(primaryHdr).order(ByteOrder.LITTLE_ENDIAN)
            assertEquals("EFI PART", String(primaryHdr, 0, 8, Charsets.US_ASCII))
            assertEquals(1L, pBb.getLong(24))
            assertEquals(lastDiskLba, pBb.getLong(32))
            assertEquals(pBb.getInt(16), Ext2PersistenceFormatter.computeGptHeaderCrc(primaryHdr, pBb.getInt(12)))

            val primaryEntries = dev.readSectors(pBb.getLong(72), 32)
            val primaryArrCrc = Ext2PersistenceFormatter.crc32(primaryEntries, 0, 128 * 128)
            assertEquals(primaryArrCrc, pBb.getInt(88))

            // Verify Backup GPT Header (lastDiskLba) & Backup Entry Array
            val backupHdr = dev.readSectors(lastDiskLba, 1)
            val bBb = ByteBuffer.wrap(backupHdr).order(ByteOrder.LITTLE_ENDIAN)
            assertEquals("EFI PART", String(backupHdr, 0, 8, Charsets.US_ASCII))
            assertEquals(lastDiskLba, bBb.getLong(24))
            assertEquals(1L, bBb.getLong(32))
            assertEquals(bBb.getInt(16), Ext2PersistenceFormatter.computeGptHeaderCrc(backupHdr, bBb.getInt(12)))
            val backupEntries = dev.readSectors(bBb.getLong(72), 32)
            val backupArrCrc = Ext2PersistenceFormatter.crc32(backupEntries, 0, 128 * 128)
            assertEquals(primaryArrCrc, backupArrCrc)
            assertEquals(backupArrCrc, bBb.getInt(88))

            // Verify new entry sits at slot 1 with Linux FS GUID, matching LBA range, and UTF-16LE name "writable"
            val entryOff = 1 * 128
            val eBb = ByteBuffer.wrap(primaryEntries, entryOff, 128).slice().order(ByteOrder.LITTLE_ENDIAN)
            val expectedTypeGuidBytes = byteArrayOf(
                0xAF.toByte(), 0x3D.toByte(), 0xC6.toByte(), 0x0F.toByte(),
                0x83.toByte(), 0x84.toByte(),
                0x72.toByte(), 0x47.toByte(),
                0x8E.toByte(), 0x79.toByte(), 0x3D.toByte(), 0x69.toByte(),
                0xD8.toByte(), 0x47.toByte(), 0x7D.toByte(), 0xE4.toByte()
            )
            assertTrue(
                "Entry type GUID must be Linux filesystem data 0FC63DAF-...",
                primaryEntries.copyOfRange(entryOff, entryOff + 16).contentEquals(expectedTypeGuidBytes)
            )
            assertEquals(res.startLba, eBb.getLong(32))
            assertEquals(res.startLba + res.sectorCount - 1L, eBb.getLong(40))
            assertTrue("Partition must stay within lastUsableLBA", eBb.getLong(40) <= pBb.getLong(48))
            val nameChars = CharArray(8) { idx -> (eBb.getShort(56 + idx * 2).toInt() and 0xFFFF).toChar() }
            assertEquals("writable", String(nameChars))

            // Extract and verify ext2 passes real e2fsck -fn
            val partFile = tempFolder.newFile("ubuntu_gpt_part.ext2")
            extractPartitionToFile(diskFile, res.startLba, res.sectorCount, partFile)
            runE2fsckAndAssertClean(partFile)
        }
    }

    private fun seedIsohybridGptDisk(dev: FileBackedBlockDevice, isoLastLba: Long) {
        val mbr = ByteArray(512)
        mbr[510] = 0x55.toByte()
        mbr[511] = 0xAA.toByte()
        mbr[446 + 4] = 0xEE.toByte() // Protective MBR
        ByteBuffer.wrap(mbr).order(ByteOrder.LITTLE_ENDIAN).apply {
            putInt(446 + 8, 1)
            putInt(446 + 12, isoLastLba.toInt())
        }
        dev.writeSectors(0L, mbr)

        val entries = ByteArray(128 * 128)
        val eBb = ByteBuffer.wrap(entries).order(ByteOrder.LITTLE_ENDIAN)
        // Slot 0 occupied by ISO partition
        entries[0] = 0xA2.toByte()
        eBb.putLong(32, 64L)
        eBb.putLong(40, isoLastLba - 40L)
        val arrCrc = Ext2PersistenceFormatter.crc32(entries, 0, entries.size)

        val header = ByteArray(512)
        "EFI PART".toByteArray(Charsets.US_ASCII).copyInto(header, 0)
        val hBb = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
        hBb.putInt(8, 0x00010000) // revision 1.0
        hBb.putInt(12, 92)        // header size
        hBb.putLong(24, 1L)       // myLBA
        hBb.putLong(32, isoLastLba) // alternateLBA (originally at end of ISO)
        hBb.putLong(40, 34L)      // firstUsableLBA
        hBb.putLong(48, isoLastLba - 33L) // lastUsableLBA
        hBb.putLong(72, 2L)       // partitionEntryLBA
        hBb.putInt(80, 128)       // numEntries
        hBb.putInt(84, 128)       // entrySize
        hBb.putInt(88, arrCrc)    // partitionEntryArrayCRC32
        hBb.putInt(16, Ext2PersistenceFormatter.computeGptHeaderCrc(header, 92))

        dev.writeSectors(1L, header)
        dev.writeSectors(2L, entries)
    }

    private fun seedDirtyHybridMbrAndTrailingGarbage(dev: FileBackedBlockDevice, imageBlocks: Long) {
        val mbr = ByteArray(512)
        mbr[510] = 0x55.toByte()
        mbr[511] = 0xAA.toByte()
        mbr[446] = 0x80.toByte()
        mbr[446 + 4] = 0x17.toByte()
        ByteBuffer.wrap(mbr).order(ByteOrder.LITTLE_ENDIAN).apply {
            putInt(446 + 8, 0)
            putInt(446 + 12, imageBlocks.toInt())
        }
        dev.writeSectors(0L, mbr)

        // Write non-zero garbage into block group 1, 2, 3 metadata regions to ensure Ext2PersistenceFormatter overwrites them cleanly
        val dirty = ByteArray(4096) { 0x5A }
        val baseLba = ((imageBlocks + 2047L) / 2048L) * 2048L
        for (g in 1..3) {
            val gBaseLba = baseLba + g * 32768L * 8L
            if (gBaseLba + 80L < dev.totalBlocks) {
                dev.writeSectors(gBaseLba, dirty)
                dev.writeSectors(gBaseLba + 16L, dirty)
                dev.writeSectors(gBaseLba + 32L, dirty)
            }
        }
    }

    private fun readRootEntryNames(dev: FileBackedBlockDevice, partStartLba: Long): List<String> {
        val sbBytes = dev.readSectors(partStartLba + 2L, 1)
        val gdtBytes = dev.readSectors(partStartLba + 8L, 8)
        val itableBlock = ByteBuffer.wrap(gdtBytes).order(ByteOrder.LITTLE_ENDIAN).getInt(8)
        val rootInodeBytes = dev.readSectors(partStartLba + itableBlock * 8L, 1)
        val rootBlock = ByteBuffer.wrap(rootInodeBytes, 128, 128).slice().order(ByteOrder.LITTLE_ENDIAN).getInt(40)
        val dirBytes = dev.readSectors(partStartLba + rootBlock * 8L, 8)
        val names = ArrayList<String>()
        var off = 0
        while (off + 8 <= dirBytes.size) {
            val db = ByteBuffer.wrap(dirBytes, off, 8).slice().order(ByteOrder.LITTLE_ENDIAN)
            val inode = db.getInt(0)
            val recLen = db.getShort(4).toInt() and 0xFFFF
            val nameLen = dirBytes[off + 6].toInt() and 0xFF
            if (recLen <= 0) break
            if (inode != 0 && nameLen > 0) {
                names.add(String(dirBytes, off + 8, nameLen, Charsets.US_ASCII))
            }
            off += recLen
        }
        assertTrue(sbBytes.size == 512)
        return names
    }

    private fun readConfBlockFromRoot(dev: FileBackedBlockDevice, partStartLba: Long): String {
        val gdtBytes = dev.readSectors(partStartLba + 8L, 8)
        val itableBlock = ByteBuffer.wrap(gdtBytes).order(ByteOrder.LITTLE_ENDIAN).getInt(8)
        // Inode 12 (persistence.conf) sits at index 11 inside inode table -> block 0 byte 11*128 = 1408 -> sector 2 offset 384
        val inodeSec = dev.readSectors(partStartLba + itableBlock * 8L + 2L, 1)
        val ib = ByteBuffer.wrap(inodeSec, 384, 128).slice().order(ByteOrder.LITTLE_ENDIAN)
        val fileSize = ib.getInt(4)
        val dataBlock = ib.getInt(40)
        val dataBytes = dev.readSectors(partStartLba + dataBlock * 8L, 8)
        return String(dataBytes, 0, fileSize, Charsets.US_ASCII)
    }

    private fun extractPartitionToFile(diskFile: File, startLba: Long, sectorCount: Long, outFile: File) {
        RandomAccessFile(diskFile, "r").use { src ->
            RandomAccessFile(outFile, "rw").use { dst ->
                dst.setLength(sectorCount * 512L)
                src.seek(startLba * 512L)
                val buf = ByteArray(1024 * 1024)
                var rem = sectorCount * 512L
                while (rem > 0L) {
                    val chunk = minOf(rem, buf.size.toLong()).toInt()
                    val n = src.read(buf, 0, chunk)
                    if (n <= 0) break
                    dst.write(buf, 0, n)
                    rem -= n
                }
            }
        }
    }

    private fun runE2fsckAndAssertClean(partFile: File) {
        val e2fsck = File("/usr/sbin/e2fsck").takeIf { it.exists() }
            ?: File("/sbin/e2fsck").takeIf { it.exists() }
            ?: error("e2fsck binary not found in environment")
        val proc = ProcessBuilder(e2fsck.absolutePath, "-fn", partFile.absolutePath)
            .redirectErrorStream(true)
            .start()
        val output = proc.inputStream.bufferedReader().readText()
        val exitCode = proc.waitFor()
        assertEquals("e2fsck -fn failed:\n$output", 0, exitCode)
    }
}
