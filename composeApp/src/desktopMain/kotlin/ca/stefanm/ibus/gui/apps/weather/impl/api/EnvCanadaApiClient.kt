package ca.stefanm.ibus.gui.apps.weather.impl.api

import ca.stefanm.ibus.lib.logging.Logger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.charset.StandardCharsets
import java.time.Duration
import javax.inject.Inject

/**
 * HTTP client for Environment and Climate Change Canada's OGC API Features endpoints
 * (`https://api.weather.gc.ca/collections/citypageweather-realtime/...`) (#171).
 */
interface EnvCanadaApiClient {
    suspend fun fetchCityJson(siteId: String, lang: String = "en"): Result<String>
    suspend fun fetchCityDirectoryJson(lang: String = "en", bbox: String? = null): Result<String>
}

class HttpEnvCanadaApiClient @Inject constructor(
    private val logger: Logger,
) : EnvCanadaApiClient {

    companion object {
        const val TAG = "EnvCanadaApiClient"
        const val BASE_URL = "https://api.weather.gc.ca/collections/citypageweather-realtime/items"
        const val USER_AGENT = "e39-rpi-hmi/1.0 (Environment Canada Weather)"
    }

    private val client: HttpClient = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(10))
        .followRedirects(HttpClient.Redirect.NORMAL)
        .build()

    override suspend fun fetchCityJson(siteId: String, lang: String): Result<String> {
        val encoded = URLEncoder.encode(siteId.trim(), StandardCharsets.UTF_8)
        val url = "$BASE_URL/$encoded?f=json&lang=$lang"
        return get(url)
    }

    override suspend fun fetchCityDirectoryJson(lang: String, bbox: String?): Result<String> {
        val safeLang = if (lang.equals("fr", ignoreCase = true)) "fr" else "en"
        val bboxParam = bbox?.let { "&bbox=$it" }.orEmpty()
        // ECCC's OGC API requires localized dot-notation for `properties` (bare `identifier,name,region`
        // returns HTTP 400); feature `id` (e.g. "on-118") and `geometry` are always returned.
        val url = "$BASE_URL?f=json&lang=$safeLang&limit=1000&properties=name.$safeLang,region.$safeLang$bboxParam"
        return get(url)
    }

    private suspend fun get(url: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val req = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .timeout(Duration.ofSeconds(15))
                .header("Accept", "application/geo+json, application/json")
                .header("User-Agent", USER_AGENT)
                .GET()
                .build()
            val resp = client.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
            check(resp.statusCode() in 200..299) {
                "HTTP ${resp.statusCode()} from $url"
            }
            resp.body()
        }.onFailure { err ->
            logger.w(TAG, "GET $url failed: ${err.message}")
        }
    }
}
