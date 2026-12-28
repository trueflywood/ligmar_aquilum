package com.trueflywood.ligmaraquilum.ligmar.model

data class BackpackItem(
    val name: String,
    val quality: ItemQuality = ItemQuality.UNKNOWN,
    val rank: ItemRank = ItemRank.UNKNOWN,
    val quantity: Int = 1,
    val sockets: GemSockets = GemSockets.NONE,
    val slotHint: Slot? = null,
    /** Требование уровня персонажа (не тир I–VIII). */
    val reqLevel: Int? = null,
    /** Семейство: капюшон / шлем / подвеска / амулет … */
    val itemType: String? = null,
    val raw: Map<String, String> = emptyMap(),
    /** Характеристики из таблицы «Рюкзак» на странице персонажа; пусто → сравнение только по quality/rank. */
    val stats: List<ParsedStat> = emptyList(),
    val power: Int? = null,
    val enchant: Int? = null,
)
