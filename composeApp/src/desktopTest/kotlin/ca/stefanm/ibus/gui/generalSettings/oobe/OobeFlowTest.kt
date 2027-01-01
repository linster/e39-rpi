package ca.stefanm.ibus.gui.generalSettings.oobe

import ca.stefanm.e39pim.v1.AkonadiState
import ca.stefanm.ibus.configuration.CarPlatformConfiguration.MachineType
import ca.stefanm.ibus.gui.apps.newsreader.NewsreaderConnectionState
import ca.stefanm.ibus.gui.apps.newsreader.NewsreaderRoomSummary
import ca.stefanm.ibus.gui.apps.newsreader.NewsreaderSettings
import ca.stefanm.ibus.gui.chat.service.MatrixAccountId
import ca.stefanm.ibus.gui.chat.service.MatrixAccountSummary
import ca.stefanm.ibus.gui.docs.OobeScreenDocPartition
import ca.stefanm.ibus.gui.docs.SettingsScreenDocPartition
import ca.stefanm.ibus.gui.menu.widgets.themes.Themes
import ca.stefanm.ibus.gui.networkSetup.activateConnection.dbus.GetConnectionListUseCase.ConnectionListItem
import ca.stefanm.ibus.gui.networkSetup.activateConnection.dbus.types.Nmt
import ca.stefanm.ibus.gui.pim.calendar.repo.backend.RemoteCalendarRepository.BridgeSummary
import ca.stefanm.ibus.gui.pim.calendar.repo.backend.RemoteCalendarRepository.CalendarStatus
import ca.stefanm.ibus.gui.pim.calendar.repo.backend.RemoteCalendarRepository.ConnectionState
import ca.stefanm.ibus.lib.hardwareDrivers.keyboard.CardputerKeyBindings
import ca.stefanm.ibus.lib.system.FirstBootTask
import ca.stefanm.ibus.lib.system.TimeZoneSettings
import ca.stefanm.ibus.lib.system.backends.BackendRunState
import de.connect2x.trixnity.client.MatrixClient
import de.connect2x.trixnity.clientserverapi.client.SyncState
import de.connect2x.trixnity.core.model.RoomId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

internal class OobeFlowTest {

    private fun runningCalendarStatus() = CalendarStatus(
        connectionState = ConnectionState.Connected("localhost:50052"),
        summary = BridgeSummary(
            akonadiState = AkonadiState.AKONADI_STATE_RUNNING.name,
            brokenReason = "",
            bridgeVersion = "6233ae4",
            akonadiVersion = "26.04.2",
            calendars = listOf("Personal"),
        ),
    )

    @Test
    fun routingMatchesPlatformCapabilities() {
        // CardputerZero: Welcome -> Backends -> Wi-Fi -> Timezone -> Theme -> Matrix -> Dripfeed -> PIM
        assertEquals(OobeBackendsScreen::class.java, OobeFlow.nextAfterWelcome(MachineType.CARDPUTER_ZERO))
        assertEquals(OobeWifiScreen::class.java, OobeFlow.nextAfterBackends(MachineType.CARDPUTER_ZERO))
        assertEquals(OobeTimezoneScreen::class.java, OobeFlow.nextAfterWifi())
        assertEquals(OobeThemeScreen::class.java, OobeFlow.nextAfterTimezone())
        assertEquals(OobeMatrixSetupScreen::class.java, OobeFlow.nextAfterTheme())
        assertEquals(OobeDripfeedSetupScreen::class.java, OobeFlow.nextAfterMatrix())
        assertEquals(OobePimSetupScreen::class.java, OobeFlow.nextAfterDripfeed(MachineType.CARDPUTER_ZERO))

        // E39 / Volvo P2: Welcome -> Wi-Fi -> Timezone -> Theme -> Matrix -> Dripfeed -> PIM
        assertEquals(OobeWifiScreen::class.java, OobeFlow.nextAfterWelcome(MachineType.E39))
        assertEquals(OobeWifiScreen::class.java, OobeFlow.nextAfterWelcome(MachineType.VOLVO_P2))
        assertEquals(OobePimSetupScreen::class.java, OobeFlow.nextAfterDripfeed(MachineType.E39))
        assertEquals(OobePimSetupScreen::class.java, OobeFlow.nextAfterDripfeed(MachineType.VOLVO_P2))

        // Surface RT: Welcome -> Timezone (skips Wi-Fi) -> Theme -> Matrix -> Dripfeed -> PIM
        assertEquals(OobeTimezoneScreen::class.java, OobeFlow.nextAfterWelcome(MachineType.SURFACE_RT))
        assertEquals(OobeTimezoneScreen::class.java, OobeFlow.nextAfterBackends(MachineType.SURFACE_RT))
        assertEquals(OobePimSetupScreen::class.java, OobeFlow.nextAfterDripfeed(MachineType.SURFACE_RT))
    }

    @Test
    fun wifiStatusFormatsConnectedDisconnectedAndUnavailable() {
        assertEquals(
            "Wi-Fi: NetworkManager unavailable",
            OobeFlow.formatWifiStatus(emptyList(), nmAvailable = false),
        )
        assertEquals(
            "Wi-Fi: Not connected",
            OobeFlow.formatWifiStatus(emptyList(), nmAvailable = true),
        )
        assertEquals(
            "Wi-Fi: Connected to smartynk-house (87%)",
            OobeFlow.formatWifiStatus(
                listOf(
                    ConnectionListItem.ConnectionListConnection.WifiAccessPoint(
                        ssid = "OtherNet",
                        isConnected = false,
                        strength = 40,
                        nmtConnectConnection = Nmt.NmtConnectConnection(),
                    ),
                    ConnectionListItem.ConnectionListConnection.WifiAccessPoint(
                        ssid = "smartynk-house",
                        isConnected = true,
                        strength = 87,
                        nmtConnectConnection = Nmt.NmtConnectConnection(),
                    ),
                ),
            ),
        )
        assertEquals(
            "Wi-Fi: Not connected",
            OobeFlow.formatWifiStatus(
                listOf(
                    ConnectionListItem.ConnectionListConnection.OtherConnection(
                        name = "lo",
                        isConnected = true,
                        nmtConnectConnection = Nmt.NmtConnectConnection(),
                    ),
                ),
            ),
        )
        assertEquals(
            "Network: Connected (Wired connection 1)",
            OobeFlow.formatWifiStatus(
                listOf(
                    ConnectionListItem.ConnectionListConnection.OtherConnection(
                        name = "Wired connection 1",
                        isConnected = true,
                        nmtConnectConnection = Nmt.NmtConnectConnection(),
                    ),
                ),
            ),
        )
    }

    @Test
    fun timezoneAndThemeStatusFormatCleanly() {
        val toronto = ZoneId.of("America/Toronto")
        val fixedNow = ZonedDateTime.of(2026, 12, 20, 14, 30, 0, 0, toronto)
        val autoLines = OobeFlow.formatTimezoneStatusLines(toronto, TimeZoneSettings.Mode.AUTOMATIC, fixedNow)
        assertEquals(listOf("Now: America/Toronto, 2:30 PM, UTC-5", "Mode: Automatic (from the map)"), autoLines)

        val manualLines = OobeFlow.formatTimezoneStatusLines(toronto, TimeZoneSettings.Mode.MANUAL, fixedNow)
        assertEquals("Mode: Manual", manualLines[1])

        assertEquals("Current theme: BMW Blue", OobeFlow.formatThemeStatus(Themes.BmwBlue.theme))
        assertEquals("Current theme: Revolution Orange", OobeFlow.formatThemeStatus(Themes.RevolutionOrange.theme))
    }

    @Test
    fun controlHintReadsCardputerKeyBindings() {
        assertEquals(
            "Left [1], Right [0], Click [9] (or Arrows/Enter)",
            OobeFlow.formatControlHint(MachineType.CARDPUTER_ZERO, CardputerKeyBindings()),
        )
        assertEquals(
            "Left [Q], Right [P], Click [Space]",
            OobeFlow.formatControlHint(
                MachineType.CARDPUTER_ZERO,
                CardputerKeyBindings(
                    knobLeftKey = "Q",
                    knobRightKey = "P",
                    knobPressKey = "SPACE",
                    arrowNavigationEnabled = false,
                ),
            ),
        )
        assertEquals(
            "Turn the knob to highlight, press to select.",
            OobeFlow.formatControlHint(MachineType.E39, CardputerKeyBindings()),
        )
        // Surface RT defaults to knob/touch hint unless Type Cover is live-attached (#280).
        assertEquals(
            "Turn the knob to highlight, press to select.",
            OobeFlow.formatControlHint(MachineType.SURFACE_RT, CardputerKeyBindings()),
        )
        assertEquals(
            "Turn the knob to highlight, press to select.",
            OobeFlow.formatControlHint(MachineType.SURFACE_RT, CardputerKeyBindings(), isPhysicalKeyboardConnected = false),
        )
        assertEquals(
            "Left [1], Right [0], Click [9] (or Arrows/Enter)",
            OobeFlow.formatControlHint(MachineType.SURFACE_RT, CardputerKeyBindings(), isPhysicalKeyboardConnected = true),
        )
    }

    @Test
    fun matrixAndDripfeedStatusFormatCleanly() {
        val acc1 = MatrixAccountSummary(
            id = MatrixAccountId("stefan_esquilax.dev"),
            homeserverUrl = "https://matrix.esquilax.dev",
            userId = "@stefan:esquilax.dev",
            displayLabel = "",
            loginState = MatrixClient.LoginState.LOGGED_IN,
            syncState = SyncState.RUNNING,
            running = true,
        )
        val acc2 = MatrixAccountSummary(
            id = MatrixAccountId("bot_matrix.org"),
            homeserverUrl = "https://matrix.org",
            userId = "@bot:matrix.org",
            displayLabel = "",
            loginState = MatrixClient.LoginState.LOGGED_OUT,
            syncState = null,
            running = false,
        )

        assertEquals("Matrix: Not signed in", OobeFlow.formatMatrixStatus(emptyList()))
        assertEquals("Matrix: @stefan:esquilax.dev (Connected)", OobeFlow.formatMatrixStatus(listOf(acc1)))
        assertEquals("Matrix: 2 accounts (1 connected)", OobeFlow.formatMatrixStatus(listOf(acc1, acc2)))
        assertEquals("Matrix: 2 accounts (offline)", OobeFlow.formatMatrixStatus(listOf(acc2, acc2)))

        val defaultSettings = NewsreaderSettings()
        assertEquals("Auto (Primary)", OobeFlow.formatDripfeedAccountLabel(defaultSettings, listOf(acc1)))
        assertEquals(
            "@stefan:esquilax.dev",
            OobeFlow.formatDripfeedAccountLabel(defaultSettings.copy(matrixAccountId = acc1.id.value), listOf(acc1)),
        )
        assertEquals("Auto (All Dripfeed rooms)", OobeFlow.formatDripfeedRoomsLabel(defaultSettings))
        assertEquals("2 pinned room(s)", OobeFlow.formatDripfeedRoomsLabel(defaultSettings.copy(roomIds = listOf("!a:s", "!b:s"))))

        assertEquals(
            listOf("Dripfeed: No Matrix account configured", "Rooms: Auto (All Dripfeed rooms)"),
            OobeFlow.formatDripfeedStatusLines(NewsreaderConnectionState.NoAccount, emptyList(), defaultSettings),
        )
        assertEquals(
            listOf("Dripfeed: @bot:matrix.org (not signed in)", "Rooms: Auto (All Dripfeed rooms)"),
            OobeFlow.formatDripfeedStatusLines(
                NewsreaderConnectionState.LoggedOut(acc2.id, acc2.identityLabel),
                emptyList(),
                defaultSettings,
            ),
        )
        val room = NewsreaderRoomSummary(
            accountId = acc1.id,
            roomId = RoomId("!news:esquilax.dev"),
            displayName = "Dripfeed News",
            canonicalAlias = null,
            isPinned = true,
        )
        assertEquals(
            listOf("Dripfeed: @stefan:esquilax.dev (cached / offline)", "Rooms: Auto (1 synced room(s))"),
            OobeFlow.formatDripfeedStatusLines(
                NewsreaderConnectionState.OfflineWithCache(acc1.id, acc1.identityLabel, SyncState.ERROR),
                listOf(room),
                defaultSettings,
            ),
        )
        assertEquals(
            listOf("Dripfeed: Connected (@stefan:esquilax.dev)", "Rooms: 1 pinned (1 available)"),
            OobeFlow.formatDripfeedStatusLines(
                NewsreaderConnectionState.Connected(acc1.id, acc1.identityLabel, SyncState.RUNNING),
                listOf(room),
                defaultSettings.copy(roomIds = listOf("!news:esquilax.dev")),
            ),
        )

        assertNull(OobeFlow.formatCompleteMatrixDripfeedSummary(emptyList(), defaultSettings))
        assertEquals(
            "Matrix: @stefan:esquilax.dev · Dripfeed: Auto rooms",
            OobeFlow.formatCompleteMatrixDripfeedSummary(listOf(acc1), defaultSettings),
        )
        assertEquals(
            "Matrix: 2 accounts · Dripfeed: 1 pinned room(s)",
            OobeFlow.formatCompleteMatrixDripfeedSummary(listOf(acc1, acc2), defaultSettings.copy(roomIds = listOf("!news:esquilax.dev"))),
        )
    }

    @Test
    fun oobeScreensCarryBothSettingsAndOobePartitions() {
        val screens = listOf(
            OobeWelcomeScreen::class.java,
            OobeBackendsScreen::class.java,
            OobeWifiScreen::class.java,
            OobeTimezoneScreen::class.java,
            OobeThemeScreen::class.java,
            OobeMatrixSetupScreen::class.java,
            OobeDripfeedSetupScreen::class.java,
            OobePimSetupScreen::class.java,
            OobeCompleteScreen::class.java,
        )
        screens.forEach { cls ->
            assertTrue("${cls.simpleName} should have @SettingsScreenDocPartition", cls.isAnnotationPresent(SettingsScreenDocPartition::class.java))
            assertTrue("${cls.simpleName} should have @OobeScreenDocPartition", cls.isAnnotationPresent(OobeScreenDocPartition::class.java))
        }
    }

    @Test
    fun cardputerPimProgressLifecycle() {
        // 1. Before clicking Start PIM Setup
        val ready = OobeFlow.computePimProgress(
            firstBootTask = null,
            backendState = BackendRunState.PAUSED,
            calendarStatus = null,
            userStarted = false,
            hasOnDemandBackends = true,
            elapsedSeconds = 0,
            nowEpochSeconds = 1_000L,
        )
        assertEquals(OobePimPhase.READY_TO_START, ready.phase)
        assertEquals("Status: Ready to start", ready.line)

        // 2. Requesting backend right after Start clicked
        val requesting = OobeFlow.computePimProgress(
            firstBootTask = null,
            backendState = BackendRunState.STARTING,
            calendarStatus = null,
            userStarted = true,
            hasOnDemandBackends = true,
            elapsedSeconds = 5,
            nowEpochSeconds = 1_005L,
        )
        assertEquals(OobePimPhase.STARTING, requesting.phase)
        assertEquals("Status: Requesting PIM backend... (5s)", requesting.line)

        // 3. Unpacking OCI image via FirstBootTask
        val unpacking = OobeFlow.computePimProgress(
            firstBootTask = FirstBootTask(
                name = "e39pim",
                state = FirstBootTask.State.RUNNING,
                title = "First-boot setup",
                text = "Calendars & mail",
                minutes = 10,
                startedEpochSeconds = 1_000L,
            ),
            backendState = BackendRunState.STARTING,
            calendarStatus = null,
            userStarted = true,
            hasOnDemandBackends = true,
            elapsedSeconds = 125,
            nowEpochSeconds = 1_125L,
        )
        assertEquals(OobePimPhase.STARTING, unpacking.phase)
        assertEquals("Status: Unpacking PIM image... ~8 min left (2m 05s)", unpacking.line)

        // 4. Image unpacked, Akonadi starting
        val bootingAkonadi = OobeFlow.computePimProgress(
            firstBootTask = FirstBootTask("e39pim", FirstBootTask.State.DONE, "Ready", "", 10, 1_000L),
            backendState = BackendRunState.RUNNING,
            calendarStatus = CalendarStatus(ConnectionState.Connecting, null, BackendRunState.RUNNING),
            userStarted = true,
            hasOnDemandBackends = true,
            elapsedSeconds = 455,
            nowEpochSeconds = 1_455L,
        )
        assertEquals(OobePimPhase.STARTING, bootingAkonadi.phase)
        assertEquals("Status: Starting PIM bridge & Akonadi... (7m 35s)", bootingAkonadi.line)

        // 5. Done (no auto-advance — screen offers Continue)
        val done = OobeFlow.computePimProgress(
            firstBootTask = FirstBootTask("e39pim", FirstBootTask.State.DONE, "Ready", "", 10, 1_000L),
            backendState = BackendRunState.RUNNING,
            calendarStatus = runningCalendarStatus(),
            userStarted = true,
            hasOnDemandBackends = true,
            elapsedSeconds = 468,
            nowEpochSeconds = 1_468L,
        )
        assertEquals(OobePimPhase.DONE, done.phase)
        assertEquals("Status: PIM ready! (7m 48s)", done.line)
    }

    @Test
    fun pi4PassiveMonitoringAndRerunAlreadyDoneAndFailure() {
        // Pi 4 waits passively for e39pim.timer
        val pi4Waiting = OobeFlow.computePimProgress(
            firstBootTask = null,
            backendState = BackendRunState.UNAVAILABLE,
            calendarStatus = null,
            userStarted = false,
            hasOnDemandBackends = false,
            elapsedSeconds = 12,
            nowEpochSeconds = 2_012L,
        )
        assertEquals(OobePimPhase.STARTING, pi4Waiting.phase)
        assertTrue(pi4Waiting.line.contains("Waiting for PIM setup to start"))

        // Re-running OOBE after PIM is already set up
        val alreadyDone = OobeFlow.computePimProgress(
            firstBootTask = FirstBootTask("e39pim", FirstBootTask.State.DONE, "Ready", "", 10, 1_000L),
            backendState = BackendRunState.PAUSED,
            calendarStatus = null,
            userStarted = false,
            hasOnDemandBackends = true,
            elapsedSeconds = 0,
            nowEpochSeconds = 3_000L,
        )
        assertEquals(OobePimPhase.ALREADY_DONE, alreadyDone.phase)
        assertEquals("Status: PIM image loaded (backend: Paused)", alreadyDone.line)

        // Failure surfaces error cleanly
        val failed = OobeFlow.computePimProgress(
            firstBootTask = null,
            backendState = BackendRunState.FAILED,
            calendarStatus = null,
            userStarted = true,
            hasOnDemandBackends = true,
            elapsedSeconds = 30,
            nowEpochSeconds = 3_030L,
            errorMessage = "timed out",
        )
        assertEquals(OobePimPhase.FAILED, failed.phase)
        assertEquals("Status: Failed: timed out", failed.line)
    }
}
