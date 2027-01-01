package ca.stefanm.ibus.gui.menu.widgets.modalMenu.keyboard

import androidx.compose.runtime.*
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.PlatformTextInputInterceptor
import ca.stefanm.ibus.gui.menu.widgets.knobListener.KnobListenerService
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.ConjoinedListRecord
import ca.stefanm.ibus.gui.menu.widgets.themes.ThemeWrapper.defaultTheme
import java.awt.SystemColor.window
import java.awt.Window
import java.awt.event.KeyEvent
import java.awt.event.KeyEvent.*
import java.awt.event.KeyListener

object KeyboardWindowProvider {
    val Window = compositionLocalOf<Window?> { null }
}

@Immutable
internal interface KeyboardStateManagerScope {
    val enteredText : State<String>
    val cursorPosition : State<Int>
    val isCapsLocked : State<Boolean>
    val isModifierCapitalized : State<Boolean>
    fun QwertyKeyDefinition.onSelected()
    fun String.appendToState()
}

@Composable
internal fun StateManagedKeyboard(
    preFilled : String = "",
    initialCursorPosition : Int = preFilled.length,
    onTextEntered: (entered: String) -> Unit,
    closeWithoutEntry: () -> Unit,
    onDraftChanged: ((text: String, cursorPosition: Int) -> Unit)? = null,
    onSwitchToPhysicalKeyboard: (() -> Unit)? = null,
    enableAwtKeyListener: Boolean = true,
    drawContents : @Composable KeyboardStateManagerScope.() -> Unit
) {

    val enteredText = remember { mutableStateOf(preFilled) }
    val cursorPosition = remember { mutableStateOf(initialCursorPosition.coerceIn(0, preFilled.length)) }

    val isCapsLocked = remember { mutableStateOf(false) }
    val isModifierCapitalized = remember { mutableStateOf(false) }

    LaunchedEffect(enteredText.value, cursorPosition.value) {
        onDraftChanged?.invoke(enteredText.value, cursorPosition.value)
        println(enteredText.value to cursorPosition.value)
    }



    fun String.appendToState() {
        val text = enteredText.value
        val pos = cursorPosition.value.coerceIn(0, text.length)
        if (pos == text.length) {
            enteredText.value = text + this
            cursorPosition.value = pos + this.length
        } else {
            //We're appending in the middle of the string.
            enteredText.value =
                text.substring(0, pos) +
                        this +
                        text.substring(pos)

            cursorPosition.value = pos + this.length
        }
    }

    fun QwertyKeyDefinition.onSelected() {
        val key = this
        if (key.specialTag !in SpecialTags.values()) {
            if (isModifierCapitalized.value) {
                if (isUpperCaseSelectable) {
                    key.upperCaseLabel.appendToState()
                }
            } else {
                if (isLowerCaseSelectable) {
                    key.lowerCaseLabel.appendToState()
                }
            }
        } else {
            when (key.specialTag) {
                SpecialTags.Tab -> { "    ".appendToState() }
                SpecialTags.CapsLock -> {
                    isCapsLocked.value = !isCapsLocked.value
                    isModifierCapitalized.value = !isModifierCapitalized.value
                }
                SpecialTags.Spacebar -> { " ".appendToState() }
                SpecialTags.LeftArrow -> {
                    if (cursorPosition.value > 0) {
                        cursorPosition.value = (cursorPosition.value - 1).coerceIn(0, enteredText.value.length)
                    }
                }
                SpecialTags.RightArrow -> {
                    cursorPosition.value = (cursorPosition.value + 1).coerceIn(0, enteredText.value.length)
                }
                SpecialTags.Cancel -> { closeWithoutEntry() }
                SpecialTags.Return -> { onTextEntered(enteredText.value) }
                SpecialTags.Shift -> { isModifierCapitalized.value = !isModifierCapitalized.value }
                SpecialTags.BackSpace -> {
                    if (cursorPosition.value > 0) {
                        enteredText.value = enteredText.value.filterIndexed { index, c -> index != cursorPosition.value - 1 }
                        cursorPosition.value = cursorPosition.value - 1
                    }
                }
                SpecialTags.Clear -> {
                    cursorPosition.value = 0
                    enteredText.value = ""
                }
                SpecialTags.SwitchToPhysicalKeyboard -> {
                    onDraftChanged?.invoke(enteredText.value, cursorPosition.value)
                    onSwitchToPhysicalKeyboard?.invoke()
                }
                else -> {}
            }
        }
    }

    class OskKeyListener(private val window: Window) : KeyListener {
        fun removeSelf() {
            window.removeKeyListener(this)
        }
        override fun keyTyped(event: KeyEvent?) {
            if (event == null || event.isConsumed) return
            when (event.keyChar) {
                CHAR_UNDEFINED, '\n', '\r', '\u001B', '\u007F' -> {}
                '\b' -> {
                    QwertyKeyDefinition(BackSpaceLabel, BackSpaceLabel, keySize = QwertyKeyDefinition.KeySize.FLEX, specialTag = SpecialTags.BackSpace).onSelected()
                }
                else -> {
                    if (!event.keyChar.isISOControl()) {
                        event.keyChar.toString().appendToState()
                    }
                }
            }
        }

        override fun keyPressed(event: KeyEvent?) {
            if (event == null || event.isConsumed) return
            when (event.keyCode) {
                VK_BACK_SPACE -> {
                    // Handled in keyTyped for standard AWT events; keep fallback only if keyChar is undefined.
                    if (event.keyChar == CHAR_UNDEFINED) {
                        QwertyKeyDefinition(BackSpaceLabel, BackSpaceLabel, keySize = QwertyKeyDefinition.KeySize.FLEX, specialTag = SpecialTags.BackSpace).onSelected()
                    }
                }
                VK_DELETE -> {
                    val text = enteredText.value
                    val pos = cursorPosition.value.coerceIn(0, text.length)
                    if (pos < text.length) {
                        enteredText.value = text.removeRange(pos, pos + 1)
                        cursorPosition.value = pos
                    }
                }
                VK_END -> { cursorPosition.value = enteredText.value.length }
                VK_HOME -> { cursorPosition.value = 0 }
                VK_RIGHT -> {
                    QwertyKeyDefinition(RightArrowLabel, RightArrowLabel, specialTag = SpecialTags.RightArrow).onSelected()
                }
                VK_LEFT -> {
                    QwertyKeyDefinition(LeftArrowLabel, LeftArrowLabel, specialTag = SpecialTags.LeftArrow).onSelected()
                }
                VK_ENTER -> {
                    onTextEntered(enteredText.value)
                }
                VK_ESCAPE -> {
                    closeWithoutEntry()
                }
            }
        }
        override fun keyReleased(event: KeyEvent?) {}
    }

    val hostWindow = KeyboardWindowProvider.Window.current
    DisposableEffect(hostWindow, enableAwtKeyListener) {
        val listener = if (enableAwtKeyListener) {
            hostWindow?.let { window ->
                window.requestFocus()
                OskKeyListener(window).also { window.addKeyListener(it) }
            }
        } else {
            null
        }
        onDispose {
            listener?.removeSelf()
        }
    }

    drawContents.invoke(object :KeyboardStateManagerScope {
        override val enteredText = enteredText
        override val cursorPosition = cursorPosition
        override val isCapsLocked = isCapsLocked
        override val isModifierCapitalized = isModifierCapitalized
        override fun QwertyKeyDefinition.onSelected() = onSelected()
        override fun String.appendToState() = appendToState()
    })
}



@Composable
internal fun KeyboardStateManagerScope.RowBasedKeyboard(
    knobListenerService: KnobListenerService,
    keysByRow : List<List<QwertyKeyDefinition>>,
    contents : @Composable RowBasedKeyboardScope.() -> Unit
) {
    //All the keyboard keys are arranged in rows of equal height.

    //Conjoin the list for scrolling between rows.
    val conjoinedQwertyRowList : List<ConjoinedListRecord<QwertyKeyDefinition, Int>> =
        keysByRow.flatMapIndexed { index: Int, rowList: List<QwertyKeyDefinition> ->
            rowList.mapIndexed { indexInRow, qwertyKeyDefinition ->
                ConjoinedListRecord(
                    item = qwertyKeyDefinition,
                    sourcePlacementEnum = index,
                    //Scrolling will always jump from right-edge to left edge of every row.
                    //If we want to have smooth scrolling (right, down-one + right, move left)
                    //then we need to reverse every second rowList, and then this flag needs to do
                    //and indexOf on the original list of lists. See the QuadrantTwoColumn for an example to follow.
                    //Though, if you do that, then on even rows, scrolling right will move the selector left.
                    //So it's better to leave it for consistency.
                    originalItemPosition = indexInRow
                )
            }
        }

    val knobQwertyKeyboardViewsByRow = remember { knobListenerService }.listenForKnob(
        listData = remember { conjoinedQwertyRowList },
        onSelectAdapter = { item, isNowSelected ->
            ConjoinedListRecord(item.item.copy(isSelected = isNowSelected), item.second, item.third) },
        isSelectableAdapter = {
            if (isModifierCapitalized.value) {
                it.item.isUpperCaseSelectable
            } else {
                it.item.isLowerCaseSelectable
            }
        },
        onItemClickAdapter = {
            it.item.onSelected()
        }
    ).value

    fun SnapshotStateList<ConjoinedListRecord<QwertyKeyDefinition, Int>>.rePartitionByRow() : List<List<QwertyKeyDefinition>> {
        val returned : List<MutableList<ConjoinedListRecord<QwertyKeyDefinition, Int>>> = keysByRow.indices.map { mutableListOf() }

        for (record in this) {
            returned[record.sourcePlacementEnum].add(record)
        }

        for (sublist in returned) {
            sublist.sortBy { it.originalItemPosition }
        }

        return returned.map {
            it.map { inner -> inner.item }
        }
    }

    contents(object : RowBasedKeyboardScope {
        override val scrollableKeysPartitionedByRow: List<List<QwertyKeyDefinition>>
            get() = knobQwertyKeyboardViewsByRow.rePartitionByRow()
    })

}

@Immutable
internal interface RowBasedKeyboardScope {
    val scrollableKeysPartitionedByRow : List<List<QwertyKeyDefinition>>

}