package com.trueflywood.ligmaraquilum.ligmar.advice

import com.trueflywood.ligmaraquilum.ligmar.inventory.Move
import com.trueflywood.ligmaraquilum.ligmar.inventory.MoveKind
import com.trueflywood.ligmaraquilum.ligmar.inventory.Place
import com.trueflywood.ligmaraquilum.ligmar.inventory.ReviewScope
import com.trueflywood.ligmaraquilum.ligmar.model.CharacterCard
import com.trueflywood.ligmaraquilum.ligmar.model.GearSetFit
import com.trueflywood.ligmaraquilum.ligmar.model.ItemType
import com.trueflywood.ligmaraquilum.ligmar.model.LigmarClassMatcher
import com.trueflywood.ligmaraquilum.ligmar.model.Slot
import com.trueflywood.ligmaraquilum.ligmar.model.Stats
import kotlin.math.roundToInt

/** Допуск персонажа к вещи. */
enum class Access { READY, GROW_LEVEL, BLOCKED_STATS, BLOCKED_CLASS, BLOCKED_WORLD, UNKNOWN }

/** Один совет обзора после смены уровня или характеристик. */
data class ReviewAdvice(
    val verdict: Verdict,
    val action: String,
    val item: String,
    val whom: String?,
    val slot: String,
    val where: String,
    val current: String?,
    val access: String?,
    val why: String,
    val warning: Boolean = false,
    /** Команда исполнения совета; null, если записывать нечего. */
    val move: Move? = null,
    /** Ключ экземпляра, чтобы не повторять совет про одну вещь. */
    val instance: String? = null,
) {
    fun format(): String = buildString {
        appendLine("$action: $item")
        appendLine("Кому: ${whom ?: "никому"} · Слот: $slot")
        appendLine("Где лежит: $where")
        current?.let { appendLine("В слоте: $it") }
        access?.let { appendLine("Допуск: $it") }
        append("Почему: $why")
    }
}

data class StatsReview(
    val character: String,
    val changes: List<String>,
    val advice: List<ReviewAdvice>,
    val waiting: List<String>,
    val flasksReviewed: Boolean,
    val empty: String = EMPTY,
    /** Что пересматривать после выполнения шага из этого списка. */
    val followUp: ReviewFollowUp = ReviewFollowUp(),
) {
    val hasActions: Boolean get() = advice.any { it.verdict != Verdict.KEEP || it.warning }

    /**
     * Оставляет во всём списке один совет: первый по порядку, который можно выполнить сейчас.
     * [possible] выбирает из команд-кандидатов первую выполнимую.
     * Если выполнить нечего, остаётся первый совет списка.
     */
    fun singleStep(possible: (List<Move>) -> Move? = { it.firstOrNull() }): StatsReview {
        val actions = advice.filter { it.verdict != Verdict.KEEP || it.warning }
        if (actions.isEmpty()) return this
        val moves = actions.mapNotNull { it.move }
        val chosen = if (moves.size > 1) possible(moves) else moves.firstOrNull()
        val one = actions.firstOrNull { chosen != null && it.move == chosen } ?: actions.first()
        return if (advice.size == 1) this else copy(advice = listOf(one))
    }

    fun format(): String = buildString {
        if (changes.isNotEmpty()) {
            appendLine("Изменено: ${changes.joinToString(", ")}.")
            appendLine()
        }
        val actions = advice.filter { it.verdict != Verdict.KEEP || it.warning }
        if (actions.isEmpty()) {
            appendLine(empty)
            if (waiting.isNotEmpty()) {
                appendLine()
                appendLine("Ещё ждут уровня или характеристик:")
                waiting.forEach { appendLine("• $it") }
            }
            return@buildString
        }
        advice.forEachIndexed { i, a ->
            if (i > 0) appendLine()
            if (advice.size > 1) append("${i + 1}. ")
            appendLine("${a.action}: ${a.item}")
            appendLine("Кому: ${a.whom ?: "никому"} · Слот: ${a.slot}")
            appendLine("Где лежит: ${a.where}")
            a.current?.let { appendLine("В слоте: $it") }
            a.access?.let { appendLine("Допуск: $it") }
            appendLine("Почему: ${a.why}")
        }
    }.trim()

    companion object {
        const val EMPTY = "После изменения уровня/характеристик улучшений и лишнего не найдено"
    }
}

/**
 * Охват обзора, который сохраняется между шагами: после выполнения одного шага
 * пересчитываются те же слоты и те же персонажи.
 */
data class ReviewFollowUp(
    /** Слоты, которые пересматриваются у всех персонажей. */
    val slots: Set<Slot> = emptySet(),
    /** Путь карточки → значения до изменения. У этих персонажей пересматриваются все слоты. */
    val before: Map<String, ReviewBaseline> = emptyMap(),
)

/** Уровень и итоги характеристик персонажа до первого изменения в этой серии шагов. */
data class ReviewBaseline(
    val level: Int?,
    val totals: Map<String, Int>,
    /** Хотя бы одно значение в серии уменьшалось: надетое нужно проверять на допуск. */
    val dropped: Boolean = false,
) {
    fun applyTo(card: CharacterCard): CharacterCard = card.copy(
        level = level,
        stats = Stats(card.stats.lines.map { line ->
            val old = totals.entries.firstOrNull { it.key.equals(line.name, ignoreCase = true) }?.value
            val now = card.stats.totalOrBase(line.name)
            if (old == null || now == null || old == now) line else line.copy(total = old)
        }),
    )
}

/** Прежние значения персонажа до сохранения. */
data class StatsBefore(
    val level: Int?,
    val base: Map<String, Int>,
) {
    fun applyTo(card: CharacterCard): CharacterCard = card.copy(
        level = level ?: card.level,
        stats = Stats(card.stats.lines.map { line ->
            val old = base.entries.firstOrNull { it.key.equals(line.name, ignoreCase = true) }?.value
            if (old == null) line else line.copy(base = old, total = line.total?.let { t -> t - ((line.base ?: old) - old) })
        }),
    )
}

/**
 * Обзор экипировки и флаконов после смены уровня или характеристик персонажа.
 * Только советует. Сравнение вещей и разбор IV — из [GearAdvisor].
 */
class StatsChangeAdvisor(private val gear: GearAdvisor = GearAdvisor()) {

    /** Совет после смены характеристик для экрана: один выполнимый сейчас шаг. */
    fun nextStep(
        characterName: String,
        before: StatsBefore,
        context: AdviceContext,
        possible: ((List<Move>) -> Move?)? = null,
    ): StatsReview? = review(characterName, before, context)?.singleStep(possible ?: possibleIn(context))

    /** Совет после перемещения для экрана: один выполнимый сейчас шаг. */
    fun nextStepAfterMove(
        scope: ReviewScope,
        context: AdviceContext,
        previous: ReviewFollowUp = ReviewFollowUp(),
        possible: ((List<Move>) -> Move?)? = null,
    ): StatsReview = reviewAfterMove(scope, context, previous).singleStep(possible ?: possibleIn(context))

    /** Проверка по снимку: хватает ли места у персонажа и прочитан ли тайник. */
    fun possibleIn(context: AdviceContext): (List<Move>) -> Move? {
        fun full(path: String?): Boolean {
            val card = context.characters.firstOrNull { it.notePath == path } ?: return false
            val counted = card.equipped.size + card.backpack.size
            val noted = if (card.backpackCapacity == CAPACITY) card.backpackUsed ?: 0 else 0
            return maxOf(counted, noted) >= CAPACITY
        }
        return { moves ->
            moves.firstOrNull { m ->
                when (m.kind) {
                    MoveKind.UNEQUIP -> !full(m.item.path)
                    MoveKind.TAKE -> !full(m.target)
                    MoveKind.GIVE -> context.stash.noteFound && !full(m.target)
                    MoveKind.STASH -> context.stash.noteFound
                    MoveKind.EQUIP, MoveKind.SELL -> true
                }
            }
        }
    }

    /** Все советы после смены характеристик в порядке приоритета. Экран показывает один: [nextStep]. */
    fun review(characterName: String, before: StatsBefore, context: AdviceContext): StatsReview? {
        val card = context.characters.firstOrNull { it.name.equals(characterName, ignoreCase = true) }
            ?: context.characters.firstOrNull {
                LigmarClassMatcher.characterClass(it) == LigmarClassMatcher.normalizeClassToken(characterName)
            }
            ?: return null
        val run = Run(card, before.applyTo(card), context)
        return run.review().copy(followUp = ReviewFollowUp(before = mapOf(card.notePath to run.baseline)))
    }

    /**
     * Пересмотр после мутации инвентаря: затронутый слот у всех персонажей,
     * а у персонажа с изменившимся бонусом от снаряжения — все слоты.
     * [previous] — охват списка, из которого выполнен шаг: он сохраняется.
     */
    fun reviewAfterMove(
        scope: ReviewScope,
        context: AdviceContext,
        previous: ReviewFollowUp = ReviewFollowUp(),
    ): StatsReview {
        val changes = ArrayList<String>()
        val picked = LinkedHashMap<String, ReviewAdvice>()
        val waiting = LinkedHashSet<String>()
        val touched = previous.slots + scope.slots
        val baselines = LinkedHashMap<String, ReviewBaseline>()
        val runs = ArrayList<Pair<Run, StatsReview>>()
        var flasks = false
        for (card in context.characters) {
            val was = scope.bonusBefore[card.notePath]
            val kept = previous.before[card.notePath]
            val old = if (kept != null) kept.applyTo(card) else if (was == null) card else card.copy(
                stats = Stats(card.stats.lines.map { line ->
                    val prev = was.entries.firstOrNull { it.key.equals(line.name, ignoreCase = true) }?.value
                    if (prev == null) line else line.copy(fromGear = prev)
                }),
            )
            val whole = was != null || kept != null
            val slots = if (whole) ReviewItems.GEAR_SLOTS else ReviewItems.GEAR_SLOTS.filter { it in touched }
            if (slots.isEmpty()) continue
            val nowDropped = was != null && STATS.any { stat ->
                val prev = was.entries.firstOrNull { it.key.equals(stat, ignoreCase = true) }?.value
                val now = card.stats.byName(stat)?.fromGear
                prev != null && now != null && now < prev
            }
            val run = Run(card, old, context, slots, wasDropped = kept != null && (kept.dropped || nowDropped))
            val review = run.review()
            if (whole) baselines[card.notePath] = run.baseline
            runs += run to review
        }
        val deferred = runs.flatMap { it.first.deferred }.toSet()
        for ((_, review) in runs) {
            if (review.changes.isNotEmpty()) changes += "${review.character}: ${review.changes.joinToString(", ")}"
            if (review.flasksReviewed) flasks = true
            waiting += review.waiting
            for (a in review.advice) {
                if (a.verdict == Verdict.KEEP && !a.warning) continue
                val key = a.instance ?: "${a.item}|${a.where}"
                if (key in deferred) continue
                val prev = picked[key]
                picked[key] = keepBetterStashAdvice(prev, a)
            }
        }
        val names = ReviewItems.GEAR_SLOTS.filter { it in touched }.joinToString(", ") { ReviewItems.slotLabel(it) }
        return StatsReview(
            character = names,
            changes = changes,
            advice = picked.values.sortedBy { order(it) },
            waiting = waiting.toList(),
            flasksReviewed = flasks,
            empty = "После перемещения улучшений и лишнего не найдено",
            followUp = ReviewFollowUp(touched, baselines),
        )
    }

    private data class Fit(
        val access: Access,
        val gap: Int = 0,
        val missing: List<Triple<String, Int, Int>> = emptyList(),
        val note: String = "",
    ) {
        val statGap: Int get() = missing.sumOf { it.second - it.third }

        fun label(): String = when (access) {
            Access.READY -> "можно надеть"
            Access.GROW_LEVEL -> "не хватает уровня (разрыв $gap)" + missingText().let { if (it.isEmpty()) "" else "; $it" }
            Access.BLOCKED_STATS -> "не хватает характеристик: ${missingText()}"
            Access.BLOCKED_CLASS -> "другой класс"
            Access.BLOCKED_WORLD -> note
            Access.UNKNOWN -> note
        }

        fun missingText(): String = missing.joinToString(", ") { (s, need, have) -> "$s $have из $need" }
    }

    private inner class Hero(val card: CharacterCard, val profile: AdviceProfile) {
        val name = card.name
        val klass = LigmarClassMatcher.characterClass(card)
        val line: GearSetFit.ArmorLine? = ownLine(card, profile)
        val slots = HashMap<Slot, ReviewItem>()
        val label: String get() = card.level?.let { "$name (ур. $it)" } ?: name
    }

    private inner class Run(
        val card: CharacterCard,
        val old: CharacterCard,
        val context: AdviceContext,
        val scope: List<Slot> = ReviewItems.GEAR_SLOTS,
        val wasDropped: Boolean = false,
    ) {
        /** Вещи в рюкзаке A, совет по которым ждёт смены надетого в том же слоте. */
        val deferred = HashSet<String>()
        var baseline = ReviewBaseline(old.level, emptyMap())
        val heroes = context.characters.map { Hero(it, AdviceProfiles.resolve(it, context.profileByClass)) }
        val a = heroes.first { it.card === card }
        val items = ReviewItems.collect(context)
        val gearItems = items.filter { it.flask == null }
        val out = LinkedHashMap<Int, ReviewAdvice>()
        val waiting = ArrayList<String>()
        val fits = HashMap<Pair<String, Int>, Fit>()

        fun review(): StatsReview {
            val changes = ArrayList<String>()
            val levelChanged = old.level != card.level
            if (levelChanged) changes += "Уровень ${old.level ?: "—"} → ${card.level ?: "—"}"
            var dropped = wasDropped || (old.level ?: 0) > (card.level ?: 0)
            for (stat in STATS) {
                val was = old.stats.totalOrBase(stat)
                val now = card.stats.totalOrBase(stat)
                if (was != now) {
                    changes += "$stat ${was ?: "—"} → ${now ?: "—"}"
                    if (was != null && now != null && now < was) dropped = true
                }
            }
            baseline = ReviewBaseline(
                old.level,
                STATS.mapNotNull { stat -> old.stats.totalOrBase(stat)?.let { stat to it } }.toMap(),
                dropped,
            )
            for (h in heroes) {
                for (it in gearItems) {
                    if (it.place == ReviewPlace.EQUIPPED && it.owner == h.name) h.slots.putIfAbsent(it.slot, it)
                }
            }
            val removed = ArrayList<ReviewItem>()
            if (dropped) {
                for (slot in scope) {
                    val worn = a.slots[slot] ?: continue
                    val fit = fit(a, worn)
                    if (fit.access in setOf(Access.GROW_LEVEL, Access.BLOCKED_STATS, Access.BLOCKED_WORLD)) {
                        removed += worn
                        a.slots.remove(slot)
                    }
                }
            }
            for (slot in scope) reviewSlot(slot, removed.firstOrNull { it.slot == slot })
            reviewStashLeftovers()

            val flasks = items.filter { it.flask != null }
            val flasksReviewed = levelChanged && flasks.any { it.owner == a.name || it.place == ReviewPlace.STASH }
            if (flasksReviewed) for (kind in FlaskKind.entries) reviewFlasks(kind, flasks.filter { it.flask?.kind == kind })

            val ordered = out.values.sortedBy { order(it) }
            return StatsReview(a.name, changes, ordered, waiting, flasksReviewed)
        }

        fun fit(h: Hero, item: ReviewItem): Fit = fits.getOrPut(h.name to item.id) { access(h.card, item) }

        fun own(h: Hero, item: ReviewItem): Boolean = ownSet(h, item)

        fun scores(h: Hero, item: ReviewItem, peer: ReviewItem? = h.slots[item.slot]): StatBlend.Scores =
            gear.reviewScores(item.item, peer?.asEquipped(), h.profile)

        fun upgrade(h: Hero, item: ReviewItem): Boolean {
            val s = scores(h, item)
            return ItemScore.isMeaningfulUpgrade(s.candidate, s.peer)
        }

        fun future(h: Hero, item: ReviewItem): Boolean {
            val peer = h.slots[item.slot] ?: return true
            val s = scores(h, item, peer)
            return s.candidate > s.peer
        }

        fun best(h: Hero, list: List<ReviewItem>): ReviewItem? =
            list.maxWithOrNull(compareBy<ReviewItem> { scores(h, it).delta }.thenBy { -it.id })

        fun needs(h: Hero, item: ReviewItem): Boolean {
            if (!own(h, item)) return false
            return when (fit(h, item).access) {
                Access.READY -> upgrade(h, item)
                Access.GROW_LEVEL, Access.BLOCKED_STATS -> future(h, item)
                else -> false
            }
        }

        /** Получатель значимого апгрейда по правилу GearAdvisor: больший прирост мощи слота. */
        fun recipient(item: ReviewItem): Hero? {
            val list = heroes.filter { own(it, item) && fit(it, item).access == Access.READY && upgrade(it, item) }
            if (list.size <= 1) return list.firstOrNull()
            fun total(h: Hero) = scores(h, item).delta + gear.reviewRoleBonus(item.item, h.card, item.slot, h.profile)
            val ranked = list.sortedByDescending { total(it) }
            val power = item.item.power ?: return ranked.first()
            val growth = ranked.map { h ->
                val worn = h.slots[item.slot]
                h to (power - (if (worn == null) 0 else worn.item.power ?: return ranked.first()))
            }
            val top = growth.maxOf { it.second }
            return growth.filter { it.second == top }.maxBy { total(it.first) }.first
        }

        fun hero(name: String?): Hero? = heroes.firstOrNull { it.name == name }

        fun reviewSlot(slot: Slot, removed: ReviewItem?) {
            val pool = gearItems.filter { it.slot == slot && it.place != ReviewPlace.EQUIPPED }
            val mine = pool.filter { it.owner == a.name }
            val before = a.slots[slot]

            // 1. Надеть лучший доступный апгрейд.
            val ready = pool.filter { fit(a, it).access == Access.READY }
            var candidates = ready.filter { own(a, it) && upgrade(a, it) && claimable(it) }
            var placeholder = false
            if (candidates.isEmpty() && before == null) {
                candidates = ready.filter { !own(a, it) && (it.owner == a.name || it.place == ReviewPlace.STASH) &&
                    heroes.none { h -> h !== a && needs(h, it) } }
                placeholder = candidates.isNotEmpty()
            }
            val pick = best(a, candidates)
            // Из цепочки показываем только первый шаг. Зависимые советы появятся после пересчёта.
            if (removed != null) {
                val f = fit(a, removed)
                put(removed, Verdict.KEEP, "Снять", a, removed,
                    "Больше не проходит требования (${f.label()}). В игре требование уже красное. Снять в рюкзак.",
                    warning = true)
                mine.forEach { deferred += instanceOf(it) }
                return
            }
            if (pick != null) {
                val action = when {
                    pick.place == ReviewPlace.STASH -> takeAction(a.name)
                    pick.owner != a.name -> "Отдать ${a.name}"
                    else -> Verdict.EQUIP.displayName
                }
                val foreign = pick.owner != a.name && pick.place != ReviewPlace.STASH
                val verdict = if (foreign) Verdict.GIVE else Verdict.EQUIP
                val why = buildString {
                    append(opened(pick))
                    if (placeholder) append("Слот пуст, своего сета нет — подойдёт как затычка. ")
                    append(compare(a, pick, before))
                    if (before != null && pick.owner == a.name) append(" Прежняя вещь уходит в рюкзак.")
                    append(space(a, pick))
                }
                put(pick, verdict, action, a, before, why)
                reviewBeside(slot, pool, pick, before)
                return
            }
            reviewRest(pool, emptySet())
        }

        /**
         * Остальные вещи слота, пока [pick] ещё не надет. Остаются только советы,
         * которые не зависят от замены: решение одинаково до и после неё.
         */
        fun reviewBeside(slot: Slot, pool: List<ReviewItem>, pick: ReviewItem, before: ReviewItem?) {
            val head = LinkedHashMap(out)
            val waited = waiting.size
            fun trial(worn: ReviewItem?): Pair<Map<Int, ReviewAdvice>, List<String>> {
                if (worn == null) a.slots.remove(slot) else a.slots[slot] = worn
                reviewRest(pool, setOf(pick.id))
                val added = out.filterKeys { it !in head }
                val more = waiting.drop(waited)
                out.clear(); out.putAll(head)
                while (waiting.size > waited) waiting.removeAt(waiting.lastIndex)
                return added to more
            }
            val (later, laterWaiting) = trial(pick)
            val (now, nowWaiting) = trial(before)
            waiting += nowWaiting.filter { it in laterWaiting }
            for (item in pool) {
                if (item === pick) continue
                val x = now[item.id]
                val y = later[item.id]
                if (x == null && y == null) continue
                if (x != null && y != null && x.verdict == y.verdict && x.action == y.action && x.whom == y.whom) {
                    out[item.id] = x
                } else if (item.owner == a.name) {
                    deferred += instanceOf(item)
                }
            }
        }

        fun reviewRest(pool: List<ReviewItem>, skip: Set<Int>) {
            val taken = HashSet(skip)
            val mine = pool.filter { it.owner == a.name }

            // 2. Вырост и нехватка характеристик у A.
            val pending = pool.filter { it.id !in taken && own(a, it) && future(a, it) }.filter {
                val f = fit(a, it)
                (f.access == Access.GROW_LEVEL || f.access == Access.BLOCKED_STATS) &&
                    (it.owner == a.name || it.place == ReviewPlace.STASH || growthClaimable(it)) &&
                    !betterForOther(it)
            }
            reviewPending(pending, taken)

            // 3. Остальное у A.
            for (item in mine) {
                if (item.id in taken) continue
                out[item.id] = leftoverAdvice(item, prefix = "")
            }
        }

        /**
         * Строки тайника, которые обзор слота не забрал как апгрейд или вырост.
         * Если вещь никому больше не нужна — продать или разобрать.
         */
        fun reviewStashLeftovers() {
            for (item in gearItems) {
                if (item.place != ReviewPlace.STASH || item.slot !in scope) continue
                if (item.id in out || instanceOf(item) in deferred) continue
                if (stashStillNeeded(item)) continue
                out[item.id] = leftoverAdvice(item, prefix = "В тайнике. ")
            }
        }

        fun stashStillNeeded(item: ReviewItem): Boolean {
            if (item.requirements == null) return true
            return heroes.any { h ->
                if (!own(h, item) || dominatedOnAccount(h, item)) return@any false
                val access = fit(h, item).access
                when (access) {
                    Access.READY -> future(h, item) || upgrade(h, item)
                    Access.GROW_LEVEL, Access.BLOCKED_STATS -> future(h, item)
                    Access.UNKNOWN -> future(h, item)
                    else -> false
                }
            }
        }

        /** Лучший аналог того же слота и типа на аккаунте уже не хуже этой вещи. */
        fun dominatedOnAccount(h: Hero, item: ReviewItem): Boolean {
            val type = ItemType.key(item.name)
            return gearItems.any { peer ->
                if (peer.id == item.id || peer.slot != item.slot) return@any false
                val peerType = ItemType.key(peer.name)
                if (type != null && peerType != null && !ItemType.same(type, peerType)) return@any false
                if (!own(h, peer)) return@any false
                val compared = scores(h, item, peer)
                compared.peer >= compared.candidate &&
                    peer.item.gemSockets.empty >= item.item.gemSockets.empty
            }
        }

        /** Можно ли отдать вещь A, если её хочет кто-то ещё. */
        fun claimable(item: ReviewItem): Boolean {
            val r = recipient(item)
            if (r != null && r !== a) return false
            val owner = hero(item.owner)
            if (owner != null && owner !== a && fit(owner, item).access != Access.READY && needs(owner, item)) {
                val gainA = scores(a, item).delta
                val gainB = scores(owner, item).delta
                if (gainA <= gainB + CLOSE) {
                    dispute(item, owner, gainA, gainB)
                    return false
                }
            }
            return true
        }

        fun dispute(item: ReviewItem, owner: Hero, gainA: Int, gainB: Int) {
            if (item.id in out) return
            put(item, Verdict.KEEP, "Оставить у ${owner.name}", owner, owner.slots[item.slot],
                "Спорная вещь: прирост у ${a.name} +$gainA, у ${owner.name} +$gainB. Выгода близкая, вещь остаётся у владельца.",
                warning = true)
        }

        fun growthClaimable(item: ReviewItem): Boolean {
            val owner = hero(item.owner) ?: return true
            return !needs(owner, item)
        }

        /** Вещь из чужого рюкзака или тайника, которую другой персонаж может надеть сейчас. */
        fun betterForOther(item: ReviewItem): Boolean {
            return recipient(item)?.let { it !== a } ?: false
        }

        fun reviewPending(pending: List<ReviewItem>, taken: MutableSet<Int>) {
            if (pending.isEmpty()) return
            val blocked = pending.filter { fit(a, it).access == Access.BLOCKED_STATS }
            val grow = pending.filter { fit(a, it).access == Access.GROW_LEVEL }
            val near = grow.filter { fit(a, it).gap <= GearAdvisor.GROWTH_BACKPACK_MAX_SHORTFALL }
            val far = grow - near.toSet()

            for (item in far) {
                taken += item.id
                val f = fit(a, item)
                if (item.owner == a.name) {
                    put(item, Verdict.STASH, Verdict.STASH.displayName, a, a.slots[item.slot],
                        "На вырост: до уровня ${item.requirements?.level} не хватает ${f.gap}. " +
                            "Рюкзак пока не занимать.${statNote(f)} ${compare(a, item, a.slots[item.slot])}")
                } else {
                    waiting += "${item.label} (${item.location}): ${f.label()}"
                }
            }

            val growKeep = near.minWithOrNull(compareBy<ReviewItem> { it.requirements?.level ?: 0 }
                .thenByDescending { scores(a, it).delta })
            val blockKeep = blocked.minWithOrNull(compareBy<ReviewItem> { fit(a, it).statGap }
                .thenByDescending { scores(a, it).delta })

            for (item in near) {
                taken += item.id
                val f = fit(a, item)
                val keep = growKeep!!
                val level = item.requirements?.level
                val keepLevel = keep.requirements?.level
                when {
                    item === keep && blockKeep != null && blockKeep.owner == a.name -> {
                        if (item.owner == a.name) {
                            put(item, Verdict.STASH, Verdict.STASH.displayName, a, a.slots[item.slot],
                                "На вырост: до уровня $level не хватает ${f.gap}. В рюкзаке остаётся более близкая " +
                                    "${blockKeep.label}, эта вещь ждёт в тайнике.${statNote(f)}")
                        } else {
                            waiting += "${item.label} (${item.location}): ${f.label()}"
                        }
                    }
                    item === keep -> hold(item, "На вырост: до уровня $level не хватает ${f.gap}.${statNote(f)}" +
                        (if (near.size > 1) " В рюкзаке остаётся вырост с меньшим уровнем ($level)." else ""))
                    level == keepLevel -> {
                        if (item.owner == a.name) {
                            val other = heroes.firstOrNull { it !== a && needs(it, item) }
                            val why = "Тот же уровень $level, что у ${keep.label}, но слабее. "
                            if (other != null) {
                                put(item, Verdict.STASH, Verdict.STASH.displayName, other, other.slots[item.slot],
                                    why + "Ещё пригодится ${other.name}.")
                            } else {
                                out[item.id] = dispose(item, why)
                            }
                        }
                    }
                    item.owner == a.name -> put(item, Verdict.STASH, Verdict.STASH.displayName, a, a.slots[item.slot],
                        "Два выроста одного слота: в рюкзаке остаётся ${keep.label} (ур. $keepLevel), " +
                            "эта вещь (ур. $level) уходит в тайник.${statNote(f)}")
                    else -> waiting += "${item.label} (${item.location}): ${f.label()}"
                }
            }

            for (item in blocked) {
                taken += item.id
                val f = fit(a, item)
                val keep = blockKeep!!
                when {
                    item.place == ReviewPlace.STASH || item.owner != a.name ->
                        waiting += "${item.label} (${item.location}): ${f.label()}"
                    item === keep -> hold(item, "Уровень подходит, но не хватает характеристик: ${f.missingText()}. " +
                        "Свой сет, вещь станет апгрейдом.")
                    else -> put(item, Verdict.STASH, Verdict.STASH.displayName, a, a.slots[item.slot],
                        "Не хватает характеристик: ${f.missingText()}. Ближе по требованиям ${keep.label} " +
                            "(${fit(a, keep).missingText()}), эта вещь ждёт в тайнике.")
                }
            }
        }

        fun hold(item: ReviewItem, why: String) {
            val text = "$why ${compare(a, item, a.slots[item.slot])}"
            when {
                item.owner == a.name -> {
                    put(item, Verdict.KEEP, Verdict.KEEP.displayName, a, a.slots[item.slot], text)
                    waiting += "${item.label}: ${fit(a, item).label()}"
                }
                item.place == ReviewPlace.STASH -> put(item, Verdict.KEEP, takeAction(a.name), a,
                    a.slots[item.slot], text + space(a, item), warning = true)
                else -> put(item, Verdict.GIVE, "Отдать ${a.name}", a, a.slots[item.slot], text + space(a, item))
            }
        }

        fun statNote(f: Fit): String =
            if (f.missing.isEmpty()) "" else " После уровня ещё понадобится: ${f.missingText()}."

        fun leftoverAdvice(item: ReviewItem, prefix: String): ReviewAdvice {
            val f = fit(a, item)
            if (item.place == ReviewPlace.STASH && item.requirements != null && !stashStillNeeded(item)) {
                return stashDispose(item, prefix + "Никому не апгрейд и не вырост. ")
            }
            if (item.requirements == null) {
                return make(item, Verdict.KEEP, "Проверить требования", null, null,
                    prefix + "Требования неизвестны: в строке их нет и подходящий вариант в заметке предмета не найден. " +
                        "Не надевать и не продавать автоматически.", warning = true)
            }
            val r = recipient(item)
            if (r != null && r !== a) {
                return make(item, Verdict.GIVE, "Отдать ${r.name}", r, r.slots[item.slot],
                    prefix + "${a.name} она не нужна, а ${r.name} улучшит слот. ${compare(r, item, r.slots[item.slot])}" +
                        space(r, item))
            }
            val unknown = heroes.firstOrNull { own(it, item) && fit(it, item).access == Access.UNKNOWN && future(it, item) }
            if (unknown != null) {
                return make(item, Verdict.KEEP, "Проверить данные", unknown, unknown.slots[item.slot],
                    prefix + "${unknown.name}: ${fit(unknown, item).note}. Не надевать и не продавать, пока данные не заполнены.",
                    warning = true)
            }
            if (own(a, item) && f.access == Access.READY && future(a, item)) {
                waiting += "${item.label}: небольшое улучшение"
                return make(item, Verdict.KEEP, Verdict.KEEP.displayName, a, a.slots[item.slot],
                    prefix + "Небольшое улучшение. ${compare(a, item, a.slots[item.slot])}")
            }
            val reserve = heroes.filter { it !== a && needs(it, item) }.maxByOrNull { scores(it, item).delta }
            if (reserve != null) {
                return make(item, Verdict.STASH, Verdict.STASH.displayName, reserve, reserve.slots[item.slot],
                    prefix + "Запас для ${reserve.name}: ${fit(reserve, item).label()}. " +
                        compare(reserve, item, reserve.slots[item.slot]))
            }
            if (item.place == ReviewPlace.STASH) {
                return stashDispose(item, prefix + "Никому не апгрейд и не вырост. ")
            }
            return dispose(item, prefix + "Никому не апгрейд и не вырост. ")
        }

        fun stashDispose(item: ReviewItem, prefix: String): ReviewAdvice {
            val d = gear.reviewDisassemble(item.item, context)
            if (d != null) {
                val missing = if (d.why.contains("нет чертежа")) {
                    " После разбора в игре нужны скрины «Чертёж» и «Магические свойства»."
                } else {
                    ""
                }
                return make(item, Verdict.DISASSEMBLE, Verdict.DISASSEMBLE.displayName, null, a.slots[item.slot],
                    prefix + d.why + missing)
            }
            val seller = sellerForStash()
            return make(
                item,
                Verdict.SELL,
                takeAction(seller.name),
                seller,
                seller.slots[item.slot],
                prefix + "Сначала достать в рюкзак ${seller.name}, затем продать.",
            )
        }

        fun sellerForStash(): Hero {
            fun free(h: Hero) = h.card.equipped.size + h.card.backpack.size < CAPACITY
            if (free(a)) return a
            return heroes.firstOrNull(::free) ?: a
        }

        fun dispose(item: ReviewItem, prefix: String): ReviewAdvice {
            val d = gear.reviewDisassemble(item.item, context)
            if (d != null) {
                val missing = if (d.why.contains("нет чертежа")) " После разбора в игре нужны скрины «Чертёж» и «Магические свойства»." else ""
                return make(item, Verdict.DISASSEMBLE, Verdict.DISASSEMBLE.displayName, null, a.slots[item.slot],
                    prefix + d.why + missing)
            }
            return make(item, Verdict.SELL, Verdict.SELL.displayName, null, a.slots[item.slot],
                prefix + "Продать из рюкзака.")
        }

        fun opened(item: ReviewItem): String {
            val was = access(old, item)
            if (was.access == Access.READY) return ""
            val parts = ArrayList<String>()
            if (was.gap > 0) parts += "уровень ${card.level} достиг ${item.requirements?.level}"
            for ((s, need, _) in was.missing) parts += "$s ${card.stats.totalOrBase(s)} достигла $need"
            return if (parts.isEmpty()) "" else "Теперь доступно: ${parts.joinToString(", ")}. "
        }

        fun compare(h: Hero, item: ReviewItem, peer: ReviewItem?): String {
            if (peer == null) return "Слот пуст."
            val s = scores(h, item, peer)
            val stats = StatBlend.formatCompare(item.item.stats, peer.item.stats, h.profile, peer.name)
            val sockets = item.item.gemSockets.empty
            return buildString {
                append("Оценка ${s.candidate} против ${s.peer}.")
                if (stats.isNotEmpty()) append(" $stats")
                if (sockets > 0) append(" Пустых ячеек ◆: $sockets.")
            }
        }

        fun space(h: Hero, item: ReviewItem): String {
            if (item.owner == h.name) return ""
            val used = h.card.equipped.size + h.card.backpack.size
            return if (used >= CAPACITY) " Инвентарь ${h.name} заполнен ($used/$CAPACITY): сначала освободите место." else ""
        }

        fun put(item: ReviewItem, verdict: Verdict, action: String, h: Hero?, current: ReviewItem?, why: String,
                warning: Boolean = false) {
            out[item.id] = make(item, verdict, action, h, current, why, warning)
        }

        fun make(item: ReviewItem, verdict: Verdict, action: String, h: Hero?, current: ReviewItem?, why: String,
                 warning: Boolean = false): ReviewAdvice {
            val who = h ?: a
            return ReviewAdvice(
                verdict = verdict,
                action = action,
                item = item.label,
                whom = h?.label,
                slot = item.flask?.kind?.label ?: ReviewItems.slotLabel(item.slot),
                where = item.location,
                current = current?.label ?: if (h != null) "пусто" else null,
                access = fit(who, item).label(),
                why = why.trim(),
                warning = warning,
                move = moveFor(item, verdict, action, h),
                instance = instanceOf(item),
            )
        }

        fun instanceOf(item: ReviewItem): String =
            item.ref?.let { "${it.key}#${item.id}" } ?: "${item.label}|${item.location}"

        fun moveFor(item: ReviewItem, verdict: Verdict, action: String, h: Hero?): Move? {
            if (item.flask != null) return null
            val ref = item.ref ?: return null
            val target = h?.card?.notePath
            return when {
                action == "Снять" -> Move(MoveKind.UNEQUIP, ref)
                verdict == Verdict.EQUIP && item.place == ReviewPlace.STASH -> Move(MoveKind.TAKE, ref, target)
                action.startsWith(TAKE_PREFIX) -> Move(MoveKind.TAKE, ref, target)
                verdict == Verdict.EQUIP -> Move(MoveKind.EQUIP, ref, target)
                verdict == Verdict.GIVE -> Move(MoveKind.GIVE, ref, target)
                verdict == Verdict.STASH -> Move(MoveKind.STASH, ref)
                verdict == Verdict.SELL && item.place == ReviewPlace.STASH ->
                    Move(MoveKind.TAKE, ref, (h ?: a).card.notePath)
                verdict == Verdict.SELL -> Move(MoveKind.SELL, ref, a.card.notePath)
                else -> null
            }
        }

        // Флаконы

        fun flaskScore(item: ReviewItem): Double {
            val per = item.flask?.perTen
            val ladder = item.item.quality.rank.coerceAtLeast(0) * 10 + item.item.rank.level
            return if (per != null) per * 1000 + ladder else ladder.toDouble()
        }

        fun flaskBetter(x: ReviewItem, y: ReviewItem?): Boolean {
            if (y == null) return true
            val px = x.flask?.perTen
            val py = y.flask?.perTen
            if (px != null && py != null && px != py) return px > py
            val qx = x.item.quality.rank * 10 + x.item.rank.level
            val qy = y.item.quality.rank * 10 + y.item.rank.level
            if (qx != qy) return qx > qy
            val cx = powder(x)
            val cy = powder(y)
            return cx != null && cy != null && cx < cy
        }

        fun powder(item: ReviewItem): Int? = item.requirements?.base?.let { it.healthPowder ?: it.manaPowder }

        fun flaskText(item: ReviewItem?): String {
            if (item == null) return "пусто"
            val per = item.flask?.perTen?.roundToInt()
            val p = powder(item)
            return listOfNotNull(item.qualityLabel.ifEmpty { null }, per?.let { "$it за 10 с" }, p?.let { "порошок $it" })
                .joinToString(", ")
        }

        fun reviewFlasks(kind: FlaskKind, list: List<ReviewItem>) {
            if (list.isEmpty()) return
            val worn = HashMap<String, ReviewItem>()
            for (f in list) if (f.place == ReviewPlace.EQUIPPED && f.owner != null) worn.putIfAbsent(f.owner, f)
            fun caster(h: Hero) = h.klass == "Маг" || h.klass == "Жрец"
            fun relevant(h: Hero) = kind == FlaskKind.HEALTH || caster(h) || h.name in worn
            val users = heroes.filter { relevant(it) }
            val pool = list.filter { it.place != ReviewPlace.EQUIPPED }
                .sortedWith(compareByDescending<ReviewItem> { flaskScore(it) }.thenBy { powder(it) ?: Int.MAX_VALUE })
            val done = HashSet<Int>()
            val equippedNow = HashSet<String>()

            for (f in pool) {
                val takers = users.filter { h ->
                    h.name !in equippedNow && fit(h, f).access == Access.READY && flaskBetter(f, worn[h.name])
                }
                if (takers.isEmpty()) continue
                val to = takers.sortedWith(
                    compareByDescending<Hero> { kind == FlaskKind.MANA && caster(it) }
                        .thenByDescending { h -> (f.flask?.perTen ?: 0.0) - (worn[h.name]?.flask?.perTen ?: 0.0) }
                        .thenByDescending { it === a },
                ).first()
                val involvesA = to === a || f.owner == a.name
                val prev = worn[to.name]
                if (involvesA) {
                    val (verdict, action) = when {
                        f.owner == to.name -> Verdict.EQUIP to Verdict.EQUIP.displayName
                        f.place == ReviewPlace.STASH -> Verdict.EQUIP to "Достать из тайника и надеть"
                        else -> Verdict.GIVE to "Отдать ${to.name}"
                    }
                    val why = opened(f).takeIf { to === a }.orEmpty() +
                        "${flaskText(f)} против ${flaskText(prev)}." + space(to, f)
                    put(f, verdict, action, to, prev, why)
                }
                worn[to.name] = f
                equippedNow += to.name
                done += f.id
            }

            val mine = pool.filter { it.owner == a.name && it.id !in done }
            val growA = pool.filter { it.id !in done && (it.owner == a.name || it.place == ReviewPlace.STASH) &&
                relevant(a) && fit(a, it).access == Access.GROW_LEVEL && flaskBetter(it, worn[a.name]) }
            val keep = growA.minWithOrNull(compareBy<ReviewItem> { it.requirements?.level ?: 0 }
                .thenByDescending { flaskScore(it) })
            if (keep != null) {
                done += keep.id
                val why = "На вырост: нужен уровень ${keep.requirements?.level}. ${flaskText(keep)} против ${flaskText(worn[a.name])}."
                if (keep.owner == a.name) {
                    put(keep, Verdict.KEEP, Verdict.KEEP.displayName, a, worn[a.name], why)
                    waiting += "${keep.label}: ${fit(a, keep).label()}"
                } else {
                    waiting += "${keep.label} (тайник): ${fit(a, keep).label()}"
                }
            }
            for (f in mine) {
                if (f.id in done) continue
                if (f.requirements == null || users.any { fit(it, f).access == Access.UNKNOWN && flaskBetter(f, worn[it.name]) }) {
                    put(f, Verdict.KEEP, "Проверить требования", null, worn[a.name],
                        "Требования флакона или уровень персонажа неизвестны. Не продавать автоматически.", warning = true)
                    continue
                }
                if (f in growA && keep != null && (f.requirements.level ?: 0) > (keep.requirements?.level ?: 0)) {
                    put(f, Verdict.STASH, Verdict.STASH.displayName, a, worn[a.name],
                        "Дальний вырост: в рюкзаке остаётся ${keep.label} (ур. ${keep.requirements?.level}), " +
                            "этот (ур. ${f.requirements.level}) уходит в тайник.")
                    continue
                }
                val other = users.firstOrNull { flaskBetter(f, worn[it.name]) && fit(it, f).access != Access.BLOCKED_CLASS &&
                    !(it === a && f in growA) }
                if (other != null) {
                    put(f, Verdict.STASH, Verdict.STASH.displayName, other, worn[other.name],
                        "Запас для ${other.name}: ${flaskText(f)} против ${flaskText(worn[other.name])}.")
                    continue
                }
                put(f, Verdict.SELL, Verdict.SELL.displayName, null, worn[a.name],
                    "У всех, кому нужен этот флакон, аналог не хуже. Продать из рюкзака.")
            }
        }
    }

    private fun access(card: CharacterCard, item: ReviewItem): Fit = access(card, item.requirements, item.flask != null)

    private fun access(card: CharacterCard, requirements: ReviewRequirements?, flask: Boolean): Fit {
        val req = requirements ?: return Fit(Access.UNKNOWN, note = "требования неизвестны")
        if (req.base.classes.isNotEmpty() && !LigmarClassMatcher.characterMatches(req.base.classes, card)) {
            return Fit(Access.BLOCKED_CLASS)
        }
        val level = card.level
        if (req.level != null && level == null) return Fit(Access.UNKNOWN, note = "уровень не заполнен")
        val world = req.base.world
        if (world != null && world.level > 1) {
            if (level == null) return Fit(Access.UNKNOWN, note = "уровень не заполнен")
            val approx = ((level - 1) / 10 + 1).coerceIn(1, 8)
            if (approx < world.level) return Fit(Access.BLOCKED_WORLD, note = "нужен мир ${world.label}")
        }
        val missing = ArrayList<Triple<String, Int, Int>>()
        var unknown = false
        if (!flask) {
            for ((stat, need) in req.stats()) {
                val line = card.stats.byName(stat)
                val have = if (line?.base == null && line?.total == null) null else card.stats.totalOrBase(stat)
                if (have == null) unknown = true
                else if (have < need) missing += Triple(stat, need, have)
            }
        }
        val gap = if (req.level != null && level != null) (req.level!! - level).coerceAtLeast(0) else 0
        if (unknown) return Fit(Access.UNKNOWN, gap, missing, "статы не заполнены")
        return when {
            gap > 0 -> Fit(Access.GROW_LEVEL, gap, missing)
            missing.isNotEmpty() -> Fit(Access.BLOCKED_STATS, 0, missing)
            else -> Fit(Access.READY)
        }
    }

    private fun ownLine(card: CharacterCard, profile: AdviceProfile): GearSetFit.ArmorLine? {
        if (profile.preferredArmor.any { it.startsWith("лат") }) return GearSetFit.ArmorLine.HEAVY
        if (profile.preferredArmor.any { it.startsWith("волшеб") }) return GearSetFit.ArmorLine.MAGIC
        val text = ReviewItems.fold(listOfNotNull(card.recommendedBuild, card.descriptionExcerpt).joinToString(" "))
        val described = when {
            Regex("""(латн|тяжел)\p{L}*\s+сет""").containsMatchIn(text) -> GearSetFit.ArmorLine.HEAVY
            Regex("""(кожан|легк)\p{L}*\s+сет""").containsMatchIn(text) -> GearSetFit.ArmorLine.LIGHT
            Regex("""волшебн\p{L}*\s+сет""").containsMatchIn(text) -> GearSetFit.ArmorLine.MAGIC
            else -> null
        }
        return described ?: when (LigmarClassMatcher.characterClass(card)) {
            "Воин", "Страж" -> GearSetFit.ArmorLine.HEAVY
            "Лучник", "Убийца" -> GearSetFit.ArmorLine.LIGHT
            "Маг", "Жрец" -> GearSetFit.ArmorLine.MAGIC
            else -> null
        }
    }

    private fun ownSet(h: Hero, item: ReviewItem): Boolean {
        val line = GearSetFit.lineOf(item.name) ?: return true
        return when (item.slot) {
            Slot.HELMET, Slot.ARMOR, Slot.GLOVES, Slot.PANTS, Slot.BOOTS -> h.line == null || line == h.line
            Slot.BELT -> {
                val name = ReviewItems.fold(item.name)
                val preferred = h.profile.preferredBelt.map { ReviewItems.fold(it) }.filter { it != "пояс" }
                val worn = h.card.equipped.firstOrNull { it.slot == Slot.BELT }?.name
                preferred.any { name.contains(it) } || line == h.line ||
                    (worn != null && GearSetFit.lineOf(worn) == line)
            }
            else -> true
        }
    }

    private fun keepBetterStashAdvice(prev: ReviewAdvice?, next: ReviewAdvice): ReviewAdvice {
        if (prev == null) return next
        fun useful(a: ReviewAdvice): Boolean =
            a.verdict == Verdict.EQUIP || a.verdict == Verdict.GIVE ||
                (a.verdict == Verdict.KEEP && a.warning) ||
                (a.action.startsWith("Достать") && a.verdict != Verdict.SELL)
        if (useful(prev) && (next.verdict == Verdict.SELL || next.verdict == Verdict.DISASSEMBLE)) return prev
        if (useful(next) && (prev.verdict == Verdict.SELL || prev.verdict == Verdict.DISASSEMBLE)) return next
        if (prev.verdict == Verdict.DISASSEMBLE && next.verdict == Verdict.SELL) return prev
        if (next.verdict == Verdict.DISASSEMBLE && prev.verdict == Verdict.SELL) return next
        return if (order(next) < order(prev)) next else prev
    }

    private fun order(a: ReviewAdvice): Int = when {
        a.action == "Снять" -> 0
        a.verdict == Verdict.EQUIP -> 1
        a.verdict == Verdict.GIVE -> 2
        a.verdict == Verdict.DISASSEMBLE -> 3
        a.verdict == Verdict.SELL -> 4
        a.verdict == Verdict.STASH -> 5
        a.warning -> 6
        else -> 7
    }

    companion object {
        /** null, если вещь можно надеть сейчас; иначе причина отказа. */
        internal fun equipProblem(card: CharacterCard, requirements: ReviewRequirements?): String? {
            val fit = StatsChangeAdvisor().access(card, requirements, false)
            return if (fit.access == Access.READY) null else fit.label()
        }


        private const val TAKE_PREFIX = "Достать из тайника в рюкзак"

        private fun takeAction(name: String) = "$TAKE_PREFIX $name"

        /**
         * Сохранённый до v0.1.94 список: убирает советы, ждущие замены, и оставляет
         * в составных советах экипировки только первый шаг.
         */
        fun withoutChains(review: StatsReview): StatsReview {
            val kept = review.advice.filterNot { a ->
                a.move?.afterReplacement == true || (a.where.startsWith("надето:") && a.why.startsWith("После замены на "))
            }.map { a ->
                val m = a.move ?: return@map a
                val why = a.why.replace(Regex("""\s*Сначала достать в рюкзак .*?, затем надеть\."""), "")
                when {
                    m.kind == MoveKind.EQUIP && m.item.place == Place.STASH -> a.copy(
                        action = takeAction(a.whom?.substringBefore(" (ур. ").orEmpty()),
                        why = why.removeSuffix(" Прежняя вещь уходит в рюкзак."),
                        move = m.copy(kind = MoveKind.TAKE),
                    )
                    m.kind == MoveKind.GIVE && m.thenEquip -> a.copy(
                        action = a.action.removeSuffix(" и надеть"),
                        why = why.removeSuffix(" Прежняя вещь уходит в рюкзак."),
                        move = m.copy(thenEquip = false),
                    )
                    m.kind == MoveKind.UNEQUIP && why.contains("Снять в рюкзак.") ->
                        a.copy(why = why.substringBefore("Снять в рюкзак.") + "Снять в рюкзак.")
                    else -> a
                }
            }
            // Охват старого списка не сохранён: пересматриваем слоты всех его советов.
            val slots = review.advice.mapNotNull { a -> ReviewItems.GEAR_SLOTS.firstOrNull { ReviewItems.slotLabel(it) == a.slot } }
            return review.copy(advice = kept, followUp = ReviewFollowUp(slots.toSet()))
        }

        /** Сохранённый список: один совет, по возможности без упора в заполненный инвентарь. */
        fun restored(review: StatsReview): StatsReview = review.singleStep { moves ->
            moves.firstOrNull { m -> review.advice.none { it.move == m && it.why.contains("сначала освободите место") } }
        }

        val STATS = listOf("Сила", "Ловкость", "Живучесть", "Интеллект")
        const val CLOSE = 15
        const val CAPACITY = 40
    }
}
