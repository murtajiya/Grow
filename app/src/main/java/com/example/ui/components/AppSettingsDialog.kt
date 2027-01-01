package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.example.BuildConfig
import com.example.data.backup.AppBackupManager
import com.example.data.backup.AppBackupPayload
import com.example.data.backup.BackupRestoreMode
import com.example.data.local.UserPreferencesRepository
import com.example.data.remote.DataUsageTracker
import com.example.data.repository.SyncDiagnosticsStore
import com.example.ui.theme.AppThemeMode
import com.example.ui.theme.LocalMarketColors
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun AppSettingsDialog(
    userEmail: String?,
    isCloudSynced: Boolean,
    cloudSyncError: String?,
    isDarkTheme: Boolean,
    onToggleTheme: () -> Unit,
    themeMode: AppThemeMode = if (isDarkTheme) AppThemeMode.DARK else AppThemeMode.LIGHT,
    onSelectThemeMode: (AppThemeMode) -> Unit = { mode ->
        if (mode.isDark != isDarkTheme) onToggleTheme()
    },
    onSignOut: (() -> Unit)?,
    onDismiss: () -> Unit,
    liveBackgroundSyncEnabled: Boolean = false,
    onToggleLiveBackgroundSync: ((Boolean) -> Unit)? = null,
    dataSaverEnabled: Boolean = true,
    onToggleDataSaver: ((Boolean) -> Unit)? = null,
    onRetryCloudSync: (() -> Unit)? = null,
    onForceSyncNow: (() -> Unit)? = null,
    onForcePullCloud: (() -> Unit)? = null,
    onForcePushCloud: (() -> Unit)? = null,
    prefsRepository: UserPreferencesRepository? = null,
    onBackupRestored: (() -> Unit)? = null
) {
    val marketColors = LocalMarketColors.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val dataUsage by DataUsageTracker.snapshot.collectAsStateWithLifecycle()
    val syncDiagnostics by SyncDiagnosticsStore.snapshot.collectAsStateWithLifecycle()

    var backupBusy by remember { mutableStateOf(false) }
    var backupStatusMessage by remember { mutableStateOf<String?>(null) }
    var backupStatusIsError by remember { mutableStateOf(false) }
    var pendingSaveJson by remember { mutableStateOf<String?>(null) }
    var pendingImportPayload by remember { mutableStateOf<AppBackupPayload?>(null) }

    val saveDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri: Uri? ->
        val jsonContent = pendingSaveJson
        pendingSaveJson = null
        if (uri == null || jsonContent == null) return@rememberLauncherForActivityResult
        backupBusy = true
        backupStatusMessage = null
        scope.launch {
            val res = AppBackupManager.writeBackupToUri(context, uri, jsonContent)
            backupBusy = false
            res.onSuccess {
                backupStatusIsError = false
                backupStatusMessage = "Backup saved successfully."
            }.onFailure { err ->
                backupStatusIsError = true
                backupStatusMessage = err.message ?: "Failed to save backup."
            }
        }
    }

    val openDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        backupBusy = true
        backupStatusMessage = null
        scope.launch {
            val readRes = AppBackupManager.readJsonFromUri(context, uri)
            backupBusy = false
            readRes.onFailure { err ->
                backupStatusIsError = true
                backupStatusMessage = err.message ?: "Could not read backup file."
            }.onSuccess { raw ->
                AppBackupManager.parseAndValidate(raw)
                    .onSuccess { payload ->
                        pendingImportPayload = payload
                    }
                    .onFailure { err ->
                        backupStatusIsError = true
                        backupStatusMessage = err.message ?: "Invalid backup JSON file."
                    }
            }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp,
            border = BorderStroke(1.dp, marketColors.cardBorder),
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .heightIn(max = 700.dp)
                .testTag("app_settings_dialog")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Settings,
                            contentDescription = "Settings",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = "App Settings",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("app_settings_close_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Close settings"
                        )
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Appearance selector: Light | Dark | AMOLED Black
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                        border = BorderStroke(1.dp, marketColors.cardBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_theme_card")
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = if (themeMode.isDark) Icons.Rounded.DarkMode else Icons.Rounded.LightMode,
                                    contentDescription = "Theme mode",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Column {
                                    Text(
                                        text = "Appearance",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    val subtitle = when (themeMode) {
                                        AppThemeMode.LIGHT -> "Clean light theme"
                                        AppThemeMode.DARK -> "Standard dark theme"
                                        AppThemeMode.AMOLED -> "Pure black OLED (#000000)"
                                    }
                                    Text(
                                        text = subtitle,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = marketColors.subtleText
                                    )
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                AppThemeMode.entries.forEach { mode ->
                                    val selected = themeMode == mode
                                    val tag = when (mode) {
                                        AppThemeMode.LIGHT -> "settings_theme_light"
                                        AppThemeMode.DARK -> "settings_theme_dark"
                                        AppThemeMode.AMOLED -> "settings_theme_amoled"
                                    }
                                    Surface(
                                        shape = RoundedCornerShape(9.dp),
                                        color = if (selected) {
                                            MaterialTheme.colorScheme.primaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.surface
                                        },
                                        border = BorderStroke(
                                            width = 1.dp,
                                            color = if (selected) {
                                                MaterialTheme.colorScheme.primary.copy(alpha = 0.75f)
                                            } else {
                                                marketColors.cardBorder
                                            }
                                        ),
                                        onClick = { onSelectThemeMode(mode) },
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp)
                                            .testTag(tag)
                                    ) {
                                        Box(
                                            contentAlignment = Alignment.Center,
                                            modifier = Modifier.padding(horizontal = 4.dp)
                                        ) {
                                            Text(
                                                text = mode.label,
                                                style = MaterialTheme.typography.labelSmall.copy(
                                                    fontSize = 11.sp,
                                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                                ),
                                                color = if (selected) {
                                                    MaterialTheme.colorScheme.primary
                                                } else {
                                                    MaterialTheme.colorScheme.onSurface
                                                },
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Data Saver Mode — Default ON (10s quotes, no sweeps, 60s WebView, no prefetch)
                    if (onToggleDataSaver != null) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                            border = BorderStroke(1.dp, marketColors.cardBorder),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("settings_data_saver_card")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.CloudDone,
                                        contentDescription = "Data saver mode",
                                        tint = if (dataSaverEnabled) MaterialTheme.colorScheme.primary else marketColors.subtleText,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Column {
                                        Text(
                                            text = if (dataSaverEnabled) "Saver mode (12s)" else "Live mode (5s)",
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        val mbLastHour = String.format(Locale.US, "%.2f MB/hr", dataUsage.totalMbLastHour)
                                        Text(
                                            text = if (dataSaverEnabled) {
                                                "Saver ON • 12s quotes, throttled candles ($mbLastHour)"
                                            } else {
                                                "Live ON • 5s quotes, live intraday candles, 90s sweeps ($mbLastHour)"
                                            },
                                            style = MaterialTheme.typography.labelSmall,
                                            color = marketColors.subtleText
                                        )
                                        val breakdown = dataUsage.inspectableHourlyBreakdown()
                                            .joinToString(" · ") { (tag, bytes) ->
                                                val shortTag = when (tag) {
                                                    DataUsageTracker.TAG_CHARTINK_WEBVIEW -> "chartink"
                                                    DataUsageTracker.TAG_BACKGROUND_ALERTS -> "bg-alerts"
                                                    else -> tag
                                                }
                                                String.format(Locale.US, "%s %.2f", shortTag, bytes / (1024.0 * 1024.0))
                                            }
                                        Text(
                                            text = "MB/hr: $breakdown",
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                            color = marketColors.subtleText,
                                            modifier = Modifier.testTag("settings_data_usage_breakdown")
                                        )
                                        Text(
                                            text = String.format(
                                                Locale.US,
                                                "OkHttp measured body: %.2f MB · Est. headers: %.2f MB (WebView/SDK internal traffic untracked)",
                                                dataUsage.measuredBodyMbLastHour,
                                                dataUsage.estimatedHeaderMbLastHour
                                            ),
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                                            color = marketColors.subtleText
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                                Switch(
                                    checked = dataSaverEnabled,
                                    onCheckedChange = { onToggleDataSaver(it) },
                                    modifier = Modifier.testTag("settings_data_saver_switch")
                                )
                            }
                        }
                    }

                    // Opt-in Live Background Sync (Foreground Service) — Default OFF to save battery
                    if (onToggleLiveBackgroundSync != null) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                            border = BorderStroke(1.dp, marketColors.cardBorder),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("settings_live_background_sync_card")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.CloudSync,
                                        contentDescription = "Live background sync",
                                        tint = if (liveBackgroundSyncEnabled) MaterialTheme.colorScheme.primary else marketColors.subtleText,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Column {
                                        Text(
                                            text = "Live background sync (uses more battery)",
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            text = if (liveBackgroundSyncEnabled) {
                                                "Always-on adaptive sync active during market hours (10s/30s)"
                                            } else {
                                                "Auto-runs during market hours when any screener Alert mode is ON (10s screen-on, 30s screen-off)"
                                            },
                                            style = MaterialTheme.typography.labelSmall,
                                            color = marketColors.subtleText
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                                Switch(
                                    checked = liveBackgroundSyncEnabled,
                                    onCheckedChange = { onToggleLiveBackgroundSync(it) },
                                    modifier = Modifier.testTag("settings_live_background_sync_switch")
                                )
                            }
                        }
                    }

                    // Cloud Account Status
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                        border = BorderStroke(1.dp, marketColors.cardBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                val icon = when {
                                    cloudSyncError != null -> Icons.Rounded.CloudOff
                                    isCloudSynced -> Icons.Rounded.CloudDone
                                    else -> Icons.Rounded.CloudSync
                                }
                                val tint = when {
                                    cloudSyncError != null -> MaterialTheme.colorScheme.error
                                    isCloudSynced -> marketColors.gain
                                    else -> marketColors.subtleText
                                }
                                Icon(
                                    imageVector = icon,
                                    contentDescription = "Account sync status",
                                    tint = tint,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = when {
                                        cloudSyncError != null -> "Account sync paused"
                                        isCloudSynced -> "Cloud account synced"
                                        else -> "Local storage active"
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = tint
                                )
                            }
                            if (!userEmail.isNullOrBlank()) {
                                Text(
                                    text = userEmail,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = marketColors.subtleText
                                )
                                Text(
                                    text = syncDiagnostics.formatCompactLine(),
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                    color = marketColors.subtleText,
                                    modifier = Modifier.testTag("settings_sync_diagnostics_line")
                                )
                            }
                            if (!cloudSyncError.isNullOrBlank()) {
                                Text(
                                    text = cloudSyncError,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.error
                                )
                                if (onRetryCloudSync != null) {
                                    Spacer(modifier = Modifier.height(6.dp))
                                    OutlinedButton(
                                        onClick = onRetryCloudSync,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 48.dp)
                                            .testTag("settings_retry_sync_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.CloudSync,
                                            contentDescription = "Retry cloud sync",
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Retry Sync")
                                    }
                                }
                            }
                            if (onForceSyncNow != null && !userEmail.isNullOrBlank()) {
                                Spacer(modifier = Modifier.height(6.dp))
                                OutlinedButton(
                                    onClick = onForceSyncNow,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag("settings_sync_now_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.CloudSync,
                                        contentDescription = "Sync now",
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Sync Now")
                                }
                                if (onForcePullCloud != null || onForcePushCloud != null) {
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        if (onForcePullCloud != null) {
                                            OutlinedButton(
                                                onClick = onForcePullCloud,
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .heightIn(min = 48.dp)
                                                    .testTag("settings_force_pull_button")
                                            ) {
                                                Text(
                                                    text = "Force Pull",
                                                    style = MaterialTheme.typography.labelMedium,
                                                    maxLines = 1,
                                                    softWrap = false
                                                )
                                            }
                                        }
                                        if (onForcePushCloud != null) {
                                            OutlinedButton(
                                                onClick = onForcePushCloud,
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .heightIn(min = 48.dp)
                                                    .testTag("settings_force_push_button")
                                            ) {
                                                Text(
                                                    text = "Force Push",
                                                    style = MaterialTheme.typography.labelMedium,
                                                    maxLines = 1,
                                                    softWrap = false
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (prefsRepository != null) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                            border = BorderStroke(1.dp, marketColors.cardBorder),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("settings_backup_restore_card")
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "Backup & Restore (.json)",
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        Text(
                                            text = "Screeners, Portfolio, Watchlists, Table columns & settings",
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                            color = marketColors.subtleText
                                        )
                                    }
                                    if (backupBusy) {
                                        CircularProgressIndicator(
                                            strokeWidth = 2.dp,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    OutlinedButton(
                                        enabled = !backupBusy,
                                        onClick = {
                                            backupBusy = true
                                            backupStatusMessage = null
                                            scope.launch {
                                                val jsonRes = runCatching {
                                                    AppBackupManager.exportJson(prefsRepository)
                                                }
                                                val shareRes = jsonRes.mapCatching { content ->
                                                    AppBackupManager.shareBackupFile(context, content).getOrThrow()
                                                }
                                                backupBusy = false
                                                shareRes.onSuccess { fileName ->
                                                    backupStatusIsError = false
                                                    backupStatusMessage = "Ready to share $fileName"
                                                }.onFailure { err ->
                                                    backupStatusIsError = true
                                                    backupStatusMessage = err.message ?: "Failed to export backup."
                                                }
                                            }
                                        },
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 48.dp)
                                            .testTag("settings_backup_share_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Share,
                                            contentDescription = "Share backup JSON",
                                            modifier = Modifier.size(15.dp)
                                        )
                                        Spacer(modifier = Modifier.width(5.dp))
                                        Text(
                                            text = "Share",
                                            style = MaterialTheme.typography.labelMedium,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }

                                    OutlinedButton(
                                        enabled = !backupBusy,
                                        onClick = {
                                            backupBusy = true
                                            backupStatusMessage = null
                                            scope.launch {
                                                val jsonRes = runCatching {
                                                    AppBackupManager.exportJson(prefsRepository)
                                                }
                                                backupBusy = false
                                                jsonRes.onSuccess { content ->
                                                    pendingSaveJson = content
                                                    saveDocumentLauncher.launch(AppBackupManager.suggestedFileName())
                                                }.onFailure { err ->
                                                    backupStatusIsError = true
                                                    backupStatusMessage = err.message ?: "Failed to prepare backup."
                                                }
                                            }
                                        },
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 48.dp)
                                            .testTag("settings_backup_save_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.FileDownload,
                                            contentDescription = "Save backup JSON",
                                            modifier = Modifier.size(15.dp)
                                        )
                                        Spacer(modifier = Modifier.width(5.dp))
                                        Text(
                                            text = "Save .json",
                                            style = MaterialTheme.typography.labelMedium,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                }

                                OutlinedButton(
                                    enabled = !backupBusy,
                                    onClick = {
                                        backupStatusMessage = null
                                        openDocumentLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag("settings_backup_import_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.FileUpload,
                                        contentDescription = "Import backup JSON",
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = "Import Backup (.json)",
                                        style = MaterialTheme.typography.labelMedium,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }

                                backupStatusMessage?.let { msg ->
                                    Text(
                                        text = msg,
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                                        color = if (backupStatusIsError) {
                                            MaterialTheme.colorScheme.error
                                        } else {
                                            marketColors.gain
                                        },
                                        modifier = Modifier.testTag("settings_backup_status_text")
                                    )
                                }
                            }
                        }
                    }

                    if (onSignOut != null) {
                        Spacer(modifier = Modifier.height(2.dp))
                        OutlinedButton(
                            onClick = {
                                onDismiss()
                                onSignOut()
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("settings_sign_out_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.Logout,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Sign Out",
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                        color = marketColors.subtleText,
                        modifier = Modifier
                            .padding(start = 4.dp)
                            .testTag("settings_app_version")
                    )
                    TextButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("app_settings_done_button")
                    ) {
                        Text("Done")
                    }
                }
            }
        }
    }

    val confirmPayload = pendingImportPayload
    if (confirmPayload != null && prefsRepository != null) {
        val exportedLabel = remember(confirmPayload.exportedAtMillis) {
            runCatching {
                SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.US)
                    .format(Date(confirmPayload.exportedAtMillis))
            }.getOrDefault("Unknown date")
        }
        AlertDialog(
            onDismissRequest = { if (!backupBusy) pendingImportPayload = null },
            title = {
                Text(
                    text = "Restore Backup?",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Exported: $exportedLabel (v${confirmPayload.appVersionName})",
                        style = MaterialTheme.typography.labelSmall,
                        color = marketColors.subtleText
                    )
                    Text(
                        text = confirmPayload.summaryText(),
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = "Choose Merge to keep your current data and add/update items, or Replace All to overwrite everything with this backup.",
                        style = MaterialTheme.typography.labelSmall,
                        color = marketColors.subtleText
                    )
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        enabled = !backupBusy,
                        onClick = {
                            val payload = confirmPayload
                            pendingImportPayload = null
                            backupBusy = true
                            scope.launch {
                                val res = AppBackupManager.restore(
                                    incoming = payload,
                                    mode = BackupRestoreMode.REPLACE_ALL,
                                    prefs = prefsRepository
                                )
                                backupBusy = false
                                res.onSuccess { restored ->
                                    backupStatusIsError = false
                                    backupStatusMessage = "Replaced all: ${restored.summaryText()}"
                                    onBackupRestored?.invoke()
                                }.onFailure { err ->
                                    backupStatusIsError = true
                                    backupStatusMessage = err.message ?: "Restore failed."
                                }
                            }
                        },
                        modifier = Modifier.testTag("backup_restore_replace_button")
                    ) {
                        Text(
                            text = "Replace All",
                            color = MaterialTheme.colorScheme.error,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                    Button(
                        enabled = !backupBusy,
                        onClick = {
                            val payload = confirmPayload
                            pendingImportPayload = null
                            backupBusy = true
                            scope.launch {
                                val res = AppBackupManager.restore(
                                    incoming = payload,
                                    mode = BackupRestoreMode.MERGE,
                                    prefs = prefsRepository
                                )
                                backupBusy = false
                                res.onSuccess { restored ->
                                    backupStatusIsError = false
                                    backupStatusMessage = "Merged: ${restored.summaryText()}"
                                    onBackupRestored?.invoke()
                                }.onFailure { err ->
                                    backupStatusIsError = true
                                    backupStatusMessage = err.message ?: "Merge restore failed."
                                }
                            }
                        },
                        modifier = Modifier.testTag("backup_restore_merge_button")
                    ) {
                        Text(
                            text = "Merge",
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !backupBusy,
                    onClick = { pendingImportPayload = null },
                    modifier = Modifier.testTag("backup_restore_cancel_button")
                ) {
                    Text("Cancel")
                }
            }
        )
    }
}
