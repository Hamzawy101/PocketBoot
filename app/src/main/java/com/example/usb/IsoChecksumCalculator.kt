package com.example.usb

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.security.MessageDigest
import java.util.Locale

data class ImageChecksums(
    val md5: String,
    val sha1: String,
    val sha256: String,
    val sha512: String,
    val bytesHashed: Long,
    val durationMs: Long
)

object IsoChecksumCalculator {

    suspend fun computeAll(
        context: Context,
        uri: Uri,
        totalBytesHint: Long,
        onProgress: (Float) -> Unit
    ): Result<ImageChecksums> = withContext(Dispatchers.IO) {
        runCatching {
            val t0 = System.currentTimeMillis()
            val md5 = MessageDigest.getInstance("MD5")
            val sha1 = MessageDigest.getInstance("SHA-1")
            val sha256 = MessageDigest.getInstance("SHA-256")
            val sha512 = MessageDigest.getInstance("SHA-512")

            val buf = ByteArray(256 * 1024)
            var hashed = 0L
            var lastEmit = 0L

            context.contentResolver.openInputStream(uri)?.use { stream ->
                while (isActive) {
                    val n = stream.read(buf)
                    if (n < 0) break
                    if (n > 0) {
                        md5.update(buf, 0, n)
                        sha1.update(buf, 0, n)
                        sha256.update(buf, 0, n)
                        sha512.update(buf, 0, n)
                        hashed += n
                        val now = System.currentTimeMillis()
                        if (now - lastEmit >= 120L && totalBytesHint > 0L) {
                            lastEmit = now
                            onProgress((hashed.toFloat() / totalBytesHint.toFloat()).coerceIn(0f, 1f))
                        }
                    }
                }
            } ?: error("Unable to open selected image for checksum calculation.")

            onProgress(1f)
            ImageChecksums(
                md5 = md5.digest().toHexLower(),
                sha1 = sha1.digest().toHexLower(),
                sha256 = sha256.digest().toHexLower(),
                sha512 = sha512.digest().toHexLower(),
                bytesHashed = hashed,
                durationMs = (System.currentTimeMillis() - t0).coerceAtLeast(1L)
            )
        }
    }

    fun computeBytesSha256(data: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(data).toHexLower()

    private fun ByteArray.toHexLower(): String {
        val sb = StringBuilder(size * 2)
        for (b in this) {
            sb.append(String.format(Locale.US, "%02x", b.toInt() and 0xFF))
        }
        return sb.toString()
    }
}
