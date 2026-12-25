package app.ocmobile.ui.screens

import app.ocmobile.ui.theme.Mo

import app.ocmobile.ui.theme.screenBackdrop
import android.Manifest
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.ocmobile.Graph
import app.ocmobile.data.CHAT_DIR
import app.ocmobile.data.ElianeCommands
import app.ocmobile.data.Speech
import app.ocmobile.ui.components.CloudMood
import app.ocmobile.ui.components.Ico
import app.ocmobile.ui.components.drawEyes
import app.ocmobile.ui.components.Txt
import app.ocmobile.ui.components.tap
import app.ocmobile.ui.theme.Ic
import app.ocmobile.ui.theme.Oc
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private enum class Talk { Idle, Listening, Thinking, Speaking }

/**
 * The live recognizer, replaceable when a candidate turns out broken: [gen] is bumped on
 * every cancel/recreate so callbacks from a dead session are dropped, [tried] holds the
 * components already given up on (null = the on-device recognizer). A holder object, not
 * composition state, so dispose always destroys the current recognizer, not the first one.
 */
private class RecHolder {
    var rec: SpeechRecognizer? = null
    var comp: ComponentName? = null
    var gen = 0
    val tried = mutableSetOf<ComponentName?>()
    /** One-shot language override after a 12/13 error ("pt-BR"); cleared on advance. */
    var langOverride: String? = null
    var langRetried = false
}

/**
 * Voice mode, like in Claude: a conversation screen. Listen (SpeechRecognizer), send to the chat,
 * wait for the agent's reply and read it aloud (TextToSpeech), then listen again.
 * [sessionId] = null: a new chat is created with the first phrase; [onClose] gets the chat id if one appeared.
 *
 * Backgrounding pauses the conversation (Phase 1): ON_STOP silences mic and voice, a reply
 * that arrives while backgrounded is held and spoken on return, and listening resumes if it
 * was live. Nothing listens or speaks while the screen is not in the foreground.
 */
@Composable
fun VoiceMode(sessionId: String?, cloudLook: Boolean = false, conversationId: String? = null, onClose: (String?) -> Unit) {
    val c = Oc.c
    val ctx = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    var session by remember { mutableStateOf(sessionId) }
    var talk by remember { mutableStateOf(Talk.Idle) }
    var muted by remember { mutableStateOf(false) }
    var resting by remember { mutableStateOf(false) }
    var speaker by remember { mutableStateOf(true) }
    var caption by remember { mutableStateOf("") }
    var brainLabel by remember { mutableStateOf("") }
    var level by remember { mutableFloatStateOf(0f) }
    var granted by remember { mutableStateOf(ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) }
    var permAsked by remember { mutableStateOf(false) }
    val perm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it; permAsked = false; if (!it) caption = "Preciso da permissão do microfone para conversar. Toque na tela para tentar de novo." }

    // explicit external recognizer, walked candidate by candidate: the system default can
    // be Eliane's own forwarding service, which recurses and hears nothing
    val holder = remember {
        RecHolder().also { h ->
            val created = Speech.createRecognizer(ctx)
            h.rec = created?.first; h.comp = created?.second
        }
    }
    var recognizerName by remember { mutableStateOf(if (holder.rec != null) Speech.componentLabel(holder.comp) else "indisponível") }
    var lastError by remember { mutableStateOf("") }
    var ttsState by remember { mutableStateOf("iniciando") }
    var greeted by remember { mutableStateOf(false) }
    var tts by remember { mutableStateOf<TextToSpeech?>(null) }
    var ttsReady by remember { mutableStateOf(false) }
    var pendingSpeech by remember { mutableStateOf<String?>(null) }
    var recErrors by remember { mutableStateOf(0) }
    var noMatchErrors by remember { mutableStateOf(0) }
    var clientErrors by remember { mutableStateOf(0) }
    // guards against the voice bugs: a second startListening while one is live (ERROR_CLIENT/BUSY
    // loops), stale TTS callbacks from an interrupted reply restarting the mic, and a reply whose
    // "done" callback never arrives leaving the screen stuck on Speaking forever
    var listening by remember { mutableStateOf(false) }
    var speechGen by remember { mutableStateOf(0) }
    var disposed by remember { mutableStateOf(false) }
    var listenNext by remember { mutableStateOf<() -> Unit>({}) }
    // advanceCandidate <-> listen call each other; indirection vars (like listenNext)
    // keep the latest composition's closures reachable from older callbacks
    var listenRef by remember { mutableStateOf<() -> Unit>({}) }
    var advanceRef by remember { mutableStateOf<() -> Unit>({}) }
    // Phase 1 pause/resume: foreground gates every listen/speak/callback; a reply finished
    // in the background waits in heldSpeech; resumeListening restarts the mic on return
    var foreground by remember { mutableStateOf(owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) }
    var heldSpeech by remember { mutableStateOf<String?>(null) }
    var resumeListening by remember { mutableStateOf(false) }
    var awaitingActivityResult by remember { mutableStateOf(false) }
    var askJob by remember { mutableStateOf<Job?>(null) }
    var greetingPending by remember { mutableStateOf(true) }
    var ttsFailed by remember { mutableStateOf(false) }
    // recognizer watchdog: last sign of life + whether speech/partial was seen
    var recAliveAt by remember { mutableStateOf(0L) }
    var recHeardSpeech by remember { mutableStateOf(false) }
    var recStuck by remember { mutableStateOf(0) }
    var askGen by remember { mutableStateOf(0) }
    // per-stage timings for the diagnostic line (no content, only durations):
    // connect = open -> recognizer ready, listen = mic start -> final phrase,
    // brain = phrase sent -> first reply text, voice = reply -> first audio queued/playing
    val openedAt = remember { System.currentTimeMillis() }
    var connectMs by remember { mutableStateOf(-1L) }
    var listenMs by remember { mutableStateOf(-1L) }
    var brainMs by remember { mutableStateOf(-1L) }
    var voiceMs by remember { mutableStateOf(-1L) }
    var listenStartedAt by remember { mutableStateOf(0L) }
    var askStartedAt by remember { mutableStateOf(0L) }
    var speakStartedAt by remember { mutableStateOf(0L) }
    var prefetchGen by remember { mutableStateOf(-1) }
    // local prefetch guard: candidate chunk + previous streamed text, so synthesis only
    // starts once the same first chunk survived a second emission with prefix growth
    var prefetchCandidate by remember { mutableStateOf("") }
    var prefetchPrev by remember { mutableStateOf("") }
    // in the cloud look the voice is the cloud's: a little higher
    // cloudLook is visual/pitch only: the assistant respects the chosen brain (one at a time), it does not force online
    val cloud = Oc.look.id == "cloud" || cloudLook

    /** Mic off before she makes any sound: a live recognizer hears her own voice,
     *  answers herself, or dies with ERROR_CLIENT/BUSY and the conversation stalls.
     *  Bumping the generation makes the cancel's own error/result callbacks stale. */
    fun cancelMic() {
        holder.gen++
        runCatching { holder.rec?.cancel() }
        listening = false; level = 0f
    }

    fun speakAndroid(text: String) {
        cancelMic()
        // backgrounded: hold the reply and speak it on return instead of talking to nobody
        if (!foreground) { if (speaker && text.isNotBlank()) heldSpeech = text; talk = Talk.Idle; return }
        val t = tts
        if (!speaker || text.isBlank()) { talk = Talk.Idle; listenNext(); return }
        if (ttsFailed) {
            caption = "O motor de voz do Android não iniciou. Confira em Configurações do Android → Saída de texto para voz."
            talk = Talk.Idle; listenNext(); return
        }
        // TTS engine still starting: hold the reply instead of speaking into the void (no callback ever came back)
        if (t == null || !ttsReady) {
            pendingSpeech = text; talk = Talk.Speaking
            // a TTS engine that never finishes starting used to freeze the screen on Speaking
            scope.launch {
                delay(8_000)
                if (!disposed && foreground && !ttsReady && pendingSpeech == text) {
                    pendingSpeech = null; ttsFailed = true; ttsState = "não iniciou"
                    caption = "O motor de voz do Android não iniciou. Confira em Configurações do Android → Saída de texto para voz."
                    talk = Talk.Idle; listenNext()
                }
            }
            return
        }
        val clean = Speech.speakable(text)
        // the mascot speaks only a touch higher: raising the pitch more made any voice sound synthetic
        val voiceProblem = Speech.applyVoice(t, clean, pitch = if (cloud) 1.06f else 1f)
        if (voiceProblem.isNotBlank()) { ttsState = voiceProblem; lastError = voiceProblem }
        talk = Talk.Speaking
        // sentence-sized pieces: one giant utterance gets cut off mid-reply by several TTS engines
        val parts = Speech.chunks(clean)
        if (parts.isEmpty()) { talk = Talk.Idle; listenNext(); return }
        val gen = ++speechGen
        var allQueued = true
        parts.forEachIndexed { i, part ->
            val mode = if (i == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
            val ok = t.speak(part, mode, null, if (i == parts.lastIndex) "voice-$gen" else "voice-$gen-$i") == TextToSpeech.SUCCESS
            if (!ok) allQueued = false
        }
        val lastQueued = allQueued
        if (lastQueued && speakStartedAt > 0) voiceMs = System.currentTimeMillis() - speakStartedAt
        // if the last piece didn't queue, its done-callback never comes: don't stay Speaking forever.
        // Say why instead of going mute: engine refusing usually means no voice data for the language.
        if (!lastQueued) {
            // stop the parts that did queue: opening the mic over her own voice is self-echo
            runCatching { t.stop() }
            lastError = "voz Android recusou falar"
            ttsState = "erro ao falar — confira Configurações do Android → Saída de texto para voz (instale a voz em português)"
            caption = "Não consegui falar com a voz do Android. Confira a saída de texto para voz do aparelho, ou cole sua chave ElevenLabs em Configurações → Voz."
            talk = Talk.Idle; listenNext(); return
        }
        // watchdog: some engines drop the done-callback (network voice, engine death) — after a
        // generous estimate of the speaking time, hand the mic back instead of freezing
        scope.launch {
            delay(Speech.ttsWatchdogMs(parts.sumOf { it.length }))
            if (!disposed && foreground && talk == Talk.Speaking && speechGen == gen) { tts?.stop(); talk = Talk.Idle; listenNext() }
        }
    }

    fun speak(text: String) {
        speakStartedAt = System.currentTimeMillis()
        cancelMic()
        if (!foreground) { if (speaker && text.isNotBlank()) heldSpeech = text; talk = Talk.Idle; return }
        if (!speaker || text.isBlank()) { talk = Talk.Idle; listenNext(); return }
        // ElevenLabs female voice when the user pasted their key (Settings → Voice); any failure
        // (no internet, bad key, no credits) falls back to the Android TTS below, never mute
        if (app.ocmobile.data.ElevenLabs.enabled) {
            val clean = Speech.speakable(text)
            val parts = Speech.chunks(clean)
            if (parts.isEmpty()) { talk = Talk.Idle; listenNext(); return }
            talk = Talk.Speaking; ttsState = "ElevenLabs · ${app.ocmobile.data.ElevenLabs.voiceName}"
            val gen = ++speechGen
            scope.launch {
                val result = runCatching { app.ocmobile.data.ElevenLabs.speakResult(ctx, parts) { if (speakStartedAt > 0) voiceMs = System.currentTimeMillis() - speakStartedAt } }
                    .getOrDefault(app.ocmobile.data.ElevenLabs.Result(0, parts.size, superseded = false))
                if (disposed || speechGen != gen || result.superseded) return@launch
                if (!foreground) { heldSpeech = text; talk = Talk.Idle; return@launch }
                if (result.spokeAll) { talk = Talk.Idle; listenNext() } else {
                    // failed before/at part N: Android voice reads only the remainder,
                    // never repeats what was already spoken, never drops it in silence
                    val why = app.ocmobile.data.ElevenLabs.lastError
                    if (why.isNotBlank()) { lastError = why; ttsState = "$why · usando voz Android" }
                    val rest = app.ocmobile.data.ElevenLabs.remainingParts(parts, result.spokeParts)
                    if (rest.isEmpty()) { talk = Talk.Idle; listenNext() } else speakAndroid(rest.joinToString(" "))
                }
            }
            // watchdog: synthesis has its own per-part ceilings now, so this only fires
            // on a truly stuck reply — hand the mic back with a visible reason
            scope.launch {
                delay(60_000L + parts.sumOf { it.length } * 220L)
                if (!disposed && foreground && talk == Talk.Speaking && speechGen == gen) {
                    speechGen++; app.ocmobile.data.ElevenLabs.stop()
                    lastError = "voz ElevenLabs demorou demais"; caption = "A voz demorou demais e eu parei de esperar. Pode falar de novo."
                    talk = Talk.Idle; listenNext()
                }
            }
            return
        }
        speakAndroid(text)
    }

    // Unified voice: same two brains as the chat. OpenRouter connected: online answers with
    // Eliane's hidden prompt and the local server stays stopped; device/offline task: both
    // brains race, fastest visible reply wins, the other is cancelled. One reply, labelled.
    val directHistory = remember { mutableListOf<Pair<String, String>>() }
    // Eliane conversation this voice chat belongs to: continuing the open one when the
    // home screen passes it, otherwise a new independent one created with the first
    // phrase (saved before sending, so the voice chat lands in the history). A voice
    // chat opened from a local chat screen (sessionId set, no conversation) stays in
    // that chat's own history, as before.
    var convId by remember { mutableStateOf(conversationId) }
    var showDeletedPopup by remember { mutableStateOf(false) }
    val hubDeleted by Graph.chats.deleted.collectAsState()
    val convList by app.ocmobile.data.Conversations.list.collectAsState()
    fun chatDeleted(): Boolean =
        (convId != null && convList.firstOrNull { it.id == convId }?.trashed == true) ||
            (session != null && session in hubDeleted)
    androidx.compose.runtime.LaunchedEffect(Unit) {
        app.ocmobile.data.Conversations.ensureLoaded()
        conversationId?.let { id ->
            app.ocmobile.data.Conversations.get(id)?.turns?.forEach { directHistory.add(it.role to app.ocmobile.data.BusCard.strip(it.content)) }
        }
    }

    /** Send a phrase and wait for the agent's reply. The job is retained so tapping while
     *  Thinking (or closing) cancels the wait instead of the reply landing later anyway. */
    fun ask(text: String) {
        if (talk == Talk.Thinking || disposed) return
        if (chatDeleted()) {
            // Deleted chat stays readable; talking in it asks to create another.
            cancelMic(); talk = Talk.Idle
            caption = "Este chat foi excluído. Crie outro para uma nova conversa."
            showDeletedPopup = true
            return
        }
        cancelMic()
        talk = Talk.Thinking; caption = text; brainLabel = ""
        askStartedAt = System.currentTimeMillis(); brainMs = -1L; voiceMs = -1L
        val myGen = ++askGen
        prefetchCandidate = ""; prefetchPrev = ""
        // guarantee the conversation before the first phrase goes out: creating it is
        // a local prefs write, it never blocks the mic or the brain
        if (convId == null && session == null) {
            convId = app.ocmobile.data.Conversations.create(text).id
        } else {
            convId?.let { app.ocmobile.data.Conversations.append(it, app.ocmobile.data.ConvTurn("user", text)) }
        }
        askJob = scope.launch {
            try {
                // online/command turns of this voice session live in directHistory until a
                // chat reload rebuilds them: merge, or the next turn forgets them
                val history = if (session != null)
                    app.ocmobile.data.Hybrid.historyOf(Graph.chats.chat(session!!)) + directHistory.toList()
                else directHistory.toList()
                val reply = app.ocmobile.data.Hybrid.ask(ctx, text, history, sessionId = session) { soFar, source ->
                    if (myGen == askGen && talk == Talk.Thinking) {
                        caption = soFar; brainLabel = source
                        if (brainMs < 0 && soFar.isNotBlank()) brainMs = System.currentTimeMillis() - askStartedAt
                        // Synthesize the stable first chunk while the rest still streams:
                        // first audio then starts without waiting for synthesis. Online text
                        // only grows, so it prefetches at once. Local text can be revised
                        // between tool steps, so it must prove stability first: the same
                        // first chunk in two emissions, with the text only growing (prefix
                        // preserved). A chunk that still differs at the end simply misses
                        // the cache and is synthesized normally — never spoken revised,
                        // never duplicated; cancelling the wait cancels the prefetch.
                        if (prefetchGen != myGen && app.ocmobile.data.ElevenLabs.enabled) {
                            Speech.firstStableChunk(soFar)?.let { chunk ->
                                val stable = source == app.ocmobile.data.Hybrid.onlineLabel ||
                                    (chunk == prefetchCandidate && soFar.startsWith(prefetchPrev) && soFar.length > prefetchPrev.length)
                                if (stable) {
                                    prefetchGen = myGen
                                    scope.launch { runCatching { app.ocmobile.data.ElevenLabs.prefetch(chunk) } }
                                } else {
                                    prefetchCandidate = chunk
                                }
                            }
                        }
                        prefetchPrev = soFar
                    }
                }
                // cancelled while waiting (tap/close): the late reply must not speak or listen
                if (disposed || myGen != askGen || !isActive) return@launch
                reply.sessionId?.let { session = it }
                convId?.let {
                    app.ocmobile.data.Conversations.append(
                        it, app.ocmobile.data.ConvTurn("assistant", reply.text, reply.source),
                        localSessionId = reply.sessionId,
                    )
                }
                if (session == null || reply.source == app.ocmobile.data.Hybrid.onlineLabel) {
                    directHistory.add("user" to text); directHistory.add("assistant" to app.ocmobile.data.BusCard.strip(reply.text))
                    while (directHistory.size > 40) directHistory.removeAt(0)
                }
                caption = app.ocmobile.data.BusCard.strip(reply.text); brainLabel = reply.source
                // foreground: speak now; backgrounded: speak() holds it for the return
                speak(reply.spoken ?: reply.text)
            } catch (e: CancellationException) {
                // user cancelled the wait: no error to speak, and the tap already restarted
                // listening — restarting it here too would double-listen
            } catch (e: Exception) {
                if (!disposed && myGen == askGen && isActive) {
                    // speak the failure: caption-only left her mute with eyes closed
                    val msg = e.message?.takeIf { it.isNotBlank() } ?: "Algo deu errado. Tente de novo."
                    caption = msg; lastError = msg
                    talk = Talk.Idle; speak(msg)
                }
            } finally {
                if (myGen == askGen) askJob = null
            }
        }
    }

    // Last resort when no recognizer candidate works: the system's own speech activity.
    // Its result is a phrase like any other; cancelling it leaves the screen Idle (no
    // relaunch loop), and awaitingActivityResult keeps ON_RESUME from listening over it.
    val activityLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        awaitingActivityResult = false
        if (disposed) return@rememberLauncherForActivityResult
        val text = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull().orEmpty()
        if (text.isNotBlank()) { caption = text; ask(text) }
        else { talk = Talk.Idle; caption = "Não ouvi nada. Toque na tela para tentar de novo." }
    }

    fun launchRecognizerActivity() {
        if (disposed || !foreground || awaitingActivityResult) return
        awaitingActivityResult = true; talk = Talk.Idle; caption = "Ouvindo pelo reconhecedor do sistema…"
        val intent = Speech.recognizerIntent(lang = Speech.tag())
            .putExtra(RecognizerIntent.EXTRA_PROMPT, "Pode falar.")
        runCatching { activityLauncher.launch(intent) }.onFailure {
            awaitingActivityResult = false; talk = Talk.Idle
            caption = "Reconhecimento de voz indisponível neste aparelho."
        }
    }

    /** Destroy the current recognizer and create the next untried candidate. */
    fun recreateRecognizer(): Boolean {
        holder.gen++
        holder.rec?.let { runCatching { it.cancel() }; runCatching { it.destroy() } }
        val created = Speech.createRecognizer(ctx, holder.tried)
        holder.rec = created?.first; holder.comp = created?.second
        recognizerName = if (created != null) Speech.componentLabel(holder.comp) else "indisponível"
        listening = false
        return created != null
    }

    /** This candidate is broken: give up on it, reset the retry budgets, listen on the
     *  next one — or fall back to the system speech activity when none are left. */
    fun advanceCandidate() {
        if (disposed || !foreground) return
        holder.tried += holder.comp
        holder.langOverride = null; holder.langRetried = false
        recErrors = 0; clientErrors = 0; listening = false
        if (recreateRecognizer()) {
            talk = Talk.Listening
            scope.launch { delay(350); if (!disposed && foreground && talk == Talk.Listening) listenRef() }
        } else launchRecognizerActivity()
    }

    fun listen() {
        if (disposed || !foreground || awaitingActivityResult || listening || talk == Talk.Speaking || talk == Talk.Thinking) return
        if (!granted) {
            caption = "Preciso da permissão do microfone para conversar."
            if (!permAsked) { permAsked = true; perm.launch(Manifest.permission.RECORD_AUDIO) }
            talk = Talk.Idle; return
        }
        if (muted) { talk = Talk.Idle; return }
        val r = holder.rec ?: run { launchRecognizerActivity(); return }
        talk = Talk.Listening; caption = ""; listening = true
        listenStartedAt = System.currentTimeMillis()
        recAliveAt = System.currentTimeMillis(); recHeardSpeech = false
        val gen = ++holder.gen
        // watchdog: a recognizer that never calls back (dead service, route change)
        // used to leave the screen in Listening forever. No sign of life at all =
        // broken candidate, detected fast (Speech.recWatchdogMs); speech heard but
        // no final/error = stuck session. Partials keep resetting the clock, so a
        // long phrase is never cut.
        scope.launch {
            while (true) {
                delay(1_000)
                if (disposed || !foreground || gen != holder.gen || talk != Talk.Listening || !listening) return@launch
                val silentFor = System.currentTimeMillis() - recAliveAt
                val limit = Speech.recWatchdogMs(recHeardSpeech)
                if (silentFor > limit) {
                    lastError = "reconhecedor travou (sem resposta)"
                    listening = false
                    if (++recStuck >= 2) { recStuck = 0; advanceRef() }
                    else { cancelMic(); talk = Talk.Listening; listenRef() }
                    return@launch
                }
            }
        }
        fun live() = gen == holder.gen && foreground && !disposed
        r.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                if (live()) {
                    recAliveAt = System.currentTimeMillis()
                    if (connectMs < 0) connectMs = System.currentTimeMillis() - openedAt
                }
            }
            override fun onBeginningOfSpeech() { if (live()) { recAliveAt = System.currentTimeMillis(); recHeardSpeech = true } }
            override fun onRmsChanged(rmsdB: Float) { if (live() && talk == Talk.Listening) { level = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f); if (rmsdB > 1f) { recAliveAt = System.currentTimeMillis(); recHeardSpeech = true } } }
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() { if (live()) level = 0f }
            override fun onError(error: Int) {
                if (!live()) return // our own cancel, a replaced recognizer, or backgrounded
                level = 0f; listening = false
                if (talk != Talk.Listening) return
                lastError = Speech.errorName(error)
                if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
                    // may be the system mic privacy toggle with permission still granted:
                    // instruct, never relaunch the permission dialog in a loop
                    granted = ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
                    caption = "O microfone está bloqueado. Confira a permissão do microfone e o botão de privacidade do aparelho, depois toque na tela."
                    talk = Talk.Idle; return
                }
                fun retry(delayMs: Long) {
                    scope.launch { delay(delayMs); if (live() && talk == Talk.Listening) listen() }
                }
                when {
                    // language not supported/downloadable here: one retry in pt-BR (when that
                    // is not already the tag), then this candidate is done
                    error == 12 || error == 13 -> {
                        val current = holder.langOverride ?: Speech.tag()
                        if (!holder.langRetried && current != "pt-BR") {
                            holder.langRetried = true; holder.langOverride = "pt-BR"; recErrors = 0
                            retry(350)
                        } else advanceRef()
                    }
                    // audio/server dead on this candidate: the next one may work
                    Speech.isCandidateFatal(error) -> advanceRef()
                    // recognizer tripping over its own restart: a small budget on this
                    // candidate, then move on instead of looping ERROR_CLIENT/BUSY forever
                    error == SpeechRecognizer.ERROR_CLIENT || error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY ->
                        if (++clientErrors <= 3) retry(500L + clientErrors * 200L) else advanceRef()
                    // dropped connection is usually momentary; if it persists, another
                    // candidate (e.g. on-device) may not need the network at all
                    error == SpeechRecognizer.ERROR_NETWORK || error == SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
                        if (++recErrors < 6) retry(600L + recErrors * 200L) else advanceRef()
                    // silence / not understood: keep listening with a growing pause, give up
                    // only after many in a row — that is the room, not the candidate
                    error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT ->
                        // a candidate with no pt-BR model answers NO_MATCH forever: after
                        // several with no partial at all, try the next recognizer instead
                        if (!recHeardSpeech && ++noMatchErrors >= 6 && !resting) { noMatchErrors = 0; advanceRef() }
                        else if (++recErrors < 12) retry(300L + recErrors * 150L)
                        else { talk = Talk.Idle; caption = if (resting) "Toque na tela e diga “Eliane” ou “Liane” para me chamar." else "Não consegui ouvir (${Speech.errorName(error)}). Toque na tela para tentar de novo." }
                    else -> advanceRef()
                }
            }
            override fun onResults(results: Bundle?) {
                if (!live()) return
                level = 0f; recErrors = 0; clientErrors = 0; noMatchErrors = 0; recStuck = 0; listening = false
                if (talk == Talk.Speaking || talk == Talk.Thinking) return
                val t = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                if (t.isNotBlank()) {
                    // this candidate works on this phone: start from it next time
                    Speech.rememberGood(holder.comp)
                    if (listenStartedAt > 0) listenMs = System.currentTimeMillis() - listenStartedAt
                }
                if (t.isBlank()) { scope.launch { delay(200); if (live()) listen() }; return }
                // "Eliane, pode descansar": stop and rest until the name is heard again (same rules as index.html)
                if (ElianeCommands.parar(t) || ElianeCommands.parar(ElianeCommands.semNome(t))) {
                    speechGen++; pendingSpeech = null; heldSpeech = null
                    tts?.stop(); app.ocmobile.data.ElevenLabs.stop(); talk = Talk.Idle; resting = true; caption = "Tudo bem. Diga “Eliane” ou “Liane” para me chamar — só escuto com esta tela aberta."
                    scope.launch { delay(200); if (live() && talk == Talk.Idle) listen() }
                    return
                }
                val called = ElianeCommands.chamada(t)
                if (resting && !called) {
                    caption = "Diga “Eliane” ou “Liane” para me chamar."
                    scope.launch { delay(150); if (live()) listen() }
                    return
                }
                if (called) {
                    resting = false
                    val rest = ElianeCommands.semNome(t)
                    if (rest.isBlank()) { talk = Talk.Idle; caption = "Pode falar."; scope.launch { delay(200); if (live()) listen() } }
                    else ask(rest)
                    return
                }
                resting = false
                ask(t)
            }
            override fun onPartialResults(partial: Bundle?) {
                if (!live() || talk != Talk.Listening) return
                recAliveAt = System.currentTimeMillis(); recHeardSpeech = true; noMatchErrors = 0
                partial?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.let {
                    if (it.isNotBlank()) caption = it
                    // wake word ("Eliane"/"Liane") heard while resting: wake now, the
                    // final result still delivers whatever was asked after the name.
                    // This only runs with the voice screen in the foreground — ON_STOP
                    // cancels the mic, so there is no background listening, ever.
                    // partial with the name only shows in the caption: resting clears on
                    // the final result, so a misheard partial cannot wake her for good
                }
            }
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        // null component = on-device tier: prefer offline so it uses downloaded data
        val ok = runCatching {
            r.startListening(Speech.recognizerIntent(preferOffline = holder.comp == null, lang = holder.langOverride ?: Speech.tag()))
        }.isSuccess
        if (!ok && gen == holder.gen) { listening = false; advanceRef() }
    }
    /** Back to listening after speaking, with a short pause so the recognizer doesn't hear
     *  the tail of Eliane's own voice and answer herself. */
    fun listenSoon() { scope.launch { delay(400); if (!disposed && foreground && talk == Talk.Idle) listen() } }

    listenNext = { listenSoon() }
    listenRef = { listen() }
    advanceRef = { advanceCandidate() }

    DisposableEffect(Unit) {
        // parallel warm-up: recognizer already created above, TTS starts below, and the
        // chosen brain warms now (local server once / OpenRouter+ElevenLabs TLS), so the
        // first phrase does not pay every startup cost in series
        app.ocmobile.data.Hybrid.prewarm()
        Speaker.stop() // a chat reading must not talk over the voice conversation
        // with ElevenLabs she doesn't wait for the Android engine to greet
        if (app.ocmobile.data.ElevenLabs.enabled && !greeted) {
            greeted = true; greetingPending = false; speak("Pode falar.")
        }
        tts = TextToSpeech(ctx.applicationContext) { st ->
            if (disposed) { tts?.shutdown(); return@TextToSpeech }
            if (st == TextToSpeech.SUCCESS) {
                ttsReady = true; ttsState = "pronta"
                runCatching {
                    tts?.setAudioAttributes(
                        android.media.AudioAttributes.Builder()
                            .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                            .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SPEECH).build()
                    )
                }
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    // only the current reply's last piece hands the mic back; callbacks from an
                    // interrupted/flushed reply used to restart listening a second time
                    private fun finished(id: String?) {
                        if (id != "voice-$speechGen") return
                        scope.launch { if (!disposed && foreground && talk == Talk.Speaking) { talk = Talk.Idle; listenSoon() } }
                    }
                    override fun onStart(id: String?) {}
                    override fun onDone(id: String?) = finished(id)
                    @Deprecated("api") override fun onError(id: String?) = finished(id)
                    override fun onError(id: String?, errorCode: Int) {
                        if (id == "voice-$speechGen") { lastError = "voz Android erro $errorCode"; ttsState = "erro ao falar ($errorCode)" }
                        finished(id)
                    }
                    override fun onStop(id: String?, interrupted: Boolean) = finished(id)
                })
                val pending = pendingSpeech; pendingSpeech = null
                if (pending != null) { greetingPending = false; speak(pending) }
                else if (!greeted) {
                    greeted = true; greetingPending = false
                    // skip the greeting if the user already started talking/thinking:
                    // it used to cancel the mic and discard their first phrase
                    if (talk != Talk.Thinking && caption.isBlank()) speak("Pode falar.")
                    else if (talk == Talk.Idle) listenNext()
                }
            } else {
                ttsFailed = true; greetingPending = false
                if (!app.ocmobile.data.ElevenLabs.enabled) { ttsState = "erro ao iniciar"; caption = "O motor de voz do Android não iniciou. Confira em Configurações do Android → Saída de texto para voz."; talk = Talk.Idle; listenNext() }
            }
        }
        onDispose {
            disposed = true; speechGen++; pendingSpeech = null; heldSpeech = null
            askGen++; askJob?.cancel(); askJob = null
            holder.gen++
            holder.rec?.let { runCatching { it.cancel() }; runCatching { it.destroy() } }
            holder.rec = null
            app.ocmobile.data.ElevenLabs.cancelPrefetch(); app.ocmobile.data.ElevenLabs.stop(); tts?.stop(); tts?.shutdown()
        }
    }

    // Phase 1 pause/resume. ON_STOP: silence everything, remember whether the conversation
    // was live; a Thinking reply that lands meanwhile is held by speak(). ON_RESUME:
    // re-sample the mic permission (it may have changed in Settings), speak the held reply,
    // otherwise resume listening if it was live. The recognizer activity is exempt: its
    // result, not auto-listen, continues the conversation.
    DisposableEffect(owner) {
        val obs = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> {
                    if ((talk == Talk.Listening || talk == Talk.Speaking) && !muted) resumeListening = true
                    if (talk == Talk.Speaking && pendingSpeech != null) heldSpeech = pendingSpeech
                    foreground = false
                    speechGen++; cancelMic()
                    app.ocmobile.data.ElevenLabs.stop(); tts?.stop()
                    pendingSpeech = null; level = 0f
                    if (talk != Talk.Thinking) talk = Talk.Idle
                }
                Lifecycle.Event.ON_RESUME -> {
                    foreground = true
                    granted = ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
                    if (!disposed && !awaitingActivityResult) {
                        val held = if (talk != Talk.Thinking) heldSpeech.also { heldSpeech = null } else null
                        if (held != null) { resumeListening = false; speak(held) }
                        else if (resumeListening) {
                            resumeListening = false
                            if (granted && !muted && talk == Talk.Idle) listenSoon()
                        }
                    }
                }
                else -> {}
            }
        }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }
    // first listen only after the greeting resolves, so she never hears herself or
    // cancels the user's first phrase; permission is asked once, not in a loop
    // TTS engine that never calls back must not block the mic forever
    LaunchedEffect(greetingPending) {
        if (greetingPending) {
            delay(8_000)
            if (greetingPending && !disposed) {
                greetingPending = false; greeted = true
                if (!ttsReady && !app.ocmobile.data.ElevenLabs.enabled) {
                    ttsFailed = true; ttsState = "não iniciou"
                    caption = "O motor de voz do Android não iniciou, mas pode falar que eu ouço."
                }
                if (foreground && granted && talk == Talk.Idle) listen()
            }
        }
    }
    LaunchedEffect(granted, greetingPending) {
        if (granted && !greetingPending && foreground && talk == Talk.Idle) listen()
        else if (!granted && foreground && !permAsked) { permAsked = true; perm.launch(Manifest.permission.RECORD_AUDIO) }
    }
    fun close() {
        if (talk == Talk.Thinking) session?.let { id -> scope.launch { runCatching { Graph.chats.stop(id) } } }
        askGen++; askJob?.cancel(); askJob = null
        heldSpeech = null; resumeListening = false
        speechGen++; pendingSpeech = null; cancelMic()
        app.ocmobile.data.ElevenLabs.stop(); tts?.stop(); onClose(convId ?: session)
    }

    Dialog(onDismissRequest = { close() }, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Box(Modifier.fillMaxSize().screenBackdrop("VoiceMode1")) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
                Spacer(Modifier.weight(1f))
                // one ink shape that listens, thinks and talks: its edge moves with your voice, it turns slowly
                // while the agent works and swells with the reply (it was the mascot inside a ring of rays)
                VoiceOrb(talk, level, resting, Modifier.size(260.dp).tap(scale = 0.97f) {
                    when (talk) {
                        Talk.Speaking -> { speechGen++; pendingSpeech = null; heldSpeech = null; app.ocmobile.data.ElevenLabs.stop(); tts?.stop(); talk = Talk.Idle; listenSoon() } // interrupt, like in Claude
                        Talk.Idle -> { recErrors = 0; clientErrors = 0; noMatchErrors = 0; permAsked = false; lastError = ""; if (holder.rec == null) { holder.tried.clear(); holder.langOverride = null; holder.langRetried = false; recreateRecognizer() }; listen() }
                        Talk.Listening -> runCatching { holder.rec?.stopListening() }
                        Talk.Thinking -> { askGen++; askJob?.cancel(); askJob = null; app.ocmobile.data.ElevenLabs.cancelPrefetch(); session?.let { id -> scope.launch { runCatching { Graph.chats.stop(id) } } }; talk = Talk.Idle; caption = ""; listenSoon() } // tap cancels the wait AND aborts the local agent
                    }
                })
                Spacer(Modifier.height(28.dp))
                AnimatedContent(talk, label = "talk", transitionSpec = { fadeIn(tween(Mo.SMALL, easing = Mo.Out)) togetherWith fadeOut(tween(Mo.TAP, easing = Mo.Out)) }) { t ->
                    Txt(
                        when (t) {
                            Talk.Idle -> when {
                                greetingPending -> "Conectando…"
                                resting -> "Diga “Eliane” ou “Liane”"
                                session == null -> "Vamos conversar" + Graph.prefs.userName.takeIf { it.isNotBlank() }?.let { ", $it" }.orEmpty()
                                else -> "Pronta — toque para falar"
                            }
                            Talk.Listening -> "Ouvindo…"
                            Talk.Thinking -> "Pensando… aguarde"
                            Talk.Speaking -> "Falando… toque para interromper"
                        },
                        size = 24.sp, family = Oc.heading,
                    )
                }
                Spacer(Modifier.height(14.dp))
                Box(Modifier.height(96.dp).padding(horizontal = 32.dp), contentAlignment = Alignment.TopCenter) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Txt(caption.takeLast(240), size = 16.sp, color = c.textDim, lineHeight = 22.sp, maxLines = 4, align = TextAlign.Center)
                        if (brainLabel.isNotBlank()) Txt(brainLabel, size = 12.sp, color = c.textDim, align = TextAlign.Center, modifier = Modifier.padding(top = 6.dp), raw = true)
                    }
                }
                if (talk == Talk.Thinking) app.ocmobile.ui.components.WaitingBubble()
                Spacer(Modifier.height(10.dp))
                app.ocmobile.ui.components.BrainToggleButton(enabled = talk != Talk.Thinking, onNeedOnline = {
                    caption = "O cérebro online ainda não está conectado. Conecte a OpenRouter em Configurações → OpenRouter."
                })
                Spacer(Modifier.height(10.dp))
                Txt(
                    "Mic: ${if (granted) "ok" else "negado"} · Ouvido: $recognizerName · Voz: $ttsState" +
                        if (lastError.isNotBlank()) " · Último erro: $lastError" else "",
                    size = 11.sp, color = c.textDim, align = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 24.dp),
                )
                Txt(
                    Speech.timingLabel(connectMs, listenMs, brainMs, voiceMs),
                    size = 11.sp, color = c.textDim, align = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 2.dp), raw = true,
                )
                Spacer(Modifier.weight(1f))
                Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                    RoundBtn(if (speaker) Ic.Volume else Ic.VolumeOff, false) {
                        speaker = !speaker
                        if (!speaker) { speechGen++; pendingSpeech = null; heldSpeech = null; app.ocmobile.data.ElevenLabs.stop(); tts?.stop(); if (talk == Talk.Speaking) { talk = Talk.Idle; listenSoon() } }
                    }
                    Spacer(Modifier.weight(1f))
                    // microphone: off/on
                    Box(
                        Modifier.size(64.dp).clip(CircleShape).background(if (muted) c.danger.copy(alpha = .18f) else c.surfaceHigh).tap {
                            muted = !muted
                            if (muted) { cancelMic(); if (talk == Talk.Listening) talk = Talk.Idle } else if (talk == Talk.Idle) listen()
                        },
                        contentAlignment = Alignment.Center,
                    ) { Ico(if (muted) Ic.MicOff else Ic.Mic, tint = if (muted) c.danger else c.text, size = 26.dp) }
                    Spacer(Modifier.weight(1f))
                    RoundBtn(Ic.Close, true) { close() }
                }
            }
        }
    }
    if (showDeletedPopup) app.ocmobile.ui.components.DeletedChatDialog(
        onCreate = {
            showDeletedPopup = false
            convId = null; session = null; directHistory.clear(); caption = "Pode falar."
        },
        onDismiss = { showDeletedPopup = false },
    )
}

@Composable
private fun RoundBtn(icon: androidx.compose.ui.graphics.vector.ImageVector, filled: Boolean, onClick: () -> Unit) {
    val c = Oc.c
    Box(
        Modifier.size(52.dp).clip(CircleShape).background(if (filled) c.text else c.surfaceHigh).border(1.dp, if (filled) c.text else c.border, CircleShape).tap(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Ico(icon, tint = if (filled) c.bg else c.text, size = 22.dp) }
}

/**
 * Eliane's two glowing pink eyes in the voice screen, the same face as index.html:
 * idle they float and blink; listening they widen and pulse with the voice; thinking they orbit with a
 * brighter glow; speaking they smile and pulse with the reply; resting they sleep closed.
 */
@Composable
private fun VoiceOrb(talk: Talk, level: Float, sleeping: Boolean, modifier: Modifier) {
    val c = Oc.c
    val t = rememberInfiniteTransition(label = "orb")
    val ph by t.animateFloat(0f, 1f, infiniteRepeatable(tween(4000, easing = LinearEasing)), label = "ph")
    val lv by animateFloatAsState(level, tween(Mo.TAP, easing = Mo.Out), label = "lv")
    Canvas(modifier) {
        val cx = size.width / 2f; val cy = size.height / 2f
        val p = (ph * 2 * PI).toFloat()
        val mood = when {
            sleeping && talk == Talk.Idle -> CloudMood.Sleep
            talk == Talk.Speaking -> CloudMood.Happy
            talk == Talk.Listening -> CloudMood.Surprised
            else -> CloudMood.Idle
        }
        val breathe = sin(p * 2f) * 0.008f
        val R = size.minDimension * (0.13f + breathe) * (1f + lv * 0.08f)
        val thinkT = ph * 4000f / 320f
        val lookX: Float
        val lookY: Float
        when {
            talk == Talk.Thinking -> { lookX = cos(thinkT).toFloat() * 0.55f; lookY = -0.45f + sin(thinkT).toFloat() * 0.22f }
            talk == Talk.Speaking -> { lookX = 0.15f * sin(p * 2f); lookY = 0f }
            talk == Talk.Listening -> { lookX = 0.1f * sin(p); lookY = 0.15f }
            else -> { lookX = 0.35f * sin(p * 0.5f); lookY = 0f }
        }
        val blink = if (talk == Talk.Idle && !sleeping) {
            when { ph in 0.92f..0.94f -> (ph - 0.92f) / 0.02f; ph in 0.94f..0.96f -> (0.96f - ph) / 0.02f; else -> 0f }.coerceIn(0f, 1f) * 0.6f
        } else 0f
        val lvl = when (talk) {
            Talk.Speaking, Talk.Listening -> lv
            Talk.Thinking -> 0.25f + 0.2f * sin(p * 2f)
            else -> 0f
        }
        drawEyes(cx, cy, R, mood, lookX, lookY, blink, cut = c.bg, level = lvl, talk = talk == Talk.Listening || talk == Talk.Speaking)
    }
}
