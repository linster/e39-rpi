package ca.stefanm.ibus.lib.hardwareDrivers.backlight

import ca.stefanm.ibus.annotations.services.PlatformServiceInfo
import ca.stefanm.ibus.car.di.ConfiguredCarModule
import ca.stefanm.ibus.car.platform.BacklightServiceGroup
import ca.stefanm.ibus.car.platform.LongRunningService
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import javax.inject.Inject
import javax.inject.Named

@PlatformServiceInfo(
    name = "ScreenTimeoutService",
    description = "Dims and blanks the hardware backlight after idle timeout and consumes the first wake input event (#145)."
)
@BacklightServiceGroup
class ScreenTimeoutService @Inject constructor(
    private val screenTimeoutController: ScreenTimeoutController,
    @Named(ConfiguredCarModule.SERVICE_COROUTINE_SCOPE) coroutineScope: CoroutineScope,
    @Named(ConfiguredCarModule.SERVICE_COROUTINE_DISPATCHER) parsingDispatcher: CoroutineDispatcher,
) : LongRunningService(coroutineScope, parsingDispatcher) {

    override suspend fun doWork() {
        screenTimeoutController.runIdleMonitor()
    }
}
