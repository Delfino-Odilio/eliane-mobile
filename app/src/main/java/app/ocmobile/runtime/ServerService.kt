package app.ocmobile.runtime

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
import android.os.PowerManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import app.ocmobile.Graph
import app.ocmobile.MainActivity
import app.ocmobile.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

/** Foreground service that hosts the `opencode serve` process. */
class ServerService : Service() {
    companion object {
        const val ACTION_START = "app.ocmobile.START"
        const val ACTION_STOP = "app.ocmobile.STOP"
        /** "Keep CPU awake" changed while the server runs: take or let go of the wakelock now (issue #25). */
        const val ACTION_WAKE = "app.ocmobile.WAKE"
        /** Whether the CPU wakelock is held right now, for the Server screen. */
        var wakeHeld by androidx.compose.runtime.mutableStateOf(false)
            private set
        private const val CHANNEL = "server"
        private const val ID = 1
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main + kotlinx.coroutines.CoroutineExceptionHandler { _, e -> android.util.Log.e("eliane", "server service job failed", e) }) // i18n-ignore
    private var job: Job? = null
    private var wake: PowerManager.WakeLock? = null
    /** Newest startId seen: stopSelf(latestStartId) never kills a newer start's service. */
    private var latestStartId = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        latestStartId = startId
        createChannel()
        startForeground(ID, notification("Starting server…"))
        when (intent?.action) {
            ACTION_STOP -> {
                Graph.runtime.stopServer()
                stopSelf(startId)
                return START_NOT_STICKY
            }
            ACTION_WAKE -> {
                // Wake only moves the wakelock; it never launches the supervisor.
                // With no supervisor job there is nothing to keep foreground for.
                applyWake()
                if (job == null || job?.isCompleted == true) {
                    stopSelf(startId)
                    return START_NOT_STICKY
                }
                return START_STICKY
            }
            ACTION_START -> {
                // A start intent delivered after the user already stopped is stale:
                // desired state is the truth, do not resurrect the server.
                if (!Graph.runtime.desiredRunning) {
                    stopSelf(startId)
                    return START_NOT_STICKY
                }
            }
            null -> {
                // Sticky restart after the system killed us: re-adopt the desired
                // state (startServer also redispatches ACTION_START, which the job
                // guard below absorbs), then fall through to host the supervisor.
                Graph.runtime.startServer()
            }
        }
        applyWake()
        if (job == null || job?.isCompleted == true) {
            job = scope.launch {
                val collector = launch {
                    Graph.runtime.state.collect { s ->
                        val text = when (s) {
                            is RuntimeState.Running -> "OpenCode ${s.version}, localhost:${Graph.prefs.serverPort}"
                            is RuntimeState.Crashed -> "Server crashed"
                            else -> "Starting server…"
                        }
                        getSystemService(NotificationManager::class.java).notify(ID, notification(text))
                    }
                }
                try {
                    Graph.runtime.supervise()
                } finally {
                    collector.cancel()
                    job = null
                    // Still wanted: supervise() redispatched a fresh start, so this
                    // instance must not stop the service out from under it.
                    if (!Graph.runtime.desiredRunning) stopSelf(latestStartId)
                }
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        Graph.runtime.requestStop()
        scope.cancel()
        wake?.let { if (it.isHeld) it.release() }
        wake = null; wakeHeld = false
        super.onDestroy()
    }

    /** Holds the CPU wakelock exactly when "Keep CPU awake" is on; called on start and whenever the switch moves. */
    private fun applyWake() {
        if (Graph.prefs.keepAwake && wake == null) {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            wake = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ocmobile:server").apply { setReferenceCounted(false); acquire() }
        } else if (!Graph.prefs.keepAwake) {
            wake?.let { if (it.isHeld) it.release() }
            wake = null
        }
        wakeHeld = wake?.isHeld == true
    }

    private fun createChannel() {
        val nm = getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, app.ocmobile.data.I18n.t("OpenCode server"), NotificationManager.IMPORTANCE_LOW))
        }
    }

    private fun notification(text: String): Notification {
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(
            this, 1, Intent(this, ServerService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE
        )
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle("OpenCode")
            .setContentText(app.ocmobile.data.I18n.t(text))
            .setContentIntent(open)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, app.ocmobile.data.I18n.t("Stop"), stop).build())
            .build()
    }
}
