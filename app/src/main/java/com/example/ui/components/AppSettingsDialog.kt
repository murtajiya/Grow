package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.remote.broker.BrokerConnectionState
import com.example.data.remote.broker.BrokerFeedConfig
import com.example.data.remote.broker.BrokerFeedStatus
import com.example.data.remote.broker.BrokerProvider
import com.example.ui.theme.LocalMarketColors

@Composable
fun AppSettingsDialog(
    userEmail: String?,
    isCloudSynced: Boolean,
    cloudSyncError: String?,
    isDarkTheme: Boolean,
    onToggleTheme: () -> Unit,
    onSignOut: (() -> Unit)?,
    onDismiss: () -> Unit,
    brokerConfig: BrokerFeedConfig = BrokerFeedConfig(),
    brokerStatus: BrokerFeedStatus = BrokerFeedStatus(),
    onSaveBrokerConfig: ((BrokerFeedConfig) -> Unit)? = null,
    onClearBrokerConfig: (() -> Unit)? = null,
    liveBackgroundSyncEnabled: Boolean = false,
    onToggleLiveBackgroundSync: ((Boolean) -> Unit)? = null
) {
    val marketColors = LocalMarketColors.current
    var selectedProvider by remember(brokerConfig.provider) {
        mutableStateOf(
            if (brokerConfig.provider == BrokerProvider.NONE) BrokerProvider.DHAN else brokerConfig.provider
        )
    }
    var brokerEnabled by remember(brokerConfig.enabled) { mutableStateOf(brokerConfig.enabled) }
    var clientId by remember(brokerConfig.clientId) { mutableStateOf(brokerConfig.clientId) }
    var accessToken by remember(brokerConfig.accessToken) { mutableStateOf(brokerConfig.accessToken) }
    var apiKey by remember(brokerConfig.apiKey) { mutableStateOf(brokerConfig.apiKey) }
    var showToken by remember { mutableStateOf(false) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp,
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .heightIn(max = 680.dp)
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
                    // Appearance toggle
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                        border = BorderStroke(1.dp, marketColors.cardBorder),
                        modifier = Modifier.fillMaxWidth()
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
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = if (isDarkTheme) Icons.Rounded.DarkMode else Icons.Rounded.LightMode,
                                    contentDescription = "Theme mode",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Column {
                                    Text(
                                        text = "Dark Theme",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = if (isDarkTheme) "Dark mode active" else "Light mode active",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = marketColors.subtleText
                                    )
                                }
                            }
                            Switch(
                                checked = isDarkTheme,
                                onCheckedChange = { onToggleTheme() },
                                modifier = Modifier.testTag("settings_dark_theme_switch")
                            )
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
                                                "Adaptive foreground service active during market hours"
                                            } else {
                                                "Off by default • Alerts run via 15m battery-safe checks"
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

                    // Optional Broker Live WebSocket Feed (Sub-Second Tick Mode)
                    if (onSaveBrokerConfig != null) {
                        val statusColor = when (brokerStatus.state) {
                            BrokerConnectionState.CONNECTED -> marketColors.gain
                            BrokerConnectionState.CONNECTING, BrokerConnectionState.RECONNECTING -> MaterialTheme.colorScheme.primary
                            BrokerConnectionState.ERROR -> MaterialTheme.colorScheme.error
                            BrokerConnectionState.FALLBACK_ACTIVE, BrokerConnectionState.DISABLED -> marketColors.subtleText
                        }
                        val statusLabel = when (brokerStatus.state) {
                            BrokerConnectionState.CONNECTED -> "LIVE (${brokerStatus.subscribedCount})"
                            BrokerConnectionState.CONNECTING -> "CONNECTING"
                            BrokerConnectionState.RECONNECTING -> "RECONNECTING"
                            BrokerConnectionState.FALLBACK_ACTIVE -> "FAST LANE FALLBACK"
                            BrokerConnectionState.ERROR -> "FALLBACK"
                            BrokerConnectionState.DISABLED -> "OFF"
                        }

                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                            border = BorderStroke(1.dp, marketColors.cardBorder),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("settings_broker_feed_card")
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
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Bolt,
                                            contentDescription = "Broker live feed",
                                            tint = statusColor,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Column {
                                            Text(
                                                text = "Broker Live Feed (Sub-Second)",
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                            Text(
                                                text = "$statusLabel · ${brokerStatus.message}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = statusColor
                                            )
                                        }
                                    }
                                    Switch(
                                        checked = brokerEnabled,
                                        onCheckedChange = { checked ->
                                            brokerEnabled = checked
                                            val updated = BrokerFeedConfig(
                                                provider = selectedProvider,
                                                enabled = checked,
                                                clientId = clientId,
                                                accessToken = accessToken,
                                                apiKey = apiKey
                                            )
                                            if (!checked || updated.hasCredentials) {
                                                onSaveBrokerConfig(updated)
                                            }
                                        },
                                        modifier = Modifier.testTag("settings_broker_feed_switch")
                                    )
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    listOf(
                                        BrokerProvider.DHAN,
                                        BrokerProvider.ANGEL_ONE,
                                        BrokerProvider.ZERODHA
                                    ).forEach { provider ->
                                        FilterChip(
                                            selected = selectedProvider == provider,
                                            onClick = { selectedProvider = provider },
                                            label = {
                                                Text(
                                                    text = provider.displayName,
                                                    style = MaterialTheme.typography.labelSmall
                                                )
                                            },
                                            modifier = Modifier.testTag(
                                                "settings_broker_${provider.name.lowercase()}"
                                            )
                                        )
                                    }
                                }

                                OutlinedTextField(
                                    value = clientId,
                                    onValueChange = { clientId = it },
                                    label = { Text(selectedProvider.clientIdLabel) },
                                    singleLine = true,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("settings_broker_client_id_input")
                                )

                                OutlinedTextField(
                                    value = accessToken,
                                    onValueChange = { accessToken = it },
                                    label = { Text(selectedProvider.tokenLabel) },
                                    singleLine = true,
                                    visualTransformation = if (showToken) {
                                        VisualTransformation.None
                                    } else {
                                        PasswordVisualTransformation()
                                    },
                                    trailingIcon = {
                                        IconButton(
                                            onClick = { showToken = !showToken },
                                            modifier = Modifier.testTag("settings_broker_toggle_token_visibility")
                                        ) {
                                            Icon(
                                                imageVector = if (showToken) {
                                                    Icons.Rounded.VisibilityOff
                                                } else {
                                                    Icons.Rounded.Visibility
                                                },
                                                contentDescription = if (showToken) "Hide token" else "Show token"
                                            )
                                        }
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("settings_broker_token_input")
                                )

                                if (selectedProvider.requiresApiKey) {
                                    OutlinedTextField(
                                        value = apiKey,
                                        onValueChange = { apiKey = it },
                                        label = { Text("SmartAPI API Key") },
                                        singleLine = true,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("settings_broker_api_key_input")
                                    )
                                }

                                Text(
                                    text = "Optional: paste your personal broker token for sub-second WebSocket ticks. Stored encrypted on this device only; automatically falls back to Fast Lane / NSE batch feed when off or disconnected.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = marketColors.subtleText
                                )

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    val candidate = BrokerFeedConfig(
                                        provider = selectedProvider,
                                        enabled = true,
                                        clientId = clientId,
                                        accessToken = accessToken,
                                        apiKey = apiKey
                                    )
                                    Button(
                                        onClick = {
                                            brokerEnabled = true
                                            onSaveBrokerConfig(candidate)
                                        },
                                        enabled = candidate.hasCredentials,
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("settings_broker_save_button")
                                    ) {
                                        Text("Save & Connect")
                                    }
                                    if (onClearBrokerConfig != null && (clientId.isNotBlank() || accessToken.isNotBlank() || apiKey.isNotBlank())) {
                                        TextButton(
                                            onClick = {
                                                brokerEnabled = false
                                                clientId = ""
                                                accessToken = ""
                                                apiKey = ""
                                                onClearBrokerConfig()
                                            },
                                            modifier = Modifier.testTag("settings_broker_clear_button")
                                        ) {
                                            Text("Clear")
                                        }
                                    }
                                }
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
                            }
                            if (!cloudSyncError.isNullOrBlank()) {
                                Text(
                                    text = cloudSyncError,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.error
                                )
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
                    horizontalArrangement = Arrangement.End
                ) {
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
}
