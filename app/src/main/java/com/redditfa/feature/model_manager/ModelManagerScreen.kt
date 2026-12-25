package com.redditfa.feature.model_manager

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.redditfa.core.storage.ModelManager
import com.redditfa.core.storage.ModelState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.launch
import java.text.DecimalFormat
import javax.inject.Inject

/**
 * ViewModel managing the model download/delete lifecycle.
 */
@HiltViewModel
class ModelManagerViewModel @Inject constructor(
    private val modelManager: ModelManager
) : ViewModel() {

    companion object {
        /** Default model name used by this app. */
        const val MODEL_NAME = "translation-model.gguf"
        /** Model download URL – update with your production URL. */
        const val MODEL_URL = "https://huggingface.co/models/redditfa/translation-model.gguf"
    }

    val modelState = modelManager.modelState

    init {
        modelManager.refreshState(MODEL_NAME)
    }

    fun downloadModel() {
        viewModelScope.launch {
            modelManager.downloadModel(MODEL_URL, MODEL_NAME)
        }
    }

    fun deleteModel() {
        modelManager.deleteModel(MODEL_NAME)
    }

    fun refreshState() {
        modelManager.refreshState(MODEL_NAME)
    }
}

/**
 * Screen for downloading, viewing, or deleting the translation model.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModelManagerScreen(
    viewModel: ModelManagerViewModel = hiltViewModel()
) {
    val modelState by viewModel.modelState.collectAsState()
    var showDeleteDialog by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { viewModel.refreshState() }

    if (showDeleteDialog) {
        DeleteConfirmationDialog(
            onConfirm = {
                viewModel.deleteModel()
                showDeleteDialog = false
            },
            onDismiss = { showDeleteDialog = false }
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(title = { Text("مدیریت مدل ترجمه") })
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            ModelStatusCard(modelState)

            when (modelState) {
                is ModelState.NotDownloaded -> {
                    ActionCard(
                        title = "دانلود مدل ترجمه",
                        description = "برای شروع ترجمه آفلاین، مدل را دانلود کنید (حدود ۴۵۰ مگابایت).",
                        buttonLabel = "شروع دانلود",
                        icon = Icons.Default.CloudDownload,
                        onClick = viewModel::downloadModel
                    )
                }
                is ModelState.Downloading -> {
                    val progress = (modelState as ModelState.Downloading).progress
                    DownloadProgressCard(progress)
                }
                is ModelState.Downloaded -> {
                    val sizeBytes = (modelState as ModelState.Downloaded).size
                    ActionCard(
                        title = "حذف مدل",
                        description = "حجم فعلی: ${formatFileSize(sizeBytes)}. در صورت نیاز می‌توانید مدل را حذف کنید.",
                        buttonLabel = "حذف مدل",
                        icon = Icons.Default.Delete,
                        isPrimary = false,
                        onClick = { showDeleteDialog = true }
                    )
                }
                is ModelState.Error -> {
                    ErrorCard((modelState as ModelState.Error).message, onRetry = viewModel::downloadModel)
                }
            }

            InfoCard()
        }
    }
}

@Composable
private fun ModelStatusCard(state: ModelState) {
    ElevatedCard(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant
        )
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
        ) {
            val (icon, color, label) = when (state) {
                is ModelState.Downloaded -> Triple(
                    Icons.Default.CheckCircle,
                    MaterialTheme.colorScheme.primary,
                    "مدل آماده است"
                )
                is ModelState.Downloading -> Triple(
                    Icons.Default.CloudDownload,
                    MaterialTheme.colorScheme.secondary,
                    "در حال دانلود..."
                )
                is ModelState.NotDownloaded -> Triple(
                    Icons.Default.CloudDownload,
                    MaterialTheme.colorScheme.onSurfaceVariant,
                    "مدل دانلود نشده"
                )
                is ModelState.Error -> Triple(
                    Icons.Default.Error,
                    MaterialTheme.colorScheme.error,
                    "خطا"
                )
            }
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = color,
                modifier = Modifier.size(42.dp)
            )
            Spacer(modifier = Modifier.width(14.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
private fun DownloadProgressCard(progress: Float) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("در حال دانلود...", style = MaterialTheme.typography.titleMedium)
            Spacer(modifier = Modifier.height(16.dp))
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier.fillMaxWidth().height(8.dp)
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "٪${(progress * 100).toInt()}",
                style = MaterialTheme.typography.bodyLarge,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "لطفاً اتصال اینترنت خود را قطع نکنید.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun ActionCard(
    title: String,
    description: String,
    buttonLabel: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    isPrimary: Boolean = true,
    onClick: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(text = title, style = MaterialTheme.typography.titleMedium)
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = description,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(16.dp))
            if (isPrimary) {
                Button(onClick = onClick) {
                    Icon(imageVector = icon, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(text = buttonLabel)
                }
            } else {
                OutlinedButton(
                    onClick = onClick,
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)
                ) {
                    Icon(imageVector = icon, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(text = buttonLabel)
                }
            }
        }
    }
}

@Composable
private fun ErrorCard(message: String, onRetry: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
    ) {
        Column(modifier = Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(
                imageVector = Icons.Default.Error,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.size(42.dp)
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "خطا در دانلود",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onErrorContainer
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onErrorContainer,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(16.dp))
            Button(onClick = onRetry) {
                Text("تلاش مجدد")
            }
        }
    }
}

@Composable
private fun InfoCard() {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
    ) {
        Row(modifier = Modifier.padding(16.dp)) {
            Icon(
                imageVector = Icons.Default.Info,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSecondaryContainer
            )
            Spacer(modifier = Modifier.width(12.dp))
            Text(
                text = "این مدل به صورت آفلاین ترجمه می‌کند و نیازی به اینترنت پس از دانلود ندارد.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSecondaryContainer
            )
        }
    }
}

@Composable
private fun DeleteConfirmationDialog(onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("حذف مدل") },
        text = { Text("آیا مطمئن هستید که می‌خواهید مدل را حذف کنید؟ برای استفاده مجدد باید دوباره آن را دانلود کنید.") },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text("حذف", color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("انصراف") }
        }
    )
}

/**
 * Formats a file size in bytes to a human-readable Persian-friendly string.
 */
private fun formatFileSize(bytes: Long): String {
    val df = DecimalFormat("#.##")
    return when {
        bytes >= 1_073_741_824 -> "${df.format(bytes / 1_073_741_824.0)} گیگابایت"
        bytes >= 1_048_576 -> "${df.format(bytes / 1_048_576.0)} مگابایت"
        bytes >= 1024 -> "${df.format(bytes / 1024.0)} کیلوبایت"
        else -> "$bytes بایت"
    }
}
