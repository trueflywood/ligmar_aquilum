package com.trueflywood.ligmaraquilum.ligmar.model

/** Ранг/tier предмета I–VIII (римские или арабские). В Ligmar «Уровень» предмета = тир. */
enum class ItemRank(val level: Int, val label: String) {
    I(1, "I"),
    II(2, "II"),
    III(3, "III"),
    IV(4, "IV"),
    V(5, "V"),
    VI(6, "VI"),
    VII(7, "VII"),
    VIII(8, "VIII"),
    UNKNOWN(0, "?");

    companion object {
        private val ROMAN_TOKEN = Regex(
            """\b(VIII|VII|VI|IV|V|III|II|I)\b""",
            RegexOption.IGNORE_CASE,
        )
        private val ARABIC_TIER = Regex("""\b([1-8])\b""")
        private val NOISE = Regex(
            """ранг|tier|тир|уровень|ур\.?|level|lvl\.?|lv\.?""",
            RegexOption.IGNORE_CASE,
        )

        fun parse(raw: String?): ItemRank {
            val text = raw?.trim().orEmpty()
            if (text.isEmpty()) return UNKNOWN

            // Смешанные ячейки «Редкий III» / «III уровень» / «ур. IV».
            ROMAN_TOKEN.find(text)?.value?.let { token ->
                fromRomanToken(token)?.let { return it }
            }

            val cleaned = NOISE.replace(text, " ")
                .uppercase()
                .replace(Regex("""[^A-Z0-9IVXLCDM]+"""), "")
                .trim()
            if (cleaned.isEmpty()) return UNKNOWN

            fromRomanToken(cleaned)?.let { return it }

            // Арабский 1–8 только как целое значение ячейки (не «30» из ур. персонажа).
            if (cleaned.length == 1 && cleaned[0] in '1'..'8') {
                return fromLevel(cleaned[0] - '0')
            }
            ARABIC_TIER.find(text)?.groupValues?.get(1)?.toIntOrNull()?.let { n ->
                // В длинных строках с другими цифрами арабский тир не угадываем.
                if (text.filter { it.isDigit() }.length == 1) {
                    return fromLevel(n)
                }
            }
            return UNKNOWN
        }

        /** Первый успешно распознанный тир среди кандидатов (ячейки, OCR-строки, raw). */
        fun firstParsed(vararg candidates: String?): ItemRank {
            for (c in candidates) {
                val parsed = parse(c)
                if (parsed != UNKNOWN) return parsed
            }
            return UNKNOWN
        }

        /**
         * Достаёт тир из карты сырых ячеек таблицы (ключи «Уровень» / «Ранг» / …)
         * и произвольных строк (качество «Редкий III», OCR).
         */
        fun fromTableRaw(
            raw: Map<String, String>,
            vararg extra: String?,
        ): ItemRank {
            val preferredKeys = raw.entries
                .filter { (k, _) -> looksLikeRankHeader(k) }
                .map { it.value }
            val otherValues = raw.entries
                .filterNot { (k, _) -> looksLikeRankHeader(k) }
                .map { it.value }
            return firstParsed(
                *preferredKeys.toTypedArray(),
                *extra,
                *otherValues.toTypedArray(),
            )
        }

        fun looksLikeRankHeader(header: String): Boolean {
            val h = header.lowercase().trim()
            if (h.isEmpty()) return false
            return h == "ранг" || h == "tier" || h == "тир" ||
                h == "уровень" || h == "ур" || h == "ур." ||
                h == "lvl" || h == "lv" || h == "level" ||
                h.contains("уровень предмета") ||
                h.contains("ранг") || h.contains("tier") || h.contains("тир") ||
                (h.contains("уровень") && !h.contains("персонаж")) ||
                h.startsWith("ур")
        }

        fun fromLevel(level: Int): ItemRank = when (level) {
            1 -> I
            2 -> II
            3 -> III
            4 -> IV
            5 -> V
            6 -> VI
            7 -> VII
            8 -> VIII
            else -> UNKNOWN
        }

        private fun fromRomanToken(token: String): ItemRank? {
            val t = token.trim().uppercase()
            return when (t) {
                "VIII", "8" -> VIII
                "VII", "7" -> VII
                "VI", "6" -> VI
                "IV", "4" -> IV
                "V", "5" -> V
                "III", "3" -> III
                "II", "2" -> II
                "I", "1" -> I
                else -> null
            }
        }
    }
}
