package ca.stefanm.ibus.gui.networkSetup.editConnection.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import ca.stefanm.ibus.gui.menu.widgets.ArbitraryContentsMenuItem
import ca.stefanm.ibus.gui.menu.widgets.ItemChipOrientation
import ca.stefanm.ibus.gui.menu.widgets.knobListener.dynamic.KnobObserverBuilderScope
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.ModalMenuService
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.SidePanelMenu
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.SidePanelMenu.InfoLabel
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.keyboard.Keyboard
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.FullScreenMenu.OneColumnSmoothScreenCustomViews
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.SmoothScroll
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.TextMenuItem
import ca.stefanm.ibus.gui.menu.widgets.themes.ThemeWrapper
import ca.stefanm.ibus.gui.networkSetup.editConnection.model.BondConfig
import ca.stefanm.ibus.gui.networkSetup.editConnection.model.BondMode
import ca.stefanm.ibus.gui.networkSetup.editConnection.model.BridgeConfig
import ca.stefanm.ibus.gui.networkSetup.editConnection.model.ConnectionProfile
import ca.stefanm.ibus.gui.networkSetup.editConnection.model.ConnectionType
import ca.stefanm.ibus.gui.networkSetup.editConnection.model.DslConfig
import ca.stefanm.ibus.gui.networkSetup.editConnection.model.EthernetConfig
import ca.stefanm.ibus.gui.networkSetup.editConnection.model.EthernetDuplex
import ca.stefanm.ibus.gui.networkSetup.editConnection.model.IpFamily
import ca.stefanm.ibus.gui.networkSetup.editConnection.model.IpValidators
import ca.stefanm.ibus.gui.networkSetup.editConnection.model.LinkNegotiation
import ca.stefanm.ibus.gui.networkSetup.editConnection.model.MeteredOption
import ca.stefanm.ibus.gui.networkSetup.editConnection.model.NetworkDeviceSummary
import ca.stefanm.ibus.gui.networkSetup.editConnection.model.VlanConfig
import ca.stefanm.ibus.gui.networkSetup.editConnection.model.WakeOnLanOption
import ca.stefanm.ibus.gui.networkSetup.editConnection.model.WifiBand
import ca.stefanm.ibus.gui.networkSetup.editConnection.model.WifiConfig
import ca.stefanm.ibus.gui.networkSetup.editConnection.model.WifiMode
import ca.stefanm.ibus.gui.networkSetup.editConnection.model.WifiSecurityType
import ca.stefanm.ibus.gui.networkSetup.editConnection.model.WireGuardConfig
import ca.stefanm.ibus.gui.networkSetup.editConnection.model.WireGuardPeer
import ca.stefanm.ibus.gui.networkSetup.editConnection.repo.ConnectionEditorSession
import ca.stefanm.ibus.gui.networkSetup.editConnection.repo.NetworkConnectionsRepository
import ca.stefanm.ibus.lib.logging.Logger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Shared key-value setting row with optional chip-free hairline section header above it,
 * reused across `ConnectionEditorScreen`, `ConnectionIpConfigScreen`, and `ConnectionStaticRoutesScreen`.
 */
@Composable
fun ConnectionSettingRow(
    label: String,
    value: String? = null,
    sectionHeader: String? = null,
    isSelected: Boolean,
    compact: Boolean = false,
    onClicked: () -> Unit,
) {
    val theme = ThemeWrapper.ThemeHandle.current
    val fontSize = theme.smallItem.fontSize
    val valueFontSize = if (compact) 10.sp else 11.sp

    Column(modifier = Modifier.fillMaxWidth()) {
        if (sectionHeader != null) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            ) {
                Spacer(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(theme.colors.sideMenuBorder)
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = sectionHeader.uppercase(),
                    color = theme.colors.textMenuColorAccent,
                    fontSize = 8.5.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        ArbitraryContentsMenuItem(
            boxModifier = Modifier.fillMaxWidth(),
            chipOrientation = ItemChipOrientation.W,
            isSelected = isSelected,
            isSmallSize = true,
            onClicked = onClicked,
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(end = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = label,
                    color = theme.colors.TEXT_WHITE,
                    fontSize = fontSize,
                    fontWeight = if (value == null) FontWeight.Bold else FontWeight.Normal,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (value != null) {
                    Text(
                        text = value,
                        color = theme.colors.textMenuColorAccent,
                        fontSize = valueFontSize,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/**
 * Full multi-section NetworkManager connection editor (`nmtui-edit` parity, #166).
 *
 * Covers General (`connection`), type-specific Link & Security (`Wi-Fi`, `Ethernet`, `VLAN`,
 * `Bridge`, `Bond`, `WireGuard`, `DSL / PPPoE`), and navigates to `ConnectionIpConfigScreen`
 * for full IPv4 & IPv6 configuration + static routes.
 */
@ScreenDoc(
    screenName = "ConnectionEditorScreen",
    description = "Full multi-section NetworkManager connection editor covering General, Wi-Fi/Ethernet/VLAN/Bridge/Bond/WireGuard/DSL, and IPv4/IPv6 configuration (#166).",
    navigatesTo = [
        ScreenDoc.NavigateTo(ConnectionIpConfigScreen::class, linkDescription = "IPv4 / IPv6 Configuration"),
    ],
)
@ScreenDoc.AllowsGoBack
@NetworkScreenDocPartition
@AutoDiscover
class ConnectionEditorScreen @Inject constructor(
    private val navigationNodeTraverser: NavigationNodeTraverser,
    private val modalMenuService: ModalMenuService,
    private val notificationHub: NotificationHub,
    private val repository: NetworkConnectionsRepository,
    private val editorSession: ConnectionEditorSession,
    private val configurationStorage: ConfigurationStorage,
    private val logger: Logger,
) : NavigationNode<Nothing> {

    companion object {
        const val TAG = "ConnectionEditorScreen"
    }

    override val thisClass: Class<out NavigationNode<Nothing>>
        get() = ConnectionEditorScreen::class.java

    override fun provideMainContent(): @Composable ((Navigator.IncomingResult?) -> Unit) = {
        val draftState by editorSession.draft.collectAsState()
        val devices by repository.devices.collectAsState()
        val profiles by repository.profiles.collectAsState()
        val scope = rememberCoroutineScope()
        val machineType = configurationStorage.config[E39Config.CarPlatformConfigSpec._machineType]
        val compact = machineType == MachineType.CARDPUTER_ZERO ||
            LocalDisplayMetrics.current.layoutClass == DisplayLayoutClass.COMPACT

        // Graceful fallback if opened directly via navigator/test probe without an active draft.
        val draft = draftState ?: profiles.firstOrNull()?.also { editorSession.begin(it) }
            ?: ConnectionProfile.createDefault(ConnectionType.WIFI).also { editorSession.begin(it) }

        val headerTitle = if (draft.isNew) {
            "New ${draft.prettyType}: ${draft.general.id}"
        } else {
            "Edit: ${draft.general.id}"
        }

        val rows = buildEditorRows(draft, devices, compact, scope)

        key(draft.path, draft.connectionType, draft.wifi?.security, draft.ethernet?.linkNegotiation) {
            SmoothScroll.MenuWindowSmoothScrollContext(TAG).OneColumnSmoothScreenCustomViews(
                header = headerTitle,
                prependGoBackEntry = true,
                items = rows,
            )
        }
    }

    private fun buildEditorRows(
        draft: ConnectionProfile,
        devices: List<NetworkDeviceSummary>,
        compact: Boolean,
        scope: CoroutineScope,
    ): List<@Composable KnobObserverBuilderScope.(allocatedIndex: Int, currentIndex: Int) -> Unit> = buildList {

        fun addSetting(
            label: String,
            value: String? = null,
            sectionHeader: String? = null,
            onClick: () -> Unit,
        ) {
            add { allocatedIndex, currentIndex ->
                ConnectionSettingRow(
                    label = label,
                    value = value,
                    sectionHeader = sectionHeader,
                    isSelected = allocatedIndex == currentIndex,
                    compact = compact,
                    onClicked = CallWhen(currentIndexIs = allocatedIndex) { onClick() },
                )
            }
        }

        // ---- Save Actions ----
        addSetting(
            label = if (draft.isNew) "Save New Connection" else "Save Connection",
            onClick = { saveDraft(draft, reapply = false, scope = scope) },
        )
        if (!draft.isNew) {
            val activeLabel = draft.activeDeviceName?.let { " ($it)" }.orEmpty()
            addSetting(
                label = "Save & Reapply$activeLabel",
                onClick = { saveDraft(draft, reapply = true, scope = scope) },
            )
        }

        // ---- General (connection) ----
        addSetting(
            label = "Profile name",
            value = draft.general.id,
            sectionHeader = "General",
            onClick = {
                promptText("Profile name", draft.general.id) { entered ->
                    val trimmed = entered.trim()
                    if (trimmed.isNotEmpty()) {
                        editorSession.update { it.copy(general = it.general.copy(id = trimmed)) }
                    }
                }
            },
        )
        addSetting(
            label = "Device",
            value = draft.general.interfaceName ?: "Any",
            onClick = { openDevicePicker(devices, draft.general.interfaceName) },
        )
        addSetting(
            label = "Connect automatically",
            value = if (draft.general.autoconnect) "Yes" else "No",
            onClick = {
                editorSession.update { it.copy(general = it.general.copy(autoconnect = !it.general.autoconnect)) }
            },
        )
        addSetting(
            label = "Autoconnect priority",
            value = draft.general.autoconnectPriority.toString(),
            onClick = {
                promptText("Autoconnect priority (-999..999)", draft.general.autoconnectPriority.toString()) { entered ->
                    val parsed = entered.trim().toIntOrNull()
                    if (parsed == null || parsed !in -999..999) {
                        postError("Invalid priority", "Enter an integer between -999 and 999.")
                    } else {
                        editorSession.update { it.copy(general = it.general.copy(autoconnectPriority = parsed)) }
                    }
                }
            },
        )
        addSetting(
            label = "Available to all users",
            value = if (draft.general.availableToAllUsers) "Yes" else "No",
            onClick = {
                editorSession.update {
                    it.copy(general = it.general.copy(availableToAllUsers = !it.general.availableToAllUsers))
                }
            },
        )
        addSetting(
            label = "Metered",
            value = draft.general.metered.label,
            onClick = {
                openOptionPicker(
                    title = "Metered Connection",
                    subtitle = "Hint to NetworkManager whether bandwidth is metered",
                    options = MeteredOption.entries.map { it.label to it },
                    current = draft.general.metered,
                ) { picked ->
                    editorSession.update { it.copy(general = it.general.copy(metered = picked)) }
                }
            },
        )

        // ---- Type-specific Link & Security ----
        when (draft.connectionType) {
            ConnectionType.WIFI -> addWifiSection(draft.wifi ?: WifiConfig(), ::addSetting)
            ConnectionType.ETHERNET -> addEthernetSection(draft.ethernet ?: EthernetConfig(), ::addSetting)
            ConnectionType.VLAN -> addVlanSection(draft.vlan ?: VlanConfig(), devices, ::addSetting)
            ConnectionType.BRIDGE -> addBridgeSection(draft.bridge ?: BridgeConfig(), devices, ::addSetting)
            ConnectionType.BOND -> addBondSection(draft.bond ?: BondConfig(), devices, ::addSetting)
            ConnectionType.WIREGUARD -> addWireGuardSection(draft.wireGuard ?: WireGuardConfig(), ::addSetting)
            ConnectionType.DSL -> addDslSection(draft.dsl ?: DslConfig(), devices, ::addSetting)
            else -> {}
        }

        // ---- IPv4 & IPv6 Sub-screens ----
        addSetting(
            label = "IPv4 Configuration...",
            value = draft.ipv4.summaryLabel(),
            sectionHeader = "IP Configuration",
            onClick = {
                ConnectionIpConfigScreen.open(navigationNodeTraverser, IpFamily.IPV4)
            },
        )
        addSetting(
            label = "IPv6 Configuration...",
            value = draft.ipv6.summaryLabel(),
            onClick = {
                ConnectionIpConfigScreen.open(navigationNodeTraverser, IpFamily.IPV6)
            },
        )
    }

    private fun addWifiSection(
        wifi: WifiConfig,
        addSetting: (String, String?, String?, () -> Unit) -> Unit,
    ) {
        addSetting("SSID", wifi.ssid.ifBlank { "(not set)" }, "Wi-Fi") {
            promptText("Wi-Fi SSID", wifi.ssid) { entered ->
                val err = IpValidators.validateSsid(entered).errorOrNull
                if (err != null) postError("Invalid SSID", err)
                else editorSession.update { it.copy(wifi = (it.wifi ?: WifiConfig()).copy(ssid = entered)) }
            }
        }
        addSetting("Mode", wifi.mode.label, null) {
            openOptionPicker("Wi-Fi Mode", "Select 802.11 operating mode", WifiMode.entries.map { it.label to it }, wifi.mode) { picked ->
                editorSession.update { it.copy(wifi = (it.wifi ?: WifiConfig()).copy(mode = picked)) }
            }
        }
        addSetting("Security", wifi.security.label, null) {
            openOptionPicker("Wi-Fi Security", "Select wireless security method", WifiSecurityType.entries.map { it.label to it }, wifi.security) { picked ->
                editorSession.update { it.copy(wifi = (it.wifi ?: WifiConfig()).copy(security = picked)) }
            }
        }
        when (wifi.security) {
            WifiSecurityType.WPA_PSK, WifiSecurityType.SAE -> {
                val mask = if (wifi.password.isEmpty()) "(not set)" else "••••••••"
                addSetting("Password", mask, null) {
                    promptText("Wi-Fi password (${wifi.security.label})", wifi.password) { entered ->
                        val err = IpValidators.validateWifiPassword(wifi.security, entered).errorOrNull
                        if (err != null) postError("Invalid password", err)
                        else editorSession.update { it.copy(wifi = (it.wifi ?: WifiConfig()).copy(password = entered)) }
                    }
                }
            }
            WifiSecurityType.WEP -> {
                addSetting("WEP Key", if (wifi.wepKey.isEmpty()) "(not set)" else "••••••••", null) {
                    promptText("WEP Key (5/13 chars or 10/26 hex)", wifi.wepKey) { entered ->
                        val err = IpValidators.validateWifiPassword(WifiSecurityType.WEP, entered).errorOrNull
                        if (err != null) postError("Invalid WEP key", err)
                        else editorSession.update { it.copy(wifi = (it.wifi ?: WifiConfig()).copy(wepKey = entered)) }
                    }
                }
            }
            WifiSecurityType.WPA_EAP -> {
                addSetting("EAP Identity", wifi.eapIdentity.ifBlank { "(not set)" }, null) {
                    promptText("802.1X Identity", wifi.eapIdentity) { entered ->
                        editorSession.update { it.copy(wifi = (it.wifi ?: WifiConfig()).copy(eapIdentity = entered.trim())) }
                    }
                }
                addSetting("EAP Method", wifi.eapMethod.uppercase(), null) {
                    openOptionPicker(
                        "EAP Method",
                        "802.1X authentication method",
                        listOf("PEAP" to "peap", "TTLS" to "ttls", "TLS" to "tls", "PWD" to "pwd"),
                        wifi.eapMethod,
                    ) { picked ->
                        editorSession.update { it.copy(wifi = (it.wifi ?: WifiConfig()).copy(eapMethod = picked)) }
                    }
                }
                addSetting("EAP Password", if (wifi.eapPassword.isEmpty()) "(not set)" else "••••••••", null) {
                    promptText("802.1X Password", wifi.eapPassword) { entered ->
                        editorSession.update { it.copy(wifi = (it.wifi ?: WifiConfig()).copy(eapPassword = entered)) }
                    }
                }
            }
            WifiSecurityType.NONE -> {}
        }
        addSetting("Band", wifi.band.label, null) {
            openOptionPicker("Wi-Fi Band", "Frequency band preference", WifiBand.entries.map { it.label to it }, wifi.band) { picked ->
                editorSession.update { it.copy(wifi = (it.wifi ?: WifiConfig()).copy(band = picked)) }
            }
        }
        addSetting("Channel", wifi.channel?.toString() ?: "Auto", null) {
            promptText("Wi-Fi Channel (blank = Auto)", wifi.channel?.toString().orEmpty()) { entered ->
                val t = entered.trim()
                if (t.isEmpty()) {
                    editorSession.update { it.copy(wifi = (it.wifi ?: WifiConfig()).copy(channel = null)) }
                } else {
                    val ch = t.toIntOrNull()
                    if (ch == null || ch !in 1..196) postError("Invalid channel", "Enter 1..196 or leave blank.")
                    else editorSession.update { it.copy(wifi = (it.wifi ?: WifiConfig()).copy(channel = ch)) }
                }
            }
        }
        addSetting("BSSID", wifi.bssid ?: "Any", null) {
            promptText("AP BSSID (AA:BB:CC:DD:EE:FF or blank)", wifi.bssid.orEmpty()) { entered ->
                val err = IpValidators.validateMacAddress(entered, allowClonedKeywords = false).errorOrNull
                if (err != null) postError("Invalid BSSID", err)
                else editorSession.update {
                    it.copy(wifi = (it.wifi ?: WifiConfig()).copy(bssid = entered.trim().uppercase().takeIf { s -> s.isNotEmpty() }))
                }
            }
        }
        addSetting("Hidden network", if (wifi.hidden) "Yes" else "No", null) {
            editorSession.update { it.copy(wifi = (it.wifi ?: WifiConfig()).copy(hidden = !(it.wifi?.hidden ?: false))) }
        }
        addSetting("Cloned MAC", wifi.clonedMacAddress ?: "Default", null) {
            promptText("Cloned MAC (AA:BB:.. or random/preserve)", wifi.clonedMacAddress.orEmpty()) { entered ->
                val err = IpValidators.validateMacAddress(entered, allowClonedKeywords = true).errorOrNull
                if (err != null) postError("Invalid Cloned MAC", err)
                else editorSession.update {
                    it.copy(wifi = (it.wifi ?: WifiConfig()).copy(clonedMacAddress = entered.trim().takeIf { s -> s.isNotEmpty() }))
                }
            }
        }
        addSetting("MTU", wifi.mtu?.toString() ?: "Automatic", null) {
            promptText("MTU bytes (68..9000 or blank = Auto)", wifi.mtu?.toString().orEmpty()) { entered ->
                val err = IpValidators.validateMtu(entered).errorOrNull
                if (err != null) postError("Invalid MTU", err)
                else editorSession.update {
                    it.copy(wifi = (it.wifi ?: WifiConfig()).copy(mtu = entered.trim().toIntOrNull()?.takeIf { m -> m > 0 }))
                }
            }
        }
    }

    private fun addEthernetSection(
        eth: EthernetConfig,
        addSetting: (String, String?, String?, () -> Unit) -> Unit,
    ) {
        addSetting("Device MAC", eth.macAddress ?: "Any", "Ethernet") {
            promptText("Device MAC (AA:BB:CC:DD:EE:FF or blank)", eth.macAddress.orEmpty()) { entered ->
                val err = IpValidators.validateMacAddress(entered, allowClonedKeywords = false).errorOrNull
                if (err != null) postError("Invalid MAC", err)
                else editorSession.update {
                    it.copy(ethernet = (it.ethernet ?: EthernetConfig()).copy(macAddress = entered.trim().uppercase().takeIf { s -> s.isNotEmpty() }))
                }
            }
        }
        addSetting("Cloned MAC", eth.clonedMacAddress ?: "Default", null) {
            promptText("Cloned MAC (AA:BB:.. or random/permanent)", eth.clonedMacAddress.orEmpty()) { entered ->
                val err = IpValidators.validateMacAddress(entered, allowClonedKeywords = true).errorOrNull
                if (err != null) postError("Invalid Cloned MAC", err)
                else editorSession.update {
                    it.copy(ethernet = (it.ethernet ?: EthernetConfig()).copy(clonedMacAddress = entered.trim().takeIf { s -> s.isNotEmpty() }))
                }
            }
        }
        addSetting("MTU", eth.mtu?.toString() ?: "Automatic", null) {
            promptText("MTU bytes (68..9000 or blank = Auto)", eth.mtu?.toString().orEmpty()) { entered ->
                val err = IpValidators.validateMtu(entered).errorOrNull
                if (err != null) postError("Invalid MTU", err)
                else editorSession.update {
                    it.copy(ethernet = (it.ethernet ?: EthernetConfig()).copy(mtu = entered.trim().toIntOrNull()?.takeIf { m -> m > 0 }))
                }
            }
        }
        addSetting("Link negotiation", eth.linkNegotiation.label, null) {
            openOptionPicker("Link Negotiation", "Ethernet speed & duplex negotiation", LinkNegotiation.entries.map { it.label to it }, eth.linkNegotiation) { picked ->
                editorSession.update { it.copy(ethernet = (it.ethernet ?: EthernetConfig()).copy(linkNegotiation = picked)) }
            }
        }
        if (eth.linkNegotiation == LinkNegotiation.MANUAL) {
            addSetting("Speed (Mb/s)", eth.speedMbps?.toString() ?: "Auto", null) {
                openOptionPicker(
                    "Ethernet Speed",
                    "Manual link speed (Mb/s)",
                    listOf("10 Mb/s" to 10, "100 Mb/s" to 100, "1000 Mb/s" to 1000, "2500 Mb/s" to 2500),
                    eth.speedMbps ?: 1000,
                ) { speed ->
                    editorSession.update { it.copy(ethernet = (it.ethernet ?: EthernetConfig()).copy(speedMbps = speed)) }
                }
            }
            addSetting("Duplex", eth.duplex.label, null) {
                openOptionPicker("Duplex", "Manual duplex mode", EthernetDuplex.entries.map { it.label to it }, eth.duplex) { dup ->
                    editorSession.update { it.copy(ethernet = (it.ethernet ?: EthernetConfig()).copy(duplex = dup)) }
                }
            }
        }
        addSetting("Wake-on-LAN", eth.wakeOnLan.label, null) {
            openOptionPicker("Wake-on-LAN", "Select Wake-on-LAN behavior", WakeOnLanOption.entries.map { it.label to it }, eth.wakeOnLan) { picked ->
                editorSession.update { it.copy(ethernet = (it.ethernet ?: EthernetConfig()).copy(wakeOnLan = picked)) }
            }
        }
    }

    private fun addVlanSection(
        vlan: VlanConfig,
        devices: List<NetworkDeviceSummary>,
        addSetting: (String, String?, String?, () -> Unit) -> Unit,
    ) {
        addSetting("Parent interface", vlan.parent.ifBlank { "(not set)" }, "VLAN") {
            openInterfacePicker("VLAN Parent", devices, vlan.parent) { iface ->
                editorSession.update { it.copy(vlan = (it.vlan ?: VlanConfig()).copy(parent = iface.orEmpty())) }
            }
        }
        addSetting("VLAN ID", vlan.id.toString(), null) {
            promptText("VLAN ID (0..4094)", vlan.id.toString()) { entered ->
                val err = IpValidators.validateVlanId(entered).errorOrNull
                if (err != null) postError("Invalid VLAN ID", err)
                else editorSession.update { it.copy(vlan = (it.vlan ?: VlanConfig()).copy(id = entered.trim().toInt())) }
            }
        }
        addSetting("VLAN Flags", vlan.flags.toString(), null) {
            promptText("VLAN Flags (default 1 = reorder headers)", vlan.flags.toString()) { entered ->
                val v = entered.trim().toIntOrNull()
                if (v == null || v < 0) postError("Invalid flags", "Enter a non-negative integer.")
                else editorSession.update { it.copy(vlan = (it.vlan ?: VlanConfig()).copy(flags = v)) }
            }
        }
    }

    private fun addBridgeSection(
        bridge: BridgeConfig,
        devices: List<NetworkDeviceSummary>,
        addSetting: (String, String?, String?, () -> Unit) -> Unit,
    ) {
        addSetting("Bridge slaves", if (bridge.slaves.isEmpty()) "None" else bridge.slaves.joinToString(", "), "Bridge") {
            openSlaveInterfacesPane("Bridge Slaves", bridge.slaves, devices) { updated ->
                editorSession.update { it.copy(bridge = (it.bridge ?: BridgeConfig()).copy(slaves = updated)) }
            }
        }
        addSetting("Enable STP", if (bridge.stp) "Yes" else "No", null) {
            editorSession.update { it.copy(bridge = (it.bridge ?: BridgeConfig()).copy(stp = !(it.bridge?.stp ?: true))) }
        }
        addSetting("STP Priority", bridge.priority.toString(), null) {
            promptInt("STP Priority (0..65535)", bridge.priority, 0..65535) { v ->
                editorSession.update { it.copy(bridge = (it.bridge ?: BridgeConfig()).copy(priority = v)) }
            }
        }
        addSetting("Forward delay (s)", bridge.forwardDelay.toString(), null) {
            promptInt("Forward delay seconds (2..30)", bridge.forwardDelay, 2..30) { v ->
                editorSession.update { it.copy(bridge = (it.bridge ?: BridgeConfig()).copy(forwardDelay = v)) }
            }
        }
        addSetting("Hello time (s)", bridge.helloTime.toString(), null) {
            promptInt("Hello time seconds (1..10)", bridge.helloTime, 1..10) { v ->
                editorSession.update { it.copy(bridge = (it.bridge ?: BridgeConfig()).copy(helloTime = v)) }
            }
        }
        addSetting("Max age (s)", bridge.maxAge.toString(), null) {
            promptInt("Max age seconds (6..40)", bridge.maxAge, 6..40) { v ->
                editorSession.update { it.copy(bridge = (it.bridge ?: BridgeConfig()).copy(maxAge = v)) }
            }
        }
        addSetting("Aging time (s)", bridge.agingTime.toString(), null) {
            promptInt("Aging time seconds (0..1000000)", bridge.agingTime, 0..1_000_000) { v ->
                editorSession.update { it.copy(bridge = (it.bridge ?: BridgeConfig()).copy(agingTime = v)) }
            }
        }
    }

    private fun addBondSection(
        bond: BondConfig,
        devices: List<NetworkDeviceSummary>,
        addSetting: (String, String?, String?, () -> Unit) -> Unit,
    ) {
        addSetting("Bond mode", bond.mode.label, "Bond") {
            openOptionPicker("Bond Mode", "Select bonding mode", BondMode.entries.map { it.label to it }, bond.mode) { picked ->
                editorSession.update { it.copy(bond = (it.bond ?: BondConfig()).copy(mode = picked)) }
            }
        }
        addSetting("Bond slaves", if (bond.slaves.isEmpty()) "None" else bond.slaves.joinToString(", "), null) {
            openSlaveInterfacesPane("Bond Slaves", bond.slaves, devices) { updated ->
                editorSession.update { it.copy(bond = (it.bond ?: BondConfig()).copy(slaves = updated)) }
            }
        }
        addSetting("MII monitor (ms)", bond.miimon.toString(), null) {
            promptInt("MII monitoring interval (ms)", bond.miimon, 0..60_000) { v ->
                editorSession.update { it.copy(bond = (it.bond ?: BondConfig()).copy(miimon = v)) }
            }
        }
        addSetting("Up delay (ms)", bond.updelay.toString(), null) {
            promptInt("Up delay (ms)", bond.updelay, 0..60_000) { v ->
                editorSession.update { it.copy(bond = (it.bond ?: BondConfig()).copy(updelay = v)) }
            }
        }
        addSetting("Down delay (ms)", bond.downdelay.toString(), null) {
            promptInt("Down delay (ms)", bond.downdelay, 0..60_000) { v ->
                editorSession.update { it.copy(bond = (it.bond ?: BondConfig()).copy(downdelay = v)) }
            }
        }
    }

    private fun addWireGuardSection(
        wg: WireGuardConfig,
        addSetting: (String, String?, String?, () -> Unit) -> Unit,
    ) {
        addSetting("Private key", if (wg.privateKey.isBlank()) "(not set)" else "${wg.privateKey.take(10)}...", "WireGuard") {
            promptText("WireGuard Private Key (44-char Base64)", wg.privateKey) { entered ->
                val err = IpValidators.validateWireGuardKey(entered).errorOrNull
                if (err != null) postError("Invalid WireGuard key", err)
                else editorSession.update { it.copy(wireGuard = (it.wireGuard ?: WireGuardConfig()).copy(privateKey = entered.trim())) }
            }
        }
        addSetting("Listen port", wg.listenPort?.toString() ?: "Auto", null) {
            promptText("UDP Listen port (1..65535 or blank)", wg.listenPort?.toString().orEmpty()) { entered ->
                val err = IpValidators.validatePort(entered).errorOrNull
                if (err != null) postError("Invalid port", err)
                else editorSession.update {
                    it.copy(wireGuard = (it.wireGuard ?: WireGuardConfig()).copy(listenPort = entered.trim().toIntOrNull()))
                }
            }
        }
        addSetting("MTU", wg.mtu?.toString() ?: "Automatic", null) {
            promptText("MTU bytes (68..9000 or blank)", wg.mtu?.toString().orEmpty()) { entered ->
                val err = IpValidators.validateMtu(entered).errorOrNull
                if (err != null) postError("Invalid MTU", err)
                else editorSession.update {
                    it.copy(wireGuard = (it.wireGuard ?: WireGuardConfig()).copy(mtu = entered.trim().toIntOrNull()?.takeIf { m -> m > 0 }))
                }
            }
        }
        addSetting("Peers", "${wg.peers.size} configured", null) {
            openWireGuardPeersPane(wg)
        }
    }

    private fun addDslSection(
        dsl: DslConfig,
        devices: List<NetworkDeviceSummary>,
        addSetting: (String, String?, String?, () -> Unit) -> Unit,
    ) {
        addSetting("Username", dsl.username.ifBlank { "(not set)" }, "DSL / PPPoE") {
            promptText("PPPoE Username", dsl.username) { entered ->
                editorSession.update { it.copy(dsl = (it.dsl ?: DslConfig()).copy(username = entered.trim())) }
            }
        }
        addSetting("Password", if (dsl.password.isEmpty()) "(not set)" else "••••••••", null) {
            promptText("PPPoE Password", dsl.password) { entered ->
                editorSession.update { it.copy(dsl = (it.dsl ?: DslConfig()).copy(password = entered)) }
            }
        }
        addSetting("Service", dsl.service ?: "(any)", null) {
            promptText("PPPoE Service name (optional)", dsl.service.orEmpty()) { entered ->
                editorSession.update { it.copy(dsl = (it.dsl ?: DslConfig()).copy(service = entered.trim().takeIf { s -> s.isNotEmpty() })) }
            }
        }
        addSetting("Parent interface", dsl.parent ?: "Any", null) {
            openInterfacePicker("PPPoE Parent", devices, dsl.parent) { iface ->
                editorSession.update { it.copy(dsl = (it.dsl ?: DslConfig()).copy(parent = iface)) }
            }
        }
    }

    private fun openDevicePicker(devices: List<NetworkDeviceSummary>, current: String?) {
        openInterfacePicker("Select Device", devices, current) { iface ->
            editorSession.update { it.copy(general = it.general.copy(interfaceName = iface)) }
        }
    }

    private fun openInterfacePicker(
        title: String,
        devices: List<NetworkDeviceSummary>,
        current: String?,
        onPicked: (String?) -> Unit,
    ) {
        modalMenuService.showSidePaneOverlay(darkenBackground = true) {
            SidePanelMenu.SmoothScrollSidePanelMenu(
                title = title,
                tag = "$TAG:DevicePicker",
                onGoBack = { modalMenuService.closeSidePaneOverlay(true) },
                text = { InfoLabel("Current: ${current ?: "Any"}") },
                buttons = buildList {
                    add(
                        TextMenuItem(
                            title = if (current == null) "★ Any device" else "Any device",
                            onClicked = {
                                modalMenuService.closeSidePaneOverlay(true)
                                onPicked(null)
                            },
                        )
                    )
                    devices.forEach { dev ->
                        val active = if (dev.isActive) " *" else ""
                        val star = if (dev.interfaceName == current) "★ " else ""
                        add(
                            TextMenuItem(
                                title = "$star${dev.interfaceName} (${dev.deviceType})$active",
                                onClicked = {
                                    modalMenuService.closeSidePaneOverlay(true)
                                    onPicked(dev.interfaceName)
                                },
                            )
                        )
                    }
                    add(
                        TextMenuItem(
                            title = "Enter manually...",
                            onClicked = {
                                modalMenuService.closeSidePaneOverlay(true)
                                promptText("Interface name (e.g. eth0, wlan0)", current.orEmpty()) { entered ->
                                    onPicked(entered.trim().takeIf { it.isNotEmpty() })
                                }
                            },
                        )
                    )
                },
            )
        }
    }

    private fun openSlaveInterfacesPane(
        title: String,
        slaves: List<String>,
        devices: List<NetworkDeviceSummary>,
        onUpdated: (List<String>) -> Unit,
    ) {
        modalMenuService.showSidePaneOverlay(darkenBackground = true) {
            SidePanelMenu.SmoothScrollSidePanelMenu(
                title = title,
                tag = "$TAG:Slaves",
                onGoBack = { modalMenuService.closeSidePaneOverlay(true) },
                text = { InfoLabel("${slaves.size} slave interface(s)") },
                buttons = buildList {
                    add(
                        TextMenuItem("Add Slave Interface...") {
                            modalMenuService.closeSidePaneOverlay(true)
                            openInterfacePicker("Add Slave", devices, null) { picked ->
                                if (picked != null && picked !in slaves) {
                                    onUpdated(slaves + picked)
                                }
                            }
                        }
                    )
                    slaves.forEach { iface ->
                        add(
                            TextMenuItem("Remove $iface") {
                                modalMenuService.closeSidePaneOverlay(true)
                                onUpdated(slaves.filterNot { it == iface })
                            }
                        )
                    }
                },
            )
        }
    }

    private fun openWireGuardPeersPane(wg: WireGuardConfig) {
        modalMenuService.showSidePaneOverlay(darkenBackground = true) {
            SidePanelMenu.SmoothScrollSidePanelMenu(
                title = "WireGuard Peers",
                tag = "$TAG:WgPeers",
                onGoBack = { modalMenuService.closeSidePaneOverlay(true) },
                text = { InfoLabel("${wg.peers.size} peer(s) configured") },
                buttons = buildList {
                    add(
                        TextMenuItem("Add Peer...") {
                            modalMenuService.closeSidePaneOverlay(true)
                            promptText("Peer Public Key (44-char Base64)", "") { pub ->
                                val err = IpValidators.validateWireGuardKey(pub).errorOrNull
                                if (err != null) {
                                    postError("Invalid public key", err)
                                    return@promptText
                                }
                                val newPeer = WireGuardPeer(publicKey = pub.trim(), allowedIps = listOf("0.0.0.0/0"))
                                editorSession.update { cur ->
                                    val c = cur.wireGuard ?: WireGuardConfig()
                                    cur.copy(wireGuard = c.copy(peers = c.peers + newPeer))
                                }
                                val nextWg = editorSession.draft.value?.wireGuard ?: return@promptText
                                openSinglePeerPane(nextWg.peers.lastIndex, newPeer)
                            }
                        }
                    )
                    wg.peers.forEachIndexed { idx, peer ->
                        add(
                            TextMenuItem("${idx + 1}. ${peer.summaryLabel()}") {
                                openSinglePeerPane(idx, peer)
                            }
                        )
                    }
                },
            )
        }
    }

    private fun openSinglePeerPane(index: Int, peer: WireGuardPeer) {
        modalMenuService.showSidePaneOverlay(darkenBackground = true) {
            SidePanelMenu.SmoothScrollSidePanelMenu(
                title = "WireGuard Peer #${index + 1}",
                tag = "$TAG:WgPeer",
                onGoBack = { modalMenuService.closeSidePaneOverlay(true) },
                text = {
                    InfoLabel("Key: ${peer.publicKey.take(18)}...")
                    InfoLabel("Endpoint: ${peer.endpoint ?: "(none)"}")
                    InfoLabel("Allowed IPs: ${peer.allowedIps.joinToString(", ").ifBlank { "(none)" }}")
                    InfoLabel("Keepalive: ${peer.persistentKeepalive?.let { "${it}s" } ?: "Off"}")
                },
                buttons = listOf(
                    TextMenuItem("Edit Endpoint") {
                        modalMenuService.closeSidePaneOverlay(true)
                        promptText("Endpoint (host:port)", peer.endpoint.orEmpty()) { entered ->
                            updatePeer(index) { it.copy(endpoint = entered.trim().takeIf { s -> s.isNotEmpty() }) }
                        }
                    },
                    TextMenuItem("Edit Allowed IPs") {
                        modalMenuService.closeSidePaneOverlay(true)
                        promptText("Allowed IPs (comma-separated CIDRs)", peer.allowedIps.joinToString(", ")) { entered ->
                            val list = entered.split(',').map { it.trim() }.filter { it.isNotEmpty() }
                            updatePeer(index) { it.copy(allowedIps = list) }
                        }
                    },
                    TextMenuItem("Edit Preshared Key") {
                        modalMenuService.closeSidePaneOverlay(true)
                        promptText("Preshared Key (Base64 or blank)", peer.presharedKey.orEmpty()) { entered ->
                            val t = entered.trim()
                            if (t.isNotEmpty()) {
                                val err = IpValidators.validateWireGuardKey(t).errorOrNull
                                if (err != null) {
                                    postError("Invalid preshared key", err)
                                    return@promptText
                                }
                            }
                            updatePeer(index) { it.copy(presharedKey = t.takeIf { s -> s.isNotEmpty() }) }
                        }
                    },
                    TextMenuItem("Edit Persistent Keepalive") {
                        modalMenuService.closeSidePaneOverlay(true)
                        promptText("Keepalive seconds (0 = off)", peer.persistentKeepalive?.toString().orEmpty()) { entered ->
                            val v = entered.trim().toIntOrNull()
                            updatePeer(index) { it.copy(persistentKeepalive = v?.takeIf { n -> n > 0 }) }
                        }
                    },
                    TextMenuItem("Remove Peer") {
                        modalMenuService.closeSidePaneOverlay(true)
                        editorSession.update { cur ->
                            val c = cur.wireGuard ?: return@update cur
                            cur.copy(wireGuard = c.copy(peers = c.peers.filterIndexed { i, _ -> i != index }))
                        }
                    },
                ),
            )
        }
    }

    private fun updatePeer(index: Int, transform: (WireGuardPeer) -> WireGuardPeer) {
        editorSession.update { cur ->
            val c = cur.wireGuard ?: return@update cur
            cur.copy(
                wireGuard = c.copy(
                    peers = c.peers.mapIndexed { i, p -> if (i == index) transform(p) else p }
                )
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

    private fun promptInt(prompt: String, current: Int, range: IntRange, onEntered: (Int) -> Unit) {
        promptText(prompt, current.toString()) { entered ->
            val v = entered.trim().toIntOrNull()
            if (v == null || v !in range) {
                postError("Invalid number", "Enter an integer in ${range.first}..${range.last}.")
            } else {
                onEntered(v)
            }
        }
    }

    private fun saveDraft(draft: ConnectionProfile, reapply: Boolean, scope: CoroutineScope) {
        val validationError = IpValidators.validateProfileForSave(draft)
        if (validationError != null) {
            postError("Cannot save ${draft.general.id}", validationError)
            return
        }
        scope.launch {
            val result = if (draft.isNew) {
                repository.addProfile(draft)
            } else {
                repository.updateProfile(draft, reapplyToActiveDevice = reapply)
            }
            result.fold(
                onSuccess = { saved ->
                    editorSession.clear()
                    notificationHub.postNotificationBackground(
                        Notification(
                            topText = saved.general.id,
                            contentText = when {
                                draft.isNew -> "Connection created"
                                reapply -> "Saved and reapplied"
                                else -> "Connection saved"
                            },
                        )
                    )
                    navigationNodeTraverser.goBack()
                },
                onFailure = { err ->
                    logger.e(TAG, "Failed to save ${draft.general.id}", err)
                    postError("Save failed", err.message ?: "NetworkManager error")
                },
            )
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
