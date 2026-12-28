package com.trueflywood.ligmaraquilum.ligmar.inventory

import com.trueflywood.ligmaraquilum.ligmar.advice.ReviewItems
import com.trueflywood.ligmaraquilum.ligmar.model.ItemQuality
import com.trueflywood.ligmaraquilum.ligmar.model.ItemRank
import com.trueflywood.ligmaraquilum.ligmar.model.Slot
import com.trueflywood.ligmaraquilum.ligmar.parse.MarkdownTables
import com.trueflywood.ligmaraquilum.ligmar.write.ItemNoteFormat

/** Поля одного экземпляра в исходной разметке строки таблицы. */
data class ItemCells(
    val image: String,
    val link: String,
    val quality: String,
    val params: String,
    val requirements: String = InventoryFormat.EMPTY,
    val enchantOption: String = InventoryFormat.EMPTY,
) {
    val name: String get() = InventoryFormat.plain(link)
    val label: String
        get() {
            val q = InventoryFormat.plain(quality)
            return if (q.isEmpty()) name else "$name ($q)"
        }
}

internal class FormatError(message: String) : Exception(message)

/** Разбор и точечная правка таблиц инвентаря в карточках персонажей и тайнике. */
internal object InventoryFormat {
    const val EMPTY = ItemNoteFormat.EMPTY_CELL
    const val CAPACITY = 40
    val STATS = listOf("Сила", "Ловкость", "Живучесть", "Интеллект")
    val SLOTS = listOf(
        "Оружие", "Голова", "Плечи", "Грудь", "Шея", "Руки",
        "Пояс", "Ноги", "Палец", "Ступни", "Флакон здоровья", "Флакон маны",
    )
    val EQUIPPED_COLUMNS = listOf("Изображение", "Слот", "Предмет", "Качество", "Параметры")
    val BACKPACK_COLUMNS = listOf("Изображение", "Предмет", "Качество", "Параметры", "Требования")
    val STASH_COLUMNS = BACKPACK_COLUMNS + "Возможность заточки"
    private val STAT_COLUMNS = listOf("Характеристика", "Значение", "Бонус от снаряжения")

    private const val TABLE_META = "<!--q-table:"
    private val COMMENT = Regex("""<!--.*?-->""", RegexOption.DOT_MATCHES_ALL)
    private val HEADING = Regex("""^(#{1,6})\s+(.+?)\s*$""")
    private val SEPARATOR = Regex("""^:?-+:?$""")
    private val MERGES = Regex(""""merges"\s*:\s*\[\s*[^\s\]]""")
    val CAPACITY_COMMENT = Regex("""^<!--\s*Вместимость\s*:\s*(\d+)\s*/\s*(\d+)\s*-->$""", RegexOption.IGNORE_CASE)
    private val LEVEL = Regex("""^\s*(?:#{1,6}\s+)?уровень\s*:\s*(\d+)\s*$""", RegexOption.IGNORE_CASE)
    private val DIGITS = Regex("""\d{1,6}""")

    fun plain(cell: String): String = MarkdownTables.normalizeCell(MarkdownTables.stripHtmlComments(cell))

    fun isEmpty(cell: String): Boolean {
        val text = plain(cell)
        return text.isEmpty() || text == "—" || text == "-" || text == "–"
    }

    fun fold(text: String): String = plain(text).lowercase().replace('ё', 'е')

    fun row(cells: List<String>): String = "| " + cells.joinToString(" | ") { it.ifBlank { EMPTY } } + " |"

    fun emptyRow(width: Int): String = row(List(width) { EMPTY })

    fun equippedRow(slotCell: String, item: ItemCells?): String = if (item == null) {
        row(listOf(EMPTY, slotCell, "[[—]]", "—", "—"))
    } else {
        row(listOf(item.image, slotCell, item.link, item.quality, item.params))
    }

    fun backpackRow(item: ItemCells): String =
        row(listOf(item.image, item.link, item.quality, item.params, item.requirements))

    fun stashRow(item: ItemCells): String =
        row(listOf(item.image, item.link, item.quality, item.params, item.requirements, item.enchantOption))

    fun slotIndex(slot: Slot): Int = SLOTS.indexOf(ReviewItems.slotLabel(slot))

    /** Строки заметки с сохранением переводов строк. */
    class Doc(content: String) {
        val eol: String = if (content.contains("\r\n")) "\r\n" else "\n"
        val lines: MutableList<String> = content.split(eol).toMutableList()
        fun text(): String = lines.joinToString(eol)
    }

    data class Heading(val line: Int, val level: Int, val title: String)

    data class TableRow(val line: Int, val raw: String, val cells: List<String>)

    data class Table(val header: Int, val rows: List<TableRow>) {
        val last: Int get() = rows.lastOrNull()?.line ?: header + 1
    }

    fun headings(doc: Doc): List<Heading> {
        val masked = COMMENT.replace(doc.text()) { m -> m.value.map { if (it == '\n' || it == '\r') it else ' ' }.joinToString("") }
        return masked.split(doc.eol).mapIndexedNotNull { i, line ->
            HEADING.matchEntire(line)?.let { Heading(i, it.groupValues[1].length, it.groupValues[2].trim().trimEnd(':').trim()) }
        }
    }

    fun cells(line: String): List<String>? {
        val t = line.trim()
        if (t.length < 2 || !t.startsWith("|") || !t.endsWith("|")) return null
        val out = ArrayList<String>()
        val cur = StringBuilder()
        var depth = 0
        var i = 1
        val end = t.length - 1
        while (i < end) {
            val ch = t[i]
            when {
                t.startsWith("[[", i) -> { depth++; cur.append("[["); i += 2; continue }
                depth > 0 && t.startsWith("]]", i) -> { depth--; cur.append("]]"); i += 2; continue }
                ch == '\\' && i + 1 < end && t[i + 1] == '|' -> { cur.append("\\|"); i += 2; continue }
                ch == '|' && depth == 0 -> { out += cur.toString().trim(); cur.clear() }
                else -> cur.append(ch)
            }
            i++
        }
        out += cur.toString().trim()
        return out
    }

    private fun isSeparator(c: List<String>?) = c != null && c.isNotEmpty() && c.all { SEPARATOR.matches(it) }

    private fun headerName(cell: String) = plain(cell).replace("*", "").trim().lowercase()

    fun section(all: List<Heading>, title: String, from: Int, to: Int): Heading {
        val found = all.filter { it.line in from until to && it.title.equals(title, ignoreCase = true) }
        if (found.isEmpty()) throw FormatError("Нет раздела «$title».")
        if (found.size > 1) throw FormatError("Несколько разделов «$title».")
        return found.single()
    }

    fun sectionEnd(all: List<Heading>, h: Heading, limit: Int, nested: Boolean = false): Int =
        all.firstOrNull { it.line > h.line && (!nested || it.level <= h.level) }?.line?.coerceAtMost(limit) ?: limit

    fun table(doc: Doc, h: Heading, end: Int, columns: List<String>): Table {
        val starts = (h.line + 1 until end - 1).filter { i ->
            cells(doc.lines[i]) != null && isSeparator(cells(doc.lines[i + 1]))
        }
        if (starts.isEmpty()) throw FormatError("В разделе «${h.title}» нет таблицы.")
        if (starts.size > 1) throw FormatError("В разделе «${h.title}» несколько таблиц.")
        val header = starts.single()
        val found = cells(doc.lines[header])!!.map(::headerName)
        if (found != columns.map { it.lowercase() }) {
            throw FormatError("У таблицы «${h.title}» непривычные колонки. Нужны: ${columns.joinToString(" | ")}.")
        }
        val rows = ArrayList<TableRow>()
        var i = header + 2
        while (i < end) {
            val c = cells(doc.lines[i]) ?: break
            if (c.size != columns.size) throw FormatError("В таблице «${h.title}» строка с неверным числом ячеек: ${doc.lines[i]}")
            if (c.any { it == "^^" }) throw FormatError("В таблице «${h.title}» есть объединённые ячейки.")
            rows += TableRow(i, doc.lines[i], c)
            i++
        }
        val meta = doc.lines.getOrNull(i)?.trim().orEmpty()
        if (meta.startsWith(TABLE_META) && MERGES.containsMatchIn(meta)) {
            throw FormatError("В таблице «${h.title}» есть объединённые ячейки.")
        }
        return Table(header, rows)
    }

    data class StatRow(val line: Int, val value: Int?, val bonus: Int)

    class Character(
        val level: Int?,
        val stats: Map<String, StatRow>,
        val equipped: Table,
        val backpack: Table,
        val capacityLine: Int,
        val capacityUsed: Int,
    ) {
        val counted: Int
            get() = equipped.rows.count { !isEmpty(it.cells[2]) } + backpack.rows.count { !isEmpty(it.cells[1]) }
    }

    fun character(doc: Doc): Character {
        val all = headings(doc)
        val state = section(all, "Текущее состояние", 0, doc.lines.size)
        val stateEnd = sectionEnd(all, state, doc.lines.size, nested = true)

        val statsH = section(all, "Характеристики", state.line + 1, stateEnd)
        val eqH = section(all, "Надетое", state.line + 1, stateEnd)
        val bpH = section(all, "Рюкзак", state.line + 1, stateEnd)
        val statsT = table(doc, statsH, sectionEnd(all, statsH, stateEnd), STAT_COLUMNS)
        val eqT = table(doc, eqH, sectionEnd(all, eqH, stateEnd), EQUIPPED_COLUMNS)
        val bpEnd = sectionEnd(all, bpH, stateEnd)
        val bpT = table(doc, bpH, bpEnd, BACKPACK_COLUMNS)

        val slots = eqT.rows.map { plain(it.cells[1]) }
        if (slots.map { it.lowercase() } != SLOTS.map { it.lowercase() }) {
            throw FormatError("В «Надетое» нужны 12 слотов по порядку: ${SLOTS.joinToString(", ")}.")
        }
        val stats = STATS.associateWith { stat ->
            val found = statsT.rows.filter { plain(it.cells[0]).equals(stat, ignoreCase = true) }
            if (found.size != 1) throw FormatError("В таблице «Характеристики» нужна одна строка «$stat».")
            val r = found.single()
            val bonusText = r.cells[2]
            val bonus = when {
                DIGITS.matches(bonusText) -> bonusText.toInt()
                isEmpty(bonusText) -> 0
                else -> throw FormatError("Бонус от снаряжения у «$stat» не целое число.")
            }
            StatRow(r.line, r.cells[1].takeIf { DIGITS.matches(it) }?.toInt(), bonus)
        }

        val caps = (bpH.line + 1 until bpT.header).mapNotNull { i ->
            CAPACITY_COMMENT.matchEntire(doc.lines[i].trim())?.let { i to it }
        }
        if (caps.isEmpty()) throw FormatError("Над таблицей «Рюкзак» нет строки <!-- Вместимость: N/40 -->.")
        if (caps.size > 1) throw FormatError("Над таблицей «Рюкзак» несколько строк вместимости.")
        val (capLine, cap) = caps.single()
        if (cap.groupValues[2].toIntOrNull() != CAPACITY) throw FormatError("Вместимость должна быть N/$CAPACITY.")

        val itemsStart = minOf(eqH.line, bpH.line)
        val levels = (state.line + 1 until itemsStart).mapNotNull { i ->
            LEVEL.matchEntire(doc.lines[i])?.groupValues?.get(1)?.toIntOrNull()
        }
        return Character(levels.singleOrNull(), stats, eqT, bpT, capLine, cap.groupValues[1].toInt())
    }

    fun stash(doc: Doc): Table {
        val all = headings(doc)
        val h = section(all, "Содержимое", 0, doc.lines.size)
        return table(doc, h, sectionEnd(all, h, doc.lines.size), STASH_COLUMNS)
    }

    fun equippedItem(r: TableRow): ItemCells? =
        if (isEmpty(r.cells[2])) null else ItemCells(r.cells[0], r.cells[2], r.cells[3], r.cells[4])

    fun backpackItem(r: TableRow): ItemCells? =
        if (isEmpty(r.cells[1])) null else ItemCells(r.cells[0], r.cells[1], r.cells[2], r.cells[3], r.cells[4])

    fun stashItem(r: TableRow): ItemCells? =
        if (isEmpty(r.cells[1])) null else ItemCells(r.cells[0], r.cells[1], r.cells[2], r.cells[3], r.cells[4], r.cells[5])

    fun isPlaceholder(r: TableRow): Boolean = r.cells.all { it.isBlank() || it == EMPTY }

    /** Заменяет тело таблицы. [rows] — готовые строки. */
    fun replaceBody(doc: Doc, t: Table, rows: List<String>, width: Int) {
        val body = rows.ifEmpty { listOf(emptyRow(width)) }
        val sub = doc.lines.subList(t.header + 2, t.last + 1)
        sub.clear()
        sub.addAll(body)
    }

    fun setBonus(doc: Doc, line: Int, bonus: Int) {
        val raw = doc.lines[line]
        val close = raw.lastIndexOf('|')
        val open = raw.lastIndexOf('|', close - 1)
        val cell = raw.substring(open + 1, close)
        val trimmed = cell.trim()
        val next = if (trimmed.isEmpty()) " $bonus " else cell.replaceFirst(trimmed, bonus.toString())
        doc.lines[line] = raw.substring(0, open + 1) + next + raw.substring(close)
    }

    fun setCapacity(doc: Doc, line: Int, used: Int) {
        val raw = doc.lines[line]
        val m = CAPACITY_COMMENT.find(raw.trim()) ?: throw FormatError("Строка вместимости не найдена.")
        val offset = raw.indexOf(raw.trim())
        val g = m.groups[1]!!.range
        doc.lines[line] = raw.replaceRange(offset + g.first, offset + g.last + 1, used.toString())
    }

    private val BONUS_BEFORE = Regex("""^\+\s*(\d+)\s+(сила|ловкость|живучесть|интеллект)(?:\s*\[.*\])?$""")
    private val BONUS_AFTER = Regex("""^(сила|ловкость|живучесть|интеллект)\s*:?\s*\+\s*(\d+)(?:\s*\[.*\])?$""")

    /** Сумма `+N Сила` и подобных в параметрах одной вещи. */
    fun bonuses(params: String): Map<String, Int> {
        val out = HashMap<String, Int>()
        for (part in plain(params.replace(ReviewItems.BREAK, ",")).split(Regex(""",(?!\d)|;"""))) {
            val p = part.trim().lowercase()
            val (stat, n) = BONUS_BEFORE.matchEntire(p)?.let { it.groupValues[2] to it.groupValues[1] }
                ?: BONUS_AFTER.matchEntire(p)?.let { it.groupValues[1] to it.groupValues[2] }
                ?: continue
            val key = STATS.first { it.lowercase() == stat }
            out[key] = (out[key] ?: 0) + n.toInt()
        }
        return out
    }

    data class Variant(val image: String, val quality: String, val params: String, val requirements: String, val enchantOption: String)

    fun variants(content: String): List<Variant> {
        val doc = Doc(content)
        val all = headings(doc)
        val h = all.firstOrNull { it.title.equals("Варианты", ignoreCase = true) } ?: return emptyList()
        val end = sectionEnd(all, h, doc.lines.size, nested = true)
        val header = (h.line + 1 until end - 1).firstOrNull { i ->
            cells(doc.lines[i]) != null && isSeparator(cells(doc.lines[i + 1]))
        } ?: return emptyList()
        val cols = cells(doc.lines[header])!!.map(::headerName)
        fun col(vararg p: String) = cols.indexOfFirst { c -> p.any { c.startsWith(it) } }
        val img = col("изображ", "иконк")
        val q = col("качеств", "редкост")
        val p = col("параметр", "характеристик")
        val r = col("требован")
        val e = cols.indexOfFirst { it.contains("заточк") }
        if (q < 0 || p < 0) return emptyList()
        val out = ArrayList<Variant>()
        var i = header + 2
        while (i < end) {
            val c = cells(doc.lines[i]) ?: break
            i++
            fun at(k: Int) = c.getOrNull(k)?.ifBlank { EMPTY } ?: EMPTY
            if (isEmpty(at(q))) continue
            out += Variant(at(img), at(q), at(p), at(r), at(e))
        }
        return out
    }

    /** Вариант каталога того же качества и того же ролла. */
    fun variantFor(variants: List<Variant>, quality: String, params: String): Variant? {
        val wanted = ItemNoteFormat.canonicalParameters(plain(params))
        val sameRoll = variants.filter { ItemNoteFormat.canonicalParameters(plain(it.params)) == wanted }
        val exact = sameRoll.filter { fold(it.quality) == fold(quality) }
        if (exact.isNotEmpty()) return exact.takeIf { e -> e.map { fold(it.requirements) }.distinct().size == 1 }?.first()
        val q = ItemQuality.parse(plain(quality))
        val rank = ItemRank.parse(plain(quality))
        if (q == ItemQuality.UNKNOWN || rank == ItemRank.UNKNOWN) return null
        val near = sameRoll.filter {
            ItemQuality.parse(plain(it.quality)) == q && ItemRank.parse(plain(it.quality)) == rank
        }
        return near.takeIf { n -> n.isNotEmpty() && n.map { fold(it.requirements) }.distinct().size == 1 }?.first()
    }

    data class Edit(val find: String, val replacement: String)

    /** Одна однозначная замена, переводящая [before] в [after]. */
    fun edit(before: String, after: String): Edit {
        require(before != after)
        var pre = 0
        val max = minOf(before.length, after.length)
        while (pre < max && before[pre] == after[pre]) pre++
        var suf = 0
        while (suf < max - pre && before[before.length - 1 - suf] == after[after.length - 1 - suf]) suf++
        var start = before.lastIndexOf('\n', pre - 1) + 1
        var endB = before.length - suf
        val nl = before.indexOf('\n', endB)
        endB = if (nl < 0) before.length else nl
        if (endB > 0 && before[endB - 1] == '\r') endB--
        if (endB < before.length - suf) endB = before.length - suf
        val tail = before.length - endB
        while (true) {
            val find = before.substring(start, endB)
            if (find.isNotEmpty() && unique(before, find)) {
                return Edit(find, after.substring(start, after.length - tail))
            }
            if (start == 0) throw FormatError("Не удалось однозначно найти изменяемые строки.")
            start = before.lastIndexOf('\n', start - 2) + 1
        }
    }

    private fun unique(text: String, needle: String): Boolean {
        val at = text.indexOf(needle)
        return at >= 0 && text.indexOf(needle, at + needle.length) < 0
    }
}
