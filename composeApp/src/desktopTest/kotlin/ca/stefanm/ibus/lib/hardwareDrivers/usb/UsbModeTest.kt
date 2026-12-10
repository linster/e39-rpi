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
        val eth = UsbModeStatus.parseStateFile(
            """
            mode=gadget-ethernet
            usb0_ip=10.42.0.1
            vbus_5v=0
            simulated=1
            """.trimIndent()
        )
        assertEquals(UsbPortMode.GADGET_ETHERNET, eth.mode)
        assertEquals("10.42.0.1", eth.usb0Ip)
        assertFalse(eth.vbus5vEnabled)
        assertTrue(eth.simulated)
        assertTrue(eth.isGadget)

        val host = UsbModeStatus.parseStateFile("mode=host\nusb0_ip=\nvbus_5v=1\nsimulated=0\n")
        assertEquals(UsbPortMode.HOST, host.mode)
        assertNull(host.usb0Ip)
        assertTrue(host.vbus5vEnabled)
        assertFalse(host.simulated)
        assertFalse(host.isGadget)
    }

    @Test
    fun systemUsbModeRepositoryRoundTripsIpcAndHandlesMissingDirAndErrors() = runTest {
        val root = Files.createTempDirectory("usb-mode-ipc-test").toFile()
        try {
            val missingReq = File(root, "no-req-dir")
            val stateDir = File(root, "state").apply { mkdirs() }
            val absentRepo = SystemUsbModeRepository(
                logger = StdOutLogger(),
                requestDir = missingReq,
                stateDir = stateDir,
                pollTimeoutMs = 300L,
            )
            assertFalse(absentRepo.canChange())
            assertTrue(absentRepo.setMode(UsbPortMode.GADGET_ETHERNET).isFailure)

            val reqDir = File(root, "req").apply { mkdirs() }
            val repo = SystemUsbModeRepository(
                logger = StdOutLogger(),
                requestDir = reqDir,
                stateDir = stateDir,
                pollTimeoutMs = 2_000L,
            )
            assertTrue(repo.canChange())

            // Simulate the systemd .path helper consuming request and writing state + result.
            val helperJob = launch(Dispatchers.IO) {
                val reqFile = File(reqDir, "request")
                while (!reqFile.isFile) delay(20)
                val token = reqFile.readText().trim()
                reqFile.delete()
                File(stateDir, "state").writeText("mode=$token\nusb0_ip=10.42.0.1\nvbus_5v=0\nsimulated=1\n")
                File(stateDir, "result").writeText("ok $token\n")
            }
            val ok = repo.setMode(UsbPortMode.GADGET_ETHERNET)
            helperJob.join()
            assertTrue(ok.isSuccess)
            assertEquals(UsbPortMode.GADGET_ETHERNET, ok.getOrNull()?.mode)
            assertEquals("10.42.0.1", repo.status.value.usb0Ip)

            // Simulate helper error response.
            val errJob = launch(Dispatchers.IO) {
                val reqFile = File(reqDir, "request")
                while (!reqFile.isFile) delay(20)
                reqFile.delete()
                File(stateDir, "result").writeText("error UDC busy\n")
            }
            val fail = repo.setMode(UsbPortMode.GADGET_STORAGE)
            errJob.join()
            assertTrue(fail.isFailure)
            assertTrue(fail.exceptionOrNull()?.message.orEmpty().contains("UDC busy"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun fakeUsbModeRepositoryAndChipProviderWorkAcrossModesAndMachineTypes() = runTest(UnconfinedTestDispatcher()) {
        val fake = FakeUsbModeRepository(StdOutLogger())
        val chip = UsbModeStatusChipProvider(fake, backgroundScope)

        assertTrue(chip.supportedOn(MachineType.CARDPUTER_ZERO))
        assertFalse(chip.supportedOn(MachineType.E39))
        assertFalse(chip.supportedOn(MachineType.VOLVO_P2))

        // Default HOST -> hidden chip.
        assertEquals(UsbPortMode.HOST, fake.status.value.mode)
        assertNull(chip.chip.value)

        // Switch to USB Ethernet -> ETH chip with USB icon + ACCENT tone.
        assertTrue(fake.setMode(UsbPortMode.GADGET_ETHERNET).isSuccess)
        assertEquals("10.42.0.1", fake.status.value.usb0Ip)
        assertEquals("ETH", chip.chip.value?.label)
        assertEquals(StatusChipIcon.USB, chip.chip.value?.icon)
        assertEquals(StatusChipTone.ACCENT, chip.chip.value?.tone)

        // Switch to Mass Storage -> USB chip.
        assertTrue(fake.setMode(UsbPortMode.GADGET_STORAGE).isSuccess)
        assertEquals("USB", chip.chip.value?.label)

        // Simulated next failure does not clobber mode.
        fake.setFailNext("Simulated bind error")
        assertTrue(fake.setMode(UsbPortMode.HOST).isFailure)
        assertEquals(UsbPortMode.GADGET_STORAGE, fake.status.value.mode)

        fake.reset()
        assertEquals(UsbPortMode.HOST, fake.status.value.mode)
        assertNull(chip.chip.value)
    }
}
