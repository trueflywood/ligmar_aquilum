package com.trueflywood.ligmaraquilum.ligmar.explain

/** Мост к llama.cpp. Модель читается из локального файла по смещению [open]. */
internal object LlamaNative {
    @JvmStatic external fun open(path: String, offset: Long, contextSize: Int, threads: Int): Long

    @JvmStatic external fun generate(
        handle: Long,
        request: Int,
        prompt: ByteArray,
        maxTokens: Int,
        temperature: Float,
        seed: Int,
    ): ByteArray?

    @JvmStatic external fun cancel(handle: Long, request: Int)

    @JvmStatic external fun close(handle: Long)
}
