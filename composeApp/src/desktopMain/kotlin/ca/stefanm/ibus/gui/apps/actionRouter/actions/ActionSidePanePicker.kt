package ca.stefanm.ibus.gui.apps.actionRouter.actions

import androidx.compose.runtime.Composable
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.ModalMenuService
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Displays an interactive side pane via [ModalMenuService.showSidePaneOverlay] and suspends until:
 * - [show] invokes `onSelected(value)` (returns `value`),
 * - [show] invokes `onCancelled()` (returns `null`), or
 * - the side pane overlay is closed or replaced externally (returns `null`).
 *
 * Ensures the overlay is closed on cancellation without disturbing any newer overlay that may have
 * replaced it.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal suspend fun <T : Any> awaitSidePaneSelection(
    modalMenuService: ModalMenuService,
    darkenBackground: Boolean = true,
    show: (
        onSelected: (T) -> Unit,
        onCancelled: () -> Unit,
    ) -> @Composable () -> Unit,
): T? = coroutineScope {
    val result = CompletableDeferred<T?>()
    val content = show(
        { value ->
            if (result.complete(value)) {
                modalMenuService.closeSidePaneOverlay(true)
            }
        },
        {
            if (result.complete(null)) {
                modalMenuService.closeSidePaneOverlay(true)
            }
        },
    )
    modalMenuService.showSidePaneOverlay(darkenBackground = darkenBackground, contents = content)
    val shownOverlay = modalMenuService.sidePaneOverlay.value
    val dismissWatcher = launch(start = CoroutineStart.UNDISPATCHED) {
        modalMenuService.sidePaneOverlay.first { it !== shownOverlay }
        result.complete(null)
    }
    try {
        result.await()
    } finally {
        dismissWatcher.cancel()
        if (modalMenuService.sidePaneOverlay.value === shownOverlay) {
            modalMenuService.closeSidePaneOverlay(true)
        }
    }
}
