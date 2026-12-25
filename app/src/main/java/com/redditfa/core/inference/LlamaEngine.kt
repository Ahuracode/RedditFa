package com.redditfa.core.inference

/**
 * JNI wrapper for llama.cpp inference engine.
 *
 * All native functions are exposed via the native library `redditfa_llama`,
 * which is bundled with the app and loaded in the companion object.
 *
 * Instances are not thread-safe; native calls should be dispatched from a
 * single background thread (e.g. a dedicated inference coroutine/thread).
 */
class LlamaEngine {
    companion object {
        /**
         * Thread count chosen based on available device memory and cores.
         * Computed once and shared across engine instances.
         */
        init {
            System.loadLibrary("redditfa_llama")
        }

        /**
         * Detects a memory-aware thread count for inference.
         *
         * Leaves headroom on memory-constrained devices and never exceeds the
         * number of physical/AvailableProcessors cores.
         */
        private val DEFAULT_THREADS: Int by lazy {
            memoryAwareThreadCount()
        }

        /**
         * Returns the shared memory-aware thread count.
         */
        fun recommendedThreadCount(): Int = DEFAULT_THREADS

        /**
         * Picks a thread count based on available memory and CPU cores.
         *
         * - Low memory devices (< 2 GB) fall back to a conservative default.
         * - Threads are capped by the reported core count.
         */
        private fun memoryAwareThreadCount(): Int {
            val cores = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
            // Leave a couple of cores free for the UI/main thread.
            val cpuCapped = (cores - if (cores > 4) 2 else 0).coerceAtLeast(2)

            val maxThreads = getMaxThreadsFromMemory()
            return if (maxThreads > 0) {
                maxThreads.coerceAtMost(cpuCapped)
            } else {
                // No reliable memory info; default to half the available cores.
                cpuCapped
            }
        }

        /**
         * Estimates a safe thread limit from the JVM heap (a reliable signal
         * available without a Context). Returns -1 when heap info is
         * unavailable, letting the caller fall back to the core-based default.
         */
        private fun getMaxThreadsFromMemory(): Int {
            val maxHeapMb = try {
                Runtime.getRuntime().maxMemory() / (1024 * 1024)
            } catch (e: Throwable) {
                -1L
            }
            if (maxHeapMb <= 0) return -1

            // Conservative mapping of heap size to a usable thread limit.
            return when {
                maxHeapMb >= 512 -> 4
                maxHeapMb >= 256 -> 3
                else -> 2
            }
        }
    }

    /**
     * Loads a GGUF model from disk and returns the native handle.
     * Returns 0 on failure. Callers must pass the returned handle to the
     * other native functions.
     */
    external fun loadModel(path: String, nCtx: Int, nThreads: Int): Long

    /**
     * Runs a non-streaming generation pass and returns the complete text.
     */
    external fun generate(modelPtr: Long, prompt: String, maxTokens: Int, temperature: Float): String

    /**
     * Runs a streaming generation, invoking [callback] with incremental chunks.
     */
    external fun generateStream(modelPtr: Long, prompt: String, callback: (String) -> Unit)

    /**
     * Requests cancellation of any in-flight generation for [modelPtr].
     */
    external fun cancelGeneration(modelPtr: Long)

    /**
     * Frees native resources associated with [modelPtr].
     */
    external fun freeModel(modelPtr: Long)
}
