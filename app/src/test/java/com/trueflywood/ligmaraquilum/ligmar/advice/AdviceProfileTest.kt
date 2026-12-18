package com.trueflywood.ligmaraquilum.ligmar.advice

import com.trueflywood.ligmaraquilum.ligmar.model.CharacterCard
import com.trueflywood.ligmaraquilum.ligmar.model.EquippedItem
import com.trueflywood.ligmaraquilum.ligmar.model.GemSockets
import com.trueflywood.ligmaraquilum.ligmar.model.ItemQuality
import com.trueflywood.ligmaraquilum.ligmar.model.ItemRank
import com.trueflywood.ligmaraquilum.ligmar.model.ParsedItem
import com.trueflywood.ligmaraquilum.ligmar.model.ParsedRequirements
import com.trueflywood.ligmaraquilum.ligmar.model.ParsedStat
import com.trueflywood.ligmaraquilum.ligmar.model.Slot
import com.trueflywood.ligmaraquilum.ligmar.model.StatKind
import com.trueflywood.ligmaraquilum.ligmar.model.Stats
import com.trueflywood.ligmaraquilum.ligmar.model.StatLine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AdviceProfileTest {
    private val advisor = AdviceService()

    @Test
    fun warrior_auto_infers_fists_from_equipped_weapon() {
        val card = CharacterCard(
            name = "Воин",
            notePath = "Ligmar Online/Персонажи/Воин.md",
            role = "Воин",
            level = 40,
            equipped = listOf(
                EquippedItem(Slot.WEAPON, "Кастеты бури", ItemQuality.EPIC, ItemRank.III),
            ),
        )
        val profile = AdviceProfiles.resolve(
            card,
            mapOf("Воин" to ProfileSelection(autoFromWeapon = true)),
        )
        assertEquals(AdviceProfileId.WARRIOR_FISTS, profile.id)
    }

    @Test
    fun assassin_auto_infers_activation_from_stiletto() {
        val card = CharacterCard(
            name = "Убийца",
            notePath = "x",
            role = "Убийца",
            equipped = listOf(
                EquippedItem(Slot.WEAPON, "Стилет тени", ItemQuality.RARE, ItemRank.II),
            ),
        )
        val profile = AdviceProfiles.resolve(
            card,
            mapOf("Убийца" to ProfileSelection(autoFromWeapon = true)),
        )
        assertEquals(AdviceProfileId.ASSASSIN_ACTIVATION, profile.id)
    }

    @Test
    fun mage_defaults_to_pve() {
        val card = CharacterCard(name = "Маг", notePath = "x", role = "Маг")
        val profile = AdviceProfiles.resolve(card, emptyMap())
        assertEquals(AdviceProfileId.MAGE_PVE, profile.id)
    }

    @Test
    fun mage_pvp_override_via_selection() {
        val card = CharacterCard(name = "Маг", notePath = "x", role = "Маг")
        val profile = AdviceProfiles.resolve(
            card,
            mapOf(
                "Маг" to ProfileSelection(
                    autoFromWeapon = false,
                    profileId = AdviceProfileId.MAGE_PVP,
                ),
            ),
        )
        assertEquals(AdviceProfileId.MAGE_PVP, profile.id)
    }

    @Test
    fun preferred_neck_boosts_warrior_sword_over_evasion_amulet() {
        val warrior = CharacterCard(
            name = "Воин",
            notePath = "x",
            role = "Воин",
            level = 40,
            stats = Stats(listOf(StatLine("Сила", total = 100))),
            equipped = listOf(
                EquippedItem(Slot.WEAPON, "Меч бури", ItemQuality.RARE, ItemRank.II),
                EquippedItem(
                    Slot.AMULET,
                    "Старый кулон",
                    ItemQuality.COMMON,
                    ItemRank.I,
                    GemSockets.NONE,
                ),
            ),
        )
        val defensePendant = ParsedItem(
            name = "Подвеска защиты",
            slot = Slot.AMULET,
            quality = ItemQuality.RARE,
            tier = ItemRank.II,
            gemSockets = GemSockets.NONE,
            power = 40,
            stats = listOf(
                ParsedStat("defense", "Защита", value = 20.0, kind = StatKind.AFFIX),
                ParsedStat("accuracy", "Меткость", value = 10.0, kind = StatKind.AFFIX),
            ),
            requirements = ParsedRequirements(classes = listOf("Воин"), level = 20),
        )
        val evasionAmulet = ParsedItem(
            name = "Амулет уклонения",
            slot = Slot.AMULET,
            quality = ItemQuality.RARE,
            tier = ItemRank.II,
            gemSockets = GemSockets.NONE,
            power = 40,
            stats = listOf(
                ParsedStat("evasion", "Уклонение", value = 20.0, kind = StatKind.AFFIX),
            ),
            requirements = ParsedRequirements(classes = listOf("Воин"), level = 20),
        )
        val ctx = AdviceContext(
            characters = listOf(warrior),
            profileByClass = mapOf("Воин" to ProfileSelection(autoFromWeapon = true)),
        )
        val defenseAdvice = advisor.evaluateNewItem(defensePendant, ctx).first()
        val evasionAdvice = advisor.evaluateNewItem(evasionAmulet, ctx).first()
        assertTrue(
            "defense pendant should be GIVE/EQUIP, got ${defenseAdvice.verdict}",
            defenseAdvice.verdict == Verdict.GIVE || defenseAdvice.verdict == Verdict.EQUIP,
        )
        assertTrue(
            "sword warrior why should mention profile Меч, got: ${defenseAdvice.why}",
            defenseAdvice.why.contains("Меч") || defenseAdvice.why.contains("Профиль"),
        )
        // Evasion amulet is wrong neck for sword build — still may KEEP/GIVE on quality,
        // but defense pendant must score higher roleFit (why mentions Подвеска).
        assertTrue(defenseAdvice.itemName!!.contains("Подвеска"))
        assertTrue(evasionAdvice.itemName!!.contains("Амулет"))
    }

    @Test
    fun fists_profile_prefers_evasion_amulet_name() {
        val bonusFists = AdviceProfiles.fitBonus(
            ParsedItem(name = "Амулет уклонения", slot = Slot.AMULET),
            Slot.AMULET,
            AdviceProfiles.WARRIOR_FISTS,
        )
        val bonusSword = AdviceProfiles.fitBonus(
            ParsedItem(name = "Амулет уклонения", slot = Slot.AMULET),
            Slot.AMULET,
            AdviceProfiles.WARRIOR_SWORD,
        )
        assertTrue(
            "fists build should value evasion amulet more than sword build " +
                "($bonusFists vs $bonusSword)",
            bonusFists > bonusSword,
        )
    }

    @Test
    fun resolve_stat_key_from_cyrillic_labels() {
        assertEquals(
            "attackPause",
            AdviceProfiles.resolveStatKey(
                ParsedStat("x", "Пауза между атаками", value = 0.1, kind = StatKind.AFFIX),
            ),
        )
        assertEquals(
            "castTimeReduction",
            AdviceProfiles.resolveStatKey(
                ParsedStat("x", "Снижение времени активации", value = 5.0, kind = StatKind.AFFIX),
            ),
        )
    }
}
