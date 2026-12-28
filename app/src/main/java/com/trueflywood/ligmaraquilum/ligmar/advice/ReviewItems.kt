package com.trueflywood.ligmaraquilum.ligmar.advice

import com.trueflywood.ligmaraquilum.ligmar.inventory.ItemRef
import com.trueflywood.ligmaraquilum.ligmar.inventory.Place
import com.trueflywood.ligmaraquilum.ligmar.model.BackpackItem
import com.trueflywood.ligmaraquilum.ligmar.model.EquippedItem
import com.trueflywood.ligmaraquilum.ligmar.model.GemSockets
import com.trueflywood.ligmaraquilum.ligmar.model.ItemQuality
import com.trueflywood.ligmaraquilum.ligmar.model.ItemRank
import com.trueflywood.ligmaraquilum.ligmar.model.LigmarClassMatcher
import com.trueflywood.ligmaraquilum.ligmar.model.ParsedItem
import com.trueflywood.ligmaraquilum.ligmar.model.ParsedRequirements
import com.trueflywood.ligmaraquilum.ligmar.model.ParsedStat
import com.trueflywood.ligmaraquilum.ligmar.model.Slot
import com.trueflywood.ligmaraquilum.ligmar.model.StashItem
import com.trueflywood.ligmaraquilum.ligmar.parse.ItemNoteParser
import com.trueflywood.ligmaraquilum.ligmar.parse.MarkdownTables
import com.trueflywood.ligmaraquilum.ligmar.parse.ReserveItemFields

/** Требования одной вещи из колонки «Требования». */
data class ReviewRequirements(
    val base: ParsedRequirements = ParsedRequirements(),
    val vitality: Int? = null,
) {
    val level: Int? get() = base.level

    fun stats(): List<Pair<String, Int>> = listOfNotNull(
        base.strength?.let { "Сила" to it },
        base.agility?.let { "Ловкость" to it },
        base.intellect?.let { "Интеллект" to it },
        vitality?.let { "Живучесть" to it },
    )

    val isEmpty: Boolean get() = base == ParsedRequirements() && vitality == null

    companion object {
        private val KEY = Regex(
            """(?iu)(мир|уровень|ур\.|сила|ловкость|интеллект|живучесть|классы?|порошок\s+здоровья|порошок\s+маны|порошок)\s*[:\-–]?\s*""",
        )

        /** `Мир: I, Класс: Воин, Страж, Уровень: 14, Сила: 40`. null, если требований нет. */
        fun parse(raw: String?): ReviewRequirements? {
            val text = MarkdownTables.normalizeCell(raw.orEmpty().replace(ReviewItems.BREAK, ", "))
            if (text.isEmpty()) return null
            val keys = KEY.findAll(text).filter { m ->
                m.range.first == 0 || !text[m.range.first - 1].isLetter()
            }.toList()
            if (keys.isEmpty()) return null
            var req = ParsedRequirements()
            var vitality: Int? = null
            keys.forEachIndexed { i, m ->
                val end = keys.getOrNull(i + 1)?.range?.first ?: text.length
                val value = text.substring(m.range.last + 1, end).trim().trim(',', ';').trim()
                val number = Regex("""^\d+""").find(value)?.value?.toIntOrNull()
                val key = m.groupValues[1].lowercase().replace(Regex("""\s+"""), " ")
                when (key) {
                    "мир" -> {
                        val world = ItemRank.parse(value.split(',', ' ').first())
                        if (world != ItemRank.UNKNOWN) req = req.copy(world = world)
                    }
                    "уровень", "ур." -> if (number != null) req = req.copy(level = number)
                    "сила" -> if (number != null) req = req.copy(strength = number)
                    "ловкость" -> if (number != null) req = req.copy(agility = number)
                    "интеллект" -> if (number != null) req = req.copy(intellect = number)
                    "живучесть" -> if (number != null) vitality = number
                    "класс", "классы" -> {
                        val classes = value.split(',', '/', '·', ';')
                            .mapNotNull { LigmarClassMatcher.normalizeClassToken(it) }
                            .distinct()
                        if (classes.isNotEmpty()) req = req.copy(classes = classes)
                    }
                    "порошок здоровья", "порошок" -> if (number != null) req = req.copy(healthPowder = number)
                    "порошок маны" -> if (number != null) req = req.copy(manaPowder = number)
                }
            }
            return ReviewRequirements(req, vitality).takeUnless { it.isEmpty }
        }
    }
}

internal enum class FlaskKind(val label: String) { HEALTH("Флакон здоровья"), MANA("Флакон маны") }

internal data class FlaskEffect(val kind: FlaskKind, val amount: Int?, val durationSec: Int?) {
    /** Восстановление за 10 секунд. */
    val perTen: Double?
        get() {
            val a = amount ?: return null
            val d = durationSec?.takeIf { it > 0 } ?: 10
            return a * 10.0 / d
        }
}

internal enum class ReviewPlace { EQUIPPED, BACKPACK, STASH }

internal data class ReviewItem(
    val id: Int,
    val name: String,
    val slot: Slot,
    val item: ParsedItem,
    val requirements: ReviewRequirements?,
    val place: ReviewPlace,
    val owner: String?,
    val flask: FlaskEffect? = null,
    val ref: ItemRef? = null,
) {
    fun asEquipped(): EquippedItem = EquippedItem(
        slot = slot,
        name = name,
        quality = item.quality,
        rank = item.rank,
        sockets = item.gemSockets,
        power = item.power,
        enchant = item.enchant,
        stats = item.stats,
    )

    val qualityLabel: String
        get() = listOfNotNull(
            item.quality.takeIf { it != ItemQuality.UNKNOWN }?.displayName,
            item.rank.takeIf { it != ItemRank.UNKNOWN }?.label,
        ).joinToString(" ")

    val label: String get() = if (qualityLabel.isEmpty()) name else "$name ($qualityLabel)"

    val location: String
        get() = when (place) {
            ReviewPlace.EQUIPPED -> "надето: $owner"
            ReviewPlace.BACKPACK -> "рюкзак: $owner"
            ReviewPlace.STASH -> "тайник"
        }
}

/** Вещи карточек и тайника с требованиями для обзора после смены характеристик. */
internal object ReviewItems {
    val BREAK = Regex("""(?i)<br\s*/?>""")

    val GEAR_SLOTS = listOf(
        Slot.WEAPON, Slot.HELMET, Slot.CLOAK, Slot.ARMOR, Slot.AMULET,
        Slot.GLOVES, Slot.BELT, Slot.PANTS, Slot.RING, Slot.BOOTS,
    )

    private val SLOT_WORDS: List<Pair<Slot, List<String>>> = listOf(
        Slot.WEAPON to listOf("кастет", "посох", "меч", "топор", "лук", "кинжал", "стилет", "молот", "жезл", "арбалет"),
        Slot.HELMET to listOf("шлем", "капюшон", "наголов"),
        Slot.CLOAK to listOf("плащ", "наплечник", "накидк"),
        Slot.ARMOR to listOf("брон", "манти", "доспех", "кирас"),
        Slot.AMULET to listOf("кулон", "амулет", "подвеск", "кристалл", "ожерел"),
        Slot.GLOVES to listOf("перчат", "наруч", "рукавиц"),
        Slot.BELT to listOf("сумк", "рюкзак", "пояс", "ремень", "ремн"),
        Slot.PANTS to listOf("штан", "брюк", "понож"),
        Slot.RING to listOf("кольц"),
        Slot.BOOTS to listOf("ботин", "сапог", "башмак"),
    )

    private val SKIP = listOf("артефакт", "оберег", "умени", "сфер", "чертеж", "фрагмент")

    fun slotLabel(slot: Slot): String = when (slot) {
        Slot.WEAPON -> "Оружие"
        Slot.HELMET -> "Голова"
        Slot.CLOAK -> "Плечи"
        Slot.ARMOR -> "Грудь"
        Slot.AMULET -> "Шея"
        Slot.GLOVES -> "Руки"
        Slot.BELT -> "Пояс"
        Slot.PANTS -> "Ноги"
        Slot.RING, Slot.RING_2 -> "Палец"
        Slot.BOOTS -> "Ступни"
        else -> slot.displayName
    }

    fun slotOf(name: String, hint: Slot? = null, notePath: String? = null): Slot? {
        val lower = fold(name)
        if (SKIP.any { lower.contains(it) }) return null
        if (flaskKind(name) != null) return Slot.POTION
        val fromHint = hint?.let { if (it == Slot.RING_2) Slot.RING else it }
        if (fromHint != null && fromHint in GEAR_SLOTS) return fromHint
        val fromFolder = notePath?.let { ItemNoteParser.slotFromPath(it) }
        if (fromFolder != null && fromFolder in GEAR_SLOTS) return fromFolder
        val words = lower.split(Regex("""[^\p{L}]+""")).filter { it.isNotEmpty() }
        for ((slot, stems) in SLOT_WORDS) {
            if (words.any { w -> stems.any { w.startsWith(it) } }) return slot
        }
        return null
    }

    fun flaskKind(name: String): FlaskKind? {
        val lower = fold(name)
        if (!lower.contains("флакон")) return null
        return when {
            lower.contains("здоров") -> FlaskKind.HEALTH
            lower.contains("ман") -> FlaskKind.MANA
            else -> null
        }
    }

    private val FLASK_EFFECT = Regex("""(?iu)(\d+)\s*(?:ед\.?\s*)?(здоровья|маны)\s*за\s*(\d+)\s*с""")

    fun flaskEffect(kind: FlaskKind, params: String): FlaskEffect {
        val m = FLASK_EFFECT.find(params)
        if (m != null) return FlaskEffect(kind, m.groupValues[1].toIntOrNull(), m.groupValues[3].toIntOrNull())
        val plain = Regex("""(?iu)(?:здоровье|мана)\s*:\s*(\d+)""").find(params)
        return FlaskEffect(kind, plain?.groupValues?.get(1)?.toIntOrNull(), null)
    }

    fun collect(context: AdviceContext): List<ReviewItem> {
        val notes = HashMap<String, NoteVariants>()
        for (trace in context.peerNoteTraces) {
            if (!trace.noteFound || trace.noteMarkdown.isBlank()) continue
            val key = fold(trace.itemName)
            if (key !in notes) notes[key] = NoteVariants(trace.noteMarkdown, trace.notePath.orEmpty())
        }
        val out = ArrayList<ReviewItem>()
        fun add(
            name: String,
            hint: Slot?,
            quality: ItemQuality,
            rank: ItemRank,
            sockets: GemSockets,
            power: Int?,
            enchant: Int?,
            stats: List<ParsedStat>,
            raw: Map<String, String>,
            place: ReviewPlace,
            owner: String?,
            path: String,
        ) {
            val note = notes[fold(name)]
            val slot = slotOf(name, hint, note?.path) ?: return
            val params = cell(raw, "параметр", "характеристик", "стат", "свойств")
            val tier = rank.takeIf { it != ItemRank.UNKNOWN } ?: ItemRank.fromTableRaw(raw, name)
            val own = ReviewRequirements.parse(cell(raw, "требован"))
            val requirements = own
                ?: note?.requirementsFor(quality, tier, params, power)
                ?: ReserveItemFields.reqLevelFromRaw(raw)?.let { ReviewRequirements(ParsedRequirements(level = it)) }
            val gem = if (sockets.total > 0) sockets else socketsIn(params)
            val kind = flaskKind(name)
            out += ReviewItem(
                id = out.size,
                name = name,
                slot = slot,
                item = ParsedItem(
                    name = name,
                    power = power,
                    slot = slot,
                    slotLabel = slotLabel(slot),
                    tier = tier,
                    quality = quality,
                    enchant = enchant,
                    stats = stats,
                    gemSockets = gem,
                    requirements = requirements?.base ?: ParsedRequirements(),
                ),
                requirements = requirements,
                place = place,
                owner = owner,
                flask = kind?.let { flaskEffect(it, params.ifEmpty { raw.values.joinToString(", ") }) },
                ref = ItemRef(
                    place = when (place) {
                        ReviewPlace.EQUIPPED -> Place.EQUIPPED
                        ReviewPlace.BACKPACK -> Place.BACKPACK
                        ReviewPlace.STASH -> Place.STASH
                    },
                    path = path,
                    name = name,
                    quality = cell(raw, "качество", "редкость"),
                    params = params,
                ),
            )
        }
        for (card in context.characters) {
            for (e: EquippedItem in card.equipped) {
                add(e.name, e.slot, e.quality, e.rank, e.sockets, e.power, e.enchant, e.stats, e.raw,
                    ReviewPlace.EQUIPPED, card.name, card.notePath)
            }
            for (b: BackpackItem in card.backpack) {
                add(b.name, b.slotHint, b.quality, b.rank, b.sockets, b.power, b.enchant, b.stats, b.raw,
                    ReviewPlace.BACKPACK, card.name, card.notePath)
            }
        }
        for (s: StashItem in context.stash.items) {
            add(s.name, s.slotHint, s.quality, s.rank, s.sockets, s.power, s.enchant, s.stats, s.raw,
                ReviewPlace.STASH, null, context.stash.notePath)
        }
        return out
    }

    private fun cell(raw: Map<String, String>, vararg names: String): String {
        for (n in names) {
            raw.entries.firstOrNull { it.key.lowercase().contains(n) }?.let { return it.value }
        }
        return ""
    }

    private fun socketsIn(params: String): GemSockets {
        var total = 0
        var empty = 0
        for (token in params.replace(BREAK, ",").split(',')) {
            val piece = token.trim()
            val lower = piece.lowercase()
            if (!lower.contains("ячейк") && piece.none { it in "◆◇●" }) continue
            val parsed = GemSockets.parse(piece)
            if (parsed.total > 0) {
                total += parsed.total
                empty += parsed.empty
            } else if (lower.contains("пустая ячейка")) {
                total++
                empty++
            }
        }
        return GemSockets.of(total, empty)
    }

    fun fold(text: String): String = text.lowercase().replace('ё', 'е').trim()

    /** Варианты заметки предмета вместе с их требованиями. */
    class NoteVariants(markdown: String, val path: String) {
        private data class Row(val quality: ItemQuality, val rank: ItemRank, val params: String, val req: ReviewRequirements)

        private val rows: List<Row>
        private val fallback: Row?

        init {
            val list = ArrayList<Row>()
            for (table in MarkdownTables.parseTables(markdown)) {
                val q = table.columnIndex("качество", "редкость")
                val r = table.columnIndex("требован")
                if (q < 0 || r < 0) continue
                val p = table.columnIndex("параметр", "характеристик", "стат")
                for (row in table.rows) {
                    val quality = table.cell(row, q)
                    val req = ReviewRequirements.parse(table.cell(row, r)) ?: continue
                    list += Row(ItemQuality.parse(quality), ItemRank.parse(quality), table.cell(row, p), req)
                }
            }
            rows = list
            fallback = if (list.isEmpty() && MarkdownTables.findSection(markdown, "Требован") != null) {
                val note = ItemNoteParser.parse(markdown, path)
                ReviewRequirements(note.requirements).takeUnless { it.isEmpty }
                    ?.let { Row(note.quality, note.tier, "", it) }
            } else {
                null
            }
        }

        fun requirementsFor(quality: ItemQuality, rank: ItemRank, params: String, power: Int?): ReviewRequirements? {
            if (rows.isEmpty()) {
                val f = fallback ?: return null
                val qOk = f.quality == ItemQuality.UNKNOWN || quality == ItemQuality.UNKNOWN || f.quality == quality
                val rOk = f.rank == ItemRank.UNKNOWN || rank == ItemRank.UNKNOWN || f.rank == rank
                return f.req.takeIf { qOk && rOk }
            }
            val same = rows.filter {
                (quality == ItemQuality.UNKNOWN || it.quality == quality) &&
                    (rank == ItemRank.UNKNOWN || it.rank == rank)
            }
            if (same.isEmpty()) return null
            val wanted = normalize(params)
            if (wanted.isNotEmpty()) same.firstOrNull { normalize(it.params) == wanted }?.let { return it.req }
            val distinct = same.map { it.req }.distinct()
            if (distinct.size == 1) return distinct.single()
            if (power != null) {
                val byPower = same.filter { ItemNoteParser.parseStatCell(it.params).power == power }
                    .map { it.req }.distinct()
                if (byPower.size == 1) return byPower.single()
            }
            return null
        }

        private fun normalize(text: String): String =
            fold(MarkdownTables.normalizeCell(text.replace(BREAK, ","))).replace(Regex("""\s+"""), "")
    }
}
