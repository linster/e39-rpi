package ca.stefanm.ibus.gui.chat.service

import ca.stefanm.ibus.configuration.ConfigurationStorage
import ca.stefanm.ibus.di.ApplicationScope
import ca.stefanm.ibus.gui.menu.Notification
import ca.stefanm.ibus.gui.menu.notifications.NotificationHub
import ca.stefanm.ibus.lib.logging.Logger
import de.connect2x.trixnity.client.CryptoDriverModule
import de.connect2x.trixnity.client.MatrixClient
import de.connect2x.trixnity.client.MediaStoreModule
import de.connect2x.trixnity.client.RepositoriesModule
import de.connect2x.trixnity.client.create
import de.connect2x.trixnity.client.createTrixnityDefaultModuleFactories
import de.connect2x.trixnity.client.media.okio.okio
import de.connect2x.trixnity.client.serverDiscovery
import de.connect2x.trixnity.client.store.repository.exposed.exposed
import de.connect2x.trixnity.clientserverapi.client.MatrixClientAuthProviderData
import de.connect2x.trixnity.clientserverapi.client.classicLoginWithPassword
import de.connect2x.trixnity.clientserverapi.model.authentication.IdentifierType
import de.connect2x.trixnity.crypto.driver.CryptoDriver
import de.connect2x.trixnity.crypto.driver.vodozemac.VodozemacCryptoDriver
import io.ktor.client.engine.HttpClientEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okio.Path.Companion.toOkioPath
import org.jetbrains.exposed.v1.r2dbc.R2dbcDatabase
import org.jetbrains.exposed.v1.r2dbc.transactions.TransactionManager
import org.jetbrains.exposed.v1.r2dbc.transactions.suspendTransaction
import org.koin.dsl.module
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject

sealed class MatrixLoginResult {
    data class Success(val accountId: MatrixAccountId) : MatrixLoginResult()
    data class Failure(val message: String, val cause: Throwable? = null) : MatrixLoginResult()
}

/**
 * Multi-account Matrix session manager (#187).
 *
 * Each configured account owns an isolated H2 R2DBC database and `OkioMediaStore`
 * under `<e39BaseFolder>/matrix/accounts/<accountId>/`, registered in `accounts.json`.
 * Logging into a new homeserver adds a concurrent session without disturbing existing ones.
 */
@ApplicationScope
class MatrixService internal constructor(
    private val logger: Logger,
    private val notificationHub: NotificationHub,
    private val baseFolder: File,
    private val httpClientEngine: HttpClientEngine? = null,
) {

    @Inject
    constructor(
        logger: Logger,
        notificationHub: NotificationHub,
    ) : this(
        logger = logger,
        notificationHub = notificationHub,
        baseFolder = File(ConfigurationStorage.e39BaseFolder, "matrix"),
        httpClientEngine = null,
    )

    companion object {
        const val TAG = "MatrixService"
        private const val INITIAL_DEVICE_DISPLAY_NAME = "e39-rpi"
    }

    private class AccountSession(
        val id: MatrixAccountId,
        val client: MatrixClient,
        val database: R2dbcDatabase,
        var stateWatcher: Job? = null,
        @Volatile var syncing: Boolean = false,
    )

    private val matrixCoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    private val manifestStore = MatrixAccountManifestStore(baseFolder)
    private val activeSessions = ConcurrentHashMap<MatrixAccountId, AccountSession>()

    private val _accounts = MutableStateFlow<List<MatrixAccountSummary>>(emptyList())
    val accounts: StateFlow<List<MatrixAccountSummary>> = _accounts.asStateFlow()

    private val _serviceRunning = MutableStateFlow(false)
    val serviceRunning: StateFlow<Boolean> = _serviceRunning.asStateFlow()

    init {
        if (manifestStore.migrateLegacyStoreIfNeeded()) {
            logger.i(TAG, "Migrated legacy single-account Matrix store into accounts/${MatrixAccountManifestStore.LEGACY_ACCOUNT_ID}/")
        }
        publishAccountsLocked()
    }

    private fun provideCryptoDriverModule(): CryptoDriverModule = CryptoDriverModule {
        module {
            single<CryptoDriver> { VodozemacCryptoDriver }
        }
    }

    private fun openAccountDatabase(accountId: MatrixAccountId): R2dbcDatabase {
        manifestStore.ensureAccountDirs(accountId)
        val dbPath = manifestStore.h2DatabaseBaseFile(accountId).absolutePath
        // Pure-JVM H2 R2DBC file store works identically on x86_64 and aarch64.
        return R2dbcDatabase.connect("r2dbc:h2:file:///$dbPath;DB_CLOSE_DELAY=-1")
    }

    private fun openMediaStoreModule(accountId: MatrixAccountId): MediaStoreModule {
        manifestStore.ensureAccountDirs(accountId)
        return MediaStoreModule.okio(basePath = manifestStore.mediaDir(accountId).toOkioPath())
    }

    /**
     * Explicitly shut down H2 so the database is evicted from H2's in-JVM engine registry
     * and its MVStore file descriptor is released before deleting or recreating `.mv.db`.
     */
    private suspend fun shutdownDatabase(db: R2dbcDatabase?) {
        if (db == null) return
        runCatching {
            suspendTransaction(db = db) {
                exec("SHUTDOWN")
            }
        }
        runCatching {
            TransactionManager.closeAndUnregister(db)
        }
    }

    private fun deleteAccountDatabaseFiles(accountId: MatrixAccountId) {
        val dir = manifestStore.accountDir(accountId)
        if (!dir.isDirectory) return
        dir.listFiles()
            ?.filter { it.name.startsWith("${MatrixAccountManifestStore.H2_DB_NAME}.") || it.name == "db.db" }
            ?.forEach { file ->
                if (!file.delete()) {
                    logger.w(TAG, "Could not delete Matrix DB file: ${file.absolutePath}")
                }
            }
    }

    private fun attachStateWatcher(session: AccountSession) {
        session.stateWatcher?.cancel()
        session.stateWatcher = matrixCoroutineScope.launch {
            combine(session.client.loginState, session.client.syncState) { login, sync ->
                login to sync
            }.collect {
                publishAccountsLocked()
            }
        }
    }

    private fun publishAccountsLocked() {
        val records = manifestStore.loadRecords()
        val summaries = records.map { rec ->
            val session = activeSessions[rec.accountId]
            val client = session?.client
            MatrixAccountSummary(
                id = rec.accountId,
                homeserverUrl = rec.homeserverUrl.ifBlank { client?.baseUrl?.toString().orEmpty() },
                userId = rec.userId.ifBlank { client?.userId?.full.orEmpty() },
                displayLabel = rec.displayLabel.ifBlank { rec.userId.ifBlank { rec.id } },
                loginState = client?.loginState?.value,
                syncState = client?.syncState?.value,
                running = session?.syncing == true && client?.loginState?.value == MatrixClient.LoginState.LOGGED_IN,
            )
        }
        _accounts.value = summaries
        _serviceRunning.value = summaries.any { it.running }
    }

    private suspend fun tearDownSessionLocked(accountId: MatrixAccountId, performServerLogout: Boolean) {
        val session = activeSessions.remove(accountId) ?: return
        session.syncing = false
        session.stateWatcher?.cancel()
        session.stateWatcher = null
        if (performServerLogout) {
            runCatching { session.client.logout() }
                .onFailure { logger.w(TAG, "[$accountId] logout error: ${it.message}") }
        }
        runCatching { session.client.stopSync() }
            .onFailure { logger.w(TAG, "[$accountId] stopSync error: ${it.message}") }
        runCatching { session.client.closeSuspending() }
            .onFailure { logger.w(TAG, "[$accountId] close error: ${it.message}") }
        shutdownDatabase(session.database)
    }

    private suspend fun restoreSingleAccountLocked(record: MatrixAccountRecord): MatrixClient.LoginState? {
        val accountId = record.accountId
        activeSessions[accountId]?.let { existing ->
            val state = existing.client.loginState.value
            if (state == MatrixClient.LoginState.LOGGED_IN) {
                existing.client.startSync()
                existing.syncing = true
            }
            return state
        }

        if (!manifestStore.hasStoredDatabase(accountId)) {
            logger.d(TAG, "[$accountId] No stored Matrix database found")
            return null
        }

        val db = openAccountDatabase(accountId)
        val restored = try {
            MatrixClient.create(
                repositoriesModule = RepositoriesModule.exposed(db),
                mediaStoreModule = openMediaStoreModule(accountId),
                cryptoDriverModule = provideCryptoDriverModule(),
                authProviderData = null,
                configuration = {
                    modulesFactories = createTrixnityDefaultModuleFactories() + { createDripfeedEventSerializerModule() }
                    if (httpClientEngine != null) {
                        this.httpClientEngine = httpClientEngine
                    }
                },
            ).fold(
                onSuccess = { it },
                onFailure = { error ->
                    if (error is CancellationException) throw error
                    logger.w(TAG, "[$accountId] No usable stored Matrix session: ${error.message}")
                    null
                },
            )
        } catch (e: CancellationException) {
            withContext(NonCancellable) {
                shutdownDatabase(db)
            }
            throw e
        }

        if (restored == null) {
            shutdownDatabase(db)
            return null
        }

        val state = withTimeoutOrNull(15_000L) { restored.loginState.filterNotNull().first() }
        val session = AccountSession(id = accountId, client = restored, database = db)
        activeSessions[accountId] = session
        if (state == MatrixClient.LoginState.LOGGED_IN) {
            restored.startSync()
            session.syncing = true
        }
        attachStateWatcher(session)

        // Backfill manifest metadata (especially after legacy store migration).
        val resolvedUserId = restored.userId.full
        val resolvedServer = restored.baseUrl.toString()
        if (record.userId != resolvedUserId || record.homeserverUrl != resolvedServer) {
            manifestStore.upsertRecord(
                record.copy(
                    userId = resolvedUserId,
                    homeserverUrl = resolvedServer,
                    displayLabel = resolvedUserId,
                )
            )
        }
        return state
    }

    /**
     * Restore every stored Matrix account and start syncing all logged-in accounts concurrently.
     * Returns the best [MatrixClient.LoginState] across accounts (`LOGGED_IN` if any succeeded),
     * or `null` if no stored session exists.
     */
    suspend fun ensureStarted(): MatrixClient.LoginState? = mutex.withLock {
        manifestStore.migrateLegacyStoreIfNeeded()
        val records = manifestStore.loadRecords()
        if (records.isEmpty()) {
            publishAccountsLocked()
            return@withLock null
        }

        val states = records.mapNotNull { record ->
            restoreSingleAccountLocked(record)
        }
        publishAccountsLocked()

        when {
            MatrixClient.LoginState.LOGGED_IN in states -> MatrixClient.LoginState.LOGGED_IN
            else -> states.firstOrNull()
        }
    }

    /** Start/restore all configured accounts concurrently. */
    suspend fun startAll(): List<MatrixAccountSummary> {
        ensureStarted()
        return _accounts.value
    }

    fun start() {
        matrixCoroutineScope.launch {
            ensureStarted()
        }
    }

    /** Start or resume syncing for a single account. */
    suspend fun start(accountId: MatrixAccountId): MatrixClient.LoginState? = mutex.withLock {
        val record = manifestStore.loadRecords().firstOrNull { it.id == accountId.value }
            ?: return@withLock null
        val state = restoreSingleAccountLocked(record)
        publishAccountsLocked()
        state
    }

    /** Stop syncing and close the client/DB for a single account (leaves all others running). */
    suspend fun stop(accountId: MatrixAccountId) = mutex.withLock {
        tearDownSessionLocked(accountId, performServerLogout = false)
        publishAccountsLocked()
        logger.d(TAG, "[$accountId] Matrix account stopped")
    }

    /** Stop every active Matrix account cleanly. */
    suspend fun stopAllSuspending() = mutex.withLock {
        val ids = activeSessions.keys.toList()
        for (id in ids) {
            tearDownSessionLocked(id, performServerLogout = false)
        }
        publishAccountsLocked()
        logger.d(TAG, "All Matrix accounts stopped")
    }

    suspend fun stopSuspending() = stopAllSuspending()

    fun stop() {
        matrixCoroutineScope.launch {
            stopAllSuspending()
        }
    }

    /**
     * Authenticate with [server], persist the session under its own isolated account folder,
     * and start syncing — **without** logging out or stopping any other active accounts (#187).
     *
     * Re-logging into the same `@user:server` replaces only that account's local DB cleanly.
     */
    suspend fun loginSuspending(
        server: String,
        username: String,
        password: String,
    ): MatrixLoginResult = mutex.withLock {
        val trimmedServer = server.trim()
        val trimmedUsername = username.trim()
        if (trimmedServer.isEmpty()) {
            return@withLock MatrixLoginResult.Failure("Server URL is blank")
        }
        if (trimmedUsername.isEmpty()) {
            return@withLock MatrixLoginResult.Failure("Username is blank")
        }
        if (password.isEmpty()) {
            return@withLock MatrixLoginResult.Failure("Password is blank")
        }

        // Resolve bare domains and .well-known/matrix/client delegation.
        val discoveredUrl = trimmedServer.serverDiscovery(
            httpClientEngine = httpClientEngine,
        ).getOrElse { error ->
            val msg = "Server discovery failed for '$trimmedServer': ${error.message ?: error::class.simpleName}"
            logger.e(TAG, msg, error)
            postLoginFailureNotification(trimmedServer, msg)
            return@withLock MatrixLoginResult.Failure(msg, error)
        }
        logger.d(TAG, "Login: resolved homeserver '$trimmedServer' -> '$discoveredUrl'")

        val authProviderData = MatrixClientAuthProviderData.classicLoginWithPassword(
            baseUrl = discoveredUrl,
            identifier = IdentifierType.User(trimmedUsername),
            password = password,
            initialDeviceDisplayName = INITIAL_DEVICE_DISPLAY_NAME,
            httpClientEngine = httpClientEngine,
        ).getOrElse { error ->
            val msg = error.message ?: error::class.simpleName ?: "Unknown login error"
            logger.e(TAG, "Matrix login failed ($trimmedServer): $msg", error)
            postLoginFailureNotification(trimmedServer, msg)
            return@withLock MatrixLoginResult.Failure(msg, error)
        }

        // Derive a stable per-account ID from username + discovered homeserver URL.
        val hostPart = MatrixAccountFormatting.hostFromUrl(discoveredUrl.toString())
        val syntheticUserKey = if (':' in trimmedUsername) {
            trimmedUsername
        } else {
            "@${trimmedUsername.removePrefix("@")}:$hostPart"
        }
        val baseId = MatrixAccountFormatting.accountIdFrom(
            userId = syntheticUserKey,
            homeserverUrl = discoveredUrl.toString(),
        )
        val accountId = resolveAccountIdLocked(baseId, trimmedUsername, discoveredUrl.toString())

        // If re-logging into this exact account, cleanly replace ONLY this account's session/DB.
        if (activeSessions.containsKey(accountId)) {
            tearDownSessionLocked(accountId, performServerLogout = true)
        }
        deleteAccountDatabaseFiles(accountId)

        val db = openAccountDatabase(accountId)
        val createdClient = try {
            MatrixClient.create(
                repositoriesModule = RepositoriesModule.exposed(db),
                mediaStoreModule = openMediaStoreModule(accountId),
                cryptoDriverModule = provideCryptoDriverModule(),
                authProviderData = authProviderData,
                configuration = {
                    modulesFactories = createTrixnityDefaultModuleFactories() + { createDripfeedEventSerializerModule() }
                    if (httpClientEngine != null) {
                        this.httpClientEngine = httpClientEngine
                    }
                },
            ).getOrElse { error ->
                if (error is CancellationException) throw error
                shutdownDatabase(db)
                val msg = error.message ?: error::class.simpleName ?: "Failed to initialize Matrix client"
                logger.e(TAG, "Failed to initialize Matrix client after login ($trimmedServer): $msg", error)
                postLoginFailureNotification(trimmedServer, msg)
                return@withLock MatrixLoginResult.Failure(msg, error)
            }
        } catch (e: CancellationException) {
            withContext(NonCancellable) {
                shutdownDatabase(db)
            }
            throw e
        }

        withTimeoutOrNull(15_000L) { createdClient.loginState.filterNotNull().first() }
        val session = AccountSession(id = accountId, client = createdClient, database = db, syncing = true)
        activeSessions[accountId] = session
        createdClient.startSync()
        attachStateWatcher(session)

        manifestStore.upsertRecord(
            MatrixAccountRecord(
                id = accountId.value,
                homeserverUrl = discoveredUrl.toString(),
                userId = createdClient.userId.full,
                displayLabel = createdClient.userId.full,
            )
        )
        publishAccountsLocked()
        logger.i(TAG, "[$accountId] Matrix login succeeded as ${createdClient.userId} (device ${createdClient.deviceId})")
        MatrixLoginResult.Success(accountId)
    }

    /**
     * Reuse an existing record's ID if it matches the same `(userId, homeserverUrl)`,
     * or disambiguate with host/port if two distinct servers share the same MXID (e.g. test localhost).
     */
    private fun resolveAccountIdLocked(
        candidate: MatrixAccountId,
        username: String,
        homeserverUrl: String,
    ): MatrixAccountId {
        val records = manifestStore.loadRecords()
        val bareUser = username.removePrefix("@").substringBefore(':')
        val exactMatch = records.firstOrNull { rec ->
            rec.homeserverUrl == homeserverUrl && (
                rec.id == candidate.value ||
                    rec.userId.removePrefix("@").substringBefore(':').equals(bareUser, ignoreCase = true)
                )
        }
        if (exactMatch != null) return exactMatch.accountId

        // If a migrated legacy account matches the same user on this server, reuse it.
        val sameUserOnSameServer = records.firstOrNull {
            it.id == candidate.value && (it.homeserverUrl.isBlank() || it.homeserverUrl == homeserverUrl)
        }
        if (sameUserOnSameServer != null) return sameUserOnSameServer.accountId

        if (records.none { it.id == candidate.value }) return candidate

        var suffix = "${candidate.value}_2"
        var index = 3
        while (records.any { it.id == suffix }) {
            suffix = "${candidate.value}_$index"
            index++
        }
        return MatrixAccountId(suffix)
    }

    fun login(
        server: String,
        username: String,
        password: String,
    ) {
        matrixCoroutineScope.launch {
            loginSuspending(server, username, password)
        }
    }

    private fun postLoginFailureNotification(serverLabel: String, detail: String) {
        val title = if (_accounts.value.size > 1) {
            "Matrix login failed ($serverLabel)"
        } else {
            "Matrix failed to log in"
        }
        notificationHub.postNotificationBackground(
            Notification(
                Notification.NotificationImage.ALERT_TRIANGLE,
                title,
                detail,
            )
        )
    }

    fun getServiceState(): Flow<Boolean> = serviceRunning

    fun getMatrixClient(accountId: MatrixAccountId): MatrixClient? = activeSessions[accountId]?.client

    /** Returns all currently `LOGGED_IN` clients keyed by [MatrixAccountId]. */
    fun getLoggedInClients(): Map<MatrixAccountId, MatrixClient> =
        activeSessions.entries
            .filter { it.value.client.loginState.value == MatrixClient.LoginState.LOGGED_IN }
            .associate { it.key to it.value.client }

    fun hasAnyLoggedInAccount(): Boolean =
        activeSessions.values.any { it.client.loginState.value == MatrixClient.LoginState.LOGGED_IN }

    fun primaryAccountId(): MatrixAccountId? =
        _accounts.value.firstOrNull { it.isLoggedIn }?.id
            ?: activeSessions.keys.firstOrNull()
            ?: _accounts.value.firstOrNull()?.id

    /** Backwards-compatible default client (first logged-in account, or first active session). */
    fun getMatrixClient(): MatrixClient? {
        val preferred = primaryAccountId()
        return preferred?.let { activeSessions[it]?.client } ?: activeSessions.values.firstOrNull()?.client
    }

    fun getAccountSummary(accountId: MatrixAccountId): MatrixAccountSummary? =
        _accounts.value.firstOrNull { it.id == accountId }

    fun accountDirectoryFor(accountId: MatrixAccountId): File = manifestStore.accountDir(accountId)

    /** Log out a single account, delete its local DB/media, and remove it from `accounts.json`. */
    suspend fun logout(accountId: MatrixAccountId) = mutex.withLock {
        tearDownSessionLocked(accountId, performServerLogout = true)
        manifestStore.accountDir(accountId).deleteRecursively()
        manifestStore.removeRecord(accountId)
        publishAccountsLocked()
        logger.i(TAG, "[$accountId] Logged out and removed Matrix account")
    }

    /** Remove a single account locally without failing if the homeserver is unreachable. */
    suspend fun removeAccount(accountId: MatrixAccountId) = logout(accountId)

    /** Backwards-compatible logout for the primary account (or all if called from legacy flows). */
    suspend fun logout() {
        val ids = mutex.withLock {
            (activeSessions.keys + manifestStore.loadRecords().map { it.accountId }).distinct()
        }
        for (id in ids) {
            logout(id)
        }
    }

    /** Clear cached room/sync data for a single account without touching other accounts. */
    suspend fun clearCache(accountId: MatrixAccountId) = mutex.withLock {
        val session = activeSessions[accountId]
        if (session != null) {
            session.client.clearCache()
        } else {
            deleteAccountDatabaseFiles(accountId)
        }
    }

    suspend fun clearCache() {
        val id = primaryAccountId() ?: return
        clearCache(id)
    }

    /** Clear cached media for a single account without touching other accounts. */
    suspend fun clearMediaCache(accountId: MatrixAccountId) = mutex.withLock {
        val session = activeSessions[accountId]
        if (session != null) {
            session.client.clearMediaCache()
        } else {
            manifestStore.mediaDir(accountId).deleteRecursively()
            manifestStore.mediaDir(accountId).mkdirs()
        }
    }

    suspend fun clearMediaCache() {
        val id = primaryAccountId() ?: return
        clearMediaCache(id)
    }
}
