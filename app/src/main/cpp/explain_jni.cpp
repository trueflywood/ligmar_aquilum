#include <jni.h>

#include <algorithm>
#include <atomic>
#include <cstdio>
#include <string>
#include <vector>

#include "llama.h"

namespace {

struct Session {
    FILE * file = nullptr;
    llama_model * model = nullptr;
    llama_context * ctx = nullptr;
    llama_batch_ext * batch = nullptr;
    std::atomic<int> active{1};
    std::atomic<int> cancelled_up_to{0};

    bool cancelled() const { return cancelled_up_to.load() >= active.load(); }
};

constexpr int kBatch = 256;

bool abort_requested(void * data) {
    return static_cast<Session *>(data)->cancelled();
}

void release(Session * s) {
    if (!s) return;
    if (s->batch) llama_batch_ext_free(s->batch);
    if (s->ctx) llama_free(s->ctx);
    if (s->model) llama_model_free(s->model);
    if (s->file) fclose(s->file);
    delete s;
}

std::string from_bytes(JNIEnv * env, jbyteArray array) {
    const jsize n = env->GetArrayLength(array);
    std::string out(n, '\0');
    env->GetByteArrayRegion(array, 0, n, reinterpret_cast<jbyte *>(out.data()));
    return out;
}

jbyteArray to_bytes(JNIEnv * env, const std::string & value) {
    jbyteArray array = env->NewByteArray(static_cast<jsize>(value.size()));
    env->SetByteArrayRegion(array, 0, static_cast<jsize>(value.size()),
                            reinterpret_cast<const jbyte *>(value.data()));
    return array;
}

bool decode(Session * s, const llama_token * tokens, int count, llama_pos pos0, bool logits) {
    llama_batch_ext_clear(s->batch);
    for (int i = 0; i < count; ++i) {
        const int32_t idx = llama_batch_ext_add_token(s->batch, 0, tokens[i]);
        if (idx < 0) return false;
        const llama_pos pos = pos0 + i;
        llama_batch_ext_set_pos(s->batch, idx, &pos);
    }
    if (logits) llama_batch_ext_set_output_logits(s->batch, count - 1, true);
    return llama_process(s->ctx, LLAMA_PROCESS_TYPE_DECODE, s->batch) == 0;
}

}  // namespace

#define JNI(name) Java_com_trueflywood_ligmaraquilum_ligmar_explain_LlamaNative_##name

extern "C" {

JNIEXPORT jlong JNICALL JNI(open)(JNIEnv * env, jclass, jstring path, jlong offset, jint n_ctx, jint threads) {
    llama_log_set([](enum ggml_log_level, const char *, void *) {}, nullptr);
    llama_backend_init();

    const char * raw = env->GetStringUTFChars(path, nullptr);
    std::string file_path(raw);
    env->ReleaseStringUTFChars(path, raw);

    auto * s = new Session();
    s->file = fopen(file_path.c_str(), "rb");
    if (!s->file || fseeko(s->file, static_cast<off_t>(offset), SEEK_SET) != 0) {
        release(s);
        return 0;
    }

    llama_model_params mp = llama_model_default_params();
    mp.n_gpu_layers = 0;
    mp.load_mode = LLAMA_LOAD_MODE_MMAP;
    // Keep weights memory-mapped from the APK instead of repacking them into extra RAM.
    mp.use_extra_bufts = false;
    s->model = llama_model_load_from_file_ptr(s->file, mp);
    if (!s->model) {
        release(s);
        return 0;
    }

    llama_context_params cp = llama_context_default_params();
    cp.n_ctx = n_ctx;
    cp.n_batch = kBatch;
    cp.n_ubatch = kBatch;
    cp.n_seq_max = 1;
    cp.n_threads = threads;
    cp.n_threads_batch = threads;
    cp.abort_callback = abort_requested;
    cp.abort_callback_data = s;
    s->ctx = llama_init_from_model(s->model, cp);
    if (!s->ctx) {
        release(s);
        return 0;
    }
    s->batch = llama_batch_ext_init(s->ctx);
    return reinterpret_cast<jlong>(s);
}

JNIEXPORT void JNICALL JNI(cancel)(JNIEnv *, jclass, jlong handle, jint request) {
    auto * s = reinterpret_cast<Session *>(handle);
    int seen = s->cancelled_up_to.load();
    while (seen < request && !s->cancelled_up_to.compare_exchange_weak(seen, request)) {}
}

JNIEXPORT void JNICALL JNI(close)(JNIEnv *, jclass, jlong handle) {
    release(reinterpret_cast<Session *>(handle));
}

// Returns UTF-8 bytes of the completion, or null on failure or cancellation.
JNIEXPORT jbyteArray JNICALL JNI(generate)(JNIEnv * env, jclass, jlong handle, jint request,
                                           jbyteArray prompt_bytes, jint max_tokens,
                                           jfloat temperature, jint seed) {
    auto * s = reinterpret_cast<Session *>(handle);
    s->active.store(request);
    llama_memory_clear(llama_get_memory(s->ctx), true);

    const llama_vocab * vocab = llama_model_get_vocab(s->model);
    const std::string prompt = from_bytes(env, prompt_bytes);
    int n = -llama_tokenize(vocab, prompt.data(), static_cast<int32_t>(prompt.size()), nullptr, 0, true, true);
    if (n <= 0) return nullptr;
    std::vector<llama_token> tokens(n);
    n = llama_tokenize(vocab, prompt.data(), static_cast<int32_t>(prompt.size()), tokens.data(), n, true, true);
    if (n <= 0) return nullptr;
    tokens.resize(n);

    const int ctx_size = static_cast<int>(llama_n_ctx(s->ctx));
    if (n + 16 >= ctx_size) return nullptr;
    const int limit = std::min<int>(max_tokens, ctx_size - n - 1);

    for (int i = 0; i < n; i += kBatch) {
        const int count = std::min(kBatch, n - i);
        if (s->cancelled()) return nullptr;
        if (!decode(s, tokens.data() + i, count, i, i + count == n)) return nullptr;
    }

    llama_sampler * smpl = llama_sampler_chain_init(llama_sampler_chain_default_params());
    llama_sampler_chain_add(smpl, llama_sampler_init_top_k(20));
    if (temperature <= 0.0f) {
        llama_sampler_chain_add(smpl, llama_sampler_init_greedy());
    } else {
        llama_sampler_chain_add(smpl, llama_sampler_init_top_p(0.9f, 1));
        llama_sampler_chain_add(smpl, llama_sampler_init_temp(temperature));
        llama_sampler_chain_add(smpl, llama_sampler_init_dist(static_cast<uint32_t>(seed)));
    }

    std::string out;
    bool ok = true;
    llama_pos pos = n;
    for (int i = 0; i < limit; ++i) {
        if (s->cancelled()) {
            ok = false;
            break;
        }
        llama_token tok = llama_sampler_sample(smpl, s->ctx, -1);
        if (llama_vocab_is_eog(vocab, tok)) break;
        char buf[256];
        const int len = llama_token_to_piece(vocab, tok, buf, sizeof(buf), 0, false);
        if (len > 0) out.append(buf, len);
        if (i + 1 < limit && !decode(s, &tok, 1, pos++, true)) {
            ok = false;
            break;
        }
    }
    llama_sampler_free(smpl);
    if (!ok || s->cancelled()) return nullptr;
    return to_bytes(env, out);
}

}  // extern "C"
