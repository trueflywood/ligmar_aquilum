package com.trueflywood.ligmaraquilum.ligmar.inventory

import com.trueflywood.ligmaraquilum.ligmar.advice.AdviceRunLogStore
import java.io.File
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InventoryIconLogTest {
    @Test
    fun failed_icon_line_keeps_cell_error_and_uri() {
        val text = InventoryIconLog.format(
            appVersion = "0.1.107",
            workspace = null,
            recordedAt = Instant.parse("2027-01-01T21:00:00Z"),
            traces = listOf(
                InventoryIconTrace(
                    notePath = "Ligmar Online/Персонажи/Маг(PvE).md",
                    place = "надето",
                    label = "Посох (Редкий III)",
                    cell = "![[посох-редкий-iii.png]]",
                    file = "посох-редкий-iii.png",
                    exportCalled = true,
                    responseOk = false,
                    error = "Картинка не найдена: посох-редкий-iii.png",
                ),
                InventoryIconTrace(
                    notePath = "Ligmar Online/Персонажи/Маг(PvE).md",
                    place = "надето",
                    label = "Плащ (Редкий III)",
                    cell = "",
                    file = null,
                    exportCalled = false,
                    error = "в ячейке нет имени файла картинки",
                ),
            ),
        )
        assertTrue(text.contains("путь заметки: Ligmar Online/Персонажи/Маг(PvE).md"))
        assertTrue(text.contains("ячейка: ![[посох-редкий-iii.png]]"))
        assertTrue(text.contains("файл: посох-редкий-iii.png"))
        assertTrue(text.contains("вызов export_image: да"))
        assertTrue(text.contains("ответ: ошибка: Картинка не найдена: посох-редкий-iii.png"))
        assertTrue(text.contains("uri: нет"))
        assertTrue(text.contains("поток: нет"))
        assertTrue(text.contains("картинка: нет"))
        assertTrue(text.contains("вызов export_image: нет"))
        assertTrue(text.contains("ячейка: пусто"))
        assertTrue(text.contains("ответ: ошибка: в ячейке нет имени файла картинки"))
        assertFalse(text.contains("PNG"))
    }

    @Test
    fun decoded_icon_records_uri_stream_and_bitmap() {
        val text = InventoryIconLog.format(
            appVersion = "0.1.107",
            workspace = "Личная",
            traces = listOf(
                InventoryIconTrace(
                    notePath = "Ligmar Online/Тайник.md",
                    place = "тайник",
                    label = "Молот (Эпический IV)",
                    cell = "![[молот-эпический-iv.png]]",
                    file = "молот-эпический-iv.png",
                    exportCalled = true,
                    responseOk = true,
                    uri = "content://com.dmitriy.aquilum.api/export/token/молот-эпический-iv.png",
                    streamOpened = true,
                    decoded = true,
                ),
            ),
        )
        assertTrue(text.contains("workspace: Личная"))
        assertTrue(text.contains("ответ: ok"))
        assertTrue(text.contains("uri: content://com.dmitriy.aquilum.api/export/token/молот-эпический-iv.png"))
        assertTrue(text.contains("поток: да"))
        assertTrue(text.contains("картинка: да"))
        assertFalse(text.contains("ошибка потока:"))
    }

    @Test
    fun ok_export_prints_saved_stream_error() {
        val text = InventoryIconLog.format(
            appVersion = "0.1.108",
            workspace = null,
            traces = listOf(
                InventoryIconTrace(
                    notePath = "Ligmar Online/Персонажи/Маг(PvE).md",
                    place = "надето",
                    label = "Посох (Редкий III)",
                    cell = "![[посох-редкий-iii.png]]",
                    file = "посох-редкий-iii.png",
                    exportCalled = true,
                    responseOk = true,
                    uri = "content://com.dmitriy.aquilum.api/export/token/посох-редкий-III.png",
                    streamOpened = false,
                    decoded = false,
                    error = "Нет временного права чтения этой картинки",
                ),
            ),
        )
        assertTrue(text.contains("ответ: ok"))
        assertTrue(text.contains("uri: content://com.dmitriy.aquilum.api/export/token/посох-редкий-III.png"))
        assertTrue(text.contains("поток: нет"))
        assertTrue(text.contains("ошибка потока: Нет временного права чтения этой картинки"))
        assertTrue(text.contains("картинка: нет"))
        assertFalse(text.contains("PNG"))
    }

    @Test
    fun retry_after_duplicate_name_keeps_first_refusal() {
        val text = InventoryIconLog.format(
            appVersion = "0.1.109",
            workspace = null,
            traces = listOf(
                InventoryIconTrace(
                    notePath = "Ligmar Online/Персонажи/Жрец.md",
                    place = "надето",
                    label = "Волшебная мантия (Эпический III — скрытность)",
                    cell = "![[волшебная-мантия-эпический-iii.png]]",
                    file = "волшебная-мантия-эпический-iii.png",
                    exportCalled = true,
                    responseOk = true,
                    firstError = "Несколько картинок с таким именем, укажите путь: Files/волшебная-мантия-эпический-iii.png, Ligmar Online/Files/волшебная-мантия-эпический-iii.png",
                    retryPath = "Ligmar Online/Files/волшебная-мантия-эпический-iii.png",
                    retryOk = true,
                    uri = "content://com.dmitriy.aquilum.api/export/token/мантия.png",
                    streamOpened = true,
                    decoded = true,
                ),
            ),
        )
        assertTrue(text.contains("ответ: ошибка: Несколько картинок с таким именем, укажите путь: Files/волшебная-мантия-эпический-iii.png, Ligmar Online/Files/волшебная-мантия-эпический-iii.png"))
        assertTrue(text.contains("повтор export_image: Ligmar Online/Files/волшебная-мантия-эпический-iii.png"))
        assertTrue(text.contains("ответ повтора: ok"))
        assertTrue(text.contains("картинка: да"))
    }

    @Test
    fun advice_rewrite_keeps_icon_section() {
        val root = File.createTempFile("advice-log", "dir").apply {
            delete()
            mkdirs()
        }
        try {
            AdviceRunLogStore.write(root, "версия: 0.1.107\n")
            AdviceRunLogStore.writeIconSection(root, InventoryIconLog.MARK + "\nзаписей: 1\n")
            AdviceRunLogStore.write(root, "версия: 0.1.107\nпрогонов: 1\n")
            val saved = AdviceRunLogStore.read(root).orEmpty()
            assertTrue(saved.startsWith("версия: 0.1.107\nпрогонов: 1"))
            assertTrue(saved.contains(InventoryIconLog.MARK))
            assertEquals(1, saved.split(InventoryIconLog.MARK).size - 1)
        } finally {
            root.deleteRecursively()
        }
    }
}
