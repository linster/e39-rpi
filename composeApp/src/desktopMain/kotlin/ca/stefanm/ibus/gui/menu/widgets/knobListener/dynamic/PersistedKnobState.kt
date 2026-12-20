package ca.stefanm.ibus.gui.menu.widgets.knobListener.dynamic

import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentHashMap

/** Snapshot of a screen's rotary-knob focus and [SmoothScroll] vertical offset (#217). */
data class KnobScrollSnapshot(
    val selectedIndex: Int = 0,
    val scrollOffsetPx: Int = 0,
)

/**
 * Process-wide registry of [PersistedKnobStateHandle]s and [KeyedPersistedKnobStateHandle]s
 * so unit tests and `TestProbe` can cleanly reset persisted UI state between test runs (#217).
 */
object PersistedKnobStateRegistry {
    private val lock = Any()
    private val handles = Collections.newSetFromMap(WeakHashMap<PersistedKnobStateHandle, Boolean>())
    private val keyedHandles = Collections.newSetFromMap(WeakHashMap<KeyedPersistedKnobStateHandle<*>, Boolean>())

    internal fun register(handle: PersistedKnobStateHandle) = synchronized(lock) {
        handles.add(handle)
    }

    internal fun register(keyed: KeyedPersistedKnobStateHandle<*>) = synchronized(lock) {
        keyedHandles.add(keyed)
    }

    fun resetAll() = synchronized(lock) {
        handles.forEach { it.reset() }
        keyedHandles.forEach { it.resetAll() }
    }
}

/**
 * Strongly-typed handle declared in a screen's `companion object` to persist its rotary-knob
 * highlight and `SmoothScroll` viewport offset across navigation transitions (#217):
 *
 * ```kotlin
 * class MyListScreen : NavigationNode<Nothing> {
 *     companion object {
 *         val KNOB_STATE = PersistedKnobStateHandle()
 *     }
 * }
 * ```
 */
class PersistedKnobStateHandle {
    @Volatile
    private var _snapshot: KnobScrollSnapshot = KnobScrollSnapshot()

    init {
        PersistedKnobStateRegistry.register(this)
    }

    val snapshot: KnobScrollSnapshot
        get() = _snapshot

    fun updateSelectedIndex(index: Int) {
        val safeIndex = index.coerceAtLeast(0)
        _snapshot = _snapshot.copy(selectedIndex = safeIndex)
    }

    fun updateScrollOffset(offsetPx: Int) {
        val safeOffset = offsetPx.coerceAtLeast(0)
        _snapshot = _snapshot.copy(scrollOffsetPx = safeOffset)
    }

    fun update(selectedIndex: Int, scrollOffsetPx: Int) {
        _snapshot = KnobScrollSnapshot(
            selectedIndex = selectedIndex.coerceAtLeast(0),
            scrollOffsetPx = scrollOffsetPx.coerceAtLeast(0),
        )
    }

    fun reset() {
        _snapshot = KnobScrollSnapshot()
    }
}

/**
 * Strongly-typed family of [PersistedKnobStateHandle]s for screens that switch between multiple
 * sub-views internally (e.g., `MusicLibraryScreen` keyed by `LibraryLocation`, or
 * `FileManagerScreen` keyed by directory `File`) (#217):
 *
 * ```kotlin
 * class MusicLibraryScreen : NavigationNode<Nothing> {
 *     companion object {
 *         val KNOB_STATE = KeyedPersistedKnobStateHandle<LibraryLocation>()
 *     }
 * }
 * // Usage: KNOB_STATE.forKey(currentLocation)
 * ```
 */
class KeyedPersistedKnobStateHandle<K : Any> {
    private val byKey = ConcurrentHashMap<K, PersistedKnobStateHandle>()

    init {
        PersistedKnobStateRegistry.register(this)
    }

    fun forKey(key: K): PersistedKnobStateHandle =
        byKey.computeIfAbsent(key) { PersistedKnobStateHandle() }

    fun snapshotFor(key: K): KnobScrollSnapshot? = byKey[key]?.snapshot

    fun reset(key: K) {
        byKey[key]?.reset()
    }

    fun resetAll() {
        byKey.values.forEach { it.reset() }
        byKey.clear()
    }
}
