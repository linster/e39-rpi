package ca.stefanm.ibus.gui.networkSetup.editConnection.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import ca.stefanm.ibus.annotations.screenflow.ScreenDoc
import ca.stefanm.ibus.autoDiscover.AutoDiscover
import ca.stefanm.ibus.di.ApplicationModule
import ca.stefanm.ibus.gui.docs.NetworkScreenDocPartition
import ca.stefanm.ibus.gui.menu.Notification
import ca.stefanm.ibus.gui.menu.navigator.NavigationNode
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import ca.stefanm.ibus.gui.menu.navigator.Navigator
import ca.stefanm.ibus.gui.menu.notifications.NotificationHub
import ca.stefanm.ibus.gui.menu.widgets.BmwSingleLineHeader
import ca.stefanm.ibus.gui.menu.widgets.ItemChipOrientation
import ca.stefanm.ibus.gui.menu.widgets.MenuItem as HmiChipMenuItem
import ca.stefanm.ibus.gui.menu.widgets.knobListener.KnobListenerService
import ca.stefanm.ibus.gui.menu.widgets.knobListener.dynamic.KnobObserverBuilderScope
import ca.stefanm.ibus.gui.menu.widgets.knobListener.dynamic.toDynamicLambdas
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.ModalMenuService
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.SidePanelMenu
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.SidePanelMenu.InfoLabel
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.keyboard.Keyboard
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.SmoothScroll
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.TextMenuItem
import ca.stefanm.ibus.gui.menu.widgets.themes.ThemeWrapper
import ca.stefanm.ibus.gui.networkSetup.editConnection.model.ConnectionProfile
import ca.stefanm.ibus.gui.networkSetup.editConnection.model.ConnectionType
import ca.stefanm.ibus.gui.networkSetup.editConnection.model.IpValidators
import ca.stefanm.ibus.gui.networkSetup.editConnection.model.WifiSecurityType
import ca.stefanm.ibus.gui.networkSetup.editConnection.repo.ConnectionEditorSession
import ca.stefanm.ibus.gui.networkSetup.editConnection.repo.NetworkConnectionsRepository
import ca.stefanm.ibus.lib.logging.Logger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Named

@ScreenDoc(
    screenName = "EditConnectionScreen",
    description = "Lists saved NetworkManager connection profiles with full nmtui-edit parity: add new connections, edit general/link/IPv4/IPv6/route settings, rename, toggle autoconnect, change Wi-Fi password, or delete (#166).",
    navigatesTo = [
        ScreenDoc.NavigateTo(ConnectionEditorScreen::class, linkDescription = "Edit / Add Connection"),
    ],
)
@ScreenDoc.AllowsGoBack
@NetworkScreenDocPartition
@AutoDiscover
class EditConnectionScreen @Inject constructor(
    @Named(ApplicationModule.KNOB_LISTENER_MAIN)
    private val knobListenerService: KnobListenerService,
    private val modalMenuService: ModalMenuService,
    private val notificationHub: NotificationHub,
    private val navigationNodeTraverser: NavigationNodeTraverser,
    private val repository: NetworkConnectionsRepository,
    private val editorSession: ConnectionEditorSession,
    private val logger: Logger,
) : NavigationNode<Nothing> {

    companion object {
        const val TAG = "EditConnectionScreen"
    }

    override val thisClass: Class<out NavigationNode<Nothing>>
        get() = EditConnectionScreen::class.java

    override fun provideMainContent(): @Composable ((Navigator.IncomingResult?) -> Unit) = {
        val profiles by repository.profiles.collectAsState()
        val scope = rememberCoroutineScope()

        LaunchedEffect(Unit) {
            repository.refresh().onFailure { err ->
                logger.w(TAG, "Failed to refresh NetworkManager connections: ${err.message}")
            }
        }

        Column(
            Modifier
                .background(ThemeWrapper.ThemeHandle.current.colors.menuBackground)
                .fillMaxSize()
        ) {
            BmwSingleLineHeader("Edit a Connection")

            val listItems = buildList {
                profiles.forEach { profile ->
                    val manualSuffix = if (profile.general.autoconnect) "" else " - manual"
                    add(
                        TextMenuItem(
                            title = "${profile.general.id} (${profile.prettyType})$manualSuffix",
                            onClicked = { openSidebarForConnection(profile, scope) },
                        )
                    )
                }
                add(
                    TextMenuItem(
                        title = "Add a connection...",
                        onClicked = { openAddConnectionTypePane(profiles) },
                    )
                )
            }

            key(profiles.map { "${it.path}:${it.general.id}:${it.general.autoconnect}" }) {
                SmoothScroll.SmoothScroll(
                    modifier = Modifier,
                    knobListenerService = knobListenerService,
                    tag = TAG,
                    logger = logger,
                    prependGoBackEntry = true,
                    navigationNodeTraverser = navigationNodeTraverser,
                    items = listItems.toDynamicLambdas(),
                )
            }
        }
    }

    private fun openAddConnectionTypePane(existing: List<ConnectionProfile>) {
        val existingNames = existing.map { it.general.id }.toSet()
        modalMenuService.showSidePaneOverlay(darkenBackground = true) {
            SidePanelMenu.SmoothScrollSidePanelMenu(
                title = "New Connection",
                tag = "$TAG:Add",
                onGoBack = { modalMenuService.closeSidePaneOverlay(true) },
                text = {
                    InfoLabel("Choose the type of connection to create.")
                },
                buttons = ConnectionType.CREATABLE.map { type ->
                    TextMenuItem(
                        title = type.label,
                        onClicked = {
                            modalMenuService.closeSidePaneOverlay(true)
                            val draft = ConnectionProfile.createDefault(type, existingNames)
                            editorSession.begin(draft)
                            navigationNodeTraverser.navigateToNode(ConnectionEditorScreen::class.java)
                        },
                    )
                },
            )
        }
    }

    private fun openSidebarForConnection(profile: ConnectionProfile, scope: CoroutineScope) {
        val path = profile.path ?: return
        val actionItems: List<@Composable KnobObserverBuilderScope.(Int, Int) -> Unit> = buildList {
            fun addAction(label: String, onClick: () -> Unit) {
                add { allocatedIndex, currentIndex ->
                    HmiChipMenuItem(
                        label = label,
                        chipOrientation = ItemChipOrientation.W,
                        isSelected = allocatedIndex == currentIndex,
                        isSmallSize = true,
                        onClicked = CallWhen(currentIndexIs = allocatedIndex) { onClick() },
                    )
                }
            }

            addAction("Edit Settings...") {
                modalMenuService.closeSidePaneOverlay(true)
                scope.launch {
                    val loaded = repository.getProfile(path).getOrElse { err ->
                        logger.w(TAG, "Falling back to cached profile for ${profile.general.id}: ${err.message}")
                        profile
                    }
                    editorSession.begin(loaded)
                    navigationNodeTraverser.navigateToNode(ConnectionEditorScreen::class.java)
                }
            }
            addAction("Rename") { rename(profile, scope) }
            addAction(
                if (profile.general.autoconnect) "Don't Connect Automatically" else "Connect Automatically"
            ) {
                setAutoconnect(profile, !profile.general.autoconnect, scope)
            }
            if (profile.hasWifiPassword) {
                addAction("Change Password") { changePassword(profile, scope) }
            }
            addAction("Delete") { confirmDelete(profile, scope) }
        }

        modalMenuService.showSidePaneOverlay(darkenBackground = true) {
            SidePanelMenu.SmoothScrollSidePanelMenuCustomViews(
                title = "Connection",
                tag = TAG,
                onGoBack = { modalMenuService.closeSidePaneOverlay(true) },
                useSmallGoBack = true,
                text = @Composable {
                    InfoLabel("Name: ${profile.general.id}")
                    InfoLabel("Type: ${profile.prettyType}")
                    profile.wifi?.ssid?.takeIf { it.isNotBlank() }?.let { ssid ->
                        InfoLabel("SSID: $ssid")
                    }
                    InfoLabel("Interface: ${profile.general.interfaceName ?: "Any"}")
                    InfoLabel("IP: v4 ${profile.ipv4.method.nmValue} / v6 ${profile.ipv6.method.nmValue}")
                    InfoLabel("Connect automatically: ${if (profile.general.autoconnect) "Yes" else "No"}")
                    InfoLabel("UUID: ${profile.general.uuid}")
                },
                items = actionItems,
            )
        }
    }

    private fun confirmDelete(profile: ConnectionProfile, scope: CoroutineScope) {
        val path = profile.path ?: return
        // Cancel is placed FIRST so pressing the knob without turning defaults safely to Cancel (#166).
        modalMenuService.showSidePaneOverlay(darkenBackground = true) {
            SidePanelMenu.SidePanelMenu(
                title = "Delete Connection?",
                text = @Composable {
                    InfoLabel("Delete ${profile.general.id}?")
                    InfoLabel("This can't be undone.")
                },
                buttons = listOf(
                    TextMenuItem("Cancel", onClicked = { openSidebarForConnection(profile, scope) }),
                    TextMenuItem("Delete", onClicked = {
                        modalMenuService.closeSidePaneOverlay(true)
                        runEdit(scope, profile.general.id, "Deleted connection") {
                            repository.deleteProfile(path).getOrThrow()
                        }
                    }),
                ),
            )
        }
    }

    private fun rename(profile: ConnectionProfile, scope: CoroutineScope) {
        val path = profile.path ?: return
        modalMenuService.closeSidePaneOverlay(true)
        modalMenuService.showKeyboard(
            type = Keyboard.KeyboardType.FULL,
            prefilled = profile.general.id,
            prompt = "Connection name",
            onTextEntered = { newName ->
                val trimmed = newName.trim()
                if (trimmed.isEmpty() || trimmed == profile.general.id) return@showKeyboard
                runEdit(scope, profile.general.id, "Renamed to $trimmed") {
                    repository.renameProfile(path, trimmed).getOrThrow()
                }
            },
        )
    }

    private fun setAutoconnect(profile: ConnectionProfile, autoconnect: Boolean, scope: CoroutineScope) {
        val path = profile.path ?: return
        modalMenuService.closeSidePaneOverlay(true)
        runEdit(
            scope,
            profile.general.id,
            if (autoconnect) "Will connect automatically" else "Won't connect automatically",
        ) {
            repository.setAutoconnect(path, autoconnect).getOrThrow()
        }
    }

    private fun changePassword(profile: ConnectionProfile, scope: CoroutineScope) {
        val path = profile.path ?: return
        val security = profile.wifi?.security ?: WifiSecurityType.WPA_PSK
        modalMenuService.closeSidePaneOverlay(true)
        modalMenuService.showKeyboard(
            type = Keyboard.KeyboardType.FULL,
            prompt = "Wi-Fi password (${security.label})",
            onTextEntered = { password ->
                val err = IpValidators.validateWifiPassword(security, password).errorOrNull
                if (err != null) {
                    notificationHub.postNotificationBackground(
                        Notification(
                            image = Notification.NotificationImage.ALERT_TRIANGLE,
                            topText = "Password not changed",
                            contentText = err,
                        )
                    )
                    return@showKeyboard
                }
                runEdit(scope, profile.general.id, "Password changed") {
                    repository.setWifiPassword(path, password).getOrThrow()
                }
            },
        )
    }

    private fun runEdit(
        scope: CoroutineScope,
        profileName: String,
        successText: String,
        edit: suspend () -> Unit,
    ) {
        scope.launch {
            try {
                edit()
                notificationHub.postNotificationBackground(
                    Notification(
                        topText = profileName,
                        contentText = successText,
                    )
                )
            } catch (e: Throwable) {
                logger.e(TAG, "Editing $profileName failed", e)
                notificationHub.postNotificationBackground(
                    Notification(
                        image = Notification.NotificationImage.ALERT_TRIANGLE,
                        topText = "Could not edit $profileName",
                        contentText = e.message ?: "",
                    )
                )
            }
        }
    }
}
