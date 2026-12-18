package com.trueflywood.ligmaraquilum.ligmar.model

/**
 * Семейство предмета внутри слота: капюшон ≠ шлем, подвеска ≠ амулет.
 * Слот (Голова / Шея) для сравнения «на вырост» недостаточен.
 */
object ItemType {
    /**
     * Канонический ключ типа. Имя важнее ярлыка Aquilum «Тип» (у капюшона тип может быть «Шлем»).
     */
    fun key(name: String?, kind: String? = null): String? =
        familyFrom(name) ?: familyFrom(kind)

    fun same(a: String?, b: String?): Boolean {
        val left = a?.takeIf { it.isNotBlank() } ?: return false
        val right = b?.takeIf { it.isNotBlank() } ?: return false
        return left == right
    }

    private fun familyFrom(raw: String?): String? {
        val text = normalize(raw) ?: return null
        for ((stem, key) in FAMILIES) {
            if (text.contains(stem)) return key
        }
        return null
    }

    private fun normalize(raw: String?): String? {
        val text = raw
            ?.lowercase()
            ?.replace('ё', 'е')
            ?.replace(Regex("""\+\d+"""), " ")
            ?.replace(Regex("""\s+"""), " ")
            ?.trim()
            .orEmpty()
        return text.takeIf { it.isNotEmpty() }
    }

    /** Длинные основы раньше коротких, чтобы «наголовье» не схлопнулось в чужой тип. */
    private val FAMILIES: List<Pair<String, String>> = listOf(
        "капюшон" to "капюшон",
        "наголов" to "наголовье",
        "шлем" to "шлем",
        "подвеск" to "подвеска",
        "амулет" to "амулет",
        "кулон" to "кулон",
        "ожерел" to "ожерелье",
        "мантия" to "мантия",
        "кираса" to "кираса",
        "доспех" to "доспех",
        "брон" to "броня",
        "понож" to "поножи",
        "брюк" to "брюки",
        "штан" to "штаны",
        "башмак" to "башмаки",
        "сапог" to "сапоги",
        "ботин" to "сапоги",
        "рукавиц" to "рукавицы",
        "наруч" to "наручи",
        "перчат" to "перчатки",
        "сумк" to "сумка",
        "пояс" to "пояс",
        "ремень" to "ремень",
        "кастет" to "кастеты",
        "кинжал" to "кинжалы",
        "стилет" to "стилет",
        "посох" to "посох",
        "арбалет" to "арбалет",
        "топор" to "топор",
        "молот" to "молот",
        "меч" to "меч",
        "лук" to "лук",
        "кольц" to "кольцо",
        "плащ" to "плащ",
        "накид" to "плащ",
        "щит" to "щит",
    )
}
