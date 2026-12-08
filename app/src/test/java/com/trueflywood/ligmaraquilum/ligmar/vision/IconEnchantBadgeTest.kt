package com.trueflywood.ligmaraquilum.ligmar.vision

import com.trueflywood.ligmaraquilum.ligmar.model.IntRect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [26])
class IconEnchantBadgeTest {
    @Test
    fun parseOcr_requires_explicit_plus() {
        assertNull(IconEnchantBadge.parseOcr("5"))
        assertNull(IconEnchantBadge.parseOcr("S"))
        assertNull(IconEnchantBadge.parseOcr("IV"))
        assertNull(IconEnchantBadge.parseOcr("◆"))
        assertNull(IconEnchantBadge.parseOcr(""))
        assertEquals(2, IconEnchantBadge.parseOcr("+2"))
        assertEquals(5, IconEnchantBadge.parseOcr("+5"))
        assertEquals(3, IconEnchantBadge.parseOcr("  +3  "))
    }

    @Test
    fun parseOcr_rejects_ambiguous_or_stat_noise() {
        assertNull(
            IconEnchantBadge.parseOcr(
                """
                +2
                +6
                +54
                """.trimIndent(),
            ),
        )
        assertNull(IconEnchantBadge.parseOcr("Мощь 84\nЗащита 18"))
    }

    @Test
    fun boots_icon_corner_has_no_green_enchant_ink() {
        val badge = enchantBadgeCrop("волшебные-башмаки/эпический-iii")
        assertFalse(IconEnchantBadge.hasGreenInk(badge))
        // Даже если OCR выдумал +5 — без зелёных чернил заточка не ставится.
        assertNull(IconEnchantBadge.read(badge, "+5"))
    }

    @Test
    fun hood_plus2_badge_has_green_ink_and_reads() {
        val badge = enchantBadgeCrop("волшебный-капюшон/редкий-ii-plus2")
        assertTrue(IconEnchantBadge.hasGreenInk(badge))
        assertEquals(2, IconEnchantBadge.read(badge, "+2"))
        assertNull(IconEnchantBadge.read(badge, "5"))
    }

    @Test
    fun gloves_corner_rejects_invented_bare_digit() {
        val badge = enchantBadgeCrop("волшебные-перчатки/эпический-iv-plus2")
        assertNull(IconEnchantBadge.read(badge, "5"))
        assertNull(IconEnchantBadge.read(badge, "S5"))
    }

    @Test
    fun synthetic_green_plus_accepted_bare_digit_rejected() {
        val greenBadge = solidImage(48, 32, rgb(40, 220, 60))
        assertTrue(IconEnchantBadge.hasGreenInk(greenBadge))
        assertEquals(5, IconEnchantBadge.read(greenBadge, "+5"))
        assertNull(IconEnchantBadge.read(greenBadge, "5"))

        val purpleArt = solidImage(48, 32, rgb(120, 40, 180))
        assertFalse(IconEnchantBadge.hasGreenInk(purpleArt))
        assertNull(IconEnchantBadge.read(purpleArt, "+5"))
    }

    private fun enchantBadgeCrop(variant: String): ArgbImage {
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
        return TextRegionCropper.iconEnchantBadge(icon)
    }

    private fun rgb(r: Int, g: Int, b: Int): Int =
        (0xFF shl 24) or (r shl 16) or (g shl 8) or b

    private fun solidImage(w: Int, h: Int, color: Int): ArgbImage {
        val pixels = IntArray(w * h) { color }
        return ArgbImage(w, h, pixels)
    }
}
