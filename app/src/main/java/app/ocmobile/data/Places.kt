package app.ocmobile.data

import app.ocmobile.api.OcJson
import app.ocmobile.api.arr
import app.ocmobile.api.obj
import app.ocmobile.api.str
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Turns addresses, neighborhoods and landmarks into coordinates (and back).
 *
 * With a Google Maps API key (Settings -> Phone tools -> Google Maps API key) it uses the
 * Geocoding API and the Places API (New, places:searchText), both REST calls. Without a key,
 * or if Google returns nothing, it falls back to OpenStreetMap's Nominatim, which needs no key.
 * Everything is optional: the SIU bus tools still work with the phone's GPS or given coordinates.
 */
object Places {
    private const val CENTER_LAT = -5.0907
    private const val CENTER_LNG = -42.8105
    private const val UA = "ElianeMobile/1.0 (Android; Teresina bus assistant)"

    data class Place(val name: String, val address: String, val lat: Double, val lng: Double)

    private val http = OkHttpClient.Builder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(7, TimeUnit.SECONDS)
        .callTimeout(8, TimeUnit.SECONDS)
        .build()

    // Place lookups repeat a lot ("Santa Maria", "Fripisa", "INSS"): cache a day,
    // and answer the best-known Teresina landmarks instantly with no network.
    private val cache = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, Place>>()
    private val known = listOf(
        listOf("santa maria") to Place("Santa Maria", "Santa Maria, Teresina - PI", -4.9890498, -42.8376268),
        listOf("monte verde") to Place("Monte Verde", "Monte Verde, Teresina - PI", -4.9936041, -42.8203297),
        listOf("fripisa", "praca do fripisa", "praca rio branco") to
            Place("Praça do Fripisa", "Centro, Teresina - PI", -5.087702, -42.810082),
        listOf("centro", "centro de teresina") to Place("Centro de Teresina", "Centro, Teresina - PI", CENTER_LAT, CENTER_LNG),
    )
    private fun foldKey(s: String): String = java.text.Normalizer.normalize(s.lowercase().trim(), java.text.Normalizer.Form.NFD)
        .replace(Regex("\\p{Mn}+"), "").replace(Regex("\\s+"), " ")

    private fun num(o: JsonObject, k: String): Double? {
        val p = o[k] as? JsonPrimitive ?: return null
        return p.doubleOrNull ?: p.contentOrNull?.replace(',', '.')?.trim()?.toDoubleOrNull()
    }

    private fun haversine(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val earth = 6_371_000.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLng = Math.toRadians(lng2 - lng1)
        val a = sin(dLat / 2).pow(2) + cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLng / 2).pow(2)
        return 2 * earth * asin(sqrt(a.coerceIn(0.0, 1.0)))
    }

    private fun readElement(req: Request): JsonElement? = http.newCall(req).execute().use { r ->
        if (!r.isSuccessful) return null
        runCatching { OcJson.parseToJsonElement(r.body.string()) }.getOrNull()
    }

    private fun readObj(req: Request): JsonObject? = readElement(req) as? JsonObject

    private fun geoGetElement(url: okhttp3.HttpUrl, headers: Map<String, String> = emptyMap()): JsonElement? {
        val b = Request.Builder().url(url)
        headers.forEach { (k, v) -> b.header(k, v) }
        return readElement(b.build())
    }

    private fun geoGet(url: okhttp3.HttpUrl, headers: Map<String, String> = emptyMap()): JsonObject? =
        geoGetElement(url, headers) as? JsonObject

    private suspend fun googleGeocode(query: String, key: String): Place? {
        val url = "https://maps.googleapis.com/maps/api/geocode/json".toHttpUrl().newBuilder()
            .addQueryParameter("address", query)
            .addQueryParameter("language", "pt-BR")
            .addQueryParameter("region", "br")
            .addQueryParameter("bounds", "-5.25,-43.25|-4.65,-42.35")
            .addQueryParameter("key", key)
            .build()
        val d = geoGet(url) ?: return null
        if (d.str("status") != "OK") return null
        val first = d.arr("results")?.firstOrNull() as? JsonObject ?: return null
        val loc = first.obj("geometry")?.obj("location") ?: return null
        val lat = num(loc, "lat") ?: return null
        val lng = num(loc, "lng") ?: return null
        return Place(query.trim(), first.str("formatted_address") ?: query.trim(), lat, lng)
    }

    private suspend fun googlePlaces(query: String, key: String, lat: Double?, lng: Double?): Place? {
        val body = buildJsonObject {
            put("textQuery", query)
            put("languageCode", "pt-BR")
            put("regionCode", "BR")
            put("maxResultCount", 5)
            putJsonObject("locationBias") {
                putJsonObject("circle") {
                    putJsonObject("center") {
                        put("latitude", lat ?: CENTER_LAT)
                        put("longitude", lng ?: CENTER_LNG)
                    }
                    put("radius", 50000.0)
                }
            }
        }.toString().toRequestBody("application/json; charset=utf-8".toMediaType())
        val req = Request.Builder().url("https://places.googleapis.com/v1/places:searchText")
            .header("X-Goog-Api-Key", key)
            .header("X-Goog-FieldMask", "places.displayName,places.formattedAddress,places.location")
            .post(body).build()
        val d = readObj(req) ?: return null
        val first = d.arr("places")?.firstOrNull() as? JsonObject ?: return null
        val loc = first.obj("location") ?: return null
        val la = num(loc, "latitude") ?: return null
        val lo = num(loc, "longitude") ?: return null
        val name = first.obj("displayName")?.str("text")?.trim().orEmpty().ifEmpty { query.trim() }
        return Place(name, first.str("formattedAddress") ?: name, la, lo)
    }

    private fun nominatimSearch(q: String, biasLat: Double?, biasLng: Double?): Place? {
        val url = "https://nominatim.openstreetmap.org/search".toHttpUrl().newBuilder()
            .addQueryParameter("format", "jsonv2")
            .addQueryParameter("q", q)
            .addQueryParameter("limit", "5")
            .addQueryParameter("countrycodes", "br")
            .addQueryParameter("accept-language", "pt-BR")
            .addQueryParameter("viewbox", "-43.25,-4.65,-42.35,-5.25")
            .addQueryParameter("bounded", "1")
            .build()
        val raw = geoGetElement(url, mapOf("User-Agent" to UA, "Accept-Language" to "pt-BR")) as? JsonArray ?: return null
        val list = raw.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val la = num(o, "lat") ?: return@mapNotNull null
            val lo = num(o, "lon") ?: return@mapNotNull null
            Triple(o.str("display_name") ?: q, la, lo)
        }
        if (list.isEmpty()) return null
        val pick = (if (biasLat != null && biasLng != null) list.minByOrNull { haversine(biasLat, biasLng, it.second, it.third) } else list.first()) ?: list.first()
        val name = pick.first.substringBefore(", ").trim().ifEmpty { q.substringBefore(",").trim() }
        return Place(name, pick.first, pick.second, pick.third)
    }

    private suspend fun nominatim(query: String, biasLat: Double?, biasLng: Double?): Place? {
        val q = query.trim()
        fun withCity(s: String) = if (s.contains("teresina", ignoreCase = true)) s else "$s, Teresina, Piauí"
        // "parada do Fripisa", "em frente ao INSS", "INSS da zona leste": clean filler words so OSM finds the place
        val cleaned = q
            .replace(Regex("(?i)\\bzona\\s+(leste|oeste|norte|sul)\\b"), " ")
            .replace(Regex("(?i)^(parada|ponto)\\s+(do|da|de)\\s+"), " ")
            .replace(Regex("(?i)^(em\\s+frente\\s+(ao|a|da|do)|perto\\s+(do|da|de)|parada|ponto)\\s+"), " ")
            .replace(Regex("(?i)\\s+(do|da|de)\\s*$"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        // Best guess first, at most two tries: four serial Nominatim calls were
        // seconds of the destination delay.
        val attempts = listOf(
            withCity(cleaned.ifEmpty { q }),
            if (cleaned.isNotEmpty() && cleaned != q) withCity(q) else null,
        ).filterNotNull().distinct()
        // Attempts in parallel, best guess wins ties: serial geocoding was a
        // fixed tax on every destination, whatever the bairro/rua.
        val results = kotlinx.coroutines.coroutineScope {
            attempts.map { a -> kotlinx.coroutines.async(kotlinx.coroutines.Dispatchers.IO) {
                runCatching { nominatimSearch(a, biasLat, biasLng) }.getOrNull()
            } }.map { it.await() }
        }
        return results.firstOrNull { it != null }
    }

    /** Finds a place by name, neighborhood, address or landmark. [biasLat]/[biasLng] prefer nearby results. */
    suspend fun search(query: String, key: String, biasLat: Double? = null, biasLng: Double? = null): Place? = withContext(Dispatchers.IO) {
        val q = query.trim()
        if (q.isEmpty()) return@withContext null
        val folded = foldKey(q).removePrefix("bairro ").removePrefix("para ").removePrefix("pra ")
        known.firstOrNull { (aliases, _) -> folded in aliases }?.let { return@withContext it.second }
        val cacheKey = folded + "|" + (biasLat?.let { "%.2f".format(java.util.Locale.US, it) } ?: "")
        cache[cacheKey]?.let { (at, v) -> if (System.currentTimeMillis() - at < 24 * 60 * 60_000) return@withContext v }
        val found = searchUncached(q, key, biasLat, biasLng)
        found?.let { cache[cacheKey] = System.currentTimeMillis() to it }
        found
    }

    private suspend fun searchUncached(q: String, key: String, biasLat: Double?, biasLng: Double?): Place? {
        if (key.isNotBlank()) {
            runCatching { googleGeocode(q, key) }.getOrNull()?.let { return it }
            val withCity = if (q.contains("teresina", true)) q else "$q, Teresina - PI"
            runCatching { googlePlaces(withCity, key, biasLat, biasLng) }.getOrNull()?.let { return it }
        }
        return runCatching { nominatim(q, biasLat, biasLng) }.getOrNull()
    }

    /** Street/place name for coordinates. Returns null when offline or nothing is found. */
    suspend fun reverse(lat: Double, lng: Double, key: String): String? = withContext(Dispatchers.IO) {
        if (key.isNotBlank()) {
            runCatching {
                val url = "https://maps.googleapis.com/maps/api/geocode/json".toHttpUrl().newBuilder()
                    .addQueryParameter("latlng", "$lat,$lng")
                    .addQueryParameter("language", "pt-BR")
                    .addQueryParameter("region", "br")
                    .addQueryParameter("key", key)
                    .build()
                val d = geoGet(url)
                if (d?.str("status") == "OK") (d.arr("results")?.firstOrNull() as? JsonObject)?.str("formatted_address") else null
            }.getOrNull()?.let { return@withContext it }
        }
        runCatching {
            val url = "https://nominatim.openstreetmap.org/reverse".toHttpUrl().newBuilder()
                .addQueryParameter("format", "jsonv2")
                .addQueryParameter("lat", lat.toString())
                .addQueryParameter("lon", lng.toString())
                .addQueryParameter("zoom", "18")
                .addQueryParameter("addressdetails", "1")
                .addQueryParameter("accept-language", "pt-BR")
                .build()
            geoGet(url, mapOf("User-Agent" to UA, "Accept-Language" to "pt-BR"))?.str("display_name")
        }.getOrNull()
    }
}
