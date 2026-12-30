package com.example.boot

import com.example.usb.formatBytes
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Pure Kotlin x86 16-bit Real-Mode BIOS MBR (LBA 0) + Stage-2 Interactive Mini-OS Menu (LBA 1..16).
 * Supports both INT 13h Extensions (AH=42h) and legacy CHS (AH=02h) for maximum BIOS compatibility
 * (including 2007 Intel Classmate PCs, Legacy Phoenix/Award/AMI BIOSes, and modern CSM).
 */
object BiosMbrAssembler {

    const val STAGE2_SECTORS = 16
    const val STAGE2_BYTES = STAGE2_SECTORS * 512 // 8192 bytes

    private class Asm16(private val org: Int) {
        private val buf = ByteArrayOutputStream()
        private val labels = HashMap<String, Int>()
        private val fixups8 = mutableListOf<Pair<Int, String>>()
        private val fixups16 = mutableListOf<Pair<Int, String>>()

        val pc: Int get() = org + buf.size()

        fun label(name: String) {
            labels[name] = pc
        }

        fun emit(vararg bytes: Int) {
            for (b in bytes) buf.write(b and 0xFF)
        }

        fun emitWord(w: Int) {
            buf.write(w and 0xFF)
            buf.write((w ushr 8) and 0xFF)
        }

        fun emitDword(d: Int) {
            emitWord(d and 0xFFFF)
            emitWord((d ushr 16) and 0xFFFF)
        }

        fun emitAsciiZ(text: String) {
            for (ch in text) buf.write(ch.code and 0x7F)
            buf.write(0)
        }

        fun emitCp437Z(text: String) {
            for (ch in text) {
                val b = when (ch) {
                    '┌' -> 0xDA
                    '─' -> 0xC4
                    '┐' -> 0xBF
                    '│' -> 0xB3
                    '└' -> 0xC0
                    '┘' -> 0xD9
                    '├' -> 0xC3
                    '┤' -> 0xB4
                    '╔' -> 0xC9
                    '═' -> 0xCD
                    '╗' -> 0xBB
                    '║' -> 0xBA
                    '╚' -> 0xC8
                    '╝' -> 0xBC
                    '▶' -> 0x10
                    '•' -> 0x07
                    '▀' -> 0xDF
                    '▄' -> 0xDC
                    '█' -> 0xDB
                    '░' -> 0xB0
                    else -> ch.code and 0x7F
                }
                buf.write(b)
            }
            buf.write(0)
        }

        fun movAx(v: Int) { emit(0xB8); emitWord(v) }
        fun movBx(v: Int) { emit(0xBB); emitWord(v) }
        fun movCx(v: Int) { emit(0xB9); emitWord(v) }
        fun movDx(v: Int) { emit(0xBA); emitWord(v) }
        fun movSi(v: Int) { emit(0xBE); emitWord(v) }
        fun movDi(v: Int) { emit(0xBF); emitWord(v) }
        fun movAl(v: Int) { emit(0xB0); emit(v) }
        fun movAh(v: Int) { emit(0xB4); emit(v) }
        fun movBl(v: Int) { emit(0xB3); emit(v) }
        fun movBh(v: Int) { emit(0xB7); emit(v) }
        fun movDh(v: Int) { emit(0xB6); emit(v) }
        fun movDl(v: Int) { emit(0xB2); emit(v) }

        fun jmpShort(target: String) {
            emit(0xEB)
            fixups8.add(buf.size() to target)
            emit(0)
        }

        fun jzShort(target: String) {
            emit(0x74)
            fixups8.add(buf.size() to target)
            emit(0)
        }

        fun jnzShort(target: String) {
            emit(0x75)
            fixups8.add(buf.size() to target)
            emit(0)
        }

        fun jcShort(target: String) {
            emit(0x72)
            fixups8.add(buf.size() to target)
            emit(0)
        }

        fun jncShort(target: String) {
            emit(0x73)
            fixups8.add(buf.size() to target)
            emit(0)
        }

        fun jbShort(target: String) = jcShort(target)

        fun jaeShort(target: String) = jncShort(target)

        fun jbeShort(target: String) {
            emit(0x76)
            fixups8.add(buf.size() to target)
            emit(0)
        }

        fun jaShort(target: String) {
            emit(0x77)
            fixups8.add(buf.size() to target)
            emit(0)
        }

        fun jmpNear(target: String) {
            emit(0xE9)
            fixups16.add(buf.size() to target)
            emitWord(0)
        }

        fun callNear(target: String) {
            emit(0xE8)
            fixups16.add(buf.size() to target)
            emitWord(0)
        }

        fun movSiLabel(target: String) {
            emit(0xBE)
            fixups16.add(-buf.size() - 1 to target) // negative marks absolute addr
            emitWord(0)
        }

        fun build(): ByteArray {
            val arr = buf.toByteArray()
            for ((pos, name) in fixups8) {
                val target = labels[name] ?: error("Missing 8-bit label $name")
                val nextPc = org + pos + 1
                val rel = target - nextPc
                require(rel in -128..127) { "Short jump out of range to $name ($rel)" }
                arr[pos] = (rel and 0xFF).toByte()
            }
            for ((pos, name) in fixups16) {
                if (pos < 0) {
                    val absPos = -pos - 1
                    val target = labels[name] ?: error("Missing abs label $name")
                    arr[absPos] = (target and 0xFF).toByte()
                    arr[absPos + 1] = ((target ushr 8) and 0xFF).toByte()
                } else {
                    val target = labels[name] ?: error("Missing 16-bit label $name")
                    val nextPc = org + pos + 2
                    val rel = target - nextPc
                    arr[pos] = (rel and 0xFF).toByte()
                    arr[pos + 1] = ((rel ushr 8) and 0xFF).toByte()
                }
            }
            return arr
        }
    }

    /**
     * Builds the 512-byte MBR at LBA 0 with Partition 1 pointing to the active partition.
     */
    fun buildMbrSector(
        partStartLba: Long,
        partSectorCount: Long,
        partitionType: Int = 0x0C,
        forceBiosDriveId: Boolean = false,
        addOldBiosFixes: Boolean = false
    ): ByteArray {
        val a = Asm16(0x7C00)
        a.emit(0xFA) // cli
        a.emit(0x31, 0xC0) // xor ax, ax
        a.emit(0x8E, 0xD8) // mov ds, ax
        a.emit(0x8E, 0xC0) // mov es, ax
        a.emit(0x8E, 0xD0) // mov ss, ax
        a.emit(0xBC, 0x00, 0x7C) // mov sp, 0x7C00
        a.emit(0xFB) // sti

        if (forceBiosDriveId) {
            // Rufus MBR BIOS ID fix: explicitly force boot drive ID 0x80
            a.movDl(0x80)
        }
        // Save boot drive DL at 0x7B00
        a.emit(0x88, 0x16, 0x00, 0x7B)

        // Try LBA Extended Read (INT 13h AH=42h)
        a.movSiLabel("dap")
        a.movAh(0x42)
        a.emit(0x8A, 0x16, 0x00, 0x7B) // mov dl, [0x7B00]
        a.emit(0xCD, 0x13)
        a.jncShort("boot_stage2")

        // Fallback CHS read: reset disk then read STAGE2_SECTORS starting sector 2
        a.emit(0x31, 0xC0) // xor ax, ax
        a.emit(0x8A, 0x16, 0x00, 0x7B)
        a.emit(0xCD, 0x13)
        a.movAx(0x0200 or STAGE2_SECTORS)
        a.movCx(0x0002) // cyl 0, sec 2
        a.movDh(0x00)
        a.emit(0x8A, 0x16, 0x00, 0x7B)
        a.movBx(0x7E00)
        a.emit(0xCD, 0x13)
        a.jcShort("disk_err")

        a.label("boot_stage2")
        a.emit(0x8A, 0x16, 0x00, 0x7B) // restore dl = boot drive
        a.emit(0xEA, 0x00, 0x7E, 0x00, 0x00) // jmp 0x0000:0x7E00

        a.label("disk_err")
        a.movSiLabel("err_msg")
        a.label("err_loop")
        a.emit(0xAC) // lodsb
        a.emit(0x84, 0xC0) // test al, al
        a.jzShort("halt_loop")
        a.movAh(0x0E)
        a.movBx(0x0007)
        a.emit(0xCD, 0x10)
        a.jmpShort("err_loop")

        a.label("halt_loop")
        a.emit(0xF4) // hlt
        a.jmpShort("halt_loop")

        // Disk Address Packet (16 bytes)
        a.label("dap")
        a.emit(0x10, 0x00) // size 16, reserved 0
        a.emitWord(STAGE2_SECTORS)
        a.emitWord(0x7E00) // offset
        a.emitWord(0x0000) // segment
        a.emitDword(1)     // LBA low = 1
        a.emitDword(0)     // LBA high = 0

        a.label("err_msg")
        a.emitAsciiZ("USBForge BIOS disk read error.\r\n")

        val raw = a.build()
        return finalizeMbrSector(
            code = raw,
            partStartLba = partStartLba,
            partSectorCount = partSectorCount,
            partitionType = partitionType,
            addOldBiosFixes = addOldBiosFixes
        )
    }

    /**
     * Builds a standard chainloading 512-byte MBR at LBA 0 for formatted drives (FAT32 / exFAT)
     * that do NOT carry a Stage-2 menu at LBA 1..16. Relocates itself to 0x0000:0x0600, scans the
     * partition table at 0x07BE for an active (0x80) entry, loads its VBR to 0x0000:0x7C00 via
     * INT 13h AH=42h (LBA) with CHS AH=02h fallback, verifies 0x55AA, and jumps with DS:SI & DL.
     */
    fun buildChainloadMbrSector(
        partStartLba: Long,
        partSectorCount: Long,
        partitionType: Int = 0x0C,
        forceBiosDriveId: Boolean = false,
        addOldBiosFixes: Boolean = false
    ): ByteArray {
        // Relocate 512-byte MBR from 0x0000:0x7C00 -> 0x0000:0x0600 (30 bytes before landing at 0x061E)
        val a = Asm16(0x0600)
        a.emit(0xFA)             // cli
        a.emit(0x31, 0xC0)       // xor ax, ax
        a.emit(0x8E, 0xD8)       // mov ds, ax
        a.emit(0x8E, 0xC0)       // mov es, ax
        a.emit(0x8E, 0xD0)       // mov ss, ax
        a.emit(0xBC, 0x00, 0x7C) // mov sp, 0x7C00
        a.emit(0xFB)             // sti
        a.emit(0xFC)             // cld
        a.movSi(0x7C00)          // mov si, 0x7C00
        a.movDi(0x0600)          // mov di, 0x0600
        a.movCx(0x0100)          // mov cx, 256 words
        a.emit(0xF3, 0xA5)       // rep movsw
        a.emit(0xEA, 0x1E, 0x06, 0x00, 0x00) // jmp 0x0000:0x061E

        // Executing at 0x061E onwards
        if (forceBiosDriveId) {
            a.movDl(0x80)
        }
        a.emit(0x88, 0x16, 0xFE, 0x05) // mov [0x05FE], dl

        // Scan 4 partition slots at 0x07BE for active flag (0x80)
        a.movSi(0x07BE)
        a.movCx(0x0004)
        a.label("scan_active")
        a.emit(0xF6, 0x04, 0x80)       // test byte [si], 0x80
        a.jnzShort("found_active")
        a.emit(0x83, 0xC6, 0x10)       // add si, 16
        a.emit(0x49)                   // dec cx
        a.jnzShort("scan_active")
        a.movSiLabel("msg_no_active")
        a.jmpShort("print_halt")

        a.label("found_active")
        a.emit(0x89, 0x36, 0xFC, 0x05) // mov [0x05FC], si (save active entry ptr)

        // Zero 16-byte DAP at 0x05E0..0x05EF and fill LBA = [si+8], count = 1, dst = 0000:7C00
        a.movDi(0x05E0)
        a.movCx(0x0008)
        a.emit(0x31, 0xC0)             // xor ax, ax
        a.emit(0xF3, 0xAB)             // rep stosw
        a.emit(0xC6, 0x06, 0xE0, 0x05, 0x10)       // mov byte [0x05E0], 0x10
        a.emit(0xC6, 0x06, 0xE2, 0x05, 0x01)       // mov byte [0x05E2], 0x01
        a.emit(0xC7, 0x06, 0xE4, 0x05, 0x00, 0x7C) // mov word [0x05E4], 0x7C00
        a.emit(0x8B, 0x44, 0x08)       // mov ax, [si+8]
        a.emit(0xA3, 0xE8, 0x05)       // mov [0x05E8], ax
        a.emit(0x8B, 0x44, 0x0A)       // mov ax, [si+10]
        a.emit(0xA3, 0xEA, 0x05)       // mov [0x05EA], ax

        // Try LBA Extended Read (INT 13h AH=42h)
        a.movSi(0x05E0)
        a.movAh(0x42)
        a.emit(0x8A, 0x16, 0xFE, 0x05) // mov dl, [0x05FE]
        a.emit(0xCD, 0x13)             // int 0x13
        a.jncShort("check_vbr")

        // Fallback CHS Read (INT 13h AH=02h) using active partition CHS bytes at [si+1..3]
        a.emit(0x8B, 0x36, 0xFC, 0x05) // mov si, [0x05FC]
        a.emit(0x31, 0xC0)             // xor ax, ax
        a.emit(0x8A, 0x16, 0xFE, 0x05) // mov dl, [0x05FE]
        a.emit(0xCD, 0x13)             // int 0x13 (reset)
        a.movAx(0x0201)                // ah=02 read 1 sector
        a.emit(0x8A, 0x6C, 0x03)       // mov ch, [si+3]
        a.emit(0x8A, 0x4C, 0x02)       // mov cl, [si+2]
        a.emit(0x8A, 0x74, 0x01)       // mov dh, [si+1]
        a.emit(0x8A, 0x16, 0xFE, 0x05) // mov dl, [0x05FE]
        a.movBx(0x7C00)
        a.emit(0xCD, 0x13)             // int 0x13
        a.jcShort("disk_read_err")

        a.label("check_vbr")
        a.emit(0x81, 0x3E, 0xFE, 0x7D, 0x55, 0xAA) // cmp word [0x7DFE], 0xAA55
        a.jnzShort("missing_os")
        a.emit(0x8B, 0x36, 0xFC, 0x05) // mov si, [0x05FC] (active partition ptr)
        a.emit(0x8A, 0x16, 0xFE, 0x05) // mov dl, [0x05FE] (boot drive)
        a.emit(0xEA, 0x00, 0x7C, 0x00, 0x00) // jmp 0x0000:0x7C00

        a.label("disk_read_err")
        a.movSiLabel("msg_disk_err")
        a.jmpShort("print_halt")

        a.label("missing_os")
        a.movSiLabel("msg_missing_os")

        a.label("print_halt")
        a.emit(0xAC)                   // lodsb
        a.emit(0x84, 0xC0)             // test al, al
        a.jzShort("halt_cpu")
        a.movAh(0x0E)
        a.movBx(0x0007)
        a.emit(0xCD, 0x10)             // int 0x10
        a.jmpShort("print_halt")

        a.label("halt_cpu")
        a.emit(0xFA)                   // cli
        a.emit(0xF4)                   // hlt
        a.jmpShort("halt_cpu")

        a.label("msg_no_active")
        a.emitAsciiZ("No active partition.\r\n")
        a.label("msg_disk_err")
        a.emitAsciiZ("Disk read error.\r\n")
        a.label("msg_missing_os")
        a.emitAsciiZ("Missing operating system.\r\n")

        val code = a.build()
        return finalizeMbrSector(
            code = code,
            partStartLba = partStartLba,
            partSectorCount = partSectorCount,
            partitionType = partitionType,
            addOldBiosFixes = addOldBiosFixes
        )
    }

    private fun finalizeMbrSector(
        code: ByteArray,
        partStartLba: Long,
        partSectorCount: Long,
        partitionType: Int,
        addOldBiosFixes: Boolean
    ): ByteArray {
        require(code.size <= 440) { "MBR bootstrap exceeded 440 bytes (${code.size})" }

        val mbr = ByteArray(512)
        code.copyInto(mbr, 0)

        val bb = ByteBuffer.wrap(mbr).order(ByteOrder.LITTLE_ENDIAN)
        bb.putInt(440, 0x55534246) // "USBF"

        // Partition 1: Bootable partition with valid CHS start/end geometry for Legacy BIOS
        val p1 = 446
        val p1Count = if (addOldBiosFixes && partSectorCount > 2L) partSectorCount - 1L else partSectorCount
        mbr[p1] = 0x80.toByte()
        encodeChs(partStartLba, mbr, p1 + 1)
        mbr[p1 + 4] = partitionType.toByte()
        val endLba = (partStartLba + p1Count - 1L).coerceAtLeast(partStartLba)
        encodeChs(endLba, mbr, p1 + 5)
        bb.putInt(p1 + 8, partStartLba.toInt())
        bb.putInt(p1 + 12, p1Count.toInt())

        if (addOldBiosFixes && partSectorCount > 2L) {
            // Rufus old-BIOS fix: non-overlapping 1-sector dummy slot 2 encourages BIOS HDD emulation
            val p2 = 446 + 16
            val dummyLba = endLba + 1L
            mbr[p2] = 0x00
            encodeChs(dummyLba, mbr, p2 + 1)
            mbr[p2 + 4] = 0x16 // Hidden FAT16 (<32MB) marker
            encodeChs(dummyLba, mbr, p2 + 5)
            bb.putInt(p2 + 8, dummyLba.toInt())
            bb.putInt(p2 + 12, 1)
        }

        mbr[510] = 0x55.toByte()
        mbr[511] = 0xAA.toByte()
        return mbr
    }

    private fun encodeChs(lba: Long, dst: ByteArray, offset: Int) {
        val sectorsPerTrack = 63L
        val heads = 255L
        val cyl = (lba / (heads * sectorsPerTrack)).coerceAtMost(1023L).toInt()
        val rem = lba % (heads * sectorsPerTrack)
        val head = (rem / sectorsPerTrack).toInt()
        val sec = ((rem % sectorsPerTrack) + 1L).toInt()
        dst[offset] = (head and 0xFF).toByte()
        dst[offset + 1] = (((cyl ushr 2) and 0xC0) or (sec and 0x3F)).toByte()
        dst[offset + 2] = (cyl and 0xFF).toByte()
    }

    /**
     * Builds a self-contained El Torito No-Emulation BIOS boot payload (padded to 2048B CD sector boundary).
     * El Torito loads the entire payload at 0x07C0:0x0000 (linear 0x7C00), so offset +512 sits directly
     * at 0x0000:0x7E00 in RAM without needing any INT 13h 512B/2048B sector reads.
     */
    fun buildElToritoBootStub(stage2Menu: ByteArray): ByteArray {
        val a = Asm16(0x7C00)
        a.emit(0xFA) // cli
        a.emit(0x31, 0xC0) // xor ax, ax
        a.emit(0x8E, 0xD8) // mov ds, ax
        a.emit(0x8E, 0xC0) // mov es, ax
        a.emit(0x8E, 0xD0) // mov ss, ax
        a.emit(0xBC, 0x00, 0x7C) // mov sp, 0x7C00
        a.emit(0xFB) // sti
        a.emit(0x88, 0x16, 0x00, 0x7B) // mov [0x7B00], dl
        a.emit(0xEA, 0x00, 0x7E, 0x00, 0x00) // jmp 0x0000:0x7E00

        val stub = a.build()
        val rawTotal = 512 + stage2Menu.size
        val alignedTotal = ((rawTotal + 2047) / 2048) * 2048
        val out = ByteArray(alignedTotal)
        stub.copyInto(out, 0)
        out[510] = 0x55.toByte()
        out[511] = 0xAA.toByte()
        stage2Menu.copyInto(out, 512)
        return out
    }

    /**
     * Builds the 8192-byte Stage-2 BIOS Mini-OS v2.0 GUI loaded at 0x7E00.
     * Renders directly to VGA Text Memory (0xB800:0000) in universally supported Mode 03h (80x25)
     * with CP437 box-drawing panels, live BIOS drive ID readout, [1-9]/Arrow selection,
     * [Enter] action details, [H] quick help, [B] smart HDD chainload, [R] reboot, and [S] APM shutdown.
     */
    fun buildStage2Menu(entries: List<FolderIsoItem>): ByteArray {
        val visibleEntries = entries.take(9)
        val a = Asm16(0x7E00)

        // Ensure DS=0, SS=0, ES=0xB800, CLD
        a.emit(0xFC) // cld
        a.emit(0x31, 0xC0) // xor ax, ax
        a.emit(0x8E, 0xD8) // mov ds, ax

        // Set 80x25 color text mode (AL=0x03)
        a.movAx(0x0003)
        a.emit(0xCD, 0x10)

        // Disable blinking (AX=0x1003, BL=0x00) for clean solid backgrounds
        a.movAx(0x1003)
        a.movBx(0x0000)
        a.emit(0xCD, 0x10)

        // Hide hardware cursor (CH=0x26, CL=0x07)
        a.movAx(0x0100)
        a.movCx(0x2607)
        a.emit(0xCD, 0x10)

        // Point ES = 0xB800 for direct zero-flicker VGA text framebuffer writes
        a.movAx(0xB800)
        a.emit(0x8E, 0xC0) // mov es, ax

        // State bytes: [0x7B02] = selectedIdx (0..8), [0x7B03] = statusMode (0=default, 1=selected, 2=help, 3=apm_err, 4=hdd_err)
        a.emit(0xC6, 0x06, 0x02, 0x7B, 0x00)
        a.emit(0xC6, 0x06, 0x03, 0x7B, 0x00)

        a.label("redraw")
        // 1. Clear full 80x25 screen to dark obsidian gray (attr 0x07, ' ')
        a.movAx(0x0720)
        a.movCx(0x0000) // row 0, col 0
        a.movDx(0x1950) // 25 rows, 80 cols
        a.callNear("vga_fill")

        // 2. Top Teal Header Bar (Row 0, 80 cols, attr 0x30 Black on Cyan)
        a.movAx(0x3020)
        a.movCx(0x0000)
        a.movDx(0x0150) // 1 row, 80 cols
        a.callNear("vga_fill")

        a.movDx(0x0001)
        a.movAh(0x30)
        a.movSiLabel("str_topbar")
        a.callNear("vga_print")

        // Live BIOS Drive hex readout on top right (row 0, col 75)
        a.movDx(0x004B) // row 0, col 75
        a.movAh(0x3F) // Bright White on Cyan
        a.emit(0xA0, 0x00, 0x7B) // mov al, [0x7B00]
        a.callNear("vga_hex")

        // 3. Sub-header firmware strip (Row 1, col 1)
        a.movDx(0x0101)
        a.movAh(0x0B) // Light Cyan
        a.movSiLabel("str_subbar")
        a.callNear("vga_print")

        // 4. Main ISO Catalog Box (Rows 2..15, Cols 1..78)
        a.movDx(0x0201)
        a.movAh(0x03) // Cyan border
        a.movSiLabel("str_box_top")
        a.callNear("vga_print")

        a.movDx(0x0301)
        a.movAh(0x0B) // Bright Cyan columns
        a.movSiLabel("str_cols")
        a.callNear("vga_print")

        a.movDx(0x0401)
        a.movAh(0x08) // Slate/Dark Gray divider
        a.movSiLabel("str_box_div")
        a.callNear("vga_print")

        // Blank side borders for rows 5..14
        for (r in 5..14) {
            a.movDx((r shl 8) or 0x01)
            a.movAh(0x03)
            a.movSiLabel("str_row_empty")
            a.callNear("vga_print")
        }

        if (visibleEntries.isEmpty()) {
            a.movDx(0x0604)
            a.movAh(0x0A) // Light Green
            a.movSiLabel("str_zero_title")
            a.callNear("vga_print")

            a.movDx(0x0804)
            a.movAh(0x0F) // Bright White
            a.movSiLabel("str_zero_l1")
            a.callNear("vga_print")

            a.movDx(0x0A04)
            a.movAh(0x07)
            a.movSiLabel("str_zero_l2")
            a.callNear("vga_print")

            a.movDx(0x0B04)
            a.movAh(0x07)
            a.movSiLabel("str_zero_l3")
            a.callNear("vga_print")

            a.movDx(0x0D04)
            a.movAh(0x0E) // Yellow
            a.movSiLabel("str_zero_l4")
            a.callNear("vga_print")
        } else {
            for (idx in visibleEntries.indices) {
                val row = 5 + idx
                // Paint inner highlight bar if idx == [0x7B02]
                a.emit(0x80, 0x3E, 0x02, 0x7B, idx) // cmp byte [0x7B02], idx
                a.jnzShort("row_unselected_$idx")

                // Selected row highlight (cols 2..77, attr 0x30 Black on Cyan)
                a.movAx(0x3020)
                a.movCx((row shl 8) or 0x02)
                a.movDx(0x014C) // 1 row, 76 cols
                a.callNear("vga_fill")

                a.movDx((row shl 8) or 0x03)
                a.movAh(0x30)
                a.movSiLabel("entry_sel_$idx")
                a.callNear("vga_print")
                a.jmpShort("row_done_$idx")

                a.label("row_unselected_$idx")
                a.movDx((row shl 8) or 0x03)
                a.movAh(0x0F) // Bright White
                a.movSiLabel("entry_norm_$idx")
                a.callNear("vga_print")

                a.label("row_done_$idx")
            }
        }

        // Bottom of catalog box (Row 15)
        a.movDx(0x0F01)
        a.movAh(0x03)
        a.movSiLabel("str_box_bot")
        a.callNear("vga_print")

        // 5. Status / Quick-Help Panel (Rows 16..20, Cols 1..78)
        a.movDx(0x1001)
        a.movAh(0x08)
        a.movSiLabel("str_info_top")
        a.callNear("vga_print")

        for (r in 17..19) {
            a.movDx((r shl 8) or 0x01)
            a.movAh(0x08)
            a.movSiLabel("str_info_mid")
            a.callNear("vga_print")
        }

        a.movDx(0x1401)
        a.movAh(0x08)
        a.movSiLabel("str_info_bot")
        a.callNear("vga_print")

        // Select status lines based on [0x7B03]
        a.emit(0x80, 0x3E, 0x03, 0x7B, 0x01)
        a.jzShort("show_status_sel")
        a.emit(0x80, 0x3E, 0x03, 0x7B, 0x02)
        a.jzShort("show_status_help")
        a.emit(0x80, 0x3E, 0x03, 0x7B, 0x03)
        a.jzShort("show_status_apm")
        a.emit(0x80, 0x3E, 0x03, 0x7B, 0x04)
        a.jzShort("show_status_hdd")

        // Default (0)
        a.movDx(0x1103)
        a.movAh(0x0B)
        a.movSiLabel("str_st_def1")
        a.callNear("vga_print")
        a.movDx(0x1203)
        a.movAh(0x07)
        a.movSiLabel("str_st_def2")
        a.callNear("vga_print")
        a.jmpShort("draw_footer")

        a.label("show_status_sel")
        a.movDx(0x1103)
        a.movAh(0x0E) // Yellow
        a.movSiLabel("str_st_sel1")
        a.callNear("vga_print")
        a.movDx(0x1203)
        a.movAh(0x0F)
        a.movSiLabel("str_st_sel2")
        a.callNear("vga_print")
        a.jmpShort("draw_footer")

        a.label("show_status_help")
        a.movDx(0x1103)
        a.movAh(0x0A)
        a.movSiLabel("str_st_hlp1")
        a.callNear("vga_print")
        a.movDx(0x1203)
        a.movAh(0x07)
        a.movSiLabel("str_st_hlp2")
        a.callNear("vga_print")
        a.jmpShort("draw_footer")

        a.label("show_status_apm")
        a.movDx(0x1103)
        a.movAh(0x0C) // Light Red
        a.movSiLabel("str_st_apm1")
        a.callNear("vga_print")
        a.movDx(0x1203)
        a.movAh(0x07)
        a.movSiLabel("str_st_apm2")
        a.callNear("vga_print")
        a.jmpShort("draw_footer")

        a.label("show_status_hdd")
        a.movDx(0x1103)
        a.movAh(0x0C)
        a.movSiLabel("str_st_hdd1")
        a.callNear("vga_print")
        a.movDx(0x1203)
        a.movAh(0x07)
        a.movSiLabel("str_st_hdd2")
        a.callNear("vga_print")

        // 6. Footer Keycap Legend + Bottom Bar (Rows 22..24)
        a.label("draw_footer")
        a.movDx(0x1602)
        a.movAh(0x0B)
        a.movSiLabel("str_footer1")
        a.callNear("vga_print")

        a.movAx(0x3020)
        a.movCx(0x1800) // row 24, col 0
        a.movDx(0x0150) // 1 row, 80 cols
        a.callNear("vga_fill")

        a.movDx(0x1802)
        a.movAh(0x30)
        a.movSiLabel("str_footer2")
        a.callNear("vga_print")

        // --- Keyboard Handler Loop ---
        a.label("key_loop")
        a.emit(0x30, 0xE4) // xor ah, ah
        a.emit(0xCD, 0x16)

        // Up Arrow (AH = 0x48)
        a.emit(0x80, 0xFC, 0x48)
        a.jnzShort("chk_down")
        if (visibleEntries.isNotEmpty()) {
            a.emit(0x80, 0x3E, 0x02, 0x7B, 0x00)
            a.jzShort("key_loop")
            a.emit(0xFE, 0x0E, 0x02, 0x7B) // dec byte [0x7B02]
            a.emit(0xC6, 0x06, 0x03, 0x7B, 0x00)
            a.jmpNear("redraw")
        } else {
            a.jmpShort("key_loop")
        }

        a.label("chk_down")
        a.emit(0x80, 0xFC, 0x50) // Down Arrow
        a.jnzShort("chk_num")
        if (visibleEntries.size > 1) {
            a.emit(0x80, 0x3E, 0x02, 0x7B, visibleEntries.size - 1)
            a.jzShort("key_loop")
            a.emit(0xFE, 0x06, 0x02, 0x7B) // inc byte [0x7B02]
            a.emit(0xC6, 0x06, 0x03, 0x7B, 0x00)
            a.jmpNear("redraw")
        } else {
            a.jmpShort("key_loop")
        }

        // Number quick select '1'..'9'
        a.label("chk_num")
        a.emit(0x3C, 0x31) // cmp al, '1'
        a.jbShort("chk_enter")
        a.emit(0x3C, 0x39) // cmp al, '9'
        a.jaShort("chk_enter")
        if (visibleEntries.isNotEmpty()) {
            a.emit(0x2C, 0x31) // sub al, '1'
            a.emit(0x3C, visibleEntries.size)
            a.jaeShort("key_loop")
            a.emit(0xA2, 0x02, 0x7B) // mov [0x7B02], al
            a.emit(0xC6, 0x06, 0x03, 0x7B, 0x01)
            a.jmpNear("redraw")
        } else {
            a.jmpShort("key_loop")
        }

        a.label("chk_enter")
        a.emit(0x3C, 0x0D) // Enter
        a.jnzShort("chk_help")
        a.emit(0xC6, 0x06, 0x03, 0x7B, 0x01)
        a.jmpNear("redraw")

        a.label("chk_help")
        a.emit(0x3C, 0x68) // 'h'
        a.jzShort("do_help")
        a.emit(0x3C, 0x48) // 'H'
        a.jnzShort("chk_reboot")
        a.label("do_help")
        // Toggle help state between 2 and 0
        a.emit(0x80, 0x3E, 0x03, 0x7B, 0x02)
        a.jzShort("clr_help")
        a.emit(0xC6, 0x06, 0x03, 0x7B, 0x02)
        a.jmpNear("redraw")
        a.label("clr_help")
        a.emit(0xC6, 0x06, 0x03, 0x7B, 0x00)
        a.jmpNear("redraw")

        a.label("chk_reboot")
        a.emit(0x3C, 0x72) // 'r'
        a.jzShort("do_reboot")
        a.emit(0x3C, 0x52) // 'R'
        a.jnzShort("chk_shutdown")
        a.label("do_reboot")
        // Set BIOS warm-boot flag at 0x0472 = 0x1234
        a.emit(0xC7, 0x06, 0x72, 0x04, 0x34, 0x12)
        a.emit(0xCD, 0x19) // INT 19h boot retry
        // Fallback hardware reset via 8042 KBC + far jump to FFFF:0000
        a.movAl(0xFE)
        a.emit(0xE6, 0x64) // out 0x64, al
        a.emit(0xEA, 0x00, 0x00, 0xFF, 0xFF) // jmp 0xFFFF:0x0000

        a.label("chk_shutdown")
        a.emit(0x3C, 0x73) // 's'
        a.jzShort("do_shutdown")
        a.emit(0x3C, 0x53) // 'S'
        a.jnzShort("chk_local")
        a.label("do_shutdown")
        // APM Real-Mode Connect -> Set Driver v1.2 -> Power Off (All Devices)
        a.movAx(0x5301)
        a.movBx(0x0000)
        a.emit(0xCD, 0x15)
        a.movAx(0x530E)
        a.movBx(0x0000)
        a.movCx(0x0102)
        a.emit(0xCD, 0x15)
        a.movAx(0x5307)
        a.movBx(0x0001)
        a.movCx(0x0003)
        a.emit(0xCD, 0x15)
        a.emit(0xC6, 0x06, 0x03, 0x7B, 0x03)
        a.jmpNear("redraw")

        a.label("chk_local")
        a.emit(0x3C, 0x62) // 'b'
        a.jzShort("do_local")
        a.emit(0x3C, 0x42) // 'B'
        a.jnzShort("key_loop_bridge")
        a.label("do_local")
        // Smart HDD probe: if USB booted as 0x80, try 0x81 first (internal HDD), else 0x80
        a.movDl(0x80)
        a.emit(0x80, 0x3E, 0x00, 0x7B, 0x80)
        a.jnzShort("try_hdd_dl")
        a.movDl(0x81)
        a.label("try_hdd_dl")
        // Save candidate HDD DL in BL
        a.emit(0x88, 0xD3) // mov bl, dl
        // Load candidate MBR at 0x0000:0x7C00 (temporarily set ES=0!)
        a.emit(0x31, 0xC0) // xor ax, ax
        a.emit(0x8E, 0xC0) // mov es, ax
        a.movAx(0x0201)
        a.movCx(0x0001)
        a.emit(0x30, 0xF6) // xor dh, dh (head 0, dl preserved)
        a.emit(0x88, 0xDA) // mov dl, bl
        a.movBx(0x7C00)
        a.emit(0xCD, 0x13)
        a.jcShort("hdd_fail")
        // Verify 0x55AA MBR signature at 0x7DFE
        a.emit(0x81, 0x3E, 0xFE, 0x7D, 0x55, 0xAA) // cmp word [0x7DFE], 0xAA55
        a.jnzShort("hdd_fail")
        // Restore VGA ES = 0xB800 not needed since jumping to local HDD boot sector (ES=0)
        a.emit(0xEA, 0x00, 0x7C, 0x00, 0x00)

        a.label("hdd_fail")
        a.movAx(0xB800)
        a.emit(0x8E, 0xC0) // restore es = 0xB800
        a.emit(0xC6, 0x06, 0x03, 0x7B, 0x04)
        a.jmpNear("redraw")

        a.label("key_loop_bridge")
        a.jmpNear("key_loop")

        // --- Direct 0xB800 VGA Subroutines ---

        // vga_cell_ptr: DH=row, DL=col -> DI=(row*80+col)*2 (preserves BX, CX, DX, SI)
        a.label("vga_cell_ptr")
        a.emit(0x53) // push bx
        a.emit(0x52) // push dx
        a.emit(0x88, 0xF0) // mov al, dh
        a.emit(0x30, 0xE4) // xor ah, ah
        a.movBl(80)
        a.emit(0xF6, 0xE3) // mul bl
        a.emit(0x30, 0xF6) // xor dh, dh
        a.emit(0x01, 0xD0) // add ax, dx
        a.emit(0xD1, 0xE0) // shl ax, 1
        a.emit(0x89, 0xC7) // mov di, ax
        a.emit(0x5A) // pop dx
        a.emit(0x5B) // pop bx
        a.emit(0xC3) // ret

        // vga_fill: CH=startRow, CL=startCol, DH=rowCount, DL=colCount, AX=(attr<<8)|char
        a.label("vga_fill")
        a.emit(0x60) // pusha
        a.emit(0x89, 0xC6) // mov si, ax (save char+attr in SI)
        a.label("fill_row_loop")
        a.emit(0x84, 0xF6) // test dh, dh
        a.jzShort("fill_done")
        // Compute ptr for row CH, col CL:
        a.emit(0x52) // push dx (save rowCount/colCount)
        a.emit(0x89, 0xCA) // mov dx, cx (DH=row, DL=col)
        a.callNear("vga_cell_ptr")
        a.emit(0x5A) // pop dx
        a.emit(0x51) // push cx
        a.emit(0x30, 0xED) // xor ch, ch
        a.emit(0x88, 0xD1) // mov cl, dl (colCount)
        a.emit(0x89, 0xF0) // mov ax, si
        a.emit(0xF3, 0xAB) // rep stosw
        a.emit(0x59) // pop cx
        a.emit(0xFE, 0xC5) // inc ch (next row)
        a.emit(0xFE, 0xCE) // dec dh (remaining rows)
        a.jmpShort("fill_row_loop")
        a.label("fill_done")
        a.emit(0x61) // popa
        a.emit(0xC3)

        // vga_print: DH=row, DL=col, AH=attr, DS:SI=asciiz/cp437z
        a.label("vga_print")
        a.emit(0x50) // push ax
        a.callNear("vga_cell_ptr")
        a.emit(0x58) // pop ax
        a.label("vp_next")
        a.emit(0xAC) // lodsb
        a.emit(0x84, 0xC0) // test al, al
        a.jzShort("vp_done")
        a.emit(0xAB) // stosw
        a.jmpShort("vp_next")
        a.label("vp_done")
        a.emit(0xC3)

        // vga_hex: DH=row, DL=col, AH=attr, AL=byte -> prints 2 uppercase hex digits
        a.label("vga_hex")
        a.emit(0x50) // push ax
        a.callNear("vga_cell_ptr")
        a.emit(0x58) // pop ax
        a.emit(0x88, 0xC3) // mov bl, al
        a.emit(0xC0, 0xE8, 0x04) // shr al, 4
        a.callNear("nibble_to_ascii")
        a.emit(0xAB) // stosw
        a.emit(0x88, 0xD8) // mov al, bl
        a.emit(0x24, 0x0F) // and al, 0x0F
        a.callNear("nibble_to_ascii")
        a.emit(0xAB) // stosw
        a.emit(0xC3)

        a.label("nibble_to_ascii")
        a.emit(0x04, 0x30) // add al, '0'
        a.emit(0x3C, 0x39) // cmp al, '9'
        a.jbeShort("nib_ok")
        a.emit(0x04, 0x07) // add al, 7
        a.label("nib_ok")
        a.emit(0xC3)

        // --- Data String Table (CP437 Box-Drawing & Labels) ---
        a.label("str_topbar")
        a.emitCp437Z("USBFORGE MINI-OS v2.0   •   HYBRID BIOS / UEFI STUDIO        BIOS DL: 0x")
        a.label("str_subbar")
        a.emitCp437Z("Firmware: Legacy BIOS (VGA 80x25 Text Mode 03h)  •  Compatible: 1995-2026 PCs")

        a.label("str_box_top")
        a.emitCp437Z("┌─ ISO & BOOT CATALOG ──────────────────────────────────────────── [1-9 / ↑↓] ┐")
        a.label("str_cols")
        a.emitCp437Z("│  #  IMAGE FILENAME                       OS / TYPE      SIZE       MODE     │")
        a.label("str_box_div")
        a.emitCp437Z("├─────────────────────────────────────────────────────────────────────────────┤")
        a.label("str_row_empty")
        a.emitCp437Z("│                                                                             │")
        a.label("str_box_bot")
        a.emitCp437Z("└─────────────────────────────────────────────────────────────────────────────┘")

        a.label("str_zero_title")
        a.emitCp437Z("▶ [OK] Hardware Boot Verified — Legacy BIOS Mode Active!")
        a.label("str_zero_l1")
        a.emitCp437Z("Your PC detected USBForge and booted into Mini-OS successfully.")
        a.label("str_zero_l2")
        a.emitCp437Z("No external .iso files are embedded in this quick-test image.")
        a.label("str_zero_l3")
        a.emitCp437Z("To boot an OS: Select your ISO folder on USBForge Android, then")
        a.label("str_zero_l4")
        a.emitCp437Z("tap CD-ROM or USB-RO on any ISO and press [R] here to reboot.")

        a.label("str_info_top")
        a.emitCp437Z("┌─ BOOT STATUS & QUICK GUIDE ─────────────────────────────────────────────────┐")
        a.label("str_info_mid")
        a.emitCp437Z("│                                                                             │")
        a.label("str_info_bot")
        a.emitCp437Z("└─────────────────────────────────────────────────────────────────────────────┘")

        a.label("str_st_def1")
        a.emitCp437Z("Ready: Select an ISO above or use hotkeys below to switch drive/reboot.")
        a.label("str_st_def2")
        a.emitCp437Z("Hot-Swap Flow: Tap CD-ROM / USB-RO on phone -> Press [R] to boot that OS.")

        a.label("str_st_sel1")
        a.emitCp437Z("Selected ISO ready! Switch to this ISO in USBForge on your Android phone.")
        a.label("str_st_sel2")
        a.emitCp437Z("Choose recommended CD-ROM or USB-RO mode on phone, then press [R] Reboot.")

        a.label("str_st_hlp1")
        a.emitCp437Z("Tip: Windows installers & older 2007 BIOS PCs usually prefer [CD-ROM] mode.")
        a.label("str_st_hlp2")
        a.emitCp437Z("Linux Hybrid ISOs (.iso/.img) support both [CD-ROM] & [USB-RO] emulation.")

        a.label("str_st_apm1")
        a.emitCp437Z("APM Shutdown not supported by this BIOS (press physical power button).")
        a.label("str_st_apm2")
        a.emitCp437Z("Or press [R] to reboot back into firmware setup / boot device selector.")

        a.label("str_st_hdd1")
        a.emitCp437Z("No valid bootable internal HDD (0x55AA) responded at 0x80 / 0x81.")
        a.label("str_st_hdd2")
        a.emitCp437Z("Verify SATA/IDE drive order in BIOS setup or press [R] to reboot.")

        a.label("str_footer1")
        a.emitCp437Z("[1-9/Arrows] Select   [Enter] Boot Action   [H] Help   [B] Local HDD")
        a.label("str_footer2")
        a.emitCp437Z("[R] Reboot Firmware     [S] Power Off     USBForge Legacy+UEFI Studio       ")

        for ((idx, item) in visibleEntries.withIndex()) {
            val num = "${idx + 1}."
            val nameCol = item.displayName.take(36).padEnd(37, ' ')
            val osCol = item.osCategory.take(13).padEnd(14, ' ')
            val sizeCol = formatBytes(item.sizeBytes).take(9).padEnd(10, ' ')
            val modeCol = if (item.recommendedCdrom) "CD-ROM" else "USB-RO"

            a.label("entry_sel_$idx")
            a.emitCp437Z("▶ $num $nameCol $osCol $sizeCol $modeCol")

            a.label("entry_norm_$idx")
            a.emitCp437Z("  $num $nameCol $osCol $sizeCol $modeCol")
        }

        val raw = a.build()
        require(raw.size <= STAGE2_BYTES) { "Stage-2 BIOS menu exceeded $STAGE2_BYTES bytes (${raw.size})" }
        return raw.copyOf(STAGE2_BYTES)
    }
}
