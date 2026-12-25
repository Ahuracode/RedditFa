package com.redditfa.core.extraction

import android.graphics.Rect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TextExtractorTest {

    private val extractor = RedditTextExtractor()

    private fun node(
        text: String?,
        viewId: String? = null,
        className: String? = null,
        depth: Int = 0,
        isHeader: Boolean = false,
        isInCommentTree: Boolean = false
    ) = RawNodeData(
        text = text,
        viewIdResourceName = viewId,
        className = className,
        bounds = Rect(),
        depth = depth,
        isHeader = isHeader,
        isInCommentTree = isInCommentTree
    )

    @Test
    fun `deduplicates identical text ignoring case and whitespace`() {
        val nodes = listOf(
            node("  Hello World  ", viewId = "title"),
            node("hello   world", viewId = "title"),
            node("HELLO WORLD", viewId = "comment")
        )

        val result = extractor.extract(nodes)

        assertEquals(1, result.size)
        assertEquals("Hello World", result.single().text)
    }

    @Test
    fun `skips blank and null text nodes`() {
        val nodes = listOf(
            node(null, viewId = "title"),
            node("   ", viewId = "body"),
            node("", viewId = "comment")
        )

        assertTrue(extractor.extract(nodes).isEmpty())
    }

    @Test
    fun `classifies post title from view id`() {
        val result = extractor.extract(
            listOf(node("Breaking news", viewId = "post_title", depth = 1))
        )

        assertEquals(ContentType.POST_TITLE, result.single().contentType)
    }

    @Test
    fun `classifies comment from comment tree`() {
        val result = extractor.extract(
            listOf(node("I disagree", isInCommentTree = true))
        )

        assertEquals(ContentType.COMMENT, result.single().contentType)
    }

    @Test
    fun `classifies caption from caption view id`() {
        val result = extractor.extract(
            listOf(node("r/technology", viewId = "subtitle"))
        )

        assertEquals(ContentType.CAPTION, result.single().contentType)
    }

    @Test
    fun `classifies long text as post body`() {
        val longText = "x".repeat(250)
        val result = extractor.extract(
            listOf(node(longText, depth = 2))
        )

        assertEquals(ContentType.POST_BODY, result.single().contentType)
    }

    @Test
    fun `extract generates stable id and does not cache across calls`() {
        val nodes = listOf(
            node("First", viewId = "title"),
            node("Second", viewId = "title")
        )

        val first = extractor.extract(nodes)
        assertEquals(2, first.size)
        assertTrue("ids must differ", first[0].id != first[1].id)

        // Same input again still yields both because cache is cleared per call.
        val second = extractor.extract(nodes)
        assertEquals(2, second.size)
        assertEquals(first, second)
    }
}
