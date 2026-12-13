package ca.stefanm.ibus.gui.pim.calendar.repo.backend

import ca.stefanm.ibus.lib.logging.SilentLogger
import ca.stefanm.ibus.lib.system.backends.BackendRunState
import ca.stefanm.ibus.lib.system.backends.OnDemandBackendsRepository
import ca.stefanm.ibus.lib.system.backends.OnDemandBackendsStatus
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration.Companion.seconds

@OptIn(ExperimentalCoroutinesApi::class)
internal class PimBackendChannelRetryTest {

    private class ControllableBackendsRepo(initialPim: BackendRunState) : OnDemandBackendsRepository {
        override val isFake: Boolean = true
        private val _status = MutableStateFlow(OnDemandBackendsStatus(pim = initialPim, maps = BackendRunState.PAUSED))
        override val status: StateFlow<OnDemandBackendsStatus> = _status.asStateFlow()

        fun setPim(state: BackendRunState) {
            _status.value = _status.value.copy(pim = state)
        }

        override fun canControl(): Boolean = true
        override suspend fun refresh(): OnDemandBackendsStatus = _status.value
        override suspend fun switchToPim(): Result<OnDemandBackendsStatus> = Result.success(_status.value)
        override suspend fun stopPim(): Result<OnDemandBackendsStatus> = Result.success(_status.value)
        override suspend fun switchToMaps(): Result<OnDemandBackendsStatus> = Result.success(_status.value)
        override suspend fun stopMaps(): Result<OnDemandBackendsStatus> = Result.success(_status.value)
        override suspend fun stopAll(): Result<OnDemandBackendsStatus> = Result.success(_status.value)
    }

    private fun newChannel(backends: ControllableBackendsRepo) = PimBackendChannel(
        settingsProvider = { PimBackendSettings.DEFAULT },
        onDemandBackendsRepository = backends,
        logger = SilentLogger,
    )

    @Test
    fun awaitRetryWakesImmediatelyWhenPimTransitionsToRunning() = runTest {
        val backends = ControllableBackendsRepo(BackendRunState.STARTING)
        val channel = newChannel(backends)

        val waiter = async {
            channel.awaitRetry(normalInterval = 10.seconds, fastWarmup = false)
        }
        advanceTimeBy(250)
        runCurrent()
        assertFalse(waiter.isCompleted)

        backends.setPim(BackendRunState.RUNNING)
        runCurrent()
        assertTrue("Expected immediate wake when PIM transitions STARTING -> RUNNING", waiter.isCompleted)
    }

    @Test
    fun awaitRetryUsesFastWarmupIntervalThenBacksOffToNormalInterval() = runTest {
        val backends = ControllableBackendsRepo(BackendRunState.RUNNING)
        val channel = newChannel(backends)

        val fastWaiter = async {
            channel.awaitRetry(normalInterval = 10.seconds, fastWarmup = true)
        }
        advanceTimeBy(1_500)
        runCurrent()
        assertFalse(fastWaiter.isCompleted)
        advanceTimeBy(600)
        runCurrent()
        assertTrue("Expected fast warm-up retry after 2s", fastWaiter.isCompleted)

        val normalWaiter = async {
            channel.awaitRetry(normalInterval = 10.seconds, fastWarmup = false)
        }
        advanceTimeBy(5_000)
        runCurrent()
        assertFalse("Should not wake early when already RUNNING and not in warm-up", normalWaiter.isCompleted)
        advanceTimeBy(5_100)
        runCurrent()
        assertTrue("Expected normal retry after 10s", normalWaiter.isCompleted)
    }
}
