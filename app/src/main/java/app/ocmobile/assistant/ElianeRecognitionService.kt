package app.ocmobile.assistant

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognitionService
import android.speech.SpeechRecognizer

/**
 * Recognition service required for Eliane to be selectable as the default assistant.
 * It forwards to the on-device recognizer when the phone has one (Android 12+);
 * using the system default recognizer here would loop back into this service.
 * The voice screen itself listens through SpeechRecognizer as before.
 */
class ElianeRecognitionService : RecognitionService() {
    private var recognizer: SpeechRecognizer? = null

    override fun onStartListening(recognizerIntent: Intent, listener: Callback) {
        stopRecognizer()
        val r = if (Build.VERSION.SDK_INT >= 31 && SpeechRecognizer.isOnDeviceRecognitionAvailable(this)) {
            SpeechRecognizer.createOnDeviceSpeechRecognizer(this)
        } else {
            // no on-device recognizer: forward to an external one (Google/Samsung), never to
            // ourselves — returning ERROR_CLIENT here made the voice screen hear nothing
            app.ocmobile.data.Speech.createRecognizer(this)
        }
        if (r == null) {
            runCatching { listener.error(SpeechRecognizer.ERROR_CLIENT) }
            return
        }
        recognizer = r
        r.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) { runCatching { listener.readyForSpeech(params) } }
            override fun onBeginningOfSpeech() { runCatching { listener.beginningOfSpeech() } }
            override fun onRmsChanged(rmsdB: Float) { runCatching { listener.rmsChanged(rmsdB) } }
            override fun onBufferReceived(buffer: ByteArray?) { runCatching { listener.bufferReceived(buffer) } }
            override fun onEndOfSpeech() { runCatching { listener.endOfSpeech() } }
            override fun onError(error: Int) { runCatching { listener.error(error) } }
            override fun onResults(results: Bundle?) { runCatching { listener.results(results) } }
            override fun onPartialResults(partialResults: Bundle?) { runCatching { listener.partialResults(partialResults) } }
            override fun onEvent(eventType: Int, params: Bundle?) { /* RecognitionService.Callback has no event() */ }
        })
        // Keep the caller's language extras; default to the app's speech language (pt-BR for Delfino).
        val intent = Intent(recognizerIntent)
        if (!intent.hasExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE)) {
            val tag = runCatching { app.ocmobile.data.Speech.tag() }.getOrDefault("pt-BR")
            intent.putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE, tag)
            intent.putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, tag)
        }
        val ok = runCatching { r.startListening(intent) }.isSuccess
        if (!ok) { stopRecognizer(); runCatching { listener.error(SpeechRecognizer.ERROR_CLIENT) } }
    }

    override fun onCancel(listener: Callback) {
        recognizer?.cancel()
        stopRecognizer()
    }

    override fun onStopListening(listener: Callback) {
        recognizer?.stopListening()
    }

    override fun onDestroy() {
        stopRecognizer()
        super.onDestroy()
    }

    private fun stopRecognizer() {
        recognizer?.let { runCatching { it.cancel(); it.destroy() } }
        recognizer = null
    }
}
