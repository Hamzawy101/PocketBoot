package com.example

import com.example.service.UsbFlashService
import com.example.service.UsbFlashService.Companion.FlashServiceController
import com.example.service.UsbFlashService.Companion.StartDecision
import com.example.usb.FlashProgressState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class UsbFlashServiceTest {

    @Test
    fun `item 1a - stale terminal progress state is reset before observing so new flash does not stop immediately`() = runTest {
        val staleStates = listOf(
            FlashProgressState.Completed(
                imageName = "old.iso",
                targetDeviceName = "OldUSB",
                bytesWritten = 1024L,
                averageSpeedMbps = 10.0,
                durationMs = 1000L,
                verified = true
            ),
            FlashProgressState.Failed(
                imageName = "old.iso",
                targetDeviceName = "OldUSB",
                reason = "old error"
            ),
            FlashProgressState.Cancelled
        )

        for (stale in staleStates) {
            val flow = MutableStateFlow<FlashProgressState>(stale)
            val events = mutableListOf<String>()
            var stopSelfCalled = false

            val controller = object : FlashServiceController {
                override val isFlashRunning: Boolean = false
                override fun ensureForeground(title: String, text: String, indeterminate: Boolean, ongoing: Boolean) {
                    events.add("ensureForeground")
                }
                override fun resetProgressState() {
                    events.add("reset")
                    flow.value = FlashProgressState.Idle
                }
                override fun requestCancel() {
                    events.add("cancel")
                }
                override fun acquireWakeLock() {
                    events.add("wakeLock")
                }
                override fun observeProgress() {
                    events.add("observe")
                    UsbFlashService.observeProgressState(
                        progressFlow = flow,
                        scope = this@runTest.backgroundScope,
                        onActive = { events.add("active") },
                        onCompleted = { stopSelfCalled = true },
                        onFailed = { stopSelfCalled = true },
                        onCancelled = { stopSelfCalled = true }
                    )
                }
                override fun launchFlash() {
                    events.add("launch")
                }
                override fun stopAndClearForeground() {
                    stopSelfCalled = true
                    events.add("stop")
                }
                override fun logWarning(message: String) {
                    events.add("warn:$message")
                }
            }

            val decision = UsbFlashService.dispatchStartAction(
                action = UsbFlashService.ACTION_START_FLASH,
                hasUri = true,
                hasDevice = true,
                imageName = "new.iso",
                deviceName = "NewUSB",
                controller = controller
            )
            advanceUntilIdle()

            assertEquals("Expected STARTED for stale state $stale", StartDecision.STARTED, decision)
            assertEquals("Progress must reset to Idle before observing", FlashProgressState.Idle, flow.value)
            assertFalse("Stale state $stale must NOT immediately trigger stopSelf", stopSelfCalled)
            assertTrue("ensureForeground must precede reset", events.indexOf("ensureForeground") < events.indexOf("reset"))
            assertTrue("reset must precede observe", events.indexOf("reset") < events.indexOf("observe"))
            assertTrue("observe must precede launch", events.indexOf("observe") < events.indexOf("launch"))
        }
    }

    @Test
    fun `item 1b - concurrent start request is rejected without cancelling or resetting active flash`() {
        val controller = FakeController(isRunning = true)

        val decision = UsbFlashService.dispatchStartAction(
            action = UsbFlashService.ACTION_START_FLASH,
            hasUri = true,
            hasDevice = true,
            imageName = "second.iso",
            deviceName = "DriveB",
            controller = controller
        )

        assertEquals(StartDecision.REJECTED_ALREADY_RUNNING, decision)
        assertTrue("startForeground must still be called on rejected start", controller.events.first() == "ensureForeground")
        assertFalse("Active flash must NOT be cancelled", controller.events.contains("cancel"))
        assertFalse("Active state must NOT be reset", controller.events.contains("reset"))
        assertFalse("Observer must NOT be replaced", controller.events.contains("observe"))
        assertFalse("Second flash must NOT be launched", controller.events.contains("launch"))
        assertFalse("Active service must NOT be stopped", controller.events.contains("stop"))
        assertTrue("Rejection should be logged", controller.events.any { it.startsWith("warn:") })
    }

    @Test
    fun `item 1c - every early return calls ensureForeground before returning`() {
        val cases = listOf(
            Triple(UsbFlashService.ACTION_ABORT_FLASH, false, StartDecision.ABORT_NO_ACTIVE_FLASH),
            Triple(UsbFlashService.ACTION_ABORT_FLASH, true, StartDecision.ABORT_REQUESTED),
            Triple(null, false, StartDecision.INVALID_REQUEST),
            Triple("com.example.UNKNOWN", false, StartDecision.INVALID_REQUEST)
        )

        for ((action, running, expected) in cases) {
            val controller = FakeController(isRunning = running)
            val decision = UsbFlashService.dispatchStartAction(
                action = action,
                hasUri = false,
                hasDevice = false,
                imageName = "img.iso",
                deviceName = null,
                controller = controller
            )
            assertEquals("Decision mismatch for action=$action running=$running", expected, decision)
            assertEquals(
                "ensureForeground must be called first for action=$action running=$running",
                "ensureForeground",
                controller.events.firstOrNull()
            )
            if (!running) {
                assertTrue("Idle early return must stop cleanly", controller.events.contains("stop"))
            } else {
                assertTrue("Active abort must request cancel without immediate stop", controller.events.contains("cancel"))
                assertFalse("Active abort must wait for Cancelled state before stopping", controller.events.contains("stop"))
            }
        }

        // Missing URI on ACTION_START_FLASH
        val missingUri = FakeController(isRunning = false)
        assertEquals(
            StartDecision.INVALID_REQUEST,
            UsbFlashService.dispatchStartAction(UsbFlashService.ACTION_START_FLASH, hasUri = false, hasDevice = true, "a.iso", "USB", missingUri)
        )
        assertEquals("ensureForeground", missingUri.events.firstOrNull())
        assertTrue(missingUri.events.contains("stop"))

        // Missing device on ACTION_START_FLASH
        val missingDevice = FakeController(isRunning = false)
        assertEquals(
            StartDecision.INVALID_REQUEST,
            UsbFlashService.dispatchStartAction(UsbFlashService.ACTION_START_FLASH, hasUri = true, hasDevice = false, "a.iso", null, missingDevice)
        )
        assertEquals("ensureForeground", missingDevice.events.firstOrNull())
        assertTrue(missingDevice.events.contains("stop"))
    }

    @Test
    fun `item 2a - wake lock renews periodically while flashing and always releases on stop`() = runTest {
        val acquireTimeouts = mutableListOf<Long>()
        var releaseCount = 0
        var held = false

        val lease = object : UsbFlashService.Companion.WakeLockLease {
            override val isHeld: Boolean get() = held
            override fun acquire(timeoutMs: Long) {
                held = true
                acquireTimeouts.add(timeoutMs)
            }
            override fun release() {
                held = false
                releaseCount++
            }
        }

        val controller = UsbFlashService.Companion.RenewingWakeLockController(
            leaseMs = 10_000L,
            renewIntervalMs = 4_000L
        )
        controller.acquireAndRenew(backgroundScope) { lease }
        assertEquals(listOf(10_000L), acquireTimeouts)
        assertTrue(held)

        testScheduler.advanceTimeBy(4_001L)
        assertEquals("Wake lock must renew after renewIntervalMs", 2, acquireTimeouts.size)
        testScheduler.advanceTimeBy(8_000L)
        assertEquals("Wake lock must continue renewing for long flashes", 4, acquireTimeouts.size)

        controller.release()
        assertFalse("Wake lock must be released when controller stops", held)
        assertEquals(1, releaseCount)

        // Confirm renewal stopped after release
        testScheduler.advanceTimeBy(20_000L)
        assertEquals("Wake lock must not re-acquire after release", 4, acquireTimeouts.size)
    }

    @Test
    fun `item 2b - foreground service timeout cancels flash, notifies, releases wake lock, and stops startId`() {
        val events = mutableListOf<String>()
        val controller = object : UsbFlashService.Companion.TimeoutController {
            override fun logTimeout(message: String) {
                events.add("log:$message")
            }
            override fun requestCancel() {
                events.add("cancel")
            }
            override fun cancelObserverAndFlash() {
                events.add("cancelJobs")
            }
            override fun postTimeoutNotification(title: String, text: String) {
                events.add("notify:$title")
            }
            override fun releaseWakeLock() {
                events.add("releaseWakeLock")
            }
            override fun detachAndStop(startId: Int) {
                events.add("stop:$startId")
            }
        }

        UsbFlashService.handleForegroundServiceTimeout(startId = 42, fgsType = 1, controller = controller)

        assertTrue(events.any { it.startsWith("log:") && it.contains("fgsType=1") })
        assertTrue(events.contains("cancel"))
        assertTrue(events.contains("cancelJobs"))
        assertTrue(events.any { it.startsWith("notify:") })
        assertTrue(events.contains("releaseWakeLock"))
        assertEquals("stop:42", events.last())
    }

    private class FakeController(private val isRunning: Boolean) : FlashServiceController {
        val events = mutableListOf<String>()
        override val isFlashRunning: Boolean get() = isRunning

        override fun ensureForeground(title: String, text: String, indeterminate: Boolean, ongoing: Boolean) {
            events.add("ensureForeground")
        }

        override fun resetProgressState() {
            events.add("reset")
        }

        override fun requestCancel() {
            events.add("cancel")
        }

        override fun acquireWakeLock() {
            events.add("wakeLock")
        }

        override fun observeProgress() {
            events.add("observe")
        }

        override fun launchFlash() {
            events.add("launch")
        }

        override fun stopAndClearForeground() {
            events.add("stop")
        }

        override fun logWarning(message: String) {
            events.add("warn:$message")
        }
    }
}
