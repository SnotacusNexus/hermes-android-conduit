package app.hermesconduit.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle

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
