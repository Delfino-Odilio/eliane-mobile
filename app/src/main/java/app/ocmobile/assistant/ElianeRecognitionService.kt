package app.ocmobile.assistant

import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognitionService
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import app.ocmobile.data.Speech

/**
 * Recognition service required for Eliane to be selectable as the default
 * assistant. It never recognizes by itself: it forwards to an external
 * recognizer on the phone (Google first, then Samsung — see
 * [Speech.recognizerComponent], which excludes this app), so the system
 * default pointing at Eliane can never loop back into herself and hear
 * nothing, which is what killed the voice before.
 */
class ElianeRecognitionService : RecognitionService() {
    private var recognizer: SpeechRecognizer? = null

    override fun onStartListening(recognizerIntent: Intent, listener: Callback) {
        destroyRecognizer()
        val component = Speech.recognizerComponent(this)
        val rec = component?.let { runCatching { SpeechRecognizer.createSpeechRecognizer(this, it) }.getOrNull() }
            ?: runCatching { SpeechRecognizer.createSpeechRecognizer(this) }.getOrNull()
        if (rec == null) {
            runCatching { listener.error(SpeechRecognizer.ERROR_CLIENT) }
            return
        }
        recognizer = rec
        rec.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) { runCatching { listener.readyForSpeech(params) } }
            override fun onBeginningOfSpeech() { runCatching { listener.beginningOfSpeech() } }
            override fun onRmsChanged(rmsdB: Float) { runCatching { listener.rmsChanged(rmsdB) } }
            override fun onBufferReceived(buffer: ByteArray?) { runCatching { listener.bufferReceived(buffer) } }
            override fun onEndOfSpeech() { runCatching { listener.endOfSpeech() } }
            override fun onError(error: Int) { runCatching { listener.error(error) } }
            override fun onResults(results: Bundle?) { runCatching { listener.results(results) } }
            override fun onPartialResults(partialResults: Bundle?) { runCatching { listener.partialResults(partialResults) } }
            // RecognitionService.Callback has no event() method: nothing to forward
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        val intent = Intent(recognizerIntent).apply {
            if (!hasExtra(RecognizerIntent.EXTRA_LANGUAGE)) {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, Speech.tag())
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, Speech.tag())
            }
        }
        runCatching { rec.startListening(intent) }
            .onFailure { runCatching { listener.error(SpeechRecognizer.ERROR_CLIENT) } }
    }

    override fun onCancel(listener: Callback) {
        runCatching { recognizer?.cancel() }
    }

    override fun onStopListening(listener: Callback) {
        runCatching { recognizer?.stopListening() }
    }

    override fun onDestroy() {
        destroyRecognizer()
        super.onDestroy()
    }

    private fun destroyRecognizer() {
        runCatching { recognizer?.cancel() }
        runCatching { recognizer?.destroy() }
        recognizer = null
    }
}
