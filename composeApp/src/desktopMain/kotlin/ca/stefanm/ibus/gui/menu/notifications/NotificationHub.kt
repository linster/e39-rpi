package ca.stefanm.ibus.gui.menu.notifications

import ca.stefanm.ibus.di.ApplicationScope
import ca.stefanm.ibus.gui.menu.Notification
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@ApplicationScope
class NotificationHub @Inject constructor() {

    private val _currentNotification = MutableStateFlow<Notification?>(null)
    private val _currentNotificationIsVisible = MutableStateFlow(false)

    val currentNotification
        get() = _currentNotification.asStateFlow()
    val currentNotificationIsVisible
        get() = _currentNotificationIsVisible.asStateFlow()

    /**
     * Hides the current notification when its time is up. It runs in the hub's own scope, not
     * the poster's: a screen that posts a notification and is left before the time is up
     * cancels its own coroutine, and the notification used to stay on screen for good.
     */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var hideTimer: Job? = null
    // Monotonic token so hideIfCurrent() does not depend on MutableStateFlow replacing an
    // equal Notification data-class reference (StateFlow skips updates when old == new).
    private var currentGeneration: Long = 0L

    fun postNotificationBackground(notification: Notification) {
        show(notification)
    }

    /** Shows the notification and returns when its time is up (or a newer one replaced it). */
    suspend fun postNotification(notification: Notification) {
        show(notification).join()
    }

    @Synchronized
    private fun show(notification: Notification): Job {
        // A newer notification gets its own full time: the older one's timer doesn't hide it.
        hideTimer?.cancel()
        val generation = ++currentGeneration
        _currentNotification.value = notification
        _currentNotificationIsVisible.value = true
        return scope.launch {
            delay(notification.duration.duration)
            hideIfCurrent(generation)
        }.also { hideTimer = it }
    }

    @Synchronized
    private fun hideIfCurrent(generation: Long) {
        if (currentGeneration == generation) {
            _currentNotificationIsVisible.value = false
        }
    }

    @Synchronized
    fun clearNotification() {
        hideTimer?.cancel()
        hideTimer = null
        currentGeneration++
        _currentNotificationIsVisible.value = false
        _currentNotification.value = null
    }
}
