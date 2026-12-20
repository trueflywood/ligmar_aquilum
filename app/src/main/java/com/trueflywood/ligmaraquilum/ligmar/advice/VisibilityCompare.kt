package com.trueflywood.ligmaraquilum.ligmar.advice

import com.trueflywood.ligmaraquilum.ligmar.model.ItemQuality
import com.trueflywood.ligmaraquilum.ligmar.model.ItemRank
import com.trueflywood.ligmaraquilum.ligmar.model.ItemType
import com.trueflywood.ligmaraquilum.ligmar.model.ParsedStat
import com.trueflywood.ligmaraquilum.ligmar.model.Slot

/**
 * Заметность — один из худших статов: сравнимая вещь с Заметностью проигрывает
 * сравнимой без неё. Сравнение то же, что у подсказки весов: слот, тип, уровень I–VIII, редкость.
 * Обе стороны или ни одна — скоринг без изменений. Нет строк статов — наличие неизвестно.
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

    fun adjust(
        scores: StatBlend.Scores,
        candidateStats: List<ParsedStat>,
        peerStats: List<ParsedStat>,
        comparable: Boolean,
    ): StatBlend.Scores {
        if (!comparable || !visibilityDiffers(candidateStats, peerStats)) return scores
        return if (hasVisibility(candidateStats)) {
            // Кандидат с Заметностью проигрывает сравнимому пиру без неё.
            if (scores.candidate > scores.peer) scores.copy(candidate = scores.peer) else scores
        } else {
            // Кандидат без Заметности выигрывает у сравнимого пира с нею.
            if (scores.candidate <= scores.peer) scores.copy(candidate = scores.peer + 1) else scores
        }
    }

    fun whyNote(
        candidateStats: List<ParsedStat>,
        peerStats: List<ParsedStat>,
        comparable: Boolean,
    ): String {
        if (!comparable || !visibilityDiffers(candidateStats, peerStats)) return ""
        return if (hasVisibility(candidateStats)) {
            "Заметность: эта вещь проигрывает сравнимой без Заметности."
        } else {
            "Заметность: сравнимая вещь с Заметностью проигрывает этой."
        }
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
