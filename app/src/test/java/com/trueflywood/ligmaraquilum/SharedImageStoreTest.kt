package com.trueflywood.ligmaraquilum

import android.net.Uri
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [26])
class SharedImageStoreTest {
    private val context get() = RuntimeEnvironment.getApplication()

    @Before
    fun clearStore() {
        SharedImageStore.clear(context)
    }

    @Test
    fun importAll_restore_same_uri_does_not_append() {
        val uri = fileUri("helm.png", byteArrayOf(1, 2, 3, 4))
        val first = SharedImageStore.importAll(context, listOf(uri))
        assertEquals(1, first.size)

        val restored = SharedImageStore.importAll(context, listOf(uri))
        assertEquals("rotation restore must replace, not append", 1, restored.size)
        assertEquals(first.single().id, restored.single().id)
        assertEquals(1, SharedImageStore.list(context).size)
    }

    @Test
    fun importAll_new_uri_appends() {
        val first = fileUri("a.png", byteArrayOf(1, 2, 3))
        val second = fileUri("b.png", byteArrayOf(4, 5, 6))
        SharedImageStore.importAll(context, listOf(first))
        val both = SharedImageStore.importAll(context, listOf(second))
        assertEquals(2, both.size)
    }

    private fun fileUri(name: String, bytes: ByteArray): Uri {
        val file = File(context.cacheDir, name)
        file.writeBytes(bytes)
        return Uri.fromFile(file)
    }
}
