package com.example.boot

import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import java.io.File
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.util.Locale

data class FolderIsoItem(
    val documentUriString: String,
    val displayName: String,
    val sizeBytes: Long,
    val resolvedLocalPath: String?,
    val osCategory: String,
    val supportsBios: Boolean,
    val supportsUefi: Boolean,
    val recommendedCdrom: Boolean
)

object IsoLibraryScanner {

    private val supportedExtensions = setOf("iso", "img", "raw", "bin")

    fun scanFolder(context: Context, treeUri: Uri): List<FolderIsoItem> {
        val resolver = context.contentResolver
        val treeDocId = DocumentsContract.getTreeDocumentId(treeUri)
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, treeDocId)

        val cols = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE
        )

        val results = mutableListOf<FolderIsoItem>()
        resolver.query(childrenUri, cols, null, null, null)?.use { cursor ->
            val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
            val sizeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)

            while (cursor.moveToNext()) {
                val docId = cursor.getString(idIdx) ?: continue
                val name = cursor.getString(nameIdx) ?: continue
                val mime = cursor.getString(mimeIdx) ?: ""
                if (mime == DocumentsContract.Document.MIME_TYPE_DIR) continue

                val ext = name.substringAfterLast('.', "").lowercase(Locale.US)
                if (ext !in supportedExtensions) continue

                val size = if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) cursor.getLong(sizeIdx) else 0L
                val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                val directPath = resolvePrimaryStoragePath(docId)
                val headerProbe = inspectQuickHeader(context, docUri, name)

                results.add(
                    FolderIsoItem(
                        documentUriString = docUri.toString(),
                        displayName = name,
                        sizeBytes = size,
                        resolvedLocalPath = directPath,
                        osCategory = headerProbe.osCategory,
                        supportsBios = headerProbe.supportsBios,
                        supportsUefi = headerProbe.supportsUefi,
                        recommendedCdrom = ext == "iso" && !headerProbe.isHybridMbr
                    )
                )
            }
        }

        return results.sortedBy { it.displayName.lowercase(Locale.US) }
    }

    fun getFolderDisplayName(treeUri: Uri): String {
        val docId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull()
        val tail = docId?.substringAfter(':', "")?.ifBlank { docId }
            ?: (treeUri.lastPathSegment ?: "ISO Folder")
        return "/$tail"
    }

    private data class QuickHeaderInfo(
        val osCategory: String,
        val supportsBios: Boolean,
        val supportsUefi: Boolean,
        val isHybridMbr: Boolean
    )

    private fun inspectQuickHeader(context: Context, docUri: Uri, fileName: String): QuickHeaderInfo {
        var hasMbr = false
        var hasGpt = false
        var hasIso = false
        var volumeId = ""

        runCatching {
            context.contentResolver.openFileDescriptor(docUri, "r")?.use { pfd ->
                FileInputStream(pfd.fileDescriptor).use { fis ->
                    val ch = fis.channel
                    val buf = ByteBuffer.allocate(36864)
                    while (buf.hasRemaining()) {
                        if (ch.read(buf) < 0) break
                    }
                    val arr = buf.array()
                    val readLen = buf.position()
                    if (readLen >= 512 &&
                        (arr[510].toInt() and 0xFF) == 0x55 &&
                        (arr[511].toInt() and 0xFF) == 0xAA
                    ) {
                        hasMbr = true
                    }
                    if (readLen >= 520 && String(arr, 512, 8, Charsets.US_ASCII) == "EFI PART") {
                        hasGpt = true
                    }
                    if (readLen >= 0x8050 &&
                        arr[0x8001] == 'C'.code.toByte() &&
                        arr[0x8002] == 'D'.code.toByte() &&
                        arr[0x8003] == '0'.code.toByte() &&
                        arr[0x8004] == '0'.code.toByte() &&
                        arr[0x8005] == '1'.code.toByte()
                    ) {
                        hasIso = true
                        volumeId = String(arr, 0x8028, 32, Charsets.US_ASCII).trim()
                    }
                }
            }
        }

        val combined = "$volumeId $fileName".uppercase(Locale.US)
        val osCategory = when {
            combined.contains("WIN11") || combined.contains("WIN10") ||
                combined.contains("WINDOWS") || combined.contains("CCCOMA") ||
                combined.contains("ESD-ISO") -> "Windows"
            combined.contains("UBUNTU") -> "Ubuntu"
            combined.contains("FEDORA") -> "Fedora"
            combined.contains("ARCH") -> "Arch Linux"
            combined.contains("DEBIAN") -> "Debian"
            combined.contains("KALI") -> "Kali Linux"
            combined.contains("MINT") -> "Linux Mint"
            combined.contains("PROXMOX") -> "Proxmox"
            combined.contains("RESCUE") || combined.contains("GPARTED") ||
                combined.contains("CLONEZILLA") || combined.contains("MEMTEST") -> "System Rescue"
            hasIso -> "Linux / Live ISO"
            else -> "Disk Image"
        }

        val ext = fileName.substringAfterLast('.', "").lowercase(Locale.US)
        return QuickHeaderInfo(
            osCategory = osCategory,
            supportsBios = hasMbr || hasIso,
            supportsUefi = hasGpt || hasIso || ext == "iso",
            isHybridMbr = hasMbr
        )
    }

    private fun resolvePrimaryStoragePath(docId: String): String? {
        val parts = docId.split(":", limit = 2)
        if (parts.size == 2 && parts[0].equals("primary", ignoreCase = true)) {
            @Suppress("DEPRECATION")
            val candidate = "${Environment.getExternalStorageDirectory().absolutePath}/${parts[1]}"
            if (File(candidate).exists()) return candidate
            return candidate
        }
        return null
    }
}
