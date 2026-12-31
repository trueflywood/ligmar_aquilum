package com.trueflywood.ligmaraquilum.ligmar.vision

import com.trueflywood.ligmaraquilum.ligmar.model.ItemRank
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [26])
class WorldRequirementGlyphTest {
    @Test
    fun light_headgear_world_two_has_two_strokes_and_world_one_has_one() {
        assertEquals(ItemRank.II, readVariant("легкое-наголовье/эпический-vi-a2"))
        assertEquals(ItemRank.II, readVariant("легкое-наголовье/эпический-vi"))
        assertEquals(ItemRank.I, readVariant("легкое-наголовье/обыкновенный-iii"))
    }

    @Test
    fun world_one_fixtures_are_not_read_as_world_two() {
        val ones = listOf(
            "волшебные-брюки/обыкновенный-iii",
            "волшебный-капюшон/обыкновенный-iii",
            "легкие-штаны/обыкновенный-iii",
            "плащ/эпический-iii-p84",
            "легкое-наголовье/обыкновенный-iii",
        )
        for (variant in ones) {
            val rank = readVariant(variant)
            assertTrue("$variant world glyph $rank", rank != ItemRank.II)
        }
    }

    @Test
    fun every_fixture_world_glyph_matches_expected_when_the_line_is_visible() {
        val misses = ArrayList<String>()
        for (variant in FixtureImages.listVariantDirs()) {
            val expected = FixtureImages.loadExpected("screenshots/items/$variant/expected.json")
            val world = expected.getJSONObject("expected")
                .optJSONObject("requirements")
                ?.optString("world")
                .orEmpty()
            if (world != "I" && world != "II") continue
            val rank = readVariant(variant)
            val want = if (world == "II") ItemRank.II else ItemRank.I
            if (rank != ItemRank.UNKNOWN && rank != want) {
                misses += "$variant expected $want got $rank"
            }
            if (world == "II" && rank != ItemRank.II) {
                misses += "$variant world II unread: $rank"
            }
        }
        assertTrue(misses.joinToString("\n"), misses.isEmpty())
    }

    @Test
    fun parser_raises_world_two_when_ocr_says_mir_1_on_the_second_headgear_card() = runBlocking {
        val item = parseWithWorldLine(
            "легкое-наголовье/эпический-vi-a2",
            "Мир: 1",
        )
        assertEquals(ItemRank.II, item.requirements.world)
    }

    @Test
    fun parser_keeps_world_one_when_ocr_says_mir_1_on_ordinary_headgear() = runBlocking {
        val item = parseWithWorldLine(
            "легкое-наголовье/обыкновенный-iii",
            "Мир: 1",
        )
        assertEquals(ItemRank.I, item.requirements.world)
    }

    private fun parseWithWorldLine(variant: String, worldLine: String) = runBlocking {
        val expected = FixtureImages.loadExpected("screenshots/items/$variant/expected.json")
        val source = expected.getJSONArray("frames").getJSONObject(0).getString("file")
        val image = FixtureImages.loadArgb("screenshots/items/$variant/$source")
        val ocr = FixtureImages.loadText("screenshots/items/$variant/ocr.txt")
            .replace(Regex("""(?m)^Мир:.*$"""), worldLine)
        ScreenshotItemParser(textRecognizer = FixtureTextRecognizer(ocr)).parse(image)
    }

    private fun readVariant(variant: String): ItemRank {
        val expected = FixtureImages.loadExpected("screenshots/items/$variant/expected.json")
        val frames = expected.getJSONArray("frames")
        val cropper = IconCropper()
        var sawOne = false
        var sawTwo = false
        var iconBounds: com.trueflywood.ligmaraquilum.ligmar.model.IntRect? = null
        for (i in 0 until frames.length()) {
            val frame = frames.getJSONObject(i)
            val role = frame.getString("role")
            val image = FixtureImages.loadArgb("screenshots/items/$variant/${frame.getString("file")}")
            if (role == "full" || role == "top") {
                iconBounds = cropper.find(image)?.bounds ?: iconBounds
            }
            val frameIcon = if (role == "bottom") null else iconBounds
            val band = if (role == "bottom") {
                TextRegionCropper.continuationRequirementsBand(image, iconBounds)
            } else {
                TextRegionCropper.requirementsBand(image, frameIcon)
            }
            val roi = if (role == "bottom") {
                TextRegionCropper.forContinuation(image, iconBounds)
            } else {
                TextRegionCropper.forItemCard(image, frameIcon)
            }
            for (region in listOf(band, roi)) {
                when (WorldRequirementGlyph.read(region)) {
                    ItemRank.II -> sawTwo = true
                    ItemRank.I -> sawOne = true
                    else -> Unit
                }
            }
        }
        return when {
            sawTwo && !sawOne -> ItemRank.II
            sawOne && !sawTwo -> ItemRank.I
            sawTwo && sawOne -> ItemRank.UNKNOWN
            else -> ItemRank.UNKNOWN
        }
    }
}
