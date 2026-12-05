package com.trueflywood.ligmaraquilum.ligmar.model

/** Ранг/tier предмета I–VIII (римские или арабские). */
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
        fun parse(raw: String?): ItemRank {
            val text = raw?.trim().orEmpty()
            if (text.isEmpty()) return UNKNOWN
            val cleaned = text.uppercase()
                .replace("ранг", "", ignoreCase = true)
                .replace("tier", "", ignoreCase = true)
                .replace(" ", "")
            // Longer roman numerals first to avoid "VIII" → "III" etc.
            return when {
                cleaned == "VIII" || cleaned == "8" || cleaned.contains("VIII") -> VIII
                cleaned == "VII" || cleaned == "7" || cleaned.contains("VII") -> VII
                cleaned == "VI" || cleaned == "6" || cleaned.contains("VI") -> VI
                cleaned == "IV" || cleaned == "4" || cleaned.contains("IV") -> IV
                cleaned == "V" || cleaned == "5" || (cleaned.contains("V") && !cleaned.contains("I")) -> V
                cleaned == "III" || cleaned == "3" || cleaned.contains("III") -> III
                cleaned == "II" || cleaned == "2" || cleaned.contains("II") -> II
                cleaned == "I" || cleaned == "1" || cleaned.contains("I") -> I
                else -> UNKNOWN
            }
        }
    }
}
