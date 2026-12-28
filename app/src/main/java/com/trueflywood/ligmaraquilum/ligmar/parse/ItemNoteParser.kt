package com.trueflywood.ligmaraquilum.ligmar.parse

import com.trueflywood.ligmaraquilum.ligmar.model.GemSockets
import com.trueflywood.ligmaraquilum.ligmar.model.ItemQuality
import com.trueflywood.ligmaraquilum.ligmar.model.ItemRank
import com.trueflywood.ligmaraquilum.ligmar.model.ParsedRequirements
import com.trueflywood.ligmaraquilum.ligmar.model.ParsedStat
import com.trueflywood.ligmaraquilum.ligmar.model.Slot
import com.trueflywood.ligmaraquilum.ligmar.vision.ItemCardTextParser

/**
 * Разбор заметки предмета из `Ligmar Online/Предметы/…`.
 * Устойчив к stub-заметкам (только заголовок), к таблицам вариантов качество×ранг
 * и к свободным строкам статов без markdown-таблицы.
 */
object ItemNoteParser {
    data class Variant(
        val quality: ItemQuality = ItemQuality.UNKNOWN,
        val tier: ItemRank = ItemRank.UNKNOWN,
        val power: Int? = null,
        val stats: List<ParsedStat> = emptyList(),
        val label: String = "",
    )

    data class ItemNote(
        val name: String,
        val notePath: String,
        val slotLabel: String? = null,
        val slot: Slot = Slot.UNKNOWN,
        val kind: String? = null,
        val quality: ItemQuality = ItemQuality.UNKNOWN,
        val tier: ItemRank = ItemRank.UNKNOWN,
        val power: Int? = null,
        val variants: List<Variant> = emptyList(),
        val stats: List<ParsedStat> = emptyList(),
        val gemSockets: GemSockets = GemSockets.NONE,
        val requirements: ParsedRequirements = ParsedRequirements(),
        /** Исходный markdown, который получил парсер. Нужен логу совета. */
        val sourceMarkdown: String = "",
        /** Frontmatter из `read_note`, если API отдал его отдельно от `content`. */
        val sourceFrontmatter: String? = null,
    )

    fun parse(
        markdown: String,
        notePath: String,
        fallbackName: String? = null,
    ): ItemNote {
        val cleaned = MarkdownTables.stripHtmlComments(markdown)
            .replace(HTML_BREAK, "\n")
        val pathName = notePath.substringAfterLast('/')
            .removeSuffix(".md")
            .ifBlank { null }
        val folderSlot = slotFromPath(notePath)
        val folderSlotLabel = folderSlotLabel(notePath)

        val title = MarkdownTables.splitSections(cleaned)
            .firstOrNull { it.level in 1..2 && it.title.isNotBlank() }
            ?.title
            ?.let { MarkdownTables.normalizeCell(it) }
            ?.takeIf { it.isNotBlank() }

        val name = listOfNotNull(title, fallbackName, pathName)
            .firstOrNull { it.isNotBlank() }
            ?: "Предмет"

        val labeled = parseLabeled(cleaned)
        val variants = parseVariants(cleaned)
        val tableStats = parseStatsTable(cleaned)
        val freeform = if (tableStats.isEmpty()) parseFreeform(cleaned) else FreeformParse()
        val stats = tableStats.ifEmpty { freeform.stats }
        val sockets = parseSockets(cleaned, labeled)
        val requirements = parseRequirements(cleaned)

        // Папка Aquilum (`Руки`) — ярлык UI игры; displayName слота (`Перчатки`) — запасной.
        val slotLabel = labeled["слот"]
            ?: labeled["место"]
            ?: folderSlotLabel
            ?: folderSlot?.displayName
        val slot = when {
            slotLabel != null -> Slot.parse(slotLabel)
            folderSlot != null -> folderSlot
            else -> Slot.UNKNOWN
        }

        val quality = ItemQuality.parse(labeled["качество"] ?: labeled["редкость"])
            .takeIf { it != ItemQuality.UNKNOWN }
            ?: variants.map { it.quality }.firstOrNull { it != ItemQuality.UNKNOWN }
            ?: ItemQuality.UNKNOWN
        // «Уровень» / «Ранг» / «Тир» в заметке предмета = I–VIII (не ур. персонажа).
        val tier = ItemRank.firstParsed(
            labeled["ранг"],
            labeled["tier"],
            labeled["тир"],
            labeled["уровень"],
            labeled["ур"],
            labeled["ур."],
            labeled["качество"],
            labeled["редкость"],
        ).takeIf { it != ItemRank.UNKNOWN }
            ?: variants.map { it.tier }.firstOrNull { it != ItemRank.UNKNOWN }
            ?: ItemRank.UNKNOWN
        val power = MarkdownTables.parseIntLoose(labeled["мощь"] ?: labeled["мощь предмета"])
            ?: freeform.power
            ?: variants.mapNotNull { it.power }.firstOrNull()

        return ItemNote(
            name = name,
            notePath = notePath,
            slotLabel = slotLabel,
            slot = slot,
            kind = labeled["тип"] ?: labeled["вид"] ?: labeled["kind"],
            quality = quality,
            tier = tier,
            power = power,
            variants = variants,
            stats = stats,
            gemSockets = sockets,
            requirements = requirements,
            sourceMarkdown = markdown,
        )
    }

    /**
     * Статы заметки для пира того же quality×tier.
     * Если в заметке записаны другие качество/ранг — не подставляем чужой снимок.
     * Неизвестные quality×tier заметки не мешают применить разобранные статы.
     * Каталог «Варианты» с несколькими строками одного quality×tier не считается
     * надетой вещью: такие строки не подставляем.
     */
    fun statsForPeer(
        note: ItemNote,
        quality: ItemQuality,
        tier: ItemRank,
    ): List<ParsedStat> {
        if (note.variants.any { it.stats.isNotEmpty() }) {
            val matches = matchingVariants(note, quality, tier)
            if (matches.size != 1) return emptyList()
            return matches.single().stats
        }
        if (note.stats.isEmpty()) return emptyList()
        if (quality != ItemQuality.UNKNOWN &&
            note.quality != ItemQuality.UNKNOWN &&
            note.quality != quality
        ) {
            return emptyList()
        }
        if (tier != ItemRank.UNKNOWN &&
            note.tier != ItemRank.UNKNOWN &&
            note.tier != tier
        ) {
            return emptyList()
        }
        return note.stats
    }

    /** Мощь каталожного варианта, только если quality×tier указывает ровно на одну строку. */
    fun powerForPeer(
        note: ItemNote,
        quality: ItemQuality,
        tier: ItemRank,
    ): Int? {
        if (note.variants.isEmpty()) return note.power
        return pickVariant(note, quality, tier)?.power
    }

    /** Свободные строки статов из ячейки таблицы «Надетое» или короткого фрагмента заметки. */
    fun parseStatCell(raw: String): ItemNote {
        val text = MarkdownTables.normalizeCell(raw).replace(HTML_BREAK, "\n")
        return parse(markdown = text, notePath = "cell.md", fallbackName = "Ячейка")
    }

    /** Подбирает мощь/качество/ранг под уже распознанные quality+tier. */
    fun pickVariant(
        note: ItemNote,
        quality: ItemQuality,
        tier: ItemRank,
    ): Variant? {
        if (note.variants.isEmpty()) return null
        val exact = matchingVariants(note, quality, tier)
        if (exact.size == 1) return exact.single()
        if (exact.size > 1) return null
        if (quality != ItemQuality.UNKNOWN) {
            val byQuality = note.variants.filter { it.quality == quality }
            if (byQuality.size == 1) return byQuality.single()
            if (byQuality.size > 1) return null
        }
        if (tier != ItemRank.UNKNOWN) {
            val byTier = note.variants.filter { it.tier == tier }
            if (byTier.size == 1) return byTier.single()
        }
        return null
    }

    private fun matchingVariants(
        note: ItemNote,
        quality: ItemQuality,
        tier: ItemRank,
    ): List<Variant> = note.variants.filter { variant ->
        val qualityOk = quality == ItemQuality.UNKNOWN ||
            variant.quality == ItemQuality.UNKNOWN ||
            variant.quality == quality
        val tierOk = tier == ItemRank.UNKNOWN ||
            variant.tier == ItemRank.UNKNOWN ||
            variant.tier == tier
        qualityOk && tierOk &&
            (variant.quality != ItemQuality.UNKNOWN || variant.tier != ItemRank.UNKNOWN)
    }

    fun slotFromPath(notePath: String): Slot? {
        val folder = itemsFolderName(notePath) ?: return null
        val slot = Slot.parse(folder)
        return slot.takeIf { it != Slot.UNKNOWN && it != Slot.OTHER }
            ?: when (folder.lowercase()) {
                "шлем", "голова", "наголовье" -> Slot.HELMET
                "броня", "грудь", "доспех" -> Slot.ARMOR
                "штаны", "ноги", "брюки" -> Slot.PANTS
                "сапоги", "ступни", "башмаки" -> Slot.BOOTS
                "перчатки", "руки", "наручи" -> Slot.GLOVES
                "оружие" -> Slot.WEAPON
                "щит" -> Slot.SHIELD
                "амулет", "шея", "кулон", "подвеска" -> Slot.AMULET
                "кольцо", "палец" -> Slot.RING
                "плащ", "плечи" -> Slot.CLOAK
                "пояс", "сумка" -> Slot.BELT
                "зелье", "флакон" -> Slot.POTION
                else -> null
            }
    }

    /** Ярлык слота из папки `Предметы/{Слот}/…` (`Руки`, `Ступни`), если слот распознан. */
    fun folderSlotLabel(notePath: String): String? {
        val folder = itemsFolderName(notePath) ?: return null
        return folder.takeIf { slotFromPath(notePath) != null }
    }

    private fun itemsFolderName(notePath: String): String? {
        val marker = "/Предметы/"
        val idx = notePath.indexOf(marker)
        if (idx < 0) return null
        val rest = notePath.substring(idx + marker.length)
        val folder = rest.substringBefore('/').trim()
        if (folder.isEmpty() || folder.equals(rest.removeSuffix(".md"), ignoreCase = true)) {
            return null
        }
        return folder
    }

    private fun parseLabeled(markdown: String): Map<String, String> {
        val out = linkedMapOf<String, String>()
        val re = Regex(
            """^\s*[-*]?\s*([A-Za-zА-Яа-яЁё][A-Za-zА-Яа-яЁё.\s]{0,40}?)\s*[:\-–]\s*(.+?)\s*$""",
            setOf(RegexOption.MULTILINE, RegexOption.IGNORE_CASE),
        )
        for (match in re.findAll(markdown)) {
            val key = match.groupValues[1].trim().lowercase()
            val value = MarkdownTables.normalizeCell(match.groupValues[2])
            if (key.isNotBlank() && value.isNotBlank() && key !in out) {
                out[key] = value
            }
        }
        return out
    }

    private fun parseVariants(markdown: String): List<Variant> {
        val tables = MarkdownTables.parseTables(markdown)
        for (table in tables) {
            val qIdx = table.columnIndex("качество", "редкость")
            val tIdx = table.columnIndex("ранг", "уровень", "tier", "тир", "ур", "ур.")
            val pIdx = table.columnIndex("мощь", "сила")
            val paramsIdx = table.columnIndex("параметр", "характеристик", "стат")
            val valueIdx = table.columnIndex("значение", "величина", "итого", "база")
            if (qIdx < 0 && tIdx < 0) continue
            // Таблица статов «Параметр | Значение» — не каталог вариантов.
            if (paramsIdx >= 0 && valueIdx >= 0 && qIdx < 0) continue
            val variants = table.rows.mapNotNull { row ->
                val qualityCell = if (qIdx >= 0) table.cell(row, qIdx) else ""
                val tierCell = if (tIdx >= 0) table.cell(row, tIdx) else ""
                val paramsCell = if (paramsIdx >= 0) table.cell(row, paramsIdx) else ""
                val fromParams = if (paramsCell.isNotBlank()) parseStatCell(paramsCell) else null
                val quality = ItemQuality.parse(qualityCell)
                val tier = ItemRank.firstParsed(tierCell, qualityCell)
                val power = when {
                    pIdx >= 0 -> MarkdownTables.parseIntLoose(table.cell(row, pIdx))
                    else -> fromParams?.power
                }
                val stats = fromParams?.stats.orEmpty()
                if (quality == ItemQuality.UNKNOWN && tier == ItemRank.UNKNOWN && power == null && stats.isEmpty()) {
                    null
                } else {
                    Variant(
                        quality = quality,
                        tier = tier,
                        power = power,
                        stats = stats,
                        label = qualityCell,
                    )
                }
            }
            if (variants.isNotEmpty()) return variants
        }
        return emptyList()
    }

    private data class FreeformParse(
        val stats: List<ParsedStat> = emptyList(),
        val power: Int? = null,
    )

    private fun parseStatsTable(markdown: String): List<ParsedStat> {
        val section = MarkdownTables.findSection(
            markdown,
            "Характеристик",
            "Статы",
            "Параметры",
            "Свойства",
        )
        val table = section?.let { MarkdownTables.firstTable(it.body) }
            ?: MarkdownTables.parseTables(markdown).firstOrNull { table ->
                table.columnIndex("параметр", "характеристик", "стат", "название") >= 0 &&
                    table.columnIndex("значение", "величина", "итого", "база") >= 0
            }
            ?: return emptyList()

        val nameIdx = table.columnIndex("параметр", "характеристик", "стат", "название", "имя")
        val valueIdx = table.columnIndex("значение", "величина", "итого", "база")
        if (nameIdx < 0 || valueIdx < 0) return emptyList()

        val parser = ItemCardTextParser()
        val stats = ArrayList<ParsedStat>()
        for (row in table.rows) {
            val label = table.cell(row, nameIdx)
            val valueRaw = table.cell(row, valueIdx)
            if (label.isBlank() || valueRaw.isBlank()) continue
            // Переиспользуем OCR-парсер на синтетической строке «22 Защита» / «Защита 22».
            val synthetic = when {
                valueRaw.any { it.isDigit() } && label.any { it.isLetter() } ->
                    if (valueRaw.first().isDigit()) "$valueRaw $label" else "$label $valueRaw"
                else -> "$label $valueRaw"
            }
            val parsed = parser.parse(synthetic).stats
            if (parsed.isNotEmpty()) {
                stats += parsed
            } else {
                val num = valueRaw.replace(',', '.').toDoubleOrNull()
                    ?: MarkdownTables.parseIntLoose(valueRaw)?.toDouble()
                if (num != null) {
                    stats += ParsedStat(
                        key = label.lowercase().replace(Regex("""\s+"""), "_"),
                        label = label,
                        value = num,
                    )
                }
            }
        }
        return stats
    }

    /**
     * Свободные строки вместо таблицы: `Мощь: 2, Сопротивление: 2, +2`
     * и имя стата на следующей строке с диапазоном `Меткость [2 - 4]`.
     */
    private fun parseFreeform(markdown: String): FreeformParse {
        val parser = ItemCardTextParser()
        val stats = ArrayList<ParsedStat>()
        var power: Int? = null
        var pendingAffix: String? = null
        var inRequirements = false

        fun addFromCardLine(line: String) {
            val parsed = parser.parse(line).stats
            if (parsed.isNotEmpty()) stats += parsed
        }

        fun looksLikeStatNameLine(line: String): Boolean {
            val stripped = line.replace(RANGE_SUFFIX, "").trim()
            if (stripped.isEmpty() || stripped.any { it.isDigit() }) return false
            return parser.parse("1 $stripped").stats.isNotEmpty() ||
                parser.parse("+1 $stripped").stats.isNotEmpty()
        }

        for (raw in markdown.lines()) {
            val line = MarkdownTables.normalizeCell(raw)
            if (line.isEmpty()) continue
            val heading = HEADING.matchEntire(raw.trim())
            if (heading != null) {
                val title = heading.groupValues[2].lowercase()
                inRequirements = title.contains("требован")
                pendingAffix = null
                continue
            }
            if (inRequirements) continue
            if (line.startsWith("|")) continue

            if (pendingAffix != null && looksLikeStatNameLine(line)) {
                addFromCardLine("$pendingAffix $line")
                pendingAffix = null
                continue
            }

            val tokens = splitFreeformTokens(line)
            var consumedStat = false
            for (token in tokens) {
                val piece = stripCompareDeltas(token)
                if (piece.isEmpty()) continue
                val powerMatch = POWER_TOKEN.find(piece.lowercase())
                if (powerMatch != null) {
                    if (power == null) {
                        power = powerMatch.groupValues[1].toIntOrNull()
                    }
                    consumedStat = true
                    continue
                }
                if (AFFIX_ONLY.matches(piece)) {
                    pendingAffix = piece
                    consumedStat = true
                    continue
                }
                val labeledStat = LABELED_STAT.matchEntire(piece)
                if (labeledStat != null) {
                    val label = labeledStat.groupValues[1].trim()
                    val value = labeledStat.groupValues[2].trim()
                    if (isMetadataLabel(label)) continue
                    val synthetic = freeformStatLine(label, value) ?: continue
                    val before = stats.size
                    addFromCardLine(synthetic)
                    if (stats.size > before) {
                        consumedStat = true
                        pendingAffix = null
                    }
                    continue
                }
                val before = stats.size
                addFromCardLine(piece)
                if (stats.size == before && pendingAffix != null) {
                    addFromCardLine("$pendingAffix $piece")
                }
                if (stats.size > before) {
                    consumedStat = true
                    pendingAffix = null
                }
            }
            if (!consumedStat && pendingAffix != null && !looksLikeStatNameLine(line)) {
                // Несвязанный `+2` не переносим на чужие строки вроде слота.
                if (!line.contains(',')) pendingAffix = null
            }
        }
        return FreeformParse(stats = stats, power = power)
    }

    private fun splitFreeformTokens(line: String): List<String> =
        line.split(',').map { it.trim() }.filter { it.isNotEmpty() }

    private fun stripCompareDeltas(token: String): String =
        COMPARE_DELTA.replace(token, "").trim()

    private fun isMetadataLabel(label: String): Boolean {
        val key = label.lowercase()
        return key in METADATA_LABELS
    }

    private fun freeformStatLine(label: String, value: String): String? {
        val cleaned = stripCompareDeltas(value)
        if (cleaned.isEmpty()) return null
        val signed = SIGNED_VALUE.find(cleaned)
        if (signed != null) {
            val range = RANGE_IN_TEXT.find(cleaned)?.value.orEmpty()
            return buildString {
                append(signed.groupValues[1])
                append(signed.groupValues[2])
                append(' ')
                append(label)
                if (range.isNotEmpty()) {
                    append(' ')
                    append(range)
                }
            }
        }
        val number = LEADING_NUMBER.find(cleaned)?.value ?: return null
        val range = RANGE_IN_TEXT.find(cleaned)?.value.orEmpty()
        return buildString {
            append(number)
            append(' ')
            append(label)
            if (range.isNotEmpty()) {
                append(' ')
                append(range)
            }
        }
    }

    private fun parseSockets(
        markdown: String,
        labeled: Map<String, String>,
    ): GemSockets {
        labeled["ячейки"]?.let { GemSockets.parse(it) }?.takeIf { it.total > 0 }?.let { return it }
        labeled["сокеты"]?.let { GemSockets.parse(it) }?.takeIf { it.total > 0 }?.let { return it }
        val section = MarkdownTables.findSection(markdown, "Ячейк", "Сокет")
        section?.body?.lines()?.forEach { line ->
            GemSockets.parse(line).takeIf { it.total > 0 }?.let { return it }
        }
        val emptyCount = Regex("""пустая ячейка""", RegexOption.IGNORE_CASE)
            .findAll(markdown)
            .count()
        if (emptyCount > 0) return GemSockets.of(total = emptyCount, empty = emptyCount)
        return GemSockets.NONE
    }

    private fun parseRequirements(markdown: String): ParsedRequirements {
        val section = MarkdownTables.findSection(markdown, "Требован")
        val body = section?.body ?: markdown
        val labeled = parseLabeled(body)
        val classes = (labeled["класс"] ?: labeled["классы"])
            ?.split(',', '/', '|')
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            .orEmpty()
        return ParsedRequirements(
            world = ItemRank.parse(labeled["мир"]).takeIf { it != ItemRank.UNKNOWN },
            level = MarkdownTables.parseIntLoose(labeled["уровень"] ?: labeled["ур"]),
            strength = MarkdownTables.parseIntLoose(labeled["сила"]),
            agility = MarkdownTables.parseIntLoose(labeled["ловкость"] ?: labeled["ловк"]),
            intellect = MarkdownTables.parseIntLoose(labeled["интеллект"] ?: labeled["инт"]),
            classes = classes,
            healthPowder = MarkdownTables.parseIntLoose(labeled["порошок здоровья"]),
            manaPowder = MarkdownTables.parseIntLoose(labeled["порошок маны"]),
        )
    }

    private val HTML_BREAK = Regex("""(?i)<br\s*/?>""")
    private val HEADING = Regex("""^(#{1,6})\s+(.+?)\s*$""")
    private val POWER_TOKEN = Regex(
        """(?i)^мощь(?:\s+предмета)?\s*[:\-–]?\s*(\d+)\b""",
    )
    private val AFFIX_ONLY = Regex("""^[+\-]\d+(?:[.,]\d+)?%?$""")
    private val LABELED_STAT = Regex(
        """^([A-Za-zА-Яа-яЁё][A-Za-zА-Яа-яЁё.\s/]{0,40}?)\s*[:\-–]\s*(.+)$""",
    )
    private val SIGNED_VALUE = Regex("""^([+\-])\s*(\d+(?:[.,]\d+)?)""")
    private val LEADING_NUMBER = Regex("""^[+\-]?\d+(?:[.,]\d+)?""")
    private val RANGE_IN_TEXT = Regex("""\[?\d+\s*[-–—]\s*\d+\]?""")
    private val RANGE_SUFFIX = Regex("""\s*\[?\d+\s*[-–—]\s*\d+\]?\s*$""")
    private val COMPARE_DELTA = Regex("""\s*\([+\-]\d+(?:[.,]\d+)?\)\s*""")
    private val METADATA_LABELS = setOf(
        "слот", "место", "тип", "вид", "kind",
        "качество", "редкость", "ранг", "уровень", "тир", "tier", "ур", "ур.",
        "мир", "класс", "классы", "ячейки", "сокеты", "требования",
    )
}
