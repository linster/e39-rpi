package ca.stefanm.ibus.gui.menu.widgets.screenMenu

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.LocalContentColor
import androidx.compose.material.LocalTextStyle
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import ca.stefanm.ibus.gui.menu.widgets.ArbitraryContentsMenuItem
import ca.stefanm.ibus.gui.menu.widgets.ItemChipOrientation
import ca.stefanm.ibus.gui.menu.widgets.knobListener.dynamic.KnobObserverBuilderScope
import ca.stefanm.ibus.gui.menu.widgets.knobListener.dynamic.toDynamicLambda
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.FullScreenMenu.OneColumnSmoothScreenCustomViews
import ca.stefanm.ibus.gui.menu.widgets.themes.ThemeWrapper

/**
 * Pure helper moving the element at [fromIndex] into gap [slotIndex] (`0..items.size`).
 * Returns the original [items] unchanged if indices are out of bounds or the move is a no-op.
 */
internal fun <T> moveItemToSlot(items: List<T>, fromIndex: Int, slotIndex: Int): List<T> {
    if (fromIndex !in items.indices || slotIndex !in 0..items.size) return items
    val insertAt = if (slotIndex > fromIndex) slotIndex - 1 else slotIndex
    if (insertAt == fromIndex) return items
    return items.toMutableList().apply {
        val movedItem = removeAt(fromIndex)
        add(insertAt, movedItem)
    }
}

/**
 * True when gap [slotIndex] (`0..size`) produces a real move for the item at [pickedIndex].
 * Hides the two equivalent no-op gaps immediately before (`pickedIndex`) and after (`pickedIndex + 1`)
 * the picked-up item.
 */
internal fun shouldShowPlacementSlot(pickedIndex: Int, slotIndex: Int): Boolean =
    pickedIndex < 0 || (slotIndex != pickedIndex && slotIndex != pickedIndex + 1)

/**
 * Standard themed row label for [ReorderableListScreen] matching `MenuItem` typography
 * (`bigItem.fontSize`, theme foreground color, and an optional compact `smallItem.fontSize`
 * subtitle line). Respects `LocalContentColor` so picked-up `[Moving]` rows pick up the
 * accent highlight automatically without ever falling back to black text.
 */
@Composable
fun ReorderableListItemLabel(
    title: String,
    subtitle: String? = null,
    color: Color = LocalContentColor.current,
) {
    val theme = ThemeWrapper.ThemeHandle.current
    val resolvedColor = if (color == Color.Unspecified || color == Color.Black) {
        theme.colors.TEXT_WHITE
    } else {
        color
    }
    if (subtitle.isNullOrBlank()) {
        Text(
            text = title,
            color = resolvedColor,
            fontSize = theme.bigItem.fontSize,
        )
    } else {
        Column {
            Text(
                text = title,
                color = resolvedColor,
                fontSize = theme.bigItem.fontSize,
            )
            Text(
                text = subtitle,
                color = resolvedColor.copy(alpha = 0.78f),
                fontSize = theme.smallItem.fontSize,
            )
        }
    }
}

/**
 * Reusable knob-driven reorderable list screen (#172).
 *
 * Callers provide any `@Composable (T) -> Unit` row renderer via [inputItemViewFactory];
 * `ReorderableListScreen` wraps each row in [ArbitraryContentsMenuItem] + `CallWhen` so
 * both rotary knob presses and mouse clicks enter/exit pick-up-and-place reorder mode.
 */
@Composable
fun <T> ReorderableListScreen(
    header: String,
    smoothScrollContext: SmoothScroll.SmoothScrollContext,
    inputItems: List<T>,
    inputItemViewFactory: @Composable (T) -> Unit,
    onNewlyOrderedInputItems: (List<T>) -> Unit,
    onBackSelected: (changesMade: Boolean) -> Unit,
    newItemOptionProvider: (() -> TextMenuItem)? = null,
) {
    val theme = ThemeWrapper.ThemeHandle.current
    val reorderableInputItems = remember { inputItems.toMutableStateList() }
    LaunchedEffect(inputItems) {
        if (reorderableInputItems.toList() != inputItems) {
            reorderableInputItems.clear()
            reorderableInputItems.addAll(inputItems)
        }
    }

    var itemBeingMoved by remember { mutableStateOf<T?>(null) }
    var wereChangesMade by remember { mutableStateOf(false) }

    val backRow = TextMenuItem(
        title = "Go back",
        onClicked = { onBackSelected(wereChangesMade) },
    ).toDynamicLambda()

    val newItemRow = newItemOptionProvider?.invoke()?.toDynamicLambda()

    fun syntheticActionRow(
        label: String,
        labelColor: Color,
        onClicked: () -> Unit,
    ): @Composable KnobObserverBuilderScope.(allocatedIndex: Int, currentIndex: Int) -> Unit =
        { allocatedIndex, currentIndex ->
            CallWhen(currentIndexIs = allocatedIndex) {
                onClicked()
            }
            ArbitraryContentsMenuItem(
                chipOrientation = ItemChipOrientation.W,
                isSelected = allocatedIndex == currentIndex,
                isSmallSize = true,
                onClicked = onClicked,
            ) {
                Text(
                    text = label,
                    color = labelColor,
                    fontSize = theme.smallItem.fontSize,
                )
            }
        }

    fun placeHereRow(
        item: T,
        slotIndex: Int,
    ): @Composable KnobObserverBuilderScope.(allocatedIndex: Int, currentIndex: Int) -> Unit =
        syntheticActionRow(
            label = "↳ Place here",
            labelColor = theme.colors.selectedColor,
        ) {
            val fromIndex = reorderableInputItems.indexOf(item)
            val reordered = moveItemToSlot(reorderableInputItems.toList(), fromIndex, slotIndex)
            if (reordered != reorderableInputItems.toList()) {
                reorderableInputItems.clear()
                reorderableInputItems.addAll(reordered)
                onNewlyOrderedInputItems(reordered)
                wereChangesMade = true
            }
            itemBeingMoved = null
        }

    fun reorderableItemRow(
        item: T,
        isPickedUp: Boolean,
        onClicked: () -> Unit,
    ): @Composable KnobObserverBuilderScope.(allocatedIndex: Int, currentIndex: Int) -> Unit =
        { allocatedIndex, currentIndex ->
            CallWhen(currentIndexIs = allocatedIndex) {
                onClicked()
            }
            ArbitraryContentsMenuItem(
                labelColor = if (isPickedUp) theme.colors.selectedColor else theme.colors.TEXT_WHITE,
                chipOrientation = ItemChipOrientation.W,
                isSelected = allocatedIndex == currentIndex,
                onClicked = onClicked,
            ) {
                val contentColor = if (isPickedUp) theme.colors.selectedColor else theme.colors.TEXT_WHITE
                val textStyle = LocalTextStyle.current.copy(
                    color = contentColor,
                    fontSize = theme.bigItem.fontSize,
                    fontWeight = if (isPickedUp) FontWeight.Bold else FontWeight.Normal,
                )
                CompositionLocalProvider(
                    LocalContentColor provides contentColor,
                    LocalTextStyle provides textStyle,
                ) {
                    if (isPickedUp) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "[Moving]",
                                color = theme.colors.selectedColor,
                                fontSize = theme.smallItem.fontSize,
                                fontWeight = FontWeight.Bold,
                            )
                            inputItemViewFactory(item)
                        }
                    } else {
                        inputItemViewFactory(item)
                    }
                }
            }
        }

    val beingMoved = itemBeingMoved
    val snapshotOrder = reorderableInputItems.toList()

    val rows: List<@Composable KnobObserverBuilderScope.(allocatedIndex: Int, currentIndex: Int) -> Unit> = buildList {
        add(backRow)
        if (beingMoved == null) {
            newItemRow?.let { add(it) }
            snapshotOrder.forEach { currentItem ->
                add(
                    reorderableItemRow(currentItem, isPickedUp = false) {
                        if (snapshotOrder.size > 1) {
                            itemBeingMoved = currentItem
                        }
                    }
                )
            }
        } else {
            add(
                syntheticActionRow(
                    label = "Cancel Move",
                    labelColor = theme.colors.TEXT_WHITE,
                ) {
                    itemBeingMoved = null
                }
            )
            val pickedIndex = snapshotOrder.indexOf(beingMoved)
            snapshotOrder.forEachIndexed { index, currentItem ->
                if (shouldShowPlacementSlot(pickedIndex, index)) {
                    add(placeHereRow(beingMoved, index))
                }
                add(
                    reorderableItemRow(currentItem, isPickedUp = currentItem == beingMoved) {
                        itemBeingMoved = null
                    }
                )
            }
            if (shouldShowPlacementSlot(pickedIndex, snapshotOrder.size)) {
                add(placeHereRow(beingMoved, snapshotOrder.size))
            }
        }
    }

    val effectiveHeader = if (beingMoved != null) "$header (Moving)" else header

    key(beingMoved, snapshotOrder) {
        smoothScrollContext.OneColumnSmoothScreenCustomViews(
            header = effectiveHeader,
            prependGoBackEntry = false,
            items = rows,
        )
    }
}
