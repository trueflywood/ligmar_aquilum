package com.trueflywood.ligmaraquilum.ligmar.persist

import android.graphics.Bitmap
import com.trueflywood.ligmaraquilum.ligmar.advice.Advice
import com.trueflywood.ligmaraquilum.ligmar.advice.AdviceOutcome
import com.trueflywood.ligmaraquilum.ligmar.advice.PlaceDecision
import com.trueflywood.ligmaraquilum.ligmar.advice.PlaceKind
import com.trueflywood.ligmaraquilum.ligmar.advice.ReviewAdvice
import com.trueflywood.ligmaraquilum.ligmar.advice.ReviewBaseline
import com.trueflywood.ligmaraquilum.ligmar.advice.ReviewFollowUp
import com.trueflywood.ligmaraquilum.ligmar.advice.StatsReview
import com.trueflywood.ligmaraquilum.ligmar.advice.Verdict
import com.trueflywood.ligmaraquilum.ligmar.inventory.ItemRef
import com.trueflywood.ligmaraquilum.ligmar.inventory.Move
import com.trueflywood.ligmaraquilum.ligmar.inventory.MoveKind
import com.trueflywood.ligmaraquilum.ligmar.inventory.Place
import com.trueflywood.ligmaraquilum.ligmar.model.GemSockets
import com.trueflywood.ligmaraquilum.ligmar.model.IntRect
import com.trueflywood.ligmaraquilum.ligmar.model.ItemQuality
import com.trueflywood.ligmaraquilum.ligmar.model.ItemRank
import com.trueflywood.ligmaraquilum.ligmar.model.ParsedItem
import com.trueflywood.ligmaraquilum.ligmar.model.ParsedRequirements
import com.trueflywood.ligmaraquilum.ligmar.model.ParsedStat
import com.trueflywood.ligmaraquilum.ligmar.model.Slot
import com.trueflywood.ligmaraquilum.ligmar.model.StatKind
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Состояние экранов переживает «перезапуск»: новый экземпляр хранилища читает то же с диска. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [26])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ScreenStateStoreTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val root: File get() = tmp.root

    private val belt = ParsedItem(
        name = "Легкий пояс",
        power = 85,
        slotLabel = "Пояс",
        slot = Slot.BELT,
        tier = ItemRank.III,
        quality = ItemQuality.EPIC,
        enchant = 2,
        stats = listOf(
            ParsedStat("defense", "Защита", value = 18.0),
            ParsedStat("strength", "Сила", value = 4.0, min = 1.0, max = 6.0, kind = StatKind.AFFIX),
        ),
        gemSockets = GemSockets.of(2, 1),
        requirements = ParsedRequirements(world = ItemRank.II, level = 20, strength = 10, classes = listOf("Воин")),
        iconBounds = IntRect(1, 2, 30, 40),
        rawOcrText = "Легкий пояс",
        confidence = 0.8f,
        aquilumNotePath = "Ligmar Online/Предметы/Пояс/Легкий пояс.md",
    )

    private fun review() = StatsReview(
        character = "Воин",
        changes = listOf("Сила 10 → 12"),
        advice = listOf(
            ReviewAdvice(
                verdict = Verdict.EQUIP,
                action = "Надеть",
                item = "Легкий пояс",
                whom = "Воин",
                slot = "Пояс",
                where = "в рюкзаке Воина",
                current = "Верёвка",
                access = null,
                why = "лучше",
                move = Move(
                    kind = MoveKind.EQUIP,
                    item = ItemRef(Place.BACKPACK, "Ligmar Online/Персонажи/Воин.md", "Легкий пояс", "Эпический III", "Защита 18"),
                    target = "Ligmar Online/Персонажи/Воин.md",
                    number = 1,
                ),
                instance = "k",
            ),
        ),
        waiting = listOf("Шлем"),
        flasksReviewed = false,
    )

    @Test
    fun home_state_survives_restart_with_icon() {
        val icon = Bitmap.createBitmap(4, 5, Bitmap.Config.ARGB_8888)
        val outcome = AdviceOutcome(
            advice = listOf(Advice(Verdict.GIVE, "Отдать", "лучше воину", "Воин", "Легкий пояс")),
            placeDecisions = listOf(PlaceDecision("Воин", PlaceKind.CHARACTER, "Δ +3", "подробно")),
            dismantleWhy = PlaceDecision("Почему разобрать", PlaceKind.DISMANTLE, "нет чертежа", "текст"),
            comparisonHint = "сравните",
        )
        ScreenStateStore.saveHome(
            root,
            listOf("s1"),
            listOf(ScreenStateStore.SavedCardInput(listOf("s1"), false, belt, belt.copy(aquilumNotePath = null), "сводка", icon)),
            listOf(belt to outcome),
            listOf(ScreenStateStore.HomeCardState()),
        )

        val loaded = ScreenStateStore.loadHome(root)
        assertNotNull(loaded)
        loaded!!
        assertEquals(listOf("s1"), loaded.screenshotIds)
        assertEquals(belt, loaded.cards.single().item)
        assertEquals(belt.copy(aquilumNotePath = null), loaded.cards.single().recognized)
        assertEquals("сводка", loaded.cards.single().summary)
        assertEquals(listOf(belt to outcome), loaded.advice)
        val restoredIcon = ScreenStateStore.loadIcon(root, loaded.cards.single().iconFile!!)
        assertNotNull(restoredIcon)
        assertEquals(4, restoredIcon!!.width)
        assertEquals(5, restoredIcon.height)
    }

    @Test
    fun new_recognition_replaces_previous_and_card_state_updates() {
        val card = ScreenStateStore.SavedCardInput(listOf("s1"), false, belt, belt, "первая", null)
        ScreenStateStore.saveHome(root, listOf("s1"), listOf(card), emptyList(), listOf(ScreenStateStore.HomeCardState()))
        ScreenStateStore.saveHomeCardStates(
            root,
            listOf("s1"),
            listOf(ScreenStateStore.HomeCardState(status = "Добавлено", added = true, review = review())),
        )
        assertEquals(review(), ScreenStateStore.loadHome(root)!!.cardStates.single().review)
        assertTrue(ScreenStateStore.loadHome(root)!!.cardStates.single().added)

        // Статусы для других скриншотов не записываются.
        ScreenStateStore.saveHomeCardStates(root, listOf("other"), listOf(ScreenStateStore.HomeCardState(status = "x")))
        assertEquals("Добавлено", ScreenStateStore.loadHome(root)!!.cardStates.single().status)

        val next = belt.copy(name = "Тяжелый пояс")
        ScreenStateStore.saveHome(
            root,
            listOf("s2"),
            listOf(ScreenStateStore.SavedCardInput(listOf("s2"), false, next, next, "вторая", null)),
            emptyList(),
            listOf(ScreenStateStore.HomeCardState()),
        )
        val loaded = ScreenStateStore.loadHome(root)!!
        assertEquals(listOf("s2"), loaded.screenshotIds)
        assertEquals("вторая", loaded.cards.single().summary)
        assertNull(loaded.cardStates.single().review)

        ScreenStateStore.clearHome(root)
        assertNull(ScreenStateStore.loadHome(root))
    }

    @Test
    fun inventory_and_character_stats_reviews_survive_restart() {
        assertNull(ScreenStateStore.loadInventory(root))
        ScreenStateStore.saveInventory(root, ScreenStateStore.InventoryState("Перемещено", review()))
        val inventory = ScreenStateStore.loadInventory(root)!!
        assertEquals("Перемещено", inventory.status)
        assertEquals(review(), inventory.review)
        ScreenStateStore.saveInventory(root, ScreenStateStore.InventoryState(null, null))
        assertNull(ScreenStateStore.loadInventory(root))

        ScreenStateStore.saveCharacterStats(
            root,
            mapOf(
                "warrior" to ScreenStateStore.CharacterStatsTabState("Сохранено", "Советы", review()),
                "mage" to ScreenStateStore.CharacterStatsTabState(),
            ),
        )
        val tabs = ScreenStateStore.loadCharacterStats(root)
        assertEquals(setOf("warrior"), tabs.keys)
        assertEquals(review(), tabs.getValue("warrior").advice)
        assertEquals("Сохранено", tabs.getValue("warrior").status)
    }

    @Test
    fun follow_up_survives_restart_and_old_chains_are_cut() {
        val path = "Ligmar Online/Персонажи/Воин.md"
        val saved = review().copy(followUp = ReviewFollowUp(setOf(Slot.BELT), mapOf(path to ReviewBaseline(20, mapOf("Сила" to 10), true))))
        ScreenStateStore.saveInventory(root, ScreenStateStore.InventoryState(null, saved))
        assertEquals(saved, ScreenStateStore.loadInventory(root)!!.review)

        val equip = review().advice.single()
        val ref = equip.move!!.item.copy(place = Place.EQUIPPED, name = "Верёвка")
        val dependent = equip.copy(verdict = Verdict.SELL, action = "Продать", item = "Верёвка",
            move = Move(MoveKind.SELL, ref, path, afterReplacement = true, replacement = equip.move!!.item))
        val old = PersistJson.review(review().copy(advice = listOf(equip, dependent))).apply { remove("followUp") }
        assertEquals(listOf(equip), PersistJson.review(old).advice)
    }

    @Test
    fun saved_lists_collapse_to_one_advice() {
        val path = "Ligmar Online/Персонажи/Воин.md"
        val equip = review().advice.single()
        val other = equip.copy(verdict = Verdict.SELL, action = "Продать", item = "Меч", slot = "Оружие",
            move = Move(MoveKind.SELL, equip.move!!.item.copy(name = "Меч"), path))
        val list = review().copy(advice = listOf(equip, other), followUp = ReviewFollowUp(setOf(Slot.BELT, Slot.WEAPON)))

        ScreenStateStore.saveInventory(root, ScreenStateStore.InventoryState(null, list))
        assertEquals(list.copy(advice = listOf(equip)), ScreenStateStore.loadInventory(root)!!.review)

        ScreenStateStore.saveCharacterStats(root, mapOf("warrior" to ScreenStateStore.CharacterStatsTabState(null, "Советы", list)))
        assertEquals(listOf(equip), ScreenStateStore.loadCharacterStats(root).getValue("warrior").advice!!.advice)

        val card = ScreenStateStore.SavedCardInput(listOf("s1"), false, belt, belt, "сводка", null)
        ScreenStateStore.saveHome(root, listOf("s1"), listOf(card), emptyList(), listOf(ScreenStateStore.HomeCardState(review = list)))
        assertEquals(listOf(equip), ScreenStateStore.loadHome(root)!!.cardStates.single().review!!.advice)

        val legacy = PersistJson.review(PersistJson.review(list).apply { remove("followUp") })
        assertEquals(listOf(equip), legacy.advice)
        assertEquals(setOf(Slot.BELT, Slot.WEAPON), legacy.followUp.slots)
    }

    @Test
    fun broken_file_is_ignored() {
        ScreenStateStore.dir(root).mkdirs()
        File(ScreenStateStore.dir(root), "home.json").writeText("{broken")
        assertNull(ScreenStateStore.loadHome(root))
        assertTrue(ScreenStateStore.loadCharacterStats(root).isEmpty())
    }
}
