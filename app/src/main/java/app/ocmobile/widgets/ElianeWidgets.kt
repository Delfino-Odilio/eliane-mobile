package app.ocmobile.widgets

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
import android.widget.RemoteViews
import app.ocmobile.MainActivity
import app.ocmobile.R
import app.ocmobile.data.BrainCommands
import app.ocmobile.data.BusCard
import app.ocmobile.data.BusPermissions
import app.ocmobile.voice.AssistantActivity
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.tan
import kotlinx.coroutines.CoroutineScope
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
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        refresh(context, manager, ids)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_REFRESH && intent.getStringExtra(EXTRA_TOKEN) == refreshToken(context)) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, BusWidgetProvider::class.java))
            if (ids.isNotEmpty()) refresh(context, manager, ids)
        }
    }

    private fun refresh(context: Context, manager: AppWidgetManager, ids: IntArray) {
        // Immediate paint (loading / permission state), then live data replaces it.
        ids.forEach { manager.updateAppWidget(it, baseViews(context, loading = true)) }
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val views = runCatching { liveViews(context) }
                    .getOrElse { baseViews(context, error = "SIU não respondeu. Toque em atualizar.") }
                ids.forEach { manager.updateAppWidget(it, views) }
            } finally {
                pending.finish()
            }
        }
    }

    private fun openAppIntent(context: Context): PendingIntent = PendingIntent.getActivity(
        context, 9102,
        Intent(context, MainActivity::class.java)
            .putExtra("eliane_widget", "bus")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        pendingFlags(),
    )

    private fun baseViews(context: Context, loading: Boolean = false, error: String? = null): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_bus)
        views.setOnClickPendingIntent(R.id.widget_bus_root, openAppIntent(context))
        views.setOnClickPendingIntent(
            R.id.widget_bus_refresh,
            PendingIntent.getBroadcast(
                context, 9103,
                Intent(context, BusWidgetProvider::class.java).setAction(ACTION_REFRESH)
                    .putExtra(EXTRA_TOKEN, refreshToken(context)),
                pendingFlags(),
            ),
        )
        val status = when {
            error != null -> error
            !BusPermissions.hasLocation() -> "Toque para permitir a localização e ver os ônibus perto de você"
            !BusPermissions.gpsOn() -> "GPS desligado — toque para abrir e ligar a localização"
            loading -> "Consultando o SIU ao vivo…"
            else -> "Toque para abrir o Controle de Ônibus"
        }
        views.setTextViewText(R.id.widget_bus_status, status)
        views.setTextViewText(R.id.widget_bus_stop, "Ônibus Teresina · SIU")
        listOf(R.id.widget_bus_row1, R.id.widget_bus_row2, R.id.widget_bus_row3, R.id.widget_bus_row4)
            .forEach { views.setTextViewText(it, "") }
        return views
    }

    private suspend fun liveViews(context: Context): RemoteViews {
        if (!BusPermissions.hasLocation() || !BusPermissions.gpsOn()) return baseViews(context)
        val loc = lastKnown(context)
            ?: return baseViews(context, error = "Sem localização recente — toque para abrir e atualizar")
        // Reuse the exact natural-question path (SIU live, card payload), so the
        // widget can never show different/invented data from the chat answer.
        val reply = withTimeoutOrNull(25_000) {
            BrainCommands.handle("qual ônibus tá perto de mim?")
        } ?: return baseViews(context, error = "SIU demorou — toque em atualizar")
        val parsed = BusCard.parse(reply.text)
        val card = parsed.card ?: return baseViews(context, error = parsed.text.lineSequence().firstOrNull().orEmpty())
        val views = baseViews(context)
        views.setTextViewText(
            R.id.widget_bus_stop,
            card.locationLabel.ifBlank { "Ônibus perto de você" },
        )
        val rowIds = listOf(R.id.widget_bus_row1, R.id.widget_bus_row2, R.id.widget_bus_row3, R.id.widget_bus_row4)
        card.rows.take(4).forEachIndexed { i, r ->
            views.setTextViewText(
                rowIds[i],
                "${r.line}  ${r.destination}  ·  ${r.status}  ·  ${r.scheduled}",
            )
        }
        if (card.rows.isEmpty()) {
            views.setTextViewText(R.id.widget_bus_row1, card.emptyNote.ifBlank { "Nenhuma previsão agora no SIU" })
        }
        val time = SimpleDateFormat("HH:mm", Locale("pt", "BR")).format(Date(card.updatedAt))
        views.setTextViewText(R.id.widget_bus_status, "SIU ao vivo · atualizado às $time · toque para abrir")
        mapBitmap(card, loc)?.let { views.setImageViewBitmap(R.id.widget_bus_map, it) }
        return views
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
        var drewTile = false
        for (dx in -1..1) for (dy in -1..0) {
            val tile = runCatching {
                val conn = URL("https://tile.openstreetmap.org/$zoom/${tileX + dx}/${tileY + dy}.png")
                    .openConnection() as HttpURLConnection
                conn.connectTimeout = 4_000
                conn.readTimeout = 4_000
                conn.setRequestProperty("User-Agent", "Eliane Android bus widget")
                conn.inputStream.use { BitmapFactory.decodeStream(it) }
            }.getOrNull()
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
        private const val EXTRA_TOKEN = "eliane_widget_token"

        // The receiver is exported for AppWidget system updates; a private token
        // stops another app from firing the custom refresh (network/battery) itself.
        private fun refreshToken(context: Context): String {
            val prefs = context.getSharedPreferences("oc", Context.MODE_PRIVATE)
            prefs.getString("bus_widget_token", null)?.let { return it }
            val bytes = ByteArray(24)
            java.security.SecureRandom().nextBytes(bytes)
            val token = android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP)
            prefs.edit().putString("bus_widget_token", token).apply()
            return token
        }
    }
}
