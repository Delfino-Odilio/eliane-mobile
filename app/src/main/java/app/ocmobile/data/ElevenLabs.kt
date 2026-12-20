package app.ocmobile.data

import android.content.Context
import android.media.MediaPlayer
import app.ocmobile.Graph
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

/**
 * Eliane's ElevenLabs voice (female, pt-BR): live text-to-speech with the user's own API key,
 * kept only in the phone's preferences — never in the repo, never logged. Without a key, without
 * internet or on any API error the callers fall back to the Android TTS, so she never goes mute.
 */
object ElevenLabs {
    /** Rachel: ElevenLabs' classic female premade voice; the multilingual model speaks pt-BR with her. */
    const val DEFAULT_VOICE_ID = "21m00Tcm4TlvDq8ikWAM"
    const val DEFAULT_VOICE_NAME = "Rachel (feminina)"

    private val http = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).writeTimeout(15, TimeUnit.SECONDS).build()

    /** Last failure in plain words (HTTP status/detail, playback), shown in the voice diagnostic. Never the key. */
    @Volatile var lastError: String = ""
        private set
    @Volatile private var player: MediaPlayer? = null
    @Volatile private var stopped = false
    @Volatile private var wake: (() -> Unit)? = null

    val enabled: Boolean get() = Graph.prefs.elevenOn && Graph.prefs.elevenKey.isNotBlank()
    val voiceId: String get() = Graph.prefs.elevenVoiceId.ifBlank { DEFAULT_VOICE_ID }
    val voiceName: String get() = Graph.prefs.elevenVoiceName.ifBlank { DEFAULT_VOICE_NAME }

    data class Voice(val id: String, val name: String, val gender: String, val language: String)

    /** The account's voices, female first; empty on any error (no key, no internet, bad key). */
    suspend fun voices(): List<Voice> = withContext(Dispatchers.IO) {
        val key = Graph.prefs.elevenKey.trim()
        if (key.isBlank()) return@withContext emptyList()
        runCatching {
            val req = Request.Builder().url("https://api.elevenlabs.io/v1/voices")
                .header("xi-api-key", key).get().build()
            http.newCall(req).execute().use { r ->
                if (!r.isSuccessful) { lastError = "ElevenLabs HTTP ${r.code} ao listar vozes"; return@use emptyList() }
                val arr = JSONObject(r.body?.string().orEmpty()).optJSONArray("voices") ?: return@use emptyList()
                (0 until arr.length()).mapNotNull { i ->
                    val v = arr.optJSONObject(i) ?: return@mapNotNull null
                    val labels = v.optJSONObject("labels")
                    Voice(
                        id = v.optString("voice_id"), name = v.optString("name"),
                        gender = labels?.optString("gender").orEmpty(),
                        language = labels?.optString("language").orEmpty(),
                    ).takeIf { it.id.isNotBlank() && it.name.isNotBlank() }
                }.sortedWith(compareByDescending<Voice> { it.gender.equals("female", true) }
                    .thenByDescending { it.language.startsWith("pt", true) }.thenBy { it.name })
            }
        }.getOrDefault(emptyList())
    }

    private fun synthesize(text: String): ByteArray? {
        val key = Graph.prefs.elevenKey.trim()
        if (key.isBlank()) return null
        val body = JSONObject()
            .put("text", text)
            .put("model_id", "eleven_turbo_v2_5") // low latency, multilingual: right for conversation
            .put("language_code", "pt")
            .put("voice_settings", JSONObject().put("stability", 0.5).put("similarity_boost", 0.75))
            .toString().toRequestBody("application/json".toMediaType())
        val req = Request.Builder()
            .url("https://api.elevenlabs.io/v1/text-to-speech/$voiceId?output_format=mp3_44100_128")
            .header("xi-api-key", key).post(body).build()
        return runCatching {
            http.newCall(req).execute().use { r ->
                if (r.isSuccessful) { lastError = ""; r.body?.bytes()?.takeIf { it.isNotEmpty() } }
                else {
                    // surface why (bad key, no credits, voice/model not allowed) instead of going mute
                    val detail = runCatching {
                        val o = JSONObject(r.body?.string().orEmpty())
                        o.optJSONObject("detail")?.let { it.optString("message").ifBlank { it.optString("status") } }
                            ?: o.optString("detail")
                    }.getOrDefault("")
                    lastError = "ElevenLabs HTTP ${r.code}" + if (detail.isNotBlank()) ": ${detail.take(120)}" else ""
                    null
                }
            }
        }.onFailure { lastError = "ElevenLabs sem conexão (${it.javaClass.simpleName})" }.getOrNull()
    }

    /**
     * Speak [parts] in order, fetching the next sentence while the current one plays.
     * Returns true if she spoke (even partly), false if nothing could be synthesized —
     * the caller then falls back to the Android TTS for the whole text.
     */
    suspend fun speak(ctx: Context, parts: List<String>): Boolean {
        if (!enabled || parts.isEmpty()) return false
        stopped = false
        var spoke = false
        coroutineScope {
            var next = async(Dispatchers.IO) { synthesize(parts[0]) }
            for (i in parts.indices) {
                val audio = runCatching { next.await() }.getOrNull()
                if (stopped) return@coroutineScope
                if (audio == null) {
                    // first sentence failed (no internet, bad key, no credits): let Android TTS do it all;
                    // a later failure just ends the reply instead of repeating it in another voice
                    return@coroutineScope
                }
                if (i + 1 < parts.size) next = async(Dispatchers.IO) { synthesize(parts[i + 1]) }
                // only count as spoken when audio really played: a player error used to
                // return true, so the Android fallback never ran and she stayed mute
                if (play(ctx, audio)) spoke = true
                else if (!spoke) return@coroutineScope
                if (stopped) return@coroutineScope
            }
        }
        return spoke
    }

    private suspend fun play(ctx: Context, audio: ByteArray): Boolean {
        val f = File(ctx.cacheDir, "eliane-tts-${System.nanoTime()}.mp3")
        val written = withContext(Dispatchers.IO) { runCatching { f.writeBytes(audio) }.isSuccess }
        if (!written) { lastError = "não consegui gravar o áudio da voz"; return false }
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as? android.media.AudioManager
        val focus = android.media.AudioFocusRequest.Builder(android.media.AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(
                android.media.AudioAttributes.Builder()
                    .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                    .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SPEECH).build()
            ).build()
        runCatching { am?.requestAudioFocus(focus) }
        return try {
            suspendCancellableCoroutine { cont ->
                val mp = MediaPlayer()
                player = mp
                var finished = false
                fun done(ok: Boolean) {
                    if (finished) return; finished = true
                    if (player === mp) player = null; wake = null
                    runCatching { mp.release() }; runCatching { f.delete() }
                    if (cont.isActive) cont.resume(ok)
                }
                wake = { done(false) }
                mp.setAudioAttributes(focus.audioAttributes)
                mp.setOnPreparedListener { runCatching { it.start() }.onFailure { lastError = "player de voz não iniciou"; done(false) } }
                mp.setOnCompletionListener { done(true) }
                mp.setOnErrorListener { _, what, extra -> lastError = "player de voz erro $what/$extra"; done(false); true }
                cont.invokeOnCancellation { runCatching { mp.stop() }; done(false) }
                runCatching { mp.setDataSource(f.absolutePath); mp.prepareAsync() }
                    .onFailure { lastError = "player de voz: ${it.javaClass.simpleName}"; done(false) }
            }
        } finally {
            runCatching { am?.abandonAudioFocusRequest(focus) }
        }
    }

    /** Interrupt: tap on the orb, speaker off, closing the screen. */
    fun stop() {
        stopped = true
        // releasing the player alone never fires completion/error: wake the waiter or speak() hangs
        wake?.invoke(); wake = null
        player?.let { p -> runCatching { p.stop() }; runCatching { p.release() } }
        player = null
    }
}
