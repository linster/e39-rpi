package ca.stefanm.ibus.gui.menu.widgets.knobListener.dynamic

import ca.stefanm.ibus.lib.logging.StdOutLogger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

internal class PersistedKnobStateTest {

    private val logger = StdOutLogger()

    @Test
    fun `AllocatedIdManager restores pending target id once allocated`() {
        val ids = AllocatedIdManager(logger, initialTargetId = 4)
        assertTrue(ids.hasPendingTarget)

        repeat(7) { ids.addId() } // 0..6
        assertFalse(ids.hasPendingTarget)
        assertEquals(4, ids.getCurrentId().value)
    }

    @Test
    fun `finalizePendingRestore clamps safely when list shrank since snapshot`() {
        val ids = AllocatedIdManager(logger, initialTargetId = 10)
        repeat(4) { ids.addId() } // 0..3
        assertTrue(ids.hasPendingTarget)

        val resolved = ids.finalizePendingRestore()
        assertEquals(3, resolved)
        assertFalse(ids.hasPendingTarget)
        assertEquals(3, ids.getCurrentId().value)
    }

    @Test
    fun `selectId jumps directly clamps out-of-range and cancels pending restore`() {
        val empty = AllocatedIdManager(logger)
        assertFalse(empty.selectId(2))

        val ids = AllocatedIdManager(logger, initialTargetId = 5)
        repeat(5) { ids.addId() } // 0..4
        assertTrue(ids.selectId(2))
        assertFalse(ids.hasPendingTarget)
        assertEquals(2, ids.getCurrentId().value)

        // Clamps above max to last allocated ID.
        assertTrue(ids.selectId(99))
        assertEquals(4, ids.getCurrentId().value)

        // Clamps below min to first allocated ID.
        assertTrue(ids.selectId(-3))
        assertEquals(0, ids.getCurrentId().value)
    }

    @Test
    fun `manual knob turn cancels pending restore so user input wins`() {
        val ids = AllocatedIdManager(logger, initialTargetId = 4)
        ids.addId() // 0
        ids.addId() // 1
        ids.incrementPointer() // user moves to 1 before 4 allocates
        assertFalse(ids.hasPendingTarget)
        assertEquals(1, ids.getCurrentId().value)

        repeat(4) { ids.addId() } // 2..5
        assertEquals(1, ids.getCurrentId().value)
    }

    @Test
    fun `PersistedKnobStateHandle clamps negatives and resets cleanly`() {
        val handle = PersistedKnobStateHandle()
        assertEquals(KnobScrollSnapshot(0, 0), handle.snapshot)

        handle.updateSelectedIndex(7)
        handle.updateScrollOffset(240)
        assertEquals(KnobScrollSnapshot(selectedIndex = 7, scrollOffsetPx = 240), handle.snapshot)

        handle.updateSelectedIndex(-5)
        handle.updateScrollOffset(-10)
        assertEquals(KnobScrollSnapshot(0, 0), handle.snapshot)

        handle.update(selectedIndex = 3, scrollOffsetPx = 120)
        handle.reset()
        assertEquals(KnobScrollSnapshot(0, 0), handle.snapshot)
    }

    private sealed interface FakeSubView {
        data object Root : FakeSubView
        data object Artists : FakeSubView
        data class Albums(val artist: String) : FakeSubView
    }

    @Test
    fun `KeyedPersistedKnobStateHandle isolates typed subviews and registry resets all`() {
        val single = PersistedKnobStateHandle()
        val keyed = KeyedPersistedKnobStateHandle<FakeSubView>()

        single.update(selectedIndex = 2, scrollOffsetPx = 50)
        keyed.forKey(FakeSubView.Artists).update(selectedIndex = 8, scrollOffsetPx = 310)
        keyed.forKey(FakeSubView.Albums("Kraftwerk")).update(selectedIndex = 1, scrollOffsetPx = 0)
        keyed.forKey(FakeSubView.Albums("Daft Punk")).update(selectedIndex = 3, scrollOffsetPx = 90)

        assertEquals(KnobScrollSnapshot(8, 310), keyed.forKey(FakeSubView.Artists).snapshot)
        assertEquals(KnobScrollSnapshot(1, 0), keyed.forKey(FakeSubView.Albums("Kraftwerk")).snapshot)
        assertEquals(KnobScrollSnapshot(3, 90), keyed.forKey(FakeSubView.Albums("Daft Punk")).snapshot)

        keyed.reset(FakeSubView.Albums("Kraftwerk"))
        assertEquals(KnobScrollSnapshot(0, 0), keyed.snapshotFor(FakeSubView.Albums("Kraftwerk")))
        assertEquals(KnobScrollSnapshot(3, 90), keyed.snapshotFor(FakeSubView.Albums("Daft Punk")))

        PersistedKnobStateRegistry.resetAll()
        assertEquals(KnobScrollSnapshot(0, 0), single.snapshot)
        assertNull(keyed.snapshotFor(FakeSubView.Artists))
        assertNull(keyed.snapshotFor(FakeSubView.Albums("Daft Punk")))
    }
}
