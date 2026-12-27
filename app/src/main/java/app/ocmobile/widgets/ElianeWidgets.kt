package app.ocmobile.widgets

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.SystemClock
import android.widget.RemoteViews
import app.ocmobile.MainActivity
import app.ocmobile.R
import app.ocmobile.data.BrainCommands
import app.ocmobile.data.BusCard
import app.ocmobile.data.BusPermissions
import app.ocmobile.data.ElianeModules
import app.ocmobile.voice.AssistantActivity
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.tan
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

private fun pendingFlags(): Int =
    PendingIntent.FLAG_UPDATE_CURRENT or
        if (Build.VERSION.SDK_INT >= 23) PendingIntent.FLAG_IMMUTABLE else 0

/** Home-screen widget: one tap opens Eliane straight into the voice conversation. */
class VoiceWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val views = RemoteViews(context.packageName, R.layout.widget_voice)
        val open = PendingIntent.getActivity(
            context, 9101,
            Intent(context, AssistantActivity::class.java).setAction(Intent.ACTION_ASSIST)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            pendingFlags(),
        )
        views.setOnClickPendingIntent(R.id.widget_voice_root, open)
        ids.forEach { manager.updateAppWidget(it, views) }
    }
}

/**
 * Home-screen bus widget: live SIU summary (map + short table) for the nearest
 * stop. System refresh is the Android minimum (30 min) and the refresh button
 * fetches on demand — no background GPS polling, last known location only.
 * Tap opens the full Controle de Ônibus card in the app. Without location
 * permission it says so and the tap leads to the bus permission screen.
 */
class BusWidgetProvider : AppWidgetProvider() {
    override fun onEnabled(context: Context) {
        schedule(context)
    }

    override fun onDisabled(context: Context) {
        alarmManager(context)?.cancel(refreshPendingIntent(context))
    }

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        schedule(context)
        refresh(context, manager, ids)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_REFRESH &&
            intent.getStringExtra(EXTRA_TOKEN) == refreshToken(context)
        ) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, BusWidgetProvider::class.java))
            if (ids.isNotEmpty()) refresh(context, manager, ids) else onDisabled(context)
        }
    }

    private fun refresh(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val appContext = context.applicationContext
        // Paint the last good reading immediately (never blank the widget while
        // SIU/tiles load), then replace it with the live one.
        ids.forEach { manager.updateAppWidget(it, baseViews(appContext, loading = true)) }
        val shouldStart = synchronized(refreshLock) {
            requestedIds += ids.toList()
            if (refreshRunning) false else { refreshRunning = true; true }
        }
        if (!shouldStart) return
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                while (true) {
                    val batch = synchronized(refreshLock) {
                        val copy = requestedIds.toIntArray()
                        requestedIds.clear()
                        copy
                    }
                    if (batch.isEmpty()) break
                    val views = runCatching { liveViews(appContext) }
                        .getOrElse { baseViews(appContext, error = "SIU não respondeu. Toque em atualizar.") }
                    batch.forEach { manager.updateAppWidget(it, views) }
                }
            } finally {
                synchronized(refreshLock) { refreshRunning = false }
                pending.finish()
            }
        }
    }

    private fun schedule(context: Context) {
        // Android's own widget period is 30 min and can be deferred for a long
        // time. A non-wakeup inexact alarm every 15 min keeps the home screen
        // reasonably fresh without waking a sleeping phone or polling GPS.
        val trigger = SystemClock.elapsedRealtime() + REFRESH_INTERVAL_MS
        alarmManager(context)?.setInexactRepeating(
            AlarmManager.ELAPSED_REALTIME,
            trigger,
            REFRESH_INTERVAL_MS,
            refreshPendingIntent(context),
        )
    }

    private fun alarmManager(context: Context): AlarmManager? =
        context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager

    private fun refreshPendingIntent(context: Context): PendingIntent = PendingIntent.getBroadcast(
        context,
        9103,
        Intent(context, BusWidgetProvider::class.java)
            .setAction(ACTION_REFRESH)
            .putExtra(EXTRA_TOKEN, refreshToken(context)),
        pendingFlags(),
    )

    private fun refreshToken(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs.getString(KEY_TOKEN, null)?.takeIf { it.isNotBlank() }?.let { return it }
        val token = UUID.randomUUID().toString()
        prefs.edit().putString(KEY_TOKEN, token).apply()
        return token
    }

    private fun openAppIntent(context: Context, line: String = ""): PendingIntent = PendingIntent.getActivity(
        context, 9102 + (line.filter { it.isDigit() }.toIntOrNull() ?: 0),
        Intent(context, MainActivity::class.java)
            .putExtra("eliane_widget", "bus")
            .putExtra("eliane_bus_line", line.filter { it.isDigit() }.take(6))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        pendingFlags(),
    )

    private fun baseViews(context: Context, loading: Boolean = false, error: String? = null): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_bus)
        views.setOnClickPendingIntent(R.id.widget_bus_root, openAppIntent(context))
        views.setOnClickPendingIntent(R.id.widget_bus_refresh, refreshPendingIntent(context))
        val busOff = !runCatching { ElianeModules.busOn() }.getOrDefault(true)
        val status = when {
            busOff -> "Módulo Ônibus desligado — toque para abrir a Eliane e ligar em /onibus ligar"
            error != null -> error
            !BusPermissions.hasLocation() -> "Toque para permitir a localização e ver os ônibus perto de você"
            !BusPermissions.gpsOn() -> "GPS desligado — toque para abrir e ligar a localização"
            loading -> "Consultando o SIU ao vivo…"
            else -> "Toque para abrir o Controle de Ônibus"
        }
        val rowIds = listOf(
            R.id.widget_bus_row1, R.id.widget_bus_row2, R.id.widget_bus_row3,
            R.id.widget_bus_row4, R.id.widget_bus_row5, R.id.widget_bus_row6,
        )
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val cachedAt = prefs.getLong(KEY_UPDATED_AT, 0L)
        val showCache = !busOff && cachedAt > 0L && BusPermissions.hasLocation() && BusPermissions.gpsOn()
        views.setTextViewText(
            R.id.widget_bus_stop,
            if (showCache) prefs.getString(KEY_STOP, null).orEmpty().ifBlank { "Ônibus Teresina · SIU" }
            else "Ônibus Teresina · SIU",
        )
        val cachedRows = if (showCache) {
            prefs.getString(KEY_ROWS, "").orEmpty().split(ROW_SEPARATOR).filter { it.isNotBlank() }
        } else emptyList()
        rowIds.forEachIndexed { i, id ->
            val cached = cachedRows.getOrNull(i)
            val line = cached?.substringBefore('\t').orEmpty()
            views.setTextViewText(id, cached?.substringAfter('\t', cached).orEmpty())
            if (line.isNotBlank()) views.setOnClickPendingIntent(id, openAppIntent(context, line))
        }
        if (showCache) {
            runCatching {
                BitmapFactory.decodeFile(File(context.cacheDir, MAP_CACHE).absolutePath)
            }.getOrNull()?.let { views.setImageViewBitmap(R.id.widget_bus_map, it) }
        }
        val cachedTime = if (cachedAt > 0L) {
            SimpleDateFormat("HH:mm", Locale("pt", "BR")).format(Date(cachedAt))
        } else ""
        views.setTextViewText(
            R.id.widget_bus_status,
            when {
                showCache && loading -> "Atualizando no SIU… · última leitura às $cachedTime"
                showCache && error != null -> "$error Última leitura às $cachedTime."
                else -> status
            },
        )
        return views
    }

    private suspend fun liveViews(context: Context): RemoteViews {
        if (!runCatching { ElianeModules.busOn() }.getOrDefault(true)) return baseViews(context)
        if (!BusPermissions.hasLocation() || !BusPermissions.gpsOn()) return baseViews(context)
        val loc = lastKnown(context)
            ?: return baseViews(context, error = "Sem localização recente — toque para abrir e atualizar")
        // Same SIU nearby/card builder as the natural chat answer, but fed the
        // widget's last-known fix directly: no UI permission wait, no fresh GPS.
        val card = withTimeoutOrNull(20_000) {
            BrainCommands.widgetBusCard(loc.latitude, loc.longitude)
        } ?: return baseViews(context, error = "SIU demorou — toque em atualizar.")
        val views = baseViews(context)
        views.setTextViewText(
            R.id.widget_bus_stop,
            card.locationLabel.ifBlank { "Ônibus perto de você" },
        )
        val rowIds = listOf(
            R.id.widget_bus_row1, R.id.widget_bus_row2, R.id.widget_bus_row3,
            R.id.widget_bus_row4, R.id.widget_bus_row5, R.id.widget_bus_row6,
        )
        // Same complete both-ways list as the card, summarized: centro-bound and
        // bairro-bound rows, each tappable to open that bus on the live map.
        card.rows.take(6).forEachIndexed { i, r ->
            val dir = when (r.direction) {
                "indo para o centro" -> "→ centro"
                "saindo do centro" -> "→ bairro"
                else -> r.destination
            }
            views.setTextViewText(
                rowIds[i],
                "🚌 ${r.line}  $dir  ·  ${r.status}  ·  ${r.scheduled}  ·  ${r.location}",
            )
            views.setOnClickPendingIntent(rowIds[i], openAppIntent(context, r.line))
        }
        // Clear stale per-line taps inherited from the cached paint.
        rowIds.drop(card.rows.take(6).size).forEach {
            views.setTextViewText(it, "")
            views.setOnClickPendingIntent(it, openAppIntent(context))
        }
        if (card.rows.isEmpty()) {
            views.setTextViewText(R.id.widget_bus_row1, card.emptyNote.ifBlank { "Nenhuma previsão agora no SIU" })
        }
        val time = SimpleDateFormat("HH:mm", Locale("pt", "BR")).format(Date(card.updatedAt))
        views.setTextViewText(R.id.widget_bus_status, "SIU ao vivo · atualizado às $time · toque num ônibus para ver onde está")
        val bitmap = mapBitmap(card, loc)
        bitmap?.let { views.setImageViewBitmap(R.id.widget_bus_map, it) }
        saveCache(context, card, bitmap)
        return views
    }

    private fun saveCache(context: Context, card: BusCard.Data, bitmap: Bitmap?) {
        // Persist only the already-rendered summary (no coordinates/API data),
        // so a refresh/process restart paints instantly instead of going blank.
        val renderedRows = card.rows.take(6).map { r ->
            val dir = when (r.direction) {
                "indo para o centro" -> "→ centro"
                "saindo do centro" -> "→ bairro"
                else -> r.destination
            }
            "${r.line}\t🚌 ${r.line}  $dir  ·  ${r.status}  ·  ${r.scheduled}  ·  ${r.location}"
        }.ifEmpty {
            listOf("\t" + card.emptyNote.ifBlank { "Nenhuma previsão agora no SIU" })
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_STOP, card.locationLabel.ifBlank { "Ônibus perto de você" })
            .putString(KEY_ROWS, renderedRows.joinToString(ROW_SEPARATOR))
            .putLong(KEY_UPDATED_AT, card.updatedAt)
            .apply()
        if (bitmap != null) runCatching {
            File(context.cacheDir, MAP_CACHE).outputStream().use {
                bitmap.compress(Bitmap.CompressFormat.PNG, 90, it)
            }
        }
    }

    /** Last known fix only (never wakes GPS from the widget): newest provider wins. */
    private fun lastKnown(context: Context): Location? {
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return null
        return listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER)
            .mapNotNull { p -> runCatching { lm.getLastKnownLocation(p) }.getOrNull() }
            .maxByOrNull { it.time }
            ?.takeIf { System.currentTimeMillis() - it.time < 30 * 60_000 }
    }

    /**
     * Small real map: one OpenStreetMap tile centered on the user with user/stop/
     * vehicle pins and the route projected onto it. Offline it falls back to a
     * schematic relative-position drawing — pins only where SIU gave coordinates.
     */
    private suspend fun mapBitmap(card: BusCard.Data, loc: Location): Bitmap? = withContext(Dispatchers.IO) {
        val user = card.user ?: BusCard.Point(loc.latitude, loc.longitude, "Você está aqui")
        val size = 640
        val bmp = Bitmap.createBitmap(size, size / 2, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(Color.rgb(6, 43, 91))
        val zoom = 15
        val n = Math.pow(2.0, zoom.toDouble())
        fun worldX(lng: Double) = (lng + 180.0) / 360.0 * n * 256.0
        fun worldY(lat: Double): Double {
            val rad = lat * PI / 180.0
            return (1.0 - ln(tan(rad) + 1.0 / cos(rad)) / PI) / 2.0 * n * 256.0
        }
        val cx = worldX(user.lng)
        val cy = worldY(user.lat)
        fun px(p: BusCard.Point): Pair<Float, Float> =
            ((worldX(p.lng) - cx) + size / 2).toFloat() to ((worldY(p.lat) - cy) + size / 4).toFloat()

        // OSM tile under the pins (best effort; schematic grid when offline).
        val tileX = floor(cx / 256.0).toInt()
        val tileY = floor(cy / 256.0).toInt()
        val tiles = coroutineScope {
            (-1..1).flatMap { dx -> (-1..0).map { dy -> dx to dy } }.map { (dx, dy) ->
                async(Dispatchers.IO) {
                    val tile = runCatching {
                        val conn = URL("https://tile.openstreetmap.org/$zoom/${tileX + dx}/${tileY + dy}.png")
                            .openConnection() as HttpURLConnection
                        conn.connectTimeout = 2_500
                        conn.readTimeout = 2_500
                        conn.setRequestProperty("User-Agent", "Eliane Android bus widget")
                        conn.inputStream.use { BitmapFactory.decodeStream(it) }
                    }.getOrNull()
                    Triple(dx, dy, tile)
                }
            }.awaitAll()
        }
        var drewTile = false
        tiles.forEach { (dx, dy, tile) ->
            if (tile != null) {
                val left = ((tileX + dx) * 256.0 - cx + size / 2).toFloat()
                val top = ((tileY + dy) * 256.0 - cy + size / 4).toFloat()
                canvas.drawBitmap(tile, left, top, null)
                drewTile = true
            }
        }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        if (!drewTile) {
            paint.color = Color.rgb(29, 111, 209)
            paint.strokeWidth = 2f
            for (x in 0..size step 64) canvas.drawLine(x.toFloat(), 0f, x.toFloat(), (size / 2).toFloat(), paint)
            for (y in 0..size / 2 step 64) canvas.drawLine(0f, y.toFloat(), size.toFloat(), y.toFloat(), paint)
        }
        if (card.route.size > 1) {
            val path = Path()
            card.route.forEachIndexed { i, p ->
                val (x, y) = px(p)
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            paint.style = Paint.Style.STROKE
            paint.color = Color.rgb(46, 168, 255)
            paint.strokeWidth = 7f
            canvas.drawPath(path, paint)
            paint.style = Paint.Style.FILL
        }
        fun pin(p: BusCard.Point?, color: Int, radius: Float) {
            if (p == null) return
            val (x, y) = px(p)
            if (x < -20 || x > size + 20 || y < -20 || y > size / 2 + 20) return
            paint.color = Color.WHITE
            canvas.drawCircle(x, y, radius + 3f, paint)
            paint.color = color
            canvas.drawCircle(x, y, radius, paint)
        }
        card.vehicles.forEach { pin(it, Color.rgb(255, 140, 0), 11f) }
        pin(card.stop, Color.rgb(46, 230, 107), 12f)
        pin(user, Color.rgb(30, 110, 255), 13f)
        bmp
    }

    companion object {
        const val ACTION_REFRESH = "app.ocmobile.action.BUS_WIDGET_REFRESH"
        private const val EXTRA_TOKEN = "eliane_bus_widget_token"
        private const val PREFS = "bus_widget"
        private const val KEY_TOKEN = "refresh_token"
        private const val KEY_STOP = "last_stop"
        private const val KEY_ROWS = "last_rows"
        private const val KEY_UPDATED_AT = "last_updated_at"
        private const val MAP_CACHE = "bus_widget_map.png"
        private const val ROW_SEPARATOR = "\u001f"
        private const val REFRESH_INTERVAL_MS = 15 * 60_000L
        private val refreshLock = Any()
        private val requestedIds = linkedSetOf<Int>()
        private var refreshRunning = false
    }
}
