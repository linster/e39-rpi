package ca.stefanm.ibus.lib.system

import ca.stefanm.e39.proto.PicoToPiOuterClass
import ca.stefanm.ibus.car.bordmonitor.input.IBusDevice
import ca.stefanm.ibus.car.pico.picoToPiParsers.ShutdownPiParser
import ca.stefanm.ibus.gui.menu.notifications.NotificationHub
import ca.stefanm.ibus.lib.hardwareDrivers.ibus.IbusCommsDebugMessage
import ca.stefanm.ibus.lib.logging.StdOutLogger
import ca.stefanm.ibus.lib.messages.IBusMessage
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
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
class SystemPowerControllerTest {

    @Test
    fun piLifecycleWritesPoweroffAndRebootRequests() = runTest {
        val dir = Files.createTempDirectory("e39rpi-power-test").toFile()
        try {
            val reqFile = File(dir, "request")
            val lifecycle = PiLifecycle(
                logger = StdOutLogger(),
                powerRequestFile = reqFile,
                envLookup = { if (it == "INVOCATION_ID") "unit-123" else null },
            )

            assertTrue(lifecycle.canPowerControl())
            assertTrue(lifecycle.canRestartHmi())

            assertTrue(lifecycle.poweroff().isSuccess)
            assertEquals("poweroff\n", reqFile.readText())
            assertEquals(PowerAction.POWEROFF, lifecycle.lastAction.value)

            assertTrue(lifecycle.reboot().isSuccess)
            assertEquals("reboot\n", reqFile.readText())
            assertEquals(PowerAction.REBOOT, lifecycle.lastAction.value)
            assertEquals(
                listOf(PowerAction.POWEROFF, PowerAction.REBOOT),
                lifecycle.actionHistory.value.map { it.action },
            )
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun piLifecycleWritesRestartHmiToRequestFileWhenNotUnderSystemd() = runTest {
        val dir = Files.createTempDirectory("e39rpi-power-container-test").toFile()
        try {
            val reqFile = File(dir, "request")
            val lifecycle = PiLifecycle(
                logger = StdOutLogger(),
                powerRequestFile = reqFile,
                envLookup = { null },
            )

            assertTrue(lifecycle.canPowerControl())
            assertTrue(lifecycle.canRestartHmi())

            assertTrue(lifecycle.restartHmi().isSuccess)
            assertEquals("restart_hmi\n", reqFile.readText())
            assertEquals(PowerAction.RESTART_HMI, lifecycle.lastAction.value)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun piLifecycleFailsCleanlyWhenHelperDirectoryMissing() = runTest {
        val dir = Files.createTempDirectory("e39rpi-power-missing").toFile()
        val missingParent = File(dir, "nonexistent")
        try {
            val reqFile = File(missingParent, "request")
            val lifecycle = PiLifecycle(
                logger = StdOutLogger(),
                powerRequestFile = reqFile,
                envLookup = { null },
            )

            assertFalse(lifecycle.canPowerControl())
            assertFalse(lifecycle.canRestartHmi())

            val poweroffResult = lifecycle.poweroff()
            assertTrue(poweroffResult.isFailure)
            assertFalse(reqFile.exists())

            val rebootResult = lifecycle.reboot()
            assertTrue(rebootResult.isFailure)
            assertNull(lifecycle.lastAction.value)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun fakeSystemPowerControllerRecordsActionsAndHonorsCapabilities() = runTest {
        val fake = FakeSystemPowerController(StdOutLogger())
        assertTrue(fake.isFake)
        assertTrue(fake.canPowerControl())
        assertTrue(fake.canRestartHmi())
        assertNull(fake.lastAction.value)

        assertTrue(fake.poweroff().isSuccess)
        assertEquals(PowerAction.POWEROFF, fake.lastAction.value)

        assertTrue(fake.reboot().isSuccess)
        assertEquals(PowerAction.REBOOT, fake.lastAction.value)

        assertTrue(fake.restartHmi().isSuccess)
        assertEquals(PowerAction.RESTART_HMI, fake.lastAction.value)
        assertEquals(
            listOf(PowerAction.POWEROFF, PowerAction.REBOOT, PowerAction.RESTART_HMI),
            fake.actionHistory.value.map { it.action },
        )

        fake.setCapabilities(canPowerControl = false, canRestartHmi = false)
        assertFalse(fake.canPowerControl())
        assertFalse(fake.canRestartHmi())
        assertTrue(fake.poweroff().isFailure)
        assertTrue(fake.restartHmi().isFailure)

        fake.reset()
        assertTrue(fake.canPowerControl())
        assertTrue(fake.canRestartHmi())
        assertNull(fake.lastAction.value)
        assertTrue(fake.actionHistory.value.isEmpty())
    }

    @Test
    fun shutdownPiParserInvokesPoweroffOnSoftShutdownMessage() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val ingress = MutableSharedFlow<IBusMessage>()
        val debug = MutableSharedFlow<IbusCommsDebugMessage>(extraBufferCapacity = 4)
        val fake = FakeSystemPowerController(StdOutLogger())
        val parser = ShutdownPiParser(
            incomingMessages = ingress,
            commsDebugChannel = debug,
            logger = StdOutLogger(),
            notificationHub = NotificationHub(),
            systemPowerController = fake,
            coroutineScope = this,
            parsingDispatcher = dispatcher,
            shutdownDelayMs = 0L,
        )

        val job = launch(dispatcher) { parser.doWork() }
        try {
            val proto = PicoToPiOuterClass.PicoToPi.newBuilder()
                .setMessageType(PicoToPiOuterClass.PicoToPi.MessageType.PiSoftPowerShutdown)
                .build()
                .toByteArray()
            ingress.emit(
                IBusMessage(
                    sourceDevice = IBusDevice.PICO,
                    destinationDevice = IBusDevice.PI,
                    data = proto.toUByteArray(),
                )
            )
            assertEquals(PowerAction.POWEROFF, fake.lastAction.value)
            assertEquals(listOf(PowerAction.POWEROFF), fake.actionHistory.value.map { it.action })
        } finally {
            job.cancel()
        }
    }
}
