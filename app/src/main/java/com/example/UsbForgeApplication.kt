package com.example

import android.app.Application
import com.example.data.local.AppDatabase
import com.example.data.local.SettingsRepository
import com.example.data.repository.DownloadQueueRepository
import com.example.data.repository.HistoryRepository
import com.example.root.RootGadgetController
import com.example.usb.UsbDeviceManager
import com.example.usb.UsbFlashEngine

class UsbForgeApplication : Application() {
    lateinit var database: AppDatabase
        private set
    lateinit var historyRepository: HistoryRepository
        private set
    lateinit var downloadQueueRepository: DownloadQueueRepository
        private set
    lateinit var settingsRepository: SettingsRepository
        private set
    lateinit var usbDeviceManager: UsbDeviceManager
        private set
    lateinit var flashEngine: UsbFlashEngine
        private set
    lateinit var rootGadgetController: RootGadgetController
        private set

    override fun onCreate() {
        super.onCreate()
        database = AppDatabase.getInstance(this)
        historyRepository = HistoryRepository(database.usbForgeDao())
        downloadQueueRepository = DownloadQueueRepository(this, database.usbForgeDao())
        settingsRepository = SettingsRepository(this)
        usbDeviceManager = UsbDeviceManager(this)
        flashEngine = UsbFlashEngine(this, usbDeviceManager, historyRepository)
        rootGadgetController = RootGadgetController(this)
    }
}
