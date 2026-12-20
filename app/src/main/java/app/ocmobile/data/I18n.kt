package app.ocmobile.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * English, Russian, Brazilian Portuguese and Indonesian. The app is written in English; in another language every text
 * shown through [t] is looked up in i18n/<code>.tsv (English, tab, translation), and phrases with numbers
 * or names in them go through patterns in i18n/<code>.patterns.tsv (regex, tab, replacement). A text
 * without a translation stays English; tools/i18n_check.py lists those. The computer has the same.
 */
object I18n {
    /** "system", "en", "ru", "pt", "id" or "zh". Changing it repaints every text at once. */
    var lang by mutableStateOf("system")

    /** The languages the app speaks besides English. */
    val supported = listOf("ru", "pt", "id", "zh")

    /** The language in use: the chosen one, or the phone's own when it is one of [supported]; else "en". */
    val code: String get() = (if (lang == "system") java.util.Locale.getDefault().language else lang).takeIf { it in supported } ?: "en"

    val ru: Boolean get() = code == "ru"

    private val dicts = java.util.concurrent.ConcurrentHashMap<String, Map<String, String>>()
    private fun dict(c: String): Map<String, String> = dicts.getOrPut(c) { lines("$c.tsv").mapNotNull { l -> split(l)?.let { (a, b) -> nl(a) to nl(b) } }.toMap() }

    /** A line break inside a text is written as \n in the files. */
    private fun nl(s: String) = if ("\\n" in s) s.replace("\\n", "\n") else s

    private fun split(l: String): Pair<String, String>? { val i = l.indexOf('\t'); return if (i <= 0) null else l.substring(0, i) to l.substring(i + 1) }

    private fun lines(name: String): List<String> = runCatching { open(name).bufferedReader().readLines() }.getOrDefault(emptyList())

    private fun open(name: String): java.io.InputStream = app.ocmobile.Graph.app.assets.open("i18n/$name")


    private val otherPatterns = java.util.concurrent.ConcurrentHashMap<String, List<Pair<Regex, String>>>()
    private fun patterns(c: String): List<Pair<Regex, String>> =
        otherPatterns.getOrPut(c) { lines("$c.patterns.tsv").mapNotNull { l -> split(l)?.let { (a, b) -> runCatching { Regex("^$a$") to nl(b) }.getOrNull() } } }

    private val cache = object : LinkedHashMap<String, String>(256, 0.75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<String, String>) = size > 3000
    }

    /** [s] in the chosen language. */
    fun t(s: String): String {
        val c = code
        if (c == "en" || s.length < 2) return s
        dict(c)[s]?.let { return it }
        // "Read " and " · asks first" are glued to other text: the key is the words without the spaces around them
        val core = s.trim()
        if (core.length != s.length && core.length >= 2) dict(c)[core]?.let { return s.substring(0, s.indexOf(core)) + it + s.substring(s.indexOf(core) + core.length) }
        val key = c + "\u0000" + s
        synchronized(cache) { cache[key]?.let { return it } }
        val out = patterns(c).firstNotNullOfOrNull { (re, to) -> re.find(s)?.let { m -> re.replace(s, to).takeIf { m.value.isNotEmpty() } } } ?: s
        synchronized(cache) { cache[key] = out }
        return out
    }
}
