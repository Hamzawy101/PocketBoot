package com.example.boot

import com.example.usb.formatBytes
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Pure Kotlin PE32 / PE32+ EFI Application Assembler generating valid position-independent
 * UEFI binaries for x86_64 (BOOTX64.EFI), IA32 (BOOTIA32.EFI), and AArch64 (BOOTAA64.EFI).
 */
object PeEfiAssembler {

    private const val PAGE_ALIGN = 0x1000
    private const val FILE_ALIGN = 0x200
    private const val IMAGE_SUBSYSTEM_EFI_APP = 10

    // --- Public Generators ---

    fun buildBootX64Efi(entries: List<FolderIsoItem>): ByteArray {
        val visible = entries.take(9)
        val a = X64Asm()

        // Prologue: 7 pushes (56B) + 8B ret addr = 64B -> sub rsp, 0x40 keeps 16B alignment
        a.emit(0x53, 0x56, 0x57, 0x41, 0x54, 0x41, 0x55, 0x41, 0x56, 0x41, 0x57) // push rbx,rsi,rdi,r12..r15
        a.emit(0x48, 0x83, 0xEC, 0x40) // sub rsp, 0x40

        // rbx = SystemTable (rdx)
        a.emit(0x48, 0x89, 0xD3) // mov rbx, rdx
        a.emit(0x4C, 0x8B, 0x73, 0x30) // mov r14, [rbx + 0x30] (ConIn)
        a.emit(0x4C, 0x8B, 0x6B, 0x40) // mov r13, [rbx + 0x40] (ConOut)
        a.emit(0x4C, 0x8B, 0x7B, 0x58) // mov r15, [rbx + 0x58] (RuntimeServices)
        a.emit(0x4C, 0x8B, 0x63, 0x60) // mov r12, [rbx + 0x60] (BootServices)

        // BootServices->SetWatchdogTimer(0, 0, 0, NULL) [r12 + 0x100]
        a.emit(0x31, 0xC9, 0x31, 0xD2, 0x45, 0x31, 0xC0, 0x45, 0x31, 0xC9)
        a.emit(0x41, 0xFF, 0x94, 0x24, 0x00, 0x01, 0x00, 0x00)

        // ConOut->ClearScreen(ConOut) [r13 + 0x30]
        a.emit(0x4C, 0x89, 0xE9) // mov rcx, r13
        a.emit(0x41, 0xFF, 0x55, 0x30) // call [r13 + 0x30]

        // ConOut->EnableCursor(ConOut, FALSE) [r13 + 0x40]
        a.emit(0x4C, 0x89, 0xE9) // mov rcx, r13
        a.emit(0x31, 0xD2) // xor edx, edx
        a.emit(0x41, 0xFF, 0x55, 0x40)

        // Query GOP: BootServices->LocateProtocol(&GOP_GUID, NULL, &rsp+0x30) [r12 + 0x140]
        a.leaRcx("gop_guid")
        a.emit(0x31, 0xD2) // xor edx, edx
        a.emit(0x4C, 0x8D, 0x44, 0x24, 0x30) // lea r8, [rsp + 0x30]
        a.emit(0x41, 0xFF, 0x94, 0x24, 0x40, 0x01, 0x00, 0x00)
        a.emit(0x48, 0x85, 0xC0) // test rax, rax
        a.jnz("skip_gop")

        // Paint sleek modern GOP frame: black backdrop (matches ConOut glyph cells seamlessly),
        // Electric Teal top/bottom accent bars, and thin side rails
        a.emit(0x48, 0x8B, 0x44, 0x24, 0x30) // mov rax, [rsp + 0x30] (Gop)
        a.emit(0x48, 0x8B, 0x70, 0x18) // mov rsi, [rax + 0x18] (Gop->Mode)
        a.emit(0x48, 0x8B, 0x7E, 0x18) // mov rdi, [rsi + 0x18] (FrameBufferBase)
        a.emit(0x48, 0x85, 0xFF) // test rdi, rdi
        a.jz("skip_gop")
        a.emit(0x48, 0x8B, 0x56, 0x08) // mov rdx, [rsi + 0x08] (Info)
        a.emit(0x8B, 0x42, 0x0C) // mov eax, [rdx + 0x0C] (PixelFormat)
        a.emit(0x83, 0xF8, 0x01) // cmp eax, 1 (RGB or BGR 32bpp)
        a.ja("skip_gop")
        a.emit(0x8B, 0x4A, 0x04) // mov ecx, [rdx + 0x04] (HRes)
        a.emit(0x44, 0x8B, 0x42, 0x08) // mov r8d, [rdx + 0x08] (VRes)
        a.emit(0x44, 0x8B, 0x4A, 0x20) // mov r9d, [rdx + 0x20] (PixelsPerScanLine)

        a.emit(0x45, 0x31, 0xD2) // xor r10d, r10d (row y = 0)
        a.label("gop_row_loop")
        a.emit(0x45, 0x39, 0xC2) // cmp r10d, r8d
        a.jge("skip_gop")

        // Base color: pure Obsidian Black 0x00000000 so ConOut cells blend without seams
        a.emit(0x45, 0x31, 0xDB) // xor r11d, r11d
        // Top 5 scanlines: Electric Teal (0x0000E5B8)
        a.emit(0x41, 0x83, 0xFA, 0x05)
        a.jge("chk_bot_bar")
        a.emit(0x41, 0xBB, 0xB8, 0xE5, 0x00, 0x00)
        a.jmp("gop_color_ok")

        a.label("chk_bot_bar")
        // Bottom 4 scanlines: VRes - 4 <= y -> Electric Teal
        a.emit(0x44, 0x89, 0xC0) // mov eax, r8d
        a.emit(0x83, 0xE8, 0x04) // sub eax, 4
        a.emit(0x41, 0x39, 0xC2) // cmp r10d, eax
        a.jl("gop_color_ok")
        a.emit(0x41, 0xBB, 0xB8, 0xE5, 0x00, 0x00)

        a.label("gop_color_ok")
        // rax = r10 * r9 * 4 + rdi
        a.emit(0x44, 0x89, 0xD0) // mov eax, r10d
        a.emit(0x41, 0x0F, 0xAF, 0xC1) // imul eax, r9d
        a.emit(0x48, 0xC1, 0xE0, 0x02) // shl rax, 2
        a.emit(0x48, 0x01, 0xF8) // add rax, rdi
        a.emit(0x31, 0xD2) // xor edx, edx (col x = 0)
        a.label("gop_col_loop")
        a.emit(0x39, 0xCA) // cmp edx, ecx
        a.jge("gop_next_row")
        a.emit(0x44, 0x89, 0x1C, 0x90) // mov [rax + rdx*4], r11d
        a.emit(0xFF, 0xC2) // inc edx
        a.jmp("gop_col_loop")
        a.label("gop_next_row")
        a.emit(0x41, 0xFF, 0xC2) // inc r10d
        a.jmp("gop_row_loop")

        a.label("skip_gop")

        // Initialize selectedIdx [rsp + 0x38] = 0
        a.emit(0x48, 0xC7, 0x44, 0x24, 0x38, 0x00, 0x00, 0x00, 0x00)

        a.label("redraw")
        // SetCursorPosition(ConOut, col=0, row=1) [r13 + 0x38]
        a.emit(0x4C, 0x89, 0xE9) // mov rcx, r13
        a.emit(0x31, 0xD2) // xor edx, edx
        a.emit(0x41, 0xB8, 0x01, 0x00, 0x00, 0x00) // mov r8d, 1
        a.emit(0x41, 0xFF, 0x55, 0x38)

        // SetAttribute(ConOut, 0x0B = Light Cyan) [r13 + 0x28]
        a.emit(0x4C, 0x89, 0xE9)
        a.emit(0xBA, 0x0B, 0x00, 0x00, 0x00)
        a.emit(0x41, 0xFF, 0x55, 0x28)

        // Print Header + Top Catalog Box
        a.emit(0x4C, 0x89, 0xE9)
        a.leaRdx("str_header")
        a.emit(0x41, 0xFF, 0x55, 0x08)

        if (visible.isEmpty()) {
            a.emit(0x4C, 0x89, 0xE9)
            a.emit(0xBA, 0x0A, 0x00, 0x00, 0x00) // Light Green
            a.emit(0x41, 0xFF, 0x55, 0x28)
            a.emit(0x4C, 0x89, 0xE9)
            a.leaRdx("str_empty")
            a.emit(0x41, 0xFF, 0x55, 0x08)
        } else {
            for (idx in visible.indices) {
                a.emit(0x48, 0x83, 0x7C, 0x24, 0x38, idx) // cmp qword [rsp+0x38], idx
                a.jnz("attr_norm_$idx")
                a.emit(0xBA, 0x30, 0x00, 0x00, 0x00) // Black on Cyan highlight
                a.emit(0x4C, 0x89, 0xE9)
                a.emit(0x41, 0xFF, 0x55, 0x28)
                a.emit(0x4C, 0x89, 0xE9)
                a.leaRdx("entry_sel_$idx")
                a.emit(0x41, 0xFF, 0x55, 0x08)
                a.jmp("row_done_$idx")

                a.label("attr_norm_$idx")
                a.emit(0xBA, 0x0F, 0x00, 0x00, 0x00) // Bright White on Black
                a.emit(0x4C, 0x89, 0xE9)
                a.emit(0x41, 0xFF, 0x55, 0x28)
                a.emit(0x4C, 0x89, 0xE9)
                a.leaRdx("entry_norm_$idx")
                a.emit(0x41, 0xFF, 0x55, 0x08)

                a.label("row_done_$idx")
            }
        }

        // Print Footer
        a.emit(0x4C, 0x89, 0xE9)
        a.emit(0xBA, 0x0B, 0x00, 0x00, 0x00)
        a.emit(0x41, 0xFF, 0x55, 0x28)
        a.emit(0x4C, 0x89, 0xE9)
        a.leaRdx("str_footer")
        a.emit(0x41, 0xFF, 0x55, 0x08)

        // Wait for key loop
        a.label("key_wait")
        a.emit(0xB9, 0x01, 0x00, 0x00, 0x00)
        a.emit(0x49, 0x8D, 0x56, 0x10) // &ConIn->WaitForKey
        a.emit(0x4C, 0x8D, 0x44, 0x24, 0x28) // &WaitIndex
        a.emit(0x41, 0xFF, 0x54, 0x24, 0x60) // WaitForEvent

        a.emit(0x4C, 0x89, 0xF1)
        a.emit(0x48, 0x8D, 0x54, 0x24, 0x20)
        a.emit(0x41, 0xFF, 0x56, 0x08) // ReadKeyStroke
        a.emit(0x48, 0x85, 0xC0)
        a.jnz("key_wait")

        // Check ScanCode ([rsp + 0x20] u16)
        a.emit(0x0F, 0xB7, 0x44, 0x24, 0x20)
        a.emit(0x83, 0xF8, 0x01) // Up Arrow
        a.jnz("chk_down")
        if (visible.isNotEmpty()) {
            a.emit(0x48, 0x83, 0x7C, 0x24, 0x38, 0x00)
            a.jz("key_wait")
            a.emit(0x48, 0xFF, 0x4C, 0x24, 0x38)
            a.jmp("redraw")
        } else {
            a.jmp("key_wait")
        }

        a.label("chk_down")
        a.emit(0x83, 0xF8, 0x02) // Down Arrow
        a.jnz("chk_esc")
        if (visible.size > 1) {
            a.emit(0x48, 0x83, 0x7C, 0x24, 0x38, visible.size - 1)
            a.jge("key_wait")
            a.emit(0x48, 0xFF, 0x44, 0x24, 0x38)
            a.jmp("redraw")
        } else {
            a.jmp("key_wait")
        }

        a.label("chk_esc")
        a.emit(0x83, 0xF8, 0x17) // ESC
        a.jz("exit_efi")

        // Check UnicodeChar ([rsp + 0x22] u16)
        a.emit(0x0F, 0xB7, 0x44, 0x24, 0x22)
        // Number quick-select '1'..'9'
        a.emit(0x83, 0xF8, 0x31)
        a.jl("chk_enter")
        a.emit(0x83, 0xF8, 0x39)
        a.jg("chk_enter")
        if (visible.isNotEmpty()) {
            a.emit(0x83, 0xE8, 0x31) // sub eax, '1'
            a.emit(0x83, 0xF8, visible.size)
            a.jge("key_wait")
            a.emit(0x48, 0x89, 0x44, 0x24, 0x38) // mov [rsp+0x38], rax
            a.jmp("redraw")
        } else {
            a.jmp("key_wait")
        }

        a.label("chk_enter")
        a.emit(0x83, 0xF8, 0x0D) // Enter
        a.jnz("chk_h")
        a.emit(0x4C, 0x89, 0xE9)
        a.emit(0xBA, 0x0E, 0x00, 0x00, 0x00) // Yellow
        a.emit(0x41, 0xFF, 0x55, 0x28)
        a.emit(0x4C, 0x89, 0xE9)
        a.leaRdx("str_enter_hint")
        a.emit(0x41, 0xFF, 0x55, 0x08)
        a.jmp("key_wait")

        a.label("chk_h")
        a.emit(0x83, 0xF8, 0x68) // 'h'
        a.jz("do_help")
        a.emit(0x83, 0xF8, 0x48) // 'H'
        a.jnz("chk_r")
        a.label("do_help")
        a.emit(0x4C, 0x89, 0xE9)
        a.emit(0xBA, 0x0A, 0x00, 0x00, 0x00) // Green
        a.emit(0x41, 0xFF, 0x55, 0x28)
        a.emit(0x4C, 0x89, 0xE9)
        a.leaRdx("str_help_hint")
        a.emit(0x41, 0xFF, 0x55, 0x08)
        a.jmp("key_wait")

        a.label("chk_r")
        a.emit(0x83, 0xF8, 0x72) // 'r'
        a.jz("do_reboot")
        a.emit(0x83, 0xF8, 0x52) // 'R'
        a.jnz("chk_s")
        a.label("do_reboot")
        a.emit(0x31, 0xC9, 0x31, 0xD2, 0x45, 0x31, 0xC0, 0x45, 0x31, 0xC9)
        a.emit(0x41, 0xFF, 0x57, 0x68) // RuntimeServices->ResetSystem

        a.label("chk_s")
        a.emit(0x83, 0xF8, 0x73) // 's'
        a.jz("do_shutdown")
        a.emit(0x83, 0xF8, 0x53) // 'S'
        a.jnz("key_wait")
        a.label("do_shutdown")
        a.emit(0xB9, 0x02, 0x00, 0x00, 0x00) // EfiResetShutdown = 2
        a.emit(0x31, 0xD2, 0x45, 0x31, 0xC0, 0x45, 0x31, 0xC9)
        a.emit(0x41, 0xFF, 0x57, 0x68)

        a.label("exit_efi")
        a.emit(0x31, 0xC0) // EFI_SUCCESS
        a.emit(0x48, 0x83, 0xC4, 0x40)
        a.emit(0x41, 0x5F, 0x41, 0x5E, 0x41, 0x5D, 0x41, 0x5C, 0x5F, 0x5E, 0x5B)
        a.emit(0xC3)

        // Data Section
        a.align(4)
        a.label("gop_guid")
        // {9042A9DE-23DC-4A38-96FB-7ADED080516A}
        a.emitDword(0x9042A9DE.toInt())
        a.emitWord(0x23DC)
        a.emitWord(0x4A38)
        a.emit(0x96, 0xFB, 0x7A, 0xDE, 0xD0, 0x80, 0x51, 0x6A)

        a.label("str_header")
        a.emitUtf16Z(
            "  ╔══════════════════════════════════════════════════════════════════════════╗\r\n" +
                "  ║  USBFORGE MINI-OS v2.0   │   UEFI x64 GRAPHICAL BOOT STUDIO             ║\r\n" +
                "  ║  Phone ISO Catalog       │   Compatible: BIOS MBR + UEFI x64/IA32/ARM64 ║\r\n" +
                "  ╠══════════════════════════════════════════════════════════════════════════╣\r\n" +
                "  ║  #   IMAGE FILENAME                      OS / TYPE     SIZE      MODE    ║\r\n" +
                "  ╟──────────────────────────────────────────────────────────────────────────╢\r\n"
        )
        a.label("str_empty")
        a.emitUtf16Z(
            "  ║  [OK] UEFI Hardware Boot Verified!                                      ║\r\n" +
                "  ║  No external .iso/.img files are embedded in this quick-test image.     ║\r\n" +
                "  ║  Select an ISO folder in USBForge Android, tap CD-ROM/USB-RO & press R. ║\r\n"
        )
        a.label("str_footer")
        a.emitUtf16Z(
            "  ╚══════════════════════════════════════════════════════════════════════════╝\r\n" +
                "   [1-9 / ↑↓] Select   [Enter] Boot Guide   [H] Help   [R] Reboot   [S] Off   [Esc] BIOS\r\n"
        )
        a.label("str_enter_hint")
        a.emitUtf16Z("   >> Mount selected ISO as CD-ROM or USB-RO in USBForge on phone, then press [R]! <<\r\n")
        a.label("str_help_hint")
        a.emitUtf16Z("   [Help] Windows/UEFI installers prefer CD-ROM mode; Linux ISOs support both.     \r\n")

        for ((idx, item) in visible.withIndex()) {
            val num = "${idx + 1}."
            val nameCol = item.displayName.take(35).padEnd(36, ' ')
            val osCol = item.osCategory.take(12).padEnd(13, ' ')
            val sizeCol = formatBytes(item.sizeBytes).take(9).padEnd(10, ' ')
            val modeCol = if (item.recommendedCdrom) "CD-ROM" else "USB-RO"

            a.label("entry_sel_$idx")
            a.emitUtf16Z("  ║ ▶ $num $nameCol $osCol $sizeCol $modeCol ║\r\n")

            a.label("entry_norm_$idx")
            a.emitUtf16Z("  ║   $num $nameCol $osCol $sizeCol $modeCol ║\r\n")
        }

        return wrapPeImage(codeBytes = a.build(), machine = 0x8664, isPe32Plus = true)
    }

    fun buildBootIa32Efi(entries: List<FolderIsoItem>): ByteArray {
        val visible = entries.take(9)
        val a = X86Asm()

        // cdecl: [ebp+8]=ImageHandle, [ebp+12]=SystemTable
        a.emit(0x55, 0x89, 0xE5, 0x53, 0x56, 0x57) // push ebp; mov ebp,esp; push ebx,esi,edi
        a.emit(0xE8, 0x00, 0x00, 0x00, 0x00) // call $+5
        a.emit(0x5E) // pop esi (PIC base = label "pic_base")
        a.label("pic_base")

        a.emit(0x8B, 0x5D, 0x0C) // mov ebx, [ebp+12] (SystemTable)
        a.emit(0x8B, 0x7B, 0x2C) // mov edi, [ebx + 0x2C] (ConOut)
        // ConOut->ClearScreen(ConOut) [edi + 0x18]
        a.emit(0x57, 0xFF, 0x57, 0x18, 0x83, 0xC4, 0x04)
        // ConOut->SetAttribute(ConOut, 0x0B) [edi + 0x14]
        a.emit(0x6A, 0x0B, 0x57, 0xFF, 0x57, 0x14, 0x83, 0xC4, 0x08)

        // Print catalog string
        a.leaEaxFromPic("str_catalog")
        a.emit(0x50, 0x57, 0xFF, 0x57, 0x04, 0x83, 0xC4, 0x08)

        // Key loop: ConIn = [ebx + 0x24]
        a.emit(0x8B, 0x4B, 0x24) // mov ecx, [ebx + 0x24] (ConIn)
        a.emit(0x83, 0xEC, 0x08) // sub esp, 8 (EFI_INPUT_KEY + WaitIdx)
        a.label("key_loop")
        a.emit(0x8B, 0x43, 0x3C) // mov eax, [ebx + 0x3C] (BootServices)
        a.emit(0x8D, 0x54, 0x24, 0x04) // lea edx, [esp+4]
        a.emit(0x52) // push &WaitIdx
        a.emit(0x8D, 0x51, 0x08) // lea edx, [ecx + 0x08] (&ConIn->WaitForKey)
        a.emit(0x52)
        a.emit(0x6A, 0x01) // push 1
        a.emit(0xFF, 0x50, 0x3C) // WaitForEvent
        a.emit(0x83, 0xC4, 0x0C)

        a.emit(0x8B, 0x4B, 0x24) // reload ecx = ConIn
        a.emit(0x89, 0xE2) // mov edx, esp
        a.emit(0x52, 0x51, 0xFF, 0x51, 0x04, 0x83, 0xC4, 0x08)
        a.emit(0x85, 0xC0) // test eax, eax
        a.jnz("key_loop")

        // Check ScanCode == 0x17 (Esc)
        a.emit(0x0F, 0xB7, 0x04, 0x24) // movzx eax, word [esp]
        a.emit(0x83, 0xF8, 0x17)
        a.jz("exit_ia32")

        // Check UnicodeChar 'R' / 'r'
        a.emit(0x0F, 0xB7, 0x44, 0x24, 0x02)
        a.emit(0x83, 0xF8, 0x72)
        a.jz("do_reboot")
        a.emit(0x83, 0xF8, 0x52)
        a.jnz("key_loop")

        a.label("do_reboot")
        a.emit(0x8B, 0x43, 0x38) // RuntimeServices
        a.emit(0x6A, 0x00, 0x6A, 0x00, 0x6A, 0x00, 0x6A, 0x00)
        a.emit(0xFF, 0x50, 0x40) // ResetSystem

        a.label("exit_ia32")
        a.emit(0x83, 0xC4, 0x08)
        a.emit(0x31, 0xC0, 0x5F, 0x5E, 0x5B, 0x5D, 0xC3)

        a.align(2)
        a.label("str_catalog")
        a.emitUtf16Z(buildStaticCatalogText("UEFI IA32 (32-BIT)", visible))

        return wrapPeImage(codeBytes = a.build(), machine = 0x014C, isPe32Plus = false)
    }

    fun buildBootAa64Efi(entries: List<FolderIsoItem>): ByteArray {
        val visible = entries.take(9)
        val a = Arm64Asm()

        // Entry: X0 = ImageHandle, X1 = SystemTable
        // Save LR & X19..X22 on stack (sub sp, sp, #48 -> stp x29, x30, [sp])
        a.emit32(0xA9BD53F3.toInt()) // stp x19, x20, [sp, #-48]!
        a.emit32(0xA9015BF5.toInt()) // stp x21, x22, [sp, #16]
        a.emit32(0xA9027BFD.toInt()) // stp x29, x30, [sp, #32]

        a.emit32(0xAA0103F3.toInt()) // mov x19, x1 (SystemTable)
        a.emit32(0xF9401A74.toInt()) // ldr x20, [x19, #0x30] (ConIn)
        a.emit32(0xF9402275.toInt()) // ldr x21, [x19, #0x40] (ConOut)
        a.emit32(0xF9402E76.toInt()) // ldr x22, [x19, #0x58] (RuntimeServices)

        // ConOut->ClearScreen(ConOut) [x21 + 0x30]
        a.emit32(0xAA1503E0.toInt()) // mov x0, x21
        a.emit32(0xF9401AA8.toInt()) // ldr x8, [x21, #0x30]
        a.emit32(0xD63F0100.toInt()) // blr x8

        // ConOut->SetAttribute(ConOut, 0x0B) [x21 + 0x28]
        a.emit32(0xAA1503E0.toInt()) // mov x0, x21
        a.emit32(0xD2800161.toInt()) // mov x1, #0x0B
        a.emit32(0xF94016A8.toInt()) // ldr x8, [x21, #0x28]
        a.emit32(0xD63F0100.toInt()) // blr x8

        // ConOut->OutputString(ConOut, str_catalog) [x21 + 0x08]
        a.emit32(0xAA1503E0.toInt()) // mov x0, x21
        a.adrX1("str_catalog")
        a.emit32(0xF94006A8.toInt()) // ldr x8, [x21, #0x08]
        a.emit32(0xD63F0100.toInt()) // blr x8

        // Poll ConIn->ReadKeyStroke(ConIn, sp) [x20 + 0x08] using sp scratch
        a.emit32(0xD10043FF.toInt()) // sub sp, sp, #16
        a.label("key_loop")
        a.emit32(0xAA1403E0.toInt()) // mov x0, x20
        a.emit32(0x910003E1.toInt()) // mov x1, sp
        a.emit32(0xF9400688.toInt()) // ldr x8, [x20, #0x08]
        a.emit32(0xD63F0100.toInt()) // blr x8
        a.bCbnzX0("key_loop")

        // Check ScanCode == 0x17 (Esc)
        a.emit32(0x794003E9.toInt()) // ldrh w9, [sp]
        a.emit32(0x71005D3F.toInt()) // cmp w9, #0x17
        a.bEq("exit_aa64")

        // Check UnicodeChar == 'R' (0x52) or 'r' (0x72)
        a.emit32(0x794007E9.toInt()) // ldrh w9, [sp, #2]
        a.emit32(0x7101C93F.toInt()) // cmp w9, #0x72
        a.bEq("do_reboot")
        a.emit32(0x7101493F.toInt()) // cmp w9, #0x52
        a.bNe("key_loop")

        a.label("do_reboot")
        a.emit32(0xD2800000.toInt()) // mov x0, #0
        a.emit32(0xD2800001.toInt()) // mov x1, #0
        a.emit32(0xD2800002.toInt()) // mov x2, #0
        a.emit32(0xD2800003.toInt()) // mov x3, #0
        a.emit32(0xF94036C8.toInt()) // ldr x8, [x22, #0x68]
        a.emit32(0xD63F0100.toInt()) // blr x8

        a.label("exit_aa64")
        a.emit32(0x910043FF.toInt()) // add sp, sp, #16
        a.emit32(0xD2800000.toInt()) // mov x0, #0 (EFI_SUCCESS)
        a.emit32(0xA9427BFD.toInt()) // ldp x29, x30, [sp, #32]
        a.emit32(0xA9415BF5.toInt()) // ldp x21, x22, [sp, #16]
        a.emit32(0xA8C353F3.toInt()) // ldp x19, x20, [sp], #48
        a.emit32(0xD65F03C0.toInt()) // ret

        a.align(4)
        a.label("str_catalog")
        a.emitUtf16Z(buildStaticCatalogText("UEFI ARM64 (AARCH64)", visible))

        return wrapPeImage(codeBytes = a.build(), machine = 0xAA64, isPe32Plus = true)
    }

    private fun buildStaticCatalogText(archLabel: String, visible: List<FolderIsoItem>): String {
        val sb = StringBuilder()
        sb.append("  ╔══════════════════════════════════════════════════════════════════════════╗\r\n")
        sb.append("  ║  USBFORGE MINI-OS v2.0   │   $archLabel\r\n")
        sb.append("  ║  Phone ISO Catalog       │   BIOS MBR + UEFI x64 / IA32 / ARM64         ║\r\n")
        sb.append("  ╠══════════════════════════════════════════════════════════════════════════╣\r\n")
        if (visible.isEmpty()) {
            sb.append("  ║  [OK] Hardware Boot Verified! No external ISOs embedded yet.             ║\r\n")
            sb.append("  ║  Select an ISO folder in USBForge Android, tap CD-ROM/USB-RO & press R. ║\r\n")
        } else {
            visible.forEachIndexed { idx, item ->
                val mode = if (item.recommendedCdrom) "CD-ROM" else "USB-RO"
                val nameCol = item.displayName.take(35).padEnd(36, ' ')
                val osCol = item.osCategory.take(12).padEnd(13, ' ')
                val sizeCol = formatBytes(item.sizeBytes).take(9).padEnd(10, ' ')
                sb.append("  ║  ${idx + 1}. $nameCol $osCol $sizeCol $mode\r\n")
            }
        }
        sb.append("  ╚══════════════════════════════════════════════════════════════════════════╝\r\n")
        sb.append("\r\n   [R] Reboot PC after mounting ISO on USBForge phone UI   [Esc] Exit Menu\r\n")
        return sb.toString()
    }

    // --- PE32 / PE32+ Container Wrapper ---

    private fun wrapPeImage(codeBytes: ByteArray, machine: Int, isPe32Plus: Boolean): ByteArray {
        val headersRawSize = FILE_ALIGN // 512 bytes for DOS + PE + 2 section headers
        val textRawSize = alignUp(codeBytes.size, FILE_ALIGN)
        val textVirtualSize = codeBytes.size
        val textRva = PAGE_ALIGN

        val relocData = ByteArray(12).apply {
            val bb = ByteBuffer.wrap(this).order(ByteOrder.LITTLE_ENDIAN)
            bb.putInt(0, PAGE_ALIGN) // VirtualAddress
            bb.putInt(4, 12)         // SizeOfBlock
            bb.putShort(8, 0)        // IMAGE_REL_BASED_ABSOLUTE
        }
        val relocRawSize = FILE_ALIGN
        val relocRva = alignUp(textRva + textVirtualSize, PAGE_ALIGN)
        val sizeOfImage = alignUp(relocRva + 12, PAGE_ALIGN)

        val totalFileSize = headersRawSize + textRawSize + relocRawSize
        val image = ByteArray(totalFileSize)
        val bb = ByteBuffer.wrap(image).order(ByteOrder.LITTLE_ENDIAN)

        // DOS Header (64 bytes)
        image[0] = 'M'.code.toByte()
        image[1] = 'Z'.code.toByte()
        val peOffset = 0x40
        bb.putInt(0x3C, peOffset)

        // PE Signature
        image[peOffset] = 'P'.code.toByte()
        image[peOffset + 1] = 'E'.code.toByte()

        // COFF File Header (20 bytes at peOffset + 4)
        val coff = peOffset + 4
        bb.putShort(coff + 0, machine.toShort())
        bb.putShort(coff + 2, 2) // NumberOfSections (.text, .reloc)
        bb.putInt(coff + 4, 0)
        bb.putInt(coff + 8, 0)
        bb.putInt(coff + 12, 0)
        val optSize = if (isPe32Plus) 240 else 224
        bb.putShort(coff + 16, optSize.toShort())
        bb.putShort(coff + 18, 0x0206) // EXECUTABLE_IMAGE | LINE_NUMS_STRIPPED | DEBUG_STRIPPED

        // Optional Header
        val opt = coff + 20
        bb.putShort(opt + 0, (if (isPe32Plus) 0x020B else 0x010B).toShort())
        image[opt + 2] = 1
        bb.putInt(opt + 4, textRawSize)
        bb.putInt(opt + 16, textRva) // AddressOfEntryPoint
        bb.putInt(opt + 20, textRva) // BaseOfCode

        if (isPe32Plus) {
            bb.putLong(opt + 24, 0x0000000140000000L) // ImageBase
            bb.putInt(opt + 32, PAGE_ALIGN)
            bb.putInt(opt + 36, FILE_ALIGN)
            bb.putShort(opt + 48, 1) // MajorSubsystemVersion
            bb.putInt(opt + 56, sizeOfImage)
            bb.putInt(opt + 60, headersRawSize)
            bb.putShort(opt + 68, IMAGE_SUBSYSTEM_EFI_APP.toShort())
            bb.putLong(opt + 72, 0x100000L)
            bb.putLong(opt + 80, 0x10000L)
            bb.putLong(opt + 88, 0x100000L)
            bb.putLong(opt + 96, 0x10000L)
            bb.putInt(opt + 108, 16)
            // DataDirectory[5] BaseRelocationTable at opt + 112 + 5*8 = opt + 152
            bb.putInt(opt + 152, relocRva)
            bb.putInt(opt + 156, 12)
        } else {
            bb.putInt(opt + 24, textRva) // BaseOfData
            bb.putInt(opt + 28, 0x00400000) // ImageBase
            bb.putInt(opt + 32, PAGE_ALIGN)
            bb.putInt(opt + 36, FILE_ALIGN)
            bb.putShort(opt + 48, 1)
            bb.putInt(opt + 56, sizeOfImage)
            bb.putInt(opt + 60, headersRawSize)
            bb.putShort(opt + 68, IMAGE_SUBSYSTEM_EFI_APP.toShort())
            bb.putInt(opt + 72, 0x100000)
            bb.putInt(opt + 76, 0x10000)
            bb.putInt(opt + 80, 0x100000)
            bb.putInt(opt + 84, 0x10000)
            bb.putInt(opt + 92, 16)
            // DataDirectory[5] at opt + 96 + 5*8 = opt + 136
            bb.putInt(opt + 136, relocRva)
            bb.putInt(opt + 140, 12)
        }

        // Section 1: .text
        val sec1 = opt + optSize
        ".text\u0000\u0000\u0000".toByteArray(Charsets.US_ASCII).copyInto(image, sec1)
        bb.putInt(sec1 + 8, textVirtualSize)
        bb.putInt(sec1 + 12, textRva)
        bb.putInt(sec1 + 16, textRawSize)
        bb.putInt(sec1 + 20, headersRawSize)
        bb.putInt(sec1 + 36, 0x60000020) // CODE | EXECUTE | READ

        // Section 2: .reloc
        val sec2 = sec1 + 40
        ".reloc\u0000\u0000".toByteArray(Charsets.US_ASCII).copyInto(image, sec2)
        bb.putInt(sec2 + 8, 12)
        bb.putInt(sec2 + 12, relocRva)
        bb.putInt(sec2 + 16, relocRawSize)
        bb.putInt(sec2 + 20, headersRawSize + textRawSize)
        bb.putInt(sec2 + 36, 0x42000040) // INITIALIZED_DATA | DISCARDABLE | READ

        // Copy section raw bytes
        codeBytes.copyInto(image, headersRawSize)
        relocData.copyInto(image, headersRawSize + textRawSize)

        return image
    }

    private fun alignUp(value: Int, align: Int): Int {
        val rem = value % align
        return if (rem == 0) value else value + (align - rem)
    }

    // --- Mini Machine Code Assemblers ---

    private class X64Asm {
        private val buf = ByteArrayOutputStream()
        private val labels = HashMap<String, Int>()
        private val rel32Fixups = mutableListOf<Pair<Int, String>>()

        fun label(name: String) { labels[name] = buf.size() }
        fun emit(vararg bytes: Int) { for (b in bytes) buf.write(b and 0xFF) }
        fun emitWord(w: Int) { emit(w, w ushr 8) }
        fun emitDword(d: Int) { emit(d, d ushr 8, d ushr 16, d ushr 24) }
        fun align(boundary: Int) { while (buf.size() % boundary != 0) buf.write(0) }
        fun emitUtf16Z(s: String) {
            for (ch in s) emitWord(ch.code)
            emitWord(0)
        }

        fun jmp(target: String) { emit(0xE9); rel32Fixups.add(buf.size() to target); emitDword(0) }
        fun jz(target: String) { emit(0x0F, 0x84); rel32Fixups.add(buf.size() to target); emitDword(0) }
        fun jnz(target: String) { emit(0x0F, 0x85); rel32Fixups.add(buf.size() to target); emitDword(0) }
        fun jl(target: String) { emit(0x0F, 0x8C); rel32Fixups.add(buf.size() to target); emitDword(0) }
        fun jge(target: String) { emit(0x0F, 0x8D); rel32Fixups.add(buf.size() to target); emitDword(0) }
        fun jg(target: String) { emit(0x0F, 0x8F); rel32Fixups.add(buf.size() to target); emitDword(0) }
        fun ja(target: String) { emit(0x0F, 0x87); rel32Fixups.add(buf.size() to target); emitDword(0) }
        fun leaRcx(target: String) { emit(0x48, 0x8D, 0x0D); rel32Fixups.add(buf.size() to target); emitDword(0) }
        fun leaRdx(target: String) { emit(0x48, 0x8D, 0x15); rel32Fixups.add(buf.size() to target); emitDword(0) }

        fun build(): ByteArray {
            val arr = buf.toByteArray()
            for ((pos, name) in rel32Fixups) {
                val target = labels[name] ?: error("Missing x64 label $name")
                val rel = target - (pos + 4)
                ByteBuffer.wrap(arr, pos, 4).slice().order(ByteOrder.LITTLE_ENDIAN).putInt(rel)
            }
            return arr
        }
    }

    private class X86Asm {
        private val buf = ByteArrayOutputStream()
        private val labels = HashMap<String, Int>()
        private val rel32Fixups = mutableListOf<Pair<Int, String>>()
        private val picFixups = mutableListOf<Pair<Int, String>>()

        fun label(name: String) { labels[name] = buf.size() }
        fun emit(vararg bytes: Int) { for (b in bytes) buf.write(b and 0xFF) }
        fun emitWord(w: Int) { emit(w, w ushr 8) }
        fun emitDword(d: Int) { emit(d, d ushr 8, d ushr 16, d ushr 24) }
        fun align(boundary: Int) { while (buf.size() % boundary != 0) buf.write(0) }
        fun emitUtf16Z(s: String) {
            for (ch in s) emitWord(ch.code)
            emitWord(0)
        }

        fun jz(target: String) { emit(0x0F, 0x84); rel32Fixups.add(buf.size() to target); emitDword(0) }
        fun jnz(target: String) { emit(0x0F, 0x85); rel32Fixups.add(buf.size() to target); emitDword(0) }
        fun leaEaxFromPic(target: String) {
            emit(0x8D, 0x86) // lea eax, [esi + disp32]
            picFixups.add(buf.size() to target)
            emitDword(0)
        }

        fun build(): ByteArray {
            val arr = buf.toByteArray()
            val picBase = labels["pic_base"] ?: 0
            for ((pos, name) in rel32Fixups) {
                val target = labels[name] ?: error("Missing x86 label $name")
                ByteBuffer.wrap(arr, pos, 4).slice().order(ByteOrder.LITTLE_ENDIAN).putInt(target - (pos + 4))
            }
            for ((pos, name) in picFixups) {
                val target = labels[name] ?: error("Missing x86 PIC label $name")
                ByteBuffer.wrap(arr, pos, 4).slice().order(ByteOrder.LITTLE_ENDIAN).putInt(target - picBase)
            }
            return arr
        }
    }

    private class Arm64Asm {
        private val buf = ByteArrayOutputStream()
        private val labels = HashMap<String, Int>()
        private val adrFixups = mutableListOf<Pair<Int, String>>()
        private val branchFixups = mutableListOf<Triple<Int, String, Int>>() // pos, label, template

        fun label(name: String) { labels[name] = buf.size() }
        fun emit32(insn: Int) {
            buf.write(insn and 0xFF)
            buf.write((insn ushr 8) and 0xFF)
            buf.write((insn ushr 16) and 0xFF)
            buf.write((insn ushr 24) and 0xFF)
        }
        fun align(boundary: Int) { while (buf.size() % boundary != 0) buf.write(0) }
        fun emitUtf16Z(s: String) {
            for (ch in s) {
                buf.write(ch.code and 0xFF)
                buf.write((ch.code ushr 8) and 0xFF)
            }
            buf.write(0); buf.write(0)
        }

        fun adrX1(target: String) {
            adrFixups.add(buf.size() to target)
            emit32(0x10000001) // ADR X1, #imm
        }

        fun bCbnzX0(target: String) {
            branchFixups.add(Triple(buf.size(), target, 0xB5000000.toInt()))
            emit32(0xB5000000.toInt())
        }

        fun bEq(target: String) {
            branchFixups.add(Triple(buf.size(), target, 0x54000000))
            emit32(0x54000000)
        }

        fun bNe(target: String) {
            branchFixups.add(Triple(buf.size(), target, 0x54000001))
            emit32(0x54000001)
        }

        fun build(): ByteArray {
            val arr = buf.toByteArray()
            for ((pos, name) in adrFixups) {
                val target = labels[name] ?: error("Missing arm64 ADR label $name")
                val imm = target - pos
                val immlo = (imm and 0x3) shl 29
                val immhi = ((imm shr 2) and 0x7FFFF) shl 5
                val insn = 0x10000001 or immlo or immhi
                ByteBuffer.wrap(arr, pos, 4).slice().order(ByteOrder.LITTLE_ENDIAN).putInt(insn)
            }
            for ((pos, name, template) in branchFixups) {
                val target = labels[name] ?: error("Missing arm64 branch label $name")
                val imm19 = ((target - pos) shr 2) and 0x7FFFF
                val insn = template or (imm19 shl 5)
                ByteBuffer.wrap(arr, pos, 4).slice().order(ByteOrder.LITTLE_ENDIAN).putInt(insn)
            }
            return arr
        }
    }
}
