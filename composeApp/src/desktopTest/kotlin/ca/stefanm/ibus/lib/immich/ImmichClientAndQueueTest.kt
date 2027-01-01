package ca.stefanm.ibus.lib.immich

import ca.stefanm.ibus.annotations.screenflow.ScreenDoc
import ca.stefanm.ibus.di.AutoDiscoveredNodesRegistry
import ca.stefanm.ibus.gui.apps.immich.ImmichAlbumsScreen
import ca.stefanm.ibus.gui.apps.immich.ImmichClientHomeScreen
import ca.stefanm.ibus.gui.apps.immich.ImmichPhotoGridScreen
import ca.stefanm.ibus.gui.apps.immich.ImmichSettingsScreen
import ca.stefanm.ibus.gui.docs.ImmichScreenDocPartition
import ca.stefanm.ibus.lib.logging.SilentLogger
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.net.InetSocketAddress
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.time.Instant

internal class ImmichClientAndQueueTest {

    @Test
    fun `buildMultipartUploadBody encodes required Immich form fields and binary payload`() {
        val dir = Files.createTempDirectory("immich-mp-test").toFile()
        try {
            val jpg = File(dir, "IMG_20261222_120000.jpg")
            val rawBytes = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0x01, 0x02, 0xFF.toByte(), 0xD9.toByte())
            jpg.writeBytes(rawBytes)

            val ts = Instant.parse("2026-12-22T12:00:00Z")
            val body = HttpImmichClient.buildMultipartUploadBody(
                boundary = "TESTBOUNDARY123",
                file = jpg,
                deviceAssetId = "asset-1",
                deviceId = "cardputer-01",
                fileCreatedAt = ts,
                fileModifiedAt = ts,
            )
            val text = String(body, StandardCharsets.ISO_8859_1)
            assertTrue(text.contains("--TESTBOUNDARY123\r\n"))
            assertTrue(text.contains("name=\"deviceAssetId\"\r\n\r\nasset-1\r\n"))
            assertTrue(text.contains("name=\"deviceId\"\r\n\r\ncardputer-01\r\n"))
            assertTrue(text.contains("name=\"fileCreatedAt\"\r\n\r\n2026-12-22T12:00:00Z\r\n"))
            assertTrue(text.contains("name=\"fileModifiedAt\"\r\n\r\n2026-12-22T12:00:00Z\r\n"))
            assertTrue(text.contains("name=\"assetData\"; filename=\"IMG_20261222_120000.jpg\"\r\nContent-Type: image/jpeg\r\n\r\n"))
            assertTrue(text.endsWith("--TESTBOUNDARY123--\r\n"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `HttpImmichClient exercises ping bulk-upload-check upload albums 401 and unreachable host`() = runBlocking {
        val dir = Files.createTempDirectory("immich-http-test").toFile()
        var validKey = "secret-key-xyz"
        val createdAlbums = mutableListOf<Pair<String, String>>()
        val albumAddedAssets = mutableListOf<String>()
        var uploadCallCount = 0

        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val seenUpgradeHeaders = mutableListOf<String>()
        server.createContext("/api/") { ex ->
            ex.requestHeaders.getFirst("Upgrade")?.let { seenUpgradeHeaders += it }
            val key = ex.requestHeaders.getFirst("x-api-key")
            val path = ex.requestURI.path
            val method = ex.requestMethod
            val reqBody = ex.requestBody.readBytes()

            if (path != "/api/server/ping" && key != validKey) {
                val msg = """{"message":"Invalid API key"}""".toByteArray()
                ex.sendResponseHeaders(401, msg.size.toLong())
                ex.responseBody.use { it.write(msg) }
                return@createContext
            }

            val (code, respBody) = when {
                method == "GET" && path == "/api/server/ping" -> 200 to """{"res":"pong"}"""
                method == "GET" && path == "/api/server/about" -> 200 to """{"version":"v1.129.0"}"""
                method == "POST" && path == "/api/assets/bulk-upload-check" -> {
                    val bodyStr = String(reqBody, StandardCharsets.UTF_8)
                    if (bodyStr.contains("dup-file")) {
                        200 to """{"results":[{"id":"dup-file","action":"reject","reason":"duplicate","assetId":"existing-99"},{"id":"new-file","action":"accept"}]}"""
                    } else {
                        200 to """{"results":[]}"""
                    }
                }
                method == "POST" && path == "/api/assets" -> {
                    uploadCallCount++
                    val status = if (uploadCallCount == 1) "created" else "duplicate"
                    201 to """{"id":"asset-$uploadCallCount","status":"$status"}"""
                }
                method == "GET" && path == "/api/albums" -> {
                    val listJson = createdAlbums.joinToString(",") { (id, name) ->
                        """{"id":"$id","albumName":"$name","assetCount":2,"albumThumbnailAssetId":"asset-1"}"""
                    }
                    200 to "[$listJson]"
                }
                method == "POST" && path == "/api/albums" -> {
                    val bodyStr = String(reqBody, StandardCharsets.UTF_8)
                    val name = Regex(""""albumName"\s*:\s*"([^"]+)"""").find(bodyStr)?.groupValues?.get(1) ?: "Album"
                    val id = "alb-${createdAlbums.size + 1}"
                    createdAlbums.add(id to name)
                    201 to """{"id":"$id","albumName":"$name"}"""
                }
                method == "PUT" && path.startsWith("/api/albums/") && path.endsWith("/assets") -> {
                    albumAddedAssets.add(String(reqBody, StandardCharsets.UTF_8))
                    200 to """[{"id":"asset-1","success":true}]"""
                }
                method == "GET" && path.startsWith("/api/albums/") -> {
                    val albId = path.removePrefix("/api/albums/")
                    200 to """{
                        "id":"$albId",
                        "albumName":"Road Trip",
                        "description":"Mountain drive",
                        "assetCount":2,
                        "albumThumbnailAssetId":"asset-1",
                        "assets":[
                            {"id":"asset-1","originalFileName":"Banff.jpg","type":"IMAGE","localDateTime":"2026-08-14T12:00:00","isFavorite":true,"exifInfo":{"city":"Banff","country":"Canada","latitude":51.1784,"longitude":-115.5708,"exifImageWidth":4032,"exifImageHeight":3024}},
                            {"id":"asset-2","originalFileName":"Clip.mp4","type":"VIDEO","duration":"0:00:12"}
                        ]
                    }"""
                }
                method == "POST" && path == "/api/search/metadata" -> {
                    200 to """{
                        "assets":{
                            "total":3,
                            "nextPage":"2",
                            "items":[
                                {"id":"asset-1","originalFileName":"Banff.jpg","type":"IMAGE","localDateTime":"2026-08-14T12:00:00","isFavorite":true,"exifInfo":{"city":"Banff","country":"Canada"}},
                                {"id":"asset-2","originalFileName":"Clip.mp4","type":"VIDEO","duration":"0:00:12"}
                            ]
                        }
                    }"""
                }
                method == "GET" && path.startsWith("/api/assets/") && path.endsWith("/thumbnail") -> {
                    val payload = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x01, 0x02)
                    ex.responseHeaders.add("Content-Type", "image/png")
                    ex.sendResponseHeaders(200, payload.size.toLong())
                    ex.responseBody.use { it.write(payload) }
                    return@createContext
                }
                else -> 404 to """{"error":"not found"}"""
            }
            val bytes = respBody.toByteArray(StandardCharsets.UTF_8)
            ex.responseHeaders.add("Content-Type", "application/json")
            ex.sendResponseHeaders(code, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
        server.start()

        try {
            val baseUrl = "http://127.0.0.1:${server.address.port}"
            val settingsRepo = ImmichSettingsRepository(
                initial = ImmichSettings(serverUrl = baseUrl, apiKey = validKey, deviceId = "test-dev"),
                persist = {},
            )
            val client = HttpImmichClient(settingsRepo, SilentLogger)

            // 1. Ping OK (and must not send `Upgrade: h2c` on plain http:// URLs, which Node.js/Express closes)
            val pingOk = client.ping().getOrThrow()
            assertEquals("v1.129.0", pingOk.version)
            assertTrue(
                "Expected HTTP/1.1 without Upgrade header, saw: $seenUpgradeHeaders",
                seenUpgradeHeaders.isEmpty()
            )

            // 2. Bulk duplicate check
            val dups = client.checkDuplicates(
                listOf(
                    ImmichAssetChecksum("dup-file", "aaaa"),
                    ImmichAssetChecksum("new-file", "bbbb"),
                )
            ).getOrThrow()
            assertEquals(mapOf("dup-file" to "existing-99"), dups)

            // 3. Multipart upload (created then duplicate)
            val photo = File(dir, "shot.jpg").apply { writeBytes(byteArrayOf(1, 2, 3, 4, 5)) }
            val up1 = client.uploadAsset(photo).getOrThrow()
            assertEquals("asset-1", up1.assetId)
            assertEquals(ImmichUploadStatus.CREATED, up1.status)
            val up2 = client.uploadAsset(photo).getOrThrow()
            assertEquals(ImmichUploadStatus.DUPLICATE, up2.status)

            // 4. Album create + reuse + add assets + listAlbums
            val albId1 = client.ensureAlbumAndAddAssets("Road Trip", listOf("asset-1")).getOrThrow()
            val albId2 = client.ensureAlbumAndAddAssets("road trip", listOf("asset-2")).getOrThrow()
            assertEquals(albId1, albId2)
            assertEquals(1, createdAlbums.size)
            assertEquals(2, albumAddedAssets.size)
            val listedAlbums = client.listAlbums().getOrThrow()
            assertEquals(1, listedAlbums.size)
            assertEquals("Road Trip", listedAlbums[0].albumName)
            assertEquals(2, listedAlbums[0].assetCount)
            assertEquals("asset-1", listedAlbums[0].albumThumbnailAssetId)

            // 4b. Album detail, metadata search pagination, and thumbnail fetch
            val detail = client.getAlbum(albId1).getOrThrow()
            assertEquals("Road Trip", detail.albumName)
            assertEquals(2, detail.assets.size)
            assertEquals("Banff, Canada", detail.assets[0].locationLabel)
            assertEquals("2026-08-14", detail.assets[0].displayDate)
            assertNotNull(detail.assets[0].location)
            assertEquals(51.1784, detail.assets[0].location!!.latitude, 1e-4)
            assertEquals(-115.5708, detail.assets[0].location!!.longitude, 1e-4)
            assertEquals(ImmichAssetType.VIDEO, detail.assets[1].type)
            assertEquals(null, detail.assets[1].location)

            val recent = client.listRecentAssets(page = 1, pageSize = 2).getOrThrow()
            assertEquals(2, recent.assets.size)
            assertEquals(2, recent.nextPage)
            assertEquals(3, recent.total)

            val thumbBytes = client.fetchAssetThumbnail("asset-1", ImmichThumbnailSize.THUMBNAIL).getOrThrow()
            assertEquals(6, thumbBytes.size)

            // 5. 401 bad API key is non-retryable
            settingsRepo.setApiKey("wrong-key")
            val authFail = client.ping()
            assertTrue(authFail.isFailure)
            val authEx = authFail.exceptionOrNull() as ImmichApiException
            assertEquals(401, authEx.statusCode)
            assertFalse(authEx.retryable)

            // 6. Unreachable host is retryable
            server.stop(0)
            settingsRepo.setApiKey(validKey)
            val netFail = client.ping()
            assertTrue(netFail.isFailure)
            val netEx = netFail.exceptionOrNull() as ImmichApiException
            assertTrue(netEx.retryable)
        } finally {
            runCatching { server.stop(0) }
            dir.deleteRecursively()
        }
    }

    @Test
    fun `HttpImmichClient getAlbum falls back to search metadata when Immich v3 omits inline assets`() = runBlocking {
        val searchBodies = mutableListOf<String>()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/api/") { ex ->
            val path = ex.requestURI.path
            val method = ex.requestMethod
            val bodyText = String(ex.requestBody.readBytes(), StandardCharsets.UTF_8)
            val (code, respBody) = when {
                method == "GET" && path == "/api/albums/alb-v3" -> 200 to """
                    {"id":"alb-v3","albumName":"Cheo ride","description":"","assetCount":2,"order":"asc","albumThumbnailAssetId":"a-1"}
                """.trimIndent()
                method == "POST" && path == "/api/search/metadata" -> {
                    searchBodies += bodyText
                    200 to """
                        {"assets":{"total":2,"nextPage":null,"items":[
                            {"id":"a-1","originalFileName":"IMG_1.jpg","type":"IMAGE","fileCreatedAt":"2026-06-01T10:00:00Z"},
                            {"id":"a-2","originalFileName":"IMG_2.jpg","type":"IMAGE","fileCreatedAt":"2026-06-01T10:05:00Z"}
                        ]}}
                    """.trimIndent()
                }
                else -> 404 to "{}"
            }
            val bytes = respBody.toByteArray(StandardCharsets.UTF_8)
            ex.responseHeaders.add("Content-Type", "application/json")
            ex.sendResponseHeaders(code, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
        server.start()
        try {
            val baseUrl = "http://127.0.0.1:${server.address.port}"
            val settingsRepo = ImmichSettingsRepository(
                initial = ImmichSettings(serverUrl = baseUrl, apiKey = "k"),
                persist = {},
            )
            val client = HttpImmichClient(settingsRepo, SilentLogger)
            val detail = client.getAlbum("alb-v3").getOrThrow()
            assertEquals("Cheo ride", detail.albumName)
            assertEquals(2, detail.assetCount)
            assertEquals(listOf("a-1", "a-2"), detail.assets.map { it.id })
            assertEquals(1, searchBodies.size)
            assertTrue(searchBodies[0].contains(""""albumIds":["alb-v3"]"""))
            assertTrue(searchBodies[0].contains(""""order":"asc""""))
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun `HttpImmichClient getAlbum preserves nextAssetsPage past 500 assets and listAlbumAssets fetches remaining pages`() = runBlocking {
        val totalAssets = 650
        val requestedPages = mutableListOf<Int>()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/api/") { ex ->
            val path = ex.requestURI.path
            val method = ex.requestMethod
            val bodyText = String(ex.requestBody.readBytes(), StandardCharsets.UTF_8)
            val (code, respBody) = when {
                method == "GET" && path == "/api/albums/alb-large" -> 200 to """
                    {"id":"alb-large","albumName":"Big Trip","description":"","assetCount":$totalAssets,"order":"asc","albumThumbnailAssetId":"a-1"}
                """.trimIndent()
                method == "POST" && path == "/api/search/metadata" -> {
                    val page = Regex(""""page"\s*:\s*(\d+)""").find(bodyText)?.groupValues?.get(1)?.toInt() ?: 1
                    val size = Regex(""""size"\s*:\s*(\d+)""").find(bodyText)?.groupValues?.get(1)?.toInt() ?: 100
                    requestedPages += page
                    val start = (page - 1) * size
                    val end = minOf(start + size, totalAssets)
                    val itemsJson = (start until end).joinToString(",") { idx ->
                        val n = idx + 1
                        """{"id":"a-$n","originalFileName":"IMG_$n.jpg","type":"IMAGE"}"""
                    }
                    val nextPageJson = if (end < totalAssets) "\"${page + 1}\"" else "null"
                    200 to """{"assets":{"total":$totalAssets,"nextPage":$nextPageJson,"items":[$itemsJson]}}"""
                }
                else -> 404 to "{}"
            }
            val bytes = respBody.toByteArray(StandardCharsets.UTF_8)
            ex.responseHeaders.add("Content-Type", "application/json")
            ex.sendResponseHeaders(code, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
        server.start()
        try {
            val baseUrl = "http://127.0.0.1:${server.address.port}"
            val settingsRepo = ImmichSettingsRepository(
                initial = ImmichSettings(serverUrl = baseUrl, apiKey = "k"),
                persist = {},
            )
            val client = HttpImmichClient(settingsRepo, SilentLogger)

            // Initial getAlbum fetches first 5 pages (500 assets) and reports nextAssetsPage = 6
            val detail = client.getAlbum("alb-large").getOrThrow()
            assertEquals("Big Trip", detail.albumName)
            assertEquals(totalAssets, detail.assetCount)
            assertEquals(500, detail.assets.size)
            assertEquals("asc", detail.order)
            assertEquals(6, detail.nextAssetsPage)
            assertEquals(100, detail.assetsPageSize)

            // Subsequent listAlbumAssets calls stream pages 6 & 7 cleanly with no 500-asset cap
            val allIds = detail.assets.map { it.id }.toMutableList()
            var nextPage = detail.nextAssetsPage
            while (nextPage != null) {
                val res = client.listAlbumAssets("alb-large", page = nextPage, pageSize = detail.assetsPageSize, order = detail.order).getOrThrow()
                allIds += res.assets.map { it.id }
                nextPage = res.nextPage
            }
            assertEquals(totalAssets, allIds.size)
            assertEquals("a-1", allIds.first())
            assertEquals("a-650", allIds.last())
            assertEquals(listOf(1, 2, 3, 4, 5, 6, 7), requestedPages)
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun `ImmichUploadQueue skips duplicates queues offline uploads persistently and retries cleanly`() = runBlocking {
        val dir = Files.createTempDirectory("immich-queue-test").toFile()
        try {
            val queueFile = File(dir, "immich-pending.json")
            val settingsRepo = ImmichSettingsRepository(
                initial = ImmichSettings(
                    serverUrl = "http://immich.local:2283",
                    apiKey = "good-key",
                    defaultAlbumName = "Cardputer Photo Booth",
                ),
                persist = {},
            )
            val fakeClient = FakeImmichClient(settingsRepo)
            val queue = ImmichUploadQueue(fakeClient, settingsRepo, queueFile, SilentLogger)

            val photo1 = File(dir, "IMG_1.jpg").apply { writeText("unique-photo-1") }
            val photo2 = File(dir, "IMG_2.jpg").apply { writeText("unique-photo-2") }

            // 1. Offline -> queued persistently on disk without losing photos
            fakeClient.simulatedReachable = false
            val offlineSummary = queue.uploadNowOrEnqueue(listOf(photo1, photo2))
            assertEquals(2, offlineSummary.queuedForRetry)
            assertEquals(0, offlineSummary.uploaded)
            assertTrue(queueFile.isFile)
            assertEquals(2, queue.pending.value.size)

            // 2. Reload queue from disk -> still sees both pending entries
            val reloadedQueue = ImmichUploadQueue(fakeClient, settingsRepo, queueFile, SilentLogger)
            assertEquals(2, reloadedQueue.pending.value.size)

            // 3. Back online -> retry drains queue and assigns to album
            fakeClient.simulatedReachable = true
            val retrySummary = reloadedQueue.retryPendingUploads()
            assertEquals(2, retrySummary.uploaded)
            assertEquals(0, retrySummary.queuedForRetry)
            assertTrue(reloadedQueue.pending.value.isEmpty())
            assertEquals(2, fakeClient.albumAssetIds("Cardputer Photo Booth").size)
            val fakeAlbums = fakeClient.listAlbums().getOrThrow()
            assertEquals(1, fakeAlbums.size)
            assertEquals("Cardputer Photo Booth", fakeAlbums[0].albumName)
            assertEquals(2, fakeAlbums[0].assetCount)

            // 4. Re-uploading photo1 skips transfer via SHA-1 duplicate check
            val dupSummary = reloadedQueue.uploadNowOrEnqueue(listOf(photo1))
            assertEquals(0, dupSummary.uploaded)
            assertEquals(1, dupSummary.duplicates)
            assertEquals(2, fakeClient.uploadedFiles.size)

            // 5. 401 auth failure is NOT queued as offline retry
            fakeClient.simulatedAuthValid = false
            val photo3 = File(dir, "IMG_3.jpg").apply { writeText("unique-photo-3") }
            val authSummary = reloadedQueue.uploadNowOrEnqueue(listOf(photo3))
            assertEquals(1, authSummary.failed)
            assertEquals(0, authSummary.queuedForRetry)
            assertTrue(reloadedQueue.pending.value.isEmpty())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `FakeImmichClient demo library supports pagination album details and thumbnail decoding`() = runBlocking {
        val settingsRepo = ImmichSettingsRepository(
            initial = ImmichSettings(serverUrl = "http://immich.local:2283", apiKey = "demo-key"),
            persist = {},
        )
        val fakeClient = FakeImmichClient(settingsRepo).apply { ensureDemoLibrarySeeded() }

        val albums = fakeClient.listAlbums().getOrThrow()
        assertEquals(3, albums.size)

        val roadTrip = albums.first { it.albumName.contains("Banff") }
        val albumDetail = fakeClient.getAlbum(roadTrip.id).getOrThrow()
        assertEquals(4, albumDetail.assets.size)

        val page1 = fakeClient.listRecentAssets(page = 1, pageSize = 5).getOrThrow()
        assertEquals(5, page1.assets.size)
        assertEquals(2, page1.nextPage)
        assertEquals(8, page1.total)

        val page2 = fakeClient.listRecentAssets(page = 2, pageSize = 5).getOrThrow()
        assertEquals(3, page2.assets.size)
        assertEquals(null, page2.nextPage)

        val cache = ImmichThumbnailCache(fakeClient, SilentLogger)
        val thumb = cache.getOrLoad(page1.assets.first().id, ImmichThumbnailSize.THUMBNAIL)
        assertNotNull(thumb)
        assertEquals(160, thumb!!.width)
        assertNotNull(cache.getCached(page1.assets.first().id, ImmichThumbnailSize.THUMBNAIL))
        val meta = ImmichPhotoGridScreen.buildPhotoMetadata(page1.assets.first())
        assertEquals("E39_Banff_Overlook.jpg", meta.title)
        assertTrue(meta.infoBarText.contains("Banff, Canada"))
        assertTrue(meta.detailLines.any { it.contains("4032 × 3024") })
        assertTrue(meta.detailLines.any { it.contains("Favorite: ★ Yes") })
        assertTrue(meta.detailLines.any { it.contains("GPS: 51.1784, -115.5708") })
        assertNotNull(meta.location)
        assertEquals(51.1784, meta.location!!.latitude, 1e-4)

        // Demo asset without GPS and Null Island (0, 0) resolve to null location
        val noGpsMeta = ImmichPhotoGridScreen.buildPhotoMetadata(page2.assets.last())
        assertEquals(null, noGpsMeta.location)
        assertEquals(null, ImmichAssetSummary(id = "z", originalFileName = "z.jpg", latitude = 0.0, longitude = 0.0).location)
        assertEquals(null, ImmichAssetSummary(id = "bad", originalFileName = "b.jpg", latitude = 95.0, longitude = 0.0).location)
    }

    @Test
    fun `Immich app screens are AutoDiscovered with ImmichScreenDocPartition`() {
        val settings = ImmichSettings(serverUrl = "http://immich.local:2283/", apiKey = "abcd1234efgh")
        assertEquals("http://immich.local:2283", settings.normalizedServerUrl)
        assertEquals("••••efgh", settings.maskedApiKey)
        assertTrue(settings.isConfigured)

        val discovered = AutoDiscoveredNodesRegistry().getAllDiscoveredNodeClasses()
        val screens = listOf(
            ImmichClientHomeScreen::class.java,
            ImmichAlbumsScreen::class.java,
            ImmichPhotoGridScreen::class.java,
            ImmichSettingsScreen::class.java,
        )
        for (clazz in screens) {
            assertNotNull("Missing @ScreenDoc on ${clazz.simpleName}", clazz.getAnnotation(ScreenDoc::class.java))
            assertNotNull("Missing @AllowsGoBack on ${clazz.simpleName}", clazz.getAnnotation(ScreenDoc.AllowsGoBack::class.java))
            assertNotNull("Missing @ImmichScreenDocPartition on ${clazz.simpleName}", clazz.getAnnotation(ImmichScreenDocPartition::class.java))
            assertTrue("${clazz.simpleName} missing from AutoDiscoveredNodesRegistry", clazz in discovered)
        }
    }
}
