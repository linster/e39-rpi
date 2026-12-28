package ca.stefanm.ibus.gui.menu.widgets.modalMenu.keyboard

import androidx.compose.runtime.Composable
import ca.stefanm.ibus.gui.menu.widgets.knobListener.KnobListenerService
import ca.stefanm.ibus.lib.hardwareDrivers.keyboard.HardwareKeyboardRepository

object Keyboard {

    enum class KeyboardType {
        FULL,
        NUMERIC,
        TELEPHONE,
        TIME_PICKER
    }

    fun showKeyboard(
        type: KeyboardType,
        prefilled: String = "",
        knobListenerService: KnobListenerService,
        onTextEntered: (entered: String) -> Unit,
        closeWithoutEntry: () -> Unit,
        prompt: String? = null,
        multiline: Boolean = false,
        hardwareKeyboardRepository: HardwareKeyboardRepository? = null,
    ): @Composable () -> Unit = {
        if (hardwareKeyboardRepository != null && hardwareKeyboardRepository.currentMachineType().hasPhysicalKeyboard) {
            CardputerPhysicalKeyboardPane(
                type = type,
                prefilled = prefilled,
                prompt = prompt,
                multiline = multiline,
                hardwareKeyboardRepository = hardwareKeyboardRepository,
                onTextEntered = onTextEntered,
                closeWithoutEntry = closeWithoutEntry,
            )
        } else {
            KeyboardViews.KeyboardPane(scrollable = false) {
                when (type) {
                    KeyboardType.FULL -> QwertyKeyboard.QwertyKeyboard(
                        prefilled,
                        knobListenerService,
                        onTextEntered,
                        closeWithoutEntry
                    )

                    KeyboardType.NUMERIC -> GridKeyboard.NumericKeyboard(
                        prefilled,
                        knobListenerService,
                        onTextEntered,
                        closeWithoutEntry
                    )

                    KeyboardType.TELEPHONE -> GridKeyboard.TelephoneKeyboard(
                        prefilled,
                        knobListenerService,
                        onTextEntered,
                        closeWithoutEntry
                    )

                    KeyboardType.TIME_PICKER -> GridKeyboard.TimePickerKeyboard(
                        prefilled,
                        knobListenerService,
                        onTextEntered,
                        closeWithoutEntry
                    )
                }
            }
        }
    }
}
