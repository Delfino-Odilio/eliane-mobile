package app.ocmobile.data

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.IBinder
import app.ocmobile.MainActivity
import app.ocmobile.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Light foreground service that keeps bus alerts alive with the app closed.
 *
 * It exists only while at least one alert is enabled (and the bus plugin is on): a visible,
 * low-importance notification says so, with an action to turn every alert off. It polls the
 * SIU every ~45 s and does nothing else — no local server, no brain, no GPS. If Android kills
 * the process anyway, [BusAlertReceiver]'s alarm chain revives the check; after boot or an app
 * update the receiver reschedules everything. A force-stop still stops it until the app is
 * opened again (an Android rule no app can bypass), and aggressive battery savers can delay
 * the alarm fallback — the settings text says both plainly.
 */
class BusAlertService : Service() {
    companion object {
        const val ACTION_STOP_ALERTS = "app.ocmobile.BUS_ALERTS_OFF"
        private const val CHANNEL = "bus_alerts_service"
        private const val ID = 0xB050
        private const val POLL_MS = 45_000L
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        BusAlerts.attach(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        BusAlerts.attach(this)
        if (intent?.action == ACTION_STOP_ALERTS) {
            BusAlerts.disableAll()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        if (!BusAlerts.hasEnabledAlerts()) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf(startId)
            return START_NOT_STICKY
        }
        startForeground(ID, notification())
        BusAlerts.scheduleAlarm()
        if (job == null || job?.isCompleted == true) {
            job = scope.launch {
                while (isActive) {
                    runCatching { BusAlerts.checkNow() }
                    if (!BusAlerts.hasEnabledAlerts()) {
                        BusAlerts.reconcile(this@BusAlertService)
                        break
                    }
                    delay(POLL_MS)
                }
            }
        }
        return START_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Swiped away from recents: the alert must keep working. The foreground service
        // normally survives this; the alarm is the safety net if the OEM kills us anyway.
        BusAlerts.scheduleAlarm(30_000L)
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        job?.cancel()
        scope.cancel()
        super.onDestroy()
    }

    private fun notification(): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, "Alerta de ônibus ativo", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "A Eliane acompanha seu ônibus no SIU mesmo com o app fechado"
                    setShowBadge(false)
                },
            )
        }
        val alerts = BusAlerts.list().filter { it.enabled }
        val first = alerts.firstOrNull()
        val text = when {
            first == null -> "Acompanhando o SIU"
            alerts.size == 1 && first.line.isNotBlank() ->
                "Linha ${first.line} · parada ${first.stopName} · aviso a ${first.thresholdMin} min"
            alerts.size == 1 -> "Parada ${first.stopName} · aviso a ${first.thresholdMin} min"
            else -> "${alerts.size} alertas acompanhando o SIU"
        }
        val open = PendingIntent.getActivity(
            this, ID,
            Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra("open_bus", true),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val stop = PendingIntent.getService(
            this, ID + 1,
            Intent(this, BusAlertService::class.java).setAction(ACTION_STOP_ALERTS),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle("Alerta de ônibus ativo")
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(
                "$text. Funciona com o app fechado; usa pouca bateria e para sozinho sem alertas ativos."))
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(0, "Desativar alertas", stop)
            .build()
    }
}

/**
 * Alarm safety net + boot/update restart for bus alerts.
 *
 * The alarm fires about once a minute while an alert is enabled: it runs one SIU check even
 * if the process was dead, tries to bring the foreground service back, and schedules the next
 * alarm. Boot and package-replaced reschedule the chain, so alerts survive a restart and an
 * update without opening the app.
 */
class BusAlertReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        BusAlerts.attach(context)
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            "android.intent.action.QUICKBOOT_POWERON" -> {
                if (BusAlerts.hasEnabledAlerts()) {
                    // Exact-alarm chain first (always allowed), service from the alarm tick:
                    // starting a foreground service straight from boot is restricted.
                    BusAlerts.scheduleAlarm(15_000L)
                }
            }
            BusAlerts.ACTION_CHECK -> {
                if (!BusAlerts.hasEnabledAlerts()) {
                    BusAlerts.reconcile(context)
                    return
                }
                val pending = goAsync()
                CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                    try {
                        runCatching { BusAlerts.checkNow() }
                    } finally {
                        // Revive the service (exact alarms are exempt from background FGS
                        // limits) and always keep the chain going while alerts exist.
                        runCatching { BusAlerts.reconcile(context) }
                        pending.finish()
                    }
                }
            }
        }
    }
}
