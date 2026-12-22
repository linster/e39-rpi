package ca.stefanm.ibus.gui.apps.newsreader

import de.connect2x.trixnity.core.model.EventId
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class FakeMatrixNewsreaderRepositoryTest {

    @Test
    fun fakeRepositoryServesArticlesRpcsReactionsAndValidPdfBytes() = runBlocking {
        val repo = FakeMatrixNewsreaderRepository()
        val initial = repo.observeUnreadArticles().first()
        assertEquals(4, initial.size)

        // Verify photo-carousel sample card serves mxc:// .rc payload via downloadMxcToFile
        val listing = initial.first { it.articleId == 104L }
        val cpPayload = listing.selectCardFor(DripfeedCardDisplayProfile.CARDPUTER_320X170)!!
        assertTrue(cpPayload.payloadMxcUri!!.startsWith("mxc://"))
        val tmpRc = Files.createTempFile("fake-newsreader", ".rc").toFile()
        try {
            val rcFile = repo.downloadMxcToFile(listing.accountId, cpPayload.payloadMxcUri!!, tmpRc).getOrThrow()
            assertTrue(rcFile.length() > 1000L)
        } finally {
            tmpRc.delete()
        }

        val art2 = initial.first { it.articleId == 102L }
        val reqId = repo.sendCardRpc(
            accountId = art2.accountId,
            roomId = art2.roomId,
            op = "pdf",
            targetEventId = art2.eventId,
            args = mapOf("layout" to JsonPrimitive("compact")),
        ).getOrThrow()

        val rpcResults = repo.observeRpcResults(art2.accountId, art2.roomId, art2.eventId).first()
        val pdfRes = rpcResults.first { it.requestId == reqId }
        assertTrue(pdfRes.ok)
        assertTrue(pdfRes.pdfMxcUri!!.startsWith("mxc://"))

        val tmpPdf = Files.createTempFile("fake-newsreader", ".pdf").toFile()
        try {
            val file = repo.downloadMxcToFile(art2.accountId, pdfRes.pdfMxcUri!!, tmpPdf).getOrThrow()
            val text = file.readText()
            assertTrue(text.startsWith("%PDF-1.4"))
            assertTrue(text.contains("%%EOF"))
            assertTrue(text.contains("xref"))
        } finally {
            tmpPdf.delete()
        }

        // Sending dismiss reaction removes article from unread flow
        repo.sendReaction(art2.accountId, art2.roomId, art2.eventId, DripfeedMatrixActions.REACT_DISMISS).getOrThrow()
        assertEquals(3, repo.observeUnreadArticles().first().size)
    }
}
