package ca.stefanm.ibus.gui.chat

import ca.stefanm.ibus.configuration.E39Config
import ca.stefanm.ibus.gui.chat.service.AccountRoomRef
import ca.stefanm.ibus.gui.chat.service.MatrixAccountFormatting
import ca.stefanm.ibus.gui.chat.service.MatrixAccountId
import ca.stefanm.ibus.gui.chat.service.MatrixAccountSummary
import ca.stefanm.ibus.lib.logging.SilentLogger
import com.uchuhimo.konf.Config
import de.connect2x.trixnity.client.MatrixClient
import de.connect2x.trixnity.clientserverapi.client.SyncState
import de.connect2x.trixnity.core.model.RoomId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

internal class MostRecentStorageTest {

    @Test
    fun savesAndLoadsAccountScopedRoomAndDm() {
        val config = Config { addSpec(E39Config) }
        val storage = MostRecentStorage(SilentLogger) { config }

        val roomRef = AccountRoomRef(MatrixAccountId("alice_matrix_org"), RoomId("!room1:matrix.org"))
        val dmRef = AccountRoomRef(MatrixAccountId("stefan_dripfeed_local"), RoomId("!dm2:dripfeed.local"))

        storage.saveMostRecentRoom(roomRef)
        storage.saveMostRecentDm(dmRef)

        assertEquals(roomRef, storage.loadMostRecentRoom())
        assertEquals(dmRef, storage.loadMostRecentDm())
        assertEquals(roomRef.roomId, storage.loadMostRecentRoomId())
        assertEquals(dmRef.roomId, storage.loadMostRecentDmId())
    }

    @Test
    fun fallsBackToFallbackAccountIdForLegacyBareRoomId() {
        val config = Config { addSpec(E39Config) }
        config[E39Config.MatrixMostRecentlyUsedConfig.mostRecentRoomId] = "!legacy:matrix.org"
        config[E39Config.MatrixMostRecentlyUsedConfig.mostRecentRoomAccountId] = null

        val storage = MostRecentStorage(SilentLogger) { config }
        assertNull(storage.loadMostRecentRoom(fallbackAccountId = null))

        val fallback = MatrixAccountId("default")
        assertEquals(
            AccountRoomRef(fallback, RoomId("!legacy:matrix.org")),
            storage.loadMostRecentRoom(fallbackAccountId = fallback),
        )
    }

    @Test
    fun formattingDisambiguatesMultiServerRoomsAndHeaders() {
        assertEquals(
            MatrixAccountId("alice_matrix.org"),
            MatrixAccountFormatting.accountIdFrom("@alice:matrix.org"),
        )
        assertEquals(
            "matrix.org",
            MatrixAccountFormatting.serverBadge("@alice:matrix.org", "https://matrix-client.matrix.org"),
        )
        assertEquals(
            "General [dripfeed.local]",
            MatrixAccountFormatting.formatRoomRowLabel("General", "dripfeed.local", multiAccount = true),
        )
        assertEquals(
            "General",
            MatrixAccountFormatting.formatRoomRowLabel("General", "dripfeed.local", multiAccount = false),
        )
        assertEquals(
            "Room: General [matrix.org]",
            MatrixAccountFormatting.formatRoomHeader("General", "matrix.org", multiAccount = true),
        )
        assertEquals(
            "Room: General",
            MatrixAccountFormatting.formatRoomHeader("General", "matrix.org", multiAccount = false),
        )

        val summary = MatrixAccountSummary(
            id = MatrixAccountId("alice_matrix.org"),
            homeserverUrl = "https://matrix.org",
            userId = "@alice:matrix.org",
            displayLabel = "@alice:matrix.org",
            loginState = MatrixClient.LoginState.LOGGED_IN,
            syncState = SyncState.RUNNING,
            running = true,
        )
        assertEquals("@alice:matrix.org (Connected)", MatrixAccountFormatting.formatAccountRow(summary))
    }
}
