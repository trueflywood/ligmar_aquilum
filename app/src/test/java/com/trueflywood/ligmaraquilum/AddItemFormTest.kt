package com.trueflywood.ligmaraquilum

import android.view.View
import android.widget.RadioButton
import com.trueflywood.ligmaraquilum.ligmar.advice.Advice
import com.trueflywood.ligmaraquilum.ligmar.advice.AdviceOutcome
import com.trueflywood.ligmaraquilum.ligmar.advice.Verdict
import com.trueflywood.ligmaraquilum.ligmar.inventory.AddItemChoice
import com.trueflywood.ligmaraquilum.ligmar.inventory.InventoryOwner
import com.trueflywood.ligmaraquilum.ligmar.inventory.InventorySnapshot
import com.trueflywood.ligmaraquilum.ligmar.inventory.Placement
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [26])
class AddItemFormTest {
    private val snapshot = InventorySnapshot(
        listOf(
            InventoryOwner("w.md", "Воин", false, used = 14),
            InventoryOwner("g.md", "Страж", false, used = 21),
            InventoryOwner("s.md", "Тайник", true),
        ),
    )

    private fun form(outcome: AdviceOutcome?) =
        AddItemForm(RuntimeEnvironment.getApplication(), AddItemChoice(snapshot, outcome, "Воин"))

    private fun AddItemForm.recipient(i: Int) = recipients.getChildAt(i).performClick()
    private fun AddItemForm.place(i: Int) = places.getChildAt(i).performClick()
    private fun AddItemForm.checked() = places.findViewById<RadioButton>(places.checkedRadioButtonId).text.toString()

    private val keep = AdviceOutcome(listOf(Advice(Verdict.KEEP, "Оставить", "", "Воин")), equipFor = listOf("Воин"))

    @Test
    fun two_options_with_backpack_by_default() {
        val f = form(null)
        assertEquals(listOf("Надеть", "В рюкзак"), (0 until f.places.childCount).map { (f.places.getChildAt(it) as RadioButton).text.toString() })
        assertEquals("В рюкзак", f.checked())
    }

    @Test
    fun manual_choice_and_recipient_switch() {
        val f = form(keep)
        assertEquals("Надеть", f.checked())
        f.place(1)
        assertEquals(Placement.BACKPACK, f.choice.placement)
        f.recipient(0)
        assertEquals("В рюкзак", f.checked())
        f.recipient(1)
        assertEquals("В рюкзак", f.checked())
        f.place(0)
        assertEquals(Placement.EQUIP, f.choice.placement)
        f.recipient(0)
        f.recipient(1)
        assertEquals("В рюкзак", f.checked())
        assertEquals(Placement.BACKPACK, f.choice.placement)
        f.recipient(0)
        assertEquals("Надеть", f.checked())
        assertEquals(Placement.EQUIP, f.choice.placement)
    }

    @Test
    fun stash_hides_group() {
        val f = form(keep)
        f.recipient(2)
        assertEquals(View.GONE, f.placeTitle.visibility)
        assertEquals(View.GONE, f.places.visibility)
        assertNull(f.choice.target)
        f.recipient(0)
        assertEquals(View.VISIBLE, f.places.visibility)
        assertEquals("Надеть", f.checked())
    }
}
