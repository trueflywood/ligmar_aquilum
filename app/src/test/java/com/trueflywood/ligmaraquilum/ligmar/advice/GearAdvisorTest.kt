package com.trueflywood.ligmaraquilum.ligmar.advice

import com.trueflywood.ligmaraquilum.ligmar.advice.AdviceProfileId
import com.trueflywood.ligmaraquilum.ligmar.advice.ProfileSelection
import com.trueflywood.ligmaraquilum.ligmar.model.BackpackItem
import com.trueflywood.ligmaraquilum.ligmar.model.CharacterCard
import com.trueflywood.ligmaraquilum.ligmar.model.EquippedItem
import com.trueflywood.ligmaraquilum.ligmar.model.GemSockets
import com.trueflywood.ligmaraquilum.ligmar.model.ItemQuality
import com.trueflywood.ligmaraquilum.ligmar.model.ItemRank
import com.trueflywood.ligmaraquilum.ligmar.model.ParsedEffect
import com.trueflywood.ligmaraquilum.ligmar.model.ParsedItem
import com.trueflywood.ligmaraquilum.ligmar.model.ParsedRequirements
import com.trueflywood.ligmaraquilum.ligmar.model.ParsedStat
import com.trueflywood.ligmaraquilum.ligmar.model.Slot
import com.trueflywood.ligmaraquilum.ligmar.model.Stash
import com.trueflywood.ligmaraquilum.ligmar.model.StashItem
import com.trueflywood.ligmaraquilum.ligmar.model.StatKind
import com.trueflywood.ligmaraquilum.ligmar.model.StatLine
import com.trueflywood.ligmaraquilum.ligmar.model.Stats
import com.trueflywood.ligmaraquilum.ligmar.parse.CharacterCardParser
import com.trueflywood.ligmaraquilum.ligmar.parse.StashParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Фаза 3: 5–10 кейсов на заданном ParsedItem (без OCR).
 */
class GearAdvisorTest {
    private val advisor = AdviceService()

    private val warrior: CharacterCard by lazy {
        CharacterCardParser.parse(
            markdown = readFixture("fixtures/ligmar/warrior.md"),
            notePath = "Ligmar Online/Персонажи/Воин.md",
            fallbackName = "Воин",
        )
    }

    private val stash: Stash by lazy {
        StashParser.parse(
            markdown = readFixture("fixtures/ligmar/stash.md"),
            notePath = "Ligmar Online/Тайник.md",
        )
    }

    private fun baseContext(
        characters: List<CharacterCard> = listOf(warrior),
        blueprints: List<BlueprintRef> = emptyList(),
    ) = AdviceContext(
        characters = characters,
        stash = stash,
        blueprints = blueprints,
    )

    @Test
    fun better_helmet_give_to_warrior() {
        // Надето: Шлем берсерка Эпик III ◆◆ → новый Легенд IV с ◆◆◆
        val item = ParsedItem(
            name = "Шлем бури",
            slot = Slot.HELMET,
            quality = ItemQuality.LEGENDARY,
            tier = ItemRank.IV,
            gemSockets = GemSockets(total = 3, empty = 3),
            power = 120,
            requirements = ParsedRequirements(classes = listOf("Воин"), level = 40),
        )
        val advice = advisor.evaluateNewItem(item, baseContext())
        assertTrue(advice.isNotEmpty())
        val top = advice.first()
        assertTrue(
            "expected GIVE/EQUIP, got ${top.verdict}: ${top.why}",
            top.verdict == Verdict.GIVE || top.verdict == Verdict.EQUIP,
        )
        assertEquals("Воин", top.whomOrWhere)
        assertTrue(top.why.contains("Шлем") || top.why.contains("берсерка") || top.why.contains("лучше"))
    }

    @Test
    fun worse_boots_sell() {
        // Надето: Сапоги марша Обычный I — ещё хуже некуда по качеству, но
        // легендарные уже надеты на других слотах; слабые обычные I без ◆ → продажа.
        val item = ParsedItem(
            name = "Дырявые портянки",
            slot = Slot.BOOTS,
            quality = ItemQuality.COMMON,
            tier = ItemRank.I,
            gemSockets = GemSockets.NONE,
            power = 5,
            requirements = ParsedRequirements(level = 1),
        )
        // Make current boots stronger so candidate is worse
        val card = warrior.copy(
            equipped = warrior.equipped.map {
                if (it.slot == Slot.BOOTS) {
                    it.copy(
                        name = "Сапоги маршала",
                        quality = ItemQuality.EPIC,
                        rank = ItemRank.III,
                        sockets = GemSockets(total = 2, empty = 1),
                    )
                } else {
                    it
                }
            },
        )
        val advice = advisor.evaluateNewItem(item, baseContext(characters = listOf(card)))
        assertTrue(advice.any { it.verdict == Verdict.SELL || it.verdict == Verdict.DISASSEMBLE })
        val top = advice.first()
        assertTrue(
            "expected SELL for junk boots, got ${top.verdict}",
            top.verdict == Verdict.SELL,
        )
    }

    @Test
    fun tier_iv_open_blueprint_disassemble_before_sell() {
        // IV без аффиксов при существующем чертеже — продажа, даже если чертёж открыт.
        val item = ParsedItem(
            name = "Шлем бури",
            slot = Slot.HELMET,
            quality = ItemQuality.RARE,
            tier = ItemRank.IV,
            gemSockets = GemSockets.NONE,
            power = 40,
            // Требования мага — воин не наденет; никому не апгрейд.
            requirements = ParsedRequirements(classes = listOf("Маг"), level = 50),
        )
        val ctx = baseContext(
            blueprints = listOf(
                BlueprintRef(
                    name = "Чертёж: Шлем бури",
                    notePath = "Ligmar Online/Библиотека/Шлем бури.md",
                    closed = false,
                    relatedItemHint = "Шлем бури",
                ),
            ),
        )
        val advice = advisor.evaluateNewItem(item, ctx)
        assertTrue(advice.isNotEmpty())
        assertEquals(Verdict.SELL, advice.first().verdict)
        assertTrue(advice.none { it.verdict == Verdict.DISASSEMBLE })
    }

    @Test
    fun tier_iv_no_blueprint_disassemble() {
        val item = ParsedItem(
            name = "Кольцо пустоты",
            slot = Slot.RING,
            quality = ItemQuality.EPIC,
            tier = ItemRank.IV,
            // Хуже надетого эпик III с 3 сокетами? Сделаем слабо: rare-ish stats via no sockets
            gemSockets = GemSockets.NONE,
            power = 10,
            requirements = ParsedRequirements(classes = listOf("Жрец"), level = 60),
        )
        val advice = advisor.evaluateNewItem(item, baseContext(blueprints = emptyList()))
        assertEquals(Verdict.DISASSEMBLE, advice.first().verdict)
    }

    @Test
    fun mild_upgrade_keep_without_lazy_stash_when_backpack_has_room() {
        // Надето эпик III ◆◆; кандидат эпик III ◆◆◆ — mild (только +1 empty socket * 8 = 8 < 15)
        // warrior fixture: рюкзак 4/20 — не забит → STASH с «забит» не предлагаем.
        val item = ParsedItem(
            name = "Шлем берсерка+",
            slot = Slot.HELMET,
            quality = ItemQuality.EPIC,
            tier = ItemRank.III,
            gemSockets = GemSockets(total = 3, empty = 3),
            power = 86,
            requirements = ParsedRequirements(classes = listOf("Воин"), level = 40),
        )
        val advice = advisor.evaluateNewItem(item, baseContext())
        assertTrue(
            "expected KEEP for mild upgrade, got ${advice.map { it.verdict }}",
            advice.any { it.verdict == Verdict.KEEP },
        )
        assertTrue(
            "must not suggest STASH when backpack has room, got ${advice.map { it.verdict }}",
            advice.none { it.verdict == Verdict.STASH },
        )
        val why = advice.first { it.verdict == Verdict.KEEP }.why
        assertTrue("comparison must include ranks, got: $why", why.contains("Эпический III"))
        assertTrue("must never print bare ?", !why.contains("?"))
    }

    @Test
    fun mild_upgrade_stash_when_backpack_full() {
        val item = ParsedItem(
            name = "Шлем берсерка+",
            slot = Slot.HELMET,
            quality = ItemQuality.EPIC,
            tier = ItemRank.III,
            gemSockets = GemSockets(total = 3, empty = 3),
            power = 86,
            requirements = ParsedRequirements(classes = listOf("Воин"), level = 40),
        )
        val full = warrior.copy(backpackUsed = 20, backpackCapacity = 20)
        val advice = advisor.evaluateNewItem(item, baseContext(characters = listOf(full)))
        assertTrue(advice.any { it.verdict == Verdict.KEEP })
        val stash = advice.firstOrNull { it.verdict == Verdict.STASH }
        assertTrue("expected STASH when backpack full, got ${advice.map { it.verdict }}", stash != null)
        assertTrue(stash!!.why.contains("заполнен") && stash.why.contains("20/20"))
        assertTrue(!stash.why.contains("Если рюкзак забит"))
    }

    @Test
    fun comparison_text_uses_real_ranks_never_question_mark() {
        val card = warrior.copy(
            equipped = warrior.equipped + EquippedItem(
                slot = Slot.AMULET,
                name = "Амулет уклонения",
                quality = ItemQuality.RARE,
                rank = ItemRank.III,
                sockets = GemSockets.NONE,
            ),
        )
        // Same Rare III + one empty ◆ → mild (+8)
        val item = ParsedItem(
            name = "Подвеска защиты",
            slot = Slot.AMULET,
            quality = ItemQuality.RARE,
            tier = ItemRank.III,
            power = 56,
            gemSockets = GemSockets(total = 1, empty = 1),
            requirements = ParsedRequirements(level = 15),
        )
        val advice = advisor.evaluateNewItem(item, baseContext(characters = listOf(card)))
        val keep = advice.firstOrNull { it.verdict == Verdict.KEEP }
        assertTrue("expected KEEP with comparison, got $advice", keep != null)
        assertTrue(
            "expected Редкий III vs Редкий III, got: ${keep!!.why}",
            keep.why.contains("Редкий III") && keep.why.contains("vs"),
        )
        assertTrue("must never print bare ?", !keep.why.contains("?"))
    }

    @Test
    fun rare_question_case_recovers_ranks_from_ocr_and_equipped_raw() {
        // Кандидат: quality known, tier left UNKNOWN but OCR has «IV уровень — Редкий».
        val item = ParsedItem(
            name = "Подвеска защиты",
            slot = Slot.AMULET,
            quality = ItemQuality.RARE,
            tier = ItemRank.UNKNOWN,
            power = 56,
            gemSockets = GemSockets(total = 1, empty = 1),
            requirements = ParsedRequirements(level = 15),
            rawOcrText = """
                Подвеска защиты
                56 Мощь предмета
                IV уровень — Редкий
                Шея
            """.trimIndent(),
        )

        // Надетое: rank UNKNOWN, но raw колонка «Уровень» = III (типичный Aquilum).
        val card = warrior.copy(
            equipped = listOf(
                EquippedItem(
                    slot = Slot.AMULET,
                    name = "Амулет уклонения",
                    quality = ItemQuality.RARE,
                    rank = ItemRank.UNKNOWN,
                    sockets = GemSockets.NONE,
                    raw = mapOf(
                        "Слот" to "Шея",
                        "Предмет" to "Амулет уклонения",
                        "Качество" to "Редкий",
                        "Уровень" to "III",
                    ),
                ),
            ),
        )
        val advice = advisor.evaluateNewItem(item, baseContext(characters = listOf(card)))
        val top = advice.first()
        assertTrue("why must include candidate IV, got: ${top.why}", top.why.contains("IV"))
        assertTrue("why must include equipped III, got: ${top.why}", top.why.contains("III"))
        assertTrue("must never print bare ?", !top.why.contains("?"))
        assertTrue(
            "must show Редкий with roman tiers, got: ${top.why}",
            top.why.contains("Редкий IV") && top.why.contains("Редкий III"),
        )
    }

    @Test
    fun empty_slot_equip() {
        val mage = CharacterCard(
            name = "Маг",
            notePath = "Ligmar Online/Персонажи/Маг.md",
            role = "Маг",
            level = 30,
            recommendedBuild = "магический урон",
            stats = Stats(listOf(StatLine("Интеллект", total = 90))),
            equipped = listOf(
                EquippedItem(Slot.WEAPON, "Посох ученика", ItemQuality.COMMON, ItemRank.I),
            ),
            backpack = emptyList(),
        )
        val item = ParsedItem(
            name = "Кольцо искры",
            slot = Slot.RING,
            quality = ItemQuality.RARE,
            tier = ItemRank.II,
            gemSockets = GemSockets(total = 1, empty = 1),
            requirements = ParsedRequirements(classes = listOf("Маг"), level = 20),
        )
        val advice = advisor.evaluateNewItem(item, baseContext(characters = listOf(mage)))
        assertEquals(Verdict.EQUIP, advice.first().verdict)
        assertEquals("Маг", advice.first().whomOrWhere)
    }

    @Test
    fun two_characters_primary_give_only() {
        val warriorFit = warrior
        val guardian = CharacterCard(
            name = "Страж",
            notePath = "Ligmar Online/Персонажи/Страж.md",
            role = "Страж",
            level = 45,
            recommendedBuild = "тяжёлая броня",
            stats = Stats(listOf(StatLine("Сила", total = 100))),
            equipped = listOf(
                EquippedItem(
                    Slot.HELMET,
                    "Шлем новичка",
                    ItemQuality.COMMON,
                    ItemRank.I,
                    GemSockets.NONE,
                ),
            ),
        )
        val item = ParsedItem(
            name = "Шлем титана",
            slot = Slot.HELMET,
            quality = ItemQuality.LEGENDARY,
            tier = ItemRank.IV,
            gemSockets = GemSockets(total = 3, empty = 3),
            power = 150,
            requirements = ParsedRequirements(level = 40),
        )
        val advice = advisor.evaluateNewItem(
            item,
            baseContext(characters = listOf(warriorFit, guardian)),
        )
        assertEquals(1, advice.size)
        assertEquals(Verdict.GIVE, advice.first().verdict)
        assertTrue(advice.none { it.verdict == Verdict.SWAP })
    }

    @Test
    fun two_characters_give_to_larger_slot_power_growth() {
        // Оба проходят требования, кандидат — значимый апгрейд обоим.
        // У А мощь слота 20, у Б 70: прирост 70 vs 20 → отдать А, даже если Δ оценки выше у Б.
        val weakerPower = powerFitCharacter(
            name = "Страж",
            role = "Страж",
            equippedPower = 20,
            emptySockets = 3,
        )
        val strongerPower = powerFitCharacter(
            name = "Воин",
            role = "Воин",
            equippedPower = 70,
            emptySockets = 0,
        )
        val item = ParsedItem(
            name = "Шлем ярости",
            slot = Slot.HELMET,
            quality = ItemQuality.EPIC,
            tier = ItemRank.III,
            gemSockets = GemSockets.NONE,
            power = 90,
            requirements = ParsedRequirements(level = 20),
        )
        val advice = advisor.evaluateNewItem(
            item,
            baseContext(characters = listOf(strongerPower, weakerPower)),
        )
        assertEquals(1, advice.size)
        assertEquals(Verdict.GIVE, advice.first().verdict)
        assertEquals("Страж", advice.first().whomOrWhere)
        assertTrue(advice.none { it.verdict == Verdict.SWAP })
        assertTrue(
            "why should mention slot power growth, got: ${advice.first().why}",
            advice.first().why.contains("Мощь слота"),
        )
    }

    @Test
    fun two_characters_equal_power_growth_keeps_score_order() {
        val lowScore = powerFitCharacter(
            name = "Страж",
            role = "Страж",
            equippedPower = 40,
            emptySockets = 0,
        )
        val highScoreDelta = powerFitCharacter(
            name = "Воин",
            role = "Воин",
            equippedPower = 40,
            emptySockets = 0,
            quality = ItemQuality.COMMON,
            rank = ItemRank.I,
        )
        val item = ParsedItem(
            name = "Шлем ярости",
            slot = Slot.HELMET,
            quality = ItemQuality.EPIC,
            tier = ItemRank.III,
            gemSockets = GemSockets.NONE,
            power = 90,
            requirements = ParsedRequirements(level = 20),
        )
        val advice = advisor.evaluateNewItem(
            item,
            baseContext(characters = listOf(lowScore, highScoreDelta)),
        )
        assertEquals(1, advice.size)
        assertEquals(Verdict.GIVE, advice.first().verdict)
        assertEquals("Воин", advice.first().whomOrWhere)
    }

    private fun powerFitCharacter(
        name: String,
        role: String,
        equippedPower: Int,
        emptySockets: Int,
        quality: ItemQuality = ItemQuality.RARE,
        rank: ItemRank = ItemRank.III,
    ): CharacterCard = CharacterCard(
        name = name,
        notePath = "Ligmar Online/Персонажи/$name.md",
        role = role,
        level = 40,
        stats = Stats(listOf(StatLine("Сила", total = 80))),
        equipped = listOf(
            EquippedItem(
                slot = Slot.HELMET,
                name = "Шлем $name",
                quality = quality,
                rank = rank,
                sockets = GemSockets(total = emptySockets, empty = emptySockets),
                power = equippedPower,
            ),
        ),
    )

    @Test
    fun flask_routes_to_keep_stub() {
        val item = ParsedItem(
            name = "Флакон здоровья",
            slot = Slot.POTION,
            kind = "флакон",
            effect = ParsedEffect(restores = "здоровье", amount = 500, text = "500 HP / 8с"),
        )
        val advice = advisor.evaluateNewItem(item, baseContext())
        assertEquals(1, advice.size)
        assertEquals(Verdict.KEEP, advice.first().verdict)
        assertTrue(advice.first().title.contains("Флакон") || advice.first().why.contains("флакон"))
    }

    @Test
    fun for_character_suggests_stash_upgrade() {
        val mage = CharacterCard(
            name = "Убийца",
            notePath = "Ligmar Online/Персонажи/Убийца.md",
            role = "Убийца",
            level = 40,
            equipped = listOf(
                EquippedItem(
                    Slot.WEAPON,
                    "Ржавый кинжал",
                    ItemQuality.COMMON,
                    ItemRank.I,
                ),
            ),
        )
        // stash.md has Кинжал тени Эпик III
        val ctx = AdviceContext(
            characters = listOf(mage, warrior),
            stash = stash,
            blueprints = emptyList(),
        )
        val advice = advisor.evaluate(AdviceTrigger.ForCharacter("Убийца"), ctx)
        assertTrue(advice.isNotEmpty())
        assertTrue(
            "expected upgrade mentioning кинжал/тайник, got $advice",
            advice.any {
                it.itemName?.contains("Кинжал", ignoreCase = true) == true ||
                    it.why.contains("Кинжал", ignoreCase = true) ||
                    it.whomOrWhere == "Тайник"
            },
        )
    }

    @Test
    fun warrior_kastety_not_given_to_mage() {
        val mage = CharacterCard(
            name = "Маг",
            notePath = "Ligmar Online/Персонажи/Маг.md",
            role = "Маг",
            level = 50,
            stats = Stats(listOf(StatLine("Интеллект", total = 120))),
            equipped = listOf(
                EquippedItem(
                    Slot.WEAPON,
                    "Посох бури",
                    ItemQuality.EPIC,
                    ItemRank.III,
                    GemSockets(total = 2, empty = 1),
                ),
            ),
        )
        val item = ParsedItem(
            name = "Кастеты",
            slot = Slot.WEAPON,
            quality = ItemQuality.EPIC,
            tier = ItemRank.III,
            power = 120,
            gemSockets = GemSockets(total = 1, empty = 1),
            requirements = ParsedRequirements(classes = listOf("Воин"), level = 1),
        )
        val warriorOpenWeapon = warrior.copy(
            equipped = warrior.equipped.filter { it.slot != Slot.WEAPON },
        )
        val advice = advisor.evaluateNewItem(
            item,
            baseContext(characters = listOf(warriorOpenWeapon, mage)),
        )
        assertTrue(
            "Маг must not receive GIVE/EQUIP/KEEP for warrior-only кастеты, got $advice",
            advice.none {
                it.whomOrWhere == "Маг" &&
                    it.verdict in setOf(Verdict.GIVE, Verdict.EQUIP, Verdict.KEEP)
            },
        )
        assertTrue(
            "Воин with empty weapon slot should EQUIP warrior кастеты, got $advice",
            advice.any { it.verdict == Verdict.EQUIP && it.whomOrWhere == "Воин" },
        )
    }

    @Test
    fun no_class_requirement_does_not_block_any_role() {
        val mage = CharacterCard(
            name = "Маг",
            notePath = "Ligmar Online/Персонажи/Маг.md",
            role = "Маг",
            level = 30,
            equipped = emptyList(),
        )
        val ring = ParsedItem(
            name = "Кольцо искры",
            slot = Slot.RING,
            quality = ItemQuality.RARE,
            tier = ItemRank.II,
            gemSockets = GemSockets(total = 1, empty = 1),
            requirements = ParsedRequirements(level = 10),
            rawOcrText = """
                Кольцо искры
                Требования
                Уровень: 10
            """.trimIndent(),
        )
        val advice = advisor.evaluateNewItem(ring, baseContext(characters = listOf(mage)))
        assertEquals(Verdict.EQUIP, advice.first().verdict)
        assertEquals("Маг", advice.first().whomOrWhere)
    }

    @Test
    fun class_recovered_from_raw_ocr_excludes_wrong_role() {
        val mage = CharacterCard(
            name = "Маг",
            role = "Маг",
            notePath = "x",
            level = 40,
            equipped = emptyList(),
        )
        val item = ParsedItem(
            name = "Кастеты",
            slot = Slot.WEAPON,
            quality = ItemQuality.EPIC,
            tier = ItemRank.IV,
            requirements = ParsedRequirements(level = 22),
            rawOcrText = """
                Кастеты
                Требования
                Класс: Воин
                Уровень: 22
            """.trimIndent(),
        )
        val advice = advisor.evaluateNewItem(item, baseContext(characters = listOf(mage)))
        assertTrue(
            advice.none { it.whomOrWhere == "Маг" && it.verdict == Verdict.EQUIP },
        )
    }

    @Test
    fun closed_blueprint_allows_sell_when_useless() {
        val item = ParsedItem(
            name = "Шлем бури",
            slot = Slot.HELMET,
            quality = ItemQuality.RARE,
            tier = ItemRank.IV,
            gemSockets = GemSockets.NONE,
            requirements = ParsedRequirements(classes = listOf("Жрец"), level = 99),
        )
        val ctx = baseContext(
            blueprints = listOf(
                BlueprintRef(
                    name = "Чертёж: Шлем бури",
                    notePath = "Ligmar Online/Библиотека/Шлем бури.md",
                    closed = true,
                    relatedItemHint = "Шлем бури",
                ),
            ),
        )
        val advice = advisor.evaluateNewItem(item, ctx)
        assertEquals(Verdict.SELL, advice.first().verdict)
    }

    @Test
    fun ordinary_iv_helmet_with_blueprint_and_no_affixes_sells() {
        // Лог 0.1.73: обычный IV «Тяжёлый шлем» без аффиксов, чертёж в Библиотеке.
        val item = ParsedItem(
            name = "Тяжёлый шлем",
            slot = Slot.HELMET,
            kind = "шлем",
            quality = ItemQuality.COMMON,
            tier = ItemRank.IV,
            gemSockets = GemSockets.NONE,
            power = 64,
            stats = listOf(
                ParsedStat("health", "Здоровье", value = 54.0, kind = StatKind.BASE),
            ),
            requirements = ParsedRequirements(
                world = ItemRank.I,
                level = 22,
                strength = 37,
                classes = listOf("Жрец"),
            ),
        )
        val ctx = baseContext(
            blueprints = listOf(
                BlueprintRef(
                    name = "Чертёж: Тяжёлый шлем",
                    notePath = "Ligmar Online/Библиотека/Тяжёлый шлем.md",
                    closed = false,
                    relatedItemHint = "Тяжёлый шлем",
                ),
            ),
        )
        val advice = advisor.evaluateNewItem(item, ctx)
        val top = advice.first()
        assertEquals(
            "чертёж есть и аффиксов нет — продавать, не разбирать, got ${top.verdict}: ${top.why}",
            Verdict.SELL,
            top.verdict,
        )
        assertTrue(advice.none { it.verdict == Verdict.DISASSEMBLE })
    }

    @Test
    fun iv_blueprint_present_all_affixes_recorded_sells() {
        val item = ParsedItem(
            name = "Шлем бури",
            slot = Slot.HELMET,
            quality = ItemQuality.RARE,
            tier = ItemRank.IV,
            gemSockets = GemSockets.NONE,
            power = 40,
            stats = listOf(
                ParsedStat("mana", "Мана", value = 37.0, kind = StatKind.AFFIX),
            ),
            requirements = ParsedRequirements(classes = listOf("Маг"), level = 50),
        )
        val ctx = baseContext(
            blueprints = listOf(
                BlueprintRef(
                    name = "Чертёж: Шлем бури",
                    notePath = "Ligmar Online/Библиотека/Шлем бури.md",
                    closed = false,
                    relatedItemHint = "Шлем бури",
                    recordedAffixes = listOf("Мана"),
                ),
            ),
        )
        val top = advisor.evaluateNewItem(item, ctx).first()
        assertEquals(
            "все аффиксы уже в чертеже — продавать, got ${top.verdict}: ${top.why}",
            Verdict.SELL,
            top.verdict,
        )
    }

    @Test
    fun iv_blueprint_missing_affix_still_disassemble() {
        val item = ParsedItem(
            name = "Шлем бури",
            slot = Slot.HELMET,
            quality = ItemQuality.RARE,
            tier = ItemRank.IV,
            gemSockets = GemSockets.NONE,
            power = 40,
            stats = listOf(
                ParsedStat("resistance", "Сопротивление", value = 32.0, kind = StatKind.AFFIX),
            ),
            requirements = ParsedRequirements(classes = listOf("Маг"), level = 50),
        )
        val ctx = baseContext(
            blueprints = listOf(
                BlueprintRef(
                    name = "Чертёж: Шлем бури",
                    notePath = "Ligmar Online/Библиотека/Шлем бури.md",
                    closed = true,
                    relatedItemHint = "Шлем бури",
                    recordedAffixes = listOf("Мана"),
                ),
            ),
        )
        val top = advisor.evaluateNewItem(item, ctx).first()
        assertEquals(
            "недостающий аффикс — разбирать даже при закрытом статусе, got ${top.verdict}: ${top.why}",
            Verdict.DISASSEMBLE,
            top.verdict,
        )
        assertTrue(top.why.contains("Сопротивление"))
    }

    @Test
    fun below_iv_is_not_disassembled_when_no_blueprint() {
        val item = ParsedItem(
            name = "Кольцо пустоты",
            slot = Slot.RING,
            quality = ItemQuality.EPIC,
            tier = ItemRank.III,
            gemSockets = GemSockets.NONE,
            power = 10,
            requirements = ParsedRequirements(classes = listOf("Жрец"), level = 60),
        )
        val top = advisor.evaluateNewItem(item, baseContext(blueprints = emptyList())).first()
        assertEquals(
            "ниже IV не разбирать по правилу чертежа, got ${top.verdict}: ${top.why}",
            Verdict.SELL,
            top.verdict,
        )
        assertTrue(top.verdict != Verdict.DISASSEMBLE)
    }

    @Test
    fun rank_v_no_blueprint_disassemble() {
        val item = ParsedItem(
            name = "Кольцо пустоты",
            slot = Slot.RING,
            quality = ItemQuality.EPIC,
            tier = ItemRank.V,
            gemSockets = GemSockets.NONE,
            power = 10,
            requirements = ParsedRequirements(classes = listOf("Жрец"), level = 60),
        )
        val top = advisor.evaluateNewItem(item, baseContext(blueprints = emptyList())).first()
        assertEquals(
            "ранг V без чертежа — разбирать, got ${top.verdict}: ${top.why}",
            Verdict.DISASSEMBLE,
            top.verdict,
        )
    }

    @Test
    fun place_decisions_cover_characters_and_stash() {
        val item = ParsedItem(
            name = "Шлем бури",
            slot = Slot.HELMET,
            quality = ItemQuality.LEGENDARY,
            tier = ItemRank.IV,
            gemSockets = GemSockets(total = 3, empty = 3),
            power = 120,
            requirements = ParsedRequirements(classes = listOf("Воин"), level = 40),
        )
        val mage = CharacterCard(
            name = "Маг",
            notePath = "Ligmar Online/Персонажи/Маг.md",
            role = "Маг",
            level = 40,
            equipped = emptyList(),
            backpack = emptyList(),
        )
        val outcome = advisor.evaluateNewItemOutcome(
            item,
            baseContext(characters = listOf(warrior, mage)),
        )
        assertTrue(outcome.advice.isNotEmpty())
        assertEquals(3, outcome.placeDecisions.size)
        assertEquals(
            listOf("Воин", "Маг", "Тайник"),
            outcome.placeDecisions.map { it.title },
        )
        assertEquals(PlaceKind.CHARACTER, outcome.placeDecisions[0].kind)
        assertEquals(PlaceKind.CHARACTER, outcome.placeDecisions[1].kind)
        assertEquals(PlaceKind.STASH, outcome.placeDecisions[2].kind)

        val warriorPlace = outcome.placeDecisions.first { it.title == "Воин" }
        assertTrue(
            "equip audit should mention helmet peer, got: ${warriorPlace.detail}",
            warriorPlace.detail.contains("Надетое") &&
                (warriorPlace.detail.contains("берсерка") || warriorPlace.detail.contains("Шлем")),
        )
        assertTrue(
            "backpack audit expected, got: ${warriorPlace.detail}",
            warriorPlace.detail.contains("Рюкзак"),
        )
        assertTrue(warriorPlace.summary.isNotBlank())

        val stashPlace = outcome.placeDecisions.first { it.title == "Тайник" }
        assertTrue(stashPlace.detail.contains("слота") || stashPlace.summary.contains("вещ"))
    }

    @Test
    fun place_decisions_mention_backpack_same_slot_peer() {
        val item = ParsedItem(
            name = "Шлем бури",
            slot = Slot.HELMET,
            quality = ItemQuality.LEGENDARY,
            tier = ItemRank.IV,
            gemSockets = GemSockets(total = 3, empty = 3),
            requirements = ParsedRequirements(classes = listOf("Воин"), level = 40),
        )
        val outcome = advisor.evaluateNewItemOutcome(item, baseContext())
        val warriorPlace = outcome.placeDecisions.first { it.title == "Воин" }
        assertTrue(
            "expected backpack helmet peer «Старый шлем», got: ${warriorPlace.detail}",
            warriorPlace.detail.contains("Старый шлем") ||
                warriorPlace.detail.contains("вещь"),
        )
    }

    @Test
    fun place_decision_lists_failed_requirements_by_name() {
        val item = ParsedItem(
            name = "Шлем бури",
            slot = Slot.HELMET,
            quality = ItemQuality.LEGENDARY,
            tier = ItemRank.IV,
            gemSockets = GemSockets(total = 3, empty = 3),
            power = 120,
            requirements = ParsedRequirements(
                classes = listOf("Воин"),
                level = 99,
                strength = 500,
            ),
        )
        val outcome = advisor.evaluateNewItemOutcome(item, baseContext())
        val warriorPlace = outcome.placeDecisions.first { it.title == "Воин" }
        assertTrue(
            "summary should name failed reqs, got: ${warriorPlace.summary}",
            warriorPlace.summary.contains("уровень") || warriorPlace.summary.contains("Сила"),
        )
        assertTrue(
            "detail should name failed reqs, got: ${warriorPlace.detail}",
            warriorPlace.detail.contains("не проходит:") &&
                (warriorPlace.detail.contains("уровень") || warriorPlace.detail.contains("Сила")),
        )
        assertTrue(
            "must not use vague class/level/stats blob, got: ${warriorPlace.detail}",
            !warriorPlace.detail.contains("класс/уровень/статы"),
        )
    }

    @Test
    fun place_decision_shows_score_breakdown_components() {
        val item = ParsedItem(
            name = "Шлем бури",
            slot = Slot.HELMET,
            quality = ItemQuality.LEGENDARY,
            tier = ItemRank.IV,
            gemSockets = GemSockets(total = 3, empty = 3),
            power = 120,
            enchant = 2,
            requirements = ParsedRequirements(classes = listOf("Воин"), level = 40),
        )
        val outcome = advisor.evaluateNewItemOutcome(item, baseContext())
        val warriorPlace = outcome.placeDecisions.first { it.title == "Воин" }
        assertTrue(
            "equip detail should break down оценка, got: ${warriorPlace.detail}",
            warriorPlace.detail.contains("оценка") &&
                warriorPlace.detail.contains("качество") &&
                warriorPlace.detail.contains("ранг") &&
                warriorPlace.detail.contains("◆") &&
                warriorPlace.detail.contains("заточка") &&
                warriorPlace.detail.contains("мощь"),
        )
    }

    @Test
    fun dismantle_why_missing_blueprint_block() {
        val item = ParsedItem(
            name = "Кольцо пустоты",
            slot = Slot.RING,
            quality = ItemQuality.EPIC,
            tier = ItemRank.IV,
            gemSockets = GemSockets.NONE,
            power = 10,
            requirements = ParsedRequirements(classes = listOf("Жрец"), level = 60),
            stats = listOf(
                ParsedStat(
                    key = "resistance",
                    label = "Сопротивление",
                    value = 32.0,
                    kind = StatKind.AFFIX,
                ),
            ),
        )
        val outcome = advisor.evaluateNewItemOutcome(item, baseContext(blueprints = emptyList()))
        assertEquals(Verdict.DISASSEMBLE, outcome.advice.first().verdict)
        val why = outcome.dismantleWhy
        assertNotNull(why)
        assertEquals(PlaceKind.DISMANTLE, why!!.kind)
        assertTrue(why.summary.contains("нет чертежа") || why.detail.contains("не найден"))
        assertTrue(
            "missing blueprint should list item affixes as not in blueprint, got: ${why.detail}",
            why.detail.contains("Сопротивление") &&
                (why.detail.contains("Не зачтены") || why.detail.contains("не в чертеже") ||
                    outcome.advice.first().why.contains("не в чертеже")),
        )
    }

    @Test
    fun dismantle_why_lists_affixes_not_in_open_blueprint() {
        val item = ParsedItem(
            name = "Шлем бури",
            slot = Slot.HELMET,
            quality = ItemQuality.RARE,
            tier = ItemRank.IV,
            gemSockets = GemSockets.NONE,
            power = 40,
            requirements = ParsedRequirements(classes = listOf("Маг"), level = 50),
            stats = listOf(
                ParsedStat(
                    key = "resistance",
                    label = "Сопротивление",
                    value = 32.0,
                    kind = StatKind.AFFIX,
                ),
                ParsedStat(
                    key = "mana",
                    label = "Мана",
                    value = 37.0,
                    kind = StatKind.AFFIX,
                ),
                ParsedStat(
                    key = "defense",
                    label = "Защита",
                    value = 81.0,
                    kind = StatKind.BASE,
                ),
            ),
        )
        val ctx = baseContext(
            blueprints = listOf(
                BlueprintRef(
                    name = "Чертёж: Шлем бури",
                    notePath = "Ligmar Online/Библиотека/Шлем бури.md",
                    closed = false,
                    relatedItemHint = "Шлем бури",
                    recordedAffixes = listOf("Мана"),
                ),
            ),
        )
        val outcome = advisor.evaluateNewItemOutcome(item, ctx)
        assertEquals(Verdict.DISASSEMBLE, outcome.advice.first().verdict)
        assertTrue(
            "advice why should list missing affix, got: ${outcome.advice.first().why}",
            outcome.advice.first().why.contains("Сопротивление") &&
                outcome.advice.first().why.contains("не в чертеже"),
        )
        val why = outcome.dismantleWhy
        assertNotNull(why)
        assertTrue(why!!.detail.contains("Сопротивление"))
        assertTrue(
            "BASE Защита must not be treated as missing affix, got: ${why.detail}",
            !why.detail.contains("Не зачтены в чертеже: Защита") &&
                !Regex("""Не зачтены в чертеже:[^\n]*Защита""").containsMatchIn(why.detail),
        )
        assertTrue(why.detail.contains("Мана") || why.detail.contains("Уже в чертеже"))
    }

    @Test
    fun give_verdict_has_no_dismantle_why_block() {
        val item = ParsedItem(
            name = "Шлем бури",
            slot = Slot.HELMET,
            quality = ItemQuality.LEGENDARY,
            tier = ItemRank.IV,
            gemSockets = GemSockets(total = 3, empty = 3),
            power = 120,
            requirements = ParsedRequirements(classes = listOf("Воин"), level = 40),
        )
        val outcome = advisor.evaluateNewItemOutcome(item, baseContext())
        assertTrue(
            outcome.advice.first().verdict == Verdict.GIVE ||
                outcome.advice.first().verdict == Verdict.EQUIP,
        )
        assertNull(outcome.dismantleWhy)
    }

    @Test
    fun growth_delta_1_keep_to_backpack() {
        val mage = growthMage(level = 25)
        val item = growthBoots(reqLevel = 26)
        val advice = advisor.evaluateNewItem(item, baseContext(characters = listOf(mage)))
        val top = advice.first()
        assertEquals(Verdict.KEEP, top.verdict)
        assertEquals("Маг", top.whomOrWhere)
        assertTrue(
            "why should mention backpack/growth, got: ${top.why}",
            top.why.contains("рюкзак") && top.why.contains("на вырост"),
        )
        assertTrue(advice.none { it.verdict == Verdict.DISASSEMBLE })
    }

    @Test
    fun growth_delta_2_keep_to_backpack() {
        val mage = growthMage(level = 24)
        val item = growthBoots(reqLevel = 26)
        val top = advisor.evaluateNewItem(item, baseContext(characters = listOf(mage))).first()
        assertEquals(Verdict.KEEP, top.verdict)
        assertEquals("Маг", top.whomOrWhere)
    }

    @Test
    fun growth_delta_3_stash_not_disassemble_iv() {
        // LAP-63 «Волшебные башмаки»: Маг 23, req 26, IV без чертежа → тайник, не разбор.
        val mage = growthMage(level = 23)
        val item = growthBoots(reqLevel = 26)
        val advice = advisor.evaluateNewItem(
            item,
            baseContext(characters = listOf(mage), blueprints = emptyList()),
        )
        val top = advice.first()
        assertEquals(
            "expected STASH for Δ3 growth, got ${top.verdict}: ${top.why}",
            Verdict.STASH,
            top.verdict,
        )
        assertEquals("Тайник", top.whomOrWhere)
        assertTrue(advice.none { it.verdict == Verdict.DISASSEMBLE })
        assertTrue(top.why.contains("тайник") || top.why.contains("на вырост"))
    }

    @Test
    fun parsed_stronger_stash_item_blocks_growth_stash() {
        val stash = StashParser.parse(
            markdown = """
                # Тайник
                Заметка склада аккаунта.

                ## Содержимое
                | Предмет | Качество | Уровень | Слот | Треб. уровень |
                | --- | --- | --- | --- | ---: |
                | Волшебные башмаки склада | Легендарный | IV | Сапоги | 26 |
            """.trimIndent(),
            notePath = "Ligmar Online/Тайник.md",
        )
        val mage = growthMage(level = 23)
        val item = growthBoots(reqLevel = 26)
        val advice = advisor.evaluateNewItem(
            item,
            AdviceContext(
                characters = listOf(mage),
                stash = stash,
                blueprints = emptyList(),
            ),
        )
        assertTrue(
            "разобранный тайник уже сильнее, got ${advice.map { it.verdict }}",
            advice.none { it.verdict == Verdict.STASH || it.verdict == Verdict.KEEP || it.verdict == Verdict.GIVE },
        )
    }

    @Test
    fun growth_better_peer_in_backpack_disassemble() {
        val peer = BackpackItem(
            name = "Волшебные башмаки+",
            quality = ItemQuality.LEGENDARY,
            rank = ItemRank.IV,
            sockets = GemSockets(total = 3, empty = 3),
            slotHint = Slot.BOOTS,
            reqLevel = 26,
        )
        val mage = growthMage(level = 25).copy(backpack = listOf(peer))
        val item = growthBoots(reqLevel = 26) // weaker Epic IV no sockets vs Legendary peer
        val advice = advisor.evaluateNewItem(
            item,
            baseContext(characters = listOf(mage), blueprints = emptyList()),
        )
        assertEquals(Verdict.DISASSEMBLE, advice.first().verdict)
    }

    @Test
    fun growth_wrong_class_still_disassemble() {
        // Воин не проходит класс Маг → окно роста не открывается.
        val item = growthBoots(reqLevel = 49) // warrior fixture level 47 → would be Δ2 if class ok
        val advice = advisor.evaluateNewItem(
            item,
            baseContext(characters = listOf(warrior), blueprints = emptyList()),
        )
        assertEquals(Verdict.DISASSEMBLE, advice.first().verdict)
    }

    @Test
    fun growth_better_peer_same_level_slot_type_disassemble() {
        val peer = BackpackItem(
            name = "Волшебные башмаки+",
            quality = ItemQuality.LEGENDARY,
            rank = ItemRank.IV,
            sockets = GemSockets(total = 3, empty = 3),
            slotHint = Slot.BOOTS,
            reqLevel = 26,
            itemType = "башмаки",
        )
        val mage = growthMage(level = 25).copy(backpack = listOf(peer))
        val item = growthBoots(reqLevel = 26)
        val advice = advisor.evaluateNewItem(
            item,
            baseContext(characters = listOf(mage), blueprints = emptyList()),
        )
        assertEquals(Verdict.DISASSEMBLE, advice.first().verdict)
    }

    @Test
    fun growth_better_peer_different_type_still_keep() {
        // Подвеска и амулет — один слот Шея, разные типы: оба остаются на вырост.
        val peer = BackpackItem(
            name = "Амулет уклонения",
            quality = ItemQuality.LEGENDARY,
            rank = ItemRank.IV,
            sockets = GemSockets(total = 3, empty = 3),
            slotHint = Slot.AMULET,
            reqLevel = 16,
        )
        val mage = growthMage(level = 15).copy(
            equipped = listOf(
                EquippedItem(
                    Slot.AMULET,
                    "Простая подвеска",
                    ItemQuality.COMMON,
                    ItemRank.I,
                    GemSockets.NONE,
                ),
            ),
            backpack = listOf(peer),
        )
        val item = ParsedItem(
            name = "Подвеска защиты",
            slot = Slot.AMULET,
            quality = ItemQuality.EPIC,
            tier = ItemRank.IV,
            gemSockets = GemSockets.NONE,
            power = 80,
            requirements = ParsedRequirements(level = 16),
        )
        val advice = advisor.evaluateNewItem(
            item,
            baseContext(characters = listOf(mage), blueprints = emptyList()),
        )
        val top = advice.first()
        assertEquals(
            "different neck type must not dominate growth, got ${top.verdict}: ${top.why}",
            Verdict.KEEP,
            top.verdict,
        )
        assertEquals("Маг", top.whomOrWhere)
        assertTrue(advice.none { it.verdict == Verdict.DISASSEMBLE })
    }

    @Test
    fun growth_better_peer_different_req_level_still_keep() {
        val peer = BackpackItem(
            name = "Волшебные башмаки+",
            quality = ItemQuality.LEGENDARY,
            rank = ItemRank.IV,
            sockets = GemSockets(total = 3, empty = 3),
            slotHint = Slot.BOOTS,
            reqLevel = 30,
        )
        val mage = growthMage(level = 25).copy(backpack = listOf(peer))
        val item = growthBoots(reqLevel = 26)
        val advice = advisor.evaluateNewItem(
            item,
            baseContext(characters = listOf(mage), blueprints = emptyList()),
        )
        val top = advice.first()
        assertEquals(
            "different req level must not dominate growth, got ${top.verdict}: ${top.why}",
            Verdict.KEEP,
            top.verdict,
        )
        assertTrue(advice.none { it.verdict == Verdict.DISASSEMBLE })
    }

    @Test
    fun growth_hood_not_dominated_by_helmet_peer() {
        val peer = BackpackItem(
            name = "Тяжелый шлем",
            quality = ItemQuality.LEGENDARY,
            rank = ItemRank.IV,
            sockets = GemSockets(total = 3, empty = 3),
            slotHint = Slot.HELMET,
            reqLevel = 16,
        )
        val mage = growthMage(level = 15).copy(
            equipped = listOf(
                EquippedItem(
                    Slot.HELMET,
                    "Простой капюшон",
                    ItemQuality.COMMON,
                    ItemRank.I,
                    GemSockets.NONE,
                ),
            ),
            backpack = listOf(peer),
        )
        val item = ParsedItem(
            name = "Волшебный капюшон",
            slot = Slot.HELMET,
            quality = ItemQuality.EPIC,
            tier = ItemRank.IV,
            gemSockets = GemSockets.NONE,
            power = 80,
            requirements = ParsedRequirements(level = 16),
        )
        val top = advisor.evaluateNewItem(
            item,
            baseContext(characters = listOf(mage), blueprints = emptyList()),
        ).first()
        assertEquals(
            "капюшон ≠ шлем for growth keep-better, got ${top.verdict}: ${top.why}",
            Verdict.KEEP,
            top.verdict,
        )
    }

    @Test
    fun growth_stash_same_type_level_dominates() {
        val stashPeer = StashItem(
            name = "Волшебные башмаки склада",
            quality = ItemQuality.LEGENDARY,
            rank = ItemRank.IV,
            sockets = GemSockets(total = 3, empty = 3),
            slotHint = Slot.BOOTS,
            reqLevel = 26,
        )
        val mage = growthMage(level = 25)
        val item = growthBoots(reqLevel = 26)
        val advice = advisor.evaluateNewItem(
            item,
            AdviceContext(
                characters = listOf(mage),
                stash = Stash(notePath = "тайник", items = listOf(stashPeer)),
                blueprints = emptyList(),
            ),
        )
        assertEquals(Verdict.DISASSEMBLE, advice.first().verdict)
    }

    @Test
    fun growth_missing_peer_req_level_is_not_keep_fallback() {
        // Req уровень обязателен; пробел у пира не даёт KEEP, если тип и слот те же.
        val peer = BackpackItem(
            name = "Волшебные башмаки+",
            quality = ItemQuality.LEGENDARY,
            rank = ItemRank.IV,
            sockets = GemSockets(total = 3, empty = 3),
            slotHint = Slot.BOOTS,
        )
        val mage = growthMage(level = 25).copy(backpack = listOf(peer))
        val item = growthBoots(reqLevel = 26)
        val advice = advisor.evaluateNewItem(
            item,
            baseContext(characters = listOf(mage), blueprints = emptyList()),
        )
        assertEquals(Verdict.DISASSEMBLE, advice.first().verdict)
    }

    @Test
    fun knuckle_warrior_light_belt_beats_magic_bag() {
        // Живой случай 0.1.69: сумка Обычный III не должна быть мягким апгрейдом
        // лёгкого пояса того же качества, уровня и мощи у Воина с кастетами.
        val warrior = CharacterCard(
            name = "Воин",
            notePath = "Ligmar Online/Персонажи/Воин.md",
            role = "Воин",
            level = 20,
            stats = Stats(listOf(StatLine("Сила", total = 40))),
            equipped = listOf(
                EquippedItem(
                    slot = Slot.WEAPON,
                    name = "Кастеты",
                    quality = ItemQuality.COMMON,
                    rank = ItemRank.III,
                    power = 27,
                ),
                EquippedItem(
                    slot = Slot.BELT,
                    name = "Легкий пояс",
                    quality = ItemQuality.COMMON,
                    rank = ItemRank.III,
                    power = 27,
                    stats = listOf(
                        ParsedStat("evasion", "Уклонение", value = 25.0, kind = StatKind.BASE),
                    ),
                ),
            ),
        )
        val bag = ParsedItem(
            name = "Волшебная сумка",
            slot = Slot.BELT,
            slotLabel = "Пояс",
            kind = "сумка",
            quality = ItemQuality.COMMON,
            tier = ItemRank.III,
            power = 27,
            stats = listOf(
                ParsedStat("resistance", "Сопротивление", value = 38.0, kind = StatKind.BASE),
            ),
            requirements = ParsedRequirements(level = 18, world = ItemRank.I),
        )
        val advice = advisor.evaluateNewItem(
            bag,
            AdviceContext(
                characters = listOf(warrior),
                stash = Stash(notePath = "тайник"),
                profileByClass = mapOf("Воин" to ProfileSelection(autoFromWeapon = true)),
            ),
        ).first()
        assertTrue(
            "сумка не должна быть мягким улучшением лёгкого пояса у кастетов, got ${advice.verdict} ${advice.whomOrWhere}: ${advice.why}",
            advice.verdict != Verdict.KEEP &&
                advice.verdict != Verdict.GIVE &&
                advice.verdict != Verdict.EQUIP,
        )
        assertTrue(
            "вердикт не должен называть Воина получателем, got ${advice.whomOrWhere}",
            advice.whomOrWhere != "Воин",
        )

        val beltPoints = StatBlend.points(
            listOf(ParsedStat("evasion", "Уклонение", value = 25.0, kind = StatKind.BASE)),
            AdviceProfiles.WARRIOR_FISTS,
        )
        val bagPoints = StatBlend.points(
            bag.stats,
            AdviceProfiles.WARRIOR_FISTS,
        )
        assertTrue(
            "Уклонение 25 не хуже Сопротивления 38 у кастетов ($beltPoints vs $bagPoints)",
            beltPoints >= bagPoints,
        )
        assertEquals(0, AdviceProfiles.WARRIOR_SWORD.statWeight("evasion"))
        assertEquals(0, AdviceProfiles.WARRIOR_AXE.statWeight("evasion"))

        val bagBeltBonus = AdviceProfiles.fitBonus(bag, Slot.BELT, AdviceProfiles.WARRIOR_FISTS)
        val lightBeltBonus = AdviceProfiles.fitBonus(
            ParsedItem(
                name = "Легкий пояс",
                slot = Slot.BELT,
                slotLabel = "Пояс",
                kind = "пояс",
                stats = listOf(
                    ParsedStat("evasion", "Уклонение", value = 25.0, kind = StatKind.BASE),
                ),
            ),
            Slot.BELT,
            AdviceProfiles.WARRIOR_FISTS,
        )
        assertTrue(
            "ярлык слота Пояс не должен давать сумке бонус предпочтения пояса ($bagBeltBonus vs $lightBeltBonus)",
            lightBeltBonus > bagBeltBonus,
        )
    }

    private fun growthMage(level: Int): CharacterCard = CharacterCard(
        name = "Маг",
        notePath = "Ligmar Online/Персонажи/Маг.md",
        role = "Маг",
        level = level,
        recommendedBuild = "магический урон",
        stats = Stats(listOf(StatLine("Интеллект", total = 90))),
        equipped = listOf(
            EquippedItem(
                Slot.BOOTS,
                "Башмаки ученика",
                ItemQuality.COMMON,
                ItemRank.I,
                GemSockets.NONE,
            ),
        ),
        backpack = emptyList(),
    )

    private fun growthBoots(reqLevel: Int): ParsedItem = ParsedItem(
        name = "Волшебные башмаки",
        slot = Slot.BOOTS,
        quality = ItemQuality.EPIC,
        tier = ItemRank.IV,
        gemSockets = GemSockets.NONE,
        power = 80,
        requirements = ParsedRequirements(classes = listOf("Маг"), level = reqLevel),
    )

    @Test
    fun selected_hero_keeps_upgrade_other_hero_gives() {
        val item = ParsedItem(
            name = "Шлем бури",
            slot = Slot.HELMET,
            quality = ItemQuality.LEGENDARY,
            tier = ItemRank.IV,
            gemSockets = GemSockets(total = 3, empty = 3),
            power = 120,
            requirements = ParsedRequirements(classes = listOf("Воин"), level = 40),
        )
        val forWarrior = advisor.evaluateNewItem(
            item,
            baseContext().copy(selectedCharacter = "Воин"),
        ).first()
        assertEquals(Verdict.KEEP, forWarrior.verdict)
        assertEquals("Воин", forWarrior.whomOrWhere)

        val forMage = advisor.evaluateNewItem(
            item,
            baseContext().copy(selectedCharacter = "Маг"),
        ).first()
        assertEquals(Verdict.GIVE, forMage.verdict)
        assertEquals("Воин", forMage.whomOrWhere)
    }

    @Test
    fun stronger_backpack_helmet_blocks_give_and_keep() {
        val item = ParsedItem(
            name = "Тяжёлый шлем",
            slot = Slot.HELMET,
            kind = "шлем",
            quality = ItemQuality.EPIC,
            tier = ItemRank.IV,
            power = 204,
            stats = listOf(
                ParsedStat("health", "Здоровье", value = 64.0, kind = StatKind.BASE),
                ParsedStat("evasion", "Уклонение", value = 29.0, kind = StatKind.AFFIX),
                ParsedStat("visibility", "Заметность", value = 7.0, kind = StatKind.AFFIX),
            ),
            requirements = ParsedRequirements(level = 22, strength = 37),
        )
        val card = warrior.copy(
            level = 30,
            stats = Stats(listOf(StatLine("Сила", total = 50))),
            equipped = warrior.equipped.map {
                if (it.slot == Slot.HELMET) {
                    it.copy(
                        name = "Тяжёлый шлем",
                        quality = ItemQuality.EPIC,
                        rank = ItemRank.III,
                        power = 85,
                        stats = listOf(
                            ParsedStat("health", "Здоровье", value = 40.0, kind = StatKind.BASE),
                        ),
                    )
                } else {
                    it
                }
            },
            backpack = listOf(
                BackpackItem(
                    name = "Тяжёлый шлем",
                    quality = ItemQuality.EPIC,
                    rank = ItemRank.IV,
                    slotHint = Slot.HELMET,
                    itemType = "шлем",
                    stats = listOf(
                        ParsedStat("health", "Здоровье", value = 64.0, kind = StatKind.BASE),
                        ParsedStat("defense", "Защита", value = 36.0, kind = StatKind.AFFIX),
                        ParsedStat("evasion", "Уклонение", value = 29.0, kind = StatKind.AFFIX),
                        ParsedStat("resistance", "Сопротивление", value = 67.0, kind = StatKind.AFFIX),
                    ),
                ),
            ),
        )
        val advice = advisor.evaluateNewItem(
            item,
            AdviceContext(
                characters = listOf(card),
                stash = Stash(notePath = ""),
                selectedCharacter = "Воин",
                profileByClass = mapOf("Воин" to ProfileSelection(profileId = AdviceProfileId.WARRIOR_FISTS)),
            ),
        )
        assertTrue(
            "рюкзачный шлем сильнее скана, got ${advice.map { it.verdict to it.whomOrWhere }}",
            advice.none { it.verdict == Verdict.KEEP || it.verdict == Verdict.GIVE || it.verdict == Verdict.EQUIP },
        )
    }

    @Test
    fun stronger_stash_helmet_blocks_give() {
        val item = ParsedItem(
            name = "Шлем бури",
            slot = Slot.HELMET,
            kind = "шлем",
            quality = ItemQuality.EPIC,
            tier = ItemRank.III,
            power = 90,
            requirements = ParsedRequirements(classes = listOf("Воин"), level = 20),
        )
        val advice = advisor.evaluateNewItem(
            item,
            AdviceContext(
                characters = listOf(warrior),
                stash = Stash(
                    notePath = "тайник",
                    items = listOf(
                        StashItem(
                            name = "Шлем бури",
                            quality = ItemQuality.LEGENDARY,
                            rank = ItemRank.IV,
                            slotHint = Slot.HELMET,
                            itemType = "шлем",
                        ),
                    ),
                ),
                selectedCharacter = "Маг",
            ),
        )
        assertTrue(
            "тайник уже сильнее, got ${advice.map { it.verdict }}",
            advice.none { it.verdict == Verdict.GIVE || it.verdict == Verdict.KEEP || it.verdict == Verdict.EQUIP },
        )
    }

    @Test
    fun heavy_helmet_epic_iv_wrong_set_and_weaker_roll_disassemble() {
        // Лог 0.1.72: Тяжёлый шлем Эпический IV, уклонение 29, заметность 7, без сопротивления.
        // Лучник 20, сила 24+1, лёгкое наголовье; в тайнике своё Эпический IV.
        // Воин/Страж уже держат более сильные тяжёлые IV. Чертёж открыт 0/14.
        val item = ParsedItem(
            name = "Тяжёлый шлем",
            slot = Slot.HELMET,
            kind = "шлем",
            quality = ItemQuality.EPIC,
            tier = ItemRank.IV,
            power = 204,
            stats = listOf(
                ParsedStat("health", "Здоровье", value = 64.0, kind = StatKind.BASE),
                ParsedStat("evasion", "Уклонение", value = 29.0, kind = StatKind.AFFIX),
                ParsedStat("visibility", "Заметность", value = 7.0, kind = StatKind.AFFIX),
            ),
            requirements = ParsedRequirements(
                world = ItemRank.I,
                level = 22,
                strength = 37,
            ),
        )
        val mage = helmetCard(
            name = "Маг(PvE)",
            role = "Маг",
            level = 30,
            stats = Stats(listOf(StatLine("Интеллект", total = 80), StatLine("Сила", total = 20))),
            equipped = EquippedItem(
                slot = Slot.HELMET,
                name = "Волшебный капюшон",
                quality = ItemQuality.EPIC,
                rank = ItemRank.IV,
                power = 201,
                stats = listOf(
                    ParsedStat("mana", "Мана", value = 78.0, kind = StatKind.BASE),
                    ParsedStat("defense", "Защита", value = 33.0, kind = StatKind.AFFIX),
                    ParsedStat("mana", "Мана", value = 47.0, kind = StatKind.AFFIX),
                    ParsedStat("resistance", "Сопротивление", value = 68.0, kind = StatKind.AFFIX),
                ),
            ),
        )
        val warriorCard = helmetCard(
            name = "Воин",
            role = "Воин",
            level = 30,
            stats = Stats(
                listOf(
                    StatLine("Сила", base = 40, fromGear = 10, total = 50),
                ),
            ),
            equipped = EquippedItem(
                slot = Slot.HELMET,
                name = "Тяжёлый шлем",
                quality = ItemQuality.EPIC,
                rank = ItemRank.III,
                power = 85,
                stats = listOf(
                    ParsedStat("health", "Здоровье", value = 40.0, kind = StatKind.BASE),
                    ParsedStat("healthRegen", "Восст. здоровья", value = 1.0, kind = StatKind.AFFIX),
                    ParsedStat("physicalDamageTaken", "Получаемый физ. урон", value = -1.0, kind = StatKind.AFFIX),
                ),
            ),
            backpack = listOf(
                BackpackItem(
                    name = "Тяжёлый шлем",
                    quality = ItemQuality.EPIC,
                    rank = ItemRank.IV,
                    slotHint = Slot.HELMET,
                    itemType = "шлем",
                    stats = listOf(
                        ParsedStat("health", "Здоровье", value = 64.0, kind = StatKind.BASE),
                        ParsedStat("defense", "Защита", value = 36.0, kind = StatKind.AFFIX),
                        ParsedStat("evasion", "Уклонение", value = 29.0, kind = StatKind.AFFIX),
                        ParsedStat("resistance", "Сопротивление", value = 67.0, kind = StatKind.AFFIX),
                    ),
                ),
            ),
        )
        val assassin = helmetCard(
            name = "Убийца",
            role = "Убийца",
            level = 30,
            stats = Stats(listOf(StatLine("Ловкость", total = 70), StatLine("Сила", total = 20))),
            equipped = EquippedItem(
                slot = Slot.HELMET,
                name = "Лёгкое наголовье",
                quality = ItemQuality.EPIC,
                rank = ItemRank.III,
                power = 333,
                stats = listOf(
                    ParsedStat("evasion", "Уклонение", value = 24.0, kind = StatKind.BASE),
                    ParsedStat("health", "Здоровье", value = 42.0, kind = StatKind.AFFIX),
                    ParsedStat("defense", "Защита", value = 17.0, kind = StatKind.AFFIX),
                    ParsedStat("physicalDamageTaken", "Получаемый физ. урон", value = -1.0, kind = StatKind.AFFIX),
                ),
            ),
        )
        val archer = helmetCard(
            name = "Лучник",
            role = "Лучник",
            level = 20,
            recommendedBuild = "кожаный сет",
            stats = Stats(
                listOf(
                    StatLine("Сила", base = 24, fromGear = 1, total = 25),
                    StatLine("Ловкость", total = 60),
                ),
            ),
            equipped = EquippedItem(
                slot = Slot.HELMET,
                name = "Лёгкое наголовье",
                quality = ItemQuality.EPIC,
                rank = ItemRank.II,
                power = 25,
                stats = listOf(
                    ParsedStat("evasion", "Уклонение", value = 14.0, kind = StatKind.BASE),
                    ParsedStat("evasion", "Уклонение", value = 10.0, kind = StatKind.AFFIX),
                    ParsedStat("intellect", "Интеллект", value = 1.0, kind = StatKind.AFFIX),
                    ParsedStat("resistance", "Сопротивление", value = 43.0, kind = StatKind.AFFIX),
                ),
            ),
        )
        val priest = helmetCard(
            name = "Жрец",
            role = "Жрец",
            level = 28,
            stats = Stats(listOf(StatLine("Интеллект", total = 70), StatLine("Сила", total = 18))),
            equipped = EquippedItem(
                slot = Slot.HELMET,
                name = "Волшебный капюшон",
                quality = ItemQuality.RARE,
                rank = ItemRank.III,
                power = 55,
                stats = listOf(
                    ParsedStat("mana", "Мана", value = 44.0, kind = StatKind.BASE),
                    ParsedStat("health", "Здоровье", value = 5.0, kind = StatKind.AFFIX),
                    ParsedStat("intellect", "Интеллект", value = 1.0, kind = StatKind.AFFIX),
                ),
            ),
        )
        val guardian = helmetCard(
            name = "Страж",
            role = "Страж",
            level = 30,
            stats = Stats(listOf(StatLine("Сила", total = 45), StatLine("Живучесть", total = 70))),
            equipped = EquippedItem(
                slot = Slot.HELMET,
                name = "Тяжёлый шлем",
                quality = ItemQuality.EPIC,
                rank = ItemRank.III,
                power = 81,
                stats = listOf(
                    ParsedStat("health", "Здоровье", value = 40.0, kind = StatKind.BASE),
                    ParsedStat("defense", "Защита", value = 7.0, kind = StatKind.AFFIX),
                    ParsedStat("requirementsReduction", "Требования", value = -10.0, kind = StatKind.AFFIX),
                ),
            ),
            backpack = listOf(
                BackpackItem(
                    name = "Тяжёлый шлем",
                    quality = ItemQuality.EPIC,
                    rank = ItemRank.IV,
                    slotHint = Slot.HELMET,
                    itemType = "шлем",
                    stats = listOf(
                        ParsedStat("health", "Здоровье", value = 64.0, kind = StatKind.BASE),
                        ParsedStat("resistance", "Сопротивление", value = 31.0, kind = StatKind.AFFIX),
                        ParsedStat("visibility", "Заметность", value = 2.0, kind = StatKind.AFFIX),
                    ),
                ),
            ),
        )
        val stashItems = Stash(
            notePath = "Ligmar Online/Тайник.md",
            items = listOf(
                StashItem(
                    name = "Лёгкое наголовье",
                    quality = ItemQuality.EPIC,
                    rank = ItemRank.I,
                    slotHint = Slot.HELMET,
                    itemType = "наголовье",
                    stats = listOf(
                        ParsedStat("evasion", "Уклонение", value = 6.0, kind = StatKind.BASE),
                        ParsedStat("health", "Здоровье", value = 5.0, kind = StatKind.AFFIX),
                        ParsedStat("healthRegen", "Восст. здоровья", value = 1.0, kind = StatKind.AFFIX),
                    ),
                ),
                StashItem(
                    name = "Тяжёлый шлем",
                    quality = ItemQuality.EPIC,
                    rank = ItemRank.IV,
                    slotHint = Slot.HELMET,
                    itemType = "шлем",
                    stats = listOf(
                        ParsedStat("health", "Здоровье", value = 64.0, kind = StatKind.BASE),
                        ParsedStat("defense", "Защита", value = 42.0, kind = StatKind.AFFIX),
                        ParsedStat("health", "Здоровье", value = 40.0, kind = StatKind.AFFIX),
                        ParsedStat("visibility", "Заметность", value = 2.0, kind = StatKind.AFFIX),
                    ),
                ),
                StashItem(
                    name = "Лёгкое наголовье",
                    quality = ItemQuality.EPIC,
                    rank = ItemRank.IV,
                    slotHint = Slot.HELMET,
                    itemType = "наголовье",
                    sockets = GemSockets(total = 3, empty = 3),
                    reqLevel = 22,
                    stats = listOf(
                        ParsedStat("evasion", "Уклонение", value = 36.0, kind = StatKind.BASE),
                        ParsedStat("resistance", "Сопротивление", value = 83.0, kind = StatKind.AFFIX),
                    ),
                ),
                StashItem(
                    name = "Волшебный капюшон",
                    quality = ItemQuality.RARE,
                    rank = ItemRank.II,
                    slotHint = Slot.HELMET,
                    itemType = "капюшон",
                    stats = listOf(
                        ParsedStat("mana", "Мана", value = 22.0, kind = StatKind.BASE),
                        ParsedStat("health", "Здоровье", value = 20.0, kind = StatKind.AFFIX),
                        ParsedStat("defense", "Защита", value = 7.0, kind = StatKind.AFFIX),
                        ParsedStat("evasion", "Уклонение", value = 4.0, kind = StatKind.AFFIX),
                    ),
                ),
            ),
        )
        val outcome = advisor.evaluateNewItemOutcome(
            item,
            AdviceContext(
                characters = listOf(mage, warriorCard, assassin, archer, priest, guardian),
                stash = stashItems,
                blueprints = listOf(
                    BlueprintRef(
                        name = "Чертёж: Тяжёлый шлем",
                        notePath = "Ligmar Online/Библиотека/Тяжёлый шлем.md",
                        closed = false,
                        relatedItemHint = "Тяжёлый шлем",
                        recordedAffixes = emptyList(),
                    ),
                ),
                selectedCharacter = "Воин",
            ),
        )
        val top = outcome.advice.first()
        assertEquals(
            "чужой тяжёлый шлем при открытом чертеже должен разбираться, got ${top.verdict}: ${top.why}",
            Verdict.DISASSEMBLE,
            top.verdict,
        )
        assertTrue(
            "не отдавать лучнику, got ${top.whomOrWhere} ${top.verdict}",
            top.whomOrWhere != "Лучник" && top.verdict != Verdict.GIVE && top.verdict != Verdict.KEEP,
        )
        assertTrue(
            "why should mention blueprint or unused, got: ${top.why}",
            top.why.contains("Библиотек") || top.why.contains("чертёж") || top.why.contains("Чертёж"),
        )
        val archerPlace = outcome.placeDecisions.first { it.title == "Лучник" }
        assertTrue(
            "лучник не должен проходить сет/тип/требования, got: ${archerPlace.summary} / ${archerPlace.detail}",
            archerPlace.summary.contains("не подходит") &&
                (
                    archerPlace.detail.contains("тип") ||
                        archerPlace.detail.contains("сет") ||
                        archerPlace.detail.contains("Сила") ||
                        archerPlace.detail.contains("уровень")
                    ),
        )
    }

    @Test
    fun magic_pants_mild_upgrade_not_blocked_by_steel_reserve() {
        // Лог 0.1.92: Волшебные брюки Эпический IV, маг, вклад +7.
        // Стальные брюки в тайнике и в рюкзаке воина того же типа «брюки»,
        // но маг их не наденет — запас чужого сета не должен слать верх в разбор.
        val item = ParsedItem(
            name = "Волшебные брюки",
            slot = Slot.PANTS,
            kind = "брюки",
            quality = ItemQuality.EPIC,
            tier = ItemRank.IV,
            power = 199,
            stats = listOf(
                ParsedStat("defense", "Защита", value = 34.0, kind = StatKind.BASE),
                ParsedStat("resistance", "Сопротивление", value = 322.0, kind = StatKind.BASE),
                ParsedStat("health", "Здоровье", value = 14.0, kind = StatKind.AFFIX),
                ParsedStat("physicalDamageTaken", "Получаемый физ. урон", value = -1.0, kind = StatKind.AFFIX),
            ),
            requirements = ParsedRequirements(
                world = ItemRank.I,
                level = 23,
                strength = 17,
                intellect = 40,
            ),
        )
        val mage = CharacterCard(
            name = "Маг(PvE)",
            notePath = "Ligmar Online/Персонажи/Маг(PvE).md",
            role = "Маг",
            level = 23,
            recommendedBuild = "волшебный сет",
            stats = Stats(
                listOf(
                    StatLine("Сила", total = 17),
                    StatLine("Интеллект", total = 40),
                ),
            ),
            equipped = listOf(
                EquippedItem(
                    slot = Slot.PANTS,
                    name = "Волшебные брюки",
                    quality = ItemQuality.EPIC,
                    rank = ItemRank.IV,
                    power = 196,
                    stats = listOf(
                        ParsedStat("defense", "Защита", value = 34.0, kind = StatKind.BASE),
                        ParsedStat("resistance", "Сопротивление", value = 322.0, kind = StatKind.BASE),
                        ParsedStat("evasion", "Уклонение", value = 19.0, kind = StatKind.AFFIX),
                    ),
                ),
            ),
        )
        val warriorCard = CharacterCard(
            name = "Воин",
            notePath = "Ligmar Online/Персонажи/Воин.md",
            role = "Воин",
            level = 30,
            stats = Stats(listOf(StatLine("Сила", total = 50))),
            equipped = listOf(
                EquippedItem(
                    slot = Slot.PANTS,
                    name = "Стальные брюки",
                    quality = ItemQuality.EPIC,
                    rank = ItemRank.III,
                    power = 81,
                    stats = listOf(
                        ParsedStat("defense", "Защита", value = 206.0, kind = StatKind.BASE),
                        ParsedStat("resistance", "Сопротивление", value = 88.0, kind = StatKind.BASE),
                    ),
                ),
            ),
            backpack = listOf(
                BackpackItem(
                    name = "Стальные брюки",
                    quality = ItemQuality.EPIC,
                    rank = ItemRank.IV,
                    slotHint = Slot.PANTS,
                    itemType = "брюки",
                    power = 201,
                    stats = listOf(
                        ParsedStat("defense", "Защита", value = 321.0, kind = StatKind.BASE),
                        ParsedStat("resistance", "Сопротивление", value = 136.0, kind = StatKind.BASE),
                        ParsedStat("evasion", "Уклонение", value = 34.0, kind = StatKind.AFFIX),
                        ParsedStat("resistance", "Сопротивление", value = 57.0, kind = StatKind.AFFIX),
                    ),
                ),
            ),
        )
        val advice = advisor.evaluateNewItem(
            item,
            AdviceContext(
                characters = listOf(mage, warriorCard),
                stash = Stash(
                    notePath = "Ligmar Online/Тайник.md",
                    items = listOf(
                        StashItem(
                            name = "Стальные брюки",
                            quality = ItemQuality.EPIC,
                            rank = ItemRank.IV,
                            slotHint = Slot.PANTS,
                            itemType = "брюки",
                            power = 200,
                            stats = listOf(
                                ParsedStat("defense", "Защита", value = 321.0, kind = StatKind.BASE),
                                ParsedStat("resistance", "Сопротивление", value = 136.0, kind = StatKind.BASE),
                                ParsedStat("resistance", "Сопротивление", value = 73.0, kind = StatKind.AFFIX),
                                ParsedStat("strength", "Сила", value = 1.0, kind = StatKind.AFFIX),
                            ),
                        ),
                    ),
                ),
                blueprints = emptyList(),
                selectedCharacter = "Маг",
            ),
        )
        val top = advice.first()
        assertEquals(
            "небольшое улучшение мага не должно гаситься стальными брюками, got ${top.verdict}: ${top.why}",
            Verdict.KEEP,
            top.verdict,
        )
        assertEquals("Маг(PvE)", top.whomOrWhere)
        assertTrue(
            "ожидали Оставить, не Отдать и не Разобрать, got ${top.verdict}",
            top.verdict != Verdict.GIVE && top.verdict != Verdict.DISASSEMBLE,
        )
    }

    private fun helmetCard(
        name: String,
        role: String,
        level: Int,
        stats: Stats,
        equipped: EquippedItem,
        backpack: List<BackpackItem> = emptyList(),
        recommendedBuild: String? = null,
    ): CharacterCard = CharacterCard(
        name = name,
        notePath = "Ligmar Online/Персонажи/$name.md",
        role = role,
        level = level,
        recommendedBuild = recommendedBuild,
        stats = stats,
        equipped = listOf(equipped),
        backpack = backpack,
    )

    private fun readFixture(path: String): String {
        val stream = requireNotNull(javaClass.classLoader?.getResourceAsStream(path)) {
            "fixture missing: $path"
        }
        return stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
    }
}
