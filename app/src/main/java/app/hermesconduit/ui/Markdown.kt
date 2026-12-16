package app.hermesconduit.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle

/**
 * Small Markdown subset renderer for chat text: fenced code blocks, inline code, **bold**,
 * *italic*, `# headings`, - / * bullet lines and [link](url) text. Not a full CommonMark
 * parser — enough to make assistant replies readable until a richer renderer lands.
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
                    withStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = codeBg)) {
                        append(fence.toString().trimEnd('\n'))
                    }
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
                trimmed.startsWith("- ") || trimmed.startsWith("* ") -> {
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
            withStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = codeBg)) {
                append(fence.toString().trimEnd('\n'))
            }
        }
    }

private fun AnnotatedString.Builder.appendInline(text: String, codeBg: Color, linkColor: Color) {
    var i = 0
    while (i < text.length) {
        when {
            text.startsWith("**", i) -> {
                val end = text.indexOf("**", i + 2)
                if (end > 0) {
                    withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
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
                    withStyle(SpanStyle(color = linkColor)) {
                        append(text.substring(i + 1, close))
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
                        append(text.substring(i + 1, end))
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
