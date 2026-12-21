package com.trueflywood.ligmaraquilum.ligmar.advice

import com.trueflywood.ligmaraquilum.ligmar.model.BackpackItem
import com.trueflywood.ligmaraquilum.ligmar.model.CharacterCard
import com.trueflywood.ligmaraquilum.ligmar.model.EquippedItem
import com.trueflywood.ligmaraquilum.ligmar.model.ItemQuality
import com.trueflywood.ligmaraquilum.ligmar.model.ItemRank
import com.trueflywood.ligmaraquilum.ligmar.model.ItemType
import com.trueflywood.ligmaraquilum.ligmar.model.ParsedItem
import com.trueflywood.ligmaraquilum.ligmar.model.ParsedStat
import com.trueflywood.ligmaraquilum.ligmar.model.Slot
import com.trueflywood.ligmaraquilum.ligmar.model.StashItem
import com.trueflywood.ligmaraquilum.ligmar.model.StatKind

/**
 * UI-подсказка для калибровки весов: не меняет вердикт.
 * Показываем, когда есть вещь того же типа и уровня (I–VIII) и качество не даёт явного разрыва,
 * и сравнение ещё может подкрутить веса: базы различаются, либо аффиксы различаются.
 * Одинаковые базы и одинаковые или отсутствующие аффиксы — подсказку не показываем.
 * Пустые статы одной стороны — не «аффиксов нет».
 * Если у одной из двух вещей есть Заметность, а у другой нет — победитель уже ясен, подсказку не показываем.
 */
internal object WeightComparisonHint {
    fun build(
        item: ParsedItem,
        slot: Slot,
        context: AdviceContext,
        preferredCharacter: String?,
    ): String? {
        val chosen = chosenPeer(item, slot, context, preferredCharacter) ?: return null
        // Заметность уже решает пару: веса характеристик не нужны.
        if (VisibilityCompare.visibilityDiffers(item.stats, chosen.stats)) return null
        if (sameKnownRoll(item.stats, chosen.stats)) return null
        return "Сравните эту вещь с «${chosen.name}» (${chosen.location}) " +
            "и пришлите скрин сравнения — так можно подкрутить веса характеристик."
    }

    /** Вещь, которую выбрала бы подсказка, даже если её потом скрыли. */
    fun chosenPeer(
        item: ParsedItem,
        slot: Slot,
        context: AdviceContext,
        preferredCharacter: String?,
    ): ChosenPeer? {
        if (slot == Slot.UNKNOWN || slot == Slot.OTHER || slot == Slot.POTION) return null
        val candidateType = ItemType.key(item.name, item.kind) ?: return null
        val candidateRank = item.rank.takeIf { it != ItemRank.UNKNOWN } ?: item.tier
        if (candidateRank == ItemRank.UNKNOWN) return null
        if (item.quality == ItemQuality.UNKNOWN) return null

        val peers = collectPeers(slot, context, candidateType, candidateRank)
        if (peers.isEmpty()) return null

        val sameQuality = peers.filter { it.quality == item.quality }
        if (sameQuality.isEmpty()) return null

        val candidateScore = ItemScore.of(item)
        val preferred = preferredCharacter?.trim().orEmpty()
        val order = compareBy<Peer> { placePriority(it, preferred) }
            .thenBy { kotlin.math.abs(it.score - candidateScore) }
            .thenBy { it.name }
        val ranked = sameQuality.sortedWith(order)
        val first = ranked.first()
        // Копия кандидата не учит весам: берём другую вещь того же слота, типа, уровня и редкости,
        // если её статы неизвестны или реально отличаются.
        val chosen = if (sameKnownRoll(item.stats, first.stats)) {
            ranked.firstOrNull { !sameKnownRoll(item.stats, it.stats) } ?: first
        } else {
            first
        }
        return ChosenPeer(
            name = chosen.name,
            location = chosen.location,
            stats = chosen.stats,
            quality = chosen.quality,
            rank = chosen.rank,
        )
    }

    /**
     * Обе стороны известны, базы совпали и аффиксы совпали (в том числе оба без аффиксов).
     * Пустой список статов — статы неизвестны, это не совпадение и не «аффиксов нет».
     */
    internal fun sameKnownRoll(candidateStats: List<ParsedStat>, peerStats: List<ParsedStat>): Boolean {
        if (candidateStats.isEmpty() || peerStats.isEmpty()) return false
        return statFingerprint(candidateStats, StatKind.BASE) == statFingerprint(peerStats, StatKind.BASE) &&
            statFingerprint(candidateStats, StatKind.AFFIX) == statFingerprint(peerStats, StatKind.AFFIX) &&
            statFingerprint(candidateStats, StatKind.ENCHANT) == statFingerprint(peerStats, StatKind.ENCHANT)
    }

    private fun statFingerprint(stats: List<ParsedStat>, kind: StatKind): List<String> =
        stats.filter { it.kind == kind }
            .map { stat ->
                val id = stat.key.ifBlank { stat.label }.lowercase()
                listOf(
                    id,
                    stat.value?.toString().orEmpty(),
                    stat.min?.toString().orEmpty(),
                    stat.max?.toString().orEmpty(),
                    stat.bonus?.toString().orEmpty(),
                    if (stat.fromEnchant) "1" else "0",
                ).joinToString("|")
            }
            .sorted()

    data class ChosenPeer(
        val name: String,
        val location: String,
        val stats: List<ParsedStat>,
        val quality: ItemQuality,
        val rank: ItemRank,
    )

    private data class Peer(
        val name: String,
        val location: String,
        val quality: ItemQuality,
        val rank: ItemRank,
        val score: Int,
        val characterName: String?,
        val place: Place,
        val stats: List<ParsedStat>,
    )

    private enum class Place { EQUIPPED, BACKPACK, STASH }

    private fun collectPeers(
        slot: Slot,
        context: AdviceContext,
        candidateType: String,
        candidateRank: ItemRank,
    ): List<Peer> {
        val out = ArrayList<Peer>()
        for (card in context.characters) {
            card.equipped
                .filter { sameSlot(it.slot, slot) }
                .mapNotNull { equippedPeer(it, card, candidateType, candidateRank) }
                .let { out += it }
            card.backpack
                .mapNotNull { backpackPeer(it, card, slot, candidateType, candidateRank) }
                .let { out += it }
        }
        context.stash.items
            .mapNotNull { stashPeer(it, slot, candidateType, candidateRank) }
            .let { out += it }
        return out
    }

    private fun equippedPeer(
        equipped: EquippedItem,
        card: CharacterCard,
        candidateType: String,
        candidateRank: ItemRank,
    ): Peer? {
        if (isNonGearReserveName(equipped.name)) return null
        val rank = equipped.rank.takeIf { it != ItemRank.UNKNOWN }
            ?: ItemRank.fromTableRaw(equipped.raw, equipped.name)
        if (rank != candidateRank) return null
        val type = ItemType.key(equipped.name) ?: return null
        if (!ItemType.same(candidateType, type)) return null
        return Peer(
            name = equipped.name,
            location = "надето у ${card.name}",
            quality = equipped.quality,
            rank = rank,
            score = ItemScore.of(equipped),
            characterName = card.name,
            place = Place.EQUIPPED,
            stats = equipped.stats,
        )
    }

    private fun backpackPeer(
        item: BackpackItem,
        card: CharacterCard,
        slot: Slot,
        candidateType: String,
        candidateRank: ItemRank,
    ): Peer? {
        if (!isSameSlotGearPeer(item.name, item.slotHint, slot)) return null
        val rank = item.rank.takeIf { it != ItemRank.UNKNOWN }
            ?: ItemRank.fromTableRaw(item.raw, item.name)
        if (rank != candidateRank) return null
        val type = item.itemType?.takeIf { it.isNotBlank() } ?: ItemType.key(item.name) ?: return null
        if (!ItemType.same(candidateType, type)) return null
        return Peer(
            name = item.name,
            location = "в рюкзаке ${card.name}",
            quality = item.quality,
            rank = rank,
            score = ItemScore.of(item),
            characterName = card.name,
            place = Place.BACKPACK,
            stats = item.stats,
        )
    }

    private fun stashPeer(
        item: StashItem,
        slot: Slot,
        candidateType: String,
        candidateRank: ItemRank,
    ): Peer? {
        if (!isSameSlotGearPeer(item.name, item.slotHint, slot)) return null
        val rank = item.rank.takeIf { it != ItemRank.UNKNOWN }
            ?: ItemRank.fromTableRaw(item.raw, item.name)
        if (rank != candidateRank) return null
        val type = item.itemType?.takeIf { it.isNotBlank() } ?: ItemType.key(item.name) ?: return null
        if (!ItemType.same(candidateType, type)) return null
        return Peer(
            name = item.name,
            location = "в тайнике",
            quality = item.quality,
            rank = rank,
            score = ItemScore.of(item),
            characterName = null,
            place = Place.STASH,
            stats = item.stats,
        )
    }

    private fun placePriority(peer: Peer, preferredCharacter: String): Int {
        val preferred = preferredCharacter.isNotEmpty() &&
            peer.characterName.equals(preferredCharacter, ignoreCase = true)
        return when {
            preferred && peer.place == Place.EQUIPPED -> 0
            preferred && peer.place == Place.BACKPACK -> 1
            peer.place == Place.STASH -> 2
            peer.place == Place.EQUIPPED -> 3
            peer.place == Place.BACKPACK -> 4
            else -> 5
        }
    }

    private fun isSameSlotGearPeer(name: String, slotHint: Slot?, slot: Slot): Boolean {
        if (isNonGearReserveName(name)) return false
        val peerSlot = slotHint ?: Slot.parse(name)
        return sameSlot(peerSlot, slot)
    }

    private fun isNonGearReserveName(name: String): Boolean {
        val lower = name.lowercase()
        return lower.contains("чертёж") ||
            lower.contains("чертеж") ||
            lower.contains("фрагмент")
    }

    private fun sameSlot(a: Slot, b: Slot): Boolean {
        if (a == b) return true
        val rings = setOf(Slot.RING, Slot.RING_2)
        return a in rings && b in rings
    }
}
