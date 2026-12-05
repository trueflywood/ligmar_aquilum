package com.trueflywood.ligmaraquilum.ligmar.vision

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import org.json.JSONObject
import java.io.File
import java.io.InputStream

internal object FixtureImages {
    fun openResource(path: String): InputStream {
        return FixtureImages::class.java.classLoader.getResourceAsStream(path)
            ?: error("fixture missing: $path")
    }

    fun loadArgb(path: String): ArgbImage {
        openResource(path).use { stream ->
            val opts = BitmapFactory.Options().apply {
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val bitmap = BitmapFactory.decodeStream(stream, null, opts)
                ?: error("cannot decode: $path")
            val w = bitmap.width
            val h = bitmap.height
            val pixels = IntArray(w * h)
            bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
            return ArgbImage(w, h, pixels)
        }
    }

    fun loadExpected(path: String): JSONObject {
        val text = openResource(path).bufferedReader(Charsets.UTF_8).use { it.readText() }
        return JSONObject(text)
    }

    fun loadText(path: String): String =
        openResource(path).bufferedReader(Charsets.UTF_8).use { it.readText() }

    fun listVariantDirs(): List<String> {
        val root = "screenshots/items"
        val url = FixtureImages::class.java.classLoader.getResource(root)
            ?: error("screenshots/items missing")
        val file = File(url.toURI())
        require(file.isDirectory)
        val result = ArrayList<String>()
        file.walkTopDown()
            .filter { it.isFile && it.name == "expected.json" }
            .forEach { expected ->
                val variantDir = expected.parentFile
                val itemDir = variantDir.parentFile
                result += "${itemDir.name}/${variantDir.name}"
            }
        return result.sorted()
    }
}
