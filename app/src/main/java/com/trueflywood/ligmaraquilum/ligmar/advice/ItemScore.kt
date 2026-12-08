package com.trueflywood.ligmaraquilum.ligmar.advice

import com.trueflywood.ligmaraquilum.ligmar.model.EquippedItem
import com.trueflywood.ligmaraquilum.ligmar.model.GemSockets
import com.trueflywood.ligmaraquilum.ligmar.model.ItemQuality
import com.trueflywood.ligmaraquilum.ligmar.model.ItemRank
import com.trueflywood.ligmaraquilum.ligmar.model.ParsedItem
import com.trueflywood.ligmaraquilum.ligmar.model.StashItem
import com.trueflywood.ligmaraquilum.ligmar.model.BackpackItem

/**
 * Сжатая оценка предмета для сравнения (качество × ранг × пустые ◆ × заточка).
 * Не претендует на точный DPS — только относительный порядок для правил v1.
 */
internal object ItemScore {
    fun of(
        quality: ItemQuality,
        rank: ItemRank,
        sockets: GemSockets = GemSockets.NONE,
        enchant: Int? = null,
        power: Int? = null,
    ): Int {
        val q = quality.rank.coerceAtLeast(0)
        val r = rank.level.coerceAtLeast(0)
        val empty = sockets.empty.coerceAtLeast(0)
        val ench = enchant?.coerceAtLeast(0) ?: 0
        // Мощь предмета — слабый тай-брейкер, если есть.
        val p = (power ?: 0).coerceAtLeast(0) / 20
        return q * 100 + r * 20 + empty * 8 + ench * 5 + p
    }

    fun of(item: ParsedItem): Int = of(
        quality = item.quality,
        rank = item.rank.takeIf { it != ItemRank.UNKNOWN } ?: item.tier,
        sockets = item.gemSockets,
        enchant = item.enchant,
        power = item.power,
    )

    fun of(item: EquippedItem): Int = of(
        quality = item.quality,
        rank = item.rank.takeIf { it != ItemRank.UNKNOWN }
            ?: ItemRank.fromTableRaw(item.raw, item.name),
        sockets = item.sockets,
    )

    fun of(item: BackpackItem): Int = of(
        quality = item.quality,
        rank = item.rank,
        sockets = item.sockets,
    )

    fun of(item: StashItem): Int = of(
        quality = item.quality,
        rank = item.rank,
        sockets = item.sockets,
    )

    /** Значимое улучшение относительно текущего. */
    fun isMeaningfulUpgrade(candidate: Int, current: Int): Boolean =
        candidate > current + 15

    /** Слабое / на вырост. */
    fun isMildUpgrade(candidate: Int, current: Int): Boolean =
        candidate > current && candidate <= current + 15

    fun isComparable(candidate: Int, current: Int): Boolean =
        kotlin.math.abs(candidate - current) <= 15
}
