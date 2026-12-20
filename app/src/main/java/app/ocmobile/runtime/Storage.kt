package app.ocmobile.runtime

import java.io.File
import java.io.IOException
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes

/** What the local Ubuntu takes on the phone, in bytes, split the way a person thinks about it. */
data class StorageUse(val opencode: Long, val previous: Long, val aptCache: Long, val home: Long, val system: Long, val snapshots: Long = 0, val caches: Long = 0) {
    val total get() = opencode + previous + aptCache + home + system + snapshots + caches
    /** What [Storage.clean] can give back without touching chats or files. */
    val freeable get() = previous + aptCache + caches
}

/**
 * One line of the Storage screen: what it is, how much it takes, and whether it can go without losing anything
 * you'd miss. [paths] are the Ubuntu folders it is made of (to clear them); [host] adds folders of the app itself.
 */
data class SpacePart(val key: String, val title: String, val note: String, val bytes: Long, val clearable: Boolean)

/** The whole picture: the parts, biggest first, and the biggest folders among your projects and files. */
data class SpaceMap(val total: Long, val parts: List<SpacePart>, val folders: List<Pair<String, Long>>) {
    val freeable get() = parts.filter { it.clearable }.sumOf { it.bytes }
}

/**
 * Keeps the install small: apt drops downloaded packages and keeps its lists compressed, the previous
 * OpenCode goes after a few days of the new one working, and Server settings shows where the space went.
 */
object Storage {
    /** apt inside Ubuntu: no .deb kept after installing, package lists stay gzipped (about a fifth of the size). */
    const val APT_SLIM = "APT::Keep-Downloaded-Packages \"false\";\n" +
        "Binary::apt::APT::Keep-Downloaded-Packages \"false\";\n" +
        "Acquire::GzipIndexes \"true\";\n" +
        "Acquire::CompressionTypes::Order:: \"gz\";\n" +
        "DPkg::Post-Invoke { \"rm -f /var/cache/apt/archives/*.deb /var/cache/apt/archives/partial/*.deb /var/cache/apt/*.bin || true\"; };\n"

    /** Download caches inside Ubuntu that tools fill again by themselves (not OpenCode's own, its providers live there). */
    val CACHES = listOf("/root/.cache/pip", "/root/.npm/_cacache", "/root/.bun/install/cache", "/root/.cache/node-gyp", "/root/.cache/go-build")

    /** Where OpenCode keeps its per-project snapshots (git copies of the files, for undo). */
    const val SNAPSHOTS = "/root/.local/share/opencode/snapshot"

    /** Writes [APT_SLIM] when it is missing or older; cheap, so it runs on every server start. */
    fun slimApt(paths: RuntimePaths) {
        runCatching {
            val f = paths.host("/etc/apt/apt.conf.d/99eliane-slim")
            if (f.isFile && f.readText() == APT_SLIM) return
            f.parentFile?.mkdirs(); f.writeText(APT_SLIM)
        }
    }

    fun measure(paths: RuntimePaths): StorageUse {
        val root = paths.rootfs
        val oc = size(paths.opencodeBin) + size(File(paths.opencodeBin.parentFile, "opencode.next"))
        val prev = size(File(paths.opencodeBin.parentFile, "opencode.prev"))
        val apt = size(paths.host("/var/cache/apt")) + size(paths.host("/var/lib/apt/lists"))
        // OpenCode's copies of the projects for undoing its edits: they grow with every task and can take gigabytes
        val snaps = size(paths.host(SNAPSHOTS))
        // download caches of pip, npm, bun and the app's own (opened files, shared pictures): all come back when needed
        val guestCaches = CACHES.sumOf { size(paths.host(it)) }
        val caches = guestCaches + size(app.ocmobile.Graph.app.cacheDir)
        val home = size(paths.host("/root")) - snaps - guestCaches
        val all = size(root) + size(paths.downloads)
        return StorageUse(oc, prev, apt, home, (all - oc - prev - apt - home - snaps - guestCaches).coerceAtLeast(0), snaps, caches)
    }

    /** Deletes OpenCode's undo history (its project snapshots). The server must be stopped: it writes there. */
    fun clearSnapshots(paths: RuntimePaths) { deleteTree(paths.host(SNAPSHOTS)) }

    /**
     * Deletes the previous OpenCode, apt's downloaded packages and lists (the next install fetches them
     * again), and what an interrupted update left behind. Chats, projects and settings stay.
     */
    fun clean(paths: RuntimePaths) {
        File(paths.opencodeBin.parentFile, "opencode.prev").delete()
        File(paths.opencodeBin.parentFile, "opencode.swap").delete()
        paths.host("/var/cache/apt").listFiles()?.forEach { if (it.isFile) it.delete() }
        paths.host("/var/cache/apt/archives").listFiles()?.forEach { if (it.isFile && it.name.endsWith(".deb")) it.delete() }
        paths.host("/var/cache/apt/archives/partial").listFiles()?.forEach { it.delete() }
        paths.host("/var/lib/apt/lists").listFiles()?.forEach { if (it.isFile && it.name != "lock") it.delete() }
        paths.host("/var/lib/apt/lists/partial").listFiles()?.forEach { it.delete() }
        paths.host("/root/.oc-smoke").deleteRecursively()
        paths.downloads.listFiles()?.forEach { it.deleteRecursively() }
        CACHES.forEach { deleteTree(paths.host(it)) }
        app.ocmobile.Graph.app.cacheDir.listFiles()?.forEach { it.deleteRecursively() }
    }

    private const val OC_DATA = "/root/.local/share/opencode"

    /**
     * Everything that grows by itself while the agent builds things: compilers' and package managers' download
     * caches, Gradle and Maven repositories, temp folders. All of it comes back by itself when a build needs it.
     */
    val BUILD_CACHES = CACHES + listOf(
        "/root/.cache", "/root/.gradle/caches", "/root/.gradle/wrapper/dists", "/root/.gradle/daemon", "/root/.m2/repository",
        "/root/.cargo/registry", "/root/.cargo/git", "/root/.npm/_logs", "/root/.pnpm-store", "/root/.local/share/pnpm/store", "/root/.yarn/cache", "/tmp", "/var/tmp",
    )
    /** Inside ~/.cache, OpenCode's own packages (its providers): they stay. */
    private const val OC_CACHE = "/root/.cache/opencode"

    /**
     * Counts the space part by part for the Storage screen. Walks every file once, so on a big install it takes
     * a few seconds; call it off the main thread.
     */
    fun map(paths: RuntimePaths): SpaceMap {
        fun g(p: String) = size(paths.host(p))
        val ocBin = size(paths.opencodeBin) + size(File(paths.opencodeBin.parentFile, "opencode.next")) + size(File(paths.opencodeBin.parentFile, "opencode.prev"))
        val ocCache = g(OC_CACHE)
        // chats: the old storage/ folder and, since OpenCode 1.x, its database files (opencode.db and its -wal) next to it
        val storage = g(OC_DATA) - g(SNAPSHOTS) - g("$OC_DATA/tool-output") - g("$OC_DATA/log") - g("$OC_DATA/bin")
        val diffs = g("$OC_DATA/storage/session_diff")
        val snaps = g(SNAPSHOTS)
        val output = g("$OC_DATA/tool-output") + g("$OC_DATA/log")
        // nested caches (~/.cache/pip inside ~/.cache) are counted once, through their parent
        val roots = BUILD_CACHES.filter { p -> BUILD_CACHES.none { it != p && p.startsWith("$it/") } }
        val build = roots.sumOf { g(it) } - ocCache + size(app.ocmobile.Graph.app.cacheDir) + g("/var/cache/apt") + g("/var/lib/apt/lists") + size(paths.downloads)
        // the shared folder from before, and each chat's own uploads
        val chatDirs = paths.host(app.ocmobile.data.CHAT_DIR).listFiles()?.filter { it.isDirectory }.orEmpty()
        val uploads = g(app.ocmobile.data.Attachments.UPLOADS) + chatDirs.sumOf { size(java.io.File(it, "uploads")) }
        val root = g("/root")
        val inRoot = roots.filter { it.startsWith("/root/") }.sumOf { g(it) } - ocCache
        val own = (root - storage - snaps - output - uploads - ocCache - inRoot - g("/root/.opencode") - g("$OC_DATA/bin")).coerceAtLeast(0)
        val all = size(paths.rootfs) + size(paths.downloads) + size(app.ocmobile.Graph.app.cacheDir)
        val system = (all - ocBin - ocCache - storage - snaps - output - build - uploads - own).coerceAtLeast(0)
        val parts = listOf(
            SpacePart("chats", "Chats", "Messages and the pictures sent in them. Deleting a chat frees its part", storage - diffs, false),
            SpacePart("diffs", "Chat change summaries", "The Changes view of each chat. The files themselves stay", diffs, true),
            SpacePart("undo", "Undo history", "Copies of projects before each edit. After clearing, past edits can't be undone", snaps, true),
            SpacePart("build", "Build and download caches", "Gradle, npm, pip, apt and temp files. They come back when a build needs them", build, true),
            SpacePart("output", "Tool output and logs", "Long command output the agent saved aside", output, true),
            SpacePart("uploads", "Files you attached", "Copies of files sent to chats. Old chats can't reopen them after", uploads, true),
            SpacePart("projects", "Your projects and files", "Everything the agent made in your home folder", own, false),
            SpacePart("opencode", "OpenCode", "The program and its provider packages", ocBin + ocCache, false),
            SpacePart("system", "Ubuntu and installed tools", "The system and what was installed into it", system, false),
        ).filter { it.bytes > 0 }.sortedByDescending { it.bytes }
        // the biggest folders of yours: each child of ~ and of the chats and projects folders
        val skip = setOf(".cache", ".local", ".gradle", ".m2", ".cargo", ".npm", ".bun", ".opencode", ".config", "uploads")
        val folders = buildList {
            paths.host("/root").listFiles()?.filter { it.name !in skip }?.forEach { f ->
                if (f.isDirectory && f.name in setOf("chats", "projects", "Projects", "code")) f.listFiles()?.forEach { add("/root/${f.name}/${it.name}" to size(it)) }
                else add("/root/${f.name}" to size(f))
            }
        }.filter { it.second > 5_000_000 }.sortedByDescending { it.second }.take(10)
        return SpaceMap(parts.sumOf { it.bytes }, parts, folders)
    }

    /** Clears one clearable part of [map]. Undo history needs the server stopped, so the caller handles "undo". */
    fun clear(paths: RuntimePaths, key: String) {
        val hourAgo = System.currentTimeMillis() - 3600_000L
        fun wipe(p: String) {
            paths.host(p).listFiles()?.forEach {
                if (p == "/root/.cache" && it.name == "opencode") return@forEach
                // something running right now (a dev server) may still use its fresh temp files
                if ((p == "/tmp" || p == "/var/tmp") && it.lastModified() > hourAgo) return@forEach
                deleteTree(it)
            }
        }
        when (key) {
            "diffs" -> wipe("$OC_DATA/storage/session_diff")
            "output" -> { wipe("$OC_DATA/tool-output"); paths.host("$OC_DATA/log").listFiles()?.sortedByDescending { it.lastModified() }?.drop(2)?.forEach { it.delete() } }
            "uploads" -> {
                wipe(app.ocmobile.data.Attachments.UPLOADS)
                paths.host(app.ocmobile.data.CHAT_DIR).listFiles()?.filter { it.isDirectory }?.forEach { deleteTree(java.io.File(it, "uploads")) }
            }
            "build" -> { clean(paths); BUILD_CACHES.forEach(::wipe) }
        }
    }

    /**
     * Small cleanup on every server start, so space doesn't pile up unseen: temp files older than three days
     * and saved tool output older than a week. Only top-level entries are looked at, so it costs nothing.
     */
    fun tidy(paths: RuntimePaths) {
        val now = System.currentTimeMillis()
        fun old(dir: String, days: Int) = paths.host(dir).listFiles()?.filter { now - it.lastModified() > days * 86_400_000L && !it.name.startsWith(".X") }?.forEach { deleteTree(it) }
        old("/tmp", 3); old("/var/tmp", 3); old("$OC_DATA/tool-output", 7)
    }

    /**
     * Deletes [f] and everything in it without following links: Kotlin's deleteRecursively walks into a linked
     * folder and empties the folder the link points at, which inside a project can be somewhere else entirely.
     */
    fun deleteTree(f: File) {
        val p = f.toPath()
        if (!Files.exists(p, java.nio.file.LinkOption.NOFOLLOW_LINKS)) return
        if (!Files.isDirectory(p, java.nio.file.LinkOption.NOFOLLOW_LINKS)) { runCatching { Files.delete(p) }; return }
        runCatching {
            Files.walkFileTree(p, object : SimpleFileVisitor<Path>() {
                override fun visitFile(file: Path, a: BasicFileAttributes): FileVisitResult { runCatching { Files.delete(file) }; return FileVisitResult.CONTINUE }
                override fun visitFileFailed(file: Path, e: IOException): FileVisitResult { runCatching { Files.delete(file) }; return FileVisitResult.CONTINUE }
                override fun postVisitDirectory(dir: Path, e: IOException?): FileVisitResult { runCatching { Files.delete(dir) }; return FileVisitResult.CONTINUE }
            })
        }
    }

    /** Bytes under [f] without following links: the rootfs is full of them, and proot's hard links are links too. */
    /** Files looked at so far, across every walk: the Storage screen counts them up while it waits. */
    @Volatile var seen = 0L

    fun size(f: File): Long {
        if (!f.exists()) return 0
        var n = 0L
        runCatching {
            Files.walkFileTree(f.toPath(), object : SimpleFileVisitor<Path>() {
                override fun visitFile(file: Path, a: BasicFileAttributes): FileVisitResult { if (a.isRegularFile) n += a.size(); seen++; return FileVisitResult.CONTINUE }
                override fun visitFileFailed(file: Path, e: IOException) = FileVisitResult.CONTINUE
            })
        }
        return n
    }
}
