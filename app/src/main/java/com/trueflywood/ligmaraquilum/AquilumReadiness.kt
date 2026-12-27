package com.trueflywood.ligmaraquilum

import org.json.JSONObject

/**
 * Готовность базы Aquilum для совета. Нужна только для понятных пустых состояний на Главной.
 */
enum class AquilumReadiness {
    READY,
    NO_AQUILUM,
    NO_PERMISSION,
    ACCESS_DISABLED,
    EMPTY_LIGMAR,
    INDEXING,
    UNAVAILABLE,
}

object AquilumReadinessProbe {
    fun check(api: AquilumApi, configuredNotes: List<String>): AquilumReadiness {
        if (!api.discover().found) return AquilumReadiness.NO_AQUILUM
        if (!api.hasAccessPermission()) return AquilumReadiness.NO_PERMISSION

        val listing = api.listNotes(folder = AquilumApi.LIGMAR_FOLDER, limit = 1)
        val folder = classifyListing(listing)
        if (folder == AquilumReadiness.ACCESS_DISABLED || folder == AquilumReadiness.UNAVAILABLE) {
            return folder
        }

        val indexing = isIndexBuilding(api.indexStatus())
        if (folder == AquilumReadiness.EMPTY_LIGMAR) {
            val custom = configuredNotes
                .map { it.trim() }
                .filter { it.isNotEmpty() && !it.startsWith("${AquilumApi.LIGMAR_FOLDER}/") }
                .distinct()
            val hasCustom = custom.any { api.readNote(note = it, limit = 1).ok }
            if (!hasCustom) {
                val syncing = isSyncRunning(api.syncStatus())
                return if (indexing || syncing) AquilumReadiness.INDEXING else AquilumReadiness.EMPTY_LIGMAR
            }
        }
        return if (indexing) AquilumReadiness.INDEXING else AquilumReadiness.READY
    }

    fun classifyListing(response: AquilumApi.Response): AquilumReadiness {
        if (!response.ok) {
            val error = response.error.orEmpty().lowercase()
            return when {
                error.contains("доступ для приложений") || error.contains("access_api") ->
                    AquilumReadiness.ACCESS_DISABLED
                error.contains("папка не найдена") -> AquilumReadiness.EMPTY_LIGMAR
                else -> AquilumReadiness.UNAVAILABLE
            }
        }
        val root = response.result as? JSONObject ?: return AquilumReadiness.READY
        val notes = root.optJSONArray("notes")
        val empty = when {
            root.has("total") -> root.optInt("total", 0) <= 0
            notes != null -> notes.length() == 0
            else -> false
        }
        return if (empty) AquilumReadiness.EMPTY_LIGMAR else AquilumReadiness.READY
    }

    /**
     * `get_index_status`: только `state = indexing`. Флаг `updating` поднимается
     * при каждом открытии уже готового индекса, поэтому сам по себе не признак.
     */
    fun isIndexBuilding(response: AquilumApi.Response): Boolean {
        if (!response.ok) {
            return response.error.orEmpty().lowercase().contains("индексируется")
        }
        val root = response.result as? JSONObject ?: return false
        return root.optString("state").equals("indexing", ignoreCase = true)
    }

    fun isSyncRunning(response: AquilumApi.Response): Boolean {
        if (!response.ok) return false
        val root = response.result as? JSONObject ?: return false
        return root.optString("state").equals("running", ignoreCase = true)
    }
}
