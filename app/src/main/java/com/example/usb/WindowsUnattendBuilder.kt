package com.example.usb

import java.util.Locale

data class WindowsCustomOptions(
    val bypassTpmSecureBootRam: Boolean = false,
    val bypassMicrosoftAccount: Boolean = false,
    val disableBitLocker: Boolean = false,
    val disableDataCollection: Boolean = false,
    val createLocalUser: Boolean = false,
    val localUsername: String = "Admin",
    val setRegionalOptions: Boolean = false,
    val regionalLocaleTag: String = ""
) {
    val hasAnyCustomization: Boolean
        get() = bypassTpmSecureBootRam ||
            bypassMicrosoftAccount ||
            disableBitLocker ||
            disableDataCollection ||
            (createLocalUser && localUsername.isNotBlank()) ||
            setRegionalOptions
}

/**
 * Generates Windows Setup `autounattend.xml` and `autorun.inf` (Extended Label) payloads
 * placed at the root of a flashed USB drive, matching Rufus's Windows User Experience options.
 */
object WindowsUnattendBuilder {

    fun buildAutounattendXml(options: WindowsCustomOptions): String {
        val peCommands = mutableListOf<String>()
        if (options.bypassTpmSecureBootRam) {
            peCommands.add("reg add HKLM\\SYSTEM\\Setup\\LabConfig /v BypassTPMCheck /t REG_DWORD /d 1 /f")
            peCommands.add("reg add HKLM\\SYSTEM\\Setup\\LabConfig /v BypassSecureBootCheck /t REG_DWORD /d 1 /f")
            peCommands.add("reg add HKLM\\SYSTEM\\Setup\\LabConfig /v BypassRAMCheck /t REG_DWORD /d 1 /f")
            peCommands.add("reg add HKLM\\SYSTEM\\Setup\\LabConfig /v BypassCPUCheck /t REG_DWORD /d 1 /f")
            peCommands.add("reg add HKLM\\SYSTEM\\Setup\\LabConfig /v BypassStorageCheck /t REG_DWORD /d 1 /f")
        }

        val specializeCommands = mutableListOf<String>()
        if (options.bypassMicrosoftAccount) {
            specializeCommands.add("reg add HKLM\\SOFTWARE\\Microsoft\\Windows\\CurrentVersion\\OOBE /v BypassNRO /t REG_DWORD /d 1 /f")
        }
        if (options.disableBitLocker) {
            specializeCommands.add("reg add HKLM\\SYSTEM\\CurrentControlSet\\Control\\BitLocker /v PreventDeviceEncryption /t REG_DWORD /d 1 /f")
        }

        val safeUser = options.localUsername
            .replace(Regex("[^a-zA-Z0-9._-]"), "")
            .take(20)
            .ifBlank { "Admin" }

        val localeTag = options.regionalLocaleTag
            .ifBlank { Locale.getDefault().toLanguageTag() }
            .replace(Regex("[^a-zA-Z0-9-]"), "")
            .ifBlank { "en-US" }

        return buildString {
            appendLine("""<?xml version="1.0" encoding="utf-8"?>""")
            appendLine("""<unattend xmlns="urn:schemas-microsoft-com:unattend">""")

            if (peCommands.isNotEmpty() || options.setRegionalOptions) {
                appendLine("""  <settings pass="windowsPE">""")
                if (options.setRegionalOptions) {
                    appendLine("""    <component name="Microsoft-Windows-International-Core-WinPE" processorArchitecture="amd64" publicKeyToken="31bf3856ad364e35" language="neutral" versionScope="nonSxS" xmlns:wcm="http://schemas.microsoft.com/WMIConfig/2002/State">""")
                    appendLine("""      <SetupUILanguage>""")
                    appendLine("""        <UILanguage>$localeTag</UILanguage>""")
                    appendLine("""      </SetupUILanguage>""")
                    appendLine("""      <InputLocale>$localeTag</InputLocale>""")
                    appendLine("""      <SystemLocale>$localeTag</SystemLocale>""")
                    appendLine("""      <UILanguage>$localeTag</UILanguage>""")
                    appendLine("""      <UserLocale>$localeTag</UserLocale>""")
                    appendLine("""    </component>""")
                }
                if (peCommands.isNotEmpty()) {
                    appendLine("""    <component name="Microsoft-Windows-Setup" processorArchitecture="amd64" publicKeyToken="31bf3856ad364e35" language="neutral" versionScope="nonSxS" xmlns:wcm="http://schemas.microsoft.com/WMIConfig/2002/State">""")
                    appendLine("""      <RunSynchronous>""")
                    peCommands.forEachIndexed { idx, cmd ->
                        appendLine("""        <RunSynchronousCommand wcm:action="add">""")
                        appendLine("""          <Order>${idx + 1}</Order>""")
                        appendLine("""          <Path>cmd /c $cmd</Path>""")
                        appendLine("""        </RunSynchronousCommand>""")
                    }
                    appendLine("""      </RunSynchronous>""")
                    appendLine("""    </component>""")
                }
                appendLine("""  </settings>""")
            }

            if (specializeCommands.isNotEmpty()) {
                appendLine("""  <settings pass="specialize">""")
                appendLine("""    <component name="Microsoft-Windows-Deployment" processorArchitecture="amd64" publicKeyToken="31bf3856ad364e35" language="neutral" versionScope="nonSxS" xmlns:wcm="http://schemas.microsoft.com/WMIConfig/2002/State">""")
                appendLine("""      <RunSynchronous>""")
                specializeCommands.forEachIndexed { idx, cmd ->
                    appendLine("""        <RunSynchronousCommand wcm:action="add">""")
                    appendLine("""          <Order>${idx + 1}</Order>""")
                    appendLine("""          <Path>cmd /c $cmd</Path>""")
                    appendLine("""        </RunSynchronousCommand>""")
                }
                appendLine("""      </RunSynchronous>""")
                appendLine("""    </component>""")
                appendLine("""  </settings>""")
            }

            if (options.disableDataCollection || options.createLocalUser || options.bypassMicrosoftAccount || options.setRegionalOptions) {
                appendLine("""  <settings pass="oobeSystem">""")
                if (options.setRegionalOptions) {
                    appendLine("""    <component name="Microsoft-Windows-International-Core" processorArchitecture="amd64" publicKeyToken="31bf3856ad364e35" language="neutral" versionScope="nonSxS" xmlns:wcm="http://schemas.microsoft.com/WMIConfig/2002/State">""")
                    appendLine("""      <InputLocale>$localeTag</InputLocale>""")
                    appendLine("""      <SystemLocale>$localeTag</SystemLocale>""")
                    appendLine("""      <UILanguage>$localeTag</UILanguage>""")
                    appendLine("""      <UserLocale>$localeTag</UserLocale>""")
                    appendLine("""    </component>""")
                }
                if (options.disableDataCollection || options.createLocalUser || options.bypassMicrosoftAccount) {
                    appendLine("""    <component name="Microsoft-Windows-Shell-Setup" processorArchitecture="amd64" publicKeyToken="31bf3856ad364e35" language="neutral" versionScope="nonSxS" xmlns:wcm="http://schemas.microsoft.com/WMIConfig/2002/State">""")
                    if (options.disableDataCollection || options.bypassMicrosoftAccount) {
                        appendLine("""      <OOBE>""")
                        if (options.disableDataCollection) {
                            appendLine("""        <HideEULAPage>true</HideEULAPage>""")
                            appendLine("""        <HideOEMRegistrationScreen>true</HideOEMRegistrationScreen>""")
                            appendLine("""        <HideOnlineAccountScreens>true</HideOnlineAccountScreens>""")
                            appendLine("""        <HideWirelessSetupInOOBE>false</HideWirelessSetupInOOBE>""")
                            appendLine("""        <ProtectYourPC>3</ProtectYourPC>""")
                        }
                        if (options.bypassMicrosoftAccount) {
                            appendLine("""        <HideLocalAccountScreen>false</HideLocalAccountScreen>""")
                        }
                        appendLine("""      </OOBE>""")
                    }
                    if (options.createLocalUser) {
                        appendLine("""      <UserAccounts>""")
                        appendLine("""        <LocalAccounts>""")
                        appendLine("""          <LocalAccount wcm:action="add">""")
                        appendLine("""            <Name>$safeUser</Name>""")
                        appendLine("""            <DisplayName>$safeUser</DisplayName>""")
                        appendLine("""            <Group>Administrators</Group>""")
                        appendLine("""            <Password><Value></Value><PlainText>true</PlainText></Password>""")
                        appendLine("""          </LocalAccount>""")
                        appendLine("""        </LocalAccounts>""")
                        appendLine("""      </UserAccounts>""")
                    }
                    appendLine("""    </component>""")
                }
                appendLine("""  </settings>""")
            }

            appendLine("""</unattend>""")
        }
    }

    fun buildAutorunInf(volumeLabel: String): String {
        val clean = volumeLabel.trim().ifBlank { "USBFORGE" }.take(32)
        return "[AutoRun]\r\nLABEL=$clean\r\n"
    }
}
