package com.daymark.app.presentation.update

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * Lightweight, zero-dependency formatter for GitHub Release Markdown notes.
 * Safely strips Markdown syntax (`##`, `**`, `*`, backticks, list prefixes) so raw
 * formatting markers never appear in Daymark's update dialogs.
 */
object ReleaseNotesFormatter {

    private val headingRegex = Regex("""^#{1,6}\s*(.+)$""")
    private val bulletRegex = Regex("""^[-*+]\s+(.+)$""")
    private val numberedRegex = Regex("""^(\d+)\.\s+(.+)$""")
    private val horizontalRuleRegex = Regex("""^(?:-{3,}|\*{3,}|_{3,})$""")
    private val blockquoteRegex = Regex("""^>\s?(.*)$""")
    private val inlineTokenRegex = Regex("""\*\*(.+?)\*\*|__(.+?)__|`([^`]+)`|\*(?!\s)(.+?)(?<!\s)\*|_(?!\s)(.+?)(?<!\s)_""")
    private val linkRegex = Regex("""\[([^\]]+)\]\(([^)]+)\)""")

    fun formatAsAnnotatedString(
        rawMarkdown: String,
        monoFontFamily: FontFamily? = null,
    ): AnnotatedString {
        val cleaned = rawMarkdown.replace("\r\n", "\n").trim()
        if (cleaned.isEmpty()) return AnnotatedString("")

        return buildAnnotatedString {
            val lines = cleaned.lines()
            var emittedAny = false
            lines.forEach { originalLine ->
                val trimmed = originalLine.trim()
                if (trimmed.isEmpty()) {
                    if (emittedAny && !toAnnotatedString().text.endsWith("\n\n")) {
                        append("\n")
                    }
                    return@forEach
                }

                if (horizontalRuleRegex.matches(trimmed)) {
                    if (emittedAny && !toAnnotatedString().text.endsWith("\n\n")) {
                        append("\n")
                    }
                    return@forEach
                }

                if (emittedAny) append("\n")
                emittedAny = true

                val headingMatch = headingRegex.matchEntire(trimmed)
                val bulletMatch = bulletRegex.matchEntire(trimmed)
                val numberedMatch = numberedRegex.matchEntire(trimmed)
                val quoteMatch = blockquoteRegex.matchEntire(trimmed)

                when {
                    headingMatch != null -> {
                        val content = stripMarkdownLinks(headingMatch.groupValues[1].trim())
                        val start = length
                        appendInlineFormatted(content, monoFontFamily)
                        addStyle(
                            SpanStyle(
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                            ),
                            start = start,
                            end = length,
                        )
                    }

                    bulletMatch != null -> {
                        val content = stripMarkdownLinks(bulletMatch.groupValues[1].trim())
                        append("• ")
                        appendInlineFormatted(content, monoFontFamily)
                    }

                    numberedMatch != null -> {
                        val number = numberedMatch.groupValues[1]
                        val content = stripMarkdownLinks(numberedMatch.groupValues[2].trim())
                        val numStart = length
                        append("$number. ")
                        addStyle(SpanStyle(fontWeight = FontWeight.SemiBold), numStart, length)
                        appendInlineFormatted(content, monoFontFamily)
                    }

                    quoteMatch != null -> {
                        val content = stripMarkdownLinks(quoteMatch.groupValues[1].trim())
                        if (content.isNotEmpty()) {
                            val start = length
                            appendInlineFormatted(content, monoFontFamily)
                            addStyle(SpanStyle(fontStyle = FontStyle.Italic), start, length)
                        }
                    }

                    else -> {
                        val content = stripMarkdownLinks(trimmed)
                        appendInlineFormatted(content, monoFontFamily)
                    }
                }
            }
        }
    }

    fun formatAsSummary(
        rawMarkdown: String,
        maxLines: Int = 6,
        monoFontFamily: FontFamily? = null,
    ): AnnotatedString {
        val cleaned = rawMarkdown.replace("\r\n", "\n").trim()
        if (cleaned.isEmpty()) return AnnotatedString("")

        val keptLines = cleaned.lines()
            .map { it.trim() }
            .filter { it.isNotBlank() && !horizontalRuleRegex.matches(it) }
            .take(maxLines)
            .joinToString("\n")

        return formatAsAnnotatedString(keptLines, monoFontFamily)
    }

    fun formatAsPlainText(rawMarkdown: String): String =
        formatAsAnnotatedString(rawMarkdown).text

    private fun stripMarkdownLinks(line: String): String =
        linkRegex.replace(line) { match -> match.groupValues[1] }

    private fun AnnotatedString.Builder.appendInlineFormatted(
        text: String,
        monoFontFamily: FontFamily?,
    ) {
        var cursor = 0
        inlineTokenRegex.findAll(text).forEach { match ->
            if (match.range.first > cursor) {
                append(sanitizeStrayMarkers(text.substring(cursor, match.range.first)))
            }
            val boldStars = match.groupValues[1]
            val boldUnderscores = match.groupValues[2]
            val inlineCode = match.groupValues[3]
            val italicStar = match.groupValues[4]
            val italicUnderscore = match.groupValues[5]

            val start = length
            when {
                boldStars.isNotEmpty() -> {
                    append(boldStars)
                    addStyle(SpanStyle(fontWeight = FontWeight.SemiBold), start, length)
                }

                boldUnderscores.isNotEmpty() -> {
                    append(boldUnderscores)
                    addStyle(SpanStyle(fontWeight = FontWeight.SemiBold), start, length)
                }

                inlineCode.isNotEmpty() -> {
                    append(inlineCode)
                    if (monoFontFamily != null) {
                        addStyle(SpanStyle(fontFamily = monoFontFamily), start, length)
                    }
                }

                italicStar.isNotEmpty() -> {
                    append(italicStar)
                    addStyle(SpanStyle(fontStyle = FontStyle.Italic), start, length)
                }

                italicUnderscore.isNotEmpty() -> {
                    append(italicUnderscore)
                    addStyle(SpanStyle(fontStyle = FontStyle.Italic), start, length)
                }
            }
            cursor = match.range.last + 1
        }
        if (cursor < text.length) {
            append(sanitizeStrayMarkers(text.substring(cursor)))
        }
    }

    private fun sanitizeStrayMarkers(segment: String): String =
        segment
            .replace("**", "")
            .replace("__", "")
            .replace("`", "")
}
