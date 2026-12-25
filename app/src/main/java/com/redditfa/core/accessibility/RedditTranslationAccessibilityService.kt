package com.redditfa.core.accessibility

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Intent
import android.graphics.Rect
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.lang.ref.WeakReference

/**
 * Accessibility service that monitors the Reddit app for text content
 * and extracts it for translation purposes.
 */
class RedditTranslationAccessibilityService : AccessibilityService() {

    companion object {
        private const val REDDIT_PACKAGE = "com.reddit.frontpage"
        private const val DEBOUNCE_DELAY_MS = 300L
        
        // Weak singleton reference to avoid memory leaks if onDestroy isn't called
        @Volatile
        private var instanceRef: WeakReference<RedditTranslationAccessibilityService>? = null
        
        val instance: RedditTranslationAccessibilityService?
            get() = instanceRef?.get()
    }

    /**
     * Data class representing extracted text with its screen bounds.
     */
    data class TextNode(
        val text: String,
        val bounds: Rect,
        val viewIdResourceName: String? = null
    )

    // Coroutine scope tied to service lifecycle
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    
    // Debounce job for event processing
    private var debounceJob: Job? = null
    
    // Callback for extracted text nodes
    var onTextExtracted: ((List<TextNode>) -> Unit)? = null
    
    // Track last processed content to avoid redundant processing
    private var lastContentHash: Int = 0

    override fun onServiceConnected() {
        super.onServiceConnected()
        instanceRef = WeakReference(this)
        
        serviceInfo = AccessibilityServiceInfo().apply {
            eventTypes = AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED or
                    AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED or
                    AccessibilityEvent.TYPE_VIEW_SCROLLED
            feedbackType = AccessibilityServiceInfo.FEEDBACK_GENERIC
            packageNames = arrayOf(REDDIT_PACKAGE)
            flags = AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS or
                    AccessibilityServiceInfo.FLAG_INCLUDE_NOT_IMPORTANT_VIEWS
            notificationTimeout = 100
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        event ?: return
        
        // Filter for Reddit package only
        if (event.packageName?.toString() != REDDIT_PACKAGE) return
        
        // Handle relevant event types
        when (event.eventType) {
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED,
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED,
            AccessibilityEvent.TYPE_VIEW_SCROLLED -> {
                scheduleTextExtraction()
            }
        }
    }

    /**
     * Schedules text extraction with debouncing to avoid excessive processing.
     */
    private fun scheduleTextExtraction() {
        debounceJob?.cancel()
        debounceJob = serviceScope.launch {
            delay(DEBOUNCE_DELAY_MS)
            extractTextFromScreen()
        }
    }

    /**
     * Extracts all text nodes from the current screen.
     */
    private fun extractTextFromScreen() {
        // Check if scope is still active before proceeding
        if (!serviceScope.isActive) return
        
        val rootNode = rootInActiveWindow ?: return
        
        try {
            val textNodes = mutableListOf<TextNode>()
            traverseAndExtract(rootNode, textNodes)
            
            // Calculate content hash to detect changes
            val contentHash = textNodes.hashCode()
            if (contentHash != lastContentHash) {
                lastContentHash = contentHash
                onTextExtracted?.invoke(textNodes)
            }
        } finally {
            recycleNode(rootNode)
        }
    }

    /**
     * Recursively traverses the accessibility node tree and extracts text.
     */
    private fun traverseAndExtract(
        node: AccessibilityNodeInfo?,
        result: MutableList<TextNode>
    ) {
        node ?: return
        
        try {
            // Extract text if present and visible
            val text = node.text?.toString()?.takeIf { it.isNotBlank() }
            val contentDescription = node.contentDescription?.toString()?.takeIf { it.isNotBlank() }
            
            val displayText = text ?: contentDescription
            
            if (displayText != null && node.isVisibleToUser) {
                val bounds = Rect()
                node.getBoundsInScreen(bounds)
                
                // Only add if bounds are valid (non-empty)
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
            
            // Traverse children - collect all first to ensure proper cleanup
            val childCount = node.childCount
            val children = mutableListOf<AccessibilityNodeInfo>()
            try {
                for (i in 0 until childCount) {
                    node.getChild(i)?.let { children.add(it) }
                }
                for (child in children) {
                    traverseAndExtract(child, result)
                }
            } finally {
                // Ensure all children are recycled even if traversal fails
                children.forEach { recycleNode(it) }
            }
        } catch (e: Exception) {
            // Node may become invalid during traversal, ignore
        }
    }

    /**
     * Safely recycles an AccessibilityNodeInfo object.
     */
    @Suppress("DEPRECATION")
    private fun recycleNode(node: AccessibilityNodeInfo?) {
        try {
            // recycle() is deprecated in API 34+ but still needed for older APIs
            node?.recycle()
        } catch (e: Exception) {
            // Node may already be recycled
        }
    }

    override fun onInterrupt() {
        // Cancel any pending operations
        debounceJob?.cancel()
    }
    
    override fun onUnbind(intent: Intent?): Boolean {
        cleanup()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        cleanup()
        super.onDestroy()
    }
    
    /**
     * Centralized cleanup to ensure resources are released.
     * Safe to call multiple times.
     */
    private fun cleanup() {
        instanceRef?.clear()
        instanceRef = null
        onTextExtracted = null
        debounceJob?.cancel()
        debounceJob = null
        if (serviceScope.isActive) {
            serviceScope.cancel()
        }
    }

    /**
     * Forces an immediate text extraction, bypassing debounce.
     */
    fun forceExtraction() {
        if (!serviceScope.isActive) return
        debounceJob?.cancel()
        serviceScope.launch {
            extractTextFromScreen()
        }
    }

    /**
     * Checks if the service is currently connected and monitoring Reddit.
     */
    fun isMonitoringReddit(): Boolean {
        return rootInActiveWindow?.packageName?.toString() == REDDIT_PACKAGE
    }
}
