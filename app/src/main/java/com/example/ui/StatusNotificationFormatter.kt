package com.example.ui

import com.example.data.repository.DownloadCompletionNotice
import com.example.root.RootProbeResult
import com.example.ui.components.AppStatusNotification

data class StatusEvent(
    val title: String,
    val shortMessage: String,
    val detailedMessage: String = shortMessage,
    val isSuccess: Boolean
) {
    fun toNotification(detailed: Boolean): AppStatusNotification = AppStatusNotification(
        title = title,
        message = if (detailed && detailedMessage.isNotBlank()) detailedMessage else shortMessage,
        isSuccess = isSuccess
    )
}

object StatusNotificationFormatter {

    fun forRootRequestResult(probe: RootProbeResult): StatusEvent {
        return if (probe.isRooted) {
            val mgr = probe.detectedRootManagerName ?: probe.suImplementationHint
            val shortMgr = if (mgr.isNotBlank()) " via $mgr" else ""
            StatusEvent(
                title = "Root Access Granted",
                shortMessage = "Root is active$shortMgr. USB boot drive emulation is ready.",
                detailedMessage = buildString {
                    append("Root granted (${probe.uidOutput}).")
                    if (mgr.isNotBlank()) append(" Manager: $mgr.")
                    append(" Backend: ${probe.gadgetBackend.label}.")
                    append(" UDC: ${probe.udcName ?: "None"} (${probe.udcState}).")
                    append(" SELinux: ${probe.selinuxMode}.")
                },
                isSuccess = true
            )
        } else {
            val mgr = probe.detectedRootManagerName ?: "Magisk / KernelSU"
            StatusEvent(
                title = "Root Access Needed",
                shortMessage = "Root permission was not granted. Open $mgr and allow PocketBoot.",
                detailedMessage = probe.rootActionGuidance
                    ?: "Root access unavailable (${probe.uidOutput}). Hint: ${probe.suImplementationHint}",
                isSuccess = false
            )
        }
    }

    fun forGadgetMountSuccess(
        fileName: String,
        cdromMode: Boolean,
        readOnly: Boolean,
        gadgetName: String?,
        udcName: String?,
        udcState: String?
    ): StatusEvent {
        val title = if (cdromMode) "CD-ROM Drive Mounted" else "USB Boot Drive Mounted"
        val driveKind = if (cdromMode) "USB CD-ROM" else "USB drive"
        val accessMode = if (readOnly || cdromMode) "Read-Only" else "Read/Write"
        return StatusEvent(
            title = title,
            shortMessage = "$fileName is active as a $driveKind. Plug into your PC and open the Boot Menu.",
            detailedMessage = "Mounted $fileName via ${gadgetName ?: "ConfigFS"} " +
                "(UDC: ${udcName ?: "auto"}, state=${udcState ?: "unknown"}, USB 2.0 $driveKind, $accessMode).",
            isSuccess = true
        )
    }

    fun forGadgetMountFailure(
        fileName: String?,
        shortReason: String,
        rawDetail: String
    ): StatusEvent {
        val prefix = if (fileName != null) "Could not mount $fileName. " else ""
        return StatusEvent(
            title = "Mount Failed",
            shortMessage = "$prefix${shortReason.trim().ifBlank { "Check Diagnostics Logs for kernel gadget details." }}",
            detailedMessage = rawDetail.ifBlank { shortReason },
            isSuccess = false
        )
    }

    fun forGadgetUnmount(
        success: Boolean,
        usbConfig: String?,
        stderr: String?
    ): StatusEvent {
        return if (success) {
            StatusEvent(
                title = "USB Drive Unmounted",
                shortMessage = "Virtual drive ejected and standard phone USB restored.",
                detailedMessage = "Unmounted virtual LUN and reset ConfigFS; MTP/ADB restored " +
                    "(sys.usb.config=${usbConfig ?: "mtp,adb"}).",
                isSuccess = true
            )
        } else {
            StatusEvent(
                title = "Unmount Warning",
                shortMessage = "Virtual drive ejected, though standard USB reported a warning.",
                detailedMessage = "Unmount warning: ${stderr?.takeIf { it.isNotBlank() } ?: "Unknown error resetting USB config"}",
                isSuccess = false
            )
        }
    }

    fun forVirtualDiskCreated(fileName: String, sizeMb: Int, fullPath: String): StatusEvent {
        return StatusEvent(
            title = "Virtual Disk Created",
            shortMessage = "Created $sizeMb MB blank boot disk ($fileName).",
            detailedMessage = "Created $sizeMb MB MBR-formatted disk image ($fileName) at $fullPath.",
            isSuccess = true
        )
    }

    fun classifyUsbPermission(rawMessage: String): StatusEvent {
        val lower = rawMessage.lowercase()
        val granted = lower.contains("granted") && !lower.contains("denied")
        return if (granted) {
            val devicePart = rawMessage
                .substringAfter("for ", "")
                .trim()
                .ifBlank { "USB device" }
            StatusEvent(
                title = "USB Access Granted",
                shortMessage = "Ready to use $devicePart.",
                detailedMessage = rawMessage,
                isSuccess = true
            )
        } else {
            StatusEvent(
                title = "USB Access Denied",
                shortMessage = "USB hardware permission was declined. Tap Grant USB to retry.",
                detailedMessage = rawMessage,
                isSuccess = false
            )
        }
    }

    fun classifyAppStatus(rawMessage: String): StatusEvent {
        val lower = rawMessage.lowercase()
        val isError = listOf(
            "failed", "denied", "error", "unavailable", "required",
            "warning", "unable", "cannot", "mismatch", "timeout"
        ).any { lower.contains(it) }

        val title = when {
            lower.contains("saved diagnostics log") -> "Diagnostics Log Saved"
            lower.contains("diagnostics log") && isError -> "Log Save Failed"
            lower.contains("log share") -> "Log Share Failed"
            lower.contains("mirror") && isError -> "Mirror Sync Issue"
            lower.contains("synced") && lower.contains("builds") -> "Mirrors Synced"
            isError -> "Action Failed"
            else -> "Operation Complete"
        }

        val shortMessage = when {
            lower.contains("saved diagnostics log") -> {
                val sizePart = rawMessage.substringAfter("(", "").substringBefore(")", "")
                if (sizePart.isNotBlank()) "Diagnostics report saved ($sizePart)." else "Diagnostics report saved."
            }
            else -> conciseFirstSentence(rawMessage)
        }

        return StatusEvent(
            title = title,
            shortMessage = shortMessage,
            detailedMessage = rawMessage,
            isSuccess = !isError
        )
    }

    fun classifyIsoStatus(rawMessage: String): StatusEvent {
        val lower = rawMessage.lowercase()
        val isError = listOf("failed", "error", "unable", "cannot", "mismatch", "denied").any { lower.contains(it) }
        val title = when {
            lower.contains("checksum") -> if (isError) "Checksum Failed" else "Checksums Verified"
            lower.contains("downloaded ") -> "ISO Download Complete"
            lower.contains("mini-os") -> if (isError) "Mini-OS Error" else "Mini-OS Ready"
            isError -> "Download Failed"
            else -> "ISO Ready"
        }
        return StatusEvent(
            title = title,
            shortMessage = conciseFirstSentence(rawMessage),
            detailedMessage = rawMessage,
            isSuccess = !isError
        )
    }

    fun classifyDownloadNotice(notice: DownloadCompletionNotice): StatusEvent {
        return StatusEvent(
            title = notice.title,
            shortMessage = notice.shortMessage.ifBlank { notice.message },
            detailedMessage = notice.detailedMessage.ifBlank { notice.message },
            isSuccess = notice.isSuccess
        )
    }

    private fun conciseFirstSentence(text: String): String {
        val trimmed = text.trim()
        if (trimmed.length <= 140 && !trimmed.contains('\n')) return trimmed
        val firstLine = trimmed.lineSequence().firstOrNull { it.isNotBlank() }?.trim() ?: trimmed
        return if (firstLine.length <= 160) firstLine else firstLine.take(157).trimEnd() + "..."
    }
}
