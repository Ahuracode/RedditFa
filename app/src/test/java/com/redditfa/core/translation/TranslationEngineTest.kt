package com.redditfa.core.translation

import com.redditfa.core.inference.LlamaEngine
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class TranslationEngineTest {

    private lateinit var llamaEngine: LlamaEngine
    private lateinit var translationEngine: TranslationEngineImpl

    @Before
    fun setUp() {
        llamaEngine = mockk(relaxed = true)
        translationEngine = TranslationEngineImpl(llamaEngine)
    }

    @Test
    fun `prompt format is correct with English and Persian markers`() = runTest {
        val modelPtr = 123L
        every { llamaEngine.loadModel(any(), any(), any()) } returns modelPtr
        
        val promptSlot = slot<String>()
        every { llamaEngine.generateStream(any(), capture(promptSlot), any()) } answers {
            val callback = thirdArg<(String) -> Unit>()
            callback("ترجمه")
        }

        translationEngine.loadModel("/path/to/model.gguf")
        translationEngine.translate("Hello world") {}

        val capturedPrompt = promptSlot.captured
        assertTrue("Prompt should start with 'English:\\n'", capturedPrompt.startsWith("English:\n"))
        assertTrue("Prompt should end with 'Persian:\\n'", capturedPrompt.endsWith("Persian:\n"))
        assertEquals("English:\nHello world\nPersian:\n", capturedPrompt)
    }

    @Test
    fun `paragraph splitting occurs for long text with double newlines`() = runTest {
        val modelPtr = 456L
        every { llamaEngine.loadModel(any(), any(), any()) } returns modelPtr

        val capturedPrompts = mutableListOf<String>()
        every { llamaEngine.generateStream(any(), capture(capturedPrompts), any()) } answers {
            val callback = thirdArg<(String) -> Unit>()
            callback("ترجمه")
        }

        translationEngine.loadModel("/path/to/model.gguf")
        
        val multiParagraphText = "First paragraph.\n\nSecond paragraph.\n\nThird paragraph."
        translationEngine.translate(multiParagraphText) {}

        // Should be called once per paragraph (3 times)
        assertEquals(3, capturedPrompts.size)
        assertEquals("English:\nFirst paragraph.\nPersian:\n", capturedPrompts[0])
        assertEquals("English:\nSecond paragraph.\nPersian:\n", capturedPrompts[1])
        assertEquals("English:\nThird paragraph.\nPersian:\n", capturedPrompts[2])
    }

    @Test
    fun `single paragraph text does not trigger splitting`() = runTest {
        val modelPtr = 789L
        every { llamaEngine.loadModel(any(), any(), any()) } returns modelPtr

        val capturedPrompts = mutableListOf<String>()
        every { llamaEngine.generateStream(any(), capture(capturedPrompts), any()) } answers {
            val callback = thirdArg<(String) -> Unit>()
            callback("ترجمه")
        }

        translationEngine.loadModel("/path/to/model.gguf")
        translationEngine.translate("Single paragraph with no double newlines") {}

        assertEquals(1, capturedPrompts.size)
    }

    @Test
    fun `cancel calls cancelGeneration on llamaEngine`() = runTest {
        val modelPtr = 111L
        every { llamaEngine.loadModel(any(), any(), any()) } returns modelPtr
        every { llamaEngine.generateStream(any(), any(), any()) } answers {
            // Simulate generation in progress
            Thread.sleep(100)
            val callback = thirdArg<(String) -> Unit>()
            callback("result")
        }

        translationEngine.loadModel("/path/to/model.gguf")
        
        // Start translation in background
        val job = async {
            translationEngine.translate("Hello") {}
        }
        
        // Give it time to start
        Thread.sleep(50)
        
        // Cancel
        translationEngine.cancel()
        
        verify { llamaEngine.cancelGeneration(modelPtr) }
        
        job.await()
    }

    @Test
    fun `model not loaded throws IllegalArgumentException`() = runTest {
        // Don't load model, attempt to translate directly
        val exception = assertThrows(IllegalArgumentException::class.java) {
            kotlinx.coroutines.runBlocking {
                translationEngine.translate("Hello") {}
            }
        }
        
        assertTrue(exception.message?.contains("Model not loaded") == true)
    }

    @Test
    fun `thread safety with concurrent calls`() = runTest {
        val modelPtr = 222L
        every { llamaEngine.loadModel(any(), any(), any()) } returns modelPtr

        val callCount = AtomicInteger(0)
        every { llamaEngine.generateStream(any(), any(), any()) } answers {
            callCount.incrementAndGet()
            Thread.sleep(10) // Simulate some work
            val callback = thirdArg<(String) -> Unit>()
            callback("ترجمه")
        }

        translationEngine.loadModel("/path/to/model.gguf")

        val numConcurrentCalls = 10
        val jobs = (1..numConcurrentCalls).map { i ->
            async {
                translationEngine.translate("Text $i") {}
            }
        }

        val results = jobs.awaitAll()

        // All calls should complete successfully
        assertEquals(numConcurrentCalls, results.size)
        assertEquals(numConcurrentCalls, callCount.get())
    }

    @Test
    fun `thread safety with executor service`() {
        val modelPtr = 333L
        every { llamaEngine.loadModel(any(), any(), any()) } returns modelPtr

        val callCount = AtomicInteger(0)
        val latch = CountDownLatch(5)
        
        every { llamaEngine.generateStream(any(), any(), any()) } answers {
            callCount.incrementAndGet()
            Thread.sleep(5)
            val callback = thirdArg<(String) -> Unit>()
            callback("result")
        }

        translationEngine.loadModel("/path/to/model.gguf")

        val executor = Executors.newFixedThreadPool(5)
        
        repeat(5) {
            executor.submit {
                try {
                    kotlinx.coroutines.runBlocking {
                        translationEngine.translate("Text $it") {}
                    }
                } finally {
                    latch.countDown()
                }
            }
        }

        assertTrue("All tasks should complete", latch.await(5, TimeUnit.SECONDS))
        assertEquals(5, callCount.get())
        
        executor.shutdown()
    }

    @Test
    fun `release frees model and cancels generation`() {
        val modelPtr = 444L
        every { llamaEngine.loadModel(any(), any(), any()) } returns modelPtr

        translationEngine.loadModel("/path/to/model.gguf")
        assertTrue(translationEngine.isModelLoaded())

        translationEngine.release()

        verify { llamaEngine.freeModel(modelPtr) }
    }

    @Test
    fun `partial callback receives cumulative text for paragraphs`() = runTest {
        val modelPtr = 555L
        every { llamaEngine.loadModel(any(), any(), any()) } returns modelPtr

        var generationCount = 0
        every { llamaEngine.generateStream(any(), any(), any()) } answers {
            generationCount++
            val callback = thirdArg<(String) -> Unit>()
            callback("Para$generationCount")
        }

        translationEngine.loadModel("/path/to/model.gguf")

        val partials = mutableListOf<String>()
        translationEngine.translate("First\n\nSecond") { partial ->
            partials.add(partial)
        }

        // Should have received partials for both paragraphs
        // First paragraph: "Para1"
        // Second paragraph: "Para1\n\nPara2" (cumulative)
        assertTrue(partials.any { it == "Para1" })
        assertTrue(partials.any { it.contains("Para1") && it.contains("Para2") })
    }
}
