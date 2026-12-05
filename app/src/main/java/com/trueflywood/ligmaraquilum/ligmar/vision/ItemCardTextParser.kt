package com.trueflywood.ligmaraquilum.ligmar.vision

import com.trueflywood.ligmaraquilum.ligmar.model.GemSockets
import com.trueflywood.ligmaraquilum.ligmar.model.ItemQuality
import com.trueflywood.ligmaraquilum.ligmar.model.ItemRank
import com.trueflywood.ligmaraquilum.ligmar.model.ParsedEffect
import com.trueflywood.ligmaraquilum.ligmar.model.ParsedItem
import com.trueflywood.ligmaraquilum.ligmar.model.ParsedRequirements
import com.trueflywood.ligmaraquilum.ligmar.model.ParsedStat
import com.trueflywood.ligmaraquilum.ligmar.model.Slot

/**
 * Детерминированный разбор текста tooltip предмета (выход OCR / фикстурный ocr.txt).
 * JVM-дружелюбен: без Android API.
 */
class ItemCardTextParser {

    fun parse(ocrText: String): ParsedItem {
        val lines = ocrText.lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        if (lines.isEmpty()) {
            return ParsedItem(rawOcrText = ocrText, confidence = 0f)
        }

        var name: String? = null
        var power: Int? = null
        var slotLabel: String? = null
        var tier: ItemRank = ItemRank.UNKNOWN
        var quality: ItemQuality = ItemQuality.UNKNOWN
        var enchant: Int? = null
        val stats = ArrayList<ParsedStat>()
        var emptySockets = 0
        var inRequirements = false
        var world: ItemRank? = null
        var level: Int? = null
        var strength: Int? = null
        var agility: Int? = null
        var intellect: Int? = null
        val classes = ArrayList<String>()
        var healthPowder: Int? = null
        var manaPowder: Int? = null
        var effect: ParsedEffect? = null
        var activationNote: String? = null
        var kind: String? = null
        val pendingRangeFor = ArrayList<Int>()

        for (raw in lines) {
            val line = raw.replace('\u00A0', ' ').trim()

            val lowerProbe = line.lowercase()
            if (lowerProbe == "требования") {
                inRequirements = true
                continue
            }

            if (lowerProbe.contains("пустая ячейка") || line == "◆" || line == "◇") {
                emptySockets++
                continue
            }

            val enchantMatch = ENCHANT_LINE.find(line)
            if (enchantMatch != null) {
                val n = enchantMatch.groupValues[1].toInt()
                if (enchant == null && stats.isEmpty()) {
                    // Заточка в шапке карточки (до статов).
                    enchant = n
                } else if (stats.isNotEmpty()) {
                    val idx = stats.lastIndex
                    val prev = stats[idx]
                    stats[idx] = prev.copy(bonus = n.toDouble(), fromEnchant = true)
                } else {
                    enchant = n
                }
                continue
            }

            // Java (?i) без UNICODE_CASE не матчит кириллицу — сравниваем в lowercase.
            val lowerLine = lowerProbe
            if (lowerLine.startsWith("мощь") || lowerLine.startsWith("сила предмета")) {
                power = INT.find(line)?.value?.toIntOrNull()
                continue
            }

            val flaskMatch = FLASK_EFFECT.find(lowerLine)
            if (flaskMatch != null) {
                val amount = flaskMatch.groupValues[1].toInt()
                val what = flaskMatch.groupValues[2]
                val duration = flaskMatch.groupValues[3].toInt()
                effect = ParsedEffect(
                    restores = if (what.startsWith("здоров")) "health" else "mana",
                    amount = amount,
                    durationSec = duration,
                    text = line,
                )
                kind = "potion"
                continue
            }

            if (lowerLine.contains("для активации") || lowerLine.contains("необходим порошок")) {
                activationNote = line
                kind = kind ?: "potion"
                continue
            }

            if (inRequirements) {
                when {
                    line.startsWith("Мир", ignoreCase = true) ->
                        world = ItemRank.parse(line.substringAfter(' ').trim())
                    line.startsWith("Уровень", ignoreCase = true) ->
                        level = INT.find(line)?.value?.toIntOrNull()
                    line.startsWith("Сила", ignoreCase = true) ->
                        strength = INT.find(line)?.value?.toIntOrNull()
                    line.startsWith("Ловкость", ignoreCase = true) ->
                        agility = INT.find(line)?.value?.toIntOrNull()
                    line.startsWith("Интеллект", ignoreCase = true) ->
                        intellect = INT.find(line)?.value?.toIntOrNull()
                    line.startsWith("Класс", ignoreCase = true) -> {
                        val body = line.substringAfter(' ').trim()
                        classes += body.split(',', '/', ' ')
                            .map { it.trim() }
                            .filter { it.isNotEmpty() }
                    }
                    line.contains("порошок здоровья", ignoreCase = true) ->
                        healthPowder = INT.find(line)?.value?.toIntOrNull()
                    line.contains("порошок маны", ignoreCase = true) ->
                        manaPowder = INT.find(line)?.value?.toIntOrNull()
                }
                continue
            }

            val rangeOnly = RANGE_ONLY.find(line)
            if (rangeOnly != null && pendingRangeFor.isNotEmpty()) {
                val idx = pendingRangeFor.removeAt(pendingRangeFor.lastIndex)
                val prev = stats[idx]
                stats[idx] = prev.copy(
                    rangeMin = rangeOnly.groupValues[1].toDouble(),
                    rangeMax = rangeOnly.groupValues[2].toDouble(),
                )
                continue
            }

            val bonusOnly = BONUS_ONLY.find(line)
            if (bonusOnly != null && stats.isNotEmpty() && ENCHANT_LINE.matches(line).not()) {
                // "+6" after a stat — enchant bonus; plain "+2" enchant already handled above
                val idx = stats.lastIndex
                val prev = stats[idx]
                stats[idx] = prev.copy(
                    bonus = bonusOnly.groupValues[1].toDouble(),
                    fromEnchant = true,
                )
                continue
            }

            if (ROMAN_ONLY.matches(line)) {
                tier = ItemRank.parse(line)
                continue
            }

            val qualityCandidate = ItemQuality.parse(line)
            if (qualityCandidate != ItemQuality.UNKNOWN && line.length <= 16 &&
                !line.contains(' ')
            ) {
                quality = qualityCandidate
                continue
            }
            // «Обычный» / «Обыкновенный» may be single token
            if (qualityCandidate != ItemQuality.UNKNOWN &&
                (line.equals("Обычный", true) || line.equals("Обыкновенный", true) ||
                    line.equals("Редкий", true) || line.equals("Эпический", true) ||
                    line.equals("Легендарный", true) || line.equals("Необычный", true))
            ) {
                quality = qualityCandidate
                continue
            }

            // Только явные подписи слота UI — не путать с именами («Плащ», «Посох», «Кастеты»).
            if (KNOWN_SLOT_LABELS.any { it.equals(line, ignoreCase = true) }) {
                slotLabel = line
                continue
            }

            val attackRange = ATTACK_RANGE.find(line)
            if (attackRange != null) {
                val label = attackRange.groupValues[1].trim()
                val key = statKey(label) ?: "physicalAttack"
                stats.add(
                    ParsedStat(
                        key = key,
                        label = label,
                        min = attackRange.groupValues[2].toDouble(),
                        max = attackRange.groupValues[3].toDouble(),
                    ),
                )
                continue
            }

            val statMatch = STAT_LINE.find(line)
            if (statMatch != null) {
                val label = statMatch.groupValues[1].trim()
                val key = statKey(label)
                val num = statMatch.groupValues[2].replace(',', '.').toDoubleOrNull()
                val unit = statMatch.groupValues[3].ifBlank { null }
                if (key != null && num != null) {
                    stats.add(
                        ParsedStat(
                            key = key,
                            label = label,
                            value = num,
                            unit = unit,
                        ),
                    )
                    pendingRangeFor.add(stats.lastIndex)
                    continue
                }
            }

            if (name == null && looksLikeName(line)) {
                name = line
                continue
            }

            if (power == null && name != null && INT.matches(line) && line.length <= 4) {
                power = line.toIntOrNull()
            }
        }

        val slot = Slot.parse(slotLabel)
        if (kind == null && slot == Slot.POTION) kind = "potion"

        val sockets = if (emptySockets > 0) {
            GemSockets(total = emptySockets, empty = emptySockets)
        } else {
            GemSockets.NONE
        }

        val filled = listOfNotNull(
            name,
            power,
            slotLabel,
            tier.takeIf { it != ItemRank.UNKNOWN },
            quality.takeIf { it != ItemQuality.UNKNOWN },
        )
        val confidence = (filled.size / 5f).coerceIn(0f, 1f)

        return ParsedItem(
            name = name,
            power = power,
            slotLabel = slotLabel,
            slot = slot,
            tier = tier,
            quality = quality,
            enchant = enchant,
            stats = stats,
            gemSockets = sockets,
            requirements = ParsedRequirements(
                world = world,
                level = level,
                strength = strength,
                agility = agility,
                intellect = intellect,
                classes = classes,
                healthPowder = healthPowder,
                manaPowder = manaPowder,
            ),
            kind = kind,
            effect = effect,
            activationNote = activationNote,
            rawOcrText = ocrText,
            confidence = confidence,
        )
    }

    private fun looksLikeName(line: String): Boolean {
        if (line.length < 3 || line.length > 48) return false
        if (line.any { it.isDigit() } && line.none { it.isLetter() }) return false
        if (ROMAN_ONLY.matches(line)) return false
        val lower = line.lowercase()
        if (lower.startsWith("мощь") || lower.startsWith("сила предмета")) return false
        if (KNOWN_SLOT_LABELS.any { it.equals(line, ignoreCase = true) }) return false
        val q = ItemQuality.parse(line)
        if (q != ItemQuality.UNKNOWN && line.length <= 16) return false
        return line.first().isLetter()
    }

    private fun statKey(label: String): String? {
        val l = label.lowercase()
        return when {
            l.contains("физ") && l.contains("атак") -> "physicalAttack"
            l.contains("маг") && l.contains("атак") -> "magicAttack"
            l.contains("скорость атак") -> "attackSpeed"
            l.startsWith("мана") && !l.contains("восст") -> "mana"
            l.contains("восстановление маны") || l.contains("регенерация маны") -> "manaRegen"
            l.startsWith("здоров") && !l.contains("восст") -> "health"
            l.contains("восстановление здоровья") || l.contains("регенерация здоровья") -> "healthRegen"
            l.startsWith("защит") -> "defense"
            l.startsWith("уклон") -> "evasion"
            l.startsWith("сопрот") -> "resistance"
            l.startsWith("точн") -> "accuracy"
            l.startsWith("сила") -> "strength"
            l.startsWith("ловкост") -> "agility"
            l.startsWith("интеллект") -> "intellect"
            l.startsWith("скрытн") -> "stealth"
            l.startsWith("живуч") || l.startsWith("vital") -> "vitality"
            l.startsWith("заметн") || l.startsWith("видимост") -> "visibility"
            l.contains("получаемый") && l.contains("физ") -> "physicalDamageTaken"
            l.contains("снижение требований") -> "requirementsReduction"
            else -> null
        }
    }

    companion object {
        private val KNOWN_SLOT_LABELS = listOf(
            "Голова", "Грудь", "Ноги", "Ступни", "Руки", "Пояс",
            "Оружие", "Палец", "Шея", "Плечи", "Зелье", "Щит",
        )

        private val INT = Regex("""\d+""")
        private val ENCHANT_LINE = Regex("""^\+(\d{1,2})$""")
        private val ROMAN_ONLY = Regex("""^(VIII|VII|VI|IV|V|III|II|I)$""", RegexOption.IGNORE_CASE)
        private val RANGE_ONLY = Regex("""^(\d+)\s*[-–—]\s*(\d+)$""")
        private val BONUS_ONLY = Regex("""^\+(\d+(?:[.,]\d+)?)$""")
        private val STAT_LINE = Regex(
            """^([A-Za-zА-Яа-яЁё][A-Za-zА-Яа-яЁё\s/]+?)\s+(-?\d+(?:[.,]\d+)?)(?:\s*(%|удар/с))?$""",
        )
        private val ATTACK_RANGE = Regex(
            """^([A-Za-zА-Яа-яЁё][A-Za-zА-Яа-яЁё\s]+?)\s+(\d+)\s*[-–—]\s*(\d+)$""",
        )
        private val FLASK_EFFECT = Regex(
            """восстанавливает\s+(\d+)\s+(здоровья|маны)\s+за\s+(\d+)\s*с""",
            RegexOption.IGNORE_CASE,
        )
    }
}
