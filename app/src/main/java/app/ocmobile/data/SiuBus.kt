package app.ocmobile.data

import app.ocmobile.api.OcJson
import app.ocmobile.api.arr
import app.ocmobile.api.bool
import app.ocmobile.api.obj
import app.ocmobile.api.str
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.add
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.OkHttpClient
import okhttp3.Request
import java.text.Normalizer
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Client for the SIU Mobile web service (TACOM) that the Teresina bus app
 * com.tacom.siumobilethe 1.29.2 uses. Its source is plain HTML/JS in assets/www,
 * and the base URL/endpoints come from assets/www/js/json.js, previsao.js and mapa.js.
 *
 * The service lives at [BASE]; endpoints are GET and always answer `callbackName({...})`,
 * so the wrapper is stripped before parsing. Coordinates go as longitude first, then latitude.
 *
 * Route direction: each forecast carries a codItinerario. Its ordered polyline comes from
 * V3/buscarItinerario; a stop is "towards Centro" when the polyline's closest point to the
 * city centre lies further ahead than the stop, and a bus "goes to X" when X is close to the
 * route ahead of the stop. The catalogue of lines comes from buscarLinhas/retornoJSONListaLinhas
 * (a JS-style single-quoted list), so "202" finds line "0202" and names find lines too.
 */
object SiuBus {
    private const val BASE = "http://siumobile.setut.com.br:6060/siumobile-ws-v01/rest/ws/"
    private const val CITY = "THE" // Teresina, the only city of this app
    private const val USER = "0" // ccUsr: anonymous user, as in the app

    // Praça Rio Branco / Centro de Teresina — reference for "indo para o centro" / "saindo do centro"
    const val CENTER_LAT = -5.0907
    const val CENTER_LNG = -42.8105

    private val http = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .build()

    private suspend fun get(path: String): JsonObject = withContext(Dispatchers.IO) {
        val req = Request.Builder().url(BASE + path).build()
        http.newCall(req).execute().use { r ->
            val text = r.body.string()
            if (!r.isSuccessful) error("SIU respondeu HTTP ${r.code}")
            val trimmed = text.trim()
            val start = trimmed.indexOf('(')
            val body = if (start > 0 && trimmed.endsWith(")")) trimmed.substring(start + 1, trimmed.length - 1) else trimmed
            OcJson.parseToJsonElement(body).jsonObject
        }
    }

    private fun JsonObject.num(k: String): Double? {
        val p = this[k] as? JsonPrimitive ?: return null
        return p.doubleOrNull ?: p.contentOrNull?.replace(',', '.')?.trim()?.toDoubleOrNull()
    }

    private fun coord(v: Double) = String.format(Locale.US, "%.6f", v)

    fun haversine(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val earth = 6_371_000.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLng = Math.toRadians(lng2 - lng1)
        val a = sin(dLat / 2).pow(2) + cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLng / 2).pow(2)
        return 2 * earth * asin(sqrt(a.coerceIn(0.0, 1.0)))
    }

    private fun fold(s: String): String =
        Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "").replace('_', ' ').trim()

    private suspend fun <T, R> parallelMap(items: List<T>, limit: Int = 8, block: suspend (T) -> R): List<R> = coroutineScope {
        val out = ArrayList<R>(items.size)
        for (chunk in items.chunked(limit.coerceAtLeast(1))) {
            out.addAll(chunk.map { item -> async { block(item) } }.awaitAll())
        }
        out
    }

    // ---------- stops and forecasts ----------

    data class Stop(val code: Long, val name: String, val lat: Double, val lng: Double, val distance: Double)

    /** Bus stops around a point, nearest first (the service returns the ~17 closest). */
    suspend fun nearbyStops(lat: Double, lng: Double): List<Stop> {
        val d = get("V3/buscarParadasProximas/${coord(lng)}/${coord(lat)}/$USER/$CITY/retornoJSON")
        if (d.bool("sucesso") != true) error("SIU: ${d.str("mensagem") ?: "falha ao buscar paradas próximas"}")
        val list = d.arr("paradas") ?: JsonArray(emptyList())
        return list.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val code = o.num("cod")?.toLong() ?: return@mapNotNull null
            val x = o.num("x") ?: return@mapNotNull null
            val y = o.num("y") ?: return@mapNotNull null
            Stop(code, o.str("desc").orEmpty().trim(), y, x, haversine(lat, lng, y, x))
        }.sortedBy { it.distance }
    }

    /** A single stop by its SIU code (with street/place name and coordinates). */
    suspend fun stopByCode(code: Long): Stop? = runCatching {
        val d = get("buscarDadosParada/$code/$USER/retornoJSONPontosItinerario")
        val o = d.arr("paradas")?.firstOrNull() as? JsonObject
        if (o == null) null else {
            val x = o.num("x")
            val y = o.num("y")
            if (x == null || y == null) null else Stop(code, o.str("desc").orEmpty().trim(), y, x, 0.0)
        }
    }.getOrNull()

    data class Arrival(
        val line: String,
        val lineName: String,
        val forecast: String,
        val realtime: Boolean,
        val minutes: Int?,
        val accessible: Boolean,
        val vehicle: String?,
        val itinerary: Long?,
    )

    data class StopForecast(val queriedAt: String?, val arrivals: List<Arrival>)

    private val minuteRx = Regex("(\\d+)\\s*Minuto", RegexOption.IGNORE_CASE)

    /** Next buses forecast for a stop. "10 Minutos" is live; "SAÍDA: HH:MM" is a scheduled departure. */
    suspend fun arrivals(stop: Long): StopForecast {
        val d = get("V3/buscarPrevisoes/$stop/false/$USER/$CITY/retornoJSON")
        if (d.bool("sucesso") != true) error("SIU: ${d.str("mensagem") ?: "falha ao buscar previsões"}")
        val list = d.arr("previsoes") ?: JsonArray(emptyList())
        val out = list.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val line = o.str("sgLin")?.trim().orEmpty()
            val forecast = o.str("prev")?.trim().orEmpty()
            if (line.isEmpty() || line == "Sem Dados" || forecast.isEmpty()) return@mapNotNull null
            val scheduled = forecast.startsWith("SAÍDA", ignoreCase = true) || forecast.startsWith("SAIDA", ignoreCase = true)
            val min = minuteRx.find(forecast)?.groupValues?.get(1)?.toIntOrNull()
            val approaching = forecast.contains("chegando", ignoreCase = true) || forecast.contains("no ponto", ignoreCase = true)
            val real = !scheduled && (min != null || approaching)
            Arrival(
                line = line,
                lineName = o.str("apelidoLinha")?.trim().orEmpty(),
                forecast = forecast,
                realtime = real,
                minutes = min ?: if (real) 0 else null,
                accessible = o.num("tpAcess")?.toInt() == 10,
                vehicle = o.str("numVeicGestor")?.takeIf { it.isNotBlank() },
                itinerary = o.num("codItinerario")?.toLong(),
            )
        }
        return StopForecast(d.str("horaConsulta"), out)
    }

    data class Line(val code: Long, val number: String, val name: String)

    /** Lines that serve a stop. */
    suspend fun linesAtStop(stop: Long): List<Line> {
        val d = get("retornaLinhasQueAtendemParada/$stop/$USER/retornoJSON")
        val list = d.arr("linhas") ?: JsonArray(emptyList())
        return list.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val code = o.num("cod_linha")?.toLong() ?: return@mapNotNull null
            Line(code, o.str("num_linha")?.trim().orEmpty(), o.str("descricao")?.trim().orEmpty())
        }
    }

    // ---------- line catalogue ----------

    private var linesCache: List<Line> = emptyList()
    private var linesAt = 0L

    /** All lines of the app (cached for 10 minutes). */
    suspend fun lines(): List<Line> {
        val now = System.currentTimeMillis()
        if (linesCache.isNotEmpty() && now - linesAt < 10 * 60_000) return linesCache
        val list = runCatching {
            val d = get("buscarLinhas/retornoJSONListaLinhas")
            val raw = d.arr("linhas").orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.joinToString(",")
            Regex("\\{[^{}]*\\}").findAll(raw).mapNotNull { m ->
                val b = m.value
                fun field(name: String) = Regex("'$name':'([^']*)'").find(b)?.groupValues?.getOrNull(1)
                val code = field("cod")?.toLongOrNull() ?: return@mapNotNull null
                Line(code, field("sgl")?.trim().orEmpty(), field("nom")?.trim().orEmpty())
            }.toList()
        }.getOrDefault(emptyList())
        if (list.isNotEmpty()) { linesCache = list; linesAt = now }
        return linesCache
    }

    /** Finds lines by number ("202" matches "0202") and/or words in the name ("Monte Verde"). */
    suspend fun findLines(query: String): List<Line> {
        val q = query.trim()
        if (q.isEmpty()) return emptyList()
        val all = lines()
        val tokens = fold(q).split(Regex("\\s+")).filter { it.isNotEmpty() }
        val numToken = tokens.firstOrNull { t -> t.any { it.isDigit() } }?.trimStart('0')
        val stopWords = setOf("linha", "onibus", "bus", "de", "do", "da", "para", "ate", "que", "vai")
        val words = tokens.filter { t -> t.none { it.isDigit() } && t.length >= 2 && t !in stopWords }
        fun matches(l: Line): Boolean {
            val ln = fold(l.number)
            val lnNum = ln.trimStart('0')
            val numOk = numToken == null || lnNum == numToken || (numToken.length >= 2 && lnNum.startsWith(numToken))
            val nameOk = words.all { fold(l.name).contains(it) }
            return numOk && nameOk
        }
        val found = all.filter { matches(it) }
        if (found.isNotEmpty()) return found
        if (words.isNotEmpty()) return all.filter { l -> words.all { fold(l.name).contains(it) } }.take(10)
        return emptyList()
    }

    private fun lineMatches(a: Arrival, catalog: List<Line>, query: String): Boolean {
        if (catalog.isNotEmpty()) {
            val nums = catalog.map { fold(it.number) }.toSet()
            if (fold(a.line) in nums) return true
        }
        val q = fold(query)
        return fold(a.line).trimStart('0') == q.trimStart('0') || fold(a.lineName).contains(q)
    }

    /** True when [a] is the line/route the user named (number like "202" or a name like "Santa Maria"). */
    suspend fun arrivalMatchesLine(a: Arrival, query: String): Boolean {
        val q = query.trim()
        if (q.isEmpty()) return true
        val catalog = runCatching { findLines(q) }.getOrDefault(emptyList())
        return lineMatches(a, catalog, q)
    }

    /**
     * Resolves a free-text place ("Fripisa", "INSS", "Av. Miguel Rosa") or a stop code into the
     * closest SIU stop. With no query, returns the nearest stop to [lat]/[lng].
     */
    suspend fun resolveStop(query: String, googleKey: String, lat: Double? = null, lng: Double? = null): Stop? {
        val q = query.trim()
        if (q.isEmpty()) {
            if (lat != null && lng != null) return nearbyStops(lat, lng).firstOrNull()
            return null
        }
        val code = q.toLongOrNull()
        if (code != null) stopByCode(code)?.let { return it }
        val place = Places.search(q, googleKey, lat, lng) ?: return null
        return nearbyStops(place.lat, place.lng).firstOrNull()?.let { s ->
            Stop(s.code, s.name, s.lat, s.lng, haversine(place.lat, place.lng, s.lat, s.lng))
        }
    }

    /** Keeps up to 2 live arrivals per line+itinerary, else the first scheduled one. */
    private fun compact(list: List<Arrival>): List<Arrival> {
        val grouped = LinkedHashMap<String, MutableList<Arrival>>()
        for (a in list) grouped.getOrPut("${a.line}|${a.itinerary}") { mutableListOf() }.add(a)
        return grouped.values.flatMap { g ->
            val live = g.filter { it.realtime }.sortedBy { it.minutes ?: Int.MAX_VALUE }.take(2)
            if (live.isNotEmpty()) live else g.take(1)
        }.sortedWith(compareBy({ if (it.realtime) 0 else 1 }, { it.minutes ?: Int.MAX_VALUE }, { it.forecast }))
    }

    // ---------- route geometry (direction and "goes to destination") ----------

    private data class RouteGeometry(val itinerary: Long, val points: List<Pair<Double, Double>>, val centerIdx: Int, val centerDist: Double)

    private data class LineStop(val code: Long, val name: String, val lat: Double, val lng: Double)

    private val routeCache = ConcurrentHashMap<Long, RouteGeometry>()
    private val itiStopsCache = ConcurrentHashMap<Long, List<LineStop>>()

    private suspend fun geometry(itinerary: Long): RouteGeometry? {
        routeCache[itinerary]?.let { return it }
        val g = runCatching {
            val d = get("V3/buscarItinerario/$itinerary/$USER/$CITY/retornoJSONItinerario")
            if (d.bool("sucesso") == false) return@runCatching null
            val pts = d.arr("itinerarios").orEmpty().mapNotNull { el ->
                val o = el as? JsonObject ?: return@mapNotNull null
                val x = o.num("coordX") ?: return@mapNotNull null
                val y = o.num("coordY") ?: return@mapNotNull null
                x to y
            }
            if (pts.size < 2) return@runCatching null
            var ci = 0
            var cd = Double.MAX_VALUE
            pts.forEachIndexed { idx, p ->
                val dist = haversine(CENTER_LAT, CENTER_LNG, p.second, p.first)
                if (dist < cd) { cd = dist; ci = idx }
            }
            RouteGeometry(itinerary, pts, ci, cd)
        }.getOrNull() ?: return null
        routeCache[itinerary] = g
        return g
    }

    private fun nearestIdx(g: RouteGeometry, lng: Double, lat: Double): Int {
        var best = 0
        var bd = Double.MAX_VALUE
        for (i in g.points.indices) {
            val p = g.points[i]
            val dx = (p.first - lng) * Math.cos(Math.toRadians(lat)) * 111_320.0
            val dy = (p.second - lat) * 111_320.0
            val d = dx * dx + dy * dy
            if (d < bd) { bd = d; best = i }
        }
        return best
    }

    private data class Direction(val towardsCenter: Boolean?, val passesCenter: Boolean, val label: String)

    private fun directionFor(g: RouteGeometry?, lat: Double, lng: Double): Direction {
        if (g == null) return Direction(null, false, "direção desconhecida")
        val si = nearestIdx(g, lng, lat)
        if (g.centerDist > 2500.0) return Direction(null, false, "fora do centro")
        val nearEnd = si >= g.points.size - 3
        val towards = g.centerIdx > si || (nearEnd && g.centerIdx >= g.points.size - 3)
        return Direction(towards, true, if (towards) "indo para o centro" else "saindo do centro")
    }

    private fun reachesDestination(g: RouteGeometry, lat: Double, lng: Double, destLat: Double, destLng: Double, radiusM: Double): Boolean {
        val si = nearestIdx(g, lng, lat)
        // loop routes can pass near the destination before and after the stop: check the best point ahead only
        var best = Double.MAX_VALUE
        for (i in si + 1 until g.points.size) {
            val p = g.points[i]
            val d = haversine(destLat, destLng, p.second, p.first)
            if (d < best) best = d
        }
        return best <= radiusM
    }

    private suspend fun routeStops(itinerary: Long): List<LineStop> {
        itiStopsCache[itinerary]?.let { return it }
        val list = runCatching {
            val d = get("buscarParadasPorItiComCoordenadas/$itinerary/$USER/retornoJSONPontosItinerario")
            d.arr("paradas").orEmpty().mapNotNull { el ->
                val o = el as? JsonObject ?: return@mapNotNull null
                val c = o.num("cod")?.toLong() ?: return@mapNotNull null
                val x = o.num("x") ?: return@mapNotNull null
                val y = o.num("y") ?: return@mapNotNull null
                LineStop(c, o.str("desc")?.trim().orEmpty(), y, x)
            }
        }.getOrDefault(emptyList())
        itiStopsCache[itinerary] = list
        return list
    }

    private suspend fun nearestRouteStop(itinerary: Long, destLat: Double, destLng: Double): Pair<String, Int>? {
        val stops = routeStops(itinerary)
        if (stops.isEmpty()) return null
        val s = stops.minByOrNull { haversine(destLat, destLng, it.lat, it.lng) } ?: return null
        return s.name to haversine(destLat, destLng, s.lat, s.lng).toInt()
    }

    // ---------- live vehicles ----------

    data class Vehicle(val line: String, val vehicle: String, val lat: Double, val lng: Double, val distanceM: Int, val itinerary: Long = 0L)

    /**
     * Live vehicle positions for a few itineraries (the map on the bus card), from the
     * same V3/retornaVeiculosMapa endpoint the SIU app uses. Best-effort: an itinerary
     * that fails simply contributes no vehicle, never an error for the whole answer.
     */
    suspend fun liveVehicles(itineraries: List<Long>, lat: Double, lng: Double): List<Vehicle> {
        val its = itineraries.filter { it > 0 }.distinct().take(4)
        if (its.isEmpty()) return emptyList()
        return parallelMap(its, 4) { it ->
            runCatching { vehicles(it, lat, lng) }.getOrDefault(emptyList())
                .map { v -> v.copy(itinerary = it) }
        }.flatten().distinctBy { it.vehicle to it.line }.sortedBy { it.distanceM }.take(8)
    }

    /**
     * Ordered route polyline for one itinerary (V3/buscarItinerario), downsampled for
     * drawing on the card map. Empty when the SIU has no geometry for it.
     */
    suspend fun routePoints(itinerary: Long, maxPoints: Int = 90): List<Pair<Double, Double>> {
        val g = geometry(itinerary) ?: return emptyList()
        val pts = g.points.map { it.second to it.first } // (lat, lng)
        if (pts.size <= maxPoints) return pts
        val step = pts.size.toDouble() / maxPoints
        return (0 until maxPoints).map { pts[(it * step).toInt().coerceIn(0, pts.lastIndex)] } + pts.last()
    }

    private suspend fun vehicles(itinerary: Long, lat: Double, lng: Double): List<Vehicle> {
        val d = get("V3/retornaVeiculosMapa/$itinerary/$USER/$CITY/retornoJSONVeiculos")
        if (d.bool("sucesso") == false) return emptyList()
        return d.arr("veiculos").orEmpty().mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val la = o.num("lat") ?: return@mapNotNull null
            val lo = o.num("long") ?: return@mapNotNull null
            Vehicle(o.str("descricao")?.trim().orEmpty(), o.str("numVeicGestor")?.trim().orEmpty(), la, lo, haversine(lat, lng, la, lo).toInt())
        }
    }

    // ---------- JSON builders ----------

    private fun arrivalJson(a: Arrival, dir: Direction? = null): JsonObject = buildJsonObject {
        put("line", a.line)
        put("line_name", a.lineName)
        put("forecast", a.forecast)
        put("real_time", a.realtime)
        a.minutes?.let { put("minutes", it) }
        put("accessible", a.accessible)
        a.vehicle?.let { put("vehicle", it) }
        a.itinerary?.let { put("itinerary", it) }
        dir?.let {
            put("route_passes_center", it.passesCenter)
            it.towardsCenter?.let { t -> put("towards_center", t) }
            put("direction", it.label)
        }
    }

    private fun addGeometry(arrivals: List<Arrival>, stop: Stop, geos: Map<Long, RouteGeometry>): List<Pair<Arrival, Direction?>> =
        arrivals.map { a ->
            val g = a.itinerary?.let { geos[it] }
            a to if (g == null) null else directionFor(g, stop.lat, stop.lng)
        }

    private suspend fun geometriesFor(arrivals: List<Arrival>): Map<Long, RouteGeometry> {
        val its = arrivals.mapNotNull { it.itinerary }.distinct()
        if (its.isEmpty()) return emptyMap()
        return parallelMap(its, 8) { it to geometry(it) }.mapNotNull { (id, g) -> if (g != null) id to g else null }.toMap()
    }

    // ---------- public summaries for the agent ----------

    /** JSON text for the agent: closest stops and (optionally) their next buses, with direction. */
    suspend fun nearbyJson(
        lat: Double,
        lng: Double,
        limit: Int,
        radiusM: Int?,
        withArrivals: Boolean,
        lineFilter: String?,
    ): String = coroutineScope {
        val stops = nearbyStops(lat, lng)
            .filter { radiusM == null || it.distance <= radiusM }
            .take(limit.coerceIn(1, 10))
        val forecastPairs = parallelMap(stops, 8) { s -> s to (if (withArrivals) runCatching { arrivals(s.code) }.getOrNull() else null) }
        val wanted = lineFilter?.trim()?.takeIf { it.isNotEmpty() }
        val catalog = wanted?.let { query -> parallelMap(listOf(query), 1) { findLines(it) }.first() }.orEmpty()
        val topArrivals = forecastPairs.flatMap { (_, f) ->
            f?.arrivals.orEmpty().let { all ->
                if (wanted == null) compact(all) else compact(all.filter { lineMatches(it, catalog, wanted) })
            }
        }
        val geos = geometriesFor(topArrivals)
        buildJsonObject {
            put("lat", lat)
            put("lng", lng)
            put("city", "Teresina")
            if (wanted != null) put("line_filter", wanted)
            if (catalog.isNotEmpty()) putJsonArray("lines_matched") { catalog.forEach { l -> add("${l.number} - ${l.name}") } }
            forecastPairs.firstNotNullOfOrNull { it.second?.queriedAt }?.let { put("queried_at", it) }
            putJsonArray("stops") {
                for ((s, f) in forecastPairs) add(buildJsonObject {
                    put("code", s.code)
                    put("name", s.name)
                    put("distance_m", s.distance.toInt())
                    put("lat", s.lat)
                    put("lng", s.lng)
                    if (f != null) {
                        val list = if (wanted == null) compact(f.arrivals) else compact(f.arrivals.filter { lineMatches(it, catalog, wanted) })
                        putJsonArray("arrivals") { addGeometry(list, s, geos).forEach { (a, d) -> add(arrivalJson(a, d)) } }
                    }
                })
            }
        }.toString()
    }

    /**
     * Where a line is near the user: all nearby stops that serve the line (matched by number
     * or name), next arrivals in both directions with stop street name, ETA and direction
     * (indo para o centro / saindo do centro), plus live vehicle positions when available.
     */
    suspend fun lineNearbyJson(lineQuery: String, lat: Double, lng: Double, limit: Int = 12): String = coroutineScope {
        val matchedLines = findLines(lineQuery)
        val stops = nearbyStops(lat, lng)
        val forecasts = parallelMap(stops, 8) { s -> s to runCatching { arrivals(s.code) }.getOrNull() }
        val rows = mutableListOf<Triple<Stop, Arrival, String?>>()
        for ((s, f) in forecasts) {
            if (f == null) continue
            for (a in compact(f.arrivals).filter { lineMatches(it, matchedLines, lineQuery) }) {
                rows.add(Triple(s, a, f.queriedAt))
            }
        }
        val its = rows.mapNotNull { it.second.itinerary }.distinct()
        val geos = parallelMap(its, 8) { it to geometry(it) }.mapNotNull { (id, g) -> if (g != null) id to g else null }.toMap()
        val vehiclePairs = parallelMap(its, 4) { it -> it to runCatching { vehicles(it, lat, lng) }.getOrDefault(emptyList()) }
        val sorted = rows.sortedWith(compareBy({ it.first.distance }, { if (it.second.realtime) 0 else 1 }, { it.second.minutes ?: Int.MAX_VALUE }))
            .take(limit.coerceIn(1, 30))
        val queriedAt = forecasts.firstNotNullOfOrNull { it.second?.queriedAt }
        buildJsonObject {
            put("line_query", lineQuery)
            if (matchedLines.isNotEmpty()) putJsonArray("lines") {
                matchedLines.take(10).forEach { l -> add(buildJsonObject { put("number", l.number); put("name", l.name) }) }
            }
            queriedAt?.let { put("queried_at", it) }
            putJsonArray("arrivals") {
                for ((s, a, _) in sorted) add(buildJsonObject {
                    put("line", a.line)
                    put("line_name", a.lineName)
                    put("stop", s.code)
                    put("stop_name", s.name)
                    put("stop_distance_m", s.distance.toInt())
                    put("stop_lat", s.lat)
                    put("stop_lng", s.lng)
                    put("forecast", a.forecast)
                    put("real_time", a.realtime)
                    a.minutes?.let { put("minutes", it) }
                    put("accessible", a.accessible)
                    a.vehicle?.let { put("vehicle", it) }
                    a.itinerary?.let { put("itinerary", it) }
                    val d = directionFor(a.itinerary?.let { geos[it] }, s.lat, s.lng)
                    put("direction", d.label)
                    put("route_passes_center", d.passesCenter)
                    d.towardsCenter?.let { put("towards_center", it) }
                })
            }
            putJsonArray("live_vehicles") {
                vehiclePairs.flatMap { it.second }.distinctBy { it.vehicle to it.line }.take(20).forEach { v ->
                    add(buildJsonObject {
                        put("line", v.line)
                        put("vehicle", v.vehicle)
                        put("lat", v.lat)
                        put("lng", v.lng)
                        put("distance_from_you_m", v.distanceM)
                    })
                }
            }
            if (sorted.isEmpty()) {
                put("note", if (matchedLines.isEmpty() && rows.isEmpty()) "Linha não encontrada no catálogo do SIU." else "Nenhuma previsão dessa linha nas paradas próximas de você agora.")
            }
        }.toString()
    }

    /** Next buses and serving lines for one stop code. */
    suspend fun stopJson(stop: Long, lineFilter: String?): String = coroutineScope {
        val forecast = async { arrivals(stop) }
        val lines = async { runCatching { linesAtStop(stop) }.getOrDefault(emptyList()) }
        val f = forecast.await()
        val all = lines.await()
        val wanted = lineFilter?.trim()?.takeIf { it.isNotEmpty() }
        val catalog = wanted?.let { findLines(it) }.orEmpty()
        val list = if (wanted == null) compact(f.arrivals) else compact(f.arrivals.filter { lineMatches(it, catalog, wanted) })
        val geos = geometriesFor(list)
        val s = stopByCode(stop) ?: Stop(stop, "", 0.0, 0.0, 0.0)
        buildJsonObject {
            put("stop", stop)
            f.queriedAt?.let { put("queried_at", it) }
            putJsonArray("lines_serving") { all.forEach { add(JsonPrimitive("${it.number} - ${it.name}")) } }
            putJsonArray("arrivals") { addGeometry(list, s, geos).forEach { (a, d) -> add(arrivalJson(a, d)) } }
        }.toString()
    }

    /**
     * Which buses near the origin go to a destination (neighborhood, address, landmark or
     * coordinates). Checks each arrival's itinerary polyline: the destination must lie within
     * [destRadiusM] of the route and ahead of the stop along the route.
     */
    suspend fun toDestinationJson(
        destination: String?,
        destLat: Double?,
        destLng: Double?,
        originLat: Double?,
        originLng: Double?,
        originQuery: String?,
        lineQuery: String?,
        maxWalkM: Int,
        destRadiusM: Int,
        googleKey: String,
    ): String = coroutineScope {
        val dLat: Double
        val dLng: Double
        val destName: String
        val destAddr: String?
        if (destLat != null && destLng != null) {
            dLat = destLat; dLng = destLng; destName = destination?.trim()?.takeIf { it.isNotEmpty() } ?: "destino"; destAddr = null
        } else {
            val q = destination?.trim().orEmpty()
            if (q.isEmpty()) error("Informe o destino.")
            val norm = fold(q)
            if (norm == "centro" || norm == "centro de teresina" || norm == "centro teresina" || norm == "centro cidade") {
                dLat = CENTER_LAT; dLng = CENTER_LNG; destName = "Centro de Teresina"; destAddr = "Centro, Teresina - PI"
            } else {
                val p = Places.search(q, googleKey, originLat, originLng)
                    ?: error("Não encontrei o destino \"$q\". Tente um bairro, avenida, endereço ou ponto de referência.")
                dLat = p.lat; dLng = p.lng; destName = p.name; destAddr = p.address
            }
        }
        var oLat = originLat
        var oLng = originLng
        var originName: String? = null
        if ((oLat == null || oLng == null) && !originQuery.isNullOrBlank()) {
            val p = Places.search(originQuery.trim(), googleKey, null, null)
                ?: error("Não encontrei a origem \"$originQuery\".")
            oLat = p.lat; oLng = p.lng; originName = p.name
        }
        val lat = oLat ?: error("Localização de origem indisponível.")
        val lng = oLng ?: error("Localização de origem indisponível.")
        val stops = nearbyStops(lat, lng).filter { it.distance <= maxWalkM.coerceAtLeast(200) }
        val forecasts = parallelMap(stops, 8) { s -> s to runCatching { arrivals(s.code) }.getOrNull() }
        val catalog = if (!lineQuery.isNullOrBlank()) findLines(lineQuery) else emptyList()
        val wantedLine = lineQuery?.trim()?.takeIf { it.isNotEmpty() }
        val candidates = mutableListOf<Pair<Stop, Arrival>>()
        for ((s, f) in forecasts) {
            if (f == null) continue
            for (a in compact(f.arrivals)) {
                if (wantedLine != null && !lineMatches(a, catalog, wantedLine)) continue
                candidates.add(s to a)
            }
        }
        val geos = geometriesFor(candidates.map { it.second })
        val matched = candidates.filter { (s, a) ->
            val g = a.itinerary?.let { geos[it] } ?: return@filter false
            reachesDestination(g, s.lat, s.lng, dLat, dLng, destRadiusM.toDouble())
        }
        val nearIts = matched.mapNotNull { it.second.itinerary }.distinct()
        val nearMap = parallelMap(nearIts, 8) { it ->
            it to runCatching { nearestRouteStop(it, dLat, dLng) }.getOrNull()
        }.mapNotNull { (id, v) -> if (v != null) id to v else null }.toMap()
        val sorted = matched.sortedWith(
            compareBy({ if (it.second.realtime) 0 else 1 }, { it.second.minutes ?: Int.MAX_VALUE }, { it.first.distance })
        ).take(15)
        val queriedAt = forecasts.firstNotNullOfOrNull { it.second?.queriedAt }
        buildJsonObject {
            if (!originQuery.isNullOrBlank()) put("origin_query", originQuery)
            originName?.let { put("origin_name", it) }
            putJsonObject("origin") { put("lat", lat); put("lng", lng) }
            putJsonObject("destination") {
                put("name", destName)
                destAddr?.let { put("address", it) }
                put("lat", dLat)
                put("lng", dLng)
            }
            put("destination_radius_m", destRadiusM)
            queriedAt?.let { put("queried_at", it) }
            putJsonArray("options") {
                for ((s, a) in sorted) add(buildJsonObject {
                    put("line", a.line)
                    put("line_name", a.lineName)
                    put("stop", s.code)
                    put("stop_name", s.name)
                    put("stop_distance_m", s.distance.toInt())
                    put("stop_lat", s.lat)
                    put("stop_lng", s.lng)
                    put("forecast", a.forecast)
                    put("real_time", a.realtime)
                    a.minutes?.let { put("minutes", it) }
                    put("accessible", a.accessible)
                    a.vehicle?.let { put("vehicle", it) }
                    a.itinerary?.let { put("itinerary", it) }
                    val g = a.itinerary?.let { geos[it] }
                    val d = directionFor(g, s.lat, s.lng)
                    put("direction", d.label)
                    put("route_passes_center", d.passesCenter)
                    d.towardsCenter?.let { put("towards_center", it) }
                    a.itinerary?.let { nearMap[it] }?.let { (name, dist) ->
                        put("near_destination_stop", name)
                        put("near_destination_stop_distance_m", dist)
                    }
                })
            }
            if (sorted.isEmpty()) put("note", "Nenhuma linha com previsão nas paradas próximas passa por esse destino.")
        }.toString()
    }

    /**
     * Identifies stops by SIU code, landmark/avenue/place name (through Places) or coordinates:
     * returns the stop's street/place name, distance, lines serving it and next arrivals with direction.
     */
    suspend fun stopLookupJson(query: String?, stopCode: Long?, lat: Double?, lng: Double?, googleKey: String, limit: Int = 5): String {
        val numericQuery = query?.trim()?.toLongOrNull()
        var resolvedCode = stopCode
        if (resolvedCode == null && numericQuery != null && stopByCode(numericQuery) != null) resolvedCode = numericQuery
        if (resolvedCode != null) {
            val stopId: Long = resolvedCode
            val s = stopByCode(stopId) ?: error("Parada $stopId não encontrada no SIU.")
            val lines = runCatching { linesAtStop(stopId) }.getOrDefault(emptyList())
            val f = arrivals(stopId)
            val list = compact(f.arrivals)
            val geos = geometriesFor(list)
            val addr = runCatching { Places.reverse(s.lat, s.lng, googleKey) }.getOrNull()
            return buildJsonObject {
                addr?.let { put("address", it) }
                putJsonObject("stop") {
                    put("code", s.code)
                    put("name", s.name)
                    put("lat", s.lat)
                    put("lng", s.lng)
                    f.queriedAt?.let { put("queried_at", it) }
                    putJsonArray("lines_serving") { lines.take(25).forEach { l -> add(buildJsonObject { put("number", l.number); put("name", l.name) }) } }
                    putJsonArray("arrivals") { addGeometry(list, s, geos).forEach { (a, d) -> add(arrivalJson(a, d)) } }
                }
            }.toString()
        }
        val q = query?.trim()?.takeIf { it.isNotEmpty() }
        val place = if (q != null) {
            Places.search(q, googleKey, lat, lng) ?: error("Não encontrei \"$q\". Tente o nome de uma avenida, praça, hospital, shopping ou bairro de Teresina.")
        } else null
        val la = place?.lat ?: lat ?: error("Localização indisponível.")
        val lo = place?.lng ?: lng ?: error("Localização indisponível.")
        val stops = nearbyStops(la, lo).take(limit.coerceIn(1, 10))
        val infos = parallelMap(stops, 6) { s ->
            val lines = runCatching { linesAtStop(s.code) }.getOrDefault(emptyList())
            val fc = runCatching { arrivals(s.code) }.getOrNull()
            Triple(s, lines, fc)
        }
        val allIts = infos.flatMap { it.third?.arrivals.orEmpty().mapNotNull { a -> a.itinerary } }.distinct()
        val geos = parallelMap(allIts, 8) { it to geometry(it) }.mapNotNull { (id, g) -> if (g != null) id to g else null }.toMap()
        val addr = if (place == null) runCatching { Places.reverse(la, lo, googleKey) }.getOrNull() else place.address
        return buildJsonObject {
            if (q != null) put("query", q)
            place?.let { p ->
                putJsonObject("place") { put("name", p.name); put("address", p.address); put("lat", p.lat); put("lng", p.lng) }
            }
            addr?.let { put("address", it) }
            putJsonArray("stops") {
                for ((s, lines, f) in infos) add(buildJsonObject {
                    put("code", s.code)
                    put("name", s.name)
                    put("distance_m", s.distance.toInt())
                    put("lat", s.lat)
                    put("lng", s.lng)
                    putJsonArray("lines_serving") { lines.take(25).forEach { l -> add(buildJsonObject { put("number", l.number); put("name", l.name) }) } }
                    f?.let { fc ->
                        fc.queriedAt?.let { put("queried_at", it) }
                        putJsonArray("arrivals") {
                            compact(fc.arrivals).take(8).forEach { a ->
                                val g = a.itinerary?.let { geos[it] }
                                add(arrivalJson(a, if (g == null) null else directionFor(g, s.lat, s.lng)))
                            }
                        }
                    }
                })
            }
        }.toString()
    }
}
