package com.trueflywood.ligmaraquilum.ligmar.model

/**
 * Сет и тип брони персонажа: тяжёлый / лёгкий (кожа) / волшебный.
 * Чужой сет или тип слота не отдаём и не кладём «на вырост».
 * Украшения, оружие и плащ этим фильтром не режем: подвеска ≠ амулет
 * по-прежнему может остаться на вырост.
 */
object GearSetFit {
    enum class ArmorLine {
        HEAVY,
        LIGHT,
        MAGIC,
    }

    private val ARMOR_SLOTS = setOf(
        Slot.HELMET,
        Slot.ARMOR,
        Slot.PANTS,
        Slot.BOOTS,
        Slot.GLOVES,
        Slot.BELT,
    )

    fun isArmorSlot(slot: Slot): Boolean = slot in ARMOR_SLOTS

    fun lineOf(name: String?, kind: String? = null): ArmorLine? {
        val text = normalize(listOfNotNull(name, kind).joinToString(" ")) ?: return null
        return when {
            text.contains("волшебн") -> ArmorLine.MAGIC
            text.contains("тяжёл") || text.contains("тяжел") || text.contains("стальн") ->
                ArmorLine.HEAVY
            text.contains("легк") || text.contains("кожан") ->
                ArmorLine.LIGHT
            text.contains("латн") || text.contains("латы") -> ArmorLine.HEAVY
            else -> null
        }
    }

    fun fits(
        card: CharacterCard,
        slot: Slot,
        itemName: String?,
        itemKind: String? = null,
        allowMagicBag: Boolean = false,
    ): Boolean = mismatchReason(card, slot, itemName, itemKind, allowMagicBag) == null

    /**
     * null — подходит или сет/тип нельзя уверенно сравнить.
     * Иначе короткая причина для аудита требований.
     * [allowMagicBag] — профиль персонажа предпочитает Волшебную сумку:
     * её не отклоняет надетый лёгкий пояс или ожидаемый лёгкий сет.
     */
    fun mismatchReason(
        card: CharacterCard,
        slot: Slot,
        itemName: String?,
        itemKind: String? = null,
        allowMagicBag: Boolean = false,
    ): String? {
        if (!isArmorSlot(slot)) return null
        val candidateType = ItemType.key(itemName, itemKind)
        val candidateLine = lineOf(itemName, itemKind)
        val expectedType = expectedType(card, slot)
        val expectedLine = expectedLine(card, slot)
        if (allowMagicBag && slot == Slot.BELT &&
            candidateType == "сумка" && candidateLine == ArmorLine.MAGIC &&
            expectedLine == ArmorLine.LIGHT &&
            (expectedType == null || expectedType == "пояс" || expectedType == "сумка")
        ) {
            return null
        }
        if (candidateType != null && expectedType != null &&
            !ItemType.same(candidateType, expectedType)
        ) {
            return "тип (нужен $expectedType, предмет $candidateType)"
        }
        if (candidateLine != null && expectedLine != null && candidateLine != expectedLine) {
            return "сет (нужен ${lineLabel(expectedLine)}, предмет ${lineLabel(candidateLine)})"
        }
        return null
    }

    fun expectedLine(card: CharacterCard, slot: Slot): ArmorLine? {
        equippedName(card, slot)?.let { lineOf(it) }?.let { return it }
        majorityEquippedLine(card)?.let { return it }
        lineFromBuild(card)?.let { return it }
        return classDefaultLine(card)
    }

    fun expectedType(card: CharacterCard, slot: Slot): String? {
        equippedName(card, slot)?.let { ItemType.key(it) }?.let { return it }
        return classDefaultType(card, slot)
    }

    private fun equippedName(card: CharacterCard, slot: Slot): String? =
        card.equipped.firstOrNull { sameSlot(it.slot, slot) }?.name?.takeIf { it.isNotBlank() }

    private fun majorityEquippedLine(card: CharacterCard): ArmorLine? {
        val lines = card.equipped
            .filter { isArmorSlot(it.slot) }
            .mapNotNull { lineOf(it.name) }
        if (lines.isEmpty()) return null
        return lines.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key
    }

    private fun lineFromBuild(card: CharacterCard): ArmorLine? {
        val blob = normalize(
            listOfNotNull(card.recommendedBuild, card.descriptionExcerpt).joinToString(" "),
        ) ?: return null
        return when {
            blob.contains("волшебн") && (blob.contains("брон") || blob.contains("сет") ||
                blob.contains("обмундир") || blob.contains("мантия") || blob.contains("капюшон")) ->
                ArmorLine.MAGIC
            blob.contains("тяжел") || blob.contains("лат") ->
                ArmorLine.HEAVY
            blob.contains("кожан") || blob.contains("легк") ->
                ArmorLine.LIGHT
            else -> null
        }
    }

    private fun classDefaultLine(card: CharacterCard): ArmorLine? =
        when (LigmarClassMatcher.characterClass(card)) {
            "Воин", "Страж" -> ArmorLine.HEAVY
            "Лучник", "Убийца" -> ArmorLine.LIGHT
            "Маг", "Жрец" -> ArmorLine.MAGIC
            else -> null
        }

    private fun classDefaultType(card: CharacterCard, slot: Slot): String? {
        val klass = LigmarClassMatcher.characterClass(card) ?: return null
        return when (slot) {
            Slot.HELMET -> when (klass) {
                "Воин", "Страж" -> "шлем"
                "Лучник", "Убийца" -> "наголовье"
                "Маг", "Жрец" -> "капюшон"
                else -> null
            }
            Slot.ARMOR -> when (klass) {
                "Маг", "Жрец" -> "мантия"
                "Воин", "Страж", "Лучник", "Убийца" -> "броня"
                else -> null
            }
            Slot.PANTS -> when (klass) {
                "Лучник", "Убийца" -> "штаны"
                "Воин", "Страж", "Маг", "Жрец" -> "брюки"
                else -> null
            }
            Slot.BOOTS -> when (klass) {
                "Маг", "Жрец" -> "башмаки"
                "Воин", "Страж", "Лучник", "Убийца" -> "сапоги"
                else -> null
            }
            Slot.GLOVES -> when (klass) {
                "Воин", "Страж" -> "рукавицы"
                "Лучник", "Убийца" -> "наручи"
                "Маг", "Жрец" -> "перчатки"
                else -> null
            }
            // Пояс: тип только с надетого. Класс не задаёт «ремень vs сумка» —
            // у кастетов воин носит лёгкий пояс, лучник часто берёт сумку.
            Slot.BELT -> null
            else -> null
        }
    }

    private fun lineLabel(line: ArmorLine): String = when (line) {
        ArmorLine.HEAVY -> "тяжёлый"
        ArmorLine.LIGHT -> "лёгкий"
        ArmorLine.MAGIC -> "волшебный"
    }

    private fun sameSlot(a: Slot, b: Slot): Boolean {
        if (a == b) return true
        val rings = setOf(Slot.RING, Slot.RING_2)
        return a in rings && b in rings
    }

    private fun normalize(raw: String?): String? {
        val text = raw
            ?.lowercase()
            ?.replace('ё', 'е')
            ?.replace(Regex("""\s+"""), " ")
            ?.trim()
            .orEmpty()
        return text.takeIf { it.isNotEmpty() }
    }
}
