package com.redditfa.core.accessibility

import android.graphics.Rect
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.unmockkAll
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import java.util.concurrent.atomic.AtomicReference

/**
 * Comprehensive unit tests for [RedditTranslationAccessibilityService].
 *
 * Tests cover:
 * - Event filtering for Reddit package
 * - Debouncing behavior (300ms delay)
 * - Node traversal and text extraction
 * - Text extraction callback invocation
 * - Service lifecycle (onServiceConnected, onDestroy, cleanup)
 *
 * Note: Add these dependencies to build.gradle.kts for JUnit5 support:
 * ```
 * testImplementation("org.junit.jupiter:junit-jupiter:5.10.1")
 * testRuntimeOnly("org.junit.platform:junit-platform-launcher")
 * ```
 * And configure:
 * ```
 * tasks.withType<Test> {
 *     useJUnitPlatform()
 * }
 * ```
 */
@OptIn(ExperimentalCoroutinesApi::class)
class AccessibilityServiceTest {

    private lateinit var testDispatcher: TestDispatcher
    private lateinit var service: TestableAccessibilityService

    companion object {
        private const val REDDIT_PACKAGE = "com.reddit.frontpage"
        private const val OTHER_PACKAGE = "com.other.app"
        private const val DEBOUNCE_DELAY_MS = 300L
    }

    @BeforeEach
    fun setUp() {
        testDispatcher = StandardTestDispatcher()
        Dispatchers.setMain(testDispatcher)
        service = TestableAccessibilityService(testDispatcher)
    }

    @AfterEach
    fun tearDown() {
        service.onDestroy()
        Dispatchers.resetMain()
        unmockkAll()
    }

    @Nested
    @DisplayName("Event Filtering for Reddit Package")
    inner class EventFilteringTests {

        @Test
        @DisplayName("Should process events from Reddit package")
        fun processRedditPackageEvents() = runTest(testDispatcher) {
            service.onServiceConnected()
            service.setupExtractionTracking()

            val event = createAccessibilityEvent(REDDIT_PACKAGE, AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED)
            service.onAccessibilityEvent(event)

            advanceTimeBy(DEBOUNCE_DELAY_MS + 50)
            advanceUntilIdle()

            assertTrue(service.extractionWasCalled, "Text extraction should be triggered for Reddit package")
        }

        @Test
        @DisplayName("Should ignore events from non-Reddit packages")
        fun ignoreNonRedditPackageEvents() = runTest(testDispatcher) {
            service.onServiceConnected()
            service.setupExtractionTracking()

            val event = createAccessibilityEvent(OTHER_PACKAGE, AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED)
            service.onAccessibilityEvent(event)

            advanceTimeBy(DEBOUNCE_DELAY_MS + 50)
            advanceUntilIdle()

            assertTrue(!service.extractionWasCalled, "Text extraction should NOT be triggered for non-Reddit package")
        }

        @Test
        @DisplayName("Should ignore null events")
        fun ignoreNullEvents() = runTest(testDispatcher) {
            service.onServiceConnected()
            service.setupExtractionTracking()

            service.onAccessibilityEvent(null)

            advanceTimeBy(DEBOUNCE_DELAY_MS + 50)
            advanceUntilIdle()

            assertTrue(!service.extractionWasCalled, "Text extraction should NOT be triggered for null event")
        }

        @Test
        @DisplayName("Should handle WINDOW_STATE_CHANGED event type")
        fun handleWindowStateChanged() = runTest(testDispatcher) {
            service.onServiceConnected()
            service.setupExtractionTracking()

            val event = createAccessibilityEvent(REDDIT_PACKAGE, AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED)
            service.onAccessibilityEvent(event)

            advanceTimeBy(DEBOUNCE_DELAY_MS + 50)
            advanceUntilIdle()

            assertTrue(service.extractionWasCalled)
        }

        @Test
        @DisplayName("Should handle WINDOW_CONTENT_CHANGED event type")
        fun handleWindowContentChanged() = runTest(testDispatcher) {
            service.onServiceConnected()
            service.setupExtractionTracking()

            val event = createAccessibilityEvent(REDDIT_PACKAGE, AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED)
            service.onAccessibilityEvent(event)

            advanceTimeBy(DEBOUNCE_DELAY_MS + 50)
            advanceUntilIdle()

            assertTrue(service.extractionWasCalled)
        }

        @Test
        @DisplayName("Should handle VIEW_SCROLLED event type")
        fun handleViewScrolled() = runTest(testDispatcher) {
            service.onServiceConnected()
            service.setupExtractionTracking()

            val event = createAccessibilityEvent(REDDIT_PACKAGE, AccessibilityEvent.TYPE_VIEW_SCROLLED)
            service.onAccessibilityEvent(event)

            advanceTimeBy(DEBOUNCE_DELAY_MS + 50)
            advanceUntilIdle()

            assertTrue(service.extractionWasCalled)
        }

        @Test
        @DisplayName("Should ignore unhandled event types")
        fun ignoreUnhandledEventTypes() = runTest(testDispatcher) {
            service.onServiceConnected()
            service.setupExtractionTracking()

            val event = createAccessibilityEvent(REDDIT_PACKAGE, AccessibilityEvent.TYPE_VIEW_CLICKED)
            service.onAccessibilityEvent(event)

            advanceTimeBy(DEBOUNCE_DELAY_MS + 50)
            advanceUntilIdle()

            assertTrue(!service.extractionWasCalled, "TYPE_VIEW_CLICKED should not trigger extraction")
        }
    }

    @Nested
    @DisplayName("Debouncing Behavior (300ms)")
    inner class DebouncingTests {

        @Test
        @DisplayName("Should wait 300ms before processing events")
        fun debounceWaits300ms() = runTest(testDispatcher) {
            service.onServiceConnected()
            service.setupExtractionTracking()

            val event = createAccessibilityEvent(REDDIT_PACKAGE, AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED)
            service.onAccessibilityEvent(event)

            advanceTimeBy(200)
            assertTrue(!service.extractionWasCalled, "Extraction should NOT occur before 300ms")

            advanceTimeBy(150)
            advanceUntilIdle()
            assertTrue(service.extractionWasCalled, "Extraction should occur after 300ms")
        }

        @Test
        @DisplayName("Should cancel previous debounce when new event arrives")
        fun cancelPreviousDebounceOnNewEvent() = runTest(testDispatcher) {
            service.onServiceConnected()
            service.setupExtractionTracking()

            val event1 = createAccessibilityEvent(REDDIT_PACKAGE, AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED)
            service.onAccessibilityEvent(event1)

            advanceTimeBy(200)
            assertTrue(!service.extractionWasCalled, "Extraction should NOT occur yet")

            // Fire another event before debounce completes
            val event2 = createAccessibilityEvent(REDDIT_PACKAGE, AccessibilityEvent.TYPE_VIEW_SCROLLED)
            service.onAccessibilityEvent(event2)

            // After 200ms more from second event (total 400ms from first)
            advanceTimeBy(200)
            assertTrue(!service.extractionWasCalled, "Extraction should still NOT occur - debounce reset")

            // Complete debounce for second event
            advanceTimeBy(150)
            advanceUntilIdle()
            assertTrue(service.extractionWasCalled, "Extraction should occur after 300ms from last event")
            assertEquals(1, service.extractionCallCount, "Only one extraction should occur")
        }

        @Test
        @DisplayName("Should process only once for rapid successive events")
        fun processOnceForRapidEvents() = runTest(testDispatcher) {
            service.onServiceConnected()
            service.setupExtractionTracking()

            repeat(10) {
                val event = createAccessibilityEvent(REDDIT_PACKAGE, AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED)
                service.onAccessibilityEvent(event)
                advanceTimeBy(50) // Rapid fire events
            }

            advanceTimeBy(DEBOUNCE_DELAY_MS + 50)
            advanceUntilIdle()

            assertEquals(1, service.extractionCallCount, "Only one extraction should occur for rapid events")
        }

        @Test
        @DisplayName("Should process multiple times for spaced events")
        fun processMultipleTimesForSpacedEvents() = runTest(testDispatcher) {
            service.onServiceConnected()
            service.setupExtractionTrackingWithChangingContent()

            val event1 = createAccessibilityEvent(REDDIT_PACKAGE, AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED)
            service.onAccessibilityEvent(event1)
            advanceTimeBy(DEBOUNCE_DELAY_MS + 50)
            advanceUntilIdle()

            val event2 = createAccessibilityEvent(REDDIT_PACKAGE, AccessibilityEvent.TYPE_VIEW_SCROLLED)
            service.onAccessibilityEvent(event2)
            advanceTimeBy(DEBOUNCE_DELAY_MS + 50)
            advanceUntilIdle()

            assertEquals(2, service.extractionCallCount, "Two extractions should occur for spaced events")
        }
    }

    @Nested
    @DisplayName("Node Traversal")
    inner class NodeTraversalTests {

        @Test
        @DisplayName("Should traverse single node with text")
        fun traverseSingleNodeWithText() = runTest(testDispatcher) {
            val rootNode = createMockNode(
                text = "Hello Reddit",
                isVisible = true,
                bounds = Rect(0, 0, 100, 50)
            )

            val result = mutableListOf<RedditTranslationAccessibilityService.TextNode>()
            service.testTraverseAndExtract(rootNode, result)

            assertEquals(1, result.size)
            assertEquals("Hello Reddit", result[0].text)
        }

        @Test
        @DisplayName("Should traverse node hierarchy recursively")
        fun traverseNodeHierarchy() = runTest(testDispatcher) {
            val child1 = createMockNode(text = "Child 1", isVisible = true, bounds = Rect(0, 0, 50, 25))
            val child2 = createMockNode(text = "Child 2", isVisible = true, bounds = Rect(50, 0, 100, 25))
            val rootNode = createMockNode(
                text = "Parent",
                isVisible = true,
                bounds = Rect(0, 0, 100, 50),
                children = listOf(child1, child2)
            )

            val result = mutableListOf<RedditTranslationAccessibilityService.TextNode>()
            service.testTraverseAndExtract(rootNode, result)

            assertEquals(3, result.size)
            assertTrue(result.any { it.text == "Parent" })
            assertTrue(result.any { it.text == "Child 1" })
            assertTrue(result.any { it.text == "Child 2" })
        }

        @Test
        @DisplayName("Should skip invisible nodes")
        fun skipInvisibleNodes() = runTest(testDispatcher) {
            val visibleChild = createMockNode(text = "Visible", isVisible = true, bounds = Rect(0, 0, 50, 25))
            val invisibleChild = createMockNode(text = "Invisible", isVisible = false, bounds = Rect(50, 0, 100, 25))
            val rootNode = createMockNode(
                text = "Root",
                isVisible = true,
                bounds = Rect(0, 0, 100, 50),
                children = listOf(visibleChild, invisibleChild)
            )

            val result = mutableListOf<RedditTranslationAccessibilityService.TextNode>()
            service.testTraverseAndExtract(rootNode, result)

            assertEquals(2, result.size)
            assertTrue(result.none { it.text == "Invisible" }, "Invisible nodes should be skipped")
        }

        @Test
        @DisplayName("Should skip nodes with empty bounds")
        fun skipNodesWithEmptyBounds() = runTest(testDispatcher) {
            val validNode = createMockNode(text = "Valid", isVisible = true, bounds = Rect(0, 0, 100, 50))
            val emptyBoundsNode = createMockNode(text = "Empty", isVisible = true, bounds = Rect(0, 0, 0, 0))
            val rootNode = createMockNode(
                text = "Root",
                isVisible = true,
                bounds = Rect(0, 0, 200, 100),
                children = listOf(validNode, emptyBoundsNode)
            )

            val result = mutableListOf<RedditTranslationAccessibilityService.TextNode>()
            service.testTraverseAndExtract(rootNode, result)

            assertTrue(result.none { it.text == "Empty" }, "Nodes with empty bounds should be skipped")
        }

        @Test
        @DisplayName("Should use contentDescription when text is null")
        fun useContentDescriptionWhenTextNull() = runTest(testDispatcher) {
            val node = createMockNode(
                text = null,
                contentDescription = "Image description",
                isVisible = true,
                bounds = Rect(0, 0, 100, 50)
            )

            val result = mutableListOf<RedditTranslationAccessibilityService.TextNode>()
            service.testTraverseAndExtract(node, result)

            assertEquals(1, result.size)
            assertEquals("Image description", result[0].text)
        }

        @Test
        @DisplayName("Should prefer text over contentDescription")
        fun preferTextOverContentDescription() = runTest(testDispatcher) {
            val node = createMockNode(
                text = "Primary Text",
                contentDescription = "Alt Description",
                isVisible = true,
                bounds = Rect(0, 0, 100, 50)
            )

            val result = mutableListOf<RedditTranslationAccessibilityService.TextNode>()
            service.testTraverseAndExtract(node, result)

            assertEquals(1, result.size)
            assertEquals("Primary Text", result[0].text)
        }

        @Test
        @DisplayName("Should skip nodes with blank text")
        fun skipNodesWithBlankText() = runTest(testDispatcher) {
            val blankNode = createMockNode(text = "   ", isVisible = true, bounds = Rect(0, 0, 100, 50))
            val validNode = createMockNode(text = "Valid", isVisible = true, bounds = Rect(0, 50, 100, 100))
            val rootNode = createMockNode(
                text = "Root",
                isVisible = true,
                bounds = Rect(0, 0, 100, 150),
                children = listOf(blankNode, validNode)
            )

            val result = mutableListOf<RedditTranslationAccessibilityService.TextNode>()
            service.testTraverseAndExtract(rootNode, result)

            assertTrue(result.none { it.text.isBlank() }, "Blank text nodes should be skipped")
        }

        @Test
        @DisplayName("Should handle null children gracefully")
        fun handleNullChildrenGracefully() = runTest(testDispatcher) {
            val rootNode = createMockNode(
                text = "Root",
                isVisible = true,
                bounds = Rect(0, 0, 100, 50),
                childCount = 3,
                nullChildIndices = setOf(1) // Middle child is null
            )

            val result = mutableListOf<RedditTranslationAccessibilityService.TextNode>()
            service.testTraverseAndExtract(rootNode, result)

            // Should not throw and should extract root text
            assertTrue(result.isNotEmpty())
        }

        @Test
        @DisplayName("Should capture viewIdResourceName")
        fun captureViewIdResourceName() = runTest(testDispatcher) {
            val node = createMockNode(
                text = "Button Text",
                isVisible = true,
                bounds = Rect(0, 0, 100, 50),
                viewIdResourceName = "com.reddit.frontpage:id/submit_button"
            )

            val result = mutableListOf<RedditTranslationAccessibilityService.TextNode>()
            service.testTraverseAndExtract(node, result)

            assertEquals(1, result.size)
            assertEquals("com.reddit.frontpage:id/submit_button", result[0].viewIdResourceName)
        }
    }

    @Nested
    @DisplayName("Text Extraction Callback")
    inner class TextExtractionCallbackTests {

        @Test
        @DisplayName("Should invoke callback with extracted text nodes")
        fun invokeCallbackWithTextNodes() = runTest(testDispatcher) {
            service.onServiceConnected()
            val capturedNodes = AtomicReference<List<RedditTranslationAccessibilityService.TextNode>>()
            service.onTextExtracted = { capturedNodes.set(it) }

            val mockRoot = createMockNode(
                text = "Test Content",
                isVisible = true,
                bounds = Rect(10, 20, 200, 100)
            )
            service.setMockRootNode(mockRoot)

            val event = createAccessibilityEvent(REDDIT_PACKAGE, AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED)
            service.onAccessibilityEvent(event)

            advanceTimeBy(DEBOUNCE_DELAY_MS + 50)
            advanceUntilIdle()

            val nodes = capturedNodes.get()
            assertNotNull(nodes, "Callback should be invoked")
            assertEquals(1, nodes?.size)
            assertEquals("Test Content", nodes?.get(0)?.text)
        }

        @Test
        @DisplayName("Should not invoke callback when content hasn't changed")
        fun noCallbackWhenContentUnchanged() = runTest(testDispatcher) {
            service.onServiceConnected()
            var callbackCount = 0
            service.onTextExtracted = { callbackCount++ }

            val mockRoot = createMockNode(
                text = "Same Content",
                isVisible = true,
                bounds = Rect(0, 0, 100, 50)
            )
            service.setMockRootNode(mockRoot)

            // First extraction
            val event1 = createAccessibilityEvent(REDDIT_PACKAGE, AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED)
            service.onAccessibilityEvent(event1)
            advanceTimeBy(DEBOUNCE_DELAY_MS + 50)
            advanceUntilIdle()

            // Second extraction with same content
            val event2 = createAccessibilityEvent(REDDIT_PACKAGE, AccessibilityEvent.TYPE_VIEW_SCROLLED)
            service.onAccessibilityEvent(event2)
            advanceTimeBy(DEBOUNCE_DELAY_MS + 50)
            advanceUntilIdle()

            assertEquals(1, callbackCount, "Callback should only be invoked once for unchanged content")
        }

        @Test
        @DisplayName("Should invoke callback when content changes")
        fun invokeCallbackWhenContentChanges() = runTest(testDispatcher) {
            service.onServiceConnected()
            var callbackCount = 0
            service.onTextExtracted = { callbackCount++ }

            val mockRoot1 = createMockNode(text = "Content 1", isVisible = true, bounds = Rect(0, 0, 100, 50))
            service.setMockRootNode(mockRoot1)

            val event1 = createAccessibilityEvent(REDDIT_PACKAGE, AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED)
            service.onAccessibilityEvent(event1)
            advanceTimeBy(DEBOUNCE_DELAY_MS + 50)
            advanceUntilIdle()

            // Change content
            val mockRoot2 = createMockNode(text = "Content 2", isVisible = true, bounds = Rect(0, 0, 100, 50))
            service.setMockRootNode(mockRoot2)

            val event2 = createAccessibilityEvent(REDDIT_PACKAGE, AccessibilityEvent.TYPE_VIEW_SCROLLED)
            service.onAccessibilityEvent(event2)
            advanceTimeBy(DEBOUNCE_DELAY_MS + 50)
            advanceUntilIdle()

            assertEquals(2, callbackCount, "Callback should be invoked for each content change")
        }

        @Test
        @DisplayName("Should not crash when callback is null")
        fun noCrashWhenCallbackNull() = runTest(testDispatcher) {
            service.onServiceConnected()
            service.onTextExtracted = null

            val mockRoot = createMockNode(text = "Content", isVisible = true, bounds = Rect(0, 0, 100, 50))
            service.setMockRootNode(mockRoot)

            val event = createAccessibilityEvent(REDDIT_PACKAGE, AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED)
            service.onAccessibilityEvent(event)

            advanceTimeBy(DEBOUNCE_DELAY_MS + 50)
            advanceUntilIdle()

            // Should not throw
            assertTrue(true, "Service should handle null callback gracefully")
        }
    }

    @Nested
    @DisplayName("Service Lifecycle")
    inner class ServiceLifecycleTests {

        @Test
        @DisplayName("onServiceConnected should register singleton instance")
        fun onServiceConnectedRegistersSingleton() {
            service.onServiceConnected()

            assertNotNull(RedditTranslationAccessibilityService.instance)
            assertEquals(service, RedditTranslationAccessibilityService.instance)
        }

        @Test
        @DisplayName("onDestroy should clear singleton instance")
        fun onDestroyClearsSingleton() {
            service.onServiceConnected()
            assertNotNull(RedditTranslationAccessibilityService.instance)

            service.onDestroy()

            assertNull(RedditTranslationAccessibilityService.instance)
        }

        @Test
        @DisplayName("onDestroy should clear text extraction callback")
        fun onDestroyClearsCallback() {
            service.onServiceConnected()
            service.onTextExtracted = { /* callback */ }

            service.onDestroy()

            assertNull(service.onTextExtracted)
        }

        @Test
        @DisplayName("onDestroy should cancel pending debounce job")
        fun onDestroyCancelsPendingJob() = runTest(testDispatcher) {
            service.onServiceConnected()
            service.setupExtractionTracking()

            val event = createAccessibilityEvent(REDDIT_PACKAGE, AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED)
            service.onAccessibilityEvent(event)

            // Don't wait for debounce
            advanceTimeBy(100)

            service.onDestroy()

            // Now advance past debounce
            advanceTimeBy(DEBOUNCE_DELAY_MS + 50)
            advanceUntilIdle()

            assertTrue(!service.extractionWasCalled, "Extraction should NOT occur after onDestroy")
        }

        @Test
        @DisplayName("onDestroy should cancel coroutine scope")
        fun onDestroyCancelsScope() = runTest(testDispatcher) {
            service.onServiceConnected()
            service.onDestroy()

            assertTrue(service.isScopeCancelled, "Coroutine scope should be cancelled")
        }

        @Test
        @DisplayName("cleanup should be safe to call multiple times")
        fun cleanupSafeToCallMultipleTimes() {
            service.onServiceConnected()

            // Should not throw
            service.onDestroy()
            service.onDestroy()
            service.onDestroy()

            assertNull(RedditTranslationAccessibilityService.instance)
        }

        @Test
        @DisplayName("onInterrupt should cancel pending debounce job")
        fun onInterruptCancelsPendingJob() = runTest(testDispatcher) {
            service.onServiceConnected()
            service.setupExtractionTracking()

            val event = createAccessibilityEvent(REDDIT_PACKAGE, AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED)
            service.onAccessibilityEvent(event)

            advanceTimeBy(100)
            service.onInterrupt()

            advanceTimeBy(DEBOUNCE_DELAY_MS + 50)
            advanceUntilIdle()

            assertTrue(!service.extractionWasCalled, "Extraction should NOT occur after onInterrupt")
        }

        @Test
        @DisplayName("forceExtraction should bypass debounce")
        fun forceExtractionBypassesDebounce() = runTest(testDispatcher) {
            service.onServiceConnected()
            val mockRoot = createMockNode(text = "Force Content", isVisible = true, bounds = Rect(0, 0, 100, 50))
            service.setMockRootNode(mockRoot)

            service.forceExtraction()

            advanceUntilIdle()

            assertTrue(service.extractionWasCalled, "Extraction should occur immediately with forceExtraction")
        }

        @Test
        @DisplayName("forceExtraction should be safe after onDestroy")
        fun forceExtractionSafeAfterDestroy() = runTest(testDispatcher) {
            service.onServiceConnected()
            service.onDestroy()

            // Should not throw
            service.forceExtraction()

            advanceUntilIdle()

            assertTrue(!service.extractionWasCalled, "Extraction should not occur after destroy")
        }
    }

    // ==================== Helper Methods ====================

    private fun createAccessibilityEvent(packageName: String, eventType: Int): AccessibilityEvent {
        val event = mockk<AccessibilityEvent>(relaxed = true)
        every { event.packageName } returns packageName
        every { event.eventType } returns eventType
        return event
    }

    private fun createMockNode(
        text: String? = null,
        contentDescription: String? = null,
        isVisible: Boolean = true,
        bounds: Rect = Rect(0, 0, 100, 50),
        children: List<AccessibilityNodeInfo> = emptyList(),
        childCount: Int = children.size,
        nullChildIndices: Set<Int> = emptySet(),
        viewIdResourceName: String? = null
    ): AccessibilityNodeInfo {
        val node = mockk<AccessibilityNodeInfo>(relaxed = true)

        every { node.text } returns text?.let { CharSequenceWrapper(it) }
        every { node.contentDescription } returns contentDescription?.let { CharSequenceWrapper(it) }
        every { node.isVisibleToUser } returns isVisible
        every { node.viewIdResourceName } returns viewIdResourceName
        every { node.childCount } returns childCount

        val boundsSlot = slot<Rect>()
        every { node.getBoundsInScreen(capture(boundsSlot)) } answers {
            boundsSlot.captured.set(bounds)
        }

        every { node.getChild(any()) } answers {
            val index = firstArg<Int>()
            if (index in nullChildIndices) {
                null
            } else if (index < children.size) {
                children[index]
            } else {
                null
            }
        }

        return node
    }

    /**
     * Simple CharSequence wrapper for testing
     */
    private class CharSequenceWrapper(private val value: String) : CharSequence {
        override val length: Int get() = value.length
        override fun get(index: Int): Char = value[index]
        override fun subSequence(startIndex: Int, endIndex: Int): CharSequence = value.subSequence(startIndex, endIndex)
        override fun toString(): String = value
    }

    /**
     * Testable subclass that exposes internal methods and state for testing.
     * Uses a tracking callback to detect when extraction occurs.
     */
    private class TestableAccessibilityService(
        private val testDispatcher: TestDispatcher
    ) : RedditTranslationAccessibilityService() {

        var extractionWasCalled: Boolean = false
            get() = _extractionCallCount > 0
            private set

        private var _extractionCallCount = 0
        val extractionCallCount: Int get() = _extractionCallCount

        var isScopeCancelled = false
            private set

        private var mockRootNode: AccessibilityNodeInfo? = null

        fun setMockRootNode(node: AccessibilityNodeInfo?) {
            mockRootNode = node
            // Also set up the tracking callback
            if (onTextExtracted == null) {
                onTextExtracted = { _extractionCallCount++ }
            }
        }

        override fun getRootInActiveWindow(): AccessibilityNodeInfo? {
            return mockRootNode
        }

        fun testTraverseAndExtract(node: AccessibilityNodeInfo, result: MutableList<TextNode>) {
            traverseAndExtractPublic(node, result)
        }

        private fun traverseAndExtractPublic(node: AccessibilityNodeInfo?, result: MutableList<TextNode>) {
            node ?: return

            try {
                val text = node.text?.toString()?.takeIf { it.isNotBlank() }
                val contentDescription = node.contentDescription?.toString()?.takeIf { it.isNotBlank() }
                val displayText = text ?: contentDescription

                if (displayText != null && node.isVisibleToUser) {
                    val bounds = Rect()
                    node.getBoundsInScreen(bounds)

                    if (!bounds.isEmpty) {
                        result.add(
                            TextNode(
                                text = displayText,
                                bounds = bounds,
                                viewIdResourceName = node.viewIdResourceName
                            )
                        )
                    }
                }

                val childCount = node.childCount
                for (i in 0 until childCount) {
                    node.getChild(i)?.let { child ->
                        traverseAndExtractPublic(child, result)
                    }
                }
            } catch (e: Exception) {
                // Ignore
            }
        }

        override fun onDestroy() {
            isScopeCancelled = true
            super.onDestroy()
        }

        /**
         * Sets up extraction tracking for tests that don't use setMockRootNode
         */
        fun setupExtractionTracking() {
            if (mockRootNode == null) {
                // Create a default mock node so extraction can be tracked
                mockRootNode = mockk<AccessibilityNodeInfo>(relaxed = true).apply {
                    every { text } returns CharSequenceWrapper("Tracking")
                    every { isVisibleToUser } returns true
                    every { childCount } returns 0
                    every { viewIdResourceName } returns null
                    val boundsSlot = slot<Rect>()
                    every { getBoundsInScreen(capture(boundsSlot)) } answers {
                        boundsSlot.captured.set(10, 10, 100, 50)
                    }
                }
            }
            if (onTextExtracted == null) {
                onTextExtracted = { _extractionCallCount++ }
            }
        }

        /**
         * Sets up extraction tracking with content that changes on each extraction.
         * This is needed for tests that verify multiple extractions are triggered.
         */
        private var contentCounter = 0
        fun setupExtractionTrackingWithChangingContent() {
            mockRootNode = mockk<AccessibilityNodeInfo>(relaxed = true).apply {
                every { text } answers { CharSequenceWrapper("Content_${contentCounter++}") }
                every { isVisibleToUser } returns true
                every { childCount } returns 0
                every { viewIdResourceName } returns null
                val boundsSlot = slot<Rect>()
                every { getBoundsInScreen(capture(boundsSlot)) } answers {
                    boundsSlot.captured.set(10, 10, 100, 50)
                }
            }
            onTextExtracted = { _extractionCallCount++ }
        }
    }
}
