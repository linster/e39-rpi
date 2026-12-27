package ca.stefanm.ibus.gui.apps.music.views

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

internal class MusicLibraryFilterTest {

    private fun nav(label: String) = LibraryRow.Navigate(label, LibraryLocation.Albums(label))

    @Test
    fun `filterRows matches case-insensitively preserves order and emits placeholder on empty match`() {
        val rows = listOf(
            nav("Boards of Canada"),
            nav("Daft Punk"),
            nav("Kraftwerk"),
            nav("Pink Floyd"),
        )

        assertEquals(rows, MusicLibraryFilter.filterRows(rows, "   "))

        val filtered = MusicLibraryFilter.filterRows(rows, "aft")
        assertEquals(listOf("Daft Punk", "Kraftwerk"), filtered.map { it.label })

        val upperFiltered = MusicLibraryFilter.filterRows(rows, "KRAFT")
        assertEquals(listOf("Kraftwerk"), upperFiltered.map { it.label })

        val empty = MusicLibraryFilter.filterRows(rows, "zzzz")
        assertEquals(1, empty.size)
        assertTrue(empty.single() is LibraryRow.Info)
        assertTrue(empty.single().label.contains("zzzz"))
    }

    @Test
    fun `initialBucket normalizes diacritics and groups digits or symbols under hash`() {
        assertEquals("A", MusicLibraryFilter.initialBucket("Aphex Twin"))
        assertEquals("E", MusicLibraryFilter.initialBucket("Édith Piaf"))
        assertEquals("B", MusicLibraryFilter.initialBucket("  boards of canada"))
        assertEquals("#", MusicLibraryFilter.initialBucket("2Pac"))
        assertEquals("#", MusicLibraryFilter.initialBucket("!!!"))
        assertEquals("#", MusicLibraryFilter.initialBucket(""))
    }

    @Test
    fun `buildAlphabetBuckets orders hash before A-Z computes counts and firstRowIndex accurately`() {
        val rows = listOf(
            nav("21 Pilots"),
            nav("Boards of Canada"),
            nav("Burial"),
            nav("Daft Punk"),
            nav("Édith Piaf"),
            LibraryRow.Info("ignored info"),
            nav("Kraftwerk"),
        )

        val buckets = MusicLibraryFilter.buildAlphabetBuckets(rows)
        assertEquals(listOf("#", "B", "D", "E", "K"), buckets.map { it.letter })
        assertEquals(AlphabetJumpBucket("#", firstRowIndex = 0, count = 1), buckets[0])
        assertEquals(AlphabetJumpBucket("B", firstRowIndex = 1, count = 2), buckets[1])
        assertEquals(AlphabetJumpBucket("D", firstRowIndex = 3, count = 1), buckets[2])
        assertEquals(AlphabetJumpBucket("E", firstRowIndex = 4, count = 1), buckets[3])
        assertEquals(AlphabetJumpBucket("K", firstRowIndex = 6, count = 1), buckets[4])
        assertEquals("B (2)", buckets[1].menuLabel())
    }

    @Test
    fun `formatHeaderTitle appends query and match count or active jump letter`() {
        val rows = listOf(nav("Daft Punk"))
        assertEquals("Artists", MusicLibraryFilter.formatHeaderTitle("Artists", "", rows))
        assertEquals("Artists · K+", MusicLibraryFilter.formatHeaderTitle("Artists", "", rows, jumpLetter = "K"))
        assertEquals("Artists: \"daft\" (1)", MusicLibraryFilter.formatHeaderTitle("Artists", " daft ", rows, jumpLetter = "K"))

        val noMatches = listOf(LibraryRow.Info("No matches for \"xyz\""))
        assertEquals("Artists: \"xyz\" (0)", MusicLibraryFilter.formatHeaderTitle("Artists", "xyz", noMatches))
    }
}
