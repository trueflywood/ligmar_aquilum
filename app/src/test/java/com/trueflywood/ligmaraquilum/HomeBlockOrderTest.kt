package com.trueflywood.ligmaraquilum

import android.net.Uri
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import com.trueflywood.ligmaraquilum.ligmar.advice.Advice
import com.trueflywood.ligmaraquilum.ligmar.advice.AdviceOutcome
import com.trueflywood.ligmaraquilum.ligmar.advice.AdviceRunLogStore
import com.trueflywood.ligmaraquilum.ligmar.advice.PlaceDecision
import com.trueflywood.ligmaraquilum.ligmar.advice.PlaceKind
import com.trueflywood.ligmaraquilum.ligmar.advice.ReviewAdvice
import com.trueflywood.ligmaraquilum.ligmar.advice.StatsReview
import com.trueflywood.ligmaraquilum.ligmar.advice.Verdict
import com.trueflywood.ligmaraquilum.ligmar.inventory.InventoryText
import com.trueflywood.ligmaraquilum.ligmar.inventory.InventoryWriter
import com.trueflywood.ligmaraquilum.ligmar.inventory.ItemRef
import com.trueflywood.ligmaraquilum.ligmar.inventory.Move
import com.trueflywood.ligmaraquilum.ligmar.inventory.MoveKind
import com.trueflywood.ligmaraquilum.ligmar.inventory.Place
import com.trueflywood.ligmaraquilum.ligmar.model.ItemQuality
import com.trueflywood.ligmaraquilum.ligmar.model.ItemRank
import com.trueflywood.ligmaraquilum.ligmar.model.ParsedItem
import com.trueflywood.ligmaraquilum.ligmar.model.ParsedRequirements
import com.trueflywood.ligmaraquilum.ligmar.model.ParsedStat
import com.trueflywood.ligmaraquilum.ligmar.model.Slot
import com.trueflywood.ligmaraquilum.ligmar.persist.ScreenStateStore
import com.trueflywood.ligmaraquilum.ligmar.persist.ScreenStateStore.HomeCardState
import com.trueflywood.ligmaraquilum.ligmar.write.ItemNoteWriter
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config

/** Порядок блоков на главном экране: совет, запись в Aquilum, советы после перемещения. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [26])
class HomeBlockOrderTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val path = "Ligmar Online/Персонажи/Воин.md"

    private val belt = ParsedItem(
        name = "Легкий пояс",
        power = 85,
        slotLabel = "Пояс",
        slot = Slot.BELT,
        tier = ItemRank.III,
        quality = ItemQuality.EPIC,
        stats = listOf(ParsedStat("defense", "Защита", value = 18.0)),
        requirements = ParsedRequirements(world = ItemRank.II, level = 20, classes = listOf("Воин")),
    )

    private val written = InventoryText.outcome(
        InventoryWriter.Outcome(true, listOf("Легкий пояс добавлен в рюкзак"), sync = ItemNoteWriter.Sync.Done, touched = true),
    )

    private val review = StatsReview(
        character = "Воин",
        changes = emptyList(),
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
                why = "лучше надетого",
                move = Move(MoveKind.EQUIP, ItemRef(Place.BACKPACK, path, "Легкий пояс", "Эпический III", "Защита 18"), path, number = 1),
                instance = "k",
            ),
        ),
        waiting = emptyList(),
        flasksReviewed = false,
    )

    private val advice = AdviceOutcome(listOf(Advice(Verdict.KEEP, "Оставить", WHY, "Воин")))
    private val saved = HomeCardState(status = written, added = true, review = review)

    @Before
    fun reset() {
        SharedImageStore.clear(context)
        ScreenStateStore.clearHome(context.filesDir)
        AdviceRunLogStore.clear(context.filesDir)
    }

    private fun saveScreen(vararg cards: Triple<ParsedItem, AdviceOutcome, HomeCardState>) {
        val file = File(context.cacheDir, "belt.png").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val ids = SharedImageStore.importAll(context, listOf(Uri.fromFile(file))).map { it.id }
        ScreenStateStore.saveHome(
            context.filesDir,
            ids,
            cards.map { (item) -> ScreenStateStore.SavedCardInput(ids, false, item, item, "Карточка: ${item.name}", null) },
            cards.map { (item, outcome) -> item to outcome },
            cards.map { it.third },
        )
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun launch(): ActivityController<MainActivity> =
        Robolectric.buildActivity(MainActivity::class.java).setup().also { idle() }

    private fun ActivityController<MainActivity>.close() {
        pause().stop().destroy()
        idle()
    }

    private fun ActivityController<MainActivity>.home(): View = get().findViewById(R.id.homeRoot)

    /** Видимые надписи сверху вниз. */
    private fun visible(view: View): List<TextView> = when {
        view.visibility != View.VISIBLE -> emptyList()
        view is TextView -> listOf(view)
        view is ViewGroup -> (0 until view.childCount).flatMap { visible(view.getChildAt(it)) }
        else -> emptyList()
    }

    private fun texts(view: View) = visible(view).map { it.text.toString() }

    private fun assertOrder(view: View, vararg expected: String) {
        val shown = texts(view)
        var from = 0
        for (text in expected) {
            val at = (from until shown.size).firstOrNull { shown[it].startsWith(text) }
            assertTrue("«$text» не найден после позиции $from: $shown", at != null)
            from = at!! + 1
        }
    }

    private fun click(view: View, text: String) {
        visible(view).first { it.text.toString() == text }.performClick()
        idle()
    }

    private fun assertSavedOrder(home: View) {
        assertOrder(home, "Предмет", "Карточка: Легкий пояс", "Добавлено в инвентарь", "Совет", WHY, written, REVIEW, "Выполнить")
        assertEquals(1, texts(home).count { it == written })
        assertEquals(1, texts(home).count { it == REVIEW })
    }

    @Test
    fun restored_screen_shows_advice_then_write_then_review() {
        assertTrue(written.startsWith("Записано в Aquilum:"))
        saveScreen(Triple(belt, advice, saved))
        val screen = launch()
        assertSavedOrder(screen.home())
        screen.close()
    }

    @Test
    fun order_survives_recreation_and_restart() {
        saveScreen(Triple(belt, advice, saved))
        val screen = launch()
        screen.recreate()
        idle()
        assertSavedOrder(screen.home())
        screen.close()

        val again = launch()
        assertSavedOrder(again.home())
        again.close()
    }

    @Test
    fun blocks_of_every_card_stay_below_advice() {
        AdviceRunLogStore.write(context.filesDir, "лог")
        val other = belt.copy(name = "Тяжелый пояс")
        val dismantle = advice.copy(dismantleWhy = PlaceDecision("Разбор", PlaceKind.DISMANTLE, "нет чертежа", "текст"))
        saveScreen(Triple(belt, dismantle, saved), Triple(other, advice, saved.copy(status = "Вторая запись")))
        val screen = launch()
        assertOrder(
            screen.home(),
            "Совет", WHY, WHY, written, REVIEW, "Вторая запись", REVIEW, "Выгрузить лог совета", "Почему разобрать",
        )
        screen.close()
    }

    @Test
    fun new_inventory_status_appears_below_advice() {
        saveScreen(Triple(belt, advice, HomeCardState()))
        val screen = launch()
        val results = screen.home().findViewById<ViewGroup>(R.id.inventoryResults)
        assertEquals(View.GONE, results.getChildAt(0).visibility)

        click(screen.home(), "Добавить в инвентарь")
        assertOrder(screen.home(), "Совет", WHY, NO_ACCESS)
        assertEquals(listOf(NO_ACCESS), texts(results))
        screen.close()
    }

    @Test
    fun run_button_keeps_status_above_review() {
        saveScreen(Triple(belt, advice, saved))
        val screen = launch()
        click(screen.home(), "Выполнить")
        assertOrder(screen.home(), "Совет", WHY, NO_ACCESS, REVIEW, "Выполнить")
        screen.close()
    }

    @Test
    fun save_to_base_status_stays_on_card_and_replaces_previous() {
        saveScreen(Triple(belt, advice, saved))
        val screen = launch()
        click(screen.home(), "Сохранить в базу")
        assertOrder(screen.home(), "Сохранить в базу", context.getString(R.string.save_item_no_access), "Совет", WHY, REVIEW)
        assertTrue(written !in texts(screen.home()))

        click(screen.home(), "Выполнить")
        assertOrder(screen.home(), "Совет", WHY, NO_ACCESS, REVIEW)
        assertTrue(context.getString(R.string.save_item_no_access) !in texts(screen.home()))
        screen.close()
    }

    @Test
    fun clear_removes_blocks() {
        saveScreen(Triple(belt, advice, saved))
        val screen = launch()
        click(screen.home(), "Очистить")
        val shown = texts(screen.home())
        assertTrue(written !in shown && REVIEW !in shown)
        screen.close()
    }

    private companion object {
        const val WHY = "причина основного совета"
        const val REVIEW = "Советы после перемещения"
        const val NO_ACCESS = "Для изменения инвентаря нужен доступ к Aquilum."
    }
}
