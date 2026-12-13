package ca.stefanm.ibus.lib.system.backends

import ca.stefanm.ibus.configuration.CarPlatformConfiguration.MachineType
import ca.stefanm.ibus.gui.generalSettings.SettingsRootMenu
import ca.stefanm.ibus.gui.map.guidance.setupScreens.GuidanceSetupScreen
import ca.stefanm.ibus.gui.map.mapScreen.MapScreen
import ca.stefanm.ibus.gui.map.poi.PoiManagerScreen
import ca.stefanm.ibus.gui.menu.BMWMainMenu
import ca.stefanm.ibus.gui.menu.widgets.bottombar.chips.StatusChipTone
import ca.stefanm.ibus.gui.apps.music.views.MusicPlayerScreen
import ca.stefanm.ibus.gui.pim.accounts.views.PimAccountsScreen
import ca.stefanm.ibus.gui.pim.calendar.CalendarScreen
import ca.stefanm.ibus.gui.pim.contacts.views.ContactsScreen
import ca.stefanm.ibus.gui.pim.email.views.MailScreen
import ca.stefanm.ibus.lib.logging.StdOutLogger
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

@OptIn(ExperimentalCoroutinesApi::class)
class OnDemandBackendsTest {

    @Test
    fun screenDocPartitionClassifierDetectsPimNavigationAndOtherScreens() {
        // PIM partition & sub-partitions (Mail, Calendar, Contacts, Accounts)
        assertEquals(OnDemandBackend.PIM, ScreenDocPartitionClassifier.requiredBackendFor(CalendarScreen::class.java))
        assertEquals(OnDemandBackend.PIM, ScreenDocPartitionClassifier.requiredBackendFor(MailScreen::class.java))
        assertEquals(OnDemandBackend.PIM, ScreenDocPartitionClassifier.requiredBackendFor(ContactsScreen::class.java))
        assertEquals(OnDemandBackend.PIM, ScreenDocPartitionClassifier.requiredBackendFor(PimAccountsScreen::class.java))

        // Navigation partition & sub-partitions (Map, POI, Guidance)
        assertEquals(OnDemandBackend.MAPS, ScreenDocPartitionClassifier.requiredBackendFor(MapScreen::class.java))
        assertEquals(OnDemandBackend.MAPS, ScreenDocPartitionClassifier.requiredBackendFor(PoiManagerScreen::class.java))
        assertEquals(OnDemandBackend.MAPS, ScreenDocPartitionClassifier.requiredBackendFor(GuidanceSetupScreen::class.java))

        // Non-PIM / non-Navigation screens
        assertNull(ScreenDocPartitionClassifier.requiredBackendFor(BMWMainMenu::class.java))
        assertNull(ScreenDocPartitionClassifier.requiredBackendFor(SettingsRootMenu::class.java))
        assertNull(ScreenDocPartitionClassifier.requiredBackendFor(MusicPlayerScreen::class.java))
    }

    @Test
    fun pureMutualExclusionPolicyAndGuidancePrecedence() {
        assertEquals(DesiredBackendState(false, false), computeDesiredBackends(null, guidanceActive = false))
        assertEquals(DesiredBackendState(true, false), computeDesiredBackends(OnDemandBackend.PIM, guidanceActive = false))
        assertEquals(DesiredBackendState(false, true), computeDesiredBackends(OnDemandBackend.MAPS, guidanceActive = false))

        // Active guidance always pauses PIM and keeps Maps running, even off the map screen.
        assertEquals(DesiredBackendState(false, true), computeDesiredBackends(null, guidanceActive = true))
        assertEquals(DesiredBackendState(false, true), computeDesiredBackends(OnDemandBackend.PIM, guidanceActive = true))
        assertEquals(DesiredBackendState(false, true), computeDesiredBackends(OnDemandBackend.MAPS, guidanceActive = true))
    }

    @Test
    fun coordinatorPausesMapsForPimStopsPimOnExitAndPrioritizesGuidance() = runTest(UnconfinedTestDispatcher()) {
        val repo = FakeOnDemandBackendsRepository()
        // Simulate stale running state after an HMI restart.
        repo.setStatusForTest(OnDemandBackendsStatus(pim = BackendRunState.RUNNING, maps = BackendRunState.RUNNING))

        var stored = OnDemandBackendsSettings(enabled = true)
        val settings = OnDemandBackendsSettingsRepository({ stored }, { stored = it }, StdOutLogger())
        val screenFlow = MutableStateFlow<Class<*>>(BMWMainMenu::class.java)
        val guidanceFlow = MutableStateFlow(false)

        val coordinator = OnDemandBackendsCoordinator(
            repository = repo,
            settingsRepository = settings,
            machineTypeProvider = { MachineType.CARDPUTER_ZERO },
            activeScreenClassFlow = screenFlow,
            guidanceActiveFlow = guidanceFlow,
            logger = StdOutLogger(),
            pimStopGracePeriodMs = 0L,
        )

        val job = launch { coordinator.run() }

        // 1. Startup on MainMenu with stale running backends -> stops both.
        assertEquals(listOf("stop-all"), repo.recordedCommands)
        assertEquals(BackendRunState.PAUSED, repo.status.value.pim)
        assertEquals(BackendRunState.PAUSED, repo.status.value.maps)

        // 2. Open Maps -> starts Maps, PIM stays paused.
        screenFlow.value = MapScreen::class.java
        assertEquals(BackendRunState.RUNNING, repo.status.value.maps)
        assertEquals(BackendRunState.PAUSED, repo.status.value.pim)

        // 3. Open Calendar (PIM) -> pauses Maps, starts PIM.
        screenFlow.value = CalendarScreen::class.java
        assertEquals(BackendRunState.RUNNING, repo.status.value.pim)
        assertEquals(BackendRunState.PAUSED, repo.status.value.maps)

        // 4. Hop to Mail (still PIM) -> no redundant switch.
        val countBeforeHop = repo.recordedCommands.size
        screenFlow.value = MailScreen::class.java
        assertEquals(countBeforeHop, repo.recordedCommands.size)

        // 5. Exit PIM to MainMenu -> stops PIM.
        screenFlow.value = BMWMainMenu::class.java
        assertEquals(BackendRunState.PAUSED, repo.status.value.pim)
        assertEquals(BackendRunState.PAUSED, repo.status.value.maps)

        // 6. Start active Guidance -> pauses PIM and keeps Maps running even on MainMenu.
        guidanceFlow.value = true
        assertEquals(BackendRunState.RUNNING, repo.status.value.maps)
        assertEquals(BackendRunState.PAUSED, repo.status.value.pim)

        // Navigating to a PIM screen during active guidance keeps Maps running and PIM paused.
        screenFlow.value = ContactsScreen::class.java
        assertEquals(BackendRunState.RUNNING, repo.status.value.maps)
        assertEquals(BackendRunState.PAUSED, repo.status.value.pim)

        // Ending guidance on Contacts -> now switches to PIM!
        guidanceFlow.value = false
        assertEquals(BackendRunState.RUNNING, repo.status.value.pim)
        assertEquals(BackendRunState.PAUSED, repo.status.value.maps)

        job.cancel()
    }

    @Test
    fun statusChipProvidersRespectToggleAndRenderPausedRunningStates() = runTest(UnconfinedTestDispatcher()) {
        val repo = FakeOnDemandBackendsRepository()
        var stored = OnDemandBackendsSettings(enabled = true, showPimStatusChip = false, showMapsStatusChip = false)
        val settings = OnDemandBackendsSettingsRepository({ stored }, { stored = it }, StdOutLogger())

        val pimChip = PimBackendStatusChipProvider(repo, settings, backgroundScope)
        val mapsChip = MapsBackendStatusChipProvider(repo, settings, backgroundScope)

        assertTrue(pimChip.supportedOn(MachineType.CARDPUTER_ZERO))
        assertFalse(pimChip.supportedOn(MachineType.E39))
        assertTrue(mapsChip.supportedOn(MachineType.CARDPUTER_ZERO))
        assertFalse(mapsChip.supportedOn(MachineType.VOLVO_P2))

        // Disabled by default -> hidden.
        assertNull(pimChip.chip.value)
        assertNull(mapsChip.chip.value)

        // Enable both chips -> paused indicators visible.
        settings.setShowPimStatusChip(true)
        settings.setShowMapsStatusChip(true)
        assertNotNull(pimChip.chip.value)
        assertEquals("PIM ⏸", pimChip.chip.value?.label)
        assertEquals(StatusChipTone.NORMAL, pimChip.chip.value?.tone)
        assertEquals("MAP ⏸", mapsChip.chip.value?.label)
        assertEquals(StatusChipTone.NORMAL, mapsChip.chip.value?.tone)

        // Switch to PIM -> PIM shows RUNNING (ACCENT), Maps stays PAUSED.
        repo.switchToPim()
        assertEquals("PIM", pimChip.chip.value?.label)
        assertEquals(StatusChipTone.ACCENT, pimChip.chip.value?.tone)
        assertEquals("MAP ⏸", mapsChip.chip.value?.label)

        // Starting / Failed states.
        repo.setStatusForTest(OnDemandBackendsStatus(pim = BackendRunState.STARTING, maps = BackendRunState.FAILED))
        assertEquals("PIM…", pimChip.chip.value?.label)
        assertEquals(StatusChipTone.WARNING, pimChip.chip.value?.tone)
        assertEquals("MAP !", mapsChip.chip.value?.label)
        assertEquals(StatusChipTone.CRITICAL, mapsChip.chip.value?.tone)
    }

    @Test
    fun systemRepositoryFileIpcRoundTrip() = runTest {
        val tmpDir = Files.createTempDirectory("e39-backends-ipc").toFile()
        try {
            File(tmpDir, "state").writeText("pim=paused\nmaps=running\n")
            val repo = SystemOnDemandBackendsRepository(StdOutLogger(), tmpDir, pollTimeoutMs = 3_000L)
            assertTrue(repo.canControl())
            assertEquals(BackendRunState.PAUSED, repo.status.value.pim)
            assertEquals(BackendRunState.RUNNING, repo.status.value.maps)

            // Simulate root e39rpi-backends helper consuming request and updating state+result.
            val helper = launch {
                val req = File(tmpDir, "request")
                while (!req.exists()) delay(20)
                val cmd = req.readText().trim()
                assertEquals("switch-to-pim", cmd)
                req.delete()
                File(tmpDir, "state").writeText("pim=running\nmaps=paused\n")
                File(tmpDir, "result").writeText("ok switch-to-pim 12345\n")
            }

            val res = repo.switchToPim()
            helper.join()
            assertTrue(res.isSuccess)
            assertEquals(BackendRunState.RUNNING, repo.status.value.pim)
            assertEquals(BackendRunState.PAUSED, repo.status.value.maps)
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    @Test
    fun coordinatorKeepsPimWarmDuringGracePeriodAndStopsImmediatelyForMaps() = runTest(StandardTestDispatcher()) {
        val repo = FakeOnDemandBackendsRepository()
        var stored = OnDemandBackendsSettings(enabled = true)
        val settings = OnDemandBackendsSettingsRepository({ stored }, { stored = it }, StdOutLogger())
        val screenFlow = MutableStateFlow<Class<*>>(BMWMainMenu::class.java)
        val guidanceFlow = MutableStateFlow(false)

        val coordinator = OnDemandBackendsCoordinator(
            repository = repo,
            settingsRepository = settings,
            machineTypeProvider = { MachineType.CARDPUTER_ZERO },
            activeScreenClassFlow = screenFlow,
            guidanceActiveFlow = guidanceFlow,
            logger = StdOutLogger(),
            pimStopGracePeriodMs = 90_000L,
        )

        val job = launch { coordinator.run() }
        runCurrent()

        // Enter Calendar -> PIM starts.
        screenFlow.value = CalendarScreen::class.java
        runCurrent()
        assertEquals(BackendRunState.RUNNING, repo.status.value.pim)

        // Step out to Settings briefly (30s) and return to Calendar -> PIM stays running, never stopped!
        screenFlow.value = SettingsRootMenu::class.java
        runCurrent()
        advanceTimeBy(30_000L)
        runCurrent()
        assertEquals(BackendRunState.RUNNING, repo.status.value.pim)

        screenFlow.value = CalendarScreen::class.java
        runCurrent()
        advanceTimeBy(120_000L)
        runCurrent()
        assertEquals(BackendRunState.RUNNING, repo.status.value.pim)
        assertFalse("pim stop" in repo.recordedCommands)

        // Exit to MainMenu and stay away past the 90s grace period -> PIM stops.
        screenFlow.value = BMWMainMenu::class.java
        runCurrent()
        advanceTimeBy(90_001L)
        runCurrent()
        assertEquals(BackendRunState.PAUSED, repo.status.value.pim)
        assertTrue("pim stop" in repo.recordedCommands)

        // Start PIM again, exit to MainMenu, then enter Maps before grace expires -> Maps switches immediately.
        screenFlow.value = CalendarScreen::class.java
        runCurrent()
        assertEquals(BackendRunState.RUNNING, repo.status.value.pim)
        screenFlow.value = BMWMainMenu::class.java
        runCurrent()
        advanceTimeBy(5_000L)
        screenFlow.value = MapScreen::class.java
        runCurrent()
        assertEquals(BackendRunState.PAUSED, repo.status.value.pim)
        assertEquals(BackendRunState.RUNNING, repo.status.value.maps)

        job.cancel()
    }

    @Test
    fun systemRepositoryExtendsWaitWhileBackendIsActivelyStarting() = runTest {
        val tmpDir = Files.createTempDirectory("e39-backends-slow-start").toFile()
        try {
            File(tmpDir, "state").writeText("pim=paused\nmaps=paused\n")
            val repo = SystemOnDemandBackendsRepository(
                logger = StdOutLogger(),
                runDir = tmpDir,
                pollTimeoutMs = 400L,
                maxTransitionTimeoutMs = 4_000L,
            )

            val helper = launch {
                val req = File(tmpDir, "request")
                while (!req.exists()) delay(20)
                req.delete()
                // Report starting longer than base pollTimeoutMs (400ms), like first-boot image load.
                File(tmpDir, "state").writeText("pim=starting\nmaps=paused\n")
                delay(700)
                File(tmpDir, "state").writeText("pim=running\nmaps=paused\n")
                File(tmpDir, "result").writeText("ok switch-to-pim 99999\n")
            }

            val res = repo.switchToPim()
            helper.join()
            assertTrue("Expected success when helper reports starting, got: ${res.exceptionOrNull()}", res.isSuccess)
            assertEquals(BackendRunState.RUNNING, repo.status.value.pim)
        } finally {
            tmpDir.deleteRecursively()
        }
    }
}
