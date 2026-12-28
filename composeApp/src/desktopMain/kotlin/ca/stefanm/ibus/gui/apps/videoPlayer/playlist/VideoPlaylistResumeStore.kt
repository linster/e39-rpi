package ca.stefanm.ibus.gui.apps.videoPlayer.playlist

import ca.stefanm.ibus.configuration.ConfigurationStorage
import ca.stefanm.ibus.di.ApplicationScope
import ca.stefanm.ibus.lib.logging.Logger
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.io.File
import java.nio.charset.StandardCharsets
import javax.inject.Inject

/** Saved playback resume state for a playlist or folder. */
data class PlaylistResumeState(
    val trackIndex: Int,
    val positionMs: Long,
    /** ComposeMediaPlayer slider position (`0f..1000f`) for direct resume seeking. */
    val sliderPos: Float = 0f,
    val updatedAtEpochMs: Long = 0L,
)

/**
 * JSON-backed store remembering the last track index and playback position per playlist/folder
 * under `<e39BaseFolder>/video/playlist-resume.json` (#8).
 */
@ApplicationScope
class VideoPlaylistResumeStore internal constructor(
    private val file: File,
    private val logger: Logger,
    private val maxEntries: Int = DEFAULT_MAX_ENTRIES,
) {
    @Inject constructor(logger: Logger) : this(
        file = File(ConfigurationStorage.e39BaseFolder, RELATIVE_FILE),
        logger = logger,
    )

    companion object {
        const val TAG = "VideoPlaylistResumeStore"
        const val RELATIVE_FILE = "video/playlist-resume.json"
        const val DEFAULT_MAX_ENTRIES = 64
        private val json = Json { ignoreUnknownKeys = true; prettyPrint = true }
    }

    private val lock = Any()
    private val entries: LinkedHashMap<String, PlaylistResumeState> = linkedMapOf()

    init {
        loadFromDisk()
    }

    fun load(sourceKey: String?): PlaylistResumeState? {
        if (sourceKey.isNullOrBlank()) return null
        synchronized(lock) {
            return entries[sourceKey]
        }
    }

    fun save(
        sourceKey: String?,
        trackIndex: Int,
        positionMs: Long,
        sliderPos: Float = 0f,
        nowEpochMs: Long = System.currentTimeMillis(),
    ) {
        if (sourceKey.isNullOrBlank() || trackIndex < 0) return
        synchronized(lock) {
            entries.remove(sourceKey)
            entries[sourceKey] = PlaylistResumeState(
                trackIndex = trackIndex,
                positionMs = positionMs.coerceAtLeast(0L),
                sliderPos = sliderPos.coerceIn(0f, 1000f),
                updatedAtEpochMs = nowEpochMs,
            )
            while (entries.size > maxEntries) {
                val oldestKey = entries.keys.firstOrNull() ?: break
                entries.remove(oldestKey)
            }
            persistToDiskLocked()
        }
    }

    fun clear(sourceKey: String?) {
        if (sourceKey.isNullOrBlank()) return
        synchronized(lock) {
            if (entries.remove(sourceKey) != null) {
                persistToDiskLocked()
            }
        }
    }

    /**
     * Applies any saved [PlaylistResumeState] for [playlist]'s `sourceKey` to return a playlist
     * with updated `startIndex` and initial slider position (`0f` if none).
     */
    fun applyResume(playlist: VideoPlaylist): Pair<VideoPlaylist, Float> {
        val saved = load(playlist.sourceKey) ?: return playlist to 0f
        if (saved.trackIndex !in playlist.items.indices) return playlist to 0f
        return playlist.copy(startIndex = saved.trackIndex) to saved.sliderPos
    }

    private fun loadFromDisk() {
        synchronized(lock) {
            entries.clear()
            if (!file.isFile) return
            runCatching {
                val root = json.parseToJsonElement(file.readText(StandardCharsets.UTF_8)) as? JsonObject
                    ?: return@runCatching
                for ((key, value) in root) {
                    val obj = value as? JsonObject ?: continue
                    val idx = obj["trackIndex"]?.jsonPrimitive?.intOrNull ?: continue
                    val posMs = obj["positionMs"]?.jsonPrimitive?.longOrNull ?: 0L
                    val sliderPos = obj["sliderPos"]?.jsonPrimitive?.floatOrNull ?: 0f
                    val updatedAt = obj["updatedAtEpochMs"]?.jsonPrimitive?.longOrNull ?: 0L
                    if (idx >= 0) {
                        entries[key] = PlaylistResumeState(
                            trackIndex = idx,
                            positionMs = posMs.coerceAtLeast(0L),
                            sliderPos = sliderPos.coerceIn(0f, 1000f),
                            updatedAtEpochMs = updatedAt,
                        )
                    }
                }
            }.onFailure { e ->
                logger.w(TAG, "Failed to read playlist resume store from ${file.absolutePath}: ${e.message}")
            }
        }
    }

    private fun persistToDiskLocked() {
        runCatching {
            file.parentFile?.mkdirs()
            val root = buildJsonObject {
                for ((key, state) in entries) {
                    put(
                        key,
                        buildJsonObject {
                            put("trackIndex", state.trackIndex)
                            put("positionMs", state.positionMs)
                            put("sliderPos", state.sliderPos)
                            put("updatedAtEpochMs", state.updatedAtEpochMs)
                        },
                    )
                }
            }
            file.writeText(json.encodeToString(JsonObject.serializer(), root), StandardCharsets.UTF_8)
        }.onFailure { e ->
            logger.w(TAG, "Failed to save playlist resume store to ${file.absolutePath}: ${e.message}")
        }
    }
}
