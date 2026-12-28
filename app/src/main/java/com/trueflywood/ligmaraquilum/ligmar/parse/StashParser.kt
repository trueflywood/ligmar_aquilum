package com.trueflywood.ligmaraquilum.ligmar.parse

import com.trueflywood.ligmaraquilum.ligmar.model.GemSockets
import com.trueflywood.ligmaraquilum.ligmar.model.ItemQuality
import com.trueflywood.ligmaraquilum.ligmar.model.ItemRank
import com.trueflywood.ligmaraquilum.ligmar.model.Slot
import com.trueflywood.ligmaraquilum.ligmar.model.Stash
import com.trueflywood.ligmaraquilum.ligmar.model.StashItem

object StashParser {
    private val heading = Regex("""^(#{1,6})\s+(.+?)\s*$""")

    fun parse(markdown: String, notePath: String): Stash {
        val cleaned = MarkdownTables.stripHtmlComments(markdown)
        val picked = pickTable(cleaned)
        val table = picked.table
        if (table == null) {
            return Stash(notePath = notePath, items = emptyList(), noteFound = true, tableName = picked.tableName)
        }

        val nameIdx = table.columnIndex("предмет", "название", "имя", "вещь")
        val qualityIdx = table.columnIndex("качество", "редкость")
        val rankIdx = table.columnIndex(
            "ранг", "tier", "тир", "уровень предмета", "уровень", "ур.", "ур", "lvl", "lv",
        )
        val qtyIdx = table.columnIndex("кол", "шт", "количество", "qty")
        val socketIdx = table.columnIndex("ячейк", "сокет", "камн", "◆")
        val slotIdx = table.columnIndex("слот", "тип")
        val statsIdx = table.columnIndex("характеристик", "стат", "свойств", "параметр")
        val powerIdx = table.columnIndex("мощь")
        if (nameIdx < 0) {
            return Stash(
                notePath = notePath,
                items = emptyList(),
                noteFound = true,
                tableName = picked.tableName,
            )
        }

        val items = table.rows.mapNotNull { row ->
            val name = table.cell(row, nameIdx)
            if (name.isBlank() || name == "-" || name == "—") return@mapNotNull null
            val raw = table.headers.mapIndexed { i, h -> h to table.cell(row, i) }.toMap()
            val qty = MarkdownTables.parseIntLoose(table.cell(row, qtyIdx)) ?: 1
            val qualityCell = table.cell(row, qualityIdx)
            val rankCell = table.cell(row, rankIdx)
            val statsCell = stashStatsCell(
                table, row, statsIdx, nameIdx, qualityIdx, rankIdx, qtyIdx, socketIdx, slotIdx, powerIdx,
            )
            val fromCell = ItemNoteParser.parseStatCell(statsCell)
            StashItem(
                name = name,
                quality = ItemQuality.parse(qualityCell),
                rank = ItemRank.firstParsed(rankCell, qualityCell)
                    .takeIf { it != ItemRank.UNKNOWN }
                    ?: ItemRank.fromTableRaw(raw, name),
                quantity = qty.coerceAtLeast(1),
                sockets = GemSockets.parse(table.cell(row, socketIdx)),
                slotHint = table.cell(row, slotIdx).takeIf { it.isNotBlank() }?.let { Slot.parse(it) },
                reqLevel = ReserveItemFields.reqLevel(table, row, raw),
                itemType = ReserveItemFields.itemType(name),
                raw = raw,
                stats = fromCell.stats,
                power = ReserveItemFields.power(table, row, powerIdx, fromCell.power),
                enchant = ReserveItemFields.enchant(table, row, name),
            )
        }
        return Stash(
            notePath = notePath,
            items = items,
            noteFound = true,
            tableName = picked.tableName,
        )
    }

    private data class PickedTable(
        val table: MarkdownTables.MdTable?,
        val tableName: String,
    )

    /**
     * Сначала таблица под заголовком или подписью «Содержимое».
     * Вступление под «Тайник» эту таблицу не закрывает.
     * Иначе — прежний разбор таблиц под «Тайник», «Склад», «Хранилище».
     */
    private fun pickTable(markdown: String): PickedTable {
        contentsRegion(markdown)?.let { (name, body) ->
            itemTable(body)?.let { return PickedTable(it, name) }
        }
        val section = MarkdownTables.findSection(markdown, "Тайник", "Склад", "Хранилище")
        val scope = section?.body?.takeIf { it.isNotBlank() } ?: markdown
        val table = itemTable(scope) ?: MarkdownTables.firstTable(scope)
        return PickedTable(table, section?.title.orEmpty())
    }

    private fun itemTable(scope: String): MarkdownTables.MdTable? =
        MarkdownTables.parseTables(scope).firstOrNull { table ->
            table.columnIndex("предмет", "название", "имя", "вещь") >= 0
        }

    /** Заголовок «Содержимое» вместе с вложенными подзаголовками, либо подпись и таблица сразу под ней. */
    private fun contentsRegion(markdown: String): Pair<String, String>? {
        val lines = markdown.lines()
        for (i in lines.indices) {
            val match = heading.matchEntire(lines[i].trim()) ?: continue
            val title = match.groupValues[2].trim()
            if (!title.lowercase().contains("содержимое")) continue
            val level = match.groupValues[1].length
            val body = StringBuilder()
            for (j in i + 1 until lines.size) {
                val next = heading.matchEntire(lines[j].trim())
                if (next != null && next.groupValues[1].length <= level) break
                body.append(lines[j]).append('\n')
            }
            return title to body.toString()
        }
        for (i in lines.indices) {
            if (!isContentsLabel(lines[i])) continue
            val body = StringBuilder()
            for (j in i + 1 until lines.size) {
                if (heading.matchEntire(lines[j].trim()) != null) break
                body.append(lines[j]).append('\n')
            }
            return "Содержимое" to body.toString()
        }
        return null
    }

    private fun isContentsLabel(line: String): Boolean {
        val text = line.trim()
            .removePrefix("**").removeSuffix("**")
            .removePrefix("*").removeSuffix("*")
            .trim()
            .trimEnd(':')
            .trim()
        return text.equals("Содержимое", ignoreCase = true)
    }

    /** Ячейка статов строки тайника: колонка «Параметры» или ячейка со свободными строками. */
    private fun stashStatsCell(
        table: MarkdownTables.MdTable,
        row: List<String>,
        statsIdx: Int,
        vararg skipIdx: Int,
    ): String {
        if (statsIdx >= 0) return table.cell(row, statsIdx)
        val skip = skipIdx.toSet() + statsIdx
        for (index in row.indices) {
            if (index in skip) continue
            val cell = table.cell(row, index)
            if (cell.isBlank()) continue
            val parsed = ItemNoteParser.parseStatCell(cell)
            if (parsed.stats.isNotEmpty() || parsed.power != null) return cell
        }
        return ""
    }
}
