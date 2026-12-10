package ca.stefanm.ibus.lib.system.radio

import ca.stefanm.ibus.configuration.CarPlatformConfiguration.MachineType
import ca.stefanm.ibus.gui.menu.widgets.bottombar.chips.StatusChipIcon
import ca.stefanm.ibus.gui.menu.widgets.bottombar.chips.StatusChipTone
import ca.stefanm.ibus.lib.logging.StdOutLogger
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class RadioPowerTest {

    @Test
    fun airplaneModeRemembersAndRestoresPriorRadioStates() = runTest {
        val fake = FakeRadioPowerRepository(StdOutLogger())
        assertFalse(fake.state.value.isAirplaneMode)

        // Start with Wi-Fi ON and Bluetooth OFF.
        assertTrue(fake.setBluetoothEnabled(false).isSuccess)
        assertTrue(fake.state.value.wifiEnabled)
        assertFalse(fake.state.value.bluetoothEnabled)
        assertFalse(fake.state.value.isAirplaneMode)

        // Enable Airplane Mode -> both off.
        assertTrue(fake.setAirplaneMode(true).isSuccess)
        assertFalse(fake.state.value.wifiEnabled)
        assertFalse(fake.state.value.bluetoothEnabled)
        assertTrue(fake.state.value.isAirplaneMode)

        // Disable Airplane Mode -> restores Wi-Fi ON and keeps Bluetooth OFF!
        assertTrue(fake.setAirplaneMode(false).isSuccess)
        assertTrue(fake.state.value.wifiEnabled)
        assertFalse(fake.state.value.bluetoothEnabled)
        assertFalse(fake.state.value.isAirplaneMode)
    }

    @Test
    fun missingAdaptersAndPermissionErrorsFailCleanly() = runTest {
        val fake = FakeRadioPowerRepository(StdOutLogger())

        // Missing BT adapter: Wi-Fi still works, BT fails cleanly, turning Wi-Fi off enters Airplane Mode.
        fake.simulate(
            RadioPowerState(
                wifiAvailable = true,
                wifiEnabled = true,
                bluetoothAvailable = false,
                bluetoothEnabled = false,
            )
        )
        assertTrue(fake.setBluetoothEnabled(true).isFailure)
        assertTrue(fake.setWifiEnabled(false).isSuccess)
        assertTrue(fake.state.value.isAirplaneMode)

        // No radios at all: never falsely reports Airplane Mode.
        fake.simulate(
            RadioPowerState(
                wifiAvailable = false,
                wifiEnabled = false,
                bluetoothAvailable = false,
                bluetoothEnabled = false,
            )
        )
        assertFalse(fake.state.value.isAirplaneMode)
        assertTrue(fake.setAirplaneMode(true).isFailure)

        // Simulated D-Bus AccessDenied.
        fake.reset()
        fake.setPermissionError(true)
        assertTrue(fake.setWifiEnabled(false).isFailure)
        assertTrue(fake.setBluetoothEnabled(false).isFailure)
        assertTrue(fake.state.value.wifiEnabled)
        assertTrue(fake.state.value.bluetoothEnabled)
    }

    @Test
    fun radioStatusChipProviderGatesByMachineTypeAndAirplaneMode() = runTest(UnconfinedTestDispatcher()) {
        val fake = FakeRadioPowerRepository(StdOutLogger())
        val provider = RadioStatusChipProvider(fake, backgroundScope)

        assertTrue(provider.supportedOn(MachineType.CARDPUTER_ZERO))
        assertFalse(provider.supportedOn(MachineType.E39))
        assertFalse(provider.supportedOn(MachineType.VOLVO_P2))

        // Normal operation -> hidden.
        assertNull(provider.chip.value)

        // Airplane mode ON -> AIR ACCENT chip.
        fake.setAirplaneMode(true)
        assertEquals("AIR", provider.chip.value?.label)
        assertEquals(StatusChipIcon.AIRPLANE, provider.chip.value?.icon)
        assertEquals(StatusChipTone.ACCENT, provider.chip.value?.tone)

        // Airplane mode OFF -> hidden again.
        fake.setAirplaneMode(false)
        assertNull(provider.chip.value)
    }
}
