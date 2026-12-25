package com.redditfa.core.translation

import com.redditfa.core.database.TranslationDao
import com.redditfa.core.database.TranslationEntity
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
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
}
