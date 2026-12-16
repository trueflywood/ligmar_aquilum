package com.trueflywood.ligmaraquilum.ligmar.parse

import com.trueflywood.ligmaraquilum.ligmar.advice.BlueprintRef

/** Разбор заметки чертежа из `Библиотека/` (закрыт / открыт + записанные аффиксы). */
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
        // Не считаем любой `[x]` в чекбоксах аффиксов признаком «закрыт».
        val statusLineClosed = cleaned.lineSequence().any { line ->
            val l = line.lowercase()
            l.contains("статус") && (
                l.contains("закрыт") ||
                    l.contains("готов") ||
                    l.contains("собран") ||
                    Regex("""\[x\]""").containsMatchIn(l)
                )
        }
        val closed = statusLineClosed ||
            Regex("""закрыт\s*[:\-–]?\s*(да|yes|true|\+|✓|✔)""", RegexOption.IGNORE_CASE)
                .containsMatchIn(cleaned) ||
            Regex("""\[x\]\s*закрыт""", RegexOption.IGNORE_CASE).containsMatchIn(cleaned)

        return BlueprintRef(
            name = title,
            notePath = notePath,
            closed = closed,
            relatedItemHint = related ?: stripBlueprintPrefix(basename),
            recordedAffixes = parseRecordedAffixes(cleaned),
        )
    }

    /**
     * Аффиксы, уже отмеченные в чертеже:
     * чекбоксы `- [x] Сопротивление`, списки под «Аффиксы», строки `+N Ярлык`.
     */
    internal fun parseRecordedAffixes(markdown: String): List<String> {
        val out = LinkedHashSet<String>()
        var inAffixSection = false
        for (raw in markdown.lineSequence()) {
            val line = raw.trim()
            if (line.isEmpty()) {
                if (inAffixSection) inAffixSection = false
                continue
            }
            val heading = line.removePrefix("#").trim().lowercase()
            if (heading.startsWith("аффикс") || heading.startsWith("affix")) {
                inAffixSection = true
                continue
            }
            if (line.startsWith("#")) {
                inAffixSection = false
                continue
            }

            val checkbox = CHECKBOX_AFFIX.find(line)
            if (checkbox != null) {
                normalizeAffixLabel(checkbox.groupValues[1])?.let { out += it }
                continue
            }
            val plus = PLUS_AFFIX.find(line)
            if (plus != null) {
                normalizeAffixLabel(plus.groupValues[1])?.let { out += it }
                continue
            }
            if (inAffixSection) {
                val bullet = line.removePrefix("-").removePrefix("*").trim()
                    .removePrefix("[ ]").removePrefix("[x]").removePrefix("[X]").trim()
                normalizeAffixLabel(bullet)?.let { out += it }
            }
        }
        return out.toList()
    }

    private fun normalizeAffixLabel(raw: String): String? {
        var s = MarkdownTables.normalizeCell(raw)
            .substringBefore('[')
            .substringBefore('(')
            .trim()
            .trimEnd(':', '—', '-', '–')
            .trim()
        if (s.isEmpty()) return null
        // Срезаем ведущий +N / −N, если осталось.
        s = PLUS_PREFIX.replace(s, "").trim()
        if (s.isEmpty()) return null
        if (s.equals("аффиксы", ignoreCase = true) || s.equals("affixes", ignoreCase = true)) {
            return null
        }
        return s
    }

    private fun stripBlueprintPrefix(name: String): String =
        name.removePrefix("Чертёж:").removePrefix("Чертеж:")
            .removePrefix("чертёж:").removePrefix("чертеж:")
            .trim()

    private val CHECKBOX_AFFIX = Regex(
        """^[-*]\s*\[(?:x|X| |_)\]\s*(.+)$""",
    )
    private val PLUS_AFFIX = Regex(
        """^[+\-−]?\d+[.,]?\d*\s*%?\s+(.+?)(?:\s*[\[(].*)?$""",
    )
    private val PLUS_PREFIX = Regex("""^[+\-−]?\d+[.,]?\d*\s*%?\s+""")
}
