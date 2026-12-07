package ca.stefanm.ibus.gui.menu.widgets

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import ca.stefanm.ibus.car.bordmonitor.input.TrackButton
import ca.stefanm.ibus.car.bordmonitor.input.TrackButtonArbiter
import ca.stefanm.ibus.car.bordmonitor.input.TrackButtonPriority

/**
 * Registers a foreground HMI screen with [arbiter] while composed, automatically releasing
 * the claim on disposal. [enabled] controls whether the screen actively consumes
 * [TrackButton.NEXT]/[TrackButton.PREV] or yields them to lower-priority background media players.
 */
@Composable
fun RegisterTrackButtonHandler(
    arbiter: TrackButtonArbiter,
    name: String,
    enabled: Boolean = true,
    priority: TrackButtonPriority = TrackButtonPriority.FOREGROUND_APP,
    onNext: suspend () -> Unit,
    onPrev: suspend () -> Unit,
) {
    val latestEnabled by rememberUpdatedState(enabled)
    val latestNext by rememberUpdatedState(onNext)
    val latestPrev by rememberUpdatedState(onPrev)

    DisposableEffect(arbiter, name, priority) {
        val registration = arbiter.register(
            name = name,
            priority = priority,
            isActive = { latestEnabled },
        ) { button ->
            when (button) {
                TrackButton.NEXT -> latestNext()
                TrackButton.PREV -> latestPrev()
            }
        }
        onDispose {
            registration.unregister()
        }
    }
}
