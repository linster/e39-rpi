package ca.stefanm.ibus.gui.menu.widgets.screenMenu

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

internal class ReorderableListTest {

    @Test
    fun moveItemToSlotHandlesEmptyAndSingleElementLists() {
        assertEquals(emptyList<String>(), moveItemToSlot(emptyList<String>(), 0, 0))
        assertEquals(listOf("Ottawa"), moveItemToSlot(listOf("Ottawa"), 0, 0))
        assertEquals(listOf("Ottawa"), moveItemToSlot(listOf("Ottawa"), 0, 1))
    }

    @Test
    fun moveItemToSlotMovesFirstToMiddleAndLast() {
        val cities = listOf("Ottawa", "Calgary", "Edmonton")
        assertEquals(listOf("Calgary", "Ottawa", "Edmonton"), moveItemToSlot(cities, fromIndex = 0, slotIndex = 2))
        assertEquals(listOf("Calgary", "Edmonton", "Ottawa"), moveItemToSlot(cities, fromIndex = 0, slotIndex = 3))
    }

    @Test
    fun moveItemToSlotMovesLastToTopAndMiddle() {
        val cities = listOf("Ottawa", "Calgary", "Edmonton")
        assertEquals(listOf("Edmonton", "Ottawa", "Calgary"), moveItemToSlot(cities, fromIndex = 2, slotIndex = 0))
        assertEquals(listOf("Ottawa", "Edmonton", "Calgary"), moveItemToSlot(cities, fromIndex = 2, slotIndex = 1))
    }

    @Test
    fun moveItemToSlotMovesMiddleUpAndDown() {
        val cities = listOf("Ottawa", "Calgary", "Edmonton", "Toronto")
        assertEquals(listOf("Calgary", "Ottawa", "Edmonton", "Toronto"), moveItemToSlot(cities, fromIndex = 1, slotIndex = 0))
        assertEquals(listOf("Ottawa", "Edmonton", "Calgary", "Toronto"), moveItemToSlot(cities, fromIndex = 1, slotIndex = 3))
        assertEquals(listOf("Ottawa", "Edmonton", "Toronto", "Calgary"), moveItemToSlot(cities, fromIndex = 1, slotIndex = 4))
    }

    @Test
    fun moveItemToSlotReturnsOriginalOnNoOpOrOutOfBounds() {
        val cities = listOf("Ottawa", "Calgary", "Edmonton")
        // Adjacent no-op slots before and after the item
        assertEquals(cities, moveItemToSlot(cities, fromIndex = 0, slotIndex = 0))
        assertEquals(cities, moveItemToSlot(cities, fromIndex = 0, slotIndex = 1))
        assertEquals(cities, moveItemToSlot(cities, fromIndex = 1, slotIndex = 1))
        assertEquals(cities, moveItemToSlot(cities, fromIndex = 1, slotIndex = 2))
        assertEquals(cities, moveItemToSlot(cities, fromIndex = 2, slotIndex = 2))
        assertEquals(cities, moveItemToSlot(cities, fromIndex = 2, slotIndex = 3))
        // Out-of-bounds indices
        assertEquals(cities, moveItemToSlot(cities, fromIndex = -1, slotIndex = 0))
        assertEquals(cities, moveItemToSlot(cities, fromIndex = 3, slotIndex = 0))
        assertEquals(cities, moveItemToSlot(cities, fromIndex = 0, slotIndex = -1))
        assertEquals(cities, moveItemToSlot(cities, fromIndex = 0, slotIndex = 4))
    }

    @Test
    fun shouldShowPlacementSlotOmitsAdjacentNoOpSlots() {
        // First item (index 0) in 3-item list -> only slots 2 and 3 are real moves
        val firstSlots = (0..3).filter { shouldShowPlacementSlot(pickedIndex = 0, slotIndex = it) }
        assertEquals(listOf(2, 3), firstSlots)

        // Middle item (index 1) in 3-item list -> only slots 0 and 3 are real moves
        val middleSlots = (0..3).filter { shouldShowPlacementSlot(pickedIndex = 1, slotIndex = it) }
        assertEquals(listOf(0, 3), middleSlots)

        // Last item (index 2) in 3-item list -> only slots 0 and 1 are real moves
        val lastSlots = (0..3).filter { shouldShowPlacementSlot(pickedIndex = 2, slotIndex = it) }
        assertEquals(listOf(0, 1), lastSlots)

        // Single-item list -> no slots are real moves
        val singleItemSlots = (0..1).filter { shouldShowPlacementSlot(pickedIndex = 0, slotIndex = it) }
        assertTrue(singleItemSlots.isEmpty())

        // Defensive fallback for unknown index (-1)
        assertTrue(shouldShowPlacementSlot(pickedIndex = -1, slotIndex = 0))
        assertFalse(shouldShowPlacementSlot(pickedIndex = 0, slotIndex = 0))
    }
}
