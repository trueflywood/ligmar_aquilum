package com.trueflywood.ligmaraquilum

import android.content.Context

object AdvisorSettings {
    private const val PREFS = "advisor_settings"
    private const val KEY_WORKSPACE = "workspace"
    private const val KEY_SYNC_BEFORE = "sync_before_advice"
    private const val KEY_NOTE_PATH = "note_path"
    private const val KEY_SELECTED_CHARACTER = "selected_character_id"
    private const val KEY_CHARACTER_NOTE_PREFIX = "character_note_"
    private const val KEY_STASH_NOTE = "stash_note_path"

    const val STASH_SEARCH_QUERY = "тайник"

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
        prefs(context).getString(KEY_NOTE_PATH, null).orEmpty()

    fun setNotePath(context: Context, path: String) {
        prefs(context).edit().putString(KEY_NOTE_PATH, path.trim()).apply()
    }

    fun selectedCharacter(context: Context): CharacterRole {
        val saved = prefs(context).getString(KEY_SELECTED_CHARACTER, null)
        return CharacterRole.fromId(saved) ?: CharacterRole.WARRIOR
    }

    fun setSelectedCharacter(context: Context, role: CharacterRole) {
        prefs(context).edit().putString(KEY_SELECTED_CHARACTER, role.id).apply()
    }

    /** Путь заметки для роли; пустая строка = не выбран. */
    fun characterNotePath(context: Context, role: CharacterRole): String =
        prefs(context).getString(characterNoteKey(role), null).orEmpty()

    fun setCharacterNotePath(context: Context, role: CharacterRole, path: String?) {
        prefs(context).edit()
            .putString(characterNoteKey(role), path?.trim().orEmpty().ifBlank { null })
            .apply()
    }

    /** Путь заметки тайника; пустая строка = не выбран. */
    fun stashNotePath(context: Context): String =
        prefs(context).getString(KEY_STASH_NOTE, null).orEmpty()

    fun setStashNotePath(context: Context, path: String?) {
        prefs(context).edit()
            .putString(KEY_STASH_NOTE, path?.trim().orEmpty().ifBlank { null })
            .apply()
    }

    private fun characterNoteKey(role: CharacterRole): String =
        KEY_CHARACTER_NOTE_PREFIX + role.id
}
