package com.example

import com.example.usb.BootFirmwareSupport
import com.example.usb.ChecksumManifestParser
import com.example.usb.CpuArchitecture
import com.example.usb.DesktopEnvironmentChoice
import com.example.usb.DistroCategory
import com.example.usb.DownloadMath
import com.example.usb.IsoCatalogDownloader
import com.example.usb.LinuxDistroCatalog
import com.example.usb.OsPlatform
import com.example.usb.OsPlatformFilter
import com.example.usb.PcHardwarePreset
import com.example.usb.RamRequirementTier
import com.example.usb.RemoteMirrorSyncEngine
import com.example.usb.WizardFilterCriteria
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LinuxWizardAndDownloadTest {

    @Test
    fun `catalog contains rich Linux and Android selection across x86_64, i386, and aarch64`() {
        val entries = LinuxDistroCatalog.entries
        assertTrue("Expected at least 35 curated entries", entries.size >= 35)
        assertTrue(entries.any { it.architecture == CpuArchitecture.X86_64 })
        assertTrue(entries.any { it.architecture == CpuArchitecture.I386 })
        assertTrue(entries.any { it.architecture == CpuArchitecture.AARCH64 })
        assertTrue(entries.all { it.url.startsWith("https://") && it.fileName.endsWith(".iso") })
        assertEquals(entries.size, IsoCatalogDownloader.officialCatalog.size)

        val androidEntries = entries.filter { it.platform == OsPlatform.ANDROID }
        assertTrue("Expected Android 7 through 13 builds", androidEntries.size >= 10)
        assertTrue(androidEntries.any { it.architecture == CpuArchitecture.I386 && it.androidApiRank <= 71 })
        assertTrue(androidEntries.any { it.architecture == CpuArchitecture.X86_64 && it.androidApiRank >= 130 })
        assertTrue(androidEntries.any { it.familyId == "bliss_os" })
        assertTrue(androidEntries.any { it.familyId == "android_x86" })
        assertTrue(androidEntries.any { it.familyId == "prime_os" })
        assertTrue(androidEntries.any { it.familyId == "lineageos_android" })
    }

    @Test
    fun `groupByFamily groups editions by parent OS family and floats best fits first`() {
        val androidGroups = LinuxDistroCatalog.groupByFamily(
            WizardFilterCriteria(
                platformFilter = OsPlatformFilter.ANDROID,
                architecture = CpuArchitecture.I386
            )
        )
        assertTrue(androidGroups.isNotEmpty())
        assertTrue(androidGroups.all { it.platform == OsPlatform.ANDROID })
        assertTrue(androidGroups.first().hasExactMatch)

        val ubuntuGroups = LinuxDistroCatalog.groupByFamily(
            WizardFilterCriteria(searchQuery = "ubuntu")
        )
        val ubuntuFamily = ubuntuGroups.firstOrNull { it.familyId == "ubuntu" }
        assertNotNull(ubuntuFamily)
        assertTrue("Expected multiple Ubuntu editions grouped under Ubuntu", (ubuntuFamily?.matches?.size ?: 0) >= 4)
    }

    @Test
    fun `legacy 32-bit classmate preset prioritizes lightweight 32-bit BIOS-compatible distros`() {
        val criteria = LinuxDistroCatalog.applyPreset(PcHardwarePreset.LEGACY_NETBOOK_32)
        val matches = LinuxDistroCatalog.evaluate(criteria)

        assertTrue(matches.isNotEmpty())
        val strict = matches.filter { it.isStrictMatch }
        assertTrue(strict.isNotEmpty())
        assertTrue(strict.all { it.entry.architecture == CpuArchitecture.I386 })
        assertTrue(strict.all { it.entry.minRamMb <= RamRequirementTier.LOW.maxAvailableMb })
        assertTrue(strict.all { BootFirmwareSupport.LEGACY_BIOS in it.entry.firmwareSupport })
        assertTrue(strict.any { it.entry.id == "antix_23_2_386_base" })
    }

    @Test
    fun `persistence and rescue customization filters strictly when matched`() {
        val criteria = WizardFilterCriteria(
            architecture = CpuArchitecture.X86_64,
            ramTier = RamRequirementTier.LOW,
            firmware = BootFirmwareSupport.UEFI_64,
            categories = setOf(DistroCategory.RESCUE),
            desktop = DesktopEnvironmentChoice.MINIMAL_CLI,
            requirePersistence = true,
            requireLowRamRescue = true
        )
        val matches = LinuxDistroCatalog.evaluate(criteria)
        assertTrue(matches.isNotEmpty())
        val strict = matches.filter { it.isStrictMatch }
        assertTrue(strict.isNotEmpty())
        assertTrue(strict.all {
            it.entry.supportsPersistence &&
                it.entry.isLowRamRescue &&
                it.entry.architecture == CpuArchitecture.X86_64
        })
    }

    @Test
    fun `search query narrows wizard results and fallback shows near fits`() {
        val matches = LinuxDistroCatalog.evaluate(
            WizardFilterCriteria(searchQuery = "mint")
        )
        assertTrue(matches.isNotEmpty())
        assertTrue(matches.all { it.entry.name.contains("Mint", ignoreCase = true) })

        val relaxed = LinuxDistroCatalog.evaluate(
            WizardFilterCriteria(
                architecture = CpuArchitecture.AARCH64,
                categories = setOf(DistroCategory.PRIVACY),
                showAllFallback = true
            )
        )
        assertTrue(relaxed.isNotEmpty())
        assertTrue(relaxed.any { !it.isStrictMatch && it.warnings.isNotEmpty() })
    }

    @Test
    fun `http range resume math handles 206 partial and 200 fresh responses`() {
        val partial = DownloadMath.decideRangeResume(
            httpCode = 206,
            requestedOffset = 1_048_576L,
            contentLength = 2_097_152L,
            contentRangeHeader = "bytes 1048576-3145727/3145728"
        )
        assertTrue(partial.appendToExisting)
        assertEquals(1_048_576L, partial.startingOffsetBytes)
        assertEquals(3_145_728L, partial.totalExpectedBytes)

        val fresh = DownloadMath.decideRangeResume(
            httpCode = 200,
            requestedOffset = 1_048_576L,
            contentLength = 5_000_000L,
            contentRangeHeader = null
        )
        assertFalse(fresh.appendToExisting)
        assertEquals(0L, fresh.startingOffsetBytes)
        assertEquals(5_000_000L, fresh.totalExpectedBytes)
    }

    @Test
    fun `eta and speed formatting cover edge cases cleanly`() {
        assertEquals("--", DownloadMath.formatEta(-1L))
        assertEquals("45s", DownloadMath.formatEta(45L))
        assertEquals("2m 5s", DownloadMath.formatEta(125L))
        assertEquals("1h 5m", DownloadMath.formatEta(3900L))
        assertEquals("10.0 MB/s", DownloadMath.formatSpeed(10L * 1024L * 1024L))
        assertEquals("0.5 MB/s", DownloadMath.formatSpeed(512L * 1024L))
        assertEquals("64 KB/s", DownloadMath.formatSpeed(64L * 1024L))
        assertTrue(DownloadMath.isRetryableHttpCode(503))
        assertTrue(DownloadMath.isRetryableHttpCode(429))
        assertFalse(DownloadMath.isRetryableHttpCode(404))
    }

    @Test
    fun `checksum manifest parser extracts sha256 from GNU, BSD, and single-hash formats`() {
        val sampleHash = "a1b2c3d4e5f60718293a4b5c6d7e8f90a1b2c3d4e5f60718293a4b5c6d7e8f90"
        val otherHash = "0000000000000000000000000000000000000000000000000000000000000000"

        val gnuManifest = """
            $otherHash  other-image.iso
            $sampleHash *linuxmint-22.1-xfce-64bit.iso
        """.trimIndent()
        assertEquals(
            sampleHash,
            ChecksumManifestParser.extractSha256ForFile(gnuManifest, "linuxmint-22.1-xfce-64bit.iso")
        )

        val bsdManifest = """
            # Fedora CHECKSUM
            SHA256 (Fedora-Workstation-Live-43-1.6.x86_64.iso) = $sampleHash
        """.trimIndent()
        assertEquals(
            sampleHash,
            ChecksumManifestParser.extractSha256ForFile(bsdManifest, "Fedora-Workstation-Live-43-1.6.x86_64.iso")
        )

        val singleHash = "$sampleHash\n"
        assertEquals(
            sampleHash,
            ChecksumManifestParser.extractSha256ForFile(singleHash, "alpine-virt-3.21.0-x86_64.iso")
        )

        assertNull(
            ChecksumManifestParser.extractSha256ForFile(gnuManifest, "missing-distro.iso")
        )
    }

    @Test
    fun `remote mirror parsers decode Alpine YAML, SourceForge Android RSS, Ubuntu JSON, and Fedora JSON`() {
        val sampleHash = "a1b2c3d4e5f60718293a4b5c6d7e8f90a1b2c3d4e5f60718293a4b5c6d7e8f90"

        val alpineYaml = """
            ---
            - branch: v3.21
              arch: x86_64
              version: 3.21.3
              flavor: alpine-standard
              file: alpine-standard-3.21.3-x86_64.iso
              size: 230686720
              sha256: $sampleHash
            - branch: v3.21
              arch: x86_64
              version: 3.21.3
              flavor: alpine-netboot
              file: alpine-netboot-3.21.3-x86_64.tar.gz
              size: 50000000
              sha256: $sampleHash
        """.trimIndent()
        val alpineParsed = RemoteMirrorSyncEngine.parseAlpineReleasesYaml(
            alpineYaml,
            CpuArchitecture.X86_64,
            "https://dl-cdn.alpinelinux.org/alpine/latest-stable/releases/x86_64"
        )
        assertEquals(1, alpineParsed.size)
        assertEquals("alpine-standard-3.21.3-x86_64.iso", alpineParsed.first().fileName)
        assertEquals(sampleHash, alpineParsed.first().expectedSha256)

        val sfXml = """
            <?xml version="1.0" encoding="utf-8"?>
            <rss version="2.0" xmlns:media="http://video.search.yahoo.com/mrss/">
              <channel>
                <item>
                  <title>/Official/BlissOS16/gapps/Bliss-v16.9.7-x86_64-OFFICIAL-gapps-20240703.iso</title>
                  <link>https://sourceforge.net/projects/blissos-x86/files/Official/BlissOS16/gapps/Bliss-v16.9.7-x86_64-OFFICIAL-gapps-20240703.iso/download</link>
                  <media:content filesize="2684354560" url="https://sourceforge.net/projects/blissos-x86/files/Official/BlissOS16/gapps/Bliss-v16.9.7-x86_64-OFFICIAL-gapps-20240703.iso/download" />
                </item>
                <item>
                  <title>/Official/BlissOS16/debug/ignore-debug.iso</title>
                  <link>https://sourceforge.net/projects/blissos-x86/files/ignore-debug.iso/download</link>
                </item>
              </channel>
            </rss>
        """.trimIndent()
        val sfParsed = RemoteMirrorSyncEngine.parseSourceForgeRss(sfXml, "blissos-x86")
        assertEquals(1, sfParsed.size)
        assertEquals(OsPlatform.ANDROID, sfParsed.first().platform)
        assertEquals("Android 13", sfParsed.first().androidVersionLabel)
        assertEquals(CpuArchitecture.X86_64, sfParsed.first().architecture)

        val ubuntuJson = """
            {
              "products": {
                "com.ubuntu.releases:desktop:amd64": {
                  "arch": "amd64",
                  "version": "24.04.2",
                  "release_title": "24.04.2 LTS",
                  "versions": {
                    "20250215": {
                      "items": {
                        "iso": {
                          "path": "24.04.2/ubuntu-24.04.2-desktop-amd64.iso",
                          "size": 6320000000,
                          "sha256": "$sampleHash"
                        }
                      }
                    }
                  }
                }
              }
            }
        """.trimIndent()
        val ubuntuParsed = RemoteMirrorSyncEngine.parseUbuntuStreamsJson(ubuntuJson)
        assertEquals(1, ubuntuParsed.size)
        assertEquals("ubuntu-24.04.2-desktop-amd64.iso", ubuntuParsed.first().fileName)
        assertEquals(sampleHash, ubuntuParsed.first().expectedSha256)

        val fedoraJson = """
            [
              {
                "version": "43",
                "arch": "x86_64",
                "variant": "Workstation",
                "subvariant": "Workstation",
                "link": "https://download.fedoraproject.org/pub/fedora/linux/releases/43/Workstation/x86_64/iso/Fedora-Workstation-Live-43-1.6.x86_64.iso",
                "size": "2400000000",
                "sha256": "$sampleHash"
              }
            ]
        """.trimIndent()
        val fedoraParsed = RemoteMirrorSyncEngine.parseFedoraReleasesJson(fedoraJson)
        assertEquals(1, fedoraParsed.size)
        assertEquals("Fedora-Workstation-Live-43-1.6.x86_64.iso", fedoraParsed.first().fileName)
        assertEquals(sampleHash, fedoraParsed.first().expectedSha256)
    }
}
