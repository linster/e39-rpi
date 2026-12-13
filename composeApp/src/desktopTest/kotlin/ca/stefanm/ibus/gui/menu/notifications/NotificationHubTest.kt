package ca.stefanm.ibus.gui.menu.notifications

import ca.stefanm.ibus.gui.menu.Notification
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.ExperimentalTime

/** SHORT notifications are 3 s, so these take real time (~7 s together). */
@OptIn(ExperimentalTime::class)
class NotificationHubTest {

    private fun short(text: String) =
        Notification(topText = text, duration = Notification.NotificationDuration.SHORT)

    @Test
    fun `a notification hides even when its poster is cancelled`() = runBlocking {
        val hub = NotificationHub()
        // A screen's scope: posting, then the screen is left before the time is up.
        val screenScope = CoroutineScope(Dispatchers.Default)
        screenScope.launch { hub.postNotification(short("Tile Cache Size")) }
        delay(200)
        assertTrue(hub.currentNotificationIsVisible.value)
        screenScope.coroutineContext[kotlinx.coroutines.Job]!!.cancel()

        delay(3_300)
        assertFalse("still visible after the poster left", hub.currentNotificationIsVisible.value)
    }

    @Test
    fun `an older notification's timer doesn't hide a newer one`() = runBlocking {
        val hub = NotificationHub()
        hub.postNotificationBackground(short("first"))
        delay(2_000)
        hub.postNotificationBackground(short("second"))

        delay(1_500) // the first's 3 s are up, the second's aren't
        assertTrue("the second was hidden early", hub.currentNotificationIsVisible.value)
        delay(2_000)
        assertFalse(hub.currentNotificationIsVisible.value)
    }

    @Test
    fun `posting an identical notification a second time still auto-hides`() = runBlocking {
        val hub = NotificationHub()
        // First notification shows and auto-hides, leaving _currentNotification holding the data class instance.
        hub.postNotification(short("Event deleted"))
        assertFalse(hub.currentNotificationIsVisible.value)

        // A second Notification with equal fields (different object reference): MutableStateFlow
        // ignores the structurally equal value, so reference identity (===) would leave it stuck visible forever.
        hub.postNotificationBackground(short("Event deleted"))
        assertTrue(hub.currentNotificationIsVisible.value)

        delay(3_300)
        assertFalse("identical second notification stayed stuck visible", hub.currentNotificationIsVisible.value)
    }
}
