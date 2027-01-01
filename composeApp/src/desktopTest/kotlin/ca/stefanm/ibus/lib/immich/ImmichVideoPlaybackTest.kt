package ca.stefanm.ibus.lib.immich

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import ca.stefanm.ibus.car.bordmonitor.input.InputEvent
import ca.stefanm.ibus.configuration.CarPlatformConfiguration.MachineType
import ca.stefanm.ibus.gui.apps.gallery.impl.ImageViewerToolbars
import ca.stefanm.ibus.gui.apps.immich.ImmichPhotoGridScreen
import ca.stefanm.ibus.gui.menu.display.DisplayMetrics
import ca.stefanm.ibus.gui.menu.display.DisplayProfile
import ca.stefanm.ibus.gui.menu.display.LocalDisplayMetrics
import ca.stefanm.ibus.gui.menu.widgets.knobListener.KnobListenerService
import ca.stefanm.ibus.gui.menu.widgets.knobListener.KnobListenerServiceIdentifier
import ca.stefanm.ibus.gui.menu.widgets.knobListener.dynamic.KnobObserverBuilderState
import ca.stefanm.ibus.gui.menu.widgets.themes.ThemeWrapper
import ca.stefanm.ibus.gui.menu.widgets.themes.Themes
import ca.stefanm.ibus.lib.logging.SilentLogger
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.URI
import javax.inject.Provider

internal class ImmichVideoPlaybackTest {

    @Test
    fun `HttpImmichClient resolves playback stream first and falls back to original on 404`() = runBlocking {
        val validKey = "video-secret-key"
        val payload = ByteArray(96 * 1024) { i -> ((i * 31) and 0xFF).toByte() }
        val requestedPaths = mutableListOf<String>()
        var playbackAvailable = true
        var originalForbidden = false

        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/api/") { ex ->
            val key = ex.requestHeaders.getFirst("x-api-key")
            val path = ex.requestURI.path
            val method = ex.requestMethod
            requestedPaths += "$method $path"

            if (key != validKey) {
                ex.sendResponseHeaders(401, -1)
                ex.close()
                return@createContext
            }

            val isPlayback = path.endsWith("/video/playback")
            val isOriginal = path.endsWith("/original")
            if (isPlayback && !playbackAvailable) {
                ex.sendResponseHeaders(404, -1)
                ex.close()
                return@createContext
            }
            if (isOriginal && originalForbidden) {
                ex.sendResponseHeaders(403, -1)
                ex.close()
                return@createContext
            }
            if (!isPlayback && !isOriginal) {
                ex.sendResponseHeaders(404, -1)
                ex.close()
                return@createContext
            }

            val range = ex.requestHeaders.getFirst("Range")
            ex.responseHeaders.set("Content-Type", "video/mp4")
            ex.responseHeaders.set("Accept-Ranges", "bytes")

            if (range != null && range.startsWith("bytes=")) {
                val spec = range.removePrefix("bytes=")
                val parts = spec.split("-")
                val start = parts[0].toInt()
                val end = if (parts.size > 1 && parts[1].isNotBlank()) parts[1].toInt() else payload.lastIndex
                val slice = payload.copyOfRange(start, end + 1)
                ex.responseHeaders.set("Content-Range", "bytes $start-$end/${payload.size}")
                if (method == "HEAD") {
                    ex.responseHeaders.set("Content-Length", slice.size.toString())
                    ex.sendResponseHeaders(206, -1)
                } else {
                    ex.sendResponseHeaders(206, slice.size.toLong())
                    ex.responseBody.use { it.write(slice) }
                }
            } else {
                if (method == "HEAD") {
                    ex.responseHeaders.set("Content-Length", payload.size.toString())
                    ex.sendResponseHeaders(200, -1)
                } else {
                    ex.sendResponseHeaders(200, payload.size.toLong())
                    ex.responseBody.use { it.write(payload) }
                }
            }
            ex.close()
        }
        server.start()

        try {
            val baseUrl = "http://127.0.0.1:${server.address.port}"
            val settingsRepo = ImmichSettingsRepository(
                initial = ImmichSettings(serverUrl = baseUrl, apiKey = validKey),
                persist = {},
            )
            val client = HttpImmichClient(settingsRepo, SilentLogger)

            // 1. Prefers /video/playback when available
            val resolvedPlayback = client.resolveVideoStream("vid-1").getOrThrow()
            assertEquals(ImmichVideoEndpoint.PLAYBACK, resolvedPlayback.endpoint)
            assertEquals(payload.size.toLong(), resolvedPlayback.contentLength)
            assertEquals("video/mp4", resolvedPlayback.contentType)
            assertTrue(resolvedPlayback.acceptsRanges)

            // 2. Falls back to /original when /video/playback returns 404
            playbackAvailable = false
            val resolvedOriginal = client.resolveVideoStream("vid-2").getOrThrow()
            assertEquals(ImmichVideoEndpoint.ORIGINAL, resolvedOriginal.endpoint)
            assertEquals(payload.size.toLong(), resolvedOriginal.contentLength)

            // 3. Reports actionable scope hint when /original returns 403 (missing asset.download)
            originalForbidden = true
            val forbiddenRes = client.resolveVideoStream("vid-3")
            assertTrue(forbiddenRes.isFailure)
            val ex = forbiddenRes.exceptionOrNull() as ImmichApiException
            assertEquals(403, ex.statusCode)
            assertFalse(ex.retryable)
            assertTrue(
                "Expected asset.download hint in error message, got: ${ex.message}",
                ex.message!!.contains("asset.download"),
            )

            // 4. Loopback proxy streams full & range & HEAD via small CardputerZero 16 KiB buffer
            playbackAvailable = true
            originalForbidden = false
            val lowMemProfile = ImmichVideoBufferProfile.forMachineType(MachineType.CARDPUTER_ZERO)
            val proxy = ImmichVideoLoopbackProxy(client, lowMemProfile, SilentLogger)
            assertFalse(proxy.isRunning)
            try {
                val reg = proxy.registerStream(resolvedPlayback)
                assertTrue(proxy.isRunning)
                assertTrue(reg.url.startsWith("http://127.0.0.1:"))
                assertFalse("API key must never appear in loopback URL", reg.url.contains(validKey))

                // Full GET across multiple 16 KiB chunks
                val fullConn = URI.create(reg.url).toURL().openConnection() as HttpURLConnection
                assertEquals(200, fullConn.responseCode)
                assertEquals("video/mp4", fullConn.contentType)
                assertEquals("bytes", fullConn.getHeaderField("Accept-Ranges"))
                val fullBytes = fullConn.inputStream.use { it.readBytes() }
                assertArrayEquals(payload, fullBytes)

                // Partial Range GET (206) for seeking
                val rangeConn = URI.create(reg.url).toURL().openConnection() as HttpURLConnection
                rangeConn.setRequestProperty("Range", "bytes=1024-3071")
                assertEquals(206, rangeConn.responseCode)
                assertEquals("bytes 1024-3071/${payload.size}", rangeConn.getHeaderField("Content-Range"))
                val rangeBytes = rangeConn.inputStream.use { it.readBytes() }
                assertArrayEquals(payload.copyOfRange(1024, 3072), rangeBytes)

                // HEAD request
                val headConn = URI.create(reg.url).toURL().openConnection() as HttpURLConnection
                headConn.requestMethod = "HEAD"
                assertEquals(200, headConn.responseCode)
                assertEquals(payload.size.toLong(), headConn.contentLengthLong)

                // Revoking token immediately returns 404
                proxy.unregisterStream(reg.token)
                val goneConn = URI.create(reg.url).toURL().openConnection() as HttpURLConnection
                assertEquals(404, goneConn.responseCode)
            } finally {
                proxy.shutdown()
            }
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun `ImmichVideoBufferProfile scales buffers and cache limits by MachineType and honors overrides`() {
        val cardputer = ImmichVideoBufferProfile.forMachineType(MachineType.CARDPUTER_ZERO)
        assertTrue(MachineType.CARDPUTER_ZERO.isLowMemoryDevice)
        assertEquals(16 * 1024, cardputer.streamCopyBufferBytes)
        assertEquals(2, cardputer.maxConcurrentProxyStreams)
        assertEquals(24, cardputer.maxCachedThumbnails)
        assertEquals(2, cardputer.maxCachedPreviews)
        assertTrue(cardputer.trimPreviewCacheOnVideoLaunch)
        assertEquals(160, cardputer.maxThumbnailDecodePx)
        assertEquals(480, cardputer.maxPreviewDecodePx)

        for (mt in listOf(MachineType.E39, MachineType.VOLVO_P2, MachineType.SURFACE_RT)) {
            assertFalse(mt.isLowMemoryDevice)
            val standard = ImmichVideoBufferProfile.forMachineType(mt)
            assertEquals(64 * 1024, standard.streamCopyBufferBytes)
            assertEquals(4, standard.maxConcurrentProxyStreams)
            assertEquals(72, standard.maxCachedThumbnails)
            assertEquals(10, standard.maxCachedPreviews)
            assertFalse(standard.trimPreviewCacheOnVideoLaunch)
            assertEquals(0, standard.maxThumbnailDecodePx)
            assertEquals(0, standard.maxPreviewDecodePx)
        }

        // Config overrides clamp safely
        val custom = ImmichVideoBufferProfile.forMachineType(
            machineType = MachineType.CARDPUTER_ZERO,
            videoStreamBufferKbOverride = 1, // clamped up to 4 KiB
            maxConcurrentStreamsOverride = 99, // clamped down to 8
            maxCachedThumbnailsOverride = 12,
            maxCachedPreviewsOverride = 1,
        )
        assertEquals(4 * 1024, custom.streamCopyBufferBytes)
        assertEquals(8, custom.maxConcurrentProxyStreams)
        assertEquals(12, custom.maxCachedThumbnails)
        assertEquals(1, custom.maxCachedPreviews)
    }

    @Test
    fun `FakeImmichClient serves bundled playable demo MP4 with Range support and thumbnail trimPreviews works`() = runBlocking {
        val settingsRepo = ImmichSettingsRepository(
            initial = ImmichSettings(serverUrl = "http://immich.local:2283", apiKey = "demo-key"),
            persist = {},
        )
        val fakeClient = FakeImmichClient(settingsRepo).apply { ensureDemoLibrarySeeded() }

        val resolved = fakeClient.resolveVideoStream("demo-asset-4").getOrThrow()
        assertEquals(ImmichVideoEndpoint.PLAYBACK, resolved.endpoint)
        assertTrue("Bundled demo MP4 should be non-empty", (resolved.contentLength ?: 0L) > 1000L)

        // Verify MP4 header contains 'ftyp' atom via Range request
        fakeClient.openVideoStream("demo-asset-4", resolved.endpoint, rangeHeader = "bytes=0-15").getOrThrow().use { resp ->
            assertEquals(206, resp.statusCode)
            val header = resp.body!!.readBytes()
            assertEquals(16, header.size)
            assertEquals("ftyp", String(header, 4, 4, Charsets.US_ASCII))
        }

        // Fallback to ORIGINAL when playback endpoint disabled
        fakeClient.simulatedPlaybackEndpointAvailable = false
        val orig = fakeClient.resolveVideoStream("demo-asset-4").getOrThrow()
        assertEquals(ImmichVideoEndpoint.ORIGINAL, orig.endpoint)

        // Thumbnail cache trimPreviews clears previews while preserving grid thumbnails
        val cache = ImmichThumbnailCache(
            immichClient = fakeClient,
            bufferProfile = ImmichVideoBufferProfile.forMachineType(MachineType.CARDPUTER_ZERO),
            logger = SilentLogger,
        )
        assertNotNull(cache.getOrLoad("demo-asset-1", ImmichThumbnailSize.THUMBNAIL))
        assertNotNull(cache.getOrLoad("demo-asset-1", ImmichThumbnailSize.PREVIEW))
        assertNotNull(cache.getCached("demo-asset-1", ImmichThumbnailSize.PREVIEW))
        cache.trimPreviews()
        assertNull(cache.getCached("demo-asset-1", ImmichThumbnailSize.PREVIEW))
        assertNotNull(cache.getCached("demo-asset-1", ImmichThumbnailSize.THUMBNAIL))

        // Low-memory bounded decode downscales oversized images cleanly
        val bigImg = java.awt.image.BufferedImage(1440, 1080, java.awt.image.BufferedImage.TYPE_INT_RGB)
        val baos = java.io.ByteArrayOutputStream()
        javax.imageio.ImageIO.write(bigImg, "png", baos)
        val scaled = ImmichThumbnailCache.decodeBoundedBitmap(baos.toByteArray(), maxDimPx = 480)
        assertEquals(480, scaled.width)
        assertEquals(360, scaled.height)
        val full = ImmichThumbnailCache.decodeBoundedBitmap(baos.toByteArray(), maxDimPx = 0)
        assertEquals(1440, full.width)
        assertEquals(1080, full.height)
    }

    @Test
    fun `formattedDuration and buildPhotoMetadata expose Play Video metadata for VIDEO assets only`() {
        assertEquals("0:18", ImmichAssetSummary("v1", "a.mp4", ImmichAssetType.VIDEO, duration = "0:00:18.42000").formattedDuration)
        assertEquals("1:23", ImmichAssetSummary("v2", "b.mp4", ImmichAssetType.VIDEO, duration = "0:01:23").formattedDuration)
        assertEquals("1:02:05", ImmichAssetSummary("v3", "c.mp4", ImmichAssetType.VIDEO, duration = "1:02:05.00000").formattedDuration)
        assertNull(ImmichAssetSummary("v4", "d.mp4", ImmichAssetType.VIDEO, duration = "0:00:00.00000").formattedDuration)

        var played = false
        val videoAsset = ImmichAssetSummary(
            id = "demo-asset-4",
            originalFileName = "Tunnel_Pass_Clip.mp4",
            type = ImmichAssetType.VIDEO,
            duration = "0:00:18",
            localDateTime = "2026-08-12T14:10:00",
        )
        val videoMeta = ImmichPhotoGridScreen.buildPhotoMetadata(videoAsset, onPlayVideo = { played = true })
        assertTrue(videoMeta.isVideo)
        assertEquals("0:18", videoMeta.videoDurationLabel)
        assertTrue(videoMeta.infoBarText.contains("▶ 0:18"))
        assertNotNull(videoMeta.onPlayVideo)
        videoMeta.onPlayVideo!!.invoke()
        assertTrue(played)

        val imageAsset = ImmichAssetSummary(
            id = "demo-asset-1",
            originalFileName = "Banff.jpg",
            type = ImmichAssetType.IMAGE,
        )
        val imageMeta = ImmichPhotoGridScreen.buildPhotoMetadata(imageAsset, onPlayVideo = { error("must not wire for image") })
        assertFalse(imageMeta.isVideo)
        assertNull(imageMeta.onPlayVideo)
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `PagedToolbar exposes knob-clickable Play Video action when viewing a video item`() = runComposeUiTest {
        val inputFlow = MutableSharedFlow<InputEvent>(extraBufferCapacity = 64)
        lateinit var knobService: KnobListenerService
        val identifier = KnobListenerServiceIdentifier(
            Provider { knobService },
            Provider { knobService },
            Provider { knobService },
        )
        knobService = KnobListenerService(inputFlow, identifier, SilentLogger)

        var nextClicks = 0
        var playClicks = 0

        setContent {
            CompositionLocalProvider(
                ThemeWrapper.ThemeHandle provides Themes.BmwBlue.theme,
                LocalDisplayMetrics provides DisplayMetrics.resolve(DisplayProfile.E39, 400 to 234),
            ) {
                val knobState = KnobObserverBuilderState.setupListener(knobService, SilentLogger, "pagedToolbarVideoTest")
                ImageViewerToolbars.PagedToolbar(
                    knobState = knobState,
                    hasPrev = true,
                    hasNext = true,
                    onPrev = {},
                    onNext = { nextClicks++ },
                    onExit = {},
                    showInfo = true,
                    onInfoClicked = {},
                    onHideOverlay = {},
                    onPlayVideo = { playClicks++ },
                )
            }
        }

        waitForIdle()
        // Index 0 remains Next (➡) so stepping forward is still a single knob press
        inputFlow.tryEmit(InputEvent.NavKnobPressed)
        waitForIdle()
        assertEquals(1, nextClicks)

        // Index 1 is Prev (⬅), Index 2 is ▶ Play
        inputFlow.tryEmit(InputEvent.NavKnobTurned(2, InputEvent.NavKnobTurned.Direction.RIGHT))
        waitForIdle()
        inputFlow.tryEmit(InputEvent.NavKnobPressed)
        waitForIdle()
        assertEquals(1, playClicks)
    }
}
