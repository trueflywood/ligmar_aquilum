package com.trueflywood.ligmaraquilum.ligmar.write

import com.trueflywood.ligmaraquilum.ligmar.model.ItemQuality
import com.trueflywood.ligmaraquilum.ligmar.model.ItemRank
import com.trueflywood.ligmaraquilum.ligmar.model.ParsedItem
import com.trueflywood.ligmaraquilum.ligmar.model.ParsedRequirements
import com.trueflywood.ligmaraquilum.ligmar.model.ParsedStat
import com.trueflywood.ligmaraquilum.ligmar.model.StatKind
import java.math.BigDecimal
import java.math.RoundingMode
import kotlin.math.abs

/**
 * Markdown заметки предмета по шаблону `docs/item-notes/item-template.md`
 * и узкая вставка строки в таблицу «Варианты».
 */
object ItemNoteFormat {
    const val EMPTY_CELL = "<!--q-empty-->"
    private const val TABLE_META = "<!--q-table:"

    data class Variant(
        val quality: ItemQuality,
        val tier: ItemRank,
        val parameters: String,
        val requirements: String,
    ) {
        val qualityLabel: String get() = "${quality.displayName} ${tier.label}"
    }

    sealed interface Insertion {
        data class Row(
            val find: String,
            val replacement: String,
            val icon: String,
            val iconReused: Boolean,
            /** Параметры уже записанных строк того же качества. */
            val sameQuality: List<String>,
            val existingCount: Int,
            /** Есть ли в таблице колонка для иконки. */
            val hasIconColumn: Boolean = true,
        ) : Insertion

        data object Duplicate : Insertion
        data class Unsupported(val reason: String) : Insertion
    }

    fun variantOf(item: ParsedItem): Variant = Variant(
        quality = item.quality,
        tier = item.tier,
        parameters = parameters(item),
        requirements = requirements(item.requirements),
    )

    fun parameters(item: ParsedItem): String {
        val parts = ArrayList<String>()
        item.enchant?.takeIf { it > 0 }?.let { parts += "Заточка: +$it" }
        item.power?.let { parts += "Мощь: $it" }
        item.stats.mapNotNullTo(parts) { stat(it) }
        val sockets = item.gemSockets.empty
        if (sockets == 1) parts += "◆ Пустая ячейка"
        if (sockets > 1) parts += "${List(sockets) { "◆" }.joinToString(" ")} Пустые ячейки"
        return cell(parts.joinToString(", "))
    }

    private fun stat(stat: ParsedStat): String? {
        val label = stat.label.trim().replaceFirstChar { it.uppercaseChar() }
        if (label.isEmpty()) return null
        val unit = stat.unit.orEmpty()
        val range = if (stat.rangeMin != null && stat.rangeMax != null) {
            " [${number(stat.rangeMin)}-${number(stat.rangeMax)}]"
        } else {
            ""
        }
        val bonus = stat.bonus?.let { " +${number(it)}" }.orEmpty()
        if (stat.min != null && stat.max != null) {
            return "$label: ${number(stat.min)}-${number(stat.max)}$unit$bonus"
        }
        val value = stat.value ?: return null
        if (stat.kind == StatKind.AFFIX) {
            val sign = if (value < 0) "-" else "+"
            return "$sign${number(abs(value))}$unit $label$bonus$range"
        }
        return "$label: ${number(value)}$unit$bonus$range"
    }

    fun requirements(req: ParsedRequirements): String {
        val parts = listOfNotNull(
            req.world?.takeIf { it != ItemRank.UNKNOWN }?.let { "Мир: ${it.label}" },
            req.level?.let { "Уровень: $it" },
            req.strength?.let { "Сила: $it" },
            req.agility?.let { "Ловкость: $it" },
            req.intellect?.let { "Интеллект: $it" },
            req.classes.filter { it.isNotBlank() }.takeIf { it.isNotEmpty() }
                ?.let { "Класс: ${it.joinToString("/")}" },
            req.healthPowder?.let { "Порошок здоровья: $it" },
            req.manaPowder?.let { "Порошок маны: $it" },
        )
        return cell(parts.joinToString(", "))
    }

    private fun number(value: Double): String =
        BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()

    /** Одна и та же иконка для одного качества: без заточки в имени. */
    fun iconFor(name: String, variant: Variant): String {
        val slug = name.lowercase()
            .replace(Regex("""[^\p{L}\p{N}]+"""), "-")
            .trim('-')
        val quality = variant.quality.displayName.lowercase()
        return "![[$slug-$quality-${variant.tier.label.lowercase()}.png]]"
    }

    fun newNote(name: String, slotFolder: String, variant: Variant): String {
        val icon = iconFor(name, variant)
        return listOf(
            "---",
            "name: ${yaml(name)}",
            "category: ${yaml(slotFolder.lowercase())}",
            "---",
            "",
            "# $name",
            "",
            icon,
            "",
            "## Слот",
            "[[$slotFolder]]",
            "",
            "## Варианты",
            "| Изображение | Качество | Параметры | Требования |",
            "| --- | --- | --- | --- |",
            row(listOf(icon, variant.qualityLabel, variant.parameters, variant.requirements)),
            row(List(4) { EMPTY_CELL }),
            """<!--q-table:{"merges":[],"rows":[40,40],"cols":[131,99,210,130]}-->""",
            "",
        ).joinToString("\n")
    }

    private fun yaml(value: String): String {
        val plain = Regex("""^[\p{L}\p{N}][\p{L}\p{N} ()'.,-]*$""").matches(value)
        if (plain) return value
        return "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
    }

    private fun cell(value: String): String =
        value.replace('|', '/')
            .replace("<!--", "")
            .replace("-->", "")
            .replace(Regex("""\s+"""), " ")
            .trim()

    private fun row(cells: List<String>): String =
        "| " + cells.joinToString(" | ") { it.ifBlank { EMPTY_CELL } } + " |"

    private data class Line(val start: Int, val text: String) {
        val end: Int get() = start + text.length
    }

    private fun lines(content: String): List<Line> {
        val out = ArrayList<Line>()
        var start = 0
        while (start <= content.length) {
            val newline = content.indexOf('\n', start)
            val stop = if (newline < 0) content.length else newline
            val raw = content.substring(start, stop)
            out += Line(start, raw.removeSuffix("\r"))
            if (newline < 0) break
            start = newline + 1
        }
        return out
    }

    private fun cells(line: String): List<String>? {
        val trimmed = line.trim()
        if (trimmed.startsWith(TABLE_META) || !trimmed.contains('|')) return null
        var body = trimmed.removePrefix("|")
        if (body.endsWith("|") && !body.endsWith("\\|")) body = body.dropLast(1)
        val out = ArrayList<String>()
        val current = StringBuilder()
        var previous = ' '
        for (ch in body) {
            if (ch == '|' && previous != '\\') {
                out += current.toString().trim()
                current.clear()
            } else {
                current.append(ch)
            }
            previous = ch
        }
        if (out.isEmpty() && !trimmed.startsWith("|")) return null
        out += current.toString().trim()
        return out
    }

    private fun isSeparator(cells: List<String>): Boolean =
        cells.isNotEmpty() && cells.all { SEPARATOR.matches(it) }

    private fun isEmptyCell(value: String): Boolean = value.isBlank() || value == EMPTY_CELL

    private fun heading(line: String): Pair<Int, String>? {
        val match = HEADING.matchEntire(line.trim()) ?: return null
        return match.groupValues[1].length to match.groupValues[2].trim().trimEnd('#').trim()
    }

    fun insertVariant(content: String, name: String, variant: Variant): Insertion {
        val all = lines(content)
        val sections = all.indices.filter { i ->
            heading(all[i].text)?.second?.equals("Варианты", ignoreCase = true) == true
        }
        if (sections.isEmpty()) {
            return Insertion.Unsupported("В заметке нет раздела «Варианты».")
        }
        if (sections.size > 1) {
            return Insertion.Unsupported("В заметке несколько разделов «Варианты».")
        }
        val section = sections.single()
        val level = heading(all[section].text)!!.first
        val sectionEnd = (section + 1 until all.size).firstOrNull { i ->
            val next = heading(all[i].text)
            next != null && next.first <= level
        } ?: all.size

        val headerIndex = (section + 1 until sectionEnd - 1).firstOrNull { i ->
            cells(all[i].text) != null && cells(all[i + 1].text)?.let(::isSeparator) == true
        } ?: return Insertion.Unsupported("В разделе «Варианты» нет таблицы.")

        val header = cells(all[headerIndex].text)!!.map { it.lowercase() }
        val imageCol = header.indexOfFirst { it.startsWith("изображ") || it.startsWith("иконк") }
        val qualityCol = header.indexOfFirst { it.startsWith("качеств") || it.startsWith("редкост") }
        val paramsCol = header.indexOfFirst { it.startsWith("параметр") || it.startsWith("характеристик") }
        val reqCol = header.indexOfFirst { it.startsWith("требован") }
        if (qualityCol < 0 || paramsCol < 0) {
            return Insertion.Unsupported("В таблице «Варианты» нет колонок «Качество» и «Параметры».")
        }
        val known = setOf(imageCol, qualityCol, paramsCol, reqCol)
        if (header.indices.any { it !in known }) {
            return Insertion.Unsupported("У таблицы «Варианты» непривычные колонки.")
        }

        var last = headerIndex + 1
        while (last + 1 < sectionEnd && cells(all[last + 1].text) != null) last++

        val meta = all.getOrNull(last + 1)?.text?.trim().orEmpty()
        if (meta.startsWith(TABLE_META) && MERGES.containsMatchIn(meta)) {
            return Insertion.Unsupported("В таблице «Варианты» есть объединённые ячейки.")
        }

        val rows = (headerIndex + 2..last).map { it to cells(all[it].text)!! }
        if (rows.any { (_, r) -> r.any { it == "^^" } }) {
            return Insertion.Unsupported("В таблице «Варианты» есть объединённые ячейки.")
        }

        val wanted = canonicalParameters(variant.parameters)
        var reusedIcon: String? = null
        val sameQuality = ArrayList<String>()
        for ((_, r) in rows) {
            val qualityCell = r.getOrElse(qualityCol) { "" }
            if (ItemQuality.parse(qualityCell) != variant.quality || ItemRank.parse(qualityCell) != variant.tier) {
                continue
            }
            val existing = r.getOrElse(paramsCol) { "" }
            if (canonicalParameters(existing) == wanted) {
                return Insertion.Duplicate
            }
            sameQuality += if (isEmptyCell(existing)) "" else existing
            if (reusedIcon == null && imageCol >= 0) {
                val image = r.getOrElse(imageCol) { "" }
                if (!isEmptyCell(image)) reusedIcon = image
            }
        }

        val icon = reusedIcon ?: iconFor(name, variant)
        val newRow = row(
            header.indices.map { col ->
                when (col) {
                    imageCol -> icon
                    qualityCol -> variant.qualityLabel
                    paramsCol -> variant.parameters
                    reqCol -> variant.requirements
                    else -> EMPTY_CELL
                }
            },
        )

        var anchor = last
        while (anchor > headerIndex + 1 && cells(all[anchor].text)!!.all(::isEmptyCell)) anchor--

        val eol = if (content.startsWith("\r\n", all[anchor].end) || content.contains("\r\n")) "\r\n" else "\n"
        var from = anchor
        while (true) {
            val find = content.substring(all[from].start, all[anchor].end)
            if (occurrences(content, find) == 1) {
                return Insertion.Row(
                    find = find,
                    replacement = find + eol + newRow,
                    icon = icon,
                    iconReused = reusedIcon != null,
                    sameQuality = sameQuality,
                    existingCount = rows.count { (_, r) -> !r.all(::isEmptyCell) },
                    hasIconColumn = imageCol >= 0,
                )
            }
            if (from == 0) return Insertion.Unsupported("Не удалось однозначно найти таблицу «Варианты».")
            from--
        }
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

    /** Сравнение параметров без учёта порядка и оформления. */
    internal fun canonicalParameters(raw: String): List<String> {
        if (isEmptyCell(raw.trim())) return emptyList()
        return raw.replace(BREAK, ",")
            .split(Regex(""",(?!\d)|;"""))
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .map(::canonicalParameter)
            .sorted()
    }

    private fun canonicalParameter(raw: String): String {
        var text = raw.lowercase().replace('ё', 'е').replace('−', '-')
            .replace(Regex("""\s+"""), " ").trim()
        if (text.contains('◆') || text.contains('◇')) {
            return "sockets:" + text.count { it == '◆' || it == '◇' }
        }
        ENCHANT.matchEntire(text)?.let { return "enchant:${it.groupValues[1]}" }
        POWER.matchEntire(text)?.let { return "power:${it.groupValues[1]}" }

        var range = ""
        RANGE.find(text)?.let { match ->
            range = "[${match.groupValues[1]}-${match.groupValues[2]}]"
            text = text.removeRange(match.range).trim()
        }

        LABELED.matchEntire(text)?.let { match ->
            return "${label(match.groupValues[1])}=${value(match.groupValues[2])}$range"
        }
        VALUE_FIRST.matchEntire(text)?.let { match ->
            return "${label(match.groupValues[2])}=${value(match.groupValues[1])}$range"
        }
        return text + range
    }

    private fun label(raw: String): String {
        val folded = raw.replace(Regex("""[^\p{L}\p{N}]+"""), " ").trim()
        return if (folded == "мощь предмета") "мощь" else folded
    }

    private fun value(raw: String): String =
        raw.replace(Regex("""\s*[-–—]\s*(?=\d)"""), "-")
            .replace(Regex("""\s+"""), "")
            .replace(',', '.')
            .replace("удар/с", "")

    private val HEADING = Regex("""^(#{1,6})\s+(.+)$""")
    private val SEPARATOR = Regex("""^:?-+:?$""")
    private val MERGES = Regex(""""merges"\s*:\s*\[\s*\[""")
    private val BREAK = Regex("""(?i)<br\s*/?>""")
    private val ENCHANT = Regex("""^заточка\s*:?\s*\+?(\d+)$""")
    private val POWER = Regex("""^мощь(?: предмета)?\s*:?\s*(\d+)$""")
    private val RANGE = Regex("""\[\s*(\d+(?:[.,]\d+)?)\s*[-–—]\s*(\d+(?:[.,]\d+)?)\s*\]""")
    private val LABELED = Regex("""^(\p{L}[^:]*?)\s*:\s*([+\-]?\d.*)$""")
    private val VALUE_FIRST = Regex("""^([+\-]?\d+(?:[.,]\d+)?(?:\s*[-–—]\s*\d+(?:[.,]\d+)?)?%?)\s*(\p{L}.*)$""")
}
