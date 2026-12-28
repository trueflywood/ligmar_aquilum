package com.trueflywood.ligmaraquilum.ligmar.parse

import com.trueflywood.ligmaraquilum.ligmar.model.BackpackItem
import com.trueflywood.ligmaraquilum.ligmar.model.CharacterCard
import com.trueflywood.ligmaraquilum.ligmar.model.EquippedItem
import com.trueflywood.ligmaraquilum.ligmar.model.GemSockets
import com.trueflywood.ligmaraquilum.ligmar.model.ItemQuality
import com.trueflywood.ligmaraquilum.ligmar.model.ItemRank
import com.trueflywood.ligmaraquilum.ligmar.model.Slot
import com.trueflywood.ligmaraquilum.ligmar.model.StatLine
import com.trueflywood.ligmaraquilum.ligmar.model.Stats

object CharacterCardParser {
    fun parse(
        markdown: String,
        notePath: String,
        fallbackName: String? = null,
    ): CharacterCard {
        val cleaned = MarkdownTables.stripHtmlComments(markdown)
        val name = fallbackName
            ?: notePath.substringAfterLast('/')
                .removeSuffix(".md")
                .ifBlank { "Персонаж" }

        val description = MarkdownTables.findSection(cleaned, "Описание")
        val state = MarkdownTables.findSection(cleaned, "Текущее состояние", "Состояние")

        val role = extractLabeled(description?.body.orEmpty(), "роль", "класс")
            ?: extractLabeled(cleaned, "роль", "класс")
        val build = extractLabeled(
            description?.body.orEmpty(),
            "сборка",
            "рекомендуемая сборка",
            "обмундирование",
        )
        val level = extractLevel(state?.body.orEmpty())
            ?: extractLevel(cleaned)

        // Подзаголовки ## (Характеристики / Надетое / Рюкзак) — отдельные секции,
        // ищем их по всему документу, не только в теле «Текущее состояние».
        val stats = parseStats(cleaned)
        val equipped = parseEquipped(cleaned)
        val backpack = parseBackpack(cleaned)
        val (backpackUsed, backpackCapacity) = parseBackpackOccupancy(cleaned, backpack.size)

        return CharacterCard(
            name = name,
            notePath = notePath,
            role = role,
            level = level,
            recommendedBuild = build,
            stats = stats,
            equipped = equipped,
            backpack = backpack,
            backpackCapacity = backpackCapacity,
            backpackUsed = backpackUsed,
            descriptionExcerpt = description?.body?.take(400)?.trim()?.ifBlank { null },
        )
    }

    private fun extractLevel(text: String): Int? {
        Regex("""уровень\s*[:\-]?\s*(\d+)""", RegexOption.IGNORE_CASE)
            .find(text)
            ?.groupValues
            ?.get(1)
            ?.toIntOrNull()
            ?.let { return it }
        Regex("""^\s*ур\.?\s*[:\-]?\s*(\d+)""", setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE))
            .find(text)
            ?.groupValues
            ?.get(1)
            ?.toIntOrNull()
            ?.let { return it }
        return null
    }

    private fun extractLabeled(text: String, vararg labels: String): String? {
        for (label in labels) {
            val re = Regex(
                """$label\s*[:\-–]\s*(.+)""",
                RegexOption.IGNORE_CASE,
            )
            re.find(text)?.groupValues?.get(1)?.let { value ->
                val line = MarkdownTables.normalizeCell(value.lineSequence().first())
                if (line.isNotBlank()) return line
            }
        }
        return null
    }

    private fun parseStats(scope: String): Stats {
        val section = MarkdownTables.findSection(scope, "Характеристик", "Статы", "Параметры")
        val table = section?.let { MarkdownTables.firstTable(it.body) }
            ?: MarkdownTables.parseTables(scope).firstOrNull { table ->
                table.columnIndex("характеристик", "параметр", "стат", "название") >= 0 &&
                    table.columnIndex("база", "итого", "всего", "снаряжен") >= 0
            }
            ?: return Stats()

        val nameIdx = table.columnIndex("характеристик", "параметр", "стат", "название", "имя")
        val baseIdx = table.columnIndex("база", "базов")
        val gearIdx = table.columnIndex("снаряжен", "бонус", "от вещей", "экип")
        val totalIdx = table.columnIndex("итого", "всего", "сумма")
        if (nameIdx < 0) return Stats()

        val lines = table.rows.mapNotNull { row ->
            val name = table.cell(row, nameIdx)
            if (name.isBlank()) return@mapNotNull null
            StatLine(
                name = name,
                base = MarkdownTables.parseIntLoose(table.cell(row, baseIdx)),
                fromGear = MarkdownTables.parseIntLoose(table.cell(row, gearIdx)),
                total = MarkdownTables.parseIntLoose(table.cell(row, totalIdx)),
            )
        }
        return Stats(lines)
    }

    private fun parseEquipped(scope: String): List<EquippedItem> {
        val section = MarkdownTables.findSection(scope, "Надетое", "Экипировка", "Слоты")
        val table = section?.let { MarkdownTables.firstTable(it.body) }
            ?: MarkdownTables.parseTables(scope).firstOrNull { table ->
                table.columnIndex("слот") >= 0 && table.columnIndex("предмет", "название", "имя") >= 0
            }
            ?: return emptyList()

        val slotIdx = table.columnIndex("слот")
        val nameIdx = table.columnIndex("предмет", "название", "имя", "вещь")
        val qualityIdx = table.columnIndex("качество", "редкость")
        // «Уровень» в таблице надетого = ранг/тир I–VIII, не уровень персонажа.
        val rankIdx = table.columnIndex(
            "ранг", "tier", "тир", "уровень предмета", "уровень", "ур.", "ур", "lvl", "lv",
        )
        val socketIdx = table.columnIndex("ячейк", "сокет", "камн", "◆")
        val powerIdx = table.columnIndex("мощь")
        val statsIdx = table.columnIndex("характеристик", "стат", "свойств", "параметр")
        if (nameIdx < 0) return emptyList()

        return table.rows.mapNotNull { row ->
            val name = table.cell(row, nameIdx)
            if (name.isBlank() || name == "-" || name == "—") return@mapNotNull null
            val raw = table.headers.mapIndexed { i, h -> h to table.cell(row, i) }.toMap()
            val qualityCell = table.cell(row, qualityIdx)
            val rankCell = table.cell(row, rankIdx)
            val statsCell = itemStatsCell(
                table, row, statsIdx, nameIdx, qualityIdx, rankIdx, slotIdx, socketIdx, powerIdx,
            )
            val fromCell = ItemNoteParser.parseStatCell(statsCell)
            val columnPower = if (powerIdx >= 0) {
                MarkdownTables.parseIntLoose(table.cell(row, powerIdx))
            } else {
                powerFromRaw(raw)
            }
            EquippedItem(
                slot = Slot.parse(table.cell(row, slotIdx)),
                name = name,
                quality = ItemQuality.parse(qualityCell),
                rank = ItemRank.firstParsed(rankCell, qualityCell)
                    .takeIf { it != ItemRank.UNKNOWN }
                    ?: ItemRank.fromTableRaw(raw, name),
                sockets = GemSockets.parse(table.cell(row, socketIdx)),
                raw = raw,
                power = columnPower ?: fromCell.power,
                enchant = ReserveItemFields.enchant(table, row, name),
                stats = fromCell.stats,
            )
        }
    }

    private fun parseBackpack(scope: String): List<BackpackItem> {
        val section = MarkdownTables.findSection(scope, "Рюкзак", "Инвентарь")
        val table = section?.let { MarkdownTables.firstTable(it.body) }
            ?: MarkdownTables.parseTables(scope).firstOrNull { table ->
                table.columnIndex("предмет", "название", "имя") >= 0 &&
                    table.columnIndex("слот") < 0 &&
                    table.columnIndex("кол", "шт", "количество") >= 0
            }
            ?: return emptyList()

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
        if (nameIdx < 0) return emptyList()

        return table.rows.mapNotNull { row ->
            val name = table.cell(row, nameIdx)
            if (name.isBlank() || name == "-" || name == "—") return@mapNotNull null
            val raw = table.headers.mapIndexed { i, h -> h to table.cell(row, i) }.toMap()
            val qty = MarkdownTables.parseIntLoose(table.cell(row, qtyIdx)) ?: 1
            val qualityCell = table.cell(row, qualityIdx)
            val rankCell = table.cell(row, rankIdx)
            val statsCell = itemStatsCell(
                table, row, statsIdx, nameIdx, qualityIdx, rankIdx, slotIdx, socketIdx, powerIdx, qtyIdx,
            )
            val fromCell = ItemNoteParser.parseStatCell(statsCell)
            BackpackItem(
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
    }

    /**
     * «## Рюкзак (12/20)», «Рюкзак: 12/20», «занято 12 из 20».
     * @return used to capacity (nullable if unknown)
     */
    private fun parseBackpackOccupancy(scope: String, fallbackUsed: Int): Pair<Int?, Int?> {
        val section = MarkdownTables.findSection(scope, "Рюкзак", "Инвентарь")
        val haystack = buildString {
            section?.title?.let { appendLine(it) }
            // Заголовок секции из splitSections не всегда содержит (N/M) —
            // ищем и в исходных строках перед таблицей.
            section?.body?.lineSequence()?.take(6)?.forEach { appendLine(it) }
            Regex(
                """^#{1,6}\s+.*(?:рюкзак|инвентарь).*$""",
                setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE),
            ).findAll(scope).forEach { appendLine(it.value) }
            Regex(
                """(?:рюкзак|инвентарь)\s*[:\-]?\s*\(?\s*\d+\s*/\s*\d+""",
                setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE),
            ).findAll(scope).forEach { appendLine(it.value) }
        }
        val slash = Regex("""(\d+)\s*/\s*(\d+)""").find(haystack)
        if (slash != null) {
            val used = slash.groupValues[1].toIntOrNull()
            val capacity = slash.groupValues[2].toIntOrNull()
            if (used != null && capacity != null && capacity > 0) {
                return used to capacity
            }
        }
        val ofPattern = Regex(
            """(?:занято|заполнен[оа]?)\s*(\d+)\s*(?:из|/)\s*(\d+)""",
            RegexOption.IGNORE_CASE,
        ).find(haystack)
        if (ofPattern != null) {
            val used = ofPattern.groupValues[1].toIntOrNull()
            val capacity = ofPattern.groupValues[2].toIntOrNull()
            if (used != null && capacity != null && capacity > 0) {
                return used to capacity
            }
        }
        return if (fallbackUsed > 0) fallbackUsed to null else null to null
    }

    /**
     * Ячейка статов вещи на странице персонажа («Надетое» или «Рюкзак»).
     * Колонка может называться «Характеристики» / «Параметры» или быть без
     * привычного заголовка — тогда берём ячейку, из которой читаются мощь
     * или свободные строки статов.
     */
    private fun itemStatsCell(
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

    /** Мощь из колонки «Мощь» / raw, если индекс не поймал заголовок. */
    private fun powerFromRaw(raw: Map<String, String>): Int? {
        for ((header, value) in raw) {
            if (header.lowercase().contains("мощь")) {
                MarkdownTables.parseIntLoose(value)?.let { return it }
            }
        }
        return null
    }
}
