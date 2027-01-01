package ca.stefanm.ibus.gui.menu.widgets.modalMenu.keyboard

import androidx.compose.runtime.Composable
import ca.stefanm.ibus.gui.menu.widgets.knobListener.KnobListenerService

internal object QwertyKeyboard {

    @Composable
    internal fun QwertyKeyboard(
        preFilled : String = "",
        knobListenerService: KnobListenerService,
        onTextEntered: (entered: String) -> Unit,
        closeWithoutEntry: () -> Unit,
        initialCursorPosition: Int = preFilled.length,
        onDraftChanged: ((text: String, cursorPosition: Int) -> Unit)? = null,
        onSwitchToPhysicalKeyboard: (() -> Unit)? = null,
        enableAwtKeyListener: Boolean = true,
    ) {
        val keysByRow = if (onSwitchToPhysicalKeyboard != null) {
            qwertyKeyboardByRow.dropLast(1) + listOf(
                qwertyKeyboardByRow.last() + QwertyKeyDefinition(
                    PhysicalKeyboardLabel,
                    PhysicalKeyboardLabel,
                    keySize = QwertyKeyDefinition.KeySize.BACKSPACE,
                    specialTag = SpecialTags.SwitchToPhysicalKeyboard,
                )
            )
        } else {
            qwertyKeyboardByRow
        }
        StateManagedKeyboard(
            preFilled = preFilled,
            initialCursorPosition = initialCursorPosition,
            onTextEntered = onTextEntered,
            closeWithoutEntry = closeWithoutEntry,
            onDraftChanged = onDraftChanged,
            onSwitchToPhysicalKeyboard = onSwitchToPhysicalKeyboard,
            enableAwtKeyListener = enableAwtKeyListener,
        ) {
            RowBasedKeyboard(knobListenerService, keysByRow) {
                KeyboardViews.KeyboardLayout(
                    enteredText = enteredText.value,
                    cursorPosition = cursorPosition.value,
                    rows = scrollableKeysPartitionedByRow,
                    isUpperCase = isModifierCapitalized.value,
                    centerShortRows = true,
                    onKeyClick = { key -> key.onSelected() },
                )
            }
        }
    }

}
