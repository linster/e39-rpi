package ca.stefanm.ibus.lib.hardwareDrivers.keyboard

import ca.stefanm.ibus.configuration.ConfigurationStorage
import ca.stefanm.ibus.configuration.E39Config
import ca.stefanm.ibus.di.ApplicationScope
import ca.stefanm.ibus.lib.logging.Logger
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject

/**
 * Persists [CardputerKeyBindings] in `config.conf` (`E39Config.CardputerKeyboardConfig`)
 * and exposes them reactively to [HardwareKeyboardRepository] and `CardputerKeyboardSettingsScreen`.
 */
@ApplicationScope
class CardputerKeyboardSettingsRepository internal constructor(
    private val readInitial: () -> CardputerKeyBindings,
    private val persist: (CardputerKeyBindings) -> Unit,
    private val logger: Logger,
) {
    @Inject
    constructor(
        configurationStorage: ConfigurationStorage,
        logger: Logger,
    ) : this(
        readInitial = {
            val c = configurationStorage.config
            CardputerKeyBindings(
                knobLeftKey = CardputerKeyBindings.normalizeKeyToken(c[E39Config.CardputerKeyboardConfig.knobLeftKey]),
                prevTrackKey = CardputerKeyBindings.normalizeKeyToken(c[E39Config.CardputerKeyboardConfig.prevTrackKey]),
                nextTrackKey = CardputerKeyBindings.normalizeKeyToken(c[E39Config.CardputerKeyboardConfig.nextTrackKey]),
                knobPressKey = CardputerKeyBindings.normalizeKeyToken(c[E39Config.CardputerKeyboardConfig.knobPressKey]),
                knobRightKey = CardputerKeyBindings.normalizeKeyToken(c[E39Config.CardputerKeyboardConfig.knobRightKey]),
                menuKey = CardputerKeyBindings.normalizeKeyToken(c[E39Config.CardputerKeyboardConfig.menuKey]),
                arrowNavigationEnabled = c[E39Config.CardputerKeyboardConfig.arrowNavigationEnabled],
            )
        },
        persist = { next ->
            val c = configurationStorage.config
            c[E39Config.CardputerKeyboardConfig.knobLeftKey] = next.knobLeftKey
            c[E39Config.CardputerKeyboardConfig.prevTrackKey] = next.prevTrackKey
            c[E39Config.CardputerKeyboardConfig.nextTrackKey] = next.nextTrackKey
            c[E39Config.CardputerKeyboardConfig.knobPressKey] = next.knobPressKey
            c[E39Config.CardputerKeyboardConfig.knobRightKey] = next.knobRightKey
            c[E39Config.CardputerKeyboardConfig.menuKey] = next.menuKey
            c[E39Config.CardputerKeyboardConfig.arrowNavigationEnabled] = next.arrowNavigationEnabled
        },
        logger = logger,
    )

    companion object {
        const val TAG = "CardputerKeyboardSettings"
    }

    private val _bindings = MutableStateFlow(readInitial())
    val bindings: StateFlow<CardputerKeyBindings> = _bindings.asStateFlow()

    fun update(next: CardputerKeyBindings) {
        if (next == _bindings.value) return
        logger.i(TAG, "Cardputer keyboard bindings updated: $next")
        persist(next)
        _bindings.value = next
    }

    fun setKey(action: CardputerKeyAction, rawKey: String) {
        update(_bindings.value.withKey(action, rawKey))
    }

    fun setArrowNavigationEnabled(enabled: Boolean) {
        update(_bindings.value.copy(arrowNavigationEnabled = enabled))
    }

    fun resetToDefaults() {
        update(CardputerKeyBindings.DEFAULT)
    }
}
