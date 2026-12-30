package com.example

import com.example.usb.BlockDevice
import com.example.usb.Fat32Formatter
import com.example.usb.FlashOptions
import com.example.usb.OpticalReaderFactory
import com.example.usb.PartitionSchemeChoice
import com.example.usb.SeekableByteSource
import com.example.usb.UdfReader
import com.example.usb.UsbFlashEngine
import com.example.usb.WimSplitter
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.UUID

class WindowsUdfAndWimTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `item 3a - UdfReader prefers UDF over ISO9660 bridge and reads multi-extent over 4 GiB files`() {
        val isoFile = tempFolder.newFile("win11_udf_4gib.iso")
        val largeWimSize = 4_500_000_000L // > 4 GiB!
        val bootMgrBytes = "BOOTMGR_EFI_PAYLOAD".toByteArray()
        val efiBootBytes = "BOOTX64_EFI_PAYLOAD".toByteArray()
        val tailMarker = "TAIL_AT_4_5GB_MARK!".toByteArray()

        buildSyntheticUdfIsoWithBridge(
            target = isoFile,
            volumeId = "CCCOMA_X64FRE_EN-US_DV9",
            files = listOf(
                SyntheticUdfFile("bootmgr.efi", bootMgrBytes, totalSizeOverride = bootMgrBytes.size.toLong()),
                SyntheticUdfFile("efi/boot/bootx64.efi", efiBootBytes, totalSizeOverride = efiBootBytes.size.toLong()),
                SyntheticUdfFile(
                    path = "sources/install.wim",
                    headBytes = "MSWIM\u0000\u0000\u0000".toByteArray(),
                    tailBytes = tailMarker,
                    totalSizeOverride = largeWimSize
                )
            )
        )

        RandomAccessFile(isoFile, "r").use { raf ->
            val reader = OpticalReaderFactory.openBestReader(raf.channel)
            assertTrue("Should choose UdfReader over ISO9660 bridge", reader is UdfReader)
            val udf = reader as UdfReader
            assertEquals("CCCOMA_X64FRE_EN-US_DV9", udf.volumeId)

            val entries = udf.listAllEntries()
            val byPath = entries.associateBy { it.fullPath }
            assertTrue(byPath["sources"]?.isDirectory == true)
            assertTrue(byPath["efi/boot"]?.isDirectory == true)
            assertEquals(largeWimSize, byPath["sources/install.wim"]?.sizeBytes)

            val bootEntry = byPath["efi/boot/bootx64.efi"]!!
            val bootRead = ByteArray(bootEntry.sizeBytes.toInt())
            assertEquals(bootRead.size, udf.openSeekableSource(bootEntry).readAt(0L, bootRead, 0, bootRead.size))
            assertArrayEquals(efiBootBytes, bootRead)

            // Verify >4 GiB extent seek & read near end of 4.5 GB sparse install.wim
            val wimEntry = byPath["sources/install.wim"]!!
            val wimSource = udf.openSeekableSource(wimEntry)
            val tailOut = wimSource.readExact(largeWimSize - tailMarker.size, tailMarker.size)
            assertArrayEquals(tailMarker, tailOut)
        }
    }

    @Test
    fun `item 3b - WimSplitter splits non-solid WIM into valid spanned SWM parts and rejects solid WIM`() {
        val metaBlob = ByteArray(1500) { (0x10 + (it % 71)).toByte() }
        val file1 = ByteArray(2500) { (0x20 + (it % 83)).toByte() }
        val file2 = ByteArray(2600) { (0x40 + (it % 97)).toByte() }
        val file3 = ByteArray(2400) { (0x60 + (it % 67)).toByte() }
        val xmlBytes = "<WIM><TOTALBYTES>9000</TOTALBYTES></WIM>".toByteArray(Charsets.UTF_16LE)

        val wimBytes = buildSyntheticWim(
            flags = 0x00020002, // LZX + compression, non-solid
            metadata = metaBlob,
            fileBlobs = listOf(file1, file2, file3),
            xmlBytes = xmlBytes
        )

        val source = ByteArraySeekableSource(wimBytes)
        val plan = WimSplitter.planSplit(source, baseFileName = "install.wim", maxPartBytes = 64L * 1024L)
        // Test splitting with 64 KiB cap? Above blobs are ~9 KB total, so test explicit 64 KiB boundary with 70 KiB data!
        assertEquals(1, plan.totalParts)

        val big1 = ByteArray(40_000) { (it and 0xFF).toByte() }
        val big2 = ByteArray(40_000) { ((it * 3) and 0xFF).toByte() }
        val big3 = ByteArray(40_000) { ((it * 7) and 0xFF).toByte() }
        val multiPartWim = buildSyntheticWim(
            flags = 0x00020002,
            metadata = metaBlob,
            fileBlobs = listOf(big1, big2, big3),
            xmlBytes = xmlBytes
        )
        val multiSource = ByteArraySeekableSource(multiPartWim)
        val multiPlan = WimSplitter.planSplit(multiSource, baseFileName = "install.wim", maxPartBytes = 65_536L)
        assertTrue("Expected >= 2 swm parts, got ${multiPlan.totalParts}", multiPlan.totalParts >= 2)
        assertEquals("install.swm", multiPlan.parts[0].fileName)
        assertEquals("install2.swm", multiPlan.parts[1].fileName)

        val emittedParts = multiPlan.parts.associate { part ->
            val out = java.io.ByteArrayOutputStream()
            WimSplitter.streamPart(multiSource, multiPlan, part) { buf, len -> out.write(buf, 0, len) }
            val bytes = out.toByteArray()
            assertEquals(part.exactSizeBytes, bytes.size.toLong())
            part.partNumber to bytes
        }

        // Parse Part 1 SWM header & global lookup table
        val p1 = emittedParts[1]!!
        val hb1 = ByteBuffer.wrap(p1).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals("MSWIM\u0000\u0000\u0000", String(p1, 0, 8, Charsets.US_ASCII))
        assertTrue((hb1.getInt(16) and 0x08) != 0) // FLAG_HEADER_SPANNED
        assertEquals(1, hb1.getShort(40).toInt() and 0xFFFF)
        assertEquals(multiPlan.totalParts, hb1.getShort(42).toInt() and 0xFFFF)

        val tableSize = (hb1.getLong(48) and 0x00FFFFFFFFFFFFFFL).toInt()
        val tableOffset = hb1.getLong(56).toInt()
        assertEquals(4 * 50, tableSize) // 1 metadata + 3 file blobs

        val reconstructed = ArrayList<ByteArray>()
        for (i in 0 until 4) {
            val off = tableOffset + i * 50
            val tb = ByteBuffer.wrap(p1, off, 50).slice().order(ByteOrder.LITTLE_ENDIAN)
            val rSize = (tb.getLong(0) and 0x00FFFFFFFFFFFFFFL).toInt()
            val rOffset = tb.getLong(8).toInt()
            val rPart = tb.getShort(24).toInt() and 0xFFFF
            val partBytes = emittedParts[rPart]!!
            reconstructed.add(partBytes.copyOfRange(rOffset, rOffset + rSize))
        }
        assertArrayEquals(metaBlob, reconstructed[0])
        assertArrayEquals(big1, reconstructed[1])
        assertArrayEquals(big2, reconstructed[2])
        assertArrayEquals(big3, reconstructed[3])

        // Solid/LZMS WIM must be rejected cleanly
        val solidWim = buildSyntheticWim(
            flags = 0x00080002, // FLAG_HEADER_COMPRESS_LZMS
            metadata = metaBlob,
            fileBlobs = listOf(file1),
            xmlBytes = xmlBytes
        )
        var rejected = false
        try {
            WimSplitter.planSplit(ByteArraySeekableSource(solidWim))
        } catch (e: IllegalStateException) {
            rejected = e.message?.contains("LZMS", ignoreCase = true) == true
        }
        assertTrue("Solid LZMS WIM should be rejected", rejected)
    }

    @Test
    fun `item 3c - Windows deploy handles UDF + splits install_wim to swm and aborts BEFORE erasing on insufficient capacity or non-splittable 4GB file`() {
        val isoFile = tempFolder.newFile("win_split_deploy.iso")
        val metaBlob = ByteArray(1024) { 0x11 }
        val f1 = ByteArray(48_000) { (it and 0xFF).toByte() }
        val f2 = ByteArray(48_000) { ((it + 7) and 0xFF).toByte() }
        val xml = "<WIM/>".toByteArray(Charsets.UTF_16LE)
        val wimBytes = buildSyntheticWim(0x00020002, metaBlob, listOf(f1, f2), xml)
        val bootData = "EFI_BOOT_BINARY".toByteArray()

        buildSyntheticUdfIsoWithBridge(
            target = isoFile,
            volumeId = "WIN11_TEST",
            files = listOf(
                SyntheticUdfFile("efi/boot/bootx64.efi", bootData, bootData.size.toLong()),
                SyntheticUdfFile("sources/install.wim", wimBytes, wimBytes.size.toLong())
            )
        )

        // 1. Pre-erase capacity failure: sentinel pattern on disk MUST NOT be touched!
        val tinyDisk = SentinelBlockDevice(totalBlocks = 10_000L, sentinelByte = 0xA5.toByte())
        RandomAccessFile(isoFile, "r").use { raf ->
            var threwTiny = false
            try {
                UsbFlashEngine.deployOpticalImageToFat32(
                    channel = raf.channel,
                    device = tinyDisk,
                    imageDisplayName = "win_split_deploy.iso",
                    targetDeviceName = "TinyUSB",
                    options = FlashOptions(quickFormat = false)
                )
            } catch (_: IllegalStateException) {
                threwTiny = true
            }
            assertTrue("Must reject disk too small for FAT32 before erasing", threwTiny)
            assertEquals("Zero sectors must be written on undersized disk", 0, tinyDisk.writeCount)
        }

        val small33MbDisk = SentinelBlockDevice(totalBlocks = 68_000L, sentinelByte = 0xA5.toByte()) // ~33 MiB usable
        val tooBigIso = tempFolder.newFile("too_big_for_33mb.iso")
        buildSyntheticUdfIsoWithBridge(
            target = tooBigIso,
            volumeId = "WIN11_BIG",
            files = listOf(
                SyntheticUdfFile("sources/boot.wim", ByteArray(1024) { 1 }, 36L * 1024L * 1024L)
            )
        )
        RandomAccessFile(tooBigIso, "r").use { raf ->
            var threw = false
            try {
                UsbFlashEngine.deployOpticalImageToFat32(
                    channel = raf.channel,
                    device = small33MbDisk,
                    imageDisplayName = "too_big.iso",
                    targetDeviceName = "TestUSB",
                    options = FlashOptions(quickFormat = false)
                )
            } catch (e: IllegalStateException) {
                threw = e.message?.contains("insufficient", ignoreCase = true) == true
            }
            assertTrue("Must reject insufficient capacity before erasing", threw)
            assertEquals("Zero sectors must be written before pre-erase checks pass", 0, small33MbDisk.writeCount)
        }

        // 2. Non-splittable >4 GiB file (not install.wim) must fail BEFORE erasing (never skip!)
        val nonWim4GbIso = tempFolder.newFile("non_wim_4gb.iso")
        buildSyntheticUdfIsoWithBridge(
            target = nonWim4GbIso,
            volumeId = "WIN11_NONSPLIT",
            files = listOf(
                SyntheticUdfFile("sources/huge_blob.bin", ByteArray(64) { 2 }, 4_500_000_000L)
            )
        )
        val guardDisk = SentinelBlockDevice(totalBlocks = 100_000L, sentinelByte = 0x5A.toByte())
        RandomAccessFile(nonWim4GbIso, "r").use { raf ->
            var threw = false
            try {
                UsbFlashEngine.deployOpticalImageToFat32(
                    channel = raf.channel,
                    device = guardDisk,
                    imageDisplayName = "non_wim_4gb.iso",
                    targetDeviceName = "TestUSB",
                    options = FlashOptions(quickFormat = false)
                )
            } catch (e: IllegalStateException) {
                threw = e.message?.contains("exceeds FAT32's 4 GiB limit", ignoreCase = true) == true
            }
            assertTrue("Must reject >4 GiB non-WIM file instead of skipping", threw)
            assertEquals("Zero sectors must be written when >4 GiB file cannot be split", 0, guardDisk.writeCount)
        }

        // 3. Successful UDF deployment with install.wim -> install.swm + install2.swm on FAT32
        val targetDisk = InMemoryBlockDevice(totalBlocks = 80_000L, blockSize = 512)
        RandomAccessFile(isoFile, "r").use { raf ->
            val res = UsbFlashEngine.deployOpticalImageToFat32(
                channel = raf.channel,
                device = targetDisk,
                imageDisplayName = "win_split_deploy.iso",
                targetDeviceName = "TestUSB",
                options = FlashOptions(partitionScheme = PartitionSchemeChoice.GPT),
                verifyAfterFlash = true,
                wimMaxPartBytes = 65_536L
            )
            assertTrue(res.bytesWritten > wimBytes.size)
            assertTrue(res.verified)
            assertTrue(res.warnings.any { it.contains(".swm") })
        }

        // Verify install.swm and install2.swm actually exist in FAT32 sources/ directory on targetDisk!
        val vbr = targetDisk.readSectors(2048L, 1)
        val vbrBb = ByteBuffer.wrap(vbr).order(ByteOrder.LITTLE_ENDIAN)
        val spc = vbr[13].toInt() and 0xFF
        val resSec = vbrBb.getShort(14).toInt() and 0xFFFF
        val fatSec = vbrBb.getInt(36).toLong() and 0xFFFFFFFFL
        val dataStart = 2048L + resSec + 2L * fatSec
        val fatBytes = targetDisk.readSectors(2048L + resSec, fatSec.toInt())
        val fatBb = ByteBuffer.wrap(fatBytes).order(ByteOrder.LITTLE_ENDIAN)

        fun readClusterChain(start: Int): ByteArray {
            val chunks = ArrayList<ByteArray>()
            var c = start
            while (c in 2 until 0x0FFFFFF8) {
                chunks.add(targetDisk.readSectors(dataStart + (c - 2L) * spc, spc))
                c = fatBb.getInt(c * 4) and 0x0FFFFFFF
            }
            return chunks.fold(ByteArray(0)) { acc, b -> acc + b }
        }

        fun listDirNames(cluster: Int): Map<String, Int> {
            val bytes = readClusterChain(cluster)
            val map = HashMap<String, Int>()
            val lfn = HashMap<Int, String>()
            var off = 0
            while (off + 32 <= bytes.size) {
                val first = bytes[off].toInt() and 0xFF
                if (first == 0) break
                val attr = bytes[off + 11].toInt() and 0xFF
                if (attr == 0x0F) {
                    val seq = first and 0x1F
                    val charOffsets = intArrayOf(1, 3, 5, 7, 9, 14, 16, 18, 20, 22, 24, 28, 30)
                    val sb = StringBuilder()
                    for (co in charOffsets) {
                        val code = (bytes[off + co].toInt() and 0xFF) or ((bytes[off + co + 1].toInt() and 0xFF) shl 8)
                        if (code == 0 || code == 0xFFFF) break
                        sb.append(code.toChar())
                    }
                    lfn[seq] = sb.toString()
                } else {
                    val eb = ByteBuffer.wrap(bytes, off, 32).slice().order(ByteOrder.LITTLE_ENDIAN)
                    val cl = ((eb.getShort(20).toInt() and 0xFFFF) shl 16) or (eb.getShort(26).toInt() and 0xFFFF)
                    val name = if (lfn.isNotEmpty()) {
                        (1..lfn.size).joinToString("") { lfn[it] ?: "" }.also { lfn.clear() }
                    } else String(bytes, off, 11, Charsets.US_ASCII).trim()
                    map[name] = cl
                }
                off += 32
            }
            return map
        }

        val rootMap = listDirNames(2)
        val sourcesCluster = rootMap["sources"] ?: throw AssertionError("Missing 'sources' directory")
        val sourcesMap = listDirNames(sourcesCluster)
        assertTrue("Expected install.swm in sources/", sourcesMap.containsKey("install.swm"))
        assertTrue("Expected install2.swm in sources/", sourcesMap.containsKey("install2.swm"))
        assertTrue("Original oversized install.wim must not be left unsplit", !sourcesMap.containsKey("install.wim"))
    }

    // -------------------------------------------------------------------------
    // Test helpers: synthetic UDF + ISO9660 bridge builder & synthetic WIM builder
    // -------------------------------------------------------------------------

    private data class SyntheticUdfFile(
        val path: String,
        val headBytes: ByteArray,
        val totalSizeOverride: Long,
        val tailBytes: ByteArray = ByteArray(0)
    )

    private class SentinelBlockDevice(
        override val totalBlocks: Long,
        private val sentinelByte: Byte,
        override val blockSize: Int = 512
    ) : BlockDevice {
        var writeCount = 0
        override fun readSectors(lba: Long, blockCount: Int): ByteArray {
            return ByteArray(blockCount * blockSize) { sentinelByte }
        }
        override fun writeSectors(lba: Long, data: ByteArray) {
            writeCount++
        }
        override fun synchronizeCache() {}
        override fun close() {}
    }

    private class ByteArraySeekableSource(private val bytes: ByteArray) : SeekableByteSource {
        override val size: Long = bytes.size.toLong()
        override fun readAt(offset: Long, dst: ByteArray, dstOffset: Int, len: Int): Int {
            if (offset < 0 || offset >= bytes.size) return -1
            val n = minOf(len.toLong(), bytes.size - offset).toInt()
            System.arraycopy(bytes, offset.toInt(), dst, dstOffset, n)
            return n
        }
    }

    private fun buildSyntheticWim(
        flags: Int,
        metadata: ByteArray,
        fileBlobs: List<ByteArray>,
        xmlBytes: ByteArray
    ): ByteArray {
        val allBlobs = listOf(metadata to true) + fileBlobs.map { it to false }
        var cursor = 208L
        val offsets = LongArray(allBlobs.size)
        for (i in allBlobs.indices) {
            offsets[i] = cursor
            cursor += allBlobs[i].first.size
        }
        val lookupOffset = cursor
        val lookupSize = allBlobs.size * 50L
        val xmlOffset = lookupOffset + lookupSize
        val totalLen = (xmlOffset + xmlBytes.size).toInt()

        val out = ByteArray(totalLen)
        val hb = ByteBuffer.wrap(out).order(ByteOrder.LITTLE_ENDIAN)
        "MSWIM\u0000\u0000\u0000".toByteArray(Charsets.US_ASCII).copyInto(out, 0)
        hb.putInt(8, 208)
        hb.putInt(12, 0x00010D00)
        hb.putInt(16, flags)
        hb.putInt(20, 32768)
        val guid = UUID.randomUUID()
        hb.putLong(24, guid.mostSignificantBits)
        hb.putLong(32, guid.leastSignificantBits)
        hb.putShort(40, 1)
        hb.putShort(42, 1)
        hb.putInt(44, 1)

        fun writeShortHdr(off: Int, sz: Long, fl: Int, dataOff: Long, origSz: Long) {
            val packed = (sz and 0x00FFFFFFFFFFFFFFL) or ((fl.toLong() and 0xFFL) shl 56)
            hb.putLong(off, packed)
            hb.putLong(off + 8, dataOff)
            hb.putLong(off + 16, origSz)
        }

        writeShortHdr(48, lookupSize, 0, lookupOffset, lookupSize)
        writeShortHdr(72, xmlBytes.size.toLong(), 0, xmlOffset, xmlBytes.size.toLong())
        writeShortHdr(96, metadata.size.toLong(), 0x02, offsets[0], metadata.size.toLong())
        hb.putInt(120, 1)

        val sha1Digest = MessageDigest.getInstance("SHA-1")
        for (i in allBlobs.indices) {
            val (blob, isMeta) = allBlobs[i]
            blob.copyInto(out, offsets[i].toInt())
            val lOff = lookupOffset.toInt() + i * 50
            val fl = if (isMeta) 0x02 else 0x00
            writeShortHdr(lOff, blob.size.toLong(), fl, offsets[i], blob.size.toLong())
            hb.putShort(lOff + 24, 1)
            hb.putInt(lOff + 26, 1)
            sha1Digest.reset()
            sha1Digest.digest(blob).copyInto(out, lOff + 30)
        }
        xmlBytes.copyInto(out, xmlOffset.toInt())
        return out
    }

    private fun buildSyntheticUdfIsoWithBridge(
        target: File,
        volumeId: String,
        files: List<SyntheticUdfFile>
    ) {
        val sectorSize = 2048
        val partStartLba = 300L
        // Allocate blocks inside partition:
        // 0: FSD (tag 256)
        // 1: Root FE (tag 261)
        // 2: Root dir FIDs
        // Subsequent blocks for dirs, FEs, and file data (sparse files advance logical LBA without writing zeros unless tailBytes present)
        RandomAccessFile(target, "rw").use { raf ->
            fun writeSector(lba: Long, sec: ByteArray) {
                raf.seek(lba * sectorSize)
                raf.write(sec, 0, minOf(sec.size, sectorSize))
            }

            // Minimal ISO9660 bridge at LBA 16 (PVD) + LBA 17 (Term) with root at LBA 20 (README.TXT)
            val isoPvd = ByteArray(sectorSize)
            isoPvd[0] = 1
            "CD001".toByteArray(Charsets.US_ASCII).copyInto(isoPvd, 1)
            volumeId.padEnd(32, ' ').take(32).toByteArray(Charsets.US_ASCII).copyInto(isoPvd, 40)
            ByteBuffer.wrap(isoPvd).order(ByteOrder.LITTLE_ENDIAN).apply {
                putInt(156 + 2, 20)
                putInt(156 + 10, 2048)
            }
            writeSector(16L, isoPvd)
            val isoTerm = ByteArray(sectorSize).apply {
                this[0] = 255.toByte()
                "CD001".toByteArray(Charsets.US_ASCII).copyInto(this, 1)
            }
            writeSector(17L, isoTerm)

            // VDS at LBA 32..35
            val vdsStart = 32L
            val pvd = ByteArray(sectorSize)
            putUdfTag(pvd, 1, vdsStart)
            encodeOstaDString(volumeId, pvd, 24, 32)
            writeSector(vdsStart, pvd)

            val partDesc = ByteArray(sectorSize)
            putUdfTag(partDesc, 5, vdsStart + 1)
            ByteBuffer.wrap(partDesc).order(ByteOrder.LITTLE_ENDIAN).apply {
                putShort(22, 0)
                putInt(188, partStartLba.toInt())
                putInt(192, 0x10000000)
            }
            writeSector(vdsStart + 1, partDesc)

            val lvd = ByteArray(sectorSize)
            putUdfTag(lvd, 6, vdsStart + 2)
            encodeOstaDString(volumeId, lvd, 84, 128)
            ByteBuffer.wrap(lvd).order(ByteOrder.LITTLE_ENDIAN).apply {
                putInt(212, sectorSize)
                putInt(248, sectorSize) // FSD long_ad len
                putInt(252, 0)          // FSD block 0 in part 0
                putShort(256, 0)
                putInt(264, 6)          // mapTableLength
                putInt(268, 1)          // numPartitionMaps
            }
            lvd[440] = 1
            lvd[441] = 6
            writeSector(vdsStart + 2, lvd)

            val td = ByteArray(sectorSize)
            putUdfTag(td, 8, vdsStart + 3)
            writeSector(vdsStart + 3, td)

            // AVDP at LBA 256
            val avdp = ByteArray(sectorSize)
            putUdfTag(avdp, 2, 256L)
            ByteBuffer.wrap(avdp).order(ByteOrder.LITTLE_ENDIAN).apply {
                putInt(16, 4 * sectorSize)
                putInt(20, vdsStart.toInt())
            }
            writeSector(256L, avdp)

            // Build directory tree in partition starting at block 0 (FSD)
            class DirNode(val name: String) {
                var feBlock: Int = -1
                var dataBlock: Int = -1
                val subdirs = LinkedHashMap<String, DirNode>()
                val leafFiles = ArrayList<Pair<String, SyntheticUdfFile>>()
            }

            val rootNode = DirNode("")
            for (f in files) {
                val parts = f.path.split('/').filter { it.isNotEmpty() }
                var cur = rootNode
                for (i in 0 until parts.size - 1) {
                    cur = cur.subdirs.getOrPut(parts[i]) { DirNode(parts[i]) }
                }
                cur.leafFiles.add(parts.last() to f)
            }

            var nextPartBlock = 1L
            fun assignBlocks(node: DirNode) {
                node.feBlock = (nextPartBlock++).toInt()
                node.dataBlock = (nextPartBlock++).toInt()
                for (sub in node.subdirs.values) assignBlocks(sub)
            }
            assignBlocks(rootNode)

            // Write FSD at block 0 pointing to rootNode.feBlock
            val fsd = ByteArray(sectorSize)
            putUdfTag(fsd, 256, 0L)
            ByteBuffer.wrap(fsd).order(ByteOrder.LITTLE_ENDIAN).apply {
                putInt(400, sectorSize)
                putInt(404, rootNode.feBlock)
                putShort(408, 0)
            }
            writeSector(partStartLba, fsd)

            fun writeFile(file: SyntheticUdfFile): Int {
                val feBlock = (nextPartBlock++).toInt()
                val dataStartBlock = nextPartBlock
                val totalBlocks = ((file.totalSizeOverride + sectorSize - 1L) / sectorSize).coerceAtLeast(1L)
                // Write headBytes at dataStartBlock
                if (file.headBytes.isNotEmpty()) {
                    var off = 0
                    var blk = 0L
                    while (off < file.headBytes.size) {
                        val chunk = file.headBytes.copyOfRange(off, minOf(file.headBytes.size, off + sectorSize))
                        writeSector(partStartLba + dataStartBlock + blk, chunk)
                        off += sectorSize
                        blk++
                    }
                }
                if (file.tailBytes.isNotEmpty()) {
                    val tailStartOffset = file.totalSizeOverride - file.tailBytes.size
                    raf.seek((partStartLba + dataStartBlock) * sectorSize + tailStartOffset)
                    raf.write(file.tailBytes)
                }
                nextPartBlock += totalBlocks

                // Split into <1GiB short_ad extents so >4GiB files are represented with multiple extents
                val extents = ArrayList<Pair<Long, Long>>() // (lenBytes, startBlock)
                var rem = file.totalSizeOverride
                var curBlk = dataStartBlock
                val maxExtentBytes = 900L * 1024L * 1024L // < 2^30 (1 GiB)
                val maxExtentBlocks = maxExtentBytes / sectorSize
                while (rem > 0L) {
                    val extBytes = minOf(rem, maxExtentBytes)
                    extents.add(extBytes to curBlk)
                    curBlk += maxExtentBlocks
                    rem -= extBytes
                }

                val fe = ByteArray(sectorSize)
                putUdfTag(fe, 261, feBlock.toLong())
                fe[16 + 11] = 5 // regular file
                val bb = ByteBuffer.wrap(fe).order(ByteOrder.LITTLE_ENDIAN)
                bb.putShort(16 + 18, 0) // adType = 0 (short_ad)
                bb.putLong(56, file.totalSizeOverride)
                bb.putInt(168, 0)
                bb.putInt(172, extents.size * 8)
                for (i in extents.indices) {
                    bb.putInt(176 + i * 8, extents[i].first.toInt())
                    bb.putInt(176 + i * 8 + 4, extents[i].second.toInt())
                }
                writeSector(partStartLba + feBlock, fe)
                return feBlock
            }

            fun writeDir(node: DirNode) {
                val fidStream = java.io.ByteArrayOutputStream()
                fun appendFid(name: String, isDir: Boolean, icbBlock: Int) {
                    val nameBytes = name.toByteArray(Charsets.ISO_8859_1)
                    val idLen = 1 + nameBytes.size
                    val rawLen = 38 + idLen
                    val paddedLen = ((rawLen + 3) / 4) * 4
                    val fid = ByteArray(paddedLen)
                    putUdfTag(fid, 257, node.dataBlock.toLong())
                    fid[18] = if (isDir) 0x02 else 0x00
                    fid[19] = idLen.toByte()
                    val bb = ByteBuffer.wrap(fid).order(ByteOrder.LITTLE_ENDIAN)
                    bb.putInt(20, sectorSize)
                    bb.putInt(24, icbBlock)
                    bb.putShort(28, 0)
                    bb.putShort(36, 0)
                    fid[38] = 8 // CS0 8-bit
                    nameBytes.copyInto(fid, 39)
                    fidStream.write(fid)
                }

                for ((name, sub) in node.subdirs) {
                    writeDir(sub)
                    appendFid(name, isDir = true, icbBlock = sub.feBlock)
                }
                for ((name, file) in node.leafFiles) {
                    val fileFeBlock = writeFile(file)
                    appendFid(name, isDir = false, icbBlock = fileFeBlock)
                }

                val dirBytes = fidStream.toByteArray()
                val dirBlocks = ((dirBytes.size + sectorSize - 1) / sectorSize).coerceAtLeast(1)
                for (b in 0 until dirBlocks) {
                    val chunk = dirBytes.copyOfRange(b * sectorSize, minOf(dirBytes.size, (b + 1) * sectorSize))
                    writeSector(partStartLba + node.dataBlock + b, chunk)
                }
                // Write dir FE
                val fe = ByteArray(sectorSize)
                putUdfTag(fe, 261, node.feBlock.toLong())
                fe[16 + 11] = 4 // directory
                val bb = ByteBuffer.wrap(fe).order(ByteOrder.LITTLE_ENDIAN)
                bb.putShort(16 + 18, 0) // short_ad
                bb.putLong(56, dirBytes.size.toLong())
                bb.putInt(168, 0)
                bb.putInt(172, 8)
                bb.putInt(176, dirBytes.size)
                bb.putInt(180, node.dataBlock)
                writeSector(partStartLba + node.feBlock, fe)
            }

            writeDir(rootNode)
            val minEnd = (nextPartBlock + partStartLba + 16L) * sectorSize
            if (raf.length() < minEnd) raf.setLength(minEnd)
        }
    }

    private fun putUdfTag(buf: ByteArray, tagId: Int, loc: Long) {
        val bb = ByteBuffer.wrap(buf).order(ByteOrder.LITTLE_ENDIAN)
        bb.putShort(0, tagId.toShort())
        bb.putShort(2, 2)
        bb.putInt(12, loc.toInt())
    }

    private fun encodeOstaDString(text: String, dst: ByteArray, offset: Int, fieldLen: Int) {
        val raw = text.take(fieldLen - 2).toByteArray(Charsets.ISO_8859_1)
        dst[offset] = 8
        raw.copyInto(dst, offset + 1)
        dst[offset + fieldLen - 1] = (1 + raw.size).toByte()
    }
}
