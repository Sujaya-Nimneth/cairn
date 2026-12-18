package com.cairn.notes.domain.policy

/**
 * Turns Markdown source into a clean single-paragraph card preview. This is a
 * preview, not a renderer: the editor always shows the raw Markdown and the
 * export preserves it byte-for-byte.
 */
object MarkdownPreview {

    private val heading = Regex("^#{1,6}\\s+")
    private val bullet = Regex("^[-*+]\\s+")
    private val ordered = Regex("^\\d+[.)]\\s+")
    private val quote = Regex("^>\\s?")
    private val image = Regex("!\\[([^]]*)]\\([^)]*\\)")
    private val link = Regex("\\[([^]]+)]\\([^)]*\\)")
    private val bold = Regex("\\*\\*(.+?)\\*\\*")
    private val boldAlt = Regex("__(.+?)__")
    private val strike = Regex("~~(.+?)~~")
    private val code = Regex("`([^`]+)`")
    private val italic = Regex("\\*(.+?)\\*")
    private val italicAlt = Regex("(?<!\\w)_([^_]+)_(?!\\w)")
    private val whitespace = Regex("\\s+")

    fun render(source: String, maxChars: Int = 600): String {
        if (source.isBlank() || maxChars <= 0) return ""
        val budget = maxChars + 64
        val lineBudget = maxOf(budget * 4, 2_048)
        val out = StringBuilder(minOf(source.length, budget))
        for (rawLine in source.lineSequence()) {
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty()) continue
            val boundedLine = if (trimmed.length > lineBudget) trimmed.take(lineBudget) else trimmed
            val cleaned = boundedLine
                .replace(heading, "")
                .replace(bullet, "• ")
                .replace(ordered, "")
                .replace(quote, "")
                .replace(image, "$1")
                .replace(link, "$1")
                .replace(bold, "$1")
                .replace(boldAlt, "$1")
                .replace(strike, "$1")
                .replace(code, "$1")
                .replace(italic, "$1")
                .replace(italicAlt, "$1")
                .replace(whitespace, " ")
                .trim()
            if (cleaned.isEmpty()) continue
            if (out.isNotEmpty()) out.append(' ')
            out.append(cleaned)
            if (out.length >= budget) break
        }
        return out.toString().trim().take(maxChars)
    }
}
