package app.ocmobile.data

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.AlarmManager
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.content.ContextCompat
import app.ocmobile.Graph
import app.ocmobile.MainActivity
import app.ocmobile.R
import app.ocmobile.api.bool
import app.ocmobile.api.str
import kotlinx.coroutines.sync.Mutex
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/**
 * Favourite stops and "the bus is near" notifications.
 *
 * Alerts are stored as a small JSON list in [Prefs.busAlertsJson], read straight from
 * SharedPreferences so a fresh process (boot, update, alarm) sees the same alerts as the UI.
 * While any alert is enabled, [BusAlertService] runs as a light foreground service polling the
 * SIU every ~45 s — independent of the local server / chosen brain — and an alarm chain acts as
 * a safety net that revives the check if the process is killed and reschedules after boot or an
 * app update. Only real-time forecasts ("5 Minutos") count; scheduled departures
 * ("SAÍDA: HH:MM") are ignored because they are not the bus approaching. A notification is shown
 * when the matching bus is within the alert's threshold, with a cooldown so the same vehicle does
 * not buzz twice in a row. Android still stops everything after a force-stop until the app is
 * opened again, and aggressive battery savers can delay the alarm fallback.
 */
object BusAlerts {
    private const val CHANNEL = "bus_alerts"
    private const val POLL_MS = 45_000L
    private const val SAME_VEHICLE_COOLDOWN_MS = 12 * 60_000L
    private const val OTHER_COOLDOWN_MS = 2 * 60_000L
    private const val NOTIFICATION_ID_BASE = 0x3000
    const val ACTION_CHECK = "app.ocmobile.BUS_ALERT_CHECK"
    private const val ALARM_REQUEST = 0xB051
    private const val ALARM_MS = 60_000L

    data class Alert(
        val id: String,
        val stopCode: Long,
        val stopName: String,
        val line: String = "",
        val thresholdMin: Int = 8,
        val enabled: Boolean = true,
        val createdAt: Long = 0L,
        val lastNotifiedAt: Long = 0L,
        val lastVehicle: String = "",
    )

    @Volatile private var appCtx: Context? = null
    private val ctx: Context get() = appCtx ?: Graph.app.also { appCtx = it.applicationContext }
    private val nm: NotificationManager get() = ctx.getSystemService(NotificationManager::class.java)
    private val tickMutex = Mutex()
    private val storeLock = Any()

    /** Remember the application context from a service/receiver before Graph is touched. */
    fun attach(context: Context) { appCtx = context.applicationContext }
    private fun t(s: String) = I18n.t(s)

    @Volatile var lastCheckedAt: Long = 0L
        private set

    // ---------- storage ----------

    fun list(): List<Alert> {
        val stored = runCatching {
            ctx.getSharedPreferences("oc", Context.MODE_PRIVATE).getString("bus_alerts", "[]") ?: "[]"
        }.getOrDefault("[]")
        val raw = runCatching { app.ocmobile.api.OcJson.parseToJsonElement(stored) }.getOrNull() as? JsonArray ?: return emptyList()
        return raw.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val id = o.str("id")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val stop = o.str("stop_code")?.toLongOrNull() ?: return@mapNotNull null
            Alert(
                id = id,
                stopCode = stop,
                stopName = o.str("stop_name").orEmpty(),
                line = o.str("line").orEmpty(),
                thresholdMin = (o.str("threshold_min")?.toIntOrNull() ?: 8).coerceIn(1, 60),
                enabled = o.bool("enabled") ?: true,
                createdAt = o.str("created_at")?.toLongOrNull() ?: 0L,
                lastNotifiedAt = o.str("last_notified_at")?.toLongOrNull() ?: 0L,
                lastVehicle = o.str("last_vehicle").orEmpty(),
            )
        }
    }

    fun save(alerts: List<Alert>) {
        val arr = buildJsonArray {
            alerts.forEach { a ->
                add(buildJsonObject {
                    put("id", a.id)
                    put("stop_code", a.stopCode.toString())
                    put("stop_name", a.stopName)
                    put("line", a.line)
                    put("threshold_min", a.thresholdMin.toString())
                    put("enabled", a.enabled)
                    put("created_at", a.createdAt.toString())
                    put("last_notified_at", a.lastNotifiedAt.toString())
                    put("last_vehicle", a.lastVehicle)
                })
            }
        }
        val json = arr.toString()
        synchronized(storeLock) {
            // commit(), not apply(): an alert created just before the process dies must survive.
            runCatching { ctx.getSharedPreferences("oc", Context.MODE_PRIVATE).edit().putString("bus_alerts", json).commit() }
        }
        // Keep the Compose state in sync when the UI process is the one running.
        if (Graph.isPrefsReady()) runCatching { Graph.prefs.busAlertsJson = json }
    }

    private fun pluginOn(): Boolean = runCatching {
        val off = ctx.getSharedPreferences("oc", Context.MODE_PRIVATE)
            .getString("eliane_plugins_off", "").orEmpty().split(',').filter { it.isNotBlank() }
        "onibus" !in off
    }.getOrDefault(true)

    fun hasEnabledAlerts(): Boolean = pluginOn() && list().any { it.enabled }

    /** Adds a favourite stop/line alert. Repeating the same stop+line updates the existing one. */
    fun add(stopCode: Long, stopName: String, line: String = "", thresholdMin: Int = 8): Alert {
        val cleanLine = line.trim()
        val threshold = thresholdMin.coerceIn(1, 60)
        val all = list().toMutableList()
        val same = all.indexOfFirst { it.stopCode == stopCode && it.line.equals(cleanLine, ignoreCase = true) }
        if (same >= 0) {
            val updated = all[same].copy(stopName = stopName.ifBlank { all[same].stopName }, thresholdMin = threshold, enabled = true)
            all[same] = updated
            save(all)
            reconcile()
            return updated
        }
        val now = System.currentTimeMillis()
        val id = "bus-" + now.toString(36) + "-" + (all.size + 1)
        val a = Alert(id = id, stopCode = stopCode, stopName = stopName.ifBlank { "Stop $stopCode" }, line = cleanLine, thresholdMin = threshold, enabled = true, createdAt = now)
        all.add(a)
        save(all)
        reconcile()
        return a
    }

    fun remove(id: String) {
        val left = list().filterNot { it.id == id }
        save(left)
        runCatching { nm.cancel(notificationId(id)) }
        reconcile()
    }

    fun setEnabled(id: String, enabled: Boolean) {
        save(list().map { if (it.id == id) it.copy(enabled = enabled) else it })
        if (!enabled) runCatching { nm.cancel(notificationId(id)) }
        reconcile()
    }

    /** Turn every alert off (persistent-notification action) and stop service + alarm. */
    fun disableAll() {
        save(list().map { it.copy(enabled = false) })
        reconcile()
    }

    fun setThreshold(id: String, minutes: Int) {
        save(list().map { if (it.id == id) it.copy(thresholdMin = minutes.coerceIn(1, 60)) else it })
    }

    // ---------- notifications ----------

    private fun ensureChannel() {
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, t("Bus alerts"), NotificationManager.IMPORTANCE_HIGH).apply {
                    description = t("A favourite bus is close to your stop")
                    lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                },
            )
        }
    }

    private fun notificationId(id: String) = NOTIFICATION_ID_BASE + (id.hashCode() and 0xfff)

    private fun notifyAlert(alert: Alert, arrival: SiuBus.Arrival) {
        ensureChannel()
        val open = PendingIntent.getActivity(
            ctx, notificationId(alert.id),
            Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra("open_bus", true),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val title = t("Bus ${arrival.line} nearby")
        val text = t("Line ${arrival.line}: ${arrival.forecast} at ${t(alert.stopName)}")
        runCatching {
            nm.notify(
                notificationId(alert.id),
                Notification.Builder(ctx, CHANNEL)
                    .setSmallIcon(R.drawable.ic_stat)
                    .setContentTitle(title)
                    .setContentText(text)
                    .setStyle(Notification.BigTextStyle().bigText(text))
                    .setContentIntent(open)
                    .setAutoCancel(true)
                    .setCategory(Notification.CATEGORY_ALARM)
                    .build(),
            )
        }
    }

    // ---------- polling ----------

    /** App opened / alert changed: make service + alarm match the enabled alerts. */
    fun start() = reconcile()

    /**
     * Single source of truth for the persistent machinery: enabled alert(s) and the bus
     * plugin on -> light foreground service + alarm safety net; otherwise both stop.
     * Safe to call from UI, service, receiver, boot and package-replaced.
     */
    fun reconcile(context: Context? = null) {
        if (context != null) attach(context)
        runCatching { ensureChannel() }
        if (hasEnabledAlerts()) {
            scheduleAlarm()
            runCatching {
                ContextCompat.startForegroundService(ctx, Intent(ctx, BusAlertService::class.java))
            }
            // If Android refuses the foreground start from this context (background limits),
            // the alarm chain still checks every minute and retries the service from there.
        } else {
            cancelAlarm()
            runCatching { ctx.stopService(Intent(ctx, BusAlertService::class.java)) }
        }
    }

    private fun alarmIntent(): PendingIntent = PendingIntent.getBroadcast(
        ctx, ALARM_REQUEST,
        Intent(ctx, BusAlertReceiver::class.java).setAction(ACTION_CHECK),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    fun scheduleAlarm(delayMs: Long = ALARM_MS) {
        if (!hasEnabledAlerts()) return
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return
        val at = System.currentTimeMillis() + delayMs.coerceAtLeast(5_000L)
        runCatching {
            if (Build.VERSION.SDK_INT >= 31 && !am.canScheduleExactAlarms())
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, alarmIntent())
            else
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, alarmIntent())
        }.onFailure {
            runCatching { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, alarmIntent()) }
        }
    }

    fun cancelAlarm() {
        runCatching { ctx.getSystemService(AlarmManager::class.java)?.cancel(alarmIntent()) }
    }

    /** One SIU check. Serialized: service loop and alarm fallback never double-notify. */
    suspend fun checkNow() {
        if (!tickMutex.tryLock()) return
        try { tick() } finally { tickMutex.unlock() }
    }

    private suspend fun tick() {
        if (!pluginOn()) return
        val alerts = list()
        if (alerts.isEmpty()) return
        if (!runCatching { nm.areNotificationsEnabled() }.getOrDefault(true)) return
        var updated = false
        val out = alerts.toMutableList()
        for (i in alerts.indices) {
            val a = alerts[i]
            if (!a.enabled) continue
            val fc = runCatching { SiuBus.arrivals(a.stopCode) }.getOrNull() ?: continue
            val matching = mutableListOf<SiuBus.Arrival>()
            for (arr in fc.arrivals) {
                if (!arr.realtime) continue
                val mins = arr.minutes ?: continue
                if (mins > a.thresholdMin) continue
                if (a.line.isNotBlank() && !SiuBus.arrivalMatchesLine(arr, a.line)) continue
                matching.add(arr)
            }
            val hit = matching.minByOrNull { it.minutes ?: Int.MAX_VALUE }
            val now = System.currentTimeMillis()
            if (hit == null) continue
            val sameVehicle = hit.vehicle != null && hit.vehicle == a.lastVehicle
            val since = now - a.lastNotifiedAt
            val skip = since < OTHER_COOLDOWN_MS || (sameVehicle && since < SAME_VEHICLE_COOLDOWN_MS)
            if (skip) continue
            notifyAlert(a, hit)
            out[i] = a.copy(lastNotifiedAt = now, lastVehicle = hit.vehicle.orEmpty())
            updated = true
        }
        lastCheckedAt = System.currentTimeMillis()
        if (updated) {
            // Merge into the current list by id: an alert removed/disabled while the SIU
            // request was in flight must not be resurrected by this stale snapshot.
            val notified = out.filter { it.lastNotifiedAt != alerts.firstOrNull { a -> a.id == it.id }?.lastNotifiedAt }
                .associateBy { it.id }
            save(list().map { cur -> notified[cur.id]?.let { cur.copy(lastNotifiedAt = it.lastNotifiedAt, lastVehicle = it.lastVehicle) } ?: cur })
        }
    }

    // ---------- agent-facing summaries ----------

    private suspend fun alertJson(a: Alert, withForecast: Boolean): JsonObject {
        val fc = if (withForecast) runCatching { SiuBus.arrivals(a.stopCode) }.getOrNull() else null
        val matching = mutableListOf<SiuBus.Arrival>()
        if (fc != null) {
            for (arr in fc.arrivals) {
                if (a.line.isNotBlank() && !SiuBus.arrivalMatchesLine(arr, a.line)) continue
                matching.add(arr)
            }
        }
        val next = matching.sortedWith(compareBy({ if (it.realtime) 0 else 1 }, { it.minutes ?: Int.MAX_VALUE })).take(3)
        return buildJsonObject {
            put("id", a.id)
            put("stop_code", a.stopCode)
            put("stop_name", a.stopName)
            put("line", a.line)
            put("threshold_min", a.thresholdMin)
            put("enabled", a.enabled)
            putJsonArray("next") {
                next.forEach { arr ->
                    add(buildJsonObject {
                        put("line", arr.line)
                        put("line_name", arr.lineName)
                        put("forecast", arr.forecast)
                        put("real_time", arr.realtime)
                        arr.minutes?.let { put("minutes", it) }
                        arr.vehicle?.let { put("vehicle", it) }
                    })
                }
            }
        }
    }

    suspend fun listJson(withForecast: Boolean = true): String {
        val alerts = list()
        val items = ArrayList<JsonObject>(alerts.size)
        for (a in alerts) items.add(alertJson(a, withForecast))
        return buildJsonObject {
            putJsonArray("alerts") { items.forEach { add(it) } }
            if (alerts.isEmpty()) put("note", "Nenhuma parada favorita ainda. Use bus_alert_add para criar um alerta.")
            put("polling_seconds", (POLL_MS / 1000).toInt())
            put("works_with_app_closed", true)
        }.toString()
    }

    suspend fun addJson(alert: Alert): String = alertJson(alert, withForecast = true).toString()
}
