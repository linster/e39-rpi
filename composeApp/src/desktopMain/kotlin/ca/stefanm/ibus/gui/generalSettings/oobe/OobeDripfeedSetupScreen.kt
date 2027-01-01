package ca.stefanm.ibus.gui.generalSettings.oobe

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import ca.stefanm.ibus.annotations.screenflow.ScreenDoc
import ca.stefanm.ibus.autoDiscover.AutoDiscover
import ca.stefanm.ibus.configuration.ConfigurationStorage
import ca.stefanm.ibus.configuration.E39Config
import ca.stefanm.ibus.gui.apps.newsreader.MatrixNewsreaderRepository
import ca.stefanm.ibus.gui.apps.newsreader.NewsreaderConnectionState
import ca.stefanm.ibus.gui.apps.newsreader.NewsreaderRoomSummary
import ca.stefanm.ibus.gui.apps.newsreader.NewsreaderSettingsRepository
import ca.stefanm.ibus.gui.apps.newsreader.NewsreaderSettingsScreen
import ca.stefanm.ibus.gui.chat.service.MatrixService
import ca.stefanm.ibus.gui.docs.OobeScreenDocPartition
import ca.stefanm.ibus.gui.docs.SettingsScreenDocPartition
import ca.stefanm.ibus.gui.menu.navigator.NavigationNode
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import ca.stefanm.ibus.gui.menu.navigator.Navigator
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.ModalMenuService
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.SidePanelMenu
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.SidePanelMenu.InfoLabel
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.FullScreenMenu.OneColumnSmoothScreen
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.MenuItem
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.SmoothScroll
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.TextMenuItem
import javax.inject.Inject

@ScreenDoc(
    screenName = "OobeDripfeedSetupScreen",
    description = "Out-of-Box Experience (OOBE): Optional Dripfeed Newsreader account & room configuration step (#275)",
    navigatesTo = [
        ScreenDoc.NavigateTo(NewsreaderSettingsScreen::class, linkDescription = "More Newsreader Settings"),
        ScreenDoc.NavigateTo(OobePimSetupScreen::class, linkDescription = "Continue / Skip (with PIM)"),
        ScreenDoc.NavigateTo(OobeCompleteScreen::class, linkDescription = "Continue / Skip (no PIM)"),
    ]
)
@ScreenDoc.OptionalParameters(
    parameterType = OobeSession::class,
    reason = "Carries active OOBE wizard session state across steps; defaults to a fresh FIRST_BOOT session",
)
@ScreenDoc.AllowsGoBack
@ScreenDoc.OpensSubScreen("roomSelector")
@SettingsScreenDocPartition
@OobeScreenDocPartition
@AutoDiscover
class OobeDripfeedSetupScreen @Inject constructor(
    private val navigationNodeTraverser: NavigationNodeTraverser,
    private val configurationStorage: ConfigurationStorage,
    private val matrixService: MatrixService,
    private val newsreaderRepository: MatrixNewsreaderRepository,
    private val newsreaderSettingsRepository: NewsreaderSettingsRepository,
    private val modalMenuService: ModalMenuService,
) : NavigationNode<Nothing> {

    companion object {
        const val TAG = "OobeDripfeedSetupScreen"
    }

    override val thisClass: Class<out NavigationNode<Nothing>>
        get() = OobeDripfeedSetupScreen::class.java

    override fun provideMainContent(): @Composable (incomingResult: Navigator.IncomingResult?) -> Unit = { incoming ->
        val session = (incoming?.requestParameters as? OobeSession)
            ?: OobeSession(OobeLaunchMode.FIRST_BOOT)
        val machineType = configurationStorage.config[E39Config.CarPlatformConfigSpec._machineType]

        val accounts by matrixService.accounts.collectAsState()
        val settings by newsreaderSettingsRepository.settings.collectAsState()
        val connectionState by remember { newsreaderRepository.observeConnectionState() }
            .collectAsState(NewsreaderConnectionState.NoAccount)
        val rooms by remember { newsreaderRepository.observeAvailableRooms() }
            .collectAsState(emptyList())

        val statusLines = OobeFlow.formatDripfeedStatusLines(connectionState, rooms, settings)
        val selectedAccountLabel = OobeFlow.formatDripfeedAccountLabel(settings, accounts)
        val roomsLabel = OobeFlow.formatDripfeedRoomsLabel(settings)

        fun goNext() {
            val next = OobeFlow.nextAfterDripfeed(machineType)
            navigationNodeTraverser.navigateToNodeWithParameters(next, session)
        }

        val items: List<MenuItem> = buildList {
            statusLines.forEach { line ->
                add(TextMenuItem(title = line, isSelectable = false, onClicked = {}))
            }
            add(
                TextMenuItem(
                    title = "Dripfeed Account: $selectedAccountLabel",
                    onClicked = {
                        val options: List<String> = listOf("") + accounts.map { it.id.value }
                        val currentIdx = options.indexOf(settings.matrixAccountId).coerceAtLeast(0)
                        val next = options[(currentIdx + 1) % options.size]
                        newsreaderSettingsRepository.setMatrixAccountId(next)
                    },
                )
            )
            add(
                TextMenuItem(
                    title = "News Rooms: $roomsLabel",
                    onClicked = { showRoomSelectorModal(rooms) },
                )
            )
            add(
                TextMenuItem(
                    title = "Newsreader Settings...",
                    onClicked = {
                        navigationNodeTraverser.navigateToNode(NewsreaderSettingsScreen::class.java)
                    },
                )
            )
            add(TextMenuItem(title = "Continue", onClicked = { goNext() }))
            add(TextMenuItem(title = "Skip", onClicked = { goNext() }))
            add(TextMenuItem(title = "Back", onClicked = { navigationNodeTraverser.goBack() }))
        }

        SmoothScroll.MenuWindowSmoothScrollContext(TAG).OneColumnSmoothScreen(
            header = "Dripfeed Newsreader",
            prependGoBackEntry = false,
            items = items,
        )
    }

    @ScreenDoc.SubScreen(
        screenName = "roomSelector",
        paneDescription = "Select Auto (All Dripfeed rooms) or toggle pinned Matrix news rooms"
    )
    private fun showRoomSelectorModal(rooms: List<NewsreaderRoomSummary>) {
        val buttons = buildList<MenuItem> {
            add(
                TextMenuItem(
                    title = "Use Auto (All Dripfeed rooms)",
                    onClicked = {
                        newsreaderSettingsRepository.setRoomIds(emptyList())
                        modalMenuService.closeSidePaneOverlay(true)
                    },
                )
            )
            rooms.forEach { room ->
                val prefix = if (room.isPinned) "[X] " else "[ ] "
                add(
                    TextMenuItem(
                        title = "$prefix${room.displayName}",
                        onClicked = {
                            newsreaderSettingsRepository.toggleRoomId(room.roomId.full)
                            modalMenuService.closeSidePaneOverlay(true)
                        },
                    )
                )
            }
        }
        modalMenuService.showSidePaneOverlay(darkenBackground = true) {
            SidePanelMenu.SmoothScrollSidePanelMenu(
                title = "Newsreader Rooms",
                tag = "OobeDripfeedRooms",
                onGoBack = { modalMenuService.closeSidePaneOverlay(true) },
                text = {
                    InfoLabel(
                        if (rooms.isEmpty()) "No synced Matrix rooms available yet."
                        else "Toggle specific rooms or use Auto."
                    )
                },
                buttons = buttons,
            )
        }
    }
}
