package ca.stefanm.ibus.lib.hardwareDrivers.display

import ca.stefanm.ibus.configuration.CarPlatformConfiguration.MachineType
import ca.stefanm.ibus.gui.apps.gallery.impl.GalleryPhotoHelper
import ca.stefanm.ibus.gui.menu.display.DisplayMetrics
import ca.stefanm.ibus.gui.menu.display.DisplayProfile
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
import java.io.File
import java.nio.file.Files

@OptIn(ExperimentalCoroutinesApi::class)
class ExternalDisplayAndGalleryTest {

    @Test
    fun parsesDisplayStateFileCorrectly() {
        val raw = """
            # Written by e39rpi-cardputer-display
            active=hdmi
            hdmi_connected=1
            width=1920
            height=1080
            policy=auto
            hdmi_modes=1920x1080,1280x720,1920x1080,invalid
            simulated=0
        """.trimIndent()

        val state = ExternalDisplayStateParser.parse(raw, canSwitch = true)
        assertEquals(DisplayOutputTarget.HDMI, state.activeOutput)
        assertTrue(state.isHdmiActive)
        assertTrue(state.hdmiConnected)
        assertEquals(1920, state.activeWidthPx)
        assertEquals(1080, state.activeHeightPx)
        assertEquals(DisplayOutputPolicy.AUTO, state.policy)
        assertEquals(listOf(DisplayMode.HDMI_1080P, DisplayMode.HDMI_720P), state.availableHdmiModes)
        assertTrue(state.canSwitch)
        assertFalse(state.simulated)
    }

    @Test
    fun systemRepositoryReadsStateAndWritesHelperRequests() = runTest {
        val dir = Files.createTempDirectory("ext-disp").toFile()
        try {
            val stateFile = File(dir, "display-state").apply {
                writeText("active=lcd\nhdmi_connected=0\nwidth=320\nheight=170\npolicy=auto\n")
            }
            val reqDir = File(dir, "req").apply { mkdirs() }
            val reqFile = File(reqDir, "request")
            val resultFile = File(dir, "result")

            val repo = SystemExternalDisplayRepository(
                stateFile = stateFile,
                requestFile = reqFile,
                resultFile = resultFile,
                logger = StdOutLogger(),
                helperTimeoutMs = 200L,
            )
            assertEquals(DisplayOutputTarget.LCD, repo.state.value.activeOutput)
            assertTrue(repo.state.value.canSwitch)

            // Simulate helper response after write.
            stateFile.writeText("active=hdmi\nhdmi_connected=1\nwidth=1920\nheight=1080\npolicy=hdmi\n")
            resultFile.writeText("ok hdmi\n")
            val res = repo.setPolicy(DisplayOutputPolicy.FORCE_HDMI)
            assertTrue(res.isSuccess)
            assertEquals("policy hdmi", reqFile.readText().trim())
            assertEquals(DisplayOutputTarget.HDMI, repo.state.value.activeOutput)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun hdmiStatusChipProviderFollowsMachineTypeAndActiveOutput() = runTest(UnconfinedTestDispatcher()) {
        val fake = FakeExternalDisplayRepository()
        val provider = HdmiStatusChipProvider(fake, backgroundScope)

        assertTrue(provider.supportedOn(MachineType.CARDPUTER_ZERO))
        assertFalse(provider.supportedOn(MachineType.E39))
        assertFalse(provider.supportedOn(MachineType.VOLVO_P2))

        // LCD active -> chip hidden.
        assertNull(provider.chip.value)

        // Plug 1080p TV -> HDMI ACCENT chip shown.
        fake.simulate(hdmiConnected = true, activeOutput = DisplayOutputTarget.HDMI, widthPx = 1920, heightPx = 1080)
        assertEquals("HDMI", provider.chip.value?.label)
        assertEquals(StatusChipIcon.HDMI, provider.chip.value?.icon)
        assertEquals(StatusChipTone.ACCENT, provider.chip.value?.tone)

        // Force LCD -> chip hidden even while cable connected.
        fake.setPolicy(DisplayOutputPolicy.FORCE_LCD)
        assertNull(provider.chip.value)
    }

    @Test
    fun galleryPhotoHelperBoundsDecodeSizeToViewport() {
        // Decode size bounded cleanly to viewport (capped at 1920x1080 even on 4K custom display).
        val cardputer = DisplayMetrics.resolve(DisplayProfile.CARDPUTER_ZERO, 320 to 170, isKiosk = true)
        assertEquals(320 to 170, GalleryPhotoHelper.targetDecodeSizePx(cardputer))

        val tv1080 = DisplayMetrics.resolve(DisplayProfile.HDMI_1080P, 1920 to 1080, isKiosk = true)
        assertEquals(1920 to 1080, GalleryPhotoHelper.targetDecodeSizePx(tv1080))

        val fourK = DisplayMetrics.resolve(DisplayProfile.CUSTOM, 3840 to 2160, isKiosk = true)
        assertEquals(1920 to 1080, GalleryPhotoHelper.targetDecodeSizePx(fourK))
    }
}
