package com.redditfa.core.translation

import app.cash.turbine.test
import com.redditfa.core.database.TranslationDao
import com.redditfa.core.database.TranslationEntity
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TranslationRepositoryTest {

    private val dao = mockk<TranslationDao>()
    private val engine = mockk<TranslationEngine>()

    private val repository = TranslationRepository(dao, engine)

    @Test
    fun `cache hit returns cached translation without calling engine`() = runTest {
        coEvery { dao.getByHash(any()) } returns TranslationEntity(
            sourceTextHash = "hash",
            sourceText = "Hello",
            translatedText = "سلام",
            modelVersion = "v1"
        )

        val states = repository.translate("Hello").toList()

        val success = states.filterIsInstance<TranslationState.Success>().single()
        assertEquals("سلام", success.result.translatedText)
        assertTrue(success.result.fromCache)

        // Engine must never be touched on a cache hit.
        coVerify(exactly = 0) { engine.translate(any(), any()) }
        coVerify(exactly = 0) { dao.insert(any()) }
    }

    @Test
    fun `cache miss delegates to engine and persists result`() = runTest {
        coEvery { dao.getByHash(any()) } returns null
        coEvery { engine.translate("Hello", any()) } returns "سلام"
        coEvery { engine.modelVersion() } returns "v1"
        coEvery { dao.insert(any()) } returns 1L

        val states = repository.translate("Hello").toList()

        val success = states.filterIsInstance<TranslationState.Success>().single()
        assertFalse(success.result.fromCache)
        assertEquals("سلام", success.result.translatedText)

        coVerify(exactly = 1) { engine.translate("Hello", any()) }
        coVerify(exactly = 1) {
            dao.insert(
                match {
                    it.sourceText == "Hello" &&
                        it.translatedText == "سلام" &&
                        it.modelVersion == "v1"
                }
            )
        }
    }

    @Test
    fun `engine streams partial chunks as Streaming states`() = runTest {
        coEvery { dao.getByHash(any()) } returns null
        coEvery { engine.translate(any(), any()) } answers {
            val onPartial = secondArg<(String) -> Unit>()
            onPartial("Hel")
            onPartial("Hello")
            "Hello"
        }
        coEvery { engine.modelVersion() } returns "v1"
        coEvery { dao.insert(any()) } returns 1L

        val states = repository.translate("Hello").toList()

        val streamed = states
            .filterIsInstance<TranslationState.Streaming>()
            .map { it.partial }
        assertEquals(listOf("Hel", "Hello"), streamed)
        assertTrue(states.first() is TranslationState.Loading)
    }

    @Test
    fun `engine failure produces Error state`() = runTest {
        coEvery { dao.getByHash(any()) } returns null
        coEvery { engine.translate(any(), any()) } throws RuntimeException("boom")

        val states = repository.translate("Hello").toList()

        val error = states.filterIsInstance<TranslationState.Error>().single()
        assertEquals("boom", error.message)
        coVerify(exactly = 0) { dao.insert(any()) }
    }

    // =====================================================================
    // Additional tests using Turbine for Flow emission sequence testing
    // =====================================================================

    @Test
    fun `flow emission sequence - Loading then Streaming then Success`() = runTest {
        coEvery { dao.getByHash(any()) } returns null
        coEvery { engine.translate(any(), any()) } answers {
            val onPartial = secondArg<(String) -> Unit>()
            onPartial("Part1")
            onPartial("Part1 Part2")
            "Part1 Part2 Final"
        }
        coEvery { engine.modelVersion() } returns "v1"
        coEvery { dao.insert(any()) } returns 1L

        repository.translate("Test").test {
            // First emission must be Loading
            assertEquals(TranslationState.Loading, awaitItem())

            // Streaming emissions in order
            assertEquals(TranslationState.Streaming("Part1"), awaitItem())
            assertEquals(TranslationState.Streaming("Part1 Part2"), awaitItem())

            // Final emission must be Success
            val success = awaitItem() as TranslationState.Success
            assertEquals("Part1 Part2 Final", success.result.translatedText)
            assertFalse(success.result.fromCache)

            awaitComplete()
        }
    }

    @Test
    fun `flow emission sequence - cache hit emits Loading then Success only`() = runTest {
        coEvery { dao.getByHash(any()) } returns TranslationEntity(
            sourceTextHash = "hash",
            sourceText = "Cached",
            translatedText = "ترجمه شده",
            modelVersion = "v1"
        )

        repository.translate("Cached").test {
            assertEquals(TranslationState.Loading, awaitItem())

            val success = awaitItem() as TranslationState.Success
            assertEquals("ترجمه شده", success.result.translatedText)
            assertTrue(success.result.fromCache)

            awaitComplete()
        }
    }

    @Test
    fun `error handling - engine throws exception emits Loading then Error`() = runTest {
        coEvery { dao.getByHash(any()) } returns null
        coEvery { engine.translate(any(), any()) } throws IllegalStateException("Model not loaded")

        repository.translate("Test").test {
            assertEquals(TranslationState.Loading, awaitItem())

            val error = awaitItem() as TranslationState.Error
            assertEquals("Model not loaded", error.message)

            awaitComplete()
        }

        // Verify cache is NOT written on error
        coVerify(exactly = 0) { dao.insert(any()) }
    }

    @Test
    fun `error handling - exception with null message uses fallback`() = runTest {
        coEvery { dao.getByHash(any()) } returns null
        coEvery { engine.translate(any(), any()) } throws RuntimeException(null as String?)

        repository.translate("Test").test {
            assertEquals(TranslationState.Loading, awaitItem())

            val error = awaitItem() as TranslationState.Error
            assertEquals("Translation failed", error.message)

            awaitComplete()
        }
    }

    @Test
    fun `cancellation handling - CancellationException is rethrown not wrapped`() = runTest {
        coEvery { dao.getByHash(any()) } returns null
        coEvery { engine.translate(any(), any()) } throws CancellationException("Job was cancelled")

        repository.translate("Test").test {
            assertEquals(TranslationState.Loading, awaitItem())

            // CancellationException should propagate, not be caught as Error
            val exception = awaitError()
            assertTrue(
                "Expected CancellationException but got ${exception::class.simpleName}",
                exception is CancellationException
            )
        }

        // Verify cache is NOT written on cancellation
        coVerify(exactly = 0) { dao.insert(any()) }
    }

    @Test
    fun `cache save on success - verifies correct entity is persisted`() = runTest {
        val sourceText = "Hello World"
        val translatedText = "سلام دنیا"
        val modelVersion = "gemma-2b-v2"

        coEvery { dao.getByHash(any()) } returns null
        coEvery { engine.translate(sourceText, any()) } returns translatedText
        coEvery { engine.modelVersion() } returns modelVersion
        coEvery { dao.insert(any()) } returns 1L

        repository.translate(sourceText).test {
            assertEquals(TranslationState.Loading, awaitItem())
            val success = awaitItem() as TranslationState.Success
            assertEquals(translatedText, success.result.translatedText)
            awaitComplete()
        }

        // Verify the exact entity saved to cache
        coVerify(exactly = 1) {
            dao.insert(
                match { entity ->
                    entity.sourceText == sourceText &&
                        entity.translatedText == translatedText &&
                        entity.modelVersion == modelVersion &&
                        entity.sourceTextHash.isNotEmpty() // Hash should be computed
                }
            )
        }
    }

    @Test
    fun `cache save on success - hash is consistent for same input`() = runTest {
        val sourceText = "Consistent Hash Test"
        var capturedHash: String? = null

        coEvery { dao.getByHash(any()) } returns null
        coEvery { engine.translate(any(), any()) } returns "ترجمه"
        coEvery { engine.modelVersion() } returns "v1"
        coEvery { dao.insert(any()) } answers {
            capturedHash = firstArg<TranslationEntity>().sourceTextHash
            1L
        }

        // First translation
        repository.translate(sourceText).toList()
        val firstHash = capturedHash

        // Second translation with same input (simulating cache miss)
        repository.translate(sourceText).toList()
        val secondHash = capturedHash

        assertEquals("Hash should be deterministic", firstHash, secondHash)
    }
}
