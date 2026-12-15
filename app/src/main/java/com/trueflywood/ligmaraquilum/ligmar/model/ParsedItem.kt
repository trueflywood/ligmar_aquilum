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

/**
 * Происхождение строки стата на карточке предмета.
 * Не путать с [ParsedItem.kind] (тип/вид предмета).
 */
enum class StatKind {
    /** База: `81 Защита`, `Защита 18`, диапазон атаки. */
    BASE,
    /** Ролл-аффикс: `+32 Сопротивление [22 - 80]`. */
    AFFIX,
    /** База с бонусом заточки (зелёный `+N`); см. [ParsedStat.fromEnchant]/bonus]. */
    ENCHANT,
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
    /** База / аффикс / заточка — из ветки парсера, не эвристика по ключу. */
    val kind: StatKind = StatKind.BASE,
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
