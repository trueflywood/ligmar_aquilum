package com.trueflywood.ligmaraquilum.ligmar.advice

import com.trueflywood.ligmaraquilum.ligmar.inventory.ItemRef
import com.trueflywood.ligmaraquilum.ligmar.inventory.Move
import com.trueflywood.ligmaraquilum.ligmar.inventory.MoveKind
import com.trueflywood.ligmaraquilum.ligmar.inventory.Place
import com.trueflywood.ligmaraquilum.ligmar.inventory.ReviewScope
import com.trueflywood.ligmaraquilum.ligmar.model.CharacterCard
import com.trueflywood.ligmaraquilum.ligmar.model.ItemRank
import com.trueflywood.ligmaraquilum.ligmar.model.Slot
import com.trueflywood.ligmaraquilum.ligmar.model.Stash
import com.trueflywood.ligmaraquilum.ligmar.parse.CharacterCardParser
import com.trueflywood.ligmaraquilum.ligmar.parse.StashParser
import com.trueflywood.ligmaraquilum.ligmar.vision.FixtureImages
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StatsChangeAdvisorTest {
    private val advisor = StatsChangeAdvisor()

    private data class Row(val name: String, val quality: String, val params: String, val req: String = "")

    private fun card(
        name: String,
        level: Int,
        str: Int = 20,
        agi: Int = 20,
        vit: Int = 20,
        int: Int = 5,
        worn: Map<String, Row> = emptyMap(),
        pack: List<Row> = emptyList(),
        bonus: Int = 0,
    ): CharacterCard {
        val md = buildString {
            appendLine("# Текущее состояние")
            appendLine("## Уровень: $level")
            appendLine("## Характеристики")
            appendLine("| **Характеристика** | **Значение** | **Бонус от снаряжения** |")
            appendLine("| --- | --- | --- |")
            appendLine("| Сила | $str | $bonus |")
            appendLine("| Ловкость | $agi | 0 |")
            appendLine("| Живучесть | $vit | 0 |")
            appendLine("| Интеллект | $int | 0 |")
            appendLine("### Надетое")
            appendLine("| Слот | Предмет | Качество | Параметры |")
            appendLine("| --- | --- | --- | --- |")
            for ((slot, r) in worn) appendLine("| [[$slot]] | [[${r.name}]] | ${r.quality} | ${r.params} |")
            appendLine("## Рюкзак")
            appendLine("| Предмет | Качество | Параметры | Требования |")
            appendLine("| --- | --- | --- | --- |")
            for (r in pack) appendLine("| [[${r.name}]] | ${r.quality} | ${r.params} | ${r.req} |")
        }
        return CharacterCardParser.parse(md, "Ligmar Online/Персонажи/$name.md", name)
    }

    private fun stash(vararg rows: Row): Stash = StashParser.parse(
        "## Содержимое\n| Предмет | Качество | Параметры | Требования |\n| --- | --- | --- | --- |\n" +
            rows.joinToString("\n") { "| [[${it.name}]] | ${it.quality} | ${it.params} | ${it.req} |" },
        "Ligmar Online/Тайник.md",
    )

    private fun note(name: String, folder: String, vararg rows: Row) = PeerNoteTrace(
        place = "equipped",
        itemName = name,
        noteFound = true,
        notePath = "Ligmar Online/Предметы/$folder/$name.md",
        noteMarkdown = "# $name\n\n## Варианты\n| Качество | Параметры | Требования |\n| --- | --- | --- |\n" +
            rows.joinToString("\n") { "| ${it.quality} | ${it.params} | ${it.req} |" },
    )

    private fun before(level: Int, vararg stats: Pair<String, Int>) = StatsBefore(level, stats.toMap())

    private fun StatsReview.of(prefix: String): ReviewAdvice =
        advice.singleOrNull { it.item.startsWith(prefix) } ?: error("нет совета для $prefix:\n${format()}")

    @Test
    fun requirements_cell_is_parsed() {
        val r = ReviewRequirements.parse("Мир: I, Класс: Воин, Страж, Уровень: 14, Сила: 40, Ловкость: 11")!!
        assertEquals(ItemRank.I, r.base.world)
        assertEquals(listOf("Воин", "Страж"), r.base.classes)
        assertEquals(14, r.level)
        assertEquals(40, r.base.strength)
        assertEquals(11, r.base.agility)
        assertEquals(listOf("Воин", "Страж"), ReviewRequirements.parse("Уровень: 3, Класс: Воин/Страж")!!.base.classes)
        assertEquals(6, ReviewRequirements.parse("Мир: I, Уровень: 13, Порошок маны: 6")!!.base.manaPowder)
        assertNull(ReviewRequirements.parse("—"))
        assertEquals(Slot.WEAPON, ReviewItems.slotOf("Топор"))
        assertEquals(Slot.HELMET, ReviewItems.slotOf("Волшебный капюшон"))
        assertEquals(Slot.BELT, ReviewItems.slotOf("Тяжёлый ремень"))
        assertNull(ReviewItems.slotOf("Оберег здоровья"))
    }

    @Test
    fun guardian_blocked_by_strength_is_kept_and_then_equipped() {
        val md = FixtureImages.loadText("fixtures/ligmar/guardian.md")
        val now = CharacterCardParser.parse(md, "Ligmar Online/Персонажи/Страж.md", "Страж")
        val review = advisor.review("Страж", before(16, "Живучесть" to 49), AdviceContext(listOf(now)))!!
        val pants = review.of("Стальные брюки (Эпический III)")
        assertTrue(pants.why, pants.verdict == Verdict.KEEP || pants.verdict == Verdict.STASH)
        assertTrue(review.advice.none { it.item.startsWith("Стальные брюки") && it.verdict == Verdict.SELL })
        assertEquals(Verdict.KEEP, review.of("Топор (Обычный III)").verdict)
        assertEquals(Verdict.STASH, review.of("Тяжёлый шлем (Эпический IV)").verdict)
        assertEquals(Verdict.KEEP, review.of("Тяжёлые сапоги (Эпический II)").verdict)
        assertEquals(Verdict.STASH, review.of("Тяжёлые сапоги (Эпический III)").verdict)

        val stronger = CharacterCardParser.parse(md.replace("| Сила | 20 | 0 |", "| Сила | 40 | 0 |"),
            "Ligmar Online/Персонажи/Страж.md", "Страж")
        val after = advisor.review("Страж", before(16, "Сила" to 20), AdviceContext(listOf(stronger)))!!
        val equip = after.advice.single { it.verdict == Verdict.EQUIP && it.slot == "Ноги" }
        assertEquals("Стальные брюки (Эпический III)", equip.item)
        assertTrue(equip.why, equip.why.contains("Теперь доступно"))
        assertEquals(Verdict.EQUIP, after.of("Топор (Обычный III)").verdict)
        // Затычка чужого сета на ногах не мешает своим тяжёлым сапогам.
        assertEquals(Verdict.EQUIP, after.of("Тяжёлые сапоги (Эпический II)").verdict)
        assertTrue(after.advice.none { it.verdict == Verdict.SWAP })
    }

    @Test
    fun archer_near_growth_is_kept_and_equipped_after_level_up() {
        val worn = mapOf("Грудь" to Row("Лёгкая броня", "Эпический III", "Мощь: 80, Защита: 100, Сопротивление: 120"))
        val pack = listOf(Row("Лёгкая броня", "Эпический IV", "Мощь: 190, Защита: 160, Сопротивление: 200, ◆ ◆ Пустые ячейки",
            "Мир: I, Уровень: 21, Сила: 25, Ловкость: 26"))
        val r1 = advisor.review("Лучник", before(19), AdviceContext(listOf(card("Лучник", 20, 25, 63, worn = worn, pack = pack))))!!
        assertEquals(Verdict.KEEP, r1.of("Лёгкая броня (Эпический IV)").verdict)
        assertTrue(r1.format(), r1.format().contains(StatsReview.EMPTY))

        val old = note("Лёгкая броня", "Грудь", worn.getValue("Грудь").copy(req = "Уровень: 15"))
        val r2 = advisor.nextStep("Лучник", before(20), AdviceContext(listOf(card("Лучник", 21, 25, 63, worn = worn, pack = pack)),
            peerNoteTraces = listOf(old)))!!
        // Сначала только замена; судьба прежней вещи — после пересчёта.
        assertEquals(1, r2.advice.size)
        assertEquals(Verdict.EQUIP, r2.of("Лёгкая броня (Эпический IV)").verdict)

        val swapped = card("Лучник", 21, 25, 63, worn = mapOf("Грудь" to pack.single()),
            pack = listOf(worn.getValue("Грудь").copy(req = "Уровень: 15")))
        val r3 = advisor.nextStepAfterMove(ReviewScope(setOf(Slot.ARMOR), emptyMap()),
            AdviceContext(listOf(swapped), peerNoteTraces = listOf(old)), r2.followUp)
        assertEquals(Verdict.SELL, r3.advice.single().verdict)
        assertEquals("Лёгкая броня (Эпический III)", r3.advice.single().item)
    }

    @Test
    fun whole_list_shows_one_step_at_a_time() {
        val worn = mapOf(
            "Грудь" to Row("Лёгкая броня", "Обычный II", "Мощь: 8, Защита: 20"),
            "Руки" to Row("Лёгкие наручи", "Эпический III", "Мощь: 80, Защита: 100"),
        )
        val best = Row("Лёгкая броня", "Эпический III", "Мощь: 80, Защита: 100", "Уровень: 15")
        val junk = Row("Лёгкие наручи", "Обычный I", "Мощь: 1, Защита: 2", "Уровень: 1")
        val rags = worn.getValue("Грудь").copy(req = "Уровень: 5")
        fun ctx(w: Map<String, Row>, vararg pack: Row) =
            AdviceContext(listOf(card("Лучник", 20, worn = w, pack = pack.toList())))
        val start = ctx(worn, best, junk)
        assertEquals(2, advisor.review("Лучник", before(19), start)!!.advice.size)

        val first = advisor.nextStep("Лучник", before(19), start)!!
        assertEquals("Надеть", first.advice.single().action)
        assertEquals("Лёгкая броня (Эпический III)", first.advice.single().item)

        val swapped = worn + ("Грудь" to best)
        val second = advisor.nextStepAfterMove(ReviewScope(setOf(Slot.ARMOR), emptyMap()), ctx(swapped, junk, rags), first.followUp)
        assertEquals(Verdict.SELL, second.advice.single().verdict)
        val sold = second.advice.single().item
        val left = if (sold.startsWith("Лёгкие наручи")) rags else junk

        val third = advisor.nextStepAfterMove(ReviewScope(setOf(Slot.GLOVES), emptyMap()), ctx(swapped, left), second.followUp)
        assertEquals(Verdict.SELL, third.advice.single().verdict)
        assertEquals(left.name, third.advice.single().move!!.item.name)

        val done = advisor.nextStepAfterMove(ReviewScope(setOf(Slot.ARMOR), emptyMap()), ctx(swapped), third.followUp)
        assertTrue(done.advice.isEmpty())
    }

    @Test
    fun removal_comes_alone_and_replacement_follows() {
        val staff = Row("Посох", "Эпический III", "Мощь: 80, Маг. атака: 50", "Уровень: 20, Сила: 31")
        val spare = Row("Посох", "Обычный II", "Мощь: 8, Маг. атака: 10", "Уровень: 5")
        val ring = Row("Металлическое кольцо", "Редкий III", "Мощь: 50, Маг. атака: 10", "Уровень: 10, Сила: 31")
        val notes = listOf(note("Посох", "Оружие", staff), note("Металлическое кольцо", "Палец", ring))
        fun ctx(w: Map<String, Row>, vararg pack: Row) = AdviceContext(
            listOf(card("Маг", 24, 28, 8, int = 74, worn = w, pack = pack.toList())), peerNoteTraces = notes)

        val r = advisor.nextStep("Маг", before(24, "Сила" to 31), ctx(mapOf("Оружие" to staff, "Палец" to ring), spare))!!
        val weapon = r.advice.single()
        assertEquals("Снять", weapon.action)
        assertEquals("Оружие", weapon.slot)
        assertFalse(weapon.why, weapon.why.contains("Затем"))
        assertFalse(weapon.why, weapon.why.contains("Замена"))

        val next = advisor.nextStepAfterMove(ReviewScope(setOf(Slot.WEAPON), emptyMap()),
            ctx(mapOf("Палец" to ring), spare, staff), r.followUp)
        assertEquals("Снять", next.advice.single().action)
        assertEquals("Металлическое кольцо (Редкий III)", next.advice.single().item)

        val last = advisor.nextStepAfterMove(ReviewScope(setOf(Slot.RING), emptyMap()),
            ctx(emptyMap(), spare, staff, ring), next.followUp)
        assertEquals("Надеть", last.advice.single().action)
        assertEquals("Посох (Обычный II)", last.advice.single().item)
    }

    @Test
    fun blocked_or_manual_advice_yields_to_executable_one() {
        val worn = mapOf("Руки" to Row("Лёгкие наручи", "Легендарный IV", "Мощь: 300, Защита: 200"))
        val armor = Row("Лёгкая броня", "Эпический III", "Мощь: 80, Защита: 100", "Уровень: 15")
        val junk = Row("Лёгкие наручи", "Обычный I", "Мощь: 1, Защита: 2", "Уровень: 1")
        val scope = ReviewScope(setOf(Slot.ARMOR, Slot.GLOVES), emptyMap())

        val full = card("Лучник", 20, worn = worn, pack = listOf(junk)).copy(backpackUsed = 40, backpackCapacity = 40)
        val r = advisor.nextStepAfterMove(scope, AdviceContext(listOf(full), stash(armor)))
        assertEquals(Verdict.SELL, r.advice.single().verdict)

        val scrap = Row("Лёгкие наручи", "Эпический IV", "Мощь: 190, Защита: 100, +10 Сопротивление [5-20]", "Уровень: 20")
        val both = AdviceContext(listOf(card("Лучник", 22, worn = worn, pack = listOf(scrap, junk))))
        assertEquals(Verdict.DISASSEMBLE, advisor.reviewAfterMove(scope, both).advice.first().verdict)
        assertEquals(Verdict.SELL, advisor.nextStepAfterMove(scope, both).advice.single().verdict)

        val only = AdviceContext(listOf(card("Лучник", 22, worn = worn, pack = listOf(scrap, scrap.copy(params = "Мощь: 180, Защита: 90, +9 Сопротивление [5-20]")))))
        assertEquals(Verdict.DISASSEMBLE, advisor.nextStepAfterMove(scope, only).advice.single().verdict)
    }

    @Test
    fun saved_chain_is_cut_to_first_step() {
        val path = "Ligmar Online/Персонажи/Воин.md"
        val sword = ItemRef(
            Place.STASH, "Ligmar Online/Тайник.md", "Меч", "Редкий II", "")
        val fists = sword.copy(place = Place.EQUIPPED, path = path, name = "Кастеты")
        val take = ReviewAdvice(Verdict.EQUIP, "Достать из тайника и надеть", "Меч", "Воин (ур. 24)", "Оружие", "тайник",
            "Кастеты", "можно надеть", "Оценка 266 против 49. Сначала достать в рюкзак Воин, затем надеть. Прежняя вещь уходит в рюкзак.",
            move = Move(MoveKind.EQUIP, sword, path))
        val sell = ReviewAdvice(Verdict.SELL, "Продать", "Кастеты", null, "Оружие", "надето: Воин", "Меч", "можно надеть",
            "После замены на Меч вещь окажется в рюкзаке. Продать из рюкзака.",
            move = Move(MoveKind.SELL, fists, path, afterReplacement = true, replacement = sword))
        val cut = StatsChangeAdvisor.withoutChains(StatsReview("Оружие", emptyList(), listOf(take, sell), emptyList(), false))
        val only = cut.advice.single()
        assertEquals("Достать из тайника в рюкзак Воин", only.action)
        assertEquals("Оценка 266 против 49.", only.why)
        assertEquals(MoveKind.TAKE, only.move!!.kind)
    }

    @Test
    fun assassin_growth_mentions_missing_agility() {
        val worn = mapOf("Оружие" to Row("Кинжалы", "Редкий III", "Мощь: 50, Физ. атака: 40-60"))
        val pack = listOf(Row("Кинжалы", "Эпический IV", "Мощь: 200, Физ. атака: 90-130",
            "Мир: I, Класс: Убийца, Уровень: 24, Сила: 18, Ловкость: 79"))
        fun run(level: Int, agi: Int) = advisor.review("Убийца", before(level - 1),
            AdviceContext(listOf(card("Убийца", level, 27, agi, worn = worn, pack = pack))))!!.of("Кинжалы (Эпический IV)")
        val grow = run(22, 69)
        assertEquals(Verdict.KEEP, grow.verdict)
        assertTrue(grow.why, grow.why.contains("Ловкость 69 из 79"))
        val blocked = run(24, 69)
        assertEquals(Verdict.KEEP, blocked.verdict)
        assertTrue(blocked.access!!, blocked.access!!.contains("характеристик"))
        assertEquals(Verdict.EQUIP, run(24, 79).verdict)
    }

    @Test
    fun two_growth_items_keep_lower_level_in_backpack() {
        val worn = mapOf("Руки" to Row("Лёгкие наручи", "Обычный II", "Мощь: 8, Защита: 20"))
        val pack = listOf(
            Row("Лёгкие наручи", "Обычный III", "Мощь: 27, Защита: 40", "Уровень: 15"),
            Row("Лёгкие наручи", "Редкий III", "Мощь: 56, Защита: 60", "Уровень: 16"),
        )
        val r = advisor.review("Лучник", before(13), AdviceContext(listOf(card("Лучник", 14, worn = worn, pack = pack))))!!
        assertEquals(Verdict.KEEP, r.of("Лёгкие наручи (Обычный III)").verdict)
        assertEquals(Verdict.STASH, r.of("Лёгкие наручи (Редкий III)").verdict)
    }

    @Test
    fun stash_and_other_backpacks_are_reviewed() {
        val hood = Row("Лёгкое наголовье", "Эпический IV", "Мощь: 190, Уклонение: 60", "Мир: I, Уровень: 22, Сила: 29")
        val boots = Row("Лёгкие сапоги", "Эпический IV", "Мощь: 190, Уклонение: 60", "Мир: I, Уровень: 20, Сила: 29")
        val worn = mapOf(
            "Голова" to Row("Лёгкое наголовье", "Редкий III", "Мощь: 50, Уклонение: 20"),
            "Ступни" to Row("Лёгкие сапоги", "Редкий III", "Мощь: 50, Уклонение: 20"),
        )
        val warrior = card("Воин", 24, 74, 48, pack = listOf(boots))
        val assassin = card("Убийца", 22, 29, 69, worn = worn)
        val r = advisor.review("Убийца", before(22, "Сила" to 27), AdviceContext(listOf(assassin, warrior), stash(hood)))!!
        val take = r.of("Лёгкое наголовье (Эпический IV)")
        assertEquals("Достать из тайника в рюкзак Убийца", take.action)
        assertEquals(MoveKind.TAKE, take.move!!.kind)
        assertFalse(take.why, take.why.contains("затем"))
        val give = r.of("Лёгкие сапоги (Эпический IV)")
        assertEquals(Verdict.GIVE, give.verdict)
        assertEquals("Отдать Убийца", give.action)
        assertFalse(give.move!!.thenEquip)

        val first = advisor.nextStep("Убийца", before(22, "Сила" to 27), AdviceContext(listOf(assassin, warrior), stash(hood)))!!
        assertEquals(take, first.advice.single())
        val moved = card("Убийца", 22, 29, 69, worn = worn, pack = listOf(hood))
        val next = advisor.nextStepAfterMove(ReviewScope(setOf(Slot.HELMET), emptyMap()),
            AdviceContext(listOf(moved, warrior)), first.followUp).advice.single()
        assertEquals("Надеть", next.action)
        assertEquals("Лёгкое наголовье (Эпический IV)", next.item)
        val dressed = card("Убийца", 22, 29, 69, worn = worn + ("Голова" to hood))
        val third = advisor.nextStepAfterMove(ReviewScope(setOf(Slot.HELMET), emptyMap()),
            AdviceContext(listOf(dressed, warrior)), first.followUp).advice.single()
        assertEquals("Отдать Убийца", third.action)
    }

    @Test
    fun stat_drop_removes_worn_item() {
        val staff = Row("Посох", "Эпический III", "Мощь: 80, Маг. атака: 50", "Мир: I, Уровень: 20, Сила: 31")
        val mage = card("Маг", 24, 28, 8, int = 74, worn = mapOf("Оружие" to staff), bonus = 1)
        val r = advisor.review("Маг", before(24, "Сила" to 30),
            AdviceContext(listOf(mage), peerNoteTraces = listOf(note("Посох", "Оружие", staff))))!!
        val remove = r.of("Посох")
        assertEquals("Снять", remove.action)
        assertTrue(remove.why, remove.why.contains("Сила 29 из 31"))
    }

    @Test
    fun iv_disposal_follows_blueprint_rule() {
        val worn = mapOf("Руки" to Row("Лёгкие наручи", "Легендарный IV", "Мощь: 300, Защита: 200"))
        val item = Row("Лёгкие наручи", "Эпический IV", "Мощь: 190, Защита: 100, +10 Сопротивление [5-20], +2 Скрытность [1-3]",
            "Уровень: 20")
        val archer = card("Лучник", 22, worn = worn, pack = listOf(item))
        fun run(vararg bp: BlueprintRef) = advisor.review("Лучник", before(21),
            AdviceContext(listOf(archer), blueprints = bp.toList()))!!.of("Лёгкие наручи (Эпический IV)")
        val none = run()
        assertEquals(Verdict.DISASSEMBLE, none.verdict)
        assertTrue(none.why, none.why.contains("Магические свойства"))
        val bp = BlueprintRef("Чертёж: Лёгкие наручи", "x.md", recordedAffixes = listOf("Сопротивление", "Скрытность"))
        assertEquals(Verdict.SELL, run(bp).verdict)
        assertEquals(Verdict.DISASSEMBLE, run(bp.copy(recordedAffixes = listOf("Сопротивление"))).verdict)
    }

    @Test
    fun unknown_requirements_and_empty_stats_are_not_sold() {
        val item = Row("Лёгкая броня", "Эпический IV", "Мощь: 190, Защита: 100")
        val r = advisor.review("Лучник", before(19), AdviceContext(listOf(card("Лучник", 20, pack = listOf(item)))))!!
        assertEquals("Проверить требования", r.of("Лёгкая броня").action)

        val blank = card("Лучник", 20, pack = listOf(item.copy(req = "Уровень: 10, Сила: 35")))
            .copy(stats = com.trueflywood.ligmaraquilum.ligmar.model.Stats())
        val r2 = advisor.review("Лучник", before(19), AdviceContext(listOf(blank)))!!
        val a = r2.of("Лёгкая броня")
        assertEquals("Проверить данные", a.action)
        assertTrue(a.why, a.why.contains("статы не заполнены"))
    }

    @Test
    fun foreign_set_is_only_a_placeholder_for_empty_slot() {
        val heavy = Row("Тяжёлый шлем", "Редкий III", "Мощь: 56, Защита: 50", "Уровень: 10")
        val empty = advisor.review("Лучник", before(19), AdviceContext(listOf(card("Лучник", 20, pack = listOf(heavy)))))!!
        assertTrue(empty.of("Тяжёлый шлем").why.contains("затычка"))
        val filled = advisor.review("Лучник", before(19), AdviceContext(listOf(card("Лучник", 20,
            worn = mapOf("Голова" to Row("Лёгкое наголовье", "Обычный I", "Мощь: 1, Уклонение: 2")), pack = listOf(heavy)))))!!
        assertEquals(Verdict.SELL, filled.of("Тяжёлый шлем").verdict)
    }

    @Test
    fun flasks_are_reviewed_only_after_level_change() {
        val worn = mapOf("Флакон здоровья" to Row("Флакон здоровья", "Обычный III", "Мощь: 27, 160 здоровья за 10 с"))
        val better = Row("Флакон здоровья", "Эпический IV", "Мощь: 192, 405 здоровья за 10 с",
            "Мир: I, Уровень: 21, Порошок здоровья: 12")
        val archer = card("Лучник", 21, worn = worn)
        val ctx = AdviceContext(listOf(archer), stash(better))
        val level = advisor.review("Лучник", before(20), ctx)!!
        assertTrue(level.flasksReviewed)
        assertEquals("Достать из тайника и надеть", level.of("Флакон здоровья (Эпический IV)").action)

        val stat = advisor.review("Лучник", before(21, "Ловкость" to 19), ctx)!!
        assertFalse(stat.flasksReviewed)
        assertTrue(stat.advice.none { it.item.startsWith("Флакон") })
    }

    @Test
    fun flask_growth_keeps_nearest_and_stashes_farther() {
        val worn = mapOf("Флакон маны" to Row("Флакон маны", "Обычный III", "Мощь: 27, 160 маны за 10 с"))
        val pack = listOf(
            Row("Флакон маны", "Эпический III", "Мощь: 81, 240 маны за 10 с", "Уровень: 25"),
            Row("Флакон маны", "Эпический IV", "Мощь: 192, 405 маны за 10 с", "Уровень: 30"),
            Row("Флакон маны", "Обычный I", "Мощь: 1, 20 маны за 10 с", "Уровень: 1"),
        )
        val r = advisor.review("Маг", before(19), AdviceContext(listOf(card("Маг", 20, int = 60, worn = worn, pack = pack))))!!
        assertEquals(Verdict.KEEP, r.of("Флакон маны (Эпический III)").verdict)
        assertEquals(Verdict.STASH, r.of("Флакон маны (Эпический IV)").verdict)
        assertEquals(Verdict.SELL, r.of("Флакон маны (Обычный I)").verdict)
    }

    @Test
    fun stale_stash_headgear_is_taken_out_to_sell() {
        val worn = mapOf("Голова" to Row("Лёгкое наголовье", "Эпический II", "Мощь: 25, Уклонение: 14"))
        val stale = Row("Лёгкое наголовье", "Эпический I", "Мощь: 3, Уклонение: 6, ◆ ◆ ◆ Пустые ячейки",
            "Мир: I, Уровень: 1, Сила: 5")
        val better = Row("Лёгкое наголовье", "Эпический IV — сопротивление",
            "Мощь: 195, Уклонение: 36, ◆ ◆ ◆ Пустые ячейки", "Мир: I, Уровень: 22, Сила: 29")
        val archer = card("Лучник", 20, 25, 63, worn = worn)
        val assassin = card("Убийца", 22, 27, 69, worn = mapOf(
            "Голова" to Row("Лёгкое наголовье", "Эпический III", "Мощь: 80, Уклонение: 24")))
        val ctx = AdviceContext(listOf(archer, assassin), stash(stale, better))

        val review = advisor.review("Лучник", before(19), ctx)!!
        val sale = review.of("Лёгкое наголовье (Эпический I)")
        assertEquals(Verdict.SELL, sale.verdict)
        assertEquals("Достать из тайника в рюкзак Лучник", sale.action)
        assertEquals(MoveKind.TAKE, sale.move!!.kind)
        assertTrue(review.advice.none { it.item.startsWith("Лёгкое наголовье (Эпический IV") && it.verdict == Verdict.SELL })

        val afterWear = advisor.reviewAfterMove(
            ReviewScope(setOf(Slot.HELMET), emptyMap()),
            ctx,
        )
        val after = afterWear.of("Лёгкое наголовье (Эпический I)")
        assertEquals(Verdict.SELL, after.verdict)
        assertEquals(MoveKind.TAKE, after.move!!.kind)
    }

    @Test
    fun variant_requirements_come_from_matching_row() {
        val trace = note("Легкий пояс", "Пояс",
            Row("", "Редкий III", "Мощь: 56, Уклонение: 30", "Уровень: 15, Ловкость: 20"),
            Row("", "Редкий III", "Мощь: 54, Уклонение: 28", "Уровень: 15, Ловкость: 18"))
        val v = ReviewItems.NoteVariants(trace.noteMarkdown, trace.notePath!!)
        val q = com.trueflywood.ligmaraquilum.ligmar.model.ItemQuality.RARE
        assertEquals(18, v.requirementsFor(q, ItemRank.III, "Мощь: 54, Уклонение: 28", 54)!!.base.agility)
        assertNull(v.requirementsFor(q, ItemRank.III, "Мощь: 1", 1))
        assertNotNull(v.requirementsFor(q, ItemRank.III, "", 56))
    }
}
