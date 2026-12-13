package ca.stefanm.ibus.gui.pim.contacts.repo

import ca.stefanm.e39pim.v1.ContactNotice
import ca.stefanm.ibus.di.ApplicationScope
import ca.stefanm.ibus.gui.pim.calendar.repo.backend.PimBackendChannel
import ca.stefanm.ibus.gui.pim.calendar.repo.backend.PimBackendSettingsRepository
import ca.stefanm.ibus.lib.logging.Logger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.shareIn
import javax.inject.Inject
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * The PIM bridge's contact notices (ContactService.WatchContacts): one
 * stream shared by every contacts flow, open while any of them collects.
 * Reconnects (to the current settings) after errors; each connection starts
 * with `ready` (changes may have been missed: query again).
 */
@ApplicationScope
class ContactsChangeStream @Inject constructor(
    client: ContactsGrpcClient,
    backendChannel: PimBackendChannel,
    settingsRepository: PimBackendSettingsRepository,
    coroutineScope: CoroutineScope,
    logger: Logger,
) {
    companion object {
        const val TAG = "ContactsChangeStream"
        val RETRY_INTERVAL: Duration = 10.seconds
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    val notices: SharedFlow<ContactNotice> = settingsRepository.settings
        .flatMapLatest {
            flow {
                var consecutiveFailures = 0
                while (true) {
                    try {
                        client.watchContacts().collect {
                            consecutiveFailures = 0
                            emit(it)
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        consecutiveFailures++
                        logger.d(TAG, "Contacts stream ended: ${e.message}")
                    }
                    backendChannel.awaitRetry(
                        RETRY_INTERVAL,
                        fastWarmup = consecutiveFailures <= PimBackendChannel.WARMUP_FAST_ATTEMPTS,
                    )
                }
            }
        }
        .flowOn(Dispatchers.IO)
        .shareIn(coroutineScope, SharingStarted.WhileSubscribed(stopTimeoutMillis = 5_000))
}
