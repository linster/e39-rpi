package ca.stefanm.ibus.gui.menu.navigator

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.*
import java.awt.Insets
import java.awt.KeyEventDispatcher
import java.awt.KeyboardFocusManager
import java.awt.Toolkit
import java.awt.Window as AwtWindow
import java.awt.event.ComponentAdapter
import java.awt.event.ComponentEvent
import java.awt.event.KeyEvent
import java.awt.event.WindowAdapter
import java.awt.event.WindowEvent
import javax.swing.SwingUtilities
import kotlinx.coroutines.delay
import kotlin.math.roundToInt
import ca.stefanm.ibus.car.desktop.input.griffinPowermate.NavigatorMapScreenListener
import ca.stefanm.ibus.car.platform.ConfigurablePlatform
import ca.stefanm.ibus.configuration.ConfigurationStorage
import ca.stefanm.ibus.configuration.E39Config
import ca.stefanm.ibus.di.ApplicationScope
import ca.stefanm.ibus.gui.crash.ErrorScreenWindow.ErrorScreen
import ca.stefanm.ibus.gui.crash.HmiCrashHandler
import ca.stefanm.ibus.gui.menu.MenuWindow
import ca.stefanm.ibus.gui.menu.display.DisplayMetricsRepository
import ca.stefanm.ibus.lib.audio.HardwareVolumeController
import ca.stefanm.ibus.lib.hardwareDrivers.backlight.ScreenTimeoutController
import ca.stefanm.ibus.lib.hardwareDrivers.keyboard.HardwareKeyboardRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import javax.inject.Inject
import javax.inject.Provider


@ApplicationScope
class WindowManager @Inject constructor(
    private val loadingWindow: Provider<LoadingWindow>,
    private val hmiWindow : MenuWindow,
    private val configurablePlatform: ConfigurablePlatform,
    private val configurationStorage: ConfigurationStorage,
    private val navigatorMapScreenListener: NavigatorMapScreenListener,
    private val crashHandler: HmiCrashHandler,
    private val displayMetricsRepository: DisplayMetricsRepository,
    private val hardwareKeyboardRepository: HardwareKeyboardRepository,
    private val hardwareVolumeController: HardwareVolumeController,
    private val screenTimeoutController: ScreenTimeoutController,
) {

    companion object {
        val DEFAULT_SIZE = DpSize(800.dp, 468.dp)

        val DEFAULT_DEBUG_WINDOW_SIZE = DpSize(1024.dp, 768.dp)
    }

    interface E39Window {
        val title : String
        val size : DpSize

        val tag : Any

        val defaultPosition : DefaultPosition

        enum class DefaultPosition {
            OVER_MAIN,
            ANYWHERE,
            CENTER
        }

        fun content() : @Composable WindowScope.() -> Unit
    }

    data class HmiWindowState(
        val isHmiWindowOpen : Boolean = false
    )

    data class SystemWindowState(
        val openDebugWindows : SnapshotStateList<E39Window> = mutableStateListOf()
    ) {

        fun findWindowByTag(tag : Any) : E39Window? {
            return openDebugWindows.find { it.tag == tag }
        }

        fun closeWindow(e39Window: E39Window) {
            openDebugWindows.remove(e39Window)
        }

        fun openWindow(e39Window: E39Window) {
            with (openDebugWindows) {
                if (!contains(e39Window)) {
                    add(e39Window)
                }
            }
        }
    }

    private val runningApplicationScope = MutableStateFlow<androidx.compose.ui.window.ApplicationScope?>(null)
    private val hmiWindowState = MutableStateFlow(HmiWindowState())
    private val windowManagerState = MutableStateFlow(SystemWindowState())


    fun exitApplication() {
        runningApplicationScope.value?.exitApplication()
    }

    //Invoke from Main
    @OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
    fun runApplication() = application {
        // Currently we use Swing's menu under the hood, so we need to set this property to change the look and feel of the menu on Windows/Linux
        System.setProperty("skiko.rendering.laf.global", "true")

        runningApplicationScope.value = this

        val systemWindowState = produceState(SystemWindowState()) {
            windowManagerState.collect { value = it }
        }

        val hmiWindowState = produceState(HmiWindowState()) {
            hmiWindowState.collect { value = it }
        }


        val kiosk = E39Config.WindowManagerConfig.isKiosk(configurationStorage.config)
        val kioskScreenSize = remember(kiosk) {
            if (!kiosk) null
            else runCatching {
                val dim = Toolkit.getDefaultToolkit().screenSize
                if (dim.width > 0 && dim.height > 0) DpSize(dim.width.dp, dim.height.dp) else null
            }.getOrNull()
        }

        // #78: on a crash, the error screen instead of the HMI window (and of Compose's error dialog).
        val crash by crashHandler.crash.collectAsState()
        crash?.let { ErrorScreen(crashHandler, it) }

        val mainWindowState = rememberWindowState(
            position = if (kiosk) WindowPosition(0.dp, 0.dp) else WindowPosition.PlatformDefault,
            size = kioskScreenSize ?: DEFAULT_SIZE,
            placement = if (kiosk) {
                WindowPlacement.Maximized
            } else {
                WindowPlacement.Floating
            }
        )


        CompositionLocalProvider(
            LocalWindowExceptionHandlerFactory provides crashHandler.exceptionHandlerFactory(HmiCrashHandler.CrashedWindow.LOADING)
        ) {
            Window(
                title = "BMW E39 Nav Loading",
                state = mainWindowState,
                onCloseRequest = {
                    configurablePlatform.stop()
                    exitApplication()
                },
                // JWM refuses to maximize a window whose WM_NORMAL_HINTS locks min==max
                // (resizable = false). Undecorated kiosk windows have no borders to drag anyway.
                resizable = kiosk,
                // In kiosk mode, hide LoadingWindow once the HMI window is open so JWM cannot
                // stack or focus LoadingWindow on top of the HMI (and to free its Skia surface
                // on 512 MB CardputerZero). On dev laptops, keep LoadingWindow visible for MenuBar.
                visible = !(kiosk && hmiWindowState.value.isHmiWindowOpen && crash == null),
                undecorated = kiosk
            ) {
                loadingWindow.get().contents()()
            }
        }



        if (hmiWindowState.value.isHmiWindowOpen && crash == null) {
            val displayMetrics by displayMetricsRepository.metrics.collectAsState()
            val hmiComposeWindowState = rememberWindowState(
                position = if (kiosk) {
                    WindowPosition(0.dp, 0.dp)
                } else {
                    mainWindowState.position.let {
                        if (configurationStorage.config[E39Config.WindowManagerConfig.hmiShiftRight]) {
                            //This blows up on Matthias' machine, and I'm not sure why yet.
                            //> Task :run
                            //Exception in thread "main" java.lang.IllegalArgumentException: Cannot round NaN value.
                            //at kotlin.math.MathKt__MathJVMKt.roundToInt(MathJVM.kt:1132)
                            //at androidx.compose.ui.util.Windows_desktopKt.setPositionSafely(Windows.desktop.kt:102)
                            //at androidx.compose.ui.util.Windows_desktopKt.setPositionSafely(Windows.desktop.kt:57)
                            //at
                            WindowPosition(it.x + 900.dp, it.y)
                        } else {
                            it
                        }
                    }
                },
                size = kioskScreenSize ?: displayMetrics.windowSize,
                placement = if (kiosk) {
                    WindowPlacement.Maximized
                } else {
                    WindowPlacement.Floating
                }
            )
            CompositionLocalProvider(
                LocalWindowExceptionHandlerFactory provides crashHandler.exceptionHandlerFactory(HmiCrashHandler.CrashedWindow.HMI)
            ) {
                Window(
                    state = hmiComposeWindowState,
                    title = "E39 Menu",
                    undecorated = kiosk,
                    // Allow WM maximize on JWM in kiosk mode (undecorated has no user drag handles).
                    resizable = true,
                    alwaysOnTop = true,
                    enabled = true,
                    onPreviewKeyEvent = { keyEvent ->
                        if (keyEvent.type == KeyEventType.KeyDown) {
                            if (screenTimeoutController.onUserKeyOrPointerActivity()) {
                                return@Window true
                            }
                            val volumeAction = HardwareVolumeController.mapComposeKey(keyEvent.key)
                            if (volumeAction != null) {
                                hardwareVolumeController.dispatchKeyAsync(volumeAction)
                                return@Window true
                            }
                            val brightnessAction = ScreenTimeoutController.mapComposeKey(keyEvent.key)
                            if (brightnessAction != null) {
                                screenTimeoutController.dispatchBrightnessKeyAsync(brightnessAction)
                                return@Window true
                            }
                        }
                        false
                    },
                    onCloseRequest = {
                        closeHmiMainWindow()
                    }
                ) {
                    // Compensate for WM titlebar & border insets on floating desktop windows so the
                    // inner HMI content area matches displayMetrics.windowSize exactly (e.g. KWin's
                    // 52 px titlebar on a scaled X11 desktop would otherwise steal 60 px of height).
                    // On X11/KWin, `_NET_FRAME_EXTENTS` often arrives asynchronously after
                    // `componentShown`, shrinking `contentPane` without firing `componentResized`
                    // on the top-level `window`, so observe both `window` and `window.contentPane`
                    // plus `windowOpened` and a brief post-map settle check.
                    var frameInsets by remember {
                        mutableStateOf(window.insets.let { Insets(it.top, it.left, it.bottom, it.right) })
                    }
                    var insetSyncGeneration by remember { mutableStateOf(0) }

                    fun syncFrameInsets() {
                        val current = window.insets
                        if (current != frameInsets) {
                            frameInsets = Insets(current.top, current.left, current.bottom, current.right)
                        }
                    }

                    DisposableEffect(window) {
                        val componentListener = object : ComponentAdapter() {
                            override fun componentResized(e: ComponentEvent?) {
                                syncFrameInsets()
                            }
                            override fun componentShown(e: ComponentEvent?) {
                                syncFrameInsets()
                                if (kiosk) {
                                    window.toFront()
                                    window.requestFocus()
                                }
                            }
                        }
                        val windowListener = object : WindowAdapter() {
                            override fun windowOpened(e: WindowEvent?) {
                                syncFrameInsets()
                                insetSyncGeneration += 1
                            }
                        }
                        val contentPane = window.contentPane
                        window.addComponentListener(componentListener)
                        contentPane?.addComponentListener(componentListener)
                        window.addWindowListener(windowListener)
                        if (kiosk) {
                            window.toFront()
                            window.requestFocus()
                        }
                        onDispose {
                            window.removeComponentListener(componentListener)
                            contentPane?.removeComponentListener(componentListener)
                            window.removeWindowListener(windowListener)
                        }
                    }
                    // Catch delayed X11 `_NET_FRAME_EXTENTS` delivery right after window mapping.
                    LaunchedEffect(window, kiosk) {
                        if (!kiosk) {
                            for (waitMs in listOf(30L, 80L, 160L, 300L)) {
                                delay(waitMs)
                                syncFrameInsets()
                                val pane = window.contentPane
                                val targetW = displayMetricsRepository.metrics.value.windowSize.width.value.roundToInt()
                                val targetH = displayMetricsRepository.metrics.value.windowSize.height.value.roundToInt()
                                if (pane != null && (pane.width != targetW || pane.height != targetH)) {
                                    insetSyncGeneration += 1
                                } else if (frameInsets.top > 0 || frameInsets.left > 0 || frameInsets.bottom > 0 || frameInsets.right > 0) {
                                    break
                                }
                            }
                        }
                    }
                    // Route physical keyboard events aimed at the HMI window (whether focus is on
                    // SkiaLayer during normal navigation or on the ComposeWindow frame while
                    // OskKeyListener is active) without intercepting debug or loading windows (#147).
                    DisposableEffect(window) {
                        val focusManager = KeyboardFocusManager.getCurrentKeyboardFocusManager()
                        val dispatcher = KeyEventDispatcher { keyEvent ->
                            val targetWindow = (keyEvent.component as? AwtWindow)
                                ?: SwingUtilities.getWindowAncestor(keyEvent.component)
                            if (targetWindow !== window) return@KeyEventDispatcher false
                            when (keyEvent.id) {
                                KeyEvent.KEY_PRESSED -> {
                                    if (screenTimeoutController.onUserKeyOrPointerActivity()) {
                                        keyEvent.consume()
                                        return@KeyEventDispatcher true
                                    }
                                    hardwareKeyboardRepository.handleAwtKeyEvent(keyEvent, pressed = true)
                                }
                                KeyEvent.KEY_RELEASED -> hardwareKeyboardRepository.handleAwtKeyEvent(keyEvent, pressed = false)
                                else -> false
                            }
                        }
                        focusManager.addKeyEventDispatcher(dispatcher)
                        onDispose { focusManager.removeKeyEventDispatcher(dispatcher) }
                    }
                    LaunchedEffect(displayMetrics.windowSize, frameInsets, kiosk, insetSyncGeneration) {
                        if (!kiosk) {
                            val outerW = displayMetrics.windowSize.width + (frameInsets.left + frameInsets.right).dp
                            val outerH = displayMetrics.windowSize.height + (frameInsets.top + frameInsets.bottom).dp
                            hmiComposeWindowState.size = DpSize(width = outerW, height = outerH)
                            // If KWin discarded a pre-map setSize while hmiComposeWindowState.size
                            // already held the target value, re-apply on the AWT frame directly.
                            val desiredOuterW = outerW.value.roundToInt()
                            val desiredOuterH = outerH.value.roundToInt()
                            if (window.isShowing && (window.width != desiredOuterW || window.height != desiredOuterH)) {
                                SwingUtilities.invokeLater {
                                    window.setSize(desiredOuterW, desiredOuterH)
                                    window.revalidate()
                                }
                            }
                        }
                    }

                    //1F means fully bright (because white on black in calibration)
                    val tint = configurationStorage.config[E39Config.WindowManagerConfig.brightnessCompensation]

                    Box {
                        // HMI Navigator Debug's "Crash the HMI".
                        val crashRequested by crashHandler.crashRequested.collectAsState()
                        if (crashRequested) crashHandler.throwIfRequested()
                        hmiWindow.content()()
                        // TODO don't do this once the board is fixed and we don't need tint.
                        val isOnMapScreen by navigatorMapScreenListener.isOnMapScreenFlow().collectAsState(false)
                        val isOnColorTest by navigatorMapScreenListener.isOnDisplayColorTestScreenFlow().collectAsState(false)
                        val calculatedTint = if (isOnColorTest) {
                            0F
                        } else if (tint < 0.1F) tint else if (!isOnMapScreen) {
                            tint
                        } else {
                            (tint + 0.3F).coerceIn(0.5F, 0.95F)
                        }
                        Box(Modifier.fillMaxSize().background(
                            color = Color(0F, 0F, 0F, calculatedTint)
                        ))
                    }
                }
            }
        }

        for (window in systemWindowState.value.openDebugWindows) {
            key(window) {
                Window(
                    title = window.title,
                    state = rememberWindowState(
                        size = window.size
                    ),
                    onCloseRequest = {
                        systemWindowState.value.closeWindow(window)
                    }
                ) {
                    window.content().invoke(this)
                }
            }
        }
    }

    fun openHmiMainWindow() {
        hmiWindowState.value = hmiWindowState.value.copy(isHmiWindowOpen = true)
    }

    fun closeHmiMainWindow() {
        hmiWindowState.value = hmiWindowState.value.copy(isHmiWindowOpen = false)
    }

    fun openDebugWindow(debugWindow: E39Window) {
        windowManagerState.value.openWindow(debugWindow)
    }

    /** As the window's close button does. */
    fun closeDebugWindow(debugWindow: E39Window) {
        windowManagerState.value.closeWindow(debugWindow)
    }
}