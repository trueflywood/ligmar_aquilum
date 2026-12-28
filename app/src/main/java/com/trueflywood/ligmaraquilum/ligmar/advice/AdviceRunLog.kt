package com.trueflywood.ligmaraquilum.ligmar.advice

import com.trueflywood.ligmaraquilum.ligmar.model.CharacterCard
import com.trueflywood.ligmaraquilum.ligmar.model.ItemQuality
import com.trueflywood.ligmaraquilum.ligmar.model.ItemRank
import com.trueflywood.ligmaraquilum.ligmar.model.ItemType
import com.trueflywood.ligmaraquilum.ligmar.model.ParsedItem
import com.trueflywood.ligmaraquilum.ligmar.model.ParsedRequirements
import com.trueflywood.ligmaraquilum.ligmar.model.ParsedStat
import com.trueflywood.ligmaraquilum.ligmar.model.Slot
import com.trueflywood.ligmaraquilum.ligmar.model.Stash
import java.time.Instant

/**
 * Текстовый снимок одного прогона совета: кандидат, 13 мест, вердикт и правило Заметности.
 * Без полного дампа аккаунта — только вещи слота кандидата.
 */
object AdviceRunLog {
    data class Run(
        val item: ParsedItem,
        val outcome: AdviceOutcome,
        val context: AdviceContext,
    )

    fun format(
        appVersion: String,
        runs: List<Run>,
        recordedAt: Instant = Instant.now(),
    ): String = buildString {
        appendLine("Ligmar Advisor — лог совета")
        appendLine("версия: $appVersion")
        appendLine("время: $recordedAt")
        appendLine("прогонов: ${runs.size}")
        if (runs.isEmpty()) {
            appendLine("нет распознанного предмета для совета")
            return@buildString
        }
        runs.forEachIndexed { index, run ->
            appendLine()
            appendLine("======== прогон ${index + 1} ========")
            appendRun(run)
        }
    }.trimEnd() + "\n"

    private fun StringBuilder.appendRun(run: Run) {
        val item = run.item
        val slot = resolveSlot(item)
        appendLine("--- кандидат ---")
        appendLine("имя: ${item.name ?: ""}")
        appendLine("слот: ${slot.displayName}${item.slotLabel?.let { " ($it)" } ?: ""}")
        appendLine("тип: ${ItemType.key(item.name, item.kind) ?: item.kind ?: ""}")
        appendLine("качество: ${qualityLabel(item.quality)}")
        appendLine("уровень: ${rankLabel(item.rank)}")
        appendLine("мощь: ${item.power ?: ""}")
        appendLine("заметка Aquilum найдена: ${yesNo(!item.aquilumNotePath.isNullOrBlank())}")
        appendLine("путь заметки: ${item.aquilumNotePath ?: ""}")
        appendLine("Заметность: ${visibilityLabel(item.stats)}")
        appendLine("статы:")
        appendStats(item.stats)
        appendLine("требования: ${formatRequirements(item.requirements)}")

        appendLine()
        appendStashParse(run.context.stash)

        appendLine()
        appendLine("--- места ---")
        val places = collectPlaces(item, slot, run.context)
        appendLine("мест: ${places.size}")
        places.forEachIndexed { index, place ->
            appendLine("[${index + 1}/${places.size}] ${place.title}")
            if (place.items.isEmpty()) {
                appendLine("  вещь: нет")
            } else {
                for (peer in place.items) {
                    appendPeer(peer)
                }
            }
        }

        val top = run.outcome.advice.firstOrNull()
        appendLine()
        appendLine("--- вердикт ---")
        appendLine("выбранный герой: ${run.context.selectedCharacter ?: ""}")
        appendLine("вердикт: ${top?.verdict?.displayName ?: ""}")
        appendLine("заголовок: ${top?.displayTitle() ?: ""}")
        appendLine("кому/куда: ${top?.whomOrWhere ?: ""}")
        appendLine("почему: ${top?.why ?: ""}")

        val preferred = top?.whomOrWhere
        val chosen = WeightComparisonHint.chosenPeer(item, slot, run.context, preferred)
        appendLine()
        appendLine("--- Заметность и подсказка ---")
        appendLine(visibilityRuleLine(item, slot, chosen))
        val hint = run.outcome.comparisonHint
        appendLine("подсказка сравнения показана: ${yesNo(!hint.isNullOrBlank())}")
        if (!hint.isNullOrBlank()) {
            val name = run.outcome.comparisonHintPeerName ?: chosen?.name ?: ""
            val location = run.outcome.comparisonHintPeerLocation ?: chosen?.location ?: ""
            appendLine("подсказка против: «$name» ($location)")
            appendLine("текст подсказки: $hint")
        } else if (chosen != null) {
            appendLine("кандидат подсказки (скрыта): «${chosen.name}» (${chosen.location})")
        }
    }

    private fun StringBuilder.appendStashParse(stash: Stash) {
        appendLine("--- разбор тайника ---")
        appendLine("путь заметки: ${stash.notePath}")
        appendLine("заметка найдена: ${yesNo(stash.noteFound)}")
        appendLine("таблица: ${stash.tableName}")
        appendLine("вещей: ${stash.items.size}")
        if (stash.items.isEmpty()) {
            appendLine("вещь: нет")
            return
        }
        for (item in stash.items) {
            appendLine("вещь:")
            appendLine("  имя: ${item.name}")
            appendLine("  качество: ${qualityLabel(item.quality)}")
            appendLine("  уровень: ${rankLabel(item.rank)}")
            val slot = item.slotHint ?: Slot.parse(item.name)
            appendLine("  слот: ${if (slot == Slot.UNKNOWN) "" else slot.displayName}")
            appendLine("  статы:")
            appendStats(item.stats, indent = "    ")
        }
    }

    private data class PlaceLog(
        val title: String,
        val items: List<PeerLog>,
    )

    private data class PeerLog(
        val place: String,
        val characterName: String?,
        val name: String,
        val quality: ItemQuality,
        val rank: ItemRank,
        val power: Int?,
        val stats: List<ParsedStat>,
        val trace: PeerNoteTrace?,
    )

    private fun collectPlaces(
        item: ParsedItem,
        slot: Slot,
        context: AdviceContext,
    ): List<PlaceLog> {
        val out = ArrayList<PlaceLog>()
        for (card in context.characters) {
            out += PlaceLog(
                title = "надето · ${card.name}",
                items = equippedPeers(card, slot, context),
            )
            out += PlaceLog(
                title = "рюкзак · ${card.name}",
                items = backpackPeers(card, slot, context),
            )
        }
        out += PlaceLog(
            title = "тайник",
            items = stashPeers(slot, context),
        )
        return out
    }

    private fun equippedPeers(
        card: CharacterCard,
        slot: Slot,
        context: AdviceContext,
    ): List<PeerLog> {
        if (slot == Slot.UNKNOWN || slot == Slot.OTHER || slot == Slot.POTION) return emptyList()
        return card.equipped
            .filter { sameSlot(it.slot, slot) }
            .map { eq ->
                PeerLog(
                    place = "equipped",
                    characterName = card.name,
                    name = eq.name,
                    quality = eq.quality,
                    rank = eq.rank,
                    power = eq.power,
                    stats = eq.stats,
                    trace = PeerNoteTrace.find(
                        context.peerNoteTraces,
                        "equipped",
                        card.name,
                        eq.name,
                        eq.quality,
                        eq.rank,
                    ),
                )
            }
    }

    private fun backpackPeers(
        card: CharacterCard,
        slot: Slot,
        context: AdviceContext,
    ): List<PeerLog> {
        if (slot == Slot.UNKNOWN || slot == Slot.OTHER || slot == Slot.POTION) return emptyList()
        return card.backpack
            .filter { bp ->
                val bpSlot = bp.slotHint ?: Slot.parse(bp.name)
                sameSlot(bpSlot, slot) && !isNonGearReserveName(bp.name)
            }
            .map { bp ->
                PeerLog(
                    place = "backpack",
                    characterName = card.name,
                    name = bp.name,
                    quality = bp.quality,
                    rank = bp.rank,
                    power = bp.power,
                    stats = bp.stats,
                    trace = PeerNoteTrace.find(
                        context.peerNoteTraces,
                        "backpack",
                        card.name,
                        bp.name,
                        bp.quality,
                        bp.rank,
                    ),
                )
            }
    }

    private fun stashPeers(slot: Slot, context: AdviceContext): List<PeerLog> {
        if (slot == Slot.UNKNOWN || slot == Slot.OTHER || slot == Slot.POTION) return emptyList()
        return context.stash.items
            .filter { st ->
                val stSlot = st.slotHint ?: Slot.parse(st.name)
                sameSlot(stSlot, slot) && !isNonGearReserveName(st.name)
            }
            .map { st ->
                PeerLog(
                    place = "stash",
                    characterName = null,
                    name = st.name,
                    quality = st.quality,
                    rank = st.rank,
                    power = st.power,
                    stats = st.stats,
                    trace = PeerNoteTrace.find(
                        context.peerNoteTraces,
                        "stash",
                        null,
                        st.name,
                        st.quality,
                        st.rank,
                    ),
                )
            }
    }

    private fun StringBuilder.appendPeer(peer: PeerLog) {
        appendLine("  имя: ${peer.name}")
        appendLine("  качество: ${qualityLabel(peer.quality)}")
        appendLine("  уровень: ${rankLabel(peer.rank)}")
        val trace = peer.trace
        if (trace != null) {
            appendLine("  заметка Aquilum найдена: ${yesNo(trace.noteFound)}")
            appendLine("  путь заметки: ${trace.notePath ?: ""}")
            appendLine("  quality×tier совпал: ${matchLabel(trace.qualityTierMatch)}")
            appendLine("  мощь применена: ${trace.appliedPower ?: peer.power ?: ""}")
            appendLine("  статы применены:")
            appendStats(trace.appliedStats.ifEmpty { peer.stats }, indent = "    ")
            if (peer.stats.isEmpty() && trace.appliedStats.isEmpty()) {
                appendLine("  почему статы пустые: ${trace.emptyStatsReason?.label ?: "неизвестно"}")
            }
            appendNoteExcerpt(trace)
        } else {
            appendLine("  заметка Aquilum найдена: след не записан")
            appendLine("  путь заметки: ")
            appendLine("  quality×tier совпал: н/д")
            appendLine("  мощь применена: ${peer.power ?: ""}")
            appendLine("  статы применены:")
            appendStats(peer.stats, indent = "    ")
            if (peer.stats.isEmpty()) {
                appendLine("  почему статы пустые: след заметки не записан")
            }
        }
        appendLine("  Заметность: ${visibilityLabel(peer.stats)}")
    }

    private fun visibilityRuleLine(
        item: ParsedItem,
        slot: Slot,
        chosen: WeightComparisonHint.ChosenPeer?,
    ): String {
        if (chosen == null) {
            return "правило Заметности: сравнимой вещи того же типа, уровня и редкости нет"
        }
        val comparable = VisibilityCompare.isComparable(
            candidateSlot = slot,
            candidateName = item.name,
            candidateKind = item.kind,
            candidateRank = item.rank.takeIf { it != ItemRank.UNKNOWN } ?: item.tier,
            candidateQuality = item.quality,
            peerSlot = slot,
            peerName = chosen.name,
            peerItemType = ItemType.key(chosen.name),
            peerRank = chosen.rank,
            peerQuality = chosen.quality,
        )
        val candidateKnown = VisibilityCompare.statsKnown(item.stats)
        val peerKnown = VisibilityCompare.statsKnown(chosen.stats)
        val candidateVis = VisibilityCompare.hasVisibility(item.stats)
        val peerVis = VisibilityCompare.hasVisibility(chosen.stats)
        return buildString {
            append("правило Заметности: ")
            append("сравнимая вещь «${chosen.name}» (${chosen.location}); ")
            append("кандидат статы ${if (candidateKnown) "известны" else "неизвестны"}")
            append(", Заметность ${if (!candidateKnown) "неизвестна" else if (candidateVis) "есть" else "нет"}; ")
            append("вещь статы ${if (peerKnown) "известны" else "неизвестны"}")
            append(", Заметность ${if (!peerKnown) "неизвестна" else if (peerVis) "есть" else "нет"}; ")
            when {
                !comparable -> append("пара не сравнима — правило не применялось")
                !candidateKnown || !peerKnown ->
                    append("наличие Заметности неизвестно — правило не применялось")
                VisibilityCompare.visibilityDiffers(item.stats, chosen.stats) && candidateVis ->
                    append("кандидат с Заметностью проигрывает вещи без неё")
                VisibilityCompare.visibilityDiffers(item.stats, chosen.stats) ->
                    append("кандидат без Заметности выигрывает у вещи с нею")
                else -> append("обе с Заметностью или обе без неё — скоринг как раньше")
            }
        }
    }

    private fun StringBuilder.appendNoteExcerpt(trace: PeerNoteTrace) {
        if (!trace.noteFound && trace.noteMarkdown.isBlank() && trace.noteFrontmatter.isNullOrBlank()) {
            return
        }
        appendLine("  разбор заметки: мощь ${trace.noteParsedPower ?: ""}, статов ${trace.noteParsedStatCount}")
        val body = trace.noteMarkdown
        appendLine("  тело заметки: ${body.length} симв.")
        appendExcerptLines(body)
        val frontmatter = trace.noteFrontmatter
        if (!frontmatter.isNullOrBlank()) {
            appendLine("  frontmatter заметки:")
            appendExcerptLines(frontmatter)
        }
    }

    private fun StringBuilder.appendExcerptLines(text: String, maxChars: Int = 800) {
        if (text.isBlank()) {
            appendLine("    | (пусто)")
            return
        }
        val clipped = if (text.length > maxChars) text.take(maxChars) else text
        for (line in clipped.lines()) {
            appendLine("    | $line")
        }
        if (text.length > maxChars) {
            appendLine("    | …")
        }
    }

    private fun StringBuilder.appendStats(stats: List<ParsedStat>, indent: String = "  ") {
        if (stats.isEmpty()) {
            appendLine("$indent(пусто)")
            return
        }
        for (stat in stats) {
            val value = stat.value?.let { formatNumber(it) }
                ?: listOfNotNull(stat.min, stat.max).joinToString("–") { formatNumber(it) }
            appendLine("$indent- ${stat.label} $value [${stat.kind}]")
        }
    }

    private fun visibilityLabel(stats: List<ParsedStat>): String {
        if (stats.isEmpty()) return "неизвестно (статы пустые)"
        val vis = stats.filter { VisibilityCompare.hasVisibility(listOf(it)) }
        if (vis.isEmpty()) return "нет"
        val value = vis.first().value?.let { formatNumber(it) }.orEmpty()
        return if (value.isEmpty()) "есть" else "есть ($value)"
    }

    private fun formatRequirements(req: ParsedRequirements): String {
        val parts = ArrayList<String>()
        req.world?.takeIf { it != ItemRank.UNKNOWN }?.let { parts += "мир ${it.label}" }
        req.level?.let { parts += "уровень $it" }
        req.strength?.let { parts += "Сила $it" }
        req.agility?.let { parts += "Ловкость $it" }
        req.intellect?.let { parts += "Интеллект $it" }
        if (req.classes.isNotEmpty()) parts += "класс ${req.classes.joinToString("/")}"
        return parts.joinToString(", ").ifBlank { "(нет)" }
    }

    private fun resolveSlot(item: ParsedItem): Slot {
        if (item.slot != Slot.UNKNOWN) return item.slot
        item.slotLabel?.let { label ->
            val parsed = Slot.parse(label)
            if (parsed != Slot.UNKNOWN && parsed != Slot.OTHER) return parsed
        }
        item.kind?.let { kind ->
            val parsed = Slot.parse(kind)
            if (parsed != Slot.UNKNOWN && parsed != Slot.OTHER) return parsed
        }
        item.name?.let { name ->
            val parsed = Slot.parse(name)
            if (parsed != Slot.UNKNOWN && parsed != Slot.OTHER) return parsed
        }
        return Slot.UNKNOWN
    }

    private fun qualityLabel(quality: ItemQuality): String =
        if (quality == ItemQuality.UNKNOWN) "" else quality.displayName

    private fun rankLabel(rank: ItemRank): String =
        if (rank == ItemRank.UNKNOWN) "" else rank.label

    private fun matchLabel(match: Boolean?): String = when (match) {
        true -> "да"
        false -> "нет"
        null -> "н/д"
    }

    private fun yesNo(value: Boolean): String = if (value) "да" else "нет"

    private fun formatNumber(value: Double): String {
        val asInt = value.toInt().toDouble()
        return if (value == asInt) value.toInt().toString() else value.toString()
    }

    private fun sameSlot(a: Slot, b: Slot): Boolean {
        if (a == b) return true
        val rings = setOf(Slot.RING, Slot.RING_2)
        return a in rings && b in rings
    }

    private fun isNonGearReserveName(name: String): Boolean {
        val lower = name.lowercase()
        return lower.contains("чертёж") ||
            lower.contains("чертеж") ||
            lower.contains("фрагмент")
    }
}
