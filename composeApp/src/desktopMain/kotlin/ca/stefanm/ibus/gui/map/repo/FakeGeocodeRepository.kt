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
 * (map-ottawa-20261116T150536Z), for the sample contacts' addresses
 * (FakeContactsRepository), sent as the HMI sends them: one line of free text.
 *
 * It doesn't parse addresses (that's the backend's job): a query it has no
 * recording for has no candidates, as an address that isn't on the map.
 * The recorded answers were the same with and without a position, so [near]
 * doesn't change them; a structured address isn't looked at.
 *
 * - "240 McLeod St, Ottawa ON K2P 2R1, Canada" (Anna Kowalski; the Canadian
 *   Museum of Nature): the address first, then other McLeods.
 * - "380 Sussex Dr, Ottawa ON K1N 9N4, Canada" (the National Gallery of
 *   Canada): two exact addresses, in Ottawa and in Gatineau, then streets.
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
                Candidate("240 McLeod Street, Ottawa", LatLng(45.41279, -75.68874), Precision.ADDRESS, 223.9,
                    "McLeod Street", "240", "Ottawa", ""),
                Candidate("McLeod Street, Ottawa", LatLng(45.40816, -75.70155), Precision.STREET, 197.0,
                    "McLeod Street", "", "Ottawa", ""),
                Candidate("240 McLeod Road, Mcnab/braeside", LatLng(45.39420, -76.54578), Precision.INTERPOLATED, 68.8,
                    "McLeod Road", "240", "Mcnab/braeside", ""),
                Candidate("Chemin du Lac-McLeod, Val-des-Monts", LatLng(45.77416, -75.67568), Precision.STREET, 58.1,
                    "Chemin du Lac-McLeod", "", "Val-des-Monts", ""),
                Candidate("Chemin McLeod, Kazabazua", LatLng(45.95900, -76.12968), Precision.STREET, 53.7,
                    "Chemin McLeod", "", "Kazabazua", ""),
            ),
            "380 Sussex Dr, Ottawa ON K1N 9N4, Canada" to listOf(
                Candidate("380 Sussex Drive, Ottawa", LatLng(45.42954, -75.69881), Precision.ADDRESS, 231.7,
                    "Sussex Drive", "380", "Ottawa", "K1N 9N4"),
                Candidate("380 Sussex Drive, Gatineau", LatLng(45.43008, -75.69766), Precision.ADDRESS, 216.0,
                    "Sussex Drive", "380", "Gatineau", ""),
                Candidate("Sussex Drive, Gatineau", LatLng(45.43492, -75.70004), Precision.STREET, 185.9,
                    "Sussex Drive", "", "Gatineau", ""),
                Candidate("promenade Sussex, Ottawa", LatLng(45.42895, -75.69606), Precision.STREET, 159.1,
                    "promenade Sussex", "", "Ottawa", ""),
                Candidate("Sussex Street, Carleton Place", LatLng(45.14071, -76.14027), Precision.STREET, 68.6,
                    "Sussex Street", "", "Carleton Place", ""),
            ),
        ).mapKeys { key(it.key) }
    }
}
