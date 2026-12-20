package ca.stefanm.ibus.gui.apps.newsreader

import ca.stefanm.ibus.gui.chat.service.MatrixLoginResult
import ca.stefanm.ibus.gui.chat.service.MatrixService
import ca.stefanm.ibus.gui.menu.notifications.NotificationHub
import ca.stefanm.ibus.lib.logging.SilentLogger
import com.sun.net.httpserver.HttpServer
import de.connect2x.trixnity.core.model.EventId
import de.connect2x.trixnity.core.model.RoomId
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.net.InetSocketAddress
import java.nio.file.Files
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean

class MatrixNewsreaderRepositoryTest {

    private class MockDripfeedMatrixServer(
        private val pdfBytes: ByteArray = "%PDF-1.4\n%Mock Compact A5 PDF\n%%EOF".toByteArray(),
    ) : AutoCloseable {
        private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val baseUrl: String get() = "http://127.0.0.1:${server.address.port}"

        val receivedSends = CopyOnWriteArrayList<Pair<String, String>>()
        val allPaths = CopyOnWriteArrayList<String>()
        private val servedInitialSync = AtomicBoolean(false)

        val e39CardBytes = "rc-e39-payload".toByteArray()
        val cpCardBytes = "rc-cardputer-payload".toByteArray()

        init {
            val e39B64 = Base64.getEncoder().encodeToString(e39CardBytes)
            val cpB64 = Base64.getEncoder().encodeToString(cpCardBytes)

            val initialSyncJson = """
                {
                  "next_batch": "s_news_1",
                  "rooms": {
                    "join": {
                      "!news_tech:localhost": {
                        "state": {
                          "events": [
                            {
                              "type": "m.room.create",
                              "event_id": "${'$'}st_create",
                              "sender": "@newsbot:localhost",
                              "origin_server_ts": 1797682999000,
                              "state_key": "",
                              "content": { "creator": "@newsbot:localhost", "room_version": "10" }
                            },
                            {
                              "type": "m.room.member",
                              "event_id": "${'$'}st_member",
                              "sender": "@stefan:localhost",
                              "origin_server_ts": 1797682999500,
                              "state_key": "@stefan:localhost",
                              "content": { "membership": "join", "displayname": "Stefan" }
                            },
                            {
                              "type": "m.room.name",
                              "event_id": "${'$'}st_name",
                              "sender": "@newsbot:localhost",
                              "origin_server_ts": 1797683000000,
                              "state_key": "",
                              "content": { "name": "Tech News" }
                            }
                          ]
                        },
                        "timeline": {
                          "prev_batch": "pb_1",
                          "events": [
                            {
                              "type": "m.room.message",
                              "event_id": "${'$'}ev_art_1",
                              "sender": "@newsbot:localhost",
                              "origin_server_ts": 1797683400000,
                              "content": {
                                "msgtype": "m.notice",
                                "body": "[LWN] Matrix RemoteCompose Cards\nSynced directly via Trixnity.\nhttps://lwn.net/Articles/1",
                                "dev.esquilax.dripfeed.article": {
                                  "article_id": 101,
                                  "feed_id": "lwn",
                                  "source": "LWN",
                                  "canonical_url": "https://lwn.net/Articles/1",
                                  "published_at_ms": 1797683400000,
                                  "has_hn_comments": true,
                                  "pdf_mode": "PRE_UPLOAD",
                                  "pdf_mxc_uri": "mxc://localhost/pdf101"
                                },
                                "dev.esquilax.dripfeed.remote_card": {
                                  "schema_version": 2,
                                  "mime": "application/vnd.androidx.remotecompose+bin",
                                  "default_profile": "E39_400X234",
                                  "actions": ["matrix:react", "dripfeed:view_more", "dripfeed:open"],
                                  "profile": "E39_400X234",
                                  "width_px": 400,
                                  "height_px": 234,
                                  "size_bytes": ${e39CardBytes.size},
                                  "payload_b64": "$e39B64",
                                  "profiles": {
                                    "E39_400X234": {
                                      "width_px": 400,
                                      "height_px": 234,
                                      "size_bytes": ${e39CardBytes.size},
                                      "payload_b64": "$e39B64"
                                    },
                                    "CARDPUTER_320X170": {
                                      "width_px": 320,
                                      "height_px": 170,
                                      "size_bytes": ${cpCardBytes.size},
                                      "payload_b64": "$cpB64"
                                    }
                                  }
                                }
                              }
                            },
                            {
                              "type": "dev.esquilax.card.rpc_result",
                              "event_id": "${'$'}ev_rpc_res_1",
                              "sender": "@newsbot:localhost",
                              "origin_server_ts": 1797683410000,
                              "content": {
                                "request_id": "req-reader-101",
                                "op": "reader",
                                "ok": true,
                                "article_id": 101,
                                "reader": {
                                  "articleId": 101,
                                  "title": "Matrix RemoteCompose Cards",
                                  "sourceUrl": "https://lwn.net/Articles/1",
                                  "paragraphs": ["Full ad-free article body cached in Trixnity."],
                                  "wordCount": 7,
                                  "fetchedAtEpochMs": 1797683410000
                                },
                                "m.relates_to": { "rel_type": "m.reference", "event_id": "${'$'}ev_art_1" }
                              }
                            }
                          ]
                        }
                      }
                    }
                  }
                }
            """.trimIndent()

            server.createContext("/") { ex ->
                val path = ex.requestURI.path
                val reqBody = ex.requestBody.bufferedReader().readText()
                allPaths += "${ex.requestMethod} $path"

                if (path.contains("/media/") && path.endsWith("/localhost/pdf101")) {
                    ex.responseHeaders.add("Content-Type", "application/pdf")
                    ex.sendResponseHeaders(200, pdfBytes.size.toLong())
                    ex.responseBody.use { it.write(pdfBytes) }
                    return@createContext
                }

                val (status, respBody) = when {
                    path == "/.well-known/matrix/client" ->
                        200 to """{"m.homeserver":{"base_url":"$baseUrl"}}"""

                    path == "/_matrix/client/versions" ->
                        200 to """{"versions":["v1.11"]}"""

                    path.endsWith("/login") ->
                        200 to """{"user_id":"@stefan:localhost","access_token":"tok_1","device_id":"DEV1"}"""

                    path.endsWith("/account/whoami") ->
                        200 to """{"user_id":"@stefan:localhost","device_id":"DEV1"}"""

                    path.endsWith("/keys/upload") ->
                        200 to """{"one_time_key_counts":{"signed_curve25519":50}}"""

                    path.endsWith("/keys/query") ->
                        200 to """{"device_keys":{}}"""

                    path.endsWith("/capabilities") ->
                        200 to """{"capabilities":{}}"""

                    path.endsWith("/filter") ->
                        200 to """{"filter_id":"f1"}"""

                    path.contains("/profile/") ->
                        200 to """{"displayname":"Stefan"}"""

                    path.endsWith("/sync") -> {
                        if (servedInitialSync.compareAndSet(false, true)) {
                            200 to initialSyncJson
                        } else {
                            Thread.sleep(250)
                            200 to """{"next_batch":"s_news_1"}"""
                        }
                    }

                    path.contains("/send/") -> {
                        receivedSends += path to reqBody
                        200 to """{"event_id":"${'$'}sent_${receivedSends.size}"}"""
                    }

                    path.endsWith("/logout") -> 200 to """{}"""

                    else -> 200 to """{}"""
                }

                val bytes = respBody.toByteArray()
                ex.responseHeaders.add("Content-Type", "application/json")
                ex.sendResponseHeaders(status, bytes.size.toLong())
                ex.responseBody.use { it.write(bytes) }
            }
            server.executor = java.util.concurrent.Executors.newCachedThreadPool()
            server.start()
        }

        override fun close() {
            server.stop(0)
            (server.executor as? java.util.concurrent.ExecutorService)?.shutdownNow()
        }
    }

    @Test
    fun syncsV2DripfeedCardAndRpcResultThroughTrixnityAndDispatchesReactionsRpcAndMedia(): Unit = runBlocking {
        val dir = Files.createTempDirectory("newsreader-matrix-test").toFile()
        val pdfOut = File(dir, "cached-101.pdf")

        MockDripfeedMatrixServer().use { mockServer ->
            val matrixService = MatrixService(SilentLogger, NotificationHub(), baseFolder = dir)
            try {
                val login = matrixService.loginSuspending(mockServer.baseUrl, "stefan", "pw")
                assertTrue("Expected Matrix login success, got $login", login is MatrixLoginResult.Success)
                val accountId = (login as MatrixLoginResult.Success).accountId

                val settingsFlow = MutableStateFlow(NewsreaderSettings(matrixAccountId = accountId.value))
                val repo = TrixnityNewsreaderRepository(matrixService, settingsFlow, SilentLogger)

                // 1. Unread Dripfeed article synced via Trixnity + DripfeedAwareRoomMessageSerializer preserves all profiles!
                val articles = withTimeout(15_000L) {
                    repo.observeUnreadArticles().first { it.isNotEmpty() }
                }
                assertEquals(1, articles.size)
                val article = articles.single()
                assertEquals(101L, article.articleId)
                assertEquals("LWN", article.source)
                assertEquals("Matrix RemoteCompose Cards", article.title)
                assertEquals(DripfeedPdfMode.PRE_UPLOAD, article.pdfMode)
                assertEquals("mxc://localhost/pdf101", article.pdfMxcUri)
                assertTrue(article.hasHnComments)
                assertArrayEquals(
                    mockServer.e39CardBytes,
                    article.selectCardFor(DripfeedCardDisplayProfile.E39_400X234)?.bytes,
                )
                assertArrayEquals(
                    mockServer.cpCardBytes,
                    article.selectCardFor(DripfeedCardDisplayProfile.CARDPUTER_320X170)?.bytes,
                )

                // 2. Correlated dev.esquilax.card.rpc_result is readable directly from Trixnity's H2 timeline DB!
                val rpcResults = withTimeout(15_000L) {
                    repo.observeRpcResults(accountId, RoomId("!news_tech:localhost"), EventId("\$ev_art_1"))
                        .first { it.isNotEmpty() }
                }
                assertEquals(1, rpcResults.size)
                assertEquals("reader", rpcResults.single().op)
                assertEquals(
                    listOf("Full ad-free article body cached in Trixnity."),
                    rpcResults.single().reader?.paragraphs,
                )

                // 3. Generic Matrix actions (m.reaction + dev.esquilax.card.rpc) go out through Trixnity's outbox!
                val reactRes = repo.sendReaction(accountId, article.roomId, article.eventId, DripfeedMatrixActions.REACT_DISMISS)
                assertTrue("sendReaction failed: $reactRes", reactRes.isSuccess)

                val rpcReqId = repo.sendCardRpc(
                    accountId = accountId,
                    roomId = article.roomId,
                    op = "pdf",
                    targetEventId = article.eventId,
                    args = mapOf("layout" to JsonPrimitive("compact")),
                ).getOrThrow()

                val gotBoth = kotlinx.coroutines.withTimeoutOrNull(8_000L) {
                    while (mockServer.receivedSends.none { it.first.contains("m.reaction") } ||
                        mockServer.receivedSends.none { it.first.contains("dev.esquilax.card.rpc") }
                    ) {
                        kotlinx.coroutines.delay(50)
                    }
                    true
                } ?: false
                assertTrue(
                    "Timed out waiting for m.reaction and dev.esquilax.card.rpc; received=${mockServer.receivedSends}; allPaths=${mockServer.allPaths.takeLast(20)}",
                    gotBoth,
                )
                val sentRpcBody = mockServer.receivedSends.first { it.first.contains("dev.esquilax.card.rpc") }.second
                assertTrue("Expected request_id in sent RPC body: $sentRpcBody", sentRpcBody.contains(rpcReqId))
                assertTrue("Expected op=pdf in sent RPC body: $sentRpcBody", sentRpcBody.contains("\"pdf\""))

                // 4. Downloading mxc:// PDF via Trixnity MediaService / OkioMediaStore works cleanly!
                val downloaded = repo.downloadMxcToFile(accountId, "mxc://localhost/pdf101", pdfOut)
                assertTrue("downloadMxcToFile failed: $downloaded", downloaded.isSuccess)
                assertTrue(pdfOut.readText().startsWith("%PDF-1.4"))
            } finally {
                matrixService.stopAllSuspending()
                dir.deleteRecursively()
            }
        }
    }
}
