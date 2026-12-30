package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PauseCircleOutline
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.notifications.AlertMonitorSnapshot
import com.example.notifications.AlertMonitorStatus
import com.example.notifications.BackgroundAlertMonitorStore
import com.example.ui.theme.LocalMarketColors
import com.example.ui.theme.TabularPriceStyle

/**
 * Compact live monitoring status card shown at the top of the Alerts / Notification History
 * and Alert Settings dialogs. Displays exact status, active screener & stock count, last
 * successful IST quote timestamp, honest OS/network limitations, optional Realme/Nothing
 * battery optimization guidance, and one-tap Pause/Resume control.
 */
@Composable
fun AlertMonitorStatusBanner(
    snapshot: AlertMonitorSnapshot,
    hasNotificationPermission: Boolean,
    onTogglePause: (Boolean) -> Unit,
    onRequestPermission: () -> Unit,
    modifier: Modifier = Modifier
) {
    val marketColors = LocalMarketColors.current
    val context = LocalContext.current

    val effectiveStatus = when {
        !hasNotificationPermission && snapshot.armedScreenerCount > 0 ->
            AlertMonitorStatus.LIMITED_PERMISSION_DENIED
        else -> snapshot.status
    }

    val (badgeBg, badgeFg, borderColor) = when (effectiveStatus) {
        AlertMonitorStatus.ACTIVE -> Triple(
            marketColors.gainContainer,
            marketColors.gain,
            marketColors.gain.copy(alpha = 0.4f)
        )
        AlertMonitorStatus.OFFLINE_WAITING,
        AlertMonitorStatus.RECONNECTING_BACKOFF -> Triple(
            MaterialTheme.colorScheme.errorContainer,
            MaterialTheme.colorScheme.error,
            MaterialTheme.colorScheme.error.copy(alpha = 0.45f)
        )
        AlertMonitorStatus.DEGRADED_BATTERY_SAVER,
        AlertMonitorStatus.LIMITED_PERMISSION_DENIED,
        AlertMonitorStatus.LIMITED_BACKGROUND_START,
        AlertMonitorStatus.LIMITED_OS_TIMEOUT -> Triple(
            marketColors.signalAmberContainer,
            marketColors.signalAmber,
            marketColors.signalAmber.copy(alpha = 0.45f)
        )
        AlertMonitorStatus.PAUSED_MARKET_CLOSED,
        AlertMonitorStatus.PAUSED_BY_USER,
        AlertMonitorStatus.PAUSED_NO_ALERT_SCREENERS -> Triple(
            MaterialTheme.colorScheme.surfaceVariant,
            marketColors.subtleText,
            marketColors.cardBorder
        )
    }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = badgeBg.copy(alpha = 0.35f),
        border = BorderStroke(1.dp, borderColor),
        modifier = modifier
            .fillMaxWidth()
            .testTag("alert_monitor_status_banner")
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = badgeBg
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(badgeFg)
                        )
                        Text(
                            text = effectiveStatus.shortLabel,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            color = badgeFg,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                if (snapshot.armedScreenerCount > 0) {
                    OutlinedButton(
                        onClick = { onTogglePause(!snapshot.isPausedByUser) },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                        border = BorderStroke(1.dp, borderColor),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
                        modifier = Modifier.testTag("alert_monitor_pause_resume_button")
                    ) {
                        Icon(
                            imageVector = if (snapshot.isPausedByUser) Icons.Rounded.PlayArrow else Icons.Rounded.PauseCircleOutline,
                            contentDescription = if (snapshot.isPausedByUser) "Resume monitoring" else "Pause monitoring",
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = if (snapshot.isPausedByUser) " Resume" else " Pause",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val scrLabel = if (snapshot.armedScreenerCount == 1) "1 screener" else "${snapshot.armedScreenerCount} screeners"
                val stockLabel = if (snapshot.eligibleSymbolCount == 1) "1 stock" else "${snapshot.eligibleSymbolCount} stocks"
                Text(
                    text = "$scrLabel • $stockLabel eligible",
                    style = TabularPriceStyle.copy(
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (effectiveStatus == AlertMonitorStatus.ACTIVE ||
                    effectiveStatus == AlertMonitorStatus.DEGRADED_BATTERY_SAVER
                ) {
                    Text(
                        text = "${snapshot.currentCadenceSeconds}s/${snapshot.technicalCadenceSeconds}s",
                        style = TabularPriceStyle.copy(
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold
                        ),
                        color = badgeFg
                    )
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Schedule,
                    contentDescription = null,
                    tint = marketColors.subtleText,
                    modifier = Modifier.size(12.dp)
                )
                Text(
                    text = "Last data: ${BackgroundAlertMonitorStore.formatIstTime(snapshot.lastSuccessfulFetchMillis)}",
                    style = TabularPriceStyle.copy(fontSize = 10.sp),
                    color = marketColors.subtleText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            val note = when {
                !hasNotificationPermission ->
                    "Notifications are off. Grant permission for instant screener, price, volume & technical alerts."
                !snapshot.limitationReason.isNullOrBlank() ->
                    snapshot.limitationReason
                snapshot.armedScreenerCount == 0 ->
                    "Turn Alert mode ON for any Stock Screener to start background monitoring."
                else ->
                    "Alerts only fire for stocks inside screeners with Alert mode ON (10s screen-on, 30s screen-off)."
            }
            AnimatedVisibility(visible = note.isNotBlank()) {
                Row(
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    if (effectiveStatus != AlertMonitorStatus.ACTIVE &&
                        effectiveStatus != AlertMonitorStatus.PAUSED_MARKET_CLOSED &&
                        effectiveStatus != AlertMonitorStatus.PAUSED_NO_ALERT_SCREENERS
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.WarningAmber,
                            contentDescription = null,
                            tint = badgeFg,
                            modifier = Modifier
                                .padding(top = 1.dp)
                                .size(13.dp)
                        )
                    }
                    Text(
                        text = note,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (!hasNotificationPermission && snapshot.armedScreenerCount > 0) {
                TextButton(
                    onClick = onRequestPermission,
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                    modifier = Modifier.testTag("alert_monitor_grant_permission_button")
                ) {
                    Text(
                        text = "Grant Notification Permission",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            // Helpful Play-compliant shortcut for Realme UI (Android 13) & Nothing OS (Android 14)
            if (snapshot.isBatteryOptimized && snapshot.armedScreenerCount > 0) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.7f),
                    border = BorderStroke(1.dp, marketColors.cardBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.WarningAmber,
                                contentDescription = null,
                                tint = marketColors.signalAmber,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = "Battery optimization is ON (may delay screen-off alerts)",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        TextButton(
                            onClick = { BackgroundAlertMonitorStore.openBatterySettings(context) },
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                            modifier = Modifier.testTag("alert_monitor_battery_settings_button")
                        ) {
                            Text(
                                text = "Settings",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }
    }
}
