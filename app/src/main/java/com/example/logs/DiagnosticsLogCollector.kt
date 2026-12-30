package com.example.logs

import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Process
import com.example.BuildConfig
import com.example.data.local.FlashHistoryEntity
import com.example.root.RootGadgetController
import com.example.root.RootProbeResult
import com.example.usb.UsbDeviceInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

object DiagnosticsLogCollector {

    private val knownRootManagers = listOf(
        "com.topjohnwu.magisk" to "Magisk",
        "io.github.vvb2060.magisk" to "Magisk Alpha",
        "io.github.huskydg.magisk" to "Kitsune Mask (Magisk)",
        "me.weishu.kernelsu" to "KernelSU",
        "me.bmax.apatch" to "APatch",
        "eu.chainfire.supersu" to "SuperSU"
    )

    private val candidateSuPaths = listOf(
        "/system/bin/su",
        "/system/xbin/su",
        "/sbin/su",
        "/debug_ramdisk/su",
        "/vendor/bin/su",
        "/su/bin/su",
        "/data/adb/magisk/magisk",
        "/data/adb/ksu/bin/su",
        "/data/adb/ap/bin/su"
    )

    fun detectInstalledRootManagers(context: Context): List<String> {
        val pm = context.packageManager
        return knownRootManagers.mapNotNull { (pkg, label) ->
            runCatching {
                @Suppress("DEPRECATION")
                val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(0))
                } else {
                    pm.getPackageInfo(pkg, 0)
                }
                val ver = info.versionName ?: "?"
                "$label ($pkg v$ver)"
            }.getOrNull()
        }
    }

    suspend fun collectFullReport(
        context: Context,
        rootController: RootGadgetController,
        rootProbe: RootProbeResult,
        usbDevices: List<UsbDeviceInfo>,
        flashHistory: List<FlashHistoryEntity>
    ): String = withContext(Dispatchers.IO) {
        val nowStr = SimpleDateFormat("yyyy-MM-dd HH:mm:ss z", Locale.US).format(Date())
        val managers = detectInstalledRootManagers(context)
        val envPath = System.getenv("PATH").orEmpty()
        val whichSu = runShell("command -v su || which su || true")

        buildString {
            appendLine("============================================================")
            appendLine("PocketBoot Diagnostics Report")
            appendLine("Generated: $nowStr")
            appendLine("============================================================")
            appendLine()

            appendLine("[1. APP & DEVICE ENVIRONMENT]")
            appendLine("App Package: ${context.packageName}")
            appendLine("Version: ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
            appendLine("Process UID/PID: ${Process.myUid()} / ${Process.myPid()}")
            appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL} (${Build.DEVICE} / ${Build.BOARD})")
            appendLine("Android: ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})")
            appendLine("ABIs: ${Build.SUPPORTED_ABIS.joinToString(", ")}")
            appendLine("Process PATH: $envPath")
            appendLine("Shell 'which su': ${whichSu.ifBlank { "(not found in sh PATH)" }}")
            appendLine("Installed Root Managers: ${if (managers.isEmpty()) "None detected" else managers.joinToString(", ")}")
            appendLine()

            appendLine("[2. SU & MAGISK BINARY VISIBILITY FROM APP SANDBOX]")
            (candidateSuPaths + listOf("/sbin/magisk", "/debug_ramdisk/magisk", "/system/bin/magisk")).forEach { path ->
                val f = File(path)
                appendLine("  $path -> exists=${f.exists()}, canExecute=${f.canExecute()}")
            }
            appendLine()
            appendLine("[2b. UNPRIVILEGED BINARY & PROP INSPECTION]")
            appendLine(rootController.collectUnprivilegedBinarySnapshot())
            appendLine()

            appendLine("[3. ROOT & USB GADGET PROBE]")
            appendLine("isRooted: ${rootProbe.isRooted}")
            appendLine("suBinaryPath: ${rootProbe.suBinaryPath ?: "none"}")
            appendLine("suImplementationHint: ${rootProbe.suImplementationHint}")
            appendLine("rootActionGuidance: ${rootProbe.rootActionGuidance ?: "none"}")
            appendLine("uidOutput: ${rootProbe.uidOutput}")
            appendLine("selinuxMode: ${rootProbe.selinuxMode}")
            appendLine("gadgetBackend: ${rootProbe.gadgetBackend.name} (${rootProbe.gadgetBackend.label})")
            appendLine("gadgetRootPath: ${rootProbe.gadgetRootPath ?: "none"}")
            appendLine("activeGadgetName: ${rootProbe.activeGadgetName ?: "none"} (bound=${rootProbe.isGadgetBound})")
            appendLine("udcName: ${rootProbe.udcName ?: "none"} (state=${rootProbe.udcState})")
            appendLine("activeUsbConfig: ${rootProbe.activeUsbConfig}")
            appendLine("activeMountedFile: ${rootProbe.activeMountedFile ?: "none"}")
            appendLine("activeCdromMode: ${rootProbe.activeCdromMode}, readOnly: ${rootProbe.activeReadOnly}")
            appendLine("lunPaths: ${if (rootProbe.lunPaths.isEmpty()) "none" else rootProbe.lunPaths.joinToString(", ")}")
            if (rootProbe.isRooted) {
                val extraSnapshot = rootController.collectKernelUsbSnapshot()
                appendLine()
                appendLine("[3b. KERNEL USB GADGET SNAPSHOT]")
                appendLine(extraSnapshot)
            }
            appendLine()

            appendLine("[4. USB HOST OTG DEVICES (${usbDevices.size})]")
            if (usbDevices.isEmpty()) {
                appendLine("  (No USB devices attached on USB Host bus)")
            } else {
                usbDevices.forEach { dev ->
                    appendLine("  - ${dev.productName} (${dev.manufacturerName}) VID:PID=${dev.vidPidHex} perm=${dev.hasPermission} massStorage=${dev.isMassStorage}")
                }
            }
            appendLine()

            appendLine("[5. ROOT PROBE COMMAND HISTORY]")
            if (rootProbe.diagnosticsLog.isEmpty()) {
                appendLine("  (empty)")
            } else {
                rootProbe.diagnosticsLog.forEach { appendLine("  $it") }
            }
            appendLine()

            appendLine("[6. IN-APP EVENT LOG BUFFER]")
            val buffered = AppLogBuffer.dump()
            if (buffered.isEmpty()) {
                appendLine("  (empty)")
            } else {
                buffered.forEach { appendLine("  $it") }
            }
            appendLine()

            appendLine("[7. FLASH OPERATION HISTORY (LAST 15)]")
            if (flashHistory.isEmpty()) {
                appendLine("  (no entries)")
            } else {
                flashHistory.take(15).forEach { item ->
                    appendLine("  #${item.id} ${item.status} | ${item.flashMode} | ${item.imageName} -> ${item.targetDeviceName} | err=${item.errorMessage ?: "none"}")
                }
            }
            appendLine()

            appendLine("[8. ANDROID LOGCAT (CURRENT PID)]")
            val logcat = runShell("logcat -d -v time -t 250 --pid=${Process.myPid()}")
            appendLine(logcat.ifBlank { "(logcat unavailable or empty)" })
        }
    }

    suspend fun saveLogsToUri(
        context: Context,
        destUri: Uri,
        reportText: String
    ): Result<Long> = withContext(Dispatchers.IO) {
        runCatching {
            val bytes = reportText.toByteArray(Charsets.UTF_8)
            context.contentResolver.openOutputStream(destUri, "wt")?.use { out ->
                out.write(bytes)
                out.flush()
            } ?: error("Could not open destination file to write logs.")
            bytes.size.toLong()
        }
    }

    private fun runShell(cmd: String): String {
        return try {
            val proc = ProcessBuilder("sh", "-c", cmd)
                .redirectErrorStream(true)
                .start()
            proc.outputStream.close()
            val out = proc.inputStream.bufferedReader().readText()
            proc.waitFor(3, TimeUnit.SECONDS)
            out.trim()
        } catch (e: Exception) {
            "error: ${e.message}"
        }
    }
}
