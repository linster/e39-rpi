package ca.stefanm.ibus.gui.apps.archiver.engine

import ca.stefanm.ibus.di.ApplicationScope
import ca.stefanm.ibus.lib.logging.Logger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import org.apache.commons.compress.archivers.ArchiveEntry
import org.apache.commons.compress.archivers.ArchiveInputStream
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry
import org.apache.commons.compress.archivers.zip.ZipArchiveInputStream
import org.apache.commons.compress.archivers.zip.ZipArchiveOutputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorOutputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorOutputStream
import org.apache.commons.compress.compressors.xz.XZCompressorInputStream
import org.apache.commons.compress.compressors.xz.XZCompressorOutputStream
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import javax.inject.Inject

/**
 * Pure-JVM archive engine backed by Apache Commons Compress + Tukaani XZ (#260).
 *
 * Supports creating ZIP, TAR.GZ, TAR.BZ2, TAR.XZ, and TAR archives from single files or
 * directory trees, and inspecting/extracting ZIP, TAR, TAR.GZ/TGZ, TAR.BZ2/TBZ2, TAR.XZ/TXZ,
 * and single-file `.gz`/`.bz2`/`.xz` streams with Zip Slip protection, atomic `.part` output,
 * live progress reporting, and clean coroutine cancellation.
 */
@ApplicationScope
class ArchiveService @Inject constructor(
    private val logger: Logger,
) {

    companion object {
        private const val TAG = "ArchiveService"
        private const val IO_BUFFER_BYTES = 64 * 1024
        private const val PROGRESS_MIN_INTERVAL_MS = 80L
        private const val SPACE_SAFETY_MARGIN_BYTES = 1L * 1024L * 1024L
    }

    private data class PlannedEntry(
        val file: File,
        val archivePath: String,
        val isDirectory: Boolean,
        val sizeBytes: Long,
    )

    /** Walks [source] (file or directory) to count files, folders, and total uncompressed bytes. */
    suspend fun scanSource(source: File): Result<SourceScanResult> = withContext(Dispatchers.IO) {
        runCatching {
            if (!source.exists() || !source.canRead()) {
                throw IOException("Source is not readable: ${source.path}")
            }
            if (source.isFile) {
                return@runCatching SourceScanResult(
                    source = source,
                    isDirectory = false,
                    fileCount = 1,
                    directoryCount = 0,
                    totalBytes = source.length().coerceAtLeast(0L),
                )
            }
            if (!source.isDirectory) {
                throw IOException("Unsupported source type: ${source.path}")
            }
            val planned = collectPlannedEntries(source, excludedCanonicalPaths = emptySet())
            var files = 0
            var dirs = 0
            var bytes = 0L
            for (item in planned) {
                currentCoroutineContext().ensureActive()
                if (item.isDirectory) {
                    dirs++
                } else {
                    files++
                    bytes += item.sizeBytes
                }
            }
            SourceScanResult(
                source = source,
                isDirectory = true,
                fileCount = files,
                directoryCount = dirs,
                totalBytes = bytes,
            )
        }
    }

    /** Synchronous preflight check prior to compression. */
    fun preflightCompress(
        source: File,
        destinationDir: File,
        baseName: String,
        format: ArchiveFormat,
        collisionPolicy: ArchiveCollisionPolicy,
        scannedSourceBytes: Long? = null,
    ): ArchivePreflightResult {
        if (!source.exists() || !source.canRead()) {
            return ArchivePreflightResult.Failed("Source is not readable: ${source.name}")
        }
        if (!destinationDir.isDirectory || !destinationDir.canWrite()) {
            return ArchivePreflightResult.Failed("Destination folder is not writable: ${destinationDir.name}")
        }
        val defaultTarget = ArchivePaths.defaultCompressOutputFile(destinationDir, baseName, format)
        val resolvedTarget = ArchivePaths.resolveCompressOutputFile(
            destinationDir = destinationDir,
            baseName = baseName,
            format = format,
            collisionPolicy = collisionPolicy,
        )
        val canonicalDest = destinationDir.canonicalFile
        if (resolvedTarget.canonicalFile.parentFile != canonicalDest) {
            return ArchivePreflightResult.Failed("Invalid output archive name")
        }
        val requiredBytes = ((scannedSourceBytes ?: if (source.isFile) source.length() else 0L) / 2L)
            .coerceAtLeast(0L) + SPACE_SAFETY_MARGIN_BYTES
        val usable = destinationDir.usableSpace
        if (usable > 0L && usable < requiredBytes && scannedSourceBytes != null && scannedSourceBytes > 0L) {
            // Only hard-fail if usable space is clearly below a conservative minimum (1 MiB) or
            // below uncompressed size for uncompressed TAR.
            val hardMin = if (format == ArchiveFormat.TAR) scannedSourceBytes + SPACE_SAFETY_MARGIN_BYTES else SPACE_SAFETY_MARGIN_BYTES
            if (usable < hardMin) {
                return ArchivePreflightResult.Failed(
                    "Low disk space (${ArchivePaths.formatBytes(usable)} free)"
                )
            }
        }
        return ArchivePreflightResult.Ready(
            outputTarget = resolvedTarget,
            defaultTargetAlreadyExists = defaultTarget.exists(),
        )
    }

    /** Compresses [source] (file or folder) into [destinationDir] using [format], writing atomically via `.part`. */
    fun compress(
        source: File,
        destinationDir: File,
        baseName: String,
        format: ArchiveFormat,
        collisionPolicy: ArchiveCollisionPolicy = ArchiveCollisionPolicy.FIND_UNIQUE,
    ): Flow<ArchiveOperationEvent> = flow {
        val startMs = System.currentTimeMillis()
        val preflight = preflightCompress(
            source = source,
            destinationDir = destinationDir,
            baseName = baseName,
            format = format,
            collisionPolicy = collisionPolicy,
        )
        if (preflight is ArchivePreflightResult.Failed) {
            emit(ArchiveOperationEvent.Failed(preflight.message))
            return@flow
        }
        val targetFile = (preflight as ArchivePreflightResult.Ready).outputTarget
        val partFile = ArchivePaths.tempPartFileFor(targetFile)
        val excluded = setOf(targetFile.canonicalPath, partFile.canonicalPath)

        var completedNormally = false
        try {
            val planned = collectPlannedEntries(source, excludedCanonicalPaths = excluded)
            val totalEntries = planned.size.coerceAtLeast(1)
            val totalBytes = planned.sumOf { if (it.isDirectory) 0L else it.sizeBytes }

            var completedEntries = 0
            var processedBytes = 0L
            var lastProgressEmitMs = 0L

            suspend fun reportProgress(currentName: String, force: Boolean = false) {
                val now = System.currentTimeMillis()
                if (force || now - lastProgressEmitMs >= PROGRESS_MIN_INTERVAL_MS) {
                    lastProgressEmitMs = now
                    emit(
                        ArchiveOperationEvent.Progress(
                            ArchiveProgress(
                                completedEntries = completedEntries,
                                totalEntries = totalEntries,
                                processedBytes = processedBytes,
                                totalBytes = totalBytes,
                                currentEntryName = currentName,
                            )
                        )
                    )
                }
            }

            reportProgress(source.name, force = true)

            if (format == ArchiveFormat.ZIP) {
                ZipArchiveOutputStream(BufferedOutputStream(FileOutputStream(partFile), IO_BUFFER_BYTES)).use { zipOut ->
                    for (item in planned) {
                        currentCoroutineContext().ensureActive()
                        val entryName = if (item.isDirectory && !item.archivePath.endsWith("/")) {
                            "${item.archivePath}/"
                        } else {
                            item.archivePath
                        }
                        val entry = ZipArchiveEntry(entryName).apply {
                            time = item.file.lastModified()
                            if (!item.isDirectory) {
                                size = item.sizeBytes
                            }
                        }
                        zipOut.putArchiveEntry(entry)
                        if (!item.isDirectory) {
                            FileInputStream(item.file).use { input ->
                                copyStreamCancellable(input, zipOut) { delta ->
                                    processedBytes += delta
                                    reportProgress(item.archivePath)
                                }
                            }
                        }
                        zipOut.closeArchiveEntry()
                        completedEntries++
                        reportProgress(item.archivePath)
                    }
                    zipOut.finish()
                }
            } else {
                BufferedOutputStream(FileOutputStream(partFile), IO_BUFFER_BYTES).use { rawOut ->
                    wrapCompressorOutput(rawOut, format).use { compOut ->
                        TarArchiveOutputStream(compOut).apply {
                            setLongFileMode(TarArchiveOutputStream.LONGFILE_POSIX)
                            setBigNumberMode(TarArchiveOutputStream.BIGNUMBER_POSIX)
                        }.use { tarOut ->
                            for (item in planned) {
                                currentCoroutineContext().ensureActive()
                                val entryName = if (item.isDirectory && !item.archivePath.endsWith("/")) {
                                    "${item.archivePath}/"
                                } else {
                                    item.archivePath
                                }
                                val entry = TarArchiveEntry(item.file, entryName)
                                if (!item.isDirectory) {
                                    entry.size = item.sizeBytes
                                }
                                tarOut.putArchiveEntry(entry)
                                if (!item.isDirectory) {
                                    FileInputStream(item.file).use { input ->
                                        copyStreamCancellable(input, tarOut) { delta ->
                                            processedBytes += delta
                                            reportProgress(item.archivePath)
                                        }
                                    }
                                }
                                tarOut.closeArchiveEntry()
                                completedEntries++
                                reportProgress(item.archivePath)
                            }
                            tarOut.finish()
                        }
                    }
                }
            }

            currentCoroutineContext().ensureActive()
            Files.move(
                partFile.toPath(),
                targetFile.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
            )
            completedNormally = true
            val elapsedMs = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
            emit(
                ArchiveOperationEvent.Completed(
                    outputTarget = targetFile,
                    entriesProcessed = completedEntries,
                    outputBytes = targetFile.length(),
                    elapsedMs = elapsedMs,
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            logger.w(TAG, "Compression of ${source.path} failed: ${e.message}")
            emit(ArchiveOperationEvent.Failed(e.message ?: "Compression failed", e))
        } finally {
            if (!completedNormally && partFile.exists()) {
                runCatching { partFile.delete() }
            }
        }
    }.flowOn(Dispatchers.IO)

    /** Inspects an archive's entries and metadata without extracting files to disk. */
    suspend fun inspect(
        archiveFile: File,
        displayName: String = archiveFile.name,
        mimeTypeHint: String? = null,
    ): Result<ArchiveInspection> = withContext(Dispatchers.IO) {
        runCatching {
            if (!archiveFile.isFile || !archiveFile.canRead()) {
                throw IOException("Archive is not readable: ${archiveFile.path}")
            }
            val kind = ArchivePaths.detectArchiveKindWithSniffing(archiveFile, displayName, mimeTypeHint)
                ?: throw IOException("Unsupported archive format: $displayName")

            val archiveSize = archiveFile.length().coerceAtLeast(0L)
            if (kind.isSingleFileStream) {
                val innerName = ArchivePaths.stripArchiveExtension(displayName).ifBlank { "extracted_file" }
                val entry = ArchiveEntryInfo(
                    path = innerName,
                    isDirectory = false,
                    sizeBytes = -1L,
                    compressedSizeBytes = archiveSize,
                    lastModifiedMs = archiveFile.lastModified(),
                )
                return@runCatching ArchiveInspection(
                    archiveFile = archiveFile,
                    kind = kind,
                    archiveSizeBytes = archiveSize,
                    entries = listOf(entry),
                    fileCount = 1,
                    directoryCount = 0,
                    totalUncompressedBytes = 0L,
                    topLevelRoots = setOf(innerName),
                    unsafeEntryPaths = emptyList(),
                )
            }

            val entries = mutableListOf<ArchiveEntryInfo>()
            val roots = linkedSetOf<String>()
            val unsafe = mutableListOf<String>()
            var fileCount = 0
            var dirCount = 0
            var totalBytes = 0L

            // Dummy root strictly for validating entry path safety during inspection
            val validationRoot = archiveFile.parentFile ?: File(System.getProperty("java.io.tmpdir"))

            openArchiveInput(archiveFile, kind).use { archiveIn ->
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val entry = archiveIn.nextEntry ?: break
                    val rawPath = entry.name.orEmpty()
                    val safe = ArchivePaths.resolveSafeExtractionTarget(validationRoot, rawPath)
                    if (safe == null) {
                        unsafe.add(rawPath)
                    } else {
                        ArchivePaths.topLevelRootOf(rawPath)?.let { roots.add(it) }
                    }
                    val entrySize = entry.size.coerceAtLeast(0L)
                    val compressedSize = (entry as? ZipArchiveEntry)?.compressedSize?.takeIf { it >= 0L }
                    entries.add(
                        ArchiveEntryInfo(
                            path = rawPath,
                            isDirectory = entry.isDirectory,
                            sizeBytes = entrySize,
                            compressedSizeBytes = compressedSize,
                            lastModifiedMs = entry.lastModifiedDate?.time,
                        )
                    )
                    if (entry.isDirectory) {
                        dirCount++
                    } else {
                        fileCount++
                        totalBytes += entrySize
                    }
                }
            }

            ArchiveInspection(
                archiveFile = archiveFile,
                kind = kind,
                archiveSizeBytes = archiveSize,
                entries = entries,
                fileCount = fileCount,
                directoryCount = dirCount,
                totalUncompressedBytes = totalBytes,
                topLevelRoots = roots,
                unsafeEntryPaths = unsafe,
            )
        }
    }

    /** Synchronous preflight check prior to extraction. */
    fun preflightExtract(
        archiveFile: File,
        destinationDir: File,
        extractIntoSubfolder: Boolean,
        displayName: String = archiveFile.name,
        mimeTypeHint: String? = null,
        collisionPolicy: ArchiveCollisionPolicy = ArchiveCollisionPolicy.FIND_UNIQUE,
        inspection: ArchiveInspection? = null,
    ): ArchivePreflightResult {
        if (!archiveFile.isFile || !archiveFile.canRead()) {
            return ArchivePreflightResult.Failed("Archive is not readable: $displayName")
        }
        val kind = inspection?.kind ?: ArchivePaths.detectArchiveKindWithSniffing(archiveFile, displayName, mimeTypeHint)
            ?: return ArchivePreflightResult.Failed("Unsupported archive format: $displayName")
        if (!destinationDir.isDirectory || !destinationDir.canWrite()) {
            return ArchivePreflightResult.Failed("Destination folder is not writable: ${destinationDir.name}")
        }
        if (inspection != null && inspection.unsafeEntryPaths.isNotEmpty()) {
            return ArchivePreflightResult.Failed(
                "Unsafe path in archive: ${inspection.unsafeEntryPaths.first()}"
            )
        }
        val expectedBytes = inspection?.totalUncompressedBytes ?: archiveFile.length()
        val usable = destinationDir.usableSpace
        if (usable > 0L && expectedBytes > 0L && usable < expectedBytes + SPACE_SAFETY_MARGIN_BYTES) {
            return ArchivePreflightResult.Failed(
                "Not enough free space (${ArchivePaths.formatBytes(usable)} free, need ${ArchivePaths.formatBytes(expectedBytes)})"
            )
        }
        val effectiveSubfolder = extractIntoSubfolder && !kind.isSingleFileStream
        val defaultTarget = if (effectiveSubfolder) {
            val cleanFolder = ArchivePaths.sanitizeBaseName(
                ArchivePaths.stripArchiveExtension(displayName),
                fallback = "extracted",
            )
            File(destinationDir, cleanFolder)
        } else {
            destinationDir
        }
        val resolvedTarget = ArchivePaths.resolveExtractTargetDir(
            destinationDir = destinationDir,
            archiveDisplayName = displayName,
            extractIntoSubfolder = effectiveSubfolder,
            collisionPolicy = collisionPolicy,
        )
        return ArchivePreflightResult.Ready(
            outputTarget = resolvedTarget,
            defaultTargetAlreadyExists = effectiveSubfolder && defaultTarget.exists(),
        )
    }

    /**
     * Extracts [archiveFile] into [destinationDir] (or a dedicated subfolder), enforcing Zip Slip
     * checks on every entry, honoring [collisionPolicy], and reporting live progress.
     */
    fun extract(
        archiveFile: File,
        destinationDir: File,
        extractIntoSubfolder: Boolean = true,
        displayName: String = archiveFile.name,
        mimeTypeHint: String? = null,
        collisionPolicy: ArchiveCollisionPolicy = ArchiveCollisionPolicy.FIND_UNIQUE,
        knownInspection: ArchiveInspection? = null,
    ): Flow<ArchiveOperationEvent> = flow {
        val startMs = System.currentTimeMillis()
        val inspection = knownInspection ?: inspect(archiveFile, displayName, mimeTypeHint).getOrElse { err ->
            emit(ArchiveOperationEvent.Failed(err.message ?: "Could not inspect archive", err))
            return@flow
        }
        val preflight = preflightExtract(
            archiveFile = archiveFile,
            destinationDir = destinationDir,
            extractIntoSubfolder = extractIntoSubfolder,
            displayName = displayName,
            mimeTypeHint = mimeTypeHint,
            collisionPolicy = collisionPolicy,
            inspection = inspection,
        )
        if (preflight is ArchivePreflightResult.Failed) {
            emit(ArchiveOperationEvent.Failed(preflight.message))
            return@flow
        }
        val targetRoot = (preflight as ArchivePreflightResult.Ready).outputTarget

        try {
            if (!targetRoot.exists() && !targetRoot.mkdirs()) {
                throw IOException("Could not create destination folder: ${targetRoot.path}")
            }

            if (inspection.kind.isSingleFileStream) {
                val innerName = ArchivePaths.sanitizeBaseName(
                    ArchivePaths.stripArchiveExtension(displayName),
                    fallback = "extracted_file",
                ).let {
                    // Preserve extension on inner name (e.g. "notes.txt.gz" -> "notes.txt")
                    val rawInner = ArchivePaths.stripArchiveExtension(displayName)
                    ca.stefanm.ibus.configuration.ConfigurationStorage.toLegalFileName(rawInner, fallback = it)
                }
                val initialTarget = ArchivePaths.resolveSafeExtractionTarget(targetRoot, innerName)
                    ?: throw IOException("Refusing unsafe output filename: $innerName")
                val finalTarget = when {
                    !initialTarget.exists() -> initialTarget
                    collisionPolicy == ArchiveCollisionPolicy.OVERWRITE -> initialTarget
                    collisionPolicy == ArchiveCollisionPolicy.SKIP -> {
                        val elapsed = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
                        emit(
                            ArchiveOperationEvent.Completed(
                                outputTarget = initialTarget,
                                entriesProcessed = 0,
                                outputBytes = 0L,
                                elapsedMs = elapsed,
                            )
                        )
                        return@flow
                    }
                    else -> ArchivePaths.resolveUniqueFile(initialTarget)
                }

                var writtenBytes = 0L
                var lastEmit = 0L
                emit(
                    ArchiveOperationEvent.Progress(
                        ArchiveProgress(0, 1, 0L, archiveFile.length(), finalTarget.name)
                    )
                )
                val partFile = ArchivePaths.tempPartFileFor(finalTarget)
                var finished = false
                try {
                    openSingleStreamInput(archiveFile, inspection.kind).use { decompressedIn ->
                        BufferedOutputStream(FileOutputStream(partFile), IO_BUFFER_BYTES).use { out ->
                            copyStreamCancellable(decompressedIn, out) { delta ->
                                writtenBytes += delta
                                val now = System.currentTimeMillis()
                                if (now - lastEmit >= PROGRESS_MIN_INTERVAL_MS) {
                                    lastEmit = now
                                    emit(
                                        ArchiveOperationEvent.Progress(
                                            ArchiveProgress(0, 1, writtenBytes, 0L, finalTarget.name)
                                        )
                                    )
                                }
                            }
                        }
                    }
                    currentCoroutineContext().ensureActive()
                    Files.move(partFile.toPath(), finalTarget.toPath(), StandardCopyOption.REPLACE_EXISTING)
                    finished = true
                } finally {
                    if (!finished && partFile.exists()) {
                        runCatching { partFile.delete() }
                    }
                }
                val elapsed = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
                emit(
                    ArchiveOperationEvent.Completed(
                        outputTarget = finalTarget,
                        entriesProcessed = 1,
                        outputBytes = writtenBytes,
                        elapsedMs = elapsed,
                    )
                )
                return@flow
            }

            val totalEntries = inspection.totalEntryCount.coerceAtLeast(1)
            val totalBytes = inspection.totalUncompressedBytes
            var completedEntries = 0
            var extractedBytes = 0L
            var lastProgressEmitMs = 0L

            suspend fun reportProgress(currentName: String, force: Boolean = false) {
                val now = System.currentTimeMillis()
                if (force || now - lastProgressEmitMs >= PROGRESS_MIN_INTERVAL_MS) {
                    lastProgressEmitMs = now
                    emit(
                        ArchiveOperationEvent.Progress(
                            ArchiveProgress(
                                completedEntries = completedEntries,
                                totalEntries = totalEntries,
                                processedBytes = extractedBytes,
                                totalBytes = totalBytes,
                                currentEntryName = currentName,
                            )
                        )
                    )
                }
            }

            reportProgress(displayName, force = true)

            openArchiveInput(archiveFile, inspection.kind).use { archiveIn ->
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val entry = archiveIn.nextEntry ?: break
                    val rawPath = entry.name.orEmpty()
                    val safeTarget = ArchivePaths.resolveSafeExtractionTarget(targetRoot, rawPath)
                        ?: throw IOException("Refusing unsafe archive entry path: $rawPath")

                    if (entry.isDirectory) {
                        if (!safeTarget.exists() && !safeTarget.mkdirs()) {
                            throw IOException("Could not create directory: ${safeTarget.path}")
                        }
                        completedEntries++
                        reportProgress(rawPath)
                        continue
                    }

                    val parentDir = safeTarget.parentFile
                    if (parentDir != null && !parentDir.exists() && !parentDir.mkdirs()) {
                        throw IOException("Could not create parent directory: ${parentDir.path}")
                    }

                    val actualTarget = when {
                        !safeTarget.exists() -> safeTarget
                        collisionPolicy == ArchiveCollisionPolicy.OVERWRITE -> safeTarget
                        collisionPolicy == ArchiveCollisionPolicy.SKIP -> {
                            completedEntries++
                            reportProgress(rawPath)
                            continue
                        }
                        else -> ArchivePaths.resolveUniqueFile(safeTarget)
                    }

                    BufferedOutputStream(FileOutputStream(actualTarget), IO_BUFFER_BYTES).use { out ->
                        copyStreamCancellable(archiveIn, out) { delta ->
                            extractedBytes += delta
                            reportProgress(rawPath)
                        }
                    }
                    entry.lastModifiedDate?.time?.takeIf { it > 0L }?.let { modTime ->
                        runCatching { actualTarget.setLastModified(modTime) }
                    }
                    completedEntries++
                    reportProgress(rawPath)
                }
            }

            val elapsedMs = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
            emit(
                ArchiveOperationEvent.Completed(
                    outputTarget = targetRoot,
                    entriesProcessed = completedEntries,
                    outputBytes = extractedBytes,
                    elapsedMs = elapsedMs,
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            logger.w(TAG, "Extraction of ${archiveFile.path} failed: ${e.message}")
            emit(ArchiveOperationEvent.Failed(e.message ?: "Extraction failed", e))
        }
    }.flowOn(Dispatchers.IO)

    private suspend fun collectPlannedEntries(
        source: File,
        excludedCanonicalPaths: Set<String>,
    ): List<PlannedEntry> {
        if (source.isFile) {
            return listOf(
                PlannedEntry(
                    file = source,
                    archivePath = source.name,
                    isDirectory = false,
                    sizeBytes = source.length().coerceAtLeast(0L),
                )
            )
        }
        val result = mutableListOf<PlannedEntry>()
        val rootPrefix = source.name.ifBlank { "archive" }

        suspend fun walk(dir: File, relativePrefix: String) {
            currentCoroutineContext().ensureActive()
            val children = dir.listFiles()
                ?.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
                .orEmpty()

            if (children.isEmpty()) {
                result.add(
                    PlannedEntry(
                        file = dir,
                        archivePath = "$relativePrefix/",
                        isDirectory = true,
                        sizeBytes = 0L,
                    )
                )
                return
            }

            var addedAnyChild = false
            for (child in children) {
                currentCoroutineContext().ensureActive()
                if (Files.isSymbolicLink(child.toPath())) {
                    // Avoid symlink loops / escaping the directory tree
                    continue
                }
                val canonical = runCatching { child.canonicalPath }.getOrNull()
                if (canonical != null && canonical in excludedCanonicalPaths) {
                    continue
                }
                val childRel = "$relativePrefix/${child.name}"
                if (child.isDirectory) {
                    addedAnyChild = true
                    walk(child, childRel)
                } else if (child.isFile && child.canRead()) {
                    addedAnyChild = true
                    result.add(
                        PlannedEntry(
                            file = child,
                            archivePath = childRel,
                            isDirectory = false,
                            sizeBytes = child.length().coerceAtLeast(0L),
                        )
                    )
                }
            }
            if (!addedAnyChild) {
                result.add(
                    PlannedEntry(
                        file = dir,
                        archivePath = "$relativePrefix/",
                        isDirectory = true,
                        sizeBytes = 0L,
                    )
                )
            }
        }

        walk(source, rootPrefix)
        return result
    }

    private fun wrapCompressorOutput(rawOut: OutputStream, format: ArchiveFormat): OutputStream =
        when (format) {
            ArchiveFormat.TAR -> rawOut
            ArchiveFormat.TAR_GZ -> GzipCompressorOutputStream(rawOut)
            ArchiveFormat.TAR_BZ2 -> BZip2CompressorOutputStream(rawOut)
            ArchiveFormat.TAR_XZ -> XZCompressorOutputStream(rawOut)
            ArchiveFormat.ZIP -> rawOut
        }

    private fun openArchiveInput(file: File, kind: DetectedArchiveKind): ArchiveInputStream<out ArchiveEntry> {
        val buffered = BufferedInputStream(FileInputStream(file), IO_BUFFER_BYTES)
        return try {
            when (kind) {
                DetectedArchiveKind.ZIP -> ZipArchiveInputStream(buffered)
                DetectedArchiveKind.TAR -> TarArchiveInputStream(buffered)
                DetectedArchiveKind.TAR_GZ -> TarArchiveInputStream(GzipCompressorInputStream(buffered))
                DetectedArchiveKind.TAR_BZ2 -> TarArchiveInputStream(BZip2CompressorInputStream(buffered))
                DetectedArchiveKind.TAR_XZ -> TarArchiveInputStream(XZCompressorInputStream(buffered))
                DetectedArchiveKind.GZIP_SINGLE,
                DetectedArchiveKind.BZIP2_SINGLE,
                DetectedArchiveKind.XZ_SINGLE -> error("Single-file stream $kind should use openSingleStreamInput")
            }
        } catch (t: Throwable) {
            runCatching { buffered.close() }
            throw t
        }
    }

    private fun openSingleStreamInput(file: File, kind: DetectedArchiveKind): InputStream {
        val buffered = BufferedInputStream(FileInputStream(file), IO_BUFFER_BYTES)
        return try {
            when (kind) {
                DetectedArchiveKind.GZIP_SINGLE -> GzipCompressorInputStream(buffered)
                DetectedArchiveKind.BZIP2_SINGLE -> BZip2CompressorInputStream(buffered)
                DetectedArchiveKind.XZ_SINGLE -> XZCompressorInputStream(buffered)
                else -> error("Multi-entry archive $kind should use openArchiveInput")
            }
        } catch (t: Throwable) {
            runCatching { buffered.close() }
            throw t
        }
    }

    private suspend inline fun copyStreamCancellable(
        input: InputStream,
        output: OutputStream,
        crossinline onBytesCopied: suspend (Long) -> Unit,
    ) {
        val buffer = ByteArray(IO_BUFFER_BYTES)
        while (true) {
            currentCoroutineContext().ensureActive()
            val read = input.read(buffer)
            if (read <= 0) break
            output.write(buffer, 0, read)
            onBytesCopied(read.toLong())
        }
    }
}
