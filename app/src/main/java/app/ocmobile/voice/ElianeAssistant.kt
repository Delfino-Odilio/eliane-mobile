package app.ocmobile.voice

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.service.voice.VoiceInteractionService
import android.service.voice.VoiceInteractionSession
import android.service.voice.VoiceInteractionSessionService
import android.speech.RecognitionListener
import android.speech.RecognitionService
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import app.ocmobile.data.Speech
import app.ocmobile.ui.screens.VoiceMode
import app.ocmobile.ui.theme.OcTheme

/**
 * Eliane as the phone's real default assistant.
 *
 * Android only offers an app in the "digital assistant app" picker when it declares a
 * [VoiceInteractionService] (with `@xml/voice_interaction_service` pointing at its session
 * service and recognition service). Before this, Settings opened the picker but Eliane
 * never appeared in it, so the assistant gesture/button could never reach her.
 *
 * The session itself has no UI of its own: the moment the system shows it (assistant
 * gesture, long-press home/power, keyguard), it opens [AssistantActivity] — the voice
 * conversation — and finishes, so no empty session window is left behind.
 */
class ElianeVoiceInteractionService : VoiceInteractionService() {
    override fun onLaunchVoiceAssistFromKeyguard() {
        // locked phone, assistant invoked: same session, AssistantActivity shows over the keyguard
        showSession(Bundle(), VoiceInteractionSession.SHOW_WITH_ASSIST)
    }
}

class ElianeVoiceInteractionSessionService : VoiceInteractionSessionService() {
    override fun onNewSession(args: Bundle): VoiceInteractionSession = ElianeSession(this)

    private class ElianeSession(context: Context) : VoiceInteractionSession(context) {
        override fun onShow(args: Bundle?, showFlags: Int) {
            super.onShow(args, showFlags)
            runCatching {
                context.startActivity(
                    Intent(context, AssistantActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                )
            }
            // the conversation lives in the activity now; an empty session window must not linger
            finish()
        }
    }
}

/** Where the assistant gesture lands: straight into the voice conversation, no home screen first. */
class AssistantActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            OcTheme {
                VoiceMode(sessionId = null, forceCloud = true) { finish() }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        // already in the voice conversation (singleTop): nothing to restart
    }
}

/**
 * The recognition service the assistant role requires. Eliane has no recognizer of her
 * own, so this forwards to the phone's external one — Google first, then Samsung, the
 * same pick [Speech.recognizerComponent] makes for the voice screen (it excludes our own
 * package, so this never forwards to itself). Every callback is relayed to the caller.
 */
class ElianeRecognitionService : RecognitionService() {
    private val main = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var generation = 0

    override fun onStartListening(recognizerIntent: Intent, listener: Callback) {
        // SpeechRecognizer must be created and driven from the main thread
        main.post {
            val gen = ++generation
            destroyRecognizer()
            val external = Speech.recognizerComponent(this)
            val rec = if (external != null) runCatching { SpeechRecognizer.createSpeechRecognizer(this, external) }.getOrNull()
                else if (SpeechRecognizer.isRecognitionAvailable(this)) runCatching { SpeechRecognizer.createSpeechRecognizer(this) }.getOrNull()
                else null
            if (rec == null) {
                runCatching { listener.error(SpeechRecognizer.ERROR_CLIENT) }
                return@post
            }
            recognizer = rec
            rec.setRecognitionListener(ForwardingListener(gen, listener))
            // keep the caller's extras; fill only what an assistant invocation usually leaves out
            val intent = Intent(recognizerIntent).apply {
                if (!hasExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL))
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                if (!hasExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS))
                    putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                if (!hasExtra(RecognizerIntent.EXTRA_LANGUAGE))
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, Speech.tag())
            }
            runCatching { rec.startListening(intent) }
                .onFailure { if (gen == generation) runCatching { listener.error(SpeechRecognizer.ERROR_CLIENT) } }
        }
    }

    override fun onStopListening(listener: Callback) {
        main.post { runCatching { recognizer?.stopListening() } }
    }

    override fun onCancel(listener: Callback) {
        main.post {
            generation++ // callbacks still in flight from the cancelled session are dropped
            destroyRecognizer()
        }
    }

    override fun onDestroy() {
        main.post { generation++; destroyRecognizer() }
        super.onDestroy()
    }

    private fun destroyRecognizer() {
        recognizer?.let { runCatching { it.cancel() }; runCatching { it.destroy() } }
        recognizer = null
    }

    /** Relays the external recognizer's events; stale sessions (cancelled/replaced) stay silent. */
    private inner class ForwardingListener(
        private val gen: Int,
        private val listener: Callback,
    ) : RecognitionListener {
        private fun live(): Boolean = gen == generation

        override fun onReadyForSpeech(params: Bundle?) { if (live()) runCatching { listener.readyForSpeech(params ?: Bundle()) } }
        override fun onBeginningOfSpeech() { if (live()) runCatching { listener.beginningOfSpeech() } }
        override fun onRmsChanged(rmsdB: Float) { if (live()) runCatching { listener.rmsChanged(rmsdB) } }
        override fun onBufferReceived(buffer: ByteArray?) { if (live() && buffer != null) runCatching { listener.bufferReceived(buffer) } }
        override fun onEndOfSpeech() { if (live()) runCatching { listener.endOfSpeech() } }
        override fun onError(error: Int) { if (live()) runCatching { listener.error(error) } }
        override fun onResults(results: Bundle?) { if (live()) runCatching { listener.results(results ?: Bundle()) } }
        override fun onPartialResults(partialResults: Bundle?) { if (live()) runCatching { listener.partialResults(partialResults ?: Bundle()) } }
        override fun onEvent(eventType: Int, params: Bundle?) { if (live()) runCatching { listener.event(eventType, params ?: Bundle()) } }
    }
}
