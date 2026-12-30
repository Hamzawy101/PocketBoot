package com.example

import com.example.usb.BlockDevice
import java.io.File
import java.io.RandomAccessFile

class InMemoryBlockDevice(
    override val totalBlocks: Long,
    override val blockSize: Int = 512
) : BlockDevice {
    private val data = ByteArray((totalBlocks * blockSize).toInt())
    var syncCount = 0
        private set

    override fun readSectors(lba: Long, blockCount: Int): ByteArray {
        require(lba >= 0L && blockCount > 0 && lba + blockCount <= totalBlocks) {
            "Read out of bounds: lba=$lba count=$blockCount total=$totalBlocks"
        }
        val start = (lba * blockSize).toInt()
        val end = start + blockCount * blockSize
        return data.copyOfRange(start, end)
    }

    override fun writeSectors(lba: Long, data: ByteArray) {
        require(data.isNotEmpty() && data.size % blockSize == 0) {
            "Unaligned write size ${data.size}"
        }
        val blockCount = data.size / blockSize
        require(lba >= 0L && lba + blockCount <= totalBlocks) {
            "Write out of bounds: lba=$lba count=$blockCount total=$totalBlocks"
        }
        System.arraycopy(data, 0, this.data, (lba * blockSize).toInt(), data.size)
    }

    override fun synchronizeCache() {
        syncCount++
    }

    override fun close() {}
}

class FileBackedBlockDevice(
    val file: File,
    override val totalBlocks: Long,
    override val blockSize: Int = 512
) : BlockDevice {
    private val raf = RandomAccessFile(file, "rw").apply {
        setLength(totalBlocks * blockSize.toLong())
    }
    var syncCount = 0
        private set

    override fun readSectors(lba: Long, blockCount: Int): ByteArray {
        require(lba >= 0L && blockCount > 0 && lba + blockCount <= totalBlocks) {
            "Read out of bounds: lba=$lba count=$blockCount total=$totalBlocks"
        }
        val buf = ByteArray(blockCount * blockSize)
        raf.seek(lba * blockSize.toLong())
        raf.readFully(buf)
        return buf
    }

    override fun writeSectors(lba: Long, data: ByteArray) {
        require(data.isNotEmpty() && data.size % blockSize == 0) {
            "Unaligned write size ${data.size}"
        }
        val blockCount = data.size / blockSize
        require(lba >= 0L && lba + blockCount <= totalBlocks) {
            "Write out of bounds: lba=$lba count=$blockCount total=$totalBlocks"
        }
        raf.seek(lba * blockSize.toLong())
        raf.write(data)
    }

    override fun synchronizeCache() {
        raf.fd.sync()
        syncCount++
    }

    override fun close() {
        raf.close()
    }
}
