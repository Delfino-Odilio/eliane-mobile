package app.ocmobile.api

import app.ocmobile.Graph
import app.ocmobile.runtime.RuntimeController
import app.ocmobile.runtime.RuntimeState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.isActive
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject

/** One global SSE connection to `/global/event`: events of all projects and sessions. */
class EventHub(private val api: OpenCodeApi, private val runtime: RuntimeController) {
    data class Event(val directory: String?, val type: String, val props: JsonObject)

    val events = MutableSharedFlow<Event>(extraBufferCapacity = 1024)
    val connected = MutableStateFlow(false)
    /** Clear status for the UI/log: "conectado", "reconectando…", "servidor local parado". */
    val status = MutableStateFlow("servidor local parado")
    /** Grows on every (re)connect: subscribers must reload their state. */
    val generation = MutableStateFlow(0)

    fun start(scope: CoroutineScope) {
        scope.launch {
            // Connect to the local server when it runs, or to the selected remote device.
            combine(runtime.state, Graph.devices.activeId) { s, d -> if (d.isNotEmpty()) "remote:$d" else if (s is RuntimeState.Running) "local" else "" }
                .distinctUntilChanged()
                .collectLatest { target ->
                    if (target.isNotEmpty()) connectLoop(local = target == "local")
                    else { connected.value = false; status.value = "servidor local parado" }
                }
        }
    }

    private suspend fun connectLoop(local: Boolean) {
        var backoff = 500L
        // since when the stream hasn't opened; the server on this phone answering its health check but never letting
        // the stream open (seen right after a first install) is restarted once a minute at most, and each failure
        // goes to the server log, so Settings → OpenCode → Log shows why
        var failingSince = 0L
        var restarted = 0L
        while (currentCoroutineContext().isActive) {
            var opened = false
            try {
                val openedAt = System.currentTimeMillis()
                withContext(Dispatchers.IO) { stream { opened = true; failingSince = 0L } }
                if (System.currentTimeMillis() - openedAt > 10_000) backoff = 500L
            } catch (e: Exception) {
                // A timeout/close AFTER the stream opened is not an error and must not drop a
                // running turn: reconnect quietly below. Only a stream that never opens is logged.
                if (e !is kotlinx.coroutines.CancellationException && !opened &&
                    e !is java.net.SocketTimeoutException) {
                    runtime.logLine("event stream: ${e.javaClass.simpleName} ${e.message ?: ""}") // i18n-ignore
                }
            }
            connected.value = false
            status.value = "reconectando…"
            val now = System.currentTimeMillis()
            if (!opened && failingSince == 0L) failingSince = now
            // a slow phone's server can take long to open it after a start (#32): restarting it at 20 s cut its start off
            // again and again, so it waits 45 s (two minutes while health still answers), three minutes between restarts
            // Only restart when health ALSO fails: restarting a server that answers health just
            // because the stream is slow to open was itself causing the timeout/reconnect loop.
            if (local && failingSince != 0L && now - failingSince > 45_000 && now - restarted > 180_000 && runtime.state.value is RuntimeState.Running &&
                Graph.chats.statuses.value.isEmpty() &&
                runCatching { api.healthVersionOrThrow(patient = true) }.isFailure) {
                restarted = now; failingSince = 0L
                runtime.logLine("event stream never opened: restarting the server") // i18n-ignore
                runtime.stopServer(); delay(1500); runtime.startServer()
            }
            delay(backoff)
            backoff = (backoff * 2).coerceAtMost(8000)
        }
    }

    private suspend fun stream(onOpen: () -> Unit) {
        val call = api.streamHttp.newCall(api.request("/global/event").header("Accept", "text/event-stream").build()) // i18n-ignore
        val handle = currentCoroutineContext().job.invokeOnCompletion { call.cancel() }
        try {
            call.execute().use { r ->
                if (!r.isSuccessful) { runtime.logLine("event stream: HTTP ${r.code}"); return } // i18n-ignore
                onOpen()
                connected.value = true
                status.value = "conectado"
                generation.value++
                val src = r.body.source()
                val data = StringBuilder()
                while (true) {
                    val line = src.readUtf8Line() ?: break
                    if (line.isEmpty()) {
                        if (data.isNotEmpty()) { dispatch(data.toString()); data.setLength(0) }
                    } else if (line.startsWith("data:")) {
                        data.append(line.removePrefix("data:").removePrefix(" "))
                    }
                }
            }
        } finally { handle.dispose() }
    }

    private fun dispatch(json: String) {
        val o = runCatching { OcJson.parseToJsonElement(json) as? JsonObject }.getOrNull() ?: return
        val payload = o.obj("payload") ?: o
        val type = payload.str("type") ?: return
        events.tryEmit(Event(o.str("directory"), type, payload.obj("properties") ?: JsonObject(emptyMap())))
    }
}
