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
        var backoff = 1_000L
        var failures = 0
        while (currentCoroutineContext().isActive) {
            var opened = false
            var failure: String? = null
            try {
                val openedAt = System.currentTimeMillis()
                withContext(Dispatchers.IO) { stream { opened = true } }
                if (opened && System.currentTimeMillis() - openedAt > 10_000) { backoff = 1_000L; failures = 0 }
                else if (!opened) failure = "fechou sem abrir"
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                failure = "${e.javaClass.simpleName} ${e.message ?: ""}".trim()
            }
            connected.value = false
            status.value = "reconectando…"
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
            backoff = (backoff * 2).coerceAtMost(30_000)
        }
    }

    private suspend fun stream(onOpen: () -> Unit) {
        val call = api.streamClient().newCall(api.request("/global/event").header("Accept", "text/event-stream").header("Cache-Control", "no-cache").build()) // i18n-ignore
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
