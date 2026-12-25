package com.redditfa.core.storage

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicReference
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton

sealed class ModelState {
    data object NotDownloaded : ModelState()
    data class Downloading(val progress: Float) : ModelState()
    data class Downloaded(val path: String, val size: Long) : ModelState()
    data class Error(val message: String) : ModelState()
}

@Singleton
class ModelManager @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val modelsDir: File by lazy {
        File(context.filesDir, "models").apply { mkdirs() }
    }

    private val _modelState = MutableStateFlow<ModelState>(ModelState.NotDownloaded)
    val modelState: StateFlow<ModelState> = _modelState.asStateFlow()

    private val currentDownloadJob = AtomicReference<Job?>(null)

    fun getModelPath(modelName: String): File {
        return File(modelsDir, modelName)
    }

    fun isDownloaded(modelName: String): Boolean {
        val file = getModelPath(modelName)
        return file.exists() && file.length() > 0
    }

    fun getFileSize(modelName: String): Long {
        val file = getModelPath(modelName)
        return if (file.exists()) file.length() else 0L
    }

    fun cancelDownload() {
        currentDownloadJob.getAndSet(null)?.cancel()
    }

    suspend fun downloadModel(
        url: String,
        modelName: String,
        expectedSha256: String? = null
    ): Result<File> = withContext(Dispatchers.IO) {
        val job = currentCoroutineContext()[Job]
        currentDownloadJob.set(job)

        val targetFile = getModelPath(modelName)
        val tempFile = File(modelsDir, "$modelName.tmp")
        var connection: HttpURLConnection? = null

        try {
            _modelState.value = ModelState.Downloading(0f)

            connection = URL(url).openConnection() as HttpURLConnection
            connection.connectTimeout = 30_000
            connection.readTimeout = 30_000
            connection.connect()

            if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                val error = "HTTP error: ${connection.responseCode}"
                _modelState.value = ModelState.Error(error)
                return@withContext Result.failure(Exception(error))
            }

            val totalBytes = connection.contentLengthLong
            var downloadedBytes = 0L

            connection.inputStream.use { input ->
                FileOutputStream(tempFile).use { output ->
                    val buffer = ByteArray(8192)
                    var bytesRead: Int

                    while (input.read(buffer).also { bytesRead = it } != -1) {
                        // Check for cancellation
                        currentCoroutineContext().ensureActive()

                        output.write(buffer, 0, bytesRead)
                        downloadedBytes += bytesRead

                        if (totalBytes > 0) {
                            val progress = downloadedBytes.toFloat() / totalBytes
                            _modelState.value = ModelState.Downloading(progress)
                        }
                    }
                    // Ensure data is flushed to disk before rename
                    output.fd.sync()
                }
            }

            // Verify SHA-256 if provided
            if (expectedSha256 != null) {
                val actualSha256 = try {
                    calculateSha256(tempFile)
                } catch (e: Exception) {
                    tempFile.delete()
                    val error = "SHA-256 calculation failed: ${e.message}"
                    _modelState.value = ModelState.Error(error)
                    return@withContext Result.failure(Exception(error))
                }
                if (!actualSha256.equals(expectedSha256, ignoreCase = true)) {
                    tempFile.delete()
                    val error = "SHA-256 mismatch: expected $expectedSha256, got $actualSha256"
                    _modelState.value = ModelState.Error(error)
                    return@withContext Result.failure(Exception(error))
                }
            }

            // Atomic rename
            if (targetFile.exists()) {
                targetFile.delete()
            }
            if (!tempFile.renameTo(targetFile)) {
                // Fallback: copy and delete
                tempFile.copyTo(targetFile, overwrite = true)
                if (!tempFile.delete()) {
                    // Best effort cleanup, log if needed
                }
            }

            currentDownloadJob.set(null)
            _modelState.value = ModelState.Downloaded(targetFile.absolutePath, targetFile.length())
            Result.success(targetFile)

        } catch (e: Exception) {
            tempFile.delete()
            currentDownloadJob.set(null)
            val errorMessage = when (e) {
                is kotlinx.coroutines.CancellationException -> "Download cancelled"
                else -> e.message ?: "Download failed"
            }
            _modelState.value = ModelState.Error(errorMessage)
            Result.failure(e)
        } finally {
            connection?.disconnect()
        }
    }

    fun deleteModel(modelName: String): Boolean {
        val file = getModelPath(modelName)
        val deleted = if (file.exists()) file.delete() else true
        if (deleted) {
            _modelState.value = ModelState.NotDownloaded
        }
        return deleted
    }

    fun refreshState(modelName: String) {
        val file = getModelPath(modelName)
        _modelState.value = if (file.exists() && file.length() > 0) {
            ModelState.Downloaded(file.absolutePath, file.length())
        } else {
            ModelState.NotDownloaded
        }
    }

    private fun calculateSha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { fis ->
            val buffer = ByteArray(8192)
            var bytesRead: Int
            while (fis.read(buffer).also { bytesRead = it } != -1) {
                digest.update(buffer, 0, bytesRead)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
