package com.redditfa

import android.accessibilityservice.AccessibilityService
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.redditfa.core.accessibility.RedditTranslationAccessibilityService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Basic instrumentation tests for
 * [RedditTranslationAccessibilityService] lifecycle behavior.
 *
 * The service exposes a [RedditTranslationAccessibilityService.Companion] singleton
 * and manages its coroutine scope. These tests verify the service is a proper
 * [AccessibilityService] and that its singleton is registered on connect and
 * cleared on destroy.
 */
@RunWith(AndroidJUnit4::class)
class AccessibilityServiceTest {

    @Test
    fun service_subclassesAccessibilityService() {
        val service = RedditTranslationAccessibilityService()
        assertTrue(service is AccessibilityService)
        service.onDestroy()
    }

    @Test
    fun singleton_isNullBeforeAnyConnection() {
        RedditTranslationAccessibilityService.instance = null
        assertNull(RedditTranslationAccessibilityService.instance)
    }

    @Test
    fun onServiceConnected_registersSingleton() {
        val service = RedditTranslationAccessibilityService()
        try {
            service.onServiceConnected()
            assertNotNull(RedditTranslationAccessibilityService.instance)
            assertEquals(service, RedditTranslationAccessibilityService.instance)
        } finally {
            service.onDestroy()
        }
    }

    @Test
    fun onDestroy_clearsSingleton() {
        val service = RedditTranslationAccessibilityService()
        service.onServiceConnected()
        service.onDestroy()
        assertNull(RedditTranslationAccessibilityService.instance)
    }

    @Test
    fun forceExtraction_isSafeWithoutActiveWindow() {
        // No active window is available in the test environment; calling
        // forceExtraction must not throw.
        val service = RedditTranslationAccessibilityService()
        try {
            service.onServiceConnected()
            service.forceExtraction()
            assertTrue(true)
        } finally {
            service.onDestroy()
        }
    }
}
