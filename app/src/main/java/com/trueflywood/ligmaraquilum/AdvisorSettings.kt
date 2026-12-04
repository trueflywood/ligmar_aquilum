package com.trueflywood.ligmaraquilum

import android.content.Context

object AdvisorSettings {
    const val CHARACTER_COUNT = 6

    private const val PREFS = "advisor_settings"
    private const val KEY_WORKSPACE = "workspace"
    private const val KEY_SYNC_BEFORE = "sync_before_advice"
    private const val KEY_NOTE_PATH = "note_path"
    private const val KEY_SELECTED_CHARACTER = "selected_character"
    private const val KEY_CHARACTER_NOTE_PREFIX = "character_note_"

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

    /** Character slot index in 1..CHARACTER_COUNT. */
    fun selectedCharacter(context: Context): Int =
        prefs(context).getInt(KEY_SELECTED_CHARACTER, 1).coerceIn(1, CHARACTER_COUNT)

    fun setSelectedCharacter(context: Context, index: Int) {
        prefs(context).edit()
            .putInt(KEY_SELECTED_CHARACTER, index.coerceIn(1, CHARACTER_COUNT))
            .apply()
    }

    /** Path for character slot 1..CHARACTER_COUNT; may be blank. */
    fun characterNotePath(context: Context, index: Int): String =
        prefs(context).getString(characterNoteKey(index), null).orEmpty()

    fun setCharacterNotePath(context: Context, index: Int, path: String) {
        prefs(context).edit()
            .putString(characterNoteKey(index), path.trim())
            .apply()
    }

    private fun characterNoteKey(index: Int): String =
        KEY_CHARACTER_NOTE_PREFIX + index.coerceIn(1, CHARACTER_COUNT)
}
