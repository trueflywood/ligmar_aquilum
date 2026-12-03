package com.trueflywood.ligmaraquilum

import android.content.Context

object AdvisorSettings {
    private const val PREFS = "advisor_settings"
    private const val KEY_WORKSPACE = "workspace"
    private const val KEY_SYNC_BEFORE = "sync_before_advice"
    private const val KEY_NOTE_PATH = "note_path"

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun workspace(context: Context): String? =
        prefs(context).getString(KEY_WORKSPACE, null)?.takeIf { it.isNotBlank() }

    fun setWorkspace(context: Context, address: String?) {
        prefs(context).edit().putString(KEY_WORKSPACE, address?.takeIf { it.isNotBlank() }).apply()
    }

    fun syncBeforeAdvice(context: Context): Boolean =
        prefs(context).getBoolean(KEY_SYNC_BEFORE, false)

    fun setSyncBeforeAdvice(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_SYNC_BEFORE, enabled).apply()
    }

    fun notePath(context: Context): String =
        prefs(context).getString(KEY_NOTE_PATH, null)
            ?.takeIf { it.isNotBlank() }
            ?: AquilumApi.DEFAULT_CHARACTER_NOTE

    fun setNotePath(context: Context, path: String) {
        prefs(context).edit().putString(KEY_NOTE_PATH, path.trim()).apply()
    }
}
