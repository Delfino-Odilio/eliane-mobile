package app.ocmobile.runtime

import app.ocmobile.BuildConfig
import app.ocmobile.data.Vault
import app.ocmobile.Graph
import android.app.Application
import android.content.Intent
import androidx.core.content.ContextCompat
import app.ocmobile.api.OpenCodeApi
import app.ocmobile.data.Prefs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withTimeoutOrNull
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
    @Volatile private var installing = false

    // Desired-state lifecycle: start/stop only record what the user wants (under
    // lifecycleLock, synchronously) and bump the generation; supervise() converges the
    // actual process to it. A stop/start race therefore cannot resurrect a stopped
    // server or kill a fresh one: work belonging to an old generation is discarded.
    private val lifecycleLock = Any()
    @Volatile var desiredRunning = false
        private set
    @Volatile private var generation = 0L
    /** Guarded by lifecycleLock; claimed atomically by the one live supervise(). */
    private var superviseActive = false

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
        stopAndWait(15_000)
        logLine("Reinstalling OpenCode, chats and projects stay") // i18n-ignore
        install()
        if (state.value is RuntimeState.Stopped) startServer()
    }

    /** Stops the server, deletes the undo history (gigabytes after long tasks), starts it again. Chats stay. */
    suspend fun clearUndoHistory() = withContext(Dispatchers.IO) {
        val was = desiredRunning || serverAlive
        stopAndWait(15_000)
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
        // One supervisor at a time: a second caller (a stale service start, a redispatch
        // racing a fresh start) returns at once instead of fighting over the process.
        val claimed = synchronized(lifecycleLock) {
            if (superviseActive) false else { superviseActive = true; true }
        }
        if (!claimed) return@withContext
        var fatal = false
        var activeGen = -1L
        try {
            Storage.slimApt(paths)
            runCatching { Storage.tidy(paths) }
            Dns.watch(app, paths)
            var failures = 0
            var windowStart = System.currentTimeMillis()
            while (isActive && desiredRunning) {
                val gen = generation
                activeGen = gen
                synchronized(lifecycleLock) { if (generation == gen && desiredRunning) state.value = RuntimeState.Starting }
                runCatching { killStray() }
                if (!desiredRunning || generation != gen) continue
                val cmd = proot.build(
                    listOf(OC_BIN, "serve", "--hostname", "127.0.0.1", "--port", prefs.serverPort),
                    cwd = "/root/work",
                )
                val pb = ProcessBuilder(cmd).redirectErrorStream(true)
                // senha pelo ambiente do processo, nunca pelo argv (visível em /proc)
                pb.environment().clear()
                pb.environment().putAll(proot.processEnv(mapOf(
                    "OPENCODE_SERVER_PASSWORD" to prefs.serverPassword,
                    // the past-chats skill reads old chats through the server's own API
                    "OPENCODE_URL" to "http://127.0.0.1:${prefs.serverPort}",
                    "OPENCODE_DISABLE_AUTOUPDATE" to "true",
                )))
                val p = try { pb.start() } catch (e: Exception) {
                    // proot itself cannot start: retrying in a loop will not fix that, and
                    // desiredRunning must not stay true with nobody supervising. Only the
                    // current generation may declare this fatal; a restart already asked
                    // for (newer generation) gets its own attempt.
                    val mine = synchronized(lifecycleLock) {
                        if (generation == gen) {
                            desiredRunning = false
                            state.value = RuntimeState.Crashed("Could not start proot: ${e.message}") // i18n-ignore
                            true
                        } else false
                    }
                    if (mine) { fatal = true; break }
                    continue
                }
                // A stop/restart landed while proot was starting: this process belongs to
                // a dead generation, so it must not become `process` or hold the port.
                val stale = synchronized(lifecycleLock) {
                    if (generation == gen && desiredRunning) { process = p; false } else true
                }
                if (stale) {
                    p.destroy()
                    if (p.isAlive) { runCatching { p.waitFor(3, TimeUnit.SECONDS) }; if (p.isAlive) p.destroyForcibly() }
                    continue
                }
                val reader = launch { runCatching { p.inputStream.bufferedReader().forEachLine { logLine(it) } } }
                try {
                    var version: String? = null
                    var healthErrorLogged = false
                    val startWaitAt = System.currentTimeMillis()
                    val deadline = startWaitAt + 240_000
                    while (isActive && p.isAlive && desiredRunning && generation == gen && System.currentTimeMillis() < deadline && version == null) {
                        val t0 = System.currentTimeMillis()
                        // no logLine here: this polls every 250 ms while starting and each line churns the log UI
                        version = try { api.healthVersionOrThrow() } catch (e: Exception) {
                            if (!healthErrorLogged && System.currentTimeMillis() - startWaitAt > 60_000) {
                                healthErrorLogged = true
                                logLine("health ainda nao respondeu: ${e.javaClass.simpleName} ${e.message ?: ""} (127.0.0.1:${prefs.serverPort})") // i18n-ignore
                            }
                            null
                        }
                        android.util.Log.d("ocm-health", "version=$version in ${System.currentTimeMillis() - t0}ms") // i18n-ignore
                        if (version == null) delay(250)
                    }
                    val v = version
                    if (v != null) {
                        synchronized(lifecycleLock) { if (generation == gen && desiredRunning) state.value = RuntimeState.Running(v) }
                        prefs.opencodeVersion = v
                        failures = 0
                    }
                    // Watchdog: the process is alive but not answering (hung), so restart it instead of waiting forever.
                    val dog = launch {
                        var bad = 0
                        while (isActive && p.isAlive && desiredRunning && generation == gen) {
                            delay(15_000)
                            if (!p.isAlive || !desiredRunning || generation != gen) break
                            val ok = runCatching { kotlinx.coroutines.withTimeout(30_000) { api.healthVersionOrThrow(patient = true) } }.isSuccess
                            // Health answering OR events still arriving proves life. A busy
                            // status / an open-but-silent stream no longer veto: on a half-open
                            // stream both stay frozen forever and masked a hung server.
                            bad = if (ok || Graph.events.streamFresh()) 0 else bad + 1
                            if (bad >= 4 && p.isAlive && desiredRunning && generation == gen) {
                                logLine("Server stopped answering — restarting (stream silent ${Graph.events.streamSilentMs() / 1000}s, statuses ${Graph.chats.statuses.value.size})") // i18n-ignore
                                kill(p); break
                            }
                        }
                    }
                    runInterruptible { p.waitFor() }
                    dog.cancel()
                } finally {
                    p.destroy()
                    if (p.isAlive) { runCatching { p.waitFor(3, TimeUnit.SECONDS) }; if (p.isAlive) p.destroyForcibly() }
                    synchronized(lifecycleLock) { if (process === p) process = null }
                    reader.cancel()
                }
                if (!desiredRunning || !isActive) break
                if (generation != gen) continue // stop+start (restart) while it ran: not a crash, no backoff
                val code = runCatching { p.exitValue() }.getOrDefault(-1)
                logLine("Server exited (code $code)") // i18n-ignore
                val now = System.currentTimeMillis()
                if (now - windowStart > 120_000) { failures = 0; windowStart = now }
                failures++
                synchronized(lifecycleLock) {
                    if (generation == gen && desiredRunning) state.value = RuntimeState.Crashed("Server stopped (code $code). Restarting…") // i18n-ignore
                }
                // Don't give up: restart with a growing pause (up to 30 s) until the user
                // stops the server. Sliced so a stop/restart is honoured at once.
                var remaining = (1500L * failures).coerceAtMost(30_000)
                while (remaining > 0 && isActive && desiredRunning && generation == gen) {
                    val slice = minOf(250L, remaining)
                    delay(slice)
                    remaining -= slice
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            // Unexpected supervisor failure: never leave desiredRunning true with nobody
            // watching, and never redispatch into the same failure in a tight loop. A
            // newer generation (restart asked meanwhile) still gets its attempt.
            synchronized(lifecycleLock) {
                if (activeGen == -1L || generation == activeGen) {
                    if (desiredRunning) state.value = RuntimeState.Crashed("Server supervisor failed: ${e.message ?: e.javaClass.simpleName}") // i18n-ignore
                    desiredRunning = false
                    fatal = true
                }
            }
            logLine("Server supervisor failed: ${e.javaClass.simpleName} ${e.message ?: ""}") // i18n-ignore
        } finally {
            val redispatch = synchronized(lifecycleLock) {
                superviseActive = false
                if (!desiredRunning && !fatal) {
                    val s = state.value
                    if (s !is RuntimeState.NotInstalled && s !is RuntimeState.Installing && s !is RuntimeState.InstallFailed) {
                        state.value = RuntimeState.Stopped
                    }
                }
                desiredRunning && !fatal
            }
            // Still wanted but this supervisor is gone (service destroyed, scope
            // cancelled): ask the foreground service to host a new one. Outside the
            // lock: starting a service can block and call back into us.
            if (redispatch) {
                runCatching {
                    ContextCompat.startForegroundService(app, Intent(app, ServerService::class.java).setAction(ServerService.ACTION_START))
                }.onFailure { logLine("Could not restart server service: ${it.javaClass.simpleName} ${it.message ?: ""}") } // i18n-ignore
            }
        }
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
        // A stream that delivered a line recently proves life; a merely-open one does not.
        if (userStopped || !desiredRunning || state.value !is RuntimeState.Running || Graph.events.streamFresh()) return
        val p = process ?: return startServer()
        Graph.scope.launch(Dispatchers.IO) {
            // A server deep in a reply can be slow to answer: give it time, and never cut
            // a reply whose events are still arriving (that ended it with "All fibers
            // interrupted"); busy-but-silent no longer vetoes, the watchdog still applies.
            repeat(3) { i ->
                if (runCatching { kotlinx.coroutines.withTimeout(30_000) { api.healthVersionOrThrow(patient = true) } }.isSuccess) return@launch
                if (Graph.chats.statuses.value.isNotEmpty() && Graph.events.streamFresh()) return@launch
                if (i < 2) delay(5_000)
            }
            if (process === p && p.isAlive && desiredRunning && !Graph.events.streamFresh()) {
                logLine("Server did not answer after the app came back, restarting") // i18n-ignore
                kill(p)
            }
        }
    }

    /** The user stopped the server: then we don't start it when they come back to the app. */
    @Volatile var userStopped = false

    /** The server process is still alive (after stopServer it doesn't exit right away). */
    val serverAlive get() = process != null

    /**
     * The hosting service is going away. Only destroy the process when the server is
     * not wanted; if it is wanted, supervise()'s exit redispatches a fresh service
     * (and its killStray cleans up any leftover), so destroying here would just churn.
     */
    fun requestStop() {
        if (!desiredRunning) process?.destroy()
    }

    /** Start the server through a foreground service, otherwise Android kills the process in the background. */
    fun startServer() {
        if (!paths.localSupported) return
        val gen = synchronized(lifecycleLock) {
            val s = state.value
            if (s is RuntimeState.NotInstalled || s is RuntimeState.Installing || s is RuntimeState.InstallFailed) return
            if (desiredRunning && superviseActive && (s is RuntimeState.Running || s is RuntimeState.Starting)) return // already up/starting: no churn
            desiredRunning = true
            generation++
            userStopped = false
            state.value = RuntimeState.Starting
            generation
        }
        // Intent outside the lock: starting a service can call back into us.
        runCatching {
            ContextCompat.startForegroundService(app, Intent(app, ServerService::class.java).setAction(ServerService.ACTION_START))
        }.onFailure { e ->
            synchronized(lifecycleLock) {
                if (generation == gen && !superviseActive) {
                    desiredRunning = false
                    state.value = RuntimeState.Crashed("Could not start server service: ${e.message ?: e.javaClass.simpleName}") // i18n-ignore
                }
            }
            logLine("Could not start server service: ${e.javaClass.simpleName} ${e.message ?: ""}") // i18n-ignore
        }
        // One redispatch if the service never claimed the supervisor (first
        // start swallowed by Android), and one restart if it crashed with
        // nobody supervising. Generation-guarded: a stop/newer start wins.
        Graph.scope.launch {
            delay(4_000)
            val redispatch = synchronized(lifecycleLock) {
                generation == gen && desiredRunning && !superviseActive && state.value is RuntimeState.Starting
            }
            if (redispatch) runCatching {
                ContextCompat.startForegroundService(app, Intent(app, ServerService::class.java).setAction(ServerService.ACTION_START))
            }
            delay(16_000)
            val retry = synchronized(lifecycleLock) {
                generation == gen && !userStopped && !superviseActive && state.value is RuntimeState.Crashed
            }
            if (retry) startServer()
        }
    }

    fun stopServer() {
        val p = synchronized(lifecycleLock) {
            desiredRunning = false
            generation++
            userStopped = true
            if (state.value !is RuntimeState.NotInstalled) state.value = RuntimeState.Stopped
            process
        }
        // Destroy / stopService outside the lock: both can block and call back.
        p?.destroy()
        app.stopService(Intent(app, ServerService::class.java))
        // No delayed killStray here: it raced a fresh start and killed the new server.
        // supervise() runs killStray once, before starting, when process is null.
    }

    /**
     * Safe without waiting: stop flips the desired state and destroys the current
     * process, start flips it back with a newer generation. The live supervisor (or
     * its redispatch) converges to the new generation; the old process, belonging to
     * a dead generation, is discarded instead of being adopted or double-started.
     */
    fun restartServer() {
        stopServer()
        startServer()
    }

    /** Stop and wait until the supervisor has actually exited and released the process. */
    suspend fun stopAndWait(timeoutMs: Long = 15_000) {
        stopServer()
        withTimeoutOrNull(timeoutMs) {
            while (synchronized(lifecycleLock) { superviseActive } || process != null) delay(100)
        }
    }

    /** A long-running process inside Ubuntu (the updater's test server); the caller stops it. */
    fun startGuest(argv: List<String>, cwd: String, extraEnv: Map<String, String>, logTo: File): Process {
        val pb = ProcessBuilder(proot.build(argv, cwd)).redirectErrorStream(true).redirectOutput(logTo)
        pb.environment().clear()
        pb.environment().putAll(proot.processEnv(extraEnv))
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
        val pb = ProcessBuilder(proot.build(argv, cwd)).redirectErrorStream(true)
        pb.environment().clear()
        pb.environment().putAll(proot.processEnv(extraEnv))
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
