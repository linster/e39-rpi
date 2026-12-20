package ca.stefanm.ibus.gui.chat

import ca.stefanm.ibus.configuration.ConfigurationStorage
import ca.stefanm.ibus.configuration.E39Config
import ca.stefanm.ibus.gui.chat.service.AccountRoomRef
import ca.stefanm.ibus.gui.chat.service.MatrixAccountId
import ca.stefanm.ibus.lib.logging.Logger
import com.uchuhimo.konf.Config
import de.connect2x.trixnity.core.model.RoomId
import javax.inject.Inject

/**
 * Persists the most recently used Matrix room and DM along with their owning [MatrixAccountId] (#187).
 * Falls back cleanly to [fallbackAccountId] when loading legacy bare `RoomId` entries from older configs.
 */
class MostRecentStorage internal constructor(
    private val logger: Logger,
    private val configProvider: () -> Config,
) {
    @Inject
    constructor(
        logger: Logger,
        configurationStorage: ConfigurationStorage,
    ) : this(
        logger = logger,
        configProvider = { configurationStorage.config },
    )

    companion object {
        const val TAG = "MostRecentStorage"
    }

    fun saveMostRecentRoom(ref: AccountRoomRef) {
        logger.d(TAG, "saveMostRecentRoom: ${ref.accountId} / ${ref.roomId}")
        val cfg = configProvider()
        cfg[E39Config.MatrixMostRecentlyUsedConfig.mostRecentRoomAccountId] = ref.accountId.value
        cfg[E39Config.MatrixMostRecentlyUsedConfig.mostRecentRoomId] = ref.roomId.full
    }

    fun saveMostRecentDm(ref: AccountRoomRef) {
        logger.d(TAG, "saveMostRecentDm: ${ref.accountId} / ${ref.roomId}")
        val cfg = configProvider()
        cfg[E39Config.MatrixMostRecentlyUsedConfig.mostRecentDmAccountId] = ref.accountId.value
        cfg[E39Config.MatrixMostRecentlyUsedConfig.mostRecentDmId] = ref.roomId.full
    }

    fun loadMostRecentRoom(fallbackAccountId: MatrixAccountId? = null): AccountRoomRef? {
        val cfg = configProvider()
        val roomStr = cfg[E39Config.MatrixMostRecentlyUsedConfig.mostRecentRoomId]
            ?.takeIf { it.isNotBlank() } ?: return null
        val acctStr = cfg[E39Config.MatrixMostRecentlyUsedConfig.mostRecentRoomAccountId]
            ?.takeIf { it.isNotBlank() }
        val accountId = acctStr?.let { MatrixAccountId(it) } ?: fallbackAccountId ?: return null
        return AccountRoomRef(accountId = accountId, roomId = RoomId(roomStr))
    }

    fun loadMostRecentDm(fallbackAccountId: MatrixAccountId? = null): AccountRoomRef? {
        val cfg = configProvider()
        val dmStr = cfg[E39Config.MatrixMostRecentlyUsedConfig.mostRecentDmId]
            ?.takeIf { it.isNotBlank() } ?: return null
        val acctStr = cfg[E39Config.MatrixMostRecentlyUsedConfig.mostRecentDmAccountId]
            ?.takeIf { it.isNotBlank() }
        val accountId = acctStr?.let { MatrixAccountId(it) } ?: fallbackAccountId ?: return null
        return AccountRoomRef(accountId = accountId, roomId = RoomId(dmStr))
    }

    fun saveMostRecentRoomId(mostRecentRoomId: RoomId) {
        logger.d(TAG, "saveMostRecentRoomId: $mostRecentRoomId")
        configProvider()[E39Config.MatrixMostRecentlyUsedConfig.mostRecentRoomId] = mostRecentRoomId.full
    }

    fun saveMostRecentDmId(dmId: RoomId) {
        logger.d(TAG, "saveMostRecentDmId: $dmId")
        configProvider()[E39Config.MatrixMostRecentlyUsedConfig.mostRecentDmId] = dmId.full
    }

    fun loadMostRecentRoomId(): RoomId? =
        configProvider()[E39Config.MatrixMostRecentlyUsedConfig.mostRecentRoomId]
            ?.takeIf { it.isNotBlank() }
            ?.let { RoomId(it) }

    fun loadMostRecentDmId(): RoomId? =
        configProvider()[E39Config.MatrixMostRecentlyUsedConfig.mostRecentDmId]
            ?.takeIf { it.isNotBlank() }
            ?.let { RoomId(it) }
}
