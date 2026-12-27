package com.trueflywood.ligmaraquilum.ligmar.explain

import com.trueflywood.ligmaraquilum.ligmar.advice.Advice
import com.trueflywood.ligmaraquilum.ligmar.advice.AdviceContext
import com.trueflywood.ligmaraquilum.ligmar.advice.AdviceOutcome
import com.trueflywood.ligmaraquilum.ligmar.advice.PlaceDecision
import com.trueflywood.ligmaraquilum.ligmar.advice.PlaceKind
import com.trueflywood.ligmaraquilum.ligmar.advice.Verdict
import com.trueflywood.ligmaraquilum.ligmar.model.CharacterCard
import com.trueflywood.ligmaraquilum.ligmar.model.ItemQuality
import com.trueflywood.ligmaraquilum.ligmar.model.ItemRank
import com.trueflywood.ligmaraquilum.ligmar.model.LigmarClassMatcher
import com.trueflywood.ligmaraquilum.ligmar.model.ParsedItem
import com.trueflywood.ligmaraquilum.ligmar.model.ParsedRequirements
import com.trueflywood.ligmaraquilum.ligmar.model.ParsedStat
import com.trueflywood.ligmaraquilum.ligmar.model.Slot
import com.trueflywood.ligmaraquilum.ligmar.vision.SharedScreenshotRecognizer

/** Факты для объяснения одного уже принятого решения советника. */
data class ExplanationPrompt(
    val facts: String,
    val verdicts: List<Verdict>,
    val knownItems: Set<String>,
    val knownCharacters: Set<String>,
) {
    /** Запрос в формате чата Qwen3.5 без режима рассуждений. */
    fun chat(strict: Boolean = false): String {
        val task = if (strict) {
            "Перескажи эти факты одним абзацем из двух предложений, близко к их формулировкам. " +
                "Начни с решения и главной причины."
        } else {
            TASK
        }
        return turn("system", SYSTEM) +
            EXAMPLES.joinToString("") { (input, output) ->
                turn("user", "Факты:\n$input\n\n$TASK") + turn("assistant", output)
            } +
            turn("user", "Факты:\n$facts\n\n$task") +
            "<|im_start|>assistant\n<think>\n\n</think>\n\n"
    }

    private fun turn(role: String, text: String) = "<|im_start|>$role\n$text<|im_end|>\n"

    companion object {
        const val SYSTEM =
            "Ты объясняешь игроку решение игрового советника. Пиши по-русски, просто и коротко. " +
                "Используй только сведения из фактов. Не меняй смысл и не придумывай новых причин, " +
                "предметов и чисел. Названия предметов пиши в кавычках «»."

        private const val TASK =
            "Напиши объяснение этого решения одним абзацем из двух-трёх предложений. " +
                "Начни с решения и главной причины."

        /** Образцы стиля с условными названиями; их попадание в ответ отсекает [ExplanationGuard]. */
        private val EXAMPLES = listOf(
            "Решение советника: продать предмет.\n" +
                "Предмет: «Пример А» (Обычный II).\n" +
                "Главная причина: Никому из персонажей предмет заметно не улучшает сборку.\n" +
                "Персонаж Герой: сейчас надет «Пример Б» (Редкий II). Новый предмет не лучше надетого." to
                "Советник предлагает продать «Пример А», потому что он не улучшает сборку ни одного персонажа. " +
                "У Героя уже надет «Пример Б», и новый предмет не лучше него.",
            "Решение советника: отдать предмет Герою.\n" +
                "Предмет: «Пример А» (Эпический III).\n" +
                "Главная причина: «Пример А» Эпический III заметно лучше «Пример Б» (Обычный II).\n" +
                "Персонаж Герой: сейчас надет «Пример Б» (Обычный II). " +
                "Требования выполнены, новый предмет заметно лучше надетого." to
                "Советник советует отдать «Пример А» Герою: требования предмета выполнены, " +
                "а сам предмет заметно лучше надетого «Пример Б».",
        )
    }
}

object ExplanationPromptBuilder {
    private const val MAX_OTHERS = 3

    fun build(item: ParsedItem, outcome: AdviceOutcome, context: AdviceContext): ExplanationPrompt? {
        val main = outcome.advice.firstOrNull() ?: return null
        val known = LinkedHashSet<String>()
        val characters = LinkedHashSet<String>()
        val name = item.name?.trim().orEmpty().ifBlank { "предмет" }
        known += name
        val slot = resolveSlot(item)
        val req = LigmarClassMatcher.resolveRequirements(item.requirements, item.rawOcrText)

        val lines = ArrayList<String>()
        lines += "Решение советника: ${decision(main)}."
        lines += "Предмет: ${gear(name, item.quality, item.rank, item.power, item.enchant)}."
        val requirements = listOfNotNull(
            req.level?.let { "уровень $it" },
            req.strength?.let { "Сила $it" },
            req.agility?.let { "Ловкость $it" },
            req.intellect?.let { "Интеллект $it" },
            req.classes.takeIf { it.isNotEmpty() }?.let { "класс ${it.joinToString("/")}" },
        )
        if (requirements.isNotEmpty()) lines += "Требования предмета: ${requirements.joinToString(", ")}."
        if (item.stats.isNotEmpty()) lines += "Характеристики предмета: ${stats(item.stats, 4)}."

        val discard = main.verdict == Verdict.DISASSEMBLE || main.verdict == Verdict.SELL
        val reason = cleanReason(main.why, keepCompare = !discard).let {
            if (main.verdict == Verdict.SELL && outcome.placeDecisions.isNotEmpty()) {
                it.substringBefore("Не проходят требования:").trim()
            } else {
                it
            }
        }
        val lead = when {
            main.verdict == Verdict.DISASSEMBLE && context.characters.isNotEmpty() ->
                "Предмет не улучшает сборку ни одного персонажа. "
            else -> ""
        }
        val tail = if (main.verdict == Verdict.DISASSEMBLE) " Разбор пополняет Библиотеку чертежей." else ""
        lines += "Главная причина: $lead$reason$tail"
        outcome.advice.drop(1).firstOrNull()?.let { extra ->
            lines += "Дополнительно: ${decision(extra)}. ${cleanReason(extra.why, keepCompare = false)}"
        }

        val places = outcome.placeDecisions.filter { it.kind == PlaceKind.CHARACTER }
        val focusName = focusCharacter(main, context)
        val focus = context.characters.firstOrNull { it.name == focusName }?.takeIf { places.isNotEmpty() }
        if (focus != null) {
            characters += focus.name
            val growth = main.why.startsWith("До уровня")
            lines += characterLine(
                focus, places.firstOrNull { it.title == focus.name }, slot, known,
                detailed = true, growth = growth, req = req,
            )
        }
        if (context.characters.isEmpty() && slot.isGear()) {
            lines += "Карточки персонажей недоступны."
        }
        val others = context.characters
            .filter { it !== focus }
            .sortedByDescending { matches(it, context.selectedCharacter) }
            .take(if (discard) MAX_OTHERS else 1)
        for (card in others) {
            val place = places.firstOrNull { it.title == card.name } ?: continue
            characters += card.name
            lines += characterLine(card, place, slot, known, detailed = false)
        }

        outcome.placeDecisions.firstOrNull { it.kind == PlaceKind.STASH }?.let { stash ->
            val peer = Regex("""Лучшая вещь слота «[^»]*»: «([^»]+)»""").find(stash.detail)?.groupValues?.get(1)
            if (peer != null && stash.summary.startsWith("вещь ≥")) {
                known += peer
                lines += "В тайнике уже лежит вещь не хуже: «$peer»."
            }
        }

        val facts = lines.joinToString("\n") { sanitize(it) }
        val inventory = context.characters.flatMap { c -> c.equipped.map { it.name } + c.backpack.map { it.name } } +
            context.stash.items.map { it.name } + context.blueprints.map { it.name }
        val quoted = Regex("""«([^«»]+)»""").findAll(facts).map { it.groupValues[1] }
        known += quoted
        known += inventory.filter { it.length >= 3 && facts.contains(it) }
        return ExplanationPrompt(
            facts = facts,
            verdicts = outcome.advice.map { it.verdict },
            knownItems = known,
            knownCharacters = characters,
        )
    }

    private fun decision(advice: Advice): String {
        val who = advice.whomOrWhere?.trim().orEmpty()
        return when (advice.verdict) {
            Verdict.GIVE -> if (who.isEmpty()) "отдать предмет" else "отдать предмет ${dative(who)}"
            Verdict.EQUIP -> if (who.isEmpty()) "надеть предмет" else "надеть предмет на ${accusative(who)}"
            Verdict.KEEP -> if (who.isEmpty()) "оставить предмет" else "оставить предмет для ${genitive(who)}"
            Verdict.SWAP -> "обменять предмет"
            Verdict.STASH -> "положить предмет в тайник"
            Verdict.DISASSEMBLE -> "разобрать предмет"
            Verdict.SELL -> "продать предмет"
        }
    }

    private fun focusCharacter(advice: Advice, context: AdviceContext): String? {
        context.characters.firstOrNull { it.name == advice.whomOrWhere }?.let { return it.name }
        val growth = Regex("""лучший fit: ([^,]+),""").find(advice.why)?.groupValues?.get(1)
        if (growth != null) return growth
        if (advice.verdict == Verdict.SELL) {
            return Regex("""лучший Δ для ([^:]+):""").find(advice.why)?.groupValues?.get(1)
        }
        return null
    }

    private fun matches(card: CharacterCard, selected: String?): Boolean {
        val chosen = selected?.trim().orEmpty()
        return chosen.isNotEmpty() && (card.name.startsWith(chosen, true) || card.role?.startsWith(chosen, true) == true)
    }

    private fun characterLine(
        card: CharacterCard,
        place: PlaceDecision?,
        slot: Slot,
        known: MutableSet<String>,
        detailed: Boolean,
        growth: Boolean = false,
        req: ParsedRequirements? = null,
    ): String = buildString {
        append("Персонаж ${card.name}")
        card.level?.let { append(", уровень $it") }
        if (detailed && req != null) {
            val needed = listOfNotNull(
                req.strength?.let { "Сила" },
                req.agility?.let { "Ловкость" },
                req.intellect?.let { "Интеллект" },
            )
            val own = needed.mapNotNull { s ->
                card.stats.totalOrBase(s)?.let { "$s $it" }
            }
            if (own.isNotEmpty()) append(" (${own.joinToString(", ")})")
        }
        append(": ")
        val worn = if (slot.isGear()) card.equipped.firstOrNull { sameSlot(it.slot, slot) } else null
        if (worn != null && worn.name.isNotBlank()) {
            known += worn.name
            val rank = if (worn.rank != ItemRank.UNKNOWN) worn.rank else ItemRank.fromTableRaw(worn.raw, worn.name)
            append("сейчас надет ${gear(worn.name, worn.quality, rank, worn.power, null)}. ")
        }
        if (growth) {
            append("Предмет пригодится позже, когда персонаж поднимет уровень.")
        } else if (place != null) {
            append(placeSummary(place.summary))
        }
        if (place != null && place.summary.contains("в рюкзаке уже не хуже")) {
            Regex("""лучшая вещь слота «([^»]+)»""").find(place.detail)?.groupValues?.get(1)?.let {
                known += it
                append(" В рюкзаке уже лежит вещь не хуже: «$it».")
            }
        }
    }.trim()

    private fun placeSummary(summary: String): String {
        val main = summary.substringBefore("; в рюкзаке уже не хуже").trim()
        if (main.startsWith("не подходит")) {
            return "Предмет ему не подходит: ${plainRequirements(main.removePrefix("не подходит:").trim())}."
        }
        val delta = Regex("""Δ([+-]?\d+)""").find(main)?.groupValues?.get(1)?.toIntOrNull()
        return when {
            main.startsWith("слот пуст") -> "Требования выполнены, этот слот свободен."
            delta == null -> ""
            main.startsWith("значимое") -> "Требования выполнены, новый предмет заметно лучше надетого."
            main.startsWith("мягкое") -> "Требования выполнены, новый предмет немного лучше надетого."
            delta > 0 -> "Требования выполнены, новый предмет чуть лучше надетого."
            else -> "Новый предмет не лучше надетого."
        }
    }

    /** Убирает служебные оценки и сокращает сравнение характеристик. */
    internal fun cleanReason(why: String, keepCompare: Boolean): String {
        var text = why
        val compareAt = text.indexOf("Характеристики vs «")
        if (compareAt >= 0) {
            val head = text.substring(0, compareAt).trim()
            val tail = text.substring(compareAt)
            val end = Regex("""Вклад профиля [+-]?\d+\.""").find(tail)
            val compare = if (end != null) tail.substring(0, end.range.first) else tail
            val rest = if (end != null) tail.substring(end.range.last + 1).trim() else ""
            val short = if (keepCompare) shortCompare(compare) else ""
            text = listOf(head, short, rest).filter { it.isNotEmpty() }.joinToString(" ")
        }
        text = text
            .replace(Regex("""\s*\(лучший Δ для [^)]*\)"""), "")
            .replace(Regex("""лучший fit: ([^,]+), ур\. (\d+)"""), "$1, уровень $2")
            .replace(Regex("""Профиль [^.]*·[^.]*\.\s*"""), "")
            .replace(Regex("""Статы «([^»]+)» в заметке Aquilum не найдены — сравнение по качеству и рангу\.""")) {
                if (keepCompare) "Характеристики «${it.groupValues[1]}» неизвестны, сравнение по качеству и рангу." else ""
            }
            .replace(Regex(""", ◆ пусто (\d+)/(\d+)"""), "")
            .replace(Regex("""Пустых ячеек ◆: (\d+)\."""), "")
            .replace("по классу/статам", "по классу и характеристикам")
            .replace(" vs ", " против ")
            .replace("Аффиксы не в чертеже:", "В чертеже ещё нет аффиксов:")
            .replace(
                "Полная логика recommend-flask ещё не портирована — не продавать автоматически; оставьте в рюкзаке/поясе.",
                "Флаконы советник пока не оценивает подробно, поэтому предлагает оставить его.",
            )
            .replace(Regex("""Сборка [^:]+: .*?(?=\s*(?:По сравнению с|Характеристики «|Заметность:|$))"""), "")
            .replace(Regex("""Роль: [^.]*\.\s*"""), "")
            .replace(Regex("""До уровня (\d+) не хватает (\d+) \(у ([^)]+?) сейчас (\d+)\)""")) {
                val need = it.groupValues[1]
                val who = it.groupValues[3]
                val have = it.groupValues[4]
                "${dative(who).replaceFirstChar(Char::uppercase)} пока не хватает уровня: сейчас $have, нужен $need"
            }
            .replace(Regex("""«[^»]+»[^«».]*— можно продать\.\s*"""), "")
            .let(::plainRequirements)
        val flat = text.replace(Regex("""\s+"""), " ").trim()
        return if (flat.length <= 520) flat else flat.take(520).substringBeforeLast(' ') + "…"
    }

    private fun plainRequirements(text: String): String = text
        .replace(Regex("""класс \(нужен ([^,]+), у персонажа ([^)]+)\)"""), "предмет для класса $1, а это $2")
        .replace(Regex("""уровень \(нужен (\d+), у персонажа (\d+)\)"""), "нужен уровень $1, а у персонажа $2")
        .replace(Regex("""(Сила|Ловкость|Интеллект) \(нужно (\d+), у персонажа (\d+)\)"""), "нужна $1 $2, а у персонажа $3")
        .replace(Regex("""(Сила|Ловкость|Интеллект) \(нужно (\d+), у персонажа нет данных\)"""), "нужна $1 $2, а в карточке её нет")
        .replace(Regex("""тип \(нужен ([^,]+), предмет ([^)]+)\)"""), "персонажу нужен тип $1, а это $2")
        .replace(Regex("""сет \(нужен ([^,]+), предмет ([^)]+)\)"""), "персонажу нужен сет $1, а это $2")
        .replace("нужна Интеллект", "нужен Интеллект")
        .replace(Regex("""(нужен Интеллект \d+, а в карточке) её нет"""), "$1 его нет")

    private val CASES = mapOf(
        "Воин" to Triple("Воину", "Воина", "Воина"),
        "Маг" to Triple("Магу", "Мага", "Мага"),
        "Убийца" to Triple("Убийце", "Убийцу", "Убийцы"),
        "Лучник" to Triple("Лучнику", "Лучника", "Лучника"),
        "Жрец" to Triple("Жрецу", "Жреца", "Жреца"),
        "Страж" to Triple("Стражу", "Стража", "Стража"),
    )

    private fun inflect(name: String, pick: (Triple<String, String, String>) -> String, fallback: String): String {
        val head = CASES.keys.firstOrNull { name == it || name.startsWith("$it(") || name.startsWith("$it ") }
            ?: return "$fallback $name"
        return pick(CASES.getValue(head)) + name.removePrefix(head)
    }

    private fun dative(name: String) = inflect(name, { it.first }, "персонажу")
    private fun accusative(name: String) = inflect(name, { it.second }, "персонажа")
    private fun genitive(name: String) = inflect(name, { it.third }, "персонажа")

    private fun shortCompare(compare: String): String {
        val peer = Regex("""«([^»]+)»""").find(compare)?.groupValues?.get(1) ?: return ""
        val deltas = Regex("""([^:;]+?) (-?[\d.]+) → (-?[\d.]+) \([+-]?[\d.]+, [^)]+\)""")
            .findAll(compare.substringAfter("»", ""))
            .take(3)
            .map { "${it.groupValues[1].trim()} ${it.groupValues[3]} вместо ${it.groupValues[2]}" }
            .toList()
        if (deltas.isEmpty()) return ""
        return "По сравнению с «$peer»: ${deltas.joinToString(", ")}."
    }

    private fun gear(name: String, quality: ItemQuality, rank: ItemRank, power: Int?, enchant: Int?): String {
        val qr = listOfNotNull(
            quality.takeIf { it != ItemQuality.UNKNOWN }?.displayName,
            rank.takeIf { it != ItemRank.UNKNOWN }?.label,
        ).joinToString(" ")
        val parts = listOfNotNull(
            qr.takeIf { it.isNotEmpty() },
            power?.let { "мощь $it" },
            enchant?.takeIf { it > 0 }?.let { "заточка +$it" },
        )
        return if (parts.isEmpty()) "«$name»" else "«$name» (${parts.joinToString(", ")})"
    }

    private fun stats(stats: List<ParsedStat>, limit: Int): String =
        stats.take(limit).joinToString(", ") { SharedScreenshotRecognizer.formatStatLine(it) }

    private fun sanitize(text: String): String =
        text.replace("<|", "<").replace("|>", ">").replace("<think>", "").replace("</think>", "")

    private fun resolveSlot(item: ParsedItem): Slot {
        if (item.slot != Slot.UNKNOWN) return item.slot
        for (candidate in listOfNotNull(item.slotLabel, item.kind, item.name)) {
            val parsed = Slot.parse(candidate)
            if (parsed != Slot.UNKNOWN && parsed != Slot.OTHER) return parsed
        }
        return Slot.UNKNOWN
    }

    private fun Slot.isGear(): Boolean = this != Slot.UNKNOWN && this != Slot.OTHER && this != Slot.POTION

    private fun sameSlot(a: Slot, b: Slot): Boolean {
        if (a == b) return true
        val rings = setOf(Slot.RING, Slot.RING_2)
        return a in rings && b in rings
    }
}
