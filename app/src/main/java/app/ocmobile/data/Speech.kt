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

    /** Packages whose recognizer actually hears pt-BR on the phones this runs on, best first. */
    private val preferredPackages = listOf(
        "com.google.android.googlequicksearchbox", "com.google.android.as",
        "com.samsung.android.bixby.agent", "com.samsung.android.app.sbrowser",
    )

    /**
     * Every recognizer worth trying, in order: preferred external services, then the
     * on-device recognizer (API 31+, represented by a null component), then any other
     * external service. Our own package is always excluded — Eliane declares a
     * RecognitionService that forwards to an external one, so picking ourselves (which
     * the bare system default does once she is the default assistant) recurses forever
     * and hears nothing. Non-exported or disabled services are skipped: creating a
     * recognizer for one fails or never answers.
     */
    fun recognizerCandidates(ctx: Context): List<ComponentName?> {
        val services = runCatching {
            ctx.packageManager.queryIntentServices(Intent(RecognitionService.SERVICE_INTERFACE), 0)
        }.getOrNull().orEmpty().mapNotNull { it.serviceInfo }
            .filter { it.packageName != ctx.packageName && it.exported && it.enabled &&
                runCatching { it.applicationInfo.enabled }.getOrDefault(true) }
            .map { ComponentName(it.packageName, it.name) }
            .distinct()
        val preferred = preferredPackages.flatMap { pkg -> services.filter { it.packageName == pkg } }
        val rest = services.filter { it.packageName !in preferredPackages }
        val onDevice: List<ComponentName?> =
            if (android.os.Build.VERSION.SDK_INT >= 31 &&
                runCatching { SpeechRecognizer.isOnDeviceRecognitionAvailable(ctx) }.getOrDefault(false)
            ) listOf(null) else emptyList()
        // start from the recognizer that already worked on this phone: walking dead
        // candidates on every voice open was pure connection delay
        return rememberedFirst(preferred + onDevice + rest, { componentKey(it) }, Graph.prefs.voiceRecognizer)
    }

    /**
     * Create the first recognizer in [recognizerCandidates] order that is not in [skip]
     * and whose creation does not throw. Returns it with its component (null component =
     * the on-device recognizer). There is deliberately NO bare-default fallback:
     * `createSpeechRecognizer(ctx)` resolves to Eliane's own forwarding service when she
     * is the default assistant. Callers advance by adding the returned component to
     * their skip set and calling again. Main thread only, like SpeechRecognizer itself.
     */
    fun createRecognizer(ctx: Context, skip: Set<ComponentName?> = emptySet()): Pair<SpeechRecognizer, ComponentName?>? {
        for (candidate in recognizerCandidates(ctx)) {
            if (candidate in skip) continue
            val rec = if (candidate == null) {
                if (android.os.Build.VERSION.SDK_INT >= 31)
                    runCatching { SpeechRecognizer.createOnDeviceSpeechRecognizer(ctx) }.getOrNull()
                else null
            } else runCatching { SpeechRecognizer.createSpeechRecognizer(ctx, candidate) }.getOrNull()
            if (rec != null) return rec to candidate
        }
        return null
    }

    /** Stable key for a candidate, persisted when it hears a full phrase. */
    fun componentKey(component: ComponentName?): String = component?.flattenToString() ?: "ondevice"

    /** [remembered] first, the rest in their original order; unknown remembered = unchanged. */
    fun <T> rememberedFirst(items: List<T>, key: (T) -> String, remembered: String): List<T> {
        if (remembered.isBlank()) return items
        val hit = items.firstOrNull { key(it) == remembered } ?: return items
        return listOf(hit) + items.filter { it !== hit }
    }

    /** This candidate heard a full phrase: start from it next time. */
    fun rememberGood(component: ComponentName?) { Graph.prefs.voiceRecognizer = componentKey(component) }

    /** Recognizer watchdog: no sign of life at all is a dead candidate (detect fast,
     *  one same-candidate retry, then advance); speech heard gets longer, and partials
     *  keep resetting the clock, so a long phrase is never cut. */
    fun recWatchdogMs(heardSpeech: Boolean): Long = if (heardSpeech) 20_000L else 8_000L

    /**
     * First TTS chunk that is already final while a reply still streams: only once the
     * speakable text passes one chunk, so the first piece cannot grow anymore. Used to
     * prefetch ElevenLabs synthesis during streaming; null = nothing safe yet.
     */
    fun firstStableChunk(streamed: String): String? {
        val clean = speakable(streamed)
        if (clean.length <= 380) return null
        return chunks(clean).firstOrNull()
    }

    /** Per-stage voice timings for the diagnostic line; -1 = stage not measured yet. */
    fun timingLabel(connectMs: Long, listenMs: Long, brainMs: Long, voiceMs: Long): String {
        fun f(ms: Long) = if (ms < 0) "—" else if (ms < 1000) "${ms}ms" else "%.1fs".format(Locale.US, ms / 1000.0)
        return "Tempos: conectar ${f(connectMs)} · ouvir ${f(listenMs)} · IA ${f(brainMs)} · voz ${f(voiceMs)}"
    }

    /** First external candidate, for callers that only need a component. Never our own package. */
    fun recognizerComponent(ctx: Context): ComponentName? =
        recognizerCandidates(ctx).firstOrNull { it != null }

    /** Diagnostic label for the recognizer actually in use. */
    fun componentLabel(component: ComponentName?): String =
        component?.flattenToShortString() ?: "no aparelho (on-device)"

    fun recognizerName(ctx: Context): String {
        val candidates = recognizerCandidates(ctx)
        return if (candidates.isEmpty()) "indisponível" else componentLabel(candidates.first())
    }

    /** Errors that mean this candidate will not work; callers move to the next candidate
     *  instead of retrying it. 12/13 = language unsupported / not available for download:
     *  callers first retry once in pt-BR when the current tag differs, then advance. */
    fun isCandidateFatal(error: Int): Boolean =
        error == SpeechRecognizer.ERROR_AUDIO || error == SpeechRecognizer.ERROR_SERVER ||
            error == 11 || error == 12 || error == 13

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

    fun recognizerIntent(preferOffline: Boolean = false, lang: String = tag()): Intent =
        Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
        .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        .putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang)
        .putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, lang)
        // don't cut the phrase at the first short pause (default endpointing is eager and
        // chopped sentences mid-way); recognizers that ignore these extras keep their defaults
        .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1400L)
        .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 900L)
        .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 500L)
        .apply {
            // the on-device tier only has downloaded language data: ask it to stay offline
            if (preferOffline) putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            // Android 14+: the recognizer may follow the speaker between their language and English
            if (android.os.Build.VERSION.SDK_INT >= 34) {
                putExtra(RecognizerIntent.EXTRA_ENABLE_LANGUAGE_DETECTION, true)
                putExtra(RecognizerIntent.EXTRA_ENABLE_LANGUAGE_SWITCH, RecognizerIntent.LANGUAGE_SWITCH_BALANCED)
                putStringArrayListExtra(RecognizerIntent.EXTRA_LANGUAGE_SWITCH_ALLOWED_LANGUAGES, arrayListOf(lang, "en-US").distinct().let { ArrayList(it) })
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
     * Text as it should be spoken: code blocks and bare URLs are not read out loud,
     * markdown is stripped but its words stay. No length cap here — callers queue
     * [chunks] so a long reply is spoken whole instead of cut at an arbitrary limit.
     */
    fun speakable(text: String): String = text
        .replace(Regex("```[\\s\\S]*?```"), " código omitido. ")
        .replace(Regex("!\\[([^\\]]*)\\]\\([^)]*\\)"), "$1")
        .replace(Regex("\\[([^\\]]+)\\]\\([^)]*\\)"), "$1")
        .replace(Regex("https?://\\S+"), "link")
        .replace(Regex("[`*#>_|]"), "")
        .replace(Regex("\\s+"), " ").trim()

    /** Generous speaking-time estimate for the TTS watchdog: slow voices, numbers and
     *  siglas read well under 9 chars/s, so budget ~70ms/char plus startup slack. */
    fun ttsWatchdogMs(chars: Int): Long = 12_000L + chars * 90L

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
