package ca.stefanm.ibus.gui.map.repo

import ca.stefanm.ibus.gui.map.repo.GeocodeRepository.Address
import ca.stefanm.ibus.gui.map.repo.GeocodeRepository.Candidate
import ca.stefanm.ibus.gui.map.repo.GeocodeRepository.Precision
import com.javadocmd.simplelatlng.LatLng
import javax.inject.Inject

/**
 * Geocoding for working on the screens and for the UI tests without a maps
 * backend (E39Config.MapConfig.Geocode.useFakeData): it plays back the maps
 * backend's answers, recorded from its GeocodeService on the pinned map
 * (map-ottawa-20261206T205605Z, with libpostal base data, e39-rpi-maps#9),
 * for the sample contacts' addresses (FakeContactsRepository).
 *
 * It doesn't parse addresses (that's the backend's job): a query it has no
 * recording for has no candidates, as an address that isn't on the map.
 * The recorded answers were the same with and without a position, so [near]
 * doesn't change them; a structured address isn't looked at.
 *
 * - "240 McLeod St, Ottawa ON K2P 2R1, Canada" (Anna Kowalski; the Canadian
 *   Museum of Nature): the address first, then the street in Ottawa.
 * - "380 Sussex Dr, Ottawa ON K1N 9N4, Canada" (the National Gallery of
 *   Canada): the address in Ottawa, then Sussex Drive and promenade Sussex.
 *
 * [noGeocodingData] makes it fail as a map without geocoding data does.
 */
class FakeGeocodeRepository @Inject constructor() : GeocodeRepository {

    @Volatile
    var noGeocodingData = false

    override suspend fun geocode(query: String, address: Address?, near: LatLng?, limit: Int): Result<List<Candidate>> =
        runCatching {
            if (noGeocodingData) throw GeocodeRepository.NoGeocodingData("this map has no geocoding data (sample)")
            if (query.isBlank() && (address == null || address.isEmpty)) {
                throw MapsBackendException.InvalidArgument("give a query or an address", null)
            }
            (RECORDED[key(query)] ?: emptyList()).take(if (limit <= 0) GeocodeRepository.DEFAULT_LIMIT else limit)
        }

    companion object {
        /** Spacing and case don't matter. */
        private fun key(query: String) = query.trim().split(Regex("\\s+")).joinToString(" ").lowercase()

        private val RECORDED: Map<String, List<Candidate>> = mapOf(
            "240 McLeod St, Ottawa ON K2P 2R1, Canada" to listOf(
                Candidate("240 McLeod Street, Ottawa", LatLng(45.41279, -75.68874), Precision.ADDRESS, 228.9,
                    "McLeod Street", "240", "Ottawa", ""),
                Candidate("McLeod Street, Ottawa", LatLng(45.40816, -75.70155), Precision.STREET, 202.0,
                    "McLeod Street", "", "Ottawa", ""),
            ),
            "380 Sussex Dr, Ottawa ON K1N 9N4, Canada" to listOf(
                Candidate("380 Sussex Drive, Ottawa", LatLng(45.43008, -75.69766), Precision.ADDRESS, 227.6,
                    "Sussex Drive", "380", "Ottawa", ""),
                Candidate("Sussex Drive, Ottawa", LatLng(45.43492, -75.70004), Precision.STREET, 195.9,
                    "Sussex Drive", "", "Ottawa", ""),
                Candidate("promenade Sussex, Ottawa", LatLng(45.42895, -75.69606), Precision.STREET, 164.1,
                    "promenade Sussex", "", "Ottawa", ""),
            ),
        ).mapKeys { key(it.key) }
    }
}
