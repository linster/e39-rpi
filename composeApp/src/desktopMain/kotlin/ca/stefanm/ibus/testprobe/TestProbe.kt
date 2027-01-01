package ca.stefanm.ibus.testprobe

import androidx.compose.runtime.snapshots.Snapshot
import ca.stefanm.e39hmi.test.v1.ClearDebugStatusChipsRequest
import ca.stefanm.e39hmi.test.v1.ClearNotificationRequest
import ca.stefanm.e39hmi.test.v1.OpenImageViewerRequest
import ca.stefanm.e39hmi.test.v1.ResetCardputerKeyboardRequest
import ca.stefanm.e39hmi.test.v1.ResetFakeAudioRequest
import ca.stefanm.e39hmi.test.v1.ResetFakeBacklightRequest
import ca.stefanm.e39hmi.test.v1.ResetFakeBatteryRequest
import ca.stefanm.e39hmi.test.v1.ResetFakeClockRequest
import ca.stefanm.e39hmi.test.v1.ResetFakeExpansionPortsRequest
import ca.stefanm.e39hmi.test.v1.ResetFakeExternalDisplayRequest
import ca.stefanm.e39hmi.test.v1.ResetFakePowerRequest
import ca.stefanm.e39hmi.test.v1.ResetFakeRadioPowerRequest
import ca.stefanm.e39hmi.test.v1.ResetFakeUsbModeRequest
import ca.stefanm.e39hmi.test.v1.ResetFakeWeatherRequest
import ca.stefanm.e39hmi.test.v1.SendHardwareKeyRequest
import ca.stefanm.e39hmi.test.v1.SendHardwareKeyResponse
import ca.stefanm.e39hmi.test.v1.SetDebugBottomBarCenterRequest
import ca.stefanm.e39hmi.test.v1.SetDebugStatusChipRequest
import ca.stefanm.e39hmi.test.v1.SetFakeAudioOutputsRequest
import ca.stefanm.e39hmi.test.v1.SetFakeBacklightRequest
import ca.stefanm.e39hmi.test.v1.SetFakeBatteryRequest
import ca.stefanm.e39hmi.test.v1.SetFakeClockRequest
import ca.stefanm.e39hmi.test.v1.SetFakeExpansionPortsRequest
import ca.stefanm.e39hmi.test.v1.SetFakeExternalDisplayRequest
import ca.stefanm.e39hmi.test.v1.SetFakeKeyboardModifiersRequest
import ca.stefanm.e39hmi.test.v1.SetPhysicalKeyboardAttachedRequest
import ca.stefanm.e39hmi.test.v1.SetFakePowerCapabilitiesRequest
import ca.stefanm.e39hmi.test.v1.SetFakeRadioPowerRequest
import ca.stefanm.e39hmi.test.v1.SetFakeUsbModeRequest
import ca.stefanm.e39hmi.test.v1.SetFakeWeatherRequest
import ca.stefanm.e39hmi.test.v1.TriggerIdleBlankRequest
import ca.stefanm.e39hmi.test.v1.TriggerVolumeKeyRequest
import ca.stefanm.e39hmi.test.v1.audioProbeState
import ca.stefanm.e39hmi.test.v1.backlightProbeState
import ca.stefanm.e39hmi.test.v1.batteryProbeState
import ca.stefanm.e39hmi.test.v1.bottomBarChipState
import ca.stefanm.e39hmi.test.v1.clockProbeState
import ca.stefanm.e39hmi.test.v1.externalDisplayProbeState
import ca.stefanm.e39hmi.test.v1.keyboardModifierProbeState
import ca.stefanm.e39hmi.test.v1.powerProbeState
import ca.stefanm.e39hmi.test.v1.radioPowerProbeState
import ca.stefanm.e39hmi.test.v1.sendHardwareKeyResponse
import ca.stefanm.e39hmi.test.v1.usbModeProbeState
import ca.stefanm.e39hmi.test.v1.weatherCitySummary
import ca.stefanm.e39hmi.test.v1.weatherProbeState
import ca.stefanm.ibus.gui.apps.weather.impl.models.CurrentConditions
import ca.stefanm.ibus.gui.apps.weather.impl.models.WeatherAlert
import ca.stefanm.ibus.gui.apps.weather.impl.repo.FakeWeatherRepository
import ca.stefanm.ibus.gui.apps.weather.impl.repo.WeatherRepository
import ca.stefanm.ibus.gui.apps.weather.impl.repo.WeatherScenarioPreset
import ca.stefanm.ibus.gui.networkSetup.editConnection.repo.FakeNetworkConnectionsRepository
import ca.stefanm.ibus.gui.networkSetup.editConnection.repo.NetworkConnectionsRepository
import ca.stefanm.e39hmi.test.v1.ResetFakeNetworkConnectionsRequest
import ca.stefanm.e39hmi.test.v1.ResetSecurityLockRequest
import ca.stefanm.e39hmi.test.v1.SetSecurityLockRequest
import ca.stefanm.e39hmi.test.v1.NavigateToAddressRequest
import ca.stefanm.e39hmi.test.v1.securityLockProbeState
import ca.stefanm.ibus.gui.map.guidance.NavigateToAddress
import ca.stefanm.ibus.gui.security.HmiLockManager
import ca.stefanm.e39hmi.test.v1.networkConnectionSummary
import ca.stefanm.e39hmi.test.v1.networkConnectionsProbeState
import ca.stefanm.ibus.lib.audio.AudioOutput
import ca.stefanm.ibus.lib.audio.AudioOutputKind
import ca.stefanm.ibus.lib.audio.AudioOutputsRepository
import ca.stefanm.ibus.lib.audio.BluetoothAudioRole
import ca.stefanm.ibus.lib.audio.FakeAudioOutputsRepository
import ca.stefanm.ibus.lib.audio.HardwareVolumeController
import ca.stefanm.ibus.lib.audio.VolumeKeyAction
import ca.stefanm.ibus.lib.hardwareDrivers.backlight.BacklightMath
import ca.stefanm.ibus.lib.hardwareDrivers.backlight.BacklightRepository
import ca.stefanm.ibus.lib.hardwareDrivers.backlight.BacklightState
import ca.stefanm.ibus.lib.hardwareDrivers.backlight.BrightnessKeyAction
import ca.stefanm.ibus.lib.hardwareDrivers.backlight.FakeBacklightRepository
import ca.stefanm.ibus.lib.hardwareDrivers.backlight.ScreenTimeoutController
import ca.stefanm.ibus.lib.hardwareDrivers.battery.BatteryChargeState
import ca.stefanm.ibus.lib.hardwareDrivers.battery.BatteryRepository
import ca.stefanm.ibus.lib.hardwareDrivers.battery.BatteryStatus
import ca.stefanm.ibus.lib.hardwareDrivers.battery.FakeBatteryRepository
import ca.stefanm.ibus.lib.hardwareDrivers.ports.ExpansionPortSwitch
import ca.stefanm.ibus.lib.hardwareDrivers.ports.ExpansionPortsRepository
import ca.stefanm.ibus.lib.hardwareDrivers.ports.ExpansionPortsState
import ca.stefanm.ibus.lib.hardwareDrivers.ports.FakeExpansionPortsRepository
import ca.stefanm.ibus.lib.hardwareDrivers.usb.FakeUsbModeRepository
import ca.stefanm.ibus.lib.hardwareDrivers.usb.UsbModeRepository
import ca.stefanm.ibus.lib.hardwareDrivers.usb.UsbModeStatus
import ca.stefanm.ibus.lib.hardwareDrivers.usb.UsbPortMode
import ca.stefanm.ibus.lib.system.ClockSettings
import ca.stefanm.ibus.lib.system.ClockSettingsRepository
import ca.stefanm.ibus.lib.system.ClockStatus
import ca.stefanm.ibus.lib.system.FakeClockSettingsRepository
import ca.stefanm.ibus.lib.system.FakeSystemPowerController
import ca.stefanm.ibus.lib.system.SystemPowerController
import ca.stefanm.ibus.lib.system.radio.FakeRadioPowerRepository
import ca.stefanm.ibus.lib.system.radio.RadioPowerRepository
import ca.stefanm.ibus.lib.system.radio.RadioPowerState
import java.time.Instant
import ca.stefanm.ibus.gui.apps.gallery.ImageViewerScreen
import ca.stefanm.ibus.gui.menu.display.DisplayProfile
import ca.stefanm.ibus.gui.menu.osd.OsdHub
import ca.stefanm.ibus.gui.menu.osd.OsdMessage
import ca.stefanm.ibus.gui.menu.widgets.bottombar.BottomBarController
import ca.stefanm.ibus.gui.menu.widgets.bottombar.chips.BottomBarStatusChipRegistry
import ca.stefanm.ibus.gui.menu.widgets.bottombar.chips.StatusChip
import ca.stefanm.ibus.gui.menu.widgets.bottombar.chips.StatusChipIcon
import ca.stefanm.ibus.gui.menu.widgets.bottombar.chips.StatusChipLayoutPolicy
import ca.stefanm.ibus.gui.menu.widgets.bottombar.chips.StatusChipTone
import ca.stefanm.ibus.lib.hardwareDrivers.display.DisplayOutputPolicy
import ca.stefanm.ibus.lib.hardwareDrivers.display.DisplayOutputTarget
import ca.stefanm.ibus.lib.hardwareDrivers.display.ExternalDisplayRepository
import ca.stefanm.ibus.lib.hardwareDrivers.display.FakeExternalDisplayRepository
import ca.stefanm.ibus.lib.hardwareDrivers.keyboard.CardputerKeyboardSettingsRepository
import ca.stefanm.ibus.lib.hardwareDrivers.keyboard.HardwareKeyEvent
import ca.stefanm.ibus.lib.hardwareDrivers.keyboard.HardwareKeyboardRepository
import ca.stefanm.ibus.lib.hardwareDrivers.keyboard.KeyboardModifierState
import kotlinx.coroutines.flow.flowOf
import java.io.File
import ca.stefanm.e39hmi.test.v1.ReopenHmiWindowRequest
import ca.stefanm.e39hmi.test.v1.OpenDebugWindowRequest
import ca.stefanm.e39hmi.test.v1.OpenDebugWindowResponse
import ca.stefanm.e39hmi.test.v1.openDebugWindowResponse
import ca.stefanm.e39hmi.test.v1.CloseDebugWindowRequest
import ca.stefanm.e39hmi.test.v1.CloseDebugWindowResponse
import ca.stefanm.e39hmi.test.v1.closeDebugWindowResponse
import ca.stefanm.e39hmi.test.v1.CrashHmiRequest
import ca.stefanm.e39hmi.test.v1.CrashHmiResponse
import ca.stefanm.e39hmi.test.v1.crashHmiResponse
import ca.stefanm.ibus.gui.crash.HmiCrashHandler
import ca.stefanm.e39hmi.test.v1.ClickTextRequest
import ca.stefanm.e39hmi.test.v1.ClickTextResponse
import ca.stefanm.e39hmi.test.v1.clickTextResponse
import ca.stefanm.e39hmi.test.v1.ListScreensRequest
import ca.stefanm.e39hmi.test.v1.ListScreensResponse
import ca.stefanm.e39hmi.test.v1.backStackEntry
import ca.stefanm.e39hmi.test.v1.listScreensResponse
import ca.stefanm.e39hmi.test.v1.CloseOverlaysRequest
import ca.stefanm.e39hmi.test.v1.DeliverFakeMailRequest
import ca.stefanm.e39hmi.test.v1.DeliverFakeMailResponse
import ca.stefanm.e39hmi.test.v1.GetStateRequest
import ca.stefanm.e39hmi.test.v1.GetTextsRequest
import ca.stefanm.e39hmi.test.v1.GetTextsResponse
import ca.stefanm.e39hmi.test.v1.ScreenText
import ca.stefanm.e39hmi.test.v1.getTextsResponse
import ca.stefanm.e39hmi.test.v1.screenText
import ca.stefanm.e39hmi.test.v1.HmiState
import ca.stefanm.e39hmi.test.v1.HmiTestProbeGrpcKt
import ca.stefanm.e39hmi.test.v1.KnobTurn
import ca.stefanm.e39hmi.test.v1.NavigateRequest
import ca.stefanm.e39hmi.test.v1.ResetFakeMailRequest
import ca.stefanm.e39hmi.test.v1.ResetFakeMailResponse
import ca.stefanm.e39hmi.test.v1.ResetMailAppRequest
import ca.stefanm.e39hmi.test.v1.ResetContactsAppRequest
import ca.stefanm.e39hmi.test.v1.ResetAccountsRequest
import ca.stefanm.e39hmi.test.v1.ResetAccountsResponse
import ca.stefanm.e39hmi.test.v1.resetAccountsResponse
import ca.stefanm.e39hmi.test.v1.ResetMusicAppRequest
import ca.stefanm.e39hmi.test.v1.ResetMusicAppResponse
import ca.stefanm.e39hmi.test.v1.resetMusicAppResponse
import ca.stefanm.ibus.gui.apps.music.repo.FakeMpdRepository
import ca.stefanm.ibus.gui.apps.music.repo.MpdRepository
import ca.stefanm.ibus.gui.apps.music.repo.MpdSettingsRepository
import ca.stefanm.ibus.gui.menu.display.DisplayMetricsRepository
import ca.stefanm.e39hmi.test.v1.ResetContactsAppResponse
import ca.stefanm.e39hmi.test.v1.resetContactsAppResponse
import ca.stefanm.e39hmi.test.v1.ResetMailAppResponse
import ca.stefanm.e39hmi.test.v1.resetMailAppResponse
import ca.stefanm.e39hmi.test.v1.ScreenshotRequest
import ca.stefanm.e39hmi.test.v1.ScreenshotResponse
import ca.stefanm.e39hmi.test.v1.SendInputRequest
import ca.stefanm.e39hmi.test.v1.SendInputResponse
import ca.stefanm.e39hmi.test.v1.WaitForIdleRequest
import ca.stefanm.e39hmi.test.v1.deliverFakeMailResponse
import ca.stefanm.e39hmi.test.v1.hmiState
import ca.stefanm.e39hmi.test.v1.notification
import ca.stefanm.e39hmi.test.v1.resetFakeMailResponse
import ca.stefanm.e39hmi.test.v1.screenshotResponse
import ca.stefanm.e39hmi.test.v1.sendInputResponse
import ca.stefanm.ibus.car.bordmonitor.input.InputEvent
import ca.stefanm.ibus.car.platform.ConfigurablePlatform
import ca.stefanm.ibus.car.platform.PlatformService
import ca.stefanm.ibus.gui.map.location.LocationRepository
import ca.stefanm.ibus.lib.hardwareDrivers.gps.FakeLocationService
import ca.stefanm.ibus.di.ApplicationModule
import ca.stefanm.ibus.di.AutoDiscoveredNodesRegistry
import ca.stefanm.ibus.di.ApplicationScope
import ca.stefanm.ibus.gui.menu.navigator.NavigationModule
import ca.stefanm.ibus.gui.menu.navigator.NavigationNode
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import ca.stefanm.ibus.gui.menu.navigator.Navigator
import ca.stefanm.ibus.gui.menu.navigator.WindowManager
import ca.stefanm.ibus.gui.debug.windows.DebugLaunchpad
import ca.stefanm.ibus.gui.menu.widgets.themes.designer.ThemeColorMath
import ca.stefanm.ibus.gui.menu.notifications.NotificationHub
import ca.stefanm.ibus.gui.menu.widgets.knobListener.KnobListenerService
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.ModalMenuService
import ca.stefanm.ibus.gui.menu.widgets.themes.ThemeConfigurationStorage
import ca.stefanm.ibus.gui.pim.contacts.repo.ContactsRepository
import ca.stefanm.ibus.gui.pim.accounts.repo.api.AddMailAccountRepo
import ca.stefanm.ibus.gui.pim.calendar.repo.backend.AccountRepository
import ca.stefanm.ibus.gui.pim.calendar.repo.backend.FakeAccountRepository
import ca.stefanm.ibus.gui.pim.contacts.repo.FakeContactsRepository
import ca.stefanm.ibus.gui.pim.contacts.repo.api.ContactEditRepo
import ca.stefanm.ibus.gui.pim.contacts.repo.api.ContactListRepo
import ca.stefanm.ibus.gui.pim.email.repo.FakeMailRepository
import ca.stefanm.ibus.gui.pim.email.repo.MailAddress
import ca.stefanm.ibus.gui.pim.email.repo.MailRepository
import ca.stefanm.ibus.gui.pim.email.repo.MailSettingsRepository
import ca.stefanm.ibus.gui.pim.email.repo.api.MailComposeRepo
import ca.stefanm.ibus.gui.pim.email.repo.api.MessageListRepo
import ca.stefanm.ibus.lib.logging.Logger
import ca.stefanm.e39hmi.test.v1.GetGuidanceRequest
import ca.stefanm.e39hmi.test.v1.GuidanceSessionInfo
import ca.stefanm.e39hmi.test.v1.GuidanceState
import ca.stefanm.e39hmi.test.v1.ResetGuidanceRequest
import ca.stefanm.e39hmi.test.v1.ResetGuidanceResponse
import ca.stefanm.e39hmi.test.v1.SetPositionRequest
import ca.stefanm.e39hmi.test.v1.geoPoint
import ca.stefanm.e39hmi.test.v1.guidanceInstructionInfo
import ca.stefanm.e39hmi.test.v1.guidanceSessionInfo
import ca.stefanm.e39hmi.test.v1.guidanceState
import ca.stefanm.e39hmi.test.v1.resetGuidanceResponse
import ca.stefanm.e39hmi.test.v1.SetFakeGeocodingRequest
import ca.stefanm.e39hmi.test.v1.SetFakeGeocodingResponse
import ca.stefanm.e39hmi.test.v1.setFakeGeocodingResponse
import ca.stefanm.ibus.gui.map.repo.FakeGeocodeRepository
import ca.stefanm.ibus.gui.map.repo.GeocodeRepository
import ca.stefanm.ibus.configuration.ConfigurationStorage
import ca.stefanm.ibus.configuration.E39Config
import ca.stefanm.ibus.gui.map.guidance.GuidanceService
import ca.stefanm.ibus.gui.map.guidance.GuidanceSession
import com.javadocmd.simplelatlng.LatLng
import io.grpc.Server
import io.grpc.Status
import io.grpc.StatusException
import io.grpc.netty.shaded.io.grpc.netty.NettyServerBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.awt.Component
import java.awt.Container
import java.awt.Frame
import java.awt.Point
import java.awt.Rectangle
import java.awt.RenderingHints
import java.awt.Robot
import java.awt.Toolkit
import java.awt.Window
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.net.InetSocketAddress
import java.util.concurrent.atomic.AtomicLong
import javax.imageio.ImageIO
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Provider
import javax.swing.RootPaneContainer
import org.jetbrains.skiko.SkiaLayer
import org.jetbrains.skiko.toBufferedImage

/**
 * The UI test probe (proto/e39hmi_test/v1/probe.proto): a gRPC server on
 * 127.0.0.1 for uitest/'s runner, started by GuiMain when E39_TEST_PROBE
 * names a port. It reads the HMI's state (navigator, notifications,
 * overlays, knob listeners), feeds the input stream like the IBus parser,
 * and screenshots the HMI window. Nothing in the UI knows about it.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@ApplicationScope
class TestProbe @Inject constructor(
    private val navigator: Provider<Navigator>,
    private val navigationNodeTraverser: NavigationNodeTraverser,
    @Named(NavigationModule.ALL_NODES) private val allNodes: Provider<Set<NavigationNode<*>>>,
    private val modalMenuService: Provider<ModalMenuService>,
    private val notificationHub: NotificationHub,
    @Named(ApplicationModule.KNOB_LISTENER_MAIN) private val knobMain: KnobListenerService,
    @Named(ApplicationModule.KNOB_LISTENER_MAIN_AUX) private val knobMainAux: KnobListenerService,
    @Named(ApplicationModule.KNOB_LISTENER_MODAL) private val knobModal: KnobListenerService,
    @Named(ApplicationModule.INPUT_EVENTS_WRITER) private val inputEvents: MutableSharedFlow<InputEvent>,
    private val mailRepository: Provider<MailRepository>,
    private val themeStorage: Provider<ThemeConfigurationStorage>,
    private val mailSettings: Provider<MailSettingsRepository>,
    private val mailCompose: Provider<MailComposeRepo>,
    private val messageLists: Provider<MessageListRepo>,
    private val contactsRepository: Provider<ContactsRepository>,
    private val contactLists: Provider<ContactListRepo>,
    private val contactEdit: Provider<ContactEditRepo>,
    private val accountRepository: Provider<AccountRepository>,
    private val addMailAccount: Provider<AddMailAccountRepo>,
    private val guidanceService: Provider<GuidanceService>,
    private val configurablePlatform: Provider<ConfigurablePlatform>,
    private val locationRepository: Provider<LocationRepository>,
    private val configurationStorage: Provider<ConfigurationStorage>,
    private val windowManager: Provider<WindowManager>,
    private val debugLaunchpad: Provider<DebugLaunchpad>,
    private val crashHandler: Provider<HmiCrashHandler>,
    private val geocodeRepository: Provider<GeocodeRepository>,
    private val navigateToAddress: Provider<NavigateToAddress>,
    private val mpdRepository: Provider<MpdRepository>,
    private val mpdSettingsRepository: Provider<MpdSettingsRepository>,
    private val displayMetricsRepository: DisplayMetricsRepository,
    private val bottomBarController: BottomBarController,
    private val bottomBarStatusChipRegistry: BottomBarStatusChipRegistry,
    private val externalDisplayRepository: ExternalDisplayRepository,
    private val systemPowerController: SystemPowerController,
    private val batteryRepository: BatteryRepository,
    private val hardwareKeyboardRepository: HardwareKeyboardRepository,
    private val cardputerKeyboardSettingsRepository: CardputerKeyboardSettingsRepository,
    private val audioOutputsRepository: AudioOutputsRepository,
    private val hardwareVolumeController: HardwareVolumeController,
    private val backlightRepository: BacklightRepository,
    private val screenTimeoutController: ScreenTimeoutController,
    private val osdHub: OsdHub,
    private val radioPowerRepository: RadioPowerRepository,
    private val clockSettingsRepository: ClockSettingsRepository,
    private val usbModeRepository: UsbModeRepository,
    private val expansionPortsRepository: ExpansionPortsRepository,
    private val weatherRepository: WeatherRepository,
    private val networkConnectionsRepository: NetworkConnectionsRepository,
    private val hmiLockManager: Provider<HmiLockManager>,
    private val logger: Logger,
) {
    /** How [capture] grabs a window's pixels (selected via `E39_TEST_PROBE_CAPTURE`; #86). */
    enum class CaptureMode {
        /**
         * Capture directly from the window's Compose/Skiko [SkiaLayer] via `layer.paint(g)`
         * (`checkContentScale()` + `tryRedrawImmediately()`) and `screenshot()`. Bypasses X11
         * `XGetImage` / GLX DRI3 swapchain staleness on the Pi, skips `toFront()` + `delay(150)`,
         * and falls back to [X11] if no [SkiaLayer] is present.
         */
        SKIA,

        /**
         * Capture from the X11 display via `java.awt.Robot.createScreenCapture` (useful for
         * verifying real Xorg/Xvfb/WM presentation and window clipping).
         */
        X11;

        companion object {
            fun parse(raw: String?): CaptureMode = when (raw?.trim()?.lowercase()) {
                null, "", "skia", "skialayer" -> SKIA
                "x11", "xvfb", "robot" -> X11
                else -> error("$CAPTURE_ENV=$raw isn't valid (expected 'skia' or 'x11')")
            }

            fun fromEnvironment(): CaptureMode = parse(System.getenv(CAPTURE_ENV))
        }
    }

    companion object {
        const val TAG = "TestProbe"
        const val ENV = "E39_TEST_PROBE"
        const val CAPTURE_ENV = "E39_TEST_PROBE_CAPTURE"
        const val HMI_WINDOW_TITLE = "E39 Menu"
        const val DEFAULT_QUIET_MS = 300
        const val DEFAULT_TIMEOUT_MS = 10_000

        /**
         * After the main screen changes, how long idle waits for the new
         * screen to subscribe to the input stream before it stops waiting (a
         * screen that doesn't listen to the knob never subscribes).
         */
        const val NEW_SCREEN_LISTENER_GRACE_MS = 3_000L
        private const val SCREEN_CHANGE_SLACK_MS = 50L

        /** The port from E39_TEST_PROBE, or null (no probe). */
        fun portFromEnvironment(): Int? = System.getenv(ENV)?.trim()?.takeIf { it.isNotEmpty() }?.let {
            it.toIntOrNull()?.takeIf { p -> p in 1..65535 } ?: error("$ENV=$it isn't a port")
        }

        /**
         * Finds the first [SkiaLayer] hosted inside [component] (typically a `ComposeWindow`).
         * Prefers a showing, non-empty layer when multiple exist.
         */
        internal fun findSkiaLayer(component: Component): SkiaLayer? {
            var fallback: SkiaLayer? = null
            fun walk(c: Component): SkiaLayer? {
                if (c is SkiaLayer) {
                    if (c.isShowing && c.width > 0 && c.height > 0) return c
                    if (fallback == null) fallback = c
                }
                if (c is Container) {
                    for (child in c.components) {
                        walk(child)?.let { return it }
                    }
                }
                return null
            }
            return walk(component) ?: fallback
        }

        /**
         * Returns the window's inner content area in AWT screen coordinates (excluding WM frame
         * insets).
         *
         * Prefers Swing's `contentPane` bounds when showing and laid out, falling back to
         * `window.locationOnScreen` + `window.insets` so KWin's asynchronous `_NET_FRAME_EXTENTS`
         * delivery cannot cause mismatched crop/coordinate origins between `state()`,
         * `screenTexts()`, `clickText()`, and `capture()`.
         */
        internal fun contentScreenBounds(window: Window): Rectangle {
            val pane = (window as? RootPaneContainer)?.contentPane
            if (pane != null && pane.isShowing && pane.width > 0 && pane.height > 0) {
                val loc = runCatching { pane.locationOnScreen }.getOrNull()
                if (loc != null) {
                    return Rectangle(loc.x, loc.y, pane.width, pane.height)
                }
            }
            val origin = runCatching { window.locationOnScreen }.getOrElse { Point(0, 0) }
            val insets = window.insets
            return Rectangle(
                origin.x + insets.left,
                origin.y + insets.top,
                (window.width - insets.left - insets.right).coerceAtLeast(0),
                (window.height - insets.top - insets.bottom).coerceAtLeast(0),
            )
        }

        /**
         * Copies a Skia [org.jetbrains.skia.Bitmap] into an independent JVM-heap `TYPE_INT_ARGB`
         * [BufferedImage] of logical size ([targetWidth] × [targetHeight]) and closes [bitmap].
         *
         * Copying out of `bitmap.toBufferedImage()` before closing is required because Skiko's
         * `toBufferedImage()` returns a `DirectDataBuffer` backed by native Skia memory (which is
         * both invalidated on `bitmap.close()` and rejected by `ImageIO`'s PNG writer). Scaling
         * to ([targetWidth] × [targetHeight]) also normalizes HiDPI `contentScale` (e.g. 1.5x/2x
         * on a scaled KDE/KWin desktop) back to AWT logical content pixels matching `ScreenText`
         * coordinates and `Robot.createScreenCapture`.
         */
        internal fun bitmapToOwnedBufferedImage(
            bitmap: org.jetbrains.skia.Bitmap,
            targetWidth: Int,
            targetHeight: Int,
        ): BufferedImage = bitmap.use { bmp ->
            val raw = bmp.toBufferedImage()
            val outW = targetWidth.takeIf { it > 0 } ?: raw.width
            val outH = targetHeight.takeIf { it > 0 } ?: raw.height
            val owned = BufferedImage(outW, outH, BufferedImage.TYPE_INT_ARGB)
            val g = owned.createGraphics()
            try {
                if (raw.width != outW || raw.height != outH) {
                    g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
                    g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
                    g.drawImage(raw, 0, 0, outW, outH, null)
                } else {
                    g.drawImage(raw, 0, 0, null)
                }
            } finally {
                g.dispose()
            }
            owned
        }
    }

    private val captureMode: CaptureMode = CaptureMode.fromEnvironment()

    private val uiChanges = AtomicLong(0)
    private val lastChangeAt = AtomicLong(System.currentTimeMillis())
    private val droppedInputs = AtomicLong(0)
    private var server: Server? = null

    // A screen's knob collector subscribes to the input stream when the
    // screen is composed, which on a slow machine (QEMU) can be seconds after
    // the screen is shown and the UI looks settled; input sent before then
    // goes to the old subscribers only and is lost. See waitForIdle.
    private val lastScreenChangeAt = AtomicLong(0)
    private val lastSubscribedAt = AtomicLong(0)
    private val watchers = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    fun start(port: Int) {
        // Every applied Compose state change: "the UI is still changing".
        Snapshot.registerApplyObserver { _, _ ->
            uiChanges.incrementAndGet()
            lastChangeAt.set(System.currentTimeMillis())
        }
        watchers.launch {
            navigator.get().mainContentScreen.collect { lastScreenChangeAt.set(System.currentTimeMillis()) }
        }
        watchers.launch {
            var previous = 0
            inputEvents.subscriptionCount.collect { count ->
                val now = System.currentTimeMillis()
                if (count > previous) lastSubscribedAt.set(now)
                previous = count
                lastChangeAt.set(now)
            }
        }
        server = NettyServerBuilder.forAddress(InetSocketAddress("127.0.0.1", port))
            .addService(Service())
            .build()
            .start()
        logger.i(TAG, "UI test probe listening on 127.0.0.1:$port (capture=${captureMode.name.lowercase()})")
    }

    fun stop() {
        server?.shutdownNow()
        watchers.cancel()
    }

    private fun state(): HmiState {
        val nav = navigator.get()
        val current = nav.mainContentScreen.value
        val stack = nav.getDebugClient().backStack.toList()
        val modal = modalMenuService.get()
        val n = notificationHub.currentNotification.value
        return hmiState {
            screen = current.node.thisClass.simpleName
            screenClass = current.node.thisClass.name
            screenParameters = current.incomingResult?.let { r ->
                listOfNotNull(r.requestParameters?.let { "parameters=$it" }, r.result?.let { "result=$it" }).joinToString(", ")
            } ?: ""
            backStack.addAll(stack.asReversed().map { it.node.thisClass.simpleName })
            backStackEntries.addAll(stack.asReversed().map { record ->
                backStackEntry {
                    screen = record.node.thisClass.simpleName
                    parameters = record.incomingResult?.requestParameters?.toString() ?: ""
                    result = record.incomingResult?.result?.toString() ?: ""
                }
            })
            notification = notification {
                visible = notificationHub.currentNotificationIsVisible.value
                topText = n?.topText ?: ""
                contentText = n?.contentText ?: ""
                image = n?.image?.name ?: ""
            }
            sidePaneOpen = modal.sidePaneOverlay.value.ui != null
            modalMenuOpen = modal.modalMenuOverlay.value != null
            keyboardOpen = modal.isKeyboardShowing.value
            mainKnobListener = knobMain.listenerEnabled.value
            mainAuxKnobListener = knobMainAux.listenerEnabled.value
            modalKnobListener = knobModal.listenerEnabled.value
            inputSubscribers = inputEvents.subscriptionCount.value
            uiChanges = this@TestProbe.uiChanges.get()
            quietMs = System.currentTimeMillis() - lastChangeAt.get()
            droppedInputs = this@TestProbe.droppedInputs.get()
            val window = hmiWindow()
            hmiWindowOpen = window != null
            window?.let { w ->
                runCatching { w.locationOnScreen }.getOrNull()?.let { p ->
                    windowX = p.x
                    windowY = p.y
                }
                val content = contentScreenBounds(w)
                windowWidth = content.width
                windowHeight = content.height
            }
            displayMetricsRepository.metrics.value.let { m ->
                displayProfile = m.profile.name
                effectiveDensity = m.effectiveDensityScale
                val chipLayout = StatusChipLayoutPolicy.selectVisibleChips(
                    chips = bottomBarStatusChipRegistry.activeChips.value,
                    layoutClass = m.layoutClass,
                    hasCenterContent = bottomBarController.bottomBarViewState.value != BottomBarController.BottomBarViewState.DateTime,
                )
                bottomBarChips.addAll(chipLayout.visibleChips.map { chip ->
                    bottomBarChipState {
                        id = chip.id
                        label = chip.label
                        tone = chip.tone.name
                        priority = chip.priority
                        icon = chip.icon?.name ?: ""
                        description = chip.contentDescription
                    }
                })
            }
            bottomBarShowing = bottomBarController.isShowing.value
            fakeExternalDisplay = externalDisplayRepository is FakeExternalDisplayRepository
            externalDisplayRepository.state.value.let { ext ->
                externalDisplay = externalDisplayProbeState {
                    activeOutput = ext.activeOutput.name
                    hdmiConnected = ext.hdmiConnected
                    widthPx = ext.activeWidthPx
                    heightPx = ext.activeHeightPx
                    policy = ext.policy.name
                    canSwitch = ext.canSwitch
                }
            }
            machineType = configurationStorage.get().config[E39Config.CarPlatformConfigSpec._machineType].name
            fakePower = systemPowerController is FakeSystemPowerController
            lastPowerAction = systemPowerController.lastAction.value?.wireCommand ?: ""
            power = powerProbeState {
                val caps = systemPowerController.capabilities.value
                canPowerControl = caps.canPowerControl
                canRestartHmi = caps.canRestartHmi
                actionHistory.addAll(systemPowerController.actionHistory.value.map { it.action.wireCommand })
            }
            fakeBattery = batteryRepository is FakeBatteryRepository
            battery = batteryProbeState {
                val bat = batteryRepository.status.value
                present = bat != null
                if (bat != null) {
                    capacityPercent = bat.capacityPercent
                    chargeState = bat.chargeState.name
                    voltageMv = bat.voltageVolts?.let { kotlin.math.round(it * 1000.0).toInt() } ?: 0
                    currentMa = bat.currentMa ?: 0
                    tempDecic = bat.tempCelsius?.let { kotlin.math.round(it * 10.0).toInt() } ?: 0
                    chargeNowMah = bat.chargeNowMah ?: 0
                    chargeFullMah = bat.chargeFullMah ?: 0
                    cycleCount = bat.cycleCount ?: 0
                    health = bat.health ?: ""
                    technology = bat.technology ?: ""
                    deviceName = bat.deviceName ?: ""
                }
            }
            hardwareKeyboardRepository.modifierState.value.let { mods ->
                keyboardModifiers = keyboardModifierProbeState {
                    fnActive = mods.fnActive
                    symActive = mods.symActive
                    capsLock = mods.capsLock
                    shiftActive = mods.shiftActive
                }
            }
            physicalKeyboardConnected = hardwareKeyboardRepository.isPhysicalKeyboardConnected.value
            fakeAudio = audioOutputsRepository is FakeAudioOutputsRepository
            audio = audioProbeState {
                val defaultOutput = audioOutputsRepository.defaultOutput.value
                defaultOutputName = defaultOutput?.description ?: ""
                defaultOutputKind = defaultOutput?.kind?.name ?: ""
                volumePercent = defaultOutput?.volumePercent ?: 0
                muted = defaultOutput?.muted ?: false
                canChange = audioOutputsRepository.canChange()
                btRole = BluetoothAudioRole.fromConfig(
                    configurationStorage.get().config[E39Config.AudioConfig.bluetoothRole]
                ).configValue
                osdVisible = osdHub.isOsdVisible.value && osdHub.currentOsd.value is OsdMessage.Volume
                outputCount = audioOutputsRepository.outputs.value.size
            }
            fakeBacklight = backlightRepository is FakeBacklightRepository
            backlight = backlightProbeState {
                val backlightState = backlightRepository.state.value
                present = backlightState != null
                if (backlightState != null) {
                    percent = backlightState.percent
                    rawBrightness = backlightState.rawBrightness
                    maxBrightness = backlightState.maxBrightness
                    screenOn = backlightState.screenOn
                    dimmed = backlightState.dimmed
                    timeoutSeconds = backlightState.timeoutSeconds
                    deviceName = backlightState.deviceName ?: ""
                }
                inhibited = screenTimeoutController.isInhibited
                osdVisible = osdHub.isOsdVisible.value && osdHub.currentOsd.value is OsdMessage.Brightness
                wakeConsumedCount = screenTimeoutController.wakeConsumedCount.value
            }
            fakeRadioPower = radioPowerRepository is FakeRadioPowerRepository
            radioPower = radioPowerProbeState {
                val radioState = radioPowerRepository.state.value
                wifiAvailable = radioState.wifiAvailable
                wifiEnabled = radioState.wifiEnabled
                btAvailable = radioState.bluetoothAvailable
                btEnabled = radioState.bluetoothEnabled
                airplaneMode = radioState.isAirplaneMode
                canControlWifi = radioState.canControlWifi
                canControlBt = radioState.canControlBluetooth
            }
            fakeClock = clockSettingsRepository is FakeClockSettingsRepository
            clock = clockProbeState {
                val clockStatus = clockSettingsRepository.status.value
                ntpEnabled = clockStatus?.internetTime ?: false
                ntpSynchronized = clockStatus?.synchronized ?: false
                rtcPresent = clockStatus?.rtcPresent ?: false
                rtcName = clockStatus?.rtcName ?: ""
                rtcSynced = clockStatus?.isRtcSynced() ?: false
                canChange = clockSettingsRepository.canChange()
                val manualTime = (clockSettingsRepository as? FakeClockSettingsRepository)?.lastManualTime?.value
                lastManualTime = manualTime?.format(ClockSettings.SET_TIME_FORMAT) ?: ""
            }
            fakeUsbMode = usbModeRepository is FakeUsbModeRepository
            usbMode = usbModeProbeState {
                val usbStatus = usbModeRepository.status.value
                mode = usbStatus.mode.name
                usb0Ip = usbStatus.usb0Ip ?: ""
                vbus5VEnabled = usbStatus.vbus5vEnabled
                simulated = usbStatus.simulated
                canChange = usbModeRepository.canChange()
            }
            fakeExpansionPorts = expansionPortsRepository is FakeExpansionPortsRepository
            expansionPortsRepository.state.value.let { ports ->
                ports.available.forEach { portSwitch ->
                    expansionPorts[portSwitch.sysfsName] = ports.isEnabled(portSwitch)
                }
            }
            fakeWeather = weatherRepository is FakeWeatherRepository
            weather = weatherProbeState {
                val reps = weatherRepository.reports.value
                reportCount = reps.size
                lastSyncError = weatherRepository.lastSyncError.value ?: ""
                lastCacheHit = weatherRepository.lastCacheHit.value
                cities.addAll(
                    reps.values.sortedBy { it.city.siteId }.map { rep ->
                        weatherCitySummary {
                            siteId = rep.city.siteId
                            name = rep.city.name
                            temperatureC = rep.current?.temperatureC ?: Double.NaN
                            iconCode = rep.current?.iconCode ?: -1
                            conditionText = rep.current?.conditionText ?: ""
                            alertCount = rep.alerts.size
                            fromCache = rep.fromCache
                            dailyCount = rep.dailyForecasts.size
                        }
                    }
                )
            }
            val fakeNm = networkConnectionsRepository as? FakeNetworkConnectionsRepository
            fakeNetworkConnections = fakeNm != null
            networkConnections = networkConnectionsProbeState {
                val list = networkConnectionsRepository.profiles.value
                profileCount = list.size
                reapplyCount = fakeNm?.reapplyCount ?: 0
                lastReappliedPath = fakeNm?.lastReappliedPath ?: ""
                profiles.addAll(
                    list.map { p ->
                        networkConnectionSummary {
                            path = p.path ?: ""
                            id = p.general.id
                            type = p.general.rawType
                            interfaceName = p.general.interfaceName ?: ""
                            autoconnect = p.general.autoconnect
                            ipv4Method = p.ipv4.method.nmValue
                            ipv6Method = p.ipv6.method.nmValue
                            ipv4AddressCount = p.ipv4.addresses.size
                            ipv4RouteCount = p.ipv4.routes.size
                            ipv6RouteCount = p.ipv6.routes.size
                        }
                    }
                )
            }
            val lock = hmiLockManager.get()
            securityLock = securityLockProbeState {
                lockEnabled = lock.lockEnabled.value
                isLocked = lock.isLocked.value
                unlockOnCarUnlock = lock.unlockOnCarUnlock.value
                hasPin = lock.hasPinConfigured.value
                skipLockCheck = lock.isSkipLockCheckEnabled()
                invalidAttemptCount = lock.pinAttemptLogStore.attempts.value.size
                currentPartitions.addAll(nav.currentPartitions.value.sorted())
            }
            fakeMail = mailRepository.get() is FakeMailRepository
            fakeContacts = contactsRepository.get() is FakeContactsRepository
            fakeAccounts = accountRepository.get() is FakeAccountRepository
            fakeGeocode = geocodeRepository.get() is FakeGeocodeRepository
            fakeMusic = mpdRepository.get() is FakeMpdRepository
            themeStorage.get().shownTheme().let { shown ->
                theme = shown.configFileName
                themeName = shown.friendlyName
                themeMenuBackground = ThemeColorMath.toHex(shown.colors.menuBackground)
            }
        }
    }

    /**
     * Settled: no UI change for [quietMs] (counted from [since] at the
     * earliest: the HMI reacts to an input a frame or more after it's sent)
     * and someone listening for input; after the main screen changed, the new
     * screen listening too (something subscribed to the input stream since
     * then), or [NEW_SCREEN_LISTENER_GRACE_MS] gone by without it.
     *
     * "Someone listening" alone isn't enough: other subscribers are always
     * there, so on a slow machine a press could go out before the new
     * screen's knob collector subscribed, and nothing would take it.
     */
    private suspend fun waitForIdle(quietMs: Int, timeoutMs: Int, since: Long = 0): HmiState {
        val quiet = if (quietMs > 0) quietMs else DEFAULT_QUIET_MS
        val timeout = if (timeoutMs > 0) timeoutMs else DEFAULT_TIMEOUT_MS
        return withTimeoutOrNull(timeout.toLong()) {
            while (true) {
                val now = System.currentTimeMillis()
                val sinceChange = now - maxOf(lastChangeAt.get(), since)
                val screenChangedAt = lastScreenChangeAt.get()
                // The screen watcher runs on another thread: on a fast machine
                // the new screen can subscribe a moment before it notes the change.
                val newScreenListening = lastSubscribedAt.get() >= screenChangedAt - SCREEN_CHANGE_SLACK_MS ||
                        now - screenChangedAt >= NEW_SCREEN_LISTENER_GRACE_MS
                if (sinceChange >= quiet && inputEvents.subscriptionCount.value > 0 && newScreenListening) break
                delay(maxOf(20L, quiet - sinceChange).coerceAtMost(100L))
            }
            state()
        } ?: throw StatusException(Status.DEADLINE_EXCEEDED.withDescription(
            "not idle after $timeout ms: ${state().let { "quiet ${it.quietMs} ms, ${it.inputSubscribers} input subscribers, on ${it.screen}" }}"))
    }

    /**
     * Every named accessible below [window] (Compose: one per semantics node
     * with text, rows merged), and clickable ones without a name, top to
     * bottom. layer: the branch of the tree it's in, below the part all of
     * them share (the screen, then overlays drawn on top of it).
     */
    private fun screenTexts(window: Window): List<ScreenText> {
        // The content's corner, as capture() takes it: a window manager's
        // frame and title bar (insets; none on Xvfb) aren't in screenshots.
        val content = contentScreenBounds(window)
        val origin = Point(content.x, content.y)
        val found = mutableListOf<Pair<List<Int>, ScreenText>>()
        fun walk(a: javax.accessibility.Accessible?, path: List<Int>) {
            if (a == null || path.size > 60) return
            val ctx = a.accessibleContext ?: return
            val name = ctx.accessibleName ?: ""
            val comp = ctx.accessibleComponent
            val clickable = (ctx.accessibleAction?.accessibleActionCount ?: 0) > 0
            val description = ctx.accessibleDescription?.trim() ?: ""
            if (name.isNotBlank() || description.isNotEmpty() || (clickable && path.isNotEmpty())) {
                val loc = runCatching { comp?.locationOnScreen }.getOrNull()
                val size = runCatching { comp?.size }.getOrNull()
                found += path to screenText {
                    text = name.trim()
                    x = (loc?.x ?: origin.x) - origin.x
                    y = (loc?.y ?: origin.y) - origin.y
                    width = size?.width ?: 0
                    height = size?.height ?: 0
                    role = ctx.accessibleRole?.toDisplayString() ?: ""
                    this.clickable = clickable
                    this.description = description
                    // Compose's semantics "selected" (ComposeAccessible: SELECTABLE when set).
                    val states = ctx.accessibleStateSet
                    if (states?.contains(javax.accessibility.AccessibleState.SELECTABLE) == true) {
                        selectable = true
                        selected = states.contains(javax.accessibility.AccessibleState.SELECTED)
                    }
                }
            }
            for (i in 0 until ctx.accessibleChildrenCount) walk(ctx.getAccessibleChild(i), path + i)
        }
        walk(window as javax.accessibility.Accessible, emptyList())
        // Below the window itself: where the paths part.
        val paths = found.map { it.first }.filter { it.isNotEmpty() }
        var shared = 0
        while (paths.isNotEmpty() && paths.all { it.size > shared && it[shared] == paths[0][shared] }) shared++
        return found.map { (path, t) -> t.toBuilder().setLayer(path.getOrElse(shared) { 0 }).build() }
            .sortedWith(compareBy({ it.y }, { it.x }))
    }

    private fun hmiWindow(): Window? = shownFrame(HMI_WINDOW_TITLE)

    private fun shownFrame(title: String): Window? =
        Window.getWindows().firstOrNull { it.isShowing && it is Frame && it.title == title }

    /** One launchpad for the probe's life, so a window it opened is the one it closes. */
    private val launchpad by lazy { debugLaunchpad.get() }

    private fun debugWindowNamed(title: String): WindowManager.E39Window =
        launchpad.windows.firstOrNull { it.title == title }
            ?: throw StatusException(Status.NOT_FOUND.withDescription(
                "no debug window \"$title\"; there are: " + launchpad.windows.joinToString { "\"${it.title}\"" }
            ))

    /** On the main thread: the HMI window ([name] empty), or the open debug window titled [name]. */
    private fun windowNamed(name: String): Window =
        if (name.isEmpty()) {
            hmiWindow() ?: throw StatusException(Status.FAILED_PRECONDITION.withDescription("the HMI window isn't open"))
        } else {
            shownFrame(name) ?: throw StatusException(Status.FAILED_PRECONDITION.withDescription("no open window \"$name\""))
        }

    /**
     * The window's ([windowNamed]) contents.
     *
     * - [CaptureMode.SKIA] (default): flushes and grabs directly from the window's Compose/Skiko
     *   [SkiaLayer] (`flushSkiaLayer` + `screenshot()`), bypassing X11 `XGetImage` / GLX DRI3
     *   staleness on the Pi (#86). Falls back to [CaptureMode.X11] if the window has no showing
     *   [SkiaLayer] or `screenshot()` returns `null`.
     * - [CaptureMode.X11]: raises the window, flushes Skia + X11, moves the pointer off the
     *   window, waits briefly, and captures via `java.awt.Robot.createScreenCapture`.
     */
    private suspend fun capture(name: String = ""): BufferedImage {
        if (captureMode == CaptureMode.SKIA) {
            val skiaImage = withContext(Dispatchers.Main) {
                captureViaSkia(windowNamed(name))
            }
            if (skiaImage != null) {
                return skiaImage
            }
            logger.w(TAG, "SkiaLayer capture unavailable for window '${name.ifEmpty { HMI_WINDOW_TITLE }}'; falling back to X11 Robot")
        }
        return captureViaX11(name)
    }

    private fun flushSkiaLayer(layer: SkiaLayer) {
        val g = layer.graphics
        if (g != null) {
            try {
                // Public AWT entry point: calls SkiaLayer.checkContentScale() + tryRedrawImmediately()
                // synchronously on EDT without re-entering if Skiko is mid-frame.
                layer.paint(g)
            } finally {
                g.dispose()
            }
        } else {
            layer.needRedraw()
        }
    }

    /**
     * Must run on EDT (`Dispatchers.Main`). Validates Swing layout first so delayed WM insets
     * (e.g. KWin `_NET_FRAME_EXTENTS`) are propagated to `contentPane` and [SkiaLayer] before
     * rendering and reading the picture.
     */
    private fun captureViaSkia(window: Window): BufferedImage? {
        window.validate()
        val pane = (window as? RootPaneContainer)?.contentPane
        val layer = findSkiaLayer(window) ?: return null
        if (!layer.isShowing) return null

        // If WM insets just changed, make sure contentPane & SkiaLayer are laid out before rendering.
        if (pane != null && pane.width > 0 && pane.height > 0 &&
            (layer.width != pane.width || layer.height != pane.height)
        ) {
            window.doLayout()
            pane.doLayout()
        }
        if (layer.width <= 0 || layer.height <= 0) return null

        return runCatching {
            flushSkiaLayer(layer)
            val bitmap = layer.screenshot() ?: return null
            val content = contentScreenBounds(window)
            val targetW = layer.width.takeIf { it > 0 } ?: content.width
            val targetH = layer.height.takeIf { it > 0 } ?: content.height
            bitmapToOwnedBufferedImage(bitmap, targetWidth = targetW, targetHeight = targetH)
        }.onFailure { err ->
            logger.w(TAG, "SkiaLayer.screenshot() failed: ${err.message}")
        }.getOrNull()
    }

    private suspend fun captureViaX11(name: String): BufferedImage {
        withContext(Dispatchers.Main) {
            val window = windowNamed(name)
            window.toFront()
            window.validate()
            runCatching {
                findSkiaLayer(window)
                    ?.takeIf { it.isShowing && it.width > 0 && it.height > 0 }
                    ?.let(::flushSkiaLayer)
            }
            Toolkit.getDefaultToolkit().sync()
            val origin = window.locationOnScreen
            // A pointer over the window shows as a hovered row.
            java.awt.MouseInfo.getPointerInfo()?.location?.let { p ->
                if (Rectangle(origin, window.size).contains(p)) {
                    Robot().mouseMove(origin.x + window.width + 5, origin.y + window.height + 5)
                }
            }
        }
        delay(150)
        return withContext(Dispatchers.Main) {
            val window = windowNamed(name)
            window.validate()
            runCatching {
                findSkiaLayer(window)
                    ?.takeIf { it.isShowing && it.width > 0 && it.height > 0 }
                    ?.let(::flushSkiaLayer)
            }
            Toolkit.getDefaultToolkit().sync()
            Robot().createScreenCapture(contentScreenBounds(window))
        }
    }

    /**
     * Whether [t] is drawn as the knob's item: menu items get a frame (the
     * selection colour, or the chip colours for ArbitraryContentsMenuItem),
     * so a line of [colors] across most of the box's width in its top part
     * and another in its bottom part. A neighbour's frame only reaches into
     * one side; an unselected item's chip is a narrow vertical strip.
     */
    private fun isHighlighted(image: java.awt.image.BufferedImage, t: ScreenText, colors: List<androidx.compose.ui.graphics.Color>): Boolean {
        val rgb = colors.map { Triple((it.red * 255).toInt(), (it.green * 255).toInt(), (it.blue * 255).toInt()) }
        val x0 = t.x.coerceIn(0, image.width)
        val y0 = t.y.coerceIn(0, image.height)
        val x1 = (t.x + t.width).coerceIn(0, image.width)
        val y1 = (t.y + t.height).coerceIn(0, image.height)
        val h = y1 - y0
        if (x1 - x0 < 8 || h < 8) return false
        fun matches(p: Int) = rgb.any { (r, g, b) ->
            kotlin.math.abs(((p shr 16) and 0xFF) - r) < 24 && kotlin.math.abs(((p shr 8) and 0xFF) - g) < 24 &&
                kotlin.math.abs((p and 0xFF) - b) < 24
        }
        fun isLine(y: Int) = (x0 until x1).count { matches(image.getRGB(it, y)) } * 10 >= (x1 - x0) * 7
        val band = maxOf(2, h * 4 / 10)
        // A box at or past the window's edge: the frame (drawn a little
        // outside the box) shows on one side only.
        val edge = maxOf(6, (image.height * 0.025).toInt())
        val cutTop = t.y < edge
        val cutBottom = t.y + t.height > image.height - edge
        val top = cutTop || (y0 until y0 + band).any(::isLine)
        val bottom = cutBottom || (y1 - band until y1).any(::isLine)
        if (top && bottom && !(cutTop && cutBottom)) return true
        // Its bottom hidden (e.g. behind the footer, drawn over the list):
        // the frame's top line and its right edge (an unselected row's chip
        // is on the left; a neighbour's frame only reaches in from above or
        // below).
        val footerMargin = maxOf(24, (image.height * 0.15).toInt())
        val reachesFooter = t.y + t.height > image.height - footerMargin
        if (reachesFooter && !cutTop && (y0 until y0 + band).any(::isLine)) {
            val rightStrip = maxOf(10, (image.width * 0.03).toInt())
            val rightEdge = (maxOf(x0, x1 - rightStrip) until x1)
            val rows = (y0 until y1).count { y -> rightEdge.any { matches(image.getRGB(it, y)) } }
            if (rows * 10 >= (y1 - y0) * 5) return true
        }
        return false
    }

    private fun toInputEvents(e: ca.stefanm.e39hmi.test.v1.InputEvent): List<InputEvent> = when (e.eventCase) {
        ca.stefanm.e39hmi.test.v1.InputEvent.EventCase.KNOB_TURN -> {
            val direction = when (e.knobTurn.direction) {
                KnobTurn.Direction.LEFT -> InputEvent.NavKnobTurned.Direction.LEFT
                KnobTurn.Direction.RIGHT -> InputEvent.NavKnobTurned.Direction.RIGHT
                else -> throw StatusException(Status.INVALID_ARGUMENT.withDescription("knob_turn needs a direction"))
            }
            val clicks = if (e.knobTurn.clicks == 0) 1 else e.knobTurn.clicks
            if (clicks !in 1..9) throw StatusException(Status.INVALID_ARGUMENT.withDescription("clicks $clicks not in 1..9"))
            // Single clicks, like a knob turned slowly: each can be waited on.
            List(clicks) { InputEvent.NavKnobTurned(1, direction) }
        }
        ca.stefanm.e39hmi.test.v1.InputEvent.EventCase.KNOB_PRESS -> listOf(InputEvent.NavKnobPressed)
        ca.stefanm.e39hmi.test.v1.InputEvent.EventCase.NEXT_TRACK -> listOf(InputEvent.NextTrack)
        ca.stefanm.e39hmi.test.v1.InputEvent.EventCase.PREV_TRACK -> listOf(InputEvent.PrevTrack)
        ca.stefanm.e39hmi.test.v1.InputEvent.EventCase.MENU -> listOf(InputEvent.BMBTMenuPressed)
        ca.stefanm.e39hmi.test.v1.InputEvent.EventCase.PHONE -> listOf(InputEvent.BMBTPhonePressed)
        ca.stefanm.e39hmi.test.v1.InputEvent.EventCase.RT -> listOf(InputEvent.RTButton)
        ca.stefanm.e39hmi.test.v1.InputEvent.EventCase.INDEX_SELECT -> listOf(InputEvent.IndexSelectEvent(e.indexSelect))
        else -> throw StatusException(Status.INVALID_ARGUMENT.withDescription("empty input event"))
    }

    private fun fakeMail(): FakeMailRepository = mailRepository.get() as? FakeMailRepository
        ?: throw StatusException(Status.FAILED_PRECONDITION.withDescription("the HMI uses the PIM bridge's mail, not sample mail (useFakeData)"))

    private fun sessionInfo(session: GuidanceSession): GuidanceSessionInfo {
        fun point(p: LatLng) = geoPoint { latitude = p.latitude; longitude = p.longitude }
        return guidanceSessionInfo {
            state = session.sessionState.name
            session.startPoint?.let { start = point(it) }
            session.endPoint?.let { end = point(it) }
            hasRoute = session.route != null
            session.route?.let { r -> route.addAll(r.map(::point)) }
        }
    }

    private inner class Service : HmiTestProbeGrpcKt.HmiTestProbeCoroutineImplBase() {

        override suspend fun getState(request: GetStateRequest): HmiState = state()

        override suspend fun waitForIdle(request: WaitForIdleRequest): HmiState =
            waitForIdle(request.quietMs, request.timeoutMs, since = if (request.fromNow) System.currentTimeMillis() else 0)

        override suspend fun sendInput(request: SendInputRequest): SendInputResponse {
            val events = request.eventsList.flatMap { toInputEvents(it) }
            var dropped = 0
            if (request.waitForIdle) waitForIdle(request.quietMs, request.timeoutMs)
            for (event in events) {
                if (inputEvents.subscriptionCount.value == 0) {
                    dropped++
                    droppedInputs.incrementAndGet()
                    logger.w(TAG, "Input $event lost: nothing listening (on ${state().screen})")
                }
                val sentAt = System.currentTimeMillis()
                inputEvents.emit(event)
                if (request.waitForIdle) waitForIdle(request.quietMs, request.timeoutMs, since = sentAt)
            }
            val after = state()
            return sendInputResponse {
                this.dropped = dropped
                state = after
            }
        }

        override suspend fun screenshot(request: ScreenshotRequest): ScreenshotResponse {
            val image = capture(request.window)
            val png = ByteArrayOutputStream().also { ImageIO.write(image, "png", it) }.toByteArray()
            return screenshotResponse {
                this.png = com.google.protobuf.ByteString.copyFrom(png)
                width = image.width
                height = image.height
            }
        }

        override suspend fun getTexts(request: GetTextsRequest): GetTextsResponse {
            if (request.window.isNotEmpty()) {
                // A debug window: no knob, so nothing is selected.
                val texts = withContext(Dispatchers.Main) { screenTexts(windowNamed(request.window)) }
                return getTextsResponse { this.texts.addAll(texts) }
            }
            val texts = withContext(Dispatchers.Main) { screenTexts(windowNamed("")) }
            // An item that says whether it's the knob's is taken at its word. Only
            // the rest (drawn without ChipMenuViews, e.g. custom widgets) are
            // looked for in a screenshot: a frame in the selection colour.
            // Skip pixel-scanning any layer that already has a semantically selected
            // item, so decorative borders (like DayHeaderChip's chipHighlights) can't
            // false-positive over it.
            val layersWithSelected = texts.filter { it.selectable && it.selected }.mapTo(mutableSetOf()) { it.layer }
            if (texts.none { it.clickable && !it.selectable && it.layer !in layersWithSelected }) {
                return getTextsResponse { this.texts.addAll(texts) }
            }
            val shot = capture()
            val c = themeStorage.get().getTheme().first().colors
            val selected = listOf(c.selectedColor, c.chipColor, c.chipHighlights)
            val marked = texts.map { t ->
                if (t.clickable && !t.selectable && t.layer !in layersWithSelected && isHighlighted(shot, t, selected)) {
                    t.toBuilder().setSelected(true).build()
                } else {
                    t
                }
            }
            return getTextsResponse { this.texts.addAll(marked) }
        }

        override suspend fun listScreens(request: ListScreensRequest): ListScreensResponse {
            val registered = allNodes.get().map { it.thisClass }.toSet()
            val discovered = AutoDiscoveredNodesRegistry().getAllDiscoveredNodeClasses()
            return listScreensResponse {
                this.registered.addAll(registered.map { it.name }.sorted())
                unregistered.addAll((discovered - registered).map { it.name }.sorted())
            }
        }

        override suspend fun navigate(request: NavigateRequest): HmiState {
            withContext(Dispatchers.Main) {
                when (request.toCase) {
                    NavigateRequest.ToCase.ROOT -> navigationNodeTraverser.navigateToRoot()
                    NavigateRequest.ToCase.BACK -> navigationNodeTraverser.goBack()
                    NavigateRequest.ToCase.SCREEN -> {
                        val name = request.screen
                        val node = allNodes.get().firstOrNull { it.thisClass.name == name || it.thisClass.simpleName == name }
                            ?: throw StatusException(Status.NOT_FOUND.withDescription("no registered screen $name"))
                        navigationNodeTraverser.navigateToNode(node.thisClass)
                    }
                    else -> throw StatusException(Status.INVALID_ARGUMENT.withDescription("navigate where?"))
                }
            }
            return state()
        }

        override suspend fun closeOverlays(request: CloseOverlaysRequest): HmiState {
            withContext(Dispatchers.Main) {
                val modal = modalMenuService.get()
                modal.closeSidePaneOverlay(true)
                modal.closeModalMenu()
                modal.isKeyboardShowing.value = false
                modal.isTextKeyboardShowing.value = false
                notificationHub.clearNotification()
            }
            return state()
        }

        override suspend fun clearNotification(request: ClearNotificationRequest): HmiState {
            notificationHub.clearNotification()
            return state()
        }

        override suspend fun reopenHmiWindow(request: ReopenHmiWindowRequest): HmiState {
            suspend fun waitForWindow(open: Boolean, what: String) {
                withTimeoutOrNull(DEFAULT_TIMEOUT_MS.toLong()) {
                    while (withContext(Dispatchers.Main) { hmiWindow() != null } != open) delay(50)
                } ?: throw StatusException(Status.DEADLINE_EXCEEDED.withDescription("the HMI window didn't $what"))
            }
            withContext(Dispatchers.Main) { windowManager.get().closeHmiMainWindow() }
            waitForWindow(open = false, what = "close")
            withContext(Dispatchers.Main) { windowManager.get().openHmiMainWindow() }
            waitForWindow(open = true, what = "open again")
            return state()
        }

        override suspend fun openDebugWindow(request: OpenDebugWindowRequest): OpenDebugWindowResponse {
            val window = debugWindowNamed(request.title)
            withContext(Dispatchers.Main) { windowManager.get().openDebugWindow(window) }
            waitForFrame(request.title, showing = true)
            return openDebugWindowResponse { }
        }

        override suspend fun closeDebugWindow(request: CloseDebugWindowRequest): CloseDebugWindowResponse {
            val window = debugWindowNamed(request.title)
            withContext(Dispatchers.Main) { windowManager.get().closeDebugWindow(window) }
            waitForFrame(request.title, showing = false)
            return closeDebugWindowResponse { }
        }

        override suspend fun crashHmi(request: CrashHmiRequest): CrashHmiResponse {
            if (withContext(Dispatchers.Main) { hmiWindow() } == null) {
                throw StatusException(Status.FAILED_PRECONDITION.withDescription("the HMI window isn't open"))
            }
            crashHandler.get().requestCrash()
            // Thrown at the HMI window's next composition.
            withTimeoutOrNull(DEFAULT_TIMEOUT_MS.toLong()) {
                while (crashHandler.get().crashRequested.value) delay(20)
            } ?: throw StatusException(Status.DEADLINE_EXCEEDED.withDescription("the HMI window didn't crash"))
            return crashHmiResponse { }
        }

        override suspend fun clickText(request: ClickTextRequest): ClickTextResponse {
            if (request.window.isEmpty()) {
                throw StatusException(Status.INVALID_ARGUMENT.withDescription("ClickText is for debug windows; the HMI takes knob input"))
            }
            // Raised first, so the click lands on it and not on a window over it.
            withContext(Dispatchers.Main) { windowNamed(request.window).toFront() }
            delay(150)
            withContext(Dispatchers.Main) {
                val window = windowNamed(request.window)
                val matches = screenTexts(window).filter { it.text == request.text }
                val target = matches.getOrNull(request.index) ?: throw StatusException(Status.NOT_FOUND.withDescription(
                    "${matches.size} item(s) \"${request.text}\" in \"${request.window}\", no #${request.index}"
                ))
                // Screen texts are in content pixels, from the content's corner.
                val content = contentScreenBounds(window)
                val x = content.x + target.x + target.width / 2
                val y = content.y + target.y + target.height / 2
                Robot().apply {
                    mouseMove(x, y)
                    mousePress(java.awt.event.InputEvent.BUTTON1_DOWN_MASK)
                    mouseRelease(java.awt.event.InputEvent.BUTTON1_DOWN_MASK)
                }
            }
            return clickTextResponse { }
        }

        private suspend fun waitForFrame(title: String, showing: Boolean) {
            withTimeoutOrNull(DEFAULT_TIMEOUT_MS.toLong()) {
                while (withContext(Dispatchers.Main) { shownFrame(title) != null } != showing) delay(50)
            } ?: throw StatusException(Status.DEADLINE_EXCEEDED.withDescription(
                "\"$title\" didn't " + if (showing) "open" else "close"
            ))
        }

        override suspend fun resetMailApp(request: ResetMailAppRequest): ResetMailAppResponse {
            withContext(Dispatchers.Main) {
                mailSettings.get().resetToDefaults()
                mailCompose.get().discard()
                messageLists.get().clearPositions()
                (mailRepository.get() as? FakeMailRepository)?.reset()
            }
            return resetMailAppResponse { }
        }

        override suspend fun resetContactsApp(request: ResetContactsAppRequest): ResetContactsAppResponse {
            withContext(Dispatchers.Main) {
                contactLists.get().clearPositions()
                contactEdit.get().discard()
                (contactsRepository.get() as? FakeContactsRepository)?.reset()
            }
            return resetContactsAppResponse { }
        }

        override suspend fun resetAccounts(request: ResetAccountsRequest): ResetAccountsResponse {
            withContext(Dispatchers.Main) {
                addMailAccount.get().discard()
                (accountRepository.get() as? FakeAccountRepository)?.reset()
            }
            return resetAccountsResponse { }
        }

        override suspend fun resetMusicApp(request: ResetMusicAppRequest): ResetMusicAppResponse {
            withContext(Dispatchers.Main) {
                val repo = mpdRepository.get() as? FakeMpdRepository
                if (repo != null) {
                    mpdSettingsRepository.get().resetToDefaults()
                    repo.reset()
                }
            }
            return resetMusicAppResponse { }
        }

        override suspend fun setFakeGeocoding(request: SetFakeGeocodingRequest): SetFakeGeocodingResponse {
            val fake = geocodeRepository.get() as? FakeGeocodeRepository
                ?: throw StatusException(Status.FAILED_PRECONDITION.withDescription(
                    "addresses are looked up by the maps backend (mapConfig.geocode.useFakeData is off)"))
            fake.noGeocodingData = request.noGeocodingData
            return setFakeGeocodingResponse { }
        }

        override suspend fun resetGuidance(request: ResetGuidanceRequest): ResetGuidanceResponse {
            val service = guidanceService.get()
            if (service.getInstantaneousGuidanceSessionState() == GuidanceSession.SessionState.IN_GUIDANCE) {
                service.stopGuidance()
            }
            service.clearCurrentSession()
            // clearCurrentSession() resets the instructions and the route calculation on the guidance thread.
            withTimeoutOrNull(5_000) {
                while (service.instructions.value.isNotEmpty() ||
                    service.routeCalculation.value != GuidanceService.RouteCalculation.Idle) delay(20)
            }
            return resetGuidanceResponse { }
        }

        override suspend fun getGuidance(request: GetGuidanceRequest): GuidanceState {
            val service = guidanceService.get()
            val stored = GuidanceSession(configurationStorage.get().config[E39Config.GuidanceConfig.currentSession])
            val calculation = service.routeCalculation.value
            return guidanceState {
                session = sessionInfo(service.getCurrentSessionInstantaneous())
                this.stored = sessionInfo(stored)
                routeCalculation = calculation::class.simpleName ?: ""
                when (calculation) {
                    is GuidanceService.RouteCalculation.Failed -> routeCalculationError = calculation.message
                    is GuidanceService.RouteCalculation.Calculated -> {
                        routeLengthMeters = calculation.route.lengthMeters
                        routeDurationSeconds = calculation.route.durationSeconds
                    }
                    else -> {}
                }
                instructions = service.instructions.value.size
                instructionList.addAll(service.instructions.value.map { i ->
                    guidanceInstructionInfo {
                        index = i.index
                        kind = i.kind.name
                        text = i.text
                        location = geoPoint { latitude = i.location.latitude; longitude = i.location.longitude }
                        triggerRadiusMeters = i.triggerRadiusMeters
                        pathIndex = i.pathIndex ?: -1
                    }
                })
                service.trackerState.value.let {
                    nextIndex = it.nextIndex
                    shownIndex = it.shownIndex ?: -1
                }
            }
        }

        override suspend fun setPosition(request: SetPositionRequest): GuidanceState {
            val service = guidanceService.get()
            val fake = fakeLocationService()
            val position = LatLng(request.position.latitude, request.position.longitude)
            // As a location service would: into the LocationRepository, which GuidanceService follows.
            // A service just started starts on another thread: until then it ignores locations.
            withTimeoutOrNull(5_000) {
                while (!fake.setLocation(position)) delay(20)
            } ?: throw StatusException(Status.DEADLINE_EXCEEDED.withDescription(
                "${FakeLocationService.NAME} didn't start"))
            // The fix it reported (a new object each time, even at the same place).
            val fix = locationRepository.get().fix.value
            // Returns once guidance has handled that fix.
            withTimeoutOrNull(10_000) {
                service.lastHandledFix.first { it === fix }
            } ?: throw StatusException(Status.DEADLINE_EXCEEDED.withDescription(
                "GuidanceService didn't handle the position from the LocationRepository"))
            return getGuidance(GetGuidanceRequest.getDefaultInstance())
        }

        /**
         * The car platform's FakeLocationService (group GpsLocationProvidersDebug),
         * started if it isn't running. The runner's configuration doesn't start the
         * GpsLocationProviders group, so GpsdService stays off.
         */
        private fun fakeLocationService(): FakeLocationService {
            val platform = configurablePlatform.get()
            val platformService = try {
                platform.findServiceByName(FakeLocationService.NAME)
            } catch (e: NoSuchElementException) {
                null
            } ?: throw StatusException(Status.FAILED_PRECONDITION.withDescription(
                "no ${FakeLocationService.NAME}: is the car platform running?"))
            if (platformService.runStatus != PlatformService.RunStatus.RUNNING) {
                platform.startServiceByName(FakeLocationService.NAME)
            }
            return platformService.baseService as FakeLocationService
        }

        override suspend fun resetFakeMail(request: ResetFakeMailRequest): ResetFakeMailResponse {
            fakeMail().reset()
            return resetFakeMailResponse { }
        }

        override suspend fun deliverFakeMail(request: DeliverFakeMailRequest): DeliverFakeMailResponse {
            val fake = fakeMail()
            val from = if (request.fromEmail.isBlank()) MailAddress("Anna Kowalski", "anna@example.com")
            else MailAddress(request.fromName, request.fromEmail)
            fake.simulateNewMail(
                from = from,
                subject = request.subject.ifBlank { "Are you close?" },
                text = request.text.ifBlank { "We're at the restaurant already. Table by the window." },
            )
            return deliverFakeMailResponse { }
        }

        override suspend fun setDebugStatusChip(request: SetDebugStatusChipRequest): HmiState {
            if (request.id.isBlank()) {
                throw StatusException(Status.INVALID_ARGUMENT.withDescription("chip id is required"))
            }
            if (request.remove) {
                bottomBarStatusChipRegistry.removeDebugChip(request.id)
                return state()
            }
            val tone = request.tone.trim().takeIf { it.isNotEmpty() }?.let { name ->
                StatusChipTone.entries.firstOrNull { it.name.equals(name, ignoreCase = true) }
                    ?: throw StatusException(Status.INVALID_ARGUMENT.withDescription("unknown tone $name"))
            } ?: StatusChipTone.NORMAL
            val icon = request.icon.trim().takeIf { it.isNotEmpty() }?.let { name ->
                StatusChipIcon.entries.firstOrNull { it.name.equals(name, ignoreCase = true) }
                    ?: throw StatusException(Status.INVALID_ARGUMENT.withDescription("unknown icon $name"))
            }
            bottomBarStatusChipRegistry.setDebugChip(
                StatusChip(
                    id = request.id,
                    priority = request.priority,
                    label = request.label,
                    icon = icon,
                    tone = tone,
                    contentDescription = request.description.ifBlank { request.label },
                )
            )
            return state()
        }

        override suspend fun clearDebugStatusChips(request: ClearDebugStatusChipsRequest): HmiState {
            bottomBarStatusChipRegistry.clearDebugChips()
            return state()
        }

        override suspend fun setDebugBottomBarCenter(request: SetDebugBottomBarCenterRequest): HmiState {
            val mode = request.mode.trim().uppercase()
            bottomBarController.bottomBarViewState.value = when (mode) {
                "", "DATE_TIME" -> BottomBarController.BottomBarViewState.DateTime
                "MAP_POI" -> BottomBarController.BottomBarViewState.MapPoiSelection(
                    flowOf(
                        BottomBarController.BottomBarViewState.MapPoiSelection.PoiSelectionInfo(
                            currentIndex = 1,
                            currentItemName = request.text.ifBlank { "Parliament Hill" },
                            totalIndices = 4,
                            resultCount = 12,
                        )
                    )
                )
                "SLIDESHOW" -> BottomBarController.BottomBarViewState.SlideShow(
                    flowOf(
                        BottomBarController.BottomBarViewState.SlideShow.SlideShowInfo(
                            currentFileName = request.text.ifBlank { "IMG_20261209.jpg" },
                            currentFileNumber = 3,
                            totalFiles = 24,
                            autoAdvanceRunning = true,
                        )
                    )
                )
                else -> throw StatusException(Status.INVALID_ARGUMENT.withDescription("unknown center mode $mode"))
            }
            return state()
        }

        override suspend fun setFakeExternalDisplay(request: SetFakeExternalDisplayRequest): HmiState {
            val fake = externalDisplayRepository as? FakeExternalDisplayRepository
                ?: throw StatusException(Status.FAILED_PRECONDITION.withDescription(
                    "external display is not simulated (windowManagerConfig.useFakeExternalDisplay is off)"))
            val target = request.activeOutput.trim().takeIf { it.isNotEmpty() }?.let { name ->
                DisplayOutputTarget.entries.firstOrNull { it.name.equals(name, ignoreCase = true) || it.token.equals(name, ignoreCase = true) }
                    ?: throw StatusException(Status.INVALID_ARGUMENT.withDescription("unknown output $name"))
            }
            val policy = request.policy.trim().takeIf { it.isNotEmpty() }?.let { name ->
                DisplayOutputPolicy.entries.firstOrNull { it.name.equals(name, ignoreCase = true) || it.token.equals(name, ignoreCase = true) }
                    ?: throw StatusException(Status.INVALID_ARGUMENT.withDescription("unknown policy $name"))
            } ?: fake.state.value.policy
            val next = fake.simulate(
                hdmiConnected = request.hdmiConnected,
                activeOutput = target,
                widthPx = request.widthPx.takeIf { it >= 160 },
                heightPx = request.heightPx.takeIf { it >= 120 },
                policy = policy,
            )
            if (request.syncDisplayPreview) {
                val profile = when {
                    next.activeOutput == DisplayOutputTarget.LCD -> DisplayProfile.CARDPUTER_ZERO
                    next.activeWidthPx == 1920 && next.activeHeightPx == 1080 -> DisplayProfile.HDMI_1080P
                    next.activeWidthPx == 1280 && next.activeHeightPx == 720 -> DisplayProfile.HDMI_720P
                    else -> DisplayProfile.CUSTOM
                }
                val zoom = if (profile == DisplayProfile.HDMI_1080P) profile.defaultDevZoom else 1.0f
                displayMetricsRepository.setPreview(
                    profile = profile,
                    devZoom = zoom,
                    customSize = next.activeWidthPx to next.activeHeightPx,
                )
            }
            return state()
        }

        override suspend fun resetFakeExternalDisplay(request: ResetFakeExternalDisplayRequest): HmiState {
            (externalDisplayRepository as? FakeExternalDisplayRepository)?.reset()
            return state()
        }

        override suspend fun openImageViewer(request: OpenImageViewerRequest): HmiState {
            val file = File(request.filePath)
            if (!file.isFile) {
                throw StatusException(Status.NOT_FOUND.withDescription("image file not found: ${request.filePath}"))
            }
            withContext(Dispatchers.Main) {
                ImageViewerScreen.openForBrowse(navigationNodeTraverser, file)
            }
            return state()
        }

        override suspend fun resetFakePower(request: ResetFakePowerRequest): HmiState {
            val fake = systemPowerController as? FakeSystemPowerController
                ?: throw StatusException(Status.FAILED_PRECONDITION.withDescription(
                    "power control is not simulated (windowManagerConfig.useFakePower is off)"))
            fake.reset()
            return state()
        }

        override suspend fun setFakePowerCapabilities(request: SetFakePowerCapabilitiesRequest): HmiState {
            val fake = systemPowerController as? FakeSystemPowerController
                ?: throw StatusException(Status.FAILED_PRECONDITION.withDescription(
                    "power control is not simulated (windowManagerConfig.useFakePower is off)"))
            fake.setCapabilities(
                canPowerControl = request.canPowerControl,
                canRestartHmi = request.canRestartHmi,
            )
            return state()
        }

        override suspend fun setFakeBattery(request: SetFakeBatteryRequest): HmiState {
            val fake = batteryRepository as? FakeBatteryRepository
                ?: throw StatusException(Status.FAILED_PRECONDITION.withDescription(
                    "battery is not simulated (windowManagerConfig.useFakeBattery is off)"))
            if (!request.present) {
                fake.simulateMissing()
                return state()
            }
            val parsedState = request.chargeState.trim().takeIf { it.isNotEmpty() }?.let { raw ->
                BatteryChargeState.entries.firstOrNull { it.name.equals(raw, ignoreCase = true) }
                    ?: BatteryChargeState.fromSysfs(raw)
            } ?: BatteryChargeState.DISCHARGING

            val next = if (request.omitOptionalTelemetry) {
                BatteryStatus(
                    capacityPercent = request.capacityPercent.coerceIn(0, 100),
                    chargeState = parsedState,
                    deviceName = request.deviceName.takeIf { it.isNotBlank() },
                )
            } else {
                val base = fake.status.value ?: FakeBatteryRepository.DEFAULT_STATUS
                BatteryStatus(
                    capacityPercent = request.capacityPercent.coerceIn(0, 100),
                    chargeState = parsedState,
                    voltageVolts = if (request.voltageMv > 0) request.voltageMv / 1000.0 else base.voltageVolts,
                    currentMa = if (request.currentMa != 0) request.currentMa else base.currentMa,
                    tempCelsius = if (request.tempDecic != 0) request.tempDecic / 10.0 else base.tempCelsius,
                    chargeNowMah = if (request.chargeNowMah > 0) request.chargeNowMah else base.chargeNowMah,
                    chargeFullMah = if (request.chargeFullMah > 0) request.chargeFullMah else base.chargeFullMah,
                    designCapacityMah = base.designCapacityMah,
                    cycleCount = if (request.cycleCount > 0) request.cycleCount else base.cycleCount,
                    health = request.health.takeIf { it.isNotBlank() } ?: base.health,
                    technology = request.technology.takeIf { it.isNotBlank() } ?: base.technology,
                    deviceName = request.deviceName.takeIf { it.isNotBlank() } ?: base.deviceName,
                )
            }
            fake.simulate(next)
            return state()
        }

        override suspend fun resetFakeBattery(request: ResetFakeBatteryRequest): HmiState {
            val fake = batteryRepository as? FakeBatteryRepository
                ?: throw StatusException(Status.FAILED_PRECONDITION.withDescription(
                    "battery is not simulated (windowManagerConfig.useFakeBattery is off)"))
            fake.reset()
            return state()
        }

        override suspend fun sendHardwareKey(request: SendHardwareKeyRequest): SendHardwareKeyResponse {
            if (request.key.isBlank()) {
                throw StatusException(Status.INVALID_ARGUMENT.withDescription("key is required"))
            }
            if (request.waitForIdle) waitForIdle(request.quietMs, request.timeoutMs)
            val sentAt = System.currentTimeMillis()
            val result = hardwareKeyboardRepository.dispatchKeyEventSuspend(
                HardwareKeyEvent(
                    keyToken = request.key,
                    pressed = !request.released,
                )
            )
            if (request.waitForIdle) waitForIdle(request.quietMs, request.timeoutMs, since = sentAt)
            val after = state()
            return sendHardwareKeyResponse {
                consumed = result.consumed
                mappedInputEvent = result.mappedInputEvent?.toString() ?: ""
                state = after
            }
        }

        override suspend fun setFakeKeyboardModifiers(request: SetFakeKeyboardModifiersRequest): HmiState {
            hardwareKeyboardRepository.setModifiers(
                KeyboardModifierState(
                    fnActive = request.fnActive,
                    symActive = request.symActive,
                    capsLock = request.capsLock,
                    shiftActive = request.shiftActive,
                )
            )
            return state()
        }

        override suspend fun setPhysicalKeyboardAttached(request: SetPhysicalKeyboardAttachedRequest): HmiState {
            if (request.clearOverride) {
                hardwareKeyboardRepository.setPhysicalKeyboardAttachedOverride(null)
            } else {
                hardwareKeyboardRepository.setPhysicalKeyboardAttachedOverride(request.attached)
            }
            return state()
        }

        override suspend fun resetCardputerKeyboard(request: ResetCardputerKeyboardRequest): HmiState {
            hardwareKeyboardRepository.clearModifiers()
            hardwareKeyboardRepository.setPhysicalKeyboardAttachedOverride(null)
            cardputerKeyboardSettingsRepository.resetToDefaults()
            return state()
        }

        override suspend fun setFakeAudioOutputs(request: SetFakeAudioOutputsRequest): HmiState {
            val fake = audioOutputsRepository as? FakeAudioOutputsRepository
                ?: throw StatusException(Status.FAILED_PRECONDITION.withDescription(
                    "audio is not simulated (audioConfig.useFakeData is off)"))
            fake.setCanChange(request.canChange)
            if (request.outputsCount > 0) {
                fake.setOutputs(request.outputsList.map { spec ->
                    val kind = AudioOutputKind.entries.firstOrNull { it.name.equals(spec.kind, ignoreCase = true) }
                        ?: AudioOutputKind.OTHER
                    AudioOutput(
                        id = spec.id,
                        name = spec.name,
                        description = spec.description,
                        volumePercent = spec.volumePercent.coerceIn(0, 150),
                        muted = spec.muted,
                        isDefault = spec.isDefault,
                        kind = kind,
                    )
                })
            }
            return state()
        }

        override suspend fun triggerVolumeKey(request: TriggerVolumeKeyRequest): HmiState {
            val action = VolumeKeyAction.entries.firstOrNull { it.name.equals(request.action.trim(), ignoreCase = true) }
                ?: throw StatusException(Status.INVALID_ARGUMENT.withDescription("unknown volume action ${request.action}"))
            hardwareVolumeController.handleKey(action)
            return state()
        }

        override suspend fun resetFakeAudio(request: ResetFakeAudioRequest): HmiState {
            val fake = audioOutputsRepository as? FakeAudioOutputsRepository
                ?: throw StatusException(Status.FAILED_PRECONDITION.withDescription(
                    "audio is not simulated (audioConfig.useFakeData is off)"))
            osdHub.clearOsd()
            fake.reset()
            return state()
        }

        override suspend fun setFakeBacklight(request: SetFakeBacklightRequest): HmiState {
            val fake = backlightRepository as? FakeBacklightRepository
                ?: throw StatusException(Status.FAILED_PRECONDITION.withDescription(
                    "backlight is not simulated (backlightConfig.useFakeData is off)"))
            fake.setCanControl(request.canControl)
            if (!request.present) {
                fake.simulateMissing()
                return state()
            }
            val max = if (request.maxBrightness > 0) request.maxBrightness else 100
            val pct = BacklightMath.clampActivePercent(if (request.percent > 0) request.percent else 75)
            val raw = when {
                !request.screenOn -> 0
                request.dimmed -> BacklightMath.percentToRaw(minOf(pct, BacklightMath.DIM_PERCENT), max)
                else -> BacklightMath.percentToRaw(pct, max)
            }
            fake.simulate(
                BacklightState(
                    percent = pct,
                    rawBrightness = raw,
                    maxBrightness = max,
                    screenOn = request.screenOn,
                    dimmed = request.dimmed && request.screenOn,
                    timeoutSeconds = request.timeoutSeconds.coerceAtLeast(0),
                    deviceName = request.deviceName.takeIf { it.isNotBlank() } ?: "fake_backlight",
                )
            )
            return state()
        }

        override suspend fun triggerIdleBlank(request: TriggerIdleBlankRequest): HmiState {
            when (request.action.trim().uppercase()) {
                "", "BLANK" -> screenTimeoutController.forceBlank()
                "DIM" -> screenTimeoutController.forceDim()
                "WAKE" -> screenTimeoutController.wake()
                "BRIGHTNESS_UP", "UP" -> screenTimeoutController.handleBrightnessKey(BrightnessKeyAction.UP)
                "BRIGHTNESS_DOWN", "DOWN" -> screenTimeoutController.handleBrightnessKey(BrightnessKeyAction.DOWN)
                else -> throw StatusException(Status.INVALID_ARGUMENT.withDescription("unknown idle blank action ${request.action}"))
            }
            return state()
        }

        override suspend fun resetFakeBacklight(request: ResetFakeBacklightRequest): HmiState {
            val fake = backlightRepository as? FakeBacklightRepository
                ?: throw StatusException(Status.FAILED_PRECONDITION.withDescription(
                    "backlight is not simulated (backlightConfig.useFakeData is off)"))
            fake.reset()
            screenTimeoutController.resetDiagnostics()
            return state()
        }

        override suspend fun setFakeRadioPower(request: SetFakeRadioPowerRequest): HmiState {
            val fake = radioPowerRepository as? FakeRadioPowerRepository
                ?: throw StatusException(Status.FAILED_PRECONDITION.withDescription(
                    "radio power is not simulated (windowManagerConfig.useFakeRadioPower is off)"))
            fake.setPermissionError(request.permissionError)
            fake.simulate(
                RadioPowerState(
                    wifiAvailable = request.wifiAvailable,
                    wifiEnabled = request.wifiAvailable && request.wifiEnabled,
                    bluetoothAvailable = request.btAvailable,
                    bluetoothEnabled = request.btAvailable && request.btEnabled,
                    canControlWifi = request.wifiAvailable,
                    canControlBluetooth = request.btAvailable,
                )
            )
            return state()
        }

        override suspend fun resetFakeRadioPower(request: ResetFakeRadioPowerRequest): HmiState {
            val fake = radioPowerRepository as? FakeRadioPowerRepository
                ?: throw StatusException(Status.FAILED_PRECONDITION.withDescription(
                    "radio power is not simulated (windowManagerConfig.useFakeRadioPower is off)"))
            fake.reset()
            return state()
        }

        override suspend fun setFakeClock(request: SetFakeClockRequest): HmiState {
            val fake = clockSettingsRepository as? FakeClockSettingsRepository
                ?: throw StatusException(Status.FAILED_PRECONDITION.withDescription(
                    "clock is not simulated (windowManagerConfig.useFakeClock is off)"))
            fake.setCanChange(request.canChange)
            val rtcUtc = when {
                !request.rtcPresent -> null
                request.rtcEpochSeconds < 0L -> Instant.now()
                else -> Instant.ofEpochSecond(request.rtcEpochSeconds)
            }
            fake.simulate(
                ClockStatus(
                    internetTime = request.ntpEnabled,
                    synchronized = request.ntpSynchronized,
                    rtcPresent = request.rtcPresent,
                    rtcName = if (request.rtcPresent) request.rtcName.takeIf { it.isNotBlank() } ?: "rtc-rx8130" else null,
                    rtcTimeUtc = rtcUtc,
                )
            )
            return state()
        }

        override suspend fun resetFakeClock(request: ResetFakeClockRequest): HmiState {
            val fake = clockSettingsRepository as? FakeClockSettingsRepository
                ?: throw StatusException(Status.FAILED_PRECONDITION.withDescription(
                    "clock is not simulated (windowManagerConfig.useFakeClock is off)"))
            fake.reset()
            return state()
        }

        override suspend fun setFakeUsbMode(request: SetFakeUsbModeRequest): HmiState {
            val fake = usbModeRepository as? FakeUsbModeRepository
                ?: throw StatusException(Status.FAILED_PRECONDITION.withDescription(
                    "USB mode is not simulated (windowManagerConfig.useFakeUsbMode is off)"))
            val mode = UsbPortMode.fromWireToken(request.mode)
                ?: throw StatusException(Status.INVALID_ARGUMENT.withDescription("unknown usb mode ${request.mode}"))
            fake.setCanChange(request.canChange)
            fake.simulate(
                UsbModeStatus(
                    mode = mode,
                    usb0Ip = request.usb0Ip.takeIf { it.isNotBlank() }
                        ?: if (mode == UsbPortMode.GADGET_ETHERNET) "10.42.0.1" else null,
                    vbus5vEnabled = mode == UsbPortMode.HOST,
                    simulated = true,
                )
            )
            return state()
        }

        override suspend fun resetFakeUsbMode(request: ResetFakeUsbModeRequest): HmiState {
            val fake = usbModeRepository as? FakeUsbModeRepository
                ?: throw StatusException(Status.FAILED_PRECONDITION.withDescription(
                    "USB mode is not simulated (windowManagerConfig.useFakeUsbMode is off)"))
            fake.reset()
            return state()
        }

        override suspend fun setFakeExpansionPorts(request: SetFakeExpansionPortsRequest): HmiState {
            val fake = expansionPortsRepository as? FakeExpansionPortsRepository
                ?: throw StatusException(Status.FAILED_PRECONDITION.withDescription(
                    "expansion ports are not simulated (windowManagerConfig.useFakeExpansionPorts is off)"))
            val switches = mutableMapOf<ExpansionPortSwitch, Boolean>()
            for ((sysfsName, enabled) in request.switchesMap) {
                val portSwitch = ExpansionPortSwitch.fromSysfsName(sysfsName)
                    ?: throw StatusException(Status.INVALID_ARGUMENT.withDescription("unknown switch $sysfsName"))
                switches[portSwitch] = enabled
            }
            fake.setPermissionError(request.permissionError)
            fake.simulate(ExpansionPortsState(switches = switches, available = switches.keys.toSet()))
            return state()
        }

        override suspend fun resetFakeExpansionPorts(request: ResetFakeExpansionPortsRequest): HmiState {
            val fake = expansionPortsRepository as? FakeExpansionPortsRepository
                ?: throw StatusException(Status.FAILED_PRECONDITION.withDescription(
                    "expansion ports are not simulated (windowManagerConfig.useFakeExpansionPorts is off)"))
            fake.reset()
            return state()
        }

        override suspend fun setFakeWeather(request: SetFakeWeatherRequest): HmiState {
            val fake = weatherRepository as? FakeWeatherRepository
                ?: throw StatusException(Status.FAILED_PRECONDITION.withDescription(
                    "weather is not simulated (weatherConfig.useFakeData is off)"))
            val siteId = request.siteId.trim().lowercase().ifEmpty { FakeWeatherRepository.OTTAWA.siteId }
            if (request.preset.isNotBlank()) {
                val preset = WeatherScenarioPreset.entries.firstOrNull {
                    it.name.equals(request.preset.trim(), ignoreCase = true)
                } ?: throw StatusException(Status.INVALID_ARGUMENT.withDescription("unknown preset ${request.preset}"))
                fake.applyPreset(siteId, preset)
            }
            if (request.hasTemperatureC || request.hasIconCode || request.conditionText.isNotBlank() || request.alertHeadline.isNotBlank()) {
                fake.updateReport(siteId) { report ->
                    val cc = report.current ?: CurrentConditions()
                    val nextCurrent = cc.copy(
                        temperatureC = if (request.hasTemperatureC) request.temperatureC else cc.temperatureC,
                        iconCode = if (request.hasIconCode) request.iconCode else cc.iconCode,
                        conditionText = if (request.conditionText.isNotBlank()) request.conditionText else cc.conditionText,
                    )
                    val nextAlerts = if (request.alertHeadline.isNotBlank()) {
                        listOf(
                            WeatherAlert(
                                type = "warning",
                                priority = "urgent",
                                headline = request.alertHeadline,
                                issuedAt = java.time.Instant.now(),
                            )
                        )
                    } else {
                        report.alerts
                    }
                    report.copy(current = nextCurrent, alerts = nextAlerts)
                }
            }
            if (request.simulatedError.isNotBlank()) {
                fake.setSimulatedError(request.simulatedError)
            } else if (request.clearError) {
                fake.setSimulatedError(null)
            }
            return state()
        }

        override suspend fun resetFakeWeather(request: ResetFakeWeatherRequest): HmiState {
            val fake = weatherRepository as? FakeWeatherRepository
                ?: throw StatusException(Status.FAILED_PRECONDITION.withDescription(
                    "weather is not simulated (weatherConfig.useFakeData is off)"))
            fake.reset()
            return state()
        }

        override suspend fun resetFakeNetworkConnections(request: ResetFakeNetworkConnectionsRequest): HmiState {
            val fake = networkConnectionsRepository as? FakeNetworkConnectionsRepository
                ?: throw StatusException(Status.FAILED_PRECONDITION.withDescription(
                    "network connections are not simulated (networkConfig.useFakeData is off)"))
            fake.reset()
            return state()
        }

        override suspend fun setSecurityLock(request: SetSecurityLockRequest): HmiState {
            val lock = hmiLockManager.get()
            if (request.hasSkipLockCheck) {
                lock.setSkipLockCheck(request.skipLockCheck)
            }
            if (request.setPin) {
                if (request.pin.isEmpty()) {
                    lock.clearPin()
                } else {
                    lock.setPin(request.pin).getOrElse { err ->
                        throw StatusException(Status.INVALID_ARGUMENT.withDescription(err.message ?: "Invalid PIN"))
                    }
                }
            }
            if (request.clearAttempts) {
                lock.pinAttemptLogStore.clear()
            }
            if (request.hasUnlockOnCarUnlock) {
                lock.setUnlockOnCarUnlock(request.unlockOnCarUnlock)
            }
            if (request.hasLockEnabled) {
                lock.setLockEnabled(request.lockEnabled)
            }
            if (request.triggerLockNow) {
                lock.lockNow()
            }
            if (request.triggerCarDoorUnlock) {
                lock.unlockFromCarDoor()
            }
            return state()
        }

        override suspend fun resetSecurityLock(request: ResetSecurityLockRequest): HmiState {
            hmiLockManager.get().resetForTest(skipLockCheck = request.skipLockCheck)
            return state()
        }

        override suspend fun navigateToAddress(request: NavigateToAddressRequest): HmiState {
            val structured = GeocodeRepository.Address(
                street = request.street,
                houseNumber = request.houseNumber,
                locality = request.locality,
                region = request.region,
                postalCode = request.postalCode,
                country = request.country,
            ).takeUnless { it.isEmpty }
            val query = request.query.ifBlank {
                listOf(
                    listOf(request.houseNumber, request.street).filter { it.isNotBlank() }.joinToString(" "),
                    request.locality,
                    request.region,
                    request.postalCode,
                    request.country,
                ).filter { it.isNotBlank() }.joinToString(", ")
            }
            if (query.isBlank() && structured == null) {
                throw StatusException(Status.INVALID_ARGUMENT.withDescription("give a query or an address"))
            }
            val mainScope = CoroutineScope(watchers.coroutineContext + Dispatchers.Main)
            navigateToAddress.get().navigate(mainScope, query, structured)
            return state()
        }
    }
}
