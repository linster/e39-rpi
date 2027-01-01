package ca.stefanm.ibus.gui.menu.widgets.modalMenu.keyboard

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import ca.stefanm.ibus.gui.menu.widgets.knobListener.KnobListenerService

internal object GridKeyboard {

    @Composable
    internal fun NumericKeyboard(
        prefilled : String = "",
        knobListenerService: KnobListenerService,
        onTextEntered: (entered: String) -> Unit,
        closeWithoutEntry: () -> Unit,
        initialCursorPosition: Int = prefilled.length,
        onDraftChanged: ((text: String, cursorPosition: Int) -> Unit)? = null,
        onSwitchToPhysicalKeyboard: (() -> Unit)? = null,
        enableAwtKeyListener: Boolean = true,
    ) {

        val firstRow = buildList {
            add(QwertyKeyDefinition("7"))
            add(QwertyKeyDefinition("8"))
            add(QwertyKeyDefinition("9"))
            add(QwertyKeyDefinition(CancelLabel, CancelLabel, keySize = QwertyKeyDefinition.KeySize.CAPSLOCK, specialTag = SpecialTags.Cancel))
            if (onSwitchToPhysicalKeyboard != null) {
                add(QwertyKeyDefinition(PhysicalKeyboardLabel, PhysicalKeyboardLabel, keySize = QwertyKeyDefinition.KeySize.BACKSPACE, specialTag = SpecialTags.SwitchToPhysicalKeyboard))
            }
        }
        val keysByRow = listOf(
            firstRow,
            listOf(
                QwertyKeyDefinition("4"),
                QwertyKeyDefinition("5"),
                QwertyKeyDefinition("6"),
                QwertyKeyDefinition(LeftArrowLabel, LeftArrowLabel, keySize = QwertyKeyDefinition.KeySize.CAPSLOCK, specialTag = SpecialTags.LeftArrow)
            ),
            listOf(
                QwertyKeyDefinition("1"),
                QwertyKeyDefinition("2"),
                QwertyKeyDefinition("3"),
                QwertyKeyDefinition(RightArrowLabel, RightArrowLabel, keySize = QwertyKeyDefinition.KeySize.CAPSLOCK, specialTag = SpecialTags.RightArrow),
                QwertyKeyDefinition(BackSpaceLabel, BackSpaceLabel, keySize = QwertyKeyDefinition.KeySize.BACKSPACE, specialTag = SpecialTags.BackSpace),
                QwertyKeyDefinition(ReturnLabel, ReturnLabel, keySize = QwertyKeyDefinition.KeySize.CAPSLOCK, specialTag = SpecialTags.Return)
            )
        )

        GridKeyboard(
            prefilled = prefilled,
            initialCursorPosition = initialCursorPosition,
            keysByRow = keysByRow,
            knobListenerService = knobListenerService,
            onTextEntered = onTextEntered,
            closeWithoutEntry = closeWithoutEntry,
            onDraftChanged = onDraftChanged,
            onSwitchToPhysicalKeyboard = onSwitchToPhysicalKeyboard,
            enableAwtKeyListener = enableAwtKeyListener,
        )
    }

    @Composable
    internal fun TelephoneKeyboard(
        prefilled : String = "",
        knobListenerService: KnobListenerService,
        onTextEntered: (entered: String) -> Unit,
        closeWithoutEntry: () -> Unit,
        initialCursorPosition: Int = prefilled.length,
        onDraftChanged: ((text: String, cursorPosition: Int) -> Unit)? = null,
        onSwitchToPhysicalKeyboard: (() -> Unit)? = null,
        enableAwtKeyListener: Boolean = true,
    ) {

        val lastRow = buildList {
            add(QwertyKeyDefinition("Letters", "Letters", keySize = QwertyKeyDefinition.KeySize.LEFT_SHIFT, specialTag = SpecialTags.Shift))
            if (onSwitchToPhysicalKeyboard != null) {
                add(QwertyKeyDefinition(PhysicalKeyboardLabel, PhysicalKeyboardLabel, keySize = QwertyKeyDefinition.KeySize.BACKSPACE, specialTag = SpecialTags.SwitchToPhysicalKeyboard))
            }
        }
        val keysByRow = listOf(
            listOf(
                QwertyKeyDefinition("1", "", isUpperCaseSelectable = false, keySize = QwertyKeyDefinition.KeySize.CAPSLOCK),
                QwertyKeyDefinition("2", "ABC", isUpperCaseSelectable = false, keySize = QwertyKeyDefinition.KeySize.CAPSLOCK),
                QwertyKeyDefinition("3", "DEF", isUpperCaseSelectable = false, keySize = QwertyKeyDefinition.KeySize.CAPSLOCK),
                QwertyKeyDefinition(CancelLabel, CancelLabel, keySize = QwertyKeyDefinition.KeySize.CAPSLOCK, specialTag = SpecialTags.Cancel)
            ),
            listOf(
                QwertyKeyDefinition("4", "GHI", isUpperCaseSelectable = false, keySize = QwertyKeyDefinition.KeySize.CAPSLOCK),
                QwertyKeyDefinition("5", "JKL", isUpperCaseSelectable = false, keySize = QwertyKeyDefinition.KeySize.CAPSLOCK),
                QwertyKeyDefinition("6", "MNO", isUpperCaseSelectable = false, keySize = QwertyKeyDefinition.KeySize.CAPSLOCK),
                QwertyKeyDefinition(LeftArrowLabel, LeftArrowLabel, keySize = QwertyKeyDefinition.KeySize.CAPSLOCK, specialTag = SpecialTags.LeftArrow)
            ),
            listOf(
                QwertyKeyDefinition("7", "PQRS", isUpperCaseSelectable = false, keySize = QwertyKeyDefinition.KeySize.CAPSLOCK),
                QwertyKeyDefinition("8", "TUV", isUpperCaseSelectable = false, keySize = QwertyKeyDefinition.KeySize.CAPSLOCK),
                QwertyKeyDefinition("9", "WXYZ", isUpperCaseSelectable = false, keySize = QwertyKeyDefinition.KeySize.CAPSLOCK),
                QwertyKeyDefinition(RightArrowLabel, RightArrowLabel, keySize = QwertyKeyDefinition.KeySize.CAPSLOCK, specialTag = SpecialTags.RightArrow)
            ),
            listOf(
                QwertyKeyDefinition("*", "", keySize = QwertyKeyDefinition.KeySize.CAPSLOCK),
                QwertyKeyDefinition("0", "+", keySize = QwertyKeyDefinition.KeySize.CAPSLOCK),
                QwertyKeyDefinition("#", "", keySize = QwertyKeyDefinition.KeySize.CAPSLOCK),
                QwertyKeyDefinition(ReturnLabel, ReturnLabel, keySize = QwertyKeyDefinition.KeySize.CAPSLOCK, specialTag = SpecialTags.Return)
            ),
            lastRow,
        )

        GridKeyboard(
            prefilled = prefilled,
            initialCursorPosition = initialCursorPosition,
            keysByRow = keysByRow,
            knobListenerService = knobListenerService,
            onTextEntered = onTextEntered,
            closeWithoutEntry = closeWithoutEntry,
            onDraftChanged = onDraftChanged,
            onSwitchToPhysicalKeyboard = onSwitchToPhysicalKeyboard,
            enableAwtKeyListener = enableAwtKeyListener,
        )
    }

    @Composable
    internal fun TimePickerKeyboard(
        prefilled : String = "",
        knobListenerService: KnobListenerService,
        onTextEntered: (entered: String) -> Unit,
        closeWithoutEntry: () -> Unit,
        initialCursorPosition: Int = prefilled.length,
        onDraftChanged: ((text: String, cursorPosition: Int) -> Unit)? = null,
        onSwitchToPhysicalKeyboard: (() -> Unit)? = null,
        enableAwtKeyListener: Boolean = true,
    ) {
        val keysByRow = buildList {
            add(listOf(
                QwertyKeyDefinition("1", "", isUpperCaseSelectable = false, keySize = QwertyKeyDefinition.KeySize.CAPSLOCK),
                QwertyKeyDefinition("2", "", isUpperCaseSelectable = false, keySize = QwertyKeyDefinition.KeySize.CAPSLOCK),
                QwertyKeyDefinition("3", "", isUpperCaseSelectable = false, keySize = QwertyKeyDefinition.KeySize.CAPSLOCK),
                QwertyKeyDefinition(":00", "", isUpperCaseSelectable = false, keySize = QwertyKeyDefinition.KeySize.CAPSLOCK),
                QwertyKeyDefinition(CancelLabel, CancelLabel, keySize = QwertyKeyDefinition.KeySize.CAPSLOCK, specialTag = SpecialTags.Cancel),
                QwertyKeyDefinition(ClearLabel, ClearLabel, keySize = QwertyKeyDefinition.KeySize.CAPSLOCK, specialTag = SpecialTags.Clear),
            ))
            add(listOf(
                QwertyKeyDefinition("4", "", isUpperCaseSelectable = false, keySize = QwertyKeyDefinition.KeySize.CAPSLOCK),
                QwertyKeyDefinition("5", "", isUpperCaseSelectable = false, keySize = QwertyKeyDefinition.KeySize.CAPSLOCK),
                QwertyKeyDefinition("6", "", isUpperCaseSelectable = false, keySize = QwertyKeyDefinition.KeySize.CAPSLOCK),
                QwertyKeyDefinition(":15", "", isUpperCaseSelectable = false, keySize = QwertyKeyDefinition.KeySize.CAPSLOCK),
                QwertyKeyDefinition(LeftArrowLabel, LeftArrowLabel, keySize = QwertyKeyDefinition.KeySize.CAPSLOCK, specialTag = SpecialTags.LeftArrow),
                QwertyKeyDefinition(" AM", "", isUpperCaseSelectable = false, keySize = QwertyKeyDefinition.KeySize.CAPSLOCK),
            ))
            add(listOf(
                QwertyKeyDefinition("7", "", isUpperCaseSelectable = false, keySize = QwertyKeyDefinition.KeySize.CAPSLOCK),
                QwertyKeyDefinition("8", "", isUpperCaseSelectable = false, keySize = QwertyKeyDefinition.KeySize.CAPSLOCK),
                QwertyKeyDefinition("9", "", isUpperCaseSelectable = false, keySize = QwertyKeyDefinition.KeySize.CAPSLOCK),
                QwertyKeyDefinition(":30", "", isUpperCaseSelectable = false, keySize = QwertyKeyDefinition.KeySize.CAPSLOCK),
                QwertyKeyDefinition(RightArrowLabel, RightArrowLabel, keySize = QwertyKeyDefinition.KeySize.CAPSLOCK, specialTag = SpecialTags.RightArrow),
                QwertyKeyDefinition(" PM", "", isUpperCaseSelectable = false, keySize = QwertyKeyDefinition.KeySize.CAPSLOCK),
            ))
            add(listOf(
                QwertyKeyDefinition("0", "", isUpperCaseSelectable = false, keySize = QwertyKeyDefinition.KeySize.CAPSLOCK),
                QwertyKeyDefinition(":", ":", isUpperCaseSelectable = false, keySize = QwertyKeyDefinition.KeySize.CAPSLOCK),
                QwertyKeyDefinition(" ", "", isUpperCaseSelectable = false, keySize = QwertyKeyDefinition.KeySize.CAPSLOCK),
                QwertyKeyDefinition(":45", "", isUpperCaseSelectable = false, keySize = QwertyKeyDefinition.KeySize.CAPSLOCK),
                QwertyKeyDefinition(ReturnIcon, ReturnIcon, keySize = QwertyKeyDefinition.KeySize.CAPSLOCK, specialTag = SpecialTags.Return),
                QwertyKeyDefinition(BackSpaceIcon, BackSpaceIcon, keySize = QwertyKeyDefinition.KeySize.CAPSLOCK, specialTag = SpecialTags.BackSpace),
            ))
            if (onSwitchToPhysicalKeyboard != null) {
                add(listOf(
                    QwertyKeyDefinition(PhysicalKeyboardLabel, PhysicalKeyboardLabel, keySize = QwertyKeyDefinition.KeySize.BACKSPACE, specialTag = SpecialTags.SwitchToPhysicalKeyboard),
                ))
            }
        }

        GridKeyboard(
            prefilled = prefilled,
            initialCursorPosition = initialCursorPosition,
            keysByRow = keysByRow,
            knobListenerService = knobListenerService,
            onTextEntered = onTextEntered,
            closeWithoutEntry = closeWithoutEntry,
            onDraftChanged = onDraftChanged,
            onSwitchToPhysicalKeyboard = onSwitchToPhysicalKeyboard,
            enableAwtKeyListener = enableAwtKeyListener,
        )

    }

    @Composable
    private fun GridKeyboard(
        prefilled: String,
        initialCursorPosition: Int,
        keysByRow : List<List<QwertyKeyDefinition>>,
        knobListenerService : KnobListenerService,
        onTextEntered: (entered: String) -> Unit,
        closeWithoutEntry: () -> Unit,
        onDraftChanged: ((text: String, cursorPosition: Int) -> Unit)? = null,
        onSwitchToPhysicalKeyboard: (() -> Unit)? = null,
        enableAwtKeyListener: Boolean = true,
    ) {
        StateManagedKeyboard(
            preFilled = prefilled,
            initialCursorPosition = initialCursorPosition,
            onTextEntered = onTextEntered,
            closeWithoutEntry = closeWithoutEntry,
            onDraftChanged = onDraftChanged,
            onSwitchToPhysicalKeyboard = onSwitchToPhysicalKeyboard,
            enableAwtKeyListener = enableAwtKeyListener,
        ) {
            RowBasedKeyboard(
                knobListenerService,
                keysByRow = keysByRow
            ) {
                KeyboardViews.KeyboardLayout(
                    enteredText = enteredText.value,
                    cursorPosition = cursorPosition.value,
                    rows = scrollableKeysPartitionedByRow,
                    isUpperCase = isModifierCapitalized.value,
                    centerShortRows = false,
                    onKeyClick = { key -> key.onSelected() },
                )
            }
        }
    }
}