package ca.stefanm.ibus.lib.hardwareDrivers.ports

import ca.stefanm.ibus.lib.logging.StdOutLogger
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class ExpansionPortsTest {

    @Test
    fun sysfsRepositoryReadsWritesAllSwitchesAndHandlesPartialAvailability() = runTest {
        val root = Files.createTempDirectory("leds-root-test").toFile()
        try {
            // Seed only 2 of the 4 switches initially (partial availability).
            val grove = File(root, "grove_5v_out").apply { mkdirs() }
            val groveFile = File(grove, "brightness").apply { writeText("0\n") }
            val ext = File(root, "ext_5v_out").apply { mkdirs() }
            val extFile = File(ext, "brightness").apply { writeText("1\n") }

            val repo = SysfsExpansionPortsRepository(root, StdOutLogger())
            assertEquals(setOf(ExpansionPortSwitch.GROVE_5V, ExpansionPortSwitch.EXT_5V), repo.state.value.available)
            assertFalse(repo.state.value.isEnabled(ExpansionPortSwitch.GROVE_5V))
            assertTrue(repo.state.value.isEnabled(ExpansionPortSwitch.EXT_5V))
            assertFalse(repo.state.value.isAvailable(ExpansionPortSwitch.GROVE_FUN))

            // Toggle Grove 5V ON -> writes "1\n".
            assertTrue(repo.setEnabled(ExpansionPortSwitch.GROVE_5V, true).isSuccess)
            assertEquals("1\n", groveFile.readText())
            assertTrue(repo.state.value.isEnabled(ExpansionPortSwitch.GROVE_5V))

            // Toggle EXT 5V OFF -> writes "0\n".
            assertTrue(repo.setEnabled(ExpansionPortSwitch.EXT_5V, false).isSuccess)
            assertEquals("0\n", extFile.readText())
            assertFalse(repo.state.value.isEnabled(ExpansionPortSwitch.EXT_5V))

            // Missing switch fails cleanly without throwing.
            assertTrue(repo.setEnabled(ExpansionPortSwitch.GROVE_FUN, true).isFailure)

            // Add remaining 2 switches and refresh.
            File(root, "grove_fun").apply { mkdirs(); File(this, "brightness").writeText("0\n") }
            File(root, "ext_usb_gpio_fun").apply { mkdirs(); File(this, "brightness").writeText("0\n") }
            repo.refresh()
            assertEquals(ExpansionPortSwitch.entries.toSet(), repo.state.value.available)
            assertTrue(repo.setEnabled(ExpansionPortSwitch.GROVE_FUN, true).isSuccess)
            assertTrue(repo.setEnabled(ExpansionPortSwitch.EXT_USB_GPIO_FUN, true).isSuccess)

            // Read-only file fails cleanly.
            groveFile.setReadOnly()
            try {
                if (!groveFile.canWrite()) {
                    assertTrue(repo.setEnabled(ExpansionPortSwitch.GROVE_5V, false).isFailure)
                }
            } finally {
                groveFile.setWritable(true)
            }
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun fakeExpansionPortsRepositoryTransitionsAndPermissionErrors() = runTest {
        val fake = FakeExpansionPortsRepository(StdOutLogger())
        assertEquals(ExpansionPortSwitch.entries.toSet(), fake.state.value.available)
        assertFalse(fake.state.value.isEnabled(ExpansionPortSwitch.GROVE_5V))

        assertTrue(fake.setEnabled(ExpansionPortSwitch.GROVE_5V, true).isSuccess)
        assertTrue(fake.state.value.isEnabled(ExpansionPortSwitch.GROVE_5V))

        fake.setPermissionError(true)
        assertTrue(fake.setEnabled(ExpansionPortSwitch.GROVE_5V, false).isFailure)
        assertTrue(fake.state.value.isEnabled(ExpansionPortSwitch.GROVE_5V))

        fake.reset()
        assertFalse(fake.state.value.isEnabled(ExpansionPortSwitch.GROVE_5V))
    }
}
