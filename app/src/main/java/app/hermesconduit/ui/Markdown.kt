package app.hermesconduit.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color as AndroidColor
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import java.util.Locale
import kotlinx.coroutines.delay
import org.json.JSONObject

/**
 * Small Markdown subset renderer for chat text: fenced code blocks, inline code, **bold**,
 * *italic*, ~~strike~~, `# headings`, bullets, task boxes, blockquotes, GFM tables, horizontal
 * rules and clickable [link](url) text. Not a full CommonMark parser — enough to make assistant
 * replies readable until a richer renderer lands.
 */
fun renderMarkdown(source: String, codeBg: Color, linkColor: Color): AnnotatedString =
    buildAnnotatedString {
        val lines = source.split("\n")
        var i = 0
        var inFence = false
        val fence = StringBuilder()
        while (i < lines.size) {
            val line = lines[i]
            val trimmed = line.trimStart()
            if (trimmed.startsWith("```")) {
                if (inFence) {
                    appendCodeBlock(fence.toString().trimEnd('\n'), codeBg, linkColor)
                    append("\n")
                    fence.clear()
                    inFence = false
                } else {
                    inFence = true
                }
                i++
                continue
            }
            if (inFence) {
                fence.append(line).append("\n")
                i++
                continue
            }
            // GFM table: header row + separator row (| --- | :--: |) + body rows.
            if (isTableRow(trimmed) && i + 1 < lines.size && isTableSeparator(lines[i + 1].trim())) {
                val rows = mutableListOf(tableCells(trimmed))
                var j = i + 2
                while (j < lines.size && isTableRow(lines[j].trimStart())) {
                    rows.add(tableCells(lines[j].trimStart()))
                    j++
                }
                appendTable(rows, codeBg)
                i = j
                continue
            }
            when {
                trimmed.startsWith("### ") -> {
                    withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(trimmed.drop(4)) }
                    append("\n")
                }
                trimmed.startsWith("## ") -> {
                    withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(trimmed.drop(3)) }
                    append("\n")
                }
                trimmed.startsWith("# ") -> {
                    withStyle(SpanStyle(fontWeight = FontWeight.ExtraBold)) { append(trimmed.drop(2)) }
                    append("\n")
                }
                isRule(trimmed) -> {
                    append("────────────")
                    append("\n")
                }
                trimmed.startsWith("> ") || trimmed == ">" -> {
                    withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
                        append("▎ ")
                        appendInline(trimmed.removePrefix(">").trimStart(), codeBg, linkColor)
                    }
                    append("\n")
                }
                trimmed.startsWith("- [ ] ") || trimmed.startsWith("* [ ] ") -> {
                    append("  ☐  ")
                    appendInline(trimmed.drop(6), codeBg, linkColor)
                    append("\n")
                }
                trimmed.startsWith("- [x] ") || trimmed.startsWith("- [X] ") ||
                    trimmed.startsWith("* [x] ") || trimmed.startsWith("* [X] ") -> {
                    append("  ☑  ")
                    appendInline(trimmed.drop(6), codeBg, linkColor)
                    append("\n")
                }
                trimmed.startsWith("- ") || trimmed.startsWith("* ") || trimmed.startsWith("• ") -> {
                    append("  •  ")
                    appendInline(trimmed.drop(2), codeBg, linkColor)
                    append("\n")
                }
                else -> {
                    appendInline(line, codeBg, linkColor)
                    append("\n")
                }
            }
            i++
        }
        if (inFence) {
            appendCodeBlock(fence.toString().trimEnd('\n'), codeBg, linkColor)
        }
    }

private val CODE_KEYWORDS = setOf(
    "fun", "val", "var", "if", "else", "when", "for", "while", "do", "return", "break", "continue",
    "class", "object", "interface", "enum", "data", "import", "package", "try", "catch", "finally",
    "throw", "this", "super", "null", "true", "false", "in", "is", "as", "by", "lateinit", "suspend",
    "def", "lambda", "async", "await", "yield", "pass", "None", "True", "False", "and", "or", "not",
    "with", "except", "raise", "from", "global", "nonlocal", "elif",
    "function", "const", "let", "new", "typeof", "undefined", "export", "default", "extends", "switch",
    "case", "public", "private", "static", "void", "int", "string", "bool", "struct", "type",
    "func", "go", "defer", "range", "chan", "map", "fn", "pub", "use", "mod", "impl", "trait", "match",
)

/** Fenced code with a light token pass: comments, strings, numbers, keywords. */
private fun AnnotatedString.Builder.appendCodeBlock(text: String, codeBg: Color, accent: Color) {
    withStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = codeBg)) {
        var i = 0
        while (i <= text.length) {
            val nl = text.indexOf('\n', i)
            val end = if (nl < 0) text.length else nl
            appendHighlightedLine(text.substring(i, end), accent)
            if (nl < 0) break
            append("\n")
            i = nl + 1
        }
    }
}

private fun AnnotatedString.Builder.appendHighlightedLine(line: String, accent: Color) {
    var i = 0
    while (i < line.length) {
        val c = line[i]
        if ((c == '#' && (i == 0 || line[i - 1].isWhitespace())) || line.startsWith("//", i)) {
            withStyle(SpanStyle(color = Color(0xFF8A8A8A), fontStyle = FontStyle.Italic)) {
                append(line.substring(i))
            }
            return
        }
        if (c == '"' || c == '\'') {
            val q = c
            var j = i + 1
            while (j < line.length) {
                if (line[j] == '\\') { j += 2; continue }
                if (line[j] == q) { j++; break }
                j++
            }
            val stop = j.coerceAtMost(line.length)
            withStyle(SpanStyle(color = Color(0xFF98C379))) { append(line.substring(i, stop)) }
            i = stop
            continue
        }
        if (c.isDigit() && (i == 0 || !line[i - 1].isLetterOrDigit())) {
            var j = i
            while (j < line.length && (line[j].isDigit() || line[j] == '.')) j++
            withStyle(SpanStyle(color = Color(0xFFD19A66))) { append(line.substring(i, j)) }
            i = j
            continue
        }
        if (c.isLetter() || c == '_') {
            var j = i
            while (j < line.length && (line[j].isLetterOrDigit() || line[j] == '_')) j++
            val word = line.substring(i, j)
            if (word in CODE_KEYWORDS) {
                withStyle(SpanStyle(color = accent, fontWeight = FontWeight.Medium)) { append(word) }
            } else {
                append(word)
            }
            i = j
            continue
        }
        append(c)
        i++
    }
}

private fun isTableRow(line: String): Boolean {
    val t = line.trim()
    return t.length > 2 && t.startsWith("|") && t.indexOf('|', 1) > 0
}

private fun isTableSeparator(line: String): Boolean {
    if (!isTableRow(line) || !line.contains('-')) return false
    return tableCells(line).all { cell ->
        val c = cell.trim()
        c.isNotEmpty() && c.all { it == '-' || it == ':' }
    }
}

private fun tableCells(line: String): List<String> {
    var t = line.trim()
    if (t.startsWith("|")) t = t.drop(1)
    if (t.endsWith("|")) t = t.dropLast(1)
    return t.split('|').map { it.trim() }
}

private fun isRule(trimmed: String): Boolean {
    val t = trimmed.replace(" ", "")
    return t.length >= 3 && (t.all { it == '-' } || t.all { it == '*' } || t.all { it == '_' })
}

/** Monospace columns padded to their widest cell, header bold — a readable table inside one Text. */
private fun AnnotatedString.Builder.appendTable(rows: List<List<String>>, codeBg: Color) {
    val cols = rows.maxOf { it.size }
    val widths = IntArray(cols) { c ->
        rows.maxOf { r -> (r.getOrNull(c) ?: "").length }.coerceAtMost(32)
    }
    rows.forEachIndexed { idx, row ->
        withStyle(
            SpanStyle(
                fontFamily = FontFamily.Monospace,
                background = codeBg,
                fontWeight = if (idx == 0) FontWeight.Bold else FontWeight.Normal,
            )
        ) {
            for (c in 0 until cols) {
                val cell = (row.getOrNull(c) ?: "").take(widths[c])
                append(cell)
                if (c < cols - 1) append(" ".repeat((widths[c] - cell.length).coerceAtLeast(0) + 2))
            }
            append("\n")
            if (idx == 0) {
                for (c in 0 until cols) {
                    append("─".repeat(widths[c]))
                    if (c < cols - 1) append("  ")
                }
                append("\n")
            }
        }
    }
}

private fun AnnotatedString.Builder.appendInline(text: String, codeBg: Color, linkColor: Color) {
    var i = 0
    while (i < text.length) {
        when {
            text.startsWith("**", i) || text.startsWith("__", i) -> {
                val marker = text.substring(i, i + 2)
                val end = text.indexOf(marker, i + 2)
                if (end > 0) {
                    withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                        appendInline(text.substring(i + 2, end), codeBg, linkColor)
                    }
                    i = end + 2
                } else {
                    append(text[i]); i++
                }
            }
            text.startsWith("~~", i) -> {
                val end = text.indexOf("~~", i + 2)
                if (end > 0) {
                    withStyle(SpanStyle(textDecoration = TextDecoration.LineThrough)) {
                        append(text.substring(i + 2, end))
                    }
                    i = end + 2
                } else {
                    append(text[i]); i++
                }
            }
            text[i] == '`' -> {
                val end = text.indexOf('`', i + 1)
                if (end > 0) {
                    withStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = codeBg)) {
                        append(text.substring(i + 1, end))
                    }
                    i = end + 1
                } else {
                    append(text[i]); i++
                }
            }
            text.startsWith("[", i) -> {
                val close = text.indexOf("](", i)
                val end = if (close > 0) text.indexOf(')', close + 2) else -1
                if (close > 0 && end > 0) {
                    val label = text.substring(i + 1, close)
                    val url = text.substring(close + 2, end).trim().trim('<', '>')
                    if (url.startsWith("http://") || url.startsWith("https://") || url.startsWith("mailto:")) {
                        withLink(LinkAnnotation.Url(url)) {
                            withStyle(SpanStyle(color = linkColor)) { append(label) }
                        }
                    } else {
                        withStyle(SpanStyle(color = linkColor)) { append(label) }
                    }
                    i = end + 1
                } else {
                    append(text[i]); i++
                }
            }
            text[i] == '*' && i + 1 < text.length && text[i + 1] != ' ' -> {
                val end = text.indexOf('*', i + 1)
                if (end > 0 && end > i + 1) {
                    withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
                        appendInline(text.substring(i + 1, end), codeBg, linkColor)
                    }
                    i = end + 1
                } else {
                    append(text[i]); i++
                }
            }
            else -> {
                append(text[i]); i++
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Math (LaTeX via bundled KaTeX) and Mermaid diagrams (bundled mermaid.js).
// Parsed out of the Markdown stream as blocks; rendered in small non-interactive
// WebViews sized from content reported over a JS bridge. Pure prose (no math /
// mermaid) still goes through the single-Text renderMarkdown path unchanged.
// ---------------------------------------------------------------------------

sealed interface MdBlock {
    data class Prose(val text: String) : MdBlock
    data class InlineLine(val chunks: List<InlineChunk>) : MdBlock
    data class MathBlock(val latex: String) : MdBlock
    data class Mermaid(val code: String) : MdBlock
}

sealed interface InlineChunk {
    data class Txt(val text: String) : InlineChunk
    data class Math(val latex: String, val display: Boolean) : InlineChunk
}

/**
 * Splits Markdown into prose runs plus math/mermaid blocks. Unclosed ```mermaid fences and
 * unclosed `$$` / `\[` blocks stay as plain prose so a streaming reply never renders half a
 * diagram. Inline math follows the iOS/Pandoc-ish rule: `$…$` on one line only opens when
 * the next char isn't whitespace and only closes when the char before isn't whitespace and
 * no letter/digit follows, so "$5 and $10" stays text; `\( … \)` and `$$ … $$` also work.
 */
fun parseMarkdownBlocks(source: String): List<MdBlock> {
    val lines = source.split("\n")
    val blocks = mutableListOf<MdBlock>()
    val prose = mutableListOf<String>()
    fun flushProse() {
        if (prose.isNotEmpty()) {
            blocks.add(MdBlock.Prose(prose.joinToString("\n")))
            prose.clear()
        }
    }
    var inCode = false
    var i = 0
    while (i < lines.size) {
        val line = lines[i]
        val trimmed = line.trimStart()
        if (inCode) {
            prose.add(line)
            if (trimmed.startsWith("```")) inCode = false
            i++
            continue
        }
        if (trimmed.startsWith("```")) {
            val lang = trimmed.removePrefix("```").trim().lowercase(Locale.ROOT)
            if (lang == "mermaid") {
                var j = i + 1
                while (j < lines.size && !lines[j].trimStart().startsWith("```")) j++
                if (j < lines.size) {
                    flushProse()
                    blocks.add(MdBlock.Mermaid(lines.subList(i + 1, j).joinToString("\n")))
                    i = j + 1
                    continue
                }
            }
            inCode = true
            prose.add(line)
            i++
            continue
        }
        if (trimmed.startsWith("$$")) {
            val parsed = parseMathBlock(lines, i, "$$", "$$")
            if (parsed != null) {
                flushProse()
                blocks.add(MdBlock.MathBlock(parsed.first))
                i = parsed.second
                continue
            }
        }
        if (trimmed.startsWith("\\[")) {
            val parsed = parseMathBlock(lines, i, "\\[", "\\]")
            if (parsed != null) {
                flushProse()
                blocks.add(MdBlock.MathBlock(parsed.first))
                i = parsed.second
                continue
            }
        }
        if (line.contains('$') || line.contains("\\(")) {
            val chunks = scanInlineMath(line)
            if (chunks.any { it is InlineChunk.Math }) {
                flushProse()
                blocks.add(MdBlock.InlineLine(chunks))
                i++
                continue
            }
        }
        prose.add(line)
        i++
    }
    flushProse()
    return blocks
}

private fun parseMathBlock(lines: List<String>, start: Int, open: String, close: String): Pair<String, Int>? {
    val first = lines[start].trim()
    if (!first.startsWith(open)) return null
    val rest = first.removePrefix(open)
    val sameLine = rest.indexOf(close)
    if (sameLine >= 0) {
        val latex = rest.substring(0, sameLine).trim()
        return if (latex.isEmpty()) null else latex to (start + 1)
    }
    val sb = StringBuilder()
    if (rest.isNotBlank()) sb.append(rest.trim()).append('\n')
    var j = start + 1
    while (j < lines.size) {
        val l = lines[j]
        val idx = l.indexOf(close)
        if (idx >= 0) {
            val before = l.substring(0, idx).trim()
            if (before.isNotEmpty()) sb.append(before)
            val latex = sb.toString().trim()
            return if (latex.isEmpty()) null else latex to (j + 1)
        }
        sb.append(l).append('\n')
        j++
    }
    return null
}

private fun scanInlineMath(line: String): List<InlineChunk> {
    val chunks = mutableListOf<InlineChunk>()
    val buf = StringBuilder()
    fun flush() {
        if (buf.isNotEmpty()) {
            chunks.add(InlineChunk.Txt(buf.toString()))
            buf.clear()
        }
    }
    var i = 0
    while (i < line.length) {
        val c = line[i]
        if (c == '`') {
            val end = line.indexOf('`', i + 1)
            if (end > 0) {
                buf.append(line, i, end + 1)
                i = end + 1
                continue
            }
        }
        if (c == '\\' && i + 1 < line.length && line[i + 1] == '$') {
            buf.append(line, i, i + 2)
            i += 2
            continue
        }
        if (c == '\\' && i + 1 < line.length && line[i + 1] == '(') {
            val end = line.indexOf("\\)", i + 2)
            if (end > 0) {
                val latex = line.substring(i + 2, end).trim()
                if (latex.isNotEmpty()) {
                    flush()
                    chunks.add(InlineChunk.Math(latex, false))
                    i = end + 2
                    continue
                }
            }
        }
        if (c == '$') {
            if (i + 1 < line.length && line[i + 1] == '$') {
                val end = line.indexOf("$$", i + 2)
                if (end > i + 1) {
                    val latex = line.substring(i + 2, end).trim()
                    if (latex.isNotEmpty()) {
                        flush()
                        chunks.add(InlineChunk.Math(latex, true))
                        i = end + 2
                        continue
                    }
                }
                buf.append("$$")
                i += 2
                continue
            }
            val next = line.getOrNull(i + 1)
            if (next != null && !next.isWhitespace() && next != '$') {
                var j = i + 1
                var close = -1
                while (j < line.length) {
                    if (line[j] == '\\' && j + 1 < line.length) {
                        j += 2
                        continue
                    }
                    if (line[j] == '$') {
                        val before = line[j - 1]
                        val after = line.getOrNull(j + 1)
                        if (!before.isWhitespace() && (after == null || !after.isLetterOrDigit())) {
                            close = j
                            break
                        }
                    }
                    j++
                }
                if (close > i + 1) {
                    val latex = line.substring(i + 1, close).trim()
                    if (latex.isNotEmpty()) {
                        flush()
                        chunks.add(InlineChunk.Math(latex, false))
                        i = close + 1
                        continue
                    }
                }
            }
            buf.append('$')
            i++
            continue
        }
        buf.append(c)
        i++
    }
    flush()
    return chunks
}

/** Chat markdown with math/mermaid support; falls back to one Text for plain prose. */
@Composable
fun MarkdownContent(
    source: String,
    codeBg: Color,
    linkColor: Color,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.bodyMedium,
) {
    val blocks = remember(source) { parseMarkdownBlocks(source) }
    if (blocks.size == 1 && blocks[0] is MdBlock.Prose) {
        Text(text = renderMarkdown(source, codeBg, linkColor), modifier = modifier, style = style)
        return
    }
    Column(modifier = modifier) {
        blocks.forEach { b ->
            when (b) {
                is MdBlock.Prose -> Text(renderMarkdown(b.text, codeBg, linkColor), style = style)
                is MdBlock.InlineLine -> InlineMathLine(b.chunks, codeBg, linkColor, style)
                is MdBlock.MathBlock -> MathBlockView(b.latex, codeBg, style)
                is MdBlock.Mermaid -> MermaidView(b.code, codeBg, linkColor, style)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun InlineMathLine(chunks: List<InlineChunk>, codeBg: Color, linkColor: Color, style: TextStyle) {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Start,
        verticalArrangement = Arrangement.Center,
    ) {
        chunks.forEach { ch ->
            when (ch) {
                is InlineChunk.Txt -> Text(
                    text = renderMarkdown(ch.text, codeBg, linkColor),
                    style = style,
                )
                is InlineChunk.Math -> InlineMathView(ch.latex, ch.display, style)
            }
        }
    }
}

@Composable
private fun MathBlockView(latex: String, codeBg: Color, style: TextStyle) {
    Surface(
        color = codeBg,
        shape = RoundedCornerShape(8.dp),
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
    ) {
        Box(Modifier.fillMaxWidth().padding(vertical = 6.dp), contentAlignment = Alignment.Center) {
            MathWebView(
                latex = latex,
                display = true,
                fallbackStyle = style.copy(fontFamily = FontFamily.Monospace),
            )
        }
    }
}

@Composable
private fun InlineMathView(latex: String, display: Boolean, style: TextStyle) {
    MathWebView(
        latex = latex,
        display = display,
        fallbackStyle = style.copy(fontFamily = FontFamily.Monospace),
    )
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun MathWebView(latex: String, display: Boolean, fallbackStyle: TextStyle) {
    val ctx = LocalContext.current
    val textColor = LocalContentColor.current
    val density = LocalDensity.current
    val config = LocalConfiguration.current
    val maxWidthDp = (config.screenWidthDp - if (display) 96 else 48).coerceAtLeast(120)
    var widthDp by remember(latex, display) { mutableStateOf(0) }
    var heightDp by remember(latex, display) { mutableStateOf(0) }
    var failed by remember(latex, display) { mutableStateOf(false) }
    val html = remember(latex, display, textColor, maxWidthDp) {
        katexHtml(latex, display, textColor, maxWidthDp)
    }
    LaunchedEffect(html) {
        delay(6000)
        if (heightDp == 0) failed = true
    }
    if (failed) {
        Text(text = latex, style = fallbackStyle)
        return
    }
    val bridge = remember(html, maxWidthDp) {
        SizeBridge(onSize = { w, h ->
            val cw = w.coerceIn(1, maxWidthDp + 8)
            val ch = h.coerceIn(1, 4000)
            widthDp = cw
            heightDp = ch
        }, onFail = { failed = true })
    }
    val wv = remember(html) { buildMathWebView(ctx, html, bridge) }
    DisposableEffect(wv) { onDispose { destroyMathWebView(wv) } }
    AndroidView(
        factory = { wv },
        modifier = Modifier
            .width(with(density) { widthDp.coerceAtLeast(1).dp })
            .height(with(density) { heightDp.coerceAtLeast(1).dp }),
    )
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun MermaidView(code: String, codeBg: Color, linkColor: Color, style: TextStyle) {
    val ctx = LocalContext.current
    val textColor = LocalContentColor.current
    val dark = textColor.luminance() > 0.5f
    var heightDp by remember(code) { mutableStateOf(0) }
    var failed by remember(code) { mutableStateOf(false) }
    val html = remember(code, dark, textColor) { mermaidHtml(code, dark, textColor) }
    LaunchedEffect(html) {
        delay(8000)
        if (heightDp == 0) failed = true
    }
    if (failed) {
        // Fall back to the ordinary plain code block.
        Text(
            text = renderMarkdown("```\n$code\n```", codeBg, linkColor),
            style = style,
            modifier = Modifier.fillMaxWidth(),
        )
        return
    }
    val bridge = remember(html) {
        SizeBridge(onSize = { _, h ->
            heightDp = h.coerceIn(1, 4000)
        }, onFail = { failed = true })
    }
    val wv = remember(html) { buildMathWebView(ctx, html, bridge) }
    DisposableEffect(wv) { onDispose { destroyMathWebView(wv) } }
    AndroidView(
        factory = { wv },
        modifier = Modifier
            .fillMaxWidth()
            .height(heightDp.coerceAtLeast(1).dp)
            .padding(vertical = 2.dp),
    )
}

/** JS bridge: page reports its content size (CSS px == dp on WebView) or a render failure. */
class SizeBridge(
    private val onSize: (Int, Int) -> Unit,
    private val onFail: (String) -> Unit,
) {
    private val main = Handler(Looper.getMainLooper())
    @JavascriptInterface
    fun size(w: Double, h: Double) {
        val iw = w.toInt()
        val ih = h.toInt()
        main.post { onSize(iw, ih) }
    }
    @JavascriptInterface
    fun fail(message: String) {
        main.post { onFail(message ?: "render error") }
    }
}

private class PassiveWebView(ctx: Context) : WebView(ctx) {
    override fun onTouchEvent(event: MotionEvent?): Boolean = false
    override fun onGenericMotionEvent(event: MotionEvent?): Boolean = false
}

@SuppressLint("SetJavaScriptEnabled")
private fun buildMathWebView(ctx: Context, html: String, bridge: SizeBridge): WebView {
    val wv = PassiveWebView(ctx)
    wv.setBackgroundColor(AndroidColor.TRANSPARENT)
    wv.isVerticalScrollBarEnabled = false
    wv.isHorizontalScrollBarEnabled = false
    wv.overScrollMode = WebView.OVER_SCROLL_NEVER
    wv.isFocusable = false
    wv.isFocusableInTouchMode = false
    wv.isClickable = false
    wv.isLongClickable = false
    wv.settings.javaScriptEnabled = true
    wv.settings.allowFileAccess = true
    wv.settings.allowContentAccess = false
    wv.settings.domStorageEnabled = false
    wv.settings.javaScriptCanOpenWindowsAutomatically = false
    wv.settings.builtInZoomControls = false
    wv.settings.displayZoomControls = false
    wv.settings.setSupportZoom(false)
    wv.settings.blockNetworkLoads = true
    wv.addJavascriptInterface(bridge, "AndroidBridge")
    wv.webViewClient = object : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean = true
    }
    wv.loadDataWithBaseURL("file:///android_asset/", html, "text/html", "utf-8", null)
    return wv
}

private fun destroyMathWebView(wv: WebView) {
    runCatching {
        wv.stopLoading()
        wv.removeJavascriptInterface("AndroidBridge")
        wv.destroy()
    }
}

private fun htmlColor(c: Color): String =
    String.format(Locale.US, "#%06X", 0xFFFFFF and c.toArgb())

private fun katexHtml(latex: String, display: Boolean, textColor: Color, maxWidthPx: Int): String {
    val color = htmlColor(textColor)
    val tex = JSONObject.quote(latex)
    val displayJs = if (display) "true" else "false"
    return """<!DOCTYPE html><html><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1,user-scalable=no">
<link rel="stylesheet" href="file:///android_asset/katex/katex.min.css">
<style>
html,body{margin:0;padding:0;background:transparent;overflow:hidden;}
body{color:$color;}
#m{display:inline-block;white-space:nowrap;padding:1px 1px;}
</style>
<script src="file:///android_asset/katex/katex.min.js"></script>
</head><body><div id="m"></div><script>
(function(){
  var reported = false;
  function report(){
    try {
      var el = document.getElementById('m');
      var r = el.getBoundingClientRect();
      var w = Math.ceil(r.width) + 2;
      var h = Math.ceil(r.height) + 2;
      var maxW = $maxWidthPx;
      if (w > maxW && maxW > 0) {
        var s = maxW / w;
        el.style.transformOrigin = 'top left';
        el.style.transform = 'scale(' + s + ')';
        h = Math.ceil(h * s);
        w = maxW;
      }
      reported = true;
      if (window.AndroidBridge) AndroidBridge.size(w, h);
    } catch(e) { if (window.AndroidBridge) AndroidBridge.fail(String(e)); }
  }
  try {
    katex.render($tex, document.getElementById('m'), {
      displayMode: $displayJs,
      throwOnError: false,
      errorColor: '#e06c75',
      strict: 'ignore',
      trust: false
    });
  } catch(e) {
    if (window.AndroidBridge) AndroidBridge.fail(String(e));
    return;
  }
  report();
  if (document.fonts && document.fonts.ready) {
    document.fonts.ready.then(function(){ setTimeout(function(){ if (reported) report(); }, 0); });
  }
})();
</script></body></html>"""
}

private fun mermaidHtml(source: String, dark: Boolean, textColor: Color): String {
    val src = JSONObject.quote(source)
    val theme = if (dark) "dark" else "default"
    val color = htmlColor(textColor)
    return """<!DOCTYPE html><html><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1,user-scalable=no">
<style>
html,body{margin:0;padding:0;background:transparent;overflow:hidden;color:$color;}
#c{width:100%;}
#c svg{display:block;max-width:100%;height:auto;margin:0 auto;}
</style>
<script src="file:///android_asset/mermaid/mermaid.min.js"></script>
</head><body><div id="c"></div><script>
(function(){
  var lastH = 0;
  function report(){
    try {
      var svg = document.querySelector('#c svg');
      if (!svg) return;
      var r = svg.getBoundingClientRect();
      var h = Math.ceil(r.height) + 2;
      if (Math.abs(h - lastH) < 1) return;
      lastH = h;
      var w = Math.ceil(document.documentElement.clientWidth || window.innerWidth || 360);
      if (window.AndroidBridge) AndroidBridge.size(w, h);
    } catch(e) { if (window.AndroidBridge) AndroidBridge.fail(String(e)); }
  }
  (async function(){
    try {
      mermaid.initialize({
        startOnLoad: false,
        securityLevel: 'strict',
        theme: '$theme',
        fontFamily: 'sans-serif',
        suppressErrorRendering: true
      });
      var out = await mermaid.render('conduit-diagram', $src);
      var c = document.getElementById('c');
      c.innerHTML = out.svg;
      if (out.bindFunctions) { try { out.bindFunctions(c); } catch(e) {} }
      report();
      if (window.ResizeObserver) {
        new ResizeObserver(function(){ setTimeout(report, 30); }).observe(c);
      }
      window.addEventListener('resize', function(){ setTimeout(report, 30); });
      setTimeout(report, 100);
      setTimeout(report, 400);
    } catch (e) {
      if (window.AndroidBridge) AndroidBridge.fail(String((e && e.message) || e));
    }
  })();
})();
</script></body></html>"""
}
