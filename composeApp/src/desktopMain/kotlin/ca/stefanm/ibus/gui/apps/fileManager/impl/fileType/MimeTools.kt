package ca.stefanm.ibus.gui.apps.fileManager.impl.fileType

import ca.stefanm.ibus.di.ApplicationScope
import ca.stefanm.ibus.lib.logging.Logger
import com.drew.imaging.ImageMetadataReader
import com.drew.metadata.exif.ExifSubIFDDescriptor
import com.drew.metadata.exif.ExifSubIFDDirectory
import com.drew.metadata.exif.makernotes.CanonMakernoteDescriptor
import com.drew.metadata.exif.makernotes.CanonMakernoteDirectory
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.format
import kotlinx.datetime.toLocalDateTime
import org.apache.commons.io.FilenameUtils
import org.overviewproject.mime_types.MimeTypeDetector
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import javax.inject.Inject
import kotlin.time.Instant
import kotlin.time.toKotlinInstant


typealias DrewFileType = com.drew.imaging.FileType
@ApplicationScope
class MimeTools @Inject constructor(
    private val logger: Logger,
    private val mimeTypeDetector: MimeTypeDetector
)
{
    companion object {
        const val TAG = "MimeTools"
        private val sharedDetector: MimeTypeDetector by lazy { MimeTypeDetector() }
        private val PLAYLIST_EXTENSIONS = setOf("m3u", "m3u8")
        private val PLAYLIST_MIME_TYPES = setOf(
            "audio/x-mpegurl",
            "application/x-mpegurl",
            "application/vnd.apple.mpegurl",
            "audio/mpegurl",
        )
        private val ARCHIVE_SINGLE_EXTENSIONS = setOf(
            "zip", "tar", "gz", "tgz", "bz2", "tbz2", "tbz", "xz", "txz", "7z", "rar",
        )
        private val ARCHIVE_COMPOUND_SUFFIXES = listOf(
            ".tar.gz", ".tar.bz2", ".tar.xz",
        )
        private val ARCHIVE_MIME_TYPES = setOf(
            "application/zip",
            "application/x-zip-compressed",
            "application/x-tar",
            "application/tar",
            "application/gzip",
            "application/x-gzip",
            "application/x-compressed-tar",
            "application/x-bzip2",
            "application/x-bzip",
            "application/x-bzip-compressed-tar",
            "application/x-bzip2-compressed-tar",
            "application/x-xz",
            "application/x-xz-compressed-tar",
            "application/x-7z-compressed",
            "application/vnd.rar",
            "application/x-rar-compressed",
        )

        /** True when [fileName] ends with `.m3u` or `.m3u8` (case-insensitive). */
        fun isPlaylistFileName(fileName: String): Boolean {
            val ext = FilenameUtils.getExtension(fileName.trim()).lowercase()
            return ext in PLAYLIST_EXTENSIONS
        }

        /** True when [mimeType] is a standard M3U/M3U8 playlist MIME type. */
        fun isPlaylistMimeType(mimeType: String?): Boolean {
            val normalized = mimeType?.lowercase()?.substringBefore(';')?.trim().orEmpty()
            return normalized in PLAYLIST_MIME_TYPES
        }

        /** True when [fileName] has a recognized archive extension (including `.tar.gz`, `.tar.bz2`, `.tar.xz`). */
        fun isArchiveFileName(fileName: String): Boolean {
            val lower = fileName.trim().lowercase()
            if (ARCHIVE_COMPOUND_SUFFIXES.any { lower.endsWith(it) && lower.length > it.length }) {
                return true
            }
            val ext = FilenameUtils.getExtension(lower)
            return ext in ARCHIVE_SINGLE_EXTENSIONS
        }

        /** True when [mimeType] is a recognized archive or compressed-stream MIME type. */
        fun isArchiveMimeType(mimeType: String?): Boolean {
            val normalized = mimeType?.lowercase()?.substringBefore(';')?.trim().orEmpty()
            return normalized in ARCHIVE_MIME_TYPES
        }

        /**
         * Infers a MIME type from [fileName] alone using the freedesktop shared-mime-info database
         * without reading file contents.
         */
        fun mimeTypeForFileName(
            fileName: String,
            detector: MimeTypeDetector = sharedDetector,
        ): String? {
            val trimmed = fileName.trim()
            if (trimmed.isEmpty()) return null
            return runCatching {
                detector.detectMimeType(trimmed) { ByteArray(0) }
            }.getOrNull()?.takeIf { it.isNotBlank() && it != "application/octet-stream" }
        }

        /**
         * Returns a standard lowercase file extension (without leading dot) for a MIME type string,
         * falling back to `"bin"` when unrecognized.
         */
        fun extensionForMimeType(mimeType: String?): String {
            val normalized = mimeType?.lowercase()?.substringBefore(';')?.trim().orEmpty()
            return when (normalized) {
                "image/jpeg" -> "jpg"
                "image/png" -> "png"
                "image/gif" -> "gif"
                "image/webp" -> "webp"
                "image/bmp" -> "bmp"
                "image/tiff" -> "tiff"
                "image/heif", "image/heic" -> "heif"
                "video/mp4" -> "mp4"
                "video/x-matroska" -> "mkv"
                "video/quicktime" -> "mov"
                "video/webm" -> "webm"
                "video/x-msvideo" -> "avi"
                "application/pdf" -> "pdf"
                "audio/mpeg" -> "mp3"
                "audio/flac" -> "flac"
                "audio/ogg" -> "ogg"
                "audio/wav", "audio/x-wav" -> "wav"
                "audio/mp4" -> "m4a"
                "text/plain" -> "txt"
                "audio/x-mpegurl", "application/x-mpegurl", "audio/mpegurl" -> "m3u"
                "application/vnd.apple.mpegurl" -> "m3u8"
                "application/zip", "application/x-zip-compressed" -> "zip"
                "application/x-tar", "application/tar" -> "tar"
                "application/gzip", "application/x-gzip" -> "gz"
                "application/x-compressed-tar" -> "tar.gz"
                "application/x-bzip2", "application/x-bzip" -> "bz2"
                "application/x-bzip-compressed-tar", "application/x-bzip2-compressed-tar" -> "tar.bz2"
                "application/x-xz" -> "xz"
                "application/x-xz-compressed-tar" -> "tar.xz"
                else -> "bin"
            }
        }

        /**
         * Resolves a safe lowercase file extension for a cached file from [displayName] (via
         * Commons IO [FilenameUtils]) or falls back to [extensionForMimeType].
         */
        fun resolveCacheExtension(displayName: String?, mimeTypeHint: String?): String {
            val rawExt = displayName
                ?.trim()
                ?.let { FilenameUtils.getExtension(FilenameUtils.getName(it)) }
                ?.lowercase()
                .orEmpty()
            if (rawExt.isNotEmpty() && rawExt.length <= 16 && rawExt.all { it.isLetterOrDigit() }) {
                return rawExt
            }
            return extensionForMimeType(mimeTypeHint)
        }
    }

    //Get FileType from File()

    fun getFileTypeForFile(file : File) : FileType {
        if (!file.isFile) {
            return FileType.Unknown
        }
        return matchMimeStringToFileType(file, getMimeString(file)).first
    }

    fun getFileTypeAndMetaDataForFile(file: File, allData : Boolean) : Pair<FileType, Map<String, String>> {
        if (!file.isFile) {
            return FileType.Unknown to emptyMap()
        }
        val (fileType, hasMetaData) = matchMimeStringToFileType(file, getMimeString(file))
        return if (!hasMetaData) {
            fileType to emptyMap()
        } else {
            fileType to getMetadataMapForFile(file, fileType, allData)
        }

    }

    fun getMimeTypeForFile(file: File): String? = getMimeString(file)

    /**
     * Infers a MIME type from [fileName] alone using the freedesktop shared-mime-info database
     * without reading file contents (useful for remote/not-yet-downloaded files).
     */
    fun getMimeTypeForFileName(fileName: String): String? =
        mimeTypeForFileName(fileName, mimeTypeDetector)

    /**
     * Returns a standard lowercase file extension (without leading dot) for a MIME type string,
     * falling back to `"bin"` when unrecognized.
     */
    fun getFileExtensionForMimeType(mimeType: String?): String =
        extensionForMimeType(mimeType)

    private fun getMimeString(file: File) : String? {
        if (!file.isFile || !file.canRead()) {
            logger.d(TAG, "Cannot read file $file")
            return null
        }
        runCatching {
            mimeTypeDetector.detectMimeType(file)
        }.fold(
            onSuccess = { type -> return type },
            onFailure = { e ->
                logger.e(TAG, "Could not read mimetype", e)
                return null
            }
        )
    }

    /**
     * What file type is it, and can we get more metadata out of it?
     */
    private fun matchMimeStringToFileType(file : File, mimeString: String?) : Pair<FileType, Boolean> {
        if (!file.isFile || !file.canRead()) {
            return FileType.Unknown to false
        }
        if (isPlaylistFileName(file.name) || isPlaylistMimeType(mimeString)) {
            return FileType.Playlist to false
        }
        if (isArchiveFileName(file.name) || isArchiveMimeType(mimeString)) {
            return FileType.Archive to false
        }
        if (mimeString == null) {
            return FileType.Unknown to false
        }

        // If it's a file that Drew Noakes' library knows about, the bool in the pair
        // is true. Early return for picture, PDF, or video, since we'll know based on his
        // short list of supported types.
        // Read the contents of the file into a buffer, but only if it's small-ish
        // so that Drew's lib can get an input stream on it that supports mark/reset
        val fileSize = file.length()
        val inputStream = if (fileSize > 0 && fileSize < (25 * 1024 * 1024)) {
            val bytes = try {
                file.readBytes()
            } catch (e: IOException) {
                logger.e(TAG, "Could not read bytes from file $file", e)
                return guessMimeString(mimeString)
            } catch (e: SecurityException) {
                logger.e(TAG, "Permission denied reading file $file", e)
                return guessMimeString(mimeString)
            }
            ByteArrayInputStream(bytes)
        } else {
            // The file is empty or too big, just guess.
            return guessMimeString(mimeString)
        }
        val drewGuess : Pair<FileType, Boolean>? = inputStream.use {
            val drewFileType : DrewFileType? = try {
                com.drew.imaging.FileTypeDetector.detectFileType(it)
            } catch (e : IOException) {
                logger.e(TAG, "Stream didn't support mark/reset on file $file", e)
                // Just because the file is weird doesn't mean we still can't make a guess
                // about it's type.
                null
            }
            return@use when (drewFileType) {
                com.drew.imaging.FileType.Unknown -> {
                    //Drew's library doesn't know about it, but can keep guessing
                    null
                }
                null -> {
                    // Null means we couldn't open the file above. Maybe try guessing before
                    // giving up.
                    null
                }
                /** Pictures that are easy to open */
                com.drew.imaging.FileType.Jpeg,
                com.drew.imaging.FileType.Tiff,
                com.drew.imaging.FileType.Png,
                com.drew.imaging.FileType.Bmp,
                com.drew.imaging.FileType.Gif,
                com.drew.imaging.FileType.Ico,
                com.drew.imaging.FileType.Pcx,
                com.drew.imaging.FileType.Riff,
                com.drew.imaging.FileType.Heif,
                com.drew.imaging.FileType.WebP -> {
                    FileType.Picture to true
                }

                /** PDFs and things that can be opened in the PDF reader */
                com.drew.imaging.FileType.Eps,
                com.drew.imaging.FileType.Pdf -> {
                    FileType.PDF to true
                }
                /** Audio that's easy to play */
                com.drew.imaging.FileType.Wav,
                com.drew.imaging.FileType.Mp3 -> {
                    FileType.Audio to true
                }
                com.drew.imaging.FileType.Ram -> {
                    FileType.Audio to false
                }


                /** Movies we can play, and show metadata about */
                com.drew.imaging.FileType.Avi,
                com.drew.imaging.FileType.QuickTime,
                com.drew.imaging.FileType.Mp4 -> {
                    FileType.Movie to true
                }
                /** Movies we can play, but don't have extra metadata about */
                com.drew.imaging.FileType.Aac,
                com.drew.imaging.FileType.Asf,
                com.drew.imaging.FileType.Flv,
                com.drew.imaging.FileType.Vob -> {
                    FileType.Movie to false
                }

                com.drew.imaging.FileType.Sit,
                com.drew.imaging.FileType.Sitx,
                com.drew.imaging.FileType.Zip -> {
                    //Drew's lib knows what type it is but can't fetch metadata on it.
                    FileType.Archive to false
                }

                /** Fancy / weird / old desktop formats from 2001 that this device won't support */
                com.drew.imaging.FileType.Swf,
                com.drew.imaging.FileType.Qxp,
                com.drew.imaging.FileType.Mxf,
                com.drew.imaging.FileType.Indd,
                com.drew.imaging.FileType.Cfbf,
                com.drew.imaging.FileType.Psd,
                com.drew.imaging.FileType.Rtf -> {
                    FileType.Other to false
                }

                /** Weird Camera RAW formats we don't care about */
                com.drew.imaging.FileType.Arw,
                com.drew.imaging.FileType.Crw,
                com.drew.imaging.FileType.Cr2,
                com.drew.imaging.FileType.Nef,
                com.drew.imaging.FileType.Orf,
                com.drew.imaging.FileType.Raf,
                com.drew.imaging.FileType.Rw2,
                com.drew.imaging.FileType.Crx -> {
                    FileType.Other to false
                }
            }
        }
        if (drewGuess != null) {
            return drewGuess
        }

        // Make a guess from the mime database.
        // Considerations include what ComposeMediaPlayer supports.

        // We want to support all formats that GStreamer supports,
        // because that's what ComposeMediaPlayer supports

        // https://gstreamer.freedesktop.org/documentation/plugin-development/advanced/media-types.html?gi-language=c#list-of-defined-types

        return guessMimeString(mimeString)
    }

    private fun guessMimeString(mimeString: String?) : Pair<FileType, Boolean> {
        // Or, what if we just guessed.
        if (isPlaylistMimeType(mimeString)) {
            return FileType.Playlist to false
        }
        if (isArchiveMimeType(mimeString)) {
            return FileType.Archive to false
        }
        if (mimeString?.startsWith("audio/") == true) {
            return FileType.Audio to false
        }
        if (mimeString?.startsWith("video/") == true) {
            return FileType.Movie to false
        }
        if (mimeString?.startsWith("text/plain") == true) {
            return FileType.TextFile to false
        }
        if (mimeString?.startsWith("application/pdf") == true) {
            return FileType.PDF to false
        }
        return FileType.Other to false
    }

    // If all is false, only print common tags (EXIF for images)
    private fun getMetadataMapForFile(file : File, fileType: FileType, all : Boolean = false) : Map<String, String> {
        //https://github.com/drewnoakes/metadata-extractor/wiki/Getting-Started-(Java)
        if (!file.isFile || !file.canRead()) {
            return emptyMap()
        }

        if (fileType is FileType.Picture) {
            val metaDataResult = runCatching {
                ImageMetadataReader.readMetadata(file)
            }
            if (metaDataResult.isFailure) {
                logger.e(TAG, "Could not read metadata for $file", metaDataResult.exceptionOrNull())
            }
            val metadata = metaDataResult.getOrNull() ?: return emptyMap()

            if (all) {
                //Dump out everything
                //https://github.com/drewnoakes/metadata-extractor/wiki/Getting-Started-(Java)#print-out-all-tag-values

            }
            val returnedMap = mutableMapOf<String, String>()

            //TODO I also want the date taken, camera model

            val directory : ExifSubIFDDirectory? = metadata.getFirstDirectoryOfType(ExifSubIFDDirectory::class.java)
            if (directory == null) {
                logger.w(TAG, "ExifSubIFDDirectory for $file was null.")
                return emptyMap()
            }

            directory.dateOriginal?.toInstant()?.toKotlinInstant()
                ?.toLocalDateTime(TimeZone.currentSystemDefault())
                ?.format(LocalDateTime.Formats.ISO)?.let { returnedMap["Date Taken"] = it }

            directory.dateModified?.toInstant()?.toKotlinInstant()
                ?.toLocalDateTime(TimeZone.currentSystemDefault())
                ?.format(LocalDateTime.Formats.ISO)?.let { returnedMap["Date Modified"] = it }


            val descriptor = ExifSubIFDDescriptor(directory)

            with (descriptor) {
                returnedMap["Shutter spd"] = shutterSpeedDescription ?: "null"
                returnedMap["Aperture"] = apertureValueDescription ?: "null"
                returnedMap["iso"] = isoEquivalentDescription ?: "null"
                returnedMap["focalLength"] = focalLengthDescription ?: "null"
                returnedMap["exposureMode"] = exposureModeDescription ?: "null"
                returnedMap["WB Mode"] = whiteBalanceModeDescription ?: "null"
                returnedMap["WB"] = whiteBalanceDescription ?: "null"
                returnedMap["meteringMode"] = meteringModeDescription ?: "null"
                returnedMap["get35mmFilmEquivFocalLength"] = get35mmFilmEquivFocalLengthDescription() ?: "null"
                returnedMap["digitalZoomRatio"] = digitalZoomRatioDescription ?: "null"
                returnedMap["flash"] = flashDescription ?: "null"
                returnedMap["imageHeight"] = imageHeightDescription ?: "null"
                returnedMap["imageWidth"] = imageWidthDescription ?: "null"
                returnedMap.put("userComment" , userCommentDescription ?: "null")
            }

            // I shoot Canon, so that's what we're supporting :D
            //https://github.com/drewnoakes/metadata-extractor/blob/main/Source/com/drew/metadata/exif/makernotes/CanonMakernoteDescriptor.java

            val canonDirectory = metadata.getFirstDirectoryOfType(CanonMakernoteDirectory::class.java)
            if (canonDirectory != null) {
                val canonMakernoteDescriptor = CanonMakernoteDescriptor(canonDirectory)
                with(canonMakernoteDescriptor) {
                    returnedMap["(Canon) imageSize"] = imageSizeDescription ?: "null"
                    returnedMap["(Canon) flashBias"] = flashBiasDescription ?: "null"
                    returnedMap["(Canon) flashMode"] = flashModeDescription ?: "null"
                    returnedMap["(Canon) whiteBalance"] = whiteBalanceDescription ?: "null"
                    returnedMap["(Canon) exposureMode"] = exposureModeDescription ?: "null"


                    returnedMap["(Canon) lensType"] = lensTypeDescription ?: "null"

                    returnedMap["(Canon) focusMode1"] = focusMode1Description ?: "null"
                    returnedMap["(Canon) quality"] = qualityDescription ?: "null"
                }
            }

            // Add GPS if we got it. TODO would be cool if the picture viewer can open the map!
            //https://github.com/drewnoakes/metadata-extractor/blob/main/Source/com/drew/metadata/exif/GpsDescriptor.java


            return returnedMap
                .filterValues {
                    // Drew's lib puts nulls into the map and it's not caught above
                    // because JVM interop?
                    it != null
                }
                .filterValues { it.isNotEmpty() && it != "null" }
        }

        if (fileType is FileType.Movie) {

        }
        return emptyMap()

    }

    fun getDateForSortation(file : File) : Instant {
        //Fallback to modified time if no exif data.
        if (!file.isFile) {
            return Instant.fromEpochMilliseconds(file.lastModified())
        }

        val type = getFileTypeForFile(file)

        if (type is FileType.Movie) {
            return Instant.fromEpochMilliseconds(file.lastModified())
        }

        if (type is FileType.Picture) {
            val metaDataResult = runCatching {
                ImageMetadataReader.readMetadata(file)
            }
            if (metaDataResult.isFailure) {
                logger.e(TAG, "Could not read metadata for $file", metaDataResult.exceptionOrNull())
            }
            val metadata = metaDataResult.getOrNull()
            val directory : ExifSubIFDDirectory? = metadata?.getFirstDirectoryOfType(ExifSubIFDDirectory::class.java)

            return directory?.dateOriginal?.toInstant()?.toKotlinInstant()
                ?: directory?.dateModified?.toInstant()?.toKotlinInstant()
                ?: Instant.fromEpochMilliseconds(file.lastModified())
        }
        return Instant.fromEpochMilliseconds(file.lastModified())
    }

}