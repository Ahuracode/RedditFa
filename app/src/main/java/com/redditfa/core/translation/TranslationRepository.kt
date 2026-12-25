package com.redditfa.core.translation

import com.redditfa.core.database.TranslationDao
import com.redditfa.core.database.TranslationEntity
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Represents the state of a translation request.
 */
sealed class TranslationState {
    data object Loading : TranslationState()
    data class Streaming(val partial: String) : TranslationState()
    data class Success(val result: TranslationResult) : TranslationState()
    data class Error(val message: String) : TranslationState()
}

/**
 * Result of a completed translation.
 */
data class TranslationResult(
    val sourceText: String,
    val translatedText: String,
    val fromCache: Boolean = false
)

/**
 * Abstraction over the translation engine.
 * Implementations perform the actual translation, optionally streaming partial output.
 */
interface TranslationEngine {
    /**
     * Translates [text] into the target language.
     * [onPartial] is invoked with cumulative/incremental chunks as generation progresses.
     * Returns the completed translated text.
     */
    suspend fun translate(text: String, onPartial: (String) -> Unit = {}): String

    /** Identifier of the currently loaded translation model/version. */
    fun modelVersion(): String
}

/**
 * Repository implementing the repository pattern for translations.
 *
 * Flow:
 *  1. Emits [TranslationState.Loading].
 *  2. Checks the local cache ([TranslationDao]) by content hash.
 *  3. On cache hit, emits [TranslationState.Success] immediately.
 *  4. On cache miss, delegates to [TranslationEngine], emitting
 *     [TranslationState.Streaming] as partial chunks arrive and persisting
 *     the final result, then emits [TranslationState.Success].
 *  5. On any failure, emits [TranslationState.Error].
 */
@Singleton
class TranslationRepository @Inject constructor(
    private val translationDao: TranslationDao,
    private val translationEngine: TranslationEngine,
) {
    fun translate(text: String): Flow<TranslationState> = channelFlow {
        send(TranslationState.Loading)

        try {
            val hash = computeHash(text)

            val cached = translationDao.getByHash(hash)
            if (cached != null) {
                send(
                    TranslationState.Success(
                        TranslationResult(
                            sourceText = cached.sourceText,
                            translatedText = cached.translatedText,
                            fromCache = true,
                        )
                    )
                )
                return@channelFlow
            }

            currentCoroutineContext().ensureActive()

            val finalText = translationEngine.translate(text) { partial ->
                trySend(TranslationState.Streaming(partial))
            }

            translationDao.insert(
                TranslationEntity(
                    sourceTextHash = hash,
                    sourceText = text,
                    translatedText = finalText,
                    modelVersion = translationEngine.modelVersion(),
                )
            )

            send(
                TranslationState.Success(
                    TranslationResult(
                        sourceText = text,
                        translatedText = finalText,
                        fromCache = false,
                    )
                )
            )
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e // Propagate cancellation, don't wrap as Error
        } catch (e: Exception) {
            send(TranslationState.Error(e.message ?: "Translation failed"))
        }
    }

    private fun computeHash(text: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
        return digest.digest(text.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }
}
