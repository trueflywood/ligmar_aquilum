package com.trueflywood.ligmaraquilum.ligmar.parse

import com.trueflywood.ligmaraquilum.ligmar.model.ItemType

/**
 * Поля пира рюкзака/тайника для keep-better «на вырост».
 * Колонка «Уровень» в таблицах Aquilum — тир I–VIII, не требование персонажа.
 */
object ReserveItemFields {
    /** Мощь пира: колонка «Мощь» или `Мощь: N` в ячейке характеристик. */
    fun power(table: MarkdownTables.MdTable, row: List<String>, powerIdx: Int, cellPower: Int?): Int? {
        if (powerIdx >= 0) MarkdownTables.parseIntLoose(table.cell(row, powerIdx))?.let { return it }
        return cellPower
    }

    /** Заточка пира: колонка «Заточка», `Заточка: +N` в строке или `+N` в конце имени. */
    fun enchant(table: MarkdownTables.MdTable, row: List<String>, name: String): Int? {
        val idx = table.columnIndex("заточк")
        if (idx >= 0) MarkdownTables.parseIntLoose(table.cell(row, idx))?.let { return it }
        for (index in row.indices) {
            val cell = table.cell(row, index).lowercase()
            ENCHANT_TOKEN.find(cell)?.groupValues?.get(1)?.toIntOrNull()?.let { return it }
        }
        return NAME_ENCHANT.find(name.trim())?.groupValues?.get(1)?.toIntOrNull()
    }

    private val ENCHANT_TOKEN = Regex("""заточка\s*[:\-–]?\s*\+?(\d+)""")
    private val NAME_ENCHANT = Regex("""\s\+(\d{1,2})$""")

    fun itemType(name: String, kindCell: String? = null): String? =
        ItemType.key(name, kindCell)

    fun reqLevel(table: MarkdownTables.MdTable, row: List<String>, raw: Map<String, String>): Int? {
        val idx = reqLevelColumnIndex(table)
        if (idx >= 0) {
            parseCharacterReqLevel(table.cell(row, idx))?.let { return it }
        }
        return reqLevelFromRaw(raw)
    }

    /** Уровень из колонки «Требования»: `Мир: I, Уровень: 13, Сила: 29`. */
    fun reqLevelFromRequirements(cell: String): Int? {
        val match = REQUIREMENT_LEVEL.find(cell.lowercase()) ?: return null
        return match.groupValues[1].toIntOrNull()?.takeIf { it in 1..200 }
    }

    private val REQUIREMENT_LEVEL = Regex("""уровень\s*[:\-–]?\s*(\d+)""")

    fun reqLevelFromRaw(raw: Map<String, String>): Int? {
        for ((header, value) in raw) {
            if (isReqLevelHeader(header)) {
                parseCharacterReqLevel(value)?.let { return it }
            }
        }
        return null
    }

    fun reqLevelColumnIndex(table: MarkdownTables.MdTable): Int {
        val headers = table.headers.map { it.lowercase().replace('ё', 'е') }
        val exact = listOf(
            "треб. уровень",
            "треб уровень",
            "требование уровня",
            "уровень персонажа",
            "ур. персонажа",
            "req level",
            "reqlevel",
            "req",
        )
        for (alias in exact) {
            val i = headers.indexOfFirst { it == alias }
            if (i >= 0) return i
        }
        return headers.indexOfFirst { isReqLevelHeader(it) }
    }

    fun isReqLevelHeader(header: String): Boolean {
        val h = header.lowercase().replace('ё', 'е')
        if (h.contains("предмет") || h.contains("ранг") || h.contains("tier") || h.contains("тир")) {
            return false
        }
        val mentionsReq = h.contains("треб") || h.contains("req")
        val mentionsLevel = h.contains("ур") || h.contains("level") || h.contains("lvl")
        val characterLevel = h.contains("персонаж") && mentionsLevel
        return (mentionsReq && mentionsLevel) || characterLevel || h == "req" || h == "reqlevel"
    }

    /** Целое требование уровня; римский тир I–VIII не считаем req. */
    fun parseCharacterReqLevel(raw: String?): Int? {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return null
        if (text.matches(Regex("""^[IVXLCDM]+$""", RegexOption.IGNORE_CASE))) return null
        val n = MarkdownTables.parseIntLoose(text) ?: return null
        return n.takeIf { it in 1..200 }
    }
}
