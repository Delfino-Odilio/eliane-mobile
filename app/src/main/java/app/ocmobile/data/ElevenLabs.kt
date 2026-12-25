package app.ocmobile.data

import android.content.Context
import android.media.MediaPlayer
import app.ocmobile.Graph
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.ConnectionPool
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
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
        .connectTimeout(10, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).writeTimeout(15, TimeUnit.SECONDS)
        // keep the TLS connection warm between sentences and turns of one conversation
        .connectionPool(ConnectionPool(4, 5, TimeUnit.MINUTES)).build()

    /** First chunk synthesized while the reply was still streaming: (text|voice) to audio.
     *  One entry only; a miss costs nothing, a hit removes synthesis from first-audio time. */
    @Volatile private var prefetched: Pair<String, ByteArray>? = null
    /** Prefetch still synthesizing when the reply finishes: speakResult awaits it
     *  instead of cancelling and paying the synthesis twice. */
    @Volatile private var prefetching: Pair<String, CompletableDeferred<ByteArray?>>? = null

    /** Warm DNS/TLS when the voice screen opens; no key, no synthesis, no credits. */
    suspend fun warm() = withContext(Dispatchers.IO) {
        runCatching {
            http.newCall(Request.Builder().url("https://api.elevenlabs.io/").head().build()).execute().close()
        }
        Unit
    }

    /**
     * Synthesize [text] ahead of time (the stable first chunk of a streaming reply).
     * Failure is silent here: the normal speak path retries and reports as before.
     */
    suspend fun prefetch(text: String) {
        if (!enabled || text.isBlank()) return
        val key = Graph.prefs.elevenKey.trim(); val voice = voiceId
        val cacheKey = "$text|$voice"
        if (prefetched?.first == cacheKey || prefetching?.first == cacheKey) return
        val before = lastError
        val deferred = CompletableDeferred<ByteArray?>()
        prefetching = cacheKey to deferred
        // generation -1: a new reply superseding old speech must not cancel this
        // synthesis (stop() still does); the audio only ever plays via the cache
        val audio = withContext(Dispatchers.IO) { synthesize(text, -1, key, voice, cacheOnly = true) }
        if (audio != null) prefetched = cacheKey to audio else lastError = before
        deferred.complete(audio)
        if (prefetching?.second === deferred) prefetching = null
    }

    /**
     * Cancela um prefetch ainda não consumido (usuário interrompeu a espera): a síntese
     * para de gastar crédito e o áudio em cache não toca depois. Não mexe numa fala em curso.
     */
    fun cancelPrefetch() {
        prefetched = null
        prefetching?.second?.complete(null)
        prefetching = null
        cancelCalls(-1)
    }

    /** Last failure in plain words (HTTP status/detail, playback), shown in the voice diagnostic. Never the key. */
    @Volatile var lastError: String = ""
        private set
    @Volatile private var player: MediaPlayer? = null
    @Volatile private var wake: (() -> Unit)? = null
    /**
     * Which reply may still make sound. Every speak() and every stop() moves this on, so
     * audio synthesized for an interrupted reply can never start playing afterwards —
     * with the old shared `stopped` flag, the next speak() reset it to false and the
     * interrupted reply's late audio played over the new one.
     */
    private val generation = AtomicInteger(0)
    /** In-flight synthesis requests by generation, so stop() can cancel the HTTP call
     *  itself instead of letting it finish (and bill) in the background. */
    private val calls = mutableMapOf<Int, MutableSet<Call>>()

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

    private fun register(gen: Int, call: Call) {
        synchronized(calls) { calls.getOrPut(gen) { mutableSetOf() } += call }
        // -1 is the prefetch generation: valid until stop() cancels it
        if (gen != -1 && gen != generation.get()) call.cancel()
    }

    private fun unregister(gen: Int, call: Call) {
        synchronized(calls) {
            calls[gen]?.let { it -= call; if (it.isEmpty()) calls.remove(gen) }
        }
    }

    private fun cancelCalls(gen: Int) {
        val mine = synchronized(calls) { calls.remove(gen)?.toList().orEmpty() }
        mine.forEach { runCatching { it.cancel() } }
    }

    /** Outcome of one reply: how many parts actually played, and whether a newer
     *  reply/interruption superseded this one (then the caller must NOT fall back). */
    data class Result(val spokeParts: Int, val totalParts: Int, val superseded: Boolean) {
        val spokeAll: Boolean get() = spokeParts >= totalParts
    }

    /** Parts not yet spoken after [spokeParts] played — the Android fallback reads only these. */
    fun remainingParts(parts: List<String>, spokeParts: Int): List<String> =
        parts.drop(spokeParts.coerceIn(0, parts.size))

    private fun synthesize(text: String, gen: Int, key: String, voice: String, cacheOnly: Boolean = false): ByteArray? {
        if (key.isBlank()) return null
        val body = JSONObject()
            .put("text", text)
            .put("model_id", "eleven_turbo_v2_5") // low latency, multilingual: right for conversation
            .put("language_code", "pt")
            .put("voice_settings", JSONObject().put("stability", 0.5).put("similarity_boost", 0.75))
            .toString().toRequestBody("application/json".toMediaType())
        val req = Request.Builder()
            .url("https://api.elevenlabs.io/v1/text-to-speech/${java.net.URLEncoder.encode(voice, "UTF-8")}?output_format=mp3_44100_128")
            .header("xi-api-key", key).post(body).build()
        val call = http.newCall(req)
        // whole-call ceiling: connect+write+read worst case must not hang a reply forever
        runCatching { call.timeout().timeout(45, TimeUnit.SECONDS) }
        register(gen, call)
        return try {
            runCatching {
                call.execute().use { r ->
                    if (r.isSuccessful) { lastError = ""; r.body?.bytes()?.takeIf { it.isNotEmpty() } }
                    else {
                        // surface why (bad key, no credits, voice/model not allowed) instead of going mute
                        val detail = runCatching {
                            val o = JSONObject(r.body?.string().orEmpty())
                            o.optJSONObject("detail")?.let { it.optString("message").ifBlank { it.optString("status") } }
                                ?: o.optString("detail")
                        }.getOrDefault("")
                        if (gen == generation.get())
                            lastError = "ElevenLabs HTTP ${r.code}" + if (detail.isNotBlank()) ": ${detail.take(120)}" else ""
                        null
                    }
                }
            }.onFailure {
                // a cancelled call is an interruption, not a connection problem to report
                if (gen == generation.get() && !call.isCanceled())
                    lastError = "ElevenLabs sem conexão (${it.javaClass.simpleName})"
            }.getOrNull()?.takeIf { cacheOnly || gen == generation.get() }
        } finally {
            unregister(gen, call)
        }
    }

    /**
     * Speak [parts] in order, fetching the next sentence while the current one plays.
     * Returns true if she spoke (even partly), false if nothing could be synthesized —
     * the caller then falls back to the Android TTS for the whole text.
     */
    suspend fun speak(ctx: Context, parts: List<String>): Boolean = speakResult(ctx, parts).spokeParts > 0

    suspend fun speakResult(ctx: Context, parts: List<String>, onFirstAudio: () -> Unit = {}): Result {
        if (!enabled || parts.isEmpty()) return Result(0, parts.size, superseded = false)
        // snapshot key/voice: changing them in Settings mid-reply must not switch
        // the voice (or account) between sentences of the same reply
        val key = Graph.prefs.elevenKey.trim(); val voice = voiceId
        // a new reply supersedes whatever was speaking or still synthesizing
        val gen = generation.incrementAndGet()
        cancelCalls(gen - 1)
        stopPlayer()
        var spokeParts = 0
        // one audio-focus hold for the whole reply, not per sentence (music ducked
        // and un-ducked between phrases before)
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as? android.media.AudioManager
        val focus = android.media.AudioFocusRequest.Builder(android.media.AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(
                android.media.AudioAttributes.Builder()
                    .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                    .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SPEECH).build()
            ).build()
        runCatching { am?.requestAudioFocus(focus) }
        try {
            coroutineScope {
                val cacheKey = "${parts[0]}|$voice"
                val cached = prefetched?.takeIf { it.first == cacheKey }?.second
                prefetched = null
                val inFlight = prefetching?.takeIf { it.first == cacheKey }?.second
                var next = async(Dispatchers.IO) {
                    cached ?: inFlight?.await() ?: synthesize(parts[0], gen, key, voice)
                }
                for (i in parts.indices) {
                    val audio = runCatching { next.await() }.getOrNull()
                    if (gen != generation.get()) return@coroutineScope
                    // synthesis failed at part i: stop here and report how far she got,
                    // so the caller reads only the remainder in the Android voice
                    if (audio == null) return@coroutineScope
                    if (i + 1 < parts.size) next = async(Dispatchers.IO) { synthesize(parts[i + 1], gen, key, voice) }
                    // only count as spoken when audio really played: a player error used to
                    // return true, so the Android fallback never ran and she stayed mute
                    if (i == 0) runCatching { onFirstAudio() }
                    if (play(ctx, audio, gen, parts[i].length)) spokeParts = i + 1
                    else return@coroutineScope
                    if (gen != generation.get()) return@coroutineScope
                }
            }
        } finally {
            runCatching { am?.abandonAudioFocusRequest(focus) }
            // leaving early (failure/interruption): the prefetched next sentence must not
            // keep downloading — and a newer reply's calls are under another generation
            cancelCalls(gen)
        }
        return Result(spokeParts, parts.size, superseded = gen != generation.get())
    }

    private suspend fun play(ctx: Context, audio: ByteArray, gen: Int, chars: Int): Boolean {
        if (gen != generation.get()) return false
        val f = File(ctx.cacheDir, "eliane-tts-${System.nanoTime()}.mp3")
        val written = withContext(Dispatchers.IO) { runCatching { f.writeBytes(audio) }.isSuccess }
        if (!written) { lastError = "não consegui gravar o áudio da voz"; runCatching { f.delete() }; return false }
        if (gen != generation.get()) { runCatching { f.delete() }; return false }
        val attrs = android.media.AudioAttributes.Builder()
            .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
            .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SPEECH).build()
        return try {
            // a player that never completes/errors must not hang the reply: generous
            // per-part ceiling, then the caller falls back for the remainder
            kotlinx.coroutines.withTimeoutOrNull(15_000L + chars * 200L) {
            suspendCancellableCoroutine { cont ->
                val mp = MediaPlayer()
                player = mp
                var finished = false
                lateinit var myWake: () -> Unit
                fun done(ok: Boolean) {
                    if (finished) return; finished = true
                    // only clear the shared slots if they still point at this playback:
                    // a newer reply may already have installed its own player/wake
                    if (player === mp) player = null
                    if (wake === myWake) wake = null
                    runCatching { mp.release() }; runCatching { f.delete() }
                    if (cont.isActive) cont.resume(ok)
                }
                myWake = { done(false) }
                wake = myWake
                mp.setAudioAttributes(attrs)
                mp.setOnPreparedListener {
                    // interrupted while preparing: this audio is old, it must not start now
                    if (gen != generation.get()) done(false)
                    else runCatching { it.start() }.onFailure { lastError = "player de voz não iniciou"; done(false) }
                }
                mp.setOnCompletionListener { done(true) }
                mp.setOnErrorListener { _, what, extra -> lastError = "player de voz erro $what/$extra"; done(false); true }
                cont.invokeOnCancellation { runCatching { mp.stop() }; done(false) }
                runCatching { mp.setDataSource(f.absolutePath); mp.prepareAsync() }
                    .onFailure { lastError = "player de voz: ${it.javaClass.simpleName}"; done(false) }
            }
            } ?: run { lastError = "player de voz travou"; stopPlayer(); false }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            lastError = "player de voz: ${e.javaClass.simpleName}"; false
        }
    }

    /** Interrupt: tap on the orb, speaker off, closing the screen. Cancels the synthesis
     *  requests too, and moves the generation on so nothing already downloaded can play. */
    fun stop() {
        val gen = generation.incrementAndGet()
        cancelCalls(gen - 1)
        // a prefetch registered under an older generation (superseded reply) dies as well
        synchronized(calls) { calls.keys.filter { it < gen }.toList() }.forEach { cancelCalls(it) }
        stopPlayer()
    }

    private fun stopPlayer() {
        // releasing the player alone never fires completion/error: wake the waiter or speak() hangs
        wake?.invoke(); wake = null
        player?.let { p -> runCatching { p.stop() }; runCatching { p.release() } }
        player = null
    }
}
