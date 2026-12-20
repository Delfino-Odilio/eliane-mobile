package app.ocmobile.ui.screens

import app.ocmobile.ui.theme.Mo

import app.ocmobile.ui.theme.screenBackdrop
import android.Manifest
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
import app.ocmobile.Graph
import app.ocmobile.data.CHAT_DIR
import app.ocmobile.data.ElianeCommands
import app.ocmobile.ui.components.CloudMood
import app.ocmobile.ui.components.Ico
import app.ocmobile.ui.components.drawEyes
import app.ocmobile.ui.components.Txt
import app.ocmobile.ui.components.tap
import app.ocmobile.ui.theme.Ic
import app.ocmobile.ui.theme.Oc
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private enum class Talk { Idle, Listening, Thinking, Speaking }

/**
 * Voice mode, like in Claude: a conversation screen. Listen (SpeechRecognizer), send to the chat,
 * wait for the agent's reply and read it aloud (TextToSpeech), then listen again.
 * [sessionId] = null: a new chat is created with the first phrase; [onClose] gets the chat id if one appeared.
 */
@Composable
fun VoiceMode(sessionId: String?, forceCloud: Boolean = false, onClose: (String?) -> Unit) {
    val c = Oc.c
    val ctx = LocalContext.current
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
    val perm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it; if (!it) caption = "Microphone access is needed to talk" }

    // explicit external recognizer: the system default hears nothing on some phones
    val recognizer = remember { app.ocmobile.data.Speech.createRecognizer(ctx) }
    val recognizerName = remember { app.ocmobile.data.Speech.recognizerName(ctx) }
    var lastError by remember { mutableStateOf("") }
    var ttsState by remember { mutableStateOf("iniciando") }
    var greeted by remember { mutableStateOf(false) }
    var tts by remember { mutableStateOf<TextToSpeech?>(null) }
    var ttsReady by remember { mutableStateOf(false) }
    var pendingSpeech by remember { mutableStateOf<String?>(null) }
    var recErrors by remember { mutableStateOf(0) }
    // guards against the voice bugs: a second startListening while one is live (ERROR_CLIENT/BUSY
    // loops), stale TTS callbacks from an interrupted reply restarting the mic, and a reply whose
    // "done" callback never arrives leaving the screen stuck on Speaking forever
    var listening by remember { mutableStateOf(false) }
    var speechGen by remember { mutableStateOf(0) }
    var disposed by remember { mutableStateOf(false) }
    var listenNext by remember { mutableStateOf<() -> Unit>({}) }
    // in the cloud look the voice is the cloud's: a little higher
    val cloud = Oc.look.id == "cloud" || forceCloud

    /** Mic off before she makes any sound: a live recognizer hears her own voice,
     *  answers herself, or dies with ERROR_CLIENT/BUSY and the conversation stalls. */
    fun cancelMic() {
        recognizer?.cancel(); listening = false; level = 0f
    }

    fun speakAndroid(text: String) {
        cancelMic()
        val t = tts
        if (!speaker || text.isBlank()) { talk = Talk.Idle; listenNext(); return }
        // TTS engine still starting: hold the reply instead of speaking into the void (no callback ever came back)
        if (t == null || !ttsReady) {
            pendingSpeech = text; talk = Talk.Speaking
            // a TTS engine that never finishes starting used to freeze the screen on Speaking
            scope.launch {
                delay(8_000)
                if (!disposed && !ttsReady && pendingSpeech == text) {
                    pendingSpeech = null; ttsState = "não iniciou"
                    caption = "O motor de voz do Android não iniciou. Confira em Configurações do Android → Saída de texto para voz."
                    talk = Talk.Idle; listenNext()
                }
            }
            return
        }
        val clean = text.replace(Regex("```[\\s\\S]*?```"), " code omitted. ").replace(Regex("[`*#>_|\\[\\]]"), "").replace(Regex("\\((/|https?://)[^)]*\\)"), "").take(2500) // i18n-ignore
        // the mascot speaks only a touch higher: raising the pitch more made any voice sound synthetic
        val voiceProblem = app.ocmobile.data.Speech.applyVoice(t, clean, pitch = if (cloud) 1.06f else 1f)
        if (voiceProblem.isNotBlank()) { ttsState = voiceProblem; lastError = voiceProblem }
        talk = Talk.Speaking
        // sentence-sized pieces: one giant utterance gets cut off mid-reply by several TTS engines
        val parts = app.ocmobile.data.Speech.chunks(clean)
        if (parts.isEmpty()) { talk = Talk.Idle; listenNext(); return }
        val gen = ++speechGen
        var lastQueued = false
        parts.forEachIndexed { i, part ->
            val mode = if (i == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
            val ok = t.speak(part, mode, null, if (i == parts.lastIndex) "voice-$gen" else "voice-$gen-$i") == TextToSpeech.SUCCESS
            if (i == parts.lastIndex) lastQueued = ok
        }
        // if the last piece didn't queue, its done-callback never comes: don't stay Speaking forever.
        // Say why instead of going mute: engine refusing usually means no voice data for the language.
        if (!lastQueued) {
            lastError = "voz Android recusou falar"
            ttsState = "erro ao falar — confira Configurações do Android → Saída de texto para voz (instale a voz em português)"
            caption = "Não consegui falar com a voz do Android. Confira a saída de texto para voz do aparelho, ou cole sua chave ElevenLabs em Configurações → Voz."
            talk = Talk.Idle; listenNext(); return
        }
        // watchdog: some engines drop the done-callback (network voice, engine death) — after a
        // generous estimate of the speaking time, hand the mic back instead of freezing
        scope.launch {
            delay(10_000L + parts.sumOf { it.length } * 110L)
            if (!disposed && talk == Talk.Speaking && speechGen == gen) { tts?.stop(); talk = Talk.Idle; listenNext() }
        }
    }

    fun speak(text: String) {
        cancelMic()
        val t = tts
        if (!speaker || text.isBlank()) { talk = Talk.Idle; listenNext(); return }
        // ElevenLabs female voice when the user pasted their key (Settings → Voice); any failure
        // (no internet, bad key, no credits) falls back to the Android TTS below, never mute
        if (app.ocmobile.data.ElevenLabs.enabled) {
            val clean = text.replace(Regex("```[\\s\\S]*?```"), " code omitted. ").replace(Regex("[`*#>_|\\[\\]]"), "").replace(Regex("\\((/|https?://)[^)]*\\)"), "").take(2500) // i18n-ignore
            val parts = app.ocmobile.data.Speech.chunks(clean)
            if (parts.isEmpty()) { talk = Talk.Idle; listenNext(); return }
            talk = Talk.Speaking; ttsState = "ElevenLabs · ${app.ocmobile.data.ElevenLabs.voiceName}"
            val gen = ++speechGen
            scope.launch {
                val spoke = runCatching { app.ocmobile.data.ElevenLabs.speak(ctx, parts) }.getOrDefault(false)
                if (disposed || speechGen != gen) return@launch
                if (spoke) { talk = Talk.Idle; listenNext() } else {
                    // visible reason + Android voice takes over: never mute
                    val why = app.ocmobile.data.ElevenLabs.lastError
                    if (why.isNotBlank()) { lastError = why; ttsState = "$why · usando voz Android" }
                    speakAndroid(text)
                }
            }
            // watchdog like the Android path: a stuck request must hand the mic back
            scope.launch {
                delay(20_000L + parts.sumOf { it.length } * 160L)
                if (!disposed && talk == Talk.Speaking && speechGen == gen) { speechGen++; app.ocmobile.data.ElevenLabs.stop(); talk = Talk.Idle; listenNext() }
            }
            return
        }
        speakAndroid(text)
    }

    // Unified voice: same two brains as the chat. OpenRouter connected: online answers with
    // Eliane's hidden prompt and the local server stays stopped; device/offline task: both
    // brains race, fastest visible reply wins, the other is cancelled. One reply, labelled.
    val directHistory = remember { mutableListOf<Pair<String, String>>() }

    /** Send a phrase and wait for the agent's reply. */
    fun ask(text: String) {
        if (talk == Talk.Thinking || disposed) return
        cancelMic()
        // "pede para a Muse …": vai para a fila da Muse do usuário, não para o modelo daqui
        app.ocmobile.data.MuseBridge.command(text)?.let { caption = it; speak(it); return }
        talk = Talk.Thinking; caption = text; brainLabel = ""
        scope.launch {
            try {
                val history = if (session != null) app.ocmobile.data.Hybrid.historyOf(Graph.chats.chat(session!!)) else directHistory.toList()
                val reply = app.ocmobile.data.Hybrid.ask(ctx, text, history, sessionId = session) { soFar, source ->
                    caption = soFar; brainLabel = source
                }
                reply.sessionId?.let { session = it }
                if (session == null || reply.source == app.ocmobile.data.Hybrid.onlineLabel) {
                    directHistory.add("user" to text); directHistory.add("assistant" to reply.text)
                }
                if (disposed) return@launch
                caption = reply.text; brainLabel = reply.source
                speak(reply.text)
            } catch (e: Exception) {
                if (disposed) return@launch
                caption = e.message ?: "Something went wrong"
                talk = Talk.Idle; listenNext()
            }
        }
    }

    fun listen() {
        if (disposed || listening || talk == Talk.Speaking || talk == Talk.Thinking) return
        val r = recognizer ?: run { caption = "Speech recognition is not available on this device"; return }
        if (!granted) { perm.launch(Manifest.permission.RECORD_AUDIO); return }
        if (muted) { talk = Talk.Idle; return }
        talk = Talk.Listening; caption = ""; listening = true
        r.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) { level = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f) }
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() { level = 0f }
            override fun onError(error: Int) {
                level = 0f; listening = false
                // cancelled because she started speaking/thinking: not an error to report or retry
                if (talk != Talk.Listening || disposed) return
                lastError = app.ocmobile.data.Speech.errorName(error)
                if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
                    granted = false; caption = "Microphone access is needed to talk"; talk = Talk.Idle; return
                }
                // silence, not understood, or the recognizer tripping over its own restart (CLIENT/BUSY are
                // the usual "voice stopped by itself"): keep listening, with a growing pause so a broken
                // recognizer doesn't spin the CPU, and give up only after many failures in a row
                val transient = error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT ||
                    error == SpeechRecognizer.ERROR_CLIENT || error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY ||
                    error == SpeechRecognizer.ERROR_NETWORK || error == SpeechRecognizer.ERROR_NETWORK_TIMEOUT
                if (transient && recErrors < 12) {
                    recErrors++
                    scope.launch { delay(300L + recErrors * 150L); if (talk == Talk.Listening) listen() }
                } else { talk = Talk.Idle; caption = "Não consegui ouvir (${app.ocmobile.data.Speech.errorName(error)}). Toque na tela para tentar de novo." }
            }
            override fun onResults(results: Bundle?) {
                level = 0f; recErrors = 0; listening = false
                if (disposed || talk == Talk.Speaking || talk == Talk.Thinking) return
                val t = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                if (t.isBlank()) { scope.launch { delay(200); listen() }; return }
                // "Eliane, pode descansar": stop and rest until the name is heard again (same rules as index.html)
                if (ElianeCommands.parar(t)) {
                    speechGen++; pendingSpeech = null
                    tts?.stop(); app.ocmobile.data.ElevenLabs.stop(); talk = Talk.Idle; resting = true; caption = "Tudo bem. Diga “Eliane” para me chamar."
                    scope.launch { delay(200); if (talk == Talk.Idle) listen() }
                    return
                }
                val called = ElianeCommands.chamada(t)
                if (resting && !called) {
                    caption = "Diga “Eliane” para me chamar."
                    scope.launch { delay(150); listen() }
                    return
                }
                if (called) {
                    resting = false
                    val rest = ElianeCommands.semNome(t)
                    if (rest.isBlank()) { talk = Talk.Idle; caption = "Pode falar."; scope.launch { delay(200); listen() } }
                    else ask(rest)
                    return
                }
                resting = false
                ask(t)
            }
            override fun onPartialResults(partial: Bundle?) {
                if (talk != Talk.Listening) return
                partial?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.let { if (it.isNotBlank()) caption = it }
            }
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        val ok = runCatching { r.startListening(app.ocmobile.data.Speech.recognizerIntent()) }.isSuccess
        if (!ok) {
            listening = false
            if (recErrors < 12) { recErrors++; scope.launch { delay(500); if (talk == Talk.Listening) listen() } }
            else talk = Talk.Idle
        }
    }
    /** Back to listening after speaking, with a short pause so the recognizer doesn't hear
     *  the tail of Eliane's own voice and answer herself. */
    fun listenSoon() { scope.launch { delay(400); if (!disposed && talk == Talk.Idle) listen() } }

    listenNext = { listenSoon() }

    DisposableEffect(Unit) {
        // with ElevenLabs she doesn't wait for the Android engine to greet
        if (app.ocmobile.data.ElevenLabs.enabled && !greeted) {
            greeted = true; speak("Pode falar.")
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
                        scope.launch { if (!disposed && talk == Talk.Speaking) { talk = Talk.Idle; listenSoon() } }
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
                if (pending != null) speak(pending)
                else if (!greeted) {
                    // a short greeting proves the voice works and hands the mic over right after
                    greeted = true; speak("Pode falar.")
                }
            } else if (!app.ocmobile.data.ElevenLabs.enabled) { ttsState = "erro ao iniciar"; caption = "O motor de voz do Android não iniciou. Confira em Configurações do Android → Saída de texto para voz."; talk = Talk.Idle; listenNext() }
        }
        onDispose {
            disposed = true; speechGen++; pendingSpeech = null
            recognizer?.cancel(); recognizer?.destroy()
            app.ocmobile.data.ElevenLabs.stop(); tts?.stop(); tts?.shutdown()
        }
    }
    LaunchedEffect(granted) { if (granted) listen() else perm.launch(Manifest.permission.RECORD_AUDIO) }
    // resultado que a Muse do usuário devolveu: mostra e fala, se não estiver no meio de outra fala
    LaunchedEffect(Unit) {
        app.ocmobile.data.MuseBridge.results.collect { p ->
            if (!disposed && talk != Talk.Speaking && talk != Talk.Thinking) {
                val msg = "Sua Muse respondeu: " + p.resultado
                caption = msg; speak(msg)
            }
        }
    }

    fun close() { speechGen++; pendingSpeech = null; recognizer?.cancel(); app.ocmobile.data.ElevenLabs.stop(); tts?.stop(); onClose(session) }

    Dialog(onDismissRequest = { close() }, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Box(Modifier.fillMaxSize().screenBackdrop("VoiceMode1")) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
                Spacer(Modifier.weight(1f))
                // one ink shape that listens, thinks and talks: its edge moves with your voice, it turns slowly
                // while the agent works and swells with the reply (it was the mascot inside a ring of rays)
                VoiceOrb(talk, level, resting, Modifier.size(260.dp).tap(scale = 0.97f) {
                    when (talk) {
                        Talk.Speaking -> { speechGen++; pendingSpeech = null; app.ocmobile.data.ElevenLabs.stop(); tts?.stop(); talk = Talk.Idle; listenSoon() } // interrupt, like in Claude
                        Talk.Idle -> { recErrors = 0; lastError = ""; listen() }
                        Talk.Listening -> recognizer?.stopListening()
                        Talk.Thinking -> {}
                    }
                })
                Spacer(Modifier.height(28.dp))
                AnimatedContent(talk, label = "talk", transitionSpec = { fadeIn(tween(Mo.SMALL, easing = Mo.Out)) togetherWith fadeOut(tween(Mo.TAP, easing = Mo.Out)) }) { t ->
                    Txt(
                        when (t) {
                            Talk.Idle -> if (resting) "Diga “Eliane” para chamar" else if (session == null) "Let's talk" + Graph.prefs.userName.takeIf { it.isNotBlank() }?.let { ", $it" }.orEmpty() else "Tap to talk"
                            Talk.Listening -> "Listening…"
                            Talk.Thinking -> "Pensando… aguarde"
                            Talk.Speaking -> "Tap to interrupt"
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
                app.ocmobile.ui.components.BrainToggleButton(onNeedOnline = {
                    caption = "O cérebro online ainda não está conectado. Conecte a OpenRouter em Configurações → OpenRouter."
                })
                Spacer(Modifier.height(10.dp))
                Txt(
                    "Mic: ${if (granted) "ok" else "negado"} · Ouvido: $recognizerName · Voz: $ttsState" +
                        if (lastError.isNotBlank()) " · Último erro: $lastError" else "",
                    size = 11.sp, color = c.textDim, align = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 24.dp),
                )
                Spacer(Modifier.weight(1f))
                Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                    RoundBtn(if (speaker) Ic.Volume else Ic.VolumeOff, false) {
                        speaker = !speaker
                        if (!speaker) { speechGen++; pendingSpeech = null; app.ocmobile.data.ElevenLabs.stop(); tts?.stop(); if (talk == Talk.Speaking) { talk = Talk.Idle; listenSoon() } }
                    }
                    Spacer(Modifier.weight(1f))
                    // microphone: off/on
                    Box(
                        Modifier.size(64.dp).clip(CircleShape).background(if (muted) c.danger.copy(alpha = .18f) else c.surfaceHigh).tap {
                            muted = !muted
                            if (muted) { recognizer?.cancel(); listening = false; if (talk == Talk.Listening) talk = Talk.Idle } else if (talk == Talk.Idle) listen()
                        },
                        contentAlignment = Alignment.Center,
                    ) { Ico(if (muted) Ic.MicOff else Ic.Mic, tint = if (muted) c.danger else c.text, size = 26.dp) }
                    Spacer(Modifier.weight(1f))
                    RoundBtn(Ic.Close, true) { close() }
                }
            }
        }
    }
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
