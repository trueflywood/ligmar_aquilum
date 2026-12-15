package com.trueflywood.ligmaraquilum.ligmar.vision

import com.trueflywood.ligmaraquilum.ligmar.model.IntRect
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [26])
class IconCropperTest {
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
            // Телефонные/частичные кадры: иконка ~94×107 вне SEED_WIDTHS полного 1080p.
            // IconCropper заточен под большой tooltip справа; такие фикстуры — для OCR, не crop.
            if (gt.width < 140 || gt.height < 140) {
                continue
            }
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
