package ca.stefanm.ibus.gui.apps.actionRouter.actions

import ca.stefanm.ibus.gui.chat.service.MatrixAccountId
import ca.stefanm.ibus.lib.immich.ImmichAssetSummary
import com.javadocmd.simplelatlng.LatLng
import org.apache.commons.io.FileUtils
import java.io.File
import java.io.FileNotFoundException
import java.nio.file.Files
import kotlin.time.Instant

/** The subject of the action */
sealed interface ActionSubject {

    interface ActionFile : ActionSubject {
        val displayName: String
        val mimeTypeHint: String?
        val sizeBytes: Long?
        suspend fun materializeToFile(): Result<File>
    }

    /** A file from the file manager */
    class FileManagerFile(
        val file: File,
        val allowModify: Boolean,
        private val explicitMimeTypeHint: String? = null,
    ) : ActionFile {
        override val displayName: String
            get() = file.name

        override val sizeBytes: Long?
            get() = runCatching { if (file.isFile) FileUtils.sizeOf(file) else null }.getOrNull()

        override val mimeTypeHint: String?
            get() = explicitMimeTypeHint ?: runCatching { Files.probeContentType(file.toPath()) }.getOrNull()

        override suspend fun materializeToFile(): Result<File> =
            if (file.isFile && file.canRead()) {
                Result.success(file)
            } else {
                Result.failure(FileNotFoundException("File not readable: ${file.path}"))
            }
    }

    /** A Matrix-stored file (`mxc://...`) materialized to a local cached file on demand. */
    class MatrixFile(
        val accountId: MatrixAccountId,
        val mxcUri: String,
        override val displayName: String,
        override val mimeTypeHint: String? = null,
        override val sizeBytes: Long? = null,
        private val downloadToFile: suspend (mxcUri: String) -> Result<File>,
    ) : ActionFile {
        override suspend fun materializeToFile(): Result<File> = downloadToFile(mxcUri)
    }

    /** An Immich asset materialized to a local cached file on demand. */
    class ImmichAssetFile(
        val asset: ImmichAssetSummary,
        override val mimeTypeHint: String? = null,
        override val sizeBytes: Long? = null,
        private val downloadToFile: suspend (asset: ImmichAssetSummary) -> Result<File>,
    ) : ActionFile {
        override val displayName: String
            get() = asset.originalFileName.ifBlank { asset.id }

        override suspend fun materializeToFile(): Result<File> = downloadToFile(asset)
    }

    /** A received email attachment downloaded on demand via `MailService.GetAttachment` (#242). */
    class MailAttachmentFile(
        val messageId: String,
        val attachmentIndex: Int,
        override val displayName: String,
        override val mimeTypeHint: String? = null,
        override val sizeBytes: Long? = null,
        private val downloadToFile: suspend (messageId: String, attachmentIndex: Int) -> Result<File>,
    ) : ActionFile {
        override suspend fun materializeToFile(): Result<File> = downloadToFile(messageId, attachmentIndex)
    }

    /** An inline calendar event attachment downloaded on demand via `CalendarService.GetEventAttachment` (#243). */
    class CalendarAttachmentFile(
        val eventId: String,
        val recurrenceId: Instant? = null,
        val attachmentIndex: Int,
        override val displayName: String,
        override val mimeTypeHint: String? = null,
        override val sizeBytes: Long? = null,
        private val downloadToFile: suspend (eventId: String, recurrenceId: Instant?, attachmentIndex: Int) -> Result<File>,
    ) : ActionFile {
        override suspend fun materializeToFile(): Result<File> =
            downloadToFile(eventId, recurrenceId, attachmentIndex)
    }

    /** Result of lazily fetching one additional page of [ActionFile]s for a paged [ImageCollection] (#286). */
    data class ImageCollectionPage(
        val items: List<ActionFile>,
        val hasMore: Boolean,
        val totalCountHint: Int? = null,
    )

    /** A collection of images (e.g. photo attachments on an email or an Immich album/library) for grid viewing or slideshow (#242, #286). */
    data class ImageCollection(
        val title: String,
        val subtitle: String? = null,
        val items: List<ActionFile>,
        /**
         * Optional known total number of items across all pages (e.g. Immich album `assetCount` or
         * library `total`) when [loadNextPage] can supply additional items beyond [items].
         */
        val totalCountHint: Int? = null,
        /**
         * Optional lazy page loader invoked sequentially by `ImageCollectionSlideLoader` as
         * playback approaches the end of currently loaded items.
         */
        val loadNextPage: (suspend () -> Result<ImageCollectionPage>)? = null,
    ) : ActionSubject {
        val isEmpty: Boolean
            get() = items.isEmpty() && loadNextPage == null

        val isNotEmpty: Boolean
            get() = !isEmpty

        /** Best-known display count for UI labels like `Play Slideshow (N)...`. */
        val displayCount: Int?
            get() = when {
                loadNextPage == null -> items.size
                totalCountHint != null -> maxOf(totalCountHint, items.size)
                else -> null
            }

        /** Human-readable count label, e.g. `"200"` or `"24+"` when total is unknown while paging. */
        val displayCountLabel: String
            get() = displayCount?.toString()
                ?: if (items.isNotEmpty()) "${items.size}+" else ""
    }

    /** A local directory (e.g. selected in File Manager) for generic folder-level actions (#260). */
    data class FolderSubject(
        val folder: File,
        val allowModify: Boolean,
    ) : ActionSubject {
        val displayName: String
            get() = folder.name.ifBlank { folder.absolutePath }
    }

    /** A location we want to view, navigate to, save as a POI, or share. */
    sealed interface LocationSubject : ActionSubject {
        val displayName: String
        val subtitle: String?
            get() = null
        val address: String?
            get() = null

        /** Non-null when coordinates are already known offline; null when geocoding is required. */
        val knownLocation: LatLng?

        suspend fun resolveLocation(): Result<LatLng>
    }

    /** Our current GPS location, in case we want to tell someone where
     *  we are right now. [location] and []time] matter.
     */
    data class CurrentGpsLocation(
        val location: LatLng,
        val time: Instant,
    ) : LocationSubject {
        override val displayName: String
            get() = "%.5f, %.5f".format(location.latitude, location.longitude)

        override val knownLocation: LatLng
            get() = location

        override suspend fun resolveLocation(): Result<LatLng> = Result.success(location)
    }

    /**
     * A named location (POI, card location, venue, EXIF photo location, etc.)
     * with known coordinates and optional [subtitle] and [address].
     */
    data class LocationWithName(
        val location: LatLng,
        val name: String,
        override val subtitle: String? = null,
        override val address: String? = null,
    ) : LocationSubject {
        override val displayName: String
            get() = name.trim().ifEmpty {
                address?.trim()?.takeIf { it.isNotEmpty() }
                    ?: "%.5f, %.5f".format(location.latitude, location.longitude)
            }

        override val knownLocation: LatLng
            get() = location

        override suspend fun resolveLocation(): Result<LatLng> = Result.success(location)
    }

    /**
     * An address-only location (e.g. Contact address, Calendar venue, or address-only `map:show_poi`)
     * resolved lazily to coordinates via [geocode].
     */
    class UnresolvedAddress(
        override val address: String,
        val label: String? = null,
        override val subtitle: String? = null,
        private val geocode: suspend (address: String) -> Result<LatLng>,
    ) : LocationSubject {
        @Volatile
        private var resolvedLocation: LatLng? = null

        override val displayName: String
            get() = label?.trim()?.takeIf { it.isNotEmpty() } ?: address.trim()

        override val knownLocation: LatLng?
            get() = resolvedLocation

        override suspend fun resolveLocation(): Result<LatLng> {
            resolvedLocation?.let { return Result.success(it) }
            return geocode(address).onSuccess { resolvedLocation = it }
        }
    }
}