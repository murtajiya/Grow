package com.example.ui.components

import android.net.Uri
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CandlestickChart
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.PauseCircleOutline
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import android.view.ViewGroup
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.GrowApplication
import com.example.chartink.AtlasLiveAlertStore
import com.example.chartink.ChartinkAtlasWebViewHost
import com.example.chartink.ChartinkConnState
import com.example.chartink.Config
import com.example.ui.theme.LocalMarketColors

const val OFFICIAL_CHARTINK_ATLAS_URL = Config.HOME_URL

/**
 * Embedded Chartink Atlas Dashboard (#488230) view powered by the Chartink WebView host,
 * market-hours partial refresh controller, NSE calendar, page timestamp parser, and network monitor.
 *
 * Pre-mounted behind [NavHost] after initial startup so switching to Chartink opens instantly
 * while preserving login cookies, filters, screeners, and scroll position across tab switches.
 */
@Composable
fun OfficialChartinkAtlasView(
    isVisible: Boolean,
    onOpenStockChart: (String) -> Unit = {},
    dataSaverEnabled: Boolean = true,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val marketColors = LocalMarketColors.current

    var pendingFileCallback by remember { mutableStateOf<ValueCallback<Array<Uri>>?>(null) }
    val fileChooserLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val parsed = WebChromeClient.FileChooserParams.parseResult(result.resultCode, result.data)
        pendingFileCallback?.onReceiveValue(parsed)
        pendingFileCallback = null
    }

    val latestOpenStockChart = androidx.compose.runtime.rememberUpdatedState(onOpenStockChart)

    val appInstance = remember(context) { GrowApplication.from(context) }
    val host = remember(context, appInstance) {
        val fileChooserHandler: (android.content.Intent, ValueCallback<Array<Uri>>) -> Boolean = { intent, callback ->
            pendingFileCallback?.onReceiveValue(null)
            pendingFileCallback = callback
            try {
                fileChooserLauncher.launch(intent)
                true
            } catch (_: Exception) {
                pendingFileCallback = null
                callback.onReceiveValue(null)
                false
            }
        }
        val stockChartHandler: (String) -> Unit = { ticker -> latestOpenStockChart.value(ticker) }
        appInstance?.getOrCreateChartinkHost(
            activityContext = context,
            onLaunchFileChooser = fileChooserHandler,
            onOpenStockChart = stockChartHandler
        ) ?: ChartinkAtlasWebViewHost(
            initialContext = context,
            onLaunchFileChooser = fileChooserHandler,
            onOpenStockChart = stockChartHandler
        )
    }

    val uiState by host.uiState.collectAsStateWithLifecycle()
    val atlasState by AtlasLiveAlertStore.state.collectAsStateWithLifecycle()
    var showAtlasAlertsDialog by remember { mutableStateOf(false) }

    LaunchedEffect(isVisible) {
        host.setTabVisible(isVisible)
    }

    LaunchedEffect(host, dataSaverEnabled) {
        if (dataSaverEnabled) {
            host.setAutoRefreshIntervalSec(60)
        } else {
            host.setAutoRefreshIntervalSec(Config.DEFAULT_REFRESH_INTERVAL_SEC)
        }
    }

    DisposableEffect(lifecycleOwner, host, appInstance) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> host.onActivityStart()
                Lifecycle.Event.ON_RESUME -> host.onActivityResume()
                Lifecycle.Event.ON_PAUSE -> host.onActivityPause()
                Lifecycle.Event.ON_STOP -> host.onActivityStop()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            pendingFileCallback?.onReceiveValue(null)
            pendingFileCallback = null
            if (appInstance != null) {
                appInstance.destroyChartinkHost()
            } else {
                host.destroy()
            }
        }
    }

    BackHandler(enabled = isVisible && uiState.canGoBack) {
        host.goBack()
    }

    val statusColor = when (uiState.connState) {
        ChartinkConnState.CONNECTED -> marketColors.gain
        ChartinkConnState.REFRESHING -> MaterialTheme.colorScheme.primary
        ChartinkConnState.OFFLINE, ChartinkConnState.UNREACHABLE -> marketColors.loss
        ChartinkConnState.DELAYED -> Color(0xFFD97706)
    }

    val infiniteTransition = rememberInfiniteTransition(label = "chartink_refresh_spin")
    val spinDegrees by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 900, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "chartink_refresh_rotation"
    )
    val isSpinning = uiState.connState == ChartinkConnState.REFRESHING

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .testTag("chartink_atlas_screen")
    ) {
        // Compact status + navigation bar (Back, Forward, Home, Honest Status, Manual Refresh)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(44.dp)
                .background(MaterialTheme.colorScheme.surface)
                .padding(horizontal = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = { host.goBack() },
                enabled = uiState.canGoBack,
                modifier = Modifier
                    .size(44.dp)
                    .testTag("chartink_back_btn")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Back",
                    modifier = Modifier.size(19.dp)
                )
            }

            IconButton(
                onClick = { host.goForward() },
                enabled = uiState.canGoForward,
                modifier = Modifier
                    .size(44.dp)
                    .testTag("chartink_forward_btn")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                    contentDescription = "Forward",
                    modifier = Modifier.size(19.dp)
                )
            }

            IconButton(
                onClick = { host.goHome() },
                modifier = Modifier
                    .size(44.dp)
                    .testTag("chartink_home_btn")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Home,
                    contentDescription = "Chartink Atlas Home",
                    modifier = Modifier.size(19.dp)
                )
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 4.dp),
                verticalArrangement = Arrangement.Center
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(statusColor)
                    )
                    Text(
                        text = uiState.connState.label,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        color = statusColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag("chartink_conn_status")
                    )
                }

                if (uiState.statusDetail.isNotEmpty()) {
                    Text(
                        text = uiState.statusDetail,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag("chartink_atlas_last_updated")
                    )
                }
            }

            // Compact toggle to intercept Chartink stock link clicks directly into native Grow Chart
            val interceptOn = uiState.interceptStockLinks
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = if (interceptOn) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceVariant
                },
                onClick = { host.setInterceptStockLinks(!interceptOn) },
                modifier = Modifier
                    .padding(end = 4.dp)
                    .testTag("chartink_intercept_toggle_pill")
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 5.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CandlestickChart,
                        contentDescription = if (interceptOn) {
                            "Stock link tap opens Grow Chart (Enabled)"
                        } else {
                            "Stock link tap opens Grow Chart (Disabled)"
                        },
                        tint = if (interceptOn) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.size(13.dp)
                    )
                    Text(
                        text = if (interceptOn) "Tap→Chart" else "Chart ↗",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        color = if (interceptOn) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 1
                    )
                }
            }

            // Compact Atlas Live Alerts bell button (per-widget mute & background alert controls)
            IconButton(
                onClick = { showAtlasAlertsDialog = true },
                modifier = Modifier
                    .size(34.dp)
                    .testTag("chartink_atlas_alerts_btn")
            ) {
                Icon(
                    imageVector = if (uiState.liveAlertsEnabled) {
                        Icons.Rounded.NotificationsActive
                    } else {
                        Icons.Rounded.NotificationsOff
                    },
                    contentDescription = "Atlas Live Alerts settings",
                    tint = if (uiState.liveAlertsEnabled) {
                        marketColors.signalAmber
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.size(18.dp)
                )
            }

            var showAutoMenu by remember { mutableStateOf(false) }
            Box {
                val isAutoOn = uiState.autoRefreshEnabled
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = if (isAutoOn) {
                        marketColors.gainContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant
                    },
                    onClick = { showAutoMenu = true },
                    modifier = Modifier.testTag("chartink_auto_refresh_pill")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                    ) {
                        Icon(
                            imageVector = if (isAutoOn) Icons.Rounded.Bolt else Icons.Rounded.PauseCircleOutline,
                            contentDescription = "Chartink auto-refresh speed",
                            tint = if (isAutoOn) marketColors.gain else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = if (isAutoOn) Config.formatIntervalLabel(uiState.autoRefreshIntervalSec) else "Off",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            color = if (isAutoOn) marketColors.gain else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                    }
                }

                DropdownMenu(
                    expanded = showAutoMenu,
                    onDismissRequest = { showAutoMenu = false }
                ) {
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = "Off",
                                fontWeight = if (!uiState.autoRefreshEnabled) FontWeight.Bold else FontWeight.Normal
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = if (!uiState.autoRefreshEnabled) Icons.Rounded.Check else Icons.Rounded.PauseCircleOutline,
                                contentDescription = null,
                                tint = if (!uiState.autoRefreshEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        onClick = {
                            showAutoMenu = false
                            host.setAutoRefreshEnabled(false)
                        },
                        modifier = Modifier.testTag("chartink_auto_interval_off")
                    )
                    Config.AUTO_REFRESH_INTERVALS_SEC.forEach { sec ->
                        val selected = uiState.autoRefreshEnabled && uiState.autoRefreshIntervalSec == sec
                        val label = Config.formatIntervalLabel(sec)
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = when (sec) {
                                        5 -> "5s (Fast Real-Time)"
                                        10 -> "10s (Balanced)"
                                        15 -> "15s"
                                        30 -> "30s"
                                        60 -> "1m"
                                        else -> label
                                    },
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = if (selected) Icons.Rounded.Check else Icons.Rounded.Bolt,
                                    contentDescription = null,
                                    tint = if (selected) marketColors.gain else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(16.dp)
                                )
                            },
                            onClick = {
                                showAutoMenu = false
                                host.setAutoRefreshIntervalSec(sec)
                            },
                            modifier = Modifier.testTag("chartink_auto_interval_${label}")
                        )
                    }
                    HorizontalDivider()
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = if (uiState.autoRefreshEnabled) "Pause Auto-Refresh" else "Resume Auto-Refresh"
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = if (uiState.autoRefreshEnabled) Icons.Rounded.PauseCircleOutline else Icons.Rounded.PlayArrow,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        onClick = {
                            showAutoMenu = false
                            host.setAutoRefreshEnabled(!uiState.autoRefreshEnabled)
                        },
                        modifier = Modifier.testTag("chartink_auto_toggle_item")
                    )
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = if (uiState.runOutsideMarketHours) "24/7 Refresh: ON" else "Market Hours (09:00–15:30 IST)",
                                maxLines = 1
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = if (uiState.runOutsideMarketHours) Icons.Rounded.Check else Icons.Rounded.Schedule,
                                contentDescription = null,
                                tint = if (uiState.runOutsideMarketHours) marketColors.gain else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        onClick = {
                            showAutoMenu = false
                            host.setRunOutsideMarketHours(!uiState.runOutsideMarketHours)
                        },
                        modifier = Modifier.testTag("chartink_auto_after_hours_item")
                    )
                }
            }

            IconButton(
                onClick = { host.manualRefresh() },
                modifier = Modifier
                    .size(44.dp)
                    .testTag("chartink_refresh_btn")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = "Refresh Chartink",
                    tint = if (isSpinning) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier
                        .size(20.dp)
                        .rotate(if (isSpinning) spinDegrees else 0f)
                )
            }
        }

        HorizontalDivider(
            thickness = 0.5.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
        )

        // WebView container + slim progress bar + offline/error overlay
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            AndroidView(
                factory = {
                    (host.container.parent as? ViewGroup)?.removeView(host.container)
                    host.container
                },
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("chartink_atlas_webview")
            )

            if (uiState.pageLoading && uiState.loadProgress in 1..99 && uiState.loadError == null) {
                LinearProgressIndicator(
                    progress = { uiState.loadProgress / 100f },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.5.dp)
                        .align(Alignment.TopCenter),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = Color.Transparent
                )
            } else if (uiState.pageLoading && uiState.loadProgress == 0 && uiState.loadError == null) {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.5.dp)
                        .align(Alignment.TopCenter),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = Color.Transparent
                )
            }

            val err = uiState.loadError
            if (err != null) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.background)
                        .padding(32.dp)
                        .testTag("chartink_error_overlay"),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.WifiOff,
                            contentDescription = null,
                            tint = marketColors.loss,
                            modifier = Modifier.size(36.dp)
                        )
                        Text(
                            text = "Can't load Chartink",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center
                        )
                        Text(
                            text = err,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Button(
                                onClick = { host.retry() },
                                modifier = Modifier.testTag("chartink_retry_btn")
                            ) {
                                Text("Retry")
                            }
                            androidx.compose.material3.OutlinedButton(
                                onClick = {
                                    runCatching {
                                        val targetUrl = uiState.currentUrl.ifBlank { OFFICIAL_CHARTINK_ATLAS_URL }
                                        context.startActivity(
                                            android.content.Intent(
                                                android.content.Intent.ACTION_VIEW,
                                                Uri.parse(targetUrl)
                                            )
                                        )
                                    }
                                },
                                modifier = Modifier.testTag("chartink_open_browser_btn")
                            ) {
                                Text("Open in Browser")
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAtlasAlertsDialog) {
        AlertDialog(
            onDismissRequest = { showAtlasAlertsDialog = false },
            title = {
                Text(
                    text = "Atlas Live Alerts",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Live Background Alerts",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Monitors Atlas widgets during 09:00–15:30 IST even on other tabs",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = uiState.liveAlertsEnabled,
                            onCheckedChange = { enabled -> host.setLiveAlertsEnabled(enabled) },
                            modifier = Modifier.testTag("atlas_live_alerts_master_switch")
                        )
                    }

                    HorizontalDivider()

                    if (atlasState.discoveredWidgets.isEmpty()) {
                        Text(
                            text = "Widgets will appear here once the Atlas dashboard tables load. New live symbols trigger Grow bell alerts and sound automatically.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        Text(
                            text = "Per-Widget Alert Controls (${atlasState.symbolsInOrder.size} live symbols)",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            atlasState.discoveredWidgets.forEach { widgetName ->
                                val isMuted = widgetName in atlasState.mutedWidgets
                                val count = atlasState.symbolsByWidget[widgetName]?.size ?: 0
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = widgetName,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = if (isMuted) "$count stocks • Muted" else "$count stocks • Alerts active",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (isMuted) {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            } else {
                                                marketColors.gain
                                            }
                                        )
                                    }
                                    IconButton(
                                        onClick = { host.toggleWidgetMute(widgetName) },
                                        modifier = Modifier.testTag("atlas_widget_mute_$widgetName")
                                    ) {
                                        Icon(
                                            imageVector = if (isMuted) {
                                                Icons.Rounded.NotificationsOff
                                            } else {
                                                Icons.Rounded.NotificationsActive
                                            },
                                            contentDescription = if (isMuted) {
                                                "Unmute $widgetName alerts"
                                            } else {
                                                "Mute $widgetName alerts"
                                            },
                                            tint = if (isMuted) {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            } else {
                                                marketColors.signalAmber
                                            },
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { showAtlasAlertsDialog = false },
                    modifier = Modifier.testTag("atlas_alerts_dialog_done")
                ) {
                    Text("Done")
                }
            }
        )
    }
}
