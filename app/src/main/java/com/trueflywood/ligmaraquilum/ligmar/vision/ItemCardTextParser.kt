package com.trueflywood.ligmaraquilum.ligmar.vision

import com.trueflywood.ligmaraquilum.ligmar.model.GemSockets
import com.trueflywood.ligmaraquilum.ligmar.model.LigmarClassMatcher
import com.trueflywood.ligmaraquilum.ligmar.model.ItemQuality
import com.trueflywood.ligmaraquilum.ligmar.model.ItemRank
import com.trueflywood.ligmaraquilum.ligmar.model.ParsedEffect
import com.trueflywood.ligmaraquilum.ligmar.model.ParsedItem
import com.trueflywood.ligmaraquilum.ligmar.model.ParsedRequirements
import com.trueflywood.ligmaraquilum.ligmar.model.ParsedStat
import com.trueflywood.ligmaraquilum.ligmar.model.Slot
import com.trueflywood.ligmaraquilum.ligmar.model.StatKind

/**
 * Детерминированный разбор текста tooltip предмета (выход OCR / фикстурный ocr.txt).
 * JVM-дружелюбен: без Android API.
 *
 * Поддерживает и «классический» layout фикстур, и живой UI:
 * `85 Мощь предмета`, `III уровень — Эпический`, `27 Маг. атака` (+compare-дельты отбрасываются),
 * `+5 Меткость [4 - 8]`.
 */
class ItemCardTextParser {

    fun parse(
        ocrText: String,
        knownTier: ItemRank = ItemRank.UNKNOWN,
    ): ParsedItem {
        val lines = ocrText.lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !OcrTextNormalizer.isJunkOcrLine(it) }
        if (lines.isEmpty()) {
            return ParsedItem(rawOcrText = ocrText, confidence = 0f)
        }

        val nameCandidates = ArrayList<NameCandidate>()
        var power: Int? = null
        var slotLabel: String? = null
        var tier: ItemRank = ItemRank.UNKNOWN
        var quality: ItemQuality = ItemQuality.UNKNOWN
        var enchant: Int? = null
        val stats = ArrayList<ParsedStat>()
        var emptySockets = 0
        var filledSockets = 0
        var inRequirements = false
        var world: ItemRank? = null
        var level: Int? = null
        /** Качество строки уровня: выше = надёжнее (`Уровень: 17` > обрывок). */
        var levelQuality = -1
        val strength = RequirementStat()
        val agility = RequirementStat()
        val intellect = RequirementStat()
        val classes = ArrayList<String>()
        var healthPowder: Int? = null
        var manaPowder: Int? = null
        var effect: ParsedEffect? = null
        var activationNote: String? = null
        var kind: String? = null
        val pendingRangeFor = ArrayList<Int>()

        for (raw in lines) {
            val line = OcrTextNormalizer.markGemLine(
                OcrTextNormalizer.stripInventoryCompareArtifacts(
                    THOUSANDS_IN_POWER.replace(raw.replace('\u00A0', ' ').trim(), "$1$2"),
                ),
            )
            val lowerProbe = line.lowercase()

            if (lowerProbe == "требования") {
                inRequirements = true
                continue
            }

            // Заголовок окна — не имя предмета.
            if (lowerProbe == "предмет") continue

            if (lowerProbe.contains("пустая ячейка") || line == "◆" || line == "◇") {
                emptySockets++
                continue
            }

            val enchantMatch = ENCHANT_LINE.find(line)
            if (enchantMatch != null) {
                val n = enchantMatch.groupValues[1].toInt()
                if (enchant == null && stats.isEmpty()) {
                    enchant = n
                } else if (stats.isNotEmpty()) {
                    val idx = stats.lastIndex
                    val prev = stats[idx]
                    stats[idx] = prev.copy(
                        bonus = n.toDouble(),
                        fromEnchant = true,
                        kind = StatKind.ENCHANT,
                    )
                } else {
                    enchant = n
                }
                continue
            }

            val lowerLine = lowerProbe

            // `85 Мощь предмета` / `85 Мощь предмета 2` (мусор от иконок)
            val powerInline = POWER_INLINE.find(line)
            if (powerInline != null) {
                power = powerInline.groupValues[1].toIntOrNull()
                    ?: powerInline.groupValues.getOrNull(2)?.toIntOrNull()
                continue
            }
            if (lowerLine.contains("мощь") && INT.containsMatchIn(line)) {
                // Берём первое число строки как мощь, если есть «мощь».
                power = INT.find(line)?.value?.toIntOrNull() ?: power
                continue
            }

            // Требования раньше tier-строки: «Уровень: 19» ≠ «Уровень Эпический».
            if (REQ_WORLD.find(line) != null) {
                inRequirements = true
                val body = line.substringAfter(':', line.substringAfter(' ')).trim()
                world = preferWorld(world, ItemRank.parse(body))
                continue
            }
            if (REQ_LEVEL.find(line) != null) {
                inRequirements = true
                val chosen = preferRequirementLevel(level, levelQuality, line)
                level = chosen.first
                levelQuality = chosen.second
                continue
            }

            // `III уровень — Эпический` / `Уровень Эпический` (не «Уровень 7» из требований)
            val tierQuality = TIER_QUALITY.find(line)
            if (tierQuality != null) {
                val roman = tierQuality.groupValues[1]
                val rest = tierQuality.groupValues[2].trim().trimStart('—', '–', '-', ' ')
                val parsedTier = parseTierToken(roman)
                val q = ItemQuality.parse(rest)
                // «Уровень 7» даёт rest=цифру без качества — не tier-строка, падаем дальше.
                if (parsedTier != ItemRank.UNKNOWN || q != ItemQuality.UNKNOWN) {
                    if (parsedTier != ItemRank.UNKNOWN) tier = parsedTier
                    if (q != ItemQuality.UNKNOWN) quality = q
                    continue
                }
            }
            if (lowerLine.contains("уровень") && !lowerLine.contains(':') &&
                qualityOnTierLine(line) != ItemQuality.UNKNOWN
            ) {
                val q = qualityOnTierLine(line)
                if (q != ItemQuality.UNKNOWN) quality = q
                val roman = ROMAN_TOKEN.find(line)?.value
                if (roman != null) {
                    val parsedTier = parseTierToken(roman)
                    if (parsedTier != ItemRank.UNKNOWN) tier = parsedTier
                }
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

            val rangeProbe = OcrTextNormalizer.fixNumericRanges(line)
            val rangeOnlyEarly = RANGE_ONLY.find(rangeProbe)
            val rangeBracketEarly = RANGE_BRACKET.find(rangeProbe)
            if ((rangeOnlyEarly != null || rangeBracketEarly != null) && pendingRangeFor.isNotEmpty()) {
                val rangeMatch = rangeOnlyEarly ?: rangeBracketEarly!!
                val idx = pendingRangeFor.removeAt(0)
                val prev = stats[idx]
                stats[idx] = prev.copy(
                    rangeMin = rangeMatch.groupValues[1].toDouble(),
                    rangeMax = rangeMatch.groupValues[2].toDouble(),
                )
                continue
            }

            if (inRequirements) {
                when {
                    line.startsWith("Мир", ignoreCase = true) ->
                        world = preferWorld(
                            world,
                            ItemRank.parse(line.substringAfter(':', line.substringAfter(' ')).trim()),
                        )
                    line.startsWith("Уровень", ignoreCase = true) -> {
                        val chosen = preferRequirementLevel(level, levelQuality, line)
                        level = chosen.first
                        levelQuality = chosen.second
                    }
                    line.startsWith("Сила", ignoreCase = true) ->
                        strength.offer(line)
                    line.startsWith("Ловкость", ignoreCase = true) ->
                        agility.offer(line)
                    line.startsWith("Интеллект", ignoreCase = true) ->
                        intellect.offer(line)
                    line.startsWith("Класс", ignoreCase = true) -> {
                        classes += parseClassBody(line)
                    }
                    line.contains("порошок здоровья", ignoreCase = true) ->
                        healthPowder = INT.find(line)?.value?.toIntOrNull()
                    line.contains("порошок маны", ignoreCase = true) ->
                        manaPowder = INT.find(line)?.value?.toIntOrNull()
                }
                continue
            }

            val rangeOnly = RANGE_ONLY.find(OcrTextNormalizer.fixNumericRanges(line))
            if (rangeOnly != null && pendingRangeFor.isNotEmpty()) {
                val idx = pendingRangeFor.removeAt(0)
                val prev = stats[idx]
                stats[idx] = prev.copy(
                    rangeMin = rangeOnly.groupValues[1].toDouble(),
                    rangeMax = rangeOnly.groupValues[2].toDouble(),
                )
                continue
            }
            val rangeBracket = RANGE_BRACKET.find(OcrTextNormalizer.fixNumericRanges(line))
            if (rangeBracket != null && pendingRangeFor.isNotEmpty()) {
                val idx = pendingRangeFor.removeAt(0)
                val prev = stats[idx]
                stats[idx] = prev.copy(
                    rangeMin = rangeBracket.groupValues[1].toDouble(),
                    rangeMax = rangeBracket.groupValues[2].toDouble(),
                )
                continue
            }

            val bonusOnly = BONUS_ONLY.find(line)
            if (bonusOnly != null && stats.isNotEmpty() && ENCHANT_LINE.matches(line).not()) {
                val idx = stats.lastIndex
                val prev = stats[idx]
                stats[idx] = prev.copy(
                    bonus = bonusOnly.groupValues[1].toDouble(),
                    fromEnchant = true,
                    kind = StatKind.ENCHANT,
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
            if (qualityCandidate != ItemQuality.UNKNOWN &&
                (line.equals("Обычный", true) || line.equals("Обыкновенный", true) ||
                    line.equals("Редкий", true) || line.equals("Эпический", true) ||
                    line.equals("Легендарный", true) || line.equals("Необычный", true))
            ) {
                quality = qualityCandidate
                continue
            }

            val matchedSlot = matchKnownSlotLabel(line)
            if (matchedSlot != null) {
                slotLabel = matchedSlot
                continue
            }

            if (OcrTextNormalizer.isGemLine(line)) {
                val gem = PLUS_AFFIX.find(line.removePrefix("♦").trim())
                val label = gem?.groupValues?.get(4)?.trim().orEmpty()
                val key = statKey(label)
                if (gem != null && key != null) {
                    filledSockets++
                    stats.add(
                        ParsedStat(
                            key = key,
                            label = label,
                            value = gem.groupValues[2].toDouble(),
                            kind = StatKind.AFFIX,
                        ),
                    )
                    continue
                }
            }

            // `+5 Меткость` / `-1% Получаемый физ. урон 1-1` / `+3 Ловкость [1-4]`
            // OCR часто ломает диапазон: `+9 Максимальный урон ["- 38]` — всё равно аффикс, не имя.
            val plusLine = OcrTextNormalizer.fixNumericRanges(line)
                .replace(Regex("""(\])\s*[‘’“”«»'"`‹›\[\]]+\s*$"""), "$1")
                .replace(Regex("""[‹›'"`‘’“”«»]+$"""), "")
                .trim()
            val plusAffix = PLUS_AFFIX.find(plusLine)
                ?: PLUS_AFFIX_LOOSE.find(plusLine)
                ?: PLUS_AFFIX_BROKEN_TAIL.find(plusLine)
            if (plusAffix != null) {
                val sign = if (plusAffix.groupValues[1] == "-") -1.0 else 1.0
                val magnitude = plusAffix.groupValues[2].toDouble()
                val unit = plusAffix.groupValues[3].takeIf { it.isNotBlank() }
                var label = plusAffix.groupValues[4].trim()
                    .replace(Regex("""\s*\[.*$"""), "")
                    .replace(Regex("""\s+\d+\s*[-–—]\s*\d+\s*$"""), "")
                    .trim()
                val key = statKey(label)
                if (key != null && key in CANONICAL_STAT_LABELS) {
                    label = OcrTextNormalizer.stripTrailingStatJunk(label)
                    label = label.replaceFirstChar { it.uppercaseChar() }
                }
                if (key != null) {
                    val value = sign * magnitude
                    val rMin = plusAffix.groupValues.getOrNull(5)?.takeIf { it.isNotBlank() }
                        ?.let { OcrTextNormalizer.fixDigitsInToken(it) }?.toDoubleOrNull()
                    val rMax = plusAffix.groupValues.getOrNull(6)?.takeIf { it.isNotBlank() }
                        ?.let { OcrTextNormalizer.fixDigitsInToken(it) }?.toDoubleOrNull()
                    stats.add(
                        ParsedStat(
                            key = key,
                            label = label,
                            value = value,
                            rangeMin = rMin,
                            rangeMax = rMax,
                            unit = unit,
                            kind = StatKind.AFFIX,
                        ),
                    )
                    if (rMin == null) pendingRangeFor.add(stats.lastIndex)
                    continue
                }
            }

            // `0.83 удар/с` — скорость атаки оружия.
            val attackSpeed = ATTACK_SPEED.find(line)
            if (attackSpeed != null) {
                val value = attackSpeed.groupValues[1].replace(',', '.').toDoubleOrNull()
                if (value != null) {
                    stats.add(
                        ParsedStat(
                            key = "attackSpeed",
                            label = "Скорость атаки",
                            value = value,
                            unit = " удар/с",
                            kind = StatKind.BASE,
                        ),
                    )
                    continue
                }
            }

            // `27 Маг. атака (+24)` / `116 Защита (-209) |` — compare vs надетое, не стат.
            // `140 Защита ы` — хвост OCR-мусора после ярлыка.
            val valueFirst = VALUE_FIRST_STAT.find(line)
            if (valueFirst != null) {
                var label = OcrTextNormalizer.stripInventoryCompareArtifacts(
                    valueFirst.groupValues[2].trim(),
                )
                label = COMPARE_DELTA_TAIL.replace(label, "").trim()
                label = OcrTextNormalizer.stripTrailingStatJunk(label)
                val key = statKey(label)
                if (key != null) {
                    val value = valueFirst.groupValues[1].replace(',', '.').toDouble()
                    val unit = if (key == "attackSpeed") " удар/с" else null
                    val displayLabel = if (key == "attackSpeed") {
                        "Скорость атаки"
                    } else {
                        canonicalStatLabel(key, label)
                    }
                    stats.add(
                        ParsedStat(
                            key = key,
                            label = displayLabel,
                            value = value,
                            unit = unit,
                            kind = StatKind.BASE,
                        ),
                    )
                    continue
                }
            }

            // `148-349 Физ. атака` (value-first, live UI)
            val attackRangePrefix = ATTACK_RANGE_PREFIX.find(line)
            if (attackRangePrefix != null) {
                val label = attackRangePrefix.groupValues[3].trim()
                val key = statKey(label)
                if (key != null) {
                    stats.add(
                        ParsedStat(
                            key = key,
                            label = label,
                            min = attackRangePrefix.groupValues[1].toDouble(),
                            max = attackRangePrefix.groupValues[2].toDouble(),
                            kind = StatKind.BASE,
                        ),
                    )
                    continue
                }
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
                        kind = StatKind.BASE,
                    ),
                )
                continue
            }

            // `Класс: Страж` иногда до/вне явного блока требований.
            if (line.startsWith("Класс", ignoreCase = true)) {
                inRequirements = true
                classes += parseClassBody(line)
                continue
            }

            val statMatch = STAT_LINE.find(line)
            if (statMatch != null) {
                val label = OcrTextNormalizer.stripTrailingStatJunk(statMatch.groupValues[1].trim())
                val key = statKey(label)
                val num = statMatch.groupValues[2].replace(',', '.').toDoubleOrNull()
                val unit = statMatch.groupValues[3].ifBlank { null }
                if (key != null && num != null) {
                    stats.add(
                        ParsedStat(
                            key = key,
                            label = canonicalStatLabel(key, label),
                            value = num,
                            unit = unit,
                            kind = StatKind.BASE,
                        ),
                    )
                    pendingRangeFor.add(stats.lastIndex)
                    continue
                }
            }

            if (looksLikeName(line)) {
                val cleaned = stripLeadingNoise(line)
                nameCandidates += NameCandidate(
                    name = formatItemName(cleaned),
                    raw = cleaned,
                    abovePower = power == null,
                )
                continue
            }

            if (power == null && nameCandidates.isNotEmpty() && INT.matches(line) && line.length <= 4) {
                power = line.toIntOrNull()
            }
        }

        val slot = Slot.parse(slotLabel)
        val name = chooseName(nameCandidates, slot, hasPower = power != null)
        if (kind == null && slot == Slot.POTION) kind = "potion"

        // Тир почти всегда есть на карточке; добираем из OCR, если основной проход промахнулся.
        if (tier == ItemRank.UNKNOWN) {
            tier = recoverTierFromLines(lines)
        }
        // Строка «Уровень — Редкий» без римской: бейдж/известный тир, если parse без него не справился.
        if (tier == ItemRank.UNKNOWN && knownTier != ItemRank.UNKNOWN) {
            tier = knownTier
        }
        val cleanedOcr = ocrText.lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !OcrTextNormalizer.isJunkOcrLine(it) }
            .joinToString("\n")
        val storedOcr = if (tier != ItemRank.UNKNOWN) {
            OcrTextNormalizer.restoreTooltipTier(cleanedOcr, tier)
        } else {
            cleanedOcr
        }

        // Без строк «Пустая ячейка»/◆ и вставленных камней — всегда NONE; иначе кап ≤ MAX_TOTAL.
        val sockets = if (emptySockets + filledSockets > 0) {
            GemSockets.of(total = emptySockets + filledSockets, empty = emptySockets)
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

        val reqClasses = if (classes.isEmpty()) {
            LigmarClassMatcher.recoverClassesFromRaw(ocrText)
        } else {
            classes.mapNotNull { LigmarClassMatcher.normalizeClassToken(it) }.ifEmpty { classes }
        }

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
                strength = strength.value,
                agility = agility.value,
                intellect = intellect.value,
                classes = reqClasses,
                healthPowder = healthPowder,
                manaPowder = manaPowder,
            ),
            kind = kind,
            effect = effect,
            activationNote = activationNote,
            rawOcrText = storedOcr,
            confidence = confidence,
        )
    }

    /** Качество на строке тира, в том числе после нераспознанного префикса: `№ уровень — Обычный`. */
    private fun qualityOnTierLine(line: String): ItemQuality {
        val whole = ItemQuality.parse(line)
        if (whole != ItemQuality.UNKNOWN) return whole
        val idx = line.lowercase().indexOf("уровень")
        if (idx < 0) return ItemQuality.UNKNOWN
        return ItemQuality.parse(line.substring(idx + "уровень".length).trimStart(' ', '—', '–', '-'))
    }

    fun hasPowerLine(ocrText: String): Boolean = ocrText.lineSequence().any { raw ->
        raw.contains("мощь", ignoreCase = true) && INT.containsMatchIn(raw)
    }

    /** Есть ли в тексте шапка карточки: строка мощи или строка «уровень — качество». */
    fun hasCardHeader(ocrText: String): Boolean = ocrText.lineSequence().any { raw ->
        val line = raw.trim()
        val lower = line.lowercase()
        when {
            POWER_INLINE.matches(line) || lower.contains("мощь предмета") -> true
            lower.contains("мощь") && INT.containsMatchIn(line) -> true
            lower.contains("уровень") && ':' !in line ->
                qualityOnTierLine(line) != ItemQuality.UNKNOWN
            else -> false
        }
    }

    /** Два прохода OCR: «II» иногда схлопывается в «1», обратной ошибки не бывает. */
    private fun preferWorld(current: ItemRank?, next: ItemRank): ItemRank = when {
        current == null || current == ItemRank.UNKNOWN -> next
        next == ItemRank.UNKNOWN -> current
        current == ItemRank.II && next == ItemRank.I -> current
        else -> next
    }

    private fun parseTierToken(raw: String): ItemRank {
        if (raw.isBlank()) return ItemRank.UNKNOWN
        // «П»/«ll»→II, «Ш»/«lll»→III, `|\\`/`1\`/`1\M`→IV, «Vl»→VI, …
        OcrTextNormalizer.canonicalGarbledRoman(raw)?.let { roman ->
            val parsed = ItemRank.parse(roman)
            if (parsed != ItemRank.UNKNOWN) return parsed
        }
        if (raw.contains('Ш') || raw.contains('ш')) return ItemRank.III
        return ItemRank.parse(raw)
    }

    /**
     * Требование уровня: предпочитать «Уровень: 17» над обрывком OCR «уровень: 1/».
     * Мусор не задаёт значение; более чистая строка может заменить более слабую.
     */
    private fun preferRequirementLevel(
        current: Int?,
        currentQuality: Int,
        line: String,
    ): Pair<Int?, Int> {
        if (OcrTextNormalizer.isJunkRequirementLevelLine(line)) {
            return current to currentQuality
        }
        val candidate = INT.find(line)?.value?.toIntOrNull()
            ?: return current to currentQuality
        val quality = when {
            REQ_LEVEL_CLEAN.matches(line.trim()) -> 2
            REQ_LEVEL.containsMatchIn(line) -> 1
            else -> 0
        }
        if (current == null || quality > currentQuality) {
            return candidate to quality
        }
        return current to currentQuality
    }

    /**
     * Требование Силы/Ловкости/Интеллекта. Чистая строка `Сила: 54` важнее обрывка `Сила: 5^`,
     * а при равной чистоте двузначное значение важнее однозначного.
     */
    private class RequirementStat {
        var value: Int? = null
            private set
        private var clean = false

        fun offer(line: String) {
            val candidate = INT.find(line)?.value?.toIntOrNull() ?: return
            val candidateClean = REQ_STAT_CLEAN.matches(line.trim())
            val current = value
            val replace = when {
                current == null -> true
                candidateClean != clean -> candidateClean
                current >= 10 && candidate < 10 -> false
                current < 10 && candidate >= 10 -> true
                else -> false
            }
            if (replace) {
                value = candidate
                clean = candidateClean
            }
        }
    }

    /**
     * Второй проход: «IV уровень — Редкий», «П уровень», голый «III», «Редкий III».
     * Строки требований «Уровень: 19» пропускаем.
     */
    private fun recoverTierFromLines(lines: List<String>): ItemRank {
        for (line in lines) {
            val lower = line.lowercase()
            if (REQ_LEVEL.containsMatchIn(line)) continue
            if (lower.startsWith("мир")) continue
            val tierQuality = TIER_QUALITY.find(line)
            if (tierQuality != null) {
                val parsed = parseTierToken(tierQuality.groupValues[1])
                if (parsed != ItemRank.UNKNOWN) return parsed
            }
            if (lower.contains("уровень") && !lower.contains(':')) {
                val roman = ROMAN_TOKEN.find(line)?.value
                if (roman != null) {
                    val parsed = parseTierToken(roman)
                    if (parsed != ItemRank.UNKNOWN) return parsed
                }
                val token = line.substringBefore("уровень", missingDelimiterValue = "")
                    .trim()
                val fromPrefix = parseTierToken(token)
                if (fromPrefix != ItemRank.UNKNOWN) return fromPrefix
            }
            if (ROMAN_ONLY.matches(line)) {
                val parsed = ItemRank.parse(line)
                if (parsed != ItemRank.UNKNOWN) return parsed
            }
            // Качество и тир в одной строке: «Редкий III».
            if (ItemQuality.parse(line) != ItemQuality.UNKNOWN) {
                val parsed = ItemRank.parse(line)
                if (parsed != ItemRank.UNKNOWN) return parsed
            }
        }
        return ItemRank.UNKNOWN
    }

    /**
     * Срезает OCR-мусор до первой буквы:
     * `© Молот` → `Молот`, `|| ] TEPCAMCT` → `TEPCAMCT`,
     * `[65 Тяжелые рукавицы` → `Тяжелые рукавицы`, `0 Name` → `Name`.
     */
    private fun stripLeadingNoise(line: String): String {
        var trimmed = line.trim()
        // `[65 Name` / `65] Name` — бейдж мощи/хром перед заголовком.
        trimmed = LEADING_BRACKET_DIGITS.replace(trimmed, "").trim()
        // Палочки/скобки от иконки глобуса перед именем: `|| ] …`.
        trimmed = LEADING_OCR_CHROME.replace(trimmed, "").trim()
        // Глобус перед известным названием: `ФФ Легкие наручи`.
        val globe = GLOBE_PREFIX.find(trimmed)
        if (globe != null && OcrTextNormalizer.knownItemSlot(trimmed) == null &&
            OcrTextNormalizer.knownItemSlot(globe.groupValues[1]) != null
        ) {
            return globe.groupValues[1]
        }
        val letterIdx = trimmed.indexOfFirst { it.isLetter() }
        if (letterIdx > 0) return trimmed.substring(letterIdx).trim()
        return trimmed.replace(Regex("""^\d+\s+"""), "").trim()
    }

    /** `Руки * 8` / `Руки 8` → канонический ярлык слота. */
    private fun matchKnownSlotLabel(line: String): String? {
        val trimmed = line.trim()
        for (label in KNOWN_SLOT_LABELS) {
            if (trimmed.equals(label, ignoreCase = true)) return label
        }
        val prefixed = SLOT_WITH_TRAILING_JUNK.find(trimmed) ?: return null
        val head = prefixed.groupValues[1]
        return KNOWN_SLOT_LABELS.firstOrNull { it.equals(head, ignoreCase = true) }
    }

    private fun canonicalStatLabel(key: String, rawLabel: String): String =
        CANONICAL_STAT_LABELS[key] ?: rawLabel

    private fun formatItemName(cleaned: String): String =
        cleaned.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }

    private class NameCandidate(val name: String, val raw: String, val abovePower: Boolean) {
        val knownSlot: Slot? = OcrTextNormalizer.knownItemSlot(name)
    }

    /**
     * Название на карточке стоит прямо над строкой «N Мощь предмета». Всё выше —
     * заголовок окна «Предмет» (часто обрезанный краем области OCR) или фон игры.
     */
    private fun chooseName(candidates: List<NameCandidate>, slot: Slot, hasPower: Boolean): String? {
        val fitting = candidates.filterNot { conflictsWithSlot(it, slot) }
        val pool = when {
            fitting.size == candidates.size -> candidates
            fitting.any { it.knownSlot != null || isPlausibleTitle(it.raw) } -> fitting
            // Короткое «Меч» легко получается из обрывка OCR; длинное известное имя
            // без замены оставляем на случай ошибки в строке слота.
            else -> candidates.filterNot { conflictsWithSlot(it, slot) && it.name.length <= 3 }
        }

        val above = if (hasPower) pool.filter { it.abovePower } else emptyList()
        val nearest = above.lastOrNull()
        if (nearest != null) {
            if (nearest.knownSlot != null) return nearest.name
            above.lastOrNull { it.knownSlot != null && it.name.length > 3 }?.let { return it.name }
            if (isPlausibleTitle(nearest.raw)) return nearest.name
            above.lastOrNull { it.knownSlot != null }?.let { return it.name }
        } else {
            pool.firstOrNull { it.knownSlot != null }?.let { return it.name }
        }

        var name: String? = null
        for (candidate in pool) {
            val current = name
            if (current == null || isBetterName(candidate.name, current)) name = candidate.name
        }
        return name
    }

    private fun conflictsWithSlot(candidate: NameCandidate, slot: Slot): Boolean {
        val known = candidate.knownSlot ?: return false
        return slot != Slot.UNKNOWN && slot != Slot.OTHER && known != slot
    }

    /** Чистое название вне словаря: `Топор`, `Шлем берсерка`. */
    private fun isPlausibleTitle(raw: String): Boolean {
        if (!CLEAN_TITLE.matches(raw)) return false
        val words = raw.split(' ')
        if (words.none { it.length >= 4 }) return false
        return words.drop(1).none { it.length == 1 && it !in TITLE_PARTICLES }
    }

    /**
     * Предпочитаем настоящую кириллическую строку имени
     * (`Волшебная сумка` / короткое `Кастеты`) над Latin/confusable-мусором
     * (`TEPCAMCT` / `ТЕРСАМСТ`) и над аффиксными ярлыками (`Максимальный урон…`).
     *
     * Уже найденный короткий кириллический заголовок у верха tooltip не затираем
     * более «длинным» кандидатом ниже по карточке.
     */
    private fun isBetterName(candidate: String, current: String): Boolean {
        val candScore = nameScore(candidate)
        val curScore = nameScore(current)
        if (candScore <= curScore) return false
        // Короткий нативный заголовок уже есть — не меняем на поздний multi-word ярлык стата.
        if (looksLikeSolidItemTitle(current) && curScore >= 50) return false
        return true
    }

    private fun looksLikeSolidItemTitle(raw: String): Boolean {
        val name = raw.trim()
        if (name.length !in 3..40) return false
        if (name.any { it.isDigit() } || name.contains('[') || name.contains(']')) return false
        if (statKey(name) != null) return false
        val letters = name.filter { it.isLetter() }
        return letters.any { it in NATIVE_CYRILLIC }
    }

    private fun nameScore(raw: String): Int {
        val name = raw.trim()
        if (name.isEmpty()) return -100
        val letters = name.filter { it.isLetter() }
        if (letters.isEmpty()) return -100

        var score = 0
        val hasNative = letters.any { it in NATIVE_CYRILLIC }
        val hasCyr = letters.any { it in '\u0400'..'\u04FF' }
        val hasLat = letters.any { it in 'A'..'Z' || it in 'a'..'z' }
        val multiWord = name.contains(' ')

        when {
            hasNative -> score += 50
            hasCyr && !hasLat -> score += 10 // только confusable-кириллица после Latin→Cyr map
            hasLat && !hasCyr -> score -= 40 // чистый Latin-мусор
            else -> score -= 10
        }
        if (multiWord) score += 20
        // Одно слово CAPS без пробелов — типичный OCR-мусор иконки (`TEPCAMCT`).
        if (!multiWord && letters.length >= 5 && letters.all { it.isUpperCase() }) {
            score -= 15
        }
        // Короткий однословный кириллический тайтл (`Кастеты`) — типичный заголовок UI.
        if (!multiWord && hasNative && name.length in 3..16) score += 25
        // Аффикс/стат-мусор: скобки диапазона, кавычки OCR, цифры в «имени».
        if (name.contains('[') || name.contains(']') || name.contains('"') ||
            name.contains('“') || name.contains('”')
        ) {
            score -= 60
        }
        if (name.any { it.isDigit() }) score -= 40
        if (statKey(name) != null) score -= 80
        if (name.length in 5..40) score += 5
        return score
    }

    private fun parseClassBody(line: String): List<String> =
        LigmarClassMatcher.parseClassLine(line)

    private fun looksLikeName(line: String): Boolean {
        val trimmed = line.trim()
        // Аффикс/стат: `+9 Максимальный урон…`, `-1% Получаемый…` — никогда не имя.
        if (AFFIX_PREFIX.containsMatchIn(trimmed)) return false
        val cleaned = stripLeadingNoise(trimmed)
        if (cleaned.length < 3 || cleaned.length > 48) return false
        if (cleaned.any { it.isDigit() }) return false
        if (cleaned.contains('[') || cleaned.contains(']')) return false
        if (ROMAN_ONLY.matches(cleaned)) return false
        val lower = cleaned.lowercase()
        if (lower == "предмет") return false
        if (lower.startsWith("мощь") || lower.startsWith("сила предмета")) return false
        // «П уровень — Редкий» / garbled tier line — не имя.
        if (lower.contains("уровень")) return false
        if (matchKnownSlotLabel(cleaned) != null || matchKnownSlotLabel(trimmed) != null) {
            return false
        }
        val q = ItemQuality.parse(cleaned)
        if (q != ItemQuality.UNKNOWN && cleaned.length <= 16) return false
        // Ярлык стата/аффикса без числа (`Максимальный урон`) — не имя предмета.
        if (statKey(cleaned) != null) return false
        return cleaned.firstOrNull()?.isLetter() == true
    }

    private fun statKey(label: String): String? {
        val l = OcrTextNormalizer.stripTrailingStatJunk(label).lowercase()
            .replace(Regex("""\s*\[.*$"""), "")
            .trim()
        return when {
            l.contains("физ") && l.contains("атак") -> "physicalAttack"
            (l.contains("маг") && l.contains("атак")) || l == "маг. атака" || l.startsWith("маг.") ->
                "magicAttack"
            l.contains("скорость атак") || l.contains("удар") && l.contains("/с") ||
                l == "удар/с" || l.startsWith("удар/") -> "attackSpeed"
            l.contains("максимальн") && l.contains("урон") -> "maxDamage"
            l.startsWith("мана") && !l.contains("восст") -> "mana"
            l.contains("восстановление маны") || l.contains("регенерация маны") -> "manaRegen"
            l.startsWith("здоров") && !l.contains("восст") -> "health"
            l.contains("восстановление здоровья") || l.contains("регенерация здоровья") ||
                (l.contains("восст") && l.contains("здоров")) -> "healthRegen"
            l.startsWith("защит") -> "defense"
            l.startsWith("уклон") -> "evasion"
            l.startsWith("сопрот") -> "resistance"
            l.startsWith("точн") || l.startsWith("метк") -> "accuracy"
            l.startsWith("сила") -> "strength"
            l.startsWith("ловкост") -> "agility"
            l.startsWith("интеллект") -> "intellect"
            l.startsWith("скрытн") -> "stealth"
            l.startsWith("живуч") || l.startsWith("vital") -> "vitality"
            l.startsWith("заметн") || l.startsWith("видимост") -> "visibility"
            l.contains("получаемый") && l.contains("физ") -> "physicalDamageTaken"
            // UI: «-13% Требования [10-20]» / полное «Снижение требований».
            l.contains("снижение требований") || l == "требования" ||
                (l.contains("требован") && !l.startsWith("для ")) -> "requirementsReduction"
            l.contains("пауз") && l.contains("атак") -> "attackPause"
            l.contains("снижен") && l.contains("активац") -> "castTimeReduction"
            l.contains("время активац") -> "castTimeReduction"
            l.contains("крит") -> "critChance"
            l.contains("маг") && l.contains("урон") -> "magicDamage"
            else -> null
        }
    }

    companion object {
        private val KNOWN_SLOT_LABELS = listOf(
            "Голова", "Грудь", "Ноги", "Ступни", "Руки", "Пояс",
            "Оружие", "Палец", "Шея", "Плечи", "Зелье", "Щит",
        )

        private val CLEAN_TITLE = Regex("""[А-ЯЁ][а-яё]+(?:[- ][а-яё]+)*""")
        private val TITLE_PARTICLES = setOf("и", "в", "с", "к", "о", "у")
        private val INT = Regex("""\d+""")
        private val THOUSANDS_IN_POWER = cyr("""^(\d{1,3})[,.](\d{3})(?=\s*мощь)""")
        private val ENCHANT_LINE = Regex("""^\+(\d{1,2})$""")
        private val ROMAN_ONLY = Regex("""^(VIII|VII|VI|IV|V|III|II|I)$""", RegexOption.IGNORE_CASE)
        private val RANGE_ONLY = Regex("""^(\d+)\s*[-–—]\s*(\d+)$""")
        private val RANGE_BRACKET = Regex("""^\[(\d+)\s*[-–—]\s*(\d+)\]$""")
        private val BONUS_ONLY = Regex("""^\+(\d+(?:[.,]\d+)?)$""")
        private fun cyr(pattern: String): Regex =
            java.util.regex.Pattern.compile(
                pattern,
                java.util.regex.Pattern.CASE_INSENSITIVE or java.util.regex.Pattern.UNICODE_CASE,
            ).toRegex()

        private val POWER_INLINE = cyr(
            """^(?:(\d+)\s+мощь(?:\s+предмета)?(?:\s+\S+)*|мощь(?:\s+предмета)?\s+(\d+))$""",
        )
        private val TIER_QUALITY = cyr(
            // цифровой rest («Уровень 7») отсекается в коде;
            // «П»/«ll»=II; «Ш»/«lll»/«1И»/`|I|`=III; `|\\`/`|V`/`1\`/`1\M`=IV; «Vl»…=VI–VIII.
            """^(?:(VIII|VII|VI|IV|V|III|II|I|Ш|П|ll|lll|11|\|\||1[Ии]|[lI][Ии]|II[Ии]|\|I\||\|[Ии]\||\|1\||[|\\/]{1,3}|[|lI1!][VvYy]|[|lI1!][\\/]+[MmМм]?|V[lI1|]{1,3}|[\\/]?[УуVvМмM][Гг!|lI1])\s+)?уровень\s*[—\-–:]?\s*(.+)$""",
        )
        private val ROMAN_TOKEN = Regex(
            """\b(VIII|VII|VI|IV|V|III|II|I|Ш|П)\b|ll\b|lll\b|11\b|\|\||1[Ии]|[lI][Ии]|II[Ии]|\|I\||\|[Ии]\||\|1\||[|\\/]{1,3}|[|lI1!][VvYy]|[|lI1!][\\/]+[MmМм]?|V[lI1|]{1,3}""",
            RegexOption.IGNORE_CASE,
        )
        private val REQ_WORLD = cyr("""^мир\s*:""")
        private val REQ_LEVEL = cyr("""^уровень\s*:""")
        /** Чистое требование: `Уровень: 17` без хвоста `/` или мусора. */
        private val REQ_LEVEL_CLEAN = cyr("""^уровень\s*:\s*\d+\s*$""")
        /** Чистое требование стата: `Сила: 54` / `Сила 54` без хвоста OCR. */
        private val REQ_STAT_CLEAN = cyr("""(?:сила|ловкость|интеллект)\s*:?\s*\d+""")

        /** Обрывок требования стата вроде `Сила: 5^`. */
        internal fun isBrokenRequirementStat(line: String): Boolean {
            val text = line.trim()
            return REQ_STAT_START.containsMatchIn(text) && !REQ_STAT_CLEAN.matches(text)
        }

        private val REQ_STAT_START = cyr("""^(?:сила|ловкость|интеллект)\s*:""")

        /** Чистые строки требований статов из повторного прохода OCR. */
        internal fun cleanRequirementStats(text: String): List<String> {
            val lines = text.lines().map { it.trim() }
            val start = lines.indexOfFirst {
                val l = it.lowercase()
                l == "требования" || REQ_WORLD.containsMatchIn(it) || REQ_LEVEL.containsMatchIn(it)
            }
            if (start < 0) return emptyList()
            return lines.drop(start).filter { REQ_STAT_CLEAN.matches(it) }
        }

        private val AFFIX_PREFIX = Regex("""^[+\-]\d""")
        private val PLUS_AFFIX = Regex(
            // `+5 Меткость [4-8]` / `-1% Получаемый физ. урон [1-1]`
            """^([+\-])(\d+(?:[.,]\d+)?)(%?)\s+([A-Za-zА-Яа-яЁё][A-Za-zА-Яа-яЁё.\s/]*?)(?:\s*\[?(\d+)\s*[-–—]\s*(\d+)\]?)?(?:\s*[^\s\dA-Za-zА-Яа-яЁё]+)?$""",
        )
        /**
         * Loose: range OCR сломан (`["- 38]` / `[“- 38]`), но `+N Ярлык` всё ещё аффикс.
         * После [OcrTextNormalizer.fixNumericRanges] (`"`→`4`) обычно срабатывает [PLUS_AFFIX];
         * этот путь — запасной, groups 5–6 пустые.
         */
        private val PLUS_AFFIX_LOOSE = Regex(
            """^([+\-])(\d+(?:[.,]\d+)?)(%?)\s+([A-Za-zА-Яа-яЁё][A-Za-zА-Яа-яЁё.\s/]+?)(?:\s*[\[].*)?$""",
        )
        /** Сломанный диапазон без открывающей скобки: `+211 Сопротивление 183-21]`. */
        private val PLUS_AFFIX_BROKEN_TAIL = Regex(
            """^([+\-])(\d+(?:[.,]\d+)?)(%?)\s+([А-Яа-яЁё][А-Яа-яЁё.\s]*?)\s+\S*[\d\]|)]\S*$""",
        )
        private val VALUE_FIRST_STAT = Regex(
            """^(\d+(?:[.,]\d+)?)\s+(.+)$""",
        )
        /** Live UI оружия: `0.83 удар/с` */
        private val ATTACK_SPEED = Regex(
            """^(\d+[.,]\d+)\s*удар\s*/\s*с\s*$""",
            RegexOption.IGNORE_CASE,
        )
        /** Инвентарный compare vs надетое: `(+24)` / `(-209)` + хвост `|`. */
        private val COMPARE_DELTA_TAIL = Regex(
            """\s*\([+\-]\d+(?:[.,]\d+)?\)\s*\|*""",
        )
        private val STAT_LINE = Regex(
            """^([A-Za-zА-Яа-яЁё][A-Za-zА-Яа-яЁё\s/]+?)\s+(-?\d+(?:[.,]\d+)?)(?:\s*(%|удар/с))?$""",
        )
        private val ATTACK_RANGE = Regex(
            """^([A-Za-zА-Яа-яЁё][A-Za-zА-Яа-яЁё\s]+?)\s+(\d+)\s*[-–—]\s*(\d+)$""",
        )
        /** Live UI: `148-349 Физ. атака` */
        private val ATTACK_RANGE_PREFIX = Regex(
            """^(\d+)\s*[-–—]\s*(\d+)\s+([A-Za-zА-Яа-яЁё][A-Za-zА-Яа-яЁё.\s/]*)$""",
        )
        private val FLASK_EFFECT = Regex(
            """восстанавливает\s+(\d+)\s+(здоровья|маны)\s+за\s+(\d+)\s*с""",
            RegexOption.IGNORE_CASE,
        )
        /** `|| ]`, `|]` и прочий хром иконки перед именем. */
        private val GLOBE_PREFIX = Regex("""^\S{1,3}\s+([А-ЯЁ].+)$""")
        private val LEADING_OCR_CHROME = Regex("""^[\s|\\/\[\]{}<>©®™§*&]+""")
        /** `[65 Name` / `65] Name` / `[65]Name` — цифры/скобки перед заголовком. */
        private val LEADING_BRACKET_DIGITS = Regex(
            """^[\[\(\{]*\s*\d{1,4}\s*[\]\)\}]*\s+""",
        )
        /** `Руки * 8` / `Руки 8` / `Грудь *` — слот + мусор от иконок справа. */
        private val SLOT_WITH_TRAILING_JUNK = Regex(
            """^([A-Za-zА-Яа-яЁё]+)(?:\s*[\*×xх./|\\]+\s*\d*|\s+\d+)\s*$""",
            RegexOption.IGNORE_CASE,
        )
        private val CANONICAL_STAT_LABELS = mapOf(
            "defense" to "Защита",
            "resistance" to "Сопротивление",
            "evasion" to "Уклонение",
            "accuracy" to "Меткость",
            "strength" to "Сила",
            "agility" to "Ловкость",
            "intellect" to "Интеллект",
            "health" to "Здоровье",
            "mana" to "Мана",
            "stealth" to "Скрытность",
            "vitality" to "Живучесть",
            "visibility" to "Заметность",
            "attackSpeed" to "Скорость атаки",
        )
        /**
         * Кириллица, которую Latin lookalike-map обычно не даёт из ASCII
         * (б/ш/я/… vs Т/Е/Р/С/А/М из `TEPCAMCT`→`ТЕРСАМСТ`).
         */
        private val NATIVE_CYRILLIC =
            "бБгГдДжЖзЗйЙпПфФчЧшШщЩъЪыЫьЬэЭюЮяЯёЁ".toHashSet()
    }
}
