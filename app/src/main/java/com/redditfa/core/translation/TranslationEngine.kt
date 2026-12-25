package com.redditfa.core.translation

import com.redditfa.core.inference.LlamaEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.coroutineContext

/**
 * Implementation of [TranslationEngine] using LlamaEngine for local inference.
 */
@Singleton
class TranslationEngineImpl @Inject constructor(
    private val llamaEngine: LlamaEngine,
) : TranslationEngine {

    @Volatile
    private var modelPtr: Long = 0L

    @Volatile
    private var currentGenerationPtr: Long = 0L

    private val lock = Any()

    /**
     * Loads the translation model. Must be called before translate().
     * @param modelPath Path to the GGUF model file
     * @param contextSize Context window size
     * @param threads Number of threads for inference
     * @return true if model loaded successfully
     */
    fun loadModel(
        modelPath: String,
        contextSize: Int = 2048,
        threads: Int = LlamaEngine.recommendedThreadCount()
    ): Boolean {
        synchronized(lock) {
            if (modelPtr != 0L) {
                llamaEngine.freeModel(modelPtr)
            }
            modelPtr = llamaEngine.loadModel(modelPath, contextSize, threads)
            return modelPtr != 0L
        }
    }

    fun isModelLoaded(): Boolean = modelPtr != 0L

    override suspend fun translate(text: String, onPartial: (String) -> Unit): String {
        val ptr = modelPtr
        require(ptr != 0L) { "Model not loaded. Call loadModel() first." }

        return withContext(Dispatchers.Default) {
            // Split long text by paragraphs for better handling
            val paragraphs = text.split("\n\n").filter { it.isNotBlank() }

            if (paragraphs.size <= 1) {
                translateSingle(ptr, text, onPartial)
            } else {
                val results = StringBuilder()
                for ((index, paragraph) in paragraphs.withIndex()) {
                    coroutineContext.ensureActive()

                    val translated = translateSingle(ptr, paragraph) { partial ->
                        onPartial(results.toString() + partial)
                    }
                    results.append(translated)
                    if (index < paragraphs.size - 1) {
                        results.append("\n\n")
                    }
                }
                results.toString()
            }
        }
    }

    private fun translateSingle(
        ptr: Long,
        text: String,
        onPartial: (String) -> Unit = {}
    ): String {
        val prompt = "English:\n$text\nPersian:\n"
        val result = StringBuilder()

        synchronized(lock) {
            currentGenerationPtr = ptr
        }
        try {
            llamaEngine.generateStream(ptr, prompt) { token ->
                result.append(token)
                onPartial(result.toString())
            }
        } finally {
            synchronized(lock) {
                currentGenerationPtr = 0L
            }
        }

        return result.toString()
    }

    override fun modelVersion(): String = "llama-translation-v1"

    fun cancel() {
        synchronized(lock) {
            val ptr = currentGenerationPtr
            if (ptr != 0L) {
                llamaEngine.cancelGeneration(ptr)
            }
        }
    }

    fun release() {
        synchronized(lock) {
            cancel()
            if (modelPtr != 0L) {
                llamaEngine.freeModel(modelPtr)
                modelPtr = 0L
            }
        }
    }
}
