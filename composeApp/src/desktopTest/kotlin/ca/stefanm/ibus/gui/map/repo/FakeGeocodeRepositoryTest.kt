package ca.stefanm.ibus.gui.map.repo

import ca.stefanm.ibus.gui.map.repo.GeocodeRepository.Precision
import com.javadocmd.simplelatlng.LatLng
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The recorded answers the screens and UI tests rely on. */
class FakeGeocodeRepositoryTest {

    private val fake = FakeGeocodeRepository()

    private fun labels(query: String, near: LatLng? = null, limit: Int = GeocodeRepository.DEFAULT_LIMIT) =
        runBlocking { fake.geocode(query, near = near, limit = limit).getOrThrow() }.map { it.label to it.precision }

    /** As FakeContactsRepository formats Anna Kowalski's address (the Canadian Museum of Nature's). */
    private val anna = "240 McLeod St, Ottawa ON K2P 2R1, Canada"

    /** The National Gallery of Canada's, as FakeContactsRepository has it. */
    private val gallery = "380 Sussex Dr, Ottawa ON K1N 9N4, Canada"

    @Test
    fun annasAddressIsTheAddressFirst() {
        val c = labels(anna)
        assertEquals(2, c.size)
        assertEquals("240 McLeod Street, Ottawa" to Precision.ADDRESS, c[0])
        assertEquals("McLeod Street, Ottawa" to Precision.STREET, c[1])
    }

    @Test
    fun theGalleryIsOttawaOnly() {
        val c = labels(gallery)
        assertEquals(
            listOf(
                "380 Sussex Drive, Ottawa" to Precision.ADDRESS,
                "Sussex Drive, Ottawa" to Precision.STREET,
                "promenade Sussex, Ottawa" to Precision.STREET,
            ),
            c,
        )
    }

    @Test
    fun spacingAndCaseDontMatterButTheTextDoes() {
        assertEquals(labels(anna), labels("  240 MCLEOD st,   Ottawa ON K2P 2R1, canada "))
        // No parsing: other spellings of the same address aren't recorded.
        assertEquals(emptyList<Pair<String, Precision>>(), labels("240 McLeod Street, Ottawa"))
    }

    @Test
    fun thePositionAndLimit() {
        assertEquals(labels(anna), labels(anna, near = LatLng(45.3088, -75.8987)))
        assertEquals(1, labels(anna, limit = 1).size)
    }

    @Test
    fun anythingElseIsNoCandidates() {
        assertEquals(emptyList<Pair<String, Precision>>(), labels("9 Jasper Ave, Edmonton AB T5J 0A1, Canada"))
    }

    @Test
    fun nothingToLookUpIsInvalidArgument() {
        val e = runBlocking { fake.geocode() }.exceptionOrNull()
        assertTrue(e.toString(), e is MapsBackendException.InvalidArgument)
    }

    @Test
    fun noGeocodingData() {
        fake.noGeocodingData = true
        val e = runBlocking { fake.geocode(anna) }.exceptionOrNull()
        assertTrue(e.toString(), e is GeocodeRepository.NoGeocodingData)
    }
}
