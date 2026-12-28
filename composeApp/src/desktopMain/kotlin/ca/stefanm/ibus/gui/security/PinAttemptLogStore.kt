package ca.stefanm.ibus.gui.security

import ca.stefanm.ibus.configuration.ConfigurationStorage
import ca.stefanm.ibus.di.ApplicationScope
import ca.stefanm.ibus.lib.logging.Logger
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import org.apache.commons.io.FileUtils
import java.io.File
import javax.inject.Inject

/**
 * Persisted record of an invalid PIN entry attempt (#70).
 * Intentionally stores only the timestamp and screen/source — never the guessed PIN.
 */
data class InvalidPinAttempt(
    val timestampEpochMs: Long,
    val source: String,
)

/**
 * JSON-backed store for invalid PIN entry attempts under `<e39BaseFolder>/security/pin-attempts.json`.
 * Entries are kept newest-first and capped at [MAX_STORED_ATTEMPTS].
 */
@ApplicationScope
class PinAttemptLogStore internal constructor(
    private val file: File,
    private val logger: Logger,
) {
    @Inject
    constructor(logger: Logger) : this(
        file = File(ConfigurationStorage.e39BaseFolder, "security/pin-attempts.json"),
        logger = logger,
    )

    companion object {
        private const val TAG = "PinAttemptLogStore"
        internal const val MAX_STORED_ATTEMPTS = 200

        private val json = Json {
            ignoreUnknownKeys = true
            prettyPrint = true
        }
    }

    private val lock = Any()
    private val _attempts = MutableStateFlow(loadFromDisk())
    val attempts: StateFlow<List<InvalidPinAttempt>> = _attempts.asStateFlow()

    fun recordAttempt(
        source: String,
        timestampEpochMs: Long = System.currentTimeMillis(),
    ) {
        synchronized(lock) {
            val updated = (listOf(InvalidPinAttempt(timestampEpochMs, source)) + _attempts.value)
                .take(MAX_STORED_ATTEMPTS)
            _attempts.value = updated
            saveToDisk(updated)
        }
    }

    fun clear() {
        synchronized(lock) {
            _attempts.value = emptyList()
            saveToDisk(emptyList())
        }
    }

    private fun loadFromDisk(): List<InvalidPinAttempt> {
        if (!file.isFile) return emptyList()
        return runCatching {
            val root = json.parseToJsonElement(file.readText(Charsets.UTF_8)) as? JsonArray
                ?: return@runCatching emptyList()
            root.mapNotNull { elem ->
                val obj = elem as? JsonObject ?: return@mapNotNull null
                val ts = obj["timestampEpochMs"]?.jsonPrimitive?.longOrNull ?: return@mapNotNull null
                val src = obj["source"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                    ?: return@mapNotNull null
                InvalidPinAttempt(timestampEpochMs = ts, source = src)
            }
                .sortedByDescending { it.timestampEpochMs }
                .take(MAX_STORED_ATTEMPTS)
        }.getOrElse { err ->
            logger.w(TAG, "Could not read PIN attempt log from ${file.path}: ${err.message}")
            emptyList()
        }
    }

    private fun saveToDisk(entries: List<InvalidPinAttempt>) {
        runCatching {
            file.parentFile?.let { FileUtils.forceMkdir(it) }
            val payload = buildJsonArray {
                entries.forEach { entry ->
                    add(
                        buildJsonObject {
                            put("timestampEpochMs", entry.timestampEpochMs)
                            put("source", entry.source)
                        }
                    )
                }
            }
            val tmp = File(file.parentFile, "${file.name}.tmp")
            tmp.writeText(json.encodeToString(JsonElement.serializer(), payload), Charsets.UTF_8)
            if (!tmp.renameTo(file)) {
                FileUtils.copyFile(tmp, file)
                FileUtils.deleteQuietly(tmp)
            }
        }.onFailure { err ->
            logger.w(TAG, "Could not write PIN attempt log to ${file.path}: ${err.message}")
        }
    }
}
