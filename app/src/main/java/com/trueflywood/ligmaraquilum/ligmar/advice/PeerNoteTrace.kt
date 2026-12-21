package com.trueflywood.ligmaraquilum.ligmar.advice

import com.trueflywood.ligmaraquilum.ligmar.model.ItemQuality
import com.trueflywood.ligmaraquilum.ligmar.model.ItemRank
import com.trueflywood.ligmaraquilum.ligmar.model.ParsedStat
import com.trueflywood.ligmaraquilum.ligmar.parse.ItemNoteParser

/**
 * Что советник увидел в заметке Aquilum для одной вещи места (надето / рюкзак / тайник).
 * Нужен логу совета: пустые статы сами по себе не говорят, заметки не было,
 * статов в заметке не было или quality×tier не совпал.
 */
data class PeerNoteTrace(
    val place: String,
    val characterName: String? = null,
    val itemName: String,
    val quality: ItemQuality = ItemQuality.UNKNOWN,
    val rank: ItemRank = ItemRank.UNKNOWN,
    val noteFound: Boolean = false,
    val notePath: String? = null,
    val noteQuality: ItemQuality = ItemQuality.UNKNOWN,
    val noteTier: ItemRank = ItemRank.UNKNOWN,
    val noteHasStatsTable: Boolean = false,
    val qualityTierMatch: Boolean? = null,
    val appliedPower: Int? = null,
    val appliedStats: List<ParsedStat> = emptyList(),
    val emptyStatsReason: EmptyStatsReason? = null,
    val noteParsedPower: Int? = null,
    val noteParsedStatCount: Int = 0,
    val noteMarkdown: String = "",
    val noteFrontmatter: String? = null,
) {
    enum class EmptyStatsReason(val label: String) {
        NOTE_MISSING("заметка не найдена"),
        NOTE_UNREADABLE("заметку не удалось прочитать"),
        NO_STATS_TABLE("нет статов в заметке"),
        QUALITY_TIER_MISMATCH("quality×tier не совпал"),
    }

    companion object {
        fun lookup(
            place: String,
            characterName: String?,
            itemName: String,
            quality: ItemQuality,
            rank: ItemRank,
            noteFound: Boolean,
            notePath: String?,
            note: ItemNoteParser.ItemNote?,
            appliedPower: Int?,
            appliedStats: List<ParsedStat>,
            statsAlreadyOnItem: Boolean,
        ): PeerNoteTrace {
            val noteHasStats = note?.stats?.isNotEmpty() == true
            val match = qualityTierMatch(note, quality, rank)
            val reason = when {
                appliedStats.isNotEmpty() || statsAlreadyOnItem -> null
                !noteFound && notePath.isNullOrBlank() -> EmptyStatsReason.NOTE_MISSING
                note == null -> if (noteFound || !notePath.isNullOrBlank()) {
                    EmptyStatsReason.NOTE_UNREADABLE
                } else {
                    EmptyStatsReason.NOTE_MISSING
                }
                !noteHasStats -> EmptyStatsReason.NO_STATS_TABLE
                match == false -> EmptyStatsReason.QUALITY_TIER_MISMATCH
                else -> EmptyStatsReason.NO_STATS_TABLE
            }
            return PeerNoteTrace(
                place = place,
                characterName = characterName,
                itemName = itemName,
                quality = quality,
                rank = rank,
                noteFound = note != null,
                notePath = note?.notePath ?: notePath,
                noteQuality = note?.quality ?: ItemQuality.UNKNOWN,
                noteTier = note?.tier ?: ItemRank.UNKNOWN,
                noteHasStatsTable = noteHasStats,
                qualityTierMatch = match,
                appliedPower = appliedPower,
                appliedStats = appliedStats,
                emptyStatsReason = if (appliedStats.isEmpty()) reason else null,
                noteParsedPower = note?.power,
                noteParsedStatCount = note?.stats?.size ?: 0,
                noteMarkdown = note?.sourceMarkdown.orEmpty(),
                noteFrontmatter = note?.sourceFrontmatter,
            )
        }

        /**
         * Совпадение снимка заметки с вещью. null — сверять нечего
         * (заметки нет или в ней нет разобранных статов).
         */
        fun qualityTierMatch(
            note: ItemNoteParser.ItemNote?,
            quality: ItemQuality,
            rank: ItemRank,
        ): Boolean? {
            if (note == null || note.stats.isEmpty()) return null
            if (quality != ItemQuality.UNKNOWN &&
                note.quality != ItemQuality.UNKNOWN &&
                note.quality != quality
            ) {
                return false
            }
            if (rank != ItemRank.UNKNOWN &&
                note.tier != ItemRank.UNKNOWN &&
                note.tier != rank
            ) {
                return false
            }
            return true
        }

        fun find(
            traces: List<PeerNoteTrace>,
            place: String,
            characterName: String?,
            itemName: String,
            quality: ItemQuality,
            rank: ItemRank,
        ): PeerNoteTrace? = traces.firstOrNull { trace ->
            trace.place == place &&
                trace.characterName.equals(characterName, ignoreCase = true) &&
                trace.itemName.equals(itemName, ignoreCase = true) &&
                (quality == ItemQuality.UNKNOWN || trace.quality == ItemQuality.UNKNOWN ||
                    trace.quality == quality) &&
                (rank == ItemRank.UNKNOWN || trace.rank == ItemRank.UNKNOWN || trace.rank == rank)
        }
    }
}
