package app.ocmobile.runtime

import app.ocmobile.BuildConfig
import app.ocmobile.data.Vault
import app.ocmobile.Graph
import android.app.Application
import android.content.Intent
import androidx.core.content.ContextCompat
import app.ocmobile.api.OpenCodeApi
import app.ocmobile.data.Prefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Owns the local server: installs the Ubuntu rootfs and OpenCode, runs
 * `opencode serve` inside proot and keeps the process alive.
 */
class RuntimeController(
    private val app: Application,
    val paths: RuntimePaths,
    private val prefs: Prefs,
    private val api: OpenCodeApi,
) {
    companion object {
        const val ROOTFS_URL = "https://cdimage.ubuntu.com/ubuntu-base/releases/24.04/release/ubuntu-base-24.04.5-base-arm64.tar.gz"
        const val ROOTFS_SHA = "a91d5a93010193712d346d761372b7c9db6dfcf093893161c64ca107f05914f2"
        // Pin a tested version: the client is written against its API.
        const val OC_VERSION = "1.19.4"
        const val OC_SHA = "8568230ccd847dc93e95b9f6894379077d3e014a16b48040743573e77c23e85f"
        const val OC_BIN = "/usr/local/bin/opencode"
        fun ocUrl(v: String) = "https://github.com/anomalyco/opencode/releases/download/v$v/opencode-linux-arm64.tar.gz"
    }

    val state = MutableStateFlow<RuntimeState>(
        if (BuildConfig.DEMO || !paths.localSupported || prefs.runtimeReady && paths.opencodeBin.exists()) RuntimeState.Stopped else RuntimeState.NotInstalled
    )
    val log = MutableStateFlow<List<String>>(emptyList())

    private val proot = ProotCommand(paths, prefs)
    @Volatile private var process: Process? = null
    @Volatile private var stopRequested = false
    @Volatile private var installing = false

    fun logLine(s: String) = log.update { (it + s).takeLast(600) }

    // ---------- install ----------

    suspend fun install() = withContext(Dispatchers.IO) {
        if (installing || !paths.localSupported) return@withContext
        installing = true
        try {
            step("Preparing", null)
            paths.libDir.mkdirs()
            File(paths.nativeDir, "libtalloc.so").copyTo(File(paths.libDir, "libtalloc.so.2"), overwrite = true)

            if (!paths.rootfsReady) {
                val tgz = File(paths.downloads, "ubuntu-base.tar.gz")
                step("Downloading Ubuntu", 0f)
                Downloader.fetch(ROOTFS_URL, tgz, ROOTFS_SHA) { d, t -> step("Downloading Ubuntu", frac(d, t), mb(d, t)) }
                step("Unpacking Ubuntu", 0f)
                paths.rootfs.deleteRecursively()
                val r = TarExtractor.extract(tgz, paths.rootfs) { d, t -> step("Unpacking Ubuntu", frac(d, t)) }
                logLine("rootfs: ${r.files} files, skipped ${r.skipped}") // i18n-ignore
                configureRootfs()
                tgz.delete()
            }

            Vault.restore()
            installOpencode(OC_VERSION, OC_URL_OR(OC_VERSION), if (OC_VERSION == "1.19.4") OC_SHA else null)
            smokeTest()

            prefs.runtimeReady = true
            state.value = RuntimeState.Stopped
        } catch (e: Throwable) {
            logLine("Install failed: ${e.message}") // i18n-ignore
            state.value = RuntimeState.InstallFailed(e.message ?: e.javaClass.simpleName)
        } finally {
            installing = false
        }
    }

    /**
     * OpenCode broke (a damaged binary, an update cut off): download it again over the old one. Only the program
     * is replaced; Ubuntu and everything under /root (chats, projects, sign-ins, memory) stay as they are.
     */
    suspend fun reinstallOpencode() = withContext(Dispatchers.IO) {
        if (installing || !paths.localSupported) return@withContext
        stopServer()
        kotlinx.coroutines.withTimeoutOrNull(15_000) { while (serverAlive) kotlinx.coroutines.delay(200) }
        logLine("Reinstalling OpenCode, chats and projects stay") // i18n-ignore
        install()
        if (state.value is RuntimeState.Stopped) startServer()
    }

    /** Stops the server, deletes the undo history (gigabytes after long tasks), starts it again. Chats stay. */
    suspend fun clearUndoHistory() = withContext(Dispatchers.IO) {
        val was = serverAlive
        stopServer()
        kotlinx.coroutines.withTimeoutOrNull(15_000) { while (serverAlive) kotlinx.coroutines.delay(200) }
        Storage.clearSnapshots(paths)
        logLine("Undo history cleared") // i18n-ignore
        if (was) startServer()
    }

    private fun OC_URL_OR(v: String) = ocUrl(v)

    private fun installOpencode(version: String, url: String, sha: String?) {
        val tgz = File(paths.downloads, "opencode-$version.tar.gz")
        step("Downloading OpenCode $version", 0f)
        Downloader.fetch(url, tgz, sha) { d, t -> step("Downloading OpenCode $version", frac(d, t), mb(d, t)) }
        step("Installing OpenCode", 0f)
        val tmp = File(paths.downloads, "oc-extract")
        tmp.deleteRecursively()
        TarExtractor.extract(tgz, tmp) { d, t -> step("Installing OpenCode", frac(d, t)) }
        val bin = tmp.walkTopDown().firstOrNull { it.isFile && it.name == "opencode" } ?: error("No opencode binary in the archive")
        paths.opencodeBin.parentFile?.mkdirs()
        paths.opencodeBin.delete()
        bin.copyTo(paths.opencodeBin, overwrite = true)
        paths.opencodeBin.setExecutable(true, false)
        tmp.deleteRecursively()
        tgz.delete()
        prefs.opencodeVersion = version
    }

    private suspend fun smokeTest() {
        step("Checking startup", null)
        suspend fun once(): Pair<Int, String> {
            val out = StringBuilder()
            val code = runGuest(listOf(OC_BIN, "--version"), timeoutSec = 120) { out.appendLine(it) }
            return code to out.toString()
        }
        var (code, out) = once()
        if (code != 0 || !Regex("\\d+\\.\\d+\\.\\d+").containsMatchIn(out)) {
            logLine("First launch failed (code $code), retrying with PROOT_NO_SECCOMP=1")
            prefs.noSeccomp = true
            val second = once()
            code = second.first; out = second.second
            if (code != 0 || !Regex("\\d+\\.\\d+\\.\\d+").containsMatchIn(out)) {
                prefs.noSeccomp = false
                error("opencode does not start in proot (code $code): ${out.trim().takeLast(400)}") // i18n-ignore
            }
        }
        logLine("opencode: ${out.trim()}")
    }

    private fun configureRootfs() {
        fun w(guest: String, text: String) {
            val f = paths.host(guest)
            f.parentFile?.mkdirs()
            f.delete()
            f.writeText(text)
        }
        Dns.write(paths, Dns.servers(app))
        w("/etc/hosts", "127.0.0.1 localhost\n::1 localhost ip6-localhost\n")
        w("/etc/hostname", "opencode-mobile\n")
        // apt inside proot can't drop privileges to the _apt user.
        w("/etc/apt/apt.conf.d/99proot", "APT::Sandbox::User \"root\";\nAcquire::Retries \"3\";\n")
        Storage.slimApt(paths)
        val pem = app.assets.open("cacert.pem").use { it.readBytes() }
        for (p in listOf("/etc/ssl/certs/ca-certificates.crt", "/etc/ssl/cert.pem")) {
            val f = paths.host(p); f.parentFile?.mkdirs(); f.delete(); f.writeBytes(pem)
        }
        paths.host("/root/work").mkdirs()
        paths.host("/root/.config/opencode").mkdirs()
        paths.host("/tmp").mkdirs()
        File(paths.rootfs, ".oc-configured").writeText("1")
    }

    private fun step(name: String, p: Float?, detail: String = "") {
        state.value = RuntimeState.Installing(name, p, detail)
    }
    private fun frac(d: Long, t: Long) = if (t > 0) (d.toFloat() / t).coerceIn(0f, 1f) else null
    private fun mb(d: Long, t: Long) = if (t > 0) "%.0f / %.0f MB".format(d / 1e6, t / 1e6) else "%.0f MB".format(d / 1e6)

    // ---------- run ----------

    suspend fun supervise() = withContext(Dispatchers.IO) {
        stopRequested = false
        Storage.slimApt(paths)
        runCatching { Storage.tidy(paths) }
        Dns.watch(app, paths)
        var failures = 0
        var windowStart = System.currentTimeMillis()
        while (isActive && !stopRequested) {
            state.value = RuntimeState.Starting
            runCatching { killStray() }
            val cmd = proot.build(
                listOf(OC_BIN, "serve", "--hostname", "127.0.0.1", "--port", prefs.serverPort),
                cwd = "/root/work",
                extraEnv = mapOf(
                    "OPENCODE_SERVER_PASSWORD" to prefs.serverPassword,
                    // the past-chats skill reads old chats through the server's own API
                    "OPENCODE_URL" to "http://127.0.0.1:${prefs.serverPort}",
                    "OPENCODE_DISABLE_AUTOUPDATE" to "true",
                ),
            )
            val pb = ProcessBuilder(cmd).redirectErrorStream(true)
            pb.environment().putAll(proot.env())
            val p = try { pb.start() } catch (e: Exception) {
                state.value = RuntimeState.Crashed("Could not start proot: ${e.message}")
                return@withContext
            }
            process = p
            val reader = launch { runCatching { p.inputStream.bufferedReader().forEachLine { logLine(it) } } }
            try {
                var version: String? = null
                var healthErrorLogged = false
                val deadline = System.currentTimeMillis() + 120_000
                while (isActive && p.isAlive && System.currentTimeMillis() < deadline && version == null) {
                    val t0 = System.currentTimeMillis()
                    // no logLine here: this polls every 250 ms while starting and each line churns the log UI
                    version = try { api.healthVersionOrThrow() } catch (e: Exception) {
                        if (!healthErrorLogged && System.currentTimeMillis() > deadline - 90_000) {
                            healthErrorLogged = true
                            logLine("health ainda nao respondeu: ${e.javaClass.simpleName} ${e.message ?: ""} (127.0.0.1:${prefs.serverPort})") // i18n-ignore
                        }
                        null
                    }
                    android.util.Log.d("ocm-health", "version=$version in ${System.currentTimeMillis() - t0}ms")
                    if (version == null) delay(250)
                }
                if (version != null) {
                    state.value = RuntimeState.Running(version)
                    prefs.opencodeVersion = version
                    failures = 0
                }
                // Watchdog: the process is alive but not answering (hung), so restart it instead of waiting forever.
                val dog = launch {
                    var bad = 0
                    while (isActive && p.isAlive) {
                        delay(15_000)
                        val ok = runCatching { kotlinx.coroutines.withTimeout(12_000) { api.healthVersionOrThrow(patient = true) } }.isSuccess
                        // a server deep in a reply answers health slowly on a modest phone: never kill it
                        // mid-reply (that read as "the server stops by itself"); only a silent, idle one is hung
                        // an open event stream proves the server is alive even if health is slow under load
                        bad = if (ok || Graph.chats.statuses.value.isNotEmpty() || Graph.events.connected.value) 0 else bad + 1
                        if (bad >= 4) { logLine("Server stopped answering — restarting"); kill(p); break } // i18n-ignore
                    }
                }
                runInterruptible { p.waitFor() }
                dog.cancel()
            } finally {
                p.destroy()
                if (p.isAlive) { runCatching { p.waitFor(3, TimeUnit.SECONDS) }; if (p.isAlive) p.destroyForcibly() }
                process = null
                reader.cancel()
            }
            if (stopRequested) break
            val code = runCatching { p.exitValue() }.getOrDefault(-1)
            logLine("Server exited (code $code)") // i18n-ignore
            val now = System.currentTimeMillis()
            if (now - windowStart > 120_000) { failures = 0; windowStart = now }
            failures++
            state.value = RuntimeState.Crashed("Server stopped (code $code). Restarting…")
            // don't give up: restart with a growing pause (up to 30 s) until the user stops the server
            delay((1500L * failures).coerceAtMost(30_000))
        }
        state.value = RuntimeState.Stopped
    }

    /**
     * An `opencode serve` left from an earlier run: proot went away but the server inside it lived on, so the
     * chats still answered while the app said the server was stopped (and a new one could not take the port).
     * It runs under our own user, so it is found in /proc by its arguments and killed.
     */
    private fun killStray() {
        // Only when OUR server process is not running: called while it runs (the old delayed
        // call in stopServer raced a fresh start), this killed the new server itself and
        // supervise restarted it — the "Stopping a server left from before" loop in the log.
        if (process != null) return
        val me = android.os.Process.myPid()
        val port = prefs.serverPort
        val pids = mutableListOf<Int>()
        File("/proc").listFiles()?.forEach { d ->
            val pid = d.name.toIntOrNull() ?: return@forEach
            if (pid == me) return@forEach
            val args = runCatching { File(d, "cmdline").readText().split('\u0000') }.getOrNull() ?: return@forEach
            if ("serve" in args && "--hostname" in args && args.windowed(2).any { it[0] == "--port" && it[1] == port }) pids += pid
        }
        if (pids.isEmpty()) return
        // proot and its opencode child both match: one line, one kill pass, not one per pid
        logLine("Stopping a server left from before (pids ${pids.joinToString(",")})") // i18n-ignore
        pids.forEach { android.os.Process.sendSignal(it, 9) }
    }

    /** A hung proot may ignore the polite signal, and waiting for it would keep the server down for good. */
    private fun kill(p: Process) {
        p.destroy()
        if (!runCatching { p.waitFor(4, TimeUnit.SECONDS) }.getOrDefault(false)) p.destroyForcibly()
    }

    /**
     * Back in the app after hours away: the phone may have slept the server into a state where it is alive but
     * deaf. Ask it right away and restart it if it doesn't answer, instead of leaving the screen dead until
     * the watchdog's next minute.
     */
    fun checkNow() {
        if (userStopped || state.value !is RuntimeState.Running || Graph.events.connected.value) return
        val p = process ?: return startServer()
        Graph.scope.launch(Dispatchers.IO) {
            // a server deep in a reply can be slow to answer: give it time, and never cut a reply that is
            // still running (that ended it with "All fibers interrupted"); the minute watchdog still catches a real hang
            repeat(3) { i ->
                if (runCatching { kotlinx.coroutines.withTimeout(12_000) { api.healthVersionOrThrow(patient = true) } }.isSuccess) return@launch
                if (Graph.chats.statuses.value.isNotEmpty()) return@launch
                if (i < 2) delay(2_000)
            }
            if (process === p && p.isAlive && !Graph.events.connected.value) { logLine("Server did not answer after the app came back, restarting"); kill(p) } // i18n-ignore
        }
    }

    /** The user stopped the server: then we don't start it when they come back to the app. */
    @Volatile var userStopped = false

    /** The server process is still alive (after stopServer it doesn't exit right away). */
    val serverAlive get() = process != null

    fun requestStop() {
        stopRequested = true
        process?.destroy()
    }

    /** Start the server through a foreground service, otherwise Android kills the process in the background. */
    fun startServer() {
        val s = state.value
        if (!paths.localSupported) return
        if (s is RuntimeState.Running || s is RuntimeState.Starting) return // already up/starting: no churn
        if (s is RuntimeState.NotInstalled || s is RuntimeState.Installing || s is RuntimeState.InstallFailed) return
        userStopped = false
        ContextCompat.startForegroundService(app, Intent(app, ServerService::class.java).setAction(ServerService.ACTION_START))
    }

    fun stopServer() {
        userStopped = true
        requestStop()
        app.stopService(Intent(app, ServerService::class.java))
        if (state.value !is RuntimeState.NotInstalled) state.value = RuntimeState.Stopped
        // no delayed killStray here: it raced a fresh start and killed the new server.
        // supervise() runs killStray once, before starting, when process is null.
    }

    /** A long-running process inside Ubuntu (the updater's test server); the caller stops it. */
    fun startGuest(argv: List<String>, cwd: String, extraEnv: Map<String, String>, logTo: File): Process {
        val pb = ProcessBuilder(proot.build(argv, cwd, extraEnv)).redirectErrorStream(true).redirectOutput(logTo)
        pb.environment().putAll(proot.env())
        return pb.start()
    }

    /** Run a command inside Ubuntu (installing git and so on). */
    suspend fun runGuest(
        argv: List<String>,
        cwd: String = "/root",
        timeoutSec: Long = 900,
        extraEnv: Map<String, String> = emptyMap(),
        /** false for the Terminal screen: what you type there is yours, not the server's log. */
        log: Boolean = true,
        onLine: (String) -> Unit = {},
    ): Int = withContext(Dispatchers.IO) {
        val pb = ProcessBuilder(proot.build(argv, cwd, extraEnv)).redirectErrorStream(true)
        pb.environment().putAll(proot.env())
        val p = pb.start()
        val rd = launch { runCatching { p.inputStream.bufferedReader().forEachLine { onLine(it); if (log) logLine(it) } } }
        val done = try { runInterruptible { p.waitFor(timeoutSec, TimeUnit.SECONDS) } } finally { if (p.isAlive) p.destroyForcibly() }
        if (!done) { rd.cancel(); return@withContext -1 }
        rd.join()
        p.exitValue()
    }

    /**
     * git, ripgrep and the like: without them the agent in Ubuntu is nearly useless. Compilers (gcc, g++, make,
     * about 250 MB) only when asked. Old uncompressed package lists go first, so the new ones are gzipped.
     */
    suspend fun installDevTools(compilers: Boolean = false, onLine: (String) -> Unit): Int {
        Storage.slimApt(paths)
        val pkgs = if (compilers) "build-essential" else "git ripgrep curl ca-certificates openssh-client unzip less nano python3" // i18n-ignore
        val script = "rm -rf /var/lib/apt/lists/* && apt-get update && apt-get install -y --no-install-recommends $pkgs; rc=\$?; apt-get clean; exit \$rc"
        return runGuest(listOf("/bin/bash", "-lc", script), onLine = onLine).also {
            Toolbox.forget()
            if (it == 0) { if (compilers) prefs.compilersUpdated = System.currentTimeMillis() else prefs.devToolsUpdated = System.currentTimeMillis() }
        }
    }

    fun resetRuntime() {
        Vault.save()
        stopServer()
        paths.rootfs.deleteRecursively()
        paths.downloads.deleteRecursively()
        prefs.runtimeReady = false
        state.value = RuntimeState.NotInstalled
    }
}
