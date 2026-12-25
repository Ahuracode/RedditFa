package com.redditfa.feature.onboarding

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.filled.Cached
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.redditfa.core.translation.TranslationRepository
import com.redditfa.core.translation.TranslationState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

data class TranslationUiState(
    val sourceText: String = "",
    val translatedText: String = "",
    val isLoading: Boolean = false,
    val isStreaming: Boolean = false,
    val errorMessage: String? = null,
    val fromCache: Boolean = false
)

@HiltViewModel
class TranslationViewModel @Inject constructor(
    private val translationRepository: TranslationRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(TranslationUiState())
    val uiState: StateFlow<TranslationUiState> = _uiState.asStateFlow()

    fun translate(text: String) {
        _uiState.value = TranslationUiState(sourceText = text, isLoading = true)

        viewModelScope.launch {
            translationRepository.translate(text).collect { state ->
                when (state) {
                    is TranslationState.Loading -> {
                        _uiState.value = _uiState.value.copy(isLoading = true, errorMessage = null)
                    }
                    is TranslationState.Streaming -> {
                        _uiState.value = _uiState.value.copy(
                            isLoading = false,
                            isStreaming = true,
                            translatedText = state.partial,
                            errorMessage = null
                        )
                    }
                    is TranslationState.Success -> {
                        _uiState.value = _uiState.value.copy(
                            isLoading = false,
                            isStreaming = false,
                            translatedText = state.result.translatedText,
                            fromCache = state.result.fromCache,
                            errorMessage = null
                        )
                    }
                    is TranslationState.Error -> {
                        _uiState.value = _uiState.value.copy(
                            isLoading = false,
                            isStreaming = false,
                            errorMessage = state.message
                        )
                    }
                }
            }
        }
    }
}

/**
 * Screen that displays source text and its translation result with copy functionality.
 * Used for handling shared text via ACTION_SEND.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TranslationScreen(
    sharedText: String?,
    onTranslationComplete: () -> Unit = {},
    viewModel: TranslationViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsState()
    val context = LocalContext.current

    // Trigger translation when sharedText is provided
    LaunchedEffect(sharedText) {
        if (!sharedText.isNullOrBlank()) {
            viewModel.translate(sharedText)
        }
    }

    // Notify parent when translation completes
    LaunchedEffect(uiState.translatedText, uiState.isLoading, uiState.isStreaming) {
        if (!uiState.isLoading && !uiState.isStreaming && uiState.translatedText.isNotEmpty()) {
            onTranslationComplete()
        }
    }

    Scaffold(
        topBar = { TopAppBar(title = { Text("ترجمه") }) }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Source text card
            if (uiState.sourceText.isNotEmpty()) {
                TextCard(
                    title = "متن اصلی",
                    text = uiState.sourceText,
                    context = context,
                    isPrimary = false
                )
            }

            // Loading / Streaming / Result
            AnimatedVisibility(visible = uiState.isLoading, enter = fadeIn(), exit = fadeOut()) {
                LoadingCard()
            }

            if (!uiState.isLoading && uiState.translatedText.isNotEmpty()) {
                TextCard(
                    title = if (uiState.fromCache) "ترجمه (از حافظه)" else "ترجمه",
                    text = uiState.translatedText,
                    context = context,
                    isPrimary = true,
                    showCopyButton = true,
                    isStreaming = uiState.isStreaming
                )
            }

            // Error state
            uiState.errorMessage?.let { errorMessage ->
                ErrorCard(errorMessage = errorMessage, onRetry = {
                    sharedText?.let { viewModel.translate(it) }
                })
            }

            // Placeholder when no text is provided
            if (sharedText.isNullOrBlank() && uiState.sourceText.isEmpty()) {
                EmptyStatePlaceholder()
            }
        }
    }
}

@Composable
private fun TextCard(
    title: String,
    text: String,
    context: Context,
    isPrimary: Boolean,
    showCopyButton: Boolean = false,
    isStreaming: Boolean = false
) {
    ElevatedCard(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.elevatedCardColors(
            containerColor = if (isPrimary) {
                MaterialTheme.colorScheme.primaryContainer
            } else {
                MaterialTheme.colorScheme.surfaceVariant
            }
        )
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    imageVector = if (isPrimary) Icons.Default.Translate else Icons.Default.Cached,
                    contentDescription = null,
                    tint = if (isPrimary) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelLarge,
                    color = if (isPrimary) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
                if (isStreaming) {
                    Spacer(modifier = Modifier.width(8.dp))
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                }
                if (showCopyButton && !isStreaming) {
                    Spacer(modifier = Modifier.weight(1f))
                    IconButton(
                        onClick = { copyToClipboard(context, text) },
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.ContentCopy,
                            contentDescription = "کپی ترجمه",
                            tint = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = text,
                style = MaterialTheme.typography.bodyLarge,
                color = if (isPrimary) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurface
                }
            )
        }
    }
}

@Composable
private fun LoadingCard() {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(
            modifier = Modifier.padding(32.dp).fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            CircularProgressIndicator()
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = "در حال ترجمه...",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun ErrorCard(errorMessage: String, onRetry: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
    ) {
        Column(modifier = Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = "خطا",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onErrorContainer
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = errorMessage,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onErrorContainer,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(16.dp))
            OutlinedButton(onClick = onRetry) {
                Text("تلاش مجدد")
            }
        }
    }
}

@Composable
private fun EmptyStatePlaceholder() {
    Box(
        modifier = Modifier.fillMaxWidth().padding(32.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(
                imageVector = Icons.Default.Translate,
                contentDescription = null,
                modifier = Modifier.size(72.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
            )
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = "متنی برای ترجمه وجود ندارد",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "متن را از برنامه‌های دیگر به اشتراک بگذارید تا ترجمه شود",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                textAlign = TextAlign.Center
            )
        }
    }
}

private fun copyToClipboard(context: Context, text: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    val clip = ClipData.newPlainText("translation", text)
    clipboard.setPrimaryClip(clip)
    Toast.makeText(context, "ترجمه کپی شد", Toast.LENGTH_SHORT).show()
}
