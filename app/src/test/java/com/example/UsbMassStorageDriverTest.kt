package com.example

import com.example.usb.UsbMassStorageDriver
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

private typealias InTransferStep =
    (UsbMassStorageDriver.BotEndpoint, ByteArray, Int, Int, Int) -> Int

class UsbMassStorageDriverTest {

    @Test
    fun `item 7a - short or zero bulk transfers fail loudly instead of silently returning truncated data`() {
        val zeroReadAttempts = buildList<InTransferStep> {
            repeat(4) { attempt ->
                add({ _, _, _, _, _ -> 0 })
                add({ _, buf, off, _, _ -> writeCsw(buf, off, tag = 2 + attempt, residue = 512, status = 0); 13 })
            }
        }
        val zeroReadTransport = ScriptedBotTransport(
            steps = cap10Steps(lastLba = 999L, blockSize = 512) + zeroReadAttempts
        )
        val zeroSession = UsbMassStorageDriver.ScsiSession(zeroReadTransport)
        zeroSession.readCapacity()
        var errMsg = ""
        try {
            zeroSession.readSectors(0L, 1)
        } catch (e: IllegalStateException) {
            errMsg = e.message.orEmpty()
        }
        assertTrue("Zero bulk transfer must throw: $errMsg", errMsg.contains("Short/zero", ignoreCase = true))

        val partialAttempts = buildList<InTransferStep> {
            repeat(4) { attempt ->
                add({ _, buf, off, _, _ ->
                    ByteArray(256) { 0x42 }.copyInto(buf, off)
                    256
                })
                add({ _, buf, off, _, _ -> writeCsw(buf, off, tag = 2 + attempt, residue = 256, status = 0); 13 })
            }
        }
        val partialReadTransport = ScriptedBotTransport(
            steps = cap10Steps(lastLba = 999L, blockSize = 512) + partialAttempts
        )
        val partialSession = UsbMassStorageDriver.ScsiSession(partialReadTransport)
        partialSession.readCapacity()
        var partialErr = ""
        try {
            partialSession.readSectors(0L, 1)
        } catch (e: IllegalStateException) {
            partialErr = e.message.orEmpty()
        }
        assertTrue("Short bulk transfer must throw: $partialErr", partialErr.contains("Short USB bulk transfer", ignoreCase = true))
    }

    @Test
    fun `item 7b - nonzero CSW residue fails even when bCSWStatus is 0`() {
        val residueAttempts = buildList<InTransferStep> {
            repeat(4) { attempt ->
                add({ ep, buf, off, len, _ ->
                    if (ep.direction == UsbMassStorageDriver.BotDirection.IN && len == 512) {
                        ByteArray(512) { 0x11 }.copyInto(buf, off)
                        512
                    } else 0
                })
                add({ _, buf, off, _, _ -> writeCsw(buf, off, tag = 2 + attempt, residue = 128, status = 0); 13 })
            }
        }
        val transport = ScriptedBotTransport(
            steps = cap10Steps(lastLba = 999L, blockSize = 512) + residueAttempts
        )
        val session = UsbMassStorageDriver.ScsiSession(transport)
        session.readCapacity()

        var residueErr = ""
        try {
            session.readSectors(0L, 1)
        } catch (e: IllegalStateException) {
            residueErr = e.message.orEmpty()
        }
        assertTrue("Nonzero CSW residue must fail: $residueErr", residueErr.contains("residue", ignoreCase = true))
    }

    @Test
    fun `item 7c - synchronizeCache propagates SCSI check condition and transport failures`() {
        val failedSyncTransport = ScriptedBotTransport(
            steps = listOf(
                { _, buf, off, _, _ -> writeCsw(buf, off, tag = 1, residue = 0, status = 1); 13 },
                { _, buf, off, _, _ ->
                    buf[off + 2] = 0x03.toByte()
                    buf[off + 12] = 0x0C.toByte()
                    18
                },
                { _, buf, off, _, _ -> writeCsw(buf, off, tag = 2, residue = 0, status = 0); 13 }
            )
        )
        val session = UsbMassStorageDriver.ScsiSession(failedSyncTransport)
        var syncErr = ""
        try {
            session.synchronizeCache()
        } catch (e: IllegalStateException) {
            syncErr = e.message.orEmpty()
        }
        assertTrue("synchronizeCache failure must propagate: $syncErr", syncErr.contains("SYNCHRONIZE CACHE", ignoreCase = true))
        assertTrue("Should include SCSI sense details: $syncErr", syncErr.contains("0x03"))
    }

    @Test
    fun `item 4 - synchronizeCache logs warning and continues on illegal request invalid command opcode`() {
        val warnings = mutableListOf<String>()
        val unsupportedSyncTransport = ScriptedBotTransport(
            steps = listOf(
                { _, buf, off, _, _ -> writeCsw(buf, off, tag = 1, residue = 0, status = 1); 13 },
                { _, buf, off, _, _ ->
                    buf[off + 2] = 0x05.toByte() // ILLEGAL REQUEST
                    buf[off + 12] = 0x20.toByte() // INVALID COMMAND OPERATION CODE
                    buf[off + 13] = 0x00.toByte()
                    18
                },
                { _, buf, off, _, _ -> writeCsw(buf, off, tag = 2, residue = 0, status = 0); 13 }
            )
        )
        val session = UsbMassStorageDriver.ScsiSession(
            initialTransport = unsupportedSyncTransport,
            warningListener = { warnings.add(it) }
        )
        // Must NOT throw!
        session.synchronizeCache()
        assertTrue("Must log warning for unsupported SYNCHRONIZE CACHE", warnings.any { it.contains("SYNCHRONIZE CACHE", ignoreCase = true) })
        assertTrue("Warning should include sense summary", warnings.any { it.contains("0x05") && it.contains("0x20") })
    }

    @Test
    fun `item 3a - status stall clears halt on bulk IN and retries CSW without full reset`() {
        val events = mutableListOf<String>()
        val transport = ScriptedBotTransport(
            steps = cap10Steps(lastLba = 999L, blockSize = 512) + listOf(
                { _, buf, off, _, _ -> ByteArray(512) { 0x33 }.copyInto(buf, off); 512 },
                { _, _, _, _, _ -> -1 }, // CSW read stalls once
                { _, buf, off, _, _ -> writeCsw(buf, off, tag = 2, residue = 0, status = 0); 13 } // Retry succeeds
            ),
            eventLog = events
        )
        val session = UsbMassStorageDriver.ScsiSession(transport)
        session.readCapacity()
        val data = session.readSectors(5L, 1)
        assertArrayEquals(ByteArray(512) { 0x33 }, data)
        assertEquals(listOf("clearHalt:IN"), events)
    }

    @Test
    fun `item 3b - failed CSW retry triggers Bulk-Only Reset plus clearHalt on BOTH endpoints and reopens if reset fails`() {
        val events = mutableListOf<String>()
        var reopenedUsed = false

        val freshTransport = ScriptedBotTransport(
            steps = listOf(
                { _, buf, off, _, _ -> ByteArray(512) { 0x55 }.copyInto(buf, off); 512 },
                { _, buf, off, _, _ -> writeCsw(buf, off, tag = 3, residue = 0, status = 0); 13 }
            ),
            eventLog = events
        )

        val failingTransport = ScriptedBotTransport(
            steps = cap10Steps(lastLba = 999L, blockSize = 512) + listOf(
                { _, buf, off, _, _ -> ByteArray(512) { 0x11 }.copyInto(buf, off); 512 },
                { _, _, _, _, _ -> -1 }, // CSW attempt 1 stalls
                { _, _, _, _, _ -> -1 }  // CSW retry after clearHalt also fails -> full BOT reset + reopen
            ),
            resetReturnCode = -1, // force reopen
            reopenProvider = {
                reopenedUsed = true
                events.add("reopen")
                UsbMassStorageDriver.ReopenedBotTransport(
                    transport = freshTransport,
                    bulkIn = UsbMassStorageDriver.BotEndpoint(UsbMassStorageDriver.BotDirection.IN, 0x81),
                    bulkOut = UsbMassStorageDriver.BotEndpoint(UsbMassStorageDriver.BotDirection.OUT, 0x02)
                )
            },
            eventLog = events
        )

        val session = UsbMassStorageDriver.ScsiSession(failingTransport)
        session.readCapacity()
        val data = session.readSectors(1L, 1)
        assertArrayEquals(ByteArray(512) { 0x55 }, data)
        assertTrue("Reopen callback must be invoked when reset fails", reopenedUsed)
        assertTrue("clearHalt IN must be called", events.contains("clearHalt:IN"))
        assertTrue("clearHalt OUT must be called", events.contains("clearHalt:OUT"))
        assertTrue("resetBulkOnly must be called", events.contains("reset"))
        assertTrue("reopen must follow reset/clear", events.indexOf("reset") < events.indexOf("reopen"))
    }

    @Test
    fun `item 3c - READ10 and WRITE10 retry up to 3 times and recover on final retry`() {
        val warnings = mutableListOf<String>()
        val events = mutableListOf<String>()
        val readSteps = listOf<InTransferStep>(
            // Attempt 1 (tag 2): data stall -> clearHalt -> CSW ok -> retry 1
            { _, _, _, _, _ -> -1 },
            { _, buf, off, _, _ -> writeCsw(buf, off, tag = 2, residue = 0, status = 0); 13 },
            // Attempt 2 (tag 3): data stall -> clearHalt -> CSW ok -> retry 2
            { _, _, _, _, _ -> -1 },
            { _, buf, off, _, _ -> writeCsw(buf, off, tag = 3, residue = 0, status = 0); 13 },
            // Attempt 3 (tag 4): data stall -> clearHalt -> CSW ok -> retry 3
            { _, _, _, _, _ -> -1 },
            { _, buf, off, _, _ -> writeCsw(buf, off, tag = 4, residue = 0, status = 0); 13 },
            // Attempt 4 (tag 5, final retry 3/3): succeeds!
            { _, buf, off, _, _ -> ByteArray(512) { 0x6A }.copyInto(buf, off); 512 },
            { _, buf, off, _, _ -> writeCsw(buf, off, tag = 5, residue = 0, status = 0); 13 }
        )
        val transport = ScriptedBotTransport(
            steps = cap10Steps(lastLba = 999L, blockSize = 512) + readSteps,
            eventLog = events
        )
        val session = UsbMassStorageDriver.ScsiSession(
            initialTransport = transport,
            warningListener = { warnings.add(it) }
        )
        session.readCapacity()
        val data = session.readSectors(2L, 1)
        assertArrayEquals(ByteArray(512) { 0x6A }, data)
        assertEquals(3, warnings.count { it.contains("retrying", ignoreCase = true) })
        assertEquals(3, events.count { it == "reset" })
    }

    @Test
    fun `item 7d - rejects drives and LBAs too large for 10-byte SCSI READ and WRITE commands`() {
        val hugeDriveTransport = ScriptedBotTransport(
            steps = cap10Steps(lastLba = 0xFFFFFFFFL, blockSize = 512) + listOf(
                { _, buf, off, _, _ ->
                    ByteBuffer.wrap(buf, off, 32).slice().order(ByteOrder.BIG_ENDIAN).apply {
                        putLong(0, 0x1_FFFFFFFFL)
                        putInt(8, 512)
                    }
                    32
                },
                { _, buf, off, _, _ -> writeCsw(buf, off, tag = 2, residue = 0, status = 0); 13 }
            )
        )
        val hugeSession = UsbMassStorageDriver.ScsiSession(hugeDriveTransport)
        var tooBigErr = ""
        try {
            hugeSession.readCapacity()
        } catch (e: IllegalStateException) {
            tooBigErr = e.message.orEmpty()
        }
        assertTrue("Drives >= 2 TiB must be rejected: $tooBigErr", tooBigErr.contains("10-byte SCSI", ignoreCase = true))

        val normalTransport = ScriptedBotTransport(
            steps = cap10Steps(lastLba = 1_000_000L, blockSize = 512) + listOf(
                { _, buf, off, _, _ -> ByteArray(512) { 0x7E }.copyInto(buf, off); 512 },
                { _, buf, off, _, _ -> writeCsw(buf, off, tag = 2, residue = 0, status = 0); 13 }
            )
        )
        val okSession = UsbMassStorageDriver.ScsiSession(normalTransport)
        val cap = okSession.readCapacity()
        assertEquals(1_000_001L, cap.totalBlocks)
        assertArrayEquals(ByteArray(512) { 0x7E }, okSession.readSectors(10L, 1))

        var outOfBounds = false
        try {
            okSession.writeSectors(0x1_0000_0000L, ByteArray(512))
        } catch (_: IllegalArgumentException) {
            outOfBounds = true
        }
        assertTrue("LBA exceeding 32 bits must be rejected cleanly", outOfBounds)
    }

    @Test
    fun `item 1a - cancel between READ10 retries stops immediately without further retries`() {
        var cancelled = false
        val events = mutableListOf<String>()
        val transport = ScriptedBotTransport(
            steps = cap10Steps(lastLba = 999L, blockSize = 512) + listOf(
                { _, _, _, _, _ -> -1 },
                { _, buf, off, _, _ ->
                    cancelled = true // User cancels right as attempt 1 fails
                    writeCsw(buf, off, tag = 2, residue = 0, status = 0)
                    13
                },
                { _, _, _, _, _ -> error("Must NOT retry after cancel!") }
            ),
            eventLog = events
        )
        val session = UsbMassStorageDriver.ScsiSession(
            initialTransport = transport,
            isCancelled = { cancelled }
        )
        session.readCapacity()
        var threwCancel = false
        try {
            session.readSectors(0L, 1)
        } catch (_: java.util.concurrent.CancellationException) {
            threwCancel = true
        }
        assertTrue("Cancel between retries must throw CancellationException", threwCancel)
        assertEquals("Must not perform full BOT reset after cancel", 0, events.count { it == "reset" })
    }

    @Test
    fun `item 1b - device detached stops immediately without retrying or resetting`() {
        var attached = true
        val events = mutableListOf<String>()
        val transport = ScriptedBotTransport(
            steps = cap10Steps(lastLba = 999L, blockSize = 512) + listOf(
                { _, _, _, _, _ ->
                    attached = false // Device unplugged mid-transfer
                    -1
                },
                { _, _, _, _, _ -> error("Must NOT retry after detach!") }
            ),
            eventLog = events
        )
        val session = UsbMassStorageDriver.ScsiSession(
            initialTransport = transport,
            isDeviceAttached = { attached }
        )
        session.readCapacity()
        var threwDetach = false
        try {
            session.writeSectors(0L, ByteArray(512))
        } catch (_: UsbMassStorageDriver.DeviceDetachedException) {
            threwDetach = true
        }
        assertTrue("Detached device must throw DeviceDetachedException immediately", threwDetach)
        assertEquals("Must not reset or clearHalt when detached", 0, events.count { it == "reset" })
    }

    @Test
    fun `item 1c - reopen closes old connection BEFORE invoking reopener to claim new one`() {
        val events = mutableListOf<String>()
        val freshTransport = ScriptedBotTransport(
            steps = listOf(
                { _, buf, off, _, _ -> ByteArray(512) { 0x77 }.copyInto(buf, off); 512 },
                { _, buf, off, _, _ -> writeCsw(buf, off, tag = 3, residue = 0, status = 0); 13 }
            ),
            eventLog = events
        )
        val failingTransport = ScriptedBotTransport(
            steps = cap10Steps(lastLba = 999L, blockSize = 512) + listOf(
                { _, buf, off, _, _ -> ByteArray(512) { 0x11 }.copyInto(buf, off); 512 },
                { _, _, _, _, _ -> -1 },
                { _, _, _, _, _ -> -1 }
            ),
            resetReturnCode = -1,
            eventLog = events
        )
        val session = UsbMassStorageDriver.ScsiSession(
            initialTransport = failingTransport,
            reopener = {
                events.add("reopen_claim_new")
                UsbMassStorageDriver.ReopenedBotTransport(
                    transport = freshTransport,
                    bulkIn = UsbMassStorageDriver.BotEndpoint(UsbMassStorageDriver.BotDirection.IN, 0x81),
                    bulkOut = UsbMassStorageDriver.BotEndpoint(UsbMassStorageDriver.BotDirection.OUT, 0x02)
                )
            }
        )
        session.readCapacity()
        val data = session.readSectors(1L, 1)
        assertArrayEquals(ByteArray(512) { 0x77 }, data)
        val closeIdx = events.indexOf("close")
        val reopenIdx = events.indexOf("reopen_claim_new")
        assertTrue("close must be recorded: $events", closeIdx >= 0)
        assertTrue("reopen must be recorded: $events", reopenIdx >= 0)
        assertTrue("old connection MUST be closed BEFORE claiming new connection: $events", closeIdx < reopenIdx)
    }

    @Test
    fun `item 1d - failure on next command after CLEAR_FEATURE reopens connection immediately`() {
        val events = mutableListOf<String>()
        val warnings = mutableListOf<String>()
        val freshTransport = ScriptedBotTransport(
            steps = listOf(
                { _, buf, off, _, _ -> ByteArray(512) { 0x99.toByte() }.copyInto(buf, off); 512 },
                { _, buf, off, _, _ -> writeCsw(buf, off, tag = 4, residue = 0, status = 0); 13 }
            ),
            eventLog = events
        )
        val initialTransport = ScriptedBotTransport(
            steps = cap10Steps(lastLba = 999L, blockSize = 512) + listOf(
                // First READ fails with data stall -> triggers clearHalt + reset (arms clearHaltPendingToggleCheck)
                { _, _, _, _, _ -> -1 },
                { _, buf, off, _, _ -> writeCsw(buf, off, tag = 2, residue = 0, status = 0); 13 },
                // Next command (retry, tag 3) ALSO fails -> must reopen immediately instead of another clearHalt/reset loop!
                { _, _, _, _, _ -> -1 }
            ),
            eventLog = events
        )
        val session = UsbMassStorageDriver.ScsiSession(
            initialTransport = initialTransport,
            reopener = {
                events.add("reopen_toggle_sync")
                UsbMassStorageDriver.ReopenedBotTransport(
                    transport = freshTransport,
                    bulkIn = UsbMassStorageDriver.BotEndpoint(UsbMassStorageDriver.BotDirection.IN, 0x81),
                    bulkOut = UsbMassStorageDriver.BotEndpoint(UsbMassStorageDriver.BotDirection.OUT, 0x02)
                )
            },
            warningListener = { warnings.add(it) }
        )
        session.readCapacity()
        val data = session.readSectors(3L, 1)
        assertArrayEquals(ByteArray(512) { 0x99.toByte() }, data)
        assertTrue("Reopen must be triggered after post-CLEAR_FEATURE failure: $events", events.contains("reopen_toggle_sync"))
        assertTrue("Old connection must be closed before reopen: $events", events.indexOf("close") < events.indexOf("reopen_toggle_sync"))
        assertTrue("Warning should mention data toggle", warnings.any { it.contains("toggle", ignoreCase = true) })
    }

    private fun cap10Steps(lastLba: Long, blockSize: Int): List<InTransferStep> {
        return listOf(
            { _, buf, off, _, _ ->
                ByteBuffer.wrap(buf, off, 8).slice().order(ByteOrder.BIG_ENDIAN).apply {
                    putInt(0, lastLba.toInt())
                    putInt(4, blockSize)
                }
                8
            },
            { _, buf, off, _, _ ->
                writeCsw(buf, off, tag = 1, residue = 0, status = 0)
                13
            }
        )
    }

    private class ScriptedBotTransport(
        steps: List<InTransferStep>,
        private val resetReturnCode: Int = 0,
        private val reopenProvider: (() -> UsbMassStorageDriver.ReopenedBotTransport?)? = null,
        private val eventLog: MutableList<String>? = null
    ) : UsbMassStorageDriver.BotTransport {

        override val canReopen: Boolean get() = reopenProvider != null
        private val inSteps = ArrayDeque<InTransferStep>(steps)

        override fun bulkTransfer(
            endpoint: UsbMassStorageDriver.BotEndpoint,
            buffer: ByteArray,
            offset: Int,
            length: Int,
            timeoutMs: Int
        ): Int {
            if (endpoint.direction == UsbMassStorageDriver.BotDirection.OUT) {
                return length
            }
            val next = inSteps.removeFirstOrNull()
                ?: error("Unexpected IN transfer (len=$length)")
            return next(endpoint, buffer, offset, length, timeoutMs)
        }

        override fun resetBulkOnly(timeoutMs: Int): Int {
            eventLog?.add("reset")
            return resetReturnCode
        }

        override fun clearHalt(endpoint: UsbMassStorageDriver.BotEndpoint, timeoutMs: Int): Int {
            eventLog?.add("clearHalt:${endpoint.direction.name}")
            return 0
        }

        override fun reopen(): UsbMassStorageDriver.ReopenedBotTransport? {
            return reopenProvider?.invoke()
        }

        override fun close() {
            eventLog?.add("close")
        }
    }

    private fun writeCsw(buf: ByteArray, off: Int, tag: Int, residue: Int, status: Int) {
        ByteBuffer.wrap(buf, off, 13).slice().order(ByteOrder.LITTLE_ENDIAN).apply {
            putInt(0, 0x53425355) // "USBS"
            putInt(4, tag)
            putInt(8, residue)
            put(12, status.toByte())
        }
    }
}
