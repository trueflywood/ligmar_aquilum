package com.trueflywood.ligmaraquilum

import android.content.Context
import com.trueflywood.ligmaraquilum.ligmar.advice.AdviceProfileId
import com.trueflywood.ligmaraquilum.ligmar.advice.AdviceProfiles
import com.trueflywood.ligmaraquilum.ligmar.advice.ProfileSelection

object AdvisorSettings {
    private const val PREFS = "advisor_settings"
    private const val KEY_WORKSPACE = "workspace"
    private const val KEY_SYNC_BEFORE = "sync_before_advice"
    private const val KEY_NOTE_PATH = "note_path"
    private const val KEY_SELECTED_CHARACTER = "selected_character_id"
    private const val KEY_CHARACTER_NOTE_PREFIX = "character_note_"
    private const val KEY_STASH_NOTE = "stash_note_path"
    private const val KEY_PROFILE_AUTO_PREFIX = "advice_profile_auto_"
    private const val KEY_PROFILE_ID_PREFIX = "advice_profile_id_"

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

    /**
     * Выбор профиля советов Deathwhisper для роли.
     * Дефолт: Воин/Убийца — авто по оружию; Маг/Жрец — PvE; Лучник/Страж — единственная сборка.
     */
    fun adviceProfileSelection(context: Context, role: CharacterRole): ProfileSelection {
        val klass = role.displayName
        val defaults = AdviceProfiles.defaultSelection(klass)
        val p = prefs(context)
        val autoKey = KEY_PROFILE_AUTO_PREFIX + role.id
        val idKey = KEY_PROFILE_ID_PREFIX + role.id
        if (!p.contains(autoKey) && !p.contains(idKey)) {
            return defaults
        }
        val auto = p.getBoolean(autoKey, defaults.autoFromWeapon)
        val savedId = AdviceProfileId.fromId(p.getString(idKey, null))
        return ProfileSelection(
            autoFromWeapon = auto,
            profileId = savedId ?: defaults.profileId,
        )
    }

    fun setAdviceProfileSelection(
        context: Context,
        role: CharacterRole,
        selection: ProfileSelection,
    ) {
        prefs(context).edit()
            .putBoolean(KEY_PROFILE_AUTO_PREFIX + role.id, selection.autoFromWeapon)
            .putString(
                KEY_PROFILE_ID_PREFIX + role.id,
                selection.profileId?.id,
            )
            .apply()
    }

    /** Карта «Воин» → выбор для [com.trueflywood.ligmaraquilum.ligmar.advice.AdviceContext]. */
    fun adviceProfileByClass(context: Context): Map<String, ProfileSelection> {
        val out = LinkedHashMap<String, ProfileSelection>()
        for (role in CharacterRole.entries) {
            out[role.displayName] = adviceProfileSelection(context, role)
        }
        return out
    }
}
