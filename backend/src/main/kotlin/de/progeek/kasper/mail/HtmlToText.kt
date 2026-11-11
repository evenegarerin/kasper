package de.progeek.kasper.mail

internal object HtmlToText {

    private val IGNORED_BLOCKS = Regex("<(head|style|script)\\b[^>]*>.*?</\\1\\s*>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val COMMENTS = Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL)
    private val DOCTYPE = Regex("<!DOCTYPE[^>]*>", RegexOption.IGNORE_CASE)
    private val LINK = Regex("<a\\b([^>]*)>(.*?)</a\\s*>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val HREF = Regex("\\bhref\\s*=\\s*\"([^\"]*)\"", RegexOption.IGNORE_CASE)
    private val LINE_BREAK = Regex("<br\\b[^>]*>", RegexOption.IGNORE_CASE)
    private val PARAGRAPH_TAG = Regex("</?(p|tr|table|h[1-6]|ul|ol|body)\\b[^>]*>", RegexOption.IGNORE_CASE)
    private val LINE_TAG = Regex("</?(div|li)\\b[^>]*>", RegexOption.IGNORE_CASE)
    private val CELL_TAG = Regex("</?(td|th)\\b[^>]*>", RegexOption.IGNORE_CASE)
    private val ANY_TAG = Regex("<[^>]+>")
    private val ENTITY = Regex("&(#[0-9]+|#[xX][0-9a-fA-F]+|[a-zA-Z]+);")
    private val SOURCE_WHITESPACE = Regex("\\s+")
    private val HORIZONTAL_SPACE = Regex("[ \\t\\u00A0]+")
    private val EXTRA_BLANK_LINES = Regex("\n{3,}")

    private val NAMED_ENTITIES = mapOf("amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'", "nbsp" to "\u00A0")

    fun convert(html: String): String {
        val text = html
            .replace(IGNORED_BLOCKS, "")
            .replace(COMMENTS, "")
            .replace(DOCTYPE, "")
            .replace(SOURCE_WHITESPACE, " ")
            .replace(LINK) { match -> linkText(match.groupValues[1], match.groupValues[2]) }
            .replace(LINE_BREAK, "\n")
            .replace(PARAGRAPH_TAG, "\n\n")
            .replace(LINE_TAG, "\n")
            .replace(CELL_TAG, " ")
            .replace(ANY_TAG, "")
            .let(::decodeEntities)
        return text.lines()
            .joinToString("\n") { line -> line.replace(HORIZONTAL_SPACE, " ").trim() }
            .replace(EXTRA_BLANK_LINES, "\n\n")
            .trim() + "\n"
    }

    private fun linkText(attributes: String, content: String): String {
        val label = content.replace(ANY_TAG, "").replace(SOURCE_WHITESPACE, " ").trim()
        val href = HREF.find(attributes)?.groupValues?.get(1)?.trim().orEmpty()
        return when {
            href.isEmpty() || href.startsWith("#") || decodeEntities(href) == decodeEntities(label) -> label
            label.isEmpty() -> href
            else -> "$label ($href)"
        }
    }

    private fun decodeEntities(text: String): String = text.replace(ENTITY) { match ->
        val entity = match.groupValues[1]
        when {
            entity.startsWith("#x", ignoreCase = true) -> entity.substring(2).toIntOrNull(16)?.let(::codePoint)
            entity.startsWith("#") -> entity.substring(1).toIntOrNull()?.let(::codePoint)
            else -> NAMED_ENTITIES[entity]
        } ?: match.value
    }

    private fun codePoint(value: Int): String? =
        if (Character.isValidCodePoint(value)) String(Character.toChars(value)) else null
}
