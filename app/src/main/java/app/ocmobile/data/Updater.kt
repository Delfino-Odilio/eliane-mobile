package app.ocmobile.data

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import app.ocmobile.BuildConfig
import app.ocmobile.Graph
import app.ocmobile.runtime.Downloader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Updates from GitHub releases of the app's own public repo (no account embedded):
 * on launch it checks Delfino-Odilio/eliane-mobile, compares the version with the
 * installed one, and the UI pops up "Nova versão disponível". The APK only downloads
 * inside the app after the user taps "Baixar agora", with progress, into the internal
 * cache; then the Android installer opens via FileProvider and the user confirms
 * there — never a silent install.
 */
object Updater {
    const val REPO = "Delfino-Odilio/eliane-mobile"
    private const val EVERY_MS = 60 * 60 * 1000L

    data class Release(val tag: String, val name: String, val notes: String, val apkUrl: String, val size: Long, val page: String, val assetUpdated: String = "", val digest: String = "") {
        /** Identity of this exact APK build: the workflow may overwrite the asset under the same tag. */
        val key: String get() = "$tag|${assetUpdated.ifBlank { apkUrl }}"
    }

    sealed interface State {
        data object Idle : State
        data object Checking : State
        data object UpToDate : State
        data class Available(val r: Release) : State
        data class Downloading(val r: Release, val progress: Float) : State
        data class Installing(val r: Release) : State
        data class Failed(val message: String, val r: Release? = null) : State
    }

    val state = MutableStateFlow<State>(State.Idle)
    private var job: Job? = null
    private val http = OkHttpClient.Builder().connectTimeout(20, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).build()

    val current: String get() = BuildConfig.VERSION_NAME

    /**
     * Newer than what's installed: a higher version tag, or — because the release
     * workflow overwrites the APK under the same tag — an asset published after this
     * copy of the app was installed/updated on the phone.
     */
    fun isNewer(r: Release): Boolean {
        val cmp = compare(r.tag, current)
        if (cmp > 0) return true
        // the asset-date check below is only for the SAME tag (asset overwritten in place):
        // an older tag whose asset was re-uploaded recently is a downgrade, never an update
        if (cmp < 0) return false
        val assetAt = runCatching { java.time.Instant.parse(r.assetUpdated).toEpochMilli() }.getOrNull() ?: return false
        val installedAt = runCatching {
            Graph.app.packageManager.getPackageInfo(Graph.app.packageName, 0).lastUpdateTime
        }.getOrNull() ?: return false
        return assetAt > installedAt + 5 * 60 * 1000L
    }

    /** "Depois": don't pop this build up again for a day (at most once per version/day, no spam). */
    fun snooze(r: Release) { Graph.prefs.updateSkipped = "${r.key}|${System.currentTimeMillis()}" }

    fun shouldShow(r: Release): Boolean {
        val skipped = Graph.prefs.updateSkipped
        if (!skipped.startsWith(r.key + "|")) return true
        val at = skipped.substringAfterLast('|').toLongOrNull() ?: return true
        return System.currentTimeMillis() - at > 24 * 60 * 60 * 1000L
    }

    /** Auto check on launch and on every return to the app: at most once an hour and only if it's on. */
    fun autoCheck() {
        val p = Graph.prefs
        if (!p.updateAuto || System.currentTimeMillis() - p.updateCheckedAt < EVERY_MS) return
        // never in the middle of a download or install, and an update already found stays found
        if (state.value is State.Downloading || state.value is State.Installing || state.value is State.Available) return
        check()
    }

    fun check() {
        if (job?.isActive == true) return
        state.value = State.Checking
        job = Graph.scope.launch {
            state.value = runCatching { withContext(Dispatchers.IO) { latest() } }.fold(
                onSuccess = { r ->
                    Graph.prefs.updateCheckedAt = System.currentTimeMillis()
                    if (r != null && isNewer(r)) State.Available(r) else State.UpToDate
                },
                onFailure = { State.Failed(friendly(it)) },
            )
        }
    }

    private fun latest(): Release? {
        val req = Request.Builder().url("https://api.github.com/repos/$REPO/releases?per_page=10")
            .header("Accept", "application/vnd.github+json").header("User-Agent", "opencode-mobile").build()
        val body = http.newCall(req).execute().use { r ->
            // 403/429: the API's limit of 60 checks an hour per address, which a whole mobile network shares
            if (r.code == 403 || r.code == 429) return fromFeed()
            if (!r.isSuccessful) error("GitHub answered HTTP ${r.code}")
            r.body.string()
        }
        return Json.parseToJsonElement(body).jsonArray.mapNotNull { e ->
            val o = e.jsonObject
            if (o["draft"]?.jsonPrimitive?.boolean == true) return@mapNotNull null
            // the main APK only: never a "-armv7" one. 32-bit phones update by hand (their build is zipped in releases)
            if (android.os.Build.SUPPORTED_64_BIT_ABIS.isEmpty()) return@mapNotNull null
            // exact asset name only: another .apk in the release must never be offered as the update
            val apk = (o["assets"] as? JsonArray)?.map { it.jsonObject }
                ?.firstOrNull { it.str("name") == "eliane-mobile-${o.str("tag_name")}.apk" } ?: return@mapNotNull null
            Release(
                tag = o.str("tag_name"), name = o.str("name").ifBlank { o.str("tag_name") }, notes = o.str("body"),
                apkUrl = apk.str("browser_download_url"), size = apk["size"]?.jsonPrimitive?.long ?: 0, page = o.str("html_url"), assetUpdated = apk.str("updated_at"), digest = apk.str("digest").removePrefix("sha256:"),
            )
        }.maxWithOrNull { a, b -> compare(a.tag, b.tag) }
    }

    /**
     * The releases feed is a plain page with no such limit. It has no file list, so the APK is the one the
     * release workflow names "eliane-mobile-<tag>.apk", and the notes are shown without formatting.
     */
    private fun fromFeed(): Release? {
        if (android.os.Build.SUPPORTED_64_BIT_ABIS.isEmpty()) return null
        val req = Request.Builder().url("https://github.com/$REPO/releases.atom").header("User-Agent", "opencode-mobile").build()
        val xml = http.newCall(req).execute().use { r ->
            if (!r.isSuccessful) error("GitHub answered HTTP ${r.code}")
            r.body.string()
        }
        return Regex("<entry>(.*?)</entry>", RegexOption.DOT_MATCHES_ALL).findAll(xml).mapNotNull { m ->
            val e = m.groupValues[1]
            val tag = Regex("/releases/tag/([^\"]+)\"").find(e)?.groupValues?.get(1) ?: return@mapNotNull null
            val title = Regex("<title>(.*?)</title>", RegexOption.DOT_MATCHES_ALL).find(e)?.groupValues?.get(1).orEmpty()
            val notes = Regex("<content[^>]*>(.*?)</content>", RegexOption.DOT_MATCHES_ALL).find(e)?.groupValues?.get(1).orEmpty()
            Release(
                tag = tag, name = unescape(title).ifBlank { tag },
                notes = unescape(unescape(notes).replace("<li>", "- ").replace(Regex("<[^>]+>"), "")).replace(Regex("\n{3,}"), "\n\n").trim(),
                apkUrl = "https://github.com/$REPO/releases/download/$tag/eliane-mobile-$tag.apk", size = 0,
                page = "https://github.com/$REPO/releases/tag/$tag",
            )
        }.maxWithOrNull { a, b -> compare(a.tag, b.tag) }
    }

    private fun unescape(s: String) = s.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&#39;", "'").replace("&amp;", "&")

    /** What went wrong in words a person can act on, not "HTTP 403". */
    private fun friendly(e: Throwable): String {
        val m = e.message.orEmpty()
        return when {
            m.contains("403") || m.contains("429") -> "GitHub limits how often a network can check. Try again in an hour."
            m.contains("HTTP 5") -> "GitHub is having trouble right now. Try again later." // i18n-ignore
            e is java.net.UnknownHostException || e is java.net.SocketTimeoutException || e is java.io.IOException -> "No connection to GitHub. Check the internet and try again."
            else -> m.ifBlank { "Could not reach GitHub" }
        }
    }

    private fun JsonObject.str(k: String) = this[k]?.jsonPrimitive?.content.orEmpty()

    /** "v0.0.1-beta-3" vs "0.0.1 beta-2": numbers first, then the stage (alpha < beta < rc < release), its number and a fix after it (beta-5.1). */
    fun compare(a: String, b: String): Int {
        fun key(v: String): List<Int> {
            val m = Regex("""(\d+)\.(\d+)(?:\.(\d+))?(?:[\s._-]*(alpha|beta|rc)[\s._-]*(\d+)?(?:\.(\d+))?)?""", RegexOption.IGNORE_CASE).find(v) ?: return listOf(0, 0, 0, 0, 0, 0)
            val stage = when (m.groupValues[4].lowercase()) { "alpha" -> 0; "beta" -> 1; "rc" -> 2; else -> 3 }
            return listOf(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toIntOrNull() ?: 0, stage, m.groupValues[5].toIntOrNull() ?: 0, m.groupValues[6].toIntOrNull() ?: 0)
        }
        val ka = key(a); val kb = key(b)
        for (i in ka.indices) if (ka[i] != kb[i]) return ka[i].compareTo(kb[i])
        return 0
    }

    /** Whether APKs can be installed: Android asks for "Install unknown apps" permission once. */
    fun canInstall(ctx: Context) = Build.VERSION.SDK_INT < 26 || ctx.packageManager.canRequestPackageInstalls()

    fun openInstallPermission(ctx: Context) = ctx.startActivity(
        Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
    )

    /**
     * "Baixar agora": download the APK inside the app (progress in [state]) into the
     * internal cache, then open the Android installer via FileProvider. The user
     * confirms in the installer; nothing installs silently. If Android hasn't allowed
     * this app to install yet, guide to that permission screen first.
     */
    fun install(ctx: Context, r: Release) {
        if (job?.isActive == true) return
        if (!canInstall(ctx)) {
            openInstallPermission(ctx)
            state.value = State.Failed(
                "Para atualizar pelo próprio app, permita \"Instalar apps desconhecidos\" para a Eliane na tela que abriu, volte aqui e toque em Baixar agora de novo.", r,
            )
            return
        }
        val app = ctx.applicationContext
        state.value = State.Downloading(r, 0f)
        job = Graph.scope.launch {
            try {
                val apk = File(app.cacheDir, "updates/${r.tag}.apk")
                withContext(Dispatchers.IO) {
                    // clear the whole updates cache first, this tag's APK included: Downloader.fetch
                    // returns an existing file without downloading, so a stale same-tag APK (the
                    // workflow overwrites the asset) would be reinstalled instead of the new build
                    File(app.cacheDir, "updates").listFiles()?.forEach { it.delete() }
                    // only our own repo's release asset, over https, with the API's sha256 when present
                    require(r.apkUrl.startsWith("https://github.com/$REPO/releases/download/")) { "Update address refused" }
                    Downloader.fetch(r.apkUrl, apk, r.digest.ifBlank { null }) { done, total ->
                        state.value = State.Downloading(r, if (total > 0) done.toFloat() / total else 0f)
                    }
                    if (r.size > 0 && apk.length() != r.size) { apk.delete(); error("The download was cut short, try again") }
                    verifyApk(app, apk)
                }
                state.value = State.Installing(r)
                openInstaller(app, apk)
            } catch (e: Exception) {
                state.value = State.Failed(e.message ?: "Update failed", r)
            }
        }
    }

    /** Refuse anything that is not this app signed by the same certificate as the installed copy. */
    private fun verifyApk(ctx: Context, apk: File) {
        val pm = ctx.packageManager
        @Suppress("DEPRECATION")
        val flags = android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES
        val archive = pm.getPackageArchiveInfo(apk.path, flags) ?: error("Update file is not a valid APK")
        require(archive.packageName == ctx.packageName) { "Update is for another app" }
        fun certs(info: android.content.pm.PackageInfo): Set<String> =
            (info.signingInfo?.apkContentsSigners ?: emptyArray()).map {
                java.security.MessageDigest.getInstance("SHA-256").digest(it.toByteArray())
                    .joinToString("") { b -> "%02x".format(b) }
            }.toSet()
        val installed = pm.getPackageInfo(ctx.packageName, flags)
        require(certs(archive).isNotEmpty() && certs(archive) == certs(installed)) { "Update signature does not match" }
    }

    /** Open the Android installer for the downloaded APK; the user taps Install there. */
    private fun openInstaller(ctx: Context, apk: File) {
        val uri = androidx.core.content.FileProvider.getUriForFile(ctx, ctx.packageName + ".files", apk)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        ctx.startActivity(intent)
        // back to Available: if the user cancels in the installer, the popup can offer it again
        val r = (state.value as? State.Installing)?.r
        state.value = if (r != null) State.Available(r) else State.Idle
    }

    /** The installer's answer: ask the user to confirm or report an error. */
    class Receiver : BroadcastReceiver() {
        override fun onReceive(ctx: Context, intent: Intent) {
            val r = (state.value as? State.Installing)?.r
            when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
                PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                    @Suppress("DEPRECATION")
                    val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
                    ctx.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
                PackageInstaller.STATUS_SUCCESS -> state.value = State.UpToDate
                PackageInstaller.STATUS_FAILURE_ABORTED -> state.value = if (r != null) State.Available(r) else State.Idle
                else -> state.value = State.Failed(intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "Android refused the update", r)
            }
        }
    }
}
