package app.ocmobile.api

import android.os.SystemClock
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
import okhttp3.Call

/** One global SSE connection to `/global/event`: events of all projects and sessions. */
class EventHub(private val api: OpenCodeApi, private val runtime: RuntimeController) {
    data class Event(val directory: String?, val type: String, val props: JsonObject)

    val events = MutableSharedFlow<Event>(extraBufferCapacity = 1024)
    val connected = MutableStateFlow(false)
    /** Clear status for the UI/log: "conectado", "reconectando…", "servidor local parado". */
    val status = MutableStateFlow("servidor local parado")
    /** Grows on every (re)connect: subscribers must reload their state. */
    val generation = MutableStateFlow(0)

    // Half-open detection: an open stream that stopped delivering lines is not proof
    // the server is alive. Stamps are elapsedRealtime (immune to wall-clock changes).
    @Volatile private var lastLineAt = 0L
    @Volatile private var openedAt = 0L
    @Volatile private var currentCall: Call? = null
    @Volatile private var recycleExpected = false

    /** How long the stream has delivered nothing; silence is measured from the last line, or from opening if none arrived yet. */
    fun streamSilentMs(): Long {
        val ref = maxOf(lastLineAt, openedAt)
        return if (ref == 0L) Long.MAX_VALUE else SystemClock.elapsedRealtime() - ref
    }

    /** Connected AND a line arrived recently: the only stream state that proves life. */
    fun streamFresh(maxMs: Long = 180_000): Boolean = connected.value && streamSilentMs() <= maxMs

    /** Drop the current stream so connectLoop reconnects at once; not a failure, no backoff. */
    fun recycleStream() {
        recycleExpected = true
        currentCall?.cancel()
    }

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
        scope.launch {
            // Silence recycler: a stream silent for minutes may be half-open (socket
            // accepted, nothing ever delivered). Probe health first: idle + healthy
            // silence is normal and is left alone; busy + silent means events are being
            // lost, and health failing means the stream is no proof of life either.
            // Only the stream is recycled here, never the server.
            while (isActive) {
                delay(45_000)
                if (!connected.value || streamSilentMs() <= 300_000) continue
                val healthOk = runCatching { api.healthVersionOrThrow(patient = true) }.isSuccess
                val busy = Graph.chats.statuses.value.isNotEmpty()
                if ((busy || !healthOk) && connected.value && streamSilentMs() > 300_000) {
                    runtime.logLine("event stream silent ${streamSilentMs() / 1000}s (busy=$busy, healthOk=$healthOk) — recycling stream") // i18n-ignore
                    recycleStream()
                }
            }
        }
    }

    private suspend fun connectLoop(local: Boolean) {
        // This loop owns `connected`: a target switch must not leave a stale true
        // from the previous target while the new stream is still opening.
        connected.value = false
        status.value = "reconectando…"
        var backoff = 250L
        var failures = 0
        while (currentCoroutineContext().isActive) {
            var opened = false
            var failure: String? = null
            val startedAt = SystemClock.elapsedRealtime()
            try {
                withContext(Dispatchers.IO) { stream { opened = true } }
                if (opened && SystemClock.elapsedRealtime() - startedAt > 10_000) { backoff = 250L; failures = 0 }
                else if (!opened) failure = "fechou sem abrir"
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException || !currentCoroutineContext().isActive) {
                    throw kotlinx.coroutines.CancellationException("event stream loop cancelled") // i18n-ignore
                }
                failure = "${e.javaClass.simpleName} ${e.message ?: ""}".trim()
            }
            val recycled = recycleExpected
            recycleExpected = false
            connected.value = false
            status.value = "reconectando…"
            if (recycled) {
                // We dropped it on purpose: reconnect immediately, no failure counted,
                // no backoff, no log spam.
                backoff = 250L
                failures = 0
                continue
            }
            if (failure != null) {
                failures++
                // Diagnostic, throttled: first failure, then every 10th. Health separates
                // "server down" from "server up, stream not opening" (auth/proxy/SSE) —
                // and the stream NEVER restarts the server: that restart was the loop in
                // the log (listening -> timeout -> stopping -> listening -> timeout…).
                if (failures == 1 || failures % 10 == 0) {
                    val health = if (local) runCatching { api.healthVersionOrThrow(patient = true) }
                        .fold({ "health ok (OpenCode $it)" }, { "health falhou: ${it.javaClass.simpleName} ${it.message ?: ""}" })
                    else "remoto"
                    runtime.logLine("event stream: $failure (tentativa $failures, $health) — reconectando sem reiniciar o servidor") // i18n-ignore
                }
            }
            delay(backoff)
            backoff = (backoff * 2).coerceAtMost(5_000) // a dropped stream must not hide reply events for 30 s
        }
    }

    private suspend fun stream(onOpen: () -> Unit) {
        recycleExpected = false
        val call = api.streamClient().newCall(api.request("/global/event").header("Accept", "text/event-stream").header("Cache-Control", "no-cache").build()) // i18n-ignore
        currentCall = call
        val handle = currentCoroutineContext().job.invokeOnCompletion { call.cancel() }
        try {
            call.execute().use { r ->
                if (!r.isSuccessful) { runtime.logLine("event stream: HTTP ${r.code}"); return } // i18n-ignore
                val now = SystemClock.elapsedRealtime()
                openedAt = now
                lastLineAt = now
                onOpen()
                connected.value = true
                status.value = "conectado"
                generation.value++
                val src = r.body.source()
                val data = StringBuilder()
                while (true) {
                    val line = src.readUtf8Line() ?: break
                    lastLineAt = SystemClock.elapsedRealtime()
                    if (line.isEmpty()) {
                        if (data.isNotEmpty()) { dispatch(data.toString()); data.setLength(0) }
                    } else if (line.startsWith("data:")) {
                        data.append(line.removePrefix("data:").removePrefix(" "))
                    }
                }
            }
        } finally {
            handle.dispose()
            if (currentCall === call) currentCall = null
        }
    }

    private fun dispatch(json: String) {
        val o = runCatching { OcJson.parseToJsonElement(json) as? JsonObject }.getOrNull() ?: return
        val payload = o.obj("payload") ?: o
        val type = payload.str("type") ?: return
        events.tryEmit(Event(o.str("directory"), type, payload.obj("properties") ?: JsonObject(emptyMap())))
    }
}
