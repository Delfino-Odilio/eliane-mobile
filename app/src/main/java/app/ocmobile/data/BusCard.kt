package app.ocmobile.data

import java.util.Base64
import org.json.JSONArray
import org.json.JSONObject

/**
 * Structured payload for the rich "Controle de Ônibus" card.
 *
 * It rides at the end of the assistant text as an HTML-comment marker so the card
 * survives in Home conversations and in a local session exactly like the text does,
 * with no schema migration. Every renderer strips the marker first; if the payload
 * is missing or malformed the organized plain text is shown on its own (fallback),
 * and history/search/export/share always use the stripped text, so the payload
 * never reaches a brain or another app.
 */
object BusCard {
    private const val PREFIX = "<!--eliane-bus-card:v1:"
    private const val SUFFIX = "-->"

    data class Point(val lat: Double, val lng: Double, val label: String = "")

    data class Row(
        val line: String,
        val destination: String,
        val scheduled: String,
        val real: String,
        val status: String,
        val location: String,
        val notes: String,
        val stopCode: Long = 0L,
        val stopName: String = "",
        val direction: String = "",
        val vehicleId: String = "",
        val vehicleLat: Double = 0.0,
        val vehicleLng: Double = 0.0,
        val stopLat: Double = 0.0,
        val stopLng: Double = 0.0,
    )

    data class Data(
        val title: String = "Controle de Ônibus",
        val subtitle: String = "Acompanhe os ônibus em tempo real",
        val updatedAt: Long = System.currentTimeMillis(),
        val queriedAt: String = "",
        val connection: String = "SIU ao vivo",
        val locationLabel: String = "",
        val user: Point? = null,
        val stop: Point? = null,
        val destination: Point? = null,
        val vehicles: List<Point> = emptyList(),
        val route: List<Point> = emptyList(),
        val rows: List<Row> = emptyList(),
        val emptyNote: String = "",
        /** Original natural question, so the card can re-ask the SIU live. */
        val refreshText: String = "",
    )

    data class Parsed(val text: String, val card: Data?)

    /** Appends the card payload to [text]; plain text stays readable on its own. */
    fun embed(text: String, card: Data?): String {
        if (card == null) return text
        val json = runCatching { toJson(card).toString() }.getOrNull() ?: return text
        val encoded = Base64.getUrlEncoder().withoutPadding()
            .encodeToString(json.toByteArray(Charsets.UTF_8))
        return text.trimEnd() + "\n\n" + PREFIX + encoded + SUFFIX
    }

    /** Removes the payload marker (history, search, export, share, speech). */
    fun strip(content: String): String {
        val start = content.indexOf(PREFIX)
        if (start < 0) return content
        val end = content.indexOf(SUFFIX, start + PREFIX.length)
        if (end < 0) return content.substring(0, start).trimEnd()
        return (content.substring(0, start) + content.substring(end + SUFFIX.length)).trim()
    }

    /** Splits assistant content into the organized text and the card, if any. */
    fun parse(content: String): Parsed {
        val start = content.indexOf(PREFIX)
        if (start < 0) return Parsed(content, null)
        val end = content.indexOf(SUFFIX, start + PREFIX.length)
        if (end < 0) return Parsed(strip(content), null)
        val encoded = content.substring(start + PREFIX.length, end).trim()
        val card = runCatching {
            val bytes = Base64.getUrlDecoder().decode(encoded)
            fromJson(JSONObject(String(bytes, Charsets.UTF_8)))
        }.getOrNull()
        return Parsed(strip(content), card)
    }

    private fun pointJson(p: Point?): JSONObject? = p?.let {
        JSONObject().put("lat", it.lat).put("lng", it.lng).put("label", it.label)
    }

    private fun pointOf(o: JSONObject?): Point? {
        if (o == null || !o.has("lat") || !o.has("lng")) return null
        val lat = o.optDouble("lat", Double.NaN)
        val lng = o.optDouble("lng", Double.NaN)
        if (!lat.isFinite() || !lng.isFinite() || lat == 0.0 && lng == 0.0) return null
        return Point(lat, lng, o.optString("label"))
    }

    private fun pointsOf(a: JSONArray?): List<Point> {
        if (a == null) return emptyList()
        return (0 until a.length()).mapNotNull { pointOf(a.optJSONObject(it)) }
    }

    private fun toJson(d: Data): JSONObject = JSONObject().apply {
        put("title", d.title)
        put("subtitle", d.subtitle)
        put("updatedAt", d.updatedAt)
        put("queriedAt", d.queriedAt)
        put("connection", d.connection)
        put("locationLabel", d.locationLabel)
        pointJson(d.user)?.let { put("user", it) }
        pointJson(d.stop)?.let { put("stop", it) }
        pointJson(d.destination)?.let { put("destination", it) }
        put("vehicles", JSONArray().also { arr -> d.vehicles.forEach { pointJson(it)?.let(arr::put) } })
        put("route", JSONArray().also { arr -> d.route.forEach { pointJson(it)?.let(arr::put) } })
        put("rows", JSONArray().also { arr ->
            d.rows.forEach { r ->
                arr.put(
                    JSONObject()
                        .put("line", r.line).put("destination", r.destination)
                        .put("scheduled", r.scheduled).put("real", r.real)
                        .put("status", r.status).put("location", r.location)
                        .put("notes", r.notes).put("stopCode", r.stopCode)
                        .put("stopName", r.stopName).put("direction", r.direction)
                        .put("vehicleId", r.vehicleId)
                        .put("vehicleLat", r.vehicleLat).put("vehicleLng", r.vehicleLng)
                        .put("stopLat", r.stopLat).put("stopLng", r.stopLng),
                )
            }
        })
        put("emptyNote", d.emptyNote)
        put("refreshText", d.refreshText)
    }

    private fun fromJson(o: JSONObject): Data {
        val rowsArr = o.optJSONArray("rows")
        val rows = if (rowsArr == null) emptyList() else (0 until rowsArr.length()).mapNotNull { i ->
            val r = rowsArr.optJSONObject(i) ?: return@mapNotNull null
            Row(
                line = r.optString("line").ifBlank { "—" },
                destination = r.optString("destination").ifBlank { "—" },
                scheduled = r.optString("scheduled").ifBlank { "—" },
                real = r.optString("real").ifBlank { "—" },
                status = r.optString("status").ifBlank { "—" },
                location = r.optString("location").ifBlank { "—" },
                notes = r.optString("notes").ifBlank { "—" },
                stopCode = r.optLong("stopCode"),
                stopName = r.optString("stopName"),
                direction = r.optString("direction"),
                vehicleId = r.optString("vehicleId"),
                vehicleLat = r.optDouble("vehicleLat"),
                vehicleLng = r.optDouble("vehicleLng"),
                stopLat = r.optDouble("stopLat"),
                stopLng = r.optDouble("stopLng"),
            )
        }
        return Data(
            title = o.optString("title").ifBlank { "Controle de Ônibus" },
            subtitle = o.optString("subtitle").ifBlank { "Acompanhe os ônibus em tempo real" },
            updatedAt = o.optLong("updatedAt", System.currentTimeMillis()),
            queriedAt = o.optString("queriedAt"),
            connection = o.optString("connection").ifBlank { "SIU ao vivo" },
            locationLabel = o.optString("locationLabel"),
            user = pointOf(o.optJSONObject("user")),
            stop = pointOf(o.optJSONObject("stop")),
            destination = pointOf(o.optJSONObject("destination")),
            vehicles = pointsOf(o.optJSONArray("vehicles")),
            route = pointsOf(o.optJSONArray("route")),
            rows = rows,
            emptyNote = o.optString("emptyNote"),
            refreshText = o.optString("refreshText"),
        )
    }
}
