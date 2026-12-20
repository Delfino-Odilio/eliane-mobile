package app.ocmobile.runtime

import app.ocmobile.data.Prefs
import java.io.File

/** Builds the proot command line: a guest Ubuntu with fake root and a "proper" /proc. */
class ProotCommand(private val paths: RuntimePaths, private val prefs: Prefs) {

    fun env(): Map<String, String> = buildMap {
        put("LD_LIBRARY_PATH", "${paths.nativeDir}:${paths.libDir.path}")
        put("PROOT_LOADER", paths.prootLoader.path)
        put("PROOT_TMP_DIR", paths.tmp.path)
        if (prefs.noSeccomp) put("PROOT_NO_SECCOMP", "1")
    }

    /**
     * Ambiente completo do processo (host + guest), para ProcessBuilder.environment().
     * Segredos (senha do servidor, token do GitHub, chaves de integração) vão por aqui,
     * nunca no argv: argv aparece em /proc/<pid>/cmdline para quem lê o /proc.
     */
    fun processEnv(extraEnv: Map<String, String> = emptyMap()): Map<String, String> = env() + guestEnv(extraEnv)

    private fun guestEnv(extraEnv: Map<String, String>): Map<String, String> = linkedMapOf(
        "HOME" to "/root",
        "USER" to "root",
        "LOGNAME" to "root",
        "SHELL" to "/bin/bash",
        "PATH" to "/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin",
        "TERM" to "xterm-256color",
        "LANG" to "C.UTF-8",
        "TMPDIR" to "/tmp",
        "SSL_CERT_FILE" to "/etc/ssl/certs/ca-certificates.crt",
        "NODE_EXTRA_CA_CERTS" to "/etc/ssl/certs/ca-certificates.crt",
        "DEBIAN_FRONTEND" to "noninteractive",
        "TZ" to timeZone(),
    ).apply { putAll(extraEnv) }

    /** [guestArgv] runs inside the rootfs; its environment comes from [processEnv], not argv. */
    fun build(guestArgv: List<String>, cwd: String = "/root"): List<String> {
        prepareFakeProc()
        val cmd = mutableListOf(
            paths.proot.path,
            "--kernel-release=6.2.1-PRoot-Distro",
            "--link2symlink",
            "--kill-on-exit",
            "--root-id",
            "--rootfs=${paths.rootfs.path}",
            "--cwd=$cwd",
            "--bind=/dev",
            "--bind=/dev/urandom:/dev/random",
            "--bind=/proc",
            "--bind=/proc/self/fd:/dev/fd",
            "--bind=/proc/self/fd/0:/dev/stdin",
            "--bind=/proc/self/fd/1:/dev/stdout",
            "--bind=/proc/self/fd/2:/dev/stderr",
            "--bind=/sys",
            "--bind=${paths.fake}/loadavg:/proc/loadavg",
            "--bind=${paths.fake}/stat:/proc/stat",
            "--bind=${paths.fake}/uptime:/proc/uptime",
            "--bind=${paths.fake}/version:/proc/version",
            "--bind=${File(paths.rootfs, "tmp")}:/dev/shm",
        )
        // strip the host-only proot vars before the guest starts (guest binaries must not
        // see the host LD_LIBRARY_PATH); names only in argv, values never
        cmd += "/usr/bin/env"
        env().keys.forEach { cmd += listOf("-u", it) }
        cmd += guestArgv
        return cmd
    }

    /**
     * The phone's time zone, so `date` and the agent's clock match the user's: the zone name when the
     * rootfs has tzdata for it, otherwise today's offset as a POSIX string ("<+01>-1", sign flipped).
     */
    private fun timeZone(): String {
        val tz = java.util.TimeZone.getDefault()
        if (File(paths.rootfs, "usr/share/zoneinfo/${tz.id}").isFile) return tz.id
        val min = tz.getOffset(System.currentTimeMillis()) / 60_000
        val abs = Math.abs(min)
        val name = (if (min < 0) "-" else "+") + "%02d".format(abs / 60) + if (abs % 60 != 0) "%02d".format(abs % 60) else ""
        val posix = (if (min > 0) "-" else "") + "${abs / 60}" + if (abs % 60 != 0) ":%02d".format(abs % 60) else ""
        return "<$name>$posix"
    }

    /** Android hides /proc/stat and others from apps; Bun/Node read them, so we provide our own. */
    private fun prepareFakeProc() {
        paths.fake.mkdirs()
        paths.tmp.mkdirs()
        File(paths.rootfs, "tmp").mkdirs()
        val cpus = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
        write("loadavg", "0.12 0.07 0.02 2/165 765\n")
        write("uptime", "124.08 932.80\n")
        write("version", "Linux version 6.2.1-PRoot-Distro (proot@android) (gcc 12.2.1) #1 SMP PREEMPT_DYNAMIC Wed, 01 Mar 2023 00:00:00 +0000\n")
        write("stat", buildString {
            append("cpu  ${1957 * cpus} 0 ${2877 * cpus} ${93280 * cpus} 262 342 254 87 0 0\n")
            for (i in 0 until cpus) append("cpu$i 1957 0 2877 93280 262 342 254 87 0 0\n")
            append("intr 0\nctxt 0\nbtime 1700000000\nprocesses 1\nprocs_running 1\nprocs_blocked 0\n")
        })
    }

    private fun write(name: String, text: String) {
        val f = File(paths.fake, name)
        if (!f.exists() || f.readText() != text) f.writeText(text)
    }
}
