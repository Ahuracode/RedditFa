package com.redditfa.feature.settings

import android.content.Context
import android.content.SharedPreferences
import android.widget.Toast
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.filled.ClearAll
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Divider
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.redditfa.core.database.TranslationDao
import com.redditfa.core.inference.LlamaEngine
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

private const val PREFS_OVERLAY = "reddit_translation_overlay"
private const val KEY_X = "overlay_x"
private const val KEY_Y = "overlay_y"
private const val PREFS_APP = "redditfa_prefs"
private const val KEY_THREADS = "inference_threads"

@HiltViewModel
class SettingsViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val translationDao: TranslationDao,
    private val prefs: SharedPreferences
) : ViewModel() {

    val recommendedThreads = LlamaEngine.recommendedThreadCount()

    fun getInferenceThreads(): Int {
        return prefs.getInt(KEY_THREADS, recommendedThreads)
    }

    fun setInferenceThreads(count: Int) {
        prefs.edit().putInt(KEY_THREADS, count).apply()
    }

    fun resetOverlayPosition() {
        context.getSharedPreferences(PREFS_OVERLAY, Context.MODE_PRIVATE).edit()
            .remove(KEY_X)
            .remove(KEY_Y)
            .apply()
    }

    fun clearCache(onDone: () -> Unit) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                translationDao.clearAll()
            }
            onDone()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var showClearCacheDialog by remember { mutableStateOf(false) }
    var threadCount by remember { mutableIntStateOf(viewModel.getInferenceThreads()) }

    if (showClearCacheDialog) {
        ClearCacheDialog(
            onConfirm = {
                viewModel.clearCache {
                    Toast.makeText(context, "حافظه ترجمه پاک شد", Toast.LENGTH_SHORT).show()
                }
                showClearCacheDialog = false
            },
            onDismiss = { showClearCacheDialog = false }
        )
    }

    Scaffold(
        topBar = { TopAppBar(title = { Text("تنظیمات") }) }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            SectionHeader(title = "نمایش و رابط کاربری")

            SettingsCard {
                SettingsRow(
                    icon = Icons.Default.Refresh,
                    title = "بازنشانی موقعیت دکمه ترجمه",
                    subtitle = "موقعیت پیش‌فرض شناور را بازیابی کنید",
                    onClick = {
                        viewModel.resetOverlayPosition()
                        Toast.makeText(context, "موقعیت دکمه بازنشانی شد", Toast.LENGTH_SHORT).show()
                    }
                )
            }

            SectionHeader(title = "ترجمه و پردازش")

            SettingsCard {
                // Thread count slider
                Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Memory,
                            contentDescription = null,
                            modifier = Modifier.size(24.dp),
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.width(16.dp))
                        Column {
                            Text("تعداد رشته‌های پردازش", style = MaterialTheme.typography.bodyLarge)
                            Text(
                                text = "مقدار پیشنهادی: ${viewModel.recommendedThreads}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(16.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text("۱")
                        Slider(
                            value = threadCount.toFloat(),
                            onValueChange = { threadCount = it.toInt() },
                            onValueChangeFinished = { viewModel.setInferenceThreads(threadCount) },
                            valueRange = 1f..8f,
                            steps = 6,
                            modifier = Modifier.weight(1f)
                        )
                        Text("۸")
                    }
                    Text(
                        text = "انتخاب شده: $threadCount رشته",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.align(Alignment.CenterHorizontally)
                    )
                }
            }

            SectionHeader(title = "ذخیره‌سازی")

            SettingsCard {
                SettingsRow(
                    icon = Icons.Default.ClearAll,
                    title = "پاک کردن حافظه ترجمه‌ها",
                    subtitle = "تمام ترجمه‌های ذخیره‌شده را حذف کنید",
                    onClick = { showClearCacheDialog = true }
                )
            }
        }
    }
}

@Composable
private fun SectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 8.dp)
    )
}

@Composable
private fun SettingsCard(content: @Composable () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        content()
    }
}

@Composable
private fun SettingsRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(16.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            modifier = Modifier.size(24.dp),
            tint = MaterialTheme.colorScheme.primary
        )
        Spacer(modifier = Modifier.width(16.dp))
        Column {
            Text(text = title, style = MaterialTheme.typography.bodyLarge)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun ClearCacheDialog(onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("پاک کردن حافظه") },
        text = { Text("تمام ترجمه‌های ذخیره‌شده حذف خواهند شد. آیا ادامه می‌دهید؟") },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text("پاک کردن", color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("انصراف") }
        }
    )
}
