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

        return CharacterCard(
            name = name,
            notePath = notePath,
            role = role,
            level = level,
            recommendedBuild = build,
            stats = stats,
            equipped = equipped,
            backpack = backpack,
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
        val rankIdx = table.columnIndex("ранг", "tier", "уровень предмета")
        val socketIdx = table.columnIndex("ячейк", "сокет", "камн", "◆")
        if (nameIdx < 0) return emptyList()

        return table.rows.mapNotNull { row ->
            val name = table.cell(row, nameIdx)
            if (name.isBlank() || name == "-" || name == "—") return@mapNotNull null
            val raw = table.headers.mapIndexed { i, h -> h to table.cell(row, i) }.toMap()
            EquippedItem(
                slot = Slot.parse(table.cell(row, slotIdx)),
                name = name,
                quality = ItemQuality.parse(table.cell(row, qualityIdx)),
                rank = ItemRank.parse(table.cell(row, rankIdx)),
                sockets = GemSockets.parse(table.cell(row, socketIdx)),
                raw = raw,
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
        val rankIdx = table.columnIndex("ранг", "tier")
        val qtyIdx = table.columnIndex("кол", "шт", "количество", "qty")
        val socketIdx = table.columnIndex("ячейк", "сокет", "камн", "◆")
        val slotIdx = table.columnIndex("слот", "тип")
        if (nameIdx < 0) return emptyList()

        return table.rows.mapNotNull { row ->
            val name = table.cell(row, nameIdx)
            if (name.isBlank() || name == "-" || name == "—") return@mapNotNull null
            val raw = table.headers.mapIndexed { i, h -> h to table.cell(row, i) }.toMap()
            val qty = MarkdownTables.parseIntLoose(table.cell(row, qtyIdx)) ?: 1
            BackpackItem(
                name = name,
                quality = ItemQuality.parse(table.cell(row, qualityIdx)),
                rank = ItemRank.parse(table.cell(row, rankIdx)),
                quantity = qty.coerceAtLeast(1),
                sockets = GemSockets.parse(table.cell(row, socketIdx)),
                slotHint = table.cell(row, slotIdx).takeIf { it.isNotBlank() }?.let { Slot.parse(it) },
                raw = raw,
            )
        }
    }
}
