package com.example.usb

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import android.os.Build
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class UsbDeviceManager(private val context: Context) {

    companion object {
        const val ACTION_USB_PERMISSION = "com.example.usb.ACTION_USB_PERMISSION"
        private const val USB_CLASS_MASS_STORAGE = 8
        private const val USB_SUBCLASS_SCSI = 6
        private const val USB_PROTOCOL_BOT = 80
    }

    private val usbManager: UsbManager? =
        context.getSystemService(Context.USB_SERVICE) as? UsbManager

    private val _isUsbHostSupported = MutableStateFlow(
        context.packageManager.hasSystemFeature(PackageManager.FEATURE_USB_HOST)
    )
    val isUsbHostSupported: StateFlow<Boolean> = _isUsbHostSupported.asStateFlow()

    private val _devices = MutableStateFlow<List<UsbDeviceInfo>>(emptyList())
    val devices: StateFlow<List<UsbDeviceInfo>> = _devices.asStateFlow()

    private val _lastPermissionEvent = MutableStateFlow<String?>(null)
    val lastPermissionEvent: StateFlow<String?> = _lastPermissionEvent.asStateFlow()

    private var registered = false

    private val usbReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            when (intent?.action) {
                ACTION_USB_PERMISSION -> {
                    val device: UsbDevice? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        intent.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
                    } else {
                        @Suppress("DEPRECATION")
                        intent.getParcelableExtra(UsbManager.EXTRA_DEVICE)
                    }
                    val granted = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)
                    val label = device?.productName ?: device?.deviceName ?: "USB Device"
                    _lastPermissionEvent.value = if (granted) {
                        "USB hardware access granted for $label"
                    } else {
                        "USB hardware access denied for $label"
                    }
                    refreshDevices()
                }
                UsbManager.ACTION_USB_DEVICE_ATTACHED,
                UsbManager.ACTION_USB_DEVICE_DETACHED -> {
                    refreshDevices()
                }
            }
        }
    }

    fun startMonitoring() {
        if (registered) {
            refreshDevices()
            return
        }
        val filter = IntentFilter().apply {
            addAction(ACTION_USB_PERMISSION)
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }
        ContextCompat.registerReceiver(
            context,
            usbReceiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        registered = true
        refreshDevices()
    }

    fun stopMonitoring() {
        if (!registered) return
        try {
            context.unregisterReceiver(usbReceiver)
        } catch (_: IllegalArgumentException) {
        }
        registered = false
    }

    fun refreshDevices() {
        val manager = usbManager ?: run {
            _devices.value = emptyList()
            return
        }
        val list = manager.deviceList.values
            .sortedBy { it.deviceId }
            .map { device -> mapDevice(manager, device) }
        _devices.value = list
    }

    fun requestPermission(deviceId: Int) {
        val manager = usbManager ?: return
        val device = manager.deviceList.values.firstOrNull { it.deviceId == deviceId } ?: return
        if (manager.hasPermission(device)) {
            _lastPermissionEvent.value = "Permission already granted for ${device.productName ?: device.deviceName}"
            refreshDevices()
            return
        }
        val intent = Intent(ACTION_USB_PERMISSION).apply {
            setPackage(context.packageName)
        }
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
        } else {
            PendingIntent.FLAG_UPDATE_CURRENT
        }
        val pendingIntent = PendingIntent.getBroadcast(context, deviceId, intent, flags)
        manager.requestPermission(device, pendingIntent)
    }

    fun getRawDevice(deviceId: Int): UsbDevice? {
        return usbManager?.deviceList?.values?.firstOrNull { it.deviceId == deviceId }
    }

    fun openDeviceConnection(deviceId: Int): UsbDeviceConnection? {
        val manager = usbManager ?: return null
        val device = getRawDevice(deviceId) ?: return null
        if (!manager.hasPermission(device)) return null
        return manager.openDevice(device)
    }

    fun clearPermissionEvent() {
        _lastPermissionEvent.value = null
    }

    private fun mapDevice(manager: UsbManager, device: UsbDevice): UsbDeviceInfo {
        val hasPerm = try {
            manager.hasPermission(device)
        } catch (_: Exception) {
            false
        }

        val serial = if (hasPerm) {
            try {
                device.serialNumber
            } catch (_: SecurityException) {
                null
            }
        } else {
            null
        }

        var massStorageInterfaceId: Int? = null
        var bulkInAddr: Int? = null
        var bulkOutAddr: Int? = null

        val ifaceInfos = (0 until device.interfaceCount).map { idx ->
            val iface = device.getInterface(idx)
            val endpoints = (0 until iface.endpointCount).map { epIdx ->
                val ep = iface.getEndpoint(epIdx)
                UsbEndpointInfo(
                    address = ep.address,
                    direction = if (ep.direction == UsbConstants.USB_DIR_IN) "IN" else "OUT",
                    type = endpointTypeName(ep.type),
                    maxPacketSize = ep.maxPacketSize
                )
            }
            val isBot = isMassStorageInterface(iface)
            if (isBot && massStorageInterfaceId == null) {
                var foundIn: UsbEndpoint? = null
                var foundOut: UsbEndpoint? = null
                for (epIdx in 0 until iface.endpointCount) {
                    val ep = iface.getEndpoint(epIdx)
                    if (ep.type == UsbConstants.USB_ENDPOINT_XFER_BULK) {
                        if (ep.direction == UsbConstants.USB_DIR_IN && foundIn == null) {
                            foundIn = ep
                        } else if (ep.direction == UsbConstants.USB_DIR_OUT && foundOut == null) {
                            foundOut = ep
                        }
                    }
                }
                if (foundIn != null && foundOut != null) {
                    massStorageInterfaceId = iface.id
                    bulkInAddr = foundIn.address
                    bulkOutAddr = foundOut.address
                }
            }
            UsbInterfaceInfo(
                id = iface.id,
                interfaceClass = iface.interfaceClass,
                interfaceSubclass = iface.interfaceSubclass,
                interfaceProtocol = iface.interfaceProtocol,
                classLabel = usbClassName(iface.interfaceClass),
                isMassStorageBot = isBot,
                endpoints = endpoints
            )
        }

        val primaryClassLabel = if (device.deviceClass == UsbConstants.USB_CLASS_PER_INTERFACE && ifaceInfos.isNotEmpty()) {
            ifaceInfos.first().classLabel
        } else {
            usbClassName(device.deviceClass)
        }

        return UsbDeviceInfo(
            deviceId = device.deviceId,
            deviceName = device.deviceName,
            productName = device.productName?.takeIf { it.isNotBlank() } ?: "USB Device #${device.deviceId}",
            manufacturerName = device.manufacturerName?.takeIf { it.isNotBlank() } ?: "Unknown Manufacturer",
            serialNumber = serial,
            vendorId = device.vendorId,
            productId = device.productId,
            deviceClass = device.deviceClass,
            deviceSubclass = device.deviceSubclass,
            deviceProtocol = device.deviceProtocol,
            usbVersion = device.version,
            classLabel = primaryClassLabel,
            interfaces = ifaceInfos,
            hasPermission = hasPerm,
            isMassStorage = massStorageInterfaceId != null,
            massStorageInterfaceId = massStorageInterfaceId,
            bulkInEndpointAddress = bulkInAddr,
            bulkOutEndpointAddress = bulkOutAddr
        )
    }

    private fun isMassStorageInterface(iface: UsbInterface): Boolean {
        return iface.interfaceClass == USB_CLASS_MASS_STORAGE &&
            (iface.interfaceSubclass == USB_SUBCLASS_SCSI || iface.interfaceSubclass == 5 || iface.interfaceSubclass == 2) &&
            iface.interfaceProtocol == USB_PROTOCOL_BOT
    }

    private fun endpointTypeName(type: Int): String = when (type) {
        UsbConstants.USB_ENDPOINT_XFER_CONTROL -> "Control"
        UsbConstants.USB_ENDPOINT_XFER_ISOC -> "Isochronous"
        UsbConstants.USB_ENDPOINT_XFER_BULK -> "Bulk"
        UsbConstants.USB_ENDPOINT_XFER_INT -> "Interrupt"
        else -> "Type($type)"
    }

    private fun usbClassName(usbClass: Int): String = when (usbClass) {
        UsbConstants.USB_CLASS_PER_INTERFACE -> "Composite / Interface-defined"
        UsbConstants.USB_CLASS_AUDIO -> "Audio"
        UsbConstants.USB_CLASS_COMM -> "CDC / Communications"
        UsbConstants.USB_CLASS_HID -> "HID (Keyboard / Mouse)"
        UsbConstants.USB_CLASS_PHYSICA -> "Physical"
        UsbConstants.USB_CLASS_STILL_IMAGE -> "Still Image / MTP"
        UsbConstants.USB_CLASS_PRINTER -> "Printer"
        UsbConstants.USB_CLASS_MASS_STORAGE -> "Mass Storage (MSC)"
        UsbConstants.USB_CLASS_HUB -> "USB Hub"
        UsbConstants.USB_CLASS_CDC_DATA -> "CDC Data"
        UsbConstants.USB_CLASS_CSCID -> "Smart Card"
        UsbConstants.USB_CLASS_VIDEO -> "Video (UVC)"
        UsbConstants.USB_CLASS_WIRELESS_CONTROLLER -> "Wireless / Bluetooth"
        UsbConstants.USB_CLASS_VENDOR_SPEC -> "Vendor Specific"
        else -> "Class 0x${usbClass.toString(16).uppercase()}"
    }
}
