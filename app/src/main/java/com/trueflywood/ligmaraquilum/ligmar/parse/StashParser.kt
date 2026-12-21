package com.trueflywood.ligmaraquilum.ligmar.parse

import com.trueflywood.ligmaraquilum.ligmar.model.GemSockets
import com.trueflywood.ligmaraquilum.ligmar.model.ItemQuality
import com.trueflywood.ligmaraquilum.ligmar.model.ItemRank
import com.trueflywood.ligmaraquilum.ligmar.model.Slot
import com.trueflywood.ligmaraquilum.ligmar.model.Stash
import com.trueflywood.ligmaraquilum.ligmar.model.StashItem

object StashParser {
    fun parse(markdown: String, notePath: String): Stash {
        val cleaned = MarkdownTables.stripHtmlComments(markdown)
        val section = MarkdownTables.findSection(cleaned, "Тайник", "Склад", "Хранилище")
        val scope = section?.body?.takeIf { it.isNotBlank() } ?: cleaned
        val table = MarkdownTables.parseTables(scope).firstOrNull { table ->
            table.columnIndex("предмет", "название", "имя", "вещь") >= 0
        } ?: MarkdownTables.firstTable(scope)

        if (table == null) {
            return Stash(notePath = notePath, items = emptyList())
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
            return Stash(notePath = notePath, items = emptyList())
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
                stats = ItemNoteParser.parseStatCell(statsCell).stats,
            )
        }
        return Stash(notePath = notePath, items = items)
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
