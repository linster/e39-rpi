package ca.stefanm.ibus.gui.networkSetup.editConnection.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import ca.stefanm.ibus.annotations.screenflow.ScreenDoc
import ca.stefanm.ibus.autoDiscover.AutoDiscover
import ca.stefanm.ibus.configuration.CarPlatformConfiguration.MachineType
import ca.stefanm.ibus.configuration.ConfigurationStorage
import ca.stefanm.ibus.configuration.E39Config
import ca.stefanm.ibus.gui.docs.NetworkScreenDocPartition
import ca.stefanm.ibus.gui.menu.Notification
import ca.stefanm.ibus.gui.menu.display.DisplayLayoutClass
import ca.stefanm.ibus.gui.menu.display.LocalDisplayMetrics
import ca.stefanm.ibus.gui.menu.navigator.NavigationNode
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import ca.stefanm.ibus.gui.menu.navigator.Navigator
import ca.stefanm.ibus.gui.menu.notifications.NotificationHub
import ca.stefanm.ibus.gui.menu.widgets.knobListener.dynamic.KnobObserverBuilderScope
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.ModalMenuService
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.SidePanelMenu
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.SidePanelMenu.InfoLabel
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.keyboard.Keyboard
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.FullScreenMenu.OneColumnSmoothScreenCustomViews
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.SmoothScroll
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.TextMenuItem
import ca.stefanm.ibus.gui.networkSetup.editConnection.model.ConnectionProfile
import ca.stefanm.ibus.gui.networkSetup.editConnection.model.ConnectionType
import ca.stefanm.ibus.gui.networkSetup.editConnection.model.IpFamily
import ca.stefanm.ibus.gui.networkSetup.editConnection.model.IpRoute
import ca.stefanm.ibus.gui.networkSetup.editConnection.model.IpValidators
import ca.stefanm.ibus.gui.networkSetup.editConnection.repo.ConnectionEditorSession
import javax.inject.Inject

/**
 * Dedicated IPv4 & IPv6 Static Routes editor (`ipv4.route-data` / `ipv6.route-data`, #166).
 *
 * Allows adding, editing (Destination/Prefix, Next Hop, Metric), and removing static routes
 * with strict CIDR/IP/metric validation.
 */
@ScreenDoc(
    screenName = "ConnectionStaticRoutesScreen",
    description = "Dedicated IPv4/IPv6 static routes editor (Destination/Prefix, Next Hop, Metric) for NetworkManager connections (#166).",
)
@ScreenDoc.OptionalParameters(
    parameterType = ConnectionStaticRoutesScreen.Params::class,
    reason = "Selects IPv4 vs IPv6 static routes family; defaults to IpFamily.IPV4",
)
@ScreenDoc.AllowsGoBack
@NetworkScreenDocPartition
@AutoDiscover
class ConnectionStaticRoutesScreen @Inject constructor(
    private val modalMenuService: ModalMenuService,
    private val notificationHub: NotificationHub,
    private val editorSession: ConnectionEditorSession,
    private val configurationStorage: ConfigurationStorage,
) : NavigationNode<Nothing> {

    data class Params(val family: IpFamily)

    companion object {
        const val TAG = "ConnectionStaticRoutesScreen"

        fun open(traverser: NavigationNodeTraverser, family: IpFamily) {
            traverser.navigateToNodeWithParameters(
                ConnectionStaticRoutesScreen::class.java,
                Params(family),
            )
        }
    }

    override val thisClass: Class<out NavigationNode<Nothing>>
        get() = ConnectionStaticRoutesScreen::class.java

    override fun provideMainContent(): @Composable ((Navigator.IncomingResult?) -> Unit) = { incoming ->
        val family = (incoming?.requestParameters as? Params)?.family ?: IpFamily.IPV4
        val draftState by editorSession.draft.collectAsState()
        val draft = draftState ?: ConnectionProfile.createDefault(ConnectionType.ETHERNET).also { editorSession.begin(it) }
        val routes = if (family == IpFamily.IPV4) draft.ipv4.routes else draft.ipv6.routes
        val machineType = configurationStorage.config[E39Config.CarPlatformConfigSpec._machineType]
        val compact = machineType == MachineType.CARDPUTER_ZERO ||
            LocalDisplayMetrics.current.layoutClass == DisplayLayoutClass.COMPACT

        val rows: List<@Composable KnobObserverBuilderScope.(Int, Int) -> Unit> = buildList {
            routes.forEachIndexed { idx, route ->
                add { allocatedIndex, currentIndex ->
                    val detail = buildString {
                        if (!route.nextHop.isNullOrBlank()) append("via ${route.nextHop}")
                        if (route.metric != null) {
                            if (isNotEmpty()) append(" · ")
                            append("m=${route.metric}")
                        }
                        if (isEmpty()) append("on-link")
                    }
                    ConnectionSettingRow(
                        label = "${route.dest}/${route.prefix}",
                        value = detail,
                        sectionHeader = if (idx == 0) "${family.label} Static Routes" else null,
                        isSelected = allocatedIndex == currentIndex,
                        compact = compact,
                        onClicked = CallWhen(currentIndexIs = allocatedIndex) {
                            openRouteDetailPane(family, idx, route)
                        },
                    )
                }
            }
            add { allocatedIndex, currentIndex ->
                ConnectionSettingRow(
                    label = "Add Static Route...",
                    sectionHeader = if (routes.isEmpty()) "${family.label} Static Routes" else null,
                    isSelected = allocatedIndex == currentIndex,
                    compact = compact,
                    onClicked = CallWhen(currentIndexIs = allocatedIndex) {
                        addRouteFlow(family)
                    },
                )
            }
        }

        key(family, routes.size, routes.hashCode()) {
            SmoothScroll.MenuWindowSmoothScrollContext(TAG).OneColumnSmoothScreenCustomViews(
                header = "${family.label} Static Routes",
                prependGoBackEntry = true,
                items = rows,
            )
        }
    }

    private fun addRouteFlow(family: IpFamily) {
        val example = if (family == IpFamily.IPV4) "10.0.0.0/8" else "fd00:20::/64"
        modalMenuService.showKeyboard(
            type = Keyboard.KeyboardType.FULL,
            prompt = "${family.label} Destination/Prefix (e.g. $example)",
            onTextEntered = { entered ->
                IpValidators.parseRoute(family, entered).fold(
                    onSuccess = { route ->
                        updateRoutes(family) { it + route }
                        val updated = currentRoutes(family)
                        openRouteDetailPane(family, updated.lastIndex, route)
                    },
                    onFailure = { err ->
                        postError("Invalid ${family.label} route", err.message ?: "Bad destination")
                    },
                )
            },
        )
    }

    private fun openRouteDetailPane(family: IpFamily, index: Int, route: IpRoute) {
        modalMenuService.showSidePaneOverlay(darkenBackground = true) {
            SidePanelMenu.SmoothScrollSidePanelMenu(
                title = "${family.label} Route #${index + 1}",
                tag = "$TAG:Route",
                onGoBack = { modalMenuService.closeSidePaneOverlay(true) },
                text = {
                    InfoLabel("Dest: ${route.dest}/${route.prefix}")
                    InfoLabel("Next Hop: ${route.nextHop ?: "(on-link / none)"}")
                    InfoLabel("Metric: ${route.metric?.toString() ?: "(auto)"}")
                },
                buttons = listOf(
                    TextMenuItem("Edit Destination/Prefix") {
                        modalMenuService.closeSidePaneOverlay(true)
                        modalMenuService.showKeyboard(
                            type = Keyboard.KeyboardType.FULL,
                            prefilled = "${route.dest}/${route.prefix}",
                            prompt = "${family.label} Destination/Prefix",
                            onTextEntered = { entered ->
                                IpValidators.parseRoute(family, entered, route.nextHop, route.metric?.toString()).fold(
                                    onSuccess = { next ->
                                        updateRoutes(family) { list -> list.mapIndexed { i, r -> if (i == index) next else r } }
                                    },
                                    onFailure = { err -> postError("Invalid destination", err.message ?: "Bad CIDR") },
                                )
                            },
                        )
                    },
                    TextMenuItem("Edit Next Hop") {
                        modalMenuService.closeSidePaneOverlay(true)
                        modalMenuService.showKeyboard(
                            type = Keyboard.KeyboardType.FULL,
                            prefilled = route.nextHop.orEmpty(),
                            prompt = "${family.label} Next Hop (blank = on-link)",
                            onTextEntered = { entered ->
                                IpValidators.parseRoute(family, "${route.dest}/${route.prefix}", entered, route.metric?.toString()).fold(
                                    onSuccess = { next ->
                                        updateRoutes(family) { list -> list.mapIndexed { i, r -> if (i == index) next else r } }
                                    },
                                    onFailure = { err -> postError("Invalid next hop", err.message ?: "Bad IP") },
                                )
                            },
                        )
                    },
                    TextMenuItem("Edit Metric") {
                        modalMenuService.closeSidePaneOverlay(true)
                        modalMenuService.showKeyboard(
                            type = Keyboard.KeyboardType.FULL,
                            prefilled = route.metric?.toString().orEmpty(),
                            prompt = "Route Metric (blank = auto)",
                            onTextEntered = { entered ->
                                IpValidators.parseRoute(family, "${route.dest}/${route.prefix}", route.nextHop, entered).fold(
                                    onSuccess = { next ->
                                        updateRoutes(family) { list -> list.mapIndexed { i, r -> if (i == index) next else r } }
                                    },
                                    onFailure = { err -> postError("Invalid metric", err.message ?: "Bad metric") },
                                )
                            },
                        )
                    },
                    TextMenuItem("Remove Route") {
                        modalMenuService.closeSidePaneOverlay(true)
                        updateRoutes(family) { list -> list.filterIndexed { i, _ -> i != index } }
                    },
                ),
            )
        }
    }

    private fun currentRoutes(family: IpFamily): List<IpRoute> {
        val draft = editorSession.draft.value ?: return emptyList()
        return if (family == IpFamily.IPV4) draft.ipv4.routes else draft.ipv6.routes
    }

    private fun updateRoutes(family: IpFamily, transform: (List<IpRoute>) -> List<IpRoute>) {
        editorSession.update { cur ->
            if (family == IpFamily.IPV4) {
                cur.copy(ipv4 = cur.ipv4.copy(routes = transform(cur.ipv4.routes)))
            } else {
                cur.copy(ipv6 = cur.ipv6.copy(routes = transform(cur.ipv6.routes)))
            }
        }
    }

    private fun postError(title: String, detail: String) {
        notificationHub.postNotificationBackground(
            Notification(
                image = Notification.NotificationImage.ALERT_TRIANGLE,
                topText = title,
                contentText = detail,
            )
        )
    }
}
