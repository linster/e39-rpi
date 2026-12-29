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
import ca.stefanm.ibus.gui.networkSetup.editConnection.model.IpAddressCidr
import ca.stefanm.ibus.gui.networkSetup.editConnection.model.IpFamily
import ca.stefanm.ibus.gui.networkSetup.editConnection.model.IpValidators
import ca.stefanm.ibus.gui.networkSetup.editConnection.model.Ipv4Method
import ca.stefanm.ibus.gui.networkSetup.editConnection.model.Ipv6Method
import ca.stefanm.ibus.gui.networkSetup.editConnection.model.Ipv6Privacy
import ca.stefanm.ibus.gui.networkSetup.editConnection.repo.ConnectionEditorSession
import javax.inject.Inject

/**
 * Full IPv4 & IPv6 configuration pane (`nmtui-edit` parity, #166):
 * - Method (`Automatic`, `DHCP`, `Manual`, `Link-Local`, `Shared`, `Ignore`, `Disabled`)
 * - CIDR Addresses (add / edit / remove with validation)
 * - Gateway
 * - DNS servers (add / edit / remove with validation)
 * - Search domains (add / edit / remove)
 * - Static routes sub-screen (`ConnectionStaticRoutesScreen`)
 * - Routing & DHCP flags (`ignore-auto-dns`, `ignore-auto-routes`, `never-default`, `may-fail`, `ip6-privacy`)
 */
@ScreenDoc(
    screenName = "ConnectionIpConfigScreen",
    description = "IPv4 and IPv6 configuration editor for NetworkManager connections: method, CIDR addresses, gateway, DNS servers, search domains, static routes, and routing flags (#166).",
    navigatesTo = [
        ScreenDoc.NavigateTo(ConnectionStaticRoutesScreen::class, linkDescription = "Static Routes"),
    ],
)
@ScreenDoc.OptionalParameters(
    parameterType = ConnectionIpConfigScreen.Params::class,
    reason = "Selects IPv4 vs IPv6 configuration family; defaults to IpFamily.IPV4",
)
@ScreenDoc.AllowsGoBack
@NetworkScreenDocPartition
@AutoDiscover
class ConnectionIpConfigScreen @Inject constructor(
    private val navigationNodeTraverser: NavigationNodeTraverser,
    private val modalMenuService: ModalMenuService,
    private val notificationHub: NotificationHub,
    private val editorSession: ConnectionEditorSession,
    private val configurationStorage: ConfigurationStorage,
) : NavigationNode<Nothing> {

    data class Params(val family: IpFamily)

    companion object {
        const val TAG = "ConnectionIpConfigScreen"

        fun open(traverser: NavigationNodeTraverser, family: IpFamily) {
            traverser.navigateToNodeWithParameters(
                ConnectionIpConfigScreen::class.java,
                Params(family),
            )
        }
    }

    override val thisClass: Class<out NavigationNode<Nothing>>
        get() = ConnectionIpConfigScreen::class.java

    override fun provideMainContent(): @Composable ((Navigator.IncomingResult?) -> Unit) = { incoming ->
        val family = (incoming?.requestParameters as? Params)?.family ?: IpFamily.IPV4
        val draftState by editorSession.draft.collectAsState()
        val draft = draftState ?: ConnectionProfile.createDefault(ConnectionType.ETHERNET).also { editorSession.begin(it) }
        val machineType = configurationStorage.config[E39Config.CarPlatformConfigSpec._machineType]
        val compact = machineType == MachineType.CARDPUTER_ZERO ||
            LocalDisplayMetrics.current.layoutClass == DisplayLayoutClass.COMPACT

        val rows: List<@Composable KnobObserverBuilderScope.(Int, Int) -> Unit> = when (family) {
            IpFamily.IPV4 -> buildIpv4Rows(draft, compact)
            IpFamily.IPV6 -> buildIpv6Rows(draft, compact)
        }

        val methodKey = if (family == IpFamily.IPV4) draft.ipv4.method.name else draft.ipv6.method.name
        key(family, methodKey) {
            SmoothScroll.MenuWindowSmoothScrollContext(TAG).OneColumnSmoothScreenCustomViews(
                header = "${family.label} Configuration",
                prependGoBackEntry = true,
                items = rows,
            )
        }
    }

    private fun buildIpv4Rows(
        draft: ConnectionProfile,
        compact: Boolean,
    ): List<@Composable KnobObserverBuilderScope.(Int, Int) -> Unit> = buildList {
        val ip4 = draft.ipv4

        fun addRow(label: String, value: String? = null, section: String? = null, onClick: () -> Unit) {
            add { allocatedIndex, currentIndex ->
                ConnectionSettingRow(
                    label = label,
                    value = value,
                    sectionHeader = section,
                    isSelected = allocatedIndex == currentIndex,
                    compact = compact,
                    onClicked = CallWhen(currentIndexIs = allocatedIndex) { onClick() },
                )
            }
        }

        addRow("Method", ip4.method.label, "IPv4 Addressing") {
            openOptionPicker(
                title = "IPv4 Method",
                subtitle = "Select IPv4 configuration method",
                options = Ipv4Method.entries.map { it.label to it },
                current = ip4.method,
            ) { picked ->
                editorSession.update { it.copy(ipv4 = it.ipv4.copy(method = picked)) }
            }
        }

        if (ip4.method != Ipv4Method.DISABLED) {
            addRow("Addresses (${ip4.addresses.size})", formatCidrPreview(ip4.addresses)) {
                openAddressesPane(IpFamily.IPV4, ip4.addresses) { updated ->
                    editorSession.update { it.copy(ipv4 = it.ipv4.copy(addresses = updated)) }
                }
            }
            addRow("Gateway", ip4.gateway ?: "Automatic") {
                promptText("IPv4 Gateway (blank = Auto)", ip4.gateway.orEmpty()) { entered ->
                    val t = entered.trim()
                    if (t.isEmpty()) {
                        editorSession.update { it.copy(ipv4 = it.ipv4.copy(gateway = null)) }
                    } else {
                        val err = IpValidators.validateIpv4(t).errorOrNull
                        if (err != null) postError("Invalid IPv4 gateway", err)
                        else editorSession.update { it.copy(ipv4 = it.ipv4.copy(gateway = t)) }
                    }
                }
            }
            addRow("DNS servers (${ip4.dnsServers.size})", formatStringPreview(ip4.dnsServers), "DNS & Routing") {
                openDnsPane(IpFamily.IPV4, ip4.dnsServers) { updated ->
                    editorSession.update { it.copy(ipv4 = it.ipv4.copy(dnsServers = updated)) }
                }
            }
            addRow("Search domains (${ip4.dnsSearch.size})", formatStringPreview(ip4.dnsSearch)) {
                openSearchDomainsPane(IpFamily.IPV4, ip4.dnsSearch) { updated ->
                    editorSession.update { it.copy(ipv4 = it.ipv4.copy(dnsSearch = updated)) }
                }
            }
            addRow("Static routes (${ip4.routes.size})...", if (ip4.routes.isEmpty()) "None" else "${ip4.routes.size} route(s)") {
                ConnectionStaticRoutesScreen.open(navigationNodeTraverser, IpFamily.IPV4)
            }
            addRow("Ignore auto DNS", yesNo(ip4.ignoreAutoDns), "Flags") {
                editorSession.update { it.copy(ipv4 = it.ipv4.copy(ignoreAutoDns = !it.ipv4.ignoreAutoDns)) }
            }
            addRow("Ignore auto routes", yesNo(ip4.ignoreAutoRoutes)) {
                editorSession.update { it.copy(ipv4 = it.ipv4.copy(ignoreAutoRoutes = !it.ipv4.ignoreAutoRoutes)) }
            }
            addRow("Never use for default route", yesNo(ip4.neverDefault)) {
                editorSession.update { it.copy(ipv4 = it.ipv4.copy(neverDefault = !it.ipv4.neverDefault)) }
            }
            addRow("Require IPv4 addressing", yesNo(ip4.requireIpv4)) {
                editorSession.update { it.copy(ipv4 = it.ipv4.copy(requireIpv4 = !it.ipv4.requireIpv4)) }
            }
        }
    }

    private fun buildIpv6Rows(
        draft: ConnectionProfile,
        compact: Boolean,
    ): List<@Composable KnobObserverBuilderScope.(Int, Int) -> Unit> = buildList {
        val ip6 = draft.ipv6

        fun addRow(label: String, value: String? = null, section: String? = null, onClick: () -> Unit) {
            add { allocatedIndex, currentIndex ->
                ConnectionSettingRow(
                    label = label,
                    value = value,
                    sectionHeader = section,
                    isSelected = allocatedIndex == currentIndex,
                    compact = compact,
                    onClicked = CallWhen(currentIndexIs = allocatedIndex) { onClick() },
                )
            }
        }

        addRow("Method", ip6.method.label, "IPv6 Addressing") {
            openOptionPicker(
                title = "IPv6 Method",
                subtitle = "Select IPv6 configuration method",
                options = Ipv6Method.entries.map { it.label to it },
                current = ip6.method,
            ) { picked ->
                editorSession.update { it.copy(ipv6 = it.ipv6.copy(method = picked)) }
            }
        }

        if (ip6.method != Ipv6Method.DISABLED && ip6.method != Ipv6Method.IGNORE) {
            addRow("Addresses (${ip6.addresses.size})", formatCidrPreview(ip6.addresses)) {
                openAddressesPane(IpFamily.IPV6, ip6.addresses) { updated ->
                    editorSession.update { it.copy(ipv6 = it.ipv6.copy(addresses = updated)) }
                }
            }
            addRow("Gateway", ip6.gateway ?: "Automatic") {
                promptText("IPv6 Gateway (blank = Auto)", ip6.gateway.orEmpty()) { entered ->
                    val t = entered.trim()
                    if (t.isEmpty()) {
                        editorSession.update { it.copy(ipv6 = it.ipv6.copy(gateway = null)) }
                    } else {
                        val err = IpValidators.validateIpv6(t).errorOrNull
                        if (err != null) postError("Invalid IPv6 gateway", err)
                        else editorSession.update { it.copy(ipv6 = it.ipv6.copy(gateway = t)) }
                    }
                }
            }
            addRow("DNS servers (${ip6.dnsServers.size})", formatStringPreview(ip6.dnsServers), "DNS & Routing") {
                openDnsPane(IpFamily.IPV6, ip6.dnsServers) { updated ->
                    editorSession.update { it.copy(ipv6 = it.ipv6.copy(dnsServers = updated)) }
                }
            }
            addRow("Search domains (${ip6.dnsSearch.size})", formatStringPreview(ip6.dnsSearch)) {
                openSearchDomainsPane(IpFamily.IPV6, ip6.dnsSearch) { updated ->
                    editorSession.update { it.copy(ipv6 = it.ipv6.copy(dnsSearch = updated)) }
                }
            }
            addRow("Static routes (${ip6.routes.size})...", if (ip6.routes.isEmpty()) "None" else "${ip6.routes.size} route(s)") {
                ConnectionStaticRoutesScreen.open(navigationNodeTraverser, IpFamily.IPV6)
            }
            addRow("Ignore auto DNS", yesNo(ip6.ignoreAutoDns), "Flags") {
                editorSession.update { it.copy(ipv6 = it.ipv6.copy(ignoreAutoDns = !it.ipv6.ignoreAutoDns)) }
            }
            addRow("Ignore auto routes", yesNo(ip6.ignoreAutoRoutes)) {
                editorSession.update { it.copy(ipv6 = it.ipv6.copy(ignoreAutoRoutes = !it.ipv6.ignoreAutoRoutes)) }
            }
            addRow("Never use for default route", yesNo(ip6.neverDefault)) {
                editorSession.update { it.copy(ipv6 = it.ipv6.copy(neverDefault = !it.ipv6.neverDefault)) }
            }
            addRow("Require IPv6 addressing", yesNo(ip6.requireIpv6)) {
                editorSession.update { it.copy(ipv6 = it.ipv6.copy(requireIpv6 = !it.ipv6.requireIpv6)) }
            }
            addRow("IPv6 privacy", ip6.ip6Privacy.label) {
                openOptionPicker(
                    title = "IPv6 Privacy",
                    subtitle = "RFC 4941 IPv6 privacy extensions",
                    options = Ipv6Privacy.entries.map { it.label to it },
                    current = ip6.ip6Privacy,
                ) { picked ->
                    editorSession.update { it.copy(ipv6 = it.ipv6.copy(ip6Privacy = picked)) }
                }
            }
        }
    }

    private fun openAddressesPane(
        family: IpFamily,
        addresses: List<IpAddressCidr>,
        onUpdated: (List<IpAddressCidr>) -> Unit,
    ) {
        val example = if (family == IpFamily.IPV4) "192.168.1.50/24" else "fd00::10/64"
        modalMenuService.showSidePaneOverlay(darkenBackground = true) {
            SidePanelMenu.SmoothScrollSidePanelMenu(
                title = "${family.label} Addresses",
                tag = "$TAG:Addresses",
                onGoBack = { modalMenuService.closeSidePaneOverlay(true) },
                text = { InfoLabel("${addresses.size} address(es)") },
                buttons = buildList {
                    add(
                        TextMenuItem("Add Address...") {
                            modalMenuService.closeSidePaneOverlay(true)
                            promptText("${family.label} CIDR (e.g. $example)", "") { entered ->
                                val parsed = if (family == IpFamily.IPV4) {
                                    IpValidators.parseIpv4Cidr(entered)
                                } else {
                                    IpValidators.parseIpv6Cidr(entered)
                                }
                                parsed.fold(
                                    onSuccess = { cidr -> onUpdated(addresses + cidr) },
                                    onFailure = { err -> postError("Invalid ${family.label} address", err.message ?: "Bad CIDR") },
                                )
                            }
                        }
                    )
                    addresses.forEachIndexed { idx, cidr ->
                        add(
                            TextMenuItem(cidr.toCidrString()) {
                                openAddressActionsPane(family, addresses, idx, onUpdated)
                            }
                        )
                    }
                },
            )
        }
    }

    private fun openAddressActionsPane(
        family: IpFamily,
        addresses: List<IpAddressCidr>,
        index: Int,
        onUpdated: (List<IpAddressCidr>) -> Unit,
    ) {
        val current = addresses[index]
        modalMenuService.showSidePaneOverlay(darkenBackground = true) {
            SidePanelMenu.SmoothScrollSidePanelMenu(
                title = "Edit Address",
                tag = "$TAG:EditAddr",
                onGoBack = { openAddressesPane(family, addresses, onUpdated) },
                text = { InfoLabel(current.toCidrString()) },
                buttons = listOf(
                    TextMenuItem("Edit CIDR") {
                        modalMenuService.closeSidePaneOverlay(true)
                        promptText("${family.label} CIDR", current.toCidrString()) { entered ->
                            val parsed = if (family == IpFamily.IPV4) {
                                IpValidators.parseIpv4Cidr(entered)
                            } else {
                                IpValidators.parseIpv6Cidr(entered)
                            }
                            parsed.fold(
                                onSuccess = { cidr ->
                                    onUpdated(addresses.mapIndexed { i, old -> if (i == index) cidr else old })
                                },
                                onFailure = { err -> postError("Invalid ${family.label} address", err.message ?: "Bad CIDR") },
                            )
                        }
                    },
                    TextMenuItem("Remove Address") {
                        modalMenuService.closeSidePaneOverlay(true)
                        onUpdated(addresses.filterIndexed { i, _ -> i != index })
                    },
                ),
            )
        }
    }

    private fun openDnsPane(
        family: IpFamily,
        servers: List<String>,
        onUpdated: (List<String>) -> Unit,
    ) {
        val example = if (family == IpFamily.IPV4) "1.1.1.1" else "2606:4700:4700::1111"
        modalMenuService.showSidePaneOverlay(darkenBackground = true) {
            SidePanelMenu.SmoothScrollSidePanelMenu(
                title = "${family.label} DNS Servers",
                tag = "$TAG:Dns",
                onGoBack = { modalMenuService.closeSidePaneOverlay(true) },
                text = { InfoLabel("${servers.size} DNS server(s)") },
                buttons = buildList {
                    add(
                        TextMenuItem("Add DNS Server...") {
                            modalMenuService.closeSidePaneOverlay(true)
                            promptText("${family.label} DNS server (e.g. $example)", "") { entered ->
                                val t = entered.trim()
                                val err = if (family == IpFamily.IPV4) {
                                    IpValidators.validateIpv4(t).errorOrNull
                                } else {
                                    IpValidators.validateIpv6(t).errorOrNull
                                }
                                if (err != null) postError("Invalid DNS server", err)
                                else onUpdated(servers + t)
                            }
                        }
                    )
                    servers.forEachIndexed { idx, srv ->
                        add(
                            TextMenuItem("Remove $srv") {
                                modalMenuService.closeSidePaneOverlay(true)
                                onUpdated(servers.filterIndexed { i, _ -> i != idx })
                            }
                        )
                    }
                },
            )
        }
    }

    private fun openSearchDomainsPane(
        family: IpFamily,
        domains: List<String>,
        onUpdated: (List<String>) -> Unit,
    ) {
        modalMenuService.showSidePaneOverlay(darkenBackground = true) {
            SidePanelMenu.SmoothScrollSidePanelMenu(
                title = "${family.label} Search Domains",
                tag = "$TAG:Search",
                onGoBack = { modalMenuService.closeSidePaneOverlay(true) },
                text = { InfoLabel("${domains.size} search domain(s)") },
                buttons = buildList {
                    add(
                        TextMenuItem("Add Search Domain...") {
                            modalMenuService.closeSidePaneOverlay(true)
                            promptText("DNS search domain (e.g. lan.local)", "") { entered ->
                                val t = entered.trim()
                                if (t.isEmpty() || t.contains(' ')) {
                                    postError("Invalid search domain", "Enter a domain name without spaces.")
                                } else {
                                    onUpdated(domains + t)
                                }
                            }
                        }
                    )
                    domains.forEachIndexed { idx, dom ->
                        add(
                            TextMenuItem("Remove $dom") {
                                modalMenuService.closeSidePaneOverlay(true)
                                onUpdated(domains.filterIndexed { i, _ -> i != idx })
                            }
                        )
                    }
                },
            )
        }
    }

    private fun <T> openOptionPicker(
        title: String,
        subtitle: String,
        options: List<Pair<String, T>>,
        current: T,
        onPicked: (T) -> Unit,
    ) {
        modalMenuService.showSidePaneOverlay(darkenBackground = true) {
            SidePanelMenu.SmoothScrollSidePanelMenu(
                title = title,
                tag = "$TAG:Picker",
                onGoBack = { modalMenuService.closeSidePaneOverlay(true) },
                text = { InfoLabel(subtitle) },
                buttons = options.map { (label, value) ->
                    TextMenuItem(
                        title = if (value == current) "★ $label" else label,
                        onClicked = {
                            modalMenuService.closeSidePaneOverlay(true)
                            onPicked(value)
                        },
                    )
                },
            )
        }
    }

    private fun promptText(prompt: String, prefilled: String, onEntered: (String) -> Unit) {
        modalMenuService.showKeyboard(
            type = Keyboard.KeyboardType.FULL,
            prefilled = prefilled,
            prompt = prompt,
            onTextEntered = onEntered,
        )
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

    private fun yesNo(v: Boolean): String = if (v) "Yes" else "No"

    private fun formatCidrPreview(list: List<IpAddressCidr>): String = when {
        list.isEmpty() -> "None"
        list.size == 1 -> list.first().toCidrString()
        else -> "${list.first().toCidrString()} (+${list.size - 1})"
    }

    private fun formatStringPreview(list: List<String>): String = when {
        list.isEmpty() -> "None"
        list.size == 1 -> list.first()
        else -> "${list.first()} (+${list.size - 1})"
    }
}
