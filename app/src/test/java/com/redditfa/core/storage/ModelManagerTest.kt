package com.redditfa.core.storage

import android.content.Context
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.security.MessageDigest

class ModelManagerTest {

    private fun newModelManager(): ModelManager {
        val filesDir = File(createTempDir(prefix = "rmft").apply { deleteOnExit() }, "files")
        filesDir.mkdirs()
        val context = mockk<Context>()
        every { context.filesDir } returns filesDir
        return ModelManager(context)
    }

    @Test
    fun `initial state is NotDownloaded`() {
        val manager = newModelManager()
        assertTrue(manager.modelState.value is ModelState.NotDownloaded)
    }

    @Test
    fun `successful download ends in Downloaded state`() = runTest {
        val server = MockWebServer()
        server.enqueue(MockResponse().setBody("model payload").setResponseCode(200))
        server.start()
        try {
            val manager = newModelManager()
            val result = manager.downloadModel(server.url("/model.bin").toString(), "model.bin")

            assertTrue(result.isSuccess)
            val state = manager.modelState.value
            assertTrue(state is ModelState.Downloaded)
            assertTrue(manager.isDownloaded("model.bin"))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `sha256 mismatch ends in Error state`() = runTest {
        val payload = "corrupted payload"
        val server = MockWebServer()
        server.enqueue(MockResponse().setBody(payload).setResponseCode(200))
        server.start()
        try {
            val manager = newModelManager()
            val result = manager.downloadModel(
                server.url("/model.bin").toString(),
                "model.bin",
                expectedSha256 = "0000000000000000000000000000000000000000000000000000000000000000"
            )

            assertTrue(result.isFailure)
            assertTrue(manager.modelState.value is ModelState.Error)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `http error status ends in Error state`() = runTest {
        val server = MockWebServer()
        server.enqueue(MockResponse().setResponseCode(404))
        server.start()
        try {
            val manager = newModelManager()
            val result = manager.downloadModel(server.url("/missing.bin").toString(), "missing.bin")

            assertTrue(result.isFailure)
            assertTrue(manager.modelState.value is ModelState.Error)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `deleteModel resets state to NotDownloaded`() = runTest {
        val server = MockWebServer()
        server.enqueue(MockResponse().setBody("model payload").setResponseCode(200))
        server.start()
        try {
            val manager = newModelManager()
            manager.downloadModel(server.url("/model.bin").toString(), "model.bin")
            assertTrue(manager.modelState.value is ModelState.Downloaded)

            assertTrue(manager.deleteModel("model.bin"))
            assertTrue(manager.modelState.value is ModelState.NotDownloaded)
        } finally {
            server.shutdown()
        }
    }

    private fun sha256(s: String): String {
        return MessageDigest.getInstance("SHA-256")
            .digest(s.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }
}
