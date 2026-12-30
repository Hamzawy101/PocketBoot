package com.example.usb

import java.util.Locale

enum class OsPlatform(val label: String, val shortLabel: String) {
    LINUX("Linux", "Linux"),
    ANDROID("Android OS", "Android")
}

enum class OsPlatformFilter(val label: String) {
    ALL("All OS"),
    LINUX("Linux"),
    ANDROID("Android")
}

enum class CpuArchitecture(val label: String, val shortLabel: String) {
    ANY("Any Architecture", "Any"),
    X86_64("x86_64 (64-bit PC)", "x86_64"),
    I386("i386 / i686 (32-bit Legacy)", "32-bit"),
    AARCH64("aarch64 (ARM64)", "ARM64")
}

enum class RamRequirementTier(
    val label: String,
    val shortLabel: String,
    val maxAvailableMb: Int
) {
    ULTRA_LOW("Ultra-Low (< 512 MB)", "< 512 MB", 512),
    LOW("Low (512 MB – 1 GB)", "512M–1G", 1024),
    MODERATE("Moderate (2 GB)", "2 GB", 2048),
    STANDARD("Standard (4 GB+)", "4 GB+", 4096)
}

enum class DistroCategory(val label: String, val shortLabel: String) {
    BEGINNER("Beginner Friendly", "Beginner"),
    LIGHTWEIGHT("Lightweight / Old PC", "Lightweight"),
    RESCUE("Rescue & Partition Tools", "Rescue"),
    PRIVACY("Privacy & Security", "Security"),
    POWER_ROLLING("Power / Rolling", "Power/Rolling"),
    SERVER_NETBOOT("Server / Netboot", "Server/Net"),
    ANDROID_DESKTOP("Android Desktop / Tablet", "Android PC"),
    ANDROID_TV("Android TV / Media", "Android TV")
}

enum class DesktopEnvironmentChoice(val label: String, val shortLabel: String) {
    ANY("Any Desktop", "Any"),
    XFCE("Xfce", "Xfce"),
    LXQT_LXDE("LXQt / LXDE / Openbox", "LXQt/LXDE"),
    WINDOW_MANAGER("IceWM / Fluxbox / FLWM", "Window Mgr"),
    CINNAMON_MATE("Cinnamon / MATE", "Cinnamon/MATE"),
    GNOME("GNOME", "GNOME"),
    KDE_PLASMA("KDE Plasma", "KDE"),
    MINIMAL_CLI("Minimal / Text CLI", "CLI / Text"),
    ANDROID_DESKTOP("Android Desktop UI", "Taskbar UI"),
    ANDROID_STOCK("Android AOSP / Tablet", "AOSP UI"),
    ANDROID_TV("Android TV Leanback", "TV UI")
}

enum class BootFirmwareSupport(val label: String, val shortLabel: String) {
    ANY("Any Firmware", "Any"),
    LEGACY_BIOS("Legacy BIOS (CSM)", "Legacy BIOS"),
    UEFI_64("UEFI 64-bit", "UEFI 64"),
    UEFI_IA32("UEFI IA32 (32-bit)", "UEFI 32-bit")
}

enum class PcHardwarePreset(
    val label: String,
    val subtitle: String,
    val platformFilter: OsPlatformFilter,
    val architecture: CpuArchitecture,
    val ramTier: RamRequirementTier,
    val firmware: BootFirmwareSupport,
    val preferredCategories: Set<DistroCategory>,
    val preferredDesktop: DesktopEnvironmentChoice,
    val requirePersistence: Boolean,
    val requireLowRamRescue: Boolean
) {
    CUSTOM(
        label = "Custom Setup",
        subtitle = "Pick specs manually",
        platformFilter = OsPlatformFilter.ALL,
        architecture = CpuArchitecture.ANY,
        ramTier = RamRequirementTier.STANDARD,
        firmware = BootFirmwareSupport.ANY,
        preferredCategories = emptySet(),
        preferredDesktop = DesktopEnvironmentChoice.ANY,
        requirePersistence = false,
        requireLowRamRescue = false
    ),
    LEGACY_NETBOOK_32(
        label = "32-bit Old PC",
        subtitle = "Classmate PC / Netbook",
        platformFilter = OsPlatformFilter.ALL,
        architecture = CpuArchitecture.I386,
        ramTier = RamRequirementTier.LOW,
        firmware = BootFirmwareSupport.LEGACY_BIOS,
        preferredCategories = setOf(DistroCategory.LIGHTWEIGHT),
        preferredDesktop = DesktopEnvironmentChoice.ANY,
        requirePersistence = false,
        requireLowRamRescue = false
    ),
    EVERYDAY_LAPTOP(
        label = "Everyday Laptop",
        subtitle = "2–4 GB • Simple & fast",
        platformFilter = OsPlatformFilter.LINUX,
        architecture = CpuArchitecture.X86_64,
        ramTier = RamRequirementTier.MODERATE,
        firmware = BootFirmwareSupport.ANY,
        preferredCategories = setOf(DistroCategory.BEGINNER, DistroCategory.LIGHTWEIGHT),
        preferredDesktop = DesktopEnvironmentChoice.XFCE,
        requirePersistence = false,
        requireLowRamRescue = false
    ),
    MODERN_WORKSTATION(
        label = "Modern Desktop",
        subtitle = "4 GB+ • Full polished UI",
        platformFilter = OsPlatformFilter.LINUX,
        architecture = CpuArchitecture.X86_64,
        ramTier = RamRequirementTier.STANDARD,
        firmware = BootFirmwareSupport.UEFI_64,
        preferredCategories = setOf(DistroCategory.BEGINNER, DistroCategory.POWER_ROLLING),
        preferredDesktop = DesktopEnvironmentChoice.ANY,
        requirePersistence = false,
        requireLowRamRescue = false
    ),
    ANDROID_PC_TABLET(
        label = "Android PC / Tablet",
        subtitle = "Bliss / Android-x86 / PrimeOS",
        platformFilter = OsPlatformFilter.ANDROID,
        architecture = CpuArchitecture.ANY,
        ramTier = RamRequirementTier.MODERATE,
        firmware = BootFirmwareSupport.ANY,
        preferredCategories = setOf(DistroCategory.ANDROID_DESKTOP),
        preferredDesktop = DesktopEnvironmentChoice.ANY,
        requirePersistence = false,
        requireLowRamRescue = false
    ),
    ARM64_DEVICE(
        label = "ARM64 Device",
        subtitle = "aarch64 UEFI / RPi / SBC",
        platformFilter = OsPlatformFilter.ALL,
        architecture = CpuArchitecture.AARCH64,
        ramTier = RamRequirementTier.MODERATE,
        firmware = BootFirmwareSupport.UEFI_64,
        preferredCategories = emptySet(),
        preferredDesktop = DesktopEnvironmentChoice.ANY,
        requirePersistence = false,
        requireLowRamRescue = false
    ),
    EMERGENCY_RESCUE(
        label = "Emergency Rescue",
        subtitle = "Repair, clone & partition",
        platformFilter = OsPlatformFilter.LINUX,
        architecture = CpuArchitecture.ANY,
        ramTier = RamRequirementTier.LOW,
        firmware = BootFirmwareSupport.ANY,
        preferredCategories = setOf(DistroCategory.RESCUE),
        preferredDesktop = DesktopEnvironmentChoice.ANY,
        requirePersistence = false,
        requireLowRamRescue = true
    )
}

data class DistroCatalogEntry(
    val id: String,
    val name: String,
    val edition: String,
    val version: String,
    val fileName: String,
    val url: String,
    val checksumUrl: String? = null,
    val expectedSha256: String? = null,
    val approxSizeBytes: Long,
    val approxSizeLabel: String,
    val architecture: CpuArchitecture,
    val minRamMb: Int,
    val recommendedRamMb: Int,
    val categories: Set<DistroCategory>,
    val desktop: DesktopEnvironmentChoice,
    val firmwareSupport: Set<BootFirmwareSupport>,
    val supportsPersistence: Boolean,
    val isLowRamRescue: Boolean,
    val summary: String,
    val homepageUrl: String,
    val platform: OsPlatform = OsPlatform.LINUX,
    val familyId: String = name.lowercase(Locale.US).replace(Regex("[^a-z0-9]+"), "_").trim('_'),
    val familyDisplayName: String = name,
    val repoName: String = inferRepoLabel(url),
    val androidVersionLabel: String? = null,
    val androidApiRank: Int = 0,
    val isMirrorDiscovered: Boolean = false
) {
    fun toDownloadableEntry(): DownloadableIsoEntry = DownloadableIsoEntry(
        id = id,
        title = "$name $version ($edition)",
        subtitle = summary,
        fileName = fileName,
        url = url,
        approxSizeLabel = approxSizeLabel,
        architecture = architecture.shortLabel,
        checksumUrl = checksumUrl,
        expectedSha256 = expectedSha256,
        approxSizeBytes = approxSizeBytes
    )
}

private fun inferRepoLabel(url: String): String {
    val lower = url.lowercase(Locale.US)
    return when {
        "releases.ubuntu.com" in lower -> "Canonical Releases"
        "cdimage.ubuntu.com" in lower -> "Ubuntu CDImage"
        "cdimage.debian.org" in lower -> "Debian CD Archive"
        "fedoraproject.org" in lower -> "Fedora Project"
        "mirrors.kernel.org/linuxmint" in lower -> "Kernel.org Mint Mirror"
        "mirrors.kernel.org/zorin" in lower -> "Kernel.org Zorin Mirror"
        "pkgbuild.com" in lower -> "Arch Official Mirror"
        "alpinelinux.org" in lower -> "Alpine CDN"
        "sourceforge.net/projects/blissos-x86" in lower -> "SourceForge BlissOS"
        "sourceforge.net/projects/android-x86" in lower -> "SourceForge Android-x86"
        "sourceforge.net/projects/primeos" in lower -> "SourceForge PrimeOS"
        "sourceforge.net/projects/lineageos-tv-x86" in lower -> "SourceForge LineageOS-TV"
        "sourceforge.net/projects/mx-linux" in lower -> "SourceForge MX Linux"
        "sourceforge.net/projects/antix-linux" in lower -> "SourceForge antiX"
        "sourceforge.net/projects/gparted" in lower -> "SourceForge GParted"
        "sourceforge.net/projects/clonezilla" in lower -> "SourceForge Clonezilla"
        "sourceforge.net/projects/systemrescuecd" in lower -> "SourceForge SystemRescue"
        "sourceforge.net/projects/q4os" in lower -> "SourceForge Q4OS"
        "mirrorservice.org/sites/tinycorelinux" in lower -> "TinyCore MirrorService"
        "pop-os.org" in lower -> "System76 Pop!_OS"
        "opensuse.org" in lower -> "openSUSE Mirrors"
        "kali.org" in lower -> "Kali CDImage"
        "github.com/rescuezilla" in lower -> "GitHub Rescuezilla"
        "download.manjaro.org" in lower -> "Manjaro CDN"
        "endeavouros" in lower -> "EndeavourOS Mirror"
        "nixos.org" in lower -> "NixOS Channels CDN"
        "tails.net" in lower -> "Tails Official CDN"
        "netboot.xyz" in lower -> "netboot.xyz CDN"
        "fydeos" in lower -> "FydeOS Portal"
        "konstakang" in lower -> "KonstaKANG Repo"
        "puppylinux" in lower || "ibiblio.org" in lower -> "Puppy Linux Ibiblio"
        else -> "Upstream Mirror"
    }
}

data class WizardFilterCriteria(
    val preset: PcHardwarePreset = PcHardwarePreset.CUSTOM,
    val platformFilter: OsPlatformFilter = OsPlatformFilter.ALL,
    val architecture: CpuArchitecture = CpuArchitecture.ANY,
    val ramTier: RamRequirementTier = RamRequirementTier.STANDARD,
    val firmware: BootFirmwareSupport = BootFirmwareSupport.ANY,
    val categories: Set<DistroCategory> = emptySet(),
    val desktop: DesktopEnvironmentChoice = DesktopEnvironmentChoice.ANY,
    val requirePersistence: Boolean = false,
    val requireLowRamRescue: Boolean = false,
    val searchQuery: String = "",
    val showAllFallback: Boolean = false
)

data class DistroMatchResult(
    val entry: DistroCatalogEntry,
    val score: Int,
    val isStrictMatch: Boolean,
    val matchReasons: List<String>,
    val warnings: List<String>
)

data class OsFamilyGroup(
    val familyId: String,
    val familyName: String,
    val platform: OsPlatform,
    val versionSpan: String,
    val repoSources: List<String>,
    val architectures: List<CpuArchitecture>,
    val matches: List<DistroMatchResult>,
    val strictCount: Int,
    val bestScore: Int,
    val hasExactMatch: Boolean
)

object LinuxDistroCatalog {

    val curatedEntries: List<DistroCatalogEntry> = listOf(
        // =========================================================================
        // LINUX DISTRIBUTIONS — GROUPED BY FAMILY ACROSS MAINTAINED REPOSITORIES
        // =========================================================================

        // --- Ubuntu Family (Canonical Releases & Ubuntu CDImage Flavors) ---
        DistroCatalogEntry(
            id = "ubuntu_noble_desktop",
            name = "Ubuntu LTS",
            edition = "Desktop (GNOME)",
            version = "24.04.2",
            fileName = "ubuntu-24.04.2-desktop-amd64.iso",
            url = "https://releases.ubuntu.com/24.04/ubuntu-24.04.2-desktop-amd64.iso",
            checksumUrl = "https://releases.ubuntu.com/24.04/SHA256SUMS",
            approxSizeBytes = 6_300_000_000L,
            approxSizeLabel = "~5.9 GB",
            architecture = CpuArchitecture.X86_64,
            minRamMb = 4096,
            recommendedRamMb = 8192,
            categories = setOf(DistroCategory.BEGINNER),
            desktop = DesktopEnvironmentChoice.GNOME,
            firmwareSupport = setOf(BootFirmwareSupport.LEGACY_BIOS, BootFirmwareSupport.UEFI_64),
            supportsPersistence = true,
            isLowRamRescue = false,
            summary = "Industry-standard Ubuntu LTS desktop with broad hardware & casper-rw persistence support.",
            homepageUrl = "https://ubuntu.com/",
            familyId = "ubuntu",
            familyDisplayName = "Ubuntu"
        ),
        DistroCatalogEntry(
            id = "kubuntu_24_04_amd64",
            name = "Kubuntu LTS",
            edition = "KDE Plasma Desktop",
            version = "24.04.2",
            fileName = "kubuntu-24.04.2-desktop-amd64.iso",
            url = "https://cdimage.ubuntu.com/kubuntu/releases/24.04/release/kubuntu-24.04.2-desktop-amd64.iso",
            checksumUrl = "https://cdimage.ubuntu.com/kubuntu/releases/24.04/release/SHA256SUMS",
            approxSizeBytes = 4_400_000_000L,
            approxSizeLabel = "~4.1 GB",
            architecture = CpuArchitecture.X86_64,
            minRamMb = 2048,
            recommendedRamMb = 4096,
            categories = setOf(DistroCategory.BEGINNER),
            desktop = DesktopEnvironmentChoice.KDE_PLASMA,
            firmwareSupport = setOf(BootFirmwareSupport.LEGACY_BIOS, BootFirmwareSupport.UEFI_64),
            supportsPersistence = true,
            isLowRamRescue = false,
            summary = "Official Ubuntu flavor with customizable KDE Plasma desktop and Discover app store.",
            homepageUrl = "https://kubuntu.org/",
            familyId = "ubuntu",
            familyDisplayName = "Ubuntu"
        ),
        DistroCatalogEntry(
            id = "xubuntu_24_04_amd64",
            name = "Xubuntu LTS",
            edition = "Xfce Desktop",
            version = "24.04.2",
            fileName = "xubuntu-24.04.2-desktop-amd64.iso",
            url = "https://cdimage.ubuntu.com/xubuntu/releases/24.04/release/xubuntu-24.04.2-desktop-amd64.iso",
            checksumUrl = "https://cdimage.ubuntu.com/xubuntu/releases/24.04/release/SHA256SUMS",
            approxSizeBytes = 4_100_000_000L,
            approxSizeLabel = "~3.8 GB",
            architecture = CpuArchitecture.X86_64,
            minRamMb = 1536,
            recommendedRamMb = 2048,
            categories = setOf(DistroCategory.LIGHTWEIGHT, DistroCategory.BEGINNER),
            desktop = DesktopEnvironmentChoice.XFCE,
            firmwareSupport = setOf(BootFirmwareSupport.LEGACY_BIOS, BootFirmwareSupport.UEFI_64),
            supportsPersistence = true,
            isLowRamRescue = false,
            summary = "Clean Xfce Ubuntu LTS desktop combining low memory overhead with full APT/Snap ecosystem.",
            homepageUrl = "https://xubuntu.org/",
            familyId = "ubuntu",
            familyDisplayName = "Ubuntu"
        ),
        DistroCatalogEntry(
            id = "lubuntu_24_04_amd64",
            name = "Lubuntu LTS",
            edition = "LXQt Desktop (Low RAM)",
            version = "24.04.2",
            fileName = "lubuntu-24.04.2-desktop-amd64.iso",
            url = "https://cdimage.ubuntu.com/lubuntu/releases/24.04/release/lubuntu-24.04.2-desktop-amd64.iso",
            checksumUrl = "https://cdimage.ubuntu.com/lubuntu/releases/24.04/release/SHA256SUMS",
            approxSizeBytes = 3_200_000_000L,
            approxSizeLabel = "~3.0 GB",
            architecture = CpuArchitecture.X86_64,
            minRamMb = 1024,
            recommendedRamMb = 2048,
            categories = setOf(DistroCategory.LIGHTWEIGHT, DistroCategory.BEGINNER),
            desktop = DesktopEnvironmentChoice.LXQT_LXDE,
            firmwareSupport = setOf(BootFirmwareSupport.LEGACY_BIOS, BootFirmwareSupport.UEFI_64),
            supportsPersistence = true,
            isLowRamRescue = false,
            summary = "Official Ubuntu flavor using lightweight LXQt—ideal for 1–2 GB laptops with casper-rw persistence.",
            homepageUrl = "https://lubuntu.me/",
            familyId = "ubuntu",
            familyDisplayName = "Ubuntu"
        ),
        DistroCatalogEntry(
            id = "ubuntu_mate_24_04_amd64",
            name = "Ubuntu MATE LTS",
            edition = "MATE Desktop",
            version = "24.04.2",
            fileName = "ubuntu-mate-24.04.2-desktop-amd64.iso",
            url = "https://cdimage.ubuntu.com/ubuntu-mate/releases/24.04/release/ubuntu-mate-24.04.2-desktop-amd64.iso",
            checksumUrl = "https://cdimage.ubuntu.com/ubuntu-mate/releases/24.04/release/SHA256SUMS",
            approxSizeBytes = 4_200_000_000L,
            approxSizeLabel = "~3.9 GB",
            architecture = CpuArchitecture.X86_64,
            minRamMb = 1536,
            recommendedRamMb = 4096,
            categories = setOf(DistroCategory.BEGINNER, DistroCategory.LIGHTWEIGHT),
            desktop = DesktopEnvironmentChoice.CINNAMON_MATE,
            firmwareSupport = setOf(BootFirmwareSupport.LEGACY_BIOS, BootFirmwareSupport.UEFI_64),
            supportsPersistence = true,
            isLowRamRescue = false,
            summary = "Classic desktop metaphor with MATE tweaks and hardware-friendly responsiveness.",
            homepageUrl = "https://ubuntu-mate.org/",
            familyId = "ubuntu",
            familyDisplayName = "Ubuntu"
        ),
        DistroCatalogEntry(
            id = "ubuntu_noble_server_x64",
            name = "Ubuntu Server LTS",
            edition = "Live Server x86_64 (CLI)",
            version = "24.04.2",
            fileName = "ubuntu-24.04.2-live-server-amd64.iso",
            url = "https://releases.ubuntu.com/24.04/ubuntu-24.04.2-live-server-amd64.iso",
            checksumUrl = "https://releases.ubuntu.com/24.04/SHA256SUMS",
            approxSizeBytes = 2_800_000_000L,
            approxSizeLabel = "~2.6 GB",
            architecture = CpuArchitecture.X86_64,
            minRamMb = 1024,
            recommendedRamMb = 2048,
            categories = setOf(DistroCategory.SERVER_NETBOOT, DistroCategory.POWER_ROLLING),
            desktop = DesktopEnvironmentChoice.MINIMAL_CLI,
            firmwareSupport = setOf(BootFirmwareSupport.LEGACY_BIOS, BootFirmwareSupport.UEFI_64),
            supportsPersistence = false,
            isLowRamRescue = false,
            summary = "Canonical Subiquity server installer with ZFS, LVM, SSH, and cloud-init support.",
            homepageUrl = "https://ubuntu.com/download/server",
            familyId = "ubuntu",
            familyDisplayName = "Ubuntu"
        ),
        DistroCatalogEntry(
            id = "ubuntu_server_arm64",
            name = "Ubuntu Server LTS",
            edition = "Live Server ARM64",
            version = "24.04.2",
            fileName = "ubuntu-24.04.2-live-server-arm64.iso",
            url = "https://cdimage.ubuntu.com/releases/24.04/release/ubuntu-24.04.2-live-server-arm64.iso",
            checksumUrl = "https://cdimage.ubuntu.com/releases/24.04/release/SHA256SUMS",
            approxSizeBytes = 2_800_000_000L,
            approxSizeLabel = "~2.6 GB",
            architecture = CpuArchitecture.AARCH64,
            minRamMb = 1024,
            recommendedRamMb = 2048,
            categories = setOf(DistroCategory.SERVER_NETBOOT, DistroCategory.BEGINNER),
            desktop = DesktopEnvironmentChoice.MINIMAL_CLI,
            firmwareSupport = setOf(BootFirmwareSupport.UEFI_64),
            supportsPersistence = false,
            isLowRamRescue = false,
            summary = "Canonical Ubuntu 24.04 LTS Server installer for ARM64 workstations and cloud boards.",
            homepageUrl = "https://ubuntu.com/download/server/arm",
            familyId = "ubuntu",
            familyDisplayName = "Ubuntu"
        ),

        // --- Linux Mint Family ---
        DistroCatalogEntry(
            id = "linuxmint_22_1_cinnamon",
            name = "Linux Mint",
            edition = "Cinnamon Edition",
            version = "22.1",
            fileName = "linuxmint-22.1-cinnamon-64bit.iso",
            url = "https://mirrors.kernel.org/linuxmint/stable/22.1/linuxmint-22.1-cinnamon-64bit.iso",
            checksumUrl = "https://mirrors.kernel.org/linuxmint/stable/22.1/sha256sum.txt",
            approxSizeBytes = 3_000_000_000L,
            approxSizeLabel = "~2.8 GB",
            architecture = CpuArchitecture.X86_64,
            minRamMb = 2048,
            recommendedRamMb = 4096,
            categories = setOf(DistroCategory.BEGINNER),
            desktop = DesktopEnvironmentChoice.CINNAMON_MATE,
            firmwareSupport = setOf(BootFirmwareSupport.LEGACY_BIOS, BootFirmwareSupport.UEFI_64),
            supportsPersistence = true,
            isLowRamRescue = false,
            summary = "Flagship Linux Mint desktop with familiar taskbar layout, codecs, and zero telemetry.",
            homepageUrl = "https://linuxmint.com/",
            familyId = "linux_mint",
            familyDisplayName = "Linux Mint"
        ),
        DistroCatalogEntry(
            id = "linuxmint_22_1_xfce",
            name = "Linux Mint",
            edition = "Xfce Edition",
            version = "22.1",
            fileName = "linuxmint-22.1-xfce-64bit.iso",
            url = "https://mirrors.kernel.org/linuxmint/stable/22.1/linuxmint-22.1-xfce-64bit.iso",
            checksumUrl = "https://mirrors.kernel.org/linuxmint/stable/22.1/sha256sum.txt",
            approxSizeBytes = 2_900_000_000L,
            approxSizeLabel = "~2.7 GB",
            architecture = CpuArchitecture.X86_64,
            minRamMb = 2048,
            recommendedRamMb = 4096,
            categories = setOf(DistroCategory.BEGINNER, DistroCategory.LIGHTWEIGHT),
            desktop = DesktopEnvironmentChoice.XFCE,
            firmwareSupport = setOf(BootFirmwareSupport.LEGACY_BIOS, BootFirmwareSupport.UEFI_64),
            supportsPersistence = true,
            isLowRamRescue = false,
            summary = "Beginner-favorite Linux Mint with lightweight Xfce desktop and Update Manager.",
            homepageUrl = "https://linuxmint.com/",
            familyId = "linux_mint",
            familyDisplayName = "Linux Mint"
        ),
        DistroCatalogEntry(
            id = "linuxmint_22_1_mate",
            name = "Linux Mint",
            edition = "MATE Edition",
            version = "22.1",
            fileName = "linuxmint-22.1-mate-64bit.iso",
            url = "https://mirrors.kernel.org/linuxmint/stable/22.1/linuxmint-22.1-mate-64bit.iso",
            checksumUrl = "https://mirrors.kernel.org/linuxmint/stable/22.1/sha256sum.txt",
            approxSizeBytes = 3_000_000_000L,
            approxSizeLabel = "~2.8 GB",
            architecture = CpuArchitecture.X86_64,
            minRamMb = 2048,
            recommendedRamMb = 4096,
            categories = setOf(DistroCategory.BEGINNER, DistroCategory.LIGHTWEIGHT),
            desktop = DesktopEnvironmentChoice.CINNAMON_MATE,
            firmwareSupport = setOf(BootFirmwareSupport.LEGACY_BIOS, BootFirmwareSupport.UEFI_64),
            supportsPersistence = true,
            isLowRamRescue = false,
            summary = "Classic GNOME 2-style MATE desktop balancing responsiveness and full Mint tools.",
            homepageUrl = "https://linuxmint.com/",
            familyId = "linux_mint",
            familyDisplayName = "Linux Mint"
        ),
        DistroCatalogEntry(
            id = "lmde_6_cinnamon_32",
            name = "Linux Mint LMDE",
            edition = "LMDE 6 Cinnamon (32-bit Legacy)",
            version = "6",
            fileName = "lmde-6-cinnamon-32bit.iso",
            url = "https://mirrors.kernel.org/linuxmint/debian/lmde-6-cinnamon-32bit.iso",
            checksumUrl = "https://mirrors.kernel.org/linuxmint/debian/sha256sum.txt",
            approxSizeBytes = 2_850_000_000L,
            approxSizeLabel = "~2.65 GB",
            architecture = CpuArchitecture.I386,
            minRamMb = 1024,
            recommendedRamMb = 2048,
            categories = setOf(DistroCategory.BEGINNER, DistroCategory.LIGHTWEIGHT),
            desktop = DesktopEnvironmentChoice.CINNAMON_MATE,
            firmwareSupport = setOf(BootFirmwareSupport.LEGACY_BIOS),
            supportsPersistence = true,
            isLowRamRescue = false,
            summary = "Debian-backed Linux Mint edition preserving official 32-bit i386 support for legacy PCs.",
            homepageUrl = "https://linuxmint.com/download_lmde.php",
            familyId = "linux_mint",
            familyDisplayName = "Linux Mint"
        ),

        // --- Debian Family ---
        DistroCatalogEntry(
            id = "debian_netinst_amd64",
            name = "Debian 12 Bookworm",
            edition = "64-bit Netinst",
            version = "12.11.0",
            fileName = "debian-12.11.0-amd64-netinst.iso",
            url = "https://cdimage.debian.org/cdimage/archive/12.11.0/amd64/iso-cd/debian-12.11.0-amd64-netinst.iso",
            checksumUrl = "https://cdimage.debian.org/cdimage/archive/12.11.0/amd64/iso-cd/SHA256SUMS",
            approxSizeBytes = 665_000_000L,
            approxSizeLabel = "~635 MB",
            architecture = CpuArchitecture.X86_64,
            minRamMb = 512,
            recommendedRamMb = 2048,
            categories = setOf(DistroCategory.POWER_ROLLING, DistroCategory.SERVER_NETBOOT),
            desktop = DesktopEnvironmentChoice.ANY,
            firmwareSupport = setOf(BootFirmwareSupport.LEGACY_BIOS, BootFirmwareSupport.UEFI_64),
            supportsPersistence = false,
            isLowRamRescue = true,
            summary = "Minimal hybrid Debian installer letting you pick GNOME, KDE, Xfce, LXQt, or headless server.",
            homepageUrl = "https://www.debian.org/",
            familyId = "debian",
            familyDisplayName = "Debian"
        ),
        DistroCatalogEntry(
            id = "debian_12_i386_netinst",
            name = "Debian 12 Bookworm",
            edition = "32-bit Netinst",
            version = "12.11.0",
            fileName = "debian-12.11.0-i386-netinst.iso",
            url = "https://cdimage.debian.org/cdimage/archive/12.11.0/i386/iso-cd/debian-12.11.0-i386-netinst.iso",
            checksumUrl = "https://cdimage.debian.org/cdimage/archive/12.11.0/i386/iso-cd/SHA256SUMS",
            approxSizeBytes = 680_000_000L,
            approxSizeLabel = "~650 MB",
            architecture = CpuArchitecture.I386,
            minRamMb = 256,
            recommendedRamMb = 512,
            categories = setOf(DistroCategory.LIGHTWEIGHT, DistroCategory.SERVER_NETBOOT),
            desktop = DesktopEnvironmentChoice.LXQT_LXDE,
            firmwareSupport = setOf(BootFirmwareSupport.LEGACY_BIOS, BootFirmwareSupport.UEFI_IA32),
            supportsPersistence = false,
            isLowRamRescue = true,
            summary = "Rock-solid official Debian 32-bit network installer supporting LXDE, Xfce, or minimal server.",
            homepageUrl = "https://www.debian.org/",
            familyId = "debian",
            familyDisplayName = "Debian"
        ),
        DistroCatalogEntry(
            id = "debian_12_arm64_netinst",
            name = "Debian 12 Bookworm",
            edition = "ARM64 Netinst",
            version = "12.11.0",
            fileName = "debian-12.11.0-arm64-netinst.iso",
            url = "https://cdimage.debian.org/cdimage/archive/12.11.0/arm64/iso-cd/debian-12.11.0-arm64-netinst.iso",
            checksumUrl = "https://cdimage.debian.org/cdimage/archive/12.11.0/arm64/iso-cd/SHA256SUMS",
            approxSizeBytes = 590_000_000L,
            approxSizeLabel = "~560 MB",
            architecture = CpuArchitecture.AARCH64,
            minRamMb = 512,
            recommendedRamMb = 2048,
            categories = setOf(DistroCategory.SERVER_NETBOOT, DistroCategory.POWER_ROLLING),
            desktop = DesktopEnvironmentChoice.ANY,
            firmwareSupport = setOf(BootFirmwareSupport.UEFI_64),
            supportsPersistence = false,
            isLowRamRescue = false,
            summary = "Official Debian ARM64 UEFI network installer with full desktop or headless server tasks.",
            homepageUrl = "https://www.debian.org/",
            familyId = "debian",
            familyDisplayName = "Debian"
        ),
        DistroCatalogEntry(
            id = "debian_12_live_xfce_x64",
            name = "Debian Live",
            edition = "Xfce Live Hybrid (amd64)",
            version = "12.11.0",
            fileName = "debian-live-12.11.0-amd64-xfce.iso",
            url = "https://cdimage.debian.org/cdimage/archive/12.11.0-live/amd64/iso-hybrid/debian-live-12.11.0-amd64-xfce.iso",
            checksumUrl = "https://cdimage.debian.org/cdimage/archive/12.11.0-live/amd64/iso-hybrid/SHA256SUMS",
            approxSizeBytes = 3_250_000_000L,
            approxSizeLabel = "~3.0 GB",
            architecture = CpuArchitecture.X86_64,
            minRamMb = 1024,
            recommendedRamMb = 2048,
            categories = setOf(DistroCategory.BEGINNER, DistroCategory.LIGHTWEIGHT),
            desktop = DesktopEnvironmentChoice.XFCE,
            firmwareSupport = setOf(BootFirmwareSupport.LEGACY_BIOS, BootFirmwareSupport.UEFI_64),
            supportsPersistence = true,
            isLowRamRescue = false,
            summary = "Official Debian Live desktop with Calamares graphical installer and zero bloat.",
            homepageUrl = "https://www.debian.org/CD/live/",
            familyId = "debian",
            familyDisplayName = "Debian"
        ),

        // --- Fedora Family ---
        DistroCatalogEntry(
            id = "fedora_43_workstation_x64",
            name = "Fedora",
            edition = "Workstation Live (GNOME)",
            version = "43",
            fileName = "Fedora-Workstation-Live-43-1.6.x86_64.iso",
            url = "https://dl.fedoraproject.org/pub/fedora/linux/releases/43/Workstation/x86_64/iso/Fedora-Workstation-Live-43-1.6.x86_64.iso",
            checksumUrl = "https://dl.fedoraproject.org/pub/fedora/linux/releases/43/Workstation/x86_64/iso/Fedora-Workstation-43-1.6-x86_64-CHECKSUM",
            approxSizeBytes = 2_600_000_000L,
            approxSizeLabel = "~2.4 GB",
            architecture = CpuArchitecture.X86_64,
            minRamMb = 2048,
            recommendedRamMb = 4096,
            categories = setOf(DistroCategory.BEGINNER, DistroCategory.POWER_ROLLING),
            desktop = DesktopEnvironmentChoice.GNOME,
            firmwareSupport = setOf(BootFirmwareSupport.LEGACY_BIOS, BootFirmwareSupport.UEFI_64),
            supportsPersistence = false,
            isLowRamRescue = false,
            summary = "Vanilla GNOME desktop with latest Linux kernel, PipeWire, and Wayland defaults.",
            homepageUrl = "https://fedoraproject.org/",
            familyId = "fedora",
            familyDisplayName = "Fedora"
        ),
        DistroCatalogEntry(
            id = "fedora_43_kde_x64",
            name = "Fedora Spin",
            edition = "KDE Plasma Desktop",
            version = "43",
            fileName = "Fedora-KDE-Live-x86_64-43-1.6.iso",
            url = "https://dl.fedoraproject.org/pub/fedora/linux/releases/43/Spins/x86_64/iso/Fedora-KDE-Live-x86_64-43-1.6.iso",
            checksumUrl = "https://dl.fedoraproject.org/pub/fedora/linux/releases/43/Spins/x86_64/iso/Fedora-Spins-43-1.6-x86_64-CHECKSUM",
            approxSizeBytes = 2_750_000_000L,
            approxSizeLabel = "~2.55 GB",
            architecture = CpuArchitecture.X86_64,
            minRamMb = 2048,
            recommendedRamMb = 4096,
            categories = setOf(DistroCategory.BEGINNER, DistroCategory.POWER_ROLLING),
            desktop = DesktopEnvironmentChoice.KDE_PLASMA,
            firmwareSupport = setOf(BootFirmwareSupport.LEGACY_BIOS, BootFirmwareSupport.UEFI_64),
            supportsPersistence = false,
            isLowRamRescue = false,
            summary = "First-class Wayland KDE Plasma spin backed by Fedora's rapid kernel cadence.",
            homepageUrl = "https://fedoraproject.org/spins/kde",
            familyId = "fedora",
            familyDisplayName = "Fedora"
        ),
        DistroCatalogEntry(
            id = "fedora_43_xfce_x64",
            name = "Fedora Spin",
            edition = "Xfce Lightweight Spin",
            version = "43",
            fileName = "Fedora-Xfce-Live-x86_64-43-1.6.iso",
            url = "https://dl.fedoraproject.org/pub/fedora/linux/releases/43/Spins/x86_64/iso/Fedora-Xfce-Live-x86_64-43-1.6.iso",
            checksumUrl = "https://dl.fedoraproject.org/pub/fedora/linux/releases/43/Spins/x86_64/iso/Fedora-Spins-43-1.6-x86_64-CHECKSUM",
            approxSizeBytes = 1_900_000_000L,
            approxSizeLabel = "~1.75 GB",
            architecture = CpuArchitecture.X86_64,
            minRamMb = 1024,
            recommendedRamMb = 2048,
            categories = setOf(DistroCategory.LIGHTWEIGHT, DistroCategory.POWER_ROLLING),
            desktop = DesktopEnvironmentChoice.XFCE,
            firmwareSupport = setOf(BootFirmwareSupport.LEGACY_BIOS, BootFirmwareSupport.UEFI_64),
            supportsPersistence = false,
            isLowRamRescue = false,
            summary = "Snappy Xfce desktop on modern Fedora packages for older laptops.",
            homepageUrl = "https://fedoraproject.org/spins/xfce",
            familyId = "fedora",
            familyDisplayName = "Fedora"
        ),
        DistroCatalogEntry(
            id = "fedora_43_workstation_arm64",
            name = "Fedora",
            edition = "Workstation ARM64",
            version = "43",
            fileName = "Fedora-Workstation-Live-43-1.6.aarch64.iso",
            url = "https://dl.fedoraproject.org/pub/fedora/linux/releases/43/Workstation/aarch64/iso/Fedora-Workstation-Live-43-1.6.aarch64.iso",
            checksumUrl = "https://dl.fedoraproject.org/pub/fedora/linux/releases/43/Workstation/aarch64/iso/Fedora-Workstation-43-1.6-aarch64-CHECKSUM",
            approxSizeBytes = 2_500_000_000L,
            approxSizeLabel = "~2.3 GB",
            architecture = CpuArchitecture.AARCH64,
            minRamMb = 2048,
            recommendedRamMb = 4096,
            categories = setOf(DistroCategory.BEGINNER, DistroCategory.POWER_ROLLING),
            desktop = DesktopEnvironmentChoice.GNOME,
            firmwareSupport = setOf(BootFirmwareSupport.UEFI_64),
            supportsPersistence = false,
            isLowRamRescue = false,
            summary = "Full Fedora GNOME Live workstation image for UEFI ARM64 laptops and dev kits.",
            homepageUrl = "https://fedoraproject.org/",
            familyId = "fedora",
            familyDisplayName = "Fedora"
        ),
        DistroCatalogEntry(
            id = "fedora_43_server_x64",
            name = "Fedora",
            edition = "Server Netinst (x86_64)",
            version = "43",
            fileName = "Fedora-Server-netinst-x86_64-43-1.6.iso",
            url = "https://dl.fedoraproject.org/pub/fedora/linux/releases/43/Server/x86_64/iso/Fedora-Server-netinst-x86_64-43-1.6.iso",
            checksumUrl = "https://dl.fedoraproject.org/pub/fedora/linux/releases/43/Server/x86_64/iso/Fedora-Server-43-1.6-x86_64-CHECKSUM",
            approxSizeBytes = 790_000_000L,
            approxSizeLabel = "~750 MB",
            architecture = CpuArchitecture.X86_64,
            minRamMb = 1024,
            recommendedRamMb = 2048,
            categories = setOf(DistroCategory.SERVER_NETBOOT, DistroCategory.POWER_ROLLING),
            desktop = DesktopEnvironmentChoice.MINIMAL_CLI,
            firmwareSupport = setOf(BootFirmwareSupport.LEGACY_BIOS, BootFirmwareSupport.UEFI_64),
            supportsPersistence = false,
            isLowRamRescue = false,
            summary = "Compact Fedora netinstall image supporting Cockpit web admin, containers, and minimal servers.",
            homepageUrl = "https://fedoraproject.org/server/",
            familyId = "fedora",
            familyDisplayName = "Fedora"
        ),

        // --- MX Linux Family ---
        DistroCatalogEntry(
            id = "mx_linux_25_xfce_x64",
            name = "MX Linux",
            edition = "Xfce 64-bit",
            version = "25.3",
            fileName = "MX-25.3_Xfce_x64.iso",
            url = "https://sourceforge.net/projects/mx-linux/files/Final/Xfce/MX-25.3_Xfce_x64.iso/download",
            checksumUrl = "https://sourceforge.net/projects/mx-linux/files/Final/Xfce/MX-25.3_Xfce_x64.iso.sha256/download",
            approxSizeBytes = 2_450_000_000L,
            approxSizeLabel = "~2.3 GB",
            architecture = CpuArchitecture.X86_64,
            minRamMb = 1024,
            recommendedRamMb = 2048,
            categories = setOf(DistroCategory.BEGINNER, DistroCategory.LIGHTWEIGHT),
            desktop = DesktopEnvironmentChoice.XFCE,
            firmwareSupport = setOf(BootFirmwareSupport.LEGACY_BIOS, BootFirmwareSupport.UEFI_64),
            supportsPersistence = true,
            isLowRamRescue = true,
            summary = "Balanced Debian-based daily driver with rich GUI admin utilities and easy USB persistence.",
            homepageUrl = "https://mxlinux.org/",
            familyId = "mx_linux",
            familyDisplayName = "MX Linux"
        ),
        DistroCatalogEntry(
            id = "mx_linux_25_fluxbox_x64",
            name = "MX Linux",
            edition = "Fluxbox 64-bit",
            version = "25.3",
            fileName = "MX-25.3_fluxbox_x64.iso",
            url = "https://sourceforge.net/projects/mx-linux/files/Final/Fluxbox/MX-25.3_fluxbox_x64.iso/download",
            checksumUrl = "https://sourceforge.net/projects/mx-linux/files/Final/Fluxbox/MX-25.3_fluxbox_x64.iso.sha256/download",
            approxSizeBytes = 1_950_000_000L,
            approxSizeLabel = "~1.8 GB",
            architecture = CpuArchitecture.X86_64,
            minRamMb = 512,
            recommendedRamMb = 1024,
            categories = setOf(DistroCategory.LIGHTWEIGHT),
            desktop = DesktopEnvironmentChoice.WINDOW_MANAGER,
            firmwareSupport = setOf(BootFirmwareSupport.LEGACY_BIOS, BootFirmwareSupport.UEFI_64),
            supportsPersistence = true,
            isLowRamRescue = true,
            summary = "Ultra-snappy Fluxbox window manager edition on top of MX Linux tools for 1 GB PCs.",
            homepageUrl = "https://mxlinux.org/",
            familyId = "mx_linux",
            familyDisplayName = "MX Linux"
        ),
        DistroCatalogEntry(
            id = "mx_linux_23_6_386",
            name = "MX Linux",
            edition = "Xfce 32-bit Legacy",
            version = "23.6",
            fileName = "MX-23.6_386.iso",
            url = "https://sourceforge.net/projects/mx-linux/files/Old/MX-23.6/MX-23.6_386.iso/download",
            checksumUrl = "https://sourceforge.net/projects/mx-linux/files/Old/MX-23.6/MX-23.6_386.iso.sha256/download",
            approxSizeBytes = 2_250_000_000L,
            approxSizeLabel = "~2.1 GB",
            architecture = CpuArchitecture.I386,
            minRamMb = 768,
            recommendedRamMb = 1536,
            categories = setOf(DistroCategory.BEGINNER, DistroCategory.LIGHTWEIGHT),
            desktop = DesktopEnvironmentChoice.XFCE,
            firmwareSupport = setOf(BootFirmwareSupport.LEGACY_BIOS),
            supportsPersistence = true,
            isLowRamRescue = true,
            summary = "Polished Debian-based 32-bit desktop with MX Snapshot, USB maker, and easy live persistence.",
            homepageUrl = "https://mxlinux.org/",
            familyId = "mx_linux",
            familyDisplayName = "MX Linux"
        ),

        // --- antiX Family ---
        DistroCatalogEntry(
            id = "antix_23_2_386_base",
            name = "antiX Linux",
            edition = "Base 32-bit Non-PAE",
            version = "23.2",
            fileName = "antiX-23.2_386-base.iso",
            url = "https://sourceforge.net/projects/antix-linux/files/Final/antiX-23.2/antiX-23.2_386-base.iso/download",
            checksumUrl = "https://sourceforge.net/projects/antix-linux/files/Final/antiX-23.2/antiX-23.2_386-base.iso.sha256/download",
            approxSizeBytes = 1_150_000_000L,
            approxSizeLabel = "~1.1 GB",
            architecture = CpuArchitecture.I386,
            minRamMb = 256,
            recommendedRamMb = 512,
            categories = setOf(DistroCategory.LIGHTWEIGHT, DistroCategory.RESCUE),
            desktop = DesktopEnvironmentChoice.WINDOW_MANAGER,
            firmwareSupport = setOf(BootFirmwareSupport.LEGACY_BIOS, BootFirmwareSupport.UEFI_IA32),
            supportsPersistence = true,
            isLowRamRescue = true,
            summary = "Runs smoothly on 256 MB RAM & older Intel Celeron / Atom 32-bit BIOS PCs with built-in live persistence.",
            homepageUrl = "https://antixlinux.com/",
            familyId = "antix",
            familyDisplayName = "antiX Linux"
        ),
        DistroCatalogEntry(
            id = "antix_23_2_386_full",
            name = "antiX Linux",
            edition = "Full 32-bit",
            version = "23.2",
            fileName = "antiX-23.2_386-full.iso",
            url = "https://sourceforge.net/projects/antix-linux/files/Final/antiX-23.2/antiX-23.2_386-full.iso/download",
            checksumUrl = "https://sourceforge.net/projects/antix-linux/files/Final/antiX-23.2/antiX-23.2_386-full.iso.sha256/download",
            approxSizeBytes = 1_800_000_000L,
            approxSizeLabel = "~1.7 GB",
            architecture = CpuArchitecture.I386,
            minRamMb = 384,
            recommendedRamMb = 1024,
            categories = setOf(DistroCategory.LIGHTWEIGHT),
            desktop = DesktopEnvironmentChoice.WINDOW_MANAGER,
            firmwareSupport = setOf(BootFirmwareSupport.LEGACY_BIOS, BootFirmwareSupport.UEFI_IA32),
            supportsPersistence = true,
            isLowRamRescue = true,
            summary = "Full 32-bit desktop toolkit with IceWM/Fluxbox, LibreOffice, and live USB persistence.",
            homepageUrl = "https://antixlinux.com/",
            familyId = "antix",
            familyDisplayName = "antiX Linux"
        ),
        DistroCatalogEntry(
            id = "antix_23_2_x64_full",
            name = "antiX Linux",
            edition = "Full 64-bit",
            version = "23.2",
            fileName = "antiX-23.2_x64-full.iso",
            url = "https://sourceforge.net/projects/antix-linux/files/Final/antiX-23.2/antiX-23.2_x64-full.iso/download",
            checksumUrl = "https://sourceforge.net/projects/antix-linux/files/Final/antiX-23.2/antiX-23.2_x64-full.iso.sha256/download",
            approxSizeBytes = 1_850_000_000L,
            approxSizeLabel = "~1.7 GB",
            architecture = CpuArchitecture.X86_64,
            minRamMb = 512,
            recommendedRamMb = 1024,
            categories = setOf(DistroCategory.LIGHTWEIGHT, DistroCategory.RESCUE),
            desktop = DesktopEnvironmentChoice.WINDOW_MANAGER,
            firmwareSupport = setOf(BootFirmwareSupport.LEGACY_BIOS, BootFirmwareSupport.UEFI_64),
            supportsPersistence = true,
            isLowRamRescue = true,
            summary = "Systemd-free Debian-based fast desktop for 512 MB–1 GB laptops with native live persistence.",
            homepageUrl = "https://antixlinux.com/",
            familyId = "antix",
            familyDisplayName = "antiX Linux"
        ),

        // --- Alpine Linux Family ---
        DistroCatalogEntry(
            id = "alpine_virt_x64",
            name = "Alpine Linux",
            edition = "Virtual / Tiny Rescue",
            version = "3.21.0",
            fileName = "alpine-virt-3.21.0-x86_64.iso",
            url = "https://dl-cdn.alpinelinux.org/alpine/v3.21/releases/x86_64/alpine-virt-3.21.0-x86_64.iso",
            checksumUrl = "https://dl-cdn.alpinelinux.org/alpine/v3.21/releases/x86_64/alpine-virt-3.21.0-x86_64.iso.sha256",
            approxSizeBytes = 68_000_000L,
            approxSizeLabel = "~65 MB",
            architecture = CpuArchitecture.X86_64,
            minRamMb = 128,
            recommendedRamMb = 256,
            categories = setOf(DistroCategory.LIGHTWEIGHT, DistroCategory.RESCUE, DistroCategory.SERVER_NETBOOT),
            desktop = DesktopEnvironmentChoice.MINIMAL_CLI,
            firmwareSupport = setOf(BootFirmwareSupport.LEGACY_BIOS, BootFirmwareSupport.UEFI_64),
            supportsPersistence = true,
            isLowRamRescue = true,
            summary = "65 MB instant-boot rescue, container host, and BIOS/UEFI diagnostics shell.",
            homepageUrl = "https://alpinelinux.org/",
            familyId = "alpine",
            familyDisplayName = "Alpine Linux"
        ),
        DistroCatalogEntry(
            id = "alpine_std_x64",
            name = "Alpine Linux",
            edition = "Standard Live 64-bit",
            version = "3.21.0",
            fileName = "alpine-standard-3.21.0-x86_64.iso",
            url = "https://dl-cdn.alpinelinux.org/alpine/v3.21/releases/x86_64/alpine-standard-3.21.0-x86_64.iso",
            checksumUrl = "https://dl-cdn.alpinelinux.org/alpine/v3.21/releases/x86_64/alpine-standard-3.21.0-x86_64.iso.sha256",
            approxSizeBytes = 225_000_000L,
            approxSizeLabel = "~215 MB",
            architecture = CpuArchitecture.X86_64,
            minRamMb = 256,
            recommendedRamMb = 512,
            categories = setOf(DistroCategory.LIGHTWEIGHT, DistroCategory.RESCUE, DistroCategory.SERVER_NETBOOT),
            desktop = DesktopEnvironmentChoice.MINIMAL_CLI,
            firmwareSupport = setOf(BootFirmwareSupport.LEGACY_BIOS, BootFirmwareSupport.UEFI_64),
            supportsPersistence = true,
            isLowRamRescue = true,
            summary = "Full hardware firmware bundle, disk tools, and optional desktop setup script.",
            homepageUrl = "https://alpinelinux.org/",
            familyId = "alpine",
            familyDisplayName = "Alpine Linux"
        ),
        DistroCatalogEntry(
            id = "alpine_3_21_x86",
            name = "Alpine Linux",
            edition = "Standard 32-bit",
            version = "3.21.0",
            fileName = "alpine-standard-3.21.0-x86.iso",
            url = "https://dl-cdn.alpinelinux.org/alpine/v3.21/releases/x86/alpine-standard-3.21.0-x86.iso",
            checksumUrl = "https://dl-cdn.alpinelinux.org/alpine/v3.21/releases/x86/alpine-standard-3.21.0-x86.iso.sha256",
            approxSizeBytes = 205_000_000L,
            approxSizeLabel = "~195 MB",
            architecture = CpuArchitecture.I386,
            minRamMb = 128,
            recommendedRamMb = 256,
            categories = setOf(DistroCategory.LIGHTWEIGHT, DistroCategory.RESCUE, DistroCategory.SERVER_NETBOOT),
            desktop = DesktopEnvironmentChoice.MINIMAL_CLI,
            firmwareSupport = setOf(BootFirmwareSupport.LEGACY_BIOS),
            supportsPersistence = true,
            isLowRamRescue = true,
            summary = "musl + BusyBox ultra-compact 32-bit RAM-bootable rescue & router/server OS.",
            homepageUrl = "https://alpinelinux.org/",
            familyId = "alpine",
            familyDisplayName = "Alpine Linux"
        ),
        DistroCatalogEntry(
            id = "alpine_std_aarch64",
            name = "Alpine Linux",
            edition = "Standard ARM64",
            version = "3.21.0",
            fileName = "alpine-standard-3.21.0-aarch64.iso",
            url = "https://dl-cdn.alpinelinux.org/alpine/v3.21/releases/aarch64/alpine-standard-3.21.0-aarch64.iso",
            checksumUrl = "https://dl-cdn.alpinelinux.org/alpine/v3.21/releases/aarch64/alpine-standard-3.21.0-aarch64.iso.sha256",
            approxSizeBytes = 215_000_000L,
            approxSizeLabel = "~205 MB",
            architecture = CpuArchitecture.AARCH64,
            minRamMb = 256,
            recommendedRamMb = 512,
            categories = setOf(DistroCategory.LIGHTWEIGHT, DistroCategory.SERVER_NETBOOT, DistroCategory.RESCUE),
            desktop = DesktopEnvironmentChoice.MINIMAL_CLI,
            firmwareSupport = setOf(BootFirmwareSupport.UEFI_64),
            supportsPersistence = true,
            isLowRamRescue = true,
            summary = "Lightweight UEFI ARM64 image for Raspberry Pi UEFI, Ampere, and ARM64 VMs.",
            homepageUrl = "https://alpinelinux.org/",
            familyId = "alpine",
            familyDisplayName = "Alpine Linux"
        ),

        // --- Tiny Core Family ---
        DistroCatalogEntry(
            id = "tinycore_17_x86",
            name = "Tiny Core Linux",
            edition = "TinyCore Desktop (27 MB)",
            version = "17.x",
            fileName = "TinyCore-current.iso",
            url = "https://www.mirrorservice.org/sites/tinycorelinux.net/17.x/x86/release/TinyCore-current.iso",
            approxSizeBytes = 28_000_000L,
            approxSizeLabel = "~27 MB",
            architecture = CpuArchitecture.I386,
            minRamMb = 64,
            recommendedRamMb = 128,
            categories = setOf(DistroCategory.LIGHTWEIGHT, DistroCategory.RESCUE),
            desktop = DesktopEnvironmentChoice.WINDOW_MANAGER,
            firmwareSupport = setOf(BootFirmwareSupport.LEGACY_BIOS),
            supportsPersistence = true,
            isLowRamRescue = true,
            summary = "27 MB RAM-resident micro Linux with FLWM GUI—boots in seconds on 64–256 MB vintage 32-bit PCs.",
            homepageUrl = "http://www.tinycorelinux.net/",
            familyId = "tiny_core",
            familyDisplayName = "Tiny Core Linux"
        ),
        DistroCatalogEntry(
            id = "tinycore_coreplus_x86",
            name = "Tiny Core Linux",
            edition = "CorePlus Wi-Fi & 7 WMs",
            version = "17.x",
            fileName = "CorePlus-current.iso",
            url = "https://www.mirrorservice.org/sites/tinycorelinux.net/17.x/x86/release/CorePlus-current.iso",
            approxSizeBytes = 300_000_000L,
            approxSizeLabel = "~289 MB",
            architecture = CpuArchitecture.I386,
            minRamMb = 128,
            recommendedRamMb = 256,
            categories = setOf(DistroCategory.LIGHTWEIGHT, DistroCategory.RESCUE),
            desktop = DesktopEnvironmentChoice.WINDOW_MANAGER,
            firmwareSupport = setOf(BootFirmwareSupport.LEGACY_BIOS),
            supportsPersistence = true,
            isLowRamRescue = true,
            summary = "Includes Wi-Fi firmware, installer, and 7 lightweight window managers for legacy 32-bit hardware.",
            homepageUrl = "http://www.tinycorelinux.net/",
            familyId = "tiny_core",
            familyDisplayName = "Tiny Core Linux"
        ),

        // --- Q4OS Family (Legacy & Modern Lightweight) ---
        DistroCatalogEntry(
            id = "q4os_5_trinity_i386",
            name = "Q4OS",
            edition = "Trinity Desktop 32-bit (XP-light)",
            version = "5.8",
            fileName = "q4os-5.8-i386-instcd.r1.iso",
            url = "https://sourceforge.net/projects/q4os/files/stable/q4os-5.8-i386-instcd.r1.iso/download",
            approxSizeBytes = 790_000_000L,
            approxSizeLabel = "~755 MB",
            architecture = CpuArchitecture.I386,
            minRamMb = 256,
            recommendedRamMb = 512,
            categories = setOf(DistroCategory.LIGHTWEIGHT, DistroCategory.BEGINNER),
            desktop = DesktopEnvironmentChoice.WINDOW_MANAGER,
            firmwareSupport = setOf(BootFirmwareSupport.LEGACY_BIOS),
            supportsPersistence = false,
            isLowRamRescue = false,
            summary = "Debian-based ultra-fast Trinity desktop tailored for 32-bit Pentiums, Classmate PCs, and XP replacements.",
            homepageUrl = "https://q4os.org/",
            familyId = "q4os",
            familyDisplayName = "Q4OS"
        ),
        DistroCatalogEntry(
            id = "q4os_5_plasma_x64",
            name = "Q4OS",
            edition = "KDE Plasma 64-bit Live",
            version = "5.8",
            fileName = "q4os-5.8-x64.r1.iso",
            url = "https://sourceforge.net/projects/q4os/files/stable/q4os-5.8-x64.r1.iso/download",
            approxSizeBytes = 1_550_000_000L,
            approxSizeLabel = "~1.45 GB",
            architecture = CpuArchitecture.X86_64,
            minRamMb = 1024,
            recommendedRamMb = 2048,
            categories = setOf(DistroCategory.BEGINNER, DistroCategory.LIGHTWEIGHT),
            desktop = DesktopEnvironmentChoice.KDE_PLASMA,
            firmwareSupport = setOf(BootFirmwareSupport.LEGACY_BIOS, BootFirmwareSupport.UEFI_64),
            supportsPersistence = false,
            isLowRamRescue = false,
            summary = "Lightweight Debian Bookworm with Q4OS profiler and clean KDE Plasma desktop.",
            homepageUrl = "https://q4os.org/",
            familyId = "q4os",
            familyDisplayName = "Q4OS"
        ),

        // --- Zorin OS Family ---
        DistroCatalogEntry(
            id = "zorin_17_3_lite",
            name = "Zorin OS",
            edition = "Lite (Xfce)",
            version = "17.3",
            fileName = "Zorin-OS-17.3-Lite-64-bit.iso",
            url = "https://mirrors.kernel.org/zorinos-isos/17/Zorin-OS-17.3-Lite-64-bit.iso",
            checksumUrl = "https://mirrors.kernel.org/zorinos-isos/17/SHA256SUMS",
            approxSizeBytes = 3_500_000_000L,
            approxSizeLabel = "~3.3 GB",
            architecture = CpuArchitecture.X86_64,
            minRamMb = 1536,
            recommendedRamMb = 2048,
            categories = setOf(DistroCategory.BEGINNER, DistroCategory.LIGHTWEIGHT),
            desktop = DesktopEnvironmentChoice.XFCE,
            firmwareSupport = setOf(BootFirmwareSupport.LEGACY_BIOS, BootFirmwareSupport.UEFI_64),
            supportsPersistence = true,
            isLowRamRescue = false,
            summary = "Windows-like polished layout engineered to revive older 2 GB laptops smoothly.",
            homepageUrl = "https://zorin.com/os/",
            familyId = "zorin_os",
            familyDisplayName = "Zorin OS"
        ),
        DistroCatalogEntry(
            id = "zorin_17_3_core",
            name = "Zorin OS",
            edition = "Core Desktop (GNOME)",
            version = "17.3",
            fileName = "Zorin-OS-17.3-Core-64-bit.iso",
            url = "https://mirrors.kernel.org/zorinos-isos/17/Zorin-OS-17.3-Core-64-bit.iso",
            checksumUrl = "https://mirrors.kernel.org/zorinos-isos/17/SHA256SUMS",
            approxSizeBytes = 3_750_000_000L,
            approxSizeLabel = "~3.5 GB",
            architecture = CpuArchitecture.X86_64,
            minRamMb = 2048,
            recommendedRamMb = 4096,
            categories = setOf(DistroCategory.BEGINNER),
            desktop = DesktopEnvironmentChoice.GNOME,
            firmwareSupport = setOf(BootFirmwareSupport.LEGACY_BIOS, BootFirmwareSupport.UEFI_64),
            supportsPersistence = true,
            isLowRamRescue = false,
            summary = "Sleek customized GNOME experience built for Windows/macOS switchers.",
            homepageUrl = "https://zorin.com/os/",
            familyId = "zorin_os",
            familyDisplayName = "Zorin OS"
        ),

        // --- Arch & EndeavourOS & Manjaro ---
        DistroCatalogEntry(
            id = "arch_latest_x64",
            name = "Arch Linux",
            edition = "Rolling Live ISO",
            version = "Latest",
            fileName = "archlinux-x86_64.iso",
            url = "https://geo.mirror.pkgbuild.com/iso/latest/archlinux-x86_64.iso",
            checksumUrl = "https://geo.mirror.pkgbuild.com/iso/latest/sha256sums.txt",
            approxSizeBytes = 1_200_000_000L,
            approxSizeLabel = "~1.1 GB",
            architecture = CpuArchitecture.X86_64,
            minRamMb = 512,
            recommendedRamMb = 2048,
            categories = setOf(DistroCategory.POWER_ROLLING, DistroCategory.RESCUE),
            desktop = DesktopEnvironmentChoice.MINIMAL_CLI,
            firmwareSupport = setOf(BootFirmwareSupport.LEGACY_BIOS, BootFirmwareSupport.UEFI_64),
            supportsPersistence = false,
            isLowRamRescue = true,
            summary = "Rolling Arch live environment with archinstall guided setup & chroot system repair.",
            homepageUrl = "https://archlinux.org/",
            familyId = "arch_linux",
            familyDisplayName = "Arch Linux"
        ),
        DistroCatalogEntry(
            id = "manjaro_xfce_x64",
            name = "Manjaro Linux",
            edition = "Xfce Flagship",
            version = "25.0",
            fileName = "manjaro-xfce-25.0.0-250414-linux612.iso",
            url = "https://download.manjaro.org/xfce/25.0.0/manjaro-xfce-25.0.0-250414-linux612.iso",
            checksumUrl = "https://download.manjaro.org/xfce/25.0.0/manjaro-xfce-25.0.0-250414-linux612.iso.sha256",
            approxSizeBytes = 3_900_000_000L,
            approxSizeLabel = "~3.6 GB",
            architecture = CpuArchitecture.X86_64,
            minRamMb = 2048,
            recommendedRamMb = 4096,
            categories = setOf(DistroCategory.POWER_ROLLING, DistroCategory.BEGINNER),
            desktop = DesktopEnvironmentChoice.XFCE,
            firmwareSupport = setOf(BootFirmwareSupport.LEGACY_BIOS, BootFirmwareSupport.UEFI_64),
            supportsPersistence = false,
            isLowRamRescue = false,
            summary = "User-friendly Arch derivative with graphical driver manager and curated rolling updates.",
            homepageUrl = "https://manjaro.org/",
            familyId = "manjaro",
            familyDisplayName = "Manjaro Linux"
        ),
        DistroCatalogEntry(
            id = "manjaro_kde_x64",
            name = "Manjaro Linux",
            edition = "KDE Plasma Minimal",
            version = "25.0",
            fileName = "manjaro-kde-25.0.0-minimal-250414-linux612.iso",
            url = "https://download.manjaro.org/kde/25.0.0/manjaro-kde-25.0.0-minimal-250414-linux612.iso",
            checksumUrl = "https://download.manjaro.org/kde/25.0.0/manjaro-kde-25.0.0-minimal-250414-linux612.iso.sha256",
            approxSizeBytes = 3_700_000_000L,
            approxSizeLabel = "~3.4 GB",
            architecture = CpuArchitecture.X86_64,
            minRamMb = 2048,
            recommendedRamMb = 4096,
            categories = setOf(DistroCategory.POWER_ROLLING, DistroCategory.BEGINNER),
            desktop = DesktopEnvironmentChoice.KDE_PLASMA,
            firmwareSupport = setOf(BootFirmwareSupport.LEGACY_BIOS, BootFirmwareSupport.UEFI_64),
            supportsPersistence = false,
            isLowRamRescue = false,
            summary = "Clean minimal KDE Plasma build of Manjaro with AUR access via Pamac.",
            homepageUrl = "https://manjaro.org/",
            familyId = "manjaro",
            familyDisplayName = "Manjaro Linux"
        ),

        // --- Pop!_OS & openSUSE & NixOS ---
        DistroCatalogEntry(
            id = "pop_os_24_04_x64",
            name = "Pop!_OS",
            edition = "COSMIC / Intel-AMD",
            version = "24.04",
            fileName = "pop-os_24.04_amd64_generic_22.iso",
            url = "https://iso.pop-os.org/24.04/amd64/generic/22/pop-os_24.04_amd64_generic_22.iso",
            checksumUrl = "https://iso.pop-os.org/24.04/amd64/generic/22/SHA256SUMS",
            approxSizeBytes = 3_200_000_000L,
            approxSizeLabel = "~3.0 GB",
            architecture = CpuArchitecture.X86_64,
            minRamMb = 4096,
            recommendedRamMb = 8192,
            categories = setOf(DistroCategory.BEGINNER, DistroCategory.POWER_ROLLING),
            desktop = DesktopEnvironmentChoice.GNOME,
            firmwareSupport = setOf(BootFirmwareSupport.UEFI_64),
            supportsPersistence = false,
            isLowRamRescue = false,
            summary = "Developer-focused System76 desktop with auto-tiling workflow and recovery partition.",
            homepageUrl = "https://system76.com/pop/",
            familyId = "pop_os",
            familyDisplayName = "Pop!_OS"
        ),
        DistroCatalogEntry(
            id = "opensuse_tumbleweed_net_x64",
            name = "openSUSE",
            edition = "Tumbleweed NET",
            version = "Current",
            fileName = "openSUSE-Tumbleweed-NET-x86_64-Current.iso",
            url = "https://download.opensuse.org/tumbleweed/iso/openSUSE-Tumbleweed-NET-x86_64-Current.iso",
            checksumUrl = "https://download.opensuse.org/tumbleweed/iso/openSUSE-Tumbleweed-NET-x86_64-Current.iso.sha256",
            approxSizeBytes = 420_000_000L,
            approxSizeLabel = "~400 MB",
            architecture = CpuArchitecture.X86_64,
            minRamMb = 1024,
            recommendedRamMb = 4096,
            categories = setOf(DistroCategory.POWER_ROLLING, DistroCategory.SERVER_NETBOOT),
            desktop = DesktopEnvironmentChoice.KDE_PLASMA,
            firmwareSupport = setOf(BootFirmwareSupport.LEGACY_BIOS, BootFirmwareSupport.UEFI_64),
            supportsPersistence = false,
            isLowRamRescue = false,
            summary = "Compact YaST network installer offering Btrfs snapshots and KDE Plasma, GNOME, or Xfce.",
            homepageUrl = "https://get.opensuse.org/tumbleweed/",
            familyId = "opensuse",
            familyDisplayName = "openSUSE"
        ),
        DistroCatalogEntry(
            id = "nixos_gnome_x64",
            name = "NixOS",
            edition = "Graphical GNOME Live",
            version = "Latest",
            fileName = "latest-nixos-gnome-x86_64-linux.iso",
            url = "https://channels.nixos.org/nixos-unstable/latest-nixos-gnome-x86_64-linux.iso",
            checksumUrl = "https://channels.nixos.org/nixos-unstable/latest-nixos-gnome-x86_64-linux.iso.sha256",
            approxSizeBytes = 2_800_000_000L,
            approxSizeLabel = "~2.6 GB",
            architecture = CpuArchitecture.X86_64,
            minRamMb = 2048,
            recommendedRamMb = 4096,
            categories = setOf(DistroCategory.POWER_ROLLING),
            desktop = DesktopEnvironmentChoice.GNOME,
            firmwareSupport = setOf(BootFirmwareSupport.LEGACY_BIOS, BootFirmwareSupport.UEFI_64),
            supportsPersistence = false,
            isLowRamRescue = false,
            summary = "Declarative, reproducible Linux OS with atomic upgrades and Calamares live installer.",
            homepageUrl = "https://nixos.org/",
            familyId = "nixos",
            familyDisplayName = "NixOS"
        ),
        DistroCatalogEntry(
            id = "nixos_minimal_x64",
            name = "NixOS",
            edition = "Minimal CLI Installer",
            version = "Latest",
            fileName = "latest-nixos-minimal-x86_64-linux.iso",
            url = "https://channels.nixos.org/nixos-unstable/latest-nixos-minimal-x86_64-linux.iso",
            checksumUrl = "https://channels.nixos.org/nixos-unstable/latest-nixos-minimal-x86_64-linux.iso.sha256",
            approxSizeBytes = 1_100_000_000L,
            approxSizeLabel = "~1.0 GB",
            architecture = CpuArchitecture.X86_64,
            minRamMb = 1024,
            recommendedRamMb = 2048,
            categories = setOf(DistroCategory.POWER_ROLLING, DistroCategory.SERVER_NETBOOT),
            desktop = DesktopEnvironmentChoice.MINIMAL_CLI,
            firmwareSupport = setOf(BootFirmwareSupport.LEGACY_BIOS, BootFirmwareSupport.UEFI_64),
            supportsPersistence = false,
            isLowRamRescue = false,
            summary = "Headless NixOS recovery and flake installation shell.",
            homepageUrl = "https://nixos.org/",
            familyId = "nixos",
            familyDisplayName = "NixOS"
        ),

        // --- Security & Privacy (Kali & Tails) ---
        DistroCatalogEntry(
            id = "kali_live_amd64",
            name = "Kali Linux",
            edition = "Live Security (Xfce)",
            version = "2025.4",
            fileName = "kali-linux-2025.4-live-amd64.iso",
            url = "https://cdimage.kali.org/kali-images/kali-2025.4/kali-linux-2025.4-live-amd64.iso",
            checksumUrl = "https://cdimage.kali.org/kali-images/kali-2025.4/SHA256SUMS",
            approxSizeBytes = 4_500_000_000L,
            approxSizeLabel = "~4.2 GB",
            architecture = CpuArchitecture.X86_64,
            minRamMb = 2048,
            recommendedRamMb = 4096,
            categories = setOf(DistroCategory.PRIVACY, DistroCategory.RESCUE),
            desktop = DesktopEnvironmentChoice.XFCE,
            firmwareSupport = setOf(BootFirmwareSupport.LEGACY_BIOS, BootFirmwareSupport.UEFI_64),
            supportsPersistence = true,
            isLowRamRescue = false,
            summary = "Penetration testing, network forensics, and encrypted persistence-ready live suite.",
            homepageUrl = "https://www.kali.org/",
            familyId = "kali_linux",
            familyDisplayName = "Kali Linux"
        ),
        DistroCatalogEntry(
            id = "tails_6_amd64",
            name = "Tails",
            edition = "Anonymous Tor Live OS",
            version = "6.14",
            fileName = "tails-amd64-6.14.1.iso",
            url = "https://download.tails.net/tails/stable/tails-amd64-6.14.1/tails-amd64-6.14.1.iso",
            checksumUrl = "https://download.tails.net/tails/stable/tails-amd64-6.14.1/tails-amd64-6.14.1.iso.sig",
            approxSizeBytes = 1_650_000_000L,
            approxSizeLabel = "~1.55 GB",
            architecture = CpuArchitecture.X86_64,
            minRamMb = 2048,
            recommendedRamMb = 4096,
            categories = setOf(DistroCategory.PRIVACY),
            desktop = DesktopEnvironmentChoice.GNOME,
            firmwareSupport = setOf(BootFirmwareSupport.LEGACY_BIOS, BootFirmwareSupport.UEFI_64),
            supportsPersistence = true,
            isLowRamRescue = false,
            summary = "Amnesic incognito live OS routing all connections through Tor with encrypted persistence.",
            homepageUrl = "https://tails.net/",
            familyId = "tails",
            familyDisplayName = "Tails"
        ),

        // --- Rescue, Cloning & Partition Toolkits Family ---
        DistroCatalogEntry(
            id = "rescuezilla_2_5_x64",
            name = "Rescuezilla",
            edition = "GUI Disk Cloner",
            version = "2.5",
            fileName = "rescuezilla-2.5-64bit.noble.iso",
            url = "https://github.com/rescuezilla/rescuezilla/releases/download/2.5/rescuezilla-2.5-64bit.noble.iso",
            checksumUrl = "https://github.com/rescuezilla/rescuezilla/releases/download/2.5/SHA256SUMS",
            approxSizeBytes = 1_450_000_000L,
            approxSizeLabel = "~1.35 GB",
            architecture = CpuArchitecture.X86_64,
            minRamMb = 1024,
            recommendedRamMb = 2048,
            categories = setOf(DistroCategory.RESCUE, DistroCategory.BEGINNER),
            desktop = DesktopEnvironmentChoice.LXQT_LXDE,
            firmwareSupport = setOf(BootFirmwareSupport.LEGACY_BIOS, BootFirmwareSupport.UEFI_64),
            supportsPersistence = false,
            isLowRamRescue = true,
            summary = "Easy Clonezilla-compatible full-disk backup, restore, and file recovery GUI.",
            homepageUrl = "https://rescuezilla.com/",
            familyId = "rescue_tools",
            familyDisplayName = "Rescue & Partition Kits"
        ),
        DistroCatalogEntry(
            id = "systemrescue_11_03_x64",
            name = "SystemRescue",
            edition = "Arch Admin Toolkit",
            version = "11.03",
            fileName = "systemrescue-11.03-amd64.iso",
            url = "https://sourceforge.net/projects/systemrescuecd/files/sysresccd-x86/11.03/systemrescue-11.03-amd64.iso/download",
            approxSizeBytes = 940_000_000L,
            approxSizeLabel = "~900 MB",
            architecture = CpuArchitecture.X86_64,
            minRamMb = 512,
            recommendedRamMb = 1024,
            categories = setOf(DistroCategory.RESCUE, DistroCategory.POWER_ROLLING),
            desktop = DesktopEnvironmentChoice.XFCE,
            firmwareSupport = setOf(BootFirmwareSupport.LEGACY_BIOS, BootFirmwareSupport.UEFI_64),
            supportsPersistence = false,
            isLowRamRescue = true,
            summary = "Industry recovery kit with GParted, TestDisk, ddrescue, FSArchiver, and chroot tools.",
            homepageUrl = "https://www.system-rescue.org/",
            familyId = "rescue_tools",
            familyDisplayName = "Rescue & Partition Kits"
        ),
        DistroCatalogEntry(
            id = "gparted_1_8_amd64",
            name = "GParted Live",
            edition = "64-bit Partitioner",
            version = "1.8.1-6",
            fileName = "gparted-live-1.8.1-6-amd64.iso",
            url = "https://sourceforge.net/projects/gparted/files/gparted-live-stable/1.8.1-6/gparted-live-1.8.1-6-amd64.iso/download",
            approxSizeBytes = 580_000_000L,
            approxSizeLabel = "~555 MB",
            architecture = CpuArchitecture.X86_64,
            minRamMb = 512,
            recommendedRamMb = 1024,
            categories = setOf(DistroCategory.RESCUE, DistroCategory.LIGHTWEIGHT),
            desktop = DesktopEnvironmentChoice.WINDOW_MANAGER,
            firmwareSupport = setOf(BootFirmwareSupport.LEGACY_BIOS, BootFirmwareSupport.UEFI_64),
            supportsPersistence = false,
            isLowRamRescue = true,
            summary = "Focused live environment for resizing, repairing, and cloning MBR/GPT partitions.",
            homepageUrl = "https://gparted.org/",
            familyId = "rescue_tools",
            familyDisplayName = "Rescue & Partition Kits"
        ),
        DistroCatalogEntry(
            id = "gparted_1_6_i686",
            name = "GParted Live",
            edition = "32-bit Legacy Partitioner",
            version = "1.6.0-10",
            fileName = "gparted-live-1.6.0-10-i686.iso",
            url = "https://sourceforge.net/projects/gparted/files/gparted-live-stable/1.6.0-10/gparted-live-1.6.0-10-i686.iso/download",
            approxSizeBytes = 520_000_000L,
            approxSizeLabel = "~500 MB",
            architecture = CpuArchitecture.I386,
            minRamMb = 384,
            recommendedRamMb = 512,
            categories = setOf(DistroCategory.RESCUE, DistroCategory.LIGHTWEIGHT),
            desktop = DesktopEnvironmentChoice.WINDOW_MANAGER,
            firmwareSupport = setOf(BootFirmwareSupport.LEGACY_BIOS),
            supportsPersistence = false,
            isLowRamRescue = true,
            summary = "Dedicated graphical disk partition editor and recovery toolkit for older 32-bit PCs.",
            homepageUrl = "https://gparted.org/",
            familyId = "rescue_tools",
            familyDisplayName = "Rescue & Partition Kits"
        ),
        DistroCatalogEntry(
            id = "clonezilla_live_amd64",
            name = "Clonezilla Live",
            edition = "Debian Disk Imaging 64-bit",
            version = "3.2.1-9",
            fileName = "clonezilla-live-3.2.1-9-amd64.iso",
            url = "https://sourceforge.net/projects/clonezilla/files/clonezilla_live_stable/3.2.1-9/clonezilla-live-3.2.1-9-amd64.iso/download",
            approxSizeBytes = 470_000_000L,
            approxSizeLabel = "~450 MB",
            architecture = CpuArchitecture.X86_64,
            minRamMb = 512,
            recommendedRamMb = 1024,
            categories = setOf(DistroCategory.RESCUE, DistroCategory.SERVER_NETBOOT),
            desktop = DesktopEnvironmentChoice.MINIMAL_CLI,
            firmwareSupport = setOf(BootFirmwareSupport.LEGACY_BIOS, BootFirmwareSupport.UEFI_64),
            supportsPersistence = false,
            isLowRamRescue = true,
            summary = "Bare-metal partition & full-disk cloning suite supporting ext4, NTFS, APFS, and network targets.",
            homepageUrl = "https://clonezilla.org/",
            familyId = "rescue_tools",
            familyDisplayName = "Rescue & Partition Kits"
        ),
        DistroCatalogEntry(
            id = "netboot_xyz_iso",
            name = "netboot.xyz",
            edition = "Universal iPXE Multi-OS",
            version = "Latest",
            fileName = "netboot.xyz.iso",
            url = "https://boot.netboot.xyz/ipxe/netboot.xyz.iso",
            checksumUrl = "https://boot.netboot.xyz/ipxe/netboot.xyz-sha256-checksums.txt",
            approxSizeBytes = 3_000_000L,
            approxSizeLabel = "~2.6 MB",
            architecture = CpuArchitecture.X86_64,
            minRamMb = 256,
            recommendedRamMb = 512,
            categories = setOf(DistroCategory.RESCUE, DistroCategory.SERVER_NETBOOT),
            desktop = DesktopEnvironmentChoice.MINIMAL_CLI,
            firmwareSupport = setOf(BootFirmwareSupport.LEGACY_BIOS, BootFirmwareSupport.UEFI_64),
            supportsPersistence = false,
            isLowRamRescue = true,
            summary = "Tiny 2.6 MB network bootloader that fetches dozens of Linux installers & rescue utilities on demand.",
            homepageUrl = "https://netboot.xyz/",
            familyId = "rescue_tools",
            familyDisplayName = "Rescue & Partition Kits"
        ),

        // =========================================================================
        // ANDROID OS DISTRIBUTIONS (Android 7.1 -> 15+ FOR x86, x64, & ARM64)
        // =========================================================================

        // --- Bliss OS (Android 9 -> 13/14+ for x86 & x64) ---
        DistroCatalogEntry(
            id = "blissos_16_9_7_gapps_x64",
            name = "Bliss OS",
            edition = "Bliss 16.9.7 (Android 13 • GApps)",
            version = "16.9.7",
            fileName = "Bliss-v16.9.7-x86_64-OFFICIAL-gapps-20241011.iso",
            url = "https://sourceforge.net/projects/blissos-x86/files/Official/BlissOS16/Gapps/Generic/Bliss-v16.9.7-x86_64-OFFICIAL-gapps-20241011.iso/download",
            approxSizeBytes = 2_450_000_000L,
            approxSizeLabel = "~2.3 GB",
            architecture = CpuArchitecture.X86_64,
            minRamMb = 2048,
            recommendedRamMb = 4096,
            categories = setOf(DistroCategory.ANDROID_DESKTOP, DistroCategory.BEGINNER),
            desktop = DesktopEnvironmentChoice.ANDROID_DESKTOP,
            firmwareSupport = setOf(BootFirmwareSupport.LEGACY_BIOS, BootFirmwareSupport.UEFI_64),
            supportsPersistence = true,
            isLowRamRescue = false,
            summary = "Flagship Android 13 desktop OS with taskbar, Play Services, Mesa/Vulkan acceleration, and Native Bridge.",
            homepageUrl = "https://blissos.org/",
            platform = OsPlatform.ANDROID,
            familyId = "bliss_os",
            familyDisplayName = "Bliss OS",
            androidVersionLabel = "Android 13",
            androidApiRank = 130
        ),
        DistroCatalogEntry(
            id = "blissos_16_9_7_foss_x64",
            name = "Bliss OS",
            edition = "Bliss 16.9.7 (Android 13 • FOSS)",
            version = "16.9.7",
            fileName = "Bliss-v16.9.7-x86_64-OFFICIAL-foss-20241011.iso",
            url = "https://sourceforge.net/projects/blissos-x86/files/Official/BlissOS16/FOSS/Generic/Bliss-v16.9.7-x86_64-OFFICIAL-foss-20241011.iso/download",
            approxSizeBytes = 1_950_000_000L,
            approxSizeLabel = "~1.8 GB",
            architecture = CpuArchitecture.X86_64,
            minRamMb = 2048,
            recommendedRamMb = 4096,
            categories = setOf(DistroCategory.ANDROID_DESKTOP, DistroCategory.PRIVACY),
            desktop = DesktopEnvironmentChoice.ANDROID_DESKTOP,
            firmwareSupport = setOf(BootFirmwareSupport.LEGACY_BIOS, BootFirmwareSupport.UEFI_64),
            supportsPersistence = true,
            isLowRamRescue = false,
            summary = "De-Googled Android 13 x86_64 build bundled with microG, Aurora Store, and F-Droid.",
            homepageUrl = "https://blissos.org/",
            platform = OsPlatform.ANDROID,
            familyId = "bliss_os",
            familyDisplayName = "Bliss OS",
            androidVersionLabel = "Android 13",
            androidApiRank = 130
        ),
        DistroCatalogEntry(
            id = "blissos_15_9_1_gapps_x64",
            name = "Bliss OS",
            edition = "Bliss 15.9.1 (Android 12L • GApps)",
            version = "15.9.1",
            fileName = "Bliss-v15.9.1-x86_64-OFFICIAL-gapps-20240414.iso",
            url = "https://sourceforge.net/projects/blissos-x86/files/Official/BlissOS15/Gapps/Generic/Bliss-v15.9.1-x86_64-OFFICIAL-gapps-20240414.iso/download",
            approxSizeBytes = 2_200_000_000L,
            approxSizeLabel = "~2.05 GB",
            architecture = CpuArchitecture.X86_64,
            minRamMb = 2048,
            recommendedRamMb = 4096,
            categories = setOf(DistroCategory.ANDROID_DESKTOP),
            desktop = DesktopEnvironmentChoice.ANDROID_DESKTOP,
            firmwareSupport = setOf(BootFirmwareSupport.LEGACY_BIOS, BootFirmwareSupport.UEFI_64),
            supportsPersistence = true,
            isLowRamRescue = false,
            summary = "Large-screen Android 12L build featuring dual-pane taskbar and stable Intel/AMD graphics support.",
            homepageUrl = "https://blissos.org/",
            platform = OsPlatform.ANDROID,
            familyId = "bliss_os",
            familyDisplayName = "Bliss OS",
            androidVersionLabel = "Android 12L",
            androidApiRank = 121
        ),
        DistroCatalogEntry(
            id = "blissos_14_10_2_gapps_x64",
            name = "Bliss OS",
            edition = "Bliss 14.10.2 (Android 11 • GApps)",
            version = "14.10.2",
            fileName = "Bliss-v14.10.2-x86_64-OFFICIAL-gapps-20240225.iso",
            url = "https://sourceforge.net/projects/blissos-x86/files/Official/BlissOS14/OpenGApps/Generic/Bliss-v14.10.2-x86_64-OFFICIAL-gapps-20240225.iso/download",
            approxSizeBytes = 1_900_000_000L,
            approxSizeLabel = "~1.75 GB",
            architecture = CpuArchitecture.X86_64,
            minRamMb = 1536,
            recommendedRamMb = 2048,
            categories = setOf(DistroCategory.ANDROID_DESKTOP, DistroCategory.LIGHTWEIGHT),
            desktop = DesktopEnvironmentChoice.ANDROID_DESKTOP,
            firmwareSupport = setOf(BootFirmwareSupport.LEGACY_BIOS, BootFirmwareSupport.UEFI_64),
            supportsPersistence = true,
            isLowRamRescue = false,
            summary = "Widely compatible Android 11 x86_64 release great for older laptops & Microsoft Surface tablets.",
            homepageUrl = "https://blissos.org/",
            platform = OsPlatform.ANDROID,
            familyId = "bliss_os",
            familyDisplayName = "Bliss OS",
            androidVersionLabel = "Android 11",
            androidApiRank = 110
        ),
        DistroCatalogEntry(
            id = "blissos_16_9_7_vanilla_x64",
            name = "Bliss OS",
            edition = "Bliss 16.9.7 (Android 13 • Vanilla Minimal)",
            version = "16.9.7",
            fileName = "Bliss-v16.9.7-x86_64-OFFICIAL-vanilla-20241011.iso",
            url = "https://sourceforge.net/projects/blissos-x86/files/Official/BlissOS16/Vanilla/Generic/Bliss-v16.9.7-x86_64-OFFICIAL-vanilla-20241011.iso/download",
            approxSizeBytes = 1_650_000_000L,
            approxSizeLabel = "~1.55 GB",
            architecture = CpuArchitecture.X86_64,
            minRamMb = 2048,
            recommendedRamMb = 4096,
            categories = setOf(DistroCategory.ANDROID_DESKTOP, DistroCategory.LIGHTWEIGHT),
            desktop = DesktopEnvironmentChoice.ANDROID_DESKTOP,
            firmwareSupport = setOf(BootFirmwareSupport.LEGACY_BIOS, BootFirmwareSupport.UEFI_64),
            supportsPersistence = true,
            isLowRamRescue = false,
            summary = "Clean minimal Android 13 x86_64 base with desktop taskbar and zero pre-installed app stores.",
            homepageUrl = "https://blissos.org/",
            platform = OsPlatform.ANDROID,
            familyId = "bliss_os",
            familyDisplayName = "Bliss OS",
            androidVersionLabel = "Android 13",
            androidApiRank = 130
        ),
        DistroCatalogEntry(
            id = "blissos_14_10_2_foss_x64",
            name = "Bliss OS",
            edition = "Bliss 14.10.2 (Android 11 • FOSS)",
            version = "14.10.2",
            fileName = "Bliss-v14.10.2-x86_64-OFFICIAL-foss-20240225.iso",
            url = "https://sourceforge.net/projects/blissos-x86/files/Official/BlissOS14/FOSS/Generic/Bliss-v14.10.2-x86_64-OFFICIAL-foss-20240225.iso/download",
            approxSizeBytes = 1_500_000_000L,
            approxSizeLabel = "~1.4 GB",
            architecture = CpuArchitecture.X86_64,
            minRamMb = 1536,
            recommendedRamMb = 2048,
            categories = setOf(DistroCategory.ANDROID_DESKTOP, DistroCategory.PRIVACY, DistroCategory.LIGHTWEIGHT),
            desktop = DesktopEnvironmentChoice.ANDROID_DESKTOP,
            firmwareSupport = setOf(BootFirmwareSupport.LEGACY_BIOS, BootFirmwareSupport.UEFI_64),
            supportsPersistence = true,
            isLowRamRescue = false,
            summary = "Lightweight Android 11 x86_64 FOSS build without Google services bloat.",
            homepageUrl = "https://blissos.org/",
            platform = OsPlatform.ANDROID,
            familyId = "bliss_os",
            familyDisplayName = "Bliss OS",
            androidVersionLabel = "Android 11",
            androidApiRank = 110
        ),
        DistroCatalogEntry(
            id = "blissos_11_13_pie_x64",
            name = "Bliss OS",
            edition = "Bliss 11.13 (Android 9 • Legacy x64)",
            version = "11.13",
            fileName = "Bliss-v11.13--OFFICIAL-20201113-1525_x86_64_k-k4.19.122-ax86-ga-rmi_m-20.1.0-llvm90_ld-2.3_dg-pie-x86_dh-pie-x86_gms.iso",
            url = "https://sourceforge.net/projects/blissos-x86/files/Official/bleeding_edge/Generic%20builds%20-%20Pie/Bliss-v11.13--OFFICIAL-20201113-1525_x86_64_k-k4.19.122-ax86-ga-rmi_m-20.1.0-llvm90_ld-2.3_dg-pie-x86_dh-pie-x86_gms.iso/download",
            approxSizeBytes = 1_350_000_000L,
            approxSizeLabel = "~1.25 GB",
            architecture = CpuArchitecture.X86_64,
            minRamMb = 1024,
            recommendedRamMb = 2048,
            categories = setOf(DistroCategory.ANDROID_DESKTOP, DistroCategory.LIGHTWEIGHT),
            desktop = DesktopEnvironmentChoice.ANDROID_DESKTOP,
            firmwareSupport = setOf(BootFirmwareSupport.LEGACY_BIOS, BootFirmwareSupport.UEFI_64),
            supportsPersistence = true,
            isLowRamRescue = false,
            summary = "Android 9 Pie Bliss OS build tuned for BayTrail/CherryTrail Atom tablets and legacy Intel GPUs.",
            homepageUrl = "https://blissos.org/",
            platform = OsPlatform.ANDROID,
            familyId = "bliss_os",
            familyDisplayName = "Bliss OS",
            androidVersionLabel = "Android 9",
            androidApiRank = 90
        ),

        // --- Android-x86 (Official AOSP 7.1, 8.1, 9.0 — Both 32-bit x86 & 64-bit x86_64) ---
        DistroCatalogEntry(
            id = "android_x86_9_0_r2_x64",
            name = "Android-x86",
            edition = "9.0-r2 Pie (64-bit x86_64)",
            version = "9.0-r2",
            fileName = "android-x86_64-9.0-r2.iso",
            url = "https://sourceforge.net/projects/android-x86/files/Release%209.0/android-x86_64-9.0-r2.iso/download",
            approxSizeBytes = 945_000_000L,
            approxSizeLabel = "~900 MB",
            architecture = CpuArchitecture.X86_64,
            minRamMb = 1024,
            recommendedRamMb = 2048,
            categories = setOf(DistroCategory.ANDROID_DESKTOP, DistroCategory.LIGHTWEIGHT),
            desktop = DesktopEnvironmentChoice.ANDROID_STOCK,
            firmwareSupport = setOf(BootFirmwareSupport.LEGACY_BIOS, BootFirmwareSupport.UEFI_64),
            supportsPersistence = true,
            isLowRamRescue = false,
            summary = "Official AOSP Android 9.0 Pie for 64-bit PCs with OpenGL ES 3.x Mesa acceleration and live USB install.",
            homepageUrl = "https://www.android-x86.org/",
            platform = OsPlatform.ANDROID,
            familyId = "android_x86",
            familyDisplayName = "Android-x86",
            androidVersionLabel = "Android 9.0",
            androidApiRank = 90
        ),
        DistroCatalogEntry(
            id = "android_x86_9_0_r2_x86",
            name = "Android-x86",
            edition = "9.0-r2 Pie (32-bit x86)",
            version = "9.0-r2",
            fileName = "android-x86-9.0-r2.iso",
            url = "https://sourceforge.net/projects/android-x86/files/Release%209.0/android-x86-9.0-r2.iso/download",
            approxSizeBytes = 795_000_000L,
            approxSizeLabel = "~758 MB",
            architecture = CpuArchitecture.I386,
            minRamMb = 1024,
            recommendedRamMb = 1536,
            categories = setOf(DistroCategory.ANDROID_DESKTOP, DistroCategory.LIGHTWEIGHT),
            desktop = DesktopEnvironmentChoice.ANDROID_STOCK,
            firmwareSupport = setOf(BootFirmwareSupport.LEGACY_BIOS, BootFirmwareSupport.UEFI_IA32),
            supportsPersistence = true,
            isLowRamRescue = false,
            summary = "32-bit Android 9.0 Pie ISO for older 32-bit Intel/AMD netbooks and IA32 UEFI tablets.",
            homepageUrl = "https://www.android-x86.org/",
            platform = OsPlatform.ANDROID,
            familyId = "android_x86",
            familyDisplayName = "Android-x86",
            androidVersionLabel = "Android 9.0",
            androidApiRank = 90
        ),
        DistroCatalogEntry(
            id = "android_x86_8_1_r6_x64",
            name = "Android-x86",
            edition = "8.1-r6 Oreo (64-bit x86_64)",
            version = "8.1-r6",
            fileName = "android-x86_64-8.1-r6.iso",
            url = "https://sourceforge.net/projects/android-x86/files/Release%208.1/android-x86_64-8.1-r6.iso/download",
            approxSizeBytes = 970_000_000L,
            approxSizeLabel = "~925 MB",
            architecture = CpuArchitecture.X86_64,
            minRamMb = 1024,
            recommendedRamMb = 2048,
            categories = setOf(DistroCategory.ANDROID_DESKTOP, DistroCategory.LIGHTWEIGHT),
            desktop = DesktopEnvironmentChoice.ANDROID_STOCK,
            firmwareSupport = setOf(BootFirmwareSupport.LEGACY_BIOS, BootFirmwareSupport.UEFI_64),
            supportsPersistence = true,
            isLowRamRescue = false,
            summary = "Rock-solid Android 8.1 Oreo 64-bit release with broad Wi-Fi, ALSA sound, and QEMU/PC support.",
            homepageUrl = "https://www.android-x86.org/",
            platform = OsPlatform.ANDROID,
            familyId = "android_x86",
            familyDisplayName = "Android-x86",
            androidVersionLabel = "Android 8.1",
            androidApiRank = 81
        ),
        DistroCatalogEntry(
            id = "android_x86_8_1_r6_x86",
            name = "Android-x86",
            edition = "8.1-r6 Oreo (32-bit x86)",
            version = "8.1-r6",
            fileName = "android-x86-8.1-r6.iso",
            url = "https://sourceforge.net/projects/android-x86/files/Release%208.1/android-x86-8.1-r6.iso/download",
            approxSizeBytes = 770_000_000L,
            approxSizeLabel = "~735 MB",
            architecture = CpuArchitecture.I386,
            minRamMb = 768,
            recommendedRamMb = 1024,
            categories = setOf(DistroCategory.ANDROID_DESKTOP, DistroCategory.LIGHTWEIGHT),
            desktop = DesktopEnvironmentChoice.ANDROID_STOCK,
            firmwareSupport = setOf(BootFirmwareSupport.LEGACY_BIOS, BootFirmwareSupport.UEFI_IA32),
            supportsPersistence = true,
            isLowRamRescue = false,
            summary = "32-bit Android 8.1 Oreo release with ARM native bridge support for legacy x86 machines.",
            homepageUrl = "https://www.android-x86.org/",
            platform = OsPlatform.ANDROID,
            familyId = "android_x86",
            familyDisplayName = "Android-x86",
            androidVersionLabel = "Android 8.1",
            androidApiRank = 81
        ),
        DistroCatalogEntry(
            id = "android_x86_7_1_r5_x64",
            name = "Android-x86",
            edition = "7.1-r5 Nougat (64-bit x86_64)",
            version = "7.1-r5",
            fileName = "android-x86_64-7.1-r5.iso",
            url = "https://sourceforge.net/projects/android-x86/files/Release%207.1/android-x86_64-7.1-r5.iso/download",
            approxSizeBytes = 860_000_000L,
            approxSizeLabel = "~820 MB",
            architecture = CpuArchitecture.X86_64,
            minRamMb = 1024,
            recommendedRamMb = 1536,
            categories = setOf(DistroCategory.ANDROID_DESKTOP, DistroCategory.LIGHTWEIGHT),
            desktop = DesktopEnvironmentChoice.ANDROID_STOCK,
            firmwareSupport = setOf(BootFirmwareSupport.LEGACY_BIOS, BootFirmwareSupport.UEFI_64),
            supportsPersistence = true,
            isLowRamRescue = false,
            summary = "Lightweight Android 7.1 Nougat 64-bit build ideal for low-spec PCs and fast live-USB booting.",
            homepageUrl = "https://www.android-x86.org/",
            platform = OsPlatform.ANDROID,
            familyId = "android_x86",
            familyDisplayName = "Android-x86",
            androidVersionLabel = "Android 7.1",
            androidApiRank = 71
        ),
        DistroCatalogEntry(
            id = "android_x86_7_1_r5_x86",
            name = "Android-x86",
            edition = "7.1-r5 Nougat (32-bit x86)",
            version = "7.1-r5",
            fileName = "android-x86-7.1-r5.iso",
            url = "https://sourceforge.net/projects/android-x86/files/Release%207.1/android-x86-7.1-r5.iso/download",
            approxSizeBytes = 720_000_000L,
            approxSizeLabel = "~685 MB",
            architecture = CpuArchitecture.I386,
            minRamMb = 512,
            recommendedRamMb = 1024,
            categories = setOf(DistroCategory.ANDROID_DESKTOP, DistroCategory.LIGHTWEIGHT),
            desktop = DesktopEnvironmentChoice.ANDROID_STOCK,
            firmwareSupport = setOf(BootFirmwareSupport.LEGACY_BIOS, BootFirmwareSupport.UEFI_IA32),
            supportsPersistence = true,
            isLowRamRescue = false,
            summary = "Ultra-light Android 7.1 Nougat 32-bit ISO supporting 512 MB–1 GB Celeron & Atom netbooks.",
            homepageUrl = "https://www.android-x86.org/",
            platform = OsPlatform.ANDROID,
            familyId = "android_x86",
            familyDisplayName = "Android-x86",
            androidVersionLabel = "Android 7.1",
            androidApiRank = 71
        ),

        // --- PrimeOS (Android 7.1 & Android 11 Gaming / Desktop PC) ---
        DistroCatalogEntry(
            id = "primeos_2_1_3_x64",
            name = "PrimeOS",
            edition = "2.1.3 (Android 11 • 64-bit)",
            version = "2.1.3",
            fileName = "PrimeOS-2.1.3-64-bit.iso",
            url = "https://sourceforge.net/projects/primeos/files/64-bit/PrimeOS-2.1.3-64-bit.iso/download",
            approxSizeBytes = 2_100_000_000L,
            approxSizeLabel = "~1.95 GB",
            architecture = CpuArchitecture.X86_64,
            minRamMb = 2048,
            recommendedRamMb = 4096,
            categories = setOf(DistroCategory.ANDROID_DESKTOP),
            desktop = DesktopEnvironmentChoice.ANDROID_DESKTOP,
            firmwareSupport = setOf(BootFirmwareSupport.LEGACY_BIOS, BootFirmwareSupport.UEFI_64),
            supportsPersistence = true,
            isLowRamRescue = false,
            summary = "Android 11 desktop & gaming build with keyboard Decapro mapping, multi-window taskbar, and Start menu.",
            homepageUrl = "https://www.primeos.in/",
            platform = OsPlatform.ANDROID,
            familyId = "prime_os",
            familyDisplayName = "PrimeOS",
            androidVersionLabel = "Android 11",
            androidApiRank = 110
        ),
        DistroCatalogEntry(
            id = "primeos_mainline_0_6_1_x64",
            name = "PrimeOS",
            edition = "Mainline 0.6.1 (Android 7.1 • Newer x64)",
            version = "0.6.1",
            fileName = "primeos_mainline_0.6.1.iso",
            url = "https://sourceforge.net/projects/primeos/files/0.6.1/primeos_mainline_0.6.1.iso/download",
            approxSizeBytes = 1_300_000_000L,
            approxSizeLabel = "~1.2 GB",
            architecture = CpuArchitecture.X86_64,
            minRamMb = 2048,
            recommendedRamMb = 4096,
            categories = setOf(DistroCategory.ANDROID_DESKTOP, DistroCategory.LIGHTWEIGHT),
            desktop = DesktopEnvironmentChoice.ANDROID_DESKTOP,
            firmwareSupport = setOf(BootFirmwareSupport.LEGACY_BIOS, BootFirmwareSupport.UEFI_64),
            supportsPersistence = true,
            isLowRamRescue = false,
            summary = "Android 7.1 desktop edition with newer Linux kernel drivers for 8th-gen+ Intel/AMD laptops.",
            homepageUrl = "https://www.primeos.in/",
            platform = OsPlatform.ANDROID,
            familyId = "prime_os",
            familyDisplayName = "PrimeOS",
            androidVersionLabel = "Android 7.1",
            androidApiRank = 71
        ),
        DistroCatalogEntry(
            id = "primeos_standard_0_6_1_x64",
            name = "PrimeOS",
            edition = "Standard 0.6.1 (Android 7.1 • 64-bit)",
            version = "0.6.1",
            fileName = "primeos_standard_0.6.1.iso",
            url = "https://sourceforge.net/projects/primeos/files/0.6.1/primeos_standard_0.6.1.iso/download",
            approxSizeBytes = 1_250_000_000L,
            approxSizeLabel = "~1.15 GB",
            architecture = CpuArchitecture.X86_64,
            minRamMb = 1536,
            recommendedRamMb = 2048,
            categories = setOf(DistroCategory.ANDROID_DESKTOP, DistroCategory.LIGHTWEIGHT),
            desktop = DesktopEnvironmentChoice.ANDROID_DESKTOP,
            firmwareSupport = setOf(BootFirmwareSupport.LEGACY_BIOS, BootFirmwareSupport.UEFI_64),
            supportsPersistence = true,
            isLowRamRescue = false,
            summary = "Stable Android 7.1 64-bit edition for Intel 3rd–7th gen laptops & desktops.",
            homepageUrl = "https://www.primeos.in/",
            platform = OsPlatform.ANDROID,
            familyId = "prime_os",
            familyDisplayName = "PrimeOS",
            androidVersionLabel = "Android 7.1",
            androidApiRank = 71
        ),
        DistroCatalogEntry(
            id = "primeos_classic_0_6_1_x86",
            name = "PrimeOS",
            edition = "Classic 0.6.1 (Android 7.1 • 32-bit x86)",
            version = "0.6.1",
            fileName = "primeos_classic_0.6.1.iso",
            url = "https://sourceforge.net/projects/primeos/files/0.6.1/primeos_classic_0.6.1.iso/download",
            approxSizeBytes = 1_100_000_000L,
            approxSizeLabel = "~1.0 GB",
            architecture = CpuArchitecture.I386,
            minRamMb = 1024,
            recommendedRamMb = 2048,
            categories = setOf(DistroCategory.ANDROID_DESKTOP, DistroCategory.LIGHTWEIGHT),
            desktop = DesktopEnvironmentChoice.ANDROID_DESKTOP,
            firmwareSupport = setOf(BootFirmwareSupport.LEGACY_BIOS),
            supportsPersistence = true,
            isLowRamRescue = false,
            summary = "32-bit Android 7.1 desktop edition crafted for low-RAM dual-core & older BIOS machines.",
            homepageUrl = "https://www.primeos.in/",
            platform = OsPlatform.ANDROID,
            familyId = "prime_os",
            familyDisplayName = "PrimeOS",
            androidVersionLabel = "Android 7.1",
            androidApiRank = 71
        ),

        // --- LineageOS TV x86 Family ---
        DistroCatalogEntry(
            id = "lineageos_20_tv_x64",
            name = "LineageOS TV x86",
            edition = "LineageOS 20 TV (Android 13 • x64)",
            version = "20.0",
            fileName = "lineage-20.0-20231105-x86_64-android_tv.iso",
            url = "https://sourceforge.net/projects/lineageos-tv-x86/files/LineageOS-20-TV/lineage-20.0-20231105-x86_64-android_tv.iso/download",
            approxSizeBytes = 1_750_000_000L,
            approxSizeLabel = "~1.6 GB",
            architecture = CpuArchitecture.X86_64,
            minRamMb = 2048,
            recommendedRamMb = 4096,
            categories = setOf(DistroCategory.ANDROID_TV),
            desktop = DesktopEnvironmentChoice.ANDROID_TV,
            firmwareSupport = setOf(BootFirmwareSupport.LEGACY_BIOS, BootFirmwareSupport.UEFI_64),
            supportsPersistence = true,
            isLowRamRescue = false,
            summary = "Turn any HTPC or mini-PC into a full Android 13 Google TV media box with remote-friendly UI.",
            homepageUrl = "https://github.com/LineageOS-TV-x86",
            platform = OsPlatform.ANDROID,
            familyId = "lineageos_android",
            familyDisplayName = "LineageOS TV x86",
            androidVersionLabel = "Android 13 TV",
            androidApiRank = 130
        ),
        DistroCatalogEntry(
            id = "lineageos_20_tv_go_x64",
            name = "LineageOS TV x86",
            edition = "LineageOS 20 TV Go (Android 13 • Low RAM)",
            version = "20.0-Go",
            fileName = "lineage-20.0-20231105-x86_64-android_tv_go.iso",
            url = "https://sourceforge.net/projects/lineageos-tv-x86/files/LineageOS-20-TV/lineage-20.0-20231105-x86_64-android_tv_go.iso/download",
            approxSizeBytes = 1_450_000_000L,
            approxSizeLabel = "~1.35 GB",
            architecture = CpuArchitecture.X86_64,
            minRamMb = 1024,
            recommendedRamMb = 2048,
            categories = setOf(DistroCategory.ANDROID_TV, DistroCategory.LIGHTWEIGHT),
            desktop = DesktopEnvironmentChoice.ANDROID_TV,
            firmwareSupport = setOf(BootFirmwareSupport.LEGACY_BIOS, BootFirmwareSupport.UEFI_64),
            supportsPersistence = true,
            isLowRamRescue = false,
            summary = "Low-memory Android 13 Go TV build tuned for 1–2 GB mini-PCs and older streaming boxes.",
            homepageUrl = "https://github.com/LineageOS-TV-x86",
            platform = OsPlatform.ANDROID,
            familyId = "lineageos_android",
            familyDisplayName = "LineageOS TV x86",
            androidVersionLabel = "Android 13 Go TV",
            androidApiRank = 130
        ),
        DistroCatalogEntry(
            id = "lineageos_19_tv_x64",
            name = "LineageOS TV x86",
            edition = "LineageOS 19.1 TV (Android 12L • x64)",
            version = "19.1",
            fileName = "lineage-19.1-x86_64-android_tv.iso",
            url = "https://sourceforge.net/projects/lineageos-tv-x86/files/LineageOS-19.1-TV/lineage-19.1-x86_64-android_tv.iso/download",
            approxSizeBytes = 1_550_000_000L,
            approxSizeLabel = "~1.45 GB",
            architecture = CpuArchitecture.X86_64,
            minRamMb = 1536,
            recommendedRamMb = 2048,
            categories = setOf(DistroCategory.ANDROID_TV, DistroCategory.LIGHTWEIGHT),
            desktop = DesktopEnvironmentChoice.ANDROID_TV,
            firmwareSupport = setOf(BootFirmwareSupport.LEGACY_BIOS, BootFirmwareSupport.UEFI_64),
            supportsPersistence = true,
            isLowRamRescue = false,
            summary = "Lighter Android 12L Leanback TV build optimized for older mini-PCs and HTPCs.",
            homepageUrl = "https://github.com/LineageOS-TV-x86",
            platform = OsPlatform.ANDROID,
            familyId = "lineageos_android",
            familyDisplayName = "LineageOS TV x86",
            androidVersionLabel = "Android 12L TV",
            androidApiRank = 121
        )
    )

    @Volatile
    private var syncedDynamicEntries: List<DistroCatalogEntry> = emptyList()

    val entries: List<DistroCatalogEntry>
        get() = if (syncedDynamicEntries.isEmpty()) {
            curatedEntries
        } else {
            val existingUrls = curatedEntries.mapTo(HashSet()) { it.fileName.lowercase(Locale.US) }
            val extra = syncedDynamicEntries.filter { it.fileName.lowercase(Locale.US) !in existingUrls }
            // Also upgrade matching curated entries when mirror sync found newer checksum/size/URL
            val updatesById = syncedDynamicEntries.associateBy { it.id }
            curatedEntries.map { base -> updatesById[base.id] ?: base } + extra
        }

    fun updateSyncedEntries(dynamicEntries: List<DistroCatalogEntry>) {
        syncedDynamicEntries = dynamicEntries
    }

    fun clearSyncedEntries() {
        syncedDynamicEntries = emptyList()
    }

    fun evaluate(
        criteria: WizardFilterCriteria,
        sourceEntries: List<DistroCatalogEntry> = entries
    ): List<DistroMatchResult> {
        val needle = criteria.searchQuery.trim().lowercase(Locale.US)
        val scored = sourceEntries.mapNotNull { entry ->
            when (criteria.platformFilter) {
                OsPlatformFilter.LINUX -> if (entry.platform != OsPlatform.LINUX) return@mapNotNull null
                OsPlatformFilter.ANDROID -> if (entry.platform != OsPlatform.ANDROID) return@mapNotNull null
                OsPlatformFilter.ALL -> Unit
            }

            if (needle.isNotEmpty()) {
                val haystack = buildString {
                    append(entry.name).append(' ')
                    append(entry.familyDisplayName).append(' ')
                    append(entry.edition).append(' ')
                    append(entry.version).append(' ')
                    append(entry.fileName).append(' ')
                    append(entry.summary).append(' ')
                    append(entry.desktop.label).append(' ')
                    append(entry.repoName).append(' ')
                    append(entry.androidVersionLabel.orEmpty())
                }.lowercase(Locale.US)
                if (!haystack.contains(needle)) return@mapNotNull null
            }

            var score = 100
            var strict = true
            val reasons = mutableListOf<String>()
            val warnings = mutableListOf<String>()

            // 1. Architecture constraint
            if (criteria.architecture != CpuArchitecture.ANY) {
                if (entry.architecture == criteria.architecture) {
                    reasons.add("${entry.architecture.shortLabel} native")
                } else {
                    strict = false
                    score -= 48
                    warnings.add("Built for ${entry.architecture.shortLabel}")
                }
            } else {
                reasons.add(entry.architecture.shortLabel)
            }

            // 2. RAM constraint
            val ramBudgetMb = criteria.ramTier.maxAvailableMb
            if (entry.minRamMb <= ramBudgetMb) {
                if (entry.recommendedRamMb <= ramBudgetMb) {
                    reasons.add("Smooth on ${criteria.ramTier.shortLabel}")
                } else {
                    score -= 6
                    reasons.add("Runs on ${entry.minRamMb} MB+ RAM")
                }
            } else {
                strict = false
                score -= 42
                warnings.add("Needs ${entry.minRamMb} MB+ RAM")
            }

            // 3. Firmware compatibility
            if (criteria.firmware != BootFirmwareSupport.ANY) {
                if (criteria.firmware in entry.firmwareSupport) {
                    reasons.add(criteria.firmware.shortLabel)
                } else {
                    strict = false
                    score -= 30
                    warnings.add("Firmware: ${entry.firmwareSupport.joinToString("/") { it.shortLabel }}")
                }
            }

            // 4. Category preference
            if (criteria.categories.isNotEmpty()) {
                val overlap = entry.categories.intersect(criteria.categories)
                if (overlap.isNotEmpty()) {
                    score += overlap.size * 4
                    reasons.add(overlap.first().shortLabel)
                } else {
                    strict = false
                    score -= 22
                }
            }

            // 5. Desktop environment preference
            if (criteria.desktop != DesktopEnvironmentChoice.ANY) {
                if (entry.desktop == criteria.desktop || entry.desktop == DesktopEnvironmentChoice.ANY) {
                    score += 4
                    reasons.add(entry.desktop.shortLabel)
                } else {
                    strict = false
                    score -= 18
                }
            }

            // 6. Live Persistence requirement
            if (criteria.requirePersistence) {
                if (entry.supportsPersistence) {
                    score += 5
                    reasons.add("Live Persistence")
                } else {
                    strict = false
                    score -= 24
                    warnings.add("No casper/live persistence")
                }
            }

            // 7. Low-RAM Rescue toggle
            if (criteria.requireLowRamRescue) {
                if (entry.isLowRamRescue) {
                    score += 5
                    reasons.add("Rescue-ready")
                } else {
                    strict = false
                    score -= 24
                }
            }

            if (entry.platform == OsPlatform.ANDROID && !entry.androidVersionLabel.isNullOrBlank()) {
                reasons.add(entry.androidVersionLabel)
            }

            DistroMatchResult(
                entry = entry,
                score = score.coerceIn(5, 100),
                isStrictMatch = strict,
                matchReasons = reasons.distinct().take(4),
                warnings = warnings
            )
        }

        val strictMatches = scored.filter { it.isStrictMatch }
        val chosen = if (criteria.showAllFallback || strictMatches.isEmpty()) {
            scored
        } else {
            strictMatches
        }

        return chosen.sortedWith(
            compareByDescending<DistroMatchResult> { it.isStrictMatch }
                .thenByDescending { it.score }
                .thenByDescending { it.entry.androidApiRank }
                .thenBy { it.entry.approxSizeBytes }
                .thenBy { it.entry.name }
        )
    }

    /**
     * Groups all filtered OS editions into expandable OS families, keeping every family sorted
     * by best compatibility score first (so best-fitting Linux/Android families always float to the top).
     */
    fun groupByFamily(
        criteria: WizardFilterCriteria,
        sourceEntries: List<DistroCatalogEntry> = entries
    ): List<OsFamilyGroup> {
        // Non-destructive evaluation for the catalog view: always retain near-fits with warnings
        val catalogCriteria = criteria.copy(showAllFallback = true)
        val evaluated = evaluate(catalogCriteria, sourceEntries)
        if (evaluated.isEmpty()) return emptyList()

        return evaluated
            .groupBy { it.entry.familyId }
            .map { (famId, items) ->
                val sortedEditions = items.sortedWith(
                    compareByDescending<DistroMatchResult> { it.isStrictMatch }
                        .thenByDescending { it.score }
                        .thenByDescending { it.entry.androidApiRank }
                        .thenBy { it.entry.minRamMb }
                        .thenBy { it.entry.approxSizeBytes }
                )
                val first = sortedEditions.first().entry
                val strictCount = sortedEditions.count { it.isStrictMatch }
                val versionSpan = computeVersionSpan(sortedEditions.map { it.entry })
                OsFamilyGroup(
                    familyId = famId,
                    familyName = first.familyDisplayName,
                    platform = first.platform,
                    versionSpan = versionSpan,
                    repoSources = sortedEditions.map { it.entry.repoName }.distinct(),
                    architectures = sortedEditions.map { it.entry.architecture }.distinct(),
                    matches = sortedEditions,
                    strictCount = strictCount,
                    bestScore = sortedEditions.maxOf { it.score },
                    hasExactMatch = strictCount > 0
                )
            }
            .sortedWith(
                compareByDescending<OsFamilyGroup> { it.hasExactMatch }
                    .thenByDescending { it.bestScore }
                    .thenByDescending { it.strictCount }
                    .thenBy { it.familyName }
            )
    }

    private fun computeVersionSpan(items: List<DistroCatalogEntry>): String {
        val androidLabels = items.mapNotNull { it.androidVersionLabel }.distinct()
        if (androidLabels.isNotEmpty()) {
            return if (androidLabels.size == 1) {
                androidLabels.first()
            } else {
                val sortedByApi = items.filter { it.androidVersionLabel != null }.sortedBy { it.androidApiRank }
                "${sortedByApi.first().androidVersionLabel} – ${sortedByApi.last().androidVersionLabel}"
            }
        }
        val versions = items.map { it.version }.distinct()
        return when {
            versions.isEmpty() -> "Current"
            versions.size == 1 -> versions.first()
            else -> "${versions.first()} • ${versions.size} versions"
        }
    }

    fun applyPreset(preset: PcHardwarePreset): WizardFilterCriteria {
        return WizardFilterCriteria(
            preset = preset,
            platformFilter = preset.platformFilter,
            architecture = preset.architecture,
            ramTier = preset.ramTier,
            firmware = preset.firmware,
            categories = preset.preferredCategories,
            desktop = preset.preferredDesktop,
            requirePersistence = preset.requirePersistence,
            requireLowRamRescue = preset.requireLowRamRescue
        )
    }
}
