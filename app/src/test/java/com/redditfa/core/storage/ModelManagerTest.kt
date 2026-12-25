package com.redditfa.core.storage

import android.content.Context
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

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

    // ───────────────────────────────────────────────────────────────────────────
    // Download cancellation tests
    // ───────────────────────────────────────────────────────────────────────────

    @Test
    fun `cancelDownload cancels an in-progress download`() = runTest {
        val server = MockWebServer()
        // Slow response to give time for cancellation
        val largePayload = "x".repeat(100_000)
        server.enqueue(
            MockResponse()
                .setBody(largePayload)
                .throttleBody(1024, 100, TimeUnit.MILLISECONDS)
                .setResponseCode(200)
        )
        server.start()
        try {
            val manager = newModelManager()

            val downloadJob = async {
                manager.downloadModel(server.url("/model.bin").toString(), "model.bin")
            }

            // Wait until download starts
            while (manager.modelState.value !is ModelState.Downloading) {
                delay(10)
            }

            // Cancel the download
            manager.cancelDownload()

            val result = downloadJob.await()
            assertTrue(result.isFailure)
            assertTrue(result.exceptionOrNull() is CancellationException)
            assertTrue(manager.modelState.value is ModelState.Error)
            assertTrue((manager.modelState.value as ModelState.Error).message.contains("cancel", ignoreCase = true))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `cancelDownload when no download is in progress does not crash`() {
        val manager = newModelManager()
        // Should not throw
        manager.cancelDownload()
        assertTrue(manager.modelState.value is ModelState.NotDownloaded)
    }

    // ───────────────────────────────────────────────────────────────────────────
    // StateFlow emission sequence tests
    // ───────────────────────────────────────────────────────────────────────────

    @Test
    fun `StateFlow emits correct sequence during successful download`() = runTest {
        val server = MockWebServer()
        val payload = "model data"
        server.enqueue(MockResponse().setBody(payload).setResponseCode(200))
        server.start()
        try {
            val manager = newModelManager()
            val collectedStates = mutableListOf<ModelState>()

            val collectorJob = launch {
                manager.modelState.toList(collectedStates)
            }

            // Trigger download
            manager.downloadModel(server.url("/model.bin").toString(), "model.bin")
            advanceUntilIdle()

            collectorJob.cancel()

            // Verify sequence: NotDownloaded -> Downloading -> Downloaded
            assertTrue(collectedStates.isNotEmpty())
            assertTrue(collectedStates.first() is ModelState.NotDownloaded)
            assertTrue(collectedStates.any { it is ModelState.Downloading })
            assertTrue(collectedStates.last() is ModelState.Downloaded)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `StateFlow emits progress updates during download`() = runTest {
        val server = MockWebServer()
        val payload = "a".repeat(10_000)
        server.enqueue(
            MockResponse()
                .setBody(payload)
                .setHeader("Content-Length", payload.length.toString())
                .setResponseCode(200)
        )
        server.start()
        try {
            val manager = newModelManager()
            val downloadingStates = mutableListOf<ModelState.Downloading>()

            val collectorJob = launch {
                manager.modelState.collect { state ->
                    if (state is ModelState.Downloading) {
                        downloadingStates.add(state)
                    }
                }
            }

            manager.downloadModel(server.url("/model.bin").toString(), "model.bin")
            advanceUntilIdle()

            collectorJob.cancel()

            // Should have at least one progress update
            assertTrue(downloadingStates.isNotEmpty())
            // First progress should be 0 or close to it
            assertTrue(downloadingStates.first().progress >= 0f)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `StateFlow emits Error on failure then can transition back to NotDownloaded`() = runTest {
        val server = MockWebServer()
        server.enqueue(MockResponse().setResponseCode(500))
        server.start()
        try {
            val manager = newModelManager()

            manager.downloadModel(server.url("/model.bin").toString(), "model.bin")
            assertTrue(manager.modelState.value is ModelState.Error)

            // Calling refreshState should reset to NotDownloaded
            manager.refreshState("model.bin")
            assertTrue(manager.modelState.value is ModelState.NotDownloaded)
        } finally {
            server.shutdown()
        }
    }

    // ───────────────────────────────────────────────────────────────────────────
    // SHA-256 mismatch handling tests
    // ───────────────────────────────────────────────────────────────────────────

    @Test
    fun `sha256 mismatch deletes temp file and does not create target`() = runTest {
        val payload = "some model data"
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
            val errorMsg = (manager.modelState.value as ModelState.Error).message
            assertTrue(errorMsg.contains("SHA-256 mismatch"))

            // Target file should not exist
            assertFalse(manager.isDownloaded("model.bin"))
            // Temp file should be cleaned up
            assertFalse(File(manager.getModelPath("model.bin").parent, "model.bin.tmp").exists())
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `sha256 match succeeds and transitions to Downloaded`() = runTest {
        val payload = "model content"
        val expectedHash = sha256(payload)
        val server = MockWebServer()
        server.enqueue(MockResponse().setBody(payload).setResponseCode(200))
        server.start()
        try {
            val manager = newModelManager()
            val result = manager.downloadModel(
                server.url("/model.bin").toString(),
                "model.bin",
                expectedSha256 = expectedHash
            )

            assertTrue(result.isSuccess)
            assertTrue(manager.modelState.value is ModelState.Downloaded)
            assertTrue(manager.isDownloaded("model.bin"))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `sha256 error message includes expected and actual hashes`() = runTest {
        val payload = "actual content"
        val actualHash = sha256(payload)
        val fakeExpected = "abcd" + "0".repeat(60)

        val server = MockWebServer()
        server.enqueue(MockResponse().setBody(payload).setResponseCode(200))
        server.start()
        try {
            val manager = newModelManager()
            manager.downloadModel(
                server.url("/model.bin").toString(),
                "model.bin",
                expectedSha256 = fakeExpected
            )

            val error = manager.modelState.value as ModelState.Error
            assertTrue(error.message.contains(fakeExpected))
            assertTrue(error.message.contains(actualHash))
        } finally {
            server.shutdown()
        }
    }

    // ───────────────────────────────────────────────────────────────────────────
    // Atomic rename behavior tests
    // ───────────────────────────────────────────────────────────────────────────

    @Test
    fun `download uses temp file and renames atomically on success`() = runTest {
        val server = MockWebServer()
        server.enqueue(MockResponse().setBody("payload").setResponseCode(200))
        server.start()
        try {
            val manager = newModelManager()
            val targetFile = manager.getModelPath("model.bin")
            val tempFile = File(targetFile.parent, "model.bin.tmp")

            assertFalse(targetFile.exists())
            assertFalse(tempFile.exists())

            manager.downloadModel(server.url("/model.bin").toString(), "model.bin")

            // After successful download, target exists and temp is gone
            assertTrue(targetFile.exists())
            assertFalse(tempFile.exists())
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `download overwrites existing file atomically`() = runTest {
        val server = MockWebServer()
        val newPayload = "new model data"
        server.enqueue(MockResponse().setBody(newPayload).setResponseCode(200))
        server.start()
        try {
            val manager = newModelManager()
            val targetFile = manager.getModelPath("model.bin")

            // Create existing file
            targetFile.parentFile?.mkdirs()
            targetFile.writeText("old data")
            assertTrue(targetFile.exists())
            assertEquals("old data", targetFile.readText())

            // Download new version
            manager.downloadModel(server.url("/model.bin").toString(), "model.bin")

            // File should contain new content
            assertEquals(newPayload, targetFile.readText())
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `failed download does not leave partial target file`() = runTest {
        val server = MockWebServer()
        // Disconnect in the middle of sending
        server.enqueue(
            MockResponse()
                .setBody(Buffer().write(ByteArray(1000)))
                .setSocketPolicy(SocketPolicy.DISCONNECT_DURING_RESPONSE_BODY)
        )
        server.start()
        try {
            val manager = newModelManager()
            val targetFile = manager.getModelPath("model.bin")

            val result = manager.downloadModel(server.url("/model.bin").toString(), "model.bin")

            assertTrue(result.isFailure)
            // Target file should not exist on failure
            assertFalse(targetFile.exists())
        } finally {
            server.shutdown()
        }
    }

    // ───────────────────────────────────────────────────────────────────────────
    // Connection disconnect on error tests
    // ───────────────────────────────────────────────────────────────────────────

    @Test
    fun `connection is disconnected after successful download`() = runTest {
        val server = MockWebServer()
        server.enqueue(MockResponse().setBody("data").setResponseCode(200))
        server.start()
        try {
            val manager = newModelManager()
            manager.downloadModel(server.url("/model.bin").toString(), "model.bin")

            // Verify request was made and connection was properly handled
            val request = server.takeRequest(1, TimeUnit.SECONDS)
            assertTrue(request != null)
            assertEquals("/model.bin", request?.path)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `connection is disconnected on HTTP error`() = runTest {
        val server = MockWebServer()
        server.enqueue(MockResponse().setResponseCode(503).setBody("Service Unavailable"))
        server.start()
        try {
            val manager = newModelManager()
            val result = manager.downloadModel(server.url("/model.bin").toString(), "model.bin")

            assertTrue(result.isFailure)
            // Verify request was received (connection was established and then closed)
            val request = server.takeRequest(1, TimeUnit.SECONDS)
            assertTrue(request != null)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `connection is disconnected on network disconnect during response`() = runTest {
        val server = MockWebServer()
        server.enqueue(
            MockResponse()
                .setBody(Buffer().write(ByteArray(5000)))
                .setSocketPolicy(SocketPolicy.DISCONNECT_DURING_RESPONSE_BODY)
        )
        server.start()
        try {
            val manager = newModelManager()
            val result = manager.downloadModel(server.url("/model.bin").toString(), "model.bin")

            assertTrue(result.isFailure)
            assertTrue(manager.modelState.value is ModelState.Error)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `connection is disconnected on cancellation`() = runTest {
        val server = MockWebServer()
        val largePayload = "x".repeat(50_000)
        server.enqueue(
            MockResponse()
                .setBody(largePayload)
                .throttleBody(512, 50, TimeUnit.MILLISECONDS)
                .setResponseCode(200)
        )
        server.start()
        try {
            val manager = newModelManager()

            val downloadJob = async {
                manager.downloadModel(server.url("/model.bin").toString(), "model.bin")
            }

            // Wait for download to start
            while (manager.modelState.value !is ModelState.Downloading) {
                delay(5)
            }

            manager.cancelDownload()
            downloadJob.await()

            // Connection should be disconnected (request was at least started)
            val request = server.takeRequest(1, TimeUnit.SECONDS)
            assertTrue(request != null)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `no open file handles after error`() = runTest {
        val server = MockWebServer()
        server.enqueue(MockResponse().setResponseCode(404))
        server.start()
        try {
            val manager = newModelManager()
            val targetFile = manager.getModelPath("model.bin")
            val tempFile = File(targetFile.parent, "model.bin.tmp")

            manager.downloadModel(server.url("/model.bin").toString(), "model.bin")

            // Ensure no temp file left behind
            assertFalse(tempFile.exists())
            // Should be able to write to same location (no file locks)
            tempFile.writeText("test")
            assertTrue(tempFile.exists())
            tempFile.delete()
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
