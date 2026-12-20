package ca.stefanm.ibus.gui.chat.service

import ca.stefanm.ibus.gui.menu.notifications.NotificationHub
import ca.stefanm.ibus.lib.logging.SilentLogger
import com.sun.net.httpserver.HttpServer
import de.connect2x.trixnity.client.MatrixClient
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.net.InetSocketAddress
import java.nio.file.Files

class MatrixServiceTest {

    private class MockMatrixServer(
        private val validUsers: Map<String, Pair<String, String>> = mapOf(
            "alice" to ("secret" to "@alice:localhost"),
            "bob" to ("hunter2" to "@bob:localhost"),
        ),
    ) : AutoCloseable {
        private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val baseUrl: String get() = "http://127.0.0.1:${server.address.port}"

        private val tokens = mutableMapOf<String, Pair<String, String>>()
        private var loginCounter = 0

        init {
            server.createContext("/") { ex ->
                val path = ex.requestURI.path
                val reqBody = ex.requestBody.bufferedReader().readText()
                val authHeader = ex.requestHeaders.getFirst("Authorization")
                val bearerToken = authHeader?.removePrefix("Bearer ")?.trim()

                val (status, respBody) = when {
                    path == "/.well-known/matrix/client" ->
                        200 to """{"m.homeserver":{"base_url":"$baseUrl"}}"""

                    path == "/_matrix/client/versions" ->
                        200 to """{"versions":["v1.11"]}"""

                    path.endsWith("/login") -> {
                        val user = Regex(""""user"\s*:\s*"([^"]+)"""").find(reqBody)?.groupValues?.get(1)
                        val pass = Regex(""""password"\s*:\s*"([^"]+)"""").find(reqBody)?.groupValues?.get(1)
                        val match = validUsers[user]
                        if (match != null && match.first == pass) {
                            val seq = ++loginCounter
                            val token = "tok_${user}_$seq"
                            val deviceId = "DEV_${user!!.uppercase()}_$seq"
                            tokens[token] = match.second to deviceId
                            200 to """{"user_id":"${match.second}","access_token":"$token","device_id":"$deviceId"}"""
                        } else {
                            403 to """{"errcode":"M_FORBIDDEN","error":"Invalid username or password"}"""
                        }
                    }

                    path.endsWith("/account/whoami") -> {
                        val entry = bearerToken?.let { tokens[it] }
                        if (entry != null) {
                            200 to """{"user_id":"${entry.first}","device_id":"${entry.second}"}"""
                        } else {
                            401 to """{"errcode":"M_UNKNOWN_TOKEN","error":"Invalid token"}"""
                        }
                    }

                    path.endsWith("/keys/upload") ->
                        200 to """{"one_time_key_counts":{"signed_curve25519":50}}"""

                    path.endsWith("/keys/query") ->
                        200 to """{"device_keys":{}}"""

                    path.endsWith("/capabilities") ->
                        200 to """{"capabilities":{}}"""

                    path.endsWith("/filter") ->
                        200 to """{"filter_id":"f1"}"""

                    path.contains("/profile/") ->
                        200 to """{"displayname":"Test User"}"""

                    path.endsWith("/sync") ->
                        200 to """{"next_batch":"s1"}"""

                    path.endsWith("/logout") -> {
                        bearerToken?.let { tokens.remove(it) }
                        200 to """{}"""
                    }

                    else -> 200 to """{}"""
                }

                val bytes = respBody.toByteArray()
                ex.responseHeaders.add("Content-Type", "application/json")
                ex.sendResponseHeaders(status, bytes.size.toLong())
                ex.responseBody.use { it.write(bytes) }
            }
            server.start()
        }

        override fun close() {
            server.stop(0)
        }
    }

    @Test
    fun emptyStoreEnsureStartedReturnsNullCleanly(): Unit = runBlocking {
        val dir = Files.createTempDirectory("matrix-empty-test").toFile()
        val service = MatrixService(SilentLogger, NotificationHub(), baseFolder = dir)

        assertNull(service.ensureStarted())
        assertNull(service.getMatrixClient())
        assertTrue(service.accounts.value.isEmpty())
        assertFalse(service.serviceRunning.value)
    }

    @Test
    fun blankInputsFailValidationWithoutNetworkCall(): Unit = runBlocking {
        val dir = Files.createTempDirectory("matrix-blank-test").toFile()
        val service = MatrixService(SilentLogger, NotificationHub(), baseFolder = dir)

        assertTrue(service.loginSuspending("", "alice", "secret") is MatrixLoginResult.Failure)
        assertTrue(service.loginSuspending("https://matrix.org", "  ", "secret") is MatrixLoginResult.Failure)
        assertTrue(service.loginSuspending("https://matrix.org", "alice", "") is MatrixLoginResult.Failure)
        assertNull(service.getMatrixClient())
    }

    @Test
    fun loginWithValidCredentialsPersistsAndRestoresAcrossRestart(): Unit = runBlocking {
        val dir = Files.createTempDirectory("matrix-login-restore-test").toFile()
        MockMatrixServer().use { mock ->
            val service1 = MatrixService(SilentLogger, NotificationHub(), baseFolder = dir)
            try {
                val res = service1.loginSuspending(mock.baseUrl, "alice", "secret")
                assertTrue("Expected Success, got $res", res is MatrixLoginResult.Success)
                val acctId = (res as MatrixLoginResult.Success).accountId

                val client = service1.getMatrixClient(acctId)
                assertNotNull(client)
                assertEquals(MatrixClient.LoginState.LOGGED_IN, client!!.loginState.value)
                assertEquals("@alice:localhost", client.userId.full)
                assertTrue(service1.serviceRunning.value)
            } finally {
                service1.stopSuspending()
            }

            // Simulate app restart against the same persisted H2 database.
            val service2 = MatrixService(SilentLogger, NotificationHub(), baseFolder = dir)
            try {
                val restoredState = service2.ensureStarted()
                assertEquals(MatrixClient.LoginState.LOGGED_IN, restoredState)
                assertEquals("@alice:localhost", service2.getMatrixClient()?.userId?.full)
                assertTrue(service2.serviceRunning.value)
            } finally {
                service2.stopSuspending()
            }
        }
    }

    @Test
    fun loginWithInvalidPasswordReturnsFailureAndDoesNotLeaveClientRunning(): Unit = runBlocking {
        val dir = Files.createTempDirectory("matrix-bad-pw-test").toFile()
        MockMatrixServer().use { mock ->
            val service = MatrixService(SilentLogger, NotificationHub(), baseFolder = dir)
            try {
                val res = service.loginSuspending(mock.baseUrl, "alice", "wrong-password")
                assertTrue("Expected Failure, got $res", res is MatrixLoginResult.Failure)
                val failure = res as MatrixLoginResult.Failure
                assertTrue(
                    "Expected forbidden detail in '${failure.message}'",
                    failure.message.contains("Invalid", ignoreCase = true) || failure.message.contains("403"),
                )
                assertNull(service.getMatrixClient())
                assertFalse(service.serviceRunning.value)
            } finally {
                service.stopSuspending()
            }
        }
    }

    @Test
    fun simultaneousMultiServerLoginPersistsRestoresAndIsolatesAccounts(): Unit = runBlocking {
        val dir = Files.createTempDirectory("matrix-multi-server-test").toFile()
        val serverA = MockMatrixServer(mapOf("alice" to ("secret" to "@alice:matrix.example")))
        val serverB = MockMatrixServer(mapOf("stefan" to ("rss123" to "@stefan:dripfeed.local")))

        serverA.use { a ->
            serverB.use { b ->
                val service1 = MatrixService(SilentLogger, NotificationHub(), baseFolder = dir)
                val idA: MatrixAccountId
                val idB: MatrixAccountId
                try {
                    val resA = service1.loginSuspending(a.baseUrl, "alice", "secret")
                    assertTrue(resA is MatrixLoginResult.Success)
                    idA = (resA as MatrixLoginResult.Success).accountId

                    // Logging into server B MUST NOT log out or stop server A.
                    val resB = service1.loginSuspending(b.baseUrl, "stefan", "rss123")
                    assertTrue(resB is MatrixLoginResult.Success)
                    idB = (resB as MatrixLoginResult.Success).accountId

                    assertNotEquals(idA, idB)
                    assertEquals(2, service1.accounts.value.size)
                    assertEquals(2, service1.getLoggedInClients().size)
                    assertEquals("@alice:matrix.example", service1.getMatrixClient(idA)?.userId?.full)
                    assertEquals("@stefan:dripfeed.local", service1.getMatrixClient(idB)?.userId?.full)

                    // Per-account isolated DB & media directories exist under accounts/<id>/.
                    assertTrue(service1.accountDirectoryFor(idA).isDirectory)
                    assertTrue(service1.accountDirectoryFor(idB).isDirectory)
                    assertTrue(File(service1.accountDirectoryFor(idA), "media").isDirectory)
                    assertTrue(File(service1.accountDirectoryFor(idB), "media").isDirectory)
                    assertTrue(File(dir, "accounts.json").isFile)
                } finally {
                    service1.stopAllSuspending()
                }

                // Restart: BOTH accounts restore concurrently.
                val service2 = MatrixService(SilentLogger, NotificationHub(), baseFolder = dir)
                try {
                    assertEquals(MatrixClient.LoginState.LOGGED_IN, service2.ensureStarted())
                    assertEquals(2, service2.getLoggedInClients().size)
                    assertEquals("@alice:matrix.example", service2.getMatrixClient(idA)?.userId?.full)
                    assertEquals("@stefan:dripfeed.local", service2.getMatrixClient(idB)?.userId?.full)

                    // Logging out account A leaves account B active and untouched.
                    service2.logout(idA)
                    assertNull(service2.getMatrixClient(idA))
                    assertFalse(service2.accountDirectoryFor(idA).exists())
                    assertEquals(1, service2.accounts.value.size)
                    assertEquals("@stefan:dripfeed.local", service2.getMatrixClient(idB)?.userId?.full)
                    assertEquals(MatrixClient.LoginState.LOGGED_IN, service2.getMatrixClient(idB)?.loginState?.value)
                    assertTrue(service2.accountDirectoryFor(idB).isDirectory)
                    assertTrue(service2.serviceRunning.value)
                } finally {
                    service2.stopAllSuspending()
                }

                // Restart again: only account B restores.
                val service3 = MatrixService(SilentLogger, NotificationHub(), baseFolder = dir)
                try {
                    assertEquals(MatrixClient.LoginState.LOGGED_IN, service3.ensureStarted())
                    assertEquals(1, service3.accounts.value.size)
                    assertEquals("@stefan:dripfeed.local", service3.getMatrixClient(idB)?.userId?.full)
                } finally {
                    service3.stopAllSuspending()
                }
            }
        }
    }

    @Test
    fun legacySingleDatabaseMigratesToMultiAccountLayoutAndRestores(): Unit = runBlocking {
        val seedDir = Files.createTempDirectory("matrix-legacy-seed").toFile()
        val legacyDir = Files.createTempDirectory("matrix-legacy-root").toFile()
        MockMatrixServer(mapOf("alice" to ("secret" to "@alice:legacy.example"))).use { mock ->
            // Seed a valid H2 DB, then copy its files into legacy root layout (no accounts/, no accounts.json).
            val seeder = MatrixService(SilentLogger, NotificationHub(), baseFolder = seedDir)
            val seededId: MatrixAccountId
            try {
                val res = seeder.loginSuspending(mock.baseUrl, "alice", "secret")
                assertTrue(res is MatrixLoginResult.Success)
                seededId = (res as MatrixLoginResult.Success).accountId
            } finally {
                seeder.stopAllSuspending()
            }

            seeder.accountDirectoryFor(seededId).listFiles().orEmpty()
                .filter { it.isFile && it.name.startsWith("trixnity-h2.") }
                .forEach { file -> file.copyTo(File(legacyDir, file.name), overwrite = true) }

            assertFalse(File(legacyDir, "accounts.json").exists())
            assertFalse(File(legacyDir, "accounts").exists())

            val migrated = MatrixService(SilentLogger, NotificationHub(), baseFolder = legacyDir)
            try {
                assertTrue(File(legacyDir, "accounts.json").isFile)
                assertTrue(File(legacyDir, "accounts/default").isDirectory)

                val state = migrated.ensureStarted()
                assertEquals(MatrixClient.LoginState.LOGGED_IN, state)
                assertEquals("@alice:legacy.example", migrated.getMatrixClient()?.userId?.full)
                assertEquals(1, migrated.accounts.value.size)
                assertEquals("@alice:legacy.example", migrated.accounts.value.first().userId)
            } finally {
                migrated.stopAllSuspending()
            }
        }
    }

    @Test
    fun reloginAfterStopWithNewDeviceIdReplacesStoredDatabase(): Unit = runBlocking {
        val dir = Files.createTempDirectory("matrix-relogin-after-stop-test").toFile()
        MockMatrixServer().use { mock ->
            val service = MatrixService(SilentLogger, NotificationHub(), baseFolder = dir)
            try {
                val first = service.loginSuspending(mock.baseUrl, "alice", "secret")
                assertTrue(first is MatrixLoginResult.Success)
                val acctId = (first as MatrixLoginResult.Success).accountId
                val firstDeviceId = service.getMatrixClient(acctId)?.deviceId
                assertNotNull(firstDeviceId)

                service.stopSuspending()
                assertNull(service.getMatrixClient(acctId))

                val relogin = service.loginSuspending(mock.baseUrl, "alice", "secret")
                assertTrue(relogin is MatrixLoginResult.Success)
                val secondDeviceId = service.getMatrixClient(acctId)?.deviceId
                assertNotNull(secondDeviceId)
                assertTrue("Expected fresh deviceId, both were $firstDeviceId", secondDeviceId != firstDeviceId)
            } finally {
                service.stopSuspending()
            }
        }
    }

    @Test
    fun logoutThenReloginWithNewDeviceIdSucceeds(): Unit = runBlocking {
        val dir = Files.createTempDirectory("matrix-logout-relogin-test").toFile()
        MockMatrixServer().use { mock ->
            val service = MatrixService(SilentLogger, NotificationHub(), baseFolder = dir)
            try {
                val first = service.loginSuspending(mock.baseUrl, "alice", "secret")
                assertTrue(first is MatrixLoginResult.Success)
                val firstDeviceId = service.getMatrixClient()?.deviceId

                service.logout()
                assertNull(service.getMatrixClient())
                assertNull(service.ensureStarted())

                val relogin = service.loginSuspending(mock.baseUrl, "alice", "secret")
                assertTrue(relogin is MatrixLoginResult.Success)
                val secondDeviceId = service.getMatrixClient()?.deviceId
                assertNotNull(secondDeviceId)
                assertTrue("Expected fresh deviceId, both were $firstDeviceId", secondDeviceId != firstDeviceId)
            } finally {
                service.stopSuspending()
            }
        }
    }

    @Test
    fun reloginAfterCancelledEnsureStartedSucceedsWithNewDeviceId(): Unit = runBlocking {
        val dir = Files.createTempDirectory("matrix-cancelled-restore-test").toFile()
        MockMatrixServer().use { mock ->
            val seeder = MatrixService(SilentLogger, NotificationHub(), baseFolder = dir)
            try {
                assertTrue(seeder.loginSuspending(mock.baseUrl, "alice", "secret") is MatrixLoginResult.Success)
            } finally {
                seeder.stopSuspending()
            }

            val service = MatrixService(SilentLogger, NotificationHub(), baseFolder = dir)
            try {
                kotlinx.coroutines.withTimeoutOrNull(150L) {
                    service.ensureStarted()
                }
                val relogin = service.loginSuspending(mock.baseUrl, "alice", "secret")
                assertTrue(relogin is MatrixLoginResult.Success)
                assertEquals("@alice:localhost", service.getMatrixClient()?.userId?.full)
                assertEquals(MatrixClient.LoginState.LOGGED_IN, service.getMatrixClient()?.loginState?.value)
            } finally {
                service.stopSuspending()
            }
        }
    }
}
