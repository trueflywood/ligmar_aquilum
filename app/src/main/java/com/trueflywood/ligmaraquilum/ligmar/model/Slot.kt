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
    OTHER("Прочее"),
    UNKNOWN("?");

    companion object {
        fun parse(raw: String?): Slot {
            val text = raw?.trim().orEmpty()
            if (text.isEmpty()) return UNKNOWN
            val lower = text.lowercase()
            return when {
                lower.contains("шлем") || lower.contains("голова") -> HELMET
                lower.contains("брон") || lower.contains("нагруд") || lower.contains("доспех") -> ARMOR
                lower.contains("штаны") || lower.contains("поножи") || lower.contains("ноги") -> PANTS
                lower.contains("сапог") || lower.contains("ботин") -> BOOTS
                lower.contains("перчат") || lower.contains("рук") -> GLOVES
                lower.contains("оруж") || lower.contains("меч") || lower.contains("посох") ||
                    lower.contains("кинжал") || lower.contains("лук") -> WEAPON
                lower.contains("щит") -> SHIELD
                lower.contains("амулет") || lower.contains("ожерел") -> AMULET
                lower.contains("кольцо 2") || lower.contains("кольцо2") || lower == "кольцо ii" -> RING_2
                lower.contains("кольц") -> RING
                lower.contains("плащ") || lower.contains("накид") -> CLOAK
                lower.contains("пояс") -> BELT
                else -> OTHER
            }
        }
    }
}
