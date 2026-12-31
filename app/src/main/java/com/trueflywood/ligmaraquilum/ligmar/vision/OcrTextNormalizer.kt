package com.trueflywood.ligmaraquilum.ligmar.vision

import com.trueflywood.ligmaraquilum.ligmar.model.Slot

/**
 * Постобработка сырого OCR: Latin lookalikes → кириллица + словарь игровых токенов.
 * JVM-дружелюбен (без Android API). Чинит типичный мусор ML Kit latin / Tesseract на русской UI.
 */
object OcrTextNormalizer {

    /** Классические Latin/Cyrillic confusables (без агрессивных n→п / b→ь). */
    private val CHAR_MAP = mapOf(
        'A' to 'А', 'a' to 'а',
        'B' to 'В',
        'C' to 'С', 'c' to 'с',
        'E' to 'Е', 'e' to 'е',
        'H' to 'Н',
        'K' to 'К', 'k' to 'к',
        'M' to 'М', 'm' to 'м',
        'O' to 'О', 'o' to 'о',
        'P' to 'Р', 'p' to 'р',
        'T' to 'Т',
        'X' to 'Х', 'x' to 'х',
        'Y' to 'У', 'y' to 'у',
        'Ļ' to 'ц', 'ļ' to 'ц',
        'Ł' to 'л', 'ł' to 'л',
        'Ý' to 'и', 'ý' to 'и',
        'Į' to 'л', 'į' to 'л',
    )

    /** Цифры, которые Tesseract/rus путает в диапазонах статов (`п-4` ← `1-4`). */
    private val DIGIT_CONFUSABLES = mapOf(
        'п' to '1', 'П' to '1',
        'л' to '1', 'Л' to '1',
        'i' to '1', 'I' to '1', 'l' to '1', '|' to '1', '!' to '1',
        'о' to '0', 'О' to '0',
        'з' to '3', 'З' to '3',
        'б' to '6', 'Б' to '6',
        'ч' to '4',
    )

    /** Java CASE_INSENSITIVE + UNICODE_CASE — иначе кириллица не матчится. */
    private fun rx(pattern: String): Regex =
        java.util.regex.Pattern.compile(
            pattern,
            java.util.regex.Pattern.CASE_INSENSITIVE or java.util.regex.Pattern.UNICODE_CASE,
        ).toRegex()

    private val PHRASE_FIXES = listOf(
        // Разделитель тысяч в мощи: `8,845 Мощь предмета`.
        rx("""^(\d{1,3})[,.](\d{3})(?=\s*мощь)""") to "$1$2",
        // Мир II: две палочки сливаются в «П» / «И».
        rx("""^мир\s*:\s*(?:[пПиИ]|[пПиИ][пПиИ|l1!]|[|l1!][пПиИ]|ll|11|\|\||1[|l!]|[|l!]1)\s*$""") to "Мир: II",
        // VIII: три палочки сливаются в «Ш».
        rx("""^[УуVvМм][шШ]\s*(?=уровень)""") to "VIII ",
        rx("""^[УуVvМм][иИ]\s*(?=уровень)""") to "VII ",
        // VI–VIII: V читается как «У»/«М», I — как «!»/«1»/«|»/«Г»; пробел перед «уровень» теряется.
        rx("""^[\\/]?[УуVvМм][!|lI1]{3}\s*(?=уровень)""") to "VIII ",
        rx("""^[\\/]?[УуVvМм][!|lI1]{2}\s*(?=уровень)""") to "VII ",
        rx("""^[\\/]?[УуVvМм][Гг!|lI1]\s*(?=уровень)""") to "VI ",
        rx("""^([^\s:]{1,4}?)(?=уровень\s*[—–-])""") to "$1 ",
        rx("""aparo[ļĺlł]?e?h+noe""") to "драгоценное",
        rx("""konb[lłļĺ]?[cс]?[oо]""") to "кольцо",
        rx("""mo[lłļĺ]b""") to "мощь",
        rx("""ip[eе][dn]m[eе][tт]a?""") to "предмета",
        rx("""ipe[gq]m[eе][tт]""") to "предмет",
        rx("""ypo[vb]e[nh][bь]?""") to "уровень",
        rx("""3n[miи][vyу][eе]?[cс][kк][miиý]?""") to "эпический",
        rx("""me[tт][kк][oо][cс][tт][bь]?""") to "меткость",
        rx("""[jл][1il]?[oо][vb][kк][oо][cс][tт][bь]?""") to "ловкость",
        rx("""[mn][hiи][tт][eе][ln]{1,2}[eе]?[kк][tт]""") to "интеллект",
        // Только слово «мир»; значение после «:» не трогаем (иначе теряется «Мир: I»).
        rx("""\bm[iuи][rpр]\b""") to "мир",
        // «Мир: |» — `|` не word-char, `\b` после него не срабатывает.
        rx("""\bмир\s*:\s*\|+\s*$""") to "мир: I",
        rx("""\bмир\s*:\s*[|lIі]\s*$""") to "мир: I",
        rx("""\bмир\s*\|\s*$""") to "мир: I",
        rx("""[tт][rр][eе][bб][oо][vb][aа][nh][nm][aаи]?""") to "требования",
        rx("""[mn][aа][rg]\.?""") to "маг.",
        rx("""a[tт][aа][kк][aа]""") to "атака",
        // Бейдж II часто читается как «П» (кириллица) / «ll».
        rx("""(?<![А-Яа-яA-Za-z0-9])[Пп](?=\s*уровень)""") to "II",
        rx("""^(?:ll|Ⅱ|11|\|\|)\s+(?=уровень)""") to "II ",
        rx("""^(?:ll|Ⅱ|11|\|\|)\s*$""") to "II",
        // Бейдж III часто читается как «Ш» / «lll» / «1И» (три палочки → 1+И).
        rx("""\b(?:lll|ill|iiı|ııı|ш{1,3}|w{2,3})\b""") to "III",
        rx("""(?<![А-Яа-яA-Za-z])ш(?=\s*уровень)""") to "III",
        rx("""^(?:1[Ии]|[lI][Ии]|II[Ии]|\|I\||\|[Ии]\||\|1\|)\s+(?=уровень)""") to "III ",
        rx("""^(?:1[Ии]|[lI][Ии]|II[Ии]|\|I\||\|[Ии]\||\|1\|)\s*$""") to "III",
        // IV → `|\` / `|\\` / `|V` / `IY` / `1\` / `1\M` (OCR «IV»; V→`\` , опционально M).
        rx("""^(?:[|\\\\/]{1,3}|[|lI1!][VvYy]|[|lI1!][\\\\/]+[MmМм]?)\s+(?=уровень)""") to "IV ",
        rx("""^(?:[|\\\\/]{1,3}|[|lI1!][VvYy]|[|lI1!][\\\\/]+[MmМм]?)\s*$""") to "IV",
        // VI–VIII: V+палочки → Vl / Vll / Vlll / V1 / V11.
        rx("""^(?:V[lI1|]{3}|Vlll|vill)\s+(?=уровень)""") to "VIII ",
        rx("""^(?:V[lI1|]{2}|Vll|vll)\s+(?=уровень)""") to "VII ",
        rx("""^(?:V[lI1|]|Vl)\s+(?=уровень)""") to "VI ",
        rx("""maney""") to "палец",
        rx("""nale[uy]""") to "палец",
        // иконки справа от «Мощь предмета» → ложная цифра
        rx("""(\d+\s+мощь(?:\s+предмета)?)\s+\d+\s*$""") to "$1",
        // хвост мусора от второго ROI («B1» и т.п.) — в конце строки или целиком
        rx("""\s+[BВbв]\d{1,2}\s*$""") to "",
        rx("""^[BВbв]\d{1,2}$""") to "",
        // compare vs надетое: `(+43)` / `(-209)` и хвост оверлея `|`
        rx("""\s*\([+\-]\d+(?:[.,]\d+)?\)\s*\|*\s*$""") to "",
        // иконка/глоб перед именем: `© Молот` → `Молот`, `|| ] TEPCAMCT` → `TEPCAMCT`
        rx("""^[©®™§*&@]+\s+""") to "",
        rx("""^№\)?\s+(?=[А-ЯЁ][а-яё])""") to "",
        rx("""^\|+\s*\]?\s*""") to "",
        // хвост мусора у мощи: `202 Мощь предмета &` / `85 Мощь предмета йа`
        rx("""(\d+\s+мощь(?:\s+предмета)?)\s+[&*]+(?:\s+[A-Za-zА-Яа-яЁё]{1,3})?\s*$""") to "$1",
        rx("""(\d+\s+мощь(?:\s+предмета)?)\s+[A-Za-zА-Яа-яЁё]{1,3}\s*$""") to "$1",
        // слот + мусор иконок: `Руки * 8` / `Руки *8`
        rx("""^(голова|грудь|ноги|ступни|руки|пояс|оружие|палец|шея|плечи|зелье|щит)\s*[\*×xх./|\\]+\s*\d*\s*$""") to "$1",
        // стат + короткий хвост: `140 Защита ы` / `59 Сопротивление а`
        rx("""^(\d+(?:[.,]\d+)?\s+(?:защита|сопротивление|уклонение|меткость|точность|сила|ловкость|интеллект|мана|здоровье|заметность|скрытность))\s+[A-Za-zА-Яа-яЁё]{1,2}\s*$""") to "$1",
        // префикс `[65 Name` у заголовка
        rx("""^[\[\(\{]+\s*\d{1,4}\s*[\]\)\}]*\s+(?=[A-Za-zА-Яа-яЁё])""") to "",
    )

    /** Известные названия предметов и их слот. */
    private val ITEM_SLOTS: Map<String, Slot> = linkedMapOf(
        "драгоценное кольцо" to Slot.RING,
        "кольцо" to Slot.RING,
        "кастеты" to Slot.WEAPON,
        "кинжалы" to Slot.WEAPON,
        "посох" to Slot.WEAPON,
        "плащ" to Slot.CLOAK,
        "волшебный капюшон" to Slot.HELMET,
        "волшебные брюки" to Slot.PANTS,
        "волшебные перчатки" to Slot.GLOVES,
        "волшебные башмаки" to Slot.BOOTS,
        "волшебная мантия" to Slot.ARMOR,
        "волшебная сумка" to Slot.BELT,
        "тяжелый шлем" to Slot.HELMET,
        "тяжелая броня" to Slot.ARMOR,
        "флакон здоровья" to Slot.POTION,
        "флакон маны" to Slot.POTION,
        "кулон сопротивления" to Slot.AMULET,
        "амулет уклонения" to Slot.AMULET,
        "подвеска защиты" to Slot.AMULET,
        "легкая броня" to Slot.ARMOR,
        "легкие наручи" to Slot.GLOVES,
        "легкие штаны" to Slot.PANTS,
        "легкий пояс" to Slot.BELT,
        "легкие сапоги" to Slot.BOOTS,
        "легкое наголовье" to Slot.HELMET,
        "металлическое кольцо" to Slot.RING,
        "стальные брюки" to Slot.PANTS,
        "тяжелые рукавицы" to Slot.GLOVES,
        "тяжелые сапоги" to Slot.BOOTS,
        "молот" to Slot.WEAPON,
        "меч" to Slot.WEAPON,
    )

    private val DICTIONARY = linkedSetOf(
        "предмет", "мощь", "мощь предмета", "уровень", "требования", "мир",
        "обычный", "обыкновенный", "необычный", "редкий", "эпический", "легендарный",
        "голова", "грудь", "ноги", "ступни", "руки", "пояс", "оружие", "палец",
        "шея", "плечи", "зелье", "щит",
        "мана", "здоровье", "защита", "уклонение", "сопротивление", "точность", "меткость",
        "сила", "ловкость", "интеллект", "скрытность", "живучесть", "заметность",
        "физическая атака", "магическая атака", "маг. атака", "атака",
        "скорость атаки", "восстановление маны", "восстановление здоровья",
        "надеть", "в тайник", "пустая ячейка",
    ).apply {
        addAll(ITEM_SLOTS.keys)
        addAll(listOf("драгоценное", "физ. атака", "физическая атака", "страж", "воин"))
    }

    private val KNOWN_ITEM_SLOTS: Map<String, Slot> by lazy {
        ITEM_SLOTS.mapKeys { foldForMatch(it.key) }
    }

    /** Слот известного названия предмета; `null`, если такого названия нет в словаре. */
    fun knownItemSlot(name: String): Slot? = KNOWN_ITEM_SLOTS[foldForMatch(name)]

    fun normalize(raw: String): String {
        if (raw.isBlank()) return raw
        val normalized = raw.lines()
            .map { normalizeLine(it) }
            .filter { it.isNotEmpty() && !isJunkOcrLine(it) }
            .joinToString("\n")
        return dedupeLines(normalized)
    }

    /**
     * Убирает повтор блока статов/требований от второго ROI (bottom band).
     * Первое вхождение каждой строки (fold) сохраняется; повторный «Требования» отбрасывается.
     * «Пустая ячейка» не дедупится — на карточке бывает 2+ одинаковых строк.
     */
    fun dedupeLines(text: String): String {
        val seen = LinkedHashSet<String>()
        val out = ArrayList<String>()
        var requirementsSeen = false
        for (raw in text.lines()) {
            val line = raw.trim()
            if (line.isEmpty()) continue
            if (isJunkOcrLine(line)) continue
            val lower = line.lowercase()
            if (lower == "требования") {
                if (requirementsSeen) continue
                requirementsSeen = true
            }
            val socketLine = isEmptySocketLine(line) || isGemLine(line)
            val key = foldForMatch(line)
            if (!socketLine && key.isNotEmpty() && key in seen) continue
            if (!socketLine && key.isNotEmpty()) seen += key
            out += line
        }
        return out.joinToString("\n")
    }

    fun normalizeLine(raw: String): String {
        var line = raw.trim()
        if (line.isEmpty()) return line
        line = line.replace(OCR_DECOR_MARKS, "").trim()
        if (line.isEmpty()) return line
        line = markGemLine(line)

        for ((pattern, replacement) in PHRASE_FIXES) {
            line = pattern.replace(line, replacement)
        }
        line = mapConfusableChars(line)
        line = fixNumericRanges(line)
        line = rewriteWithDictionary(line)
        line = fixNumericRanges(line) // ещё раз после словаря
        line = fixWorldPipeAndTierJunk(line)
        line = stripInventoryCompareArtifacts(line)
        // Хвост после закрытого диапазона: `+80 Защита [34 - 81] ‘` / `] [`.
        line = TRAILING_RANGE_JUNK.replace(line, "$1")
        return line.trim()
    }

    /**
     * Короткий OCR-хвост после ярлыка стата: `Защита ы` → `Защита`.
     * Не трогает многословные ярлыки (`Маг. атака`, `Физ. атака`).
     */
    fun stripTrailingStatJunk(label: String): String {
        val trimmed = label.trim()
        if (trimmed.isEmpty()) return trimmed
        val stripped = TRAILING_STAT_LETTER_JUNK.replace(trimmed, "").trim()
        return stripped.ifEmpty { trimmed }
    }

    /**
     * Инвентарный compare vs надетое: `(+43)` / `(-209)` — не стат предмета.
     * OCR часто добавляет хвост оверлея `|` после дельты (`116 Защита (-209) |`).
     * «Мир: |» не трогаем: нет дельты и строка не value-first.
     */
    fun stripInventoryCompareArtifacts(line: String): String {
        if (line.isEmpty()) return line
        val stripped = COMPARE_DELTA.replace(line, "")
        val removedDelta = stripped != line
        var s = stripped
        if (removedDelta || s.firstOrNull()?.isDigit() == true) {
            s = TRAILING_OVERLAY_PIPES.replace(s, "")
        }
        return s.replace(Regex("""\s{2,}"""), " ").trim()
    }

    /** Жёсткий пост-пасс: «Мир: |», «П уровень» (II), «Ш уровень» (III), `1\M уровень` (IV). */
    private fun fixWorldPipeAndTierJunk(line: String): String {
        val lower = line.lowercase()
        if (Regex("""^мир\s*:\s*\|+\s*$""").matches(lower) ||
            Regex("""^мир\s*\|\s*$""").matches(lower)
        ) {
            return "Мир: I"
        }
        if ((lower == "п" || lower == "п.") || II_JUNK_TOKEN.matches(line.trim())) {
            return "II"
        }
        if (lower.startsWith("п ") && lower.contains("уровень")) {
            return "II " + line.substringAfter(' ').trimStart()
        }
        if (lower.startsWith("ш ") && lower.contains("уровень")) {
            return "III " + line.substringAfter(' ').trimStart()
        }
        if (lower == "ш") return "III"

        val parts = line.trim().split(Regex("""\s+"""), limit = 2)
        val head = parts[0]
        val rest = parts.getOrNull(1)?.trim().orEmpty()
        canonicalGarbledRoman(head)?.let { roman ->
            return if (rest.isEmpty()) roman else "$roman $rest"
        }
        return line
    }

    /**
     * OCR-мусор римской цифры I–VIII (бейдж / префикс перед «уровень»).
     * Примеры: `П`→II, `Ш`/`lll`/`1И`→III, `|\\`/`|V`/`1\`/`1\M`→IV, `Vl`→VI.
     */
    fun canonicalGarbledRoman(raw: String): String? {
        val token = raw.trim().split(Regex("""\s+"""), limit = 2).firstOrNull().orEmpty()
        if (token.isEmpty()) return null
        if (ROMAN_SHORT.matches(token)) return token.uppercase()
        if (token.equals("П", ignoreCase = true) || II_JUNK_TOKEN.matches(token)) return "II"
        if (III_JUNK_TOKEN.matches(token) || token.equals("Ш", ignoreCase = true)) return "III"
        if (IV_JUNK_TOKEN.matches(token)) return "IV"
        if (VIII_JUNK_TOKEN.matches(token)) return "VIII"
        if (VII_JUNK_TOKEN.matches(token)) return "VII"
        if (VI_JUNK_TOKEN.matches(token) || VI_CYR_JUNK.matches(token)) return "VI"
        if (V_JUNK_TOKEN.matches(token)) return "V"
        if (I_JUNK_TOKEN.matches(token)) return "I"
        return null
    }

    /**
     * Префикс перед «уровень» на tooltip-строке (без «Уровень: 19»).
     * Пустой — нет римской / «Уровень — Редкий».
     */
    fun tooltipTierPrefix(ocrText: String): String {
        val line = ocrText.lines().map { it.trim() }.firstOrNull { candidate ->
            val lower = candidate.lowercase()
            lower.contains("уровень") && !lower.contains(':')
        } ?: return ""
        return tooltipTierPrefixFromLine(line)
    }

    /** Префикс одной tooltip-строки перед «уровень» (не «Уровень: 19»). */
    fun tooltipTierPrefixFromLine(line: String): String {
        val lower = line.lowercase()
        if (!lower.contains("уровень") || lower.contains(':')) return ""
        return line.substringBefore("уровень", missingDelimiterValue = "")
            .ifEmpty { line.substringBefore("Уровень", missingDelimiterValue = "") }
            .trim()
            .split(Regex("""\s+"""))
            .firstOrNull()
            .orEmpty()
    }

    /**
     * Если строка редкости потеряла римскую («Уровень — Редкий») и тир уже известен
     * (бейдж / другой источник), вернуть «III уровень — Редкий».
     * Не трогает «Уровень: 15» и строки с уже понятной римской / OCR-мусором римской.
     */
    fun restoreTooltipTier(ocrText: String, tier: com.trueflywood.ligmaraquilum.ligmar.model.ItemRank): String {
        if (tier == com.trueflywood.ligmaraquilum.ligmar.model.ItemRank.UNKNOWN) return ocrText
        val roman = tier.label
        if (roman == "?" || roman.isBlank()) return ocrText
        return ocrText.lines().joinToString("\n") { raw ->
            restoreTooltipTierLine(raw, roman)
        }
    }

    /** Ставит [roman] перед «уровень» на строке тира вместо любого префикса. */
    fun replaceTooltipTier(ocrText: String, roman: String): String = ocrText.lines().joinToString("\n") { raw ->
        val m = TOOLTIP_TIER_LINE.find(raw.trim()) ?: return@joinToString raw
        "$roman ${m.groupValues[1]}"
    }

    private val TOOLTIP_TIER_LINE = rx("""^(?:\S{1,5}\s+)?(уровень\s*[—–-]\s*\S.*)$""")

    fun restoreTooltipTierLine(line: String, roman: String): String {
        val t = line.trim()
        if (t.isEmpty()) return line
        val lower = t.lowercase()
        if (!lower.contains("уровень") || lower.contains(':')) return line
        val prefix = tooltipTierPrefixFromLine(t)
        if (prefix.isNotEmpty() &&
            (ROMAN_SHORT.matches(prefix) || looksLikeGarbledRomanToken(prefix))
        ) {
            return line
        }
        val idx = lower.indexOf("уровень")
        if (idx < 0) return line
        val fromUroven = t.substring(idx)
        return "$roman $fromUroven"
    }

    /**
     * Префикс перед «уровень» — чистая римская I–VIII (не OCR-мусор вроде `1И` / `Ш` / `1\` / `1\M`).
     * Пустой префикс («Уровень — Редкий») = не чистая римская.
     */
    fun tooltipTierPrefixIsCleanRoman(ocrText: String): Boolean {
        val prefix = tooltipTierPrefix(ocrText)
        if (prefix.isEmpty()) return false
        return ROMAN_SHORT.matches(prefix)
    }

    /** Любой известный OCR-мусор римской (не чистый I–VIII). */
    fun looksLikeGarbledRomanToken(raw: String): Boolean {
        val token = raw.trim().split(Regex("""\s+"""), limit = 2).firstOrNull().orEmpty()
        if (token.isEmpty() || ROMAN_SHORT.matches(token)) return false
        return canonicalGarbledRoman(token) != null
    }

    /** OCR-мусор бейджа/префикса II: «П», «ll». */
    fun looksLikeIiJunk(raw: String): Boolean {
        val t = raw.trim()
        if (t.isEmpty()) return false
        val token = t.split(Regex("""\s+"""), limit = 2).first()
        return token.equals("П", ignoreCase = true) || II_JUNK_TOKEN.matches(token)
    }

    /** OCR-мусор бейджа/префикса III: «Ш», «lll», «1И», `|I|`. */
    fun looksLikeIiiJunk(raw: String): Boolean {
        val t = raw.trim()
        if (t.isEmpty()) return false
        val token = t.split(Regex("""\s+"""), limit = 2).first()
        return token.equals("Ш", ignoreCase = true) || III_JUNK_TOKEN.matches(token)
    }

    /** OCR-мусор бейджа/префикса IV: `|\\`, `|\`, `|V`, `IY`, `1\`, `1\M`. */
    fun looksLikeIvJunk(raw: String): Boolean {
        val t = raw.trim()
        if (t.isEmpty()) return false
        val token = t.split(Regex("""\s+"""), limit = 2).first()
        return IV_JUNK_TOKEN.matches(token)
    }

    fun isEmptySocketLine(line: String): Boolean {
        val lower = line.lowercase()
        return lower.contains("пустая ячейка") || line == "◆" || line == "◇"
    }

    /**
     * Короткий буквенный мусор OCR (`еек` после «Пустая ячейка»), не слот/качество/римская цифра.
     * Также отбрасывает осиротевшие `[5-17]` / `[082]` / `[82]` и графический шум вроде `№Мплпини‹ ©`.
     */
    fun isJunkOcrLine(line: String): Boolean {
        val t = line.trim()
        if (t.isEmpty()) return true
        if (isEmptySocketLine(t)) return false
        if (looksLikeIiJunk(t) || looksLikeIiiJunk(t) || looksLikeIvJunk(t)) return false
        if (canonicalGarbledRoman(t) != null) return false
        val strippedDecor = t.replace(OCR_DECOR_MARKS, "").trim()
        if (strippedDecor != t) {
            if (strippedDecor.isEmpty()) return true
            return isJunkOcrLine(strippedDecor)
        }
        // Хвост второго ROI: отдельная строка «B1» / «В1».
        if (ROI_TRAILING_JUNK.matches(t)) return true
        // Осиротевший одночисловой обрывок `[082]` / `[82]`; диапазон `[34 - 81]` нужен парсеру.
        if (ORPHAN_BRACKET_NOISE.matches(t)) return true
        if (STANDALONE_STAT_RANGE.matches(t)) return false
        // «уровень: 1/» — хвост ROI/склейки, не требование персонажа.
        if (isJunkRequirementLevelLine(t)) return true
        // Графический мусор UI/фона: «№Мплпини‹ ©».
        if (OCR_DECOR_GARBAGE.containsMatchIn(t)) return true
        // `|| ] TEPCAMCT` → `ТЕРСАМСТ`: CAPS без native-кириллицы / словаря.
        if (isLatinLookalikeGarbageToken(t)) return true
        if (t.any { it.isDigit() }) return false
        val folded = foldForMatch(t)
        if (folded in KNOWN_SHORT_TOKENS) return false
        if (ROMAN_SHORT.matches(folded)) return false
        // Короткие имена из словаря («меч», «щит») — не мусор.
        if (folded.length in 1..4 && DICTIONARY.any { foldForMatch(it) == folded }) return false
        if (t.length > 4) return false
        // 1–3 буквы без словарного смысла: «еек», «вв», …
        return folded.length in 1..3 && folded.all { it.isLetter() }
    }

    /**
     * Живой OCR после требований иногда даёт обрывок `уровень: 1/`
     * (рядом с уже верным `Уровень: 17`). Не путать с требованием уровня.
     */
    fun isJunkRequirementLevelLine(line: String): Boolean {
        val t = line.trim()
        if (t.isEmpty()) return false
        return JUNK_REQ_LEVEL_SLASH.matches(t)
    }

    /**
     * Одно слово CAPS из Latin lookalikes (`TEPCAMCT` / `ТЕРСАМСТ`) — шум иконки,
     * не имя предмета (в отличие от «Волшебная сумка» с native-кириллицей).
     */
    fun isLatinLookalikeGarbageToken(line: String): Boolean {
        val t = line.trim()
        if (' ' in t || t.length !in 5..16) return false
        val letters = t.filter { it.isLetter() }
        if (letters.length < 5 || letters.length != t.count { !it.isWhitespace() }) return false
        if (!letters.all { it.isUpperCase() }) return false
        if (letters.any { it in NATIVE_CYRILLIC }) return false
        val hasLat = letters.any { it in 'A'..'Z' }
        val hasCyr = letters.any { it in '\u0400'..'\u04FF' }
        if (!hasLat && !hasCyr) return false
        // Только confusable Latin↔Cyrillic; словарные имена не трогаем.
        if (DICTIONARY.any { foldForMatch(it) == foldForMatch(t) }) return false
        return letters.all { ch ->
            ch in LATIN_CONFUSABLE_LETTERS || ch in CYR_CONFUSABLE_LETTERS
        }
    }

    private val ORPHAN_BRACKET_NOISE = Regex("""^\[\d+\]$""")
    private val STANDALONE_STAT_RANGE = Regex("""^\[\d+\s*[-–—]\s*\d+\]$""")
    private val OCR_DECOR_MARKS = Regex("""[‹›]""")
    /** Отдельная строка ROI-шума «B1» / «В1» / «b1». */
    private val ROI_TRAILING_JUNK = rx("""^[BВbв]\d{1,2}$""")

    /** `уровень: 1/` / `Уровень: 17/` — цифра + хвост `/` без смысла требования. */
    private val JUNK_REQ_LEVEL_SLASH = rx("""^уровень\s*:\s*\d+\s*/+\s*$""")

    /** «№…‹», «‹ ©», смесь №/©/‹ без игрового смысла. */
    private val OCR_DECOR_GARBAGE = Regex(
        """№\S*[©®™]|[©®™]\s*$|№[А-Яа-яA-Za-z]{2,}""",
    )

    /** Только «ll»/«LL»/«11»/«||» и unicode Ⅱ — не путать с римской «II». */
    private val II_JUNK_TOKEN = Regex("""^(?:ll|LL|Ⅱ|11|\|\|)$""")
    /**
     * III: «lll»/«Ш», и живой OCR «Волшебные башмаки»: UI «III» → `1И` / `lИ` / `IIИ` / `|I|`
     * (три палочки сливаются в «1»+кириллическая «И» или палки с шумом).
     */
    private val III_JUNK_TOKEN = Regex(
        """^(?:lll|LLL|ill|iiı|ııı|111|\|\|\||ш{1,3}|Ш{1,3}|w{2,3}|W{2,3}|1[Ии]|[lI][Ии]|II[Ии]|\|I\||\|[Ии]\||\|1\|)$""",
        RegexOption.IGNORE_CASE,
    )
    /**
     * IV: `|\\`, `|||`, `|V`, `IY`, и живой OCR tooltip «IV»→`1\` / `1\\` / `1\M` / `1\М`
     * (палочка I→1/l/|, диагональ V→`\` , хвост M/М опционален).
     */
    private val IV_JUNK_TOKEN = Regex(
        """^(?:[|\\/]{1,3}|[|lI1!][VvYy]|[|lI1!][\\/]+[MmМм]?)$""",
        RegexOption.IGNORE_CASE,
    )
    private val V_JUNK_TOKEN = Regex("""^(?:У)$""")
    private val VI_JUNK_TOKEN = Regex("""^(?:V[lI1|]|Vl)$""", RegexOption.IGNORE_CASE)
    /** OCR «VI»: `М!` / `МГ` / `У!` / `\М!`. */
    private val VI_CYR_JUNK = Regex("""^[\\/]?[УуVvМмM][Гг!|lI1]$""")
    private val VII_JUNK_TOKEN = Regex("""^(?:V[lI1|]{2}|Vll)$""", RegexOption.IGNORE_CASE)
    private val VIII_JUNK_TOKEN = Regex("""^(?:V[lI1|]{3}|Vlll)$""", RegexOption.IGNORE_CASE)
    private val I_JUNK_TOKEN = Regex("""^(?:[|!і]|l)$""")
    private val ROMAN_SHORT = Regex("""^(viii|vii|vi|iv|v|iii|ii|i)$""", RegexOption.IGNORE_CASE)
    private val EXACT_ONLY_WORDS = setOf("меч")
    private val KNOWN_SHORT_TOKENS = setOf(
        "мир", "сила", "да", "нет", "щит", "шея", "руки", "ноги", "пояс", "меч",
    )
    /** ASCII, которые CHAR_MAP переводит в кириллицу. */
    private val LATIN_CONFUSABLE_LETTERS =
        "AaBbCcEeHhKkMmOoPpTtXxYy".toHashSet()
    private val CYR_CONFUSABLE_LETTERS =
        "АаВСсЕеНКкМмОоРрТХхУу".toHashSet()
    /** Кириллица вне Latin lookalike-map (б/ш/я/…). */
    private val NATIVE_CYRILLIC =
        "бБгГдДжЖзЗйЙпПфФчЧшШщЩъЪыЫьЬэЭюЮяЯёЁ".toHashSet()

    /**
     * OCR часто читает «4» как кавычку в диапазоне аффикса:
     * `["- 38]` / `[" - 38]` / `['-38]` ← `[4 - 38]` (кастеты: макс. урон).
     */
    private val QUOTE_AS_FOUR_RANGE = Regex(
        """\[(["'`´“”‘’])\s*[-–—]\s*(\d+)\s*\]""",
    )

    /** Чинит `п-4`, `[п - 4]`, `[l-4]`, `п -2]` (OCR `[1-2]`) внутри/после статов. */
    fun fixNumericRanges(line: String): String {
        var s = line
        // До общего pass по скобкам: `"`/`'` → `4` только в паттерне `["- N]`.
        s = QUOTE_AS_FOUR_RANGE.replace(s) { m ->
            "[4-${m.groupValues[2]}]"
        }
        s = Regex("""\[([^\[\]]+)\]""").replace(s) { m ->
            "[" + fixDigitsInToken(m.groupValues[1]) + "]"
        }
        // «п -2]» / «@-7]» / «№ -7]» / «а-2]» — OCR от `[1-…]`: `[`+«1» слились в п/@/а/№.
        s = Regex(
            """(?<=\s)([пП@аА№])\s*[-–—]\s*([${DIGIT_CONFUSABLES.keys.joinToString("")}\d]+)\s*\]\s*$""",
        ).replace(s) { m ->
            val opener = m.groupValues[1]
            var high = fixDigitsInToken(m.groupValues[2])
            // После `@`/`а`/`№` (←`[1`) хвост «2» часто читается как «7».
            if (opener == "@" || opener == "а" || opener == "А" || opener == "№") {
                if (high == "7") high = "2"
            }
            "[1-$high]"
        }
        // Общий случай: «1 -2]» / «l-4]» без открывающей скобки.
        s = Regex(
            """(?<=\s)([${DIGIT_CONFUSABLES.keys.joinToString("")}\d])\s*[-–—]\s*([${DIGIT_CONFUSABLES.keys.joinToString("")}\d]+)\s*\]\s*$""",
        ).replace(s) { m ->
            val a = fixDigitsInToken(m.groupValues[1])
            val b = fixDigitsInToken(m.groupValues[2])
            "[$a-$b]"
        }
        // без скобок в конце строки: «Ловкость п-4» → «1-4»
        s = Regex(
            """(?<=\s)([${DIGIT_CONFUSABLES.keys.joinToString("")}\d])\s*[-–—]\s*([${DIGIT_CONFUSABLES.keys.joinToString("")}\d]+)\s*$""",
        ).replace(s) { m ->
            val a = fixDigitsInToken(m.groupValues[1])
            val b = fixDigitsInToken(m.groupValues[2])
            "$a-$b"
        }
        // Аффиксы `+N …` / `-N% …`: голый хвост `1-1` → `[1-1]` (как в UI).
        if (AFFIX_LINE_START.containsMatchIn(s) && !s.trimEnd().endsWith(']')) {
            s = Regex("""\s+(\d+)\s*[-–—]\s*(\d+)\s*$""").replace(s) { m ->
                " [${m.groupValues[1]}-${m.groupValues[2]}]"
            }
        }
        if (AFFIX_LINE_START.containsMatchIn(s)) {
            // `И-4]` / `и-4` ← `[1-4]`.
            s = I_AS_OPEN_RANGE.replace(s) { m -> " [1-${m.groupValues[1]}]" }
            s = fixCastTimeTail(s)
        }
        // Фиксированный аффикс: `+250 Сопротивление [250]` → `[250-250]`.
        if (AFFIX_LINE_START.containsMatchIn(s)) {
            s = FIXED_AFFIX_RANGE.replace(s) { m ->
                val (head, value, percent, label, fixed) = m.destructured
                if (value == fixed && (value.length > 1 || percent.isNotEmpty())) {
                    "$head $label [$fixed-$fixed]"
                } else {
                    m.value
                }
            }
        }
        // Усечённый диапазон аффикса «[2]» ← «[1-2]» (потерян «1-»).
        if (AFFIX_LINE_START.containsMatchIn(s)) {
            s = Regex("""\[(\d)\]\s*$""").replace(s) { m ->
                "[1-${m.groupValues[1]}]"
            }
        }
        return s
    }

    private val FIXED_AFFIX_RANGE = Regex("""^([+\-](\d+)(%?))\s+([^\[\]]+?)\s*\[(\d+)\]\s*$""")
    private val I_AS_OPEN_RANGE = Regex("""\s+[Ии]\s*[-–—]\s*(\d+)\s*\]?\s*$""")
    private val CAST_TIME_LINE = rx("""^(-\d+%\s+)время\s+активац[а-я]*(?:\s*(.*))?$""")
    private val RANGE_IN_TAIL = Regex("""^\[?(\d+)\s*[-–—]\s*(\d+)\]?$""")
    private val FIXED_IN_TAIL = Regex("""^[\[(|]?(\d+)[\])|]?$""")

    /** Узкое `[7]` справа от «Время активации» OCR читает как `т`, `т"`, `|)`, `7]`. */
    private fun fixCastTimeTail(line: String): String {
        val m = CAST_TIME_LINE.find(line.trim()) ?: return line
        val (head, rawTail) = m.destructured
        val tail = rawTail.trim()
        val base = "${head}Время активации"
        if (tail.isEmpty()) return base
        RANGE_IN_TAIL.find(tail)?.let { return "$base [${it.groupValues[1]}-${it.groupValues[2]}]" }
        val fixed = FIXED_IN_TAIL.find(tail)?.groupValues?.get(1)
        if (fixed != null) return "$base [$fixed-$fixed]"
        // Нечитаемый короткий хвост отбрасываем, чтобы сохранить само значение.
        return if (tail.length <= 6 && (tail.length <= 3 || tail.any { !it.isLetter() })) base else line
    }

    /** Значок вставленного камня перед бонусом: OCR читает его как «У», «V», «Ф». */
    private val GEM_LINE = rx(
        """^(?:[♦▼▾◆●•*]|[УуVvYyvФфТтYyWwЧч]{1,2})\s*\+\s*(\d+)\s+((?:защита|сопротивление|уклонение|здоровье|меткость|(?:физ|маг)[а-я]*\.?\s*атака))\s*$""",
    )

    /** `У +26 Сопротивление` → `♦ +26 Сопротивление`. */
    fun markGemLine(line: String): String {
        val m = GEM_LINE.find(line.trim()) ?: return line
        return "♦ +${m.groupValues[1]} ${m.groupValues[2]}"
    }

    fun isGemLine(line: String): Boolean = line.trimStart().startsWith("♦ +")

    /** Кавычка, скобка или другой короткий хвост после `]`. */
    private val TRAILING_RANGE_JUNK = Regex("""(\])\s*[‘’“”«»'"`‹›\[\]]+\s*$""")
    private val AFFIX_LINE_START = Regex("""^[+\-]\d""")
    private val COMPARE_DELTA = Regex("""\s*\([+\-]\d+(?:[.,]\d+)?\)""")
    private val TRAILING_OVERLAY_PIPES = Regex("""\s*\|+\s*$""")
    /** `Защита ы` / `Сопротивление а` — 1–2 буквы после целого слова. */
    private val TRAILING_STAT_LETTER_JUNK = Regex(
        """\s+[A-Za-zА-Яа-яЁё]{1,2}$""",
    )

    fun fixDigitsInToken(token: String): String = buildString(token.length) {
        for (ch in token) {
            when {
                ch.isDigit() -> append(ch)
                DIGIT_CONFUSABLES.containsKey(ch) -> append(DIGIT_CONFUSABLES.getValue(ch))
                ch in "-–— \t" -> append(if (ch == '\t') ' ' else ch)
                else -> append(ch)
            }
        }
    }

    private fun mapConfusableChars(text: String): String {
        val out = StringBuilder(text.length)
        for (ch in text) {
            if (ch.isDigit() || ch in "+-–—[]().,:%/·| ") {
                out.append(ch)
                continue
            }
            out.append(CHAR_MAP[ch] ?: ch)
        }
        return out.toString()
    }

    private fun rewriteWithDictionary(line: String): String {
        // Не схлопывать «Мир: I» / «Уровень: 19» в одно словарное слово.
        if (':' in line) {
            return rewriteTokensOnly(line)
        }
        val leadingNums = Regex("""^\d+\s*""").find(line)
        val core = if (leadingNums != null) line.substring(leadingNums.range.last + 1) else line
        val prefix = leadingNums?.value.orEmpty()
        matchDictionary(core, allowFuzzy = leadingNums == null)?.let {
            return prefix + restoreCasing(core, it)
        }
        if (leadingNums == null) {
            matchDictionary(line, allowFuzzy = true)?.let { return restoreCasing(line, it) }
        }
        return rewriteTokensOnly(line)
    }

    private fun rewriteTokensOnly(line: String): String {
        val tokens = Regex("""[^\s\[\]()+:,./|—–\-]+|[\s\[\]()+:,./|—–\-]+""")
            .findAll(line)
            .map { it.value }
            .toList()
        if (tokens.isEmpty()) return line
        val rebuilt = StringBuilder()
        for (token in tokens) {
            if (token.isBlank() || token.all { !it.isLetter() }) {
                rebuilt.append(token)
                continue
            }
            // Одиночные римские/короткие токены не трогаем fuzzy («I», «II»).
            if (token.length <= 2) {
                rebuilt.append(token)
                continue
            }
            rebuilt.append(matchDictionary(token, allowFuzzy = true) ?: token)
        }
        return matchMultiWord(rebuilt.toString())
    }

    private fun matchMultiWord(line: String): String {
        if (':' in line) return line
        val words = line.split(Regex("""\s+""")).filter { it.isNotBlank() }
        if (words.size < 2) return line
        val out = words.toMutableList()
        var i = 0
        while (i < out.size) {
            var matched = false
            for (len in 3 downTo 2) {
                if (i + len > out.size) continue
                if (out[i].all { it.isDigit() }) continue
                if (out.subList(i, i + len).any { ':' in it || it.length <= 2 }) continue
                val phrase = out.subList(i, i + len).joinToString(" ")
                val hit = matchDictionary(phrase, allowFuzzy = true)
                if (hit != null) {
                    out[i] = hit
                    repeat(len - 1) { out.removeAt(i + 1) }
                    matched = true
                    break
                }
            }
            if (!matched) i++
        }
        return out.joinToString(" ")
    }

    private fun matchDictionary(raw: String, allowFuzzy: Boolean): String? {
        val folded = foldForMatch(raw)
        if (folded.length < 3) return null
        DICTIONARY.firstOrNull { foldForMatch(it) == folded }?.let { return restoreCasing(raw, it) }
        if (!allowFuzzy) return null
        if (folded.any { it.isDigit() }) return null
        var best: String? = null
        var bestDist = Int.MAX_VALUE
        val maxDist = when {
            folded.length <= 5 -> 1
            folded.length <= 10 -> 2
            else -> 3
        }
        for (word in DICTIONARY) {
            // «Меч» — только точно: иначе хвост «мет» от «Предмет» становится названием.
            if (word in EXACT_ONLY_WORDS) continue
            val wf = foldForMatch(word)
            if (kotlin.math.abs(wf.length - folded.length) > maxDist) continue
            val d = levenshtein(folded, wf)
            if (d < bestDist && d <= maxDist) {
                bestDist = d
                best = word
            }
        }
        return best?.let { restoreCasing(raw, it) }
    }

    fun foldForMatch(text: String): String {
        val mapped = mapConfusableChars(text).lowercase()
        return buildString(mapped.length) {
            for (ch in mapped) {
                when (ch) {
                    'ё' -> append('е')
                    'й' -> append('и')
                    else -> if (ch.isLetter() || ch.isDigit()) append(ch)
                }
            }
        }
    }

    private fun restoreCasing(original: String, canonical: String): String {
        val letters = original.filter { it.isLetter() }
        if (letters.isNotEmpty() && letters.all { it.isUpperCase() }) return canonical.uppercase()
        val firstLetter = original.firstOrNull { it.isLetter() }
        if (firstLetter == null || firstLetter.isUpperCase() || !original.first().isLetter()) {
            return canonical.replaceFirstChar { it.uppercaseChar() }
        }
        return canonical
    }

    private fun levenshtein(a: String, b: String): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        val prev = IntArray(b.length + 1) { it }
        val cur = IntArray(b.length + 1)
        for (i in 1..a.length) {
            cur[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                cur[j] = minOf(cur[j - 1] + 1, prev[j] + 1, prev[j - 1] + cost)
            }
            for (j in prev.indices) prev[j] = cur[j]
        }
        return prev[b.length]
    }
}

/** Декоратор: нормализует выход любого [TextRecognizer]. */
class NormalizingTextRecognizer(
    private val inner: TextRecognizer,
) : TextRecognizer, AutoCloseable {
    override suspend fun recognize(image: ArgbImage): RecognitionResult {
        val raw = inner.recognize(image)
        val normalized = OcrTextNormalizer.normalize(raw.fullText)
        val lines = normalized.lines().map { it.trim() }.filter { it.isNotEmpty() }
        return RecognitionResult(lines = lines, fullText = normalized)
    }

    override fun close() {
        when (inner) {
            is AutoCloseable -> inner.close()
            is MlKitTextRecognizer -> inner.close()
            is TessRussianTextRecognizer -> inner.close()
        }
    }
}
