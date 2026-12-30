package com.example

import com.example.usb.Fat32Formatter
import com.example.usb.PartitionSchemeChoice
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class Fat32FormatterTest {

    @Test
    fun `item 1 - FAT cache eviction preserves all cluster chains across 9000+ clusters`() {
        // 48 MiB disk = 98,304 sectors -> ~11,900 4 KiB clusters (> 93 FAT sectors, well past 48-sector cache)
        val disk = InMemoryBlockDevice(totalBlocks = 98_304L, blockSize = 512)
        val formatter = Fat32Formatter(disk)
        formatter.formatFat32(
            volumeLabel = "TESTFAT32",
            partitionScheme = PartitionSchemeChoice.GPT,
            clusterSizeKb = 4
        )

        // Write 18 files totaling ~8,500 clusters (34 MiB) across > 66 FAT sectors
        val fileSpecs = (0 until 18).map { idx ->
            val size = if (idx == 0) 2_000_000 else 1_900_000 + idx * 4096 + (idx * 137)
            val data = ByteArray(size) { pos -> ((idx * 31 + pos) and 0xFF).toByte() }
            "dir_${idx % 4}/file_$idx.bin" to data
        }
        for ((path, payload) in fileSpecs) {
            formatter.writeByteArrayFile(path, payload)
        }
        formatter.flushAllMetadata()

        // Parse VBR directly from disk
        val vbr = disk.readSectors(2048L, 1)
        val vbrBb = ByteBuffer.wrap(vbr).order(ByteOrder.LITTLE_ENDIAN)
        val sectorsPerCluster = vbr[13].toInt() and 0xFF
        val reservedSectors = vbrBb.getShort(14).toInt() and 0xFFFF
        val numFats = vbr[16].toInt() and 0xFF
        val fatSizeSectors = vbrBb.getInt(36).toLong() and 0xFFFFFFFFL
        val rootCluster = vbrBb.getInt(44).toLong() and 0xFFFFFFFFL
        assertEquals(8, sectorsPerCluster)
        assertEquals(2, numFats)
        assertEquals(2L, rootCluster)

        val fat1Start = 2048L + reservedSectors
        val fat2Start = fat1Start + fatSizeSectors
        val dataStart = fat2Start + fatSizeSectors
        val clusterSize = sectorsPerCluster * 512

        // Verify FAT1 and FAT2 are identical across all sectors
        for (s in 0 until fatSizeSectors) {
            assertArrayEquals(
                "FAT1 and FAT2 differ at sector $s",
                disk.readSectors(fat1Start + s, 1),
                disk.readSectors(fat2Start + s, 1)
            )
        }

        val fatBytes = disk.readSectors(fat1Start, fatSizeSectors.toInt())
        val fatBb = ByteBuffer.wrap(fatBytes).order(ByteOrder.LITTLE_ENDIAN)
        fun fatEntry(cluster: Int): Int = fatBb.getInt(cluster * 4) and 0x0FFFFFFF

        // Verify reserved entries 0, 1 and Root cluster 2 were NOT wiped after sector 0 eviction
        assertEquals(0x0FFFFFF8, fatEntry(0))
        assertEquals(0x0FFFFFFF, fatEntry(1))
        assertEquals(0x0FFFFFFF, fatEntry(2))

        fun readChain(startCluster: Int): ByteArray {
            val out = ArrayList<ByteArray>()
            var cur = startCluster
            val seen = HashSet<Int>()
            while (cur >= 2 && cur < 0x0FFFFFF8) {
                assertTrue("Cycle detected in FAT chain at cluster $cur", seen.add(cur))
                val lba = dataStart + (cur.toLong() - 2L) * sectorsPerCluster.toLong()
                out.add(disk.readSectors(lba, sectorsPerCluster))
                val next = fatEntry(cur)
                assertTrue("Broken/zero FAT chain at cluster $cur -> 0", next != 0)
                cur = next
            }
            assertEquals("Chain must terminate with EOC", 0x0FFFFFFF, cur)
            val total = ByteArray(out.sumOf { it.size })
            var pos = 0
            for (chunk in out) {
                System.arraycopy(chunk, 0, total, pos, chunk.size)
                pos += chunk.size
            }
            return total
        }

        data class ParsedEntry(val name: String, val attr: Int, val firstCluster: Int, val size: Int)
        fun parseDirectory(dirCluster: Int): List<ParsedEntry> {
            val bytes = readChain(dirCluster)
            val result = mutableListOf<ParsedEntry>()
            val lfnParts = HashMap<Int, String>()
            var off = 0
            while (off + 32 <= bytes.size) {
                val first = bytes[off].toInt() and 0xFF
                if (first == 0x00) break
                if (first == 0xE5) {
                    lfnParts.clear()
                    off += 32
                    continue
                }
                val attr = bytes[off + 11].toInt() and 0xFF
                if (attr == 0x0F) {
                    val seq = first and 0x1F
                    val charOffsets = intArrayOf(1, 3, 5, 7, 9, 14, 16, 18, 20, 22, 24, 28, 30)
                    val sb = StringBuilder()
                    for (co in charOffsets) {
                        val code = (bytes[off + co].toInt() and 0xFF) or ((bytes[off + co + 1].toInt() and 0xFF) shl 8)
                        if (code == 0x0000 || code == 0xFFFF) break
                        sb.append(code.toChar())
                    }
                    lfnParts[seq] = sb.toString()
                } else {
                    val eb = ByteBuffer.wrap(bytes, off, 32).slice().order(ByteOrder.LITTLE_ENDIAN)
                    val clHigh = eb.getShort(20).toInt() and 0xFFFF
                    val clLow = eb.getShort(26).toInt() and 0xFFFF
                    val cluster = (clHigh shl 16) or clLow
                    val size = eb.getInt(28)
                    val name = if (lfnParts.isNotEmpty()) {
                        (1..lfnParts.size).joinToString("") { lfnParts[it] ?: "" }.also { lfnParts.clear() }
                    } else {
                        String(bytes, off, 11, Charsets.US_ASCII).trim()
                    }
                    result.add(ParsedEntry(name, attr, cluster, size))
                }
                off += 32
            }
            return result
        }

        val rootEntries = parseDirectory(2)
        var verifiedFiles = 0
        var totalVerifiedClusters = 0
        for ((path, expectedBytes) in fileSpecs) {
            val (dirName, fileName) = path.split("/")
            val dirEntry = rootEntries.first { it.name == dirName && (it.attr and 0x10) != 0 }
            val subEntries = parseDirectory(dirEntry.firstCluster)
            val fileEntry = subEntries.first { it.name == fileName }
            assertEquals(expectedBytes.size, fileEntry.size)

            val rawClusterData = readChain(fileEntry.firstCluster)
            val expectedClusters = (expectedBytes.size + clusterSize - 1) / clusterSize
            assertEquals(expectedClusters * clusterSize, rawClusterData.size)
            assertArrayEquals(expectedBytes, rawClusterData.copyOf(expectedBytes.size))
            totalVerifiedClusters += expectedClusters
            verifiedFiles++
        }
        assertEquals(fileSpecs.size, verifiedFiles)
        assertTrue("Expected > 8000 verified clusters, got $totalVerifiedClusters", totalVerifiedClusters > 8000)
    }

    @Test
    fun `item 2 - nested folder dotdot points to real parent cluster`() {
        val disk = InMemoryBlockDevice(totalBlocks = 80_000L, blockSize = 512)
        val formatter = Fat32Formatter(disk)
        formatter.formatFat32(
            volumeLabel = "NESTED",
            partitionScheme = PartitionSchemeChoice.GPT,
            clusterSizeKb = 4
        )

        val l1 = formatter.createDirectoryPath("alpha")
        val l2 = formatter.createDirectoryPath("alpha/beta")
        val l3 = formatter.createDirectoryPath("alpha/beta/gamma")
        val l4 = formatter.createDirectoryPath("alpha/beta/gamma/delta")
        val sibling = formatter.createDirectoryPath("alpha/sibling")
        formatter.writeByteArrayFile("alpha/beta/gamma/delta/payload.txt", "nested-ok".toByteArray())
        formatter.writeByteArrayFile("alpha/sibling/sib.txt", "sibling-ok".toByteArray())
        formatter.flushAllMetadata()

        val vbr = disk.readSectors(2048L, 1)
        val vbrBb = ByteBuffer.wrap(vbr).order(ByteOrder.LITTLE_ENDIAN)
        val sectorsPerCluster = vbr[13].toInt() and 0xFF
        val reservedSectors = vbrBb.getShort(14).toInt() and 0xFFFF
        val fatSizeSectors = vbrBb.getInt(36).toLong() and 0xFFFFFFFFL
        val dataStart = 2048L + reservedSectors + 2L * fatSizeSectors

        fun readCluster(cluster: Long): ByteArray {
            val lba = dataStart + (cluster - 2L) * sectorsPerCluster.toLong()
            return disk.readSectors(lba, sectorsPerCluster)
        }

        fun readDotCluster(dirBytes: ByteArray, entryIndex: Int): Long {
            val off = entryIndex * 32
            val expectedName = if (entryIndex == 0) ".          " else "..         "
            assertEquals(expectedName, String(dirBytes, off, 11, Charsets.US_ASCII))
            assertEquals(0x10, dirBytes[off + 11].toInt() and 0xFF)
            val eb = ByteBuffer.wrap(dirBytes, off, 32).slice().order(ByteOrder.LITTLE_ENDIAN)
            val clHigh = eb.getShort(20).toLong() and 0xFFFFL
            val clLow = eb.getShort(26).toLong() and 0xFFFFL
            return (clHigh shl 16) or clLow
        }

        val b1 = readCluster(l1)
        assertEquals(l1, readDotCluster(b1, 0))
        assertEquals(0L, readDotCluster(b1, 1)) // FAT32 spec: '..' to root is 0

        val b2 = readCluster(l2)
        assertEquals(l2, readDotCluster(b2, 0))
        assertEquals(l1, readDotCluster(b2, 1))

        val b3 = readCluster(l3)
        assertEquals(l3, readDotCluster(b3, 0))
        assertEquals(l2, readDotCluster(b3, 1))

        val b4 = readCluster(l4)
        assertEquals(l4, readDotCluster(b4, 0))
        assertEquals(l3, readDotCluster(b4, 1))

        val bSib = readCluster(sibling)
        assertEquals(sibling, readDotCluster(bSib, 0))
        assertEquals(l1, readDotCluster(bSib, 1))
    }
}
