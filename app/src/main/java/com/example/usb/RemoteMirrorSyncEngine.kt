package com.example.usb

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import org.w3c.dom.Element
import java.io.ByteArrayInputStream
import java.io.File
import java.util.Locale
import java.util.concurrent.TimeUnit
import javax.xml.parsers.DocumentBuilderFactory

data class MirrorSyncState(
    val isSyncing: Boolean = false,
    val lastSyncedAtMs: Long? = null,
    val syncedReposCount: Int = 0,
    val totalReposCount: Int = RemoteMirrorSyncEngine.REPO_COUNT,
    val discoveredEntriesCount: Int = 0,
    val failedRepos: List<String> = emptyList(),
    val statusSummary: String? = null
)

data class RepoSyncOutcome(
    val discoveredEntries: List<DistroCatalogEntry>,
    val syncedReposCount: Int,
    val failedRepos: List<String>,
    val syncedAtMs: Long
)

private data class SourceForgeRepoSpec(
    val slug: String,
    val repoName: String,
    val familyId: String,
    val familyDisplayName: String,
    val platform: OsPlatform,
    val categories: Set<DistroCategory>,
    val defaultDesktop: DesktopEnvironmentChoice,
    val homepageUrl: String,
    val supportsPersistence: Boolean,
    val isLowRamRescue: Boolean,
    val maxItems: Int = 10
)

/**
 * Queries maintained Linux and Android upstream release feeds in parallel (Canonical SimpleStreams,
 * Fedora releases.json, Alpine CDN YAML manifests, and SourceForge project RSS feeds), normalizes
 * discovered .iso builds into [DistroCatalogEntry], and caches results locally for offline use.
 */
object RemoteMirrorSyncEngine {

    private const val CACHE_FILE_NAME = "os_hunter_mirror_cache.json"

    private const val UBUNTU_STREAMS_URL =
        "https://releases.ubuntu.com/streams/v1/com.ubuntu.releases:ubuntu.json"
    private const val FEDORA_RELEASES_URL =
        "https://fedoraproject.org/releases.json"
    private const val ALPINE_X86_64_YAML_URL =
        "https://dl-cdn.alpinelinux.org/alpine/latest-stable/releases/x86_64/latest-releases.yaml"
    private const val ALPINE_X86_YAML_URL =
        "https://dl-cdn.alpinelinux.org/alpine/latest-stable/releases/x86/latest-releases.yaml"
    private const val ALPINE_AARCH64_YAML_URL =
        "https://dl-cdn.alpinelinux.org/alpine/latest-stable/releases/aarch64/latest-releases.yaml"

    private val sourceForgeSpecs = listOf(
        SourceForgeRepoSpec(
            slug = "blissos-x86",
            repoName = "SourceForge BlissOS",
            familyId = "bliss_os",
            familyDisplayName = "Bliss OS",
            platform = OsPlatform.ANDROID,
            categories = setOf(DistroCategory.ANDROID_DESKTOP, DistroCategory.BEGINNER),
            defaultDesktop = DesktopEnvironmentChoice.ANDROID_DESKTOP,
            homepageUrl = "https://blissos.org",
            supportsPersistence = true,
            isLowRamRescue = false,
            maxItems = 10
        ),
        SourceForgeRepoSpec(
            slug = "android-x86",
            repoName = "SourceForge Android-x86",
            familyId = "android_x86",
            familyDisplayName = "Android-x86",
            platform = OsPlatform.ANDROID,
            categories = setOf(DistroCategory.ANDROID_DESKTOP, DistroCategory.LIGHTWEIGHT),
            defaultDesktop = DesktopEnvironmentChoice.ANDROID_STOCK,
            homepageUrl = "https://www.android-x86.org",
            supportsPersistence = true,
            isLowRamRescue = false,
            maxItems = 10
        ),
        SourceForgeRepoSpec(
            slug = "primeos",
            repoName = "SourceForge PrimeOS",
            familyId = "prime_os",
            familyDisplayName = "PrimeOS",
            platform = OsPlatform.ANDROID,
            categories = setOf(DistroCategory.ANDROID_DESKTOP, DistroCategory.LIGHTWEIGHT),
            defaultDesktop = DesktopEnvironmentChoice.ANDROID_DESKTOP,
            homepageUrl = "https://www.primeos.in",
            supportsPersistence = true,
            isLowRamRescue = false,
            maxItems = 8
        ),
        SourceForgeRepoSpec(
            slug = "lineageos-tv-x86",
            repoName = "SourceForge LineageOS-TV",
            familyId = "lineageos_android",
            familyDisplayName = "LineageOS TV x86",
            platform = OsPlatform.ANDROID,
            categories = setOf(DistroCategory.ANDROID_TV, DistroCategory.LIGHTWEIGHT),
            defaultDesktop = DesktopEnvironmentChoice.ANDROID_TV,
            homepageUrl = "https://sourceforge.net/projects/lineageos-tv-x86",
            supportsPersistence = true,
            isLowRamRescue = false,
            maxItems = 6
        ),
        SourceForgeRepoSpec(
            slug = "mx-linux",
            repoName = "SourceForge MX Linux",
            familyId = "mx_linux",
            familyDisplayName = "MX Linux",
            platform = OsPlatform.LINUX,
            categories = setOf(DistroCategory.BEGINNER, DistroCategory.LIGHTWEIGHT),
            defaultDesktop = DesktopEnvironmentChoice.XFCE,
            homepageUrl = "https://mxlinux.org",
            supportsPersistence = true,
            isLowRamRescue = true,
            maxItems = 6
        ),
        SourceForgeRepoSpec(
            slug = "antix-linux",
            repoName = "SourceForge antiX",
            familyId = "antix",
            familyDisplayName = "antiX Linux",
            platform = OsPlatform.LINUX,
            categories = setOf(DistroCategory.LIGHTWEIGHT, DistroCategory.RESCUE),
            defaultDesktop = DesktopEnvironmentChoice.WINDOW_MANAGER,
            homepageUrl = "https://antixlinux.com",
            supportsPersistence = true,
            isLowRamRescue = true,
            maxItems = 6
        ),
        SourceForgeRepoSpec(
            slug = "gparted",
            repoName = "SourceForge GParted",
            familyId = "gparted",
            familyDisplayName = "GParted Live",
            platform = OsPlatform.LINUX,
            categories = setOf(DistroCategory.RESCUE, DistroCategory.LIGHTWEIGHT),
            defaultDesktop = DesktopEnvironmentChoice.WINDOW_MANAGER,
            homepageUrl = "https://gparted.org/liveusb.php",
            supportsPersistence = false,
            isLowRamRescue = true,
            maxItems = 4
        )
    )

    val REPO_COUNT: Int = 5 + sourceForgeSpecs.size

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .followRedirects(true)
            .followSslRedirects(true)
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .build()
    }

    suspend fun syncAllMirrors(cacheDir: File? = null): RepoSyncOutcome = withContext(Dispatchers.IO) {
        val failedRepos = mutableListOf<String>()
        var successRepos = 0
        val discovered = mutableListOf<DistroCatalogEntry>()

        val repoResults: List<Pair<String, Result<List<DistroCatalogEntry>>>> = coroutineScope {
            val tasks = buildList {
                add(async {
                    "Ubuntu Releases" to fetchText(UBUNTU_STREAMS_URL).map { parseUbuntuStreamsJson(it) }
                })
                add(async {
                    "Fedora Project" to fetchText(FEDORA_RELEASES_URL).map { parseFedoraReleasesJson(it) }
                })
                add(async {
                    "Alpine CDN (x86_64)" to fetchText(ALPINE_X86_64_YAML_URL).map {
                        parseAlpineReleasesYaml(
                            yamlText = it,
                            arch = CpuArchitecture.X86_64,
                            baseDirectoryUrl = "https://dl-cdn.alpinelinux.org/alpine/latest-stable/releases/x86_64"
                        )
                    }
                })
                add(async {
                    "Alpine CDN (32-bit x86)" to fetchText(ALPINE_X86_YAML_URL).map {
                        parseAlpineReleasesYaml(
                            yamlText = it,
                            arch = CpuArchitecture.I386,
                            baseDirectoryUrl = "https://dl-cdn.alpinelinux.org/alpine/latest-stable/releases/x86"
                        )
                    }
                })
                add(async {
                    "Alpine CDN (ARM64)" to fetchText(ALPINE_AARCH64_YAML_URL).map {
                        parseAlpineReleasesYaml(
                            yamlText = it,
                            arch = CpuArchitecture.AARCH64,
                            baseDirectoryUrl = "https://dl-cdn.alpinelinux.org/alpine/latest-stable/releases/aarch64"
                        )
                    }
                })
                sourceForgeSpecs.forEach { spec ->
                    add(async {
                        spec.repoName to fetchText("https://sourceforge.net/projects/${spec.slug}/rss?limit=25")
                            .map { parseSourceForgeRss(it, spec) }
                    })
                }
            }
            tasks.awaitAll()
        }

        repoResults.forEach { (repoLabel, result) ->
            result.onSuccess { list ->
                successRepos++
                discovered.addAll(list)
            }.onFailure {
                failedRepos.add(repoLabel)
            }
        }

        val deduped = discovered
            .distinctBy { it.fileName.lowercase(Locale.US) }
            .filter { it.url.startsWith("https://") && it.fileName.endsWith(".iso", ignoreCase = true) }

        val now = System.currentTimeMillis()
        val outcome = RepoSyncOutcome(
            discoveredEntries = deduped,
            syncedReposCount = successRepos,
            failedRepos = failedRepos,
            syncedAtMs = now
        )

        if (cacheDir != null && deduped.isNotEmpty()) {
            runCatching { saveCache(cacheDir, outcome) }
        }
        outcome
    }

    fun loadCachedOutcome(cacheDir: File?): RepoSyncOutcome? {
        if (cacheDir == null) return null
        val file = File(cacheDir, CACHE_FILE_NAME)
        if (!file.exists()) return null
        return runCatching {
            val root = JSONObject(file.readText(Charsets.UTF_8))
            val syncedAtMs = root.optLong("syncedAtMs", 0L)
            val syncedRepos = root.optInt("syncedReposCount", 0)
            val failedArr = root.optJSONArray("failedRepos") ?: JSONArray()
            val failed = buildList {
                for (i in 0 until failedArr.length()) {
                    failedArr.optString(i).takeIf { it.isNotBlank() }?.let { add(it) }
                }
            }
            val arr = root.optJSONArray("entries") ?: JSONArray()
            val entries = buildList {
                for (i in 0 until arr.length()) {
                    arr.optJSONObject(i)?.let { obj ->
                        entryFromJson(obj)?.let { add(it) }
                    }
                }
            }
            RepoSyncOutcome(
                discoveredEntries = entries,
                syncedReposCount = syncedRepos,
                failedRepos = failed,
                syncedAtMs = syncedAtMs
            )
        }.getOrNull()
    }

    private fun saveCache(cacheDir: File, outcome: RepoSyncOutcome) {
        if (!cacheDir.exists()) cacheDir.mkdirs()
        val root = JSONObject().apply {
            put("syncedAtMs", outcome.syncedAtMs)
            put("syncedReposCount", outcome.syncedReposCount)
            put("failedRepos", JSONArray(outcome.failedRepos))
            val arr = JSONArray()
            outcome.discoveredEntries.forEach { entry ->
                arr.put(entryToJson(entry))
            }
            put("entries", arr)
        }
        File(cacheDir, CACHE_FILE_NAME).writeText(root.toString(), Charsets.UTF_8)
    }

    private fun entryToJson(e: DistroCatalogEntry): JSONObject = JSONObject().apply {
        put("id", e.id)
        put("name", e.name)
        put("edition", e.edition)
        put("version", e.version)
        put("fileName", e.fileName)
        put("url", e.url)
        put("checksumUrl", e.checksumUrl ?: "")
        put("expectedSha256", e.expectedSha256 ?: "")
        put("approxSizeBytes", e.approxSizeBytes)
        put("approxSizeLabel", e.approxSizeLabel)
        put("architecture", e.architecture.name)
        put("minRamMb", e.minRamMb)
        put("recommendedRamMb", e.recommendedRamMb)
        put("categories", JSONArray(e.categories.map { it.name }))
        put("desktop", e.desktop.name)
        put("firmwareSupport", JSONArray(e.firmwareSupport.map { it.name }))
        put("supportsPersistence", e.supportsPersistence)
        put("isLowRamRescue", e.isLowRamRescue)
        put("summary", e.summary)
        put("homepageUrl", e.homepageUrl)
        put("platform", e.platform.name)
        put("familyId", e.familyId)
        put("familyDisplayName", e.familyDisplayName)
        put("repoName", e.repoName)
        put("androidVersionLabel", e.androidVersionLabel ?: "")
        put("androidApiRank", e.androidApiRank)
    }

    private fun entryFromJson(o: JSONObject): DistroCatalogEntry? {
        val url = o.optString("url")
        val fileName = o.optString("fileName")
        if (!url.startsWith("https://") || !fileName.endsWith(".iso", ignoreCase = true)) return null
        val arch = runCatching { CpuArchitecture.valueOf(o.optString("architecture")) }
            .getOrDefault(CpuArchitecture.X86_64)
        val desktop = runCatching { DesktopEnvironmentChoice.valueOf(o.optString("desktop")) }
            .getOrDefault(DesktopEnvironmentChoice.ANY)
        val platform = runCatching { OsPlatform.valueOf(o.optString("platform")) }
            .getOrDefault(OsPlatform.LINUX)

        val catsArr = o.optJSONArray("categories") ?: JSONArray()
        val cats = buildSet {
            for (i in 0 until catsArr.length()) {
                runCatching { DistroCategory.valueOf(catsArr.optString(i)) }.getOrNull()?.let { add(it) }
            }
        }.ifEmpty { setOf(DistroCategory.BEGINNER) }

        val fwArr = o.optJSONArray("firmwareSupport") ?: JSONArray()
        val fws = buildSet {
            for (i in 0 until fwArr.length()) {
                runCatching { BootFirmwareSupport.valueOf(fwArr.optString(i)) }.getOrNull()?.let { add(it) }
            }
        }.ifEmpty { setOf(BootFirmwareSupport.LEGACY_BIOS, BootFirmwareSupport.UEFI_64) }

        return DistroCatalogEntry(
            id = o.optString("id"),
            name = o.optString("name"),
            edition = o.optString("edition"),
            version = o.optString("version"),
            fileName = fileName,
            url = url,
            checksumUrl = o.optString("checksumUrl").takeIf { it.isNotBlank() },
            expectedSha256 = o.optString("expectedSha256").takeIf { it.length == 64 },
            approxSizeBytes = o.optLong("approxSizeBytes", 1_000_000_000L),
            approxSizeLabel = o.optString("approxSizeLabel", "~1.0 GB"),
            architecture = arch,
            minRamMb = o.optInt("minRamMb", 1024),
            recommendedRamMb = o.optInt("recommendedRamMb", 2048),
            categories = cats,
            desktop = desktop,
            firmwareSupport = fws,
            supportsPersistence = o.optBoolean("supportsPersistence", false),
            isLowRamRescue = o.optBoolean("isLowRamRescue", false),
            summary = o.optString("summary"),
            homepageUrl = o.optString("homepageUrl"),
            platform = platform,
            familyId = o.optString("familyId"),
            familyDisplayName = o.optString("familyDisplayName"),
            repoName = o.optString("repoName", "Upstream Mirror"),
            androidVersionLabel = o.optString("androidVersionLabel").takeIf { it.isNotBlank() },
            androidApiRank = o.optInt("androidApiRank", 0),
            isMirrorDiscovered = true
        )
    }

    private fun fetchText(url: String): Result<String> = runCatching {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "PocketBoot-OSHunter/1.0")
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                error("HTTP ${resp.code} from $url")
            }
            resp.body?.string() ?: error("Empty response from $url")
        }
    }

    // --- Pure Testable Parsers ---

    fun parseUbuntuStreamsJson(jsonText: String): List<DistroCatalogEntry> {
        val root = JSONObject(jsonText)
        val products = root.optJSONObject("products") ?: return emptyList()
        val results = mutableListOf<DistroCatalogEntry>()
        val keys = products.keys()
        while (keys.hasNext()) {
            val productKey = keys.next()
            if (!productKey.contains(":desktop:") && !productKey.contains(":server:") && !productKey.contains(":live-server:")) {
                continue
            }
            val prodObj = products.optJSONObject(productKey) ?: continue
            val archStr = prodObj.optString("arch", "amd64")
            val arch = when (archStr) {
                "amd64" -> CpuArchitecture.X86_64
                "arm64" -> CpuArchitecture.AARCH64
                else -> continue
            }
            val isServer = productKey.contains("server")
            val releaseTitle = prodObj.optString("release_title", prodObj.optString("version", "")).ifBlank { "Ubuntu" }
            val versionCode = prodObj.optString("version", releaseTitle)
            val versionsObj = prodObj.optJSONObject("versions") ?: continue
            val latestVerKey = versionsObj.keys().asSequence().maxOrNull() ?: continue
            val verObj = versionsObj.optJSONObject(latestVerKey) ?: continue
            val itemsObj = verObj.optJSONObject("items") ?: continue
            val isoObj = itemsObj.optJSONObject("iso") ?: continue
            val path = isoObj.optString("path").trimStart('/')
            if (!path.endsWith(".iso", ignoreCase = true)) continue

            val fileName = path.substringAfterLast('/')
            val sizeBytes = isoObj.optLong("size", 2_500_000_000L)
            val sha256 = isoObj.optString("sha256").takeIf { it.length == 64 }
            val url = "https://releases.ubuntu.com/$path"
            val checksumUrl = "${url.substringBeforeLast('/')}/SHA256SUMS"
            val isLts = releaseTitle.contains("LTS", ignoreCase = true)

            results.add(
                DistroCatalogEntry(
                    id = "ubuntu_sync_${productKey.replace(':', '_')}_${versionCode.replace('.', '_')}",
                    name = "Ubuntu",
                    edition = buildString {
                        append(if (isServer) "Live Server" else "Desktop")
                        if (isLts) append(" LTS")
                        if (arch == CpuArchitecture.AARCH64) append(" ARM64")
                    },
                    version = versionCode,
                    fileName = fileName,
                    url = url,
                    checksumUrl = checksumUrl,
                    expectedSha256 = sha256,
                    approxSizeBytes = sizeBytes,
                    approxSizeLabel = formatApproxSize(sizeBytes),
                    architecture = arch,
                    minRamMb = if (isServer) 1024 else 4096,
                    recommendedRamMb = if (isServer) 2048 else 8192,
                    categories = if (isServer) setOf(DistroCategory.SERVER_NETBOOT) else setOf(DistroCategory.BEGINNER),
                    desktop = if (isServer) DesktopEnvironmentChoice.MINIMAL_CLI else DesktopEnvironmentChoice.GNOME,
                    firmwareSupport = if (arch == CpuArchitecture.AARCH64) {
                        setOf(BootFirmwareSupport.UEFI_64)
                    } else {
                        setOf(BootFirmwareSupport.LEGACY_BIOS, BootFirmwareSupport.UEFI_64)
                    },
                    supportsPersistence = !isServer,
                    isLowRamRescue = false,
                    summary = "Synced from Canonical SimpleStreams ($releaseTitle). Includes verified SHA-256 manifest.",
                    homepageUrl = "https://ubuntu.com/download",
                    platform = OsPlatform.LINUX,
                    familyId = "ubuntu",
                    familyDisplayName = "Ubuntu",
                    repoName = "Canonical Releases",
                    isMirrorDiscovered = true
                )
            )
        }
        return results.sortedByDescending { it.version }.take(8)
    }

    fun parseFedoraReleasesJson(jsonText: String): List<DistroCatalogEntry> {
        val arr = JSONArray(jsonText)
        val allowedVariants = setOf("Workstation", "KDE", "Xfce", "Server", "Silverblue")
        val collected = mutableListOf<DistroCatalogEntry>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val link = obj.optString("link")
            if (!link.startsWith("https://") || !link.endsWith(".iso", ignoreCase = true)) continue
            val variant = obj.optString("variant")
            if (variant !in allowedVariants) continue
            val subvariant = obj.optString("subvariant", variant)
            val archStr = obj.optString("arch")
            val arch = when (archStr) {
                "x86_64" -> CpuArchitecture.X86_64
                "aarch64" -> CpuArchitecture.AARCH64
                else -> continue
            }
            val version = obj.optString("version")
            val size = obj.optString("size").toLongOrNull() ?: obj.optLong("size", 2_200_000_000L)
            val sha256 = obj.optString("sha256").takeIf { it.length == 64 }
            val fileName = link.substringAfterLast('/')
            val desktop = when {
                variant.equals("KDE", ignoreCase = true) || subvariant.contains("KDE", ignoreCase = true) ->
                    DesktopEnvironmentChoice.KDE_PLASMA
                variant.equals("Xfce", ignoreCase = true) || subvariant.contains("Xfce", ignoreCase = true) ->
                    DesktopEnvironmentChoice.XFCE
                variant.equals("Server", ignoreCase = true) -> DesktopEnvironmentChoice.MINIMAL_CLI
                else -> DesktopEnvironmentChoice.GNOME
            }
            val categories = when (variant) {
                "Server" -> setOf(DistroCategory.SERVER_NETBOOT)
                "Xfce" -> setOf(DistroCategory.LIGHTWEIGHT, DistroCategory.POWER_ROLLING)
                else -> setOf(DistroCategory.BEGINNER, DistroCategory.POWER_ROLLING)
            }

            collected.add(
                DistroCatalogEntry(
                    id = "fedora_sync_${version}_${variant.lowercase(Locale.US)}_${archStr}",
                    name = "Fedora",
                    edition = if (arch == CpuArchitecture.AARCH64) "$variant ARM64" else variant,
                    version = version,
                    fileName = fileName,
                    url = link,
                    checksumUrl = null,
                    expectedSha256 = sha256,
                    approxSizeBytes = if (size > 0L) size else 2_200_000_000L,
                    approxSizeLabel = formatApproxSize(if (size > 0L) size else 2_200_000_000L),
                    architecture = arch,
                    minRamMb = when (variant) {
                        "Xfce", "Server" -> 1024
                        else -> 2048
                    },
                    recommendedRamMb = when (variant) {
                        "Xfce", "Server" -> 2048
                        else -> 4096
                    },
                    categories = categories,
                    desktop = desktop,
                    firmwareSupport = if (arch == CpuArchitecture.AARCH64) {
                        setOf(BootFirmwareSupport.UEFI_64)
                    } else {
                        setOf(BootFirmwareSupport.LEGACY_BIOS, BootFirmwareSupport.UEFI_64)
                    },
                    supportsPersistence = variant != "Server" && variant != "Silverblue",
                    isLowRamRescue = false,
                    summary = "Synced from Fedora Project JSON feed ($variant $version for $archStr).",
                    homepageUrl = "https://fedoraproject.org",
                    platform = OsPlatform.LINUX,
                    familyId = "fedora",
                    familyDisplayName = "Fedora Linux",
                    repoName = "Fedora Project",
                    isMirrorDiscovered = true
                )
            )
        }
        return collected
            .sortedWith(compareByDescending<DistroCatalogEntry> { it.version.toIntOrNull() ?: 0 }.thenBy { it.edition })
            .distinctBy { "${it.edition}_${it.architecture}" }
            .take(8)
    }

    fun parseAlpineReleasesYaml(
        yamlText: String,
        arch: CpuArchitecture,
        baseDirectoryUrl: String
    ): List<DistroCatalogEntry> {
        val entries = mutableListOf<DistroCatalogEntry>()
        val cleanBase = baseDirectoryUrl.trimEnd('/')
        var flavor = ""
        var version = ""
        var isoFile = ""
        var size = 0L
        var sha256 = ""

        fun flushBlock() {
            if (isoFile.endsWith(".iso", ignoreCase = true) &&
                flavor in setOf("alpine-standard", "alpine-extended", "alpine-virt")
            ) {
                val url = "$cleanBase/$isoFile"
                val niceFlavor = when (flavor) {
                    "alpine-standard" -> "Standard"
                    "alpine-extended" -> "Extended"
                    "alpine-virt" -> "Virtual / Rescue"
                    else -> flavor
                }
                val editionLabel = "$niceFlavor (${arch.shortLabel})"
                entries.add(
                    DistroCatalogEntry(
                        id = "alpine_sync_${flavor}_${arch.name.lowercase(Locale.US)}",
                        name = "Alpine Linux",
                        edition = editionLabel,
                        version = version.ifBlank { "Latest" },
                        fileName = isoFile,
                        url = url,
                        checksumUrl = "$url.sha256",
                        expectedSha256 = sha256.takeIf { it.length == 64 },
                        approxSizeBytes = if (size > 0L) size else 220_000_000L,
                        approxSizeLabel = formatApproxSize(if (size > 0L) size else 220_000_000L),
                        architecture = arch,
                        minRamMb = if (flavor == "alpine-virt") 256 else 512,
                        recommendedRamMb = 1024,
                        categories = if (flavor == "alpine-virt") {
                            setOf(DistroCategory.RESCUE, DistroCategory.SERVER_NETBOOT, DistroCategory.LIGHTWEIGHT)
                        } else {
                            setOf(DistroCategory.LIGHTWEIGHT, DistroCategory.SERVER_NETBOOT)
                        },
                        desktop = DesktopEnvironmentChoice.MINIMAL_CLI,
                        firmwareSupport = when (arch) {
                            CpuArchitecture.I386 -> setOf(BootFirmwareSupport.LEGACY_BIOS)
                            CpuArchitecture.AARCH64 -> setOf(BootFirmwareSupport.UEFI_64)
                            else -> setOf(BootFirmwareSupport.LEGACY_BIOS, BootFirmwareSupport.UEFI_64)
                        },
                        supportsPersistence = true,
                        isLowRamRescue = true,
                        summary = "Synced from Alpine CDN YAML ($flavor $version). Ultra-compact musl + BusyBox live/install ISO.",
                        homepageUrl = "https://alpinelinux.org/downloads/",
                        platform = OsPlatform.LINUX,
                        familyId = "alpine",
                        familyDisplayName = "Alpine Linux",
                        repoName = "Alpine CDN",
                        isMirrorDiscovered = true
                    )
                )
            }
            flavor = ""
            version = ""
            isoFile = ""
            size = 0L
            sha256 = ""
        }

        yamlText.lineSequence().forEach { rawLine ->
            val line = rawLine.trim()
            if (line.startsWith("- branch:") || line.startsWith("- arch:")) {
                flushBlock()
            }
            val cleaned = line.removePrefix("- ").trim()
            when {
                cleaned.startsWith("flavor:") -> flavor = cleaned.substringAfter(':').trim().trim('"', '\'')
                cleaned.startsWith("version:") -> version = cleaned.substringAfter(':').trim().trim('"', '\'')
                cleaned.startsWith("file:") -> isoFile = cleaned.substringAfter(':').trim().trim('"', '\'')
                cleaned.startsWith("size:") -> size = cleaned.substringAfter(':').trim().toLongOrNull() ?: 0L
                cleaned.startsWith("sha256:") -> sha256 = cleaned.substringAfter(':').trim().trim('"', '\'').lowercase(Locale.US)
            }
        }
        flushBlock()
        return entries
    }

    fun parseSourceForgeRss(xmlText: String, projectSlug: String): List<DistroCatalogEntry> {
        val spec = sourceForgeSpecs.firstOrNull { it.slug == projectSlug } ?: return emptyList()
        return parseSourceForgeRss(xmlText, spec)
    }

    private fun parseSourceForgeRss(xmlText: String, spec: SourceForgeRepoSpec): List<DistroCatalogEntry> {
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
            runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
            runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
        }
        val doc = factory.newDocumentBuilder().parse(ByteArrayInputStream(xmlText.toByteArray(Charsets.UTF_8)))
        val items = doc.getElementsByTagName("item")
        val results = mutableListOf<DistroCatalogEntry>()
        val seenFiles = HashSet<String>()

        for (i in 0 until items.length) {
            val el = items.item(i) as? Element ?: continue
            val titleText = el.getElementsByTagName("title").item(0)?.textContent?.trim().orEmpty()
            val linkText = el.getElementsByTagName("link").item(0)?.textContent?.trim().orEmpty()
            val mediaEls = el.getElementsByTagName("media:content")
            val mediaSize = if (mediaEls.length > 0) {
                (mediaEls.item(0) as? Element)?.getAttribute("filesize")?.toLongOrNull() ?: 0L
            } else 0L

            val fileName = titleText.substringAfterLast('/').trim()
            val lowerName = fileName.lowercase(Locale.US)
            if (!lowerName.endsWith(".iso")) continue
            if (lowerName.contains("debug") || lowerName.contains("test") || lowerName.contains("ota")) continue
            if (!seenFiles.add(lowerName)) continue
            if (!linkText.startsWith("https://")) continue

            val arch = inferArchitecture(titleText)
            val androidInfo = if (spec.platform == OsPlatform.ANDROID) {
                inferAndroidVersionInfo(spec.slug, titleText)
            } else {
                null
            }
            val version = inferVersion(titleText, androidInfo?.first)
            val edition = inferEditionLabel(spec, titleText, arch)
            val minRam = when {
                arch == CpuArchitecture.I386 && spec.platform == OsPlatform.LINUX -> 512
                arch == CpuArchitecture.I386 && spec.platform == OsPlatform.ANDROID -> 1024
                spec.platform == OsPlatform.ANDROID -> 2048
                else -> 1024
            }
            val recRam = if (spec.platform == OsPlatform.ANDROID) 4096 else 2048

            results.add(
                DistroCatalogEntry(
                    id = "sf_${spec.slug}_${lowerName.replace(Regex("[^a-z0-9]+"), "_").trim('_')}".take(64),
                    name = spec.familyDisplayName,
                    edition = edition,
                    version = version,
                    fileName = fileName,
                    url = linkText,
                    checksumUrl = null,
                    expectedSha256 = null,
                    approxSizeBytes = if (mediaSize > 0L) mediaSize else 1_600_000_000L,
                    approxSizeLabel = if (mediaSize > 0L) formatApproxSize(mediaSize) else "~1.6 GB",
                    architecture = arch,
                    minRamMb = minRam,
                    recommendedRamMb = recRam,
                    categories = spec.categories,
                    desktop = spec.defaultDesktop,
                    firmwareSupport = when (arch) {
                        CpuArchitecture.I386 -> setOf(BootFirmwareSupport.LEGACY_BIOS, BootFirmwareSupport.UEFI_IA32)
                        else -> setOf(BootFirmwareSupport.LEGACY_BIOS, BootFirmwareSupport.UEFI_64)
                    },
                    supportsPersistence = spec.supportsPersistence,
                    isLowRamRescue = spec.isLowRamRescue,
                    summary = "Discovered via ${spec.repoName} live RSS feed ($titleText).",
                    homepageUrl = spec.homepageUrl,
                    platform = spec.platform,
                    familyId = spec.familyId,
                    familyDisplayName = spec.familyDisplayName,
                    repoName = spec.repoName,
                    androidVersionLabel = androidInfo?.first,
                    androidApiRank = androidInfo?.second ?: 0,
                    isMirrorDiscovered = true
                )
            )
            if (results.size >= spec.maxItems) break
        }
        return results
    }

    private fun inferArchitecture(pathOrName: String): CpuArchitecture {
        val lower = pathOrName.lowercase(Locale.US)
        return when {
            lower.contains("aarch64") || lower.contains("arm64") -> CpuArchitecture.AARCH64
            lower.contains("x86_64") || lower.contains("x64") || lower.contains("amd64") -> CpuArchitecture.X86_64
            lower.contains("i386") || lower.contains("i686") || lower.contains("32bit") ||
                lower.contains("classic") || lower.contains("-x86-") || lower.contains("_x86.") ||
                lower.contains("x86.") -> CpuArchitecture.I386
            else -> CpuArchitecture.X86_64
        }
    }

    private fun inferAndroidVersionInfo(slug: String, pathOrName: String): Pair<String, Int>? {
        val lower = pathOrName.lowercase(Locale.US)
        return when (slug) {
            "blissos-x86" -> when {
                "bliss-v17" in lower || "android14" in lower -> "Android 14" to 140
                "bliss-v16" in lower || "blissos16" in lower -> "Android 13" to 130
                "bliss-v15" in lower || "blissos15" in lower -> "Android 12L" to 121
                "bliss-v14" in lower || "blissos14" in lower -> "Android 11" to 110
                "bliss-v12" in lower -> "Android 10" to 100
                "bliss-v11" in lower -> "Android 9.0" to 90
                else -> "Android x86" to 110
            }
            "android-x86" -> when {
                "9.0" in lower -> "Android 9.0" to 90
                "8.1" in lower -> "Android 8.1" to 81
                "7.1" in lower -> "Android 7.1" to 71
                "14" in lower -> "Android 14" to 140
                "13" in lower -> "Android 13" to 130
                else -> "Android-x86" to 90
            }
            "primeos" -> when {
                "2." in lower || "android-11" in lower || "primeos_2" in lower -> "Android 11" to 110
                "classic" in lower || "standard" in lower || "mainline" in lower || "0.6" in lower || "0.4" in lower ->
                    "Android 7.1" to 71
                else -> "Android 7.1+" to 71
            }
            "lineageos-tv-x86" -> when {
                "21." in lower -> "Android 14 TV" to 140
                "20." in lower -> "Android 13 TV" to 130
                "19." in lower -> "Android 12L TV" to 121
                else -> "Android TV" to 121
            }
            else -> null
        }
    }

    private fun inferVersion(pathOrName: String, androidLabel: String?): String {
        val verMatch = Regex("""v?(\d+\.\d+(?:\.\d+)?(?:-r\d+)?)""", RegexOption.IGNORE_CASE).find(pathOrName)
        if (verMatch != null) return verMatch.groupValues[1]
        return androidLabel ?: "Latest"
    }

    private fun inferEditionLabel(spec: SourceForgeRepoSpec, pathOrName: String, arch: CpuArchitecture): String {
        val lower = pathOrName.lowercase(Locale.US)
        val variantTag = when {
            "gapps" in lower -> "GApps"
            "foss" in lower -> "FOSS"
            "vanilla" in lower -> "Vanilla"
            "go" in lower -> "Go Edition"
            "classic" in lower -> "Classic"
            "mainline" in lower -> "Mainline"
            "standard" in lower -> "Standard"
            "ahs" in lower -> "AHS (New GPU)"
            "kde" in lower -> "KDE Plasma"
            "fluxbox" in lower -> "Fluxbox"
            "xfce" in lower -> "Xfce"
            "full" in lower -> "Full"
            "base" in lower -> "Base"
            "core" in lower -> "Core"
            else -> if (spec.platform == OsPlatform.ANDROID) "Live ISO" else "Standard"
        }
        return "$variantTag • ${arch.shortLabel}"
    }

    private fun formatApproxSize(bytes: Long): String {
        val gb = bytes / (1024.0 * 1024.0 * 1024.0)
        return if (gb >= 1.0) {
            String.format(Locale.US, "~%.1f GB", gb)
        } else {
            val mb = (bytes / (1024.0 * 1024.0)).toInt().coerceAtLeast(1)
            "~$mb MB"
        }
    }
}
