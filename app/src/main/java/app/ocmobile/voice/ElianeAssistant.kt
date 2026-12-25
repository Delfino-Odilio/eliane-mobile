package app.ocmobile.voice

import android.content.ComponentName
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
import app.ocmobile.Graph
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
        // The voice agent has tools (files, phone, credits): never over the lock screen.
        // Locked phone: ask Android to dismiss the keyguard first, open only after unlock.
        val km = getSystemService(android.app.KeyguardManager::class.java)
        if (km?.isKeyguardLocked == true) {
            km.requestDismissKeyguard(this, object : android.app.KeyguardManager.KeyguardDismissCallback() {
                override fun onDismissSucceeded() { showVoice() }
                override fun onDismissError() { finish() }
                override fun onDismissCancelled() { finish() }
            })
        } else showVoice()
    }

    private fun showVoice() {
        setContent {
            OcTheme {
                VoiceMode(sessionId = null, cloudLook = true) { finish() }
                // Bus questions by voice may need location/GPS/notification permission:
                // without this host the request had no visible screen and waited for timeout.
                app.ocmobile.ui.components.BusPermissionHost()
            }
        }
    }

    // the voice conversation is the app in the foreground, same as MainActivity: without
    // this, ChatHub thinks nobody is looking and notifications fire over the conversation.
    // Simple set (no counter): MainActivity re-asserts true in its own onStart.
    override fun onStart() { super.onStart(); runCatching { Graph.chats.foreground = true } }
    override fun onStop() { super.onStop(); runCatching { Graph.chats.foreground = false } }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        // re-invoked while locked with the conversation already composed: the
        // showWhenLocked window must not expose it — hide and ask for unlock again
        val km = getSystemService(android.app.KeyguardManager::class.java)
        if (km?.isKeyguardLocked == true) {
            setContent { OcTheme { } }
            km.requestDismissKeyguard(this, object : android.app.KeyguardManager.KeyguardDismissCallback() {
                override fun onDismissSucceeded() { showVoice() }
                override fun onDismissError() { finish() }
                override fun onDismissCancelled() { finish() }
            })
        }
    }
}

/**
 * The recognition service the assistant role requires. Eliane has no recognizer of her
 * own, so this forwards to the phone's external ones — Google first, then Samsung, then
 * on-device, then the rest, the same candidate walk [Speech.createRecognizer] makes for
 * the voice screen (it excludes our own package, so this never forwards to itself, and
 * there is no bare-default fallback, which would resolve back to this service).
 * A candidate that fails fatally is replaced internally; the caller only sees an error
 * after the last candidate. Every other callback is relayed as-is.
 */
class ElianeRecognitionService : RecognitionService() {
    private val main = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var comp: ComponentName? = null
    private var generation = 0
    private var attempt = 0
    private val tried = mutableSetOf<ComponentName?>()
    private var langOverride: String? = null
    private var langRetried = false
    private var clientErrors = 0
    private var callback: Callback? = null
    private var request: Intent? = null

    override fun onStartListening(recognizerIntent: Intent, listener: Callback) {
        // SpeechRecognizer must be created and driven from the main thread
        main.post {
            val gen = ++generation
            tried.clear(); langOverride = null; langRetried = false; clientErrors = 0
            callback = listener; request = recognizerIntent
            if (!startAttempt(gen)) relayError(gen, SpeechRecognizer.ERROR_CLIENT)
        }
    }

    /**
     * Create the next untried candidate and start it. False when no candidate could be
     * created (caller relays the error); a startListening throw advances internally.
     */
    private fun startAttempt(gen: Int): Boolean {
        destroyRecognizer()
        val created = Speech.createRecognizer(this, tried) ?: return false
        val rec = created.first
        recognizer = rec; comp = created.second
        val myAttempt = ++attempt
        rec.setRecognitionListener(ForwardingListener(gen, myAttempt))
        val started = runCatching { rec.startListening(buildIntent()) }.isSuccess
        if (!started) {
            // this candidate refuses to start: give up on it and try the next, if any
            tried += comp; langOverride = null; langRetried = false; clientErrors = 0
            return startAttempt(gen)
        }
        return true
    }

    /** Keep the caller's extras; fill only what an assistant invocation usually leaves out. */
    private fun buildIntent(): Intent = Intent(request).apply {
        if (!hasExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL))
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        if (!hasExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS))
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        val lang = langOverride
        if (lang != null) {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, lang)
        } else if (!hasExtra(RecognizerIntent.EXTRA_LANGUAGE)) {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Speech.tag())
        }
        // null component = on-device tier: prefer offline so it uses downloaded data
        if (comp == null) putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
    }

    private fun effectiveLang(): String =
        langOverride ?: request?.getStringExtra(RecognizerIntent.EXTRA_LANGUAGE) ?: Speech.tag()

    /** Restart the same candidate shortly (pt-BR retry, CLIENT/BUSY budget). */
    private fun restartSame(gen: Int) {
        main.postDelayed({ if (gen == generation) {
            if (!startAttempt(gen)) relayError(gen, SpeechRecognizer.ERROR_CLIENT)
        } }, 350)
    }

    /** Give up on the current candidate; relay [error] only when none are left. */
    private fun advance(gen: Int, error: Int) {
        tried += comp
        langOverride = null; langRetried = false; clientErrors = 0
        main.postDelayed({ if (gen == generation && !startAttempt(gen)) relayError(gen, error) }, 350)
    }

    private fun relayError(gen: Int, error: Int) {
        if (gen == generation) runCatching { callback?.error(error) }
    }

    override fun onStopListening(listener: Callback) {
        main.post { runCatching { recognizer?.stopListening() } }
    }

    override fun onCancel(listener: Callback) {
        main.post {
            generation++ // callbacks still in flight from the cancelled session are dropped
            attempt++
            destroyRecognizer()
            callback = null; request = null
        }
    }

    override fun onDestroy() {
        main.post { generation++; attempt++; destroyRecognizer(); callback = null; request = null }
        super.onDestroy()
    }

    private fun destroyRecognizer() {
        recognizer?.let { runCatching { it.cancel() }; runCatching { it.destroy() } }
        recognizer = null
    }

    /** Relays the external recognizer's events; stale sessions/attempts stay silent, and
     *  candidate-fatal errors are handled internally until the last candidate. */
    private inner class ForwardingListener(
        private val gen: Int,
        private val myAttempt: Int,
    ) : RecognitionListener {
        private fun live(): Boolean = gen == generation && myAttempt == attempt

        override fun onReadyForSpeech(params: Bundle?) { if (live()) runCatching { callback?.readyForSpeech(params ?: Bundle()) } }
        override fun onBeginningOfSpeech() { if (live()) runCatching { callback?.beginningOfSpeech() } }
        override fun onRmsChanged(rmsdB: Float) { if (live()) runCatching { callback?.rmsChanged(rmsdB) } }
        override fun onBufferReceived(buffer: ByteArray?) { if (live() && buffer != null) runCatching { callback?.bufferReceived(buffer) } }
        override fun onEndOfSpeech() { if (live()) runCatching { callback?.endOfSpeech() } }
        override fun onError(error: Int) {
            if (!live()) return
            when {
                // language unsupported here: one pt-BR retry on this candidate, then advance
                error == 12 || error == 13 ->
                    if (!langRetried && effectiveLang() != "pt-BR") {
                        langRetried = true; langOverride = "pt-BR"; restartSame(gen)
                    } else advance(gen, error)
                // audio/server dead on this candidate: the next one may work
                Speech.isCandidateFatal(error) -> advance(gen, error)
                // tripping over its own restart: small budget, then the next candidate
                error == SpeechRecognizer.ERROR_CLIENT || error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY ->
                    if (++clientErrors <= 3) restartSame(gen) else advance(gen, error)
                // silence, no match, permissions, network: the caller's to handle
                else -> relayError(gen, error)
            }
        }
        override fun onResults(results: Bundle?) { if (live()) runCatching { callback?.results(results ?: Bundle()) } }
        override fun onPartialResults(partialResults: Bundle?) { if (live()) runCatching { callback?.partialResults(partialResults ?: Bundle()) } }
        override fun onEvent(eventType: Int, params: Bundle?) { /* RecognitionService.Callback has no event(); nothing to relay */ }
    }
}
