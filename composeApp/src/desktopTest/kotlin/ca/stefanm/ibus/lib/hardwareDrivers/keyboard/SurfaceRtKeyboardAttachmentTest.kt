package ca.stefanm.ibus.lib.hardwareDrivers.keyboard

import ca.stefanm.ibus.car.bordmonitor.input.InputEvent
import ca.stefanm.ibus.configuration.CarPlatformConfiguration.MachineType
import ca.stefanm.ibus.lib.logging.StdOutLogger
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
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
class SurfaceRtKeyboardAttachmentTest {

    private fun writeSysfsDevice(root: File, name: String, ev: String, key: String) {
        val capDir = File(File(root, name), "capabilities")
        capDir.mkdirs()
        File(capDir, "ev").writeText("$ev\n")
        File(capDir, "key").writeText("$key\n")
    }

    private fun makeRepo(
        machineType: MachineType,
        detector: PhysicalKeyboardAttachmentDetector,
        keyboardOpen: () -> Boolean = { false },
    ): DefaultHardwareKeyboardRepository {
        val logger = StdOutLogger()
        var stored = CardputerKeyBindings.DEFAULT
        val settings = CardputerKeyboardSettingsRepository(
            readInitial = { stored },
            persist = { stored = it },
            logger = logger,
        )
        return DefaultHardwareKeyboardRepository(
            settingsRepository = settings,
            inputEventsWriter = MutableSharedFlow(extraBufferCapacity = 16),
            machineTypeProvider = { machineType },
            keyboardShowingProvider = keyboardOpen,
            logger = logger,
            attachmentDetector = detector,
            autoPollAttachment = false,
        )
    }

    @Test
    fun bridgeStateFileParsesAttachDetachAndDefaultsFalseWhenMissing() {
        val bridgeDir = Files.createTempDirectory("e39rpi-keyboard-test").toFile()
        val stateFile = File(bridgeDir, "attached")
        val fakeSysfs = Files.createTempDirectory("fake-sysfs-input").toFile()
        // Put a real keyboard in sysfs to prove the bridge directory is authoritative when present.
        writeSysfsDevice(
            fakeSysfs,
            "input3",
            ev = "120013",
            key = "402000007 ff803078f800d001 feffffdfffcfffff fffffffffffffffe",
        )

        val detector = PhysicalKeyboardAttachmentDetector(
            attachedStateFile = stateFile,
            inputSysfsRoot = fakeSysfs,
            explicitSysfsRoot = false,
            isRemoteContainer = { false },
        )

        // Bridge dir exists, state file not yet written -> safe default false (ignores host sysfs).
        assertFalse(detector.isAttached())

        for (truthy in listOf("1\n", "true", "YES", "attached", "connected", "on")) {
            stateFile.writeText(truthy)
            assertTrue("Expected '$truthy' to parse as attached", detector.isAttached())
        }

        for (falsy in listOf("0\n", "false", "no", "detached", "", "   ", "unknown")) {
            stateFile.writeText(falsy)
            assertFalse("Expected '$falsy' to parse as detached", detector.isAttached())
        }
    }

    @Test
    fun nativeSysfsDetectsFullKeyboardOn32And64BitAndIgnoresButtonsOrKnobs() {
        val missingBridgeDir = File(Files.createTempDirectory("no-bridge-parent").toFile(), "e39rpi-keyboard")
        val stateFile = File(missingBridgeDir, "attached")
        val sysfs = Files.createTempDirectory("native-sysfs-input").toFile()

        // Non-keyboard devices: power button, lid switch, Griffin PowerMate, touchscreen.
        writeSysfsDevice(sysfs, "input0", ev = "3", key = "8000 10000000000000 0")
        writeSysfsDevice(sysfs, "input1", ev = "21", key = "0")
        writeSysfsDevice(sysfs, "input2", ev = "7", key = "10000 0 0 0 0")
        writeSysfsDevice(sysfs, "input4", ev = "1b", key = "400 0 0 0 0 0")

        val nativeDetector = PhysicalKeyboardAttachmentDetector(
            attachedStateFile = stateFile,
            inputSysfsRoot = sysfs,
            explicitSysfsRoot = false,
            isRemoteContainer = { false },
        )
        assertFalse("Buttons/touchscreen/PowerMate must not count as a keyboard", nativeDetector.isAttached())

        // Add a 32-bit armv7l Surface RT Type Cover keyboard capability bitmap.
        writeSysfsDevice(sysfs, "input5", ev = "120013", key = "e080ffdf 1cfffff ffffffff fffffffe")
        assertTrue("32-bit armv7l Type Cover should be detected natively", nativeDetector.isAttached())

        // Inside a remote Podman/xrdp container without explicit sysfs root, host sysfs is skipped.
        val containerDetector = PhysicalKeyboardAttachmentDetector(
            attachedStateFile = stateFile,
            inputSysfsRoot = sysfs,
            explicitSysfsRoot = false,
            isRemoteContainer = { true },
        )
        assertFalse("Container should not mistake host /sys/class/input for remote Type Cover", containerDetector.isAttached())
    }

    @Test
    fun repositoryTracksLiveAttachmentPerMachineTypeAndClearsModifiersOnDetach() = runTest(UnconfinedTestDispatcher()) {
        val bridgeDir = Files.createTempDirectory("e39rpi-keyboard-repo").toFile()
        val stateFile = File(bridgeDir, "attached")
        val detector = PhysicalKeyboardAttachmentDetector(
            attachedStateFile = stateFile,
            inputSysfsRoot = File(bridgeDir, "missing-sysfs"),
            explicitSysfsRoot = false,
            isRemoteContainer = { true },
        )

        // CARDPUTER_ZERO is always connected; E39 is always disconnected.
        assertTrue(makeRepo(MachineType.CARDPUTER_ZERO, detector).isPhysicalKeyboardConnected.value)
        assertFalse(makeRepo(MachineType.E39, detector).isPhysicalKeyboardConnected.value)

        // SURFACE_RT starts disconnected when unknown.
        val repo = makeRepo(MachineType.SURFACE_RT, detector)
        val chipProvider = KeyboardModifierStatusChipProvider(repo, backgroundScope)
        assertFalse(repo.isPhysicalKeyboardConnected.value)
        assertTrue(chipProvider.supportedOn(MachineType.SURFACE_RT))

        // While detached: thumb keys are ignored and modifier chip stays hidden.
        assertFalse(repo.dispatchKeyEvent(HardwareKeyEvent("9")).consumed)
        repo.setModifiers(KeyboardModifierState(capsLock = true))
        assertNull("Modifier chip must stay hidden when Type Cover is detached", chipProvider.chip.value)

        // Bridge writes "1" -> refresh attaches Type Cover, enabling thumb keys & modifier chip.
        stateFile.writeText("1\n")
        assertTrue(repo.refreshPhysicalKeyboardAttachment())
        assertTrue(repo.isPhysicalKeyboardConnected.value)
        assertEquals("CAPS", chipProvider.chip.value?.label)
        assertEquals(InputEvent.NavKnobPressed, repo.dispatchKeyEvent(HardwareKeyEvent("9")).mappedInputEvent)

        // Bridge writes "0" -> refresh detaches Type Cover, clearing modifiers & hiding chip.
        stateFile.writeText("0\n")
        assertFalse(repo.refreshPhysicalKeyboardAttachment())
        assertFalse(repo.isPhysicalKeyboardConnected.value)
        assertFalse(repo.modifierState.value.capsLock)
        assertNull(chipProvider.chip.value)
        assertFalse(repo.dispatchKeyEvent(HardwareKeyEvent("9")).consumed)

        // Explicit RPC override supersedes file until cleared with null.
        repo.setPhysicalKeyboardAttachedOverride(true)
        assertTrue(repo.isPhysicalKeyboardConnected.value)
        repo.setPhysicalKeyboardAttachedOverride(null)
        assertFalse(repo.isPhysicalKeyboardConnected.value)
    }
}
