package com.trueflywood.ligmaraquilum.ligmar.model

/** Ранг предмета I–IV (римские или арабские). */
enum class ItemRank(val level: Int, val label: String) {
    I(1, "I"),
    II(2, "II"),
    III(3, "III"),
    IV(4, "IV"),
    UNKNOWN(0, "?");

    companion object {
        fun parse(raw: String?): ItemRank {
            val text = raw?.trim().orEmpty()
            if (text.isEmpty()) return UNKNOWN
            val cleaned = text.uppercase()
                .replace("ранг", "", ignoreCase = true)
                .replace(" ", "")
            return when {
                cleaned == "IV" || cleaned == "4" -> IV
                cleaned == "III" || cleaned == "3" -> III
                cleaned == "II" || cleaned == "2" -> II
                cleaned == "I" || cleaned == "1" -> I
                cleaned.contains("IV") -> IV
                cleaned.contains("III") -> III
                cleaned.contains("II") -> II
                cleaned.contains("I") -> I
                else -> UNKNOWN
            }
        }
    }
}
