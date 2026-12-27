package ca.stefanm.ibus.gui.apps.newsreader

import ca.stefanm.ibus.configuration.CarPlatformConfiguration
import ca.stefanm.ibus.configuration.E39Config
import ca.stefanm.ibus.gui.chat.service.MatrixAccountId
import ca.stefanm.ibus.gui.menu.display.DisplayMetrics
import ca.stefanm.ibus.gui.menu.display.DisplayProfile
import com.uchuhimo.konf.Config
import com.uchuhimo.konf.source.hocon
import com.uchuhimo.konf.source.hocon.toHocon
import de.connect2x.trixnity.core.model.EventId
import de.connect2x.trixnity.core.model.RoomId
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files
import java.util.Base64

class DripfeedMatrixEventParserTest {

    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun resolvesDisplayMetricsAndMachineTypeToDripfeedCardProfile() {
        val e39Metrics = DisplayMetrics.resolve(DisplayProfile.E39, 400 to 234)
        assertEquals(
            DripfeedCardDisplayProfile.E39_400X234,
            DripfeedCardDisplayProfile.resolveFor(e39Metrics, CarPlatformConfiguration.MachineType.E39),
        )

        val cardputerMetrics = DisplayMetrics.resolve(DisplayProfile.CARDPUTER_ZERO, 320 to 170)
        assertEquals(
            DripfeedCardDisplayProfile.CARDPUTER_320X170,
            DripfeedCardDisplayProfile.resolveFor(cardputerMetrics, CarPlatformConfiguration.MachineType.CARDPUTER_ZERO),
        )

        val surfaceRtMetrics = DisplayMetrics.resolve(DisplayProfile.SURFACE_RT, 400 to 234)
        assertEquals(
            DripfeedCardDisplayProfile.SURFACE_RT_1366X768,
            DripfeedCardDisplayProfile.resolveFor(surfaceRtMetrics, CarPlatformConfiguration.MachineType.SURFACE_RT),
        )

        val customWideMetrics = DisplayMetrics.resolve(DisplayProfile.CUSTOM, 1366 to 768)
        assertEquals(
            DripfeedCardDisplayProfile.SURFACE_RT_1366X768,
            DripfeedCardDisplayProfile.resolveFor(customWideMetrics, CarPlatformConfiguration.MachineType.E39),
        )

        val hdmiMetrics = DisplayMetrics.resolve(DisplayProfile.HDMI_720P, 1280 to 720)
        assertEquals(
            DripfeedCardDisplayProfile.SURFACE_RT_1366X768,
            DripfeedCardDisplayProfile.resolveFor(hdmiMetrics, CarPlatformConfiguration.MachineType.CARDPUTER_ZERO),
        )
    }

    @Test
    fun parsesV2MultiProfileArticleMessageWithPreUploadedPdf() {
        val e39Bytes = "rc-e39-bytes".toByteArray()
        val cpBytes = "rc-cp-bytes".toByteArray()
        val srtBytes = "rc-srt-bytes".toByteArray()

        val raw = json.parseToJsonElement(
            """
            {
              "msgtype": "m.notice",
              "body": "[LWN] Linux 7.1 CAN/IBus ring\nZero-copy embedded display ring buffer.\nhttps://lwn.net/Articles/999999",
              "dev.esquilax.dripfeed.article": {
                "article_id": 42,
                "feed_id": "feed_lwn",
                "source": "LWN",
                "canonical_url": "https://lwn.net/Articles/999999",
                "published_at_ms": 1797683400000,
                "has_hn_comments": true,
                "pdf_mode": "PRE_UPLOAD",
                "pdf_mxc_uri": "mxc://matrix.home.esquilax.dev/AbCd1234"
              },
              "dev.esquilax.dripfeed.remote_card": {
                "schema_version": 2,
                "mime": "application/vnd.androidx.remotecompose+bin",
                "default_profile": "E39_400X234",
                "actions": ["matrix:react", "dripfeed:view_more", "dripfeed:open"],
                "profiles": {
                  "E39_400X234": {
                    "width_px": 400,
                    "height_px": 234,
                    "size_bytes": ${e39Bytes.size},
                    "payload_b64": "${Base64.getEncoder().encodeToString(e39Bytes)}"
                  },
                  "CARDPUTER_320X170": {
                    "width_px": 320,
                    "height_px": 170,
                    "size_bytes": ${cpBytes.size},
                    "payload_b64": "${Base64.getEncoder().encodeToString(cpBytes)}"
                  },
                  "SURFACE_RT_1366X768": {
                    "width_px": 1366,
                    "height_px": 768,
                    "size_bytes": ${srtBytes.size},
                    "payload_b64": "${Base64.getEncoder().encodeToString(srtBytes)}"
                  }
                }
              }
            }
            """.trimIndent()
        ).jsonObject

        val article = DripfeedMatrixEventParser.parseArticleMessage(
            raw = raw,
            accountId = MatrixAccountId("stefan_home"),
            roomId = RoomId("!news:home"),
            roomName = "Tech News",
            eventId = EventId("\$ev_42"),
            originTimestampMs = 1797683405000L,
        )

        assertNotNull(article)
        article!!
        assertEquals(42L, article.articleId)
        assertEquals("feed_lwn", article.feedId)
        assertEquals("LWN", article.source)
        assertEquals("Linux 7.1 CAN/IBus ring", article.title)
        assertEquals("Zero-copy embedded display ring buffer.", article.summary)
        assertEquals("https://lwn.net/Articles/999999", article.canonicalUrl)
        assertTrue(article.hasHnComments)
        assertEquals(DripfeedPdfMode.PRE_UPLOAD, article.pdfMode)
        assertEquals("mxc://matrix.home.esquilax.dev/AbCd1234", article.pdfMxcUri)
        assertEquals(3, article.remoteCardProfiles.size)

        assertArrayEquals(e39Bytes, article.selectCardFor(DripfeedCardDisplayProfile.E39_400X234)?.bytes)
        assertArrayEquals(cpBytes, article.selectCardFor(DripfeedCardDisplayProfile.CARDPUTER_320X170)?.bytes)
        assertArrayEquals(srtBytes, article.selectCardFor(DripfeedCardDisplayProfile.SURFACE_RT_1366X768)?.bytes)
    }

    @Test
    fun parsesV1SingleProfileFallback() {
        val bytes = "v1-rc-bytes".toByteArray()
        val raw = json.parseToJsonElement(
            """
            {
              "msgtype": "m.notice",
              "body": "[Ars] Legacy Card\nSummary line\nhttps://ars.example/1",
              "dev.esquilax.dripfeed.article": {
                "article_id": 7,
                "source": "Ars",
                "canonical_url": "https://ars.example/1"
              },
              "dev.esquilax.dripfeed.remote_card": {
                "schema_version": 1,
                "profile": "E39_400X234",
                "width_px": 400,
                "height_px": 234,
                "payload_b64": "${Base64.getEncoder().encodeToString(bytes)}"
              }
            }
            """.trimIndent()
        ).jsonObject

        val article = DripfeedMatrixEventParser.parseArticleMessage(
            raw = raw,
            accountId = MatrixAccountId("acc"),
            roomId = RoomId("!r:local"),
            roomName = "News",
            eventId = EventId("\$ev_7"),
            originTimestampMs = 100L,
        )

        assertNotNull(article)
        assertEquals(DripfeedPdfMode.ON_DEMAND, article!!.pdfMode)
        assertNull(article.pdfMxcUri)
        assertArrayEquals(bytes, article.selectCardFor(DripfeedCardDisplayProfile.CARDPUTER_320X170)?.bytes)
    }

    @Test
    fun parsesRpcResultsForReaderCommentsPdfAndErrors() {
        val readerRaw = json.parseToJsonElement(
            """
            {
              "request_id": "req-1",
              "op": "reader",
              "ok": true,
              "article_id": 42,
              "reader": {
                "articleId": 42,
                "title": "Clean Story",
                "byline": "Jane Doe",
                "sourceUrl": "https://example.com/story",
                "paragraphs": ["Para 1", "Para 2"],
                "wordCount": 120,
                "fetchedAtEpochMs": 1797683500000
              },
              "m.relates_to": { "rel_type": "m.reference", "event_id": "${'$'}ev_42" }
            }
            """.trimIndent()
        ).jsonObject

        val readerRes = DripfeedMatrixEventParser.parseRpcResult(readerRaw, EventId("\$res_1"), 1000L)
        assertNotNull(readerRes)
        assertTrue(readerRes!!.ok)
        assertEquals(EventId("\$ev_42"), readerRes.targetEventId)
        assertEquals(listOf("Para 1", "Para 2"), readerRes.reader?.paragraphs)

        val pdfRaw = json.parseToJsonElement(
            """
            {
              "request_id": "req-2",
              "op": "pdf",
              "ok": true,
              "article_id": 42,
              "pdf_mxc_uri": "mxc://home/pdf99",
              "filename": "clean-story-42.pdf",
              "layout": "compact",
              "include_comments": true,
              "cached": true,
              "m.relates_to": { "rel_type": "m.reference", "event_id": "${'$'}ev_42" }
            }
            """.trimIndent()
        ).jsonObject

        val pdfRes = DripfeedMatrixEventParser.parseRpcResult(pdfRaw, EventId("\$res_2"), 2000L)!!
        assertEquals("mxc://home/pdf99", pdfRes.pdfMxcUri)
        assertEquals("clean-story-42.pdf", pdfRes.pdfFilename)
        assertTrue(pdfRes.pdfIncludesComments)
        assertTrue(pdfRes.pdfCached)

        val errRaw = json.parseToJsonElement(
            """
            {
              "request_id": "req-3",
              "op": "pdf",
              "ok": false,
              "error": "Article not found"
            }
            """.trimIndent()
        ).jsonObject
        val errRes = DripfeedMatrixEventParser.parseRpcResult(errRaw, EventId("\$res_3"), 3000L)!!
        assertFalse(errRes.ok)
        assertEquals("Article not found", errRes.error)

        val outgoing = DripfeedMatrixEventParser.buildRpcContent(
            requestId = "req-out",
            op = "pdf",
            targetEventId = EventId("\$ev_42"),
            args = mapOf("layout" to JsonPrimitive("compact")),
        )
        assertEquals("req-out", outgoing["request_id"]!!.jsonPrimitive.content)
        assertEquals("pdf", outgoing["op"]!!.jsonPrimitive.content)
        assertEquals("compact", outgoing["args"]!!.jsonObject["layout"]!!.jsonPrimitive.content)
        assertEquals("\$ev_42", outgoing["m.relates_to"]!!.jsonObject["event_id"]!!.jsonPrimitive.content)
    }

    @Test
    fun newsreaderConfigPersistsAndReloadsViaKonfHocon() {
        val file = Files.createTempFile("newsreader-cfg", ".conf").toFile()
        try {
            val cfg = Config { addSpec(E39Config) }
            assertEquals("", cfg[E39Config.NewsreaderConfig.matrixAccountId])
            assertTrue(cfg[E39Config.NewsreaderConfig.roomIds].isEmpty())
            assertEquals(E39Config.NewsreaderConfig.PdfLayout.COMPACT, cfg[E39Config.NewsreaderConfig.pdfLayout])
            assertFalse(cfg[E39Config.NewsreaderConfig.includeHnCommentsInPdf])
            assertTrue(cfg[E39Config.NewsreaderConfig.prefetchPdfsOnWifi])
            assertFalse(cfg[E39Config.NewsreaderConfig.autoMarkDoneOnDetailsView])

            cfg[E39Config.NewsreaderConfig.matrixAccountId] = "stefan_home"
            cfg[E39Config.NewsreaderConfig.roomIds] = listOf("!news1:home", "!news2:home")
            cfg[E39Config.NewsreaderConfig.pdfLayout] = E39Config.NewsreaderConfig.PdfLayout.STANDARD
            cfg[E39Config.NewsreaderConfig.includeHnCommentsInPdf] = true
            cfg[E39Config.NewsreaderConfig.prefetchPdfsOnWifi] = false
            cfg[E39Config.NewsreaderConfig.autoMarkDoneOnDetailsView] = true
            cfg.toHocon.toFile(file)

            val reloaded = Config { addSpec(E39Config) }.from.hocon.file(file)
            assertEquals("stefan_home", reloaded[E39Config.NewsreaderConfig.matrixAccountId])
            assertEquals(listOf("!news1:home", "!news2:home"), reloaded[E39Config.NewsreaderConfig.roomIds])
            assertEquals(E39Config.NewsreaderConfig.PdfLayout.STANDARD, reloaded[E39Config.NewsreaderConfig.pdfLayout])
            assertTrue(reloaded[E39Config.NewsreaderConfig.includeHnCommentsInPdf])
            assertFalse(reloaded[E39Config.NewsreaderConfig.prefetchPdfsOnWifi])
            assertTrue(reloaded[E39Config.NewsreaderConfig.autoMarkDoneOnDetailsView])
        } finally {
            file.delete()
        }
    }

    @Test
    fun parsesPayloadMxcUriForLargeRemoteCards() {
        val raw = json.parseToJsonElement(
            """
            {
              "msgtype": "m.notice",
              "body": "42 Maple Grove Rd — $789,900",
              "dev.esquilax.dripfeed.article": {
                "article_id": 77,
                "feed_id": "kanata_redfin",
                "source": "Redfin Kanata",
                "canonical_url": "https://www.redfin.ca/on/ottawa/42-maple-grove-rd",
                "published_at_ms": 1797683400000
              },
              "dev.esquilax.dripfeed.remote_card": {
                "schema_version": 2,
                "mime": "application/vnd.androidx.remotecompose+bin",
                "default_profile": "E39_400X234",
                "actions": ["matrix:react", "dripfeed:view_more"],
                "profiles": {
                  "E39_400X234": {
                    "width_px": 400,
                    "height_px": 234,
                    "size_bytes": 72400,
                    "payload_mxc_uri": "mxc://matrix.home.esquilax.dev/LargePhotoCardE39"
                  },
                  "CARDPUTER_320X170": {
                    "width_px": 320,
                    "height_px": 170,
                    "size_bytes": 48120,
                    "payload_mxc_uri": "mxc://matrix.home.esquilax.dev/LargePhotoCardCp"
                  }
                }
              }
            }
            """.trimIndent()
        ).jsonObject

        val article = DripfeedMatrixEventParser.parseArticleMessage(
            raw = raw,
            accountId = MatrixAccountId("stefan_home"),
            roomId = RoomId("!kanata:home"),
            roomName = "Kanata Real Estate",
            eventId = EventId("\$ev_77"),
            originTimestampMs = 1797683405000L,
        )

        assertNotNull(article)
        val e39 = article!!.selectCardFor(DripfeedCardDisplayProfile.E39_400X234)
        assertNotNull(e39)
        assertFalse(e39!!.hasInlineBytes)
        assertEquals("mxc://matrix.home.esquilax.dev/LargePhotoCardE39", e39.payloadMxcUri)
        assertEquals(72400, e39.sizeBytes)

        val cp = article.selectCardFor(DripfeedCardDisplayProfile.CARDPUTER_320X170)
        assertNotNull(cp)
        assertEquals("mxc://matrix.home.esquilax.dev/LargePhotoCardCp", cp!!.payloadMxcUri)
    }

    @Test
    fun parsesOptionalGenericLocationMetadataIntoMapPoint() {
        val rawLocationObj = json.parseToJsonElement(
            """
            {
              "msgtype": "m.notice",
              "body": "42 Maple Grove Rd — $789,900",
              "dev.esquilax.dripfeed.article": {
                "article_id": 88,
                "source": "Redfin Kanata",
                "location": {
                  "lat": 45.3189,
                  "lon": -75.9156,
                  "label": "42 Maple Grove Rd",
                  "subtitle": "$789,900 · Price Drop -$35k",
                  "address": "42 Maple Grove Rd, Kanata, ON"
                }
              }
            }
            """.trimIndent()
        ).jsonObject

        val withLoc = DripfeedMatrixEventParser.parseArticleMessage(
            raw = rawLocationObj,
            accountId = MatrixAccountId("stefan_home"),
            roomId = RoomId("!kanata:home"),
            roomName = "Kanata",
            eventId = EventId("\$ev_88"),
            originTimestampMs = 1000L,
        )
        assertNotNull(withLoc?.mapPoint)
        assertEquals(45.3189, withLoc!!.mapPoint!!.lat!!, 1e-6)
        assertEquals(-75.9156, withLoc.mapPoint!!.lon!!, 1e-6)
        assertEquals("42 Maple Grove Rd", withLoc.mapPoint!!.label)
        assertEquals("\$789,900 · Price Drop -\$35k", withLoc.mapPoint!!.subtitle)

        val rawGeoUri = json.parseToJsonElement(
            """
            {
              "msgtype": "m.notice",
              "body": "Pickup Locker",
              "dev.esquilax.dripfeed.article": {
                "article_id": 89,
                "source": "Deliveries",
                "geo_uri": "geo:45.4215,-75.6972?q=Parliament+Locker"
              }
            }
            """.trimIndent()
        ).jsonObject

        val withGeo = DripfeedMatrixEventParser.parseArticleMessage(
            raw = rawGeoUri,
            accountId = MatrixAccountId("stefan_home"),
            roomId = RoomId("!pkg:home"),
            roomName = "Deliveries",
            eventId = EventId("\$ev_89"),
            originTimestampMs = 2000L,
        )
        assertNotNull(withGeo?.mapPoint)
        assertEquals(45.4215, withGeo!!.mapPoint!!.lat!!, 1e-6)
        assertEquals(-75.6972, withGeo.mapPoint!!.lon!!, 1e-6)
        assertEquals("Parliament Locker", withGeo.mapPoint!!.label)
    }
}
