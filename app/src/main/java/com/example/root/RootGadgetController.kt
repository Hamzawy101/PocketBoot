package com.example.root

import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.OpenableColumns
import com.example.logs.AppLogBuffer
import com.example.ui.StatusEvent
import com.example.ui.StatusNotificationFormatter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

internal interface ShellExecutor {
    fun exec(binary: String, args: List<String>, timeoutSec: Long): RootGadgetController.ShellResult
    fun execInteractive(
        binary: String,
        prefixArgs: List<String>,
        stdinScript: String,
        timeoutSec: Long
    ): RootGadgetController.ShellResult
    fun pathExists(path: String): Boolean = File(path).exists()
}

internal object SystemShellExecutor : ShellExecutor {
    override fun exec(binary: String, args: List<String>, timeoutSec: Long): RootGadgetController.ShellResult {
        return try {
            val proc = ProcessBuilder(listOf(binary) + args).start()
            runCatching { proc.outputStream.close() }

            var outText = ""
            var errText = ""
            val tOut = thread(start = true) {
                outText = runCatching { proc.inputStream.bufferedReader().readText() }.getOrDefault("")
            }
            val tErr = thread(start = true) {
                errText = runCatching { proc.errorStream.bufferedReader().readText() }.getOrDefault("")
            }

            val finished = proc.waitFor(timeoutSec, TimeUnit.SECONDS)
            if (!finished) {
                proc.destroyForcibly()
                tOut.join(500)
                tErr.join(500)
                return RootGadgetController.ShellResult(-1, outText.trim(), "Timed out after ${timeoutSec}s")
            }
            tOut.join(1000)
            tErr.join(1000)
            RootGadgetController.ShellResult(proc.exitValue(), outText.trim(), errText.trim())
        } catch (e: Exception) {
            RootGadgetController.ShellResult(-1, "", e.message ?: "exec failed")
        }
    }

    override fun execInteractive(
        binary: String,
        prefixArgs: List<String>,
        stdinScript: String,
        timeoutSec: Long
    ): RootGadgetController.ShellResult {
        return try {
            val proc = ProcessBuilder(listOf(binary) + prefixArgs).start()
            var outText = ""
            var errText = ""
            val tOut = thread(start = true) {
                outText = runCatching { proc.inputStream.bufferedReader().readText() }.getOrDefault("")
            }
            val tErr = thread(start = true) {
                errText = runCatching { proc.errorStream.bufferedReader().readText() }.getOrDefault("")
            }

            runCatching {
                proc.outputStream.bufferedWriter().use { w ->
                    w.write(stdinScript)
                    w.flush()
                }
            }

            val finished = proc.waitFor(timeoutSec, TimeUnit.SECONDS)
            if (!finished) {
                proc.destroyForcibly()
                tOut.join(500)
                tErr.join(500)
                return RootGadgetController.ShellResult(-1, outText.trim(), "Timed out waiting for su prompt after ${timeoutSec}s")
            }
            tOut.join(1000)
            tErr.join(1000)
            RootGadgetController.ShellResult(proc.exitValue(), outText.trim(), errText.trim())
        } catch (e: Exception) {
            RootGadgetController.ShellResult(-1, "", e.message ?: "exec failed")
        }
    }
}

internal data class GadgetPaths(
    val configFsBases: List<String> = listOf("/config/usb_gadget", "/sys/kernel/config/usb_gadget"),
    val udcClassDir: String = "/sys/class/udc",
    val legacyAndroidUsbDir: String = "/sys/class/android_usb/android0",
    val tmpStageDir: String = "/data/local/tmp/usbforge_boot",
    val setPropCmd: String = "setprop",
    val getPropCmd: String = "getprop",
    val dmesgCmd: String = "dmesg"
)

internal data class UsbSetupSnapshot(
    val sysUsbConfig: String,
    val persistUsbConfig: String,
    val previousGadgetPath: String?,
    val udcName: String?,
    val backend: GadgetBackend
) {
    fun effectiveRestoreConfig(): String {
        val sys = sysUsbConfig.trim()
        if (sys.isNotBlank() &&
            !sys.equals("none", ignoreCase = true) &&
            !sys.equals("Unknown", ignoreCase = true) &&
            !sys.contains("mass_storage", ignoreCase = true)
        ) {
            return sys
        }
        val persist = persistUsbConfig.trim()
        if (persist.isNotBlank() &&
            !persist.equals("none", ignoreCase = true) &&
            !persist.equals("Unknown", ignoreCase = true) &&
            !persist.contains("mass_storage", ignoreCase = true)
        ) {
            return persist
        }
        return "mtp,adb"
    }
}

internal data class SuInvocation(
    val label: String,
    val binary: String,
    val prefixArgs: List<String> = emptyList()
)

internal interface SuInvocationStore {
    fun load(): SuInvocation?
    fun save(invocation: SuInvocation)
    fun clear()
}

private class SharedPrefsSuInvocationStore(private val context: Context) : SuInvocationStore {
    private val prefsName = "usbforge_root_prefs"
    private val keyLabel = "last_su_label"
    private val keyBinary = "last_su_binary"
    private val keyPrefixArgs = "last_su_prefix_args"
    private val sep = "\u001F"

    override fun load(): SuInvocation? = runCatching {
        val prefs = context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
        val binary = prefs.getString(keyBinary, null)?.takeIf { it.isNotBlank() } ?: return@runCatching null
        val label = prefs.getString(keyLabel, null)?.takeIf { it.isNotBlank() } ?: binary
        val rawArgs = prefs.getString(keyPrefixArgs, "").orEmpty()
        val args = if (rawArgs.isEmpty()) emptyList() else rawArgs.split(sep).filter { it.isNotEmpty() }
        SuInvocation(label = label, binary = binary, prefixArgs = args)
    }.getOrNull()

    override fun save(invocation: SuInvocation) {
        runCatching {
            val prefs = context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
            prefs.edit()
                .putString(keyLabel, invocation.label)
                .putString(keyBinary, invocation.binary)
                .putString(keyPrefixArgs, invocation.prefixArgs.joinToString(sep))
                .apply()
        }
    }

    override fun clear() {
        runCatching {
            context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
                .edit()
                .remove(keyLabel)
                .remove(keyBinary)
                .remove(keyPrefixArgs)
                .apply()
        }
    }
}

class RootGadgetController internal constructor(
    private val context: Context,
    private val shellExecutor: ShellExecutor = SystemShellExecutor,
    private val gadgetPaths: GadgetPaths = GadgetPaths(),
    private val rootManagerDetector: (() -> Pair<String?, String?>)? = null,
    suInvocationStore: SuInvocationStore? = null
) {
    constructor(context: Context) : this(context, SystemShellExecutor, GadgetPaths(), null, null)

    data class ShellResult(
        val exitCode: Int,
        val stdout: String,
        val stderr: String
    ) {
        val ok: Boolean get() = exitCode == 0
    }

    private val invocationStore: SuInvocationStore = suInvocationStore ?: SharedPrefsSuInvocationStore(context)

    @Volatile
    private var cachedSuInvocation: SuInvocation? = invocationStore.load()

    private val _probeResult = MutableStateFlow(RootProbeResult())
    val probeResult: StateFlow<RootProbeResult> = _probeResult.asStateFlow()

    private val _stagedImages = MutableStateFlow<List<StagedBootImage>>(emptyList())
    val stagedImages: StateFlow<List<StagedBootImage>> = _stagedImages.asStateFlow()

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    private val _statusEvent = MutableStateFlow<StatusEvent?>(null)
    val statusEvent: StateFlow<StatusEvent?> = _statusEvent.asStateFlow()

    private val commandHistory = mutableListOf<String>()

    @Volatile
    private var resolvedSuBinary: String = "su"

    @Volatile
    private var resolvedSuPrefixArgs: List<String> = emptyList()

    @Volatile
    private var useMountMasterFlag: Boolean = false

    @Volatile
    private var lastPreMountSnapshot: UsbSetupSnapshot? = null

    private val stagedDir: File
        get() = File(context.filesDir, "boot_images").apply { if (!exists()) mkdirs() }

    private val candidateSuBinaries = listOf(
        "su",
        "/sbin/su",
        "/debug_ramdisk/su",
        "/system/bin/su",
        "/system/xbin/su",
        "/vendor/bin/su",
        "/su/bin/su",
        "/product/bin/su",
        "/data/adb/ksu/bin/su",
        "/data/adb/ap/bin/su"
    )

    private val candidateMagiskBinaries = listOf(
        "magisk",
        "/sbin/magisk",
        "/debug_ramdisk/magisk",
        "/system/bin/magisk",
        "/system/xbin/magisk",
        "/vendor/bin/magisk"
    )

    private val rootManagers = listOf(
        "com.topjohnwu.magisk" to "Magisk",
        "io.github.vvb2060.magisk" to "Magisk Alpha",
        "io.github.huskydg.magisk" to "Kitsune Mask",
        "me.weishu.kernelsu" to "KernelSU",
        "me.bmax.apatch" to "APatch"
    )

    private fun detectRootManagerPackage(): Pair<String?, String?> {
        rootManagerDetector?.let { return it() }
        val pm = context.packageManager
        for ((pkg, label) in rootManagers) {
            val found = runCatching {
                @Suppress("DEPRECATION")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(0))
                } else {
                    pm.getPackageInfo(pkg, 0)
                }
            }.isSuccess
            if (found) return pkg to label
        }
        return null to null
    }

    suspend fun requestRootAccess(): RootProbeResult = withContext(Dispatchers.IO) {
        AppLogBuffer.log("Root", "User/app triggered explicit requestRootAccess()")
        val probe = probeEnvironment(allowInteractivePrompt = true)
        val event = StatusNotificationFormatter.forRootRequestResult(probe)
        _statusEvent.value = event
        _statusMessage.value = event.detailedMessage
        probe
    }

    suspend fun probeEnvironment(allowInteractivePrompt: Boolean = true): RootProbeResult =
        withContext(Dispatchers.IO) {
            refreshStagedImages()
            val logs = mutableListOf<String>()
            val (mgrPkg, mgrName) = detectRootManagerPackage()

            val timeoutSec = if (allowInteractivePrompt) 45L else 8L
            val authAttempt = attemptSuAuthentication(timeoutSec, logs)

            if (authAttempt == null) {
                val detectedPath = candidateSuBinaries.drop(1).firstOrNull { shellExecutor.pathExists(it) }
                    ?: runUnprivilegedShell("command -v su || which su || true").stdout.trim().ifBlank { null }

                val (implHint, guidance) = diagnoseSuRejection(detectedPath, mgrName, logs)
                val uidText = logs.lastOrNull() ?: "su unavailable / permission denied"
                AppLogBuffer.log("Root", "Root check failed: $uidText | hint=$implHint")

                val result = RootProbeResult(
                    isRooted = false,
                    suBinaryPath = detectedPath,
                    suImplementationHint = implHint,
                    rootActionGuidance = guidance,
                    detectedRootManagerPkg = mgrPkg,
                    detectedRootManagerName = mgrName,
                    uidOutput = uidText,
                    selinuxMode = runUnprivilegedShell("getenforce").stdout.trim().ifBlank { "Unknown" },
                    gadgetBackend = GadgetBackend.NONE,
                    diagnosticsLog = (logs + commandHistory).takeLast(45)
                )
                _probeResult.value = result
                return@withContext result
            }

            val invocation = authAttempt.first
            val uidOut = authAttempt.second
            resolvedSuBinary = invocation.binary
            resolvedSuPrefixArgs = invocation.prefixArgs
            cachedSuInvocation = invocation
            invocationStore.save(invocation)
            AppLogBuffer.log("Root", "Root authenticated via '${invocation.label}': $uidOut")

            useMountMasterFlag = runSingleExec(
                resolvedSuBinary,
                resolvedSuPrefixArgs + listOf("--mount-master", "-c", "id"),
                5L
            ).let { it.ok && it.stdout.contains("uid=0") }
            logs.add("Active su='${invocation.label}', mountMaster=$useMountMasterFlag, manager=${mgrName ?: "none"}")

            val selinux = runSuCommand("getenforce").stdout.trim().ifBlank { "Unknown" }
            val usbConfig = runSuCommand("${gadgetPaths.getPropCmd} sys.usb.config").stdout.trim().ifBlank { "Unknown" }
            val udcDir = gadgetPaths.udcClassDir
            val udcName = runSuCommand("ls '$udcDir' 2>/dev/null | head -n 1").stdout.trim().ifBlank { null }
            val udcState = if (udcName != null) {
                runSuCommand("cat '$udcDir/$udcName/state' 2>/dev/null").stdout.trim().ifBlank { "Unknown" }
            } else {
                "No UDC"
            }

            val basesShell = gadgetPaths.configFsBases.joinToString(" ") { "'$it'" }
            val legacyDir = gadgetPaths.legacyAndroidUsbDir
            val inspectScript = """
                BASE=""
                for d in $basesShell; do
                    if [ -d "${'$'}d" ]; then BASE="${'$'}d"; break; fi
                done
                echo "BASE=${'$'}BASE"
                if [ -n "${'$'}BASE" ]; then
                    for g in "${'$'}BASE/usbforge" "${'$'}BASE/g2" "${'$'}BASE/g1" "${'$'}BASE"/*; do
                        [ -d "${'$'}g" ] || continue
                        gudc=${'$'}(cat "${'$'}g/UDC" 2>/dev/null | tr -d '\r\n')
                        linked=0
                        for lnk in "${'$'}g"/configs/*/*; do
                            [ -L "${'$'}lnk" ] || continue
                            tgt=${'$'}(readlink "${'$'}lnk" 2>/dev/null)
                            case "${'$'}tgt" in
                                *mass_storage*) linked=1 ;;
                            esac
                        done
                        lunfile=""
                        luncd="0"
                        lunro="1"
                        lunpath=""
                        for lf in "${'$'}g"/functions/mass_storage.*/lun.*/file; do
                            [ -f "${'$'}lf" ] || continue
                            lunpath=${'$'}(dirname "${'$'}lf")
                            lunfile=${'$'}(cat "${'$'}lf" 2>/dev/null | tr -d '\r\n')
                            luncd=${'$'}(cat "${'$'}lunpath/cdrom" 2>/dev/null | tr -d '\r\n')
                            lunro=${'$'}(cat "${'$'}lunpath/ro" 2>/dev/null | tr -d '\r\n')
                            break
                        done
                        echo "GADGET|${'$'}g|${'$'}gudc|${'$'}linked|${'$'}lunpath|${'$'}lunfile|${'$'}luncd|${'$'}lunro"
                    done
                fi
                if [ -d '$legacyDir/f_mass_storage' ]; then
                    echo "LEGACY|1|${'$'}(cat '$legacyDir/enable' 2>/dev/null)|${'$'}(cat '$legacyDir/functions' 2>/dev/null)|${'$'}(cat '$legacyDir/f_mass_storage/lun/file' 2>/dev/null)|${'$'}(cat '$legacyDir/f_mass_storage/lun/cdrom' 2>/dev/null)|${'$'}(cat '$legacyDir/f_mass_storage/lun/ro' 2>/dev/null)"
                fi
            """.trimIndent()

            val inspectOut = runSuCommand(inspectScript).stdout
            val lines = inspectOut.lines()
            val configFsBase = lines.firstOrNull { it.startsWith("BASE=") }?.removePrefix("BASE=")?.trim()?.ifBlank { null }
            val gadgetRows = lines.filter { it.startsWith("GADGET|") }.mapNotNull { row ->
                val p = row.split("|")
                if (p.size >= 8) p else null
            }
            val legacyRow = lines.firstOrNull { it.startsWith("LEGACY|") }?.split("|")

            val activeBoundRow = gadgetRows.firstOrNull { p ->
                val gUdc = p[2]
                val linked = p[3] == "1"
                val lunFile = p[5]
                gUdc.isNotBlank() && linked && lunFile.isNotBlank()
            }
            val anyBoundRow = gadgetRows.firstOrNull { it[2].isNotBlank() }
            val preferredConfigFsRoot = activeBoundRow?.get(1)
                ?: anyBoundRow?.get(1)
                ?: gadgetRows.firstOrNull { it[1].endsWith("/g1") }?.get(1)
                ?: gadgetRows.firstOrNull()?.get(1)
                ?: configFsBase?.let { "$it/g1" }

            val legacyActive = legacyRow != null &&
                legacyRow.getOrNull(2)?.trim() == "1" &&
                (legacyRow.getOrNull(3)?.contains("mass_storage") == true) &&
                !legacyRow.getOrNull(4).isNullOrBlank()

            val backend = when {
                configFsBase != null -> GadgetBackend.CONFIGFS
                legacyRow != null -> GadgetBackend.LEGACY_ANDROID_USB
                else -> GadgetBackend.NONE
            }

            val lunPaths = gadgetRows.mapNotNull { it[4].takeIf(String::isNotBlank) }.distinct().toMutableList()
            if (legacyRow != null && lunPaths.isEmpty()) {
                lunPaths.add("/sys/class/android_usb/android0/f_mass_storage/lun")
            }

            var activeFile: String? = null
            var activeCdrom = false
            var activeRo = true
            var activeGadgetName: String? = null
            var isBound = false

            if (activeBoundRow != null) {
                isBound = true
                activeGadgetName = File(activeBoundRow[1]).name
                activeFile = activeBoundRow[5]
                activeCdrom = activeBoundRow[6] == "1"
                activeRo = activeBoundRow[7] == "1"
            } else if (legacyActive && legacyRow != null) {
                isBound = true
                activeGadgetName = "android0"
                activeFile = legacyRow[4].trim()
                activeCdrom = legacyRow.getOrNull(5)?.trim() == "1"
                activeRo = legacyRow.getOrNull(6)?.trim() == "1"
            }

            logs.add("Backend: ${backend.label}, UDC: ${udcName ?: "none"} ($udcState), Bound=${if (isBound) activeGadgetName else "no"}")
            AppLogBuffer.log(
                "Root",
                "Probe complete: backend=${backend.name}, udc=${udcName ?: "none"} ($udcState), bound=${isBound}, gadget=${activeGadgetName ?: "none"}, mounted=${activeFile ?: "none"}"
            )

            val result = RootProbeResult(
                isRooted = true,
                suBinaryPath = invocation.binary,
                suImplementationHint = invocation.label,
                rootActionGuidance = null,
                detectedRootManagerPkg = mgrPkg,
                detectedRootManagerName = mgrName,
                uidOutput = uidOut,
                selinuxMode = selinux,
                gadgetBackend = backend,
                gadgetRootPath = preferredConfigFsRoot ?: if (legacyRow != null) "/sys/class/android_usb/android0" else null,
                activeGadgetName = activeGadgetName,
                isGadgetBound = isBound,
                udcName = udcName,
                udcState = udcState,
                lunPaths = lunPaths,
                activeUsbConfig = usbConfig,
                activeMountedFile = activeFile,
                activeCdromMode = activeCdrom,
                activeReadOnly = activeRo,
                diagnosticsLog = (logs + commandHistory).takeLast(45)
            )
            _probeResult.value = result
            result
        }

    /**
     * Tries every su binary AND every `magisk su` applet path without breaking early on exit=13,
     * because on TrebleDroid GSIs `/sbin/su` may be ROM/phh `su` while Magisk lives at `/sbin/magisk`
     * or `/debug_ramdisk/magisk` (or vice versa).
     */
    private fun trySingleSuInvocation(
        inv: SuInvocation,
        timeoutSec: Long,
        logs: MutableList<String>
    ): Pair<SuInvocation, String>? {
        if (inv.binary != "su" && inv.binary != "magisk" && !inv.binary.startsWith("/")) return null
        if (inv.binary.startsWith("/") && !shellExecutor.pathExists(inv.binary)) return null

        // 1. Direct -c id
        val dashC = runSingleExec(inv.binary, inv.prefixArgs + listOf("-c", "id"), timeoutSec)
        val msgC = "${inv.label} -c id -> [${dashC.exitCode}] ${dashC.stdout.ifBlank { dashC.stderr }}"
        logs.add("$ $msgC")
        AppLogBuffer.log("RootProbe", msgC)
        if (dashC.ok && dashC.stdout.contains("uid=0")) {
            return inv to dashC.stdout.trim()
        }

        // 2. Interactive stdin (`id\nexit\n`)
        val interactive = runInteractiveShell(inv.binary, inv.prefixArgs, "id\nexit\n", timeoutSec)
        val msgI = "${inv.label} (stdin) -> [${interactive.exitCode}] ${interactive.stdout.ifBlank { interactive.stderr }}"
        logs.add("$ $msgI")
        AppLogBuffer.log("RootProbe", msgI)
        if (interactive.ok && interactive.stdout.contains("uid=0")) {
            return inv to interactive.stdout.trim()
        }
        return null
    }

    private fun attemptSuAuthentication(
        timeoutSec: Long,
        logs: MutableList<String>
    ): Pair<SuInvocation, String>? {
        // 0. Try the previously working su invocation first (avoids probing magisk every time).
        val remembered = cachedSuInvocation ?: invocationStore.load()?.also { cachedSuInvocation = it }
        if (remembered != null) {
            trySingleSuInvocation(remembered, timeoutSec, logs)?.let { return it }
            logs.add("Cached su '${remembered.label}' failed; falling back to full probe.")
        }

        val whichSu = runUnprivilegedShell("command -v su || which su || true").stdout.trim()
        val whichMagisk = runUnprivilegedShell("command -v magisk || which magisk || true").stdout.trim()

        val invocations = mutableListOf<SuInvocation>()
        if (whichMagisk.isNotBlank()) {
            invocations.add(SuInvocation("$whichMagisk su", whichMagisk, listOf("su")))
        }
        candidateMagiskBinaries.forEach { m ->
            if (invocations.none { it.binary == m && it.prefixArgs == listOf("su") }) {
                invocations.add(SuInvocation("$m su", m, listOf("su")))
            }
        }
        if (whichSu.isNotBlank()) {
            invocations.add(SuInvocation(whichSu, whichSu, emptyList()))
        }
        candidateSuBinaries.forEach { s ->
            if (invocations.none { it.binary == s && it.prefixArgs.isEmpty() }) {
                invocations.add(SuInvocation(s, s, emptyList()))
            }
        }

        for (inv in invocations) {
            if (remembered != null && inv.binary == remembered.binary && inv.prefixArgs == remembered.prefixArgs) {
                continue
            }
            trySingleSuInvocation(inv, timeoutSec, logs)?.let { return it }
        }

        // 3. Shell-inherited PATH fallback
        for (shellCmd in listOf("magisk su -c id", "su -c id")) {
            val shRes = runUnprivilegedShell(shellCmd, timeoutSec)
            logs.add("$ sh -c '$shellCmd' -> [${shRes.exitCode}] ${shRes.stdout.ifBlank { shRes.stderr }}")
            AppLogBuffer.log("RootProbe", "sh -c '$shellCmd' -> exit=${shRes.exitCode} out=${shRes.stdout} err=${shRes.stderr}")
            if (shRes.ok && shRes.stdout.contains("uid=0")) {
                val bin = if (shellCmd.startsWith("magisk")) "magisk" else "su"
                val prefix = if (shellCmd.startsWith("magisk")) listOf("su") else emptyList()
                return SuInvocation("sh:$bin", bin, prefix) to shRes.stdout.trim()
            }
        }

        return null
    }

    /**
     * Inspects `/sbin/su`, `magisk`, and build properties without root so the user knows
     * whether Magisk daemon is actually running vs blocked vs shadowed by TrebleDroid's built-in su.
     */
    private fun diagnoseSuRejection(
        suPath: String?,
        mgrName: String?,
        logs: MutableList<String>
    ): Pair<String, String> {
        val inspect = runUnprivilegedShell(
            """
            readlink -f '${suPath ?: "/sbin/su"}' 2>&1 || true
            ls -la /sbin/su /sbin/magisk /debug_ramdisk/su /debug_ramdisk/magisk 2>&1 || true
            ${suPath ?: "su"} -v 2>&1 || true
            magisk -v 2>&1 || true
            getprop ro.build.type 2>&1 || true
            getprop ro.system.build.flavor 2>&1 || true
            """.trimIndent()
        ).stdout
        AppLogBuffer.log("RootDiag", inspect.replace('\n', ' '))
        logs.add("Diag: ${inspect.lines().take(4).joinToString(" | ")}")

        val lower = inspect.lowercase()
        val hasMagiskBin = lower.contains("magisk") && !lower.contains("not found") && !lower.contains("no such file")
        val isTrebleDroid = lower.contains("treble") || lower.contains("tdgsi") || lower.contains("phh")

        return when {
            hasMagiskBin -> {
                "Magisk binary detected (returned Permission denied)" to
                    "Magisk denied root immediately (no prompt). Open ${mgrName ?: "Magisk"} -> verify Magisk shows Installed on Home, set Settings -> Superuser Access = 'Apps and ADB', Automatic Response = 'Prompt', and ensure PocketBoot is NOT in Configure DenyList."
            }
            isTrebleDroid && suPath == "/sbin/su" -> {
                "TrebleDroid GSI su (/sbin/su) rejecting app UID" to
                    "On TrebleDroid GSIs, /sbin/su is often the ROM's built-in ADB-only su (which returns Permission denied 13 to apps and hides apps from Magisk). Open ${mgrName ?: "Magisk"} to verify Magisk is patched into boot/ramdisk (Installed != N/A), and run Phh Treble Settings -> Misc -> Securize if ROM su conflicts."
            }
            suPath != null -> {
                "su binary found ($suPath) but returned Permission denied" to
                    "Your su binary rejected app UID access with exit=13. Open ${mgrName ?: "Magisk"} and check Superuser Access = 'Apps and ADB' and DenyList settings."
            }
            else -> {
                "No executable su binary found" to
                    "No su binary is accessible from the app sandbox. Patch boot/ramdisk with Magisk or KernelSU."
            }
        }
    }

    fun collectUnprivilegedBinarySnapshot(): String {
        val cmd = """
            echo "id -Z: $(id -Z 2>&1)"
            echo "readlink /sbin/su: $(readlink -f /sbin/su 2>&1)"
            echo "ls /sbin (su/magisk):"
            ls -la /sbin 2>&1 | grep -E "su|magisk|phh" || ls -la /sbin 2>&1 | head -n 30
            echo "su -v: $(/sbin/su -v 2>&1)"
            echo "su -V: $(/sbin/su -V 2>&1)"
            echo "magisk -v: $(magisk -v 2>&1)"
            echo "props:"
            getprop 2>&1 | grep -iE "magisk|phh|root|su\.|build\.type|build\.flavor|debuggable|usb\.config|usb\.state|usb\.controller" | head -n 40
        """.trimIndent()
        return runUnprivilegedShell(cmd, 4L).stdout.ifBlank { "(snapshot empty)" }
    }

    private fun captureUsbSnapshot(probe: RootProbeResult): UsbSetupSnapshot {
        val existing = lastPreMountSnapshot
        if (probe.isGadgetBound && existing != null) {
            return existing
        }
        val persistCfg = runSuCommand("${gadgetPaths.getPropCmd} persist.sys.usb.config 2>/dev/null")
            .stdout.trim()
        val snap = UsbSetupSnapshot(
            sysUsbConfig = probe.activeUsbConfig,
            persistUsbConfig = persistCfg,
            previousGadgetPath = probe.gadgetRootPath,
            udcName = probe.udcName,
            backend = probe.gadgetBackend
        )
        if (!probe.isGadgetBound && !snap.sysUsbConfig.equals("none", ignoreCase = true)) {
            lastPreMountSnapshot = snap
        }
        return snap
    }

    suspend fun mountImageAsBootableDrive(request: GadgetMountRequest): Result<RootProbeResult> =
        withContext(Dispatchers.IO) {
            var probe = probeEnvironment(allowInteractivePrompt = true)
            if (!probe.isRooted) {
                val msg = probe.rootActionGuidance ?: "Root (su) permission is required for USB Gadget mode."
                val event = StatusEvent(
                    title = "Root Access Needed",
                    shortMessage = "Grant root access first to emulate a bootable USB or CD-ROM drive.",
                    detailedMessage = msg,
                    isSuccess = false
                )
                _statusEvent.value = event
                _statusMessage.value = msg
                return@withContext Result.failure(IllegalStateException(msg))
            }

            if (probe.gadgetBackend == GadgetBackend.NONE) {
                val msg = "Kernel does not expose ConfigFS or legacy f_mass_storage gadget nodes."
                return@withContext Result.failure(IllegalStateException(msg))
            }

            val snapshot = captureUsbSnapshot(probe)
            val safePath = request.backingFilePath.replace("'", "'\\''")
            val cdromFlag = if (request.cdromMode) "1" else "0"
            val roFlag = if (request.readOnly || request.cdromMode) "1" else "0"
            val removableFlag = if (request.removable) "1" else "0"

            AppLogBuffer.log(
                "GadgetMount",
                "Mounting path=${request.backingFilePath}, cdrom=$cdromFlag, ro=$roFlag, backend=${probe.gadgetBackend}, prevUsb=${snapshot.effectiveRestoreConfig()}"
            )

            val res = when (probe.gadgetBackend) {
                GadgetBackend.CONFIGFS -> {
                    val udcDir = gadgetPaths.udcClassDir
                    val udc = probe.udcName ?: runSuCommand("ls '$udcDir' 2>/dev/null | head -n 1").stdout.trim()
                    if (udc.isBlank()) {
                        return@withContext Result.failure(IllegalStateException("No USB Device Controller ($udcDir) found."))
                    }
                    val script = buildConfigFsMultiStrategyMountScript(
                        imgPath = safePath,
                        udc = udc,
                        cdromFlag = cdromFlag,
                        roFlag = roFlag,
                        removableFlag = removableFlag,
                        restoreUsbConfigFallback = snapshot.effectiveRestoreConfig()
                    )
                    runSuCommand(script, 25L)
                }

                GadgetBackend.LEGACY_ANDROID_USB -> {
                    val legacyDir = gadgetPaths.legacyAndroidUsbDir
                    val lun = "$legacyDir/f_mass_storage/lun"
                    val restoreCfg = snapshot.effectiveRestoreConfig().replace("'", "'\\''")
                    val script = """
                        IMG='$safePath'
                        LEGACY='$legacyDir'
                        LUN='$lun'
                        PREV_ENABLE=${'$'}(cat "${'$'}LEGACY/enable" 2>/dev/null | tr -d '\r\n')
                        PREV_FUNCS=${'$'}(cat "${'$'}LEGACY/functions" 2>/dev/null | tr -d '\r\n')
                        restore_legacy() {
                            echo 0 > "${'$'}LEGACY/enable" 2>/dev/null || true
                            echo '' > "${'$'}LUN/file" 2>/dev/null || true
                            if [ -n "${'$'}PREV_FUNCS" ]; then
                                echo "${'$'}PREV_FUNCS" > "${'$'}LEGACY/functions" 2>/dev/null || true
                            else
                                echo '$restoreCfg' > "${'$'}LEGACY/functions" 2>/dev/null || true
                            fi
                            if [ "${'$'}PREV_ENABLE" = "1" ] || [ -z "${'$'}PREV_ENABLE" ]; then
                                echo 1 > "${'$'}LEGACY/enable" 2>/dev/null || true
                            fi
                            ${gadgetPaths.setPropCmd} sys.usb.config '$restoreCfg' 2>/dev/null || true
                            echo "ROLLBACK_RESTORED:$restoreCfg:android0"
                        }
                        echo 0 > "${'$'}LEGACY/enable" 2>/dev/null || true
                        echo '' > "${'$'}LUN/file" 2>/dev/null || true
                        [ -f "${'$'}LUN/cdrom" ] && echo '$cdromFlag' > "${'$'}LUN/cdrom" 2>/dev/null || true
                        [ -f "${'$'}LUN/ro" ] && echo '$roFlag' > "${'$'}LUN/ro" 2>/dev/null || true
                        if ! err=${'$'}(echo "${'$'}IMG" > "${'$'}LUN/file" 2>&1); then
                            echo "LEGACY_LUN_FAIL:${'$'}err" >&2
                            restore_legacy
                            exit 1
                        fi
                        echo 'mass_storage,adb' > "${'$'}LEGACY/functions" 2>/dev/null || true
                        if ! echo 1 > "${'$'}LEGACY/enable" 2>/dev/null; then
                            echo 'mass_storage' > "${'$'}LEGACY/functions" 2>/dev/null || true
                            if ! err=${'$'}(echo 1 > "${'$'}LEGACY/enable" 2>&1); then
                                echo "LEGACY_ENABLE_FAIL:${'$'}err" >&2
                                restore_legacy
                                exit 1
                            fi
                        fi
                        echo "MOUNT_OK:android0:legacy:${'$'}IMG"
                    """.trimIndent()
                    runSuCommand(script, 20L)
                }

                GadgetBackend.NONE -> {
                    return@withContext Result.failure(
                        IllegalStateException("Kernel does not expose ConfigFS or legacy f_mass_storage gadget nodes.")
                    )
                }
            }

            if (res.stdout.isNotBlank()) {
                res.stdout.lines().take(25).forEach { line ->
                    AppLogBuffer.log("GadgetScript", line)
                }
            }
            if (res.stderr.isNotBlank()) {
                AppLogBuffer.log("GadgetScriptErr", res.stderr.take(400))
            }

            val backingName = File(request.backingFilePath).name
            probe = probeEnvironment(allowInteractivePrompt = false)
            if (!res.ok || !probe.isGadgetBound) {
                val alreadyRolledBack = res.stdout.contains("ROLLBACK_RESTORED:")
                if (!alreadyRolledBack || probe.activeUsbConfig.equals("none", ignoreCase = true)) {
                    AppLogBuffer.log("GadgetMount", "Mount failed without clean rollback -> restoring previous USB state (${snapshot.effectiveRestoreConfig()})")
                    runSuCommand(buildRestoreUsbScript(snapshot), 15L)
                    probe = probeEnvironment(allowInteractivePrompt = false)
                }
                val detail = (res.stdout + "\n" + res.stderr).trim().ifBlank { "Exit code ${res.exitCode}" }
                AppLogBuffer.log("GadgetMount", "Mount failed (bound=${probe.isGadgetBound}, restoredConfig=${probe.activeUsbConfig}): $detail")
                val shortErr = detail.lines().lastOrNull { it.isNotBlank() && !it.startsWith("ROLLBACK_RESTORED:") } ?: detail
                val failEvent = StatusNotificationFormatter.forGadgetMountFailure(
                    fileName = backingName,
                    shortReason = shortErr,
                    rawDetail = detail
                )
                _statusEvent.value = failEvent
                _statusMessage.value = "Mount failed: $shortErr"
                return@withContext Result.failure(IllegalStateException(detail))
            }

            val modeLabel = if (request.cdromMode) "USB CD-ROM Boot Drive" else "USB Removable Boot Drive"
            AppLogBuffer.log(
                "GadgetMount",
                "Success mounting $backingName on ${probe.activeGadgetName} as $modeLabel (UDC=${probe.udcState})"
            )
            val okEvent = StatusNotificationFormatter.forGadgetMountSuccess(
                fileName = backingName,
                cdromMode = request.cdromMode,
                readOnly = request.readOnly,
                gadgetName = probe.activeGadgetName,
                udcName = probe.udcName,
                udcState = probe.udcState
            )
            _statusEvent.value = okEvent
            _statusMessage.value = okEvent.detailedMessage
            Result.success(probe)
        }

    /**
     * Multi-strategy ConfigFS mount script:
     * 1. Snapshots active sys.usb.config, persist.sys.usb.config, bound UDC gadget, and g1/configs/b.1 links
     *    before modifying anything.
     * 2. Stops Android USB HAL/usbd fighting over UDC, unbinds all existing gadgets, and polls until every
     *    UDC file actually reads empty so `ln -s` does not hit EPERM/EBUSY from an active gadget or HAL race.
     * 3. Clears `os_desc/use` + `os_desc/b.1` BEFORE mutating config symlinks, uses relative `../../functions/...`
     *    links first (avoiding cross-mount absolute symlink rejections in ConfigFS), and avoids clobbering
     *    `g1/configs/b.1` by trying `usbforge`, `g2`, and secondary configs `b.2`/`c.1` first.
     * 4. Always restores the captured previous USB setup (`restore_prev_usb`) if every strategy fails.
     */
    internal fun buildConfigFsMultiStrategyMountScript(
        imgPath: String,
        udc: String,
        cdromFlag: String,
        roFlag: String,
        removableFlag: String,
        restoreUsbConfigFallback: String = "mtp,adb"
    ): String {
        val basesShell = gadgetPaths.configFsBases.joinToString(" ") { "'$it'" }
        val tmpDir = gadgetPaths.tmpStageDir.replace("'", "'\\''")
        val legacyDir = gadgetPaths.legacyAndroidUsbDir.replace("'", "'\\''")
        val setProp = gadgetPaths.setPropCmd
        val getProp = gadgetPaths.getPropCmd
        val dmesgCmd = gadgetPaths.dmesgCmd
        val fallbackCfg = restoreUsbConfigFallback.replace("'", "'\\''")

        return """
        IMG='$imgPath'
        UDC='$udc'
        CDROM='$cdromFlag'
        RO='$roFlag'
        REM='$removableFlag'
        TMP_DIR='$tmpDir'
        FALLBACK_CFG='$fallbackCfg'

        pause_short() {
            sleep 0.1 2>/dev/null || usleep 100000 2>/dev/null || true
        }

        # 1. Snapshot current USB state BEFORE changing any props or ConfigFS links
        PREV_USB_CFG=${'$'}($getProp sys.usb.config 2>/dev/null | tr -d '\r\n')
        PREV_PERSIST_CFG=${'$'}($getProp persist.sys.usb.config 2>/dev/null | tr -d '\r\n')
        RESTORE_CFG="${'$'}FALLBACK_CFG"
        case "${'$'}PREV_USB_CFG" in
            ""|none|Unknown|*mass_storage*)
                case "${'$'}PREV_PERSIST_CFG" in
                    ""|none|Unknown|*mass_storage*) ;;
                    *) RESTORE_CFG="${'$'}PREV_PERSIST_CFG" ;;
                esac
                ;;
            *) RESTORE_CFG="${'$'}PREV_USB_CFG" ;;
        esac

        PREV_BOUND_GADGET=""
        SAVED_G1_CFG=""
        SAVED_G1_LINKS=""
        for base in $basesShell; do
            [ -d "${'$'}base" ] || continue
            for g in "${'$'}base/g1" "${'$'}base/g2" "${'$'}base"/*; do
                [ -d "${'$'}g" ] || continue
                [ -f "${'$'}g/UDC" ] || continue
                cur_u=${'$'}(cat "${'$'}g/UDC" 2>/dev/null | tr -d '\r\n')
                if [ -n "${'$'}cur_u" ] && [ -z "${'$'}PREV_BOUND_GADGET" ] && [ "${'$'}(basename "${'$'}g")" != "usbforge" ]; then
                    PREV_BOUND_GADGET="${'$'}g"
                fi
            done
            if [ -d "${'$'}base/g1/configs/b.1" ] && [ -z "${'$'}SAVED_G1_CFG" ]; then
                SAVED_G1_CFG="${'$'}base/g1/configs/b.1"
                for lnk in "${'$'}SAVED_G1_CFG"/*; do
                    [ -L "${'$'}lnk" ] || continue
                    tgt=${'$'}(readlink "${'$'}lnk" 2>/dev/null)
                    case "${'$'}tgt" in
                        *mass_storage*) continue ;;
                    esac
                    SAVED_G1_LINKS="${'$'}SAVED_G1_LINKS
${'$'}(basename "${'$'}lnk")|${'$'}tgt"
                done
            fi
        done
        if [ -z "${'$'}PREV_BOUND_GADGET" ]; then
            for base in $basesShell; do
                if [ -d "${'$'}base/g1" ]; then
                    PREV_BOUND_GADGET="${'$'}base/g1"
                    break
                fi
            done
        fi

        restore_prev_usb() {
            for base in $basesShell; do
                [ -d "${'$'}base" ] || continue
                for g in "${'$'}base/usbforge" "${'$'}base/g2" "${'$'}base/g1" "${'$'}base"/*; do
                    [ -d "${'$'}g" ] || continue
                    [ -f "${'$'}g/UDC" ] && echo '' > "${'$'}g/UDC" 2>/dev/null || true
                    for lf in "${'$'}g"/functions/mass_storage.*/lun.*/file; do
                        [ -f "${'$'}lf" ] && echo '' > "${'$'}lf" 2>/dev/null || true
                    done
                    for cfg in "${'$'}g"/configs/*; do
                        [ -d "${'$'}cfg" ] || continue
                        for lnk in "${'$'}cfg"/*; do
                            [ -L "${'$'}lnk" ] || continue
                            tgt=${'$'}(readlink "${'$'}lnk" 2>/dev/null)
                            case "${'$'}tgt" in
                                *mass_storage*) rm -f "${'$'}lnk" 2>/dev/null || true ;;
                            esac
                        done
                    done
                done
            done

            # Restore any system g1/configs/b.1 links if we cleared them during fallback
            if [ -n "${'$'}SAVED_G1_CFG" ] && [ -d "${'$'}SAVED_G1_CFG" ] && [ -n "${'$'}SAVED_G1_LINKS" ]; then
                printf '%s\n' "${'$'}SAVED_G1_LINKS" | while IFS='|' read -r lname ltgt; do
                    [ -n "${'$'}lname" ] || continue
                    if [ -e "${'$'}SAVED_G1_CFG/${'$'}lname" ] || [ -L "${'$'}SAVED_G1_CFG/${'$'}lname" ]; then
                        continue
                    fi
                    (cd "${'$'}SAVED_G1_CFG" && ln -s "${'$'}ltgt" "${'$'}lname" 2>/dev/null) || true
                done
            fi

            rm -rf "${'$'}TMP_DIR" 2>/dev/null || true
            $setProp sys.usb.config none 2>/dev/null || true
            for svc in usbd vendor.usb-hal-1-0 vendor.usb-hal-1-1 vendor.usb-hal-1-2 vendor.usb-hal-2-0 android.hardware.usb.gadget-service vendor.qti.usb.gadget; do
                $setProp ctl.start "${'$'}svc" 2>/dev/null || true
            done
            pause_short
            $setProp sys.usb.config "${'$'}RESTORE_CFG" 2>/dev/null || true
            pause_short
            if [ -n "${'$'}UDC" ] && [ -n "${'$'}PREV_BOUND_GADGET" ] && [ -f "${'$'}PREV_BOUND_GADGET/UDC" ]; then
                local cur_udc=${'$'}(cat "${'$'}PREV_BOUND_GADGET/UDC" 2>/dev/null | tr -d '\r\n')
                if [ -z "${'$'}cur_udc" ]; then
                    echo "${'$'}UDC" > "${'$'}PREV_BOUND_GADGET/UDC" 2>/dev/null || true
                fi
            fi
            echo "ROLLBACK_RESTORED:${'$'}RESTORE_CFG:${'$'}PREV_BOUND_GADGET"
        }

        ensure_gadget_unbound() {
            local G="${'$'}1"
            [ -f "${'$'}G/UDC" ] || return 0
            local i=0
            while [ "${'$'}i" -lt 8 ]; do
                local cur=${'$'}(cat "${'$'}G/UDC" 2>/dev/null | tr -d '\r\n')
                if [ -z "${'$'}cur" ]; then
                    return 0
                fi
                echo '' > "${'$'}G/UDC" 2>/dev/null || true
                pause_short
                i=${'$'}((i + 1))
            done
            [ -z "${'$'}(cat "${'$'}G/UDC" 2>/dev/null | tr -d '\r\n')" ]
        }

        chmod 644 "${'$'}IMG" 2>/dev/null || true
        $setProp sys.usb.config none 2>/dev/null || true
        for svc in usbd vendor.usb-hal-1-0 vendor.usb-hal-1-1 vendor.usb-hal-1-2 vendor.usb-hal-2-0 android.hardware.usb.gadget-service vendor.qti.usb.gadget; do
            $setProp ctl.stop "${'$'}svc" 2>/dev/null || true
        done
        pause_short
        pause_short

        for base in $basesShell; do
            [ -d "${'$'}base" ] || continue
            for g in "${'$'}base"/*; do
                [ -d "${'$'}g" ] || continue
                ensure_gadget_unbound "${'$'}g" || true
            done
        done

        try_link_fn() {
            local G="${'$'}1"
            local CFG="${'$'}2"
            local FUNC="${'$'}3"
            local FNAME="${'$'}(basename "${'$'}FUNC")"
            local GNAME="${'$'}(basename "${'$'}G")"

            ensure_gadget_unbound "${'$'}G" || {
                echo "UDC_STILL_BOUND:${'$'}G" >&2
                return 1
            }

            [ -f "${'$'}G/os_desc/use" ] && echo 0 > "${'$'}G/os_desc/use" 2>/dev/null || true
            if [ -e "${'$'}G/os_desc/b.1" ] || [ -L "${'$'}G/os_desc/b.1" ]; then
                rm -f "${'$'}G/os_desc/b.1" 2>/dev/null || true
            fi

            for old in "${'$'}CFG"/*; do
                [ -L "${'$'}old" ] && rm -f "${'$'}old" 2>/dev/null || true
            done

            local errs=""
            local e1=""
            if e1=${'$'}(cd "${'$'}CFG" && ln -s "../../functions/${'$'}FNAME" f1 2>&1); then
                echo "linked:rel_f1"
                return 0
            fi
            errs="${'$'}errs[rel_f1:${'$'}e1] "

            if e1=${'$'}(cd "${'$'}CFG" && ln -s "../../../../usb_gadget/${'$'}GNAME/functions/${'$'}FNAME" f1 2>&1); then
                echo "linked:rel4_f1"
                return 0
            fi
            errs="${'$'}errs[rel4_f1:${'$'}e1] "

            if e1=${'$'}(cd "${'$'}CFG" && ln -s "../../functions/${'$'}FNAME" "${'$'}FNAME" 2>&1); then
                echo "linked:rel_ms"
                return 0
            fi
            errs="${'$'}errs[rel_ms:${'$'}e1] "

            if e1=${'$'}(ln -s "${'$'}FUNC" "${'$'}CFG/f1" 2>&1); then
                echo "linked:abs_f1"
                return 0
            fi
            errs="${'$'}errs[abs_f1:${'$'}e1] "

            if e1=${'$'}(ln -s "${'$'}FUNC" "${'$'}CFG/${'$'}FNAME" 2>&1); then
                echo "linked:abs_ms"
                return 0
            fi
            errs="${'$'}errs[abs_ms:${'$'}e1]"
            echo "LINK_ERR:${'$'}errs" >&2
            return 1
        }

        try_bind_with_func() {
            local G="${'$'}1"
            local FNAME="${'$'}2"
            local IS_SYS_G1="${'$'}3"
            local err=""

            ensure_gadget_unbound "${'$'}G" || {
                echo "GADGET_BUSY:${'$'}G"
                return 1
            }

            local FUNC="${'$'}G/functions/${'$'}FNAME"
            if ! err=${'$'}(mkdir -p "${'$'}FUNC/lun.0" 2>&1); then
                echo "MKDIR_MS_FAIL:${'$'}err"
                return 1
            fi
            local LUN="${'$'}FUNC/lun.0"

            echo 0x0200 > "${'$'}G/bcdUSB" 2>/dev/null || true
            echo 0x0100 > "${'$'}G/bcdDevice" 2>/dev/null || true
            echo 0x00 > "${'$'}G/bDeviceClass" 2>/dev/null || true
            echo 0x00 > "${'$'}G/bDeviceSubClass" 2>/dev/null || true
            echo 0x00 > "${'$'}G/bDeviceProtocol" 2>/dev/null || true
            echo 0x40 > "${'$'}G/bMaxPacketSize0" 2>/dev/null || true
            echo 0x0525 > "${'$'}G/idVendor" 2>/dev/null || true
            echo 0xA4A5 > "${'$'}G/idProduct" 2>/dev/null || true
            [ -f "${'$'}G/os_desc/use" ] && echo 0 > "${'$'}G/os_desc/use" 2>/dev/null || true
            echo "POCKETBOOT01" > "${'$'}G/strings/0x409/serialnumber" 2>/dev/null || true
            echo "PocketBoot" > "${'$'}G/strings/0x409/manufacturer" 2>/dev/null || true
            echo "PocketBoot Boot Drive" > "${'$'}G/strings/0x409/product" 2>/dev/null || true

            [ -f "${'$'}FUNC/stall" ] && echo 0 > "${'$'}FUNC/stall" 2>/dev/null || true
            echo '' > "${'$'}LUN/file" 2>/dev/null || true
            [ -f "${'$'}LUN/removable" ] && echo "${'$'}REM" > "${'$'}LUN/removable" 2>/dev/null || true
            [ -f "${'$'}LUN/cdrom" ] && echo "${'$'}CDROM" > "${'$'}LUN/cdrom" 2>/dev/null || true
            [ -f "${'$'}LUN/ro" ] && echo "${'$'}RO" > "${'$'}LUN/ro" 2>/dev/null || true
            [ -f "${'$'}LUN/nofua" ] && echo 1 > "${'$'}LUN/nofua" 2>/dev/null || true

            local TARGET_IMG="${'$'}IMG"
            local USED_TMP=0
            if ! err=${'$'}(echo "${'$'}TARGET_IMG" > "${'$'}LUN/file" 2>&1); then
                mkdir -p "${'$'}TMP_DIR" 2>/dev/null || true
                local TMP_IMG="${'$'}TMP_DIR/${'$'}(basename "${'$'}IMG")"
                cp -f "${'$'}IMG" "${'$'}TMP_IMG" 2>/dev/null || true
                chmod 644 "${'$'}TMP_IMG" 2>/dev/null || true
                chcon u:object_r:shell_data_file:s0 "${'$'}TMP_IMG" 2>/dev/null || true
                if ! err=${'$'}(echo "${'$'}TMP_IMG" > "${'$'}LUN/file" 2>&1); then
                    rm -rf "${'$'}TMP_DIR" 2>/dev/null || true
                    echo "LUN_FILE_FAIL:${'$'}err"
                    return 1
                fi
                TARGET_IMG="${'$'}TMP_IMG"
                USED_TMP=1
            fi

            local cfg_candidates="b.1 b.2 c.1"
            if [ "${'$'}IS_SYS_G1" = "1" ]; then
                cfg_candidates="b.2 c.1 b.1"
            fi

            local CFG=""
            local linked_ok=0
            for cname in ${'$'}cfg_candidates; do
                local cand="${'$'}G/configs/${'$'}cname"
                mkdir -p "${'$'}cand/strings/0x409" 2>/dev/null || true
                [ -d "${'$'}cand" ] || continue
                echo "USB Mass Storage" > "${'$'}cand/strings/0x409/configuration" 2>/dev/null || true
                echo 500 > "${'$'}cand/MaxPower" 2>/dev/null || true
                echo 0x80 > "${'$'}cand/bmAttributes" 2>/dev/null || true
                if try_link_fn "${'$'}G" "${'$'}cand" "${'$'}FUNC"; then
                    CFG="${'$'}cand"
                    linked_ok=1
                    break
                fi
            done

            if [ "${'$'}linked_ok" != "1" ]; then
                echo '' > "${'$'}LUN/file" 2>/dev/null || true
                [ "${'$'}USED_TMP" = "1" ] && rm -rf "${'$'}TMP_DIR" 2>/dev/null || true
                return 1
            fi

            if ! err=${'$'}(echo "${'$'}UDC" > "${'$'}G/UDC" 2>&1); then
                echo "UDC_BIND_FAIL:${'$'}err"
                echo '' > "${'$'}LUN/file" 2>/dev/null || true
                rm -f "${'$'}CFG/f1" "${'$'}CFG/${'$'}FNAME" 2>/dev/null || true
                [ "${'$'}USED_TMP" = "1" ] && rm -rf "${'$'}TMP_DIR" 2>/dev/null || true
                return 1
            fi

            pause_short
            pause_short
            local BOUND_UDC=${'$'}(cat "${'$'}G/UDC" 2>/dev/null | tr -d '\r\n')
            local BOUND_FILE=${'$'}(cat "${'$'}LUN/file" 2>/dev/null | tr -d '\r\n')
            if [ "${'$'}BOUND_UDC" = "${'$'}UDC" ] && [ -n "${'$'}BOUND_FILE" ]; then
                echo "MOUNT_OK:${'$'}G:${'$'}BOUND_UDC:${'$'}BOUND_FILE"
                return 0
            fi
            echo "VERIFY_MISMATCH:udc=${'$'}BOUND_UDC:file=${'$'}BOUND_FILE"
            echo '' > "${'$'}G/UDC" 2>/dev/null || true
            echo '' > "${'$'}LUN/file" 2>/dev/null || true
            rm -f "${'$'}CFG/f1" "${'$'}CFG/${'$'}FNAME" 2>/dev/null || true
            [ "${'$'}USED_TMP" = "1" ] && rm -rf "${'$'}TMP_DIR" 2>/dev/null || true
            return 1
        }

        try_bind_gadget() {
            local G="${'$'}1"
            local CREATE_IF_MISSING="${'$'}2"
            local IS_SYS_G1="${'$'}3"
            echo "TRY_GADGET=${'$'}G"
            local err=""
            if [ ! -d "${'$'}G" ]; then
                if [ "${'$'}CREATE_IF_MISSING" = "1" ]; then
                    if ! err=${'$'}(mkdir -p "${'$'}G" 2>&1); then
                        echo "MKDIR_GADGET_FAIL:${'$'}err"
                        return 1
                    fi
                else
                    echo "NO_SUCH_GADGET=${'$'}G"
                    return 1
                fi
            fi

            mkdir -p "${'$'}G/strings/0x409" 2>/dev/null || true
            try_bind_with_func "${'$'}G" "mass_storage.0" "${'$'}IS_SYS_G1" && return 0
            try_bind_with_func "${'$'}G" "mass_storage.usb0" "${'$'}IS_SYS_G1" && return 0
            return 1
        }

        for base in $basesShell; do
            [ -d "${'$'}base" ] || continue
            try_bind_gadget "${'$'}base/usbforge" 1 0 && exit 0
            try_bind_gadget "${'$'}base/g2" 0 0 && exit 0
            try_bind_gadget "${'$'}base/g1" 0 1 && exit 0
        done

        # Legacy android_usb fallback if present
        if [ -d '$legacyDir/f_mass_storage' ]; then
            LUN='$legacyDir/f_mass_storage/lun'
            echo 0 > '$legacyDir/enable' 2>/dev/null || true
            echo '' > "${'$'}LUN/file" 2>/dev/null || true
            [ -f "${'$'}LUN/cdrom" ] && echo "${'$'}CDROM" > "${'$'}LUN/cdrom" 2>/dev/null || true
            [ -f "${'$'}LUN/ro" ] && echo "${'$'}RO" > "${'$'}LUN/ro" 2>/dev/null || true
            if echo "${'$'}IMG" > "${'$'}LUN/file" 2>/dev/null; then
                echo 'mass_storage' > '$legacyDir/functions' 2>/dev/null || true
                if echo 1 > '$legacyDir/enable' 2>/dev/null; then
                    echo "MOUNT_OK:android0:legacy:${'$'}IMG"
                    exit 0
                fi
            fi
        fi

        echo "ALL_GADGET_STRATEGIES_FAILED"
        $dmesgCmd 2>/dev/null | grep -iE 'usb|dwc3|gadget|configfs|mass_storage|avc' | tail -n 15 || true
        restore_prev_usb
        exit 1
        """.trimIndent()
    }

    internal fun buildRestoreUsbScript(snapshot: UsbSetupSnapshot): String {
        val restoreCfg = snapshot.effectiveRestoreConfig().replace("'", "'\\''")
        val udc = (snapshot.udcName ?: "").replace("'", "'\\''")
        val prevGadget = (snapshot.previousGadgetPath ?: "").replace("'", "'\\''")
        val basesShell = gadgetPaths.configFsBases.joinToString(" ") { "'$it'" }
        val tmpDir = gadgetPaths.tmpStageDir.replace("'", "'\\''")
        val legacyDir = gadgetPaths.legacyAndroidUsbDir.replace("'", "'\\''")
        val setProp = gadgetPaths.setPropCmd

        return when (snapshot.backend) {
            GadgetBackend.LEGACY_ANDROID_USB -> """
                echo 0 > '$legacyDir/enable' 2>/dev/null || true
                echo '' > '$legacyDir/f_mass_storage/lun/file' 2>/dev/null || true
                echo '$restoreCfg' > '$legacyDir/functions' 2>/dev/null || true
                echo 1 > '$legacyDir/enable' 2>/dev/null || true
                $setProp sys.usb.config '$restoreCfg' 2>/dev/null || true
                echo "ROLLBACK_RESTORED:$restoreCfg:android0"
            """.trimIndent()

            else -> """
                for base in $basesShell; do
                    [ -d "${'$'}base" ] || continue
                    for g in "${'$'}base/usbforge" "${'$'}base/g2" "${'$'}base/g1" "${'$'}base"/*; do
                        [ -d "${'$'}g" ] || continue
                        [ -f "${'$'}g/UDC" ] && echo '' > "${'$'}g/UDC" 2>/dev/null || true
                        for lf in "${'$'}g"/functions/mass_storage.*/lun.*/file; do
                            [ -f "${'$'}lf" ] && echo '' > "${'$'}lf" 2>/dev/null || true
                        done
                        for cfg in "${'$'}g"/configs/*; do
                            [ -d "${'$'}cfg" ] || continue
                            for lnk in "${'$'}cfg"/*; do
                                [ -L "${'$'}lnk" ] || continue
                                tgt=${'$'}(readlink "${'$'}lnk" 2>/dev/null)
                                case "${'$'}tgt" in
                                    *mass_storage*) rm -f "${'$'}lnk" 2>/dev/null || true ;;
                                esac
                            done
                        done
                    done
                done
                rm -rf '$tmpDir' 2>/dev/null || true
                $setProp sys.usb.config none 2>/dev/null || true
                for svc in usbd vendor.usb-hal-1-0 vendor.usb-hal-1-1 vendor.usb-hal-1-2 vendor.usb-hal-2-0 android.hardware.usb.gadget-service vendor.qti.usb.gadget; do
                    $setProp ctl.start "${'$'}svc" 2>/dev/null || true
                done
                sleep 0.2 2>/dev/null || usleep 200000 2>/dev/null || true
                $setProp sys.usb.config '$restoreCfg' 2>/dev/null || true
                sleep 0.1 2>/dev/null || usleep 100000 2>/dev/null || true
                TARGET_G='$prevGadget'
                if [ -z "${'$'}TARGET_G" ] || [ "${'$'}(basename "${'$'}TARGET_G")" = "usbforge" ]; then
                    for base in $basesShell; do
                        if [ -d "${'$'}base/g1" ]; then
                            TARGET_G="${'$'}base/g1"
                            break
                        fi
                    done
                fi
                if [ -n '$udc' ] && [ -n "${'$'}TARGET_G" ] && [ -f "${'$'}TARGET_G/UDC" ]; then
                    if [ -z "${'$'}(cat "${'$'}TARGET_G/UDC" 2>/dev/null | tr -d '\r\n')" ]; then
                        echo '$udc' > "${'$'}TARGET_G/UDC" 2>/dev/null || true
                    fi
                fi
                echo "ROLLBACK_RESTORED:$restoreCfg:${'$'}TARGET_G"
            """.trimIndent()
        }
    }

    suspend fun unmountAndRestoreUsb(): Result<RootProbeResult> = withContext(Dispatchers.IO) {
        val probe = probeEnvironment(allowInteractivePrompt = false)
        if (!probe.isRooted) {
            return@withContext Result.failure(IllegalStateException("Root access required."))
        }

        val persistCfg = runSuCommand("${gadgetPaths.getPropCmd} persist.sys.usb.config 2>/dev/null").stdout.trim()
        val snapshot = lastPreMountSnapshot ?: UsbSetupSnapshot(
            sysUsbConfig = probe.activeUsbConfig,
            persistUsbConfig = persistCfg,
            previousGadgetPath = probe.gadgetRootPath,
            udcName = probe.udcName,
            backend = probe.gadgetBackend
        )

        val res = if (probe.gadgetBackend == GadgetBackend.NONE) {
            ShellResult(1, "", "No gadget backend")
        } else {
            runSuCommand(buildRestoreUsbScript(snapshot))
        }

        if (res.ok) {
            lastPreMountSnapshot = null
        }

        val updated = probeEnvironment(allowInteractivePrompt = false)
        AppLogBuffer.log("GadgetUnmount", "Restored USB (${snapshot.effectiveRestoreConfig()}) (ok=${res.ok}, err=${res.stderr})")
        val event = StatusNotificationFormatter.forGadgetUnmount(
            success = res.ok,
            usbConfig = updated.activeUsbConfig,
            stderr = res.stderr
        )
        _statusEvent.value = event
        _statusMessage.value = event.detailedMessage
        Result.success(updated)
    }

    fun collectKernelUsbSnapshot(): String {
        val udcDir = gadgetPaths.udcClassDir
        val primaryBase = gadgetPaths.configFsBases.firstOrNull() ?: "/config/usb_gadget"
        val script = """
            echo "=== $udcDir ==="
            ls -la '$udcDir' 2>&1
            for u in '$udcDir'/*; do
                echo "--- ${'$'}u/state: ${'$'}(cat "${'$'}u/state" 2>/dev/null) ---"
            done
            echo "=== USB props & mounts ==="
            ${gadgetPaths.getPropCmd} sys.usb.config 2>&1
            ${gadgetPaths.getPropCmd} sys.usb.state 2>&1
            ${gadgetPaths.getPropCmd} init.usb.configfs 2>&1
            mount 2>&1 | grep -i configfs || true
            cat /proc/self/status 2>&1 | grep -i Cap || true
            echo "=== ConfigFS $primaryBase ==="
            ls -laZ '$primaryBase' '$primaryBase/g1/configs/b.1' '$primaryBase/g2/configs/b.1' 2>&1
            for g in '$primaryBase'/*; do
                [ -d "${'$'}g" ] || continue
                echo "UDC(${'$'}g)=${'$'}(cat "${'$'}g/UDC" 2>/dev/null) bcdUSB=${'$'}(cat "${'$'}g/bcdUSB" 2>/dev/null) cls=${'$'}(cat "${'$'}g/bDeviceClass" 2>/dev/null) vid=${'$'}(cat "${'$'}g/idVendor" 2>/dev/null) pid=${'$'}(cat "${'$'}g/idProduct" 2>/dev/null)"
            done
            echo "=== dmesg USB/ConfigFS/AVC (last 40) ==="
            ${gadgetPaths.dmesgCmd} 2>&1 | grep -iE "usb|dwc3|gadget|configfs|mass_storage|avc" | tail -n 40
        """.trimIndent()
        val res = runSuCommand(script)
        return res.stdout.ifBlank { res.stderr }
    }

    suspend fun resolveOrStageUri(uri: Uri, onProgress: (Float) -> Unit): Result<StagedBootImage> =
        withContext(Dispatchers.IO) {
            runCatching {
                val directPath = tryResolveRealPath(uri)
                if (directPath != null) {
                    val file = File(directPath)
                    if (file.exists() && file.canRead()) {
                        return@runCatching StagedBootImage(file.name, file.absolutePath, file.length())
                    }
                    if (_probeResult.value.isRooted) {
                        val safe = directPath.replace("'", "'\\''")
                        val sz = runSuCommand("stat -c %s '$safe' 2>/dev/null").stdout.trim().toLongOrNull()
                        if (sz != null && sz > 0L) {
                            return@runCatching StagedBootImage(file.name, directPath, sz)
                        }
                    }
                }

                var displayName = "staged_image.iso"
                var totalBytes = 0L
                context.contentResolver.query(
                    uri,
                    arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                    null,
                    null,
                    null
                )?.use { c ->
                    if (c.moveToFirst()) {
                        val nIdx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        val sIdx = c.getColumnIndex(OpenableColumns.SIZE)
                        if (nIdx >= 0) displayName = c.getString(nIdx) ?: displayName
                        if (sIdx >= 0 && !c.isNull(sIdx)) totalBytes = c.getLong(sIdx)
                    }
                }

                val safeName = displayName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
                val outFile = File(stagedDir, safeName)
                context.contentResolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(outFile).use { output ->
                        val buf = ByteArray(128 * 1024)
                        var copied = 0L
                        while (true) {
                            val r = input.read(buf)
                            if (r < 0) break
                            output.write(buf, 0, r)
                            copied += r
                            if (totalBytes > 0L) {
                                onProgress((copied.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f))
                            }
                        }
                    }
                } ?: error("Cannot open selected file stream.")

                refreshStagedImages()
                StagedBootImage(outFile.name, outFile.absolutePath, outFile.length())
            }
        }

    suspend fun createBlankVirtualDisk(fileName: String, sizeMb: Int): Result<StagedBootImage> =
        withContext(Dispatchers.IO) {
            runCatching {
                val sanitized = fileName.trim().ifBlank { "boot_hdd_${sizeMb}mb" }
                    .replace(Regex("[^a-zA-Z0-9._-]"), "_")
                    .let { if (it.endsWith(".img")) it else "$it.img" }

                val outFile = File(stagedDir, sanitized)
                val targetBytes = sizeMb.toLong() * 1024L * 1024L
                RandomAccessFile(outFile, "rw").use { raf ->
                    raf.setLength(targetBytes)
                    val mbr = ByteArray(512)
                    mbr[510] = 0x55.toByte()
                    mbr[511] = 0xAA.toByte()
                    raf.seek(0L)
                    raf.write(mbr)
                }
                refreshStagedImages()
                val event = StatusNotificationFormatter.forVirtualDiskCreated(
                    fileName = outFile.name,
                    sizeMb = sizeMb,
                    fullPath = outFile.absolutePath
                )
                _statusEvent.value = event
                _statusMessage.value = event.shortMessage
                StagedBootImage(outFile.name, outFile.absolutePath, outFile.length())
            }
        }

    suspend fun deleteStagedImage(path: String) = withContext(Dispatchers.IO) {
        runCatching { File(path).delete() }
        refreshStagedImages()
    }

    fun refreshStagedImages() {
        val list = stagedDir.listFiles()
            ?.filter { it.isFile }
            ?.sortedByDescending { it.lastModified() }
            ?.map { StagedBootImage(it.name, it.absolutePath, it.length()) }
            ?: emptyList()
        _stagedImages.value = list
    }

    fun clearStatusMessage() {
        _statusMessage.value = null
        _statusEvent.value = null
    }

    private fun tryResolveRealPath(uri: Uri): String? {
        if (uri.scheme == "file") return uri.path
        val docId = runCatching {
            android.provider.DocumentsContract.getDocumentId(uri)
        }.getOrNull() ?: return null
        val parts = docId.split(":", limit = 2)
        if (parts.size == 2 && parts[0].equals("primary", ignoreCase = true)) {
            @Suppress("DEPRECATION")
            return "${Environment.getExternalStorageDirectory().absolutePath}/${parts[1]}"
        }
        return null
    }

    private fun runUnprivilegedShell(cmd: String, timeoutSec: Long = 3L): ShellResult {
        return runSingleExec("sh", listOf("-c", cmd), timeoutSec)
    }

    internal fun runSuCommand(cmd: String, timeoutSec: Long = 15L): ShellResult {
        val bin = resolvedSuBinary.ifBlank { "su" }
        val extraFlag = if (useMountMasterFlag) listOf("--mount-master") else emptyList()
        val args = resolvedSuPrefixArgs + extraFlag + listOf("-c", cmd)
        val res = runSingleExec(bin, args, timeoutSec)
        val errSuffix = if (res.stderr.isNotBlank()) " (${res.stderr})" else ""
        val logEntry = "$ $bin '$cmd' -> exit=${res.exitCode}$errSuffix"
        commandHistory.add(logEntry)
        if (commandHistory.size > 50) commandHistory.removeAt(0)
        AppLogBuffer.log("RootCmd", logEntry)
        return res
    }

    internal fun getCommandHistorySnapshot(): List<String> = commandHistory.toList()

    private fun runSingleExec(binary: String, args: List<String>, timeoutSec: Long): ShellResult =
        shellExecutor.exec(binary, args, timeoutSec)

    private fun runInteractiveShell(
        binary: String,
        prefixArgs: List<String>,
        stdinScript: String,
        timeoutSec: Long
    ): ShellResult = shellExecutor.execInteractive(binary, prefixArgs, stdinScript, timeoutSec)
}
