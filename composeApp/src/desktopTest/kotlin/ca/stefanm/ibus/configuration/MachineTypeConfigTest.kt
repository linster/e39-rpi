package ca.stefanm.ibus.configuration

import ca.stefanm.ibus.configuration.CarPlatformConfiguration.IBusConnection
import ca.stefanm.ibus.configuration.CarPlatformConfiguration.MachineType
import ca.stefanm.ibus.configuration.CarPlatformConfiguration.PhysicalKeyboardSupport
import com.uchuhimo.konf.Config
import com.uchuhimo.konf.source.hocon
import com.uchuhimo.konf.source.hocon.toHocon
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

internal class MachineTypeConfigTest {

    private fun config(hocon: String): Config =
        Config { addSpec(E39Config) }.from.hocon.string(hocon)

    private fun platform(hocon: String) =
        E39Config.CarPlatformConfigSpec.toCarPlatformConfiguration(config(hocon))

    @Test
    fun `machine type defaults to E39`() {
        assertEquals(MachineType.E39, platform("").machineType)
    }

    @Test
    fun `machine type is read from the config`() {
        assertEquals(
            MachineType.VOLVO_P2,
            platform("e39Config.carPlatformConfig.MachineType = VOLVO_P2").machineType
        )
        assertEquals(
            MachineType.CARDPUTER_ZERO,
            platform("e39Config.carPlatformConfig.MachineType = \"CARDPUTER_ZERO\"").machineType
        )
        assertEquals(
            MachineType.SURFACE_RT,
            platform("e39Config.carPlatformConfig.MachineType = SURFACE_RT").machineType
        )
    }

    @Test
    fun `a Pico only on an E39 talking to one`() {
        assertTrue(platform("").hasPico)
        assertFalse(platform("e39Config.carPlatformConfig.IBusConnection = DIRECT_BUS").hasPico)
        assertFalse(platform("e39Config.carPlatformConfig.MachineType = VOLVO_P2").hasPico)
        assertEquals(IBusConnection.PICO, platform("e39Config.carPlatformConfig.MachineType = VOLVO_P2").iBusConnection)
    }

    @Test
    fun `service groups for missing hardware are unavailable`() {
        assertEquals(setOf("Battery", "Backlight"), MachineType.E39.unavailableServiceGroups)
        assertTrue("SerialInterface" in MachineType.VOLVO_P2.unavailableServiceGroups)
        assertTrue("PicoToPiParsers" in MachineType.VOLVO_P2.unavailableServiceGroups)
        assertTrue("Battery" in MachineType.VOLVO_P2.unavailableServiceGroups)
        assertTrue("Backlight" in MachineType.VOLVO_P2.unavailableServiceGroups)
        assertFalse("Pim" in MachineType.VOLVO_P2.unavailableServiceGroups)
        assertFalse("Pim" in MachineType.CARDPUTER_ZERO.unavailableServiceGroups)
        assertFalse("Battery" in MachineType.CARDPUTER_ZERO.unavailableServiceGroups)
        assertFalse("Backlight" in MachineType.CARDPUTER_ZERO.unavailableServiceGroups)
        assertFalse("Bluetooth" in MachineType.CARDPUTER_ZERO.unavailableServiceGroups)

        assertTrue("SerialInterface" in MachineType.SURFACE_RT.unavailableServiceGroups)
        assertTrue("PicoToPiParsers" in MachineType.SURFACE_RT.unavailableServiceGroups)
        assertTrue("Backlight" in MachineType.SURFACE_RT.unavailableServiceGroups)
        assertFalse("Pim" in MachineType.SURFACE_RT.unavailableServiceGroups)
        assertFalse("Battery" in MachineType.SURFACE_RT.unavailableServiceGroups)
        assertTrue(MachineType.SURFACE_RT.hasPhysicalKeyboard)
        assertFalse(MachineType.SURFACE_RT.hasBuiltInPhysicalKeyboard)
        assertTrue(MachineType.SURFACE_RT.hasDetachablePhysicalKeyboard)
        assertEquals(PhysicalKeyboardSupport.DETACHABLE, MachineType.SURFACE_RT.physicalKeyboardSupport)
        assertFalse(MachineType.SURFACE_RT.hasOnDemandBackends)
        assertTrue(MachineType.SURFACE_RT.hasPowerMenu)
        assertTrue(MachineType.SURFACE_RT.hasScreenBlankingPolicy)
        assertFalse(MachineType.SURFACE_RT.hasWifiSetup)

        assertTrue(MachineType.E39.hasWifiSetup)
        assertTrue(MachineType.VOLVO_P2.hasWifiSetup)
        assertTrue(MachineType.CARDPUTER_ZERO.hasWifiSetup)

        assertFalse(MachineType.E39.hasScreenBlankingPolicy)
        assertFalse(MachineType.VOLVO_P2.hasScreenBlankingPolicy)
        assertFalse(MachineType.CARDPUTER_ZERO.hasScreenBlankingPolicy)

        assertEquals(PhysicalKeyboardSupport.BUILT_IN, MachineType.CARDPUTER_ZERO.physicalKeyboardSupport)
        assertTrue(MachineType.CARDPUTER_ZERO.hasBuiltInPhysicalKeyboard)
        assertFalse(MachineType.CARDPUTER_ZERO.hasDetachablePhysicalKeyboard)

        assertEquals(PhysicalKeyboardSupport.NONE, MachineType.E39.physicalKeyboardSupport)
        assertFalse(MachineType.E39.hasPhysicalKeyboard)
        assertEquals(PhysicalKeyboardSupport.NONE, MachineType.VOLVO_P2.physicalKeyboardSupport)
        assertFalse(MachineType.VOLVO_P2.hasPhysicalKeyboard)
    }

    @Test
    fun `kiosk windows default to the old isPi`() {
        assertFalse(E39Config.WindowManagerConfig.isKiosk(config("")))
        assertTrue(E39Config.WindowManagerConfig.isKiosk(config("e39Config.carPlatformConfig.isPi = true")))
    }

    @Test
    fun `KioskWindows wins over the old isPi`() {
        assertFalse(E39Config.WindowManagerConfig.isKiosk(config(
            "e39Config { carPlatformConfig.isPi = true, windowManagerConfig.KioskWindows = false }"
        )))
        assertTrue(E39Config.WindowManagerConfig.isKiosk(config(
            "e39Config.windowManagerConfig.KioskWindows = true"
        )))
    }

    @Test
    fun `a saved config reads back the same`() {
        // The HMI writes the whole config back when a setting changes,
        // including KioskWindows while it's unset.
        val file = File(Files.createTempDirectory("e39-config").toFile(), "config.conf")
        val before = config("e39Config.carPlatformConfig { isPi = true, MachineType = VOLVO_P2 }")
        before.toHocon.toFile(file)

        val after = Config { addSpec(E39Config) }.from.hocon.file(file)
        assertTrue(E39Config.WindowManagerConfig.isKiosk(after))
        assertEquals(MachineType.VOLVO_P2, after[E39Config.CarPlatformConfigSpec._machineType])
    }
}
