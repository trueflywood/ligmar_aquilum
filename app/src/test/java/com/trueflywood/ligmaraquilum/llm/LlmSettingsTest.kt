package com.trueflywood.ligmaraquilum.llm

import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [26])
class LlmSettingsTest {
    private val cipher = object : LlmKeyCipher {
        override fun encrypt(plain: String) = plain.reversed()
        override fun decrypt(stored: String) = stored.reversed()
    }

    @Test
    fun defaults_to_rules_only_and_stores_key_encrypted() {
        val context = RuntimeEnvironment.getApplication()
        val settings = LlmSettings(context, cipher)
        assertTrue(settings.rulesOnly)
        assertNull(settings.apiKey())
        assertEquals(OpenAiCompatibleLlmClient.DEFAULT_BASE_URL, settings.baseUrl)

        settings.setApiKey(" test-key ")
        assertEquals("test-key", settings.apiKey())
        val raw = context.getSharedPreferences(LlmSettings.PREFS, Context.MODE_PRIVATE).all.values
        assertFalse(raw.contains("test-key"))

        settings.setApiKey(null)
        assertNull(settings.apiKey())
    }
}
