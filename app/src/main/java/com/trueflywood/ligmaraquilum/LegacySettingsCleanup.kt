package com.trueflywood.ligmaraquilum

import android.content.Context
import java.io.File
import java.security.KeyStore

/** Удаляет настройки и ключ облачной модели, оставшиеся после v0.1.77. */
object LegacySettingsCleanup {
    const val LEGACY_PREFS = "llm_settings"
    private const val LEGACY_KEY_ALIAS = "ligmar_llm_api_key"

    fun run(context: Context) {
        val file = File(context.applicationInfo.dataDir, "shared_prefs/$LEGACY_PREFS.xml")
        if (!file.exists()) return
        context.getSharedPreferences(LEGACY_PREFS, Context.MODE_PRIVATE).edit().clear().commit()
        context.deleteSharedPreferences(LEGACY_PREFS)
        runCatching {
            KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.deleteEntry(LEGACY_KEY_ALIAS)
        }
    }
}
