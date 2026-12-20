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

    private val headingRegex = Regex("""^#{1,6}\s+(.+)$""")
    private val bulletRegex = Regex("""^[-*+]\s+(.+)$""")
    private val inlineTokenRegex = Regex("""\*\*(.+?)\*\*|__(.+?)__|`([^`]+)`|\*(?!\s)(.+?)(?<!\s)\*""")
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

                if (emittedAny) append("\n")
                emittedAny = true

                val headingMatch = headingRegex.matchEntire(trimmed)
                val bulletMatch = bulletRegex.matchEntire(trimmed)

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
        maxLines: Int = 4,
        monoFontFamily: FontFamily? = null,
    ): AnnotatedString {
        val full = formatAsAnnotatedString(rawMarkdown, monoFontFamily)
        if (full.text.isBlank()) return full
        val lines = full.text.lines()
            .map { it.trimEnd() }
            .filter { it.isNotBlank() }
        if (lines.size <= maxLines) {
            return formatAsAnnotatedString(
                rawMarkdown.replace("\r\n", "\n")
                    .lines()
                    .filter { it.isNotBlank() }
                    .take(maxLines)
                    .joinToString("\n"),
                monoFontFamily,
            )
        }
        return formatAsAnnotatedString(
            rawMarkdown.replace("\r\n", "\n")
                .lines()
                .filter { it.isNotBlank() }
                .take(maxLines)
                .joinToString("\n"),
            monoFontFamily,
        )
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
                append(text.substring(cursor, match.range.first))
            }
            val boldStars = match.groupValues[1]
            val boldUnderscores = match.groupValues[2]
            val inlineCode = match.groupValues[3]
            val italic = match.groupValues[4]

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

                italic.isNotEmpty() -> {
                    append(italic)
                    addStyle(SpanStyle(fontStyle = FontStyle.Italic), start, length)
                }
            }
            cursor = match.range.last + 1
        }
        if (cursor < text.length) {
            append(text.substring(cursor))
        }
    }
}
