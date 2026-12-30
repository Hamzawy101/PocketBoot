package com.example.usb

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.OutputStream
import java.util.concurrent.TimeUnit

data class DownloadableIsoEntry(
    val id: String,
    val title: String,
    val subtitle: String,
    val fileName: String,
    val url: String,
    val approxSizeLabel: String,
    val architecture: String,
    val checksumUrl: String? = null,
    val expectedSha256: String? = null,
    val approxSizeBytes: Long = 0L
)

data class IsoDownloadProgress(
    val entryId: String,
    val fileName: String,
    val bytesDownloaded: Long,
    val totalBytes: Long,
    val speedMbps: Double
) {
    val fraction: Float
        get() = if (totalBytes > 0L) (bytesDownloaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
}

object ChecksumManifestParser {
    private val hex64Regex = Regex("\\b([a-fA-F0-9]{64})\\b")
    private val gnuLineRegex = Regex("^([a-fA-F0-9]{64})\\s+[ *]?(?:\\./)?(.+)$")
    private val bsdLineRegex = Regex("^SHA256\\s*\\((?:\\./)?([^)]+)\\)\\s*=\\s*([a-fA-F0-9]{64})$", RegexOption.IGNORE_CASE)

    fun extractSha256ForFile(manifestText: String, targetFileName: String): String? {
        val cleanTarget = targetFileName.substringAfterLast('/').trim().lowercase()
        val lines = manifestText.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .toList()

        // 1. Exact GNU sha256sum match: "<hash>  filename" or "<hash> *filename"
        for (line in lines) {
            gnuLineRegex.matchEntire(line)?.let { match ->
                val hash = match.groupValues[1].lowercase()
                val file = match.groupValues[2].substringAfterLast('/').trim().lowercase()
                if (file == cleanTarget) return hash
            }
            bsdLineRegex.matchEntire(line)?.let { match ->
                val file = match.groupValues[1].substringAfterLast('/').trim().lowercase()
                val hash = match.groupValues[2].lowercase()
                if (file == cleanTarget) return hash
            }
        }

        // 2. Partial suffix match if mirror path prefixes file
        for (line in lines) {
            gnuLineRegex.matchEntire(line)?.let { match ->
                val hash = match.groupValues[1].lowercase()
                val file = match.groupValues[2].trim().lowercase()
                if (file.endsWith(cleanTarget)) return hash
            }
        }

        // 3. Single-file .sha256 fallback (if manifest contains exactly 1 hash token)
        val allHashes = hex64Regex.findAll(manifestText).map { it.groupValues[1].lowercase() }.distinct().toList()
        if (allHashes.size == 1) {
            return allHashes.first()
        }

        return null
    }
}

/**
 * Official open-source OS & Rescue ISO catalog backed by LinuxDistroCatalog and OkHttp streaming.
 */
object IsoCatalogDownloader {

    val officialCatalog: List<DownloadableIsoEntry>
        get() = LinuxDistroCatalog.entries.map { it.toDownloadableEntry() }

    private val client = OkHttpClient.Builder()
        .followRedirects(true)
        .followSslRedirects(true)
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    @Volatile
    private var cancelFlag = false

    fun requestCancel() {
        cancelFlag = true
    }

    suspend fun downloadToUri(
        context: Context,
        entry: DownloadableIsoEntry,
        destUri: Uri,
        onProgress: (IsoDownloadProgress) -> Unit
    ): Result<Long> = withContext(Dispatchers.IO) {
        cancelFlag = false
        runCatching {
            val req = Request.Builder()
                .url(entry.url)
                .header("User-Agent", "PocketBoot-Android/1.0")
                .build()

            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    error("Server returned HTTP ${resp.code} ${resp.message}")
                }
                val body = resp.body ?: error("Empty HTTP response body")
                val totalLen = body.contentLength()
                val startMs = System.currentTimeMillis()
                var downloaded = 0L
                var lastEmit = 0L

                val outStream: OutputStream = context.contentResolver.openOutputStream(destUri, "wt")
                    ?: error("Cannot open destination output stream.")

                outStream.use { out ->
                    body.byteStream().use { input ->
                        val buf = ByteArray(128 * 1024)
                        while (isActive && !cancelFlag) {
                            val n = input.read(buf)
                            if (n < 0) break
                            if (n > 0) {
                                out.write(buf, 0, n)
                                downloaded += n
                                val now = System.currentTimeMillis()
                                if (now - lastEmit >= 180L) {
                                    lastEmit = now
                                    val elapsedSec = ((now - startMs) / 1000.0).coerceAtLeast(0.1)
                                    val mbps = (downloaded / (1024.0 * 1024.0)) / elapsedSec
                                    onProgress(
                                        IsoDownloadProgress(
                                            entryId = entry.id,
                                            fileName = entry.fileName,
                                            bytesDownloaded = downloaded,
                                            totalBytes = totalLen,
                                            speedMbps = mbps
                                        )
                                    )
                                }
                            }
                        }
                    }
                    out.flush()
                }
                if (cancelFlag) error("Download cancelled by user.")
                downloaded
            }
        }
    }
}
