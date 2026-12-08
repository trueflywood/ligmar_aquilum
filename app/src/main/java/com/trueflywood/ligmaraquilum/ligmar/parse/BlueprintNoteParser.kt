package com.trueflywood.ligmaraquilum.ligmar.parse

import com.trueflywood.ligmaraquilum.ligmar.advice.BlueprintRef

/** Разбор заметки чертежа из `Библиотека/` (закрыт / открыт). */
object BlueprintNoteParser {
    fun parse(markdown: String, notePath: String): BlueprintRef {
        val cleaned = MarkdownTables.stripHtmlComments(markdown)
        val basename = notePath.substringAfterLast('/').removeSuffix(".md")
        val title = Regex("""^#\s+(.+)$""", RegexOption.MULTILINE)
            .find(cleaned)
            ?.groupValues
            ?.get(1)
            ?.trim()
            ?.ifBlank { null }
            ?: basename

        val related = Regex(
            """(?:предмет|для|чертёж|чертеж)\s*[:\-–]\s*(.+)""",
            RegexOption.IGNORE_CASE,
        ).find(cleaned)
            ?.groupValues
            ?.get(1)
            ?.lineSequence()
            ?.first()
            ?.let { MarkdownTables.normalizeCell(it) }
            ?.ifBlank { null }

        val lower = cleaned.lowercase()
        val closed = lower.contains("статус") && (
            lower.contains("закрыт") ||
                lower.contains("готов") ||
                lower.contains("собран") ||
                lower.contains("[x]")
            ) ||
            Regex("""закрыт\s*[:\-–]?\s*(да|yes|true|\+|✓|✔)""", RegexOption.IGNORE_CASE)
                .containsMatchIn(cleaned) ||
            Regex("""\[x\]\s*закрыт""", RegexOption.IGNORE_CASE).containsMatchIn(cleaned)

        return BlueprintRef(
            name = title,
            notePath = notePath,
            closed = closed,
            relatedItemHint = related ?: stripBlueprintPrefix(basename),
        )
    }

    private fun stripBlueprintPrefix(name: String): String =
        name.removePrefix("Чертёж:").removePrefix("Чертеж:")
            .removePrefix("чертёж:").removePrefix("чертеж:")
            .trim()
}
