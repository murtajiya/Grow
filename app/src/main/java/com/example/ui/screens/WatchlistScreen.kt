package com.example.ui.screens

import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.repository.TechnicalScoreHub
import com.example.data.repository.VolumeGainerEngine
import com.example.data.repository.VolumeGainerMetric
import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AddAlert
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.domain.model.HoldingSortField
import com.example.domain.model.HoldingSortState
import com.example.domain.model.IntradayStock
import com.example.domain.model.PriceAlertType
import com.example.domain.model.StockPriceAlert
import com.example.notifications.PriceAlertNotifier
import com.example.ui.components.CreatePriceAlertDialog
import com.example.ui.components.Formatters
import com.example.ui.components.IntradayStockCard
import com.example.ui.components.PriceAlertsSectionCard
import com.example.ui.components.StockSortBar
import com.example.ui.components.TradingViewDisplayMode
import com.example.ui.components.TradingViewMultiModeContainer
import com.example.ui.components.rememberPersistedTradingViewMode
import com.example.ui.components.toMultiModeStockItem
import com.example.data.repository.FeedFreshnessStatus
import com.example.data.repository.FeedStatusSnapshot
import com.example.ui.theme.LocalMarketColors
import com.example.ui.theme.TabularPriceStyle
import com.example.util.MarketHoursUtil
import java.util.Locale

@Composable
fun WatchlistScreen(
    watchlistStocks: List<IntradayStock>,
    onStockClick: (String) -> Unit,
    onToggleWatchlist: (String) -> Unit,
    onBrowseScreener: () -> Unit,
    modifier: Modifier = Modifier,
    isCloudSynced: Boolean = false,
    isOffline: Boolean = false,
    lastSyncedMillis: Long = 0L,
    initialSortState: HoldingSortState = HoldingSortState(),
    allStocks: List<IntradayStock> = emptyList(),
    watchlistSymbols: Set<String> = emptySet(),
    priceAlerts: List<StockPriceAlert> = emptyList(),
    onCreatePriceAlert: (IntradayStock, Double, PriceAlertType) -> Unit = { _, _, _ -> },
    onTogglePriceAlert: (String) -> Unit = {},
    onRearmPriceAlert: (String) -> Unit = {},
    onDeletePriceAlert: (String) -> Unit = {},
    marketRepository: com.example.data.repository.MarketRepository? = null,
    feedStatus: FeedStatusSnapshot? = null
) {
    var sortState by remember { mutableStateOf(initialSortState) }
    var selectedVgMetric by rememberSaveable { mutableStateOf<VolumeGainerMetric?>(null) }
    var showVgMenu by remember { mutableStateOf(false) }
    var showAddSymbolDialog by remember { mutableStateOf(false) }
    var createAlertTargetStock by remember { mutableStateOf<IntradayStock?>(null) }
    var manageAlertsTargetStock by remember { mutableStateOf<IntradayStock?>(null) }
    val marketColors = LocalMarketColors.current
    val context = LocalContext.current
    var hasNotificationPermission by remember {
        mutableStateOf(PriceAlertNotifier.hasNotificationPermission(context))
    }
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasNotificationPermission = granted || PriceAlertNotifier.hasNotificationPermission(context)
    }

    fun ensureNotificationPermission() {
        val allowed = PriceAlertNotifier.hasNotificationPermission(context)
        hasNotificationPermission = allowed
        if (!allowed && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    val alertsBySymbol = remember(priceAlerts) {
        priceAlerts.groupBy { it.symbol.uppercase(Locale.US) }
    }

    val effectiveWatchlistSymbols = remember(watchlistSymbols, watchlistStocks) {
        if (watchlistSymbols.isNotEmpty()) watchlistSymbols
        else watchlistStocks.mapTo(HashSet()) { it.metadata.symbol }
    }

    createAlertTargetStock?.let { targetStock ->
        CreatePriceAlertDialog(
            ticker = targetStock.metadata.ticker,
            currentPrice = targetStock.lastPrice,
            onDismiss = { createAlertTargetStock = null },
            onConfirm = { targetPrice, alertType ->
                ensureNotificationPermission()
                onCreatePriceAlert(targetStock, targetPrice, alertType)
                createAlertTargetStock = null
            }
        )
    }

    manageAlertsTargetStock?.let { targetStock ->
        val stockAlerts = alertsBySymbol[targetStock.metadata.symbol.uppercase(Locale.US)].orEmpty()
        AlertDialog(
            onDismissRequest = { manageAlertsTargetStock = null },
            modifier = Modifier.testTag("watchlist_manage_alerts_dialog"),
            title = {
                Text(
                    text = "Price Target Alerts • ${targetStock.metadata.ticker}",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                ) {
                    PriceAlertsSectionCard(
                        ticker = targetStock.metadata.ticker,
                        currentPrice = targetStock.lastPrice,
                        alerts = stockAlerts,
                        hasNotificationPermission = hasNotificationPermission,
                        feedbackMessage = null,
                        onOpenCreateDialog = {
                            manageAlertsTargetStock = null
                            createAlertTargetStock = targetStock
                        },
                        onToggleAlert = onTogglePriceAlert,
                        onRearmAlert = onRearmPriceAlert,
                        onDeleteAlert = onDeletePriceAlert,
                        onRequestNotificationPermission = ::ensureNotificationPermission,
                        onDismissFeedback = {}
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { manageAlertsTargetStock = null },
                    modifier = Modifier.testTag("watchlist_manage_alerts_done")
                ) {
                    Text("Done")
                }
            }
        )
    }

    if (showAddSymbolDialog) {
        WatchlistAddSymbolDialog(
            allStocks = allStocks,
            watchlistSymbols = effectiveWatchlistSymbols,
            onToggleSymbol = onToggleWatchlist,
            onDismiss = { showAddSymbolDialog = false }
        )
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 3.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                modifier = Modifier.weight(1f)
            ) {
                Text(
                    text = "Watchlist",
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold
                    ),
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = if (isOffline && lastSyncedMillis > 0L) {
                        "• Offline ${Formatters.formatUpdatedTime(lastSyncedMillis)}"
                    } else {
                        "• Pinned NSE"
                    },
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    color = if (isOffline) marketColors.signalAmber else marketColors.subtleText,
                    maxLines = 1
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                    onClick = { showAddSymbolDialog = true },
                    modifier = Modifier.testTag("watchlist_add_symbol_button")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = "Add stock to watchlist",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(12.dp)
                        )
                        Text(
                            text = "Add",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
                val resolvedFeed = feedStatus ?: run {
                    val open = MarketHoursUtil.isIndianMarketOpen()
                    val status = when {
                        !open -> FeedFreshnessStatus.CLOSED
                        isOffline -> FeedFreshnessStatus.STALE
                        else -> FeedFreshnessStatus.UNVERIFIED
                    }
                    FeedStatusSnapshot(
                        status = status,
                        fetchedAtMillis = lastSyncedMillis,
                        exchangeTimestampMillis = 0L,
                        hasFetchFailed = isOffline
                    )
                }
                val isLiveNow = !isOffline && resolvedFeed.status == FeedFreshnessStatus.LIVE
                val isErrorNow = isOffline || resolvedFeed.status == FeedFreshnessStatus.STALE
                val isWarnNow = resolvedFeed.status == FeedFreshnessStatus.DELAYED ||
                    resolvedFeed.status == FeedFreshnessStatus.UNVERIFIED
                val closeTs = resolvedFeed.exchangeTimestampMillis.takeIf { it > 0L } ?: lastSyncedMillis
                val badgeBg = when {
                    isLiveNow -> marketColors.gainContainer
                    isErrorNow -> MaterialTheme.colorScheme.errorContainer
                    isWarnNow -> marketColors.signalAmberContainer
                    else -> MaterialTheme.colorScheme.surfaceVariant
                }
                val badgeFg = when {
                    isLiveNow -> marketColors.gain
                    isErrorNow -> MaterialTheme.colorScheme.error
                    isWarnNow -> marketColors.signalAmber
                    else -> marketColors.subtleText
                }
                val badgeText = when {
                    isOffline -> "STALE"
                    resolvedFeed.status == FeedFreshnessStatus.LIVE -> "LIVE"
                    resolvedFeed.status == FeedFreshnessStatus.DELAYED -> "DELAYED"
                    resolvedFeed.status == FeedFreshnessStatus.STALE -> "STALE"
                    resolvedFeed.status == FeedFreshnessStatus.UNVERIFIED -> "UNVERIFIED"
                    closeTs > 0L -> "CLOSED • ${Formatters.formatUpdatedTime(closeTs)}"
                    else -> "CLOSED"
                }
                val pulseAlpha = if (isLiveNow) {
                    val transition = rememberInfiniteTransition(label = "watchlist_live_pulse")
                    val animated by transition.animateFloat(
                        initialValue = 1f,
                        targetValue = 0.25f,
                        animationSpec = infiniteRepeatable(
                            animation = tween(durationMillis = 750),
                            repeatMode = RepeatMode.Reverse
                        ),
                        label = "watchlist_live_alpha"
                    )
                    animated
                } else {
                    1f
                }
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = badgeBg,
                    modifier = Modifier.testTag("watchlist_feed_status_badge")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(5.dp)
                                .alpha(pulseAlpha)
                                .clip(CircleShape)
                                .background(badgeFg)
                        )
                        Text(
                            text = badgeText,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                            fontWeight = FontWeight.Bold,
                            color = badgeFg,
                            maxLines = 1
                        )
                    }
                }
            }
        }

        if (watchlistStocks.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Image(
                    painter = painterResource(id = R.drawable.img_watchlist_empty_1794715887505),
                    contentDescription = "Intraday radar chart illustration",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .widthIn(max = 320.dp)
                        .fillMaxWidth()
                        .height(190.dp)
                        .clip(RoundedCornerShape(20.dp))
                )
                Spacer(modifier = Modifier.height(20.dp))
                Text(
                    text = stringResource(R.string.empty_watchlist_title),
                    style = MaterialTheme.typography.titleLarge,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.empty_watchlist_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = marketColors.subtleText,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.widthIn(max = 340.dp)
                )
                Spacer(modifier = Modifier.height(20.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Button(
                        onClick = { showAddSymbolDialog = true },
                        modifier = Modifier.testTag("watchlist_empty_add_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.size(4.dp))
                        Text("Add Symbol")
                    }
                    OutlinedButton(
                        onClick = onBrowseScreener,
                        modifier = Modifier.testTag("watchlist_browse_button")
                    ) {
                        Text("Screener")
                    }
                }
            }
        } else {
            val avgChange = watchlistStocks.map { it.changePercent }.average()
            val bullishCount = watchlistStocks.count { it.technicals.primarySignal.isBullish == true }

            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, marketColors.cardBorder),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    SummaryMetric("Pinned", "${watchlistStocks.size} Stocks")
                    SummaryMetric(
                        "Avg Move",
                        Formatters.formatSignedPercent(avgChange),
                        valueColor = if (avgChange >= 0) marketColors.gain else marketColors.loss
                    )
                    SummaryMetric("Bullish Setups", "$bullishCount / ${watchlistStocks.size}", marketColors.gain)
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            val hubScores by TechnicalScoreHub.scores.collectAsStateWithLifecycle()
            val vgMap by VolumeGainerEngine.results.collectAsStateWithLifecycle()
            val sortedWatchlist = remember(watchlistStocks, sortState, hubScores, selectedVgMetric, vgMap) {
                val unique = watchlistStocks.distinctBy { it.metadata.symbol }
                val activeVg = selectedVgMetric
                if (activeVg != null) {
                    return@remember unique.sortedWith(
                        compareBy<IntradayStock> { stock ->
                            val v = VolumeGainerEngine.resolve(vgMap, stock.metadata.symbol)
                                ?.changePercentFor(activeVg)
                            v == null || !v.isFinite()
                        }.thenByDescending { stock ->
                            VolumeGainerEngine.resolve(vgMap, stock.metadata.symbol)
                                ?.changePercentFor(activeVg)
                                ?.takeIf { it.isFinite() }
                                ?: Double.NEGATIVE_INFINITY
                        }.thenBy { it.metadata.ticker.uppercase(Locale.US) }
                    )
                }
                when (sortState.field) {
                    HoldingSortField.DEFAULT -> unique
                    HoldingSortField.PERCENT_GAIN,
                    HoldingSortField.DAY_CHANGE -> {
                        val comparator = if (sortState.descending) {
                            compareByDescending<IntradayStock> { it.changePercent }
                                .thenBy { it.metadata.ticker.uppercase() }
                        } else {
                            compareBy<IntradayStock> { it.changePercent }
                                .thenBy { it.metadata.ticker.uppercase() }
                        }
                        unique.sortedWith(comparator)
                    }
                    HoldingSortField.VG_SCORE -> {
                        val comparator = if (sortState.descending) {
                            compareBy<IntradayStock> {
                                VolumeGainerEngine.resolve(vgMap, it.metadata.symbol)?.hasData != true
                            }.thenByDescending {
                                VolumeGainerEngine.resolve(vgMap, it.metadata.symbol)?.vgScore ?: -1
                            }.thenBy { it.metadata.ticker.uppercase() }
                        } else {
                            compareBy<IntradayStock> {
                                VolumeGainerEngine.resolve(vgMap, it.metadata.symbol)?.hasData != true
                            }.thenBy {
                                VolumeGainerEngine.resolve(vgMap, it.metadata.symbol)?.vgScore ?: Int.MAX_VALUE
                            }.thenBy { it.metadata.ticker.uppercase() }
                        }
                        unique.sortedWith(comparator)
                    }
                    HoldingSortField.COMBINED_SCORE -> {
                        val comparator = if (sortState.descending) {
                            compareByDescending<IntradayStock> {
                                val ts = TechnicalScoreHub.resolve(hubScores, it.metadata.symbol, "15m")?.score
                                    ?: TechnicalScoreHub.resolve(hubScores, it.metadata.symbol, "1D")?.score
                                    ?: it.technicals.technicalScore
                                ts + it.fundamentalSummary.fundamentalScore + it.returnSummary.returnScore
                            }.thenBy { it.metadata.ticker.uppercase() }
                        } else {
                            compareBy<IntradayStock> {
                                val ts = TechnicalScoreHub.resolve(hubScores, it.metadata.symbol, "15m")?.score
                                    ?: TechnicalScoreHub.resolve(hubScores, it.metadata.symbol, "1D")?.score
                                    ?: it.technicals.technicalScore
                                ts + it.fundamentalSummary.fundamentalScore + it.returnSummary.returnScore
                            }.thenBy { it.metadata.ticker.uppercase() }
                        }
                        unique.sortedWith(comparator)
                    }
                    HoldingSortField.PRICE -> {
                        val comparator = if (sortState.descending) {
                            compareByDescending<IntradayStock> { it.lastPrice }
                                .thenBy { it.metadata.ticker.uppercase() }
                        } else {
                            compareBy<IntradayStock> { it.lastPrice }
                                .thenBy { it.metadata.ticker.uppercase() }
                        }
                        unique.sortedWith(comparator)
                    }
                    HoldingSortField.SYMBOL -> {
                        val comparator = if (sortState.descending) {
                            compareByDescending<IntradayStock> { it.metadata.ticker.uppercase() }
                                .thenByDescending { it.metadata.symbol.uppercase() }
                        } else {
                            compareBy<IntradayStock> { it.metadata.ticker.uppercase() }
                                .thenBy { it.metadata.symbol.uppercase() }
                        }
                        unique.sortedWith(comparator)
                    }
                }
            }

            val (viewMode, onSelectViewMode) = rememberPersistedTradingViewMode(
                tabKey = "watchlist",
                defaultMode = TradingViewDisplayMode.TABLE
            )
            val multiModeItems = remember(sortedWatchlist) {
                sortedWatchlist.map { it.toMultiModeStockItem() }
            }

            TradingViewMultiModeContainer(
                tabKey = "watchlist",
                items = multiModeItems,
                selectedMode = viewMode,
                onSelectMode = onSelectViewMode,
                isPortfolio = false,
                marketRepository = marketRepository,
                onStockClick = onStockClick,
                watchlistSymbols = effectiveWatchlistSymbols,
                onToggleWatchlist = onToggleWatchlist,
                switcherPadding = PaddingValues(horizontal = 12.dp, vertical = 2.dp),
                modifier = Modifier.weight(1f)
            ) {
                Column(modifier = Modifier.fillMaxSize()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        StockSortBar(
                            sortState = if (selectedVgMetric == null) sortState else HoldingSortState(),
                            onSelectField = { field ->
                                selectedVgMetric = null
                                sortState = sortState.nextFor(field)
                            },
                            tagPrefix = "watchlist",
                            fields = listOf(
                                HoldingSortField.DEFAULT,
                                HoldingSortField.PERCENT_GAIN,
                                HoldingSortField.VG_SCORE,
                                HoldingSortField.PRICE,
                                HoldingSortField.SYMBOL
                            ),
                            compact = true,
                            modifier = Modifier.weight(1f)
                        )
                        Box {
                            val vgActive = selectedVgMetric != null
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = if (vgActive) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surface
                                },
                                border = BorderStroke(
                                    width = 1.dp,
                                    color = if (vgActive) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        marketColors.cardBorder
                                    }
                                ),
                                onClick = { showVgMenu = true },
                                modifier = Modifier.testTag("watchlist_vg_dropdown_button")
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                ) {
                                    Text(
                                        text = selectedVgMetric?.let { "VG: ${it.shortLabel}" } ?: "Volume Gainer",
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                        fontWeight = if (vgActive) FontWeight.Bold else FontWeight.Medium,
                                        color = if (vgActive) {
                                            MaterialTheme.colorScheme.onPrimaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.onSurface
                                        },
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                    Icon(
                                        imageVector = Icons.Rounded.ArrowDropDown,
                                        contentDescription = "Select Volume Gainer sort metric",
                                        tint = if (vgActive) MaterialTheme.colorScheme.primary else marketColors.subtleText,
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                            }
                            DropdownMenu(
                                expanded = showVgMenu,
                                onDismissRequest = { showVgMenu = false }
                            ) {
                                if (vgActive) {
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                text = "Clear Volume Gainer sort",
                                                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                                                color = marketColors.subtleText
                                            )
                                        },
                                        onClick = {
                                            selectedVgMetric = null
                                            showVgMenu = false
                                        },
                                        modifier = Modifier.testTag("watchlist_vg_clear")
                                    )
                                    HorizontalDivider()
                                }
                                VolumeGainerMetric.entries.forEach { metric ->
                                    val isSelected = metric == selectedVgMetric
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                text = metric.label,
                                                style = MaterialTheme.typography.bodySmall.copy(
                                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                                                ),
                                                color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                            )
                                        },
                                        trailingIcon = if (isSelected) {
                                            {
                                                Icon(
                                                    imageVector = Icons.Rounded.Check,
                                                    contentDescription = "Selected",
                                                    tint = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.size(15.dp)
                                                )
                                            }
                                        } else null,
                                        onClick = {
                                            selectedVgMetric = metric
                                            showVgMenu = false
                                        },
                                        modifier = Modifier.testTag("watchlist_vg_${metric.name.lowercase(Locale.US)}")
                                    )
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(6.dp))

                    val listState = rememberLazyListState()
                    LazyColumn(
                        state = listState,
                        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .testTag("watchlist_items_list")
                    ) {
                        items(
                            items = sortedWatchlist,
                            key = { it.metadata.symbol },
                            contentType = { "watchlist_stock_card" }
                        ) { stock ->
                            val stockAlerts = alertsBySymbol[stock.metadata.symbol.uppercase(Locale.US)].orEmpty()
                            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                IntradayStockCard(
                                    stock = stock,
                                    isPinned = true,
                                    onClick = { onStockClick(stock.metadata.symbol) },
                                    onTogglePin = { onToggleWatchlist(stock.metadata.symbol) }
                                )
                                WatchlistPriceAlertStrip(
                                    stock = stock,
                                    alerts = stockAlerts,
                                    activeVgMetric = selectedVgMetric,
                                    activeVgValuePct = selectedVgMetric?.let { metric ->
                                        VolumeGainerEngine.resolve(vgMap, stock.metadata.symbol)?.changePercentFor(metric)
                                    },
                                    onAddAlert = {
                                        ensureNotificationPermission()
                                        createAlertTargetStock = stock
                                    },
                                    onManageAlerts = { manageAlertsTargetStock = stock }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WatchlistPriceAlertStrip(
    stock: IntradayStock,
    alerts: List<StockPriceAlert>,
    activeVgMetric: VolumeGainerMetric? = null,
    activeVgValuePct: Double? = null,
    onAddAlert: () -> Unit,
    onManageAlerts: () -> Unit
) {
    val marketColors = LocalMarketColors.current
    val activeAlerts = alerts.filter { it.isEnabled && !it.isTriggered }
    val triggeredAlerts = alerts.filter { it.isTriggered }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp)
            .testTag("watchlist_alert_strip_${stock.metadata.ticker}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .horizontalScroll(rememberScrollState()),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            if (activeVgMetric != null) {
                val validPct = activeVgValuePct?.takeIf { it.isFinite() }
                val (vgFg, vgBg) = when {
                    validPct == null -> marketColors.subtleText to MaterialTheme.colorScheme.surfaceVariant
                    validPct > 0.0 -> marketColors.gain to marketColors.gainContainer
                    validPct < 0.0 -> marketColors.loss to marketColors.lossContainer
                    else -> marketColors.subtleText to MaterialTheme.colorScheme.surfaceVariant
                }
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = vgBg,
                    modifier = Modifier.testTag("watchlist_vg_pill_${stock.metadata.ticker}")
                ) {
                    Text(
                        text = "${activeVgMetric.shortLabel} ${VolumeGainerEngine.formatCompactPercent(validPct)}",
                        style = TabularPriceStyle.copy(fontSize = 9.5.sp, fontWeight = FontWeight.Bold),
                        color = vgFg,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                    )
                }
            }
            if (alerts.isEmpty()) {
                if (activeVgMetric == null) {
                    Text(
                        text = "No target alert set",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = marketColors.subtleText
                    )
                }
            } else {
                val preview = (activeAlerts + triggeredAlerts).ifEmpty { alerts }.take(3)
                preview.forEach { alert ->
                    val isBuy = alert.alertType == PriceAlertType.BUY
                    val cmp = if (isBuy) "≤" else "≥"
                    val (fg, bg) = when {
                        alert.isTriggered -> marketColors.signalAmber to marketColors.signalAmberContainer
                        !alert.isEnabled -> marketColors.subtleText to MaterialTheme.colorScheme.surfaceVariant
                        isBuy -> marketColors.gain to marketColors.gainContainer
                        else -> marketColors.loss to marketColors.lossContainer
                    }
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = bg,
                        onClick = onManageAlerts,
                        modifier = Modifier.testTag("watchlist_alert_pill_${alert.id}")
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.NotificationsActive,
                                contentDescription = "Manage price target alert for ${stock.metadata.ticker}",
                                tint = fg,
                                modifier = Modifier.size(11.dp)
                            )
                            Text(
                                text = if (alert.isTriggered) {
                                    "HIT ${alert.alertType.label} ₹${Formatters.formatNumber(alert.targetPrice)}"
                                } else {
                                    "${alert.alertType.label} $cmp ₹${Formatters.formatNumber(alert.targetPrice)}"
                                },
                                style = TabularPriceStyle.copy(fontSize = 9.5.sp, fontWeight = FontWeight.Bold),
                                color = fg,
                                maxLines = 1
                            )
                        }
                    }
                }
                if (alerts.size > 3) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        onClick = onManageAlerts
                    ) {
                        Text(
                            text = "+${alerts.size - 3}",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp, fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
            }
        }

        Surface(
            shape = RoundedCornerShape(999.dp),
            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
            onClick = if (alerts.isNotEmpty()) onManageAlerts else onAddAlert,
            modifier = Modifier.testTag("watchlist_set_alert_${stock.metadata.ticker}")
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp),
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.AddAlert,
                    contentDescription = "Set custom price target alert for ${stock.metadata.ticker}",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(12.dp)
                )
                Text(
                    text = if (alerts.isNotEmpty()) "Alerts (${alerts.size})" else "Set Target",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold
                    ),
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun WatchlistAddSymbolDialog(
    allStocks: List<IntradayStock>,
    watchlistSymbols: Set<String>,
    onToggleSymbol: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val marketColors = LocalMarketColors.current
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val searchFocusRequester = remember { FocusRequester() }
    var queryFieldValue by rememberSaveable(stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue(""))
    }
    val query = queryFieldValue.text

    val matches = remember(allStocks, query) {
        val q = query.trim().lowercase(Locale.ROOT)
        val filtered = if (q.isEmpty()) {
            allStocks.asSequence().take(30).toList()
        } else {
            val tokens = q.split(Regex("\\s+")).filter { it.isNotEmpty() }
            allStocks.asSequence()
                .filter { stock ->
                    val haystack = "${stock.metadata.ticker} ${stock.metadata.symbol} ${stock.metadata.companyName}".lowercase(Locale.ROOT)
                    tokens.all { token -> haystack.contains(token) }
                }
                .sortedWith(
                    compareByDescending<IntradayStock> {
                        it.metadata.ticker.equals(q, ignoreCase = true) ||
                            it.metadata.symbol.equals(q, ignoreCase = true)
                    }.thenByDescending {
                        it.metadata.ticker.startsWith(q, ignoreCase = true)
                    }.thenByDescending {
                        it.metadata.companyName.startsWith(q, ignoreCase = true)
                    }.thenByDescending {
                        it.metadata.marketCapCr
                    }
                )
                .take(40)
                .toList()
        }
        filtered
    }

    val manualSymbolCandidate = remember(query, matches) {
        val raw = query.trim().uppercase(Locale.ROOT).replace(" ", "")
        if (raw.length < 2 || matches.any {
                it.metadata.ticker.equals(raw, ignoreCase = true) ||
                    it.metadata.symbol.equals(raw, ignoreCase = true)
            }
        ) {
            null
        } else {
            if (raw.endsWith(".NS") || raw.endsWith(".BO")) raw else "$raw.NS"
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("watchlist_add_dialog"),
        title = {
            Text(
                text = "Add / Remove Watchlist Stocks",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                OutlinedTextField(
                    value = queryFieldValue,
                    onValueChange = { queryFieldValue = it },
                    placeholder = { Text("Search symbol or company (e.g. TCS, INFY)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Text,
                        autoCorrectEnabled = false,
                        imeAction = ImeAction.Search
                    ),
                    keyboardActions = KeyboardActions(
                        onSearch = {
                            focusManager.clearFocus()
                            keyboardController?.hide()
                        }
                    ),
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                    },
                    trailingIcon = {
                        if (query.isNotEmpty()) {
                            IconButton(
                                onClick = {
                                    queryFieldValue = TextFieldValue(text = "", selection = TextRange.Zero)
                                },
                                modifier = Modifier.size(28.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Clear symbol search",
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(searchFocusRequester)
                        .testTag("watchlist_symbol_search_input")
                )

                if (manualSymbolCandidate != null) {
                    val alreadyPinned = manualSymbolCandidate in watchlistSymbols
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f),
                        onClick = { onToggleSymbol(manualSymbolCandidate) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("watchlist_manual_add_btn")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (alreadyPinned) {
                                    "Remove $manualSymbolCandidate"
                                } else {
                                    "Add \"$manualSymbolCandidate\" to Watchlist"
                                },
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Icon(
                                imageVector = if (alreadyPinned) Icons.Rounded.Check else Icons.Rounded.Add,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }

                if (matches.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 16.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (allStocks.isEmpty()) {
                                "Market quotes loading… type a ticker above to add."
                            } else {
                                "No matching symbols found."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = marketColors.subtleText,
                            textAlign = TextAlign.Center
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 300.dp)
                            .testTag("watchlist_symbol_picker_list"),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        items(matches, key = { it.metadata.symbol }) { stock ->
                            val isPinned = stock.metadata.symbol in watchlistSymbols
                            val isGain = stock.changePercent >= 0.0
                            val changeColor = if (isGain) marketColors.gain else marketColors.loss
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { onToggleSymbol(stock.metadata.symbol) }
                                    .padding(horizontal = 6.dp, vertical = 7.dp)
                                    .testTag("watchlist_picker_row_${stock.metadata.ticker}"),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Text(
                                            text = stock.metadata.ticker,
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1
                                        )
                                        Text(
                                            text = stock.metadata.exchange,
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                                            color = marketColors.subtleText
                                        )
                                    }
                                    Text(
                                        text = stock.metadata.companyName,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = marketColors.subtleText,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Column(horizontalAlignment = Alignment.End) {
                                        Text(
                                            text = Formatters.formatInr(stock.lastPrice),
                                            style = TabularPriceStyle.copy(
                                                fontSize = 11.5.sp,
                                                fontWeight = FontWeight.SemiBold
                                            ),
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        Text(
                                            text = Formatters.formatSignedPercent(stock.changePercent),
                                            style = TabularPriceStyle.copy(
                                                fontSize = 10.5.sp,
                                                fontWeight = FontWeight.Bold
                                            ),
                                            color = changeColor
                                        )
                                    }

                                    Surface(
                                        shape = RoundedCornerShape(999.dp),
                                        color = if (isPinned) {
                                            marketColors.gainContainer
                                        } else {
                                            MaterialTheme.colorScheme.surfaceVariant
                                        },
                                        onClick = { onToggleSymbol(stock.metadata.symbol) },
                                        modifier = Modifier.testTag("watchlist_picker_toggle_${stock.metadata.ticker}")
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                        ) {
                                            Icon(
                                                imageVector = if (isPinned) Icons.Rounded.Check else Icons.Rounded.Add,
                                                contentDescription = if (isPinned) {
                                                    "Remove ${stock.metadata.ticker}"
                                                } else {
                                                    "Add ${stock.metadata.ticker}"
                                                },
                                                tint = if (isPinned) marketColors.gain else MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(13.dp)
                                            )
                                            Text(
                                                text = if (isPinned) "Added" else "Add",
                                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                                fontWeight = FontWeight.Bold,
                                                color = if (isPinned) marketColors.gain else MaterialTheme.colorScheme.primary
                                            )
                                        }
                                    }
                                }
                            }
                            HorizontalDivider(
                                thickness = 0.5.dp,
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("watchlist_add_dialog_done")
            ) {
                Text("Done")
            }
        }
    )
}

@Composable
private fun SummaryMetric(
    label: String,
    value: String,
    valueColor: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.onSurface
) {
    Column {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = LocalMarketColors.current.subtleText
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = value,
            style = TabularPriceStyle.copy(fontSize = 14.sp, fontWeight = FontWeight.Bold),
            color = valueColor
        )
    }
}

