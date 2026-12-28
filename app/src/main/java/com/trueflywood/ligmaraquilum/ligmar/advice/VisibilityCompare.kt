package com.trueflywood.ligmaraquilum.ligmar.advice

import com.trueflywood.ligmaraquilum.ligmar.model.ItemQuality
import com.trueflywood.ligmaraquilum.ligmar.model.ItemRank
import com.trueflywood.ligmaraquilum.ligmar.model.ItemType
import com.trueflywood.ligmaraquilum.ligmar.model.ParsedStat
import com.trueflywood.ligmaraquilum.ligmar.model.Slot

/**
 * Заметность почти бесполезна: её вес в профилях 0, оценку сравнения она не меняет.
 * Здесь остаётся только распознавание стата и сравнимой пары для лога совета.
 */
internal object VisibilityCompare {
    const val STAT_KEY = "visibility"

    fun hasVisibility(stats: List<ParsedStat>): Boolean =
        stats.any { isVisibility(it) }

    fun statsKnown(stats: List<ParsedStat>): Boolean = stats.isNotEmpty()

    /** Одна сторона с Заметностью, другая без неё; обе стороны должны иметь строки статов. */
    fun visibilityDiffers(candidateStats: List<ParsedStat>, peerStats: List<ParsedStat>): Boolean {
        if (!statsKnown(candidateStats) || !statsKnown(peerStats)) return false
        return hasVisibility(candidateStats) != hasVisibility(peerStats)
    }

    fun isComparable(
        candidateSlot: Slot,
        candidateName: String?,
        candidateKind: String?,
        candidateRank: ItemRank,
        candidateQuality: ItemQuality,
        peerSlot: Slot,
        peerName: String,
        peerItemType: String?,
        peerRank: ItemRank,
        peerQuality: ItemQuality,
    ): Boolean {
        if (!sameSlot(candidateSlot, peerSlot)) return false
        if (candidateRank == ItemRank.UNKNOWN || peerRank == ItemRank.UNKNOWN) return false
        if (candidateRank != peerRank) return false
        if (candidateQuality == ItemQuality.UNKNOWN || peerQuality == ItemQuality.UNKNOWN) return false
        if (candidateQuality != peerQuality) return false
        val candidateType = ItemType.key(candidateName, candidateKind) ?: return false
        val resolvedPeerType = peerItemType?.takeIf { it.isNotBlank() }
            ?: ItemType.key(peerName)
            ?: return false
        return ItemType.same(candidateType, resolvedPeerType)
    }

    private fun isVisibility(stat: ParsedStat): Boolean {
        if (AdviceProfiles.resolveStatKey(stat) == STAT_KEY) return true
        val label = stat.label.lowercase()
        return label.contains("заметн") || label.contains("видимост")
    }

    private fun sameSlot(a: Slot, b: Slot): Boolean {
        if (a == b) return true
        val rings = setOf(Slot.RING, Slot.RING_2)
        return a in rings && b in rings
    }
}
