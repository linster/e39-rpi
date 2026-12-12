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
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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
import javax.inject.Inject

sealed class MatrixLoginResult {
    data object Success : MatrixLoginResult()
    data class Failure(val message: String, val cause: Throwable? = null) : MatrixLoginResult()
}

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
        private const val H2_DB_NAME = "trixnity-h2"
        private const val INITIAL_DEVICE_DISPLAY_NAME = "e39-rpi"
    }

    private val matrixCoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val clientMutex = Mutex()

    @Volatile
    private var matrixClient: MatrixClient? = null

    @Volatile
    private var currentDatabase: R2dbcDatabase? = null

    private val _serviceRunning = MutableStateFlow(false)
    val serviceRunning: StateFlow<Boolean> = _serviceRunning.asStateFlow()

    private fun ensureMatrixFolder(): File {
        if (!baseFolder.exists()) {
            baseFolder.mkdirs()
        }
        return baseFolder
    }

    private fun h2DatabaseBaseFile(): File = File(ensureMatrixFolder(), H2_DB_NAME)

    private fun hasStoredDatabase(): Boolean {
        val dir = baseFolder
        if (!dir.exists()) return false
        return dir.listFiles()?.any { it.name.startsWith("$H2_DB_NAME.") } == true
    }

    /**
     * Explicitly shut down H2 so the database is evicted from H2's in-JVM engine registry
     * and its MVStore file descriptor is released. Without this, `DB_CLOSE_DELAY=-1` keeps
     * the old database open in memory even after `deleteStoredDatabaseFiles()` unlinks the
     * `.mv.db` file on disk, causing subsequent logins to see stale `ACCOUNT` rows and fail
     * with a deviceId mismatch.
     */
    private suspend fun shutdownDatabase() {
        val db = currentDatabase
        currentDatabase = null
        if (db != null) {
            runCatching {
                suspendTransaction(db = db) {
                    exec("SHUTDOWN")
                }
            }
            runCatching {
                TransactionManager.closeAndUnregister(db)
            }
        }
    }

    private suspend fun deleteStoredDatabaseFiles() {
        shutdownDatabase()
        val dir = baseFolder
        if (!dir.exists()) return
        dir.listFiles()
            ?.filter { it.name.startsWith("$H2_DB_NAME.") }
            ?.forEach { file ->
                if (!file.delete()) {
                    logger.w(TAG, "Could not delete old Matrix DB file: ${file.absolutePath}")
                }
            }
    }

    private fun provideRepositoriesModule(): RepositoriesModule {
        val dbPath = h2DatabaseBaseFile().absolutePath
        // Pure-JVM H2 R2DBC file store works identically on x86_64 and aarch64.
        val database = R2dbcDatabase.connect("r2dbc:h2:file:///$dbPath;DB_CLOSE_DELAY=-1")
        currentDatabase = database
        return RepositoriesModule.exposed(database)
    }

    private fun provideMediaStoreModule(): MediaStoreModule {
        return MediaStoreModule.okio(basePath = ensureMatrixFolder().toOkioPath())
    }

    private fun provideCryptoDriverModule(): CryptoDriverModule = CryptoDriverModule {
        module {
            single<CryptoDriver> { VodozemacCryptoDriver }
        }
    }

    /**
     * Restore a previously stored Matrix session (if any) and start syncing.
     * Returns the resulting [MatrixClient.LoginState], or `null` if no stored session exists.
     */
    suspend fun ensureStarted(): MatrixClient.LoginState? = clientMutex.withLock {
        val existing = matrixClient
        if (existing != null) {
            logger.d(TAG, "Using active Matrix client (loginState=${existing.loginState.value})")
            if (existing.loginState.value == MatrixClient.LoginState.LOGGED_IN) {
                existing.startSync()
                _serviceRunning.value = true
            }
            return@withLock existing.loginState.value
        }

        if (!hasStoredDatabase()) {
            logger.d(TAG, "No stored Matrix session database found")
            _serviceRunning.value = false
            return@withLock null
        }

        val restored = try {
            MatrixClient.create(
                repositoriesModule = provideRepositoriesModule(),
                mediaStoreModule = provideMediaStoreModule(),
                cryptoDriverModule = provideCryptoDriverModule(),
                authProviderData = null,
                configuration = {
                    if (httpClientEngine != null) {
                        this.httpClientEngine = httpClientEngine
                    }
                },
            ).fold(
                onSuccess = { it },
                onFailure = { error ->
                    if (error is CancellationException) throw error
                    logger.w(TAG, "No usable stored Matrix session: ${error.message}")
                    null
                },
            )
        } catch (e: CancellationException) {
            withContext(NonCancellable) {
                shutdownDatabase()
            }
            throw e
        }

        matrixClient = restored
        if (restored != null) {
            val state = withTimeoutOrNull(15_000L) { restored.loginState.filterNotNull().first() }
            if (state == MatrixClient.LoginState.LOGGED_IN) {
                restored.startSync()
                _serviceRunning.value = true
            }
            state
        } else {
            shutdownDatabase()
            _serviceRunning.value = false
            null
        }
    }

    fun start() {
        matrixCoroutineScope.launch {
            ensureStarted()
        }
    }

    suspend fun stopSuspending() = clientMutex.withLock {
        val client = matrixClient
        if (client != null) {
            runCatching { client.stopSync() }
                .onFailure { logger.w(TAG, "Error stopping Matrix sync: ${it.message}") }
            runCatching { client.closeSuspending() }
                .onFailure { logger.w(TAG, "Error closing Matrix client: ${it.message}") }
        }
        matrixClient = null
        shutdownDatabase()
        _serviceRunning.value = false
        logger.d(TAG, "Matrix service stopped")
    }

    fun stop() {
        matrixCoroutineScope.launch {
            stopSuspending()
        }
    }

    /**
     * Authenticate with the given homeserver, create & persist the Matrix session, and start sync.
     * Suspends until login succeeds or fails so callers can update UI without racing.
     */
    suspend fun loginSuspending(
        server: String,
        username: String,
        password: String,
    ): MatrixLoginResult = clientMutex.withLock {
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

        // Tear down any existing session before authenticating fresh.
        matrixClient?.let { existing ->
            runCatching { existing.logout() }
            logger.d(TAG, "Login: previous Matrix client logged out")
            runCatching { existing.stopSync() }
            runCatching { existing.closeSuspending() }
            logger.d(TAG, "Login: previous Matrix client closed")
        }
        matrixClient = null
        _serviceRunning.value = false

        // Resolve bare domains and .well-known/matrix/client delegation.
        val discoveredUrl = trimmedServer.serverDiscovery(
            httpClientEngine = httpClientEngine,
        ).getOrElse { error ->
            val msg = "Server discovery failed for '$trimmedServer': ${error.message ?: error::class.simpleName}"
            logger.e(TAG, msg, error)
            postLoginFailureNotification(msg)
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
            logger.e(TAG, "Matrix login failed: $msg", error)
            postLoginFailureNotification(msg)
            return@withLock MatrixLoginResult.Failure(msg, error)
        }

        // Start from a clean local store so switching accounts or recovering from a broken DB succeeds.
        deleteStoredDatabaseFiles()

        val createdClient = try {
            MatrixClient.create(
                repositoriesModule = provideRepositoriesModule(),
                mediaStoreModule = provideMediaStoreModule(),
                cryptoDriverModule = provideCryptoDriverModule(),
                authProviderData = authProviderData,
                configuration = {
                    if (httpClientEngine != null) {
                        this.httpClientEngine = httpClientEngine
                    }
                },
            ).getOrElse { error ->
                if (error is CancellationException) throw error
                shutdownDatabase()
                val msg = error.message ?: error::class.simpleName ?: "Failed to initialize Matrix client"
                logger.e(TAG, "Failed to initialize Matrix client after login: $msg", error)
                postLoginFailureNotification(msg)
                return@withLock MatrixLoginResult.Failure(msg, error)
            }
        } catch (e: CancellationException) {
            withContext(NonCancellable) {
                shutdownDatabase()
            }
            throw e
        }

        matrixClient = createdClient
        // Wait for loginState StateFlow (initialized to null via stateIn) to emit its initial state
        // before returning, so ChatAppHomeScreen immediately sees LOGGED_IN without bouncing.
        withTimeoutOrNull(15_000L) { createdClient.loginState.filterNotNull().first() }
        createdClient.startSync()
        _serviceRunning.value = true
        logger.i(TAG, "Matrix login succeeded as ${createdClient.userId} (device ${createdClient.deviceId})")
        MatrixLoginResult.Success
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

    private fun postLoginFailureNotification(detail: String) {
        notificationHub.postNotificationBackground(
            Notification(
                Notification.NotificationImage.ALERT_TRIANGLE,
                "Matrix failed to log in",
                detail,
            )
        )
    }

    fun getServiceState(): Flow<Boolean> = serviceRunning

    fun getMatrixClient(): MatrixClient? = matrixClient

    // Exposed for the settings page
    suspend fun logout() = clientMutex.withLock {
        matrixClient?.let { client ->
            runCatching { client.logout() }
            runCatching { client.stopSync() }
            runCatching { client.closeSuspending() }
        }
        matrixClient = null
        _serviceRunning.value = false
        deleteStoredDatabaseFiles()
    }

    suspend fun clearCache() = clientMutex.withLock {
        val client = matrixClient
        if (client != null) {
            client.clearCache()
        } else {
            deleteStoredDatabaseFiles()
        }
    }

    suspend fun clearMediaCache() = clientMutex.withLock {
        matrixClient?.clearMediaCache()
    }
}
