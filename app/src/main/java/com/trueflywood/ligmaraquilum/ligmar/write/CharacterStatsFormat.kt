package com.trueflywood.ligmaraquilum.ligmar.write

import com.trueflywood.ligmaraquilum.ligmar.model.CharacterCard
import com.trueflywood.ligmaraquilum.ligmar.parse.CharacterCardParser

/** Поля карточки персонажа, которые можно менять со страницы характеристик. */
enum class CharacterStat(val label: String, val min: Int, val max: Int) {
    LEVEL("Уровень", 1, 999),
    STRENGTH("Сила", 0, 9999),
    AGILITY("Ловкость", 0, 9999),
    VITALITY("Живучесть", 0, 9999),
    INTELLECT("Интеллект", 0, 9999),
    ;

    fun clamp(value: Int): Int = value.coerceIn(min, max)

    fun accepts(value: Int): Boolean = value in min..max
}

/**
 * Узкая правка чисел в карточке персонажа:
 * `## Уровень: 24` и колонка «Значение» таблицы раздела «Характеристики»
 * внутри «Текущее состояние».
 */
object CharacterStatsFormat {
    sealed interface Field {
        data class Value(
            val value: Int,
            internal val line: Int,
            internal val start: Int,
            internal val end: Int,
            /** Бонус от снаряжения из той же строки таблицы. Только для показа итога. */
            val gearBonus: Int = 0,
        ) : Field
        data class Unavailable(val reason: String) : Field
    }

    data class Fields(val byStat: Map<CharacterStat, Field>) {
        fun value(stat: CharacterStat): Int? = (byStat[stat] as? Field.Value)?.value
        fun gearBonus(stat: CharacterStat): Int = (byStat[stat] as? Field.Value)?.gearBonus ?: 0
        val values: Map<CharacterStat, Int>
            get() = CharacterStat.entries.mapNotNull { stat -> value(stat)?.let { stat to it } }.toMap()
    }

    sealed interface Reading {
        data class Ok(val fields: Fields) : Reading
        data class Unsupported(val reason: String) : Reading
    }

    sealed interface Edit {
        data class Replace(val find: String, val replacement: String) : Edit
        data class Unsupported(val reason: String) : Edit
    }

    fun read(content: String, path: String): Reading {
        val all = lines(content)
        val visible = lines(maskComments(content))
        val headings = visible.indices.mapNotNull { i -> heading(visible[i].text)?.let { Heading(i, it.first, it.second) } }

        val states = headings.filter { it.title.equals("Текущее состояние", ignoreCase = true) }
        if (states.isEmpty()) return Reading.Unsupported("В карточке нет раздела «Текущее состояние».")
        if (states.size > 1) return Reading.Unsupported("В карточке несколько разделов «Текущее состояние».")
        val state = states.single()
        val stateEnd = headings.firstOrNull { it.line > state.line && it.level <= state.level }?.line ?: all.size
        val inner = headings.filter { it.line > state.line && it.line < stateEnd }

        val card = CharacterCardParser.parse(content, path)
        val fields = LinkedHashMap<CharacterStat, Field>()
        fields[CharacterStat.LEVEL] = level(all, visible, state, stateEnd, inner, card)
        fields.putAll(stats(all, visible, inner, stateEnd, card))
        if (fields.values.none { it is Field.Value }) {
            val reasons = fields.values.filterIsInstance<Field.Unavailable>().map { it.reason }.distinct()
            return Reading.Unsupported(reasons.joinToString(" "))
        }
        return Reading.Ok(Fields(fields))
    }

    fun edit(content: String, path: String, changes: Map<CharacterStat, Int>): Edit {
        if (changes.isEmpty()) return Edit.Unsupported("Нет изменений.")
        val fields = when (val reading = read(content, path)) {
            is Reading.Ok -> reading.fields
            is Reading.Unsupported -> return Edit.Unsupported(reading.reason)
        }
        val targets = changes.map { (stat, value) ->
            val field = fields.byStat[stat] as? Field.Value
                ?: return Edit.Unsupported("Поле «${stat.label}» нельзя изменить.")
            if (!stat.accepts(value)) {
                return Edit.Unsupported("«${stat.label}»: допустимо от ${stat.min} до ${stat.max}.")
            }
            field to value
        }.sortedBy { it.first.start }

        val all = lines(content)
        var from = targets.first().first.line
        val end = all[targets.last().first.line].end
        while (occurrences(content, content.substring(all[from].start, end)) != 1) {
            if (from == 0) return Edit.Unsupported("Не удалось однозначно найти изменяемые строки.")
            from--
        }
        val start = all[from].start
        val find = content.substring(start, end)
        val replacement = StringBuilder()
        var cursor = start
        for ((field, value) in targets) {
            replacement.append(content, cursor, field.start).append(value)
            cursor = field.end
        }
        replacement.append(content, cursor, end)

        val updated = content.substring(0, start) + replacement + content.substring(end)
        if (!onlyRequestedChanged(content, updated, path, changes)) {
            return Edit.Unsupported("Совет не увидит новые значения в этой карточке.")
        }
        return Edit.Replace(find, replacement.toString())
    }

    private fun onlyRequestedChanged(
        before: String,
        after: String,
        path: String,
        changes: Map<CharacterStat, Int>,
    ): Boolean {
        val old = CharacterCardParser.parse(before, path)
        val new = CharacterCardParser.parse(after, path)
        val expected = old.copy(
            level = changes[CharacterStat.LEVEL] ?: old.level,
            stats = old.stats.copy(
                lines = old.stats.lines.map { line ->
                    val change = changes.entries.firstOrNull { (stat, _) ->
                        stat != CharacterStat.LEVEL && line.name.equals(stat.label, ignoreCase = true)
                    }
                    if (change == null) line else line.copy(base = change.value)
                },
            ),
        )
        return new == expected
    }

    private fun level(
        all: List<Line>,
        visible: List<Line>,
        state: Heading,
        stateEnd: Int,
        inner: List<Heading>,
        card: CharacterCard,
    ): Field {
        val itemsStart = inner.firstOrNull { h -> ITEM_SECTIONS.any { h.title.lowercase().contains(it) } }?.line
            ?: stateEnd
        val found = (state.line + 1 until itemsStart).mapNotNull { i ->
            LEVEL.matchEntire(visible[i].text)?.let { i to it }
        }
        if (found.isEmpty()) return Field.Unavailable("В разделе «Текущее состояние» нет строки «Уровень: N».")
        if (found.size > 1) return Field.Unavailable("В разделе «Текущее состояние» несколько строк «Уровень».")
        val (index, match) = found.single()
        val digits = match.groups[1]!!
        val value = number(digits.value) ?: return Field.Unavailable("Не удалось прочитать уровень.")
        if (card.level != value) return Field.Unavailable("Совет читает уровень из другого места карточки.")
        val start = all[index].start + digits.range.first
        return Field.Value(value, index, start, start + digits.value.length)
    }

    private fun stats(
        all: List<Line>,
        visible: List<Line>,
        inner: List<Heading>,
        stateEnd: Int,
        card: CharacterCard,
    ): Map<CharacterStat, Field> {
        val statFields = CharacterStat.entries - CharacterStat.LEVEL
        fun none(reason: String): Map<CharacterStat, Field> = statFields.associateWith { Field.Unavailable(reason) }

        val sections = inner.filter { it.title.equals("Характеристики", ignoreCase = true) }
        if (sections.isEmpty()) return none("В разделе «Текущее состояние» нет подраздела «Характеристики».")
        if (sections.size > 1) return none("В карточке несколько подразделов «Характеристики».")
        val section = sections.single()
        val sectionEnd = inner.firstOrNull { it.line > section.line }?.line ?: stateEnd

        val headerIndex = (section.line + 1 until sectionEnd - 1).firstOrNull { i ->
            cells(visible[i].text) != null && cells(visible[i + 1].text)?.let(::isSeparator) == true
        } ?: return none("В подразделе «Характеристики» нет таблицы.")
        val header = cells(visible[headerIndex].text)!!.map { plain(it.text) }
        val nameCols = header.indices.filter { header[it] == "характеристика" }
        val valueCols = header.indices.filter { header[it] == "значение" }
        if (nameCols.size != 1 || valueCols.size != 1) {
            return none("В таблице «Характеристики» нужны колонки «Характеристика» и «Значение».")
        }
        val nameCol = nameCols.single()
        val valueCol = valueCols.single()
        val extra = header.filterIndexed { i, _ -> i != nameCol && i != valueCol }
        if (extra.any { !it.contains("снаряжен") && !it.contains("бонус") }) {
            return none("У таблицы «Характеристики» непривычные колонки.")
        }

        var last = headerIndex + 1
        while (last + 1 < sectionEnd && cells(visible[last + 1].text) != null) last++
        val meta = all.getOrNull(last + 1)?.text?.trim().orEmpty()
        if (meta.startsWith(TABLE_META) && MERGES.containsMatchIn(meta)) {
            return none("В таблице «Характеристики» есть объединённые ячейки.")
        }
        val rows = (headerIndex + 2..last).map { it to cells(all[it].text)!! }
        if (rows.any { (_, r) -> r.any { it.text.trim() == "^^" } }) {
            return none("В таблице «Характеристики» есть объединённые ячейки.")
        }

        return statFields.associateWith { stat ->
            val matches = rows.filter { (_, r) -> r.getOrNull(nameCol)?.text?.trim().equals(stat.label, ignoreCase = true) }
            when {
                matches.isEmpty() -> Field.Unavailable("В таблице «Характеристики» нет строки «${stat.label}».")
                matches.size > 1 -> Field.Unavailable("В таблице «Характеристики» несколько строк «${stat.label}».")
                else -> {
                    val (index, row) = matches.single()
                    val cell = row.getOrNull(valueCol)
                    val digits = cell?.text?.trim().orEmpty()
                    val value = if (row.size == header.size) number(digits) else null
                    val parsed = card.stats.byName(stat.label)
                    when {
                        cell == null || value == null ->
                            Field.Unavailable("В колонке «Значение» у «${stat.label}» не целое число.")
                        parsed?.base != value || parsed.total != null ->
                            Field.Unavailable("Совет читает «${stat.label}» из другого места карточки.")
                        else -> {
                            val offset = cell.start + cell.text.indexOf(digits)
                            val start = all[index].start + offset
                            Field.Value(value, index, start, start + digits.length, gearBonus = parsed.fromGear ?: 0)
                        }
                    }
                }
            }
        }
    }

    private fun number(text: String): Int? =
        if (DIGITS.matches(text)) text.toIntOrNull() else null

    private fun plain(text: String): String = text.trim().removeSurrounding("**").trim().lowercase()

    private data class Heading(val line: Int, val level: Int, val title: String)

    private data class Line(val start: Int, val text: String) {
        val end: Int get() = start + text.length
    }

    private data class Cell(val start: Int, val text: String)

    private fun lines(content: String): List<Line> {
        val out = ArrayList<Line>()
        var start = 0
        while (true) {
            val newline = content.indexOf('\n', start)
            val stop = if (newline < 0) content.length else newline
            out += Line(start, content.substring(start, stop).removeSuffix("\r"))
            if (newline < 0) return out
            start = newline + 1
        }
    }

    /** Комментарии заменяются пробелами той же длины, чтобы смещения не сдвигались. */
    private fun maskComments(content: String): String =
        COMMENT.replace(content) { m -> m.value.map { if (it == '\n' || it == '\r') it else ' ' }.joinToString("") }

    private fun cells(line: String): List<Cell>? {
        val trimmed = line.trim()
        if (!trimmed.startsWith("|") || !trimmed.endsWith("|") || trimmed.length < 2) return null
        if (trimmed.contains("\\|") || trimmed.contains("[[")) return null
        val first = line.indexOf('|')
        val last = line.lastIndexOf('|')
        val out = ArrayList<Cell>()
        var from = first + 1
        while (from <= last) {
            val to = line.indexOf('|', from)
            out += Cell(from, line.substring(from, to))
            from = to + 1
        }
        return out
    }

    private fun isSeparator(cells: List<Cell>): Boolean =
        cells.isNotEmpty() && cells.all { SEPARATOR.matches(it.text.trim()) }

    private fun heading(line: String): Pair<Int, String>? {
        val match = HEADING.matchEntire(line) ?: return null
        return match.groupValues[1].length to match.groupValues[2].trim().trimEnd(':').trim()
    }

    private fun occurrences(text: String, needle: String): Int {
        var count = 0
        var at = text.indexOf(needle)
        while (at >= 0) {
            count++
            if (count > 1) return count
            at = text.indexOf(needle, at + needle.length)
        }
        return count
    }

    private const val TABLE_META = "<!--q-table:"
    private val COMMENT = Regex("""<!--.*?-->""", RegexOption.DOT_MATCHES_ALL)
    private val HEADING = Regex("""^(#{1,6})\s+(.+?)\s*$""")
    private val LEVEL = Regex("""^\s*(?:#{1,6}\s+)?уровень\s*:\s*(\d+)\s*$""", RegexOption.IGNORE_CASE)
    private val DIGITS = Regex("""\d{1,6}""")
    private val SEPARATOR = Regex("""^:?-+:?$""")
    private val MERGES = Regex(""""merges"\s*:\s*\[\s*\[""")
    private val ITEM_SECTIONS = listOf("рюкзак", "инвентарь", "надетое", "экипировка", "обмундирование")
}
