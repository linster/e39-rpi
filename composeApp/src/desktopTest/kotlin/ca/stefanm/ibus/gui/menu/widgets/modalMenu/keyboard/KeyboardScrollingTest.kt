@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package ca.stefanm.ibus.gui.menu.widgets.modalMenu.keyboard

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Density
import androidx.compose.ui.use
import ca.stefanm.ibus.car.bordmonitor.input.InputEvent
import ca.stefanm.ibus.configuration.CarPlatformConfiguration.MachineType
import ca.stefanm.ibus.gui.menu.display.DisplayMetrics
import ca.stefanm.ibus.gui.menu.display.DisplayProfile
import ca.stefanm.ibus.gui.menu.display.LocalDisplayMetrics
import ca.stefanm.ibus.gui.menu.widgets.knobListener.KnobListenerService
import ca.stefanm.ibus.gui.menu.widgets.knobListener.KnobListenerServiceIdentifier
import ca.stefanm.ibus.gui.menu.widgets.themes.ThemeWrapper
import ca.stefanm.ibus.gui.menu.widgets.themes.Themes
import ca.stefanm.ibus.lib.hardwareDrivers.keyboard.HardwareKeyDispatchResult
import ca.stefanm.ibus.lib.hardwareDrivers.keyboard.HardwareKeyEvent
import ca.stefanm.ibus.lib.hardwareDrivers.keyboard.HardwareKeyboardRepository
import ca.stefanm.ibus.lib.hardwareDrivers.keyboard.KeyboardModifierState
import ca.stefanm.ibus.lib.logging.SilentLogger
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.jetbrains.skia.EncodedImageFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import javax.inject.Provider

internal class KeyboardScrollingTest {

    // --- Pure scroll & multiline cursor math ---------------------------------

    @Test
    fun computeScrollOffsetKeepsTargetVisibleWithoutJitter() {
        // Fits entirely -> 0
        assertEquals(0, computeScrollOffsetToKeepVisible(40f, 42f, 0, 200, 0, 24f))

        // Target beyond right margin -> scroll right
        val scrolledRight = computeScrollOffsetToKeepVisible(
            targetStart = 210f,
            targetEnd = 212f,
            currentScroll = 0,
            viewportSize = 200,
            maxScroll = 150,
            margin = 24f,
        )
        assertEquals(36, scrolledRight)

        // Target well inside safe zone -> stays unchanged (no jitter)
        assertEquals(
            100,
            computeScrollOffsetToKeepVisible(
                targetStart = 180f,
                targetEnd = 182f,
                currentScroll = 100,
                viewportSize = 200,
                maxScroll = 150,
                margin = 24f,
            ),
        )

        // Target moved past left margin -> scroll back left
        assertEquals(
            86,
            computeScrollOffsetToKeepVisible(
                targetStart = 110f,
                targetEnd = 112f,
                currentScroll = 100,
                viewportSize = 200,
                maxScroll = 150,
                margin = 24f,
            ),
        )

        // HOME -> clamps to 0; END -> clamps to maxScroll
        assertEquals(0, computeScrollOffsetToKeepVisible(0f, 2f, 150, 200, 150, 24f))
        assertEquals(150, computeScrollOffsetToKeepVisible(348f, 350f, 0, 200, 150, 24f))

        // Narrow viewport where margin * 2 > viewportSize does not oscillate
        assertEquals(
            50,
            computeScrollOffsetToKeepVisible(
                targetStart = 50f,
                targetEnd = 70f,
                currentScroll = 0,
                viewportSize = 20,
                maxScroll = 100,
                margin = 40f,
            ),
        )
    }

    @Test
    fun moveCursorVerticallyPreservesColumnAndClampsAcrossLines() {
        val text = "hello world\nabc\n\n12345"
        // Line 0: [0..11) "hello world"
        // Line 1: [12..15) "abc"
        // Line 2: [16..16) ""
        // Line 3: [17..22) "12345"

        // Down from col 7 on line 0 -> clamped to end of line 1 ("abc", idx 15)
        assertEquals(15, moveCursorVertically(text, 7, +1))
        // Down from line 1 col 2 (idx 14) -> empty line 2 (idx 16)
        assertEquals(16, moveCursorVertically(text, 14, +1))
        // Down from empty line 2 (idx 16) -> line 3 col 0 (idx 17)
        assertEquals(17, moveCursorVertically(text, 16, +1))
        // Down on last line -> text.length
        assertEquals(text.length, moveCursorVertically(text, 19, +1))

        // Up from line 3 col 4 (idx 21) -> empty line 2 (idx 16)
        assertEquals(16, moveCursorVertically(text, 21, -1))
        // Up from line 1 col 2 (idx 14) -> line 0 col 2 (idx 2)
        assertEquals(2, moveCursorVertically(text, 14, -1))
        // Up on first line -> 0
        assertEquals(0, moveCursorVertically(text, 5, -1))
        // Empty string stays 0
        assertEquals(0, moveCursorVertically("", 0, -1))
        assertEquals(0, moveCursorVertically("", 0, +1))
    }

    // --- Headless Compose scroll & visual render verification ----------------

    private val screenshotDir = File("build/ui-screenshots/pr-81")

    private fun saveFrame(scene: ImageComposeScene, name: String) {
        scene.render()
        val bytes = scene.render().encodeToData(EncodedImageFormat.PNG)?.bytes
            ?: error("Failed to encode PNG $name")
        assertTrue("PNG $name should be non-empty", bytes.size > 512)
        screenshotDir.mkdirs()
        File(screenshotDir, name).writeBytes(bytes)
    }

    private fun markSelected(
        rows: List<List<QwertyKeyDefinition>>,
        selectedRow: Int,
        selectedCol: Int,
    ): List<List<QwertyKeyDefinition>> = rows.mapIndexed { r, row ->
        row.mapIndexed { c, key -> key.copy(isSelected = r == selectedRow && c == selectedCol) }
    }

    @Test
    fun rotaryOskTextBoxAutoScrollsWithCursorAcrossFullAndTelephoneLayouts() {
        val longText = "https://matrix.home.esquilax.dev/room/e39-bmw-hmi"
        var text by mutableStateOf(longText)
        var cursor by mutableStateOf(longText.length)
        val textScrollState = ScrollState(0)
        val rowsScrollState = ScrollState(0)

        ImageComposeScene(width = 800, height = 468, density = Density(2f)) {
            CompositionLocalProvider(ThemeWrapper.ThemeHandle provides Themes.BmwBlue.theme) {
                Box(Modifier.fillMaxSize().background(Color(0xFF0A1428))) {
                    KeyboardViews.KeyboardPane(scrollable = false) {
                        KeyboardViews.KeyboardLayout(
                            enteredText = text,
                            cursorPosition = cursor,
                            rows = markSelected(qwertyKeyboardByRow, 0, 0),
                            isUpperCase = false,
                            centerShortRows = true,
                            onKeyClick = {},
                            textScrollState = textScrollState,
                            rowsScrollState = rowsScrollState,
                        )
                    }
                }
            }
        }.use { scene ->
            repeat(4) { scene.render() }
            assertTrue("Expected long text to overflow text box", textScrollState.maxValue > 0)
            assertEquals("Expected scroll to reach right end at cursor == text.length", textScrollState.maxValue, textScrollState.value)
            assertEquals("E39 400x234 should fit all 5 QWERTY rows without vertical scroll", 0, rowsScrollState.maxValue)
            saveFrame(scene, "01-e39-full-scrolled-right.png")

            // Move cursor to Home (0) -> scroll returns to 0
            cursor = 0
            repeat(4) { scene.render() }
            assertEquals("Expected Home cursor to scroll back to start", 0, textScrollState.value)
            saveFrame(scene, "02-e39-full-scrolled-home.png")

            // Move cursor to middle -> scroll advances partway
            cursor = longText.length / 2
            repeat(4) { scene.render() }
            assertTrue(
                "Expected mid-string cursor to keep text scrolled in range (value=${textScrollState.value}, max=${textScrollState.maxValue})",
                textScrollState.value in 0..textScrollState.maxValue,
            )

            // Move cursor back to End -> scroll reaches maxValue again
            cursor = longText.length
            repeat(4) { scene.render() }
            assertEquals(textScrollState.maxValue, textScrollState.value)
        }

        // Telephone layout with long international number + extension + pauses
        val longPhone = "+1 (555) 867-5309 ext. 424299 #1234567890"
        val phoneRows = listOf(
            listOf(
                QwertyKeyDefinition("1", "", keySize = QwertyKeyDefinition.KeySize.CAPSLOCK, isSelected = true),
                QwertyKeyDefinition("2", "ABC", keySize = QwertyKeyDefinition.KeySize.CAPSLOCK),
                QwertyKeyDefinition("3", "DEF", keySize = QwertyKeyDefinition.KeySize.CAPSLOCK),
                QwertyKeyDefinition(CancelLabel, CancelLabel, keySize = QwertyKeyDefinition.KeySize.CAPSLOCK),
            ),
            listOf(
                QwertyKeyDefinition("4", "GHI", keySize = QwertyKeyDefinition.KeySize.CAPSLOCK),
                QwertyKeyDefinition("5", "JKL", keySize = QwertyKeyDefinition.KeySize.CAPSLOCK),
                QwertyKeyDefinition("6", "MNO", keySize = QwertyKeyDefinition.KeySize.CAPSLOCK),
                QwertyKeyDefinition(LeftArrowLabel, LeftArrowLabel, keySize = QwertyKeyDefinition.KeySize.CAPSLOCK),
            ),
            listOf(
                QwertyKeyDefinition("7", "PQRS", keySize = QwertyKeyDefinition.KeySize.CAPSLOCK),
                QwertyKeyDefinition("8", "TUV", keySize = QwertyKeyDefinition.KeySize.CAPSLOCK),
                QwertyKeyDefinition("9", "WXYZ", keySize = QwertyKeyDefinition.KeySize.CAPSLOCK),
                QwertyKeyDefinition(RightArrowLabel, RightArrowLabel, keySize = QwertyKeyDefinition.KeySize.CAPSLOCK),
            ),
            listOf(
                QwertyKeyDefinition("*", "", keySize = QwertyKeyDefinition.KeySize.CAPSLOCK),
                QwertyKeyDefinition("0", "+", keySize = QwertyKeyDefinition.KeySize.CAPSLOCK),
                QwertyKeyDefinition("#", "", keySize = QwertyKeyDefinition.KeySize.CAPSLOCK),
                QwertyKeyDefinition(ReturnLabel, ReturnLabel, keySize = QwertyKeyDefinition.KeySize.CAPSLOCK),
            ),
            listOf(
                QwertyKeyDefinition("Letters", "Letters", keySize = QwertyKeyDefinition.KeySize.LEFT_SHIFT),
            ),
        )
        val phoneScrollState = ScrollState(0)
        ImageComposeScene(width = 800, height = 468, density = Density(2f)) {
            CompositionLocalProvider(ThemeWrapper.ThemeHandle provides Themes.BmwBlue.theme) {
                Box(Modifier.fillMaxSize().background(Color(0xFF0A1428))) {
                    KeyboardViews.KeyboardPane(scrollable = false) {
                        KeyboardViews.KeyboardLayout(
                            enteredText = longPhone,
                            cursorPosition = longPhone.length,
                            rows = phoneRows,
                            isUpperCase = false,
                            centerShortRows = false,
                            onKeyClick = {},
                            textScrollState = phoneScrollState,
                        )
                    }
                }
            }
        }.use { scene ->
            repeat(4) { scene.render() }
            assertTrue("Expected long phone string to scroll", phoneScrollState.maxValue > 0)
            assertEquals(phoneScrollState.maxValue, phoneScrollState.value)
            saveFrame(scene, "03-e39-telephone-scrolled.png")
        }
    }

    @Test
    fun rotaryOskKeyRowsScrollVerticallyWithKnobSelectionWhileTextBoxStaysPinned() {
        var selectedRow by mutableStateOf(0)
        val textScrollState = ScrollState(0)
        val rowsScrollState = ScrollState(0)

        // Short logical height (110 dp -> paneMaxHeight = 93.5 dp) forces vertical scrolling of the 5 QWERTY rows
        ImageComposeScene(width = 800, height = 220, density = Density(2f)) {
            CompositionLocalProvider(ThemeWrapper.ThemeHandle provides Themes.BmwBlue.theme) {
                Box(Modifier.fillMaxSize().background(Color(0xFF0A1428))) {
                    KeyboardViews.KeyboardPane(scrollable = false) {
                        KeyboardViews.KeyboardLayout(
                            enteredText = "Pinned text box",
                            cursorPosition = 15,
                            rows = markSelected(qwertyKeyboardByRow, selectedRow, 0),
                            isUpperCase = false,
                            centerShortRows = true,
                            onKeyClick = {},
                            textScrollState = textScrollState,
                            rowsScrollState = rowsScrollState,
                        )
                    }
                }
            }
        }.use { scene ->
            repeat(4) { scene.render() }
            assertTrue("Expected key rows to overflow vertically on short viewport", rowsScrollState.maxValue > 0)
            assertEquals("Row 0 selected -> scroll at top", 0, rowsScrollState.value)
            saveFrame(scene, "04-short-viewport-row0-top.png")

            // Move knob selection down to bottom row (row 4: Space / Cancel)
            selectedRow = 4
            repeat(4) { scene.render() }
            assertEquals(
                "Row 4 selected -> scroll should reach bottom (maxValue)",
                rowsScrollState.maxValue,
                rowsScrollState.value,
            )
            saveFrame(scene, "05-short-viewport-row4-bottom.png")

            // Wrap knob selection back up to row 0
            selectedRow = 0
            repeat(4) { scene.render() }
            assertEquals("Wrapping back to row 0 should scroll back to top", 0, rowsScrollState.value)
        }
    }

    @Test
    fun rotaryOskKeyRowsScrollThroughRealKnobEvents() {
        val inputEvents = MutableSharedFlow<InputEvent>(extraBufferCapacity = 64)
        lateinit var knob: KnobListenerService
        val id = KnobListenerServiceIdentifier(Provider { knob }, Provider { knob }, Provider { knob })
        knob = KnobListenerService(inputEvents, id, SilentLogger)

        val rowsScrollState = ScrollState(0)
        // Number of keys in rows 0..3 so turning right by that many clicks lands on row 4 (Spacebar)
        val clicksToRow4 = qwertyKeyboardByRow.take(4).sumOf { it.size }
        val totalKeys = qwertyKeyboardByRow.sumOf { it.size }

        ImageComposeScene(width = 800, height = 220, density = Density(2f)) {
            CompositionLocalProvider(ThemeWrapper.ThemeHandle provides Themes.BmwBlue.theme) {
                Box(Modifier.fillMaxSize().background(Color(0xFF0A1428))) {
                    KeyboardViews.KeyboardPane(scrollable = false) {
                        StateManagedKeyboard(preFilled = "Knob scroll", onTextEntered = {}, closeWithoutEntry = {}) {
                            RowBasedKeyboard(knob, qwertyKeyboardByRow) {
                                KeyboardViews.KeyboardLayout(
                                    enteredText = enteredText.value,
                                    cursorPosition = cursorPosition.value,
                                    rows = scrollableKeysPartitionedByRow,
                                    isUpperCase = isModifierCapitalized.value,
                                    centerShortRows = true,
                                    onKeyClick = { key -> key.onSelected() },
                                    rowsScrollState = rowsScrollState,
                                )
                            }
                        }
                    }
                }
            }
        }.use { scene ->
            repeat(4) { scene.render() }
            assertTrue("Expected vertical overflow on short viewport", rowsScrollState.maxValue > 0)
            assertEquals("Initial knob selection on row 0 -> top", 0, rowsScrollState.value)

            // Emit real NavKnobTurned events all the way to row 4
            assertTrue(inputEvents.tryEmit(InputEvent.NavKnobTurned(clicksToRow4, InputEvent.NavKnobTurned.Direction.RIGHT)))
            repeat(4) { scene.render() }
            assertEquals(
                "Real knob turns to row 4 should scroll key grid to bottom",
                rowsScrollState.maxValue,
                rowsScrollState.value,
            )

            // Turn remaining keys to wrap back to row 0
            val clicksToWrap = totalKeys - clicksToRow4
            assertTrue(inputEvents.tryEmit(InputEvent.NavKnobTurned(clicksToWrap, InputEvent.NavKnobTurned.Direction.RIGHT)))
            repeat(4) { scene.render() }
            assertEquals("Wrapping around via knob should scroll back to top", 0, rowsScrollState.value)
        }
    }

    @Test
    fun cursorTextBoxHandlesTrailingSpacesAndClear() {
        val baseText = "https://matrix.home.esquilax.dev/room/e39-bmw-hmi"
        var text by mutableStateOf(baseText)
        var cursor by mutableStateOf(baseText.length)
        val scrollState = ScrollState(0)

        ImageComposeScene(width = 600, height = 100, density = Density(2f)) {
            CompositionLocalProvider(ThemeWrapper.ThemeHandle provides Themes.BmwBlue.theme) {
                Box(Modifier.fillMaxSize().background(Color(0xFF0A1428))) {
                    KeyboardViews.CursorTextBoxViewer(
                        pendingText = text,
                        cursorAfterIndex = cursor,
                        scrollState = scrollState,
                    )
                }
            }
        }.use { scene ->
            repeat(4) { scene.render() }
            val scrollBeforeSpaces = scrollState.value
            val maxBeforeSpaces = scrollState.maxValue
            assertTrue("Expected base text to overflow 300dp box", maxBeforeSpaces > 0)
            assertEquals(maxBeforeSpaces, scrollBeforeSpaces)

            // Appending trailing spaces must extend maxValue and advance scroll with the caret
            val withSpaces = "$baseText      "
            text = withSpaces
            cursor = withSpaces.length
            repeat(4) { scene.render() }
            assertTrue(
                "Expected trailing spaces to increase maxValue ($maxBeforeSpaces -> ${scrollState.maxValue})",
                scrollState.maxValue > maxBeforeSpaces,
            )
            assertTrue(
                "Expected scroll to advance past trailing spaces ($scrollBeforeSpaces -> ${scrollState.value})",
                scrollState.value > scrollBeforeSpaces,
            )

            // Clearing text back to empty must reset scroll cleanly to 0 without error
            text = ""
            cursor = 0
            repeat(4) { scene.render() }
            assertEquals(0, scrollState.maxValue)
            assertEquals(0, scrollState.value)
        }
    }

    @Test
    fun rowBasedKeyboardHandlesMoreThanFiveRowsWithoutCrashing() {
        lateinit var knob: KnobListenerService
        val id = KnobListenerServiceIdentifier(Provider { knob }, Provider { knob }, Provider { knob })
        knob = KnobListenerService(MutableSharedFlow(), id, SilentLogger)

        val sixRows = (1..6).map { rowNum ->
            listOf(QwertyKeyDefinition("R$rowNum"))
        }
        var partitionedRowCount = 0

        ImageComposeScene(width = 400, height = 300, density = Density(1f)) {
            CompositionLocalProvider(ThemeWrapper.ThemeHandle provides Themes.BmwBlue.theme) {
                StateManagedKeyboard(onTextEntered = {}, closeWithoutEntry = {}) {
                    RowBasedKeyboard(knob, sixRows) {
                        partitionedRowCount = scrollableKeysPartitionedByRow.size
                    }
                }
            }
        }.use { scene ->
            scene.render()
            assertEquals(6, partitionedRowCount)
        }
    }

    @Test
    fun cardputerPhysicalKeyboardPaneScrollsViewportRelativelyOnCompactAndWide() {
        val fakeRepo = FakeHardwareKeyboardRepository(MachineType.CARDPUTER_ZERO)

        // 1. Wide HDMI_1080P: short text must NOT scroll prematurely (regression for raw 80px offset)
        val wideMetrics = DisplayMetrics.resolve(DisplayProfile.HDMI_1080P, 1920 to 1080, devZoom = 1.0f, isKiosk = true)
        val wideShortScroll = ScrollState(0)
        ImageComposeScene(width = 1920, height = 1080, density = Density(wideMetrics.effectiveDensityScale)) {
            CompositionLocalProvider(
                ThemeWrapper.ThemeHandle provides Themes.BmwBlue.theme,
                LocalDisplayMetrics provides wideMetrics,
            ) {
                Box(Modifier.fillMaxSize().background(Color(0xFF0A1428))) {
                    CardputerPhysicalKeyboardPane(
                        type = Keyboard.KeyboardType.FULL,
                        prefilled = "hello world",
                        prompt = "Search",
                        multiline = false,
                        hardwareKeyboardRepository = fakeRepo,
                        onTextEntered = {},
                        closeWithoutEntry = {},
                        horizontalScrollState = wideShortScroll,
                    )
                }
            }
        }.use { scene ->
            repeat(4) { scene.render() }
            assertEquals(0, wideShortScroll.maxValue)
            assertEquals(0, wideShortScroll.value)
        }

        // 2. Compact CardputerZero (320x170, logical 426.7dp wide): long single-line text scrolls right & back to Home
        val compactMetrics = DisplayMetrics.resolve(DisplayProfile.CARDPUTER_ZERO, 320 to 170, devZoom = 2.0f, isKiosk = false)
        val compactHScroll = ScrollState(0)
        val longLine = "https://dripfeed.home.esquilax.dev/feeds/bmw-e39-rpi/articles/2026/keyboard-scrolling-test"
        ImageComposeScene(
            width = 640,
            height = 340,
            density = Density(compactMetrics.effectiveDensityScale),
        ) {
            CompositionLocalProvider(
                ThemeWrapper.ThemeHandle provides Themes.BmwBlue.theme,
                LocalDisplayMetrics provides compactMetrics,
            ) {
                Box(Modifier.fillMaxSize().background(Color(0xFF0A1428))) {
                    CardputerPhysicalKeyboardPane(
                        type = Keyboard.KeyboardType.FULL,
                        prefilled = longLine,
                        prompt = "URL",
                        multiline = false,
                        hardwareKeyboardRepository = fakeRepo,
                        onTextEntered = {},
                        closeWithoutEntry = {},
                        horizontalScrollState = compactHScroll,
                    )
                }
            }
        }.use { scene ->
            repeat(4) { scene.render() }
            assertTrue("Expected compact single-line text to overflow", compactHScroll.maxValue > 0)
            assertEquals(compactHScroll.maxValue, compactHScroll.value)
            saveFrame(scene, "06-cardputer-singleline-scrolled-right.png")

            fakeRepo.sendKey("HOME")
            repeat(4) { scene.render() }
            assertEquals(0, compactHScroll.value)
            saveFrame(scene, "07-cardputer-singleline-scrolled-home.png")
        }

        // 3. Compact CardputerZero multiline: tall text scrolls down, UP arrows scroll back to top
        val compactVScroll = ScrollState(0)
        val multilineText = (1..8).joinToString("\n") { "Note line $it: check cooling fan" }
        ImageComposeScene(
            width = 640,
            height = 340,
            density = Density(compactMetrics.effectiveDensityScale),
        ) {
            CompositionLocalProvider(
                ThemeWrapper.ThemeHandle provides Themes.BmwBlue.theme,
                LocalDisplayMetrics provides compactMetrics,
            ) {
                Box(Modifier.fillMaxSize().background(Color(0xFF0A1428))) {
                    CardputerPhysicalKeyboardPane(
                        type = Keyboard.KeyboardType.FULL,
                        prefilled = multilineText,
                        prompt = "Multiline Notes",
                        multiline = true,
                        hardwareKeyboardRepository = fakeRepo,
                        onTextEntered = {},
                        closeWithoutEntry = {},
                        verticalScrollState = compactVScroll,
                    )
                }
            }
        }.use { scene ->
            repeat(4) { scene.render() }
            assertTrue("Expected 8-line note to overflow vertically", compactVScroll.maxValue > 0)
            assertEquals(compactVScroll.maxValue, compactVScroll.value)
            saveFrame(scene, "08-cardputer-multiline-scrolled-bottom.png")

            repeat(8) { fakeRepo.sendKey("UP") }
            repeat(4) { scene.render() }
            assertEquals("Pressing UP 8 times should scroll back to line 1", 0, compactVScroll.value)
            saveFrame(scene, "09-cardputer-multiline-scrolled-top.png")
        }
    }

    private class FakeHardwareKeyboardRepository(
        private val machineType: MachineType,
        initiallyConnected: Boolean = machineType.hasBuiltInPhysicalKeyboard,
    ) : HardwareKeyboardRepository {
        override val modifierState: StateFlow<KeyboardModifierState> = MutableStateFlow(KeyboardModifierState())
        override val lastKeyEvent: StateFlow<HardwareKeyEvent?> = MutableStateFlow(null)
        override val lastMappedInputEvent: StateFlow<InputEvent?> = MutableStateFlow(null)
        val connectedFlow = MutableStateFlow(initiallyConnected)
        override val isPhysicalKeyboardConnected: StateFlow<Boolean> = connectedFlow
        private var textHandler: ((HardwareKeyEvent) -> Boolean)? = null

        override fun currentMachineType(): MachineType = machineType
        override fun isKeyboardOpen(): Boolean = textHandler != null
        override fun setPhysicalKeyboardAttachedOverride(attached: Boolean?) {
            if (attached != null) connectedFlow.value = attached
        }
        override fun setModifiers(state: KeyboardModifierState) {}
        override fun toggleFn() {}
        override fun toggleSym() {}
        override fun toggleCapsLock() {}
        override fun clearModifiers() {}
        override fun handleAwtKeyEvent(event: java.awt.event.KeyEvent, pressed: Boolean): Boolean = false

        override fun registerTextInputHandler(handler: (HardwareKeyEvent) -> Boolean): () -> Unit {
            textHandler = handler
            return { if (textHandler === handler) textHandler = null }
        }

        override fun dispatchKeyEvent(event: HardwareKeyEvent): HardwareKeyDispatchResult {
            val handled = textHandler?.invoke(event) ?: false
            return HardwareKeyDispatchResult(
                consumed = handled,
                mappedInputEvent = null,
            )
        }

        override suspend fun dispatchKeyEventSuspend(event: HardwareKeyEvent): HardwareKeyDispatchResult =
            dispatchKeyEvent(event)

        fun sendKey(token: String) {
            dispatchKeyEvent(HardwareKeyEvent(keyToken = token, pressed = true))
        }
    }
}
