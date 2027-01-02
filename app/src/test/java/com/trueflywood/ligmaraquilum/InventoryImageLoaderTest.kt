package com.trueflywood.ligmaraquilum

import android.net.Uri
import com.trueflywood.ligmaraquilum.ligmar.inventory.InventoryIconLog
import java.io.ByteArrayInputStream
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [26])
class InventoryImageLoaderTest {
    @Test
    fun duplicate_name_retries_the_path_next_to_the_note() {
        val calls = mutableListOf<String>()
        val uri = "content://com.dmitriy.aquilum.api/export/token/mantle.png"
        val context = RuntimeEnvironment.getApplication()
        Shadows.shadowOf(context.contentResolver).registerInputStream(Uri.parse(uri), ByteArrayInputStream(PNG))
        val loader = InventoryImageLoader(context, unusedApi(context)) { path ->
            calls += path
            if (path == FILE) fail(DUPLICATE) else ok(uri)
        }

        val outcome = loader.load(FILE, NOTE, "надето", "Волшебная мантия", "![[$FILE]]")

        assertEquals(listOf(FILE, RETRY), calls)
        assertNotNull(outcome.bitmap)
        assertEquals(DUPLICATE, outcome.trace.firstError)
        assertEquals(RETRY, outcome.trace.retryPath)
        assertEquals(true, outcome.trace.retryOk)
        assertEquals(true, outcome.trace.decoded)
        val log = InventoryIconLog.format("0.1.109", null, listOf(outcome.trace))
        assertTrue(log.contains("ответ: ошибка: $DUPLICATE"))
        assertTrue(log.contains("повтор export_image: $RETRY"))
        assertTrue(log.contains("ответ повтора: ok"))
    }

    @Test
    fun refusal_without_paths_does_not_retry() {
        val calls = mutableListOf<String>()
        val context = RuntimeEnvironment.getApplication()
        val loader = InventoryImageLoader(context, unusedApi(context)) { path ->
            calls += path
            fail("Несколько картинок с таким именем, укажите путь:")
        }

        val outcome = loader.load(FILE, NOTE, "надето", "Волшебная мантия", "![[$FILE]]")

        assertEquals(listOf(FILE), calls)
        assertNull(outcome.bitmap)
        assertNull(outcome.trace.retryPath)
        assertEquals("Несколько картинок с таким именем, укажите путь:", outcome.trace.error)
    }

    @Test
    fun successful_retry_is_cached_instead_of_the_refusal() {
        val calls = mutableListOf<String>()
        val uri = "content://com.dmitriy.aquilum.api/export/token/mantle.png"
        val context = RuntimeEnvironment.getApplication()
        Shadows.shadowOf(context.contentResolver).registerInputStream(Uri.parse(uri), ByteArrayInputStream(PNG))
        val loader = InventoryImageLoader(context, unusedApi(context)) { path ->
            calls += path
            if (path == FILE) fail(DUPLICATE) else ok(uri)
        }

        val first = loader.load(FILE, NOTE, "надето", "Волшебная мантия", "![[$FILE]]")
        Shadows.shadowOf(context.contentResolver).registerInputStream(Uri.parse(uri), ByteArrayInputStream(PNG))
        val second = loader.load(FILE, NOTE, "надето", "Волшебная мантия", "![[$FILE]]")

        assertEquals(listOf(FILE, RETRY), calls)
        assertNotNull(first.bitmap)
        assertNotNull(second.bitmap)
        assertTrue(second.trace.fromCache)
        assertEquals(RETRY, second.trace.retryPath)
        assertEquals(true, second.trace.decoded)
    }

    private fun unusedApi(context: android.content.Context) = AquilumApi(context)

    private fun fail(error: String) = AquilumApi.Response(ok = false, json = "", error = error)

    private fun ok(uri: String) = AquilumApi.Response(
        ok = true,
        json = "",
        result = JSONObject().put("uri", uri),
    )

    private companion object {
        const val NOTE = "Ligmar Online/Персонажи/Жрец.md"
        const val FILE = "волшебная-мантия-эпический-iii.png"
        const val RETRY = "Ligmar Online/Files/волшебная-мантия-эпический-iii.png"
        const val DUPLICATE =
            "Несколько картинок с таким именем, укажите путь: Files/$FILE, $RETRY"
        val PNG = byteArrayOf(
            0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
            0x00, 0x00, 0x00, 0x0D, 0x49, 0x48, 0x44, 0x52,
            0x00, 0x00, 0x00, 0x01, 0x00, 0x00, 0x00, 0x01,
            0x08, 0x06, 0x00, 0x00, 0x00, 0x1F, 0x15.toByte(), 0xC4.toByte(), 0x89.toByte(),
            0x00, 0x00, 0x00, 0x0A, 0x49, 0x44, 0x41, 0x54,
            0x78, 0x9C.toByte(), 0x63, 0x00, 0x01, 0x00, 0x00, 0x05, 0x00, 0x01,
            0x0D, 0x0A, 0x2D, 0xB4.toByte(),
            0x00, 0x00, 0x00, 0x00, 0x49, 0x45, 0x4E, 0x44,
            0xAE.toByte(), 0x42, 0x60, 0x82.toByte(),
        )
    }
}
