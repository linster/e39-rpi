package ca.stefanm.ibus.lib.hardwareDrivers.usb

import ca.stefanm.ibus.configuration.CarPlatformConfiguration.MachineType
import ca.stefanm.ibus.gui.menu.widgets.bottombar.chips.StatusChipIcon
import ca.stefanm.ibus.gui.menu.widgets.bottombar.chips.StatusChipTone
import ca.stefanm.ibus.lib.logging.StdOutLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

@OptIn(ExperimentalCoroutinesApi::class)
class UsbModeTest {

    @Test
    fun parsesStateFileAcrossAllModes() {
        val ethernetStatus = UsbModeStatus.parseStateFile(
            """
            mode=gadget-ethernet
            usb0_ip=10.42.0.1
            vbus_5v=0
            simulated=1
            """.trimIndent()
        )
        assertEquals(UsbPortMode.GADGET_ETHERNET, ethernetStatus.mode)
        assertEquals("10.42.0.1", ethernetStatus.usb0Ip)
        assertFalse(ethernetStatus.vbus5vEnabled)
        assertTrue(ethernetStatus.simulated)
        assertTrue(ethernetStatus.isGadget)

        val hostStatus = UsbModeStatus.parseStateFile("mode=host\nusb0_ip=\nvbus_5v=1\nsimulated=0\n")
        assertEquals(UsbPortMode.HOST, hostStatus.mode)
        assertNull(hostStatus.usb0Ip)
        assertTrue(hostStatus.vbus5vEnabled)
        assertFalse(hostStatus.simulated)
        assertFalse(hostStatus.isGadget)
    }

    @Test
    fun systemUsbModeRepositoryRoundTripsIpcPrefersLiveUsb0IpAndHandlesErrors() = runTest {
        val root = Files.createTempDirectory("usb-mode-ipc-test").toFile()
        try {
            val missingRequestDir = File(root, "no-req-dir")
            val stateDir = File(root, "state").apply { mkdirs() }
            val absentRepo = SystemUsbModeRepository(
                logger = StdOutLogger(),
                requestDir = missingRequestDir,
                stateDir = stateDir,
                pollTimeoutMs = 300L,
                usb0IpProvider = { null },
            )
            assertFalse(absentRepo.canChange())
            assertTrue(absentRepo.setMode(UsbPortMode.GADGET_ETHERNET).isFailure)

            val requestDir = File(root, "req").apply { mkdirs() }
            var liveUsb0Ip: String? = null
            val repository = SystemUsbModeRepository(
                logger = StdOutLogger(),
                requestDir = requestDir,
                stateDir = stateDir,
                pollTimeoutMs = 2_000L,
                usb0IpProvider = { liveUsb0Ip },
            )
            assertTrue(repository.canChange())

            // Simulate the systemd .path helper consuming request and writing state + result.
            val helperJob = launch(Dispatchers.IO) {
                val requestFile = File(requestDir, "request")
                while (!requestFile.isFile) delay(20)
                val token = requestFile.readText().trim()
                requestFile.delete()
                File(stateDir, "state").writeText("mode=$token\nusb0_ip=10.42.0.1\nvbus_5v=0\nsimulated=0\n")
                File(stateDir, "result").writeText("ok $token\n")
            }
            val switchResult = repository.setMode(UsbPortMode.GADGET_ETHERNET)
            helperJob.join()
            assertTrue(switchResult.isSuccess)
            assertEquals(UsbPortMode.GADGET_ETHERNET, switchResult.getOrNull()?.mode)
            assertEquals("10.42.0.1", repository.status.value.usb0Ip)

            // When NetworkManager assigns or updates usb0's IPv4 address (e.g. via EditConnectionScreen),
            // refresh() reflects the live interface IP instead of a stale state-file snapshot.
            liveUsb0Ip = "192.168.7.2"
            val refreshed = repository.refresh()
            assertEquals("192.168.7.2", refreshed.usb0Ip)

            // Simulate helper error response.
            val errorJob = launch(Dispatchers.IO) {
                val requestFile = File(requestDir, "request")
                while (!requestFile.isFile) delay(20)
                requestFile.delete()
                File(stateDir, "result").writeText("error UDC busy\n")
            }
            val errorResult = repository.setMode(UsbPortMode.HOST)
            errorJob.join()
            assertTrue(errorResult.isFailure)
            assertTrue(errorResult.exceptionOrNull()?.message.orEmpty().contains("UDC busy"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun fakeUsbModeRepositoryAndChipProviderWorkAcrossModesAndMachineTypes() = runTest(UnconfinedTestDispatcher()) {
        val fake = FakeUsbModeRepository(StdOutLogger())
        val chipProvider = UsbModeStatusChipProvider(fake, backgroundScope)

        assertTrue(chipProvider.supportedOn(MachineType.CARDPUTER_ZERO))
        assertFalse(chipProvider.supportedOn(MachineType.E39))
        assertFalse(chipProvider.supportedOn(MachineType.VOLVO_P2))

        // Default HOST -> hidden chip.
        assertEquals(UsbPortMode.HOST, fake.status.value.mode)
        assertNull(chipProvider.chip.value)

        // Switch to USB Ethernet -> ETH chip with USB icon + ACCENT tone.
        assertTrue(fake.setMode(UsbPortMode.GADGET_ETHERNET).isSuccess)
        assertEquals("10.42.0.1", fake.status.value.usb0Ip)
        assertEquals("ETH", chipProvider.chip.value?.label)
        assertEquals(StatusChipIcon.USB, chipProvider.chip.value?.icon)
        assertEquals(StatusChipTone.ACCENT, chipProvider.chip.value?.tone)

        // Simulated next failure does not clobber mode.
        fake.setFailNext("Simulated bind error")
        assertTrue(fake.setMode(UsbPortMode.HOST).isFailure)
        assertEquals(UsbPortMode.GADGET_ETHERNET, fake.status.value.mode)

        fake.reset()
        assertEquals(UsbPortMode.HOST, fake.status.value.mode)
        assertNull(chipProvider.chip.value)
    }
}
