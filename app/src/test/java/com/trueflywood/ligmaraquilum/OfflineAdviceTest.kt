package com.trueflywood.ligmaraquilum

import android.content.Context
import com.trueflywood.ligmaraquilum.ligmar.advice.AdviceContext
import com.trueflywood.ligmaraquilum.ligmar.advice.AdviceService
import com.trueflywood.ligmaraquilum.ligmar.advice.Verdict
import com.trueflywood.ligmaraquilum.ligmar.model.GemSockets
import com.trueflywood.ligmaraquilum.ligmar.model.ItemQuality
import com.trueflywood.ligmaraquilum.ligmar.model.ItemRank
import com.trueflywood.ligmaraquilum.ligmar.model.ParsedItem
import com.trueflywood.ligmaraquilum.ligmar.model.ParsedRequirements
import com.trueflywood.ligmaraquilum.ligmar.model.Slot
import com.trueflywood.ligmaraquilum.ligmar.parse.CharacterCardParser
import com.trueflywood.ligmaraquilum.ligmar.parse.StashParser
import java.io.File
import java.net.Proxy
import java.net.ProxySelector
import java.net.SocketAddress
import java.net.URI
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [26])
class OfflineAdviceTest {
    private val main = File("src/main")

    @Test
    fun advice_works_without_network() {
        val attempts = mutableListOf<URI>()
        val previous = ProxySelector.getDefault()
        ProxySelector.setDefault(object : ProxySelector() {
            override fun select(uri: URI): List<Proxy> {
                attempts += uri
                throw IllegalStateException("сеть недоступна: $uri")
            }

            override fun connectFailed(uri: URI, sa: SocketAddress, ioe: java.io.IOException) = Unit
        })
        try {
            val context = AdviceContext(
                characters = listOf(
                    CharacterCardParser.parse(
                        markdown = fixture("fixtures/ligmar/warrior.md"),
                        notePath = "Ligmar Online/Персонажи/Воин.md",
                        fallbackName = "Воин",
                    ),
                ),
                stash = StashParser.parse(
                    markdown = fixture("fixtures/ligmar/stash.md"),
                    notePath = "Ligmar Online/Тайник.md",
                ),
            )
            val item = ParsedItem(
                name = "Шлем бури",
                slot = Slot.HELMET,
                quality = ItemQuality.LEGENDARY,
                tier = ItemRank.IV,
                gemSockets = GemSockets(total = 3, empty = 3),
                power = 120,
                requirements = ParsedRequirements(classes = listOf("Воин"), level = 40),
            )
            val top = AdviceService().evaluateNewItem(item, context).first()
            assertTrue(top.verdict == Verdict.GIVE || top.verdict == Verdict.EQUIP)
            assertEquals("Воин", top.whomOrWhere)
            assertTrue("сетевые обращения: $attempts", attempts.isEmpty())
        } finally {
            ProxySelector.setDefault(previous)
        }
    }

    @Test
    fun app_declares_no_network_or_cloud_model() {
        val manifest = File(main, "AndroidManifest.xml").readText()
        assertFalse(manifest.contains("android.permission.INTERNET"))

        val network = Regex("""java\.net\.|javax\.net\.|okhttp|HttpURLConnection|openConnection""")
        val offenders = File(main, "java").walk()
            .filter { it.isFile && it.extension == "kt" && network.containsMatchIn(it.readText()) }
            .map { it.name }
            .toList()
        assertTrue("сетевой код: $offenders", offenders.isEmpty())

        for (layout in listOf("fragment_home.xml", "fragment_settings.xml")) {
            assertFalse(File(main, "res/layout/$layout").readText().contains("@+id/llm"))
        }
    }

    @Test
    fun legacy_cloud_settings_are_removed() {
        val context = RuntimeEnvironment.getApplication()
        val prefs = context.getSharedPreferences(LegacySettingsCleanup.LEGACY_PREFS, Context.MODE_PRIVATE)
        prefs.edit().putString("api_key", "old").commit()
        val file = File(context.applicationInfo.dataDir, "shared_prefs/${LegacySettingsCleanup.LEGACY_PREFS}.xml")
        assertTrue(file.exists())

        LegacySettingsCleanup.run(context)

        assertFalse(file.exists())
        assertTrue(
            context.getSharedPreferences(LegacySettingsCleanup.LEGACY_PREFS, Context.MODE_PRIVATE).all.isEmpty(),
        )
    }

    private fun fixture(path: String): String =
        requireNotNull(javaClass.classLoader?.getResourceAsStream(path)).bufferedReader(Charsets.UTF_8).use { it.readText() }
}
