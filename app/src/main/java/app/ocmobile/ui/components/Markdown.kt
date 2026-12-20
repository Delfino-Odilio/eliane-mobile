package app.ocmobile.ui.components

import app.ocmobile.ui.theme.Mo

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.border
import androidx.compose.animation.animateContentSize
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.draw.drawBehind
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.ocmobile.Graph
import app.ocmobile.ui.theme.Ic
import app.ocmobile.ui.theme.Oc
import app.ocmobile.ui.theme.OcColors

private sealed interface Block {
    data class Para(val text: String) : Block
    data class Head(val level: Int, val text: String) : Block
    data class Code(val lang: String, val code: String, val closed: Boolean = true) : Block
    data class Item(val marker: String, val indent: Int, val text: String) : Block
    data class Quote(val text: String) : Block
    data class Table(val rows: List<List<String>>) : Block
    data object Rule : Block
}

private val fenceRe = Regex("^\\s*(```|~~~)\\s*([\\w+#.-]*)")
private val headRe = Regex("^(#{1,6})\\s+(.*)$")
private val itemRe = Regex("^(\\s*)([-*+]|\\d+[.)])\\s+(.*)$")
private val ruleRe = Regex("^\\s*([-*_])(\\s*\\1){2,}\\s*$")
private val tableSepRe = Regex("^\\s*\\|?\\s*:?-{2,}:?\\s*(\\|\\s*:?-{2,}:?\\s*)*\\|?\\s*$")

private fun parseBlocks(src: String): List<Block> {
    val lines = src.replace("\r", "").split('\n')
    val out = ArrayList<Block>()
    var i = 0
    val para = StringBuilder()
    fun flush() { if (para.isNotBlank()) out += Block.Para(para.toString().trimEnd()); para.setLength(0) }
    while (i < lines.size) {
        val line = lines[i]
        val fence = fenceRe.find(line)
        if (fence != null) {
            flush()
            val marker = fence.groupValues[1]
            val code = StringBuilder()
            i++
            while (i < lines.size && !lines[i].trimStart().startsWith(marker)) { code.appendLine(lines[i]); i++ }
            out += Block.Code(fence.groupValues[2], code.toString().trimEnd('\n'), closed = i < lines.size)
            i++
            continue
        }
        val head = headRe.find(line)
        val item = itemRe.find(line)
        when {
            line.isBlank() -> flush()
            head != null -> { flush(); out += Block.Head(head.groupValues[1].length, head.groupValues[2].trim()) }
            ruleRe.matches(line) -> { flush(); out += Block.Rule }
            line.trimStart().startsWith(">") -> {
                flush()
                val q = StringBuilder()
                while (i < lines.size && lines[i].trimStart().startsWith(">")) { q.appendLine(lines[i].trimStart().removePrefix(">").trimStart()); i++ }
                out += Block.Quote(q.toString().trimEnd()); continue
            }
            line.contains('|') && i + 1 < lines.size && tableSepRe.matches(lines[i + 1]) -> {
                flush()
                val rows = ArrayList<List<String>>()
                fun cells(l: String) = l.trim().trim('|').split('|').map { it.trim() }
                rows += cells(line); i += 2
                while (i < lines.size && lines[i].contains('|') && lines[i].isNotBlank()) { rows += cells(lines[i]); i++ }
                out += Block.Table(rows); continue
            }
            item != null -> { flush(); out += Block.Item(item.groupValues[2], item.groupValues[1].length / 2, item.groupValues[3]) }
            else -> { if (para.isNotEmpty()) para.append('\n'); para.append(line) }
        }
        i++
    }
    flush()
    return out
}

/**
 * While a reply types out the text changes every frame. A blank line outside a code block always ends a block
 * here, so everything before the last such line parses to the same blocks every time: it is parsed once, and
 * only the tail is parsed per frame (a long reply used to keep the main thread busy and taps went missing).
 */
@Composable
private fun rememberBlocks(text: String): List<Block> {
    val cut = stableCut(text)
    val head = text.substring(0, cut)
    val headBlocks = remember(head) { parseBlocks(head) }
    val tail = text.substring(cut)
    return remember(headBlocks, tail) { if (tail.isBlank()) headBlocks else headBlocks + parseBlocks(tail) }
}

/** Where the last blank line outside a code fence ends; 0 when there is none. */
private fun stableCut(text: String): Int {
    var cut = 0
    var fenced = false
    var start = 0
    while (start < text.length) {
        val end = text.indexOf('\n', start).let { if (it < 0) text.length else it }
        val line = text.substring(start, end)
        if ((line.contains('`') || line.contains('~')) && fenceRe.containsMatchIn(line)) fenced = !fenced
        else if (!fenced && line.isBlank() && end < text.length) cut = end + 1
        start = end + 1
    }
    return cut
}

private val linkRe = Regex("^\\[([^\\]]+)]\\(([^)\\s]+)\\)")

/**
 * In a right-to-left paragraph every left-to-right run ("API v2.5", "GPT-6", "12 + 34 = 46") is isolated, so
 * the Unicode rules can't read its spaces and signs as Arabic and turn "12 + 34 = 46" into "46 = 34 + 12".
 * A run starts and ends on a Latin letter or a digit: the sentence's own full stop stays outside it.
 */
private val ltrRun = Regex("[A-Za-z0-9](?:[^\\u0590-\\u08FF\\uFB1D-\\uFDFF\\uFE70-\\uFEFF\\n\\u2066-\\u2069]*[A-Za-z0-9%)\\]])?")

private fun AnnotatedString.Builder.inline(s: String, c: OcColors, mono: FontFamily, rtl: Boolean = isRtl(s)) {
    var i = 0
    val plain = StringBuilder()
    fun flush() {
        if (plain.isEmpty()) return
        append(if (rtl) ltrRun.replace(plain) { "\u2066" + it.value + "\u2069" } else plain.toString())
        plain.setLength(0)
    }
    while (i < s.length) {
        val ch = s[i]
        when {
            ch == '`' -> {
                val end = s.indexOf('`', i + 1)
                if (end > i) {
                    flush()
                    // drawn as a blue word in a rounded frame by MdText; thin spaces give the frame room
                    withStyle(SpanStyle(fontFamily = mono, color = codeBlue(c), fontSize = 0.9f.em())) {
                        pushStringAnnotation(CODE, ""); append("\u2066\u2009" + s.substring(i + 1, end) + "\u2009\u2069"); pop()
                    }
                    i = end + 1; continue
                }
            }
            s.startsWith("**", i) || s.startsWith("__", i) -> {
                val end = s.indexOf(s.substring(i, i + 2), i + 2)
                if (end > i + 2) {
                    flush()
                    withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { inline(s.substring(i + 2, end), c, mono, rtl) }
                    i = end + 2; continue
                }
            }
            s.startsWith("~~", i) -> {
                val end = s.indexOf("~~", i + 2)
                if (end > i + 2) {
                    flush()
                    withStyle(SpanStyle(textDecoration = TextDecoration.LineThrough)) { inline(s.substring(i + 2, end), c, mono, rtl) }
                    i = end + 2; continue
                }
            }
            (ch == '*' || ch == '_') && i + 1 < s.length && !s[i + 1].isWhitespace() && (i == 0 || !s[i - 1].isLetterOrDigit()) -> {
                val end = s.indexOf(ch, i + 1)
                if (end > i + 1 && !s[end - 1].isWhitespace()) {
                    flush()
                    withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { inline(s.substring(i + 1, end), c, mono, rtl) }
                    i = end + 1; continue
                }
            }
            ch == '[' -> {
                val m = linkRe.find(s.substring(i))
                if (m != null) {
                    flush()
                    withLink(LinkAnnotation.Url(m.groupValues[2], TextLinkStyles(SpanStyle(color = c.link, textDecoration = TextDecoration.Underline)))) { append(m.groupValues[1]) }
                    i += m.value.length; continue
                }
            }
            s.startsWith("http://", i) || s.startsWith("https://", i) -> {
                var end = i
                while (end < s.length && !s[end].isWhitespace() && s[end] != ')' && s[end] != '>') end++
                val url = s.substring(i, end).trimEnd('.', ',', ';', ':')
                flush()
                withLink(LinkAnnotation.Url(url, TextLinkStyles(SpanStyle(color = c.link, textDecoration = TextDecoration.Underline)))) { append("\u2066" + url + "\u2069") }
                i += url.length; continue
            }
        }
        plain.append(ch); i++
    }
    flush()
}

private fun Float.em() = androidx.compose.ui.unit.TextUnit(this, androidx.compose.ui.unit.TextUnitType.Em)

private const val CODE = "md-code"

/** Inline code is blue, like in Claude's app: a light blue on dark, a deeper one on light. */
private fun codeBlue(c: OcColors) = if (c.isDark) androidx.compose.ui.graphics.Color(0xFF7FA8F5) else androidx.compose.ui.graphics.Color(0xFF2F64CC)

/**
 * Text with `inline code` drawn as Claude draws it: a rounded frame with a faint fill behind the
 * blue word, line by line when it wraps. The frames come from the text layout, so they follow the font.
 */
@Composable
private fun MdText(
    text: androidx.compose.ui.text.AnnotatedString, color: androidx.compose.ui.graphics.Color, fontSize: androidx.compose.ui.unit.TextUnit,
    lineHeight: androidx.compose.ui.unit.TextUnit = androidx.compose.ui.unit.TextUnit.Unspecified, fontFamily: FontFamily? = null,
    fontWeight: FontWeight? = null, modifier: Modifier = Modifier,
) {
    val c = Oc.c
    val codes = remember(text) { text.getStringAnnotations(CODE, 0, text.length) }
    var layout by remember { androidx.compose.runtime.mutableStateOf<androidx.compose.ui.text.TextLayoutResult?>(null) }
    val draw = if (codes.isEmpty()) modifier else modifier.drawBehind {
        val l = layout ?: return@drawBehind
        val h = fontSize.toPx() * 0.9f * 1.45f
        val r = androidx.compose.ui.geometry.CornerRadius(6.dp.toPx())
        val stroke = androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx())
        codes.forEach { a ->
            if (a.end <= a.start || a.end > l.layoutInput.text.length) return@forEach
            for (line in l.getLineForOffset(a.start)..l.getLineForOffset(a.end - 1)) {
                val s = maxOf(a.start, l.getLineStart(line)); val e = minOf(a.end, l.getLineEnd(line, visibleEnd = true))
                if (e <= s) continue
                val x0 = l.getHorizontalPosition(s, usePrimaryDirection = true)
                val x1 = if (e >= l.getLineEnd(line, visibleEnd = true)) l.getLineRight(line) else l.getHorizontalPosition(e, usePrimaryDirection = true)
                val mid = l.getLineBaseline(line) - fontSize.toPx() * 0.33f
                val tl = androidx.compose.ui.geometry.Offset(minOf(x0, x1), mid - h / 2)
                val sz = androidx.compose.ui.geometry.Size(kotlin.math.abs(x1 - x0), h)
                drawRoundRect(c.surfaceHigh, tl, sz, r)
                drawRoundRect(c.border, tl, sz, r, style = stroke)
            }
        }
    }
    val dir = remember(text) { if (isRtl(text.text)) androidx.compose.ui.text.style.TextDirection.Rtl else androidx.compose.ui.text.style.TextDirection.Ltr }
    Text(
        text, color = color, fontSize = fontSize, lineHeight = lineHeight, fontFamily = fontFamily, fontWeight = fontWeight, modifier = draw,
        style = androidx.compose.ui.text.TextStyle(textDirection = dir), onTextLayout = { layout = it },
    )
}

/**
 * RTL (issue #23): a paragraph is right to left when most of its letters are Arabic, Hebrew, Persian and the
 * like, not just when the first one is, so "GPT-6 هو ..." still reads from the right. Code and links are
 * isolated as left-to-right runs when the text is built, and so is every Latin or number run (see [ltrRun]).
 */
internal fun isRtl(s: String): Boolean {
    var rtl = 0; var ltr = 0
    for (ch in s) {
        when (Character.getDirectionality(ch)) {
            Character.DIRECTIONALITY_RIGHT_TO_LEFT, Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC -> rtl++
            Character.DIRECTIONALITY_LEFT_TO_RIGHT -> ltr++
        }
    }
    return rtl > 0 && rtl >= ltr
}

/** The row's direction for list items and quotes, so the bullet or the bar sits on the reading side. */
@Composable
private fun Dir(text: String, content: @Composable () -> Unit) {
    val rtl = remember(text) { isRtl(text) }
    androidx.compose.runtime.CompositionLocalProvider(
        androidx.compose.ui.platform.LocalLayoutDirection provides if (rtl) androidx.compose.ui.unit.LayoutDirection.Rtl else androidx.compose.ui.unit.LayoutDirection.Ltr,
        content = content,
    )
}

/** True inside the chat's message list: replies there get roomier lines (the chat text is sized like Kimi's). */
val LocalChatText = androidx.compose.runtime.staticCompositionLocalOf { false }

@Composable
fun Markdown(text: String, modifier: Modifier = Modifier, serif: Boolean = Graph.prefs.fontStyle == "default", cards: Boolean = false) {
    val c = Oc.c
    val mono = Oc.mono
    val blocks = rememberBlocks(text)
    val chat = LocalChatText.current
    // Claude: serif (unless turned off); Terminal and Desktop use their edition's font
    val family = Oc.reply
    // models often mark parts with a bold line ("**Setup**", "**Step 2:**") instead of a heading: count it as one
    val headed = remember(blocks, cards) { if (cards) blocks.map { it.asHead() } else blocks }
    if (cards && headed.any { it is Block.Head }) {
        // like in Claude: what comes before the first heading stays plain, each heading starts a card of its own
        val sections = remember(headed) { sections(headed) }
        Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            sections.forEachIndexed { i, sec ->
                val boxed = sec.first() is Block.Head
                Column(
                    (if (boxed) Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).border(1.dp, c.border, RoundedCornerShape(22.dp)).padding(horizontal = 18.dp, vertical = 16.dp) else Modifier.fillMaxWidth())
                        .then(if (i == sections.lastIndex) Modifier.animateContentSize(androidx.compose.animation.core.tween(Mo.SMALL, easing = Mo.Out)) else Modifier),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) { sec.forEachIndexed { j, b -> MdBlock(b, chat, family, mono, headTop = !(boxed && j == 0)) } }
            }
        }
        return
    }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        blocks.forEach { b -> MdBlock(b, chat, family, mono) }
    }
}

/** A paragraph that is one bold phrase and nothing else, as a level 3 heading. */
private fun Block.asHead(): Block {
    if (this !is Block.Para) return this
    val m = BOLD_LINE.matchEntire(text.trim()) ?: return this
    return Block.Head(3, m.groupValues[1].trim().removeSuffix(":"))
}
private val BOLD_LINE = Regex("""\*\*([^*\n]{2,80})\*\*:?""")

/** A heading starts a new section; a rule only ends one (it is not drawn between cards). */
private fun sections(blocks: List<Block>): List<List<Block>> {
    val out = ArrayList<MutableList<Block>>()
    blocks.forEach { b ->
        when {
            b is Block.Head -> out += mutableListOf<Block>(b)
            b == Block.Rule -> out += mutableListOf<Block>()
            out.isEmpty() -> out += mutableListOf(b)
            else -> out.last() += b
        }
    }
    return out.filter { it.isNotEmpty() }
}

@Composable
private fun MdBlock(b: Block, chat: Boolean, family: androidx.compose.ui.text.font.FontFamily, mono: androidx.compose.ui.text.font.FontFamily, headTop: Boolean = true) {
    val c = Oc.c
    when (b) {
        is Block.Para -> MdText(remember(b.text, c) { buildAnnotatedString { inline(b.text, c, mono) } }, color = c.text, fontSize = 18.sp, lineHeight = (if (chat) 30.sp else 28.sp) * Oc.lineK, fontFamily = family)
        is Block.Head -> MdText(
            remember(b.text, c) { buildAnnotatedString { inline(b.text, c, mono) } }, color = c.text,
            fontSize = when (b.level) { 1 -> if (chat) 26.sp else 24.sp; 2 -> if (chat) 23.sp else 21.sp; else -> if (chat) 20.sp else 18.sp }, fontWeight = FontWeight.SemiBold, fontFamily = family,
            modifier = Modifier.padding(top = if (headTop) 6.dp else 0.dp),
        )
        is Block.Code -> when (b.lang.lowercase()) {
            "plot" -> PlotBlock(b.code)
            "chart" -> ChartBlock(b.code, b.closed)
            "svg" -> SvgBlock(b.code, b.closed && b.code.contains("</svg>"))
            else -> CodeBlock(b.code, b.lang)
        }
        is Block.Item -> Dir(b.text) { Row(Modifier.padding(start = (b.indent * 18).dp)) {
            Text(if (b.marker[0].isDigit()) b.marker else "•", color = c.text, fontSize = 18.sp, fontFamily = family, modifier = Modifier.width(26.dp))
            MdText(remember(b.text, c) { buildAnnotatedString { inline(b.text, c, mono) } }, color = c.text, fontSize = 18.sp, lineHeight = (if (chat) 30.sp else 27.sp) * Oc.lineK, fontFamily = family, modifier = Modifier.weight(1f))
        } }
        is Block.Quote -> Dir(b.text) { Row(Modifier.fillMaxWidth()) {
            Box(Modifier.width(3.dp).height(24.dp).background(c.border))
            Spacer(Modifier.width(12.dp))
            MdText(remember(b.text, c) { buildAnnotatedString { inline(b.text, c, mono) } }, color = c.textDim, fontSize = 18.sp, lineHeight = 27.sp * Oc.lineK, fontFamily = family)
        } }
        is Block.Table -> TableBlock(b.rows)
        Block.Rule -> Box(Modifier.fillMaxWidth().height(1.dp).background(c.border))
    }
}

@Composable
private fun TableBlock(rows: List<List<String>>) {
    val c = Oc.c
    Box(Modifier.fillMaxWidth().clip(Oc.round(14.dp)).background(c.surface).horizontalScroll(rememberScrollState())) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            rows.forEachIndexed { r, cells ->
                Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                    // cells hold inline marks too: **[Poe](https://poe.com)**, `code`, *italic*
                    val mono = Oc.mono
                    cells.forEach { cell ->
                        MdText(
                            remember(cell, c) { buildAnnotatedString { if (r == 0) withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { inline(cell, c, mono) } else inline(cell, c, mono) } },
                            color = c.text, fontSize = 15.sp, lineHeight = 21.sp, fontFamily = Oc.body, modifier = Modifier.width(150.dp),
                        )
                    }
                }
            }
        }
    }
}
