package com.example.root

enum class GadgetBackend(val label: String) {
    CONFIGFS("Linux ConfigFS USB Gadget"),
    LEGACY_ANDROID_USB("Legacy android_usb Mass Storage"),
    NONE("No USB Mass Storage Gadget Interface Found")
}

data class RootProbeResult(
    val isRooted: Boolean = false,
    val suBinaryPath: String? = null,
    val suImplementationHint: String = "Unknown",
    val rootActionGuidance: String? = null,
    val detectedRootManagerPkg: String? = null,
    val detectedRootManagerName: String? = null,
    val uidOutput: String = "Not probed",
    val selinuxMode: String = "Unknown",
    val gadgetBackend: GadgetBackend = GadgetBackend.NONE,
    val gadgetRootPath: String? = null,
    val activeGadgetName: String? = null,
    val isGadgetBound: Boolean = false,
    val udcName: String? = null,
    val udcState: String = "Unknown",
    val lunPaths: List<String> = emptyList(),
    val activeUsbConfig: String = "Unknown",
    val activeMountedFile: String? = null,
    val activeCdromMode: Boolean = false,
    val activeReadOnly: Boolean = true,
    val diagnosticsLog: List<String> = emptyList()
)

data class StagedBootImage(
    val name: String,
    val absolutePath: String,
    val sizeBytes: Long
)

data class GadgetMountRequest(
    val backingFilePath: String,
    val cdromMode: Boolean,
    val readOnly: Boolean,
    val removable: Boolean = true
)
