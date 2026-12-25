package com.redditfa.core.extraction

import android.graphics.Rect

/**
 * Content type classification for Reddit UI elements
 */
enum class ContentType {
    POST_TITLE,
    POST_BODY,
    COMMENT,
    CAPTION
}

/**
 * Extracted content from Reddit UI
 */
data class ExtractedContent(
    val id: String,
    val text: String,
    val contentType: ContentType,
    val bounds: Rect,
    val timestamp: Long
)

/**
 * Extracts and classifies text content from Reddit accessibility nodes
 */
class RedditTextExtractor {

    private val seenHashes = mutableSetOf<Int>()

    /**
     * Extracts content from raw node data, deduplicates, and classifies by type
     */
    fun extract(nodes: List<RawNodeData>): List<ExtractedContent> {
        seenHashes.clear()
        val results = mutableListOf<ExtractedContent>()
        
        for (node in nodes) {
            val text = node.text?.trim() ?: continue
            if (text.isEmpty()) continue
            
            val normalizedHash = normalizeText(text).hashCode()
            if (normalizedHash in seenHashes) continue
            seenHashes.add(normalizedHash)
            
            val contentType = classifyContent(node)
            val id = generateId(text, contentType, node.depth)
            
            results.add(
                ExtractedContent(
                    id = id,
                    text = text,
                    contentType = contentType,
                    bounds = node.bounds,
                    timestamp = System.currentTimeMillis()
                )
            )
        }
        
        return results
    }

    /**
     * Classifies content type based on node properties and hierarchy
     */
    private fun classifyContent(node: RawNodeData): ContentType {
        val viewId = node.viewIdResourceName?.lowercase() ?: ""
        val className = node.className?.lowercase() ?: ""
        val text = node.text?.lowercase() ?: ""
        
        return when {
            // Post title indicators
            viewId.contains("title") || 
            viewId.contains("post_title") ||
            (node.isHeader && node.depth <= 2) -> ContentType.POST_TITLE
            
            // Post body/selftext indicators
            viewId.contains("body") ||
            viewId.contains("selftext") ||
            viewId.contains("post_body") ||
            (node.depth <= 3 && text.length > 200) -> ContentType.POST_BODY
            
            // Comment indicators (including nested comments via depth)
            viewId.contains("comment") ||
            node.isInCommentTree ||
            node.depth > 3 -> ContentType.COMMENT
            
            // Caption/metadata
            viewId.contains("caption") ||
            viewId.contains("flair") ||
            viewId.contains("subtitle") -> ContentType.CAPTION
            
            // Default based on text length heuristics
            else -> when {
                text.length < 100 && node.depth <= 2 -> ContentType.POST_TITLE
                text.length >= 100 && node.depth <= 3 -> ContentType.POST_BODY
                else -> ContentType.COMMENT
            }
        }
    }

    /**
     * Normalizes text for deduplication (lowercase, collapse whitespace)
     */
    private fun normalizeText(text: String): String {
        return text.lowercase()
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    /**
     * Generates a unique ID for content
     */
    private fun generateId(text: String, type: ContentType, depth: Int): String {
        val hash = normalizeText(text).hashCode()
        return "${type.name}_${depth}_${hash.toUInt()}"
    }

    /**
     * Clears deduplication cache (call between extraction sessions)
     */
    fun clearCache() {
        seenHashes.clear()
    }
}

/**
 * Raw accessibility node data for extraction
 */
data class RawNodeData(
    val text: String?,
    val viewIdResourceName: String?,
    val className: String?,
    val bounds: Rect,
    val depth: Int,
    val isHeader: Boolean = false,
    val isInCommentTree: Boolean = false
)
