package app.ocmobile.api

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.Reader

/**
 * Reads a server answer straight from the stream and cuts huge strings on the way. An old chat full of pasted
 * photos (data: URLs) and long tool outputs came back as 100-200 MB of JSON: read into one String and then
 * parsed, it ran the app out of memory and it crashed every time the chat was opened. A picture is kept while
 * it is under [picture] chars, any other string is cut to [text] chars with "…" at the end, and once [budget]
 * chars of pictures are kept the rest are dropped (their url turns empty and the bubble shows the file name).
 */
class SlimJson(
    reader: Reader,
    private val text: Int = 400_000,
    private val picture: Int = 3_000_000,
    private var budget: Long = 40_000_000,
) {
    private val r = reader
    // its own buffer: a synchronized read() per char made a 100 MB answer take seconds
    private val buf = CharArray(64 * 1024)
    private var pos = 0
    private var len = 0

    private fun peek(): Int {
        if (pos == len) { len = r.read(buf); pos = 0; if (len <= 0) { len = 0; return -1 } }
        return buf[pos].code
    }
    private fun next(): Int { val c = peek(); if (c != -1) pos++; return c }

    private fun skipSpace(): Int {
        while (true) {
            val c = peek()
            if (c == ' '.code || c == '\n'.code || c == '\r'.code || c == '\t'.code) next() else return c
        }
    }

    fun parse(): JsonElement = value()

    private fun value(): JsonElement = when (val c = skipSpace()) {
        '{'.code -> obj()
        '['.code -> arr()
        '"'.code -> JsonPrimitive(string(true))
        't'.code -> { word("true"); JsonPrimitive(true) }
        'f'.code -> { word("false"); JsonPrimitive(false) }
        'n'.code -> { word("null"); JsonNull }
        -1 -> error("unexpected end of JSON") // i18n-ignore
        else -> number(c)
    }

    private fun word(w: String) { for (ch in w) if (next() != ch.code) error("bad JSON literal") } // i18n-ignore

    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    private fun number(first: Int): JsonElement {
        val sb = StringBuilder()
        var c = first
        while (c != -1 && (c.toChar().isDigit() || c == '-'.code || c == '+'.code || c == '.'.code || c == 'e'.code || c == 'E'.code)) { sb.append(next().toChar()); c = peek() }
        if (sb.isEmpty()) error("bad JSON at '${first.toChar()}'") // i18n-ignore
        // as written, like kotlinx keeps it: 3e2 stays 3e2
        return kotlinx.serialization.json.JsonUnquotedLiteral(sb.toString())
    }

    private fun obj(): JsonObject {
        next()
        val m = LinkedHashMap<String, JsonElement>()
        if (skipSpace() == '}'.code) { next(); return JsonObject(m) }
        while (true) {
            if (skipSpace() != '"'.code) error("expected a key") // i18n-ignore
            val k = string(false)
            if (skipSpace() != ':'.code) error("expected ':'") // i18n-ignore
            next()
            m[k] = value()
            when (skipSpace()) {
                ','.code -> next()
                '}'.code -> { next(); return JsonObject(m) }
                else -> error("expected ',' or '}'") // i18n-ignore
            }
        }
    }

    private fun arr(): JsonArray {
        next()
        val l = ArrayList<JsonElement>()
        if (skipSpace() == ']'.code) { next(); return JsonArray(l) }
        while (true) {
            l.add(value())
            when (skipSpace()) {
                ','.code -> next()
                ']'.code -> { next(); return JsonArray(l) }
                else -> error("expected ',' or ']'") // i18n-ignore
            }
        }
    }

    /** A string; values (not keys) past their cap are cut, the rest of them read and thrown away. */
    private fun string(cut: Boolean): String {
        next()
        val sb = StringBuilder()
        var cap = Int.MAX_VALUE
        var over = false
        while (true) {
            var c = next()
            if (c == -1) error("unterminated string") // i18n-ignore
            if (c == '"'.code) break
            if (c == '\\'.code) {
                c = when (val e = next()) {
                    'n'.code -> '\n'.code; 't'.code -> '\t'.code; 'r'.code -> '\r'.code; 'b'.code -> '\b'.code; 'f'.code -> 12
                    'u'.code -> { var v = 0; repeat(4) { v = v * 16 + Character.digit(next(), 16) }; v }
                    else -> e
                }
            }
            if (over) continue
            sb.append(c.toChar())
            if (cut && sb.length == 5) cap = if (sb.startsWith("data:")) picture else text
            if (sb.length > cap) over = true
        }
        if (!over) {
            if (cut && sb.startsWith("data:")) { if (budget >= sb.length) budget -= sb.length else return "" }
            return sb.toString()
        }
        // a picture that doesn't fit can't be shown half: its url goes
        if (sb.startsWith("data:")) return ""
        sb.setLength(text); sb.append('…')
        return sb.toString()
    }
}
