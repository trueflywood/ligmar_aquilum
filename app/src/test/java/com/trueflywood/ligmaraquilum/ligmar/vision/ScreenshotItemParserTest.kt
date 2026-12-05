package com.trueflywood.ligmaraquilum.ligmar.vision

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [26])
class ScreenshotItemParserTest {
    @Test
    fun end_to_end_with_fixture_ocr_and_crop() = runBlocking {
        val variant = "волшебный-капюшон/редкий-ii-plus2"
        val expected = FixtureImages.loadExpected("screenshots/items/$variant/expected.json")
        val source = expected.getJSONObject("icon").getString("source")
        val image = FixtureImages.loadArgb("screenshots/items/$variant/$source")
        val ocr = FixtureImages.loadText("screenshots/items/$variant/ocr.txt")

        val parser = ScreenshotItemParser(
            textRecognizer = FixtureTextRecognizer(ocr),
        )
        val item = parser.parse(image)

        assertEquals("Волшебный капюшон", item.name)
        assertEquals(51, item.power)
        assertNotNull(item.iconBounds)
        val bbox = expected.getJSONObject("icon").getJSONObject("bbox")
        val gt = com.trueflywood.ligmaraquilum.ligmar.model.IntRect(
            bbox.getInt("x"),
            bbox.getInt("y"),
            bbox.getInt("width"),
            bbox.getInt("height"),
        )
        assertTrue(IconCropper.iou(item.iconBounds!!, gt) >= 0.85f)
        assertTrue(item.confidence > 0.5f)
    }
}
