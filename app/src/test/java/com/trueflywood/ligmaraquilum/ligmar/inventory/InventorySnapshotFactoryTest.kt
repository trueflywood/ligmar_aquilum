package com.trueflywood.ligmaraquilum.ligmar.inventory

import com.trueflywood.ligmaraquilum.ligmar.advice.AdviceContext
import com.trueflywood.ligmaraquilum.ligmar.advice.AdviceSnapshot
import com.trueflywood.ligmaraquilum.ligmar.parse.CharacterCardParser
import com.trueflywood.ligmaraquilum.ligmar.parse.StashParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [26])
class InventorySnapshotFactoryTest {
    @Test
    fun inventory_list_is_built_from_saved_notes() {
        val warriorPath = "Ligmar Online/Персонажи/Воин.md"
        val stashPath = "Ligmar Online/Тайник.md"
        val warrior = fixture("fixtures/ligmar/warrior-fists.md")
        val stash = fixture("fixtures/ligmar/stash-live.md")
        val snapshot = AdviceSnapshot(
            characterPaths = listOf(warriorPath),
            stashPath = stashPath,
            context = AdviceContext(
                characters = listOf(CharacterCardParser.parse(warrior, warriorPath, "Воин")),
                stash = StashParser.parse(stash, stashPath),
            ),
            notes = mapOf(warriorPath to warrior, stashPath to stash),
        )
        val inventory = InventorySnapshotFactory.fromAdvice(snapshot)
        val hero = inventory.characters.single()
        assertEquals("Воин", hero.name)
        assertTrue(hero.entries.any { it.ref.place == Place.EQUIPPED })
        assertTrue(inventory.stash!!.entries.isNotEmpty())
    }

    private fun fixture(path: String): String {
        val stream = checkNotNull(javaClass.classLoader!!.getResourceAsStream(path)) { path }
        return stream.bufferedReader().readText()
    }
}
