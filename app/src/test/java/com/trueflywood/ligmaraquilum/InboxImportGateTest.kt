package com.trueflywood.ligmaraquilum

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class InboxImportGateTest {
    @Test
    fun picker_restore_does_not_append_same_uris() {
        val gate = InboxImportGate()
        gate.onPickerLaunch()
        val first = gate.takePickerUris(listOf("content://media/1"))
        assertEquals(listOf("content://media/1"), first)

        val restored = gate.takePickerUris(listOf("content://media/1"))
        assertTrue("config-change re-delivery must not import again", restored.isEmpty())
    }

    @Test
    fun picker_new_launch_imports_again() {
        val gate = InboxImportGate()
        gate.onPickerLaunch()
        gate.takePickerUris(listOf("content://media/1"))

        gate.onPickerLaunch()
        val second = gate.takePickerUris(listOf("content://media/1", "content://media/2"))
        assertEquals(
            listOf("content://media/1", "content://media/2"),
            second,
        )
    }

    @Test
    fun share_restore_does_not_append_same_batch() {
        val gate = InboxImportGate()
        val uris = listOf("content://share/helm")
        assertEquals(uris, gate.takeShareUris(uris))
        assertTrue(gate.takeShareUris(uris).isEmpty())
    }

    @Test
    fun share_new_batch_is_imported() {
        val gate = InboxImportGate()
        gate.takeShareUris(listOf("content://share/a"))
        assertEquals(
            listOf("content://share/b"),
            gate.takeShareUris(listOf("content://share/b")),
        )
    }

    @Test
    fun share_after_clear_allows_same_uris() {
        val gate = InboxImportGate()
        val uris = listOf("content://share/helm")
        gate.takeShareUris(uris)
        gate.onSelectionCleared()
        assertEquals(uris, gate.takeShareUris(uris))
    }
}
