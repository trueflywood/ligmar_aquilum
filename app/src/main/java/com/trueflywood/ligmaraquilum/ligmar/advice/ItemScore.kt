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
    /** Слагаемые [of]: качество×100 + ранг×20 + пустые◆×8 + заточка×5 + мощь/20. */
    data class Breakdown(
        val total: Int,
        val quality: Int,
        val rank: Int,
        val emptySockets: Int,
        val enchant: Int,
        val power: Int,
    ) {
        /** Человекочитаемо: `оценка 428 = качество 400 + ранг 60 + ◆ 24 + заточка 10 + мощь 6`. */
        fun format(prefix: String = "оценка"): String {
            val parts = ArrayList<String>(5)
            parts += "качество $quality"
            parts += "ранг $rank"
            parts += "◆ $emptySockets"
            parts += "заточка $enchant"
            parts += "мощь $power"
            return "$prefix $total = ${parts.joinToString(" + ")}"
        }
    }

    fun breakdown(
        quality: ItemQuality,
        rank: ItemRank,
        sockets: GemSockets = GemSockets.NONE,
        enchant: Int? = null,
        power: Int? = null,
    ): Breakdown {
        val q = quality.rank.coerceAtLeast(0) * 100
        val r = rank.level.coerceAtLeast(0) * 20
        val empty = sockets.empty.coerceAtLeast(0) * 8
        val ench = (enchant?.coerceAtLeast(0) ?: 0) * 5
        val p = (power ?: 0).coerceAtLeast(0) / 20
        return Breakdown(
            total = q + r + empty + ench + p,
            quality = q,
            rank = r,
            emptySockets = empty,
            enchant = ench,
            power = p,
        )
    }

    fun of(
        quality: ItemQuality,
        rank: ItemRank,
        sockets: GemSockets = GemSockets.NONE,
        enchant: Int? = null,
        power: Int? = null,
    ): Int = breakdown(quality, rank, sockets, enchant, power).total

    fun of(item: ParsedItem): Int = breakdown(item).total

    fun breakdown(item: ParsedItem): Breakdown = breakdown(
        quality = item.quality,
        rank = item.rank.takeIf { it != ItemRank.UNKNOWN } ?: item.tier,
        sockets = item.gemSockets,
        enchant = item.enchant,
        power = item.power,
    )

    fun of(item: EquippedItem): Int = breakdown(item).total

    fun breakdown(item: EquippedItem): Breakdown = breakdown(
        quality = item.quality,
        rank = item.rank.takeIf { it != ItemRank.UNKNOWN }
            ?: ItemRank.fromTableRaw(item.raw, item.name),
        sockets = item.sockets,
        enchant = item.enchant,
        power = item.power,
    )

    fun of(item: BackpackItem): Int = breakdown(item).total

    fun breakdown(item: BackpackItem): Breakdown = breakdown(
        quality = item.quality,
        rank = item.rank,
        sockets = item.sockets,
        enchant = item.enchant,
        power = item.power,
    )

    fun of(item: StashItem): Int = breakdown(item).total

    fun breakdown(item: StashItem): Breakdown = breakdown(
        quality = item.quality,
        rank = item.rank,
        sockets = item.sockets,
        enchant = item.enchant,
        power = item.power,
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
