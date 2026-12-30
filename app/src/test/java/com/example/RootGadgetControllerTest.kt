package com.example

import android.content.Context
import android.content.ContextWrapper
import com.example.root.GadgetBackend
import com.example.root.GadgetMountRequest
import com.example.root.GadgetPaths
import com.example.root.RootGadgetController
import com.example.root.ShellExecutor
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.file.Files

class RootGadgetControllerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun testContext(): Context {
        val appFiles = File(tempFolder.root, "app_files").apply { mkdirs() }
        return object : ContextWrapper(null) {
            override fun getFilesDir(): File = appFiles
        }
    }

    @Test
    fun `item 9a - ConfigFS mount clears os_desc, uses relative symlink on usbforge, and unmount restores exact previous sys usb config`() = runBlocking {
        val env = createFakeConfigFsEnv(initialSysUsbConfig = "rndis,adb", initialPersistConfig = "adb")
        val isoFile = tempFolder.newFile("boot_test.iso").apply { writeBytes(ByteArray(2048)) }

        val controller = RootGadgetController(
            context = testContext(),
            shellExecutor = LocalFakeSuShellExecutor(env.binDir),
            gadgetPaths = env.gadgetPaths,
            rootManagerDetector = { "me.weishu.kernelsu" to "KernelSU" }
        )

        val mountRes = controller.mountImageAsBootableDrive(
            GadgetMountRequest(
                backingFilePath = isoFile.absolutePath,
                cdromMode = true,
                readOnly = true,
                removable = true
            )
        )
        assertTrue("Expected mount to succeed cleanly: ${mountRes.exceptionOrNull()}", mountRes.isSuccess)
        val mountedProbe = mountRes.getOrThrow()
        assertTrue("Probe must report bound gadget", mountedProbe.isGadgetBound)
        assertEquals("usbforge", mountedProbe.activeGadgetName)
        assertEquals(isoFile.absolutePath, mountedProbe.activeMountedFile)

        val usbforgeDir = File(env.configBase, "usbforge")
        assertEquals("a600000.dwc3", File(usbforgeDir, "UDC").readText().trim())
        assertEquals("", File(env.g1Dir, "UDC").readText().trim())
        assertEquals("0", File(usbforgeDir, "os_desc/use").takeIf { it.exists() }?.readText()?.trim() ?: "0")

        val relTarget = Files.readSymbolicLink(File(usbforgeDir, "configs/b.1/f1").toPath()).toString()
        assertEquals("Must link mass_storage using relative ConfigFS path", "../../functions/mass_storage.0", relTarget)
        assertTrue("System g1 f1 symlink must remain untouched", Files.isSymbolicLink(File(env.g1Dir, "configs/b.1/f1").toPath()))
        assertTrue("System g1 f4 symlink must remain untouched", Files.isSymbolicLink(File(env.g1Dir, "configs/b.1/f4").toPath()))

        // Unmount must restore exact previous sys.usb.config ("rndis,adb"), NOT hardcoded "mtp,adb"
        val unmountRes = controller.unmountAndRestoreUsb()
        assertTrue("Expected unmount to succeed", unmountRes.isSuccess)
        assertEquals("rndis,adb", env.readProp("sys.usb.config"))
        assertEquals("a600000.dwc3", File(env.g1Dir, "UDC").readText().trim())
        assertEquals("", File(usbforgeDir, "functions/mass_storage.0/lun.0/file").readText().trim())
        assertFalse(Files.isSymbolicLink(File(usbforgeDir, "configs/b.1/f1").toPath()))
    }

    @Test
    fun `item 9b - ConfigFS mount failure with Operation not permitted always restores previous USB config, UDC, and g1 symlinks`() = runBlocking {
        val env = createFakeConfigFsEnv(initialSysUsbConfig = "rndis,adb", initialPersistConfig = "adb")
        val isoFile = tempFolder.newFile("broken_link.iso").apply { writeBytes(ByteArray(2048)) }

        // Block usbforge creation by placing a regular file there, and inject EPERM on `ln -s` for mass_storage
        File(env.configBase, "usbforge").writeText("blocked")
        val realLn = File("/bin/ln").takeIf { it.exists() }?.absolutePath ?: "/usr/bin/ln"
        File(env.binDir, "ln").apply {
            writeText(
                """
                #!/bin/sh
                for arg in "${'$'}@"; do
                    case "${'$'}arg" in
                        *mass_storage*)
                            echo "ln: cannot create symbolic link: Operation not permitted" >&2
                            exit 1
                            ;;
                    esac
                done
                exec "$realLn" "${'$'}@"
                """.trimIndent() + "\n"
            )
            setExecutable(true)
        }

        val controller = RootGadgetController(
            context = testContext(),
            shellExecutor = LocalFakeSuShellExecutor(env.binDir),
            gadgetPaths = env.gadgetPaths,
            rootManagerDetector = { "com.topjohnwu.magisk" to "Magisk" }
        )

        val mountRes = controller.mountImageAsBootableDrive(
            GadgetMountRequest(
                backingFilePath = isoFile.absolutePath,
                cdromMode = true,
                readOnly = true,
                removable = true
            )
        )
        assertTrue("Mount must fail when ln -s returns EPERM", mountRes.isFailure)
        val errMsg = mountRes.exceptionOrNull()?.message.orEmpty()
        assertTrue("Failure diagnostic should report Operation not permitted: $errMsg", errMsg.contains("Operation not permitted"))

        // Verify full rollback!
        assertEquals("Previous sys.usb.config must be restored after failure", "rndis,adb", env.readProp("sys.usb.config"))
        assertEquals("Previous UDC must be rebound to g1 after failure", "a600000.dwc3", File(env.g1Dir, "UDC").readText().trim())
        assertTrue("g1 f1 symlink must be preserved/restored", Files.isSymbolicLink(File(env.g1Dir, "configs/b.1/f1").toPath()))
        assertTrue("g1 f4 symlink must be preserved/restored", Files.isSymbolicLink(File(env.g1Dir, "configs/b.1/f4").toPath()))
        assertEquals(
            "lun.0/file must not remain populated after failed mount",
            "",
            File(env.g1Dir, "functions/mass_storage.0/lun.0/file").takeIf { it.exists() }?.readText()?.trim().orEmpty()
        )
        val probeAfter = controller.probeResult.value
        assertFalse("Probe must report unbound after failed mount", probeAfter.isGadgetBound)
        assertEquals("rndis,adb", probeAfter.activeUsbConfig)
    }

    @Test
    fun `item 9c - Kotlin fallback triggers restore script if mount script exits abruptly or post-mount gadget is unbound`() = runBlocking {
        val executedScripts = mutableListOf<String>()
        var simulatedUsbConfig = "adb"
        var simulatedBound = false

        val scriptedExecutor = object : ShellExecutor {
            override fun pathExists(path: String): Boolean = path == "/system/bin/su"

            override fun exec(binary: String, args: List<String>, timeoutSec: Long): RootGadgetController.ShellResult {
                val cmd = args.lastOrNull().orEmpty()
                if (cmd == "id") {
                    return RootGadgetController.ShellResult(0, "uid=0(root) gid=0(root) context=u:r:ksu:s0", "")
                }
                if (cmd == "getenforce") {
                    return RootGadgetController.ShellResult(0, "Enforcing", "")
                }
                if (cmd.startsWith("getprop sys.usb.config")) {
                    return RootGadgetController.ShellResult(0, simulatedUsbConfig, "")
                }
                if (cmd.startsWith("getprop persist.sys.usb.config")) {
                    return RootGadgetController.ShellResult(0, "adb", "")
                }
                if (cmd.startsWith("ls ") && cmd.contains("udc")) {
                    return RootGadgetController.ShellResult(0, "a600000.dwc3", "")
                }
                if (cmd.startsWith("cat ") && cmd.endsWith("/state 2>/dev/null")) {
                    return RootGadgetController.ShellResult(0, "not attached", "")
                }
                if (cmd.startsWith("BASE=")) {
                    return RootGadgetController.ShellResult(
                        0,
                        listOf(
                            "BASE=/config/usb_gadget",
                            if (simulatedBound) {
                                "GADGET|/config/usb_gadget/usbforge|a600000.dwc3|1|/config/usb_gadget/usbforge/functions/mass_storage.0/lun.0|/tmp/test.iso|1|1"
                            } else {
                                "GADGET|/config/usb_gadget/g1|a600000.dwc3|0||||"
                            }
                        ).joinToString("\n"),
                        ""
                    )
                }
                executedScripts.add(cmd)
                if (cmd.contains("TRY_GADGET")) {
                    // Simulate mount script crashing mid-way after setting sys.usb.config=none (no ROLLBACK_RESTORED emitted!)
                    simulatedUsbConfig = "none"
                    simulatedBound = false
                    return RootGadgetController.ShellResult(1, "TRY_GADGET=/config/usb_gadget/usbforge", "killed")
                }
                if (cmd.contains("ROLLBACK_RESTORED:")) {
                    simulatedUsbConfig = "adb"
                    simulatedBound = false
                    return RootGadgetController.ShellResult(0, "ROLLBACK_RESTORED:adb:/config/usb_gadget/g1", "")
                }
                return RootGadgetController.ShellResult(0, "", "")
            }

            override fun execInteractive(
                binary: String,
                prefixArgs: List<String>,
                stdinScript: String,
                timeoutSec: Long
            ): RootGadgetController.ShellResult = exec(binary, listOf("-c", stdinScript), timeoutSec)
        }

        val isoFile = tempFolder.newFile("fallback.iso").apply { writeBytes(ByteArray(1024)) }
        val controller = RootGadgetController(
            context = testContext(),
            shellExecutor = scriptedExecutor,
            gadgetPaths = GadgetPaths(),
            rootManagerDetector = { "me.weishu.kernelsu" to "KernelSU" }
        )

        val mountRes = controller.mountImageAsBootableDrive(
            GadgetMountRequest(isoFile.absolutePath, cdromMode = true, readOnly = true)
        )
        assertTrue(mountRes.isFailure)
        assertTrue(
            "Kotlin fallback must invoke restore script restoring exact previous 'adb' config",
            executedScripts.any { it.contains("ROLLBACK_RESTORED:adb:") && it.contains("setprop sys.usb.config 'adb'") }
        )
        assertEquals("adb", controller.probeResult.value.activeUsbConfig)
        assertEquals(GadgetBackend.CONFIGFS, controller.probeResult.value.gadgetBackend)
    }

    @Test
    fun `item 10a - remembered working su is tried first without probing magisk and falls back if it fails`() = runBlocking {
        var workingBinary = "/system/bin/su"
        val attempts = mutableListOf<String>()

        val store = object : com.example.root.SuInvocationStore {
            var saved: com.example.root.SuInvocation? = null
            override fun load(): com.example.root.SuInvocation? = saved
            override fun save(invocation: com.example.root.SuInvocation) { saved = invocation }
            override fun clear() { saved = null }
        }

        val executor = object : ShellExecutor {
            override fun pathExists(path: String): Boolean =
                path == "/system/bin/su" || path == "/sbin/magisk"

            override fun exec(binary: String, args: List<String>, timeoutSec: Long): RootGadgetController.ShellResult {
                val cmd = args.lastOrNull().orEmpty()
                if (cmd == "id") {
                    attempts.add(binary)
                    return if (binary == workingBinary) {
                        RootGadgetController.ShellResult(0, "uid=0(root)", "")
                    } else {
                        RootGadgetController.ShellResult(13, "", "Permission denied")
                    }
                }
                if (cmd.contains("command -v")) {
                    attempts.add("which:$cmd")
                    return RootGadgetController.ShellResult(0, "", "")
                }
                return RootGadgetController.ShellResult(0, "", "")
            }

            override fun execInteractive(
                binary: String,
                prefixArgs: List<String>,
                stdinScript: String,
                timeoutSec: Long
            ): RootGadgetController.ShellResult = exec(binary, listOf("-c", "id"), timeoutSec)
        }

        val controller = RootGadgetController(
            context = testContext(),
            shellExecutor = executor,
            gadgetPaths = GadgetPaths(),
            rootManagerDetector = { null to null },
            suInvocationStore = store
        )

        // First probe discovers /system/bin/su and saves it
        assertTrue(controller.probeEnvironment(allowInteractivePrompt = false).isRooted)
        assertEquals("/system/bin/su", store.saved?.binary)

        // Second probe must try /system/bin/su FIRST and succeed without probing magisk at all
        attempts.clear()
        assertTrue(controller.probeEnvironment(allowInteractivePrompt = false).isRooted)
        assertEquals("/system/bin/su", attempts.firstOrNull())
        assertFalse("Must NOT probe magisk when cached su succeeds", attempts.any { it.contains("magisk") })

        // If cached /system/bin/su stops working, must fall back to /sbin/magisk and update cache
        attempts.clear()
        workingBinary = "/sbin/magisk"
        assertTrue(controller.probeEnvironment(allowInteractivePrompt = false).isRooted)
        assertEquals("/system/bin/su", attempts.firstOrNull())
        assertTrue("Fallback must try magisk when cached su fails", attempts.contains("/sbin/magisk"))
        assertEquals("/sbin/magisk", store.saved?.binary)
    }

    @Test
    fun `item 10b - runSuCommand logs the entire multi-line command instead of only the first line`() = runBlocking {
        val executor = object : ShellExecutor {
            override fun pathExists(path: String): Boolean = path == "/system/bin/su"
            override fun exec(binary: String, args: List<String>, timeoutSec: Long): RootGadgetController.ShellResult {
                return RootGadgetController.ShellResult(0, "ok", "")
            }
            override fun execInteractive(
                binary: String,
                prefixArgs: List<String>,
                stdinScript: String,
                timeoutSec: Long
            ): RootGadgetController.ShellResult = exec(binary, listOf("-c", "id"), timeoutSec)
        }
        val controller = RootGadgetController(
            context = testContext(),
            shellExecutor = executor,
            gadgetPaths = GadgetPaths(),
            rootManagerDetector = { null to null }
        )

        val multiLineCmd = """
            echo "LINE_ONE_START"
            echo "LINE_TWO_MIDDLE_1234567890_1234567890_1234567890"
            echo "LINE_THREE_FINAL_SENTINEL"
        """.trimIndent()
        controller.runSuCommand(multiLineCmd)
        val logged = controller.getCommandHistorySnapshot().lastOrNull().orEmpty()
        assertTrue("Must log first line: $logged", logged.contains("LINE_ONE_START"))
        assertTrue("Must log middle line: $logged", logged.contains("LINE_TWO_MIDDLE_1234567890_1234567890_1234567890"))
        assertTrue("Must log final line: $logged", logged.contains("LINE_THREE_FINAL_SENTINEL"))
    }

    private data class FakeConfigFsEnv(
        val binDir: File,
        val configBase: File,
        val g1Dir: File,
        val propsFile: File,
        val gadgetPaths: GadgetPaths
    ) {
        fun readProp(key: String): String {
            return propsFile.readLines()
                .lastOrNull { it.startsWith("$key=") }
                ?.substringAfter('=')
                ?.trim()
                .orEmpty()
        }
    }

    private fun createFakeConfigFsEnv(initialSysUsbConfig: String, initialPersistConfig: String): FakeConfigFsEnv {
        val root = tempFolder.newFolder("fake_android")
        val binDir = File(root, "bin").apply { mkdirs() }
        val configBase = File(root, "config/usb_gadget").apply { mkdirs() }
        val g1Dir = File(configBase, "g1").apply { mkdirs() }
        val udcClassDir = File(root, "sys/class/udc").apply { mkdirs() }
        val udcEntry = File(udcClassDir, "a600000.dwc3").apply { mkdirs() }
        File(udcEntry, "state").writeText("configured\n")

        val g1Funcs = File(g1Dir, "functions").apply { mkdirs() }
        File(g1Funcs, "ffs.adb").mkdirs()
        File(g1Funcs, "ss_mon.mtp").mkdirs()
        val g1CfgB1 = File(g1Dir, "configs/b.1").apply { mkdirs() }
        File(g1CfgB1, "strings/0x409").mkdirs()
        Files.createSymbolicLink(File(g1CfgB1, "f1").toPath(), File("../../functions/ffs.adb").toPath())
        Files.createSymbolicLink(File(g1CfgB1, "f4").toPath(), File("../../../../usb_gadget/g1/functions/ss_mon.mtp").toPath())
        val g1OsDesc = File(g1Dir, "os_desc").apply { mkdirs() }
        File(g1OsDesc, "use").writeText("1\n")
        Files.createSymbolicLink(File(g1OsDesc, "b.1").toPath(), File("../configs/b.1").toPath())
        File(g1Dir, "UDC").writeText("a600000.dwc3\n")

        val propsFile = File(root, "props.txt").apply {
            writeText("sys.usb.config=$initialSysUsbConfig\npersist.sys.usb.config=$initialPersistConfig\nsys.usb.state=$initialSysUsbConfig\ninit.usb.configfs=1\n")
        }

        val getPropSh = File(binDir, "getprop").apply {
            writeText(
                """
                #!/bin/sh
                KEY="${'$'}1"
                grep "^${'$'}KEY=" '${propsFile.absolutePath}' 2>/dev/null | tail -n 1 | cut -d= -f2-
                """.trimIndent() + "\n"
            )
            setExecutable(true)
        }
        val setPropSh = File(binDir, "setprop").apply {
            writeText(
                """
                #!/bin/sh
                KEY="${'$'}1"
                VAL="${'$'}2"
                printf '%s=%s\n' "${'$'}KEY" "${'$'}VAL" >> '${propsFile.absolutePath}'
                """.trimIndent() + "\n"
            )
            setExecutable(true)
        }
        val dmesgSh = File(binDir, "dmesg").apply {
            writeText("#!/bin/sh\ntrue\n")
            setExecutable(true)
        }

        val paths = GadgetPaths(
            configFsBases = listOf(configBase.absolutePath),
            udcClassDir = udcClassDir.absolutePath,
            legacyAndroidUsbDir = File(root, "sys/class/android_usb/android0").absolutePath,
            tmpStageDir = File(root, "data/local/tmp/usbforge_boot").absolutePath,
            setPropCmd = setPropSh.absolutePath,
            getPropCmd = getPropSh.absolutePath,
            dmesgCmd = dmesgSh.absolutePath
        )
        return FakeConfigFsEnv(binDir, configBase, g1Dir, propsFile, paths)
    }

    private class LocalFakeSuShellExecutor(private val overrideBinDir: File) : ShellExecutor {
        override fun pathExists(path: String): Boolean = path == "/system/bin/su"

        override fun exec(binary: String, args: List<String>, timeoutSec: Long): RootGadgetController.ShellResult {
            val isSu = binary.endsWith("/su") || binary == "su"
            val cmd = if (isSu) {
                val cIdx = args.indexOf("-c")
                if (cIdx >= 0 && cIdx + 1 < args.size) args[cIdx + 1] else ""
            } else if (binary == "sh" && args.firstOrNull() == "-c") {
                args.getOrElse(1) { "" }
            } else {
                ""
            }

            if (cmd == "id") {
                return RootGadgetController.ShellResult(0, "uid=0(root) gid=0(root) groups=0(root) context=u:r:ksu:s0", "")
            }
            if (cmd == "getenforce") {
                return RootGadgetController.ShellResult(0, "Enforcing", "")
            }

            val pb = ProcessBuilder("/bin/sh", "-c", cmd)
            val currentPath = System.getenv("PATH").orEmpty()
            pb.environment()["PATH"] = "${overrideBinDir.absolutePath}:$currentPath"
            val proc = pb.start()
            val out = proc.inputStream.bufferedReader().readText().trim()
            val err = proc.errorStream.bufferedReader().readText().trim()
            val code = proc.waitFor()
            return RootGadgetController.ShellResult(code, out, err)
        }

        override fun execInteractive(
            binary: String,
            prefixArgs: List<String>,
            stdinScript: String,
            timeoutSec: Long
        ): RootGadgetController.ShellResult = exec(binary, listOf("-c", "id"), timeoutSec)
    }
}
