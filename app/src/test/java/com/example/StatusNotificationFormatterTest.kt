package com.example

import com.example.data.local.AppSettings
import com.example.data.repository.DownloadCompletionNotice
import com.example.root.GadgetBackend
import com.example.root.RootProbeResult
import com.example.ui.StatusNotificationFormatter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StatusNotificationFormatterTest {

    @Test
    fun `root request success has accurate title and hides raw uid details in short mode`() {
        val probe = RootProbeResult(
            isRooted = true,
            detectedRootManagerName = "KernelSU",
            uidOutput = "uid=0(root) gid=0(root) groups=0(root) context=u:r:ksu:s0",
            selinuxMode = "Enforcing",
            gadgetBackend = GadgetBackend.CONFIGFS,
            udcName = "a600000.dwc3",
            udcState = "configured"
        )

        val event = StatusNotificationFormatter.forRootRequestResult(probe)
        assertEquals("Root Access Granted", event.title)
        assertTrue(event.isSuccess)

        val shortNotif = event.toNotification(detailed = false)
        assertFalse(shortNotif.message.contains("uid=0(root)"))
        assertTrue(shortNotif.message.contains("KernelSU"))

        val detailedNotif = event.toNotification(detailed = true)
        assertTrue(detailedNotif.message.contains("uid=0(root)"))
        assertTrue(detailedNotif.message.contains("Linux ConfigFS USB Gadget"))
    }

    @Test
    fun `unmount and cdrom mount have distinct event titles`() {
        val cdrom = StatusNotificationFormatter.forGadgetMountSuccess(
            fileName = "TinyCore-current.iso",
            cdromMode = true,
            readOnly = true,
            gadgetName = "usbforge",
            udcName = "a600000.dwc3",
            udcState = "configured"
        )
        assertEquals("CD-ROM Drive Mounted", cdrom.title)
        assertTrue(cdrom.shortMessage.contains("TinyCore-current.iso"))

        val unmount = StatusNotificationFormatter.forGadgetUnmount(
            success = true,
            usbConfig = "mtp,adb",
            stderr = null
        )
        assertEquals("USB Drive Unmounted", unmount.title)
        assertTrue(unmount.isSuccess)
        assertFalse(unmount.shortMessage.contains("sys.usb.config"))
        assertTrue(unmount.detailedMessage.contains("sys.usb.config=mtp,adb"))
    }

    @Test
    fun `app status and download classifiers produce context-specific titles`() {
        val logSaved = StatusNotificationFormatter.classifyAppStatus("Saved diagnostics log (24 KB)")
        assertEquals("Diagnostics Log Saved", logSaved.title)
        assertTrue(logSaved.isSuccess)

        val dl = StatusNotificationFormatter.classifyDownloadNotice(
            DownloadCompletionNotice(
                taskId = "t1",
                title = "ISO Download Complete",
                message = "Detailed msg",
                isSuccess = true,
                shortMessage = "Short msg",
                detailedMessage = "Detailed msg"
            )
        )
        assertEquals("Short msg", dl.toNotification(detailed = false).message)
        assertEquals("Detailed msg", dl.toNotification(detailed = true).message)
    }

    @Test
    fun `default app settings preserve concise alerts and standard scaling`() {
        val defaults = AppSettings()
        assertEquals(1.0f, defaults.uiElementScale, 0.001f)
        assertEquals(1.0f, defaults.fontScaleMultiplier, 0.001f)
        assertEquals(30, defaults.marqueeSpeedDpPerSec)
        assertFalse(defaults.detailedPopupsEnabled)
        assertFalse(defaults.glassThemeEnabled)
    }
}
