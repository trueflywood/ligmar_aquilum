package com.trueflywood.ligmaraquilum.ligmar.model

/**
 * Предмет, распознанный со скриншота (фаза 2b).
 * Поля nullable/частичные — OCR может недочитать; советник (фаза 3) обязан это учитывать.
 */
data class ParsedItem(
    val name: String? = null,
    val power: Int? = null,
    val slotLabel: String? = null,
    val slot: Slot = Slot.UNKNOWN,
    /** Тир предмета I–VIII (= уровень вещи в UI Ligmar). */
    val tier: ItemRank = ItemRank.UNKNOWN,
    val quality: ItemQuality = ItemQuality.UNKNOWN,
    val enchant: Int? = null,
    val stats: List<ParsedStat> = emptyList(),
    val gemSockets: GemSockets = GemSockets.NONE,
    val requirements: ParsedRequirements = ParsedRequirements(),
    val kind: String? = null,
    val effect: ParsedEffect? = null,
    val activationNote: String? = null,
    val iconBounds: IntRect? = null,
    val rawOcrText: String = "",
    val confidence: Float = 0f,
    /** Путь заметки Aquilum (`Ligmar Online/Предметы/…`), если сопоставление по имени удалось. */
    val aquilumNotePath: String? = null,
) {
    /** Синоним [tier]: ранг/уровень предмета I–VIII. */
    val rank: ItemRank get() = tier
}

data class IntRect(
    val x: Int,
    val y: Int,
    val width: Int,
    val height: Int,
) {
    val right: Int get() = x + width
    val bottom: Int get() = y + height
}

data class ParsedStat(
    /** Стабильный ключ: mana, defense, physicalAttack, … */
    val key: String,
    /** Подпись как в UI/OCR. */
    val label: String,
    val value: Double? = null,
    val min: Double? = null,
    val max: Double? = null,
    val rangeMin: Double? = null,
    val rangeMax: Double? = null,
    val unit: String? = null,
    val fromEnchant: Boolean = false,
    val bonus: Double? = null,
)

data class ParsedRequirements(
    val world: ItemRank? = null,
    val level: Int? = null,
    val strength: Int? = null,
    val agility: Int? = null,
    val intellect: Int? = null,
    val classes: List<String> = emptyList(),
    val healthPowder: Int? = null,
    val manaPowder: Int? = null,
)

data class ParsedEffect(
    val restores: String? = null,
    val amount: Int? = null,
    val durationSec: Int? = null,
    val text: String? = null,
)
