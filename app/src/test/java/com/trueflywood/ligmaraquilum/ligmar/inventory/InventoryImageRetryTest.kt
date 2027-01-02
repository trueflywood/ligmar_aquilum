package com.trueflywood.ligmaraquilum.ligmar.inventory

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InventoryImageRetryTest {
    @Test
    fun priest_chest_picks_the_file_next_to_the_note() {
        val error =
            "Несколько картинок с таким именем, укажите путь: " +
                "Files/волшебная-мантия-эпический-iii.png, " +
                "Ligmar Online/Files/волшебная-мантия-эпический-iii.png"
        assertEquals(
            listOf(
                "Files/волшебная-мантия-эпический-iii.png",
                "Ligmar Online/Files/волшебная-мантия-эпический-iii.png",
            ),
            InventoryImageRetry.paths(error),
        )
        assertEquals(
            "Ligmar Online/Files/волшебная-мантия-эпический-iii.png",
            InventoryImageRetry.closest(error, "Ligmar Online/Персонажи/Жрец.md"),
        )
    }

    @Test
    fun refusal_without_paths_does_not_guess() {
        assertTrue(InventoryImageRetry.paths("Несколько картинок с таким именем, укажите путь:").isEmpty())
        assertNull(
            InventoryImageRetry.closest(
                "Несколько картинок с таким именем, укажите путь:",
                "Ligmar Online/Персонажи/Жрец.md",
            ),
        )
        assertNull(
            InventoryImageRetry.closest(
                "Несколько картинок с таким именем, укажите путь: ",
                "Ligmar Online/Персонажи/Жрец.md",
            ),
        )
        assertNull(InventoryImageRetry.closest("Картинка не найдена: посох.png", "Ligmar Online/Персонажи/Жрец.md"))
    }
}
