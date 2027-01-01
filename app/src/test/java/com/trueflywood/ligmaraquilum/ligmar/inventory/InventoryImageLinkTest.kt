package com.trueflywood.ligmaraquilum.ligmar.inventory

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class InventoryImageLinkTest {
    @Test
    fun wiki_link_gives_the_file_name() {
        assertEquals("кастеты-обычный-ii.png", InventoryImageLink.path("![[кастеты-обычный-ii.png]]"))
        assertEquals("молот-эпический-iv.png", InventoryImageLink.path("![[молот-эпический-iv.png]]"))
        assertEquals("Files/схема.png", InventoryImageLink.path("![[Files/схема.png]]"))
        assertEquals("кастеты-обычный-ii.png", InventoryImageLink.path("![[кастеты-обычный-ii.png|48]]"))
    }

    @Test
    fun row_without_a_picture_has_no_file() {
        assertNull(InventoryImageLink.path(""))
        assertNull(InventoryImageLink.path("   "))
        assertNull(InventoryImageLink.path("<!--q-empty-->"))
        assertNull(InventoryImageLink.path("—"))
        assertNull(InventoryImageLink.path("[[Кастеты]]"))
    }

    @Test
    fun live_inventory_rows_keep_the_raw_image_cell() {
        val warrior = fixture("fixtures/ligmar/warrior-fists.md")
        val stash = fixture("fixtures/ligmar/stash-live.md")
        val card = InventoryFormat.character(InventoryFormat.Doc(warrior))
        val worn = InventoryFormat.equippedItem(card.equipped.rows[0])
        assertEquals("![[кастеты-обычный-ii.png]]", worn!!.image)
        assertEquals("кастеты-обычный-ii.png", InventoryImageLink.path(worn.image))
        val bag = InventoryFormat.backpackItem(card.backpack.rows[0])
        assertEquals("тяжёлые-рукавицы-редкий-iii.png", InventoryImageLink.path(bag!!.image))
        val stored = InventoryFormat.stashItem(InventoryFormat.stash(InventoryFormat.Doc(stash)).rows[0])
        assertEquals("молот-эпический-iv.png", InventoryImageLink.path(stored!!.image))
        assertNull(InventoryFormat.equippedItem(InventoryFormat.TableRow(0, "", listOf("<!--q-empty-->", "[[Оружие]]", "[[—]]", "—", "—"))))
    }

    private fun fixture(path: String): String {
        val stream = checkNotNull(javaClass.classLoader!!.getResourceAsStream(path)) { path }
        return stream.bufferedReader().readText()
    }
}
