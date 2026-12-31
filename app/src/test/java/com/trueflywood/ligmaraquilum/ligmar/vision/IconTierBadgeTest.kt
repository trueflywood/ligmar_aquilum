package com.trueflywood.ligmaraquilum.ligmar.vision

import com.trueflywood.ligmaraquilum.ligmar.model.IntRect
import com.trueflywood.ligmaraquilum.ligmar.model.ItemRank
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [26])
class IconTierBadgeTest {
    @Test
    fun parseOcr_reads_roman_and_junk() {
        assertEquals(ItemRank.III, IconTierBadge.parseOcr("III"))
        assertEquals(ItemRank.III, IconTierBadge.parseOcr("Ш"))
        assertEquals(ItemRank.III, IconTierBadge.parseOcr("lll"))
        assertEquals(ItemRank.II, IconTierBadge.parseOcr("П"))
        assertEquals(ItemRank.II, IconTierBadge.parseOcr("ll"))
        assertEquals(ItemRank.IV, IconTierBadge.parseOcr("|V"))
        assertEquals(ItemRank.IV, IconTierBadge.parseOcr("1\\"))
        assertEquals(ItemRank.IV, IconTierBadge.parseOcr("1\\M"))
        assertEquals(ItemRank.IV, IconTierBadge.parseOcr("IV"))
        assertEquals(ItemRank.UNKNOWN, IconTierBadge.parseOcr(""))
    }

    @Test
    fun parseOcr_ignores_full_tooltip_with_world_i() {
        val tooltip = """
            Предмет
            Подвеска защиты
            56 Мощь предмета
            Шея
            Уровень — Редкий
            34 Защита
            Требования
            мир: I
            Уровень: 15
        """.trimIndent()
        assertEquals(
            "full tooltip must not steal I from мир",
            ItemRank.UNKNOWN,
            IconTierBadge.parseOcr(tooltip),
        )
    }

    @Test
    fun pendant_visual_reads_iii_when_ocr_empty() {
        val badge = tierBadgeCrop("подвеска-защиты/редкий-iii")
        assertEquals(ItemRank.III, IconTierBadge.readVisual(badge))
        assertEquals(ItemRank.III, IconTierBadge.read(badge, ""))
        assertEquals(ItemRank.III, IconTierBadge.read(badge, "шум"))
    }

    @Test
    fun hood_visual_reads_ii() {
        val badge = tierBadgeCrop("волшебный-капюшон/редкий-ii-plus2")
        assertEquals(ItemRank.II, IconTierBadge.readVisual(badge))
    }

    @Test
    fun flask_iv_visual_reads_iv() {
        val badge = tierBadgeCrop("флакон-маны/эпический-iv")
        assertEquals(ItemRank.IV, IconTierBadge.readVisual(badge))
    }

    @Test
    fun ring_iv_visual_reads_iv() {
        val badge = tierBadgeCrop("драгоценное-кольцо/эпический-iv")
        assertEquals(ItemRank.IV, IconTierBadge.readVisual(badge))
        assertEquals(ItemRank.IV, IconTierBadge.read(badge, "IV"))
        assertEquals(ItemRank.IV, IconTierBadge.read(badge, "1\\"))
    }

    @Test
    fun light_headgear_vi_visual_reads_vi() {
        for (variant in listOf(
            "легкое-наголовье/эпический-vi",
            "легкое-наголовье/эпический-vi-a2",
        )) {
            val badge = tierBadgeCrop(variant)
            assertEquals(variant, ItemRank.VI, IconTierBadge.readVisual(badge))
            assertEquals(variant, ItemRank.VI, IconTierBadge.read(badge, ""))
        }
    }

    @Test
    fun orange_plate_is_read_only_on_ancient_items() {
        val expected = mapOf(
            "тяжелый-шлем/эпический-vi-plus8" to ItemRank.VI,
            "легкие-наручи/легендарный-viii-plus6" to ItemRank.VIII,
        )
        for (variant in FixtureImages.listVariantDirs()) {
            assertEquals(variant, expected[variant] ?: ItemRank.UNKNOWN, IconTierBadge.readOrangePlate(tierBadgeCrop(variant)))
        }
        val badge = tierBadgeCrop("легкие-наручи/легендарный-viii-plus6")
        assertEquals(ItemRank.VIII, IconTierBadge.read(badge, "II"))
    }

    @Test
    fun preprocess_enlarges_badge() {
        val badge = tierBadgeCrop("подвеска-защиты/редкий-iii")
        val prep = IconTierBadge.preprocessForOcr(badge, scale = 4)
        assertEquals(badge.width * 4, prep.width)
        assertEquals(badge.height * 4, prep.height)
        assertTrue(prep.width > 64)
    }

    private fun tierBadgeCrop(variant: String): ArgbImage {
        val expected = FixtureImages.loadExpected("screenshots/items/$variant/expected.json")
        val iconMeta = expected.getJSONObject("icon")
        val source = iconMeta.getString("source")
        val bbox = iconMeta.getJSONObject("bbox")
        val frame = FixtureImages.loadArgb("screenshots/items/$variant/$source")
        val icon = frame.crop(
            IntRect(
                bbox.getInt("x"),
                bbox.getInt("y"),
                bbox.getInt("width"),
                bbox.getInt("height"),
            ),
        )
        return TextRegionCropper.iconTierBadge(icon)
    }
}
