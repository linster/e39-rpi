package ca.stefanm.ibus.gui.menu.widgets.modalMenu.keyboard

import androidx.compose.runtime.Composable
import ca.stefanm.ibus.gui.menu.widgets.knobListener.KnobListenerService

internal object QwertyKeyboard {

    @Composable
    internal fun QwertyKeyboard(
        preFilled : String = "",
        knobListenerService: KnobListenerService,
        onTextEntered: (entered: String) -> Unit,
        closeWithoutEntry: () -> Unit
    ) {
        StateManagedKeyboard(
            preFilled = preFilled,
            onTextEntered = onTextEntered,
            closeWithoutEntry = closeWithoutEntry
        ) {
            RowBasedKeyboard(knobListenerService, qwertyKeyboardByRow) {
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
