package com.redditfa.core.translation

import com.redditfa.core.inference.LlamaEngine
import kotlinx.coroutines.ensureActive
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
    private var cancelled = false

    private var modelPtr: Long = 0L

    override suspend fun translate(text: String, onPartial: (String) -> Unit): String {
        cancelled = false

        // Split long text by paragraphs for better handling
        val paragraphs = text.split("\n\n").filter { it.isNotBlank() }

        if (paragraphs.size <= 1) {
            return translateSingle(text, onPartial)
        }

        val results = StringBuilder()
        for ((index, paragraph) in paragraphs.withIndex()) {
            coroutineContext.ensureActive()
            if (cancelled) break

            val translated = translateSingle(paragraph) { partial ->
                onPartial(results.toString() + partial)
            }
            results.append(translated)
            if (index < paragraphs.size - 1) {
                results.append("\n\n")
            }
        }

        return results.toString()
    }

    private fun translateSingle(text: String, onPartial: (String) -> Unit = {}): String {
        val prompt = "English:\n$text\nPersian:\n"
        val result = StringBuilder()

        llamaEngine.generateStream(modelPtr, prompt) { token ->
            if (!cancelled) {
                result.append(token)
                onPartial(result.toString())
            }
        }

        return result.toString()
    }

    override fun modelVersion(): String = "llama-translation-v1"

    fun cancel() {
        cancelled = true
        if (modelPtr != 0L) {
            llamaEngine.cancelGeneration(modelPtr)
        }
    }
}
