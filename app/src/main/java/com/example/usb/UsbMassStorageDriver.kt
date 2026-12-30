package com.example.usb

import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import java.io.Closeable
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.concurrent.CancellationException
import kotlin.math.min

/**
 * Pure Kotlin USB Mass Storage Bulk-Only Transport (BOT) + SCSI Transparent Command Set driver
 * running directly over Android UsbDeviceConnection without requiring root privileges.
 */
object UsbMassStorageDriver {

    private const val CBW_SIGNATURE = 0x43425355 // "USBC" LE
    private const val CSW_SIGNATURE = 0x53425355 // "USBS" LE
    private const val CBW_SIZE = 31
    private const val CSW_SIZE = 13

    private const val DIR_OUT: Byte = 0x00
    private const val DIR_IN: Byte = 0x80.toByte()

    private const val TIMEOUT_MS = 15_000
    private const val RECOVERY_TIMEOUT_MS = 5_000
    private const val MAX_IO_RETRIES = 3
    private const val SENSE_KEY_ILLEGAL_REQUEST = 0x05
    private const val ASC_INVALID_COMMAND_OPCODE = 0x20
    const val MAX_SCSI10_LBA = 0xFFFFFFFEL // 0xFFFFFFFF signals >32-bit capacity in READ CAPACITY (10)

    class DeviceDetachedException(message: String) : IllegalStateException(message)

    enum class BotDirection { IN, OUT }

    data class BotEndpoint(val direction: BotDirection, val address: Int = 0)

    interface BotTransport : Closeable {
        val canReopen: Boolean get() = false
        fun bulkTransfer(endpoint: BotEndpoint, buffer: ByteArray, offset: Int, length: Int, timeoutMs: Int): Int
        fun resetBulkOnly(timeoutMs: Int): Int
        fun clearHalt(endpoint: BotEndpoint, timeoutMs: Int): Int = 0
        fun reopen(): ReopenedBotTransport? = null
    }

    data class ReopenedBotTransport(
        val transport: BotTransport,
        val bulkIn: BotEndpoint,
        val bulkOut: BotEndpoint
    )

    private class AndroidBotTransport(
        private val connection: UsbDeviceConnection,
        private val usbInterface: UsbInterface,
        private val inEndpoint: UsbEndpoint,
        private val outEndpoint: UsbEndpoint
    ) : BotTransport {
        override fun bulkTransfer(
            endpoint: BotEndpoint,
            buffer: ByteArray,
            offset: Int,
            length: Int,
            timeoutMs: Int
        ): Int {
            val nativeEp = if (endpoint.direction == BotDirection.IN) inEndpoint else outEndpoint
            return connection.bulkTransfer(nativeEp, buffer, offset, length, timeoutMs)
        }

        override fun resetBulkOnly(timeoutMs: Int): Int {
            return connection.controlTransfer(0x21, 0xFF, 0, usbInterface.id, null, 0, timeoutMs)
        }

        override fun clearHalt(endpoint: BotEndpoint, timeoutMs: Int): Int {
            val epAddr = if (endpoint.address != 0) {
                endpoint.address
            } else if (endpoint.direction == BotDirection.IN) {
                inEndpoint.address
            } else {
                outEndpoint.address
            }
            // USB 2.0 Standard Device Request: CLEAR_FEATURE(ENDPOINT_HALT)
            // bmRequestType = 0x02 (Host-to-Device | Standard | Endpoint), bRequest = 0x01, wValue = 0, wIndex = epAddr
            return connection.controlTransfer(0x02, 0x01, 0, epAddr, null, 0, timeoutMs)
        }

        override fun close() {
            runCatching { connection.releaseInterface(usbInterface) }
            runCatching { connection.close() }
        }
    }

    data class SenseData(val senseKey: Int, val asc: Int, val ascq: Int) {
        val summary: String
            get() = String.format(
                Locale.US,
                "SenseKey=0x%02X ASC=0x%02X ASCQ=0x%02X",
                senseKey,
                asc,
                ascq
            )

        val isInvalidCommand: Boolean
            get() = senseKey == SENSE_KEY_ILLEGAL_REQUEST && asc == ASC_INVALID_COMMAND_OPCODE
    }

    data class InquiryData(val vendor: String, val product: String, val revision: String)

    data class CapacityData(val lastLba: Long, val blockSize: Int) {
        val totalBlocks: Long get() = lastLba + 1L
        val totalBytes: Long get() = totalBlocks * blockSize.toLong()
    }

    class ScsiSession(
        initialTransport: BotTransport,
        initialBulkIn: BotEndpoint = BotEndpoint(BotDirection.IN),
        initialBulkOut: BotEndpoint = BotEndpoint(BotDirection.OUT),
        private val reopener: (() -> ReopenedBotTransport?)? = null,
        private val warningListener: ((String) -> Unit)? = null,
        private val isCancelled: () -> Boolean = { false },
        private val isDeviceAttached: () -> Boolean = { true }
    ) : BlockDevice {

        constructor(
            connection: UsbDeviceConnection,
            usbInterface: UsbInterface,
            bulkIn: UsbEndpoint,
            bulkOut: UsbEndpoint,
            reopener: (() -> ReopenedBotTransport?)? = null,
            warningListener: ((String) -> Unit)? = null,
            isCancelled: () -> Boolean = { false },
            isDeviceAttached: () -> Boolean = { true }
        ) : this(
            initialTransport = AndroidBotTransport(connection, usbInterface, bulkIn, bulkOut),
            initialBulkIn = BotEndpoint(BotDirection.IN, bulkIn.address),
            initialBulkOut = BotEndpoint(BotDirection.OUT, bulkOut.address),
            reopener = reopener,
            warningListener = warningListener,
            isCancelled = isCancelled,
            isDeviceAttached = isDeviceAttached
        )

        private var transport: BotTransport = initialTransport
        private var bulkIn: BotEndpoint = initialBulkIn
        private var bulkOut: BotEndpoint = initialBulkOut

        private var tagCounter = 1
        private var cachedCapacity: CapacityData? = null
        private val warningMessages = mutableListOf<String>()
        private var clearHaltPendingToggleCheck = false
        private var transportClosed = false

        fun drainWarnings(): List<String> {
            val copy = warningMessages.toList()
            warningMessages.clear()
            return copy
        }

        private fun emitWarning(message: String) {
            warningMessages.add(message)
            warningListener?.invoke(message)
        }

        private fun checkCancelledOrDetached() {
            if (!isDeviceAttached()) {
                throw DeviceDetachedException("Target USB device was detached.")
            }
            if (isCancelled()) {
                throw CancellationException("USB operation cancelled by user.")
            }
        }

        override val blockSize: Int
            get() = ensureCapacity().blockSize

        override val totalBlocks: Long
            get() = ensureCapacity().totalBlocks

        private fun ensureCapacity(): CapacityData {
            return cachedCapacity ?: readCapacity().also { cachedCapacity = it }
        }

        fun probeDrive(): ScsiDriveInfo {
            var ready = testUnitReady()
            var sense = if (!ready) requestSense() else SenseData(0, 0, 0)
            if (!ready) {
                // Retry once after unit attention / spin-up
                Thread.sleep(150)
                ready = testUnitReady()
                if (!ready) sense = requestSense()
            }
            val inq = runCatching { inquiry() }.getOrElse {
                InquiryData("USB", "Mass Storage", "1.0")
            }
            val cap = readCapacity()
            return ScsiDriveInfo(
                vendor = inq.vendor,
                product = inq.product,
                revision = inq.revision,
                totalBlocks = cap.totalBlocks,
                blockSize = cap.blockSize,
                totalBytes = cap.totalBytes,
                isReady = ready,
                senseSummary = if (ready) "Unit Ready" else sense.summary
            )
        }

        fun testUnitReady(): Boolean {
            val cdb = ByteArray(6) // opcode 0x00
            return try {
                executeScsi(cdb, DIR_OUT, null, 0) == 0
            } catch (_: Exception) {
                false
            }
        }

        fun requestSense(): SenseData {
            val cdb = ByteArray(6).apply {
                this[0] = 0x03
                this[4] = 18
            }
            val buf = ByteArray(18)
            val status = executeScsi(cdb, DIR_IN, buf, 18)
            if (status != 0) return SenseData(0xFF, 0xFF, 0xFF)
            val key = buf[2].toInt() and 0x0F
            val asc = buf[12].toInt() and 0xFF
            val ascq = buf[13].toInt() and 0xFF
            return SenseData(key, asc, ascq)
        }

        fun inquiry(): InquiryData {
            val cdb = ByteArray(6).apply {
                this[0] = 0x12
                this[4] = 36
            }
            val buf = ByteArray(36)
            val status = executeScsi(cdb, DIR_IN, buf, 36)
            if (status != 0) throw IllegalStateException("SCSI INQUIRY failed with status $status")
            val vendor = String(buf, 8, 8, Charsets.US_ASCII).trim()
            val product = String(buf, 16, 16, Charsets.US_ASCII).trim()
            val rev = String(buf, 32, 4, Charsets.US_ASCII).trim()
            return InquiryData(
                vendor = vendor.ifEmpty { "Generic" },
                product = product.ifEmpty { "USB Flash Drive" },
                revision = rev.ifEmpty { "1.00" }
            )
        }

        fun readCapacity(): CapacityData {
            val cdb10 = ByteArray(10).apply { this[0] = 0x25 }
            val buf10 = ByteArray(8)
            val status10 = executeScsi(cdb10, DIR_IN, buf10, 8)
            if (status10 != 0) {
                val sense = runCatching { requestSense().summary }.getOrDefault("Unknown sense")
                throw IllegalStateException("READ CAPACITY (10) failed ($sense)")
            }
            val bb = ByteBuffer.wrap(buf10).order(ByteOrder.BIG_ENDIAN)
            val lastLbaUnsigned = bb.int.toLong() and 0xFFFFFFFFL
            val blockSizeVal = bb.int
            if (blockSizeVal <= 0) {
                throw IllegalStateException("Invalid USB drive block size: $blockSizeVal")
            }

            if (lastLbaUnsigned >= 0xFFFFFFFFL) {
                // Probe READ CAPACITY (16) solely to report the real drive size in the rejection message
                val cap16Msg = runCatching {
                    val cdb16 = ByteArray(16).apply {
                        this[0] = 0x9E.toByte()
                        this[1] = 0x10
                        this[13] = 32
                    }
                    val buf16 = ByteArray(32)
                    if (executeScsi(cdb16, DIR_IN, buf16, 32) == 0) {
                        val bb16 = ByteBuffer.wrap(buf16).order(ByteOrder.BIG_ENDIAN)
                        val last64 = bb16.long
                        val bs16 = bb16.int.takeIf { it > 0 } ?: blockSizeVal
                        val bytes = (last64 + 1L) * bs16.toLong()
                        "lastLba=$last64 (~${formatBytes(bytes)})"
                    } else {
                        "lastLba>=0xFFFFFFFF"
                    }
                }.getOrDefault("lastLba>=0xFFFFFFFF")

                throw IllegalStateException(
                    "Drive too large for 10-byte SCSI READ(10)/WRITE(10) commands ($cap16Msg; 32-bit LBA max is ~2 TiB)."
                )
            }

            val cap = CapacityData(lastLbaUnsigned, blockSizeVal)
            cachedCapacity = cap
            return cap
        }

        override fun readSectors(lba: Long, blockCount: Int): ByteArray {
            return readSectors(lba, blockCount, blockSize)
        }

        override fun writeSectors(lba: Long, data: ByteArray) {
            writeSectors(lba, data, blockSize)
        }

        fun readSectors(lba: Long, blockCount: Int, blockSize: Int): ByteArray {
            require(blockCount in 1..65535) { "Invalid blockCount $blockCount" }
            validateScsi10Range(lba, blockCount)
            val totalLen = blockCount * blockSize
            val cdb = ByteArray(10).apply {
                this[0] = 0x28
                this[2] = ((lba shr 24) and 0xFF).toByte()
                this[3] = ((lba shr 16) and 0xFF).toByte()
                this[4] = ((lba shr 8) and 0xFF).toByte()
                this[5] = (lba and 0xFF).toByte()
                this[7] = ((blockCount shr 8) and 0xFF).toByte()
                this[8] = (blockCount and 0xFF).toByte()
            }
            var lastError: Exception? = null
            for (attempt in 0..MAX_IO_RETRIES) {
                checkCancelledOrDetached()
                val buffer = ByteArray(totalLen)
                try {
                    val status = executeScsi(cdb, DIR_IN, buffer, totalLen)
                    if (status == 0) {
                        return buffer
                    }
                    checkCancelledOrDetached()
                    val sense = runCatching { requestSense().summary }.getOrDefault("Sense unavailable")
                    lastError = IllegalStateException("SCSI READ(10) LBA=$lba failed: status=$status ($sense)")
                } catch (e: CancellationException) {
                    throw e
                } catch (e: DeviceDetachedException) {
                    throw e
                } catch (e: IllegalStateException) {
                    checkCancelledOrDetached()
                    lastError = e
                }
                if (attempt < MAX_IO_RETRIES) {
                    checkCancelledOrDetached()
                    emitWarning("READ(10) LBA=$lba attempt ${attempt + 1} failed (${lastError.message}); retrying (${attempt + 1}/$MAX_IO_RETRIES)...")
                    performFullBotReset()
                }
            }
            throw lastError ?: IllegalStateException("SCSI READ(10) LBA=$lba failed after $MAX_IO_RETRIES retries")
        }

        fun writeSectors(lba: Long, data: ByteArray, blockSize: Int) {
            require(data.isNotEmpty() && data.size % blockSize == 0) {
                "Data size ${data.size} must be a non-zero multiple of block size $blockSize"
            }
            val blockCount = data.size / blockSize
            require(blockCount in 1..65535) { "Block count $blockCount exceeds SCSI WRITE(10) limit" }
            validateScsi10Range(lba, blockCount)
            val cdb = ByteArray(10).apply {
                this[0] = 0x2A
                this[2] = ((lba shr 24) and 0xFF).toByte()
                this[3] = ((lba shr 16) and 0xFF).toByte()
                this[4] = ((lba shr 8) and 0xFF).toByte()
                this[5] = (lba and 0xFF).toByte()
                this[7] = ((blockCount shr 8) and 0xFF).toByte()
                this[8] = (blockCount and 0xFF).toByte()
            }
            var lastError: Exception? = null
            for (attempt in 0..MAX_IO_RETRIES) {
                checkCancelledOrDetached()
                try {
                    val status = executeScsi(cdb, DIR_OUT, data, data.size)
                    if (status == 0) {
                        return
                    }
                    checkCancelledOrDetached()
                    val sense = runCatching { requestSense().summary }.getOrDefault("Sense unavailable")
                    lastError = IllegalStateException("SCSI WRITE(10) LBA=$lba failed: status=$status ($sense)")
                } catch (e: CancellationException) {
                    throw e
                } catch (e: DeviceDetachedException) {
                    throw e
                } catch (e: IllegalStateException) {
                    checkCancelledOrDetached()
                    lastError = e
                }
                if (attempt < MAX_IO_RETRIES) {
                    checkCancelledOrDetached()
                    emitWarning("WRITE(10) LBA=$lba attempt ${attempt + 1} failed (${lastError.message}); retrying (${attempt + 1}/$MAX_IO_RETRIES)...")
                    performFullBotReset()
                }
            }
            throw lastError ?: IllegalStateException("SCSI WRITE(10) LBA=$lba failed after $MAX_IO_RETRIES retries")
        }

        private fun validateScsi10Range(lba: Long, blockCount: Int) {
            require(lba >= 0L) { "Negative LBA $lba" }
            val lastTransferLba = lba + blockCount.toLong() - 1L
            require(lastTransferLba <= 0xFFFFFFFFL) {
                "LBA range [$lba..$lastTransferLba] exceeds 32-bit SCSI READ(10)/WRITE(10) limit"
            }
            val cap = cachedCapacity
            if (cap != null) {
                require(cap.lastLba <= MAX_SCSI10_LBA) {
                    "Drive capacity exceeds 32-bit SCSI 10-byte command limit"
                }
                require(lba + blockCount.toLong() <= cap.totalBlocks) {
                    "LBA range [$lba..$lastTransferLba] out of drive bounds (${cap.totalBlocks} blocks)"
                }
            }
        }

        override fun synchronizeCache() {
            val cdb = ByteArray(10).apply { this[0] = 0x35 }
            val status = executeScsi(cdb, DIR_OUT, null, 0)
            if (status != 0) {
                val sense = runCatching { requestSense() }.getOrNull()
                if (sense != null && sense.isInvalidCommand) {
                    emitWarning(
                        "Warning: Drive does not support SYNCHRONIZE CACHE(10) (${sense.summary}); continuing."
                    )
                    return
                }
                val senseSummary = sense?.summary ?: "Sense unavailable"
                throw IllegalStateException("SCSI SYNCHRONIZE CACHE(10) failed: status=$status ($senseSummary)")
            }
        }

        private fun executeScsi(
            cdb: ByteArray,
            direction: Byte,
            dataBuffer: ByteArray?,
            transferLength: Int
        ): Int {
            checkCancelledOrDetached()
            if (transportClosed) {
                throw IllegalStateException("USB transport connection is closed.")
            }
            val checkingPostClearHalt = clearHaltPendingToggleCheck
            val tag = tagCounter++
            val cbw = ByteBuffer.allocate(CBW_SIZE).order(ByteOrder.LITTLE_ENDIAN).apply {
                putInt(CBW_SIGNATURE)
                putInt(tag)
                putInt(transferLength)
                put(direction)
                put(0.toByte()) // LUN 0
                put(cdb.size.toByte())
                put(cdb)
                while (position() < CBW_SIZE) put(0.toByte())
            }.array()

            val cbwSent = transport.bulkTransfer(bulkOut, cbw, 0, cbw.size, TIMEOUT_MS)
            if (cbwSent != CBW_SIZE) {
                handleTransportFailure(checkingPostClearHalt, "CBW transfer failed (sent=$cbwSent of $CBW_SIZE)")
                throw IllegalStateException("USB BOT CBW transfer failed (sent=$cbwSent of $CBW_SIZE)")
            }

            if (transferLength > 0 && dataBuffer != null) {
                val endpoint = if (direction == DIR_IN) bulkIn else bulkOut
                var offset = 0
                val maxTransfer = 16384 // Android kernel usbfs max urb buffer safe chunk
                while (offset < transferLength) {
                    val chunk = min(maxTransfer, transferLength - offset)
                    val transferred = transport.bulkTransfer(endpoint, dataBuffer, offset, chunk, TIMEOUT_MS)
                    if (transferred < 0) {
                        val reopened = checkingPostClearHalt && reopenTransport(
                            "Data transfer stalled after CLEAR_FEATURE(ENDPOINT_HALT); host data toggle may be out of sync."
                        )
                        if (!reopened) {
                            // BOT data-phase stall recovery: clear halt on stalled endpoint, then attempt CSW read.
                            // CLEAR_FEATURE via controlTransfer may leave the host data toggle out of sync, so arm toggle verification.
                            runCatching { transport.clearHalt(endpoint, RECOVERY_TIMEOUT_MS) }
                            clearHaltPendingToggleCheck = true
                            runCatching { readCswWithRecovery(checkingPostClearHalt = false) }
                        }
                        throw IllegalStateException("USB bulk transfer stalled/failed at offset $offset/$transferLength (code=$transferred)")
                    }
                    if (transferred == 0) {
                        val reopened = checkingPostClearHalt && reopenTransport(
                            "Zero-byte transfer after CLEAR_FEATURE(ENDPOINT_HALT); reopening USB connection."
                        )
                        if (!reopened) {
                            runCatching { readCswWithRecovery(checkingPostClearHalt = false) }
                        }
                        throw IllegalStateException("Short/zero USB bulk transfer (0 of $chunk bytes at offset $offset/$transferLength)")
                    }
                    if (transferred < chunk) {
                        val reopened = checkingPostClearHalt && reopenTransport(
                            "Short transfer after CLEAR_FEATURE(ENDPOINT_HALT); reopening USB connection."
                        )
                        if (!reopened) {
                            runCatching { readCswWithRecovery(checkingPostClearHalt = false) }
                        }
                        throw IllegalStateException("Short USB bulk transfer ($transferred of $chunk bytes at offset $offset/$transferLength)")
                    }
                    offset += transferred
                }
                if (offset != transferLength) {
                    throw IllegalStateException("Incomplete USB bulk transfer ($offset of $transferLength bytes)")
                }
            }

            val csw = readCswWithRecovery(checkingPostClearHalt)
            val cswBuf = ByteBuffer.wrap(csw).order(ByteOrder.LITTLE_ENDIAN)
            val sig = cswBuf.int
            val cswTag = cswBuf.int
            val residue = cswBuf.int.toLong() and 0xFFFFFFFFL
            val status = cswBuf.get().toInt() and 0xFF
            if (sig != CSW_SIGNATURE || cswTag != tag) {
                handleTransportFailure(checkingPostClearHalt, "Invalid USB BOT CSW signature/tag")
                throw IllegalStateException("Invalid USB BOT CSW signature/tag")
            }
            if (residue != 0L && (status == 0 || transferLength == 0)) {
                if (checkingPostClearHalt) {
                    reopenTransport("Nonzero CSW residue after CLEAR_FEATURE(ENDPOINT_HALT); reopening USB connection.")
                }
                throw IllegalStateException("USB BOT nonzero CSW data residue ($residue bytes, status=$status)")
            }
            // Valid CSW received cleanly -> host/device data toggle is verified in sync
            clearHaltPendingToggleCheck = false
            return status
        }

        private fun handleTransportFailure(checkingPostClearHalt: Boolean, reason: String) {
            if (!isDeviceAttached() || isCancelled()) return
            if (checkingPostClearHalt && reopenTransport("$reason after CLEAR_FEATURE(ENDPOINT_HALT); host data toggle may be out of sync.")) {
                return
            }
            performFullBotReset()
        }

        private fun readCswWithRecovery(checkingPostClearHalt: Boolean = false): ByteArray {
            val csw = ByteArray(CSW_SIZE)
            var read = transport.bulkTransfer(bulkIn, csw, 0, CSW_SIZE, TIMEOUT_MS)
            if (read < 0) {
                if (checkingPostClearHalt) {
                    if (reopenTransport("CSW read stalled after CLEAR_FEATURE(ENDPOINT_HALT); host data toggle may be out of sync.")) {
                        throw IllegalStateException("USB BOT CSW read failed (bytes=$read)")
                    }
                }
                // Step 1: Clear endpoint halt on bulk IN and retry CSW read
                runCatching { transport.clearHalt(bulkIn, RECOVERY_TIMEOUT_MS) }
                clearHaltPendingToggleCheck = true
                read = transport.bulkTransfer(bulkIn, csw, 0, CSW_SIZE, TIMEOUT_MS)
            }
            if (read != CSW_SIZE) {
                // Step 2: CSW retry still failed -> reopen if post-CLEAR_FEATURE, else full BOT reset + clear halt on BOTH endpoints
                handleTransportFailure(checkingPostClearHalt, "USB BOT CSW read failed (bytes=$read)")
                throw IllegalStateException("USB BOT CSW read failed (bytes=$read)")
            }
            return csw
        }

        private fun performFullBotReset(): Boolean {
            if (!isDeviceAttached() || isCancelled()) return false
            val resetRc = runCatching { transport.resetBulkOnly(RECOVERY_TIMEOUT_MS) }.getOrDefault(-1)
            val clearInRc = runCatching { transport.clearHalt(bulkIn, RECOVERY_TIMEOUT_MS) }.getOrDefault(-1)
            val clearOutRc = runCatching { transport.clearHalt(bulkOut, RECOVERY_TIMEOUT_MS) }.getOrDefault(-1)
            clearHaltPendingToggleCheck = true
            val recovered = resetRc >= 0 && clearInRc >= 0 && clearOutRc >= 0
            if (recovered) return true

            return reopenTransport(
                "USB BOT reset/clear failed (reset=$resetRc, clearIn=$clearInRc, clearOut=$clearOutRc)"
            )
        }

        private fun reopenTransport(reason: String): Boolean {
            if (!isDeviceAttached() || isCancelled()) return false
            val hasReopener = reopener != null || transport.canReopen
            if (!hasReopener) {
                emitWarning("$reason and reopen was unavailable.")
                return false
            }

            // Close the old connection/release interface BEFORE claiming the new connection.
            val oldTransport = transport
            runCatching { oldTransport.close() }
            val reopened = runCatching {
                if (reopener != null) reopener.invoke() else oldTransport.reopen()
            }.getOrNull()
            if (reopened != null) {
                transport = reopened.transport
                bulkIn = reopened.bulkIn
                bulkOut = reopened.bulkOut
                clearHaltPendingToggleCheck = false
                transportClosed = false
                emitWarning("$reason; reopened USB connection.")
                return true
            }
            transportClosed = true
            emitWarning("$reason and reopening USB connection failed.")
            return false
        }

        override fun close() {
            transportClosed = true
            transport.close()
        }
    }

    fun openSession(
        device: UsbDevice,
        connection: UsbDeviceConnection,
        reopenConnection: (() -> UsbDeviceConnection?)? = null,
        warningListener: ((String) -> Unit)? = null,
        isCancelled: () -> Boolean = { false },
        isDeviceAttached: () -> Boolean = { true }
    ): Result<ScsiSession> {
        return runCatching {
            val (iface, inEp, outEp) = claimMassStorageInterface(device, connection)
            val reopener: (() -> ReopenedBotTransport?)? = if (reopenConnection != null) {
                {
                    val newConn = reopenConnection()
                    if (newConn != null) {
                        runCatching {
                            val (newIface, newIn, newOut) = claimMassStorageInterface(device, newConn)
                            ReopenedBotTransport(
                                transport = AndroidBotTransport(newConn, newIface, newIn, newOut),
                                bulkIn = BotEndpoint(BotDirection.IN, newIn.address),
                                bulkOut = BotEndpoint(BotDirection.OUT, newOut.address)
                            )
                        }.getOrNull()
                    } else {
                        null
                    }
                }
            } else {
                null
            }
            ScsiSession(
                connection = connection,
                usbInterface = iface,
                bulkIn = inEp,
                bulkOut = outEp,
                reopener = reopener,
                warningListener = warningListener,
                isCancelled = isCancelled,
                isDeviceAttached = isDeviceAttached
            )
        }
    }

    private fun claimMassStorageInterface(
        device: UsbDevice,
        connection: UsbDeviceConnection
    ): Triple<UsbInterface, UsbEndpoint, UsbEndpoint> {
        var targetInterface: UsbInterface? = null
        var bulkIn: UsbEndpoint? = null
        var bulkOut: UsbEndpoint? = null

        for (i in 0 until device.interfaceCount) {
            val iface = device.getInterface(i)
            if (iface.interfaceClass == 8 && iface.interfaceProtocol == 80) {
                var epIn: UsbEndpoint? = null
                var epOut: UsbEndpoint? = null
                for (j in 0 until iface.endpointCount) {
                    val ep = iface.getEndpoint(j)
                    if (ep.type == UsbConstants.USB_ENDPOINT_XFER_BULK) {
                        if (ep.direction == UsbConstants.USB_DIR_IN) epIn = ep
                        else epOut = ep
                    }
                }
                if (epIn != null && epOut != null) {
                    targetInterface = iface
                    bulkIn = epIn
                    bulkOut = epOut
                    break
                }
            }
        }

        val iface = targetInterface ?: error("No USB Mass Storage BOT interface found")
        val inEp = bulkIn ?: error("Missing Bulk IN endpoint")
        val outEp = bulkOut ?: error("Missing Bulk OUT endpoint")

        if (!connection.claimInterface(iface, true)) {
            connection.close()
            error("Failed to claim USB Mass Storage interface (held by kernel or another app)")
        }
        return Triple(iface, inEp, outEp)
    }
}
