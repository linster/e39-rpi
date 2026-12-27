package ca.stefanm.ibus.gui.apps.music.views

import ca.stefanm.ibus.gui.apps.music.repo.FakeMpdRepository
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

internal class MusicLibraryFilterTest {

    private fun nav(label: String) = LibraryRow.Navigate(label, LibraryLocation.Albums(label))

    @Test
    fun `loadLocation delegates Artists and Albums search to MpdRepository searchSongs`() = runBlocking {
        val repo = FakeMpdRepository()

        val artists = MusicLibraryScreen.loadLocation(repo, LibraryLocation.Artists, query = "aft")
        assertEquals(listOf("Daft Punk", "Kraftwerk"), artists.rows.map { it.label })

        val upperArtists = MusicLibraryScreen.loadLocation(repo, LibraryLocation.Artists, query = "KRAFT")
        assertEquals(listOf("Kraftwerk"), upperArtists.rows.map { it.label })

        val emptyArtists = MusicLibraryScreen.loadLocation(repo, LibraryLocation.Artists, query = "zzzz")
        assertEquals(1, emptyArtists.rows.size)
        assertTrue(emptyArtists.rows.single() is LibraryRow.Info)
        assertTrue(emptyArtists.rows.single().label.contains("zzzz"))

        val albums = MusicLibraryScreen.loadLocation(repo, LibraryLocation.Albums(artist = null), query = "auto")
        assertEquals(listOf("Autobahn"), albums.rows.map { it.label })

        val artistAlbums = MusicLibraryScreen.loadLocation(repo, LibraryLocation.Albums(artist = "Daft Punk"), query = "disc")
        assertEquals(listOf("Discovery"), artistAlbums.rows.map { it.label })
    }

    @Test
    fun `loadLocation SearchResults groups matching artists, albums, and tracks via MPD search any`() = runBlocking {
        val repo = FakeMpdRepository()

        // Query matching an artist, album, and tracks ("Autobahn" is both an album and track by Kraftwerk).
        val autobahn = MusicLibraryScreen.loadLocation(repo, LibraryLocation.SearchResults("autobahn"))
        assertTrue(autobahn.rows.any { it is LibraryRow.Navigate && it.label == "[Album] Autobahn" })
        assertTrue(autobahn.rows.any { it is LibraryRow.SongRow && it.label.contains("Autobahn") })
        assertTrue(autobahn.playableUris.isNotEmpty())

        // Query matching an artist ("daft") includes [Artist] Daft Punk + matching songs.
        val daft = MusicLibraryScreen.loadLocation(repo, LibraryLocation.SearchResults("daft"))
        assertTrue(daft.rows.any { it is LibraryRow.Navigate && it.label == "[Artist] Daft Punk" })
        assertTrue(daft.rows.any { it is LibraryRow.SongRow })

        // Query with no matches emits a single Info placeholder and empty playableUris.
        val empty = MusicLibraryScreen.loadLocation(repo, LibraryLocation.SearchResults("zzzz"))
        assertEquals(1, empty.rows.size)
        assertTrue(empty.rows.single() is LibraryRow.Info)
        assertTrue(empty.playableUris.isEmpty())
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
