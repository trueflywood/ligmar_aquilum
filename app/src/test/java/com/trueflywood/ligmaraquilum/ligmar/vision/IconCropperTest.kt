package com.trueflywood.ligmaraquilum.ligmar.vision

import com.trueflywood.ligmaraquilum.ligmar.model.IntRect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [26])
class IconCropperTest {
    @Test
    fun finds_small_legendary_icon_instead_of_background() {
        val image = FixtureImages.loadArgb("screenshots/items/легкие-наручи/легендарный-viii-plus6/full.jpg")
        val result = requireNotNull(IconCropper().find(image))
        assertEquals(RarityColorClass.LEGENDARY, result.colorClass)
        assertTrue("${result.bounds}", IconCropper.iou(result.bounds, IntRect(374, 62, 96, 108)) >= 0.95f)

        // Тот же кадр в другом масштабе, тоже вне стандартных 160–180 px.
        val larger = requireNotNull(IconCropper().find(TextRegionCropper.upscale(image, 1.4f)))
        assertTrue("${larger.bounds}", IconCropper.iou(larger.bounds, IntRect(524, 87, 134, 151)) >= 0.9f)
    }

    @Test
    fun crops_flush_to_rarity_frame_for_all_fixtures() {
        val cropper = IconCropper()
        val variants = FixtureImages.listVariantDirs()
        assertTrue("expected ~40 fixture variants, got ${variants.size}", variants.size >= 17)

        var pass = 0
        val failures = ArrayList<String>()
        for (variant in variants) {
            val expected = FixtureImages.loadExpected("screenshots/items/$variant/expected.json")
            val icon = expected.getJSONObject("icon")
            val source = icon.getString("source")
            val bbox = icon.getJSONObject("bbox")
            val gt = IntRect(
                x = bbox.getInt("x"),
                y = bbox.getInt("y"),
                width = bbox.getInt("width"),
                height = bbox.getInt("height"),
            )
            val image = FixtureImages.loadArgb("screenshots/items/$variant/$source")
            val result = cropper.find(image)
            if (result == null) {
                failures += "$variant: no detection"
                continue
            }
            val iou = IconCropper.iou(result.bounds, gt)
            if (iou >= 0.85f) {
                pass++
            } else {
                failures += "$variant: iou=${"%.3f".format(iou)} pred=${result.bounds} gt=$gt"
            }
        }

        val eligible = pass + failures.size
        assertTrue("expected eligible right-side icon fixtures", eligible >= 17)
        val rate = pass.toFloat() / eligible
        assertTrue(
            "icon crop pass rate $pass/$eligible ($rate). Failures:\n" +
                failures.joinToString("\n"),
            rate >= 0.85f && failures.isEmpty(),
        )
    }
}
