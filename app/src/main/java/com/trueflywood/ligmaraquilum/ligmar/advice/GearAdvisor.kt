package com.trueflywood.ligmaraquilum.ligmar.advice

import com.trueflywood.ligmaraquilum.ligmar.model.CharacterCard
import com.trueflywood.ligmaraquilum.ligmar.model.GearSetFit
import com.trueflywood.ligmaraquilum.ligmar.model.LigmarClassMatcher
import com.trueflywood.ligmaraquilum.ligmar.model.EquippedItem
import com.trueflywood.ligmaraquilum.ligmar.model.ItemQuality
import com.trueflywood.ligmaraquilum.ligmar.model.ItemRank
import com.trueflywood.ligmaraquilum.ligmar.model.ItemType
import com.trueflywood.ligmaraquilum.ligmar.model.ParsedItem
import com.trueflywood.ligmaraquilum.ligmar.model.ParsedRequirements
import com.trueflywood.ligmaraquilum.ligmar.model.ParsedStat
import com.trueflywood.ligmaraquilum.ligmar.model.Slot
import com.trueflywood.ligmaraquilum.ligmar.model.StatKind
import com.trueflywood.ligmaraquilum.ligmar.parse.ReserveItemFields

/**
 * Детерминированный советник экипировки (порт идей recommend-gear).
 * Только читает [AdviceContext]; не пишет в Aquilum.
 */
class GearAdvisor {
    fun evaluate(trigger: AdviceTrigger, context: AdviceContext): List<Advice> =
        evaluateOutcome(trigger, context).advice

    fun evaluateOutcome(trigger: AdviceTrigger, context: AdviceContext): AdviceOutcome =
        when (trigger) {
            is AdviceTrigger.NewItem -> evaluateNewItemOutcome(trigger.item, context)
            is AdviceTrigger.ForCharacter ->
                AdviceOutcome(evaluateForCharacter(trigger.characterName, context))
        }

    private fun evaluateNewItem(rawItem: ParsedItem, context: AdviceContext): List<Advice> =
        evaluateNewItemOutcome(rawItem, context).advice

    private fun evaluateNewItemOutcome(rawItem: ParsedItem, context: AdviceContext): AdviceOutcome {
        // Тир = уровень вещи I–VIII; добираем из OCR/raw до сравнения и скоринга.
        val item = withResolvedRank(withResolvedRequirements(rawItem))
        val name = item.name?.trim().orEmpty().ifBlank { "предмет" }
        if (FlaskAdvisor.isFlask(item)) {
            // Маршрутизация флаконов — в AdviceService; здесь не дублируем.
            return AdviceOutcome(emptyList())
        }

        val slot = resolveSlot(item)
        val contextResolved = withResolvedEquippedRanks(context)
        val candidates = contextResolved.characters.mapNotNull { card ->
            scoreForCharacter(item, card, slot, contextResolved)
        }.sortedByDescending { it.totalScore }

        val meaningful = candidates.filter {
            it.meetsRequirements &&
                ItemScore.isMeaningfulUpgrade(it.itemScore, it.equippedScore) &&
                !accountReserveDominates(item, slot, it.character, contextResolved)
        }
        val mildEligible = candidates.firstOrNull { fit ->
            fit.meetsRequirements &&
                ItemScore.isMildUpgrade(fit.itemScore, fit.equippedScore) &&
                !accountReserveDominates(item, slot, fit.character, contextResolved)
        }
        // Мягкое окно роста: свой сет/тип, класс и сила ок, не хватает только уровня
        // (или мира от уровня); keep-better среди того же req-уровня, слота и типа.
        val growthFit = candidates
            .filter { isSoftGrowthCandidate(it) }
            .filter { !growthReserveDominates(item, slot, it.character, contextResolved) }
            .maxByOrNull { it.itemScore - it.equippedScore + it.roleBonus }

        val advice = mutableListOf<Advice>()

        when {
            // Только основной вердикт: без вторичного SWAP / multi-fit ряда.
            // Несколько прошедших требования: кому мощь слота вырастет больше.
            meaningful.isNotEmpty() -> {
                val top = pickMeaningfulRecipient(item, meaningful)
                val equipped = top.equipped
                if (equipped == null) {
                    advice += destinationAdvice(
                        selected = contextResolved.selectedCharacter,
                        recipient = top.character,
                        fallbackVerdict = Verdict.EQUIP,
                        fallbackTitle = "${Verdict.EQUIP.displayName} на ${top.character.name}",
                        why = buildString {
                            append("Слот «${slot.displayName}» пуст; ")
                            append(describeItem(item))
                            append(". ")
                            append(roleFitNote(top))
                        },
                        itemName = name,
                        priority = 100 + top.totalScore,
                    )
                } else {
                    advice += destinationAdvice(
                        selected = contextResolved.selectedCharacter,
                        recipient = top.character,
                        fallbackVerdict = Verdict.GIVE,
                        fallbackTitle = "${Verdict.GIVE.displayName} ${top.character.name}",
                        why = buildUpgradeWhy(item, top),
                        itemName = name,
                        priority = 100 + top.totalScore,
                    )
                }
            }
            mildEligible != null -> {
                val mild = mildEligible
                advice += destinationAdvice(
                    selected = contextResolved.selectedCharacter,
                    recipient = mild.character,
                    fallbackVerdict = Verdict.KEEP,
                    fallbackTitle = Verdict.KEEP.displayName,
                    why = buildString {
                        append("Небольшое улучшение для ${mild.character.name} ")
                        append("(${compareItemVsEquipped(item, mild.equipped)}); ")
                        append("можно оставить «на вырост».")
                        val statWhy = characteristicWhy(item, mild.equipped, mild.adviceProfile)
                        if (statWhy.isNotEmpty()) {
                            append(" ")
                            append(statWhy)
                        }
                    },
                    itemName = name,
                    priority = 60,
                )
                // «Рюкзак забит» — только по факту из карточки; иначе KEEP достаточно.
                maybeStashForFullBackpack(itemName = name, card = mild.character)?.let { advice += it }
            }
            growthFit != null -> {
                advice += buildGrowthAdvice(item, name, growthFit, contextResolved.selectedCharacter)
            }
            else -> {
                // Никому не нужно / хуже надетого / пир запаса уже ≥ кандидата.
                val disassemble = shouldDisassemble(item, contextResolved)
                if (disassemble != null) {
                    val best = candidates.firstOrNull()
                    val extra = best?.let { characteristicWhy(item, it.equipped, it.adviceProfile) }.orEmpty()
                    val why = if (extra.isEmpty()) disassemble.why else "${disassemble.why} $extra"
                    advice += disassemble.copy(itemName = name, priority = 90, why = why)
                } else {
                    advice += Advice(
                        verdict = Verdict.SELL,
                        title = Verdict.SELL.displayName,
                        why = buildSellWhy(item, candidates),
                        whomOrWhere = null,
                        itemName = name,
                        priority = 50,
                    )
                }
                // Если IV и разбор не сработал, но есть открытый чертёж — всё равно намекнуть разобрать.
                if (disassemble == null && isTierIv(item) && hasOpenBlueprint(item, contextResolved)) {
                    val open = findOpenBlueprint(item, contextResolved)
                    advice.add(
                        0,
                        Advice(
                            verdict = Verdict.DISASSEMBLE,
                            title = Verdict.DISASSEMBLE.displayName,
                            why = formatDismantleAdviceWhy(item, open, missing = false),
                            whomOrWhere = "Библиотека",
                            itemName = name,
                            priority = 95,
                        ),
                    )
                }
            }
        }

        val places = buildPlaceDecisions(item, contextResolved, slot, candidates)
        val sorted = advice.sortedByDescending { it.priority }
        val dismantleWhy = if (sorted.firstOrNull()?.verdict == Verdict.DISASSEMBLE) {
            buildDismantleWhy(item, contextResolved, sorted.first().why)
        } else {
            null
        }
        val hintPeer = if (sorted.isNotEmpty()) {
            WeightComparisonHint.chosenPeer(
                item = item,
                slot = slot,
                context = contextResolved,
                preferredCharacter = sorted.first().whomOrWhere,
            )
        } else {
            null
        }
        val comparisonHint = if (sorted.isNotEmpty()) {
            WeightComparisonHint.build(
                item = item,
                slot = slot,
                context = contextResolved,
                preferredCharacter = sorted.first().whomOrWhere,
            )
        } else {
            null
        }
        return AdviceOutcome(
            advice = sorted,
            placeDecisions = places,
            dismantleWhy = dismantleWhy,
            comparisonHint = comparisonHint,
            comparisonHintPeerName = if (comparisonHint != null) hintPeer?.name else null,
            comparisonHintPeerLocation = if (comparisonHint != null) hintPeer?.location else null,
        )
    }

    private fun evaluateForCharacter(characterName: String, context: AdviceContext): List<Advice> {
        val contextResolved = withResolvedEquippedRanks(context)
        val card = contextResolved.characters.firstOrNull {
            it.name.equals(characterName, ignoreCase = true)
        } ?: return listOf(
            Advice(
                verdict = Verdict.KEEP,
                title = "Персонаж не найден",
                why = "В контексте нет карточки «$characterName».",
                whomOrWhere = characterName,
                priority = 0,
            ),
        )

        val pool = buildComparisonPool(contextResolved, excludeCharacter = card.name)
        val out = mutableListOf<Advice>()
        for (slot in Slot.entries) {
            if (slot == Slot.UNKNOWN || slot == Slot.OTHER || slot == Slot.POTION) continue
            val equipped = card.equipped.firstOrNull { sameSlot(it.slot, slot) }
            val profile = AdviceProfiles.resolve(card, contextResolved.profileByClass)
            val equippedLadder = equipped?.let { ItemScore.of(it) } ?: 0
            val equippedStats = equipped?.stats.orEmpty()
            val better = pool
                .filter { sameSlot(it.slot, slot) }
                .filter { GearSetFit.fits(card, slot, it.name, null) }
                .map { poolItem ->
                    val compared = if (equipped == null) {
                        StatBlend.Scores(
                            candidate = poolItem.ladder,
                            peer = 0,
                            blended = false,
                        )
                    } else {
                        compareWithVisibility(
                            candidateName = poolItem.name,
                            candidateKind = null,
                            candidateSlot = poolItem.slot,
                            candidateRank = poolItem.rank,
                            candidateQuality = poolItem.quality,
                            candidateLadder = poolItem.ladder,
                            candidateStats = poolItem.stats,
                            peerName = equipped.name,
                            peerKindType = ItemType.key(equipped.name),
                            peerSlot = equipped.slot,
                            peerRank = equipped.rank,
                            peerQuality = equipped.quality,
                            peerLadder = equippedLadder,
                            peerStats = equippedStats,
                            profile = profile,
                        )
                    }
                    poolItem to compared
                }
                .filter { (_, compared) ->
                    ItemScore.isMeaningfulUpgrade(compared.candidate, compared.peer)
                }
                .maxByOrNull { it.second.delta }
                ?.first
                ?: continue
            val verdict = if (better.source == PoolSource.STASH) Verdict.STASH else Verdict.SWAP
            out += Advice(
                verdict = if (equipped == null) Verdict.EQUIP else verdict,
                title = if (equipped == null) {
                    "${Verdict.EQUIP.displayName}: ${better.name}"
                } else {
                    "Улучшить ${slot.displayName}: ${better.name}"
                },
                why = buildString {
                    append(describeNamed(better.name, better.quality, better.rank, better.emptySockets))
                    if (equipped != null) {
                        append(" лучше текущего «${equipped.name}»")
                        val eqQr = formatQualityRank(equipped.quality, equipped.rank)
                        if (eqQr.isNotEmpty()) append(" ($eqQr)")
                    } else {
                        append(" — слот пуст")
                    }
                    append(". Источник: ${better.sourceLabel}.")
                    if (equipped != null) {
                        val statWhy = StatBlend.formatCompare(
                            candidateStats = better.stats,
                            peerStats = equipped.stats,
                            profile = profile,
                            peerLabel = equipped.name,
                        )
                        if (statWhy.isNotEmpty()) {
                            append(" ")
                            append(statWhy)
                        }
                        val visWhy = visibilityWhy(
                            candidateName = better.name,
                            candidateKind = null,
                            candidateSlot = better.slot,
                            candidateRank = better.rank,
                            candidateQuality = better.quality,
                            candidateStats = better.stats,
                            peerName = equipped.name,
                            peerItemType = ItemType.key(equipped.name),
                            peerSlot = equipped.slot,
                            peerRank = equipped.rank,
                            peerQuality = equipped.quality,
                            peerStats = equipped.stats,
                        )
                        if (visWhy.isNotEmpty()) {
                            append(" ")
                            append(visWhy)
                        }
                    }
                },
                whomOrWhere = better.sourceLabel,
                itemName = better.name,
                priority = better.ladder,
            )
        }
        if (out.isEmpty()) {
            out += Advice(
                verdict = Verdict.KEEP,
                title = "Улучшений не найдено",
                why = "В рюкзаках других персонажей и тайнике нет заметно лучших вещей для ${card.name}.",
                whomOrWhere = card.name,
                priority = 0,
            )
        }
        return out.sortedByDescending { it.priority }
    }

    private fun scoreForCharacter(
        item: ParsedItem,
        card: CharacterCard,
        slot: Slot,
        context: AdviceContext,
    ): CharacterFit? {
        val failed = listFailedRequirements(item, slot, card)
        val equipped = when (slot) {
            Slot.UNKNOWN, Slot.OTHER, Slot.POTION -> null
            else -> card.equipped.firstOrNull { sameSlot(it.slot, slot) }
        }
        val profile = AdviceProfiles.resolve(card, context.profileByClass)
        val compared = compareCandidateToEquipped(item, slot, equipped, profile)
        val itemScore = compared.candidate
        val equippedScore = compared.peer
        val roleBonus = roleFitBonus(item, card, slot) +
            AdviceProfiles.fitBonus(item, slot, profile)
        val reqOk = failed.isEmpty()
        val reqPenalty = if (reqOk) 0 else -500
        val shortfall = levelShortfall(item.requirements, card)
        return CharacterFit(
            character = card,
            slot = slot,
            equipped = equipped,
            itemScore = itemScore,
            equippedScore = equippedScore,
            roleBonus = roleBonus,
            meetsRequirements = reqOk,
            failedRequirements = failed,
            levelShortfall = shortfall,
            totalScore = itemScore - equippedScore + roleBonus + reqPenalty,
            adviceProfile = profile,
        )
    }

    /** Сколько уровней не хватает до req; null если уровень неизвестен или уже ок. */
    private fun levelShortfall(req: ParsedRequirements, card: CharacterCard): Int? {
        val need = req.level ?: return null
        val have = card.level ?: return null
        return (need - have).takeIf { it > 0 }
    }

    /**
     * Какие требования не проходит персонаж (класс / сет / тип / уровень / мир / статы).
     * Пустой список = проходит все известные гейты.
     */
    private fun listFailedRequirements(
        item: ParsedItem,
        slot: Slot,
        card: CharacterCard,
    ): List<String> {
        val req = item.requirements
        val failed = ArrayList<String>()
        if (!LigmarClassMatcher.characterMatches(req.classes, card) && req.classes.isNotEmpty()) {
            val who = LigmarClassMatcher.characterClass(card) ?: card.role ?: card.name
            failed += "класс (нужен ${req.classes.joinToString("/")}, у персонажа $who)"
        }
        GearSetFit.mismatchReason(card, slot, item.name, item.kind)?.let { failed += it }
        val level = card.level
        if (req.level != null && level != null && level < req.level) {
            failed += "уровень (нужен ${req.level}, у персонажа $level)"
        }
        if (req.world != null && req.world != ItemRank.UNKNOWN && level != null) {
            // Мир I–VIII грубо ≈ уровень/10; без точной таблицы — только мягкая проверка.
            val approxWorld = ((level - 1) / 10 + 1).coerceIn(1, 8)
            if (approxWorld < req.world.level) {
                failed += "мир (нужен ${req.world.label}, ≈$approxWorld у персонажа)"
            }
        }
        fun checkStat(label: String, need: Int?) {
            if (need == null) return
            val have = card.stats.totalOrBase(label)
            if (have == null) {
                // Требование силы/ловкости/интеллекта есть, а стат персонажа неизвестен:
                // рост и выдача не открываются — нельзя считать требование выполненным.
                failed += "$label (нужно $need, у персонажа нет данных)"
                return
            }
            if (have < need) {
                failed += "$label (нужно $need, у персонажа $have)"
            }
        }
        checkStat("Сила", req.strength)
        checkStat("Ловкость", req.agility)
        checkStat("Интеллект", req.intellect)
        return failed
    }

    private fun withResolvedRequirements(item: ParsedItem): ParsedItem {
        val req = LigmarClassMatcher.resolveRequirements(item.requirements, item.rawOcrText)
        return if (req == item.requirements) item else item.copy(requirements = req)
    }

    private fun roleFitBonus(item: ParsedItem, card: CharacterCard, slot: Slot): Int {
        val build = (card.recommendedBuild.orEmpty() + " " + card.descriptionExcerpt.orEmpty())
            .lowercase()
        val blob = listOfNotNull(item.name, item.slotLabel, item.kind).joinToString(" ").lowercase()
        var bonus = 0
        if (build.contains("двуруч") && (blob.contains("двуруч") || blob.contains("меч"))) bonus += 25
        if (build.contains("тяжёл") || build.contains("тяжел")) {
            if (slot == Slot.ARMOR || slot == Slot.HELMET || slot == Slot.PANTS || slot == Slot.BOOTS) {
                bonus += 15
            }
        }
        if (build.contains("урон") && (slot == Slot.WEAPON || slot == Slot.RING || slot == Slot.AMULET)) {
            bonus += 10
        }
        if (build.contains("маг") && (blob.contains("маг") || blob.contains("интеллект"))) bonus += 20
        return bonus
    }

    private fun shouldDisassemble(item: ParsedItem, context: AdviceContext): Advice? {
        if (!isTierIv(item)) return null
        val open = findOpenBlueprint(item, context)
        val none = context.blueprints.none { blueprintMatches(item, it) }
        return when {
            open != null || none -> Advice(
                verdict = Verdict.DISASSEMBLE,
                title = Verdict.DISASSEMBLE.displayName,
                why = formatDismantleAdviceWhy(item, open, missing = none && open == null),
                whomOrWhere = "Библиотека",
                priority = 95,
            )
            else -> null
        }
    }

    private fun formatDismantleAdviceWhy(
        item: ParsedItem,
        open: BlueprintRef?,
        missing: Boolean,
    ): String = buildString {
        append("Ранг IV. ")
        when {
            missing ->
                append("В Библиотеке нет чертежа под «${item.name ?: "предмет"}».")
            open != null ->
                append("Чертёж «${open.name}» в Библиотеке ещё не закрыт — разберите на фрагменты.")
        }
        val missingAffixes = affixesMissingFromBlueprint(item, open)
        if (missingAffixes.isNotEmpty()) {
            append(" Аффиксы не в чертеже: ")
            append(missingAffixes.joinToString(", "))
            append(".")
        }
    }

    /** AFFIX-статы предмета, которых ещё нет среди [BlueprintRef.recordedAffixes]. */
    private fun affixesMissingFromBlueprint(
        item: ParsedItem,
        blueprint: BlueprintRef?,
    ): List<String> {
        val itemAffixes = item.stats.filter { it.kind == StatKind.AFFIX }
        if (itemAffixes.isEmpty()) return emptyList()
        if (blueprint == null) {
            // Чертежа нет — все аффиксы предмета «не в чертеже».
            return itemAffixes.map { formatAffixLabel(it) }.distinct()
        }
        val recorded = blueprint.recordedAffixes.map { it.lowercase() }.toSet()
        if (recorded.isEmpty()) {
            return itemAffixes.map { formatAffixLabel(it) }.distinct()
        }
        return itemAffixes
            .filter { affix ->
                val label = affix.label.trim()
                val key = affix.key.trim()
                recorded.none { rec ->
                    rec.equals(label, ignoreCase = true) ||
                        rec.equals(key, ignoreCase = true) ||
                        label.lowercase().contains(rec) ||
                        rec.contains(label.lowercase())
                }
            }
            .map { formatAffixLabel(it) }
            .distinct()
    }

    private fun formatAffixLabel(stat: ParsedStat): String {
        val value = stat.value?.let { v ->
            val asInt = v.toInt().toDouble()
            if (v == asInt) {
                if (v >= 0) "+${v.toInt()}" else "${v.toInt()}"
            } else {
                if (v >= 0) "+$v" else "$v"
            }
        }.orEmpty()
        val unit = stat.unit.orEmpty()
        return buildString {
            if (value.isNotEmpty()) {
                append(value)
                append(unit)
                append(' ')
            }
            append(stat.label)
        }.trim()
    }

    private fun buildDismantleWhy(
        item: ParsedItem,
        context: AdviceContext,
        adviceWhy: String,
    ): PlaceDecision {
        val open = findOpenBlueprint(item, context)
        val matched = context.blueprints.firstOrNull { blueprintMatches(item, it) }
        val missing = matched == null
        val missingAffixes = affixesMissingFromBlueprint(item, open ?: matched?.takeIf { !it.closed })
        val summary = when {
            missing -> "нет чертежа в Библиотеке"
            open != null && missingAffixes.isNotEmpty() ->
                "открытый чертёж; аффиксы не в чертеже (${missingAffixes.size})"
            open != null -> "открытый чертёж «${open.name}»"
            else -> "разбор по политике IV"
        }
        val detail = buildString {
            append(adviceWhy)
            append("\n\n")
            when {
                missing ->
                    append("Сопоставление с Библиотекой: чертеж под «${item.name ?: "предмет"}» не найден.")
                open != null -> {
                    append("Чертёж: «${open.name}»")
                    if (open.notePath.isNotBlank()) append(" (${open.notePath})")
                    append(", статус: открыт.")
                    if (open.recordedAffixes.isNotEmpty()) {
                        append("\nУже в чертеже: ")
                        append(open.recordedAffixes.joinToString(", "))
                        append(".")
                    } else {
                        append("\nВ заметке чертежа аффиксы ещё не отмечены.")
                    }
                }
                else -> {
                    // missing=false ⇒ matched != null; open=null ⇒ закрыт.
                    append("Чертёж «${matched!!.name}» закрыт — разбор обычно не нужен; ")
                    append("вердикт опирается на другую причину.")
                }
            }
            val affixes = item.stats.filter { it.kind == StatKind.AFFIX }
            if (affixes.isNotEmpty()) {
                append("\nАффиксы предмета (ParsedStat.kind=AFFIX): ")
                append(affixes.joinToString(", ") { formatAffixLabel(it) })
                append(".")
            }
            if (missingAffixes.isNotEmpty()) {
                append("\nНе зачтены в чертеже: ")
                append(missingAffixes.joinToString(", "))
                append(".")
            }
        }
        return PlaceDecision(
            title = "Разобрать",
            kind = PlaceKind.DISMANTLE,
            summary = summary,
            detail = detail,
        )
    }

    private fun isTierIv(item: ParsedItem): Boolean =
        resolveParsedRank(item) == ItemRank.IV

    private fun hasOpenBlueprint(item: ParsedItem, context: AdviceContext): Boolean =
        findOpenBlueprint(item, context) != null

    private fun findOpenBlueprint(item: ParsedItem, context: AdviceContext): BlueprintRef? =
        context.blueprints.firstOrNull { !it.closed && blueprintMatches(item, it) }

    private fun blueprintMatches(item: ParsedItem, bp: BlueprintRef): Boolean {
        val itemName = item.name?.lowercase().orEmpty()
        val bpName = bp.name.lowercase()
        val hint = bp.relatedItemHint?.lowercase().orEmpty()
        if (itemName.isEmpty()) return false
        return bpName.contains(itemName) ||
            itemName.contains(bpName.removePrefix("чертёж:").removePrefix("чертеж:").trim()) ||
            (hint.isNotEmpty() && (hint.contains(itemName) || itemName.contains(hint)))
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

    private fun sameSlot(a: Slot, b: Slot): Boolean {
        if (a == b) return true
        // Кольцо / Кольцо 2 считаем одним типом слота для сравнения кандидата.
        val rings = setOf(Slot.RING, Slot.RING_2)
        return a in rings && b in rings
    }

    /**
     * Среди значимых апгрейдов у ≥2 персонажей — тот, у кого мощь того же слота
     * вырастет больше. Пустой слот = мощь 0. Нет мощи кандидата или надетого —
     * прежний порядок по totalScore. Один кандидат — без сравнения.
     */
    private fun pickMeaningfulRecipient(
        item: ParsedItem,
        meaningful: List<CharacterFit>,
    ): CharacterFit {
        if (meaningful.size < 2) return meaningful.first()
        val candidatePower = item.power ?: return meaningful.first()
        val growth = meaningful.map { fit ->
            val equippedPower = when (val eq = fit.equipped) {
                null -> 0
                else -> eq.power ?: return meaningful.first()
            }
            fit to (candidatePower - equippedPower)
        }
        val bestGrowth = growth.maxOf { it.second }
        return growth
            .filter { it.second == bestGrowth }
            .maxBy { it.first.totalScore }
            .first
    }

    private fun buildUpgradeWhy(item: ParsedItem, fit: CharacterFit): String {
        val current = fit.equipped
        return buildString {
            append(describeItem(item))
            if (current != null) {
                append(" заметно лучше «${current.name}» (")
                append(describeEquipped(current))
                append(")")
            } else {
                append("; слот свободен")
            }
            val growth = slotPowerGrowth(item, fit)
            if (growth != null) {
                append(". Мощь слота ")
                if (growth > 0) append("+")
                append(growth)
            }
            append(". ")
            append(roleFitNote(fit))
            val statWhy = characteristicWhy(item, current, fit.adviceProfile)
            if (statWhy.isNotEmpty()) {
                append(" ")
                append(statWhy)
            }
            if (item.gemSockets.empty > 0) {
                append(" Пустых ячеек ◆: ${item.gemSockets.empty}.")
            }
        }
    }

    private fun buildSellWhy(item: ParsedItem, candidates: List<CharacterFit>): String {
        val blocked = candidates.filter { !it.meetsRequirements }
        return buildString {
            append("Никому из персонажей предмет заметно не улучшает сборку")
            if (candidates.isNotEmpty()) {
                val best = candidates.first()
                append(" (лучший Δ для ${best.character.name}: ${best.itemScore - best.equippedScore})")
            }
            append(". ")
            if (blocked.isNotEmpty()) {
                append("Не проходят требования: ")
                append(
                    blocked.joinToString("; ") { fit ->
                        "${fit.character.name} — ${fit.failedRequirements.joinToString(", ")}"
                    },
                )
                append(". ")
            }
            append(describeItem(item))
            append(" — можно продать.")
            val best = candidates.firstOrNull()
            if (best != null) {
                val statWhy = characteristicWhy(item, best.equipped, best.adviceProfile)
                if (statWhy.isNotEmpty()) {
                    append(" ")
                    append(statWhy)
                }
            }
        }
    }

    private fun roleFitNote(fit: CharacterFit): String {
        val profile = fit.adviceProfile
        val profilePart = if (profile != null) {
            "Профиль ${profile.characterClass} · ${profile.shortLabel}."
        } else {
            null
        }
        val build = fit.character.recommendedBuild
        val buildPart = when {
            !build.isNullOrBlank() -> "Сборка ${fit.character.name}: $build."
            else -> "Роль: ${fit.character.role ?: fit.character.name}."
        }
        return listOfNotNull(profilePart, buildPart).joinToString(" ")
    }

    private fun maybeStashForFullBackpack(itemName: String, card: CharacterCard): Advice? {
        if (card.isBackpackFull() != true) return null
        val used = card.backpackUsed ?: card.backpack.size
        val capacity = card.backpackCapacity ?: return null
        return Advice(
            verdict = Verdict.STASH,
            title = Verdict.STASH.displayName,
            why = "Рюкзак ${card.name} заполнен ($used/$capacity) — положите в тайник до апгрейда.",
            whomOrWhere = "Тайник",
            itemName = itemName,
            priority = 40,
        )
    }

    /**
     * Soft growth: свой сет/тип и класс/статы (включая силу) проходят,
     * блокирует только уровень (и/или мир от уровня),
     * и вещь будет апгрейдом относительно надетого.
     * Чужой сет/тип и невыполненная сила окно роста не открывают.
     */
    private fun isSoftGrowthCandidate(fit: CharacterFit): Boolean {
        if (fit.meetsRequirements) return false
        if (!failsOnlyLevelOrWorld(fit.failedRequirements)) return false
        val shortfall = fit.levelShortfall ?: return false
        if (shortfall <= 0) return false
        return isFutureUpgrade(fit)
    }

    private fun failsOnlyLevelOrWorld(failed: List<String>): Boolean =
        failed.isNotEmpty() &&
            failed.all { it.startsWith("уровень") || it.startsWith("мир") }

    private fun isFutureUpgrade(fit: CharacterFit): Boolean {
        if (fit.equipped == null) return true
        return ItemScore.isMeaningfulUpgrade(fit.itemScore, fit.equippedScore) ||
            ItemScore.isMildUpgrade(fit.itemScore, fit.equippedScore)
    }

    /**
     * Пир того же слота в рюкзаке персонажа или в тайнике уже ≥ кандидата по score
     * → мягкий KEEP подавляем (второй → разбор/продажа).
     */
    private fun sameSlotReserveDominates(
        item: ParsedItem,
        slot: Slot,
        card: CharacterCard,
        context: AdviceContext,
    ): Boolean {
        if (slot == Slot.UNKNOWN || slot == Slot.OTHER || slot == Slot.POTION) return false
        val profile = AdviceProfiles.resolve(card, context.profileByClass)
        val packDominates = card.backpack
            .filter { bp -> reservePeerComparable(item, slot, bp.name, bp.slotHint, bp.itemType) }
            .any { bp ->
                peerDominatesCandidate(
                    item = item,
                    slot = slot,
                    peerName = bp.name,
                    peerSlot = bp.slotHint ?: Slot.parse(bp.name),
                    peerItemType = bp.itemType,
                    peerRank = bp.rank,
                    peerQuality = bp.quality,
                    peerLadder = ItemScore.of(bp),
                    peerStats = bp.stats,
                    profile = profile,
                )
            }
        val stashDominates = context.stash.items
            .filter { st -> reservePeerComparable(item, slot, st.name, st.slotHint, st.itemType) }
            .any { st ->
                peerDominatesCandidate(
                    item = item,
                    slot = slot,
                    peerName = st.name,
                    peerSlot = st.slotHint ?: Slot.parse(st.name),
                    peerItemType = st.itemType,
                    peerRank = st.rank,
                    peerQuality = st.quality,
                    peerLadder = ItemScore.of(st),
                    peerStats = st.stats,
                    profile = profile,
                )
            }
        return packDominates || stashDominates
    }

    /**
     * Запас уже не хуже кандидата: рюкзак этого героя, рюкзаки остальных и тайник.
     * Смотрим тот же слот и тот же тип вещи.
     */
    private fun accountReserveDominates(
        item: ParsedItem,
        slot: Slot,
        card: CharacterCard,
        context: AdviceContext,
    ): Boolean {
        if (sameSlotReserveDominates(item, slot, card, context)) return true
        return context.characters
            .filter { other -> !other.name.equals(card.name, ignoreCase = true) }
            .any { other ->
                val profile = AdviceProfiles.resolve(other, context.profileByClass)
                other.backpack
                    .filter { bp -> reservePeerComparable(item, slot, bp.name, bp.slotHint, bp.itemType) }
                    .any { bp ->
                        peerDominatesCandidate(
                            item = item,
                            slot = slot,
                            peerName = bp.name,
                            peerSlot = bp.slotHint ?: Slot.parse(bp.name),
                            peerItemType = bp.itemType,
                            peerRank = bp.rank,
                            peerQuality = bp.quality,
                            peerLadder = ItemScore.of(bp),
                            peerStats = bp.stats,
                            profile = profile,
                        )
                    }
            }
    }

    private fun reservePeerComparable(
        item: ParsedItem,
        slot: Slot,
        peerName: String,
        peerSlotHint: Slot?,
        peerItemType: String?,
    ): Boolean {
        if (!isSameSlotGearPeer(peerName, peerSlotHint, slot)) return false
        val candidateType = ItemType.key(item.name, item.kind) ?: return true
        val resolvedPeerType = peerItemType?.takeIf { it.isNotBlank() }
            ?: ItemType.key(peerName)
            ?: return true
        return ItemType.same(candidateType, resolvedPeerType)
    }

    private fun destinationAdvice(
        selected: String?,
        recipient: CharacterCard,
        fallbackVerdict: Verdict,
        fallbackTitle: String,
        why: String,
        itemName: String,
        priority: Int,
    ): Advice {
        val chosen = selected?.trim().orEmpty()
        if (chosen.isEmpty() || characterMatchesSelected(recipient, chosen)) {
            return Advice(
                verdict = if (chosen.isEmpty()) fallbackVerdict else Verdict.KEEP,
                title = if (chosen.isEmpty()) fallbackTitle else Verdict.KEEP.displayName,
                why = why,
                whomOrWhere = recipient.name,
                itemName = itemName,
                priority = priority,
            )
        }
        return Advice(
            verdict = Verdict.GIVE,
            title = "${Verdict.GIVE.displayName} ${recipient.name}",
            why = why,
            whomOrWhere = recipient.name,
            itemName = itemName,
            priority = priority,
        )
    }

    private fun characterMatchesSelected(card: CharacterCard, selected: String): Boolean {
        if (card.name.equals(selected, ignoreCase = true)) return true
        if (card.role?.equals(selected, ignoreCase = true) == true) return true
        if (card.name.startsWith(selected, ignoreCase = true)) return true
        return card.role?.startsWith(selected, ignoreCase = true) == true
    }

    /**
     * Keep-better на окне роста: сравниваем пира только при том же req-уровне,
     * том же слоте и том же типе (подвеска ≠ амулет; капюшон ≠ шлем).
     * Другой известный тип/уровень — не доминирующий пир; оба могут остаться «на вырост».
     * Req-уровень обязателен у каждой вещи: нет уровня у пира — не повод для KEEP;
     * однотипный пир того же слота всё равно участвует в keep-better.
     */
    private fun growthReserveDominates(
        item: ParsedItem,
        slot: Slot,
        card: CharacterCard,
        context: AdviceContext,
    ): Boolean {
        if (slot == Slot.UNKNOWN || slot == Slot.OTHER || slot == Slot.POTION) return false
        val profile = AdviceProfiles.resolve(card, context.profileByClass)
        val packDominates = card.backpack
            .filter { bp ->
                isGrowthComparablePeer(
                    candidate = item,
                    slot = slot,
                    peerName = bp.name,
                    peerSlotHint = bp.slotHint,
                    peerReqLevel = bp.reqLevel,
                    peerItemType = bp.itemType,
                )
            }
            .any { bp ->
                peerDominatesCandidate(
                    item = item,
                    slot = slot,
                    peerName = bp.name,
                    peerSlot = bp.slotHint ?: Slot.parse(bp.name),
                    peerItemType = bp.itemType,
                    peerRank = bp.rank,
                    peerQuality = bp.quality,
                    peerLadder = ItemScore.of(bp),
                    peerStats = bp.stats,
                    profile = profile,
                )
            }
        val stashDominates = context.stash.items
            .filter { st ->
                isGrowthComparablePeer(
                    candidate = item,
                    slot = slot,
                    peerName = st.name,
                    peerSlotHint = st.slotHint,
                    peerReqLevel = st.reqLevel,
                    peerItemType = st.itemType,
                )
            }
            .any { st ->
                peerDominatesCandidate(
                    item = item,
                    slot = slot,
                    peerName = st.name,
                    peerSlot = st.slotHint ?: Slot.parse(st.name),
                    peerItemType = st.itemType,
                    peerRank = st.rank,
                    peerQuality = st.quality,
                    peerLadder = ItemScore.of(st),
                    peerStats = st.stats,
                    profile = profile,
                )
            }
        return packDominates || stashDominates
    }

    private fun isGrowthComparablePeer(
        candidate: ParsedItem,
        slot: Slot,
        peerName: String,
        peerSlotHint: Slot?,
        peerReqLevel: Int?,
        peerItemType: String?,
    ): Boolean {
        if (!isSameSlotGearPeer(peerName, peerSlotHint, slot)) return false
        val candidateType = ItemType.key(candidate.name, candidate.kind) ?: return false
        val resolvedPeerType = peerItemType?.takeIf { it.isNotBlank() }
            ?: ItemType.key(peerName)
            ?: return false
        if (!ItemType.same(candidateType, resolvedPeerType)) return false
        val candidateLevel = candidate.requirements.level
        // Нет req у пира — не KEEP-fallback: уровень обязателен, пробел не отменяет сравнение.
        if (peerReqLevel == null) return true
        if (candidateLevel == null) return true
        return candidateLevel == peerReqLevel
    }

    /** Экипировка того же слота; не чертежи/фрагменты (имя «…Шлем…» у чертежа ≠ пир слота). */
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

    private fun buildGrowthAdvice(
        item: ParsedItem,
        name: String,
        fit: CharacterFit,
        selected: String?,
    ): Advice {
        val shortfall = fit.levelShortfall ?: (GROWTH_BACKPACK_MAX_SHORTFALL + 1)
        val haveLevel = fit.character.level?.toString() ?: "?"
        val reqLevel = fit.character.level?.let { it + shortfall }?.toString() ?: "?"
        return if (shortfall in 1..GROWTH_BACKPACK_MAX_SHORTFALL) {
            destinationAdvice(
                selected = selected,
                recipient = fit.character,
                fallbackVerdict = Verdict.KEEP,
                fallbackTitle = "${Verdict.KEEP.displayName} → рюкзак ${fit.character.name}",
                why = "До уровня $reqLevel не хватает $shortfall " +
                    "(у ${fit.character.name} сейчас $haveLevel); " +
                    "по классу/статам подходит — положите в рюкзак «на вырост». " +
                    describeItem(item) + "." +
                    growthStatSuffix(item, fit),
                itemName = name,
                priority = 55,
            )
        } else {
            Advice(
                verdict = Verdict.STASH,
                title = Verdict.STASH.displayName,
                why = "До уровня $reqLevel не хватает $shortfall " +
                    "(лучший fit: ${fit.character.name}, ур. $haveLevel); " +
                    "в рюкзак рано — положите в тайник «на вырост». " +
                    describeItem(item) + "." +
                    growthStatSuffix(item, fit),
                whomOrWhere = "Тайник",
                itemName = name,
                priority = 55,
            )
        }
    }

    companion object {
        /** Δlevel 1–2 → рюкзак; больше → тайник (мягкий keep, не разбор). */
        const val GROWTH_BACKPACK_MAX_SHORTFALL = 2
    }

    private fun compareCandidateToEquipped(
        item: ParsedItem,
        slot: Slot,
        equipped: EquippedItem?,
        profile: AdviceProfile,
    ): StatBlend.Scores {
        if (equipped == null) {
            return StatBlend.Scores(
                candidate = ItemScore.of(item),
                peer = 0,
                blended = false,
            )
        }
        return compareWithVisibility(
            candidateName = item.name,
            candidateKind = item.kind,
            candidateSlot = slot,
            candidateRank = resolveParsedRank(item),
            candidateQuality = item.quality,
            candidateLadder = ItemScore.of(item),
            candidateStats = item.stats,
            peerName = equipped.name,
            peerKindType = ItemType.key(equipped.name),
            peerSlot = equipped.slot,
            peerRank = equipped.rank,
            peerQuality = equipped.quality,
            peerLadder = ItemScore.of(equipped),
            peerStats = equipped.stats,
            profile = profile,
        )
    }

    private fun peerDominatesCandidate(
        item: ParsedItem,
        slot: Slot,
        peerName: String,
        peerSlot: Slot,
        peerItemType: String?,
        peerRank: ItemRank,
        peerQuality: ItemQuality,
        peerLadder: Int,
        peerStats: List<ParsedStat>,
        profile: AdviceProfile,
    ): Boolean {
        val compared = compareWithVisibility(
            candidateName = item.name,
            candidateKind = item.kind,
            candidateSlot = slot,
            candidateRank = resolveParsedRank(item),
            candidateQuality = item.quality,
            candidateLadder = ItemScore.of(item),
            candidateStats = item.stats,
            peerName = peerName,
            peerKindType = peerItemType,
            peerSlot = peerSlot,
            peerRank = peerRank,
            peerQuality = peerQuality,
            peerLadder = peerLadder,
            peerStats = peerStats,
            profile = profile,
        )
        return compared.peer >= compared.candidate
    }

    private fun characteristicWhy(
        item: ParsedItem,
        equipped: EquippedItem?,
        profile: AdviceProfile?,
    ): String {
        if (equipped == null || profile == null) return ""
        val statWhy = StatBlend.formatCompare(
            candidateStats = item.stats,
            peerStats = equipped.stats,
            profile = profile,
            peerLabel = equipped.name,
        )
        val visWhy = visibilityWhy(
            candidateName = item.name,
            candidateKind = item.kind,
            candidateSlot = resolveSlot(item),
            candidateRank = resolveParsedRank(item),
            candidateQuality = item.quality,
            candidateStats = item.stats,
            peerName = equipped.name,
            peerItemType = ItemType.key(equipped.name),
            peerSlot = equipped.slot,
            peerRank = equipped.rank,
            peerQuality = equipped.quality,
            peerStats = equipped.stats,
        )
        return listOf(statWhy, visWhy).filter { it.isNotEmpty() }.joinToString(" ")
    }

    private fun compareWithVisibility(
        candidateName: String?,
        candidateKind: String?,
        candidateSlot: Slot,
        candidateRank: ItemRank,
        candidateQuality: ItemQuality,
        candidateLadder: Int,
        candidateStats: List<ParsedStat>,
        peerName: String,
        peerKindType: String?,
        peerSlot: Slot,
        peerRank: ItemRank,
        peerQuality: ItemQuality,
        peerLadder: Int,
        peerStats: List<ParsedStat>,
        profile: AdviceProfile,
    ): StatBlend.Scores {
        val blended = StatBlend.scores(
            candidateLadder = candidateLadder,
            candidateStats = candidateStats,
            peerLadder = peerLadder,
            peerStats = peerStats,
            profile = profile,
        )
        val comparable = VisibilityCompare.isComparable(
            candidateSlot = candidateSlot,
            candidateName = candidateName,
            candidateKind = candidateKind,
            candidateRank = candidateRank,
            candidateQuality = candidateQuality,
            peerSlot = peerSlot,
            peerName = peerName,
            peerItemType = peerKindType,
            peerRank = peerRank,
            peerQuality = peerQuality,
        )
        return VisibilityCompare.adjust(blended, candidateStats, peerStats, comparable)
    }

    private fun visibilityWhy(
        candidateName: String?,
        candidateKind: String?,
        candidateSlot: Slot,
        candidateRank: ItemRank,
        candidateQuality: ItemQuality,
        candidateStats: List<ParsedStat>,
        peerName: String,
        peerItemType: String?,
        peerSlot: Slot,
        peerRank: ItemRank,
        peerQuality: ItemQuality,
        peerStats: List<ParsedStat>,
    ): String {
        val comparable = VisibilityCompare.isComparable(
            candidateSlot = candidateSlot,
            candidateName = candidateName,
            candidateKind = candidateKind,
            candidateRank = candidateRank,
            candidateQuality = candidateQuality,
            peerSlot = peerSlot,
            peerName = peerName,
            peerItemType = peerItemType,
            peerRank = peerRank,
            peerQuality = peerQuality,
        )
        return VisibilityCompare.whyNote(candidateStats, peerStats, comparable)
    }

    private fun growthStatSuffix(item: ParsedItem, fit: CharacterFit): String {
        val text = characteristicWhy(item, fit.equipped, fit.adviceProfile)
        return if (text.isEmpty()) "" else " $text"
    }

    private fun slotPowerGrowth(item: ParsedItem, fit: CharacterFit): Int? {
        val candidatePower = item.power ?: return null
        val equippedPower = fit.equipped?.power ?: if (fit.equipped == null) 0 else return null
        return candidatePower - equippedPower
    }

    private fun compareItemVsEquipped(item: ParsedItem, equipped: EquippedItem?): String {
        val left = describeItem(item)
        val right = describeEquipped(equipped)
        return "$left vs $right"
    }

    private fun describeItem(item: ParsedItem): String {
        val rank = resolveParsedRank(item)
        val qr = formatQualityRank(item.quality, rank)
        val sock = if (item.gemSockets.total > 0) {
            ", ◆ пусто ${item.gemSockets.empty}/${item.gemSockets.total}"
        } else {
            ""
        }
        val ench = item.enchant?.let { ", +$it" }.orEmpty()
        return buildString {
            append("«${item.name ?: "предмет"}»")
            if (qr.isNotEmpty()) append(" $qr")
            append(ench)
            append(sock)
        }
    }

    private fun describeEquipped(item: EquippedItem?): String {
        if (item == null) return "пусто"
        val rank = resolveEquippedRank(item)
        val qr = formatQualityRank(item.quality, rank)
        return when {
            qr.isNotEmpty() -> qr
            item.name.isNotBlank() -> "«${item.name}»"
            else -> "надетое"
        }
    }

    /** Тир кандидата: ParsedItem.rank/tier, иначе OCR «N уровень». */
    private fun resolveParsedRank(item: ParsedItem): ItemRank {
        item.rank.takeIf { it != ItemRank.UNKNOWN }?.let { return it }
        item.tier.takeIf { it != ItemRank.UNKNOWN }?.let { return it }
        if (item.rawOcrText.isNotBlank()) {
            for (line in item.rawOcrText.lineSequence()) {
                val lower = line.lowercase()
                if (lower.startsWith("уровень") && ':' in line) continue
                if (!lower.contains("уровень") &&
                    !Regex(
                        """\b(VIII|VII|VI|IV|V|III|II|I)\b""",
                        RegexOption.IGNORE_CASE,
                    ).containsMatchIn(line)
                ) {
                    continue
                }
                val parsed = ItemRank.parse(line)
                if (parsed != ItemRank.UNKNOWN) return parsed
            }
        }
        return ItemRank.UNKNOWN
    }

    /** Тир надетого: поле rank, иначе колонка «Уровень»/raw / «Редкий III». */
    private fun resolveEquippedRank(item: EquippedItem): ItemRank {
        item.rank.takeIf { it != ItemRank.UNKNOWN }?.let { return it }
        return ItemRank.fromTableRaw(item.raw, item.name)
    }

    private fun withResolvedRank(item: ParsedItem): ParsedItem {
        val rank = resolveParsedRank(item)
        return if (rank != ItemRank.UNKNOWN && item.tier == ItemRank.UNKNOWN) {
            item.copy(tier = rank)
        } else {
            item
        }
    }

    private fun withResolvedEquippedRanks(context: AdviceContext): AdviceContext {
        val characters = context.characters.map { card ->
            card.copy(
                equipped = card.equipped.map { eq ->
                    val rank = resolveEquippedRank(eq)
                    if (rank != eq.rank) eq.copy(rank = rank) else eq
                },
                backpack = card.backpack.map { bp ->
                    val rank = if (bp.rank != ItemRank.UNKNOWN) {
                        bp.rank
                    } else {
                        ItemRank.fromTableRaw(bp.raw, bp.name)
                    }
                    val itemType = bp.itemType?.takeIf { it.isNotBlank() } ?: ItemType.key(bp.name)
                    val reqLevel = bp.reqLevel ?: ReserveItemFields.reqLevelFromRaw(bp.raw)
                    if (rank == bp.rank && itemType == bp.itemType && reqLevel == bp.reqLevel) {
                        bp
                    } else {
                        bp.copy(
                            rank = rank.takeIf { it != ItemRank.UNKNOWN } ?: bp.rank,
                            itemType = itemType,
                            reqLevel = reqLevel,
                        )
                    }
                },
            )
        }
        val stashItems = context.stash.items.map { st ->
            val rank = if (st.rank != ItemRank.UNKNOWN) {
                st.rank
            } else {
                ItemRank.fromTableRaw(st.raw, st.name)
            }
            val itemType = st.itemType?.takeIf { it.isNotBlank() } ?: ItemType.key(st.name)
            val reqLevel = st.reqLevel ?: ReserveItemFields.reqLevelFromRaw(st.raw)
            if (rank == st.rank && itemType == st.itemType && reqLevel == st.reqLevel) {
                st
            } else {
                st.copy(
                    rank = rank.takeIf { it != ItemRank.UNKNOWN } ?: st.rank,
                    itemType = itemType,
                    reqLevel = reqLevel,
                )
            }
        }
        return context.copy(
            characters = characters,
            stash = context.stash.copy(items = stashItems),
        )
    }

    private fun describeNamed(
        name: String,
        quality: ItemQuality,
        rank: ItemRank,
        emptySockets: Int,
    ): String {
        val qr = formatQualityRank(quality, rank)
        val sock = if (emptySockets > 0) ", пустых ◆: $emptySockets" else ""
        return buildString {
            append("«$name»")
            if (qr.isNotEmpty()) append(" $qr")
            append(sock)
        }
    }

    /** Качество + ранг I–VIII; никогда не печатает голый «?». */
    private fun formatQualityRank(quality: ItemQuality, rank: ItemRank): String {
        val parts = ArrayList<String>(2)
        if (quality != ItemQuality.UNKNOWN) {
            val q = quality.displayName.trim()
            if (q.isNotEmpty() && q != "?") parts += q
        }
        if (rank != ItemRank.UNKNOWN) {
            val r = rank.label.trim()
            if (r.isNotEmpty() && r != "?") parts += r
        }
        return parts.joinToString(" ")
    }

    /**
     * Аудит 13 мест, свёрнутый в N+1 блоков: по персонажу (надетое + рюкзак) и тайник.
     * Не меняет вердикт — только объясняет, с чем сравнивали.
     */
    private fun buildPlaceDecisions(
        item: ParsedItem,
        context: AdviceContext,
        slot: Slot,
        candidates: List<CharacterFit>,
    ): List<PlaceDecision> {
        val byName = candidates.associateBy { it.character.name }
        val out = ArrayList<PlaceDecision>(context.characters.size + 1)
        for (card in context.characters) {
            val fit = byName[card.name] ?: scoreForCharacter(item, card, slot, context)
            out += buildCharacterPlace(item, card, slot, fit, context)
        }
        out += buildStashPlace(item, context, slot, candidates)
        return out
    }

    private fun buildCharacterPlace(
        item: ParsedItem,
        card: CharacterCard,
        slot: Slot,
        fit: CharacterFit?,
        context: AdviceContext,
    ): PlaceDecision {
        val equipLine = buildEquipAuditLine(item, slot, fit)
        val packLine = buildBackpackAuditLine(item, card, slot, context)
        val summary = buildCharacterSummary(fit, packLine.dominates)
        val detail = buildString {
            append("Надетое")
            if (slot != Slot.UNKNOWN && slot != Slot.OTHER && slot != Slot.POTION) {
                append(" («${slot.displayName}»)")
            }
            append(": ")
            append(equipLine)
            append("\n\nРюкзак: ")
            append(packLine.text)
            val used = card.backpackUsed ?: card.backpack.size
            val capacity = card.backpackCapacity
            if (capacity != null) {
                append("\nЗаполненность: $used/$capacity")
                if (card.isBackpackFull() == true) append(" (полон)")
            }
        }
        return PlaceDecision(
            title = card.name,
            kind = PlaceKind.CHARACTER,
            summary = summary,
            detail = detail,
        )
    }

    private fun buildCharacterSummary(fit: CharacterFit?, packDominates: Boolean): String {
        if (fit == null) return "нет оценки"
        val delta = fit.itemScore - fit.equippedScore
        val deltaLabel = when {
            !fit.meetsRequirements ->
                "не подходит: ${fit.failedRequirements.joinToString("; ")}"
            fit.equipped == null && fit.meetsRequirements -> "слот пуст, Δ+$delta"
            ItemScore.isMeaningfulUpgrade(fit.itemScore, fit.equippedScore) ->
                "значимое Δ+$delta"
            ItemScore.isMildUpgrade(fit.itemScore, fit.equippedScore) ->
                "мягкое Δ+$delta"
            delta > 0 -> "Δ+$delta"
            delta < 0 -> "Δ$delta"
            else -> "Δ0"
        }
        return if (packDominates) {
            "$deltaLabel; в рюкзаке уже не хуже"
        } else {
            deltaLabel
        }
    }

    private fun buildEquipAuditLine(item: ParsedItem, slot: Slot, fit: CharacterFit?): String {
        if (fit == null) return "нет данных"
        if (!fit.meetsRequirements) {
            return "кандидат не проходит: ${fit.failedRequirements.joinToString("; ")} — " +
                "не участвует в GIVE/EQUIP/KEEP. " + describeItem(item)
        }
        val equipped = fit.equipped
        val delta = fit.itemScore - fit.equippedScore
        val candidateBreak = ItemScore.breakdown(item).format()
        return when {
            equipped == null ->
                "слот пуст; кандидат ${describeItem(item)} ($candidateBreak)."
            else -> buildString {
                append("сейчас «${equipped.name}» (")
                append(describeEquipped(equipped))
                append("), ")
                append(ItemScore.breakdown(equipped).format())
                append("; кандидат ")
                append(describeItem(item))
                append(" ($candidateBreak, Δ")
                if (delta > 0) append("+")
                append("$delta")
                append(
                    when {
                        ItemScore.isMeaningfulUpgrade(fit.itemScore, fit.equippedScore) ->
                            " — значимое улучшение"
                        ItemScore.isMildUpgrade(fit.itemScore, fit.equippedScore) ->
                            " — мягкое / на вырост"
                        delta <= 0 -> " — не лучше надетого"
                        else -> ""
                    },
                )
                append(").")
                val profile = fit.adviceProfile
                if (profile != null) {
                    val statWhy = StatBlend.formatCompare(
                        candidateStats = item.stats,
                        peerStats = equipped.stats,
                        profile = profile,
                        peerLabel = equipped.name,
                    )
                    if (statWhy.isNotEmpty()) {
                        append(" ")
                        append(statWhy)
                    }
                    val visWhy = visibilityWhy(
                        candidateName = item.name,
                        candidateKind = item.kind,
                        candidateSlot = slot,
                        candidateRank = resolveParsedRank(item),
                        candidateQuality = item.quality,
                        candidateStats = item.stats,
                        peerName = equipped.name,
                        peerItemType = ItemType.key(equipped.name),
                        peerSlot = equipped.slot,
                        peerRank = equipped.rank,
                        peerQuality = equipped.quality,
                        peerStats = equipped.stats,
                    )
                    if (visWhy.isNotEmpty()) {
                        append(" ")
                        append(visWhy)
                    }
                }
            }
        }
    }

    private data class PackAudit(val text: String, val dominates: Boolean)

    private fun buildBackpackAuditLine(
        item: ParsedItem,
        card: CharacterCard,
        slot: Slot,
        context: AdviceContext,
    ): PackAudit {
        if (slot == Slot.UNKNOWN || slot == Slot.OTHER || slot == Slot.POTION) {
            return PackAudit("слот кандидата неизвестен — вещи рюкзака не сравнивались.", false)
        }
        val peers = card.backpack.filter { bp ->
            val bpSlot = bp.slotHint ?: Slot.parse(bp.name)
            sameSlot(bpSlot, slot)
        }
        if (peers.isEmpty()) {
            return PackAudit(
                "нет вещей того же слота «${slot.displayName}» среди ${card.backpack.size} позиций.",
                false,
            )
        }
        val profile = AdviceProfiles.resolve(card, context.profileByClass)
        val ranked = peers.map { peer ->
            peer to compareWithVisibility(
                candidateName = item.name,
                candidateKind = item.kind,
                candidateSlot = slot,
                candidateRank = resolveParsedRank(item),
                candidateQuality = item.quality,
                candidateLadder = ItemScore.of(item),
                candidateStats = item.stats,
                peerName = peer.name,
                peerKindType = peer.itemType,
                peerSlot = peer.slotHint ?: Slot.parse(peer.name),
                peerRank = peer.rank,
                peerQuality = peer.quality,
                peerLadder = ItemScore.of(peer),
                peerStats = peer.stats,
                profile = profile,
            )
        }
        val bestPair = ranked.maxBy { it.second.peer - it.second.candidate }
        val best = bestPair.first
        val compared = bestPair.second
        val candidateScore = compared.candidate
        val bestScore = compared.peer
        val delta = compared.delta
        val dominates = bestScore >= candidateScore
        val text = buildString {
            append("лучшая вещь слота «${best.name}» ")
            val qr = formatQualityRank(best.quality, best.rank)
            if (qr.isNotEmpty()) append("($qr) ")
            append(ItemScore.breakdown(best).format())
            append("; кандидат ")
            append(ItemScore.breakdown(item).format())
            append(", Δ")
            if (delta > 0) append("+")
            append("$delta")
            if (dominates) {
                append(" — запас уже не хуже кандидата")
            } else if (ItemScore.isMeaningfulUpgrade(candidateScore, bestScore)) {
                append(" — кандидат заметно сильнее запаса")
            } else {
                append(" — кандидат чуть лучше запаса")
            }
            if (peers.size > 1) append(" (вещей слота: ${peers.size})")
            append(".")
            val statWhy = StatBlend.formatCompare(
                candidateStats = item.stats,
                peerStats = best.stats,
                profile = profile,
                peerLabel = best.name,
            )
            if (statWhy.isNotEmpty()) {
                append(" ")
                append(statWhy)
            }
            val visWhy = visibilityWhy(
                candidateName = item.name,
                candidateKind = item.kind,
                candidateSlot = slot,
                candidateRank = resolveParsedRank(item),
                candidateQuality = item.quality,
                candidateStats = item.stats,
                peerName = best.name,
                peerItemType = best.itemType,
                peerSlot = best.slotHint ?: Slot.parse(best.name),
                peerRank = best.rank,
                peerQuality = best.quality,
                peerStats = best.stats,
            )
            if (visWhy.isNotEmpty()) {
                append(" ")
                append(visWhy)
            }
        }
        return PackAudit(text, dominates)
    }

    private fun buildStashPlace(
        item: ParsedItem,
        context: AdviceContext,
        slot: Slot,
        candidates: List<CharacterFit>,
    ): PlaceDecision {
        val items = context.stash.items
        if (slot == Slot.UNKNOWN || slot == Slot.OTHER || slot == Slot.POTION) {
            return PlaceDecision(
                title = "Тайник",
                kind = PlaceKind.STASH,
                summary = "слот неизвестен",
                detail = "Слот кандидата неизвестен — вещи тайника не сравнивались. " +
                    "Всего позиций в тайнике: ${items.size}.",
            )
        }
        val peers = items.filter { st ->
            val stSlot = st.slotHint ?: Slot.parse(st.name)
            sameSlot(stSlot, slot)
        }
        if (peers.isEmpty()) {
            return PlaceDecision(
                title = "Тайник",
                kind = PlaceKind.STASH,
                summary = "нет вещей слота",
                detail = "В тайнике нет вещей слота «${slot.displayName}» " +
                    "(всего позиций: ${items.size}).",
            )
        }
        val profile = candidates.firstOrNull()?.adviceProfile
            ?: context.characters.firstOrNull()?.let {
                AdviceProfiles.resolve(it, context.profileByClass)
            }
            ?: AdviceProfiles.WARRIOR_SWORD
        val ranked = peers.map { peer ->
            peer to compareWithVisibility(
                candidateName = item.name,
                candidateKind = item.kind,
                candidateSlot = slot,
                candidateRank = resolveParsedRank(item),
                candidateQuality = item.quality,
                candidateLadder = ItemScore.of(item),
                candidateStats = item.stats,
                peerName = peer.name,
                peerKindType = peer.itemType,
                peerSlot = peer.slotHint ?: Slot.parse(peer.name),
                peerRank = peer.rank,
                peerQuality = peer.quality,
                peerLadder = ItemScore.of(peer),
                peerStats = peer.stats,
                profile = profile,
            )
        }
        val bestPair = ranked.maxBy { it.second.peer - it.second.candidate }
        val best = bestPair.first
        val compared = bestPair.second
        val candidateScore = compared.candidate
        val bestScore = compared.peer
        val delta = compared.delta
        val dominates = bestScore >= candidateScore
        val summary = when {
            dominates -> "вещь ≥ кандидата (Δ$delta)"
            ItemScore.isMeaningfulUpgrade(candidateScore, bestScore) ->
                "кандидат сильнее (Δ+$delta)"
            else -> "кандидат чуть лучше (Δ+$delta)"
        }
        val detail = buildString {
            append("Лучшая вещь слота «${slot.displayName}»: «${best.name}» ")
            val qr = formatQualityRank(best.quality, best.rank)
            if (qr.isNotEmpty()) append("$qr ")
            append("(")
            append(ItemScore.breakdown(best).format())
            append("). Кандидат ")
            append(describeItem(item))
            append(" (")
            append(ItemScore.breakdown(item).format())
            append(", Δ")
            if (delta > 0) append("+")
            append("$delta")
            if (dominates) {
                append(" — в тайнике уже не хуже")
            } else {
                append(" — кандидат лучше запаса в тайнике")
            }
            append(").")
            if (peers.size > 1) append(" Вещей слота: ${peers.size}.")
            append(" Всего в тайнике: ${items.size}.")
            val statWhy = StatBlend.formatCompare(
                candidateStats = item.stats,
                peerStats = best.stats,
                profile = profile,
                peerLabel = best.name,
            )
            if (statWhy.isNotEmpty()) {
                append(" ")
                append(statWhy)
            }
            val visWhy = visibilityWhy(
                candidateName = item.name,
                candidateKind = item.kind,
                candidateSlot = slot,
                candidateRank = resolveParsedRank(item),
                candidateQuality = item.quality,
                candidateStats = item.stats,
                peerName = best.name,
                peerItemType = best.itemType,
                peerSlot = best.slotHint ?: Slot.parse(best.name),
                peerRank = best.rank,
                peerQuality = best.quality,
                peerStats = best.stats,
            )
            if (visWhy.isNotEmpty()) {
                append(" ")
                append(visWhy)
            }
        }
        return PlaceDecision(
            title = "Тайник",
            kind = PlaceKind.STASH,
            summary = summary,
            detail = detail,
        )
    }

    private fun buildComparisonPool(
        context: AdviceContext,
        excludeCharacter: String,
    ): List<PoolItem> {
        val out = ArrayList<PoolItem>()
        for (card in context.characters) {
            if (card.name.equals(excludeCharacter, ignoreCase = true)) continue
            for (eq in card.equipped) {
                out += PoolItem(
                    name = eq.name,
                    slot = eq.slot,
                    ladder = ItemScore.of(eq),
                    stats = eq.stats,
                    quality = eq.quality,
                    rank = eq.rank,
                    emptySockets = eq.sockets.empty,
                    source = PoolSource.OTHER_CHAR,
                    sourceLabel = "надето у ${card.name}",
                )
            }
            for (bp in card.backpack) {
                val slot = bp.slotHint ?: Slot.parse(bp.name)
                out += PoolItem(
                    name = bp.name,
                    slot = slot,
                    ladder = ItemScore.of(bp),
                    stats = bp.stats,
                    quality = bp.quality,
                    rank = bp.rank,
                    emptySockets = bp.sockets.empty,
                    source = PoolSource.BACKPACK,
                    sourceLabel = "рюкзак ${card.name}",
                )
            }
        }
        for (st in context.stash.items) {
            val slot = st.slotHint ?: Slot.parse(st.name)
            out += PoolItem(
                name = st.name,
                slot = slot,
                ladder = ItemScore.of(st),
                stats = st.stats,
                quality = st.quality,
                rank = st.rank,
                emptySockets = st.sockets.empty,
                source = PoolSource.STASH,
                sourceLabel = "Тайник",
            )
        }
        return out
    }

    private data class CharacterFit(
        val character: CharacterCard,
        val slot: Slot,
        val equipped: EquippedItem?,
        val itemScore: Int,
        val equippedScore: Int,
        val roleBonus: Int,
        val meetsRequirements: Boolean,
        val failedRequirements: List<String> = emptyList(),
        /** Уровней до req; null если уровень неизвестен или уже проходит. */
        val levelShortfall: Int? = null,
        val totalScore: Int,
        val adviceProfile: AdviceProfile? = null,
    )

    private enum class PoolSource { STASH, BACKPACK, OTHER_CHAR }

    private data class PoolItem(
        val name: String,
        val slot: Slot,
        val ladder: Int,
        val stats: List<ParsedStat>,
        val quality: ItemQuality,
        val rank: ItemRank,
        val emptySockets: Int,
        val source: PoolSource,
        val sourceLabel: String,
    )
}
