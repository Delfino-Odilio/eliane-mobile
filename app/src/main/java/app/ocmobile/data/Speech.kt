package app.ocmobile.data

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.speech.RecognitionService
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import app.ocmobile.Graph
import java.util.Locale

/** Speech language for dictation, voice mode and "Read aloud": picked in Settings → Voice. */
object Speech {
    val languages = listOf(
        "" to "Auto (the language you type in)", "ru-RU" to "Русский", "en-US" to "English", "uk-UA" to "Українська",
        "be-BY" to "Беларуская", "kk-KZ" to "Қазақ", "de-DE" to "Deutsch", "fr-FR" to "Français", "es-ES" to "Español",
        "it-IT" to "Italiano", "pl-PL" to "Polski", "pt-BR" to "Português", "id-ID" to "Bahasa Indonesia", "tr-TR" to "Türkçe", "zh-CN" to "中文", "ja-JP" to "日本語",
    )

    fun label(): String = languages.firstOrNull { it.first == Graph.prefs.speechLang }?.second ?: Graph.prefs.speechLang

    fun tag(): String = Graph.prefs.speechLang.ifBlank { auto() }

    /**
     * "Auto" is the language the person actually speaks, not the phone's menus: many keep the phone in
     * English and talk in their own language. So: the first non-English language among the system
     * languages, then among the keyboards that are turned on; only then the phone's own.
     */
    fun auto(): String {
        val sys = android.os.LocaleList.getDefault().let { l -> (0 until l.size()).map { l[it] } }
        sys.firstOrNull { it.language != "en" }?.let { return full(it) }
        runCatching {
            val imm = Graph.app.getSystemService(android.view.inputmethod.InputMethodManager::class.java)
            imm.enabledInputMethodList.flatMap { imm.getEnabledInputMethodSubtypeList(it, true) }
                .mapNotNull { st -> st.languageTag.ifBlank { @Suppress("DEPRECATION") st.locale.replace('_', '-') }.takeIf { it.isNotBlank() } }
                .map { Locale.forLanguageTag(it) }.firstOrNull { it.language.isNotBlank() && it.language != "en" }?.let { return full(it) }
        }
        return Locale.getDefault().toLanguageTag()
    }

    /** "ru" → "ru-RU": recognizers want the full tag. */
    private fun full(l: Locale): String = languages.firstOrNull { it.first.startsWith(l.language + "-") }?.first
        ?: if (l.country.isNotBlank()) l.toLanguageTag() else "${l.language}-${l.language.uppercase()}"

    /**
     * The recognizer to listen with: pick an external recognition service explicitly
     * (Google first, then Samsung) instead of trusting the system default, which on
     * some phones hears nothing (no on-device recognition or no pt-BR data for it).
     */
    fun recognizerComponent(ctx: Context): ComponentName? {
        val services = runCatching {
            ctx.packageManager.queryIntentServices(Intent(RecognitionService.SERVICE_INTERFACE), 0)
        }.getOrNull().orEmpty().mapNotNull { it.serviceInfo }
            .filter { it.packageName != ctx.packageName }
        val preferred = listOf(
            "com.google.android.googlequicksearchbox", "com.google.android.as",
            "com.samsung.android.bixby.agent", "com.samsung.android.app.sbrowser",
        )
        val pick = preferred.firstNotNullOfOrNull { pkg -> services.firstOrNull { it.packageName == pkg } }
            ?: services.firstOrNull()
        return pick?.let { ComponentName(it.packageName, it.name) }
    }

    fun createRecognizer(ctx: Context): SpeechRecognizer? =
        recognizerComponent(ctx)?.let { runCatching { SpeechRecognizer.createSpeechRecognizer(ctx, it) }.getOrNull() }
            ?: if (SpeechRecognizer.isRecognitionAvailable(ctx)) runCatching { SpeechRecognizer.createSpeechRecognizer(ctx) }.getOrNull() else null

    fun recognizerName(ctx: Context): String =
        recognizerComponent(ctx)?.packageName ?: if (SpeechRecognizer.isRecognitionAvailable(ctx)) "padrão do sistema" else "indisponível"

    fun errorName(error: Int): String = when (error) {
        SpeechRecognizer.ERROR_AUDIO -> "áudio"
        SpeechRecognizer.ERROR_CLIENT -> "cliente"
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "sem permissão de microfone"
        SpeechRecognizer.ERROR_NETWORK -> "rede"
        SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "rede (timeout)"
        SpeechRecognizer.ERROR_NO_MATCH -> "não entendi"
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "reconhecedor ocupado"
        SpeechRecognizer.ERROR_SERVER -> "servidor"
        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "silêncio"
        11 -> "servidor desconectou"
        12, 13 -> "idioma não suportado no aparelho"
        else -> "erro $error"
    }

    fun recognizerIntent(): Intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
        .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        .putExtra(RecognizerIntent.EXTRA_LANGUAGE, tag())
        .putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, tag())
        // don't cut the phrase at the first short pause (default endpointing is eager and
        // chopped sentences mid-way); recognizers that ignore these extras keep their defaults
        .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1800L)
        .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1200L)
        .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 500L)
        .apply {
            // Android 14+: the recognizer may follow the speaker between their language and English
            if (android.os.Build.VERSION.SDK_INT >= 34) {
                putExtra(RecognizerIntent.EXTRA_ENABLE_LANGUAGE_DETECTION, true)
                putExtra(RecognizerIntent.EXTRA_ENABLE_LANGUAGE_SWITCH, RecognizerIntent.LANGUAGE_SWITCH_BALANCED)
                putStringArrayListExtra(RecognizerIntent.EXTRA_LANGUAGE_SWITCH_ALLOWED_LANGUAGES, arrayListOf(tag(), "en-US").distinct().let { ArrayList(it) })
            }
        }

    /** Voice for reading: the chosen language, or in "Auto" by the text (Cyrillic → Russian). */
    fun ttsLocale(text: String): Locale = when {
        Graph.prefs.speechLang.isNotBlank() -> Locale.forLanguageTag(Graph.prefs.speechLang)
        text.any { it in 'а'..'я' || it in 'А'..'Я' } -> Locale.forLanguageTag("ru-RU")
        // Auto: read in the language the person speaks (tag()), not the phone's menu language —
        // an English-menu phone read Portuguese replies with an English voice
        else -> Locale.forLanguageTag(tag())
    }

    /**
     * Sets up reading: the language, then the most natural installed voice for it (or the one picked in
     * Settings), at a normal pitch and pace. The engine's default voice is often its oldest, flattest one,
     * which is what made reading sound robotic.
     */
    /** Returns a plain-words problem ("" when fine) so the voice screen can show why she is mute. */
    fun applyVoice(tts: android.speech.tts.TextToSpeech, text: String, pitch: Float = 1f): String {
        val loc = ttsLocale(text)
        var problem = ""
        // if the engine has no data for that locale, fall back to the speech language instead of
        // silently speaking with whatever voice was set before
        val lang = runCatching { tts.setLanguage(loc) }.getOrDefault(android.speech.tts.TextToSpeech.LANG_NOT_SUPPORTED)
        if (lang < android.speech.tts.TextToSpeech.LANG_AVAILABLE) {
            problem = "sem voz ${loc.toLanguageTag()} instalada no motor Android"
            runCatching { tts.language = Locale.forLanguageTag(tag()) }
        }
        // the most natural voice, or one of the two offered after it; any other voice picked before falls back to the first
        runCatching {
            voicesFor(tts, loc).let { vs -> (vs.take(3).firstOrNull { it.name == Graph.prefs.ttsVoice } ?: vs.firstOrNull())?.let { tts.voice = it } }
        }
        runCatching { tts.setPitch(pitch); tts.setSpeechRate(1f) }
        return problem
    }

    /**
     * Split a long reply into sentence-sized pieces for TTS: one giant utterance (the old code sent up to
     * 2500 chars at once) is truncated or cut off mid-way by several engines — the voice "stopped by itself".
     * Queue the pieces with QUEUE_ADD and only treat the last one's callback as "finished".
     */
    fun chunks(text: String, max: Int = 350): List<String> {
        val clean = text.replace(Regex("\\s+"), " ").trim()
        if (clean.length <= max) return listOf(clean).filter { it.isNotBlank() }
        val out = mutableListOf<String>()
        var rest = clean
        while (rest.length > max) {
            val window = rest.take(max)
            var cut = window.lastIndexOfAny(charArrayOf('.', '!', '?', ';', ':'))
            if (cut < max / 3) cut = window.lastIndexOf(' ')
            if (cut <= 0) cut = max - 1
            out += rest.take(cut + 1).trim()
            rest = rest.drop(cut + 1).trim()
        }
        if (rest.isNotBlank()) out += rest
        return out.filter { it.isNotBlank() }
    }

    /** Installed voices for a language, the best first: higher quality, then on the phone before online. */
    fun voicesFor(tts: android.speech.tts.TextToSpeech, loc: Locale): List<android.speech.tts.Voice> =
        runCatching { tts.voices }.getOrNull().orEmpty()
            .filter { it.locale.language == loc.language && android.speech.tts.TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features }
            // exact country first (pt-BR, not pt-PT), then voices on the phone before network ones
            // (a network voice stalls or cuts out when the connection drops), then quality
            .sortedWith(compareByDescending<android.speech.tts.Voice> { it.locale.country == loc.country }
                .thenBy { it.isNetworkConnectionRequired }
                .thenByDescending { it.quality }.thenBy { it.name })
}
