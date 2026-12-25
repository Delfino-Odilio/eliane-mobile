package app.ocmobile.data

import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.nio.file.Files
import java.util.zip.GZIPInputStream

/**
 * Safe restore for a backup archive that may have come from another person.
 *
 * The archive is validated in a first pass and extracted in a second pass to a
 * fresh staging folder. Only regular files and directories below `root/` are
 * accepted. Links, devices, FIFOs, absolute/traversal paths, credential files,
 * shell startup files, git hooks/config and known auto-loaded executable
 * locations are skipped. Executable and special permission bits are never
 * restored. Nothing is extracted through a symbolic link.
 */
object BackupArchive {
    data class Result(val files: Int, val directories: Int, val skipped: Int, val bytes: Long)

    private data class Entry(
        val path: String,
        val size: Long,
        val type: Char,
        val mode: Int,
        val link: String,
    )

    private const val MAX_ENTRIES = 120_000
    private const val MAX_PATH = 1_024
    private const val MAX_NAME_RECORD = 64 * 1024L
    private const val MAX_FILE = 2L * 1024 * 1024 * 1024
    private const val MAX_TOTAL = 6L * 1024 * 1024 * 1024

    private val SHELL_STARTUP = setOf(
        "root/.bashrc", "root/.bash_profile", "root/.bash_login", "root/.profile",
        "root/.zshrc", "root/.zshenv", "root/.zprofile", "root/.zlogin",
        "root/.gitconfig", "root/.config/git/config",
    )

    fun extract(archive: File, staging: File, excludePatterns: List<String>): Result {
        require(archive.isFile) { "Backup file not found" }
        require(!Files.isSymbolicLink(staging.toPath())) { "Unsafe restore staging folder" }
        if (staging.exists()) deleteTreeNoFollow(staging)
        check(staging.mkdirs()) { "Could not create restore staging folder" }

        // First pass: structure, paths, types, duplicates and size caps. No writes.
        val manifest = scan(archive, excludePatterns)
        require(manifest.files > 0) { "Backup has no safe files to restore" }

        // Second pass: write only the entries the first pass accepted.
        var files = 0
        var dirs = 0
        var skipped = 0
        var bytes = 0L
        forEachEntry(archive) { entry, input ->
            when {
                isSkipped(entry, excludePatterns) -> skipped++
                entry.type == '5' -> {
                    val target = safeTarget(staging, entry.path)
                    if (target == null || !ensureDirectory(target)) skipped++ else dirs++
                }
                entry.type == '0' || entry.type == '\u0000' || entry.type == '7' -> {
                    val target = safeTarget(staging, entry.path)
                    if (target == null || !writeRegular(input, target, entry.size)) {
                        // writeRegular consumes the entry even when it refuses the target.
                        skipped++
                    } else {
                        files++
                        bytes += entry.size
                    }
                }
                else -> skipped++
            }
        }
        require(files == manifest.files) { "Backup changed while it was being restored" }
        return Result(files, dirs, skipped, bytes)
    }

    /** Merge a validated staging tree into rootfs without following links. */
    fun merge(staging: File, rootfs: File): Int {
        require(staging.isDirectory && !Files.isSymbolicLink(staging.toPath())) { "Unsafe restore staging folder" }
        rootfs.mkdirs()
        require(!Files.isSymbolicLink(rootfs.toPath())) { "Unsafe rootfs folder" }
        var copied = 0
        Files.walk(staging.toPath()).use { stream ->
            stream.sorted().forEach { sourcePath ->
                if (sourcePath == staging.toPath()) return@forEach
                val rel = staging.toPath().relativize(sourcePath).toString().replace(File.separatorChar, '/')
                val target = safeTarget(rootfs, rel) ?: return@forEach
                when {
                    Files.isSymbolicLink(sourcePath) -> Unit // never created by extract; belt and braces
                    Files.isDirectory(sourcePath) -> ensureDirectory(target)
                    Files.isRegularFile(sourcePath) -> {
                        val parent = target.parentFile ?: return@forEach
                        if (!ensureDirectory(parent)) return@forEach
                        if (Files.isSymbolicLink(target.toPath())) Files.delete(target.toPath())
                        if (target.isDirectory) return@forEach
                        sourcePath.toFile().inputStream().buffered().use { input ->
                            target.outputStream().buffered().use { output -> input.copyTo(output) }
                        }
                        makePrivate(target, directory = false)
                        copied++
                    }
                }
            }
        }
        return copied
    }

    fun deleteTreeNoFollow(file: File) {
        if (!file.exists() && !Files.isSymbolicLink(file.toPath())) return
        if (Files.isSymbolicLink(file.toPath()) || !file.isDirectory) {
            Files.deleteIfExists(file.toPath())
            return
        }
        Files.walk(file.toPath()).use { stream ->
            stream.sorted(Comparator.reverseOrder()).forEach { Files.deleteIfExists(it) }
        }
    }

    private fun scan(archive: File, excludePatterns: List<String>): Result {
        val seen = HashSet<String>()
        var files = 0
        var dirs = 0
        var skipped = 0
        var bytes = 0L
        var entries = 0
        forEachEntry(archive) { entry, _ ->
            entries++
            require(entries <= MAX_ENTRIES) { "Backup has too many files" }
            val normalized = normalize(entry.path)
            if (normalized != null) {
                require(seen.add(normalized)) { "Backup contains a duplicate path: $normalized" }
            }
            when {
                isSkipped(entry, excludePatterns) -> skipped++
                entry.type == '5' -> dirs++
                entry.type == '0' || entry.type == '\u0000' || entry.type == '7' -> {
                    require(entry.size in 0..MAX_FILE) { "Backup contains a file that is too large" }
                    bytes += entry.size
                    require(bytes <= MAX_TOTAL) { "Backup is too large when unpacked" }
                    files++
                }
                else -> skipped++
            }
        }
        return Result(files, dirs, skipped, bytes)
    }

    private fun isSkipped(entry: Entry, excludePatterns: List<String>): Boolean {
        val path = normalize(entry.path) ?: return true
        if (path != "root" && !path.startsWith("root/")) return true
        if (entry.type !in setOf('5', '0', '\u0000', '7')) return true // links/devices/fifo/etc.
        if (entry.link.isNotEmpty()) return true
        if (path in SHELL_STARTUP) return true
        if (isAutoExecutableLocation(path)) return true
        if (excludePatterns.any { matchesPattern(it, path) }) return true
        return false
    }

    private fun isAutoExecutableLocation(path: String): Boolean {
        val p = "/$path/"
        // A restored backup must not plant code OpenCode or language runtimes load
        // automatically. Removing the executable bit is not enough for JS/TS/Python
        // plugins, tools, agents, commands, skills, integrations or .pth hooks.
        return p.contains("/.git/hooks/") && !path.endsWith(".sample") ||
            p.contains("/.opencode/") ||
            p.contains("/node_modules/") ||
            path.endsWith(".pth") ||
            path == "root/work/opencode.json" || path == "root/work/opencode.jsonc" ||
            listOf(
                "root/.local/bin/", "root/bin/", "root/.bun/bin/", "root/.cargo/bin/",
                "root/.npm-global/bin/", "root/.local/share/opencode/bin/",
                "root/.config/systemd/user/", "root/.local/share/systemd/user/",
                "root/.config/opencode/plugin/", "root/.config/opencode/plugins/",
                "root/.config/opencode/tool/", "root/.config/opencode/tools/",
                "root/.config/opencode/agent/", "root/.config/opencode/agents/",
                "root/.config/opencode/command/", "root/.config/opencode/commands/",
                "root/.config/opencode/skill/", "root/.config/opencode/skills/",
                "root/.config/opencode/integrations/"
            ).any { path.startsWith(it) }
    }

    internal fun normalize(raw: String): String? {
        if (raw.isEmpty() || raw.length > MAX_PATH || raw.contains('\u0000') || raw.contains('\\')) return null
        if (raw.startsWith("/") || Regex("^[A-Za-z]:").containsMatchIn(raw)) return null
        val parts = raw.split('/').filter { it.isNotEmpty() && it != "." }
        if (parts.isEmpty() || parts.any { it == ".." }) return null
        return parts.joinToString("/")
    }

    internal fun matchesPattern(pattern: String, path: String): Boolean {
        val p = pattern.trim('/').split('/')
        val s = path.split('/')
        fun segment(patternPart: String, value: String): Boolean {
            val regex = Regex("^" + patternPart.split('*').joinToString(".*") { Regex.escape(it) } + "$")
            return regex.matches(value)
        }
        fun match(pi: Int, si: Int): Boolean {
            if (pi == p.size) return si == s.size
            // A whole-segment * in these backup patterns means "any depth here",
            // matching the old tar excludes such as */.env and */logs.
            if (p[pi] == "*") {
                for (next in si..s.size) if (match(pi + 1, next)) return true
                return false
            }
            return si < s.size && segment(p[pi], s[si]) && match(pi + 1, si + 1)
        }
        return match(0, 0)
    }

    private fun safeTarget(base: File, rel: String): File? {
        val normalized = normalize(rel) ?: return null
        val baseCanon = base.canonicalFile
        val target = File(baseCanon, normalized)
        val targetCanon = target.canonicalFile
        if (targetCanon.path != baseCanon.path && !targetCanon.path.startsWith(baseCanon.path + File.separator)) return null
        // Canonical checks alone are not enough if an existing ancestor is a link:
        // refuse to write through any linked ancestor inside the destination.
        var cursor = baseCanon
        for (part in normalized.split('/').dropLast(1)) {
            cursor = File(cursor, part)
            if (Files.isSymbolicLink(cursor.toPath())) return null
        }
        return target
    }

    private fun ensureDirectory(dir: File): Boolean {
        if (Files.isSymbolicLink(dir.toPath())) return false
        if (dir.isFile) return false
        if (!dir.exists() && !dir.mkdirs()) return false
        if (!dir.isDirectory || Files.isSymbolicLink(dir.toPath())) return false
        makePrivate(dir, directory = true)
        return true
    }

    private fun writeRegular(input: InputStream, target: File, size: Long): Boolean {
        val parent = target.parentFile
        val canWrite = parent != null && ensureDirectory(parent) &&
            !target.isDirectory
        if (!canWrite) {
            skipFully(input, size)
            return false
        }
        if (Files.isSymbolicLink(target.toPath())) Files.delete(target.toPath())
        target.outputStream().buffered(64 * 1024).use { output ->
            var left = size
            val buf = ByteArray(64 * 1024)
            while (left > 0) {
                val n = input.read(buf, 0, minOf(buf.size.toLong(), left).toInt())
                require(n >= 0) { "Backup archive is truncated" }
                output.write(buf, 0, n)
                left -= n
            }
        }
        makePrivate(target, directory = false)
        return true
    }

    private fun makePrivate(file: File, directory: Boolean) {
        // Never restore executable, setuid, setgid or sticky bits.
        file.setExecutable(false, false)
        file.setReadable(true, true)
        file.setWritable(true, true)
        if (directory) file.setExecutable(true, true)
    }

    private fun forEachEntry(archive: File, block: (Entry, InputStream) -> Unit) {
        GZIPInputStream(FileInputStream(archive).buffered(64 * 1024), 64 * 1024).use { gz ->
            val header = ByteArray(512)
            var longName: String? = null
            var paxPath: String? = null
            var paxLink: String? = null
            while (true) {
                if (!readFully(gz, header)) break
                if (header.all { it == 0.toByte() }) break
                verifyChecksum(header)
                var name = cstr(header, 0, 100)
                val mode = octal(header, 100, 8).toInt()
                val size = octal(header, 124, 12)
                require(size >= 0) { "Backup archive has an invalid entry size" }
                val type = header[156].toInt().toChar()
                var link = cstr(header, 157, 100)
                if (cstr(header, 257, 5) == "ustar") {
                    val prefix = cstr(header, 345, 155)
                    if (prefix.isNotEmpty()) name = "$prefix/$name"
                }
                when (type) {
                    'L' -> {
                        longName = readNameRecord(gz, size)
                        continue
                    }
                    'K' -> {
                        // A long link target: mark the next entry as a link so it is skipped.
                        paxLink = readNameRecord(gz, size)
                        continue
                    }
                    'x' -> {
                        for ((k, v) in parsePax(readNameRecord(gz, size))) {
                            if (k == "path") paxPath = v
                            if (k == "linkpath") paxLink = v
                        }
                        continue
                    }
                    'g' -> {
                        skipFully(gz, size + pad(size))
                        continue
                    }
                }
                (paxPath ?: longName)?.let { name = it }
                paxLink?.let { link = it }
                longName = null
                paxPath = null
                paxLink = null

                val entry = Entry(name, size, type, mode, link)
                val limited = LimitedInputStream(gz, size)
                block(entry, limited)
                // The callback may read a regular file; everything else is skipped here.
                skipFully(limited, limited.remaining)
                skipFully(gz, pad(size))
            }
        }
    }

    private class LimitedInputStream(private val input: InputStream, var remaining: Long) : InputStream() {
        override fun read(): Int {
            if (remaining <= 0) return -1
            val value = input.read()
            if (value >= 0) remaining--
            return value
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (remaining <= 0) return -1
            val n = input.read(buffer, offset, minOf(length.toLong(), remaining).toInt())
            if (n > 0) remaining -= n
            return n
        }
    }

    private fun verifyChecksum(header: ByteArray) {
        val stored = octal(header, 148, 8)
        var unsigned = 0L
        var signed = 0L
        for (i in header.indices) {
            val value = if (i in 148 until 156) ' '.code else header[i].toInt() and 0xFF
            unsigned += value
            signed += if (i in 148 until 156) ' '.code else header[i].toInt()
        }
        require(stored == unsigned || stored == signed) { "Backup archive header is damaged" }
    }

    private fun readNameRecord(input: InputStream, size: Long): String {
        require(size in 0..MAX_NAME_RECORD) { "Backup archive has an invalid long name" }
        val bytes = ByteArray(size.toInt())
        require(readFully(input, bytes)) { "Backup archive is truncated" }
        skipFully(input, pad(size))
        return String(bytes, Charsets.UTF_8).trimEnd('\u0000', '\n')
    }

    private fun parsePax(text: String): List<Pair<String, String>> {
        val out = ArrayList<Pair<String, String>>()
        var index = 0
        while (index < text.length) {
            val space = text.indexOf(' ', index)
            if (space < 0) break
            val length = text.substring(index, space).toIntOrNull() ?: break
            if (length <= 0 || index + length > text.length) break
            val record = text.substring(space + 1, index + length).trimEnd('\n')
            val eq = record.indexOf('=')
            if (eq > 0) out += record.substring(0, eq) to record.substring(eq + 1)
            index += length
        }
        return out
    }

    private fun pad(size: Long): Long = (512 - size % 512) % 512

    private fun skipFully(input: InputStream, count: Long) {
        var left = count
        val buffer = ByteArray(16 * 1024)
        while (left > 0) {
            val n = input.read(buffer, 0, minOf(buffer.size.toLong(), left).toInt())
            require(n >= 0) { "Backup archive is truncated" }
            left -= n
        }
    }

    private fun readFully(input: InputStream, buffer: ByteArray): Boolean {
        var offset = 0
        while (offset < buffer.size) {
            val n = input.read(buffer, offset, buffer.size - offset)
            if (n < 0) {
                require(offset == 0) { "Backup archive is truncated" }
                return false
            }
            offset += n
        }
        return true
    }

    private fun cstr(bytes: ByteArray, offset: Int, length: Int): String {
        var end = offset
        while (end < offset + length && bytes[end] != 0.toByte()) end++
        return String(bytes, offset, end - offset, Charsets.UTF_8)
    }

    private fun octal(bytes: ByteArray, offset: Int, length: Int): Long {
        if (bytes[offset].toInt() and 0x80 != 0) {
            var value = (bytes[offset].toInt() and 0x7F).toLong()
            for (i in 1 until length) value = (value shl 8) or (bytes[offset + i].toLong() and 0xFF)
            return value
        }
        var value = 0L
        var started = false
        for (i in offset until offset + length) {
            val c = bytes[i].toInt().toChar()
            if (c in '0'..'7') {
                value = value * 8 + (c - '0')
                started = true
            } else if (started || (c != ' ' && c != '\u0000')) {
                break
            }
        }
        return value
    }
}
