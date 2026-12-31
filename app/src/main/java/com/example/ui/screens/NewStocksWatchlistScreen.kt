package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.repository.AtomicMarketSnapshotHub
import com.example.data.repository.MarketRepository
import com.example.data.repository.QuoteHub
import com.example.domain.indicator.ExchangeDeduplicator
import com.example.domain.model.ChartPeriodTimeframe
import com.example.domain.model.FundamentalMetrics
import com.example.domain.model.FundamentalSummary
import com.example.domain.model.IntradaySignal
import com.example.domain.model.IntradayStock
import com.example.domain.model.MarketCapCategory
import com.example.domain.model.OhlcCandle
import com.example.domain.model.PivotLevels
import com.example.domain.model.ScoreRating
import com.example.domain.model.StockMetadata
import com.example.domain.model.TechnicalSummary
import com.example.notifications.NewDetectedStockEntry
import com.example.notifications.ScreenerNewStockAlertTracker
import com.example.ui.components.IntradayStockCard
import com.example.ui.components.MultiModeStockItem
import com.example.ui.components.TradingViewCompactHeatmap
import com.example.ui.components.TradingViewCompactTable
import com.example.ui.components.TradingViewDisplayMode
import com.example.ui.components.TradingViewModeSwitcherBar
import com.example.ui.components.TradingViewWideChartsList
import com.example.ui.components.applyCached52WeekRange
import com.example.ui.components.applyLiveQuoteSnapshot
import com.example.ui.components.rememberPersistedTradingViewMode
import com.example.ui.components.toMultiModeStockItem
import com.example.data.local.AiStockCacheStore
import com.example.domain.indicator.StockLocalSwotBullets
import com.example.domain.indicator.StockValuationRow
import com.example.domain.indicator.UnifiedScoreEngine
import com.example.domain.indicator.ValuationDivergenceStatus
import com.example.ui.components.UnifiedStockAnalyzeSheet
import com.example.ui.viewmodel.QuickAiUiState
import com.example.ui.theme.LocalMarketColors
import com.example.ui.theme.TabularPriceStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

private const val NEW_STOCKS_TAB_KEY = "new_stocks_watchlist"

@Composable
fun NewStocksWatchlistScreen(
    entries: List<NewDetectedStockEntry>,
    allStocks: List<IntradayStock>,
    onStockClick: (String) -> Unit,
    onRemoveStock: (String) -> Unit,
    @Suppress("UNUSED_PARAMETER") onClearAll: () -> Unit,
    onBrowseScreener: () -> Unit,
    modifier: Modifier = Modifier,
    marketRepository: MarketRepository? = null,
    watchlistSymbols: Set<String> = emptySet(),
    onToggleWatchlist: ((String) -> Unit)? = null,
    quickAiStates: Map<String, QuickAiUiState> = emptyMap(),
    onRunQuickAiRow: ((StockValuationRow) -> Unit)? = null
) {
    val marketColors = LocalMarketColors.current
    var analyzeSymbol by remember { mutableStateOf<String?>(null) }
    val (selectedMode, onSelectMode) = rememberPersistedTradingViewMode(
        tabKey = NEW_STOCKS_TAB_KEY,
        defaultMode = TradingViewDisplayMode.TABLE
    )
    val liveBySymbol = remember(allStocks) {
        allStocks.associateBy { it.metadata.symbol.uppercase(Locale.US) }
    }
    val liveByTicker = remember(allStocks) {
        HashMap<String, IntradayStock>(allStocks.size * 2).apply {
            for (stock in allStocks) {
                val norm = ExchangeDeduplicator.normalizeTicker(stock.metadata.ticker, stock.metadata.symbol)
                if (norm.isNotEmpty()) {
                    val prev = this[norm]
                    if (prev == null || stock.lastUpdatedMillis > prev.lastUpdatedMillis) {
                        this[norm] = stock
                    }
                }
            }
        }
    }
    val orderedEntries = remember(entries) {
        ScreenerNewStockAlertTracker.mergeNewDetectedWatchlist(
            existing = emptyList(),
            additions = entries,
            maxItems = 500
        )
    }

    // Strict zero-network cache map used lazily by visible Cards when liveStock.candles is empty.
    val cachedCardCandles = remember { mutableStateMapOf<String, List<OhlcCandle>>() }

    val atomicSnapshot by AtomicMarketSnapshotHub.snapshot.collectAsStateWithLifecycle()
    val liveQuotes = atomicSnapshot.liveQuotes
    val ranges52W = atomicSnapshot.ranges52W

    // Populate cached 52W High/Low ranges from locally cached daily candles (0 network calls).
    LaunchedEffect(orderedEntries, marketRepository) {
        if (marketRepository == null || orderedEntries.isEmpty()) return@LaunchedEffect
        withContext(Dispatchers.IO) {
            for (entry in orderedEntries) {
                val existing = AtomicMarketSnapshotHub.resolve52WeekRange(
                    AtomicMarketSnapshotHub.ranges52W.value,
                    entry.symbol
                )
                if (existing != null) continue
                val querySymbol = when {
                    entry.symbol.contains('.') -> entry.symbol
                    entry.exchange.equals("BSE", ignoreCase = true) -> "${entry.symbol}.BO"
                    else -> "${entry.symbol}.NS"
                }
                val altSymbol = when {
                    querySymbol.endsWith(".NS", ignoreCase = true) ->
                        "${querySymbol.substringBeforeLast('.')}.BO"
                    querySymbol.endsWith(".BO", ignoreCase = true) ->
                        "${querySymbol.substringBeforeLast('.')}.NS"
                    else -> null
                }
                val cached = runCatching {
                    marketRepository.getCachedDailyCandlesForSr(querySymbol)
                        .ifEmpty {
                            if (querySymbol != entry.symbol) {
                                marketRepository.getCachedDailyCandlesForSr(entry.symbol)
                            } else emptyList()
                        }
                        .ifEmpty {
                            if (altSymbol != null) {
                                marketRepository.getCachedDailyCandlesForSr(altSymbol)
                            } else emptyList()
                        }
                }.getOrNull().orEmpty()
                if (cached.isNotEmpty()) {
                    AtomicMarketSnapshotHub.record52WeekRangeFromCandles(entry.symbol, cached)
                }
            }
        }
    }

    val multiModeItems = remember(orderedEntries, liveBySymbol, liveByTicker, liveQuotes, ranges52W) {
        orderedEntries.map { entry ->
            val symUpper = entry.symbol.uppercase(Locale.US)
            val normTicker = ExchangeDeduplicator.normalizeTicker(entry.ticker, entry.symbol)
            val liveStock = liveBySymbol[symUpper] ?: liveByTicker[normTicker]
            val mergedScreenerLabel = entry.mergedScreenerNames().joinToString(" • ").ifBlank { null }
            val baseItem = if (liveStock != null) {
                liveStock.toMultiModeStockItem().copy(
                    symbol = entry.symbol,
                    ltp = liveStock.lastPrice.takeIf { it.isFinite() && it > 0.0 } ?: entry.detectedPrice,
                    changePct = liveStock.changePercent.takeIf { it.isFinite() } ?: entry.detectedChangePercent,
                    sourceScreenerName = mergedScreenerLabel,
                    detectedAtMillis = entry.detectedAtMillis,
                    matchedGroups = entry.matchedGroups
                )
            } else {
                MultiModeStockItem(
                    symbol = entry.symbol,
                    ticker = entry.ticker.ifBlank { entry.symbol.substringBefore('.') },
                    companyName = entry.companyName.ifBlank { entry.ticker.ifBlank { entry.symbol } },
                    exchange = entry.exchange.ifBlank { "NSE" },
                    ltp = entry.detectedPrice.takeIf { it.isFinite() } ?: 0.0,
                    changePct = entry.detectedChangePercent.takeIf { it.isFinite() } ?: 0.0,
                    sourceScreenerName = mergedScreenerLabel,
                    detectedAtMillis = entry.detectedAtMillis,
                    matchedGroups = entry.matchedGroups
                )
            }
            baseItem
                .applyLiveQuoteSnapshot(QuoteHub.resolveLiveSnapshot(liveQuotes, entry.symbol))
                .applyCached52WeekRange(
                    AtomicMarketSnapshotHub.resolve52WeekRange(ranges52W, entry.symbol)
                )
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .testTag("new_stocks_watchlist_screen")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = stringResource(R.string.new_stocks_watchlist_title),
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold
                    ),
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (orderedEntries.isNotEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = MaterialTheme.colorScheme.primaryContainer
                    ) {
                        Text(
                            text = "${orderedEntries.size}",
                            style = TabularPriceStyle.copy(
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .padding(horizontal = 6.dp, vertical = 1.dp)
                                .testTag("new_stocks_watchlist_count")
                        )
                    }
                }
            }
        }

        if (orderedEntries.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp)
                    .testTag("new_stocks_watchlist_empty"),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(64.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f))
                ) {
                    Icon(
                        imageVector = Icons.Rounded.NotificationsActive,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(30.dp)
                    )
                }
                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    text = stringResource(R.string.new_stocks_watchlist_empty_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.new_stocks_watchlist_empty_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = marketColors.subtleText,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.widthIn(max = 340.dp)
                )
                Spacer(modifier = Modifier.height(18.dp))
                Button(
                    onClick = onBrowseScreener,
                    modifier = Modifier.testTag("new_stocks_open_screener_button")
                ) {
                    Text("Open Screener")
                }
            }
        } else {
            TradingViewModeSwitcherBar(
                selectedMode = selectedMode,
                onSelectMode = onSelectMode,
                tabKey = NEW_STOCKS_TAB_KEY,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
            )

            when (selectedMode) {
                TradingViewDisplayMode.TABLE -> {
                    TradingViewCompactTable(
                        items = multiModeItems,
                        isPortfolio = false,
                        onStockClick = onStockClick,
                        tabKey = NEW_STOCKS_TAB_KEY,
                        showNewStocksColumns = true,
                        onDeleteStock = onRemoveStock,
                        onAnalyzeClick = { sym -> analyzeSymbol = sym },
                        watchlistSymbols = watchlistSymbols,
                        onToggleWatchlist = onToggleWatchlist,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                    )
                }
                TradingViewDisplayMode.CHARTS -> {
                    TradingViewWideChartsList(
                        items = multiModeItems,
                        marketRepository = marketRepository,
                        onStockClick = onStockClick,
                        showEma50And200 = true,
                        showSupportResistanceToggle = true,
                        cacheOnly = true,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                    )
                }
                TradingViewDisplayMode.HEATMAP -> {
                    TradingViewCompactHeatmap(
                        items = multiModeItems,
                        isPortfolio = false,
                        onStockClick = onStockClick,
                        preserveInputOrder = true,
                        showCachedStatsOnTiles = true,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                    )
                }
                TradingViewDisplayMode.CARDS,
                TradingViewDisplayMode.PULSE -> {
                    com.example.ui.components.TradingViewUnifiedCardsList(
                        items = multiModeItems,
                        isPortfolio = false,
                        onStockClick = onStockClick,
                        tabKey = NEW_STOCKS_TAB_KEY,
                        showNewStocksColumns = true,
                        onDeleteStock = onRemoveStock,
                        onAnalyzeClick = { sym -> analyzeSymbol = sym },
                        watchlistSymbols = watchlistSymbols,
                        onToggleWatchlist = onToggleWatchlist,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .testTag("new_stocks_watchlist_list")
                    )
                }
            }
        }
    }

    // On-demand AI Analyze Sheet (strictly zero auto-fetch: AI runs ONLY when user taps Run AI inside the sheet)
    analyzeSymbol?.let { sym ->
        val normKey = AiStockCacheStore.normalizeKey(sym)
        val item = multiModeItems.firstOrNull {
            it.symbol.equals(sym, ignoreCase = true) ||
                AiStockCacheStore.normalizeKey(it.symbol) == normKey
        }
        val liveStock = liveBySymbol[sym.uppercase(Locale.US)]
            ?: item?.let { liveByTicker[ExchangeDeduplicator.normalizeTicker(it.ticker, it.symbol)] }
        val unified = UnifiedScoreEngine.resolve(atomicSnapshot.unifiedScores, sym)
        if (item != null) {
            val row = remember(sym, item, liveStock, unified) {
                buildExternalValuationRow(item, liveStock, unified)
            }
            UnifiedStockAnalyzeSheet(
                row = row,
                ltp = item.ltp.takeIf { it.isFinite() && it > 0.0 },
                changePct = item.changePct.takeIf { it.isFinite() },
                pnlPct = null,
                quickAiState = quickAiStates[normKey] ?: QuickAiUiState.Idle(),
                onRunQuickAi = { onRunQuickAiRow?.invoke(row) },
                onOpenChart = { targetSym ->
                    analyzeSymbol = null
                    onStockClick(targetSym)
                },
                onDismiss = { analyzeSymbol = null },
                lastUpdatedMillis = liveStock?.lastUpdatedMillis ?: 0L,
                isFromCache = liveStock?.isFromCache ?: true,
                exchangeTimestampMillis = liveStock?.exchangeTimestampMillis ?: 0L
            )
        } else {
            analyzeSymbol = null
        }
    }
}

private fun buildExternalValuationRow(
    item: MultiModeStockItem,
    liveStock: IntradayStock?,
    unified: com.example.domain.indicator.StockScores?
): StockValuationRow {
    val fs = unified?.fsScore ?: item.fs
    val ts = unified?.tsScore ?: item.ts
    val ms = unified?.msScore ?: item.ms
    val rs = unified?.rsScore ?: item.rs
    val ss = unified?.ssScore ?: item.ss
    val mas = unified?.masScore ?: item.mas
    val total = unified?.ossScore ?: unified?.totalScore ?: item.total
    val status = when {
        fs >= 65 && ts >= 60 -> ValuationDivergenceStatus.LEADER
        fs >= 65 && ts < 45 -> ValuationDivergenceStatus.FUND_STRONG_TREND_WEAK
        fs < 45 && ts >= 65 -> ValuationDivergenceStatus.STRETCHED
        fs < 45 && ts < 45 -> ValuationDivergenceStatus.TRAP
        total != null -> ValuationDivergenceStatus.BALANCED
        else -> ValuationDivergenceStatus.UNAVAILABLE
    }
    val emptySwot = StockLocalSwotBullets(
        strengths = emptyList(),
        weaknesses = emptyList(),
        opportunities = emptyList(),
        threats = emptyList()
    )
    return StockValuationRow(
        symbol = item.symbol,
        ticker = item.ticker,
        companyName = item.companyName.ifBlank { item.ticker },
        sector = item.sector.ifBlank { liveStock?.metadata?.sector.orEmpty() }.ifBlank { "General" },
        mappedSectorIndexName = null,
        mappedSectorIndexSymbol = null,
        currentValue = item.ltp.takeIf { it.isFinite() && it > 0.0 } ?: 0.0,
        weightPct = 0.0,
        peRatio = item.peRatio?.takeIf { it.isFinite() } ?: liveStock?.fundamentalSummary?.metrics?.peRatio?.takeIf { it.isFinite() },
        industryPe = null,
        peGapPct = null,
        peg = null,
        rocePct = item.rocePct?.takeIf { it.isFinite() } ?: liveStock?.fundamentalSummary?.metrics?.roicPct?.takeIf { it.isFinite() },
        qoqGrowthPct = item.growthPct?.takeIf { it.isFinite() },
        yoyGrowthPct = item.profitGrowthPct?.takeIf { it.isFinite() },
        vsSectorPct = null,
        vsNiftyPct = null,
        fsScore = fs,
        tsScore = ts,
        msScore = ms,
        rsScore = rs,
        ssScore = ss,
        stockBeta = null,
        return1MPct = null,
        return3MPct = null,
        return1YPct = null,
        status = status,
        localSwot = emptySwot,
        masScore = mas,
        totalScore = total
    )
}

private fun synthesizeWatchlistStock(
    entry: NewDetectedStockEntry,
    candles: List<OhlcCandle>
): IntradayStock {
    val ltp = entry.detectedPrice.takeIf { it.isFinite() && it > 0.0 }
        ?: candles.lastOrNull()?.close?.takeIf { it.isFinite() && it > 0.0 }
        ?: 0.0
    val chgPct = entry.detectedChangePercent.takeIf { it.isFinite() } ?: 0.0
    val prevClose = if (ltp > 0.0 && (1.0 + chgPct / 100.0) > 0.01) {
        ltp / (1.0 + chgPct / 100.0)
    } else {
        candles.firstOrNull()?.open?.takeIf { it.isFinite() && it > 0.0 } ?: ltp
    }
    val dayHigh = candles.maxOfOrNull { it.high }?.takeIf { it.isFinite() && it > 0.0 } ?: ltp
    val dayLow = candles.minOfOrNull { it.low }?.takeIf { it.isFinite() && it > 0.0 } ?: ltp
    val ticker = entry.ticker.ifBlank { entry.symbol.substringBefore('.') }
    val safePivot = ltp.takeIf { it > 0.0 } ?: 1.0
    return IntradayStock(
        metadata = StockMetadata(
            symbol = entry.symbol,
            ticker = ticker,
            companyName = entry.companyName.ifBlank { ticker },
            sector = entry.exchange.ifBlank { "NSE" },
            marketCapCategory = MarketCapCategory.MID,
            marketCapCr = 0L,
            fundamentals = FundamentalMetrics(
                qoqGrowthPct = 0.0,
                qoqYoyGrowthPct = 0.0,
                ttmGrowthPct = 0.0,
                yoyGrowthPct = 0.0,
                peRatio = 0.0,
                roePct = 0.0
            ),
            exchange = entry.exchange.ifBlank { "NSE" }
        ),
        lastPrice = ltp,
        previousClose = prevClose,
        openPrice = candles.firstOrNull()?.open ?: prevClose,
        dayHigh = dayHigh,
        dayLow = dayLow,
        week52High = dayHigh,
        week52Low = dayLow,
        volume = candles.sumOf { it.volume },
        weekAvgVolume = 0L,
        volumeVsWeekAvgPercent = 0.0,
        downFrom52WHighPercent = 0.0,
        upFrom52WLowPercent = 0.0,
        change = ltp - prevClose,
        changePercent = chgPct,
        candles = candles,
        technicals = TechnicalSummary(
            rsi14 = 50.0,
            macdLine = 0.0,
            macdSignal = 0.0,
            macdHistogram = 0.0,
            isMacdBullish = chgPct >= 0.0,
            vwap = ltp,
            vwapSeries = emptyList(),
            ema20Series = emptyList(),
            ema50Series = emptyList(),
            volumeRatio = 1.0,
            pivots = PivotLevels(
                pivot = safePivot,
                r1 = safePivot,
                r2 = safePivot,
                s1 = safePivot,
                s2 = safePivot
            ),
            primarySignal = IntradaySignal.CONSOLIDATING,
            technicalScore = 50,
            technicalRating = ScoreRating.NEUTRAL
        ),
        fundamentalSummary = FundamentalSummary(
            metrics = FundamentalMetrics(
                qoqGrowthPct = 0.0,
                qoqYoyGrowthPct = 0.0,
                ttmGrowthPct = 0.0,
                yoyGrowthPct = 0.0,
                peRatio = 0.0,
                roePct = 0.0
            ),
            fundamentalScore = 50,
            fundamentalRating = ScoreRating.NEUTRAL
        ),
        lastUpdatedMillis = entry.detectedAtMillis,
        isFromCache = true
    )
}
