package app.ocmobile.data

import android.database.sqlite.SQLiteDatabase
import app.ocmobile.Graph
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Search through chat text and memory. OpenCode keeps conversations in SQLite inside Ubuntu
 * (~/.local/share/opencode/opencode.db); the database is opened read-only while the server keeps running.
 * With a remote server there's no database on the phone, so only memory is searched and the list itself searches titles.
 */
object Search {
    /** One chat found by its messages: the newest match as the snippet, and how many more there are. */
    class Hit(val sessionId: String, val messageId: String, val title: String, val snippet: String, val user: Boolean, val time: Long, val more: Int = 0)
    class MemoryHit(val shelf: String, val line: String)

    private const val DB = "/root/.local/share/opencode/opencode.db"
    private val json = Json { ignoreUnknownKeys = true }

    /** A chat opened from a result: the chat scrolls to this message and lights it up for a moment. */
    @Volatile var jump: Pair<String, String>? = null

    /** Lower case, ё as е: a char for a char, so a match in the folded text is at the same place in the original. */
    fun fold(t: String): String = buildString(t.length) { t.forEach { ch -> append(when (val l = ch.lowercaseChar()) { 'ё' -> 'е'; else -> l }) } }

    /** The words of a query, folded; a chat matches when it has every one of them, in any order. */
    fun words(q: String): List<String> = fold(q).split(Regex("\\s+")).map { it.trim(',', '.', '!', '?', '"', '«', '»') }.filter { it.isNotEmpty() }.distinct()

    fun matches(text: String, w: List<String>): Boolean = w.isNotEmpty() && fold(text).let { f -> w.all { it in f } }

    suspend fun chats(q: String, limit: Int = 60): List<Hit> = withContext(Dispatchers.IO) {
        val w = words(q)
        if (w.isEmpty() || w.sumOf { it.length } < 2 || Graph.devices.isRemote) return@withContext emptyList()
        val f = Graph.paths.host(DB)
        if (!f.exists()) return@withContext emptyList()
        runCatching {
            SQLiteDatabase.openDatabase(f.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
                // SQLite narrows it down by the longest word, the whole history and not just the latest parts;
                // its LIKE ignores case only for Latin letters, so "привет" is also asked as "Привет" and "ПРИВЕТ".
                // The words themselves are matched here, folded, every one of them, in the message's own text.
                val key = w.maxBy { it.length }
                val forms = listOf(key, key.replaceFirstChar { it.uppercaseChar() }, key.uppercase()).distinct()
                    .flatMap { listOf(it, it.replace('е', 'ё').replace('Е', 'Ё')) }.distinct()
                val like = forms.joinToString(" OR ") { "p.data LIKE ? ESCAPE '\\'" }
                db.rawQuery(
                    """SELECT p.session_id, s.title, p.data, m.data, p.time_created, p.message_id FROM part p
                       JOIN session s ON s.id = p.session_id JOIN message m ON m.id = p.message_id
                       WHERE s.parent_id IS NULL AND p.data LIKE '%"type":"text"%' AND ($like)
                       ORDER BY p.time_created DESC LIMIT 5000""",
                    forms.map { "%" + it.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%" }.toTypedArray(),
                ).use { cur ->
                    val found = LinkedHashMap<String, Hit>()
                    val count = HashMap<String, Int>()
                    while (cur.moveToNext()) {
                        val sid = cur.getString(0)
                        val text = runCatching { (json.parseToJsonElement(cur.getString(2)) as JsonObject)["text"]?.jsonPrimitive?.content }.getOrNull() ?: continue
                        val folded = fold(text)
                        if (!w.all { it in folded }) continue
                        count[sid] = (count[sid] ?: 0) + 1
                        if (sid in found) continue
                        if (found.size >= limit) continue
                        val role = runCatching { (json.parseToJsonElement(cur.getString(3)) as JsonObject)["role"]?.jsonPrimitive?.content }.getOrNull()
                        // the snippet starts near where the words sit closest together
                        val at = w.mapNotNull { folded.indexOf(it).takeIf { i -> i >= 0 } }.min()
                        found[sid] = Hit(sid, cur.getString(5), cur.getString(1), snippet(text, at, key.length), role == "user", cur.getLong(4))
                    }
                    found.values.map { Hit(it.sessionId, it.messageId, it.title, it.snippet, it.user, it.time, (count[it.sessionId] ?: 1) - 1) }
                }
            }
        }.getOrDefault(emptyList())
    }

    fun memory(q: String): List<MemoryHit> {
        val w = words(q)
        if (w.sumOf { it.length } < 2) return emptyList()
        return runCatching {
            Memory.shelves().flatMap { f -> Memory.facts(f).filter { matches(it, w) }.map { MemoryHit(f.nameWithoutExtension, it.trim().removePrefix("- ")) } }.take(30)
        }.getOrDefault(emptyList())
    }

    /** A piece of text around the match, on one line. */
    private fun snippet(text: String, at: Int, len: Int): String {
        val from = (at - 50).coerceAtLeast(0)
        val to = (at + len + 110).coerceAtMost(text.length)
        return (if (from > 0) "…" else "") + text.substring(from, to).replace(Regex("\\s+"), " ").trim() + if (to < text.length) "…" else ""
    }
}
