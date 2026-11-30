package com.example.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.remote.GitHubGistSyncRepository
import com.example.ui.theme.LocalMarketColors
import kotlinx.coroutines.launch

@Composable
fun GitHubSyncSettingsDialog(
    syncRepository: GitHubGistSyncRepository,
    currentUserId: String?,
    userEmail: String?,
    isCloudSynced: Boolean,
    cloudSyncError: String?,
    isDarkTheme: Boolean,
    onToggleTheme: () -> Unit,
    onSignOut: (() -> Unit)?,
    onDismiss: () -> Unit
) {
    val marketColors = LocalMarketColors.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val savedConfig = remember(syncRepository) { syncRepository.loadSavedConfig() }
    var tokenInput by remember { mutableStateOf(savedConfig.savedToken) }
    var gistIdInput by remember { mutableStateOf(savedConfig.gistId) }
    var rememberToken by remember { mutableStateOf(savedConfig.hasSavedToken) }
    var hasStoredToken by remember { mutableStateOf(savedConfig.hasSavedToken) }
    var showToken by remember { mutableStateOf(false) }
    var lastSyncedAtMillis by remember { mutableLongStateOf(savedConfig.lastSyncedAtMillis) }

    var isExporting by remember { mutableStateOf(false) }
    var isRestoring by remember { mutableStateOf(false) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var statusIsError by remember { mutableStateOf(false) }
    var lastGistUrl by remember { mutableStateOf<String?>(null) }

    val isBusy = isExporting || isRestoring

    AlertDialog(
        onDismissRequest = { if (!isBusy) onDismiss() },
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Settings,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
                Column {
                    Text(
                        text = "Settings & GitHub Sync",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Cross-account portfolio & settings backup via GitHub Gist",
                        style = MaterialTheme.typography.labelSmall,
                        color = marketColors.subtleText
                    )
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // SECTION 1: Account & Appearance
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                    border = BorderStroke(1.dp, marketColors.cardBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                val syncIcon = when {
                                    cloudSyncError != null -> Icons.Rounded.CloudOff
                                    isCloudSynced -> Icons.Rounded.CloudDone
                                    else -> Icons.Rounded.CloudSync
                                }
                                val syncTint = when {
                                    cloudSyncError != null -> MaterialTheme.colorScheme.error
                                    isCloudSynced -> marketColors.gain
                                    else -> marketColors.subtleText
                                }
                                Icon(
                                    imageVector = syncIcon,
                                    contentDescription = null,
                                    tint = syncTint,
                                    modifier = Modifier.size(16.dp)
                                )
                                Column {
                                    Text(
                                        text = if (!userEmail.isNullOrBlank()) userEmail else "Local Device Profile",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = when {
                                            cloudSyncError != null -> "Firestore paused: $cloudSyncError"
                                            isCloudSynced -> "Firestore real-time sync active"
                                            currentUserId != null -> "Connecting Firestore…"
                                            else -> "Sign in to enable Firestore sync"
                                        },
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                        color = if (cloudSyncError != null) MaterialTheme.colorScheme.error else marketColors.subtleText,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }

                        HorizontalDivider(color = marketColors.cardBorder.copy(alpha = 0.5f))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = if (isDarkTheme) Icons.Rounded.DarkMode else Icons.Rounded.LightMode,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = "Dark Theme",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                            Switch(
                                checked = isDarkTheme,
                                onCheckedChange = { onToggleTheme() },
                                modifier = Modifier.testTag("settings_dark_theme_switch")
                            )
                        }
                    }
                }

                // SECTION 2: GitHub Gist Sync & Cross-Account Restore
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                    border = BorderStroke(1.dp, marketColors.cardBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "GitHub Gist Sync",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Exports your Firestore portfolio, watchlist, saved & built-in screeners, price alerts, chart indicators, and app settings to a private GitHub Gist for restoring across accounts.",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                            color = marketColors.subtleText
                        )

                        OutlinedTextField(
                            value = tokenInput,
                            onValueChange = { tokenInput = it },
                            label = { Text("GitHub Personal Access Token", fontSize = 11.5.sp) },
                            placeholder = { Text("ghp_... or github_pat_... (gist scope)", fontSize = 11.sp) },
                            singleLine = true,
                            enabled = !isBusy,
                            visualTransformation = if (showToken) VisualTransformation.None else PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Password,
                                autoCorrectEnabled = false
                            ),
                            trailingIcon = {
                                IconButton(onClick = { showToken = !showToken }) {
                                    Icon(
                                        imageVector = if (showToken) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                        contentDescription = if (showToken) "Hide token" else "Show token",
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("github_pat_input")
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f)
                            ) {
                                Checkbox(
                                    checked = rememberToken,
                                    enabled = !isBusy,
                                    onCheckedChange = { checked ->
                                        rememberToken = checked
                                        if (!checked && hasStoredToken) {
                                            syncRepository.clearSavedToken()
                                            hasStoredToken = false
                                        }
                                    },
                                    modifier = Modifier.size(24.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Remember token securely",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                                    color = marketColors.subtleText
                                )
                            }
                            if (hasStoredToken) {
                                TextButton(
                                    enabled = !isBusy,
                                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                                    onClick = {
                                        syncRepository.clearSavedToken()
                                        hasStoredToken = false
                                        rememberToken = false
                                        tokenInput = ""
                                        statusIsError = false
                                        statusMessage = "Cleared saved GitHub token from device Keystore."
                                    }
                                ) {
                                    Text(
                                        text = "Clear",
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                        color = MaterialTheme.colorScheme.error
                                    )
                                }
                            }
                        }

                        OutlinedTextField(
                            value = gistIdInput,
                            onValueChange = { gistIdInput = it },
                            label = { Text("GitHub Gist ID or URL", fontSize = 11.5.sp) },
                            placeholder = { Text("Leave blank to create new private Gist", fontSize = 11.sp) },
                            singleLine = true,
                            enabled = !isBusy,
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Uri,
                                autoCorrectEnabled = false
                            ),
                            trailingIcon = if (gistIdInput.isNotBlank()) {
                                {
                                    IconButton(
                                        onClick = {
                                            copyGistTextToClipboard(context, "GitHub Gist ID", gistIdInput.trim())
                                            statusIsError = false
                                            statusMessage = "Copied Gist ID to clipboard."
                                        }
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.ContentCopy,
                                            contentDescription = "Copy Gist ID",
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                            } else {
                                null
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("github_gist_id_input")
                        )

                        Button(
                            onClick = {
                                isExporting = true
                                statusMessage = null
                                scope.launch {
                                    val result = syncRepository.exportToGitHubGist(
                                        rawToken = tokenInput,
                                        gistIdInput = gistIdInput,
                                        userId = currentUserId,
                                        userEmail = userEmail,
                                        rememberToken = rememberToken
                                    )
                                    isExporting = false
                                    result.fold(
                                        onSuccess = { res ->
                                            gistIdInput = res.gistId
                                            lastGistUrl = res.htmlUrl
                                            lastSyncedAtMillis = res.timestampMillis
                                            if (rememberToken) hasStoredToken = true
                                            statusIsError = false
                                            val srcLabel = if (res.dataSource == "firestore") "Firestore + settings" else "local data + settings"
                                            statusMessage = "Synced $srcLabel to Gist ${res.gistId.take(10)}… (${res.portfolioCount} holdings, ${res.watchlistCount} watchlist, ${res.screenersCount} screeners, ${res.priceAlertsCount} alerts)."
                                        },
                                        onFailure = { err ->
                                            statusIsError = true
                                            statusMessage = err.localizedMessage ?: "Failed to sync to GitHub Gist."
                                        }
                                    )
                                }
                            },
                            enabled = !isBusy && tokenInput.isNotBlank(),
                            shape = RoundedCornerShape(9.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 42.dp)
                                .testTag("sync_to_github_button")
                        ) {
                            if (isExporting) {
                                CircularProgressIndicator(
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Syncing to GitHub…", fontSize = 12.5.sp)
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.CloudUpload,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Sync to GitHub", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }

                        OutlinedButton(
                            onClick = {
                                isRestoring = true
                                statusMessage = null
                                scope.launch {
                                    val result = syncRepository.restoreFromGitHubGist(
                                        rawToken = tokenInput.takeIf { it.isNotBlank() },
                                        gistIdInput = gistIdInput,
                                        userId = currentUserId,
                                        rememberToken = rememberToken
                                    )
                                    isRestoring = false
                                    result.fold(
                                        onSuccess = { res ->
                                            gistIdInput = res.gistId
                                            lastGistUrl = res.htmlUrl
                                            lastSyncedAtMillis = res.timestampMillis
                                            if (rememberToken && tokenInput.isNotBlank()) hasStoredToken = true
                                            statusIsError = false
                                            val cloudNote = if (res.syncedToFirestore) " & synced to active Firestore account" else ""
                                            statusMessage = "Restored ${res.portfolioCount} holdings, ${res.watchlistCount} watchlist, ${res.screenersCount} screeners, ${res.priceAlertsCount} alerts & settings$cloudNote."
                                        },
                                        onFailure = { err ->
                                            statusIsError = true
                                            statusMessage = err.localizedMessage ?: "Failed to restore from GitHub Gist."
                                        }
                                    )
                                }
                            },
                            enabled = !isBusy && gistIdInput.isNotBlank(),
                            shape = RoundedCornerShape(9.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 40.dp)
                                .testTag("restore_from_github_button")
                        ) {
                            if (isRestoring) {
                                CircularProgressIndicator(
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Restoring from GitHub…", fontSize = 12.sp)
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.CloudDownload,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Restore from GitHub Gist", fontSize = 12.sp)
                            }
                        }

                        if (lastSyncedAtMillis > 0L) {
                            Text(
                                text = "Last GitHub sync: ${Formatters.formatLastUpdated(lastSyncedAtMillis).removePrefix("Updated ")}",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                color = marketColors.subtleText
                            )
                        }

                        statusMessage?.let { msg ->
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = if (statusIsError) {
                                    MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.6f)
                                } else {
                                    marketColors.gainContainer
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("github_sync_status_banner")
                            ) {
                                Column(
                                    modifier = Modifier.padding(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        text = msg,
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                                        color = if (statusIsError) MaterialTheme.colorScheme.error else marketColors.gain,
                                        fontWeight = FontWeight.Medium
                                    )
                                    val url = lastGistUrl
                                    if (!statusIsError && !url.isNullOrBlank()) {
                                        TextButton(
                                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                                            modifier = Modifier.height(24.dp),
                                            onClick = {
                                                copyGistTextToClipboard(context, "GitHub Gist URL", url)
                                                statusMessage = "Copied Gist URL to clipboard: $url"
                                            }
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.ContentCopy,
                                                contentDescription = null,
                                                modifier = Modifier.size(12.dp)
                                            )
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text("Copy Gist URL for other account", fontSize = 10.sp)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !isBusy,
                onClick = onDismiss,
                modifier = Modifier.testTag("settings_dialog_done_button")
            ) {
                Text("Done")
            }
        },
        dismissButton = onSignOut?.let { signOutAction ->
            {
                TextButton(
                    enabled = !isBusy,
                    onClick = {
                        onDismiss()
                        signOutAction()
                    },
                    modifier = Modifier.testTag("settings_dialog_sign_out_button")
                ) {
                    Text("Sign out", color = MaterialTheme.colorScheme.error)
                }
            }
        }
    )
}

private fun copyGistTextToClipboard(context: Context, label: String, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    cm.setPrimaryClip(ClipData.newPlainText(label, text))
}
