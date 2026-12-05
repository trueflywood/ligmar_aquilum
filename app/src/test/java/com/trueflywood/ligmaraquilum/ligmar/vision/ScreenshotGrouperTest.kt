package com.trueflywood.ligmaraquilum.ligmar.vision

import com.trueflywood.ligmaraquilum.SharedImageStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [26])
class ScreenshotGrouperTest {
    @Test
    fun pairs_close_same_width_frames_as_top_bottom() {
        val top = resourceFile("screenshots/items/волшебные-брюки/эпический-iv/top.jpg")
        val bottom = resourceFile("screenshots/items/волшебные-брюки/эпический-iv/bottom.jpg")

        val items = listOf(
            SharedImageStore.Item("1", top, "top.jpg", addedAtMs = 1_000L),
            SharedImageStore.Item("2", bottom, "bottom.jpg", addedAtMs = 2_000L),
        )
        val groups = ScreenshotGrouper.group(items)
        assertEquals(1, groups.size)
        assertTrue(groups[0].multiFrame)
        assertEquals(listOf("1", "2"), groups[0].frames.map { it.id })
    }

    @Test
    fun keeps_far_apart_frames_separate() {
        val a = resourceFile("screenshots/items/кастеты/обыкновенный-ii/full_a.jpg")
        val b = resourceFile("screenshots/items/кастеты/обыкновенный-ii/full_b.jpg")

        val items = listOf(
            SharedImageStore.Item("a", a, "a.jpg", addedAtMs = 1_000L),
            SharedImageStore.Item("b", b, "b.jpg", addedAtMs = 1_000L + 200_000L),
        )
        val groups = ScreenshotGrouper.group(items)
        assertEquals(2, groups.size)
        assertFalse(groups.any { it.multiFrame })
    }

    private fun resourceFile(path: String): File {
        val url = requireNotNull(javaClass.classLoader?.getResource(path)) { "missing $path" }
        return File(url.toURI()).also { assertTrue(it.isFile) }
    }
}
