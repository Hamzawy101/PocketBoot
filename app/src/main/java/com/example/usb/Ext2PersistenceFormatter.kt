package com.example.usb

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.UUID
import java.util.zip.CRC32
import kotlin.math.max
import kotlin.math.min

/**
 * Pure Kotlin Linux ext2 persistence partition creator (`casper-rw` / `writable` for Ubuntu,
 * `persistence` + `/persistence.conf` for Debian/Kali/MX) appended to free space behind a
 * raw-flashed Linux Hybrid ISO.
 */
object Ext2PersistenceFormatter {

    private const val EXT2_MAGIC = 0xEF53
    private const val BLOCK_SIZE = 4096 // 4 KiB ext2 blocks = 8 x 512B sectors
    private const val SECTORS_PER_BLOCK = 8
    private const val BLOCKS_PER_GROUP = 32768 // 8 bits/byte * 4096 bytes = 128 MiB per group
    private const val INODES_PER_GROUP = 1024
    private const val INODE_SIZE = 128
    private const val INODE_TABLE_BLOCKS = (INODES_PER_GROUP * INODE_SIZE) / BLOCK_SIZE // 32 blocks

    private const val EXT2_FEATURE_INCOMPAT_FILETYPE = 0x0002
    private const val EXT2_FEATURE_RO_COMPAT_SPARSE_SUPER = 0x0001

    enum class PersistenceProfile(
        val defaultLabel: String,
        val writePersistenceConf: Boolean
    ) {
        UBUNTU_CASPER("casper-rw", writePersistenceConf = false),
        UBUNTU_WRITABLE("writable", writePersistenceConf = false),
        DEBIAN("persistence", writePersistenceConf = true)
    }

    private const val GPT_SIGNATURE = "EFI PART"
    private val LINUX_FS_TYPE_GUID = UUID.fromString("0FC63DAF-8483-4772-8E79-3D69D8477DE4")

    data class PersistenceResult(
        val startLba: Long,
        val sectorCount: Long,
        val volumeLabel: String,
        val profile: PersistenceProfile,
        val wrotePersistenceConf: Boolean,
        val groupCount: Int,
        val usedGpt: Boolean = false
    )

    private data class GptContext(
        val primaryHeader: ByteArray,
        val headerSize: Int,
        val primaryEntriesLba: Long,
        val numPartEntries: Int,
        val partEntrySize: Int,
        val entryArray: ByteArray,
        val arraySectors: Long,
        val firstUsableLba: Long,
        val lastDiskLba: Long,
        val backupEntriesStartLba: Long,
        val newLastUsableLba: Long,
        val freeEntryIndex: Int,
        val maxOccupiedEndLbaExclusive: Long
    )

    fun resolveProfile(osHint: String, displayName: String = ""): PersistenceProfile {
        val combined = "$osHint $displayName".uppercase(Locale.US)
        if (
            combined.contains("DEBIAN") ||
            combined.contains("KALI") ||
            combined.contains("TAILS") ||
            combined.contains("PARROT") ||
            combined.contains("ANTIX") ||
            combined.contains("KNOPPIX") ||
            Regex("(?:^|[^A-Z])MX[-_ ]?\\d").containsMatchIn(combined)
        ) {
            return PersistenceProfile.DEBIAN
        }
        // Ubuntu 20.04+ switched Casper persistence volume label from casper-rw to writable.
        if (combined.contains("UBUNTU") && Regex("(?:^|[^0-9])2[0-9]\\.(?:04|10)").containsMatchIn(combined)) {
            return PersistenceProfile.UBUNTU_WRITABLE
        }
        return PersistenceProfile.UBUNTU_CASPER
    }

    fun hasSuperblock(group: Int): Boolean {
        if (group == 0 || group == 1) return true
        return isPowerOf(group, 3) || isPowerOf(group, 5) || isPowerOf(group, 7)
    }

    private fun isPowerOf(n: Int, base: Int): Boolean {
        if (n < base) return false
        var v = n
        while (v % base == 0) v /= base
        return v == 1
    }

    fun createPersistencePartition(
        device: BlockDevice,
        imageSizeBytes: Long,
        requestedPersistenceMb: Int,
        volumeLabel: String? = null,
        profile: PersistenceProfile = PersistenceProfile.UBUNTU_CASPER
    ): PersistenceResult? {
        if (requestedPersistenceMb <= 0 || device.blockSize != 512) return null

        val effectiveLabel = (volumeLabel?.takeIf { it.isNotBlank() } ?: profile.defaultLabel).take(16)
        val writeConf = when {
            volumeLabel.equals("persistence", ignoreCase = true) -> true
            volumeLabel.equals("casper-rw", ignoreCase = true) ||
                volumeLabel.equals("writable", ignoreCase = true) -> false
            else -> profile.writePersistenceConf
        }

        val mbr = device.readSectors(0L, 1)
        if ((mbr[510].toInt() and 0xFF) != 0x55 || (mbr[511].toInt() and 0xFF) != 0xAA) {
            return null
        }

        val mbrBb = ByteBuffer.wrap(mbr).order(ByteOrder.LITTLE_ENDIAN)
        val hasProtectiveMbr = (0 until 4).any { slot ->
            (mbr[446 + slot * 16 + 4].toInt() and 0xFF) == 0xEE
        }
        val gptCtx = if (hasProtectiveMbr || hasValidGptSignature(device)) {
            readGptContext(device, imageSizeBytes) ?: return null
        } else {
            null
        }

        val partStartLba: Long
        val availableSectors: Long
        var mbrFreeSlotOffset = -1

        if (gptCtx != null) {
            val minStart = max(gptCtx.firstUsableLba, gptCtx.maxOccupiedEndLbaExclusive)
            partStartLba = ((minStart + 2047L) / 2048L) * 2048L
            availableSectors = (gptCtx.newLastUsableLba - partStartLba + 1L)
        } else {
            // Find highest occupied LBA from existing MBR partition entries or image end
            var maxUsedLba = (imageSizeBytes + 511L) / 512L
            for (slot in 0 until 4) {
                val pOff = 446 + slot * 16
                val pType = mbr[pOff + 4].toInt() and 0xFF
                if (pType == 0) {
                    if (mbrFreeSlotOffset < 0) mbrFreeSlotOffset = pOff
                } else {
                    val start = mbrBb.getInt(pOff + 8).toLong() and 0xFFFFFFFFL
                    val count = mbrBb.getInt(pOff + 12).toLong() and 0xFFFFFFFFL
                    val end = start + count
                    if (end > maxUsedLba) maxUsedLba = end
                }
            }
            if (mbrFreeSlotOffset < 0) return null

            // Align start LBA to 1 MiB (2048 sectors)
            partStartLba = ((maxUsedLba + 2047L) / 2048L) * 2048L
            availableSectors = (device.totalBlocks - 64L) - partStartLba
        }
        if (availableSectors < 16384L) return null // Need at least 8 MiB

        val desiredSectors = requestedPersistenceMb.toLong() * 2048L
        var partSectorCount = min(desiredSectors, availableSectors)
        var blockCount = (partSectorCount / SECTORS_PER_BLOCK).toInt().coerceAtLeast(512)

        // Compute group count and ensure the final group can hold all of its metadata + data blocks cleanly
        var groupCount = ((blockCount + BLOCKS_PER_GROUP - 1) / BLOCKS_PER_GROUP).coerceAtLeast(1)
        var gdtBlocks = ((groupCount * 32) + BLOCK_SIZE - 1) / BLOCK_SIZE
        val minLastGroupBlocks = (if (hasSuperblock(groupCount - 1)) 1 + gdtBlocks else 0) + 2 + INODE_TABLE_BLOCKS + 16
        val tailBlocks = blockCount - (groupCount - 1) * BLOCKS_PER_GROUP
        if (groupCount > 1 && tailBlocks < minLastGroupBlocks) {
            blockCount = (groupCount - 1) * BLOCKS_PER_GROUP
            partSectorCount = blockCount.toLong() * SECTORS_PER_BLOCK
            groupCount = blockCount / BLOCKS_PER_GROUP
            gdtBlocks = ((groupCount * 32) + BLOCK_SIZE - 1) / BLOCK_SIZE
        }

        val totalInodes = INODES_PER_GROUP * groupCount
        val group0MetaBlocks = 1 + gdtBlocks + 2 + INODE_TABLE_BLOCKS
        val rootDirBlock = group0MetaBlocks
        val lostFoundBlock = rootDirBlock + 1
        val confBlock = if (writeConf) lostFoundBlock + 1 else -1
        val group0UsedBlocks = group0MetaBlocks + 2 + (if (writeConf) 1 else 0)
        val group0UsedInodes = if (writeConf) 12 else 11

        // Precompute Group Descriptor Table across all groups and exact free totals
        val gdtBytes = ByteArray(gdtBlocks * BLOCK_SIZE)
        val gdt = ByteBuffer.wrap(gdtBytes).order(ByteOrder.LITTLE_ENDIAN)
        var freeBlocksTotal = 0
        var freeInodesTotal = 0

        val groupBmapBlocks = IntArray(groupCount)
        val groupImapBlocks = IntArray(groupCount)
        val groupItableBlocks = IntArray(groupCount)
        val groupUsedBlocks = IntArray(groupCount)
        val groupLengths = IntArray(groupCount)

        for (g in 0 until groupCount) {
            val gBase = g * BLOCKS_PER_GROUP
            val gBlocks = min(BLOCKS_PER_GROUP, blockCount - gBase)
            val hasSuper = hasSuperblock(g)
            val metaPrefix = if (hasSuper) 1 + gdtBlocks else 0
            val bmapBlock = gBase + metaPrefix
            val imapBlock = bmapBlock + 1
            val itableStart = imapBlock + 1
            val usedInGroup = if (g == 0) {
                group0UsedBlocks
            } else {
                metaPrefix + 2 + INODE_TABLE_BLOCKS
            }
            val freeBlocks = (gBlocks - usedInGroup).coerceAtLeast(0)
            val usedInodes = if (g == 0) group0UsedInodes else 0
            val freeInodes = INODES_PER_GROUP - usedInodes
            val usedDirs = if (g == 0) 2 else 0

            groupBmapBlocks[g] = bmapBlock
            groupImapBlocks[g] = imapBlock
            groupItableBlocks[g] = itableStart
            groupUsedBlocks[g] = usedInGroup
            groupLengths[g] = gBlocks

            freeBlocksTotal += freeBlocks
            freeInodesTotal += freeInodes

            val off = g * 32
            gdt.putInt(off + 0, bmapBlock)
            gdt.putInt(off + 4, imapBlock)
            gdt.putInt(off + 8, itableStart)
            gdt.putShort(off + 12, freeBlocks.toShort())
            gdt.putShort(off + 14, freeInodes.toShort())
            gdt.putShort(off + 16, usedDirs.toShort())
        }

        val nowSec = (System.currentTimeMillis() / 1000L).toInt()
        val uuid = UUID.randomUUID()

        fun buildSuperblockPayload(groupIndex: Int): ByteArray {
            val sbBytes = ByteArray(1024)
            val sb = ByteBuffer.wrap(sbBytes).order(ByteOrder.LITTLE_ENDIAN)
            sb.putInt(0, totalInodes)                               // s_inodes_count
            sb.putInt(4, blockCount)                                // s_blocks_count
            sb.putInt(8, (blockCount.toLong() * 5L / 100L).toInt()) // s_r_blocks_count (5%)
            sb.putInt(12, freeBlocksTotal)                          // s_free_blocks_count
            sb.putInt(16, freeInodesTotal)                          // s_free_inodes_count
            sb.putInt(20, 0)                                        // s_first_data_block (0 for 4K blocks)
            sb.putInt(24, 2)                                        // s_log_block_size (1024 << 2 = 4096)
            sb.putInt(28, 2)                                        // s_log_frag_size
            sb.putInt(32, BLOCKS_PER_GROUP)                         // s_blocks_per_group
            sb.putInt(36, BLOCKS_PER_GROUP)                         // s_frags_per_group
            sb.putInt(40, INODES_PER_GROUP)                         // s_inodes_per_group
            sb.putInt(44, 0)                                        // s_mtime
            sb.putInt(48, nowSec)                                   // s_wtime
            sb.putShort(52, 0)                                      // s_mnt_count
            sb.putShort(54, 30)                                     // s_max_mnt_count
            sb.putShort(56, EXT2_MAGIC.toShort())                   // s_magic
            sb.putShort(58, 1)                                      // s_state (EXT2_VALID_FS)
            sb.putShort(60, 1)                                      // s_errors (CONTINUE)
            sb.putShort(62, 0)                                      // s_minor_rev_level
            sb.putInt(64, nowSec)                                   // s_lastcheck
            sb.putInt(72, 0)                                        // s_creator_os (Linux)
            sb.putInt(76, 1)                                        // s_rev_level (DYNAMIC_REV)
            sb.putInt(84, 11)                                       // s_first_ino
            sb.putShort(88, INODE_SIZE.toShort())                   // s_inode_size
            sb.putShort(90, groupIndex.toShort())                   // s_block_group_nr
            sb.putInt(92, 0)                                        // s_feature_compat
            sb.putInt(96, EXT2_FEATURE_INCOMPAT_FILETYPE)           // s_feature_incompat
            sb.putInt(100, EXT2_FEATURE_RO_COMPAT_SPARSE_SUPER)     // s_feature_ro_compat
            sb.putLong(104, uuid.mostSignificantBits)
            sb.putLong(112, uuid.leastSignificantBits)
            effectiveLabel.toByteArray(Charsets.US_ASCII).copyInto(sbBytes, 120)
            return sbBytes
        }

        val zeroBlock = ByteArray(BLOCK_SIZE)

        // Initialize every block group: backup superblocks + GDTs, block bitmap, inode bitmap, inode tables
        for (g in 0 until groupCount) {
            val gBase = g * BLOCKS_PER_GROUP
            val gBlocks = groupLengths[g]

            if (hasSuperblock(g)) {
                val sbBlock = ByteArray(BLOCK_SIZE)
                val sbPayload = buildSuperblockPayload(g)
                if (g == 0) {
                    // Group 0 reserves first 1024 bytes as boot block; primary SB lives at byte 1024
                    sbPayload.copyInto(sbBlock, 1024)
                } else {
                    // Backup superblock in group g >= 1 (4K block size, s_first_data_block = 0) lives at offset 0
                    sbPayload.copyInto(sbBlock, 0)
                }
                writeExt2Block(device, partStartLba, gBase, sbBlock)

                for (gb in 0 until gdtBlocks) {
                    writeExt2Block(
                        device,
                        partStartLba,
                        gBase + 1 + gb,
                        gdtBytes.copyOfRange(gb * BLOCK_SIZE, (gb + 1) * BLOCK_SIZE)
                    )
                }
            }

            // Block bitmap: mark group metadata/initial files AND trailing out-of-range padding bits as allocated (1)
            val bmap = ByteArray(BLOCK_SIZE)
            val usedInGroup = groupUsedBlocks[g]
            for (b in 0 until usedInGroup) {
                setBitmapBit(bmap, b)
            }
            for (b in gBlocks until BLOCKS_PER_GROUP) {
                setBitmapBit(bmap, b)
            }
            writeExt2Block(device, partStartLba, groupBmapBlocks[g], bmap)

            // Inode bitmap: group 0 marks inodes 1..11 (or 1..12); ALL groups pad bits >= INODES_PER_GROUP as 1
            val imap = ByteArray(BLOCK_SIZE)
            if (g == 0) {
                for (i in 0 until group0UsedInodes) {
                    setBitmapBit(imap, i)
                }
            }
            for (i in INODES_PER_GROUP until (BLOCK_SIZE * 8)) {
                setBitmapBit(imap, i)
            }
            writeExt2Block(device, partStartLba, groupImapBlocks[g], imap)

            // Inode table: group 0 contains '/', 'lost+found', and optional 'persistence.conf'; all other groups zeroed
            val itableStart = groupItableBlocks[g]
            if (g == 0) {
                val itable0 = ByteArray(INODE_TABLE_BLOCKS * BLOCK_SIZE)
                val confBytes = "/ union\n".toByteArray(Charsets.US_ASCII)
                // Inode 2 (index 1): root '/'
                writeInode(itable0, (2 - 1) * INODE_SIZE, mode = 0x41ED, size = BLOCK_SIZE, links = 3, blocks512 = 8, block0 = rootDirBlock, nowSec = nowSec)
                // Inode 11 (index 10): 'lost+found'
                writeInode(itable0, (11 - 1) * INODE_SIZE, mode = 0x41C0, size = BLOCK_SIZE, links = 2, blocks512 = 8, block0 = lostFoundBlock, nowSec = nowSec)
                if (writeConf) {
                    // Inode 12 (index 11): 'persistence.conf'
                    writeInode(itable0, (12 - 1) * INODE_SIZE, mode = 0x81A4, size = confBytes.size, links = 1, blocks512 = 8, block0 = confBlock, nowSec = nowSec)
                }
                for (blk in 0 until INODE_TABLE_BLOCKS) {
                    writeExt2Block(
                        device,
                        partStartLba,
                        itableStart + blk,
                        itable0.copyOfRange(blk * BLOCK_SIZE, (blk + 1) * BLOCK_SIZE)
                    )
                }
            } else {
                for (blk in 0 until INODE_TABLE_BLOCKS) {
                    writeExt2Block(device, partStartLba, itableStart + blk, zeroBlock)
                }
            }
        }

        // Write Root Dir Block
        val rootDirBlockBytes = ByteArray(BLOCK_SIZE)
        var dOff = 0
        dOff += writeExt2DirEntry(rootDirBlockBytes, dOff, inode = 2, recLen = 12, fileType = 2, name = ".")
        dOff += writeExt2DirEntry(rootDirBlockBytes, dOff, inode = 2, recLen = 12, fileType = 2, name = "..")
        if (writeConf) {
            dOff += writeExt2DirEntry(rootDirBlockBytes, dOff, inode = 11, recLen = 20, fileType = 2, name = "lost+found")
            writeExt2DirEntry(rootDirBlockBytes, dOff, inode = 12, recLen = BLOCK_SIZE - dOff, fileType = 1, name = "persistence.conf")
        } else {
            writeExt2DirEntry(rootDirBlockBytes, dOff, inode = 11, recLen = BLOCK_SIZE - dOff, fileType = 2, name = "lost+found")
        }
        writeExt2Block(device, partStartLba, rootDirBlock, rootDirBlockBytes)

        // Write lost+found Dir Block
        val lfBlockBytes = ByteArray(BLOCK_SIZE)
        writeExt2DirEntry(lfBlockBytes, 0, inode = 11, recLen = 12, fileType = 2, name = ".")
        writeExt2DirEntry(lfBlockBytes, 12, inode = 2, recLen = BLOCK_SIZE - 12, fileType = 2, name = "..")
        writeExt2Block(device, partStartLba, lostFoundBlock, lfBlockBytes)

        // Write persistence.conf Data Block for Debian-based live systems
        if (writeConf) {
            val confBytes = "/ union\n".toByteArray(Charsets.US_ASCII)
            val confBlockBytes = ByteArray(BLOCK_SIZE)
            confBytes.copyInto(confBlockBytes, 0)
            writeExt2Block(device, partStartLba, confBlock, confBlockBytes)
        }

        if (gptCtx != null) {
            writeGptPersistenceEntry(
                device = device,
                mbr = mbr,
                mbrBb = mbrBb,
                ctx = gptCtx,
                partStartLba = partStartLba,
                partSectorCount = partSectorCount,
                partitionName = effectiveLabel
            )
        } else {
            // Update MBR partition entry slot
            mbr[mbrFreeSlotOffset] = 0x00 // not active
            mbr[mbrFreeSlotOffset + 1] = 0xFE.toByte()
            mbr[mbrFreeSlotOffset + 2] = 0xFF.toByte()
            mbr[mbrFreeSlotOffset + 3] = 0xFF.toByte()
            mbr[mbrFreeSlotOffset + 4] = 0x83.toByte() // Linux native ext2/ext3/ext4
            mbr[mbrFreeSlotOffset + 5] = 0xFE.toByte()
            mbr[mbrFreeSlotOffset + 6] = 0xFF.toByte()
            mbr[mbrFreeSlotOffset + 7] = 0xFF.toByte()
            mbrBb.putInt(mbrFreeSlotOffset + 8, partStartLba.toInt())
            mbrBb.putInt(mbrFreeSlotOffset + 12, partSectorCount.toInt())
            device.writeSectors(0L, mbr)
        }
        device.synchronizeCache()

        return PersistenceResult(
            startLba = partStartLba,
            sectorCount = partSectorCount,
            volumeLabel = effectiveLabel,
            profile = profile,
            wrotePersistenceConf = writeConf,
            groupCount = groupCount,
            usedGpt = gptCtx != null
        )
    }

    private fun hasValidGptSignature(device: BlockDevice): Boolean {
        if (device.totalBlocks < 34L) return false
        val lba1 = device.readSectors(1L, 1)
        return String(lba1, 0, 8, Charsets.US_ASCII) == GPT_SIGNATURE
    }

    private fun readGptContext(device: BlockDevice, imageSizeBytes: Long): GptContext? {
        if (device.totalBlocks < 64L) return null
        val header = device.readSectors(1L, 1)
        if (String(header, 0, 8, Charsets.US_ASCII) != GPT_SIGNATURE) return null

        val hBb = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
        val headerSize = hBb.getInt(12)
        if (headerSize < 92 || headerSize > 512) return null

        val savedHeaderCrc = hBb.getInt(16)
        val computedHeaderCrc = computeGptHeaderCrc(header, headerSize)
        if (savedHeaderCrc != computedHeaderCrc) return null

        val firstUsableLba = hBb.getLong(40)
        val primaryEntriesLba = hBb.getLong(72)
        val numPartEntries = hBb.getInt(80)
        val partEntrySize = hBb.getInt(84)
        if (primaryEntriesLba < 2L || numPartEntries <= 0 || partEntrySize < 128 || partEntrySize % 8 != 0) {
            return null
        }

        val arrayBytesLong = numPartEntries.toLong() * partEntrySize.toLong()
        if (arrayBytesLong <= 0L || arrayBytesLong > 4L * 1024L * 1024L) return null
        val arraySectors = (arrayBytesLong + 511L) / 512L
        if (primaryEntriesLba + arraySectors >= device.totalBlocks - arraySectors - 1L) return null

        val entryArray = device.readSectors(primaryEntriesLba, arraySectors.toInt())
        val eBb = ByteBuffer.wrap(entryArray).order(ByteOrder.LITTLE_ENDIAN)

        var freeIndex = -1
        var maxEndExclusive = (imageSizeBytes + 511L) / 512L
        for (i in 0 until numPartEntries) {
            val off = i * partEntrySize
            val isUnused = (0 until 16).all { entryArray[off + it].toInt() == 0 }
            if (isUnused) {
                if (freeIndex < 0) freeIndex = i
            } else {
                val pFirst = eBb.getLong(off + 32)
                val pLast = eBb.getLong(off + 40)
                if (pFirst >= 0L && pLast >= pFirst) {
                    val endExcl = pLast + 1L
                    if (endExcl > maxEndExclusive) maxEndExclusive = endExcl
                }
            }
        }
        if (freeIndex < 0) return null

        val lastDiskLba = device.totalBlocks - 1L
        val backupEntriesStartLba = lastDiskLba - arraySectors
        val newLastUsableLba = backupEntriesStartLba - 1L
        if (newLastUsableLba <= firstUsableLba) return null

        return GptContext(
            primaryHeader = header,
            headerSize = headerSize,
            primaryEntriesLba = primaryEntriesLba,
            numPartEntries = numPartEntries,
            partEntrySize = partEntrySize,
            entryArray = entryArray,
            arraySectors = arraySectors,
            firstUsableLba = firstUsableLba,
            lastDiskLba = lastDiskLba,
            backupEntriesStartLba = backupEntriesStartLba,
            newLastUsableLba = newLastUsableLba,
            freeEntryIndex = freeIndex,
            maxOccupiedEndLbaExclusive = maxEndExclusive
        )
    }

    private fun writeGptPersistenceEntry(
        device: BlockDevice,
        mbr: ByteArray,
        mbrBb: ByteBuffer,
        ctx: GptContext,
        partStartLba: Long,
        partSectorCount: Long,
        partitionName: String
    ) {
        val partLastLba = partStartLba + partSectorCount - 1L
        val entryOff = ctx.freeEntryIndex * ctx.partEntrySize
        val array = ctx.entryArray.copyOf()
        val eBb = ByteBuffer.wrap(array).order(ByteOrder.LITTLE_ENDIAN)

        writeMixedEndianGuid(array, entryOff + 0, LINUX_FS_TYPE_GUID)
        writeMixedEndianGuid(array, entryOff + 16, UUID.randomUUID())
        eBb.putLong(entryOff + 32, partStartLba)
        eBb.putLong(entryOff + 40, partLastLba)
        eBb.putLong(entryOff + 48, 0L) // attributes

        // UTF-16LE partition name (up to 36 code units / 72 bytes)
        val maxNameChars = min(36, (ctx.partEntrySize - 56) / 2)
        val truncatedName = partitionName.take(maxNameChars)
        for (idx in 0 until maxNameChars) {
            val ch = if (idx < truncatedName.length) truncatedName[idx].code else 0
            eBb.putShort(entryOff + 56 + idx * 2, ch.toShort())
        }

        val arrayCrc = crc32(array, 0, ctx.numPartEntries * ctx.partEntrySize)

        // Update Primary GPT Header (LBA 1)
        val primaryHeader = ctx.primaryHeader.copyOf()
        val pBb = ByteBuffer.wrap(primaryHeader).order(ByteOrder.LITTLE_ENDIAN)
        pBb.putLong(24, 1L)                      // myLBA
        pBb.putLong(32, ctx.lastDiskLba)         // alternateLBA
        pBb.putLong(48, ctx.newLastUsableLba)    // lastUsableLBA
        pBb.putLong(72, ctx.primaryEntriesLba)   // partitionEntryLBA
        pBb.putInt(88, arrayCrc)                 // partitionEntryArrayCRC32
        pBb.putInt(16, computeGptHeaderCrc(primaryHeader, ctx.headerSize))

        // Build Backup GPT Header (lastDiskLba)
        val backupHeader = primaryHeader.copyOf()
        val bBb = ByteBuffer.wrap(backupHeader).order(ByteOrder.LITTLE_ENDIAN)
        bBb.putLong(24, ctx.lastDiskLba)             // myLBA
        bBb.putLong(32, 1L)                          // alternateLBA
        bBb.putLong(72, ctx.backupEntriesStartLba)   // partitionEntryLBA
        bBb.putInt(88, arrayCrc)                     // partitionEntryArrayCRC32
        bBb.putInt(16, computeGptHeaderCrc(backupHeader, ctx.headerSize))

        // Write backup entries & header first, then primary entries & header
        device.writeSectors(ctx.backupEntriesStartLba, array)
        device.writeSectors(ctx.lastDiskLba, backupHeader)
        device.writeSectors(ctx.primaryEntriesLba, array)
        device.writeSectors(1L, primaryHeader)

        // Expand protective MBR 0xEE entry span to cover the full disk (capped at 32-bit max)
        var updatedMbr = false
        for (slot in 0 until 4) {
            val pOff = 446 + slot * 16
            if ((mbr[pOff + 4].toInt() and 0xFF) == 0xEE) {
                val protSize = min(ctx.lastDiskLba, 0xFFFFFFFFL)
                mbrBb.putInt(pOff + 8, 1)
                mbrBb.putInt(pOff + 12, protSize.toInt())
                updatedMbr = true
            }
        }
        if (updatedMbr) {
            device.writeSectors(0L, mbr)
        }
    }

    internal fun computeGptHeaderCrc(header: ByteArray, headerSize: Int): Int {
        val copy = header.copyOf(headerSize)
        // Zero headerCRC32 field (offset 16..19) before checksumming
        copy[16] = 0
        copy[17] = 0
        copy[18] = 0
        copy[19] = 0
        return crc32(copy, 0, headerSize)
    }

    internal fun crc32(data: ByteArray, offset: Int, length: Int): Int {
        val crc = CRC32()
        crc.update(data, offset, length)
        return crc.value.toInt()
    }

    private fun writeMixedEndianGuid(dst: ByteArray, offset: Int, uuid: UUID) {
        val msb = uuid.mostSignificantBits
        val lsb = uuid.leastSignificantBits
        val bb = ByteBuffer.wrap(dst, offset, 16).slice().order(ByteOrder.LITTLE_ENDIAN)
        bb.putInt(0, (msb ushr 32).toInt())
        bb.putShort(4, ((msb ushr 16) and 0xFFFFL).toShort())
        bb.putShort(6, (msb and 0xFFFFL).toShort())
        bb.order(ByteOrder.BIG_ENDIAN)
        bb.putLong(8, lsb)
    }

    private fun setBitmapBit(bitmap: ByteArray, index: Int) {
        val byteIdx = index ushr 3
        val bitMask = 1 shl (index and 7)
        bitmap[byteIdx] = (bitmap[byteIdx].toInt() or bitMask).toByte()
    }

    private fun writeExt2Block(
        device: BlockDevice,
        partStartLba: Long,
        blockIdx: Int,
        data: ByteArray
    ) {
        val lba = partStartLba + blockIdx.toLong() * SECTORS_PER_BLOCK
        device.writeSectors(lba, data)
    }

    private fun writeInode(
        dst: ByteArray,
        off: Int,
        mode: Int,
        size: Int,
        links: Int,
        blocks512: Int,
        block0: Int,
        nowSec: Int
    ) {
        val bb = ByteBuffer.wrap(dst, off, 128).slice().order(ByteOrder.LITTLE_ENDIAN)
        bb.putShort(0, mode.toShort())
        bb.putInt(4, size)
        bb.putInt(8, nowSec)
        bb.putInt(12, nowSec)
        bb.putInt(16, nowSec)
        bb.putShort(26, links.toShort())
        bb.putInt(28, blocks512)
        bb.putInt(40, block0)
    }

    private fun writeExt2DirEntry(
        dst: ByteArray,
        off: Int,
        inode: Int,
        recLen: Int,
        fileType: Int,
        name: String
    ): Int {
        val bb = ByteBuffer.wrap(dst, off, recLen).slice().order(ByteOrder.LITTLE_ENDIAN)
        bb.putInt(0, inode)
        bb.putShort(4, recLen.toShort())
        dst[off + 6] = name.length.toByte()
        dst[off + 7] = fileType.toByte()
        name.toByteArray(Charsets.US_ASCII).copyInto(dst, off + 8)
        return recLen
    }
}
