package app.ocmobile.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import app.ocmobile.BuildConfig
import app.ocmobile.Graph

/**
 * "Report a bug": collects the description, phone details and the tail of the server log, and opens
 * a new GitHub issue with the text filled in. The user sees everything on GitHub before sending.
 * The server password and tokens are cut out of the log.
 */
object BugReport {
    private const val REPO = "Delfino-Odilio/eliane-mobile"
    // GitHub cuts links that are too long; the log is shortened so everything fits
    private const val MAX_URL = 7000

    fun body(what: String, withLog: Boolean): String {
        val rt = Graph.runtime.state.value
        val info = listOf(
            "App: ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
            "Phone: ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
            "Interface: ${Graph.prefs.edition}",
            "Server: ${if (Graph.devices.isRemote) "remote" else stateName(rt)}",
        ).joinToString("\n")
        val sb = StringBuilder()
        sb.append("**What happened**\n\n").append(clean(listOf(what.trim())).first().ifBlank { "(describe what you did and what went wrong)" }).append("\n\n")
        sb.append("**Device**\n\n```\n").append(info).append("\n```\n")
        if (withLog) {
            lastCrash()?.let { sb.append("\n**Last crash**\n\n```\n").append(clean(it).joinToString("\n")).append("\n```\n") }
            val log = clean(Graph.runtime.log.value.takeLast(60))
            if (log.isNotEmpty()) sb.append("\n**Server log (last lines)**\n\n```\n").append(log.joinToString("\n")).append("\n```\n")
        }
        return sb.toString()
    }

    private fun crashFile() = java.io.File(Graph.app.filesDir, "last-crash.txt")

    /**
     * A crash closes the app before anyone can see why. Its first lines are kept in a file, and the next bug
     * report carries them (with the log, after the same cleaning), so "it crashed" comes with a cause.
     */
    fun recordCrashes(app: android.app.Application) {
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            runCatching {
                val trace = android.util.Log.getStackTraceString(e).lines().filter { it.isNotBlank() }.take(24)
                java.io.File(app.filesDir, "last-crash.txt").writeText(
                    "${java.time.LocalDateTime.now().withNano(0)}, ${BuildConfig.VERSION_NAME}, thread ${t.name}\n" + trace.joinToString("\n"),
                )
            }
            prev?.uncaughtException(t, e)
        }
    }

    /** The last crash of the past week, if any. */
    private fun lastCrash(): List<String>? = runCatching {
        val f = crashFile()
        if (!f.exists() || System.currentTimeMillis() - f.lastModified() > 7 * 24 * 3600_000L) null else f.readLines()
    }.getOrNull()

    /**
     * Redação antes de qualquer coisa sair do aparelho: primeiro os segredos conhecidos
     * EXATOS deste aparelho (chaves OpenRouter/ElevenLabs, token da ponte com a Muse,
     * token do PhoneBridge, senha do servidor e senhas dos aparelhos remotos), depois os
     * formatos conhecidos — eliane-<hex> (ponte), oc_sk_/sk-or_/sk- e afins, "Bearer <solto>",
     * hex longo (token do PhoneBridge e parecidos), senha em URL e rótulos password/token/….
     */
    private fun clean(lines: List<String>): List<String> {
        val known = runCatching { Graph.prefs.knownSecrets() }.getOrDefault(emptyList())
            .sortedByDescending { it.length }
        val bearer = Regex("""(?i)\bBearer\s+\S+""")
        val eliane = Regex("""\beliane-[0-9a-fA-F]{8,}""")
        val keyLike = Regex("""\b(oc_sk|sk-or|sk|ghp|gho|ghu|ghs|ghr|github_pat|xox[abp])[-_][A-Za-z0-9_\-]{8,}""")
        val hexLong = Regex("""\b[0-9a-fA-F]{32,}\b""")
        val urlPass = Regex("""(://[^/\s:@]+:)[^@\s/]+@""")
        val secret = Regex("""(?i)(password|passwd|token|secret|api[_-]?key|authorization)(["'\s:=]+)\S+""")
        return lines.map { l ->
            var s = l
            for (k in known) s = s.replace(k, "***")
            s = bearer.replace(s, "Bearer ***")
            s = eliane.replace(s, "***")
            s = keyLike.replace(s, "***")
            s = urlPass.replace(s) { it.groupValues[1] + "***@" }
            s = secret.replace(s) { it.groupValues[1] + it.groupValues[2] + "***" }
            hexLong.replace(s, "***")
        }
    }

    fun open(ctx: Context, title: String, what: String, withLog: Boolean) {
        var b = body(what, withLog)
        fun url() = "https://github.com/$REPO/issues/new?title=" + Uri.encode(title.ifBlank { "Bug: " }) + "&body=" + Uri.encode(b)
        // if it doesn't fit, trim the log from the top first, then drop it entirely
        while (url().length > MAX_URL && b.contains("**Server log")) {
            val lines = b.lines().toMutableList()
            val start = lines.indexOfFirst { it.startsWith("**Server log") } + 3
            if (start >= lines.size - 2) { b = body(what, false); break }
            lines.removeAt(start); b = lines.joinToString("\n")
        }
        ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url())).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    // simpleName is minified in the release build ("wj2"), so name the states here
    private fun stateName(s: app.ocmobile.runtime.RuntimeState) = when (s) {
        is app.ocmobile.runtime.RuntimeState.NotInstalled -> "not installed"
        is app.ocmobile.runtime.RuntimeState.Installing -> "installing"
        is app.ocmobile.runtime.RuntimeState.InstallFailed -> "install failed: ${s.message}"
        is app.ocmobile.runtime.RuntimeState.Stopped -> "stopped"
        is app.ocmobile.runtime.RuntimeState.Starting -> "starting"
        is app.ocmobile.runtime.RuntimeState.Running -> "running ${s.version}"
        is app.ocmobile.runtime.RuntimeState.Crashed -> "crashed: ${s.message}"
    }
}
