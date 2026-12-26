package ca.stefanm.ca.stefanm.ibus.gui.apps.actionRouter.actions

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

    /** A location we want to send to someone. */
    sealed interface LocationSubject : ActionSubject {
        fun getLatLng() : LatLng
    }

    /** Our current GPS location, in case we want to tell someone where
     *  we are right now. Location and time matter.
     */
    class CurrentGpsLocation(
        val location : LatLng,
        val time : Instant
    ) : LocationSubject {
        override fun getLatLng(): LatLng = location
        fun getTimestamp(): Instant = time
    }

    /** Some named location, like a bakery or POI. A low-fi way
     *  of sharing a POI. Time doesn't matter as much for sharing these.
     */
    class LocationWithName(
        val location : LatLng,
        val name : String
    ) : LocationSubject {
        override fun getLatLng(): LatLng = location
    }

    class HouseCardLocation(
        val location : LatLng,
        // TODO fill in the other house card data.
    ) : LocationSubject {
        override fun getLatLng(): LatLng = location
    }

}