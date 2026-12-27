package com.trueflywood.ligmaraquilum.ligmar.explain

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine

/**
 * Qwen3.5-2B, встроенная в APK. Работает только на устройстве.
 * Все вызовы модели идут в одном фоновом потоке.
 */
class OnDeviceModel private constructor(private val appContext: Context) {
    private val executor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "ligmar-explain").apply { isDaemon = true }
    }
    private val requests = AtomicInteger(0)
    private val lock = Any()
    private var handle = 0L
    private var cancelledUpTo = 0
    private var failed = false

    suspend fun explain(prompt: ExplanationPrompt): Explanation {
        val request = requests.incrementAndGet()
        return suspendCancellableCoroutine { cont ->
            cont.invokeOnCancellation { cancel(request) }
            executor.execute {
                if (!cont.isActive) return@execute
                val result = try {
                    val h = openIfNeeded()
                    if (h == null) {
                        Explanation.Unavailable
                    } else {
                        AdviceExplainer { text ->
                            if (!cont.isActive) {
                                null
                            } else {
                                LlamaNative.generate(h, request, text.toByteArray(Charsets.UTF_8), MAX_TOKENS, 0f, 1)
                                    ?.toString(Charsets.UTF_8)
                            }
                        }.explain(prompt)
                    }
                } catch (_: Throwable) {
                    Explanation.Unavailable
                }
                if (cont.isActive) cont.resume(result)
            }
        }
    }

    private fun cancel(request: Int) {
        synchronized(lock) {
            if (request > cancelledUpTo) cancelledUpTo = request
            if (handle != 0L) LlamaNative.cancel(handle, request)
        }
    }

    /** Освобождает память модели после текущей генерации. */
    fun release() {
        cancel(requests.get())
        executor.execute {
            synchronized(lock) {
                if (handle != 0L) LlamaNative.close(handle)
                handle = 0L
            }
        }
    }

    private fun openIfNeeded(): Long? {
        synchronized(lock) { if (handle != 0L) return handle }
        if (failed) return null
        val opened = try {
            if (!supported()) 0L else load()
        } catch (_: Throwable) {
            0L
        }
        if (opened == 0L) {
            failed = true
            return null
        }
        synchronized(lock) {
            handle = opened
            if (cancelledUpTo > 0) LlamaNative.cancel(opened, cancelledUpTo)
        }
        return opened
    }

    private fun supported(): Boolean {
        if (Build.SUPPORTED_ABIS.firstOrNull() != "arm64-v8a") return false
        val features = runCatching {
            File("/proc/cpuinfo").useLines { lines -> lines.firstOrNull { it.startsWith("Features") } }
        }.getOrNull().orEmpty().split(Regex("""\s+""")).toSet()
        if ("asimddp" !in features || "fphp" !in features) return false
        val memory = ActivityManager.MemoryInfo()
        (appContext.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(memory)
        if (memory.totalMem < MIN_RAM_BYTES) return false
        return modelEntry() != null
    }

    private fun load(): Long {
        val entry = modelEntry() ?: return 0L
        System.loadLibrary(LIBRARY)
        val threads = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)
        val apk = appContext.applicationInfo.sourceDir
        if (entry.offset % TENSOR_ALIGNMENT == 0L) {
            val direct = LlamaNative.open(apk, entry.offset, CONTEXT, threads)
            if (direct != 0L) return direct
        }
        val copy = copyOut(apk, entry) ?: return 0L
        return LlamaNative.open(copy.absolutePath, 0L, CONTEXT, threads)
    }

    private fun modelEntry(): ApkEntry? = runCatching {
        ApkEntry.find(File(appContext.applicationInfo.sourceDir), MODEL_ENTRY)
    }.getOrNull()

    private fun copyOut(apk: String, entry: ApkEntry): File? {
        val dir = File(appContext.noBackupFilesDir, "explain-model").apply { mkdirs() }
        val target = File(dir, "model.gguf")
        if (target.length() == entry.length) return target
        target.delete()
        if (dir.usableSpace < entry.length + 64L * 1024 * 1024) return null
        val part = File(dir, "model.gguf.part")
        FileInputStream(apk).use { input ->
            input.channel.position(entry.offset)
            FileOutputStream(part).use { out ->
                var done = 0L
                while (done < entry.length) {
                    val n = input.channel.transferTo(entry.offset + done, entry.length - done, out.channel)
                    if (n <= 0) break
                    done += n
                }
            }
        }
        return if (part.length() == entry.length && part.renameTo(target)) target else null.also { part.delete() }
    }

    companion object {
        const val MODEL_ENTRY = "lib/arm64-v8a/libqwen3_5_2b_model.so"
        private const val LIBRARY = "ligmar_explain"
        private const val CONTEXT = 2048
        private const val MAX_TOKENS = 200
        private const val TENSOR_ALIGNMENT = 32L
        private const val MIN_RAM_BYTES = 3L * 1024 * 1024 * 1024

        @Volatile private var instance: OnDeviceModel? = null

        fun get(context: Context): OnDeviceModel = instance ?: synchronized(this) {
            instance ?: OnDeviceModel(context.applicationContext).also { instance = it }
        }
    }
}
