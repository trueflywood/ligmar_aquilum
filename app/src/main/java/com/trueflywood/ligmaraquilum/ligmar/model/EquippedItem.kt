package com.trueflywood.ligmaraquilum.ligmar.model

data class EquippedItem(
    val slot: Slot,
    val name: String,
    val quality: ItemQuality = ItemQuality.UNKNOWN,
    val rank: ItemRank = ItemRank.UNKNOWN,
    val sockets: GemSockets = GemSockets.NONE,
    val raw: Map<String, String> = emptyMap(),
    /** Мощь предмета; из колонки таблицы или заметки Aquilum. */
    val power: Int? = null,
    /** Характеристики из заметки `Предметы/`; пусто → сравнение только по quality/rank. */
    val stats: List<ParsedStat> = emptyList(),
)
