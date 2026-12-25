package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.Stock
import com.example.ui.components.Formatters
import com.example.ui.components.FundamentalScoreCard
import com.example.ui.components.GrowwLiveChartView
import com.example.ui.components.NewsSentimentGaugeCard
import com.example.ui.components.StockAiAnalysisCard
import com.example.ui.components.TradingViewTechnicalRatingCard
import com.example.ui.theme.AccentCyan
import com.example.ui.theme.AccentGold
import com.example.ui.theme.BackgroundDark
import com.example.ui.theme.BearishRed
import com.example.ui.theme.BullishGreen
import com.example.ui.theme.LocalMarketColors
import com.example.ui.theme.SurfaceBorder
import com.example.ui.theme.SurfaceDark
import com.example.ui.theme.SurfaceVariantDark
import com.example.ui.theme.TabularPriceStyle
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.viewmodel.ChartinkViewModel
import java.util.Locale

/**
 * Unified Groww-style interactive live stock chart detail screen triggered whenever a user clicks
 * any stock symbol across Chartink WebView, Pro Terminal, Grow Screener, Portfolio, or Watchlist.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChartinkStockDetailScreen(
    stock: Stock,
    viewModel: ChartinkViewModel,
    onBack: () -> Unit,
    isPinnedOverride: Boolean? = null,
    onToggleWatchlistOverride: ((String) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onBack)

    val candles by viewModel.candles.collectAsStateWithLifecycle()
    val selectedTimeframe by viewModel.selectedTimeframe.collectAsStateWithLifecycle()
    val activeOverlays by viewModel.activeOverlays.collectAsStateWithLifecycle()
    val activeDrawingTool by viewModel.activeDrawingTool.collectAsStateWithLifecycle()
    val annotationsMap by viewModel.chartAnnotations.collectAsStateWithLifecycle()
    val isLoadingCandles by viewModel.isLoadingCandles.collectAsStateWithLifecycle()
    val candlesError by viewModel.candlesError.collectAsStateWithLifecycle()
    val watchlistSymbols by viewModel.watchlistSymbols.collectAsStateWithLifecycle()
    val allAlerts by viewModel.alerts.collectAsStateWithLifecycle()
    val newsSentimentState by viewModel.newsSentimentState.collectAsStateWithLifecycle()
    val selectedStockAiState by viewModel.selectedStockAiState.collectAsStateWithLifecycle()
    val isRefreshingDetail by viewModel.isRefreshingStockDetail.collectAsStateWithLifecycle()
    val detailLastUpdatedMillis by viewModel.stockDetailLastUpdatedMillis.collectAsStateWithLifecycle()
    val telemetry by viewModel.marketDataTelemetry.collectAsStateWithLifecycle()

    val isWatchlisted = isPinnedOverride ?: watchlistSymbols.contains(stock.symbol.uppercase())
    val stockAlerts = remember(allAlerts, stock.symbol) {
        allAlerts.filter { it.symbol.equals(stock.symbol, ignoreCase = true) }
    }
    val activeKey = viewModel.annotationKey(stock.symbol, selectedTimeframe)
    val annotations = annotationsMap[activeKey].orEmpty()

    var showCreateAlertDialog by remember { mutableStateOf(false) }
    var alertPriceInput by remember(stock.symbol, stock.price) {
        mutableStateOf(String.format(Locale.US, "%.2f", stock.price.takeIf { it > 0 } ?: 100.0))
    }
    var alertIsAbove by remember { mutableStateOf(true) }
    var alertNoteInput by remember { mutableStateOf("Breakout / Target watch") }

    if (showCreateAlertDialog) {
        AlertDialog(
            onDismissRequest = { showCreateAlertDialog = false },
            title = { Text("Price Alert • ${stock.symbol}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = alertIsAbove,
                            onClick = { alertIsAbove = true },
                            label = { Text("Crosses Above ≥") }
                        )
                        FilterChip(
                            selected = !alertIsAbove,
                            onClick = { alertIsAbove = false },
                            label = { Text("Crosses Below ≤") }
                        )
                    }
                    OutlinedTextField(
                        value = alertPriceInput,
                        onValueChange = { alertPriceInput = it },
                        label = { Text("Trigger Price (₹)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = alertNoteInput,
                        onValueChange = { alertNoteInput = it },
                        label = { Text("Note") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val target = alertPriceInput.toDoubleOrNull()
                        if (target != null && target > 0.0) {
                            viewModel.addAlert(
                                symbol = stock.symbol,
                                price = target,
                                isAbove = alertIsAbove,
                                note = alertNoteInput.ifBlank { "Target alert" }
                            )
                            showCreateAlertDialog = false
                        }
                    }
                ) {
                    Text("Set Alert")
                }
            },
            dismissButton = {
                TextButton(onClick = { showCreateAlertDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    val marketColors = LocalMarketColors.current
    val isPositive = stock.changePercent >= 0.0
    val changeColor = if (isPositive) BullishGreen else BearishRed

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(BackgroundDark)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        // Ultra-compact Stock Header Bar
        Surface(
            color = SurfaceDark,
            border = BorderStroke(0.5.dp, SurfaceBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier
                        .size(40.dp)
                        .testTag("detail_back_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Back",
                        tint = TextPrimary
                    )
                }

                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Text(
                            text = stock.symbol,
                            color = TextPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.ExtraBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Surface(
                            shape = RoundedCornerShape(4.dp),
                            color = SurfaceVariantDark
                        ) {
                            Text(
                                text = stock.exchange.ifBlank { "NSE" },
                                color = AccentCyan,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                            )
                        }
                    }
                    val effectiveUpdatedMillis = detailLastUpdatedMillis.takeIf { it > 0L }
                        ?: telemetry.dataTimestampMillis
                    val updatedLabel = Formatters.formatLastUpdated(effectiveUpdatedMillis)
                    Text(
                        text = if (updatedLabel.isNotBlank()) {
                            "${stock.name.ifBlank { stock.symbol }} • $updatedLabel"
                        } else {
                            stock.name.ifBlank { stock.symbol }
                        },
                        color = TextSecondary,
                        fontSize = 10.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag("chartink_detail_last_updated")
                    )
                }

                Column(
                    horizontalAlignment = Alignment.End,
                    modifier = Modifier.padding(end = 4.dp)
                ) {
                    Text(
                        text = if (stock.price > 0.0) {
                            "₹${String.format(Locale.US, "%,.2f", stock.price)}"
                        } else "₹--",
                        style = TabularPriceStyle.copy(fontSize = 14.sp, fontWeight = FontWeight.Bold),
                        color = TextPrimary,
                        maxLines = 1
                    )
                    val sign = if (isPositive) "+" else ""
                    Text(
                        text = "$sign${String.format(Locale.US, "%.2f", stock.changePercent)}%",
                        style = TabularPriceStyle.copy(fontSize = 10.5.sp, fontWeight = FontWeight.Bold),
                        color = changeColor,
                        maxLines = 1
                    )
                }

                IconButton(
                    onClick = { showCreateAlertDialog = true },
                    modifier = Modifier
                        .size(36.dp)
                        .testTag("detail_alert_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.NotificationsActive,
                        contentDescription = "Set Price Alert",
                        tint = if (stockAlerts.isNotEmpty()) AccentGold else TextSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                }

                IconButton(
                    onClick = {
                        if (onToggleWatchlistOverride != null) {
                            onToggleWatchlistOverride(stock.symbol)
                        } else {
                            viewModel.toggleWatchlist(stock.symbol)
                        }
                    },
                    modifier = Modifier
                        .size(36.dp)
                        .testTag("detail_bookmark_button")
                ) {
                    Icon(
                        imageVector = if (isWatchlisted) Icons.Filled.Star else Icons.Outlined.StarOutline,
                        contentDescription = "Toggle Watchlist",
                        tint = if (isWatchlisted) AccentGold else TextSecondary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }

        PullToRefreshBox(
            isRefreshing = isRefreshingDetail,
            onRefresh = { viewModel.refreshSelectedStockDetail() },
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .testTag("chartink_detail_pull_to_refresh")
        ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            // 1. Interactive Groww-Style Live Chart (Candlestick/Line, 1D..5Y, SMA/EMA/VWAP/RSI/MACD, Drawing Tools)
            GrowwLiveChartView(
                stock = stock,
                candles = candles,
                selectedTimeframe = selectedTimeframe,
                activeOverlays = activeOverlays,
                activeDrawingTool = activeDrawingTool,
                annotations = annotations,
                isLoading = isLoadingCandles,
                errorMessage = candlesError,
                onTimeframeChange = { tf -> viewModel.setTimeframe(tf) },
                onToggleOverlay = { overlay -> viewModel.toggleOverlay(overlay) },
                onSelectDrawingTool = { tool -> viewModel.setDrawingTool(tool) },
                onAddAnnotation = { ann -> viewModel.addChartAnnotation(stock.symbol, selectedTimeframe, ann) },
                onUndoAnnotation = { viewModel.undoChartAnnotation(stock.symbol, selectedTimeframe) },
                onClearAnnotations = { viewModel.clearChartAnnotations(stock.symbol, selectedTimeframe) },
                onRetry = { viewModel.setTimeframe(selectedTimeframe) },
                modifier = Modifier.fillMaxWidth()
            )

            // 2. TradingView-style Multi-Timeframe Technical Rating & Oscillators
            TradingViewTechnicalRatingCard(stock = stock)

            // 3. Fundamental Growth & Valuation Score Card (FS)
            stock.fundamentals?.let { fund ->
                FundamentalScoreCard(fundamentals = fund)
            }

            // 4. Live Market News Sentiment Gauge
            NewsSentimentGaugeCard(
                state = newsSentimentState,
                onRefresh = { viewModel.refreshSelectedStockSentiment(forceRefresh = true) },
                containerColor = SurfaceDark,
                borderColor = SurfaceBorder
            )

            // 5. Gemini AI TS & FS Deep Dive
            StockAiAnalysisCard(
                symbol = stock.symbol,
                aiState = selectedStockAiState,
                onAnalyze = { viewModel.analyzeSelectedStockWithAi(stock) },
                containerColor = SurfaceDark,
                borderColor = SurfaceBorder
            )

            // 6. Price Alerts section for this symbol
            Card(
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(containerColor = SurfaceDark),
                border = BorderStroke(1.dp, SurfaceBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Price Alerts (${stockAlerts.size})",
                            color = TextPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "+ Add Alert",
                            color = AccentCyan,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier
                                .clickable { showCreateAlertDialog = true }
                                .padding(horizontal = 6.dp, vertical = 4.dp)
                        )
                    }

                    if (stockAlerts.isEmpty()) {
                        Text(
                            text = "No active price alerts for ${stock.symbol}. Tap + Add Alert to monitor breakouts.",
                            color = marketColors.subtleText,
                            fontSize = 11.sp
                        )
                    } else {
                        stockAlerts.forEachIndexed { idx, alert ->
                            if (idx > 0) {
                                HorizontalDivider(color = SurfaceBorder.copy(alpha = 0.5f))
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "${if (alert.isAbove) "Above ≥" else "Below ≤"} ₹${String.format(Locale.US, "%,.2f", alert.targetPrice)}",
                                        color = if (alert.isAbove) BullishGreen else BearishRed,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    if (alert.note.isNotBlank()) {
                                        Text(
                                            text = alert.note,
                                            color = TextSecondary,
                                            fontSize = 10.sp
                                        )
                                    }
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Switch(
                                        checked = alert.isEnabled,
                                        onCheckedChange = { viewModel.toggleAlert(alert.id) }
                                    )
                                    IconButton(
                                        onClick = { viewModel.deleteAlert(alert.id) },
                                        modifier = Modifier.minimumInteractiveComponentSize()
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.DeleteOutline,
                                            contentDescription = "Delete alert",
                                            tint = BearishRed,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        }
    }
}
