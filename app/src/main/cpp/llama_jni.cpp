/**
 * JNI bridge for llama.cpp inference.
 * Complete implementation with streaming support and cancellation.
 */

#include <jni.h>
#include <string>
#include <atomic>
#include <unordered_map>
#include <mutex>
#include <vector>
#include <thread>
#include <chrono>
#include <android/log.h>

#ifdef LLAMA_AVAILABLE
#include "llama.h"
#endif

#define LOG_TAG "RedditFaLlama"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)
#define LOGD(...) __android_log_print(ANDROID_LOG_DEBUG, LOG_TAG, __VA_ARGS__)

// Context wrapper holding llama state and cancellation flag
struct LlamaContext {
#ifdef LLAMA_AVAILABLE
    llama_model* model = nullptr;
    llama_context* ctx = nullptr;
#endif
    std::atomic<bool> cancel_requested{false};
    int n_threads = 4;
};

// Global map protecting context pointers
static std::mutex g_contexts_mutex;
static std::unordered_map<jlong, LlamaContext*> g_contexts;

static LlamaContext* get_context(jlong ptr) {
    std::lock_guard<std::mutex> lock(g_contexts_mutex);
    auto it = g_contexts.find(ptr);
    return (it != g_contexts.end()) ? it->second : nullptr;
}

static void register_context(jlong ptr, LlamaContext* ctx) {
    std::lock_guard<std::mutex> lock(g_contexts_mutex);
    g_contexts[ptr] = ctx;
}

static void unregister_context(jlong ptr) {
    std::lock_guard<std::mutex> lock(g_contexts_mutex);
    g_contexts.erase(ptr);
}

extern "C" {

// =============================================================================
// loadModel: Load a GGUF model from disk
// =============================================================================
JNIEXPORT jlong JNICALL
Java_com_redditfa_core_inference_LlamaEngine_loadModel(
        JNIEnv* env,
        jobject /* this */,
        jstring modelPath,
        jint nCtx,
        jint nThreads) {
#ifdef LLAMA_AVAILABLE
    const char* path = env->GetStringUTFChars(modelPath, nullptr);
    if (!path) {
        LOGE("Failed to get model path string");
        return 0;
    }
    LOGI("Loading model from: %s (ctx=%d, threads=%d)", path, nCtx, nThreads);

    // Initialize llama backend (safe to call multiple times)
    llama_backend_init();

    // Model parameters
    llama_model_params model_params = llama_model_default_params();

    // Load model
    llama_model* model = llama_load_model_from_file(path, model_params);
    env->ReleaseStringUTFChars(modelPath, path);

    if (!model) {
        LOGE("Failed to load model");
        return 0;
    }

    // Context parameters
    llama_context_params ctx_params = llama_context_default_params();
    ctx_params.n_ctx = static_cast<uint32_t>(nCtx > 0 ? nCtx : 2048);
    ctx_params.n_threads = static_cast<uint32_t>(nThreads > 0 ? nThreads : 4);
    ctx_params.n_threads_batch = ctx_params.n_threads;

    // Create context
    llama_context* ctx = llama_new_context_with_model(model, ctx_params);
    if (!ctx) {
        LOGE("Failed to create llama context");
        llama_free_model(model);
        return 0;
    }

    // Create wrapper
    auto* wrapper = new LlamaContext();
    wrapper->model = model;
    wrapper->ctx = ctx;
    wrapper->n_threads = ctx_params.n_threads;

    jlong ptr = reinterpret_cast<jlong>(wrapper);
    register_context(ptr, wrapper);

    LOGI("Model loaded successfully, handle: %lld", (long long)ptr);
    return ptr;
#else
    LOGE("llama.cpp not available - built without LLAMA_AVAILABLE");
    return 0;
#endif
}

// =============================================================================
// generate: Non-streaming generation
// =============================================================================
JNIEXPORT jstring JNICALL
Java_com_redditfa_core_inference_LlamaEngine_generate(
        JNIEnv* env,
        jobject /* this */,
        jlong modelPtr,
        jstring prompt,
        jint maxTokens,
        jfloat temperature) {
#ifdef LLAMA_AVAILABLE
    LlamaContext* wrapper = get_context(modelPtr);
    if (!wrapper || !wrapper->ctx || !wrapper->model) {
        LOGE("Invalid model pointer: %lld", (long long)modelPtr);
        return env->NewStringUTF("");
    }

    const char* prompt_cstr = env->GetStringUTFChars(prompt, nullptr);
    if (!prompt_cstr) {
        LOGE("Failed to get prompt string");
        return env->NewStringUTF("");
    }
    std::string prompt_str(prompt_cstr);
    env->ReleaseStringUTFChars(prompt, prompt_cstr);

    LOGD("Generate: prompt_len=%zu, max_tokens=%d, temp=%.2f",
         prompt_str.length(), maxTokens, temperature);

    // Reset cancellation flag
    wrapper->cancel_requested.store(false);

    llama_context* ctx = wrapper->ctx;
    llama_model* model = wrapper->model;

    // Tokenize input
    int n_prompt_tokens = llama_tokenize(model, prompt_str.c_str(), prompt_str.length(),
                                          nullptr, 0, true, true);
    if (n_prompt_tokens < 0) {
        n_prompt_tokens = -n_prompt_tokens;
    }

    std::vector<llama_token> tokens(n_prompt_tokens);
    int actual = llama_tokenize(model, prompt_str.c_str(), prompt_str.length(),
                                 tokens.data(), tokens.size(), true, true);
    if (actual < 0) {
        LOGE("Tokenization failed");
        return env->NewStringUTF("");
    }
    tokens.resize(actual);

    // Clear KV cache
    llama_kv_cache_clear(ctx);

    // Create batch for prompt processing
    llama_batch batch = llama_batch_init(tokens.size(), 0, 1);
    for (size_t i = 0; i < tokens.size(); i++) {
        llama_batch_add(batch, tokens[i], i, {0}, false);
    }
    batch.logits[batch.n_tokens - 1] = true;

    // Process prompt
    if (llama_decode(ctx, batch) != 0) {
        LOGE("Failed to decode prompt");
        llama_batch_free(batch);
        return env->NewStringUTF("");
    }
    llama_batch_free(batch);

    // Setup sampler
    llama_sampler* sampler = llama_sampler_chain_init(llama_sampler_chain_default_params());
    llama_sampler_chain_add(sampler, llama_sampler_init_temp(temperature > 0 ? temperature : 0.7f));
    llama_sampler_chain_add(sampler, llama_sampler_init_dist(42));

    // Generate tokens
    std::string result;
    int n_cur = tokens.size();
    int n_gen = maxTokens > 0 ? maxTokens : 256;

    for (int i = 0; i < n_gen; i++) {
        // Check cancellation
        if (wrapper->cancel_requested.load()) {
            LOGI("Generation cancelled");
            break;
        }

        // Sample next token
        llama_token new_token = llama_sampler_sample(sampler, ctx, -1);

        // Check for end of generation
        if (llama_token_is_eog(model, new_token)) {
            break;
        }

        // Convert token to text
        char buf[256];
        int n = llama_token_to_piece(model, new_token, buf, sizeof(buf), 0, true);
        if (n > 0) {
            result.append(buf, n);
        }

        // Prepare batch for next token
        llama_batch next_batch = llama_batch_init(1, 0, 1);
        llama_batch_add(next_batch, new_token, n_cur, {0}, true);
        n_cur++;

        if (llama_decode(ctx, next_batch) != 0) {
            LOGE("Decode failed at token %d", i);
            llama_batch_free(next_batch);
            break;
        }
        llama_batch_free(next_batch);
    }

    llama_sampler_free(sampler);
    LOGD("Generated %zu chars", result.length());

    return env->NewStringUTF(result.c_str());
#else
    LOGE("llama.cpp not available");
    return env->NewStringUTF("[llama.cpp not linked]");
#endif
}

// =============================================================================
// generateStream: Streaming generation with callback
// =============================================================================
JNIEXPORT void JNICALL
Java_com_redditfa_core_inference_LlamaEngine_generateStream(
        JNIEnv* env,
        jobject /* this */,
        jlong modelPtr,
        jstring prompt,
        jobject callback) {
#ifdef LLAMA_AVAILABLE
    LlamaContext* wrapper = get_context(modelPtr);
    if (!wrapper || !wrapper->ctx || !wrapper->model) {
        LOGE("Invalid model pointer for streaming: %lld", (long long)modelPtr);
        return;
    }

    const char* prompt_cstr = env->GetStringUTFChars(prompt, nullptr);
    if (!prompt_cstr) {
        LOGE("Failed to get prompt string for streaming");
        return;
    }
    std::string prompt_str(prompt_cstr);
    env->ReleaseStringUTFChars(prompt, prompt_cstr);

    LOGD("StreamGenerate: prompt_len=%zu", prompt_str.length());

    // Reset cancellation flag
    wrapper->cancel_requested.store(false);

    // Get callback method - Kotlin lambda implements Function1<String, Unit>
    jclass callbackClass = env->GetObjectClass(callback);
    if (!callbackClass) {
        LOGE("Failed to get callback class");
        return;
    }
    jmethodID invokeMethod = env->GetMethodID(callbackClass, "invoke",
                                               "(Ljava/lang/Object;)Ljava/lang/Object;");
    env->DeleteLocalRef(callbackClass);  // Release local ref after getting method ID
    if (!invokeMethod) {
        LOGE("Failed to find invoke method on callback");
        return;
    }

    llama_context* ctx = wrapper->ctx;
    llama_model* model = wrapper->model;

    // Tokenize input
    int n_prompt_tokens = llama_tokenize(model, prompt_str.c_str(), prompt_str.length(),
                                          nullptr, 0, true, true);
    if (n_prompt_tokens < 0) {
        n_prompt_tokens = -n_prompt_tokens;
    }

    std::vector<llama_token> tokens(n_prompt_tokens);
    int actual = llama_tokenize(model, prompt_str.c_str(), prompt_str.length(),
                                 tokens.data(), tokens.size(), true, true);
    if (actual < 0) {
        LOGE("Tokenization failed for streaming");
        return;
    }
    tokens.resize(actual);

    // Clear KV cache
    llama_kv_cache_clear(ctx);

    // Create batch for prompt processing
    llama_batch batch = llama_batch_init(tokens.size(), 0, 1);
    for (size_t i = 0; i < tokens.size(); i++) {
        llama_batch_add(batch, tokens[i], i, {0}, false);
    }
    batch.logits[batch.n_tokens - 1] = true;

    // Process prompt
    if (llama_decode(ctx, batch) != 0) {
        LOGE("Failed to decode prompt for streaming");
        llama_batch_free(batch);
        return;
    }
    llama_batch_free(batch);

    // Setup sampler (use reasonable defaults for streaming)
    llama_sampler* sampler = llama_sampler_chain_init(llama_sampler_chain_default_params());
    llama_sampler_chain_add(sampler, llama_sampler_init_temp(0.7f));
    llama_sampler_chain_add(sampler, llama_sampler_init_dist(42));

    // Generate and stream tokens
    int n_cur = tokens.size();
    const int max_tokens = 1024;  // Safety limit for streaming

    for (int i = 0; i < max_tokens; i++) {
        // Check cancellation
        if (wrapper->cancel_requested.load()) {
            LOGI("Stream generation cancelled");
            break;
        }

        // Sample next token
        llama_token new_token = llama_sampler_sample(sampler, ctx, -1);

        // Check for end of generation
        if (llama_token_is_eog(model, new_token)) {
            break;
        }

        // Convert token to text
        char buf[256];
        int n = llama_token_to_piece(model, new_token, buf, sizeof(buf), 0, true);
        if (n > 0) {
            std::string token_str(buf, n);
            jstring jtoken = env->NewStringUTF(token_str.c_str());

            // Invoke callback with the token
            env->CallObjectMethod(callback, invokeMethod, jtoken);
            env->DeleteLocalRef(jtoken);

            // Check for exceptions
            if (env->ExceptionCheck()) {
                LOGE("Exception in callback");
                env->ExceptionClear();
                break;
            }
        }

        // Prepare batch for next token
        llama_batch next_batch = llama_batch_init(1, 0, 1);
        llama_batch_add(next_batch, new_token, n_cur, {0}, true);
        n_cur++;

        if (llama_decode(ctx, next_batch) != 0) {
            LOGE("Decode failed at token %d in stream", i);
            llama_batch_free(next_batch);
            break;
        }
        llama_batch_free(next_batch);
    }

    llama_sampler_free(sampler);
    LOGD("Stream generation complete");
#else
    LOGE("llama.cpp not available for streaming");
#endif
}

// =============================================================================
// cancelGeneration: Set abort flag for in-flight generation
// =============================================================================
JNIEXPORT void JNICALL
Java_com_redditfa_core_inference_LlamaEngine_cancelGeneration(
        JNIEnv* env,
        jobject /* this */,
        jlong modelPtr) {
    LlamaContext* wrapper = get_context(modelPtr);
    if (wrapper) {
        LOGI("Cancellation requested for handle: %lld", (long long)modelPtr);
        wrapper->cancel_requested.store(true);
    } else {
        LOGE("Cancel: invalid model pointer %lld", (long long)modelPtr);
    }
}

// =============================================================================
// freeModel: Release all native resources
// =============================================================================
JNIEXPORT void JNICALL
Java_com_redditfa_core_inference_LlamaEngine_freeModel(
        JNIEnv* env,
        jobject /* this */,
        jlong modelPtr) {
    LOGI("Freeing model handle: %lld", (long long)modelPtr);

    LlamaContext* wrapper = get_context(modelPtr);
    if (!wrapper) {
        LOGE("Free: invalid model pointer %lld", (long long)modelPtr);
        return;
    }

    // Request cancellation first to stop any in-flight generation
    wrapper->cancel_requested.store(true);

    // Unregister to prevent new access
    unregister_context(modelPtr);

    // Brief delay to allow in-flight operations to notice cancellation and exit
    // This is a best-effort approach; callers should ensure no generation is active
    // before calling freeModel for guaranteed safety.
    std::this_thread::sleep_for(std::chrono::milliseconds(10));

#ifdef LLAMA_AVAILABLE
    if (wrapper->ctx) {
        llama_free(wrapper->ctx);
        wrapper->ctx = nullptr;
    }
    if (wrapper->model) {
        llama_free_model(wrapper->model);
        wrapper->model = nullptr;
    }
#endif

    delete wrapper;
    LOGI("Model freed successfully");
}

// =============================================================================
// Legacy native methods (kept for backwards compatibility)
// =============================================================================
JNIEXPORT jlong JNICALL
Java_com_redditfa_core_inference_LlamaEngine_nativeInit(
        JNIEnv* env,
        jobject thiz,
        jstring modelPath) {
    // Delegate to new API with defaults
    return Java_com_redditfa_core_inference_LlamaEngine_loadModel(
        env, thiz, modelPath, 2048, 4);
}

JNIEXPORT jstring JNICALL
Java_com_redditfa_core_inference_LlamaEngine_nativeInfer(
        JNIEnv* env,
        jobject thiz,
        jlong contextPtr,
        jstring prompt) {
    // Delegate to new API with defaults
    return Java_com_redditfa_core_inference_LlamaEngine_generate(
        env, thiz, contextPtr, prompt, 256, 0.7f);
}

JNIEXPORT void JNICALL
Java_com_redditfa_core_inference_LlamaEngine_nativeRelease(
        JNIEnv* env,
        jobject thiz,
        jlong contextPtr) {
    // Delegate to new API
    Java_com_redditfa_core_inference_LlamaEngine_freeModel(env, thiz, contextPtr);
}

} // extern "C"
