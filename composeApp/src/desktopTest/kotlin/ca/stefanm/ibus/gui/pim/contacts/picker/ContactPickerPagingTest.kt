package ca.stefanm.ibus.gui.pim.contacts.picker

import ca.stefanm.ibus.gui.pim.contacts.repo.FakeContactsRepository
import ca.stefanm.ibus.gui.pim.contacts.repo.api.ContactRecipientSuggestions
import ca.stefanm.ibus.gui.pim.email.repo.FakeMailRepository
import ca.stefanm.ibus.gui.pim.email.repo.MailAddress
import ca.stefanm.ibus.gui.pim.email.repo.api.FakeMailSenders
import ca.stefanm.ibus.gui.pim.email.repo.api.RecentCorrespondents
import ca.stefanm.ibus.gui.pim.email.repo.api.Recipient
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.Timeout

internal class ContactPickerPagingTest {

    @get:Rule
    val timeout: Timeout = Timeout.seconds(30)

    private fun recipient(index: Int, initial: Char = 'A', recent: Boolean = false) = Recipient(
        address = MailAddress("Person $index", "person$index@example.com"),
        detail = if (recent) "Recent" else "Members",
        recent = recent,
        initial = if (recent) null else initial,
    )

    @Test
    fun emptyAndSinglePage() {
        val empty = ContactPickerScreen.pageOf(emptyList(), 0)
        assertTrue(empty.recipients.isEmpty())
        assertFalse(empty.isPaged)
        assertEquals("", empty.rangeLabel)

        val exact = ContactPickerScreen.pageOf((1..50).map { recipient(it) }, 0)
        assertEquals(50, exact.recipients.size)
        assertFalse(exact.hasPrevious)
        assertFalse(exact.hasMore)
        assertFalse(exact.isPaged)
        assertEquals("", exact.rangeLabel)
    }

    @Test
    fun exactMultipleOfPageSize() {
        val all = (1..100).map { recipient(it) }
        val first = ContactPickerScreen.pageOf(all, 0)
        assertTrue(first.isPaged)
        assertFalse(first.hasPrevious)
        assertTrue(first.hasMore)
        assertEquals(50, first.remaining)
        assertEquals("1–50 of 100", first.rangeLabel)

        val second = ContactPickerScreen.pageOf(all, first.nextOffset)
        assertTrue(second.isPaged)
        assertTrue(second.hasPrevious)
        assertFalse(second.hasMore)
        assertEquals(0, second.remaining)
        assertEquals(0, second.previousOffset)
        assertEquals("51–100 of 100", second.rangeLabel)
    }

    @Test
    fun walksSampleDataAndJumpsByLetter() = runBlocking {
        val contacts = FakeContactsRepository()
        val mail = FakeMailRepository()
        val suggestions = ContactRecipientSuggestions(contacts, RecentCorrespondents(mail, FakeMailSenders(mail)))
        val all = suggestions.suggest(limit = Int.MAX_VALUE).recipients

        // Walk forward 50 at a time until the end.
        val seen = mutableListOf<Recipient>()
        var offset = 0
        var pages = 0
        while (true) {
            val page = ContactPickerScreen.pageOf(all, offset)
            assertEquals(offset, page.offset)
            assertEquals(offset > 0, page.hasPrevious)
            seen += page.recipients
            pages++
            if (!page.hasMore) {
                assertEquals("Jon Young", page.recipients.last().address.name)
                break
            }
            assertEquals(ContactPickerScreen.PAGE_SIZE, page.recipients.size)
            offset = page.nextOffset
        }
        assertEquals(all, seen)
        assertTrue("Expected multiple pages of 50", pages >= 5)

        // Walk back to the start.
        while (offset > 0) {
            offset = ContactPickerScreen.pageOf(all, offset).previousOffset
        }
        assertEquals(0, offset)

        // A–Z index excludes recents and jumps straight to each letter's first contact.
        val firstPage = ContactPickerScreen.pageOf(all, 0)
        assertTrue(firstPage.recentCount > 0)
        assertEquals('A', firstPage.initials.first().letter)
        assertEquals(firstPage.recentCount, firstPage.initials.first().offset)
        assertEquals(('A'..'Y').toList(), firstPage.initials.map { it.letter })

        val k = firstPage.initials.first { it.letter == 'K' }
        val kPage = ContactPickerScreen.pageOf(all, k.offset)
        assertEquals("Alex Klein", kPage.recipients.first().address.name)
        assertTrue(kPage.hasPrevious)
        assertTrue(kPage.hasMore)
        // Stepping back from a letter-aligned offset clamps cleanly at 0.
        var back = kPage.offset
        while (back > 0) back = ContactPickerScreen.pageOf(all, back).previousOffset
        assertEquals(0, back)

        val y = firstPage.initials.first { it.letter == 'Y' }
        val yPage = ContactPickerScreen.pageOf(all, y.offset)
        assertEquals("Alex Young", yPage.recipients.first().address.name)
        assertEquals("Jon Young", yPage.recipients.last().address.name)
        assertFalse(yPage.hasMore)

        // Out-of-range requested offset clamps to the last page.
        val clamped = ContactPickerScreen.pageOf(all, 9999)
        assertEquals("Jon Young", clamped.recipients.last().address.name)
        assertFalse(clamped.hasMore)
    }
}
