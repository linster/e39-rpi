package ca.stefanm.ibus.gui.apps.newsreader

import ca.stefanm.ibus.configuration.CarPlatformConfiguration
import ca.stefanm.ibus.configuration.E39Config
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionSubject
import ca.stefanm.ibus.gui.apps.actionRouter.apps.maps.LocationSubjectFactory
import ca.stefanm.ibus.gui.chat.service.MatrixAccountId
import ca.stefanm.ibus.gui.menu.display.DisplayLayoutClass
import ca.stefanm.ibus.gui.menu.display.DisplayMetrics
import ca.stefanm.ibus.gui.menu.display.DisplayProfile
import de.connect2x.trixnity.clientserverapi.client.SyncState
import de.connect2x.trixnity.core.model.EventId
import de.connect2x.trixnity.core.model.RoomId

/**
 * Display profiles matching `nix-dripfeed`'s `CardDisplayProfile` enum (`dev.esquilax.dripfeed.remote_card.profiles`).
 */
enum class DripfeedCardDisplayProfile(
    val wireName: String,
    val widthPx: Int,
    val heightPx: Int,
    val compact: Boolean,
) {
    E39_400X234("E39_400X234", 400, 234, true),
    CARDPUTER_320X170("CARDPUTER_320X170", 320, 170, true),
    SURFACE_RT_1366X768("SURFACE_RT_1366X768", 1366, 768, false);

    companion object {
        fun fromWireName(name: String?): DripfeedCardDisplayProfile? =
            entries.firstOrNull { it.wireName.equals(name?.trim(), ignoreCase = true) }

        /**
         * Maps the HMI's resolved [DisplayMetrics] and [CarPlatformConfiguration.MachineType]
         * to the matching Dripfeed RemoteCompose card profile.
         */
        fun resolveFor(
            displayMetrics: DisplayMetrics,
            machineType: CarPlatformConfiguration.MachineType = CarPlatformConfiguration.MachineType.E39,
        ): DripfeedCardDisplayProfile = when {
            displayMetrics.profile == DisplayProfile.CARDPUTER_ZERO ||
                displayMetrics.layoutClass == DisplayLayoutClass.COMPACT -> CARDPUTER_320X170

            displayMetrics.layoutClass == DisplayLayoutClass.WIDE -> SURFACE_RT_1366X768

            machineType == CarPlatformConfiguration.MachineType.CARDPUTER_ZERO &&
                displayMetrics.profile == DisplayProfile.CUSTOM &&
                displayMetrics.targetWidthPx <= 360 -> CARDPUTER_320X170

            else -> E39_400X234
        }
    }
}

/** Per-feed Matrix PDF upload mode reported on `dev.esquilax.dripfeed.article.pdf_mode`. */
enum class DripfeedPdfMode {
    ON_DEMAND,
    PRE_UPLOAD,
    NONE;

    companion object {
        fun fromWireName(name: String?): DripfeedPdfMode =
            entries.firstOrNull { it.name.equals(name?.trim(), ignoreCase = true) } ?: ON_DEMAND
    }
}

/**
 * Single RemoteCompose `.rc` card payload embedded in `dev.esquilax.dripfeed.remote_card`.
 * Supports either inline base64 ([payloadB64] / [bytes]) or a Matrix media reference
 * ([payloadMxcUri]) for photo-rich `.rc` documents that exceed Matrix's 65 KB event limit (#229).
 */
data class DripfeedRemoteCardPayload(
    val profile: DripfeedCardDisplayProfile,
    val widthPx: Int,
    val heightPx: Int,
    val sizeBytes: Int,
    val payloadB64: String = "",
    val bytes: ByteArray = ByteArray(0),
    val payloadMxcUri: String? = null,
) {
    val hasInlineBytes: Boolean get() = bytes.isNotEmpty()

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is DripfeedRemoteCardPayload) return false
        return profile == other.profile &&
            widthPx == other.widthPx &&
            heightPx == other.heightPx &&
            sizeBytes == other.sizeBytes &&
            payloadB64 == other.payloadB64 &&
            bytes.contentEquals(other.bytes) &&
            payloadMxcUri == other.payloadMxcUri
    }

    override fun hashCode(): Int {
        var result = profile.hashCode()
        result = 31 * result + widthPx
        result = 31 * result + heightPx
        result = 31 * result + sizeBytes
        result = 31 * result + payloadB64.hashCode()
        result = 31 * result + bytes.contentHashCode()
        result = 31 * result + (payloadMxcUri?.hashCode() ?: 0)
        return result
    }
}

/**
 * Parsed geographic location metadata from a Matrix card (`location`, `geo_uri`, or `map:show_poi`
 * payload) that may carry direct coordinates and/or an address string for lazy geocoding (#234).
 */
data class MapPointRequest(
    val lat: Double? = null,
    val lon: Double? = null,
    val label: String? = null,
    val subtitle: String? = null,
    val address: String? = null,
) {
    val hasCoordinates: Boolean
        get() = lat != null && lon != null &&
            lat.isFinite() && lon.isFinite() &&
            lat in -90.0..90.0 && lon in -180.0..180.0

    val hasAddress: Boolean
        get() = !address.isNullOrBlank()

    val isValid: Boolean
        get() = hasCoordinates || hasAddress

    val displayLabel: String
        get() = label?.trim()?.takeIf { it.isNotEmpty() }
            ?: address?.trim()?.takeIf { it.isNotEmpty() }
            ?: if (hasCoordinates) "%.5f, %.5f".format(lat, lon) else "Map Point"

    fun toLocationSubject(factory: LocationSubjectFactory): ActionSubject.LocationSubject? = when {
        hasCoordinates -> factory.fromCoordinates(
            lat = lat!!,
            lon = lon!!,
            label = displayLabel,
            subtitle = subtitle,
            address = address,
        )
        hasAddress -> factory.fromAddress(
            address = address!!.trim(),
            label = label,
            subtitle = subtitle,
        )
        else -> null
    }
}

/** Unread Dripfeed news article decoded from a Matrix `m.room.message` timeline event. */
data class DripfeedMatrixArticle(
    val accountId: MatrixAccountId,
    val roomId: RoomId,
    val roomName: String,
    val eventId: EventId,
    val originTimestampMs: Long,
    val articleId: Long,
    val feedId: String?,
    val source: String,
    val title: String,
    val summary: String,
    val canonicalUrl: String,
    val publishedAtMs: Long?,
    val hasHnComments: Boolean,
    val pdfMode: DripfeedPdfMode,
    val pdfMxcUri: String?,
    val defaultProfile: DripfeedCardDisplayProfile,
    val actions: List<String>,
    val remoteCardProfiles: Map<DripfeedCardDisplayProfile, DripfeedRemoteCardPayload>,
    val mapPoint: MapPointRequest? = null,
) {
    /** Select the best `.rc` binary card for [preferred] (exact -> default -> any available). */
    fun selectCardFor(preferred: DripfeedCardDisplayProfile): DripfeedRemoteCardPayload? =
        remoteCardProfiles[preferred]
            ?: remoteCardProfiles[defaultProfile]
            ?: remoteCardProfiles.values.firstOrNull()
}

data class DripfeedReaderContent(
    val articleId: Long,
    val title: String,
    val byline: String?,
    val siteName: String?,
    val sourceUrl: String,
    val excerpt: String?,
    val paragraphs: List<String>,
    val wordCount: Int,
    val fetchedAtEpochMs: Long,
)

data class DripfeedCommentNode(
    val id: String,
    val author: String,
    val text: String,
    val createdAtEpochMs: Long?,
    val depth: Int,
    val children: List<DripfeedCommentNode>,
)

data class DripfeedCommentThread(
    val source: String,
    val found: Boolean,
    val itemId: String?,
    val itemUrl: String?,
    val title: String?,
    val author: String?,
    val points: Int?,
    val totalComments: Int,
    val comments: List<DripfeedCommentNode>,
)

data class DripfeedPollSummary(
    val feedsPolled: Int,
    val newArticlesPosted: Int,
    val duplicatesSkipped: Int,
    val seededSilently: Int,
    val fuzzySuppressed: Int,
    val errors: List<String>,
)

/** Decoded `dev.esquilax.card.rpc_result` Matrix event cached in Trixnity's timeline DB. */
data class DripfeedRpcResult(
    val eventId: EventId,
    val requestId: String,
    val op: String,
    val ok: Boolean,
    val targetEventId: EventId?,
    val articleId: Long?,
    val error: String?,
    val reader: DripfeedReaderContent? = null,
    val comments: DripfeedCommentThread? = null,
    val pdfMxcUri: String? = null,
    val pdfFilename: String? = null,
    val pdfLayout: String? = null,
    val pdfIncludesComments: Boolean = false,
    val pdfCached: Boolean = false,
    val pollSummary: DripfeedPollSummary? = null,
    val originTimestampMs: Long = 0L,
)

data class NewsreaderRoomSummary(
    val accountId: MatrixAccountId,
    val roomId: RoomId,
    val displayName: String,
    val canonicalAlias: String?,
    val isPinned: Boolean,
)

data class NewsreaderSettings(
    val matrixAccountId: String = "",
    val roomIds: List<String> = emptyList(),
    val pdfLayout: E39Config.NewsreaderConfig.PdfLayout = E39Config.NewsreaderConfig.PdfLayout.COMPACT,
    val includeHnCommentsInPdf: Boolean = false,
    val prefetchPdfsOnWifi: Boolean = true,
    val autoMarkDoneOnDetailsView: Boolean = false,
) {
    val configuredAccountId: MatrixAccountId?
        get() = matrixAccountId.trim().takeIf { it.isNotEmpty() }?.let(::MatrixAccountId)
}

sealed class NewsreaderConnectionState {
    /** No Matrix account is configured on the HMI at all. */
    object NoAccount : NewsreaderConnectionState()

    /** The configured (or only) Matrix account is not currently logged in. */
    data class LoggedOut(val accountId: MatrixAccountId?, val identityLabel: String?) : NewsreaderConnectionState()

    /** Account is logged in and local Trixnity DB is readable, but sync is currently offline/errored. */
    data class OfflineWithCache(
        val accountId: MatrixAccountId,
        val identityLabel: String,
        val syncState: SyncState?,
    ) : NewsreaderConnectionState()

    /** Account is logged in and syncing cleanly. */
    data class Connected(
        val accountId: MatrixAccountId,
        val identityLabel: String,
        val syncState: SyncState,
    ) : NewsreaderConnectionState()
}

/** Generic Matrix HostAction constants matching `nix-dripfeed` (`linster/nix-dripfeed#14`). */
object DripfeedMatrixActions {
    const val MATRIX_REACT = "matrix:react"
    const val MATRIX_REDACT = "matrix:redact"
    const val MATRIX_RPC = "matrix:rpc"
    const val MATRIX_OPEN_MXC = "matrix:open_mxc"
    const val MAP_SHOW_POI = "map:show_poi"

    const val DRIPFEED_VIEW_MORE = "dripfeed:view_more"
    const val DRIPFEED_DISMISS = "dripfeed:dismiss"
    const val DRIPFEED_BOOKMARK = "dripfeed:bookmark"
    const val DRIPFEED_OPEN = "dripfeed:open"

    const val REACT_DISMISS = "✅"
    const val REACT_BOOKMARK = "🔖"

    const val RPC_EVENT_TYPE = "dev.esquilax.card.rpc"
    const val RPC_RESULT_EVENT_TYPE = "dev.esquilax.card.rpc_result"
}
