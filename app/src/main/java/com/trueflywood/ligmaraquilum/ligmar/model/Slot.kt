package com.trueflywood.ligmaraquilum.ligmar.model

/** Слот экипировки. */
enum class Slot(val displayName: String) {
    HELMET("Шлем"),
    ARMOR("Броня"),
    PANTS("Штаны"),
    BOOTS("Сапоги"),
    GLOVES("Перчатки"),
    WEAPON("Оружие"),
    SHIELD("Щит"),
    AMULET("Амулет"),
    RING("Кольцо"),
    RING_2("Кольцо 2"),
    CLOAK("Плащ"),
    BELT("Пояс"),
    POTION("Зелье"),
    OTHER("Прочее"),
    UNKNOWN("?");

    companion object {
        fun parse(raw: String?): Slot {
            val text = raw?.trim().orEmpty()
            if (text.isEmpty()) return UNKNOWN
            val lower = text.lowercase()
            return when {
                lower.contains("шлем") || lower.contains("голова") || lower.contains("наголов") -> HELMET
                lower == "грудь" || lower.contains("брон") || lower.contains("нагруд") ||
                    lower.contains("доспех") || lower.contains("мантия") -> ARMOR
                lower.contains("штаны") || lower.contains("поножи") || lower == "ноги" ||
                    lower.contains("брюки") -> PANTS
                lower.contains("сапог") || lower.contains("ботин") || lower.contains("ступн") ||
                    lower.contains("башмак") -> BOOTS
                lower.contains("перчат") || lower.contains("наруч") || lower.contains("рукавиц") ||
                    lower == "руки" -> GLOVES
                lower.contains("оруж") || lower.contains("меч") || lower.contains("посох") ||
                    lower.contains("кинжал") || lower.contains("лук") || lower.contains("кастет") -> WEAPON
                // не путать со статом «Защита»
                lower == "щит" || lower.startsWith("щит ") -> SHIELD
                lower.contains("амулет") || lower.contains("ожерел") || lower == "шея" ||
                    lower.contains("кулон") || lower.contains("подвеск") -> AMULET
                lower.contains("кольцо 2") || lower.contains("кольцо2") || lower == "кольцо ii" -> RING_2
                lower.contains("кольц") || lower == "палец" -> RING
                lower.contains("плащ") || lower.contains("накид") || lower == "плечи" -> CLOAK
                lower.contains("пояс") || lower.contains("сумк") -> BELT
                lower.contains("зель") || lower.contains("флакон") || lower.contains("зелье") -> POTION
                else -> OTHER
            }
        }
    }
}
