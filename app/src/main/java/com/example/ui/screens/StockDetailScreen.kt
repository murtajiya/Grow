package com.example.ui.screens

import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.repository.TechnicalScoreHub
import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.rounded.BookmarkAdded
import androidx.compose.material.icons.rounded.CloseFullscreen
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.HorizontalRule
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.NotificationsNone
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.Timeline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.text.input.KeyboardType
import com.example.domain.indicator.SupportResistanceEngine
import com.example.domain.indicator.SupportResistanceOverlay
import com.example.domain.indicator.UnifiedScoreEngine
import com.example.ui.components.AnimatedScoreBadgeSurface
import com.example.domain.model.ChartCandleInterval
import com.example.domain.model.ChartDrawingTool
import com.example.domain.model.ChartPeriodTimeframe
import com.example.domain.model.ChartStyle
import com.example.domain.model.IntradayStock
import com.example.domain.model.PortfolioHolding
import com.example.domain.model.PriceAlertType
import com.example.domain.model.ScoreRating
import com.example.notifications.PriceAlertNotifier
import com.example.ui.components.AiFundamentalAnalysisCard
import com.example.ui.components.CreatePriceAlertDialog
import com.example.ui.components.DataFreshnessBadge
import com.example.ui.components.Formatters
import com.example.ui.components.FundamentalScore16PointCard
import com.example.ui.components.InteractiveCandlestickChart
import com.example.ui.components.NewsSentimentGaugeCard
import com.example.ui.components.OtherFinancialMetricsCard
import com.example.ui.components.PeerComparisonCard
import com.example.ui.components.PriceAlertsSectionCard
import com.example.ui.components.ReturnScoreBreakdownCard
import com.example.ui.components.ShareholdingPatternCard
import com.example.ui.components.ShareholdingScoreBreakdownCard
import com.example.ui.components.StockSwotAnalysisCard
import com.example.ui.components.TechnicalScoreBreakdownCard
import com.example.ui.components.VicoTechnicalIndicatorSuite
import com.example.ui.components.formatHoldingPercent
import com.example.ui.components.formatShareholdingDelta
import com.example.ui.components.returnScoreColors
import com.example.ui.components.scoreColors
import com.example.ui.components.shareholdingScoreColors
import com.example.ui.theme.LocalMarketColors
import com.example.ui.theme.TabularPriceStyle
import com.example.ui.viewmodel.StockDetailUiState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StockDetailScreen(
    uiState: StockDetailUiState,
    onBack: () -> Unit,
    onSelectPeriod: (ChartPeriodTimeframe) -> Unit,
    onSelectInterval: (ChartCandleInterval) -> Unit = {},
    onSetChartStyle: (ChartStyle) -> Unit,
    onToggleVwap: () -> Unit,
    onToggleSma20: () -> Unit,
    onToggleSma50: () -> Unit,
    onToggleEma10: () -> Unit = {},
    onToggleEma20: () -> Unit,
    onToggleEma50: () -> Unit,
    onToggleEma200: () -> Unit = {},
    onToggleVolume: () -> Unit,
    onToggleRsi: () -> Unit,
    onToggleMacd: () -> Unit,
    onTogglePivots: () -> Unit = {},
    onTogglePriceAxis: () -> Unit = {},
    onSelectDrawingTool: (ChartDrawingTool) -> Unit,
    onDrawingTap: (Int, Double) -> Unit,
    onUndoDrawing: () -> Unit,
    onClearDrawings: () -> Unit,
    onToggleWatchlist: () -> Unit,
    onCreatePriceAlert: (Double, PriceAlertType) -> Unit = { _, _ -> },
    onTogglePriceAlert: (String) -> Unit = {},
    onRearmPriceAlert: (String) -> Unit = {},
    onDeletePriceAlert: (String) -> Unit = {},
    onClearAlertFeedback: () -> Unit = {},
    onGenerateAiFundamentalAnalysis: () -> Unit = {},
    onGenerateSwot: () -> Unit = {},
    onRefreshSwot: () -> Unit = {},
    onRefreshResearch: () -> Unit = {},
    onRefreshNews: (() -> Unit)? = null,
    onResetChartDefaults: () -> Unit = {},
    onOpenPeerStock: (String) -> Unit = {},
    onEnsureVgTimeframe: (com.example.data.repository.VgTimeframe) -> Unit = {},
    existingHolding: PortfolioHolding? = null,
    onAddToPortfolio: ((IntradayStock, Double, Double) -> Unit)? = null,
    watchlistSymbols: Set<String> = emptySet(),
    onToggleWatchlistSymbol: ((String) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onBack)

    val context = LocalContext.current
    val marketColors = LocalMarketColors.current
    val stock = uiState.stock
    val technicals = uiState.activeTechnicals ?: stock?.technicals
    val displayPrice = stock?.lastPrice ?: uiState.candles.lastOrNull()?.close
    val displayPrev = stock?.previousClose ?: uiState.candles.firstOrNull()?.open ?: displayPrice
    val tickerLabel = stock?.metadata?.ticker ?: "Stock"

    var showAlertDialog by rememberSaveable { mutableStateOf(false) }
    var showPortfolioAlertSheet by rememberSaveable { mutableStateOf(false) }
    var showAddPortfolioDialog by rememberSaveable { mutableStateOf(false) }
    var isChartFullScreen by rememberSaveable { mutableStateOf(false) }
    var showSupportResistance by rememberSaveable("detail_chart_sr_enabled") { mutableStateOf(true) }
    var showOscillatorsPanel by rememberSaveable("detail_chart_oscillators_expanded") { mutableStateOf(false) }
    var showIndicatorsExpanded by rememberSaveable("detail_chart_indicators_expanded") { mutableStateOf(false) }
    var hasNotificationPermission by remember(context) {
        mutableStateOf(PriceAlertNotifier.hasNotificationPermission(context))
    }
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasNotificationPermission = granted || PriceAlertNotifier.hasNotificationPermission(context)
    }

    fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasNotificationPermission) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    val activeAlertsCount = uiState.priceAlerts.count { it.isEnabled && !it.isTriggered }

    if (showPortfolioAlertSheet && existingHolding != null && stock != null) {
        com.example.ui.components.PortfolioAlertConfigSheet(
            symbol = stock.metadata.symbol,
            ticker = tickerLabel,
            companyName = stock.metadata.companyName,
            onDismiss = { showPortfolioAlertSheet = false }
        )
    }

    if (showAlertDialog) {
        CreatePriceAlertDialog(
            ticker = tickerLabel,
            currentPrice = displayPrice ?: 0.0,
            onDismiss = { showAlertDialog = false },
            onConfirm = { targetPrice, alertType ->
                requestNotificationPermissionIfNeeded()
                onCreatePriceAlert(targetPrice, alertType)
                showAlertDialog = false
            }
        )
    }

    if (showAddPortfolioDialog && stock != null && onAddToPortfolio != null) {
        StockDetailAddPortfolioDialog(
            ticker = tickerLabel,
            companyName = stock.metadata.companyName,
            livePrice = displayPrice ?: stock.lastPrice,
            existingHolding = existingHolding,
            onDismiss = { showAddPortfolioDialog = false },
            onConfirm = { qty, avgPrice ->
                onAddToPortfolio(stock, qty, avgPrice)
                showAddPortfolioDialog = false
                runCatching {
                    val action = if (existingHolding != null) "Updated" else "Added"
                    android.widget.Toast.makeText(
                        context.applicationContext,
                        "$action $tickerLabel in Portfolio",
                        android.widget.Toast.LENGTH_SHORT
                    ).show()
                }
            }
        )
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // Extreme compact top header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 36.dp)
                .padding(horizontal = 4.dp, vertical = 0.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f)
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier
                        .size(34.dp)
                        .testTag("detail_back_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Back to screener",
                        modifier = Modifier.size(18.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Text(
                            text = stock?.metadata?.ticker ?: "Chart",
                            style = MaterialTheme.typography.titleSmall.copy(
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (stock != null) {
                            Surface(
                                shape = RoundedCornerShape(4.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant
                            ) {
                                Text(
                                    text = stock.metadata.exchange,
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                                    color = marketColors.subtleText,
                                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                                )
                            }
                        }
                        DataFreshnessBadge(freshness = uiState.freshnessInfo)
                    }
                    if (stock != null) {
                        Text(
                            text = "${stock.metadata.companyName} • ${stock.metadata.sector}",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = marketColors.subtleText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                if (stock != null && onAddToPortfolio != null) {
                    val isInPortfolio = existingHolding != null
                    IconButton(
                        onClick = { showAddPortfolioDialog = true },
                        modifier = Modifier
                            .size(34.dp)
                            .testTag("detail_add_portfolio_button")
                    ) {
                        Icon(
                            imageVector = if (isInPortfolio) Icons.Filled.AccountBalanceWallet else Icons.Outlined.AccountBalanceWallet,
                            contentDescription = if (isInPortfolio) "Edit portfolio holding" else "Add to portfolio",
                            tint = if (isInPortfolio) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                if (existingHolding != null && stock != null) {
                    IconButton(
                        onClick = { showPortfolioAlertSheet = true },
                        modifier = Modifier
                            .size(34.dp)
                            .testTag("detail_portfolio_alert_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.NotificationsActive,
                            contentDescription = "Portfolio entry/exit alerts for $tickerLabel",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                IconButton(
                    onClick = { showAlertDialog = true },
                    modifier = Modifier
                        .size(34.dp)
                        .testTag("detail_alert_button")
                ) {
                    Icon(
                        imageVector = if (activeAlertsCount > 0) Icons.Rounded.NotificationsActive else Icons.Rounded.NotificationsNone,
                        contentDescription = "Set price alert",
                        tint = if (activeAlertsCount > 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(18.dp)
                    )
                }

                IconButton(
                    onClick = onToggleWatchlist,
                    modifier = Modifier
                        .size(34.dp)
                        .testTag("detail_bookmark_button")
                ) {
                    Icon(
                        imageVector = if (uiState.isPinned) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
                        contentDescription = "Toggle watchlist",
                        tint = if (uiState.isPinned) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        if (stock == null && uiState.candles.isEmpty() && uiState.isLoadingChart) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            return
        }

        val priceVal = displayPrice ?: 0.0
        val prevVal = displayPrev ?: priceVal
        val dayDelta = stock?.change ?: (priceVal - prevVal)
        val dayPct = stock?.changePercent ?: if (prevVal != 0.0) (dayDelta / prevVal) * 100.0 else 0.0
        val isPositive = dayDelta >= 0
        val trendColor = if (isPositive) marketColors.gain else marketColors.loss
        val trendBg = if (isPositive) marketColors.gainContainer else marketColors.lossContainer

        val activeSymbol = stock?.metadata?.symbol ?: tickerLabel
        val activeTfLabel = uiState.selectedInterval.label
        val srOverlay by produceState(
            initialValue = SupportResistanceOverlay(),
            activeSymbol,
            activeTfLabel,
            uiState.candles,
            priceVal
        ) {
            value = SupportResistanceEngine.getOrCompute(
                symbol = activeSymbol,
                timeframeLabel = activeTfLabel,
                candles = uiState.candles,
                referencePrice = priceVal.takeIf { it > 0.0 },
                lookbackCount = 110
            )
        }
        val hubScores by TechnicalScoreHub.scores.collectAsStateWithLifecycle()
        val mvgSnapshots by com.example.data.repository.MasterVolumeGainerHub.snapshots.collectAsStateWithLifecycle()
        val mvgSnapshot = remember(mvgSnapshots, activeSymbol) {
            com.example.data.repository.MasterVolumeGainerHub.resolve(mvgSnapshots, activeSymbol)
        }
        LaunchedEffect(activeSymbol, activeTfLabel, uiState.candles, priceVal) {
            if (uiState.candles.size >= 2) {
                TechnicalScoreHub.updateForCandles(
                    symbol = activeSymbol,
                    timeframeLabel = activeTfLabel,
                    candles = uiState.candles,
                    livePrice = priceVal.takeIf { it > 0.0 },
                    includeVwap = uiState.selectedInterval.isIntraday,
                    fallbackRsi = technicals?.rsi14,
                    fallbackMacdBullish = technicals?.isMacdBullish
                )
                val vgTf = com.example.data.repository.VgTimeframe.fromLabel(activeTfLabel)
                if (vgTf != null) {
                    com.example.data.repository.UnifiedVolumeGainerEngine.updateForCandles(
                        symbol = activeSymbol,
                        timeframe = vgTf,
                        candles = uiState.candles,
                        liveVolume = stock?.volume ?: 0L
                    )
                }
                val mvgTf = com.example.domain.indicator.MvgTimeframe.fromLabel(activeTfLabel)
                if (mvgTf != null) {
                    com.example.data.repository.MasterVolumeGainerHub.updateFromCandles(
                        symbol = activeSymbol,
                        timeframe = mvgTf,
                        candles = uiState.candles,
                        cascadeDerived = true
                    )
                }
            }
        }
        val hubMergedSummaries = remember(hubScores, activeSymbol, uiState.multiTimeframeTechnicals) {
            val fromHub = TechnicalScoreHub.getAllTimeframeSummaries(activeSymbol, hubScores)
            if (fromHub.isEmpty()) {
                uiState.multiTimeframeTechnicals
            } else {
                LinkedHashMap<String, com.example.domain.indicator.TimeframeTechnicalSummary>(8).apply {
                    putAll(uiState.multiTimeframeTechnicals)
                    putAll(fromHub)
                }
            }
        }
        val hubTfTs = TechnicalScoreHub.resolve(hubScores, activeSymbol, activeTfLabel)
        val centralizedTfTs = hubTfTs?.summary
            ?: hubMergedSummaries[TechnicalScoreHub.normalizeTimeframe(activeTfLabel)]
            ?: hubMergedSummaries.values.firstOrNull()
        val tsPillScore = hubTfTs?.score ?: centralizedTfTs?.score ?: technicals?.technicalScore
        val tsPillRating = hubTfTs?.scoreRating ?: centralizedTfTs?.rating ?: technicals?.technicalRating
        val tsPillLabel = tsPillRating?.label
        val tsPillTone = when (tsPillRating) {
            ScoreRating.STRONG_BUY, ScoreRating.BUY -> 1
            ScoreRating.STRONG_SELL, ScoreRating.SELL -> -1
            else -> 0
        }

        if (isChartFullScreen) {
            FullScreenCandlestickChartDialog(
                tickerLabel = tickerLabel,
                priceVal = priceVal,
                dayPct = dayPct,
                trendColor = trendColor,
                trendBg = trendBg,
                uiState = uiState,
                technicals = technicals,
                prevVal = prevVal,
                supportResistance = srOverlay,
                showSupportResistance = showSupportResistance,
                onToggleSupportResistance = { showSupportResistance = !showSupportResistance },
                technicalStatusLabel = tsPillLabel,
                technicalStatusScore = tsPillScore,
                technicalStatusTone = tsPillTone,
                onSelectPeriod = onSelectPeriod,
                onSelectInterval = onSelectInterval,
                onDrawingTap = onDrawingTap,
                onTogglePriceAxis = onTogglePriceAxis,
                onDismiss = { isChartFullScreen = false }
            )
        }

        PullToRefreshBox(
            isRefreshing = uiState.isLoadingFinancials,
            onRefresh = onRefreshResearch,
            modifier = Modifier
                .fillMaxSize()
                .testTag("detail_refresh_fundamentals_pull")
        ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Column(modifier = Modifier.widthIn(max = 820.dp).fillMaxWidth()) {
                // Live Price + Day Change + Selected Period Return (%) Header
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = Formatters.formatInr(priceVal),
                                style = TabularPriceStyle.copy(fontSize = 22.sp, fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onBackground,
                                modifier = Modifier.testTag("detail_live_price")
                            )
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = trendBg
                            ) {
                                Text(
                                    text = Formatters.formatSignedChange(dayDelta, dayPct),
                                    style = TabularPriceStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
                                    color = trendColor,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }

                        uiState.periodReturn?.let { pr ->
                            val prPos = pr.changeAmount >= 0.0
                            val prColor = if (prPos) marketColors.gain else marketColors.loss
                            val sign = if (prPos) "+" else ""
                            Text(
                                text = "${pr.period.label} Return: ${Formatters.formatSignedPercent(pr.changePercent)} ($sign${Formatters.formatInr(pr.changeAmount, 1)})",
                                style = TabularPriceStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
                                color = prColor,
                                modifier = Modifier
                                    .padding(top = 2.dp)
                                    .testTag("period_return_label")
                            )
                        }
                    }

                    technicals?.let { tech ->
                        val sig = tech.primarySignal
                        val (sigColor, sigBg) = when (sig.isBullish) {
                            true -> marketColors.gain to marketColors.gainContainer
                            false -> marketColors.loss to marketColors.lossContainer
                            null -> marketColors.signalAmber to marketColors.signalAmberContainer
                        }
                        Surface(
                            shape = RoundedCornerShape(7.dp),
                            color = sigBg
                        ) {
                            Text(
                                text = sig.label,
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                                fontWeight = FontWeight.Bold,
                                color = sigColor,
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                            )
                        }
                    }
                }

                // Compact TS | FS | RS Score Strip right alongside each other
                val rsSummary = uiState.returnSummary ?: stock?.returnSummary
                if (technicals != null || stock != null || rsSummary != null) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp)
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (tsPillScore != null && tsPillRating != null) {
                            val (tsColor, tsBg) = scoreColors(tsPillRating, marketColors)
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = tsBg,
                                modifier = Modifier.testTag("detail_ts_badge")
                            ) {
                                Text(
                                    text = "TS $tsPillScore · ${tsPillRating.label}",
                                    style = TabularPriceStyle.copy(fontSize = 10.5.sp, fontWeight = FontWeight.Bold),
                                    color = tsColor,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                        stock?.fundamentalSummary?.let { fs ->
                            val (fsColor, fsBg) = scoreColors(fs.fundamentalRating, marketColors)
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = fsBg,
                                modifier = Modifier.testTag("detail_fs_badge")
                            ) {
                                Text(
                                    text = "FS ${fs.fundamentalScore} · ${fs.fundamentalRating.shortCode}",
                                    style = TabularPriceStyle.copy(fontSize = 10.5.sp, fontWeight = FontWeight.Bold),
                                    color = fsColor,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                        rsSummary?.let { rs ->
                            val (rsColor, rsBg) = returnScoreColors(
                                rating = rs.rating,
                                hasData = rs.hasAnyMultiPeriodData,
                                marketColors = marketColors,
                                neutralBg = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                            )
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = rsBg,
                                modifier = Modifier.testTag("detail_rs_badge")
                            ) {
                                Text(
                                    text = if (rs.hasAnyMultiPeriodData) {
                                        "RS ${rs.returnScore} · ${rs.rating.label}"
                                    } else {
                                        "RS —"
                                    },
                                    style = TabularPriceStyle.copy(fontSize = 10.5.sp, fontWeight = FontWeight.Bold),
                                    color = rsColor,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                }

                // Compact Shareholding Score (SS) Badge + Promoter / FII / DII / F% Strip directly below RS
                val headerUnifiedMap by UnifiedScoreEngine.scores.collectAsStateWithLifecycle()
                val headerUnified = remember(headerUnifiedMap, stock?.metadata?.symbol, tickerLabel) {
                    UnifiedScoreEngine.resolve(headerUnifiedMap, stock?.metadata?.symbol ?: tickerLabel)
                }
                val ssSummary = headerUnified?.ssSummary ?: uiState.shareholdingScore
                val (ssColor, ssBg) = shareholdingScoreColors(
                    rating = ssSummary.rating,
                    hasData = ssSummary.hasData,
                    marketColors = marketColors,
                    neutralBg = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                )
                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp)
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = ssBg,
                        modifier = Modifier.testTag("detail_ss_badge")
                    ) {
                        Text(
                            text = if (ssSummary.hasData) {
                                "SS ${ssSummary.score} · ${ssSummary.displayTierLabel}"
                            } else {
                                "SS —"
                            },
                            style = TabularPriceStyle.copy(fontSize = 10.5.sp, fontWeight = FontWeight.Bold),
                            color = ssColor,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                    if (ssSummary.hasData) {
                        DetailShareholdingMiniPill(
                            label = "Prom",
                            latestPct = ssSummary.promoterLatestPct,
                            qoqPct = ssSummary.promoterQoqPct
                        )
                        DetailShareholdingMiniPill(
                            label = "FII",
                            latestPct = ssSummary.fiiLatestPct,
                            qoqPct = ssSummary.fiiQoqPct
                        )
                        DetailShareholdingMiniPill(
                            label = "DII",
                            latestPct = ssSummary.diiLatestPct,
                            qoqPct = ssSummary.diiQoqPct
                        )
                        DetailShareholdingMiniPill(
                            label = "F%",
                            latestPct = ssSummary.pdfLatestPct,
                            qoqPct = ssSummary.pdfQoqPct
                        )
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))

                // Groww / TradingView Edge-to-Edge Interactive Live Chart Container
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        HorizontalDivider(
                            thickness = 0.75.dp,
                            color = marketColors.cardBorder.copy(alpha = 0.65f)
                        )
                        Spacer(modifier = Modifier.height(3.dp))
                        // Row 1: Compact Timeframe Selector (1D..5Y) + S/R (default ON) + Indicators toggle
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                ChartPeriodTimeframe.entries.forEach { period ->
                                    val selected = uiState.selectedPeriod == period
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                                        onClick = { onSelectPeriod(period) },
                                        modifier = Modifier
                                            .height(25.dp)
                                            .testTag("tf_chip_${period.name.lowercase()}")
                                    ) {
                                        Box(
                                            contentAlignment = Alignment.Center,
                                            modifier = Modifier.padding(horizontal = 8.dp)
                                        ) {
                                            Text(
                                                text = period.label,
                                                style = MaterialTheme.typography.labelMedium.copy(fontSize = 10.5.sp),
                                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                                color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                                            )
                                        }
                                    }
                                }
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = if (showSupportResistance) marketColors.gainContainer.copy(alpha = 0.85f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                                    border = BorderStroke(
                                        0.75.dp,
                                        if (showSupportResistance) marketColors.gain else marketColors.cardBorder
                                    ),
                                    onClick = { showSupportResistance = !showSupportResistance },
                                    modifier = Modifier
                                        .height(25.dp)
                                        .testTag("detail_sr_toggle")
                                ) {
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier.padding(horizontal = 8.dp)
                                    ) {
                                        Text(
                                            text = "S/R",
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontSize = 10.sp,
                                                fontWeight = if (showSupportResistance) FontWeight.Bold else FontWeight.Medium
                                            ),
                                            color = if (showSupportResistance) marketColors.gain else MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                }
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = if (showOscillatorsPanel) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                                    border = BorderStroke(
                                        0.75.dp,
                                        if (showOscillatorsPanel) MaterialTheme.colorScheme.primary else marketColors.cardBorder
                                    ),
                                    onClick = { showOscillatorsPanel = !showOscillatorsPanel },
                                    modifier = Modifier
                                        .height(25.dp)
                                        .testTag("detail_oscillators_toggle")
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                                        modifier = Modifier.padding(horizontal = 7.dp)
                                    ) {
                                        Text(
                                            text = "Oscillators",
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontSize = 10.sp,
                                                fontWeight = if (showOscillatorsPanel) FontWeight.Bold else FontWeight.Medium
                                            ),
                                            color = if (showOscillatorsPanel) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                        Icon(
                                            imageVector = if (showOscillatorsPanel) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                            contentDescription = if (showOscillatorsPanel) "Hide RSI and MACD sub-charts" else "Show RSI and MACD sub-charts",
                                            tint = if (showOscillatorsPanel) MaterialTheme.colorScheme.onSecondaryContainer else marketColors.subtleText,
                                            modifier = Modifier.size(13.dp)
                                        )
                                    }
                                }
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = if (showIndicatorsExpanded) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                                    border = BorderStroke(
                                        0.75.dp,
                                        if (showIndicatorsExpanded) MaterialTheme.colorScheme.primary else marketColors.cardBorder
                                    ),
                                    onClick = { showIndicatorsExpanded = !showIndicatorsExpanded },
                                    modifier = Modifier
                                        .height(25.dp)
                                        .testTag("detail_indicators_toggle")
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                                        modifier = Modifier.padding(horizontal = 7.dp)
                                    ) {
                                        Text(
                                            text = "Indicators",
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontSize = 10.sp,
                                                fontWeight = if (showIndicatorsExpanded) FontWeight.Bold else FontWeight.Medium
                                            ),
                                            color = if (showIndicatorsExpanded) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                        Icon(
                                            imageVector = if (showIndicatorsExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                            contentDescription = if (showIndicatorsExpanded) "Collapse indicators" else "Expand indicators",
                                            tint = if (showIndicatorsExpanded) MaterialTheme.colorScheme.onSecondaryContainer else marketColors.subtleText,
                                            modifier = Modifier.size(13.dp)
                                        )
                                    }
                                }
                            }
                            if (uiState.isLoadingChart) {
                                CircularProgressIndicator(
                                    modifier = Modifier
                                        .padding(start = 4.dp)
                                        .size(14.dp),
                                    strokeWidth = 2.dp
                                )
                            }
                        }

                        // Collapsible Row 2: Optional Style & Technical Indicators (Candles/Area, VWAP, SMA/EMA, Vol, RSI, MACD)
                        AnimatedVisibility(visible = showIndicatorsExpanded) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 4.dp, end = 4.dp, top = 4.dp)
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                ChartStyle.entries.forEach { style ->
                                    FilterChip(
                                        selected = uiState.chartStyle == style,
                                        onClick = { onSetChartStyle(style) },
                                        label = { Text(style.label, style = MaterialTheme.typography.labelSmall, maxLines = 1) },
                                        modifier = Modifier
                                            .height(26.dp)
                                            .testTag("chart_style_${style.name.lowercase()}")
                                    )
                                }
                                FilterChip(
                                    selected = uiState.showVwap,
                                    onClick = onToggleVwap,
                                    label = { Text("VWAP", style = MaterialTheme.typography.labelSmall, maxLines = 1) },
                                    modifier = Modifier.height(26.dp).testTag("ind_chip_vwap")
                                )
                                FilterChip(
                                    selected = uiState.showPivots,
                                    onClick = onTogglePivots,
                                    label = { Text("Pivots", style = MaterialTheme.typography.labelSmall, maxLines = 1) },
                                    modifier = Modifier.height(26.dp).testTag("ind_chip_pivots")
                                )
                                FilterChip(
                                    selected = uiState.showSma20,
                                    onClick = onToggleSma20,
                                    label = { Text("SMA 20", style = MaterialTheme.typography.labelSmall, maxLines = 1) },
                                    modifier = Modifier.height(26.dp).testTag("ind_chip_sma20")
                                )
                                FilterChip(
                                    selected = uiState.showSma50,
                                    onClick = onToggleSma50,
                                    label = { Text("SMA 50", style = MaterialTheme.typography.labelSmall, maxLines = 1) },
                                    modifier = Modifier.height(26.dp).testTag("ind_chip_sma50")
                                )
                                FilterChip(
                                    selected = uiState.showEma10,
                                    onClick = onToggleEma10,
                                    label = { Text("EMA 10", style = MaterialTheme.typography.labelSmall, maxLines = 1) },
                                    modifier = Modifier.height(26.dp).testTag("ind_chip_ema10")
                                )
                                FilterChip(
                                    selected = uiState.showEma20,
                                    onClick = onToggleEma20,
                                    label = { Text("EMA 20", style = MaterialTheme.typography.labelSmall, maxLines = 1) },
                                    modifier = Modifier.height(26.dp).testTag("ind_chip_ema20")
                                )
                                FilterChip(
                                    selected = uiState.showEma50,
                                    onClick = onToggleEma50,
                                    label = { Text("EMA 50", style = MaterialTheme.typography.labelSmall, maxLines = 1) },
                                    modifier = Modifier.height(26.dp).testTag("ind_chip_ema50")
                                )
                                FilterChip(
                                    selected = uiState.showEma200,
                                    onClick = onToggleEma200,
                                    label = { Text("EMA 200", style = MaterialTheme.typography.labelSmall, maxLines = 1) },
                                    modifier = Modifier.height(26.dp).testTag("ind_chip_ema200")
                                )
                                FilterChip(
                                    selected = uiState.showVolume,
                                    onClick = onToggleVolume,
                                    label = { Text("Vol", style = MaterialTheme.typography.labelSmall, maxLines = 1) },
                                    modifier = Modifier.height(26.dp).testTag("ind_chip_vol")
                                )
                                FilterChip(
                                    selected = uiState.showRsi,
                                    onClick = onToggleRsi,
                                    label = { Text("RSI", style = MaterialTheme.typography.labelSmall, maxLines = 1) },
                                    modifier = Modifier.height(26.dp).testTag("ind_chip_rsi")
                                )
                                FilterChip(
                                    selected = uiState.showMacd,
                                    onClick = onToggleMacd,
                                    label = { Text("MACD", style = MaterialTheme.typography.labelSmall, maxLines = 1) },
                                    modifier = Modifier.height(26.dp).testTag("ind_chip_macd")
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(3.dp))

                        // Row 3: Compact Drawing Tools Bar (Inspect, Trendline, H-Line, Undo, Clear)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 6.dp)
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            DrawingToolChip(
                                selected = uiState.drawingTool == ChartDrawingTool.NONE,
                                label = "Inspect",
                                icon = Icons.Rounded.MyLocation,
                                onClick = { onSelectDrawingTool(ChartDrawingTool.NONE) },
                                modifier = Modifier.testTag("draw_tool_none")
                            )
                            DrawingToolChip(
                                selected = uiState.drawingTool == ChartDrawingTool.TRENDLINE,
                                label = "Trendline",
                                icon = Icons.Rounded.Timeline,
                                onClick = { onSelectDrawingTool(ChartDrawingTool.TRENDLINE) },
                                modifier = Modifier.testTag("draw_tool_trendline")
                            )
                            DrawingToolChip(
                                selected = uiState.drawingTool == ChartDrawingTool.HORIZONTAL_LINE,
                                label = "H-Line",
                                icon = Icons.Rounded.HorizontalRule,
                                onClick = { onSelectDrawingTool(ChartDrawingTool.HORIZONTAL_LINE) },
                                modifier = Modifier.testTag("draw_tool_hline")
                            )
                            if (uiState.drawings.isNotEmpty() || uiState.pendingTrendlineStart != null) {
                                Surface(
                                    shape = RoundedCornerShape(7.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                    onClick = onUndoDrawing,
                                    modifier = Modifier.height(26.dp).testTag("draw_tool_undo")
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                                        modifier = Modifier.padding(horizontal = 8.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Rounded.Undo,
                                            contentDescription = "Undo drawing",
                                            modifier = Modifier.size(13.dp)
                                        )
                                        Text("Undo", style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp))
                                    }
                                }
                                Surface(
                                    shape = RoundedCornerShape(7.dp),
                                    color = marketColors.lossContainer,
                                    onClick = onClearDrawings,
                                    modifier = Modifier.height(26.dp).testTag("draw_tool_clear")
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                                        modifier = Modifier.padding(horizontal = 8.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.DeleteOutline,
                                            contentDescription = "Clear drawings",
                                            tint = marketColors.loss,
                                            modifier = Modifier.size(13.dp)
                                        )
                                        Text(
                                            "Clear",
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                                            color = marketColors.loss
                                        )
                                    }
                                }
                            }
                            Surface(
                                shape = RoundedCornerShape(7.dp),
                                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
                                modifier = Modifier
                                    .height(26.dp)
                                    .testTag("chart_settings_saved_badge")
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                                    modifier = Modifier.padding(horizontal = 7.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.BookmarkAdded,
                                        contentDescription = "Default chart settings saved",
                                        tint = MaterialTheme.colorScheme.secondary,
                                        modifier = Modifier.size(12.dp)
                                    )
                                    Text(
                                        text = "Saved",
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.SemiBold
                                        ),
                                        color = MaterialTheme.colorScheme.onSecondaryContainer
                                    )
                                }
                            }
                            Surface(
                                shape = RoundedCornerShape(7.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                                border = BorderStroke(1.dp, marketColors.cardBorder),
                                onClick = onResetChartDefaults,
                                modifier = Modifier
                                    .height(26.dp)
                                    .testTag("reset_chart_defaults_button")
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                                    modifier = Modifier.padding(horizontal = 7.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.RestartAlt,
                                        contentDescription = "Reset chart defaults",
                                        tint = marketColors.subtleText,
                                        modifier = Modifier.size(12.dp)
                                    )
                                    Text(
                                        text = "Reset",
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.SemiBold
                                        ),
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }

                        if (uiState.drawingTool != ChartDrawingTool.NONE) {
                            val hint = when {
                                uiState.drawingTool == ChartDrawingTool.HORIZONTAL_LINE ->
                                    "Tap anywhere on price chart to place Support/Resistance line"
                                uiState.pendingTrendlineStart == null ->
                                    "Tap chart to set Trendline Point 1"
                                else ->
                                    "Tap chart to set Trendline Point 2"
                            }
                            Text(
                                text = hint,
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(top = 3.dp, start = 8.dp, end = 6.dp)
                            )
                        }

                        uiState.chartError?.let { err ->
                            Text(
                                text = err,
                                style = MaterialTheme.typography.labelSmall,
                                color = marketColors.loss,
                                modifier = Modifier.padding(top = 3.dp, start = 6.dp, end = 6.dp)
                            )
                        }

                        Spacer(modifier = Modifier.height(4.dp))

                        HorizontalDivider(
                            thickness = 0.75.dp,
                            color = marketColors.cardBorder.copy(alpha = 0.55f)
                        )

                        InteractiveCandlestickChart(
                            candles = uiState.candles,
                            vwapSeries = technicals?.vwapSeries.orEmpty(),
                            sma20Series = uiState.sma20Series,
                            sma50Series = uiState.sma50Series,
                            ema10Series = uiState.ema10Series,
                            ema20Series = technicals?.ema20Series.orEmpty(),
                            ema50Series = technicals?.ema50Series.orEmpty(),
                            ema200Series = uiState.ema200Series,
                            rsi14Series = uiState.rsi14Series,
                            macdLineSeries = uiState.macdLineSeries,
                            macdSignalSeries = uiState.macdSignalSeries,
                            macdHistogramSeries = uiState.macdHistogramSeries,
                            previousClose = prevVal,
                            chartStyle = uiState.chartStyle,
                            showVwap = uiState.showVwap,
                            showSma20 = uiState.showSma20,
                            showSma50 = uiState.showSma50,
                            showEma10 = uiState.showEma10,
                            showEma20 = uiState.showEma20,
                            showEma50 = uiState.showEma50,
                            showEma200 = uiState.showEma200,
                            showVolume = uiState.showVolume,
                            showRsi = false,
                            showMacd = false,
                            pivotLevels = uiState.dailyPivots ?: technicals?.pivots,
                            showPivots = uiState.showPivots,
                            showPriceAxis = uiState.showPriceAxis,
                            onTogglePriceAxis = onTogglePriceAxis,
                            supportResistance = srOverlay,
                            showSupportResistance = showSupportResistance,
                            technicalStatusLabel = tsPillLabel,
                            technicalStatusScore = tsPillScore,
                            technicalStatusTone = tsPillTone,
                            periodTimeframe = uiState.selectedPeriod,
                            selectedInterval = uiState.selectedInterval,
                            onSelectInterval = onSelectInterval,
                            drawingTool = uiState.drawingTool,
                            drawings = uiState.drawings,
                            pendingTrendlineStart = uiState.pendingTrendlineStart,
                            onDrawingTap = onDrawingTap,
                            onToggleFullScreen = { isChartFullScreen = true },
                            modifier = Modifier.fillMaxWidth()
                        )

                        // Always display evenly spaced 3-column VWAP | RSI(14) | MACD badge row;
                        // RSI(14) and MACD sub-charts expand only when Oscillators toggle is enabled.
                        HorizontalDivider(
                            thickness = 0.75.dp,
                            color = marketColors.cardBorder.copy(alpha = 0.75f)
                        )
                        VicoTechnicalIndicatorSuite(
                            candles = uiState.candles,
                            vwapSeries = technicals?.vwapSeries.orEmpty(),
                            rsi14Series = uiState.rsi14Series,
                            macdLineSeries = uiState.macdLineSeries,
                            macdSignalSeries = uiState.macdSignalSeries,
                            macdHistogramSeries = uiState.macdHistogramSeries,
                            showVwap = uiState.showVwap,
                            showRsi = uiState.showRsi,
                            showMacd = uiState.showMacd,
                            periodTimeframe = uiState.selectedPeriod,
                            showOscillators = showOscillatorsPanel,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                        )

                        HorizontalDivider(
                            thickness = 0.75.dp,
                            color = marketColors.cardBorder.copy(alpha = 0.65f)
                        )
                    }
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp)
                ) {
                // 0. Unified Overall Stock Score (OSS) Interactive Heatmap Grid (zero extra network calls)
                if (stock != null) {
                    val unifiedMap by UnifiedScoreEngine.scores.collectAsStateWithLifecycle()
                    val hubTsMap by TechnicalScoreHub.scores.collectAsStateWithLifecycle()
                    val uScores = remember(unifiedMap, stock.metadata.symbol) {
                        UnifiedScoreEngine.resolve(unifiedMap, stock.metadata.symbol)
                    }
                    val hubTsEntry = remember(hubTsMap, stock.metadata.symbol, activeTfLabel) {
                        TechnicalScoreHub.resolve(hubTsMap, stock.metadata.symbol, "1D")
                            ?: TechnicalScoreHub.resolve(hubTsMap, stock.metadata.symbol, activeTfLabel)
                            ?: TechnicalScoreHub.resolve(hubTsMap, stock.metadata.symbol, "15m")
                    }
                    val computedFreshScores = remember(
                        stock,
                        uScores,
                        hubTsEntry,
                        uiState.deepFinancialData,
                        uiState.shareholdingScore,
                        uiState.marginSummary,
                        uiState.returnSummary
                    ) {
                        uScores ?: UnifiedScoreEngine.compute(
                            stock = stock,
                            hubScoresSnapshot = hubTsMap,
                            fundamentalTimestampMillis = uiState.deepFinancialData?.fetchedAtMillis ?: stock.fetchedAtMillis,
                            publishToCache = false
                        )
                    }
                    val ossBd = remember(
                        stock,
                        computedFreshScores,
                        hubTsEntry,
                        uiState.deepFinancialData,
                        uiState.peerComparisons
                    ) {
                        val industryPe = uiState.peerComparisons
                            .mapNotNull { it.peRatio?.takeIf { pe -> pe.isFinite() && pe > 0.0 && pe < 500.0 } }
                            .takeIf { it.size >= 2 }
                            ?.sorted()
                            ?.let { sorted -> sorted[sorted.size / 2] }
                        val enrichedScores = if (hubTsEntry != null) {
                            val resolvedTf = com.example.domain.model.ChartTimeframe.fromLabel(hubTsEntry.summary?.timeframeLabel)
                                ?: com.example.domain.model.ChartTimeframe.D1
                            computedFreshScores.copy(
                                tsScore = hubTsEntry.score,
                                tsDedupedScore = hubTsEntry.score,
                                tsTimeframe = resolvedTf,
                                tsRating = com.example.domain.indicator.TechnicalIndicators.ratingForScore(hubTsEntry.score),
                                masScore = null,
                                masBreakdown = null
                            )
                        } else {
                            computedFreshScores.copy(masScore = null, masBreakdown = null)
                        }
                        com.example.domain.indicator.OssBreakdownBuilder.buildOssBreakdown(
                            stock = stock,
                            scores = enrichedScores,
                            masBreakdown = null,
                            hubTs = hubTsEntry,
                            weights = UnifiedScoreEngine.getOssWeights(),
                            deepMetrics = uiState.deepFinancialData?.metrics,
                            pnlGrowthRows = uiState.deepFinancialData?.pnlGrowthRows.orEmpty(),
                            shareholdingData = uiState.deepFinancialData?.shareholding,
                            industryPe = industryPe,
                            fundamentalTimestampMillis = uiState.deepFinancialData?.fetchedAtMillis ?: stock.fetchedAtMillis,
                            coveragePolicy = UnifiedScoreEngine.getCoveragePolicy()
                        )
                    }
                    var activeBreakdownCode by rememberSaveable { mutableStateOf<String?>(null) }

                    val fsVal = ossBd.components["FS"]?.score
                    val valSubVal = ossBd.valuationSubscore
                    val msVal = ossBd.components["MS"]?.score
                    val rsVal = ossBd.components["RS"]?.score
                    val ssVal = ossBd.components["SS"]?.score
                    val tsVal = ossBd.components["TS"]?.score
                    val detailOss = ossBd.ossScore

                    Spacer(modifier = Modifier.height(6.dp))
                    val scoreBoxEntries = listOf(
                        Triple("OSS", detailOss, "detail_total_score_badge"),
                        Triple("FS", fsVal, "detail_chip_fs"),
                        Triple("MS", msVal, "detail_chip_ms"),
                        Triple("RS", rsVal, "detail_chip_rs"),
                        Triple("SS", ssVal, "detail_chip_ss"),
                        Triple("TS", tsVal, "detail_chip_ts"),
                        Triple("VAL", valSubVal, "detail_chip_val")
                    )
                    val leadershipLabel = remember(stock.metadata.symbol, stock.metadata.sector, detailOss) {
                        com.example.domain.indicator.StockAttributeEngine.resolveLeadershipLabel(
                            stock.metadata.symbol,
                            stock.metadata.sector
                        )
                    }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("detail_total_score_row"),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "OSS • FS20 MS15 RS15 SS15 TS(1D)35",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.5.sp),
                                color = marketColors.subtleText,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = if (ossBd.isLimitedHistory) {
                                    "Limited History • Cov ${ossBd.coveragePct}%"
                                } else {
                                    "Cov ${ossBd.coveragePct}% • $leadershipLabel"
                                },
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 8.5.sp,
                                    fontWeight = FontWeight.SemiBold
                                ),
                                color = if (ossBd.isPartial || ossBd.isLimitedHistory) marketColors.signalAmber else MaterialTheme.colorScheme.primary,
                                maxLines = 1
                            )
                        }
                        scoreBoxEntries.chunked(4).forEach { rowItems ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                rowItems.forEach { (label, scoreVal, tag) ->
                                    val isOss = label == "OSS"
                                    val isVal = label == "VAL"
                                    val accentColor = when {
                                        scoreVal == null -> marketColors.subtleText
                                        scoreVal >= 70 -> if (isOss) marketColors.strongGain else marketColors.gain
                                        scoreVal >= 45 -> marketColors.signalAmber
                                        else -> marketColors.loss
                                    }
                                    val containerColor = when {
                                        scoreVal == null -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                                        scoreVal >= 70 -> marketColors.gain.copy(alpha = if (isOss) 0.22f else 0.14f)
                                        scoreVal >= 45 -> marketColors.signalAmber.copy(alpha = 0.14f)
                                        else -> marketColors.loss.copy(alpha = 0.14f)
                                    }
                                    val borderColor = if (scoreVal == null) {
                                        marketColors.cardBorder
                                    } else {
                                        accentColor.copy(alpha = if (isOss) 0.5f else 0.32f)
                                    }
                                    val tierLabel = when {
                                        scoreVal == null -> "N/A"
                                        isVal -> when {
                                            scoreVal >= 70 -> "Attr."
                                            scoreVal >= 45 -> "Fair"
                                            else -> "Rich"
                                        }
                                        scoreVal >= 70 -> "Strong"
                                        scoreVal >= 45 -> "Mod."
                                        else -> "Weak"
                                    }
                                    val boxContent: @Composable () -> Unit = {
                                        Column(
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.spacedBy(1.dp),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .heightIn(min = 48.dp)
                                                .padding(horizontal = 4.dp, vertical = 5.dp)
                                        ) {
                                            val displayBoxLabel = when {
                                                isVal -> "VAL*"
                                                label == "TS" -> "TS (1D)"
                                                else -> label
                                            }
                                            Text(
                                                text = displayBoxLabel,
                                                style = MaterialTheme.typography.labelSmall.copy(
                                                    fontSize = 8.5.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    letterSpacing = 0.2.sp
                                                ),
                                                color = marketColors.subtleText,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = scoreVal?.toString() ?: "—",
                                                style = TabularPriceStyle.copy(
                                                    fontSize = if (isOss) 12.5.sp else 11.sp,
                                                    fontWeight = FontWeight.Bold
                                                ),
                                                color = MaterialTheme.colorScheme.onSurface,
                                                maxLines = 1,
                                                softWrap = false
                                            )
                                            Text(
                                                text = tierLabel,
                                                style = TabularPriceStyle.copy(
                                                    fontSize = 8.5.sp,
                                                    fontWeight = FontWeight.SemiBold
                                                ),
                                                color = accentColor,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = Color.Transparent,
                                        border = BorderStroke(if (isOss) 1.dp else 0.75.dp, borderColor),
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(8.dp))
                                            .clickable { activeBreakdownCode = label }
                                    ) {
                                        if (isOss) {
                                            AnimatedScoreBadgeSurface(
                                                valueKey = scoreVal,
                                                targetContainerColor = containerColor,
                                                shape = RoundedCornerShape(8.dp),
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .testTag(tag),
                                                content = boxContent
                                            )
                                        } else {
                                            Surface(
                                                shape = RoundedCornerShape(8.dp),
                                                color = containerColor,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .testTag(tag),
                                                content = boxContent
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    activeBreakdownCode?.let { selectedCode ->
                        com.example.ui.components.OssBreakdownSheet(
                            ticker = tickerLabel,
                            selectedCode = selectedCode,
                            ossBreakdown = ossBd,
                            onDismiss = { activeBreakdownCode = null }
                        )
                    }
                }

                // 1. Merged Technical Score & Chart Analysis Card (single source of truth synced with chart pill)
                technicals?.let { tech ->
                    Spacer(modifier = Modifier.height(6.dp))
                    com.example.ui.components.MultiTimeframeTechnicalScoreCard(
                        stock = stock,
                        technicals = tech,
                        breakdown = uiState.indicatorBreakdown,
                        multiTimeframeTechnicals = hubMergedSummaries,
                        isLoadingMultiTimeframe = uiState.isLoadingMultiTimeframeTs,
                        livePrice = priceVal,
                        chartAnalysis = uiState.chartAnalysis,
                        supportResistance = srOverlay,
                        syncedTimeframeLabel = TechnicalScoreHub.normalizeTimeframe(activeTfLabel),
                        initiallyExpanded = true
                    )
                }

                // 1b. Centralized Master Volume Gainer (MVG) 8-TF grid, Pressure Status & Data Confidence
                Spacer(modifier = Modifier.height(8.dp))
                com.example.ui.components.MvgDetailCard(
                    symbol = activeSymbol,
                    snapshot = mvgSnapshot,
                    onTimeframeSelected = { mvgTf ->
                        val legacyTf = com.example.data.repository.VgTimeframe.fromLabel(mvgTf.key)
                        if (legacyTf != null) onEnsureVgTimeframe(legacyTf)
                    }
                )

                // 2. Fundamental Score (FS)
                if (stock != null) {
                    Spacer(modifier = Modifier.height(8.dp))
                    FundamentalScore16PointCard(
                        stock = stock,
                        pnlRows = uiState.deepFinancialData?.pnlGrowthRows.orEmpty(),
                        isLoadingFinancials = uiState.isLoadingFinancials,
                        sourceNote = uiState.deepFinancialData?.sourceNote,
                        aiFundamentalState = uiState.aiFundamentalState,
                        initiallyExpanded = true
                    )
                }

                // 3. Margin Score (MS)
                Spacer(modifier = Modifier.height(8.dp))
                com.example.ui.components.MarginScoreBreakdownCard(
                    summary = uiState.marginSummary,
                    symbol = tickerLabel,
                    opmYoyDeltaPct = uiState.deepFinancialData?.metrics?.opmTrendDeltaPct
                        ?: uiState.marginSummary.marginDeltaPct,
                    rocePct = uiState.deepFinancialData?.metrics?.rocePct
                        ?: stock?.fundamentalSummary?.metrics?.roicPct,
                    initiallyExpanded = true
                )

                // 4. Return Score (RS)
                val detailReturnSummary = uiState.returnSummary ?: stock?.returnSummary
                if (detailReturnSummary != null) {
                    Spacer(modifier = Modifier.height(8.dp))
                    ReturnScoreBreakdownCard(
                        returnSummary = detailReturnSummary,
                        symbol = tickerLabel
                    )
                }

                // 5. Shareholding Score (SS)
                Spacer(modifier = Modifier.height(8.dp))
                ShareholdingScoreBreakdownCard(
                    summary = uiState.shareholdingScore,
                    symbol = tickerLabel
                )

                // 6. Shareholding Pattern (immediately below Shareholding Score)
                Spacer(modifier = Modifier.height(8.dp))
                ShareholdingPatternCard(
                    shareholding = uiState.deepFinancialData?.shareholding,
                    isLoading = uiState.isLoadingFinancials
                )

                // 7. Peer Comparison
                Spacer(modifier = Modifier.height(8.dp))
                PeerComparisonCard(
                    sector = stock?.metadata?.sector,
                    peers = uiState.peerComparisons,
                    isLoading = uiState.isLoadingPeers,
                    symbol = tickerLabel,
                    onSelectPeer = onOpenPeerStock,
                    initiallyExpanded = true,
                    watchlistSymbols = watchlistSymbols,
                    onToggleWatchlist = onToggleWatchlistSymbol
                )

                // 8. Financial Metrics
                Spacer(modifier = Modifier.height(8.dp))
                OtherFinancialMetricsCard(
                    stock = stock,
                    metrics = uiState.deepFinancialData?.metrics,
                    isLoading = uiState.isLoadingFinancials,
                    initiallyExpanded = true
                )

                // 9. News Sentiment Gauge (above AI & SWOT so fresh <=14d catalysts appear first)
                Spacer(modifier = Modifier.height(8.dp))
                NewsSentimentGaugeCard(
                    newsSummary = uiState.newsSummary,
                    isLoading = uiState.isLoadingNews,
                    onRefresh = onRefreshNews ?: onRefreshResearch
                )

                // 10. Consolidated AI & SWOT Analysis (Summary | SWOT tabs, single Analyze trigger)
                Spacer(modifier = Modifier.height(8.dp))
                com.example.ui.components.UnifiedAiSwotCard(
                    ticker = tickerLabel,
                    aiState = uiState.aiFundamentalState,
                    swotState = uiState.swotState,
                    onAnalyzeAll = { forceRefresh ->
                        onGenerateAiFundamentalAnalysis()
                        if (forceRefresh) onRefreshSwot() else onGenerateSwot()
                    },
                    initiallyExpanded = true
                )
                }
            }
        }
        }
    }
}

@Composable
private fun FullScreenCandlestickChartDialog(
    tickerLabel: String,
    priceVal: Double,
    dayPct: Double,
    trendColor: Color,
    trendBg: Color,
    uiState: StockDetailUiState,
    technicals: com.example.domain.model.TechnicalSummary?,
    prevVal: Double,
    supportResistance: SupportResistanceOverlay,
    showSupportResistance: Boolean,
    onToggleSupportResistance: () -> Unit,
    technicalStatusLabel: String?,
    technicalStatusScore: Int?,
    technicalStatusTone: Int,
    onSelectPeriod: (ChartPeriodTimeframe) -> Unit,
    onSelectInterval: (ChartCandleInterval) -> Unit,
    onDrawingTap: (Int, Double) -> Unit,
    onTogglePriceAxis: () -> Unit = {},
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val originalOrientation = remember(activity) {
        activity?.requestedOrientation ?: ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    }
    var isLandscapeMode by rememberSaveable { mutableStateOf(false) }

    DisposableEffect(activity, isLandscapeMode) {
        activity?.requestedOrientation = if (isLandscapeMode) {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            originalOrientation
        }
        onDispose { }
    }

    DisposableEffect(activity) {
        onDispose {
            activity?.requestedOrientation = originalOrientation
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Surface(
            color = MaterialTheme.colorScheme.background,
            modifier = Modifier
                .fillMaxSize()
                .systemBarsPadding()
                .testTag("chart_fullscreen_dialog")
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = tickerLabel,
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = Formatters.formatInr(priceVal),
                        style = TabularPriceStyle.copy(fontSize = 13.sp, fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 1
                    )
                    Surface(shape = RoundedCornerShape(5.dp), color = trendBg) {
                        Text(
                            text = Formatters.formatSignedPercent(dayPct),
                            style = TabularPriceStyle.copy(fontSize = 10.sp, fontWeight = FontWeight.SemiBold),
                            color = trendColor,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                        )
                    }
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        ChartPeriodTimeframe.entries.forEach { period ->
                            val selected = uiState.selectedPeriod == period
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                                onClick = { onSelectPeriod(period) },
                                modifier = Modifier.height(24.dp)
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier.padding(horizontal = 8.dp)
                                ) {
                                    Text(
                                        text = period.label,
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                        color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }
                        val fsMarketColors = LocalMarketColors.current
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = if (showSupportResistance) fsMarketColors.gainContainer.copy(alpha = 0.85f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                            border = BorderStroke(
                                0.75.dp,
                                if (showSupportResistance) fsMarketColors.gain else fsMarketColors.cardBorder
                            ),
                            onClick = onToggleSupportResistance,
                            modifier = Modifier
                                .height(24.dp)
                                .testTag("fullscreen_sr_toggle")
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.padding(horizontal = 7.dp)
                            ) {
                                Text(
                                    text = "S/R",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontSize = 10.sp,
                                        fontWeight = if (showSupportResistance) FontWeight.Bold else FontWeight.Medium
                                    ),
                                    color = if (showSupportResistance) fsMarketColors.gain else MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    }
                    IconButton(
                        onClick = { isLandscapeMode = !isLandscapeMode },
                        modifier = Modifier
                            .size(32.dp)
                            .testTag("chart_landscape_toggle")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ScreenRotation,
                            contentDescription = if (isLandscapeMode) "Exit landscape mode" else "Rotate chart to landscape",
                            tint = if (isLandscapeMode) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .size(32.dp)
                            .testTag("chart_fullscreen_close")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CloseFullscreen,
                            contentDescription = "Exit full screen chart",
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                HorizontalDivider(
                    thickness = 0.75.dp,
                    color = LocalMarketColors.current.cardBorder.copy(alpha = 0.65f)
                )

                InteractiveCandlestickChart(
                    candles = uiState.candles,
                    vwapSeries = technicals?.vwapSeries.orEmpty(),
                    sma20Series = uiState.sma20Series,
                    sma50Series = uiState.sma50Series,
                    ema10Series = uiState.ema10Series,
                    ema20Series = technicals?.ema20Series.orEmpty(),
                    ema50Series = technicals?.ema50Series.orEmpty(),
                    ema200Series = uiState.ema200Series,
                    rsi14Series = uiState.rsi14Series,
                    macdLineSeries = uiState.macdLineSeries,
                    macdSignalSeries = uiState.macdSignalSeries,
                    macdHistogramSeries = uiState.macdHistogramSeries,
                    previousClose = prevVal,
                    chartStyle = uiState.chartStyle,
                    showVwap = uiState.showVwap,
                    showSma20 = uiState.showSma20,
                    showSma50 = uiState.showSma50,
                    showEma10 = uiState.showEma10,
                    showEma20 = uiState.showEma20,
                    showEma50 = uiState.showEma50,
                    showEma200 = uiState.showEma200,
                    showVolume = uiState.showVolume,
                    showRsi = uiState.showRsi,
                    showMacd = uiState.showMacd,
                    pivotLevels = uiState.dailyPivots ?: technicals?.pivots,
                    showPivots = uiState.showPivots,
                    showPriceAxis = uiState.showPriceAxis,
                    onTogglePriceAxis = onTogglePriceAxis,
                    supportResistance = supportResistance,
                    showSupportResistance = showSupportResistance,
                    technicalStatusLabel = technicalStatusLabel,
                    technicalStatusScore = technicalStatusScore,
                    technicalStatusTone = technicalStatusTone,
                    periodTimeframe = uiState.selectedPeriod,
                    selectedInterval = uiState.selectedInterval,
                    onSelectInterval = onSelectInterval,
                    drawingTool = uiState.drawingTool,
                    drawings = uiState.drawings,
                    pendingTrendlineStart = uiState.pendingTrendlineStart,
                    onDrawingTap = onDrawingTap,
                    fillAvailableHeight = true,
                    isFullScreen = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                )
            }
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
private fun DrawingToolChip(
    selected: Boolean,
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val marketColors = LocalMarketColors.current
    Surface(
        shape = RoundedCornerShape(7.dp),
        color = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
        border = BorderStroke(
            1.dp,
            if (selected) MaterialTheme.colorScheme.primary else marketColors.cardBorder
        ),
        onClick = onClick,
        modifier = modifier.height(26.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            modifier = Modifier.padding(horizontal = 8.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (selected) MaterialTheme.colorScheme.primary else marketColors.subtleText,
                modifier = Modifier.size(13.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
private fun CompactPivotItem(
    label: String,
    value: Double,
    labelColor: Color
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
            color = labelColor
        )
        Text(
            text = Formatters.formatNumber(value, 1),
            style = TabularPriceStyle.copy(fontSize = 11.sp),
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
private fun DetailShareholdingMiniPill(
    label: String,
    latestPct: Double?,
    qoqPct: Double?
) {
    val marketColors = LocalMarketColors.current
    val validLatest = latestPct?.takeIf { it.isFinite() }
    val validQoq = qoqPct?.takeIf { it.isFinite() }
    val deltaColor = when {
        validQoq == null -> marketColors.subtleText
        validQoq >= 0.0 -> marketColors.gain
        else -> marketColors.loss
    }
    val bgColor = when {
        validQoq == null -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
        validQoq >= 0.0 -> marketColors.gainContainer.copy(alpha = 0.65f)
        else -> marketColors.lossContainer.copy(alpha = 0.65f)
    }
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = bgColor
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp, fontWeight = FontWeight.SemiBold),
                color = marketColors.subtleText,
                maxLines = 1,
                softWrap = false
            )
            if (validLatest != null && label != "F%") {
                Text(
                    text = formatHoldingPercent(validLatest),
                    style = TabularPriceStyle.copy(fontSize = 9.5.sp, fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    softWrap = false
                )
            }
            Text(
                text = if (label == "F%") {
                    formatShareholdingDelta(validQoq)
                } else {
                    "(${formatShareholdingDelta(validQoq)})"
                },
                style = TabularPriceStyle.copy(fontSize = 9.5.sp, fontWeight = FontWeight.Bold),
                color = deltaColor,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
private fun StockDetailAddPortfolioDialog(
    ticker: String,
    companyName: String,
    livePrice: Double,
    existingHolding: PortfolioHolding?,
    onDismiss: () -> Unit,
    onConfirm: (quantity: Double, avgBuyPrice: Double) -> Unit
) {
    val marketColors = LocalMarketColors.current
    val initialQty = remember(existingHolding) {
        val q = existingHolding?.quantity ?: 1.0
        if (q % 1.0 == 0.0) q.toLong().toString() else String.format(java.util.Locale.US, "%.2f", q)
    }
    val initialPrice = remember(existingHolding, livePrice) {
        val p = existingHolding?.avgBuyPrice?.takeIf { it > 0.0 }
            ?: livePrice.takeIf { it.isFinite() && it > 0.0 }
            ?: 0.0
        if (p > 0.0) String.format(java.util.Locale.US, "%.2f", p) else ""
    }
    var qtyText by remember(existingHolding) { mutableStateOf(initialQty) }
    var priceText by remember(existingHolding, livePrice) { mutableStateOf(initialPrice) }

    val parsedQty = qtyText.trim().toDoubleOrNull()
    val parsedPrice = priceText.trim().toDoubleOrNull()
    val isValid = parsedQty != null && parsedQty > 0.0 && parsedPrice != null && parsedPrice >= 0.0
    val invested = if (parsedQty != null && parsedPrice != null && parsedQty > 0.0 && parsedPrice >= 0.0) {
        parsedQty * parsedPrice
    } else {
        null
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("detail_add_portfolio_dialog"),
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = if (existingHolding != null) "Update $ticker in Portfolio" else "Add $ticker to Portfolio",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                if (companyName.isNotBlank()) {
                    Text(
                        text = "$companyName • LTP ${Formatters.formatInr(livePrice)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = marketColors.subtleText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = qtyText,
                    onValueChange = { raw -> qtyText = raw.filter { it.isDigit() || it == '.' } },
                    label = { Text("Quantity") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("detail_portfolio_qty_input")
                )
                OutlinedTextField(
                    value = priceText,
                    onValueChange = { raw -> priceText = raw.filter { it.isDigit() || it == '.' } },
                    label = { Text("Avg Buy Price (₹)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("detail_portfolio_price_input")
                )
                if (invested != null) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 7.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Invested Value",
                                style = MaterialTheme.typography.labelMedium,
                                color = marketColors.subtleText
                            )
                            Text(
                                text = Formatters.formatInr(invested),
                                style = TabularPriceStyle.copy(fontWeight = FontWeight.Bold, fontSize = 13.sp),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (parsedQty != null && parsedPrice != null && parsedQty > 0.0 && parsedPrice >= 0.0) {
                        onConfirm(parsedQty, parsedPrice)
                    }
                },
                enabled = isValid,
                modifier = Modifier.testTag("detail_portfolio_confirm_button")
            ) {
                Text(if (existingHolding != null) "Update" else "Add")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("detail_portfolio_cancel_button")
            ) {
                Text("Cancel")
            }
        }
    )
}
