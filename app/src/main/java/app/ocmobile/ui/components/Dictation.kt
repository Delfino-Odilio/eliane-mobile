package app.ocmobile.ui.components

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.SpeechRecognizer
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.ocmobile.Graph
import app.ocmobile.data.Speech
import app.ocmobile.ui.theme.Ic
import app.ocmobile.ui.theme.Mo
import app.ocmobile.ui.theme.Oc
import kotlinx.coroutines.delay

/**
 * Dictation right into the input, like in Claude: instead of the system window, a recording bar with a live wave;
 * the text appears as you speak. The recognizer stops by itself after a pause, so we restart it
 * until the user taps "done" or "send".
 */
class Dictation(private val ctx: Context) {
    var active by mutableStateOf(false)
        private set
    /** Already recognized text and the current chunk. */
    var done by mutableStateOf("")
        private set
    var partial by mutableStateOf("")
        private set
    val levels = mutableStateListOf<Float>().apply { repeat(BARS) { add(0f) } }
    var startedAt by mutableLongStateOf(0L)
        private set
    private var rec: SpeechRecognizer? = null
    /** Component of the live recognizer (null = on-device tier); diagnostic/advance key. */
    private var comp: ComponentName? = null
    /** Candidates already given up on this session; the next create skips them. */
    private val tried = mutableSetOf<ComponentName?>()
    /** Bumped on every cancel/recreate/stop so stale callbacks are dropped. */
    private var gen = 0
    /** One-shot pt-BR retry after a 12/13 error; cleared on advance. */
    private var langOverride: String? = null
    private var langRetried = false
    /** True between startListening and its result/error: starting again in between is what
     *  produced ERROR_CLIENT/BUSY loops when a delayed restart raced a live session. */
    private var listening = false
    /** Backgrounded (ON_STOP): mic released, text kept, resume() re-creates and listens. */
    private var paused = false
    /** The next error is ours (cancel on language switch/stop), not a failure: ignore it. */
    private var suppressError = false
    private var lastPush = 0L
    /** When the last level came in, for the bars to glide between steps. */
    var pushedAt = 0L
        private set

    val text get() = listOf(done, partial).filter { it.isNotBlank() }.joinToString(" ")

    fun start() {
        if (active) return
        // external recognizer explicitly, walked candidate by candidate: the bare system
        // default can be Eliane's own forwarding service, which recurses and hears nothing
        tried.clear(); langOverride = null; langRetried = false
        val created = Speech.createRecognizer(ctx, tried)
        if (created == null) { Graph.chats.toasts.tryEmit("No speech recognizer on this device"); return }
        done = ""; partial = ""; active = true; paused = false
        startedAt = System.currentTimeMillis(); retried = 0; listening = false; suppressError = false
        for (i in levels.indices) levels[i] = 0f
        destroyRec()
        rec = created.first; comp = created.second
        rec?.setRecognitionListener(makeListener(++gen))
        listen()
    }

    private val handler = Handler(Looper.getMainLooper())
    private var restart: Runnable? = null

    private fun listen() {
        if (!active || paused || listening) return
        val r = rec ?: return
        listening = true
        val ok = runCatching {
            r.startListening(Speech.recognizerIntent(preferOffline = comp == null, lang = langOverride ?: Speech.tag()))
        }.isSuccess
        if (!ok) { listening = false; advance() }
    }

    /** Restart after a pause: restarting instantly made the recognizer trip over itself (ERROR_CLIENT/BUSY
     *  in a tight loop — voice stopping, CPU spinning, app slow). */
    private fun listenDelayed(ms: Long = 350) {
        restart?.let { handler.removeCallbacks(it) }
        restart = Runnable { if (active && !paused) listen() }.also { handler.postDelayed(it, ms) }
    }

    private fun destroyRec() {
        rec?.let { runCatching { it.cancel() }; runCatching { it.destroy() } }
        rec = null
    }

    /** Destroy the current recognizer and create the next untried candidate. */
    private fun recreate(): Boolean {
        gen++
        destroyRec()
        val created = Speech.createRecognizer(ctx, tried)
        rec = created?.first; comp = created?.second
        listening = false
        if (created != null) rec?.setRecognitionListener(makeListener(++gen))
        return created != null
    }

    /** This candidate is broken: skip it from now on, reset budgets, listen on the next.
     *  Text already dictated stays in [done]/[partial] either way. */
    private fun advance() {
        if (!active || paused) return
        tried += comp
        langOverride = null; langRetried = false; retried = 0; listening = false
        if (recreate()) listenDelayed(350)
        else { Graph.chats.toasts.tryEmit("No speech recognizer works on this device"); stop() }
    }

    /** Russian ↔ English on the fly: what was said so far stays, the recognizer starts over in the other one. */
    fun switchLang() {
        // session-local override only: this used to rewrite the global speech language
        // (VoiceMode/TTS changed too) and could land on ru-RU for a pt-BR user
        val current = langOverride ?: Speech.tag()
        langOverride = if (current.startsWith("en")) Speech.tag().takeIf { !it.startsWith("en") } ?: "pt-BR" else "en-US"
        if (partial.isNotBlank()) { done = listOf(done, partial).filter { it.isNotBlank() }.joinToString(" "); partial = "" }
        langRetried = false
        // no suppressError here: the generation guard already drops the cancel's
        // callback, and the flag leaked into the new session, swallowing its first
        // real error and leaving dictation deaf
        listening = false
        runCatching { rec?.cancel() }
        rec?.setRecognitionListener(makeListener(++gen))
        listenDelayed(300)
    }

    /** ON_STOP: release the mic, keep the text and the bar; resume() picks it back up. */
    fun pause() {
        if (!active || paused) return
        paused = true; listening = false; suppressError = true
        restart?.let { handler.removeCallbacks(it) }; restart = null
        gen++
        destroyRec()
    }

    /** ON_RESUME after pause(): fresh recognizer (same candidate first), keep dictating. */
    fun resume() {
        if (!active || !paused) return
        paused = false; suppressError = false
        if (rec == null && !recreate()) {
            Graph.chats.toasts.tryEmit("No speech recognizer works on this device"); stop(); return
        }
        listenDelayed(300)
    }

    /** Stop and return everything recognized. */
    fun finish(): String { val t = text; stop(); return t }

    fun stop() {
        active = false; paused = false; listening = false; suppressError = true
        restart?.let { handler.removeCallbacks(it) }; restart = null
        gen++
        destroyRec()
        comp = null
    }

    private fun push(v: Float) {
        val now = System.currentTimeMillis()
        if (now - lastPush < 55) { levels[levels.lastIndex] = maxOf(levels.last(), v); return }
        lastPush = now
        levels.removeAt(0); levels.add(v)
        pushedAt = now
    }

    private var retried = 0
    private var noMatch = 0

    private fun makeListener(myGen: Int) = object : RecognitionListener {
        private fun live() = myGen == gen && active && !paused
        override fun onReadyForSpeech(params: Bundle?) {}
        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(rmsdB: Float) { if (live()) push(((rmsdB + 2f) / 12f).coerceIn(0.04f, 1f)) }
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() {}
        override fun onError(error: Int) {
            if (myGen != gen) return // replaced/cancelled session: not a failure
            listening = false
            // words already heard must not vanish on an error
            if (partial.isNotBlank()) { done = listOf(done, partial).filter { it.isNotBlank() }.joinToString(" "); partial = "" }
            if (suppressError) { suppressError = false; return }
            if (!active || paused) return
            when {
                error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT ->
                    // budget: a candidate with no pt-BR model answers NO_MATCH forever —
                    // advance instead of restarting the mic indefinitely
                    if (++noMatch >= 6) { noMatch = 0; advance() } else listenDelayed(350L + noMatch * 150L)
                error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> { Graph.chats.toasts.tryEmit("Microphone access is needed"); stop() }
                // language unsupported here: one pt-BR retry, then the next candidate
                error == 12 || error == 13 -> {
                    val current = langOverride ?: Speech.tag()
                    if (!langRetried && current != "pt-BR") {
                        langRetried = true; langOverride = "pt-BR"; retried = 0; listenDelayed(350)
                    } else advance()
                }
                // audio/server dead on this candidate: move on instead of retrying it
                Speech.isCandidateFatal(error) -> advance()
                // recognizer tripping over its own restart: small budget, then advance
                error == SpeechRecognizer.ERROR_CLIENT || error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY ->
                    if (retried++ < 3) listenDelayed(600) else advance()
                // dropped connection is usually momentary; persistent failure may be this
                // candidate needing the network while another (on-device) does not
                error == SpeechRecognizer.ERROR_NETWORK || error == SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
                    if (retried++ < 3) listenDelayed(900) else advance()
                else -> advance()
            }
        }
        override fun onResults(results: Bundle?) {
            if (!live()) return
            listening = false; suppressError = false
            retried = 0; noMatch = 0
            val t = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
            if (t.isNotBlank()) done = listOf(done, t).filter { it.isNotBlank() }.joinToString(" ")
            else if (partial.isNotBlank()) done = listOf(done, partial).filter { it.isNotBlank() }.joinToString(" ")
            partial = ""
            if (t.isBlank() && ++noMatch >= 6) { noMatch = 0; advance() } else listenDelayed(200)
        }
        override fun onPartialResults(partialResults: Bundle?) {
            if (!live()) return
            noMatch = 0
            partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.let { partial = it }
        }
        override fun onEvent(eventType: Int, params: Bundle?) {}
    }

    companion object { const val BARS = 36 }
}

@Composable
fun rememberDictation(): Pair<Dictation, () -> Unit> {
    val ctx = LocalContext.current
    val d = remember { Dictation(ctx) }
    val perm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) d.start() else Graph.chats.toasts.tryEmit("Microphone access is needed to dictate")
    }
    // backgrounding must not leave the mic live: pause on ON_STOP, resume on ON_RESUME
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val obs = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> d.pause()
                Lifecycle.Event.ON_RESUME -> d.resume()
                else -> {}
            }
        }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs); d.stop() }
    }
    val start = {
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) d.start()
        else perm.launch(Manifest.permission.RECORD_AUDIO)
    }
    return d to start
}

/** Recording bar: cancel, wave, time, "insert" and "send". */
@Composable
fun DictationBar(d: Dictation, onCancel: () -> Unit, onDone: () -> Unit, onSend: () -> Unit) {
    val c = Oc.c
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(d.active) { while (d.active) { now = System.currentTimeMillis(); delay(250) } }
    val secs = ((now - d.startedAt) / 1000).coerceAtLeast(0)
    Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
        IconBtn(Ic.Close, onCancel, size = 40.dp, bg = c.surfaceHigh, tint = c.textDim)
        Spacer(Modifier.width(12.dp))
        val bar = c.text
        // the voice as a soft ribbon of bars: they grow out of dots from the middle when it starts, glide left
        // instead of jumping a step, ease toward each new level, and breathe a little while you are quiet
        val grow = remember { androidx.compose.animation.core.Animatable(0f) }
        LaunchedEffect(Unit) { grow.animateTo(1f, androidx.compose.animation.core.tween(Mo.SCREEN, easing = Mo.Out)) }
        val shown = remember { FloatArray(d.levels.size) }
        var frame by remember { mutableLongStateOf(0L) }
        LaunchedEffect(d.active) {
            var seen = d.pushedAt
            while (d.active) androidx.compose.runtime.withFrameMillis {
                // a new level came in: the bars moved one step left, so do the eased heights
                if (d.pushedAt != seen) { seen = d.pushedAt; System.arraycopy(shown, 1, shown, 0, shown.size - 1) }
                for (i in shown.indices) shown[i] += ((d.levels.getOrElse(i) { 0f }) - shown[i]) * 0.35f
                frame = System.currentTimeMillis()
            }
        }
        Canvas(Modifier.weight(1f).height(32.dp)) {
            val t = frame
            val n = shown.size
            val step = size.width / n
            val w = (step * 0.5f).coerceAtMost(4.dp.toPx())
            // part of a step already travelled since the last level came in
            val glide = ((t - d.pushedAt).coerceIn(0L, 55L) / 55f) * step
            val mid = (n - 1) / 2f
            for (i in 0 until n) {
                val fromMid = kotlin.math.abs(i - mid) / mid
                val g = ((grow.value * 1.4f - fromMid * 0.4f)).coerceIn(0f, 1f)
                val breath = 0.06f + 0.05f * ((kotlin.math.sin(t / 260.0 + i * 0.45).toFloat() + 1f) / 2f)
                val v = maxOf(shown[i], breath) * g
                val h = (size.height * v).coerceAtLeast(w)
                val x = i * step + (step - w) / 2 - glide + step
                if (x < -w || x > size.width) continue
                // the edges fade so bars slide in and out rather than pop
                val edge = (minOf(x, size.width - x - w) / (step * 3)).coerceIn(0f, 1f)
                drawRoundRect(bar.copy(alpha = (0.35f + 0.65f * (i.toFloat() / n)) * edge), Offset(x, (size.height - h) / 2), Size(w, h), CornerRadius(w / 2))
            }
        }
        Spacer(Modifier.width(10.dp))
        // the language being listened for; a tap switches it
        Box(Modifier.clip(Oc.pill).background(c.surfaceHigh).tap(onClick = { d.switchLang() }).padding(horizontal = 9.dp, vertical = 5.dp)) {
            Txt(Speech.tag().take(2).uppercase(), size = 12.sp, color = c.text, family = Oc.mono)
        }
        Spacer(Modifier.width(8.dp))
        Txt("%d:%02d".format(secs / 60, secs % 60), size = 14.sp, color = c.textDim, family = Oc.mono)
        Spacer(Modifier.width(10.dp))
        IconBtn(Ic.Check, onDone, size = 40.dp, bg = c.surfaceHigh)
        Spacer(Modifier.width(8.dp))
        Box(Modifier.size(40.dp).clip(Oc.pill).background(c.text).tap(onClick = onSend), contentAlignment = Alignment.Center) {
            Ico(Ic.ArrowUp, tint = c.bg, size = 20.dp)
        }
    }
}
