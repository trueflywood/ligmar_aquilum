package com.trueflywood.ligmaraquilum.ligmar.model

data class EquippedItem(
    val slot: Slot,
    val name: String,
    val quality: ItemQuality = ItemQuality.UNKNOWN,
    val rank: ItemRank = ItemRank.UNKNOWN,
    val sockets: GemSockets = GemSockets.NONE,
    val raw: Map<String, String> = emptyMap(),
    /** Мощь предмета из колонки или ячейки таблицы «Надетое» на странице персонажа. */
    val power: Int? = null,
    /** Заточка `+N` из таблицы «Надетое». */
    val enchant: Int? = null,
    /** Характеристики из ячейки «Надетое» на странице персонажа; пусто → сравнение только по quality/rank. */
    val stats: List<ParsedStat> = emptyList(),
)
