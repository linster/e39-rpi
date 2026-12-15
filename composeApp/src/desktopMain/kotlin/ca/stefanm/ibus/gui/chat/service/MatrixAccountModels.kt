package ca.stefanm.ibus.gui.chat.service

import com.google.gson.GsonBuilder
import com.google.gson.reflect.TypeToken
import de.connect2x.trixnity.client.MatrixClient
import de.connect2x.trixnity.clientserverapi.client.SyncState
import de.connect2x.trixnity.core.model.RoomId
import java.io.File
import java.net.URI

/**
 * Stable identifier for a configured Matrix account (sanitized filesystem-safe slug,
 * used as the directory name under `<e39BaseFolder>/matrix/accounts/<accountId>/`).
 */
@JvmInline
value class MatrixAccountId(val value: String) {
    init {
        require(value.isNotBlank()) { "MatrixAccountId cannot be blank" }
    }

    override fun toString(): String = value
}

/** Account-scoped reference to a Matrix room across multiple logged-in homeservers (#187). */
data class AccountRoomRef(
    val accountId: MatrixAccountId,
    val roomId: RoomId,
)

/** On-disk manifest record stored in `<e39BaseFolder>/matrix/accounts.json`. */
data class MatrixAccountRecord(
    val id: String,
    val homeserverUrl: String,
    val userId: String,
    val displayLabel: String,
) {
    val accountId: MatrixAccountId get() = MatrixAccountId(id)
}

/** Live UI-facing summary for one configured Matrix account. */
data class MatrixAccountSummary(
    val id: MatrixAccountId,
    val homeserverUrl: String,
    val userId: String,
    val displayLabel: String,
    val loginState: MatrixClient.LoginState?,
    val syncState: SyncState?,
    val running: Boolean,
) {
    val isLoggedIn: Boolean get() = loginState == MatrixClient.LoginState.LOGGED_IN

    /** Compact server/domain label used to disambiguate rooms across multiple servers. */
    val serverBadge: String
        get() = MatrixAccountFormatting.serverBadge(
            userId = userId,
            homeserverUrl = homeserverUrl,
            fallback = displayLabel.ifBlank { id.value },
        )

    /** Primary identity label shown in account lists (prefers `@user:server`). */
    val identityLabel: String
        get() = userId.ifBlank { displayLabel.ifBlank { serverBadge } }
}

/** Pure formatting & ID derivation helpers for multi-account Matrix chat (#187). */
object MatrixAccountFormatting {

    private val NON_SLUG_CHARS = Regex("[^a-zA-Z0-9._-]+")

    /** Derive a deterministic, filesystem-safe [MatrixAccountId] from a Matrix userId or server. */
    fun accountIdFrom(userId: String, homeserverUrl: String = ""): MatrixAccountId {
        val raw = userId.trim().removePrefix("@").ifBlank {
            hostFromUrl(homeserverUrl).ifBlank { "account" }
        }
        val slug = raw.lowercase()
            .replace(':', '_')
            .replace(NON_SLUG_CHARS, "_")
            .trim('_')
            .ifBlank { "account" }
            .take(80)
        return MatrixAccountId(slug)
    }

    /** Extract a compact server badge (e.g. `matrix.org` or `dripfeed.local`). */
    fun serverBadge(userId: String, homeserverUrl: String, fallback: String = ""): String {
        val fromUser = userId.trim().substringAfter(':', missingDelimiterValue = "").trim()
        if (fromUser.isNotEmpty() && !fromUser.equals("localhost", ignoreCase = true)) {
            return fromUser
        }
        val fromUrl = hostFromUrl(homeserverUrl)
        if (fromUrl.isNotEmpty()) return fromUrl
        if (fromUser.isNotEmpty()) return fromUser
        return fallback.ifBlank { "matrix" }
    }

    fun hostFromUrl(url: String): String {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return ""
        return runCatching {
            val normalized = if ("://" in trimmed) trimmed else "https://$trimmed"
            val uri = URI(normalized)
            val host = uri.host ?: return@runCatching ""
            val port = uri.port
            if (port > 0 && port != 80 && port != 443) "$host:$port" else host
        }.getOrDefault("")
    }

    /** Format a room row label; appends `[serverBadge]` only when multiple accounts are active. */
    fun formatRoomRowLabel(
        roomName: String,
        serverBadge: String,
        multiAccount: Boolean,
    ): String = if (multiAccount && serverBadge.isNotBlank()) {
        "$roomName [$serverBadge]"
    } else {
        roomName
    }

    /** Format the ChatRoomScreen header, including `[serverBadge]` when multiple accounts exist. */
    fun formatRoomHeader(
        roomName: String,
        serverBadge: String?,
        multiAccount: Boolean,
    ): String = if (multiAccount && !serverBadge.isNullOrBlank()) {
        "Room: $roomName [$serverBadge]"
    } else {
        "Room: $roomName"
    }

    /** Format a compact status string for an account row in MatrixAccountsScreen. */
    fun formatAccountRow(summary: MatrixAccountSummary): String {
        val stateLabel = when {
            summary.isLoggedIn && summary.syncState == SyncState.RUNNING -> "Connected"
            summary.isLoggedIn && summary.running -> "Syncing"
            summary.isLoggedIn -> "Paused"
            summary.loginState == MatrixClient.LoginState.LOCKED -> "Locked"
            summary.loginState == MatrixClient.LoginState.LOGGED_OUT ||
                summary.loginState == MatrixClient.LoginState.LOGGED_OUT_SOFT -> "Logged out"
            else -> "Offline"
        }
        return "${summary.identityLabel} ($stateLabel)"
    }
}

/**
 * Manages `<baseFolder>/accounts.json`, per-account directories under
 * `<baseFolder>/accounts/<accountId>/`, and one-time migration of legacy single-account
 * stores (`<baseFolder>/trixnity-h2.*` or `<baseFolder>/db.db`) (#187).
 */
internal class MatrixAccountManifestStore(
    val baseFolder: File,
) {
    companion object {
        const val MANIFEST_FILE_NAME = "accounts.json"
        const val ACCOUNTS_DIR_NAME = "accounts"
        const val H2_DB_NAME = "trixnity-h2"
        const val MEDIA_DIR_NAME = "media"
        const val LEGACY_ACCOUNT_ID = "default"
    }

    private val gson = GsonBuilder().setPrettyPrinting().create()
    private val listType = object : TypeToken<List<MatrixAccountRecord>>() {}.type

    val manifestFile: File get() = File(baseFolder, MANIFEST_FILE_NAME)
    val accountsDir: File get() = File(baseFolder, ACCOUNTS_DIR_NAME)

    fun accountDir(accountId: MatrixAccountId): File = File(accountsDir, accountId.value)
    fun h2DatabaseBaseFile(accountId: MatrixAccountId): File = File(accountDir(accountId), H2_DB_NAME)
    fun mediaDir(accountId: MatrixAccountId): File = File(accountDir(accountId), MEDIA_DIR_NAME)

    fun hasStoredDatabase(accountId: MatrixAccountId): Boolean {
        val dir = accountDir(accountId)
        if (!dir.isDirectory) return false
        return dir.listFiles()?.any { it.name.startsWith("$H2_DB_NAME.") } == true
    }

    fun ensureAccountDirs(accountId: MatrixAccountId): File {
        val dir = accountDir(accountId)
        if (!dir.exists()) dir.mkdirs()
        val media = mediaDir(accountId)
        if (!media.exists()) media.mkdirs()
        return dir
    }

    /**
     * Migrates a pre-multi-account store (`<baseFolder>/trixnity-h2.*` or `<baseFolder>/db.db`)
     * into `<baseFolder>/accounts/default/` and registers it in `accounts.json`.
     * No-op once `accounts.json` or `accounts/` already exists.
     *
     * Returns `true` if a legacy store was migrated.
     */
    fun migrateLegacyStoreIfNeeded(): Boolean {
        if (manifestFile.exists() || accountsDir.exists()) return false
        if (!baseFolder.isDirectory) return false

        val legacyFiles = baseFolder.listFiles().orEmpty()
        val hasLegacyDb = legacyFiles.any {
            it.isFile && (it.name.startsWith("$H2_DB_NAME.") || it.name == "db.db")
        }
        if (!hasLegacyDb) return false

        val legacyId = MatrixAccountId(LEGACY_ACCOUNT_ID)
        val targetDir = ensureAccountDirs(legacyId)
        val targetMedia = mediaDir(legacyId)

        for (entry in legacyFiles) {
            if (entry.name == MANIFEST_FILE_NAME || entry.name == ACCOUNTS_DIR_NAME) continue
            val destination = if (entry.isFile && (entry.name.startsWith("$H2_DB_NAME.") || entry.name == "db.db")) {
                File(targetDir, entry.name)
            } else {
                File(targetMedia, entry.name)
            }
            if (!entry.renameTo(destination)) {
                // Fallback copy+delete across mount boundaries.
                if (entry.isDirectory) {
                    entry.copyRecursively(destination, overwrite = true)
                    entry.deleteRecursively()
                } else {
                    entry.copyTo(destination, overwrite = true)
                    entry.delete()
                }
            }
        }

        saveRecords(
            listOf(
                MatrixAccountRecord(
                    id = legacyId.value,
                    homeserverUrl = "",
                    userId = "",
                    displayLabel = "Default account",
                )
            )
        )
        return true
    }

    fun loadRecords(): List<MatrixAccountRecord> {
        if (!manifestFile.isFile) return emptyList()
        return runCatching {
            val text = manifestFile.readText()
            if (text.isBlank()) return emptyList()
            gson.fromJson<List<MatrixAccountRecord>>(text, listType).orEmpty()
                .filter { it.id.isNotBlank() }
        }.getOrDefault(emptyList())
    }

    fun saveRecords(records: List<MatrixAccountRecord>) {
        if (!baseFolder.exists()) baseFolder.mkdirs()
        val tmp = File(baseFolder, "$MANIFEST_FILE_NAME.tmp")
        tmp.writeText(gson.toJson(records))
        if (!tmp.renameTo(manifestFile)) {
            manifestFile.writeText(gson.toJson(records))
            tmp.delete()
        }
    }

    fun upsertRecord(record: MatrixAccountRecord): List<MatrixAccountRecord> {
        val current = loadRecords().toMutableList()
        val idx = current.indexOfFirst { it.id == record.id }
        if (idx >= 0) {
            current[idx] = record
        } else {
            current.add(record)
        }
        saveRecords(current)
        return current
    }

    fun removeRecord(accountId: MatrixAccountId): List<MatrixAccountRecord> {
        val updated = loadRecords().filterNot { it.id == accountId.value }
        saveRecords(updated)
        return updated
    }
}
