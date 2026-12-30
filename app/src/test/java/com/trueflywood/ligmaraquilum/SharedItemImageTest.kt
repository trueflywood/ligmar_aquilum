package com.trueflywood.ligmaraquilum

import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.ProviderInfo
import android.graphics.Bitmap
import android.net.Uri
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [26])
class SharedItemImageTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val grants = mutableListOf<Triple<String, Uri, Int>>()
    private val context by lazy {
        object : ContextWrapper(app) {
            override fun getApplicationContext(): Context = this
            override fun grantUriPermission(toPackage: String, uri: Uri, modeFlags: Int) {
                grants += Triple(toPackage, uri, modeFlags)
            }
            override fun revokeUriPermission(uri: Uri, modeFlags: Int) {
                grants.removeAll { it.second == uri && it.third == modeFlags }
            }
        }
    }
    private val dir get() = File(app.cacheDir, SharedItemImage.DIR)
    private val read = Intent.FLAG_GRANT_READ_URI_PERMISSION

    private fun image(vararg bytes: Byte) = SharedItemImage(context, bytes) {
        Uri.parse("content://${app.packageName}.fileprovider/aquilum_images/${it.name}")
    }

    @Test
    fun file_provider_exposes_the_image_folder() {
        val paths = File("src/main/res/xml/file_paths.xml").readText()
        assertTrue(Regex("""<cache-path[^>]*path="${SharedItemImage.DIR}/"""").containsMatchIn(paths))
    }

    private fun installAquilum() {
        shadowOf(app.packageManager).addOrUpdateProvider(
            ProviderInfo().apply {
                authority = AquilumApi.AUTHORITY
                packageName = "com.dmitriy.aquilum"
                name = "com.dmitriy.aquilum.ExternalApiProvider"
            },
        )
    }

    @Test
    fun grants_read_access_only_during_the_call() {
        installAquilum()
        val image = image(1, 2, 3)
        image.share { source ->
            val seen = Uri.parse(source)
            assertEquals("content", seen.scheme)
            assertEquals("${app.packageName}.fileprovider", seen.authority)
            assertEquals(listOf(1, 2, 3), dir.listFiles()!!.single().readBytes().map { it.toInt() })
            assertEquals(Triple("com.dmitriy.aquilum", seen, read), grants.single())
        }
        assertTrue(grants.isEmpty())
        assertTrue(dir.listFiles()!!.isEmpty())
    }

    @Test
    fun cleans_up_after_failure() {
        installAquilum()
        val result = runCatching { image(1).share<Unit> { assertEquals(1, grants.size); throw IllegalStateException("сбой") } }
        assertEquals("сбой", result.exceptionOrNull()?.message)
        assertTrue(grants.isEmpty())
        assertTrue(dir.listFiles()!!.isEmpty())
    }

    @Test
    fun without_aquilum_nothing_is_shared() {
        var called = false
        val result = runCatching { image(1).share { called = true } }
        assertTrue(result.isFailure)
        assertFalse(called)
    }

    @Test
    fun missing_bitmap_gives_no_image() {
        assertNull(SharedItemImage.from(app, null))
        val bitmap = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888)
        bitmap.recycle()
        assertNull(SharedItemImage.from(app, bitmap))
    }
}
