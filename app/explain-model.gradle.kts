import java.net.HttpURLConnection
import java.net.URI
import java.security.MessageDigest

// Подготовка локальной модели объяснений на машине сборки.
// Приложение на телефоне ничего не скачивает: модель и движок лежат внутри APK.

val explainCache = File(System.getProperty("user.home"), ".cache/ligmar-advisor")
val llamaCommit = "7b923e60af99239b876f33c192b736623ab573cf"
val llamaDir = File(explainCache, "llama.cpp-$llamaCommit")

// Файл модели кладётся в lib/arm64-v8a: там записи APK выровнены по странице,
// и llama.cpp может отобразить модель в память прямо из APK.
val modelName = "libqwen3_5_2b_model.so"
val modelUrl = "https://huggingface.co/unsloth/Qwen3.5-2B-GGUF/resolve/" +
    "f6d5376be1edb4d416d56da11e5397a961aca8ae/Qwen3.5-2B-Q4_K_M.gguf"
val modelSha256 = "aaf42c8b7c3cab2bf3d69c355048d4a0ee9973d48f16c731c0520ee914699223"
val modelSize = 1_280_835_840L
val modelLibs = File(explainCache, "jnilibs")
val modelDir = File(modelLibs, "arm64-v8a")

fun sha256(file: File): String {
    val digest = MessageDigest.getInstance("SHA-256")
    file.inputStream().use { input ->
        val buf = ByteArray(1 shl 20)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            digest.update(buf, 0, n)
        }
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}

fun run(dir: File, vararg cmd: String) {
    val process = ProcessBuilder(*cmd).directory(dir).inheritIO().start()
    check(process.waitFor() == 0) { "Команда не выполнена: ${cmd.joinToString(" ")}" }
}

val fetchLlama = tasks.register("fetchLlamaCpp") {
    outputs.dir(llamaDir)
    doLast {
        if (File(llamaDir, ".ready").isFile) return@doLast
        llamaDir.deleteRecursively()
        llamaDir.mkdirs()
        run(llamaDir, "git", "init", "-q")
        run(llamaDir, "git", "fetch", "-q", "--depth", "1", "https://github.com/ggml-org/llama.cpp", llamaCommit)
        run(llamaDir, "git", "checkout", "-q", "FETCH_HEAD")
        File(llamaDir, ".ready").writeText(llamaCommit)
    }
}

val fetchModel = tasks.register("fetchExplainModel") {
    val target = File(modelDir, modelName)
    outputs.file(target)
    doLast {
        val stamp = File(explainCache, "$modelName.sha256")
        if (target.length() == modelSize && stamp.isFile && stamp.readText() == modelSha256) return@doLast
        modelDir.mkdirs()
        val part = File(explainCache, "$modelName.part")
        val connection = URI(modelUrl).toURL().openConnection() as HttpURLConnection
        connection.connectTimeout = 30_000
        connection.readTimeout = 120_000
        connection.inputStream.use { input -> part.outputStream().use { input.copyTo(it, 1 shl 20) } }
        val actual = sha256(part)
        check(actual == modelSha256) { "Неверная контрольная сумма модели: $actual" }
        target.delete()
        check(part.renameTo(target)) { "Не удалось сохранить модель" }
        stamp.writeText(modelSha256)
    }
}

extra["explainLlamaDir"] = llamaDir
extra["explainModelLibs"] = modelLibs
extra["fetchLlamaCpp"] = fetchLlama
extra["fetchExplainModel"] = fetchModel
