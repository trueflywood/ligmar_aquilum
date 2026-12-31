package com.trueflywood.ligmaraquilum

import android.content.Context
import com.trueflywood.ligmaraquilum.ligmar.LigmarRepository
import com.trueflywood.ligmaraquilum.ligmar.advice.AdviceSnapshot
import com.trueflywood.ligmaraquilum.ligmar.advice.AdviceSnapshots
import com.trueflywood.ligmaraquilum.ligmar.advice.contextForAdvice
import com.trueflywood.ligmaraquilum.ligmar.advice.AdviceContext

/** Чтение и повторное использование снимка карточек, тайника и библиотеки. */
object AdviceSnapshotLoader {
    fun characterPaths(context: Context): List<String> =
        CharacterRole.entries.map { AdvisorSettings.characterNotePath(context, it) }

    fun stashPath(context: Context): String = LigmarRepository.stashPathFromSettings(context)

    fun restore(context: Context): AdviceSnapshot? {
        val app = context.applicationContext
        val saved = AdviceSnapshots.restore(app.filesDir) ?: return null
        return saved.takeIf { it.matches(characterPaths(app), stashPath(app)) }
    }

    fun current(context: Context, api: AquilumApi): AdviceSnapshot {
        val app = context.applicationContext
        return AdviceSnapshots.currentOrLoad(app.filesDir, characterPaths(app), stashPath(app)) {
            read(app, api)
        }
    }

    fun reload(context: Context, api: AquilumApi): AdviceSnapshot {
        val app = context.applicationContext
        return AdviceSnapshots.reload(app.filesDir) { read(app, api) }
    }

    fun adviceContext(context: Context, api: AquilumApi): AdviceContext {
        val app = context.applicationContext
        return current(app, api).contextForAdvice(
            AdvisorSettings.adviceProfileByClass(app),
            selectedCharacter = null,
        )
    }

    private fun read(app: Context, api: AquilumApi): AdviceSnapshot {
        if (!api.discover().found || !api.hasAccessPermission()) {
            error("Нет доступа к базе Aquilum")
        }
        val loaded = LigmarRepository(api).loadAdviceSnapshot(stashPath(app), characterPaths(app))
        return loaded.value ?: error(loaded.error ?: "нет данных")
    }
}
