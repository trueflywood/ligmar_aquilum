package com.trueflywood.ligmaraquilum.ligmar.advice

import com.trueflywood.ligmaraquilum.ligmar.model.CharacterCard
import com.trueflywood.ligmaraquilum.ligmar.model.Stash
import com.trueflywood.ligmaraquilum.ligmar.parse.CharacterCardParser
import com.trueflywood.ligmaraquilum.ligmar.parse.StashParser
import com.trueflywood.ligmaraquilum.ligmar.persist.AdviceSnapshotStore
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Снимок переиспользуется, после записи читается заново, открытие само базу не читает. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [26])
class AdviceSnapshotsTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val root: File get() = tmp.root
    private val warriorPath = "Ligmar Online/Персонажи/Воин.md"
    private val stashPath = "Ligmar Online/Тайник.md"

    @Before
    fun reset() {
        AdviceSnapshots.resetForTests()
    }

    @Test
    fun snapshot_survives_restart_and_restore_does_not_need_a_loader() {
        val first = snapshot(level = 24)
        AdviceSnapshots.reload(root) { first }
        AdviceSnapshots.resetForTests()

        val restored = AdviceSnapshots.restore(root)
        assertNotNull(restored)
        assertEquals(24, restored!!.context.characters.single().level)
        assertEquals(first.notes[warriorPath], AdviceSnapshotStore.load(root)!!.notes[warriorPath])
    }

    @Test
    fun currentOrLoad_reads_once_then_reuses_snapshot() {
        var reads = 0
        val loader = {
            reads++
            snapshot(level = 24)
        }
        val first = AdviceSnapshots.currentOrLoad(root, listOf(warriorPath), stashPath, loader)
        val second = AdviceSnapshots.currentOrLoad(root, listOf(warriorPath), stashPath, loader)
        assertEquals(1, reads)
        assertEquals(first.context.characters.single().level, second.context.characters.single().level)

        AdviceSnapshots.resetForTests()
        val again = AdviceSnapshots.currentOrLoad(root, listOf(warriorPath), stashPath, loader)
        assertEquals(1, reads)
        assertEquals(24, again.context.characters.single().level)
    }

    @Test
    fun reload_after_write_replaces_snapshot() {
        var reads = 0
        AdviceSnapshots.currentOrLoad(root, listOf(warriorPath), stashPath) {
            reads++
            snapshot(level = 24)
        }
        val fresh = AdviceSnapshots.reload(root) {
            reads++
            snapshot(level = 25)
        }
        assertEquals(2, reads)
        assertEquals(25, fresh.context.characters.single().level)
        assertEquals(25, AdviceSnapshots.restore(root)!!.context.characters.single().level)
        assertEquals(25, AdviceSnapshotStore.load(root)!!.context.characters.single().level)
    }

    @Test
    fun opening_restores_disk_without_reading_database() {
        var reads = 0
        AdviceSnapshots.reload(root) {
            reads++
            snapshot(level = 24)
        }
        AdviceSnapshots.resetForTests()

        val restored = AdviceSnapshots.restore(root)
        assertEquals(1, reads)
        assertEquals(24, restored!!.context.characters.single().level)
    }

    @Test
    fun missing_snapshot_is_absent_until_first_calculation() {
        assertNull(AdviceSnapshots.restore(root))
        assertNull(AdviceSnapshotStore.load(root))
    }

    private fun snapshot(level: Int): AdviceSnapshot {
        val markdown = fixture("fixtures/ligmar/warrior-fists.md").replace("## Уровень: 24", "## Уровень: $level")
        val card = CharacterCardParser.parse(markdown, warriorPath, "Воин")
        val stashMd = fixture("fixtures/ligmar/stash.md")
        return AdviceSnapshot(
            characterPaths = listOf(warriorPath),
            stashPath = stashPath,
            context = AdviceContext(
                characters = listOf(card),
                stash = StashParser.parse(stashMd, stashPath),
            ),
            notes = mapOf(warriorPath to markdown, stashPath to stashMd),
        )
    }

    private fun fixture(path: String): String {
        val stream = checkNotNull(javaClass.classLoader!!.getResourceAsStream(path)) { path }
        return stream.bufferedReader().readText()
    }
}
