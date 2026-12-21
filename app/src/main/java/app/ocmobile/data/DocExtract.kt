package app.ocmobile.data

import android.content.Context
import android.net.Uri
import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream

/**
 * Controlled text extraction for attached documents, only on the user's send action.
 * TXT/CSV read directly; DOCX/XLSX are ZIP+XML parsed with hard caps (entries, bytes,
 * output chars) so a huge or hostile file cannot hang the app or blow memory.
 * PDF/images keep the existing attachment path (model capability / local brain tools).
 */
object DocExtract {
    private const val MAX_BYTES = 8_000_000
    private const val MAX_CHARS = 60_000
    val supported = setOf("txt", "csv", "md", "json", "log", "docx", "xlsx")

    fun ext(name: String) = name.substringAfterLast('.', "").lowercase()
    fun canExtract(name: String) = ext(name) in supported

    /** Extracted text, or null when unsupported/too big/unreadable. Never throws. */
    fun extract(ctx: Context, uri: Uri, name: String): String? = runCatching {
        val bytes = ctx.contentResolver.openInputStream(uri)?.use { inp ->
            val out = ByteArrayOutputStream(); val buf = ByteArray(64 * 1024)
            while (out.size() <= MAX_BYTES) { val k = inp.read(buf); if (k < 0) break; out.write(buf, 0, k) }
            out.toByteArray()
        } ?: return null
        if (bytes.size > MAX_BYTES) return null
        val text = when (ext(name)) {
            "docx" -> unzipXml(bytes, "word/document.xml")?.let { xmlText(it) }
            "xlsx" -> xlsxText(bytes)
            else -> String(bytes, Charsets.UTF_8)
        } ?: return null
        text.replace(Regex("[ \\t]+"), " ").trim().take(MAX_CHARS).ifBlank { null }
    }.getOrNull()

    private fun unzipXml(bytes: ByteArray, wanted: String): String? {
        ZipInputStream(bytes.inputStream()).use { zip ->
            var e = zip.nextEntry; var guard = 0
            while (e != null && guard++ < 200) {
                if (e.name == wanted) {
                    val out = ByteArrayOutputStream(); val buf = ByteArray(64 * 1024)
                    while (out.size() <= MAX_BYTES) { val k = zip.read(buf); if (k < 0) break; out.write(buf, 0, k) }
                    return String(out.toByteArray(), Charsets.UTF_8)
                }
                e = zip.nextEntry
            }
        }
        return null
    }

    /** DOCX paragraphs: text nodes joined, paragraph ends become line breaks. */
    fun xmlText(xml: String): String = xml
        .replace(Regex("</w:p>"), "\n")
        .replace(Regex("<[^>]+>"), "")
        .replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
        .replace("&quot;", "\"").replace("&apos;", "'")
        .lines().map { it.trim() }.filter { it.isNotEmpty() }.joinToString("\n")

    /** XLSX: shared strings + inline values, one row per line, cells separated by tab. */
    private fun xlsxText(bytes: ByteArray): String? {
        val shared = unzipXml(bytes, "xl/sharedStrings.xml")?.let { xml ->
            Regex("<si>(.*?)</si>", RegexOption.DOT_MATCHES_ALL).findAll(xml)
                .map { xmlText(it.groupValues[1]).replace("\n", " ") }.toList()
        } ?: emptyList()
        val sheet = unzipXml(bytes, "xl/worksheets/sheet1.xml") ?: return shared.joinToString("\n").ifBlank { null }
        val rows = Regex("<row[^>]*>(.*?)</row>", RegexOption.DOT_MATCHES_ALL).findAll(sheet).map { row ->
            Regex("<c([^>]*)>(.*?)</c>", RegexOption.DOT_MATCHES_ALL).findAll(row.groupValues[1]).map { c ->
                val v = Regex("<v>(.*?)</v>", RegexOption.DOT_MATCHES_ALL).find(c.groupValues[2])?.groupValues?.get(1)?.trim().orEmpty()
                val inline = Regex("<t[^>]*>(.*?)</t>", RegexOption.DOT_MATCHES_ALL).find(c.groupValues[2])?.groupValues?.get(1).orEmpty()
                when {
                    inline.isNotBlank() -> inline
                    c.groupValues[1].contains("t=\"s\"") -> shared.getOrNull(v.toIntOrNull() ?: -1).orEmpty()
                    else -> v
                }
            }.joinToString("\t")
        }.filter { it.isNotBlank() }.toList()
        return rows.joinToString("\n").ifBlank { null }
    }
}
