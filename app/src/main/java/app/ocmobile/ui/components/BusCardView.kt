package app.ocmobile.ui.components

import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.ocmobile.Graph
import app.ocmobile.data.BusAlerts
import app.ocmobile.data.BusCard
import app.ocmobile.data.BrainCommands
import app.ocmobile.data.BusPermissions
import app.ocmobile.ui.theme.Ic
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.tan

private val Navy = Color(0xFF041E42)
private val Panel = Color(0xFF062B5B)
private val PanelLine = Color(0xFF1D6FD1)
private val Accent = Color(0xFF2EA8FF)
private val SoftText = Color(0xFFB9D6F5)

/**
 * "Controle de Ônibus" rich card for a live SIU answer: header, real map
 * (OpenStreetMap tiles, schematic fallback offline), the forecast table and a
 * footer with update time / connection / notifications. All values come from
 * [BusCard.Data], which is built only from SIU Mobile/TACOM responses.
 */
@Composable
fun BusCardView(initial: BusCard.Data, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    // Live card: table/map re-ask the SIU while visible. Only the newest card
    // auto-refreshes (old ones in history stay as they were); the Atualizar
    // button works on any card. Off screen / background = no polling, no drain.
    var data by remember(initial.updatedAt, initial.refreshText) { mutableStateOf(initial) }
    var refreshing by remember { mutableStateOf(false) }
    var mapScale by remember { mutableFloatStateOf(1f) }
    var mapPan by remember { mutableStateOf(Offset.Zero) }
    var selected by remember(initial.updatedAt) { mutableStateOf<BusCard.Row?>(null) }
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    suspend fun refreshNow() {
        if (refreshing || data.refreshText.isBlank()) return
        refreshing = true
        try {
            BrainCommands.refreshBusCard(data.refreshText)?.let { fresh ->
                if (fresh.updatedAt >= data.updatedAt) {
                    data = fresh
                    selected?.let { old ->
                        selected = fresh.rows.firstOrNull {
                            it.line == old.line && it.vehicleId.isNotBlank() && it.vehicleId == old.vehicleId
                        } ?: fresh.rows.firstOrNull { it.line == old.line && it.stopCode == old.stopCode }
                    }
                }
            }
        } finally { refreshing = false }
    }
    LaunchedEffect(initial.updatedAt) {
        if (initial.refreshText.isBlank()) return@LaunchedEffect
        while (true) {
            kotlinx.coroutines.delay(30_000)
            val newest = BrainCommands.lastBusCardAt == 0L || data.updatedAt >= BrainCommands.lastBusCardAt
            val freshEnough = System.currentTimeMillis() - initial.updatedAt < 15 * 60_000
            // Never compete with a chat/voice turn in flight: SIU refresh waits.
            if (newest && freshEnough && Graph.chats.statuses.value.isEmpty() &&
                lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)
            ) refreshNow()
        }
    }
    val first = selected ?: data.rows.firstOrNull()
    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Navy)
            .border(1.dp, PanelLine, RoundedCornerShape(18.dp)).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Header
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(46.dp).clip(RoundedCornerShape(12.dp)).background(Panel)
                    .border(1.dp, PanelLine, RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center,
            ) { BusGlyph(Modifier.size(30.dp), Color.White) }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Txt(data.title, size = 21.sp, color = Color.White, weight = FontWeight.Bold, raw = true)
                Txt(data.subtitle, size = 12.sp, color = SoftText, raw = true)
            }
            Column(
                Modifier.clip(RoundedCornerShape(12.dp)).background(Panel)
                    .border(1.dp, PanelLine, RoundedCornerShape(12.dp)).padding(horizontal = 10.dp, vertical = 7.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Ico(Ic.Pin, tint = Color.White, size = 16.dp)
                    Spacer(Modifier.width(5.dp))
                    Txt("Sua Localização", size = 12.sp, color = Color.White, weight = FontWeight.SemiBold, raw = true)
                }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 2.dp)) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(Color(0xFF2EE66B)))
                    Spacer(Modifier.width(5.dp))
                    Txt(
                        if (data.user != null) "Você está aqui!" else data.locationLabel.ifBlank { "Parada consultada" },
                        size = 12.sp, color = Color(0xFF2EE66B), weight = FontWeight.SemiBold, raw = true,
                    )
                }
            }
        }
        if (data.locationLabel.isNotBlank())
            Txt(data.locationLabel, size = 12.sp, color = SoftText, raw = true)

        // Map
        Box(
            Modifier.fillMaxWidth().height(214.dp).clip(RoundedCornerShape(14.dp))
                .border(1.dp, PanelLine, RoundedCornerShape(14.dp))
                // One finger drags the map after the touch slop; two fingers
                // pinch/pan. A short tap still opens the external map. Consuming
                // only after slop keeps ordinary chat scrolling outside the map
                // untouched and avoids stealing taps on the overlay buttons.
                .pointerInput(Unit) {
                    awaitPointerEventScope {
                        var prevCentroid: Offset? = null
                        var prevDistance = 0f
                        var downAt = 0L
                        var downPos = Offset.Zero
                        var prevSingle: Offset? = null
                        var dragging = false
                        var multi = false
                        while (true) {
                            val event = awaitPointerEvent()
                            val pressed = event.changes.filter { it.pressed }
                            when {
                                pressed.size >= 2 -> {
                                    multi = true
                                    val centroid = Offset(
                                        pressed.map { it.position.x }.average().toFloat(),
                                        pressed.map { it.position.y }.average().toFloat(),
                                    )
                                    val distance = (pressed[0].position - pressed[1].position).getDistance()
                                    val pc = prevCentroid
                                    if (pc != null && prevDistance > 0f && distance > 0f) {
                                        mapScale = (mapScale * distance / prevDistance).coerceIn(0.6f, 4f)
                                        mapPan += centroid - pc
                                    }
                                    prevCentroid = centroid; prevDistance = distance
                                    pressed.forEach { it.consume() }
                                }
                                pressed.size == 1 -> {
                                    val change = pressed[0]
                                    if (multi) {
                                        // One finger lifted from a pinch: continue
                                        // panning from here without a jump/tap.
                                        multi = false
                                        dragging = true
                                        downAt = 0L
                                        prevSingle = change.position
                                    } else {
                                        if (downAt == 0L && prevSingle == null) {
                                            downAt = change.uptimeMillis; downPos = change.position
                                        }
                                        if (!dragging &&
                                            (change.position - downPos).getDistance() > viewConfiguration.touchSlop
                                        ) dragging = true
                                        if (dragging) {
                                            prevSingle?.let { mapPan += change.position - it }
                                            change.consume()
                                        }
                                        prevSingle = change.position
                                    }
                                    prevCentroid = null; prevDistance = 0f
                                }
                                else -> {
                                    val up = event.changes.firstOrNull()
                                    if (!multi && !dragging && up != null && downAt > 0L &&
                                        up.uptimeMillis - downAt < 350 &&
                                        (up.position - downPos).getDistance() < 24f
                                    ) {
                                        val target = data.stop ?: data.destination ?: data.user
                                        if (target != null) runCatching {
                                            val label = Uri.encode(target.label.ifBlank { "Ônibus Teresina" })
                                            ctx.startActivity(
                                                android.content.Intent(
                                                    android.content.Intent.ACTION_VIEW,
                                                    Uri.parse("geo:${target.lat},${target.lng}?q=${target.lat},${target.lng}($label)"),
                                                ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
                                            )
                                        }
                                    }
                                    prevCentroid = null; prevDistance = 0f; downAt = 0L
                                    prevSingle = null; dragging = false; multi = false
                                }
                            }
                        }
                    }
                },
        ) {
            BusMap(data, mapScale, mapPan, Modifier.fillMaxSize(), selected)
            if (first != null) {
                Row(
                    Modifier.align(Alignment.TopStart).padding(10.dp)
                        .clip(RoundedCornerShape(12.dp)).background(Color.White.copy(alpha = 0.96f))
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BusGlyph(Modifier.size(26.dp), Color(0xFF0B3D91))
                    Spacer(Modifier.width(8.dp))
                    Column {
                        Txt("Ônibus ${first.line}", size = 15.sp, color = Color(0xFF0B2A52),
                            weight = FontWeight.Bold, raw = true)
                        Txt(first.location, size = 12.sp, color = Color(0xFF33506E), raw = true)
                        Txt(
                            listOf(first.direction, first.notes.substringBefore(" · "))
                                .filter { it.isNotBlank() }.distinct().joinToString(" · "),
                            size = 12.sp, color = Color(0xFF33506E), raw = true,
                        )
                    }
                }
            }
            Box(Modifier.align(Alignment.TopEnd).padding(10.dp)) {
                MapButton("◎") { mapScale = 1f; mapPan = Offset.Zero }
            }
            Txt(
                "© OpenStreetMap", Modifier.align(Alignment.BottomEnd).padding(6.dp),
                size = 10.sp, color = Color(0xFF33506E), raw = true,
            )
        }

        // Live table header: status + manual refresh, like he asked.
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(Color(0xFF2EE66B)))
            Spacer(Modifier.width(6.dp))
            Txt(
                if (refreshing) "Atualizando no SIU…" else
                    "Tempo real · atualizado às " + java.text.SimpleDateFormat(
                        "HH:mm:ss", java.util.Locale("pt", "BR"),
                    ).format(java.util.Date(data.updatedAt)),
                size = 12.sp, color = SoftText, raw = true, modifier = Modifier.weight(1f),
            )
            Row(
                Modifier.clip(RoundedCornerShape(10.dp)).background(Color.White)
                    .clickable(enabled = !refreshing && data.refreshText.isNotBlank()) {
                        scope.launch { refreshNow() }
                    }.padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Ico(Ic.Refresh, tint = Color(0xFF0B2A52), size = 16.dp)
                Spacer(Modifier.width(6.dp))
                Txt(if (refreshing) "Atualizando…" else "Atualizar", size = 13.sp,
                    color = Color(0xFF0B2A52), weight = FontWeight.Bold, raw = true)
            }
        }
        // Table (scrolls sideways on a phone, like the reference design)
        Txt("Toque num ônibus da lista para ver onde ele está no mapa · role para baixo para ver todos (centro e bairro)",
            size = 11.sp, color = SoftText, raw = true)
        BusTable(data, selected) { row ->
            selected = row; mapScale = 1.6f; mapPan = Offset.Zero
        }
        selected?.let { r ->
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Panel)
                    .border(1.dp, Accent, RoundedCornerShape(12.dp)).padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Txt("Ônibus ${r.line} · ${r.destination}", size = 15.sp, color = Color.White,
                    weight = FontWeight.Bold, raw = true)
                Txt(
                    listOf(
                        r.direction.takeIf { it.isNotBlank() },
                        r.status.takeIf { it != "—" },
                        r.location.takeIf { it != "—" },
                    ).filterNotNull().joinToString(" · ").ifBlank { "Sem posição ao vivo no SIU agora" },
                    size = 13.sp, color = SoftText, raw = true,
                )
                Txt(
                    when {
                        r.vehicleLat != 0.0 ->
                            "Posição atual do veículo no mapa" +
                                if (r.vehicleId.isNotBlank()) " · veículo ${r.vehicleId}" else ""
                        r.stopLat != 0.0 ->
                            "SIU sem posição do veículo agora; mapa focado na parada ${r.stopName}"
                        else -> "SIU sem coordenadas deste ônibus agora; previsão: ${r.notes}"
                    },
                    size = 12.sp, color = SoftText, raw = true,
                )
                Txt("Parada: ${r.stopName.ifBlank { "—" }} · ${r.notes}",
                    size = 12.sp, color = SoftText, raw = true)
            }
        }

        // Footer
        Row(verticalAlignment = Alignment.CenterVertically) {
            Ico(Ic.Refresh, tint = SoftText, size = 17.dp)
            Spacer(Modifier.width(6.dp))
            Column(Modifier.weight(1f)) {
                Txt(
                    "Atualizado em: " + java.text.SimpleDateFormat(
                        "dd/MM/yyyy 'às' HH:mm", java.util.Locale("pt", "BR"),
                    ).format(java.util.Date(data.updatedAt)) +
                        if (data.queriedAt.isNotBlank()) " · SIU ${data.queriedAt}" else "",
                    size = 11.sp, color = SoftText, raw = true,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(7.dp).clip(CircleShape).background(Color(0xFF2EE66B)))
                    Spacer(Modifier.width(5.dp))
                    Txt(data.connection, size = 11.sp, color = SoftText, raw = true)
                }
            }
            Row(
                Modifier.clip(RoundedCornerShape(10.dp)).background(Color(0xFF0B5ED7))
                    .clickable {
                        scope.launch {
                            val row = data.rows.firstOrNull { it.stopCode > 0 }
                            if (row != null) {
                                BusAlerts.add(row.stopCode, row.stopName, row.line)
                                BusAlerts.start()
                            }
                            val ok = BusPermissions.ensureNotifications()
                            Graph.chats.toasts.tryEmit(
                                when {
                                    row != null && ok ->
                                        "Alerta ligado: aviso quando o ônibus ${row.line} estiver perto da parada."
                                    row != null ->
                                        "Alerta salvo, mas as notificações estão desligadas."
                                    ok -> "Notificações permitidas para os alertas de ônibus."
                                    else -> "Notificações desligadas: permita para receber alertas."
                                },
                            )
                        }
                    }.padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Ico(Ic.Bell, tint = Color.White, size = 16.dp)
                Spacer(Modifier.width(6.dp))
                Txt("Ativar Notificações", size = 12.sp, color = Color.White,
                    weight = FontWeight.SemiBold, raw = true)
            }
        }
    }
}

@Composable
private fun MapButton(label: String, onClick: () -> Unit) {
    Box(
        Modifier.size(36.dp).clip(RoundedCornerShape(9.dp)).background(Color.White.copy(alpha = 0.96f))
            .clickable { onClick() },
        contentAlignment = Alignment.Center,
    ) { Txt(label, size = 18.sp, color = Color(0xFF0B2A52), weight = FontWeight.Bold, raw = true) }
}

@Composable
private fun BusGlyph(modifier: Modifier, color: Color) {
    Canvas(modifier) {
        val w = size.width; val h = size.height
        drawRoundRect(color, Offset(w * 0.12f, h * 0.08f), Size(w * 0.76f, h * 0.72f), CornerRadius(w * 0.14f))
        drawRoundRect(Navy, Offset(w * 0.22f, h * 0.20f), Size(w * 0.56f, h * 0.26f), CornerRadius(w * 0.06f))
        drawCircle(Navy, w * 0.075f, Offset(w * 0.30f, h * 0.60f))
        drawCircle(Navy, w * 0.075f, Offset(w * 0.70f, h * 0.60f))
        drawCircle(color, w * 0.11f, Offset(w * 0.30f, h * 0.86f))
        drawCircle(color, w * 0.11f, Offset(w * 0.70f, h * 0.86f))
    }
}

@Composable
private fun BusTable(data: BusCard.Data, selected: BusCard.Row?, onSelect: (BusCard.Row) -> Unit) {
    val widths = listOf(58.dp, 132.dp, 104.dp, 92.dp, 104.dp, 138.dp, 210.dp)
    val headers = listOf(
        "Linha", "Destino", "Horário Previsto", "Horário Real",
        "Status", "Localização", "Observações",
    )
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Panel)
            .border(1.dp, PanelLine, RoundedCornerShape(12.dp))
            .horizontalScroll(rememberScrollState()),
    ) {
        Row(Modifier.background(Color(0xFF0A3A75))) {
            headers.forEachIndexed { i, h ->
                Box(Modifier.width(widths[i]).padding(horizontal = 10.dp, vertical = 9.dp)) {
                    Txt(h, size = 12.sp, color = Color.White, weight = FontWeight.Bold, raw = true)
                }
            }
        }
        Column(Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState())) {
        if (data.rows.isEmpty()) {
            Box(Modifier.width(widths.sumOf { it.value.toDouble() }.dp).padding(14.dp)) {
                Txt(
                    data.emptyNote.ifBlank { "Nenhuma previsão agora no SIU." },
                    size = 13.sp, color = SoftText, raw = true,
                )
            }
        }
        data.rows.forEachIndexed { index, r ->
            val cells = listOf(r.line, r.destination, r.scheduled, r.real, r.status, r.location, r.notes)
            val isSel = selected != null && r.line == selected.line &&
                r.vehicleId == selected.vehicleId && r.stopCode == selected.stopCode &&
                r.scheduled == selected.scheduled
            Row(
                Modifier.background(
                    if (isSel) Color(0xFF0B5ED7) else if (index == 0) Color(0xFF0A3A75)
                    else Color.Transparent,
                ).border(0.5.dp, PanelLine.copy(alpha = 0.45f)).clickable { onSelect(r) },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                cells.forEachIndexed { i, cell ->
                    Box(Modifier.width(widths[i]).padding(horizontal = 10.dp, vertical = 8.dp)) {
                        if (i == 4 && cell != "—") {
                            val bg = when (cell) {
                                "Chegou" -> Color(0xFF159947)
                                "Vindo" -> Color(0xFF0B5ED7)
                                "Voltando" -> Color(0xFF7B3FBF)
                                "Saindo" -> Color(0xFFF08A00)
                                else -> Color(0xFF33506E)
                            }
                            Box(
                                Modifier.clip(RoundedCornerShape(50)).background(bg)
                                    .padding(horizontal = 9.dp, vertical = 4.dp),
                            ) {
                                Txt(cell, size = 11.sp, color = Color.White,
                                    weight = FontWeight.SemiBold, raw = true)
                            }
                        } else {
                            Txt(
                                cell, size = 12.sp,
                                color = if (i == 0) Color.White else SoftText,
                                weight = if (i == 0) FontWeight.Bold else null,
                                lineHeight = 16.sp, raw = true,
                            )
                        }
                    }
                }
            }
        }
        }
    }
}

// ---------- map: OSM tiles with a schematic fallback ----------

private data class TileKey(val z: Int, val x: Int, val y: Int)

private fun worldX(lng: Double, zoom: Int): Double =
    (lng + 180.0) / 360.0 * 256.0 * 2.0.pow(zoom)

private fun worldY(lat: Double, zoom: Int): Double {
    val clamped = lat.coerceIn(-85.05, 85.05)
    val rad = Math.toRadians(clamped)
    return (1.0 - ln(tan(rad) + 1.0 / cos(rad)) / PI) / 2.0 * 256.0 * 2.0.pow(zoom)
}

private val tileCache = java.util.Collections.synchronizedMap(
    object : LinkedHashMap<TileKey, ImageBitmap>(128, 0.75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<TileKey, ImageBitmap>) = size > 96
    },
)

private suspend fun fetchTile(key: TileKey): ImageBitmap? {
    tileCache[key]?.let { return it }
    val bmp = withContext(Dispatchers.IO) {
    runCatching {
        val conn = URL("https://tile.openstreetmap.org/${key.z}/${key.x}/${key.y}.png")
            .openConnection() as HttpURLConnection
        conn.connectTimeout = 6_000
        conn.readTimeout = 8_000
        conn.setRequestProperty("User-Agent", "Eliane Android (onibus Teresina SIU)")
        conn.inputStream.use { input ->
            BitmapFactory.decodeStream(input)?.asImageBitmap()
        }
    }.getOrNull()
    }
    if (bmp != null) tileCache[key] = bmp
    return bmp
}

@Composable
private fun BusMap(data: BusCard.Data, userScale: Float, pan: Offset, modifier: Modifier = Modifier, selected: BusCard.Row? = null) {
    val focus = remember(selected) {
        selected?.let {
            when {
                it.vehicleLat != 0.0 -> BusCard.Point(it.vehicleLat, it.vehicleLng, "Ônibus ${it.line}")
                it.stopLat != 0.0 -> BusCard.Point(it.stopLat, it.stopLng, it.stopName)
                else -> null
            }
        }
    }
    val points = remember(data, focus) {
        if (focus != null) listOfNotNull(focus, data.user) else
            listOfNotNull(data.user, data.stop, data.destination) + data.vehicles +
                data.route.filterIndexed { i, _ -> i % 6 == 0 }
    }
    val center = remember(points) {
        if (points.isEmpty()) BusCard.Point(-5.0907, -42.8105, "Centro de Teresina")
        else BusCard.Point(
            (points.minOf { it.lat } + points.maxOf { it.lat }) / 2,
            (points.minOf { it.lng } + points.maxOf { it.lng }) / 2,
        )
    }
    val span = remember(points) {
        if (points.size < 2) 0.004 else max(
            abs(points.maxOf { it.lat } - points.minOf { it.lat }),
            abs(points.maxOf { it.lng } - points.minOf { it.lng }),
        )
    }
    val baseZoom = when {
        span < 0.004 -> 17
        span < 0.009 -> 16
        span < 0.018 -> 15
        span < 0.04 -> 14
        span < 0.09 -> 13
        else -> 12
    }
    val zoom = baseZoom
    var tiles by remember(zoom, center) { mutableStateOf<Map<TileKey, ImageBitmap>>(emptyMap()) }
    LaunchedEffect(zoom, center) {
        // 5x5 tiles around the centre cover the card at every zoom we use.
        val cx = floor(worldX(center.lng, zoom) / 256.0).toInt()
        val cy = floor(worldY(center.lat, zoom) / 256.0).toInt()
        val maxTile = 2.0.pow(zoom).toInt()
        val keys = (-2..2).flatMap { dx ->
            (-2..2).mapNotNull { dy ->
                val x = cx + dx; val y = cy + dy
                if (x in 0 until maxTile && y in 0 until maxTile) TileKey(zoom, x, y) else null
            }
        }
        // Parallel + cached: sequential 25-tile reload on every SIU refresh was
        // competing with chat streaming for network/CPU on the phone.
        val loaded = kotlinx.coroutines.coroutineScope {
            keys.map { key -> async { key to fetchTile(key) } }
                .mapNotNull { val (k, v) = it.await(); v?.let { k to it } }.toMap()
        }
        tiles = loaded
    }
    val measurer = rememberTextMeasurer()
    Canvas(modifier.background(Color(0xFFDCE8DD))) {
        val cx = worldX(center.lng, zoom)
        val cy = worldY(center.lat, zoom)
        // Fit the real points into the card; tiles scale with the same factor.
        val xs = points.map { worldX(it.lng, zoom) }
        val ys = points.map { worldY(it.lat, zoom) }
        val spanX = max(180.0, (xs.maxOrNull() ?: cx) - (xs.minOrNull() ?: cx))
        val spanY = max(140.0, (ys.maxOrNull() ?: cy) - (ys.minOrNull() ?: cy))
        val scale = (min(size.width / (spanX * 1.35), size.height / (spanY * 1.35))
            .coerceIn(0.55, 3.2) * userScale).toFloat()
        fun project(p: BusCard.Point): Offset = Offset(
            (size.width / 2 + pan.x + (worldX(p.lng, zoom) - cx) * scale).toFloat(),
            (size.height / 2 + pan.y + (worldY(p.lat, zoom) - cy) * scale).toFloat(),
        )
        if (tiles.isEmpty()) {
            // Schematic fallback (offline / tiles blocked): streets grid + parks.
            val road = Color.White.copy(alpha = 0.85f)
            var gx = -size.height
            while (gx < size.width + size.height) {
                drawLine(road, Offset(gx, 0f), Offset(gx + size.height * 0.45f, size.height), 10f)
                gx += 74f
            }
            var gy = 18f
            while (gy < size.height) {
                drawLine(road, Offset(0f, gy), Offset(size.width, gy + 26f), 8f)
                gy += 58f
            }
            drawCircle(Color(0xFFB9D9A8), size.minDimension * 0.20f, Offset(size.width * 0.82f, size.height * 0.22f))
            drawCircle(Color(0xFFB9D9A8), size.minDimension * 0.15f, Offset(size.width * 0.14f, size.height * 0.82f))
        } else {
            val tilePx = (256.0 * scale).toFloat()
            for ((key, bmp) in tiles) {
                val left = size.width / 2 + pan.x + (key.x * 256.0 - cx) * scale
                val top = size.height / 2 + pan.y + (key.y * 256.0 - cy) * scale
                if (left + tilePx < 0 || top + tilePx < 0 || left > size.width || top > size.height) continue
                drawImage(
                    bmp,
                    dstOffset = IntOffset(left.toInt(), top.toInt()),
                    dstSize = IntSize(tilePx.toInt() + 1, tilePx.toInt() + 1),
                )
            }
        }
        // Route: real itinerary polyline when the SIU gave one, else user → stop → bus.
        val routePts = data.route.map { project(it) }.ifEmpty {
            listOfNotNull(data.user, data.stop, data.vehicles.firstOrNull()).map { project(it) }
        }
        if (routePts.size > 1) {
            val path = Path().apply {
                moveTo(routePts.first().x, routePts.first().y)
                routePts.drop(1).forEach { lineTo(it.x, it.y) }
            }
            drawPath(path, Color.White, style = Stroke(width = 11f))
            drawPath(path, Color(0xFF0B7BFF), style = Stroke(width = 6f))
        }
        fun pin(p: BusCard.Point, color: Color) {
            val o = project(p)
            val path = Path().apply {
                moveTo(o.x, o.y)
                cubicTo(o.x - 17f, o.y - 22f, o.x - 15f, o.y - 46f, o.x, o.y - 46f)
                cubicTo(o.x + 15f, o.y - 46f, o.x + 17f, o.y - 22f, o.x, o.y)
                close()
            }
            drawPath(path, color)
            drawCircle(Color.White, 7f, Offset(o.x, o.y - 31f))
        }
        data.destination?.let { pin(it, Color(0xFFF08A00)) }
        data.stop?.let { pin(it, Color(0xFF0B5ED7)) }
        for (v in data.vehicles) {
            val o = project(v)
            drawCircle(Color(0xFF0B5ED7), 24f, o)
            drawCircle(Color.White, 24f, o, style = Stroke(width = 4f))
            drawRoundRect(
                Color.White, Offset(o.x - 13f, o.y - 13f), Size(26f, 20f), CornerRadius(5f),
            )
            drawRoundRect(
                Color(0xFF0B5ED7), Offset(o.x - 9f, o.y - 9f), Size(18f, 8f), CornerRadius(3f),
            )
            drawCircle(Color.White, 4f, Offset(o.x - 8f, o.y + 11f))
            drawCircle(Color.White, 4f, Offset(o.x + 8f, o.y + 11f))
        }
        focus?.let { fp ->
            val o = project(fp)
            drawCircle(Color(0xFFFFC400), 34f, o, style = Stroke(width = 6f))
            drawCircle(Color.White, 40f, o, style = Stroke(width = 2f))
        }
        data.user?.let { u ->
            val o = project(u)
            drawCircle(Color(0xFF2EA8FF).copy(alpha = 0.28f), 34f, o)
            drawCircle(Color(0xFF0B7BFF), 15f, o)
            drawCircle(Color.White, 15f, o, style = Stroke(width = 5f))
            val label = measurer.measure(
                "Você está aqui",
                TextStyle(color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
            )
            val lx = (o.x - label.size.width / 2f).coerceIn(6f, max(6f, size.width - label.size.width - 22f))
            val ly = (o.y - label.size.height - 34f).coerceAtLeast(6f)
            drawRoundRect(
                Color(0xFF0B5ED7), Offset(lx - 8f, ly - 5f),
                Size(label.size.width + 16f, label.size.height + 10f), CornerRadius(16f),
            )
            drawText(label, topLeft = Offset(lx, ly))
        }
    }
}
