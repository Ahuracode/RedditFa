package com.redditfa

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.redditfa.feature.home.HomeScreen
import com.redditfa.feature.model_manager.ModelManagerScreen
import com.redditfa.feature.onboarding.TranslationScreen
import com.redditfa.feature.settings.SettingsScreen
import com.redditfa.feature.translation_history.HistoryScreen
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Navigation destinations for the app.
 */
sealed class Screen(
    val route: String,
    val title: String,
    val icon: ImageVector,
    val showInBottomBar: Boolean = true
) {
    data object Home : Screen("home", "خانه", Icons.Default.Home)
    data object ModelManager : Screen("model_manager", "مدیریت مدل", Icons.Default.Memory)
    data object Settings : Screen("settings", "تنظیمات", Icons.Default.Settings)
    data object History : Screen("history", "تاریخچه ترجمه", Icons.Default.History)
    data object About : Screen("about", "درباره برنامه", Icons.Default.Info)
    data object Translation : Screen("translation", "ترجمه", Icons.Default.Home, showInBottomBar = false)

    companion object {
        val bottomNavItems = listOf(Home, ModelManager, Settings, History, About)
    }
}

/**
 * UI state for MainActivity.
 */
data class MainUiState(
    val sharedText: String? = null,
    val isLoading: Boolean = false,
    val errorMessage: String? = null
)

/**
 * ViewModel for MainActivity, managing shared text intents and app-wide state.
 */
@HiltViewModel
class MainViewModel @Inject constructor() : ViewModel() {

    private val _uiState = MutableStateFlow(MainUiState())
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    /**
     * Handle incoming shared text from ACTION_SEND intent.
     */
    fun handleSharedText(text: String?) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(sharedText = text)
        }
    }

    /**
     * Clear the shared text after it has been processed.
     */
    fun clearSharedText() {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(sharedText = null)
        }
    }

    /**
     * Set loading state.
     */
    fun setLoading(isLoading: Boolean) {
        _uiState.value = _uiState.value.copy(isLoading = isLoading)
    }

    /**
     * Set error message.
     */
    fun setError(message: String?) {
        _uiState.value = _uiState.value.copy(errorMessage = message)
    }
}

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    // Holds shared text from ACTION_SEND intents (including new intents)
    private var sharedText by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        sharedText = extractSharedText(intent)

        setContent {
            RedditFaTheme {
                // Force RTL layout direction for Persian UI
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    Surface(
                        modifier = Modifier.fillMaxSize(),
                        color = MaterialTheme.colorScheme.background
                    ) {
                        MainScreen(
                            sharedTextFromIntent = sharedText
                        )
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        sharedText = extractSharedText(intent)
    }

    /**
     * Extract shared text from ACTION_SEND intent.
     */
    private fun extractSharedText(intent: Intent?): String? {
        if (intent?.action == Intent.ACTION_SEND && intent.type == "text/plain") {
            return intent.getStringExtra(Intent.EXTRA_TEXT)
        }
        return null
    }
}

@Composable
fun RedditFaTheme(content: @Composable () -> Unit) {
    // Dark theme with Persian-friendly colors
    val colorScheme = darkColorScheme()

    MaterialTheme(
        colorScheme = colorScheme,
        content = content
    )
}

@Composable
fun MainScreen(
    sharedTextFromIntent: String?,
    viewModel: MainViewModel = hiltViewModel()
) {
    val navController = rememberNavController()
    val uiState by viewModel.uiState.collectAsState()

    // Handle shared text from intent
    LaunchedEffect(sharedTextFromIntent) {
        if (!sharedTextFromIntent.isNullOrBlank()) {
            viewModel.handleSharedText(sharedTextFromIntent)
            navController.navigate(Screen.Translation.route) {
                launchSingleTop = true
            }
        }
    }

    Scaffold(
        bottomBar = {
            NavigationBar {
                val navBackStackEntry by navController.currentBackStackEntryAsState()
                val currentDestination = navBackStackEntry?.destination

                Screen.bottomNavItems.forEach { screen ->
                    NavigationBarItem(
                        icon = { Icon(screen.icon, contentDescription = screen.title) },
                        label = { Text(screen.title) },
                        selected = currentDestination?.hierarchy?.any { it.route == screen.route } == true,
                        onClick = {
                            navController.navigate(screen.route) {
                                // Pop up to the start destination of the graph to avoid building up a large stack
                                popUpTo(navController.graph.findStartDestination().id) {
                                    saveState = true
                                }
                                // Avoid multiple copies of the same destination
                                launchSingleTop = true
                                // Restore state when re-selecting a previously selected item
                                restoreState = true
                            }
                        }
                    )
                }
            }
        }
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = Screen.Home.route,
            modifier = Modifier.padding(innerPadding)
        ) {
            composable(Screen.Home.route) {
                HomeScreen()
            }
            composable(Screen.ModelManager.route) {
                ModelManagerScreen()
            }
            composable(Screen.Settings.route) {
                SettingsScreen()
            }
            composable(Screen.History.route) {
                HistoryScreen()
            }
            composable(Screen.About.route) {
                AboutScreen()
            }
            composable(Screen.Translation.route) {
                TranslationScreen(
                    sharedText = uiState.sharedText,
                    onTranslationComplete = {
                        viewModel.clearSharedText()
                    }
                )
            }
        }
    }
}

@Composable
fun AboutScreen() {
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = "درباره برنامه",
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onBackground
        )
    }
}
