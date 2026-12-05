package com.trueflywood.ligmaraquilum.ligmar.parse

/**
 * Утилиты разбора markdown: комментарии, wiki-ссылки, таблицы.
 */
object MarkdownTables {
    private val htmlComment = Regex("""<!--.*?-->""", setOf(RegexOption.DOT_MATCHES_ALL))
    private val wikiLink = Regex("""\[\[([^|\]]+)(?:\|([^\]]+))?]]""")
    private val heading = Regex("""^(#{1,6})\s+(.+?)\s*$""")

    fun stripHtmlComments(markdown: String): String =
        htmlComment.replace(markdown, "")

    /** `[[Путь/Имя|подпись]]` / `[[Имя]]` → отображаемое имя. */
    fun unwrapWikiLinks(text: String): String =
        wikiLink.replace(text) { match ->
            val target = match.groupValues[1].trim()
            val alias = match.groupValues[2].trim()
            when {
                alias.isNotEmpty() -> alias
                else -> target.substringAfterLast('/').trim()
            }
        }

    fun normalizeCell(raw: String): String =
        unwrapWikiLinks(raw.trim())
            .replace(Regex("""\s+"""), " ")
            .trim()

    data class MdTable(
        val headers: List<String>,
        val rows: List<List<String>>,
    ) {
        fun columnIndex(vararg aliases: String): Int {
            val lowered = headers.map { it.lowercase() }
            for (alias in aliases) {
                val a = alias.lowercase()
                val exact = lowered.indexOfFirst { it == a }
                if (exact >= 0) return exact
                val partial = lowered.indexOfFirst { it.contains(a) }
                if (partial >= 0) return partial
            }
            return -1
        }

        fun cell(row: List<String>, index: Int): String =
            row.getOrNull(index)?.let { normalizeCell(it) }.orEmpty()
    }

    data class Section(
        val title: String,
        val level: Int,
        val body: String,
    )

    fun splitSections(markdown: String): List<Section> {
        val cleaned = stripHtmlComments(markdown)
        val lines = cleaned.lines()
        val sections = mutableListOf<Section>()
        var currentTitle = ""
        var currentLevel = 0
        val buf = StringBuilder()
        fun flush() {
            if (currentTitle.isEmpty() && buf.isBlank()) return
            sections += Section(currentTitle, currentLevel, buf.toString().trim())
            buf.clear()
        }
        for (line in lines) {
            val match = heading.matchEntire(line)
            if (match != null) {
                flush()
                currentLevel = match.groupValues[1].length
                currentTitle = match.groupValues[2].trim()
            } else {
                if (buf.isNotEmpty()) buf.append('\n')
                buf.append(line)
            }
        }
        flush()
        return sections
    }

    fun findSection(markdown: String, vararg titleContains: String): Section? {
        val sections = splitSections(markdown)
        for (needle in titleContains) {
            val n = needle.lowercase()
            sections.firstOrNull { it.title.lowercase().contains(n) }?.let { return it }
        }
        return null
    }

    fun parseTables(block: String): List<MdTable> {
        val lines = stripHtmlComments(block).lines()
        val tables = mutableListOf<MdTable>()
        var i = 0
        while (i < lines.size) {
            val line = lines[i].trim()
            if (!line.startsWith("|")) {
                i++
                continue
            }
            val headerCells = splitRow(line)
            if (headerCells.isEmpty()) {
                i++
                continue
            }
            val next = lines.getOrNull(i + 1)?.trim().orEmpty()
            if (!isSeparatorRow(next)) {
                i++
                continue
            }
            i += 2
            val rows = mutableListOf<List<String>>()
            while (i < lines.size) {
                val rowLine = lines[i].trim()
                if (!rowLine.startsWith("|")) break
                if (isSeparatorRow(rowLine)) {
                    i++
                    continue
                }
                val cells = splitRow(rowLine)
                if (cells.any { it.isNotBlank() }) {
                    rows += cells
                }
                i++
            }
            tables += MdTable(
                headers = headerCells.map { normalizeCell(it) },
                rows = rows.map { row -> row.map { normalizeCell(it) } },
            )
        }
        return tables
    }

    fun firstTable(block: String): MdTable? = parseTables(block).firstOrNull()

    private fun splitRow(line: String): List<String> {
        val trimmed = line.trim().removePrefix("|").removeSuffix("|")
        // Пайп внутри [[ссылка|подпись]] не должен делить ячейку.
        val placeholders = mutableListOf<String>()
        val protected = wikiLink.replace(trimmed) { match ->
            val key = "\u0000WIKI${placeholders.size}\u0000"
            placeholders += match.value
            key
        }
        return protected.split("|").map { cell ->
            var restored = cell.trim()
            placeholders.forEachIndexed { index, original ->
                restored = restored.replace("\u0000WIKI$index\u0000", original)
            }
            restored
        }
    }

    private fun isSeparatorRow(line: String): Boolean {
        if (!line.startsWith("|")) return false
        val body = line.trim().removePrefix("|").removeSuffix("|")
        if (body.isBlank()) return false
        return body.split("|").all { cell ->
            val c = cell.trim()
            c.isNotEmpty() && c.all { it == '-' || it == ':' || it == ' ' }
        }
    }

    fun parseIntLoose(raw: String?): Int? {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return null
        Regex("""[+-]?\d+""").find(text)?.value?.toIntOrNull()?.let { return it }
        return null
    }
}
