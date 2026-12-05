package ca.stefanm.ibus.gui.generalSettings.pico

import ca.stefanm.e39.proto.ConfigProtoOuterClass.ConfigProto
import ca.stefanm.e39.proto.PiToPicoOuterClass.PiToPico
import ca.stefanm.e39.proto.PicoToPiOuterClass.PicoToPi
import ca.stefanm.e39.proto.configProto
import ca.stefanm.e39.proto.copy
import ca.stefanm.e39.proto.picoToPi
import ca.stefanm.ibus.car.bordmonitor.input.IBusDevice
import ca.stefanm.ibus.car.pico.messageFactory.PiToPicoMessageFactory
import ca.stefanm.ibus.lib.logging.Logger
import ca.stefanm.ibus.lib.messages.IBusMessage
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The config round trip of [ConfigProtoInstanceManager] against a fake Pico on its message
 * flows (virtual time): no hardware. The fake answers like the firmware: a ConfigStatusRequest
 * gets its config; a ConfigPush replaces its whole config, which it then reports back.
 */
class ConfigProtoInstanceManagerTest {

    private val logger = object : Logger {
        override fun v(tag: String, msg: String) {}
        override fun d(tag: String, msg: String) {}
        override fun i(tag: String, msg: String) {}
        override fun w(tag: String, msg: String) {}
        override fun e(tag: String, msg: String) {}
        override fun e(tag: String, msg: String, e: Throwable?) {}
    }

    private val picoDefault = configProto {
        rpiFwGitCommitHash = "fakepico0"
        isIbusLogOutputEnabled = true
        enabledMaxLogLevelForIbusLog = ConfigProto.LoggingLevels.INFO
        enabledMaxLogLevelForPrintfLog = ConfigProto.LoggingLevels.DEBUG
        alwaysTurnOnRpiOnStatup = true
        alwaysTurnOnScreenOnIbusActivity = false
        scanProgramOnBoot = ConfigProto.ScanProgram.LINSTEROS_BOOTSPLASH
        videoSourceOnBoot = ConfigProto.VideoSource.PI
        sendBMBTEncodingPacketOnBootup = true
        videoEncoding = ConfigProto.VideoEncoding.NTSC
        aspectRatio = ConfigProto.AspectRatio.SixteenNine
    }

    private class FakePico(
        private val toPi : MutableSharedFlow<IBusMessage>,
        private val fromPi : Channel<IBusMessage>,
        var config : ConfigProto,
    ) {
        var answerRequests = true
        var keepPushedConfig = true
        var statusRequests = 0
        val pushes = mutableListOf<ConfigProto>()

        suspend fun run() {
            for (message in fromPi) {
                if (message.sourceDevice != IBusDevice.PI || message.destinationDevice != IBusDevice.PICO) continue
                val parsed = PiToPico.parseFrom(message.data.toByteArray())
                when (parsed.messageType) {
                    PiToPico.MessageType.ConfigStatusRequest -> {
                        statusRequests++
                        if (answerRequests) reportConfig()
                    }
                    PiToPico.MessageType.ConfigPush -> {
                        pushes += parsed.newConfig
                        if (keepPushedConfig) config = parsed.newConfig
                        if (answerRequests) reportConfig()
                    }
                    else -> {}
                }
            }
        }

        private suspend fun reportConfig() {
            toPi.emit(
                IBusMessage(
                    sourceDevice = IBusDevice.PICO,
                    destinationDevice = IBusDevice.PI,
                    data = picoToPi {
                        messageType = PicoToPi.MessageType.ConfigStatusResponse
                        configMessage = config
                    }.toByteArray().toUByteArray()
                )
            )
        }
    }

    private class Rig(val manager : ConfigProtoInstanceManager, val pico : FakePico)

    private fun TestScope.rig() : Rig {
        val ingress = MutableSharedFlow<IBusMessage>()
        val output = Channel<IBusMessage>(capacity = Channel.UNLIMITED)
        val pico = FakePico(ingress, output, picoDefault)
        backgroundScope.launch { pico.run() }
        return Rig(ConfigProtoInstanceManager(ingress, output, PiToPicoMessageFactory(), logger), pico)
    }

    @Test
    fun `read fetches the Pico's config into both copies`() = runTest {
        val r = rig()
        assertTrue(r.manager.readConfig())
        assertEquals(picoDefault, r.manager.deviceConfig.value)
        assertEquals(picoDefault, r.manager.dirtyConfig.value)
        assertFalse(r.manager.hasUnsavedChanges)
        assertEquals(1, r.pico.statusRequests)
        assertTrue(r.pico.pushes.isEmpty())
    }

    @Test
    fun `read times out when the Pico doesn't answer`() = runTest {
        val r = rig()
        r.pico.answerRequests = false
        assertFalse(r.manager.readConfig())
        assertEquals(ConfigProtoInstanceManager.READ_TIMEOUT.inWholeMilliseconds, currentTime)
        assertNull(r.manager.deviceConfig.value)
        assertNull(r.manager.dirtyConfig.value)
        assertEquals(1, r.pico.statusRequests)
    }

    @Test
    fun `edits before a read are refused and nothing is sent`() = runTest {
        val r = rig()
        assertFalse(r.manager.edit { videoSourceOnBoot = ConfigProto.VideoSource.PICO })
        assertNull(r.manager.dirtyConfig.value)
        assertFalse(r.manager.sendConfigToPico())
        assertTrue(r.pico.pushes.isEmpty())
    }

    @Test
    fun `a push is the whole config with only the edited field changed`() = runTest {
        val r = rig()
        r.manager.readConfig()
        r.manager.edit { scanProgramOnBoot = ConfigProto.ScanProgram.CLOCK }
        assertTrue(r.manager.hasUnsavedChanges)

        assertTrue(r.manager.sendConfigToPico())

        val expected = picoDefault.copy { scanProgramOnBoot = ConfigProto.ScanProgram.CLOCK }
        assertEquals(listOf(expected), r.pico.pushes)
        assertEquals(expected, r.pico.config)
        assertEquals(expected, r.manager.deviceConfig.value)
        assertTrue(r.manager.isDirtyPersisted)
        assertFalse(r.manager.hasUnsavedChanges)
        // Read back with a fresh request after the push.
        assertEquals(2, r.pico.statusRequests)
    }

    @Test
    fun `several edits go out in one push`() = runTest {
        val r = rig()
        r.manager.readConfig()
        r.manager.edit { videoSourceOnBoot = ConfigProto.VideoSource.PICO }
        r.manager.edit { aspectRatio = ConfigProto.AspectRatio.Zoom }
        r.manager.edit { isIbusLogOutputEnabled = false }

        assertTrue(r.manager.sendConfigToPico())

        assertEquals(
            listOf(picoDefault.copy {
                videoSourceOnBoot = ConfigProto.VideoSource.PICO
                aspectRatio = ConfigProto.AspectRatio.Zoom
                isIbusLogOutputEnabled = false
            }),
            r.pico.pushes
        )
    }

    @Test
    fun `a Pico that doesn't keep the push is reported, and the edit stays unsaved`() = runTest {
        val r = rig()
        r.manager.readConfig()
        r.pico.keepPushedConfig = false
        r.manager.edit { aspectRatio = ConfigProto.AspectRatio.Zoom }

        assertFalse(r.manager.sendConfigToPico())

        assertEquals(1, r.pico.pushes.size)
        assertEquals(picoDefault, r.pico.config)
        assertEquals(picoDefault, r.manager.deviceConfig.value)
        assertEquals(ConfigProto.AspectRatio.Zoom, r.manager.dirtyConfig.value?.aspectRatio)
        assertFalse(r.manager.isDirtyPersisted)
        assertTrue(r.manager.hasUnsavedChanges)
    }

    @Test
    fun `a push the Pico doesn't answer afterwards is reported`() = runTest {
        val r = rig()
        r.manager.readConfig()
        r.manager.edit { videoEncoding = ConfigProto.VideoEncoding.PAL }
        r.pico.answerRequests = false

        assertFalse(r.manager.sendConfigToPico())

        assertEquals(1, r.pico.pushes.size)
        assertEquals(picoDefault, r.manager.deviceConfig.value)
        assertFalse(r.manager.isDirtyPersisted)
    }

    @Test
    fun `a new read keeps unsaved edits and updates the Pico's copy`() = runTest {
        val r = rig()
        r.manager.readConfig()
        r.manager.edit { videoSourceOnBoot = ConfigProto.VideoSource.RVC }
        r.pico.config = r.pico.config.copy { aspectRatio = ConfigProto.AspectRatio.FourThree }

        assertTrue(r.manager.readConfig())

        assertEquals(ConfigProto.AspectRatio.FourThree, r.manager.deviceConfig.value?.aspectRatio)
        assertEquals(ConfigProto.VideoSource.RVC, r.manager.dirtyConfig.value?.videoSourceOnBoot)
        assertTrue(r.manager.hasUnsavedChanges)
    }

    @Test
    fun `discarding goes back to the Pico's config`() = runTest {
        val r = rig()
        r.manager.readConfig()
        r.manager.edit { scanProgramOnBoot = ConfigProto.ScanProgram.MENU }

        r.manager.discardChanges()

        assertEquals(picoDefault, r.manager.dirtyConfig.value)
        assertFalse(r.manager.hasUnsavedChanges)
        assertTrue(r.pico.pushes.isEmpty())
    }

    @Test
    fun `an edit after a confirmed push makes it unsaved again`() = runTest {
        val r = rig()
        r.manager.readConfig()
        r.manager.edit { alwaysTurnOnRpiOnStatup = false }
        assertTrue(r.manager.sendConfigToPico())
        assertTrue(r.manager.isDirtyPersisted)

        r.manager.edit { alwaysTurnOnRpiOnStatup = true }

        assertFalse(r.manager.isDirtyPersisted)
        assertTrue(r.manager.hasUnsavedChanges)
    }
}
