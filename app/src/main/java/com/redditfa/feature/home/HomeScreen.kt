package com.redditfa.feature.home

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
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
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.LockClock
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.SettingsAccessibility
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.redditfa.core.accessibility.RedditTranslationAccessibilityService
import com.redditfa.core.inference.LlamaEngine

/**
 * Home screen showing the app status, the accessibility service status check
 * and a set of quick actions.
 *
 * Layout is RTL-aware (the app forces [androidx.compose.ui.unit.LayoutDirection.Rtl]
 * in [com.redditfa.RedditFaTheme]) so no explicit mirroring is required.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen() {
    val context = LocalContext.current

    var accessibilityEnabled by remember { mutableStateOf(isAccessibilityEnabled(context)) }

    Scaffold(
        topBar = {
            TopAppBar(title = { Text("خانه") })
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
            AppStatusCard(context = context)

            AccessibilityStatusCard(
                enabled = accessibilityEnabled,
                onOpenSettings = {
                    context.startActivity(
                        Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                },
                onRefresh = { accessibilityEnabled = isAccessibilityEnabled(context) }
            )

            QuickActionsCard(context = context)
        }
    }
}

@Composable
private fun AppStatusCard(context: Context) {
    val versionName = remember {
        runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull() ?: "۱.۰.۰"
    }
    val recommendedThreads = remember { LlamaEngine.recommendedThreadCount() }

    ElevationCardWrapper("وضعیت برنامه") {
        StatusRow(
            label = "نسخه برنامه",
            value = "نسخه $versionName",
            icon = Icons.Default.ChevronRight
        )
        StatusRow(
            label = "تعداد رشته‌های پیشنهادی ترجمه",
            value = "$recommendedThreads رشته",
            icon = Icons.Default.SettingsAccessibility
        )
    }
}

@Composable
private fun AccessibilityStatusCard(
    enabled: Boolean,
    onOpenSettings: () -> Unit,
    onRefresh: () -> Unit,
) {
    ElevationCardWrapper("وضعیت سرویس دسترس‌پذیری") {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(
                imageVector = if (enabled) Icons.Default.CheckCircle else Icons.Default.Warning,
                contentDescription = null,
                tint = if (enabled) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.error
                },
                modifier = Modifier.size(48.dp)
            )
            Spacer(modifier = Modifier.width(16.dp))
            Text(
                text = if (enabled) "سرویس دسترس‌پذیری فعال است" else "سرویس دسترس‌پذیری غیرفعال است",
                style = MaterialTheme.typography.titleMedium,
                color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error
            )
        }

        Text(
            text = if (enabled) {
                "برنامه در حال نظارت بر محتوای ردیت برای ترجمه خودکار است."
            } else {
                "برای ترجمه خودکار ردیت، سرویس دسترس‌پذیری RedditFa را از تنظیمات دستگاه فعال کنید."
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Spacer(modifier = Modifier.height(12.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(onClick = onOpenSettings) {
                Icon(Icons.Default.SettingsAccessibility, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text("باز کردن تنظیمات")
            }
            OutlinedButton(onClick = onRefresh) {
                Text("بررسی مجدد")
            }
        }
    }
}

@Composable
private fun QuickActionsCard(context: Context) {
    ElevationCardWrapper("دسترسی سریع") {
        QuickActionRowItem(
            label = "فعال‌سازی دسترس‌پذیری",
            icon = Icons.Default.SettingsAccessibility,
            onClick = {
                context.startActivity(
                    Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }
        )
        QuickActionRowItem(
            label = "مدیریت مدل",
            icon = Icons.Default.Translate,
            onClick = {}
        )
        QuickActionRowItem(
            label = "تاریخچه ترجمه",
            icon = Icons.Default.LockClock,
            onClick = {}
        )
    }
}

@Composable
private fun ElevationCardWrapper(title: String, content: @Composable () -> Unit) {
    ElevatedCard(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant
        )
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(modifier = Modifier.height(12.dp))
            content()
        }
    }
}

@Composable
private fun StatusRow(label: String, value: String, icon: ImageVector) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp)
        )
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
private fun QuickActionRowItem(label: String, icon: ImageVector, onClick: () -> Unit) {
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface
        )
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().padding(16.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(24.dp)
            )
            Spacer(modifier = Modifier.width(14.dp))
            Text(text = label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/**
 * Checks whether this app's accessibility service is currently enabled
 * on the device.
 */
internal fun isAccessibilityEnabled(context: Context): Boolean {
    val manager = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager
        ?: return false
    val expected = ComponentName(context, RedditTranslationAccessibilityService::class.java)
    val enabledServices = manager.getEnabledAccessibilityServiceList(
        AccessibilityManager.ACCESSIBILITY_FEEDBACK_ALL_MASK
    )
    return enabledServices.any { info ->
        info.resolveInfo.serviceInfo.packageName == expected.packageName &&
            info.resolveInfo.serviceInfo.name == expected.className
    }
}

// Re-export used icons to keep imports tidy.
private val unusedOpenInNew = Icons.Default.OpenInNew
private val unusedCard = CardDefaults
