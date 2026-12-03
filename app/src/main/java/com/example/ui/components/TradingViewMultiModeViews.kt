package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.ArrowDropUp
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.ShowChart
import androidx.compose.material.icons.rounded.TableChart
import androidx.compose.material.icons.rounded.ViewAgenda
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.local.FastLocalStateStore
import com.example.data.repository.MarketRepository
import com.example.domain.model.ChartCandleInterval
import com.example.domain.model.ChartPeriodTimeframe
import com.example.domain.model.IntradayStock
import com.example.domain.model.OhlcCandle
import com.example.ui.theme.LocalMarketColors
import com.example.ui.theme.TabularPriceStyle
import com.example.ui.viewmodel.PortfolioHoldingUi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.abs

enum class TradingViewDisplayMode(val label: String) {
    CARDS("Cards"),
    TABLE("Table"),
    CHARTS("Charts"),
    HEATMAP("Heatmap")
}

enum class MultiChartDrawType(val label: String) {
    CANDLE("Candle"),
    LINE("Line"),
    AREA("Area")
}

enum class MultiChartTimeframeOption(
    val label: String,
    val period: ChartPeriodTimeframe,
    val emaPeriod: ChartPeriodTimeframe,
    val interval: ChartCandleInterval
) {
    M5("5m", ChartPeriodTimeframe.D1, ChartPeriodTimeframe.W1, ChartCandleInterval.M5),
    M15("15m", ChartPeriodTimeframe.W1, ChartPeriodTimeframe.M1, ChartCandleInterval.M15),
    M30("30m", ChartPeriodTimeframe.W1, ChartPeriodTimeframe.M1, ChartCandleInterval.M30),
    H1("1h", ChartPeriodTimeframe.M1, ChartPeriodTimeframe.M3, ChartCandleInterval.H1),
    D1("1D", ChartPeriodTimeframe.M3, ChartPeriodTimeframe.Y1, ChartCandleInterval.D1)
}

data class MultiModeStockItem(
    val symbol: String,
    val ticker: String,
    val companyName: String,
    val exchange: String,
    val ltp: Double,
    val changePct: Double,
    val pnlPct: Double? = null,
    val holdingValue: Double = 0.0,
    val ts: Int = 0,
    val fs: Int = 0,
    val rs: Int? = null,
    val fPct: Double? = null,
    val ss: Int? = null,
    val ms: Int? = null,
    val initialCandles: List<OhlcCandle> = emptyList()
)

fun IntradayStock.toMultiModeStockItem(): MultiModeStockItem {
    val ssSummary = com.example.domain.indicator.ShareholdingScoreCalculator.evaluate(shareholdingPdf)
    return MultiModeStockItem(
        symbol = metadata.symbol,
        ticker = metadata.ticker.ifBlank { metadata.symbol.substringBefore('.') },
        companyName = metadata.companyName,
        exchange = metadata.exchange,
        ltp = lastPrice.takeIf { it.isFinite() } ?: 0.0,
        changePct = changePercent.takeIf { it.isFinite() } ?: 0.0,
        pnlPct = null,
        holdingValue = 0.0,
        ts = technicals.technicalScore,
        fs = fundamentalSummary.fundamentalScore,
        rs = returnSummary.takeIf { it.hasAnyMultiPeriodData }?.returnScore,
        fPct = shareholdingPdf?.qoqChangePct?.takeIf { it.isFinite() },
        ss = ssSummary.takeIf { it.hasData }?.score,
        ms = marginSummary.takeIf { it.hasData }?.score,
        initialCandles = candles
    )
}

fun PortfolioHoldingUi.toMultiModeStockItem(): MultiModeStockItem {
    val st = stock
    val sym = st?.metadata?.symbol ?: holding.symbol
    val tick = st?.metadata?.ticker?.takeIf { it.isNotBlank() } ?: sym.substringBefore('.')
    val price = st?.lastPrice?.takeIf { it.isFinite() && it > 0.0 }
        ?: holding.avgBuyPrice.takeIf { it.isFinite() && it > 0.0 }
        ?: 0.0
    val ssSummary = com.example.domain.indicator.ShareholdingScoreCalculator.evaluate(st?.shareholdingPdf)
    return MultiModeStockItem(
        symbol = sym,
        ticker = tick,
        companyName = st?.metadata?.companyName ?: tick,
        exchange = st?.metadata?.exchange ?: "NSE",
        ltp = price,
        changePct = st?.changePercent?.takeIf { it.isFinite() } ?: 0.0,
        pnlPct = pnlPercent.takeIf { it.isFinite() } ?: 0.0,
        holdingValue = currentValue.takeIf { it.isFinite() && it > 0.0 } ?: 0.0,
        ts = st?.technicals?.technicalScore ?: 0,
        fs = st?.fundamentalSummary?.fundamentalScore ?: 0,
        rs = st?.returnSummary?.takeIf { it.hasAnyMultiPeriodData }?.returnScore,
        fPct = st?.shareholdingPdf?.qoqChangePct?.takeIf { it.isFinite() },
        ss = ssSummary.takeIf { it.hasData }?.score,
        ms = st?.marginSummary?.takeIf { it.hasData }?.score,
        initialCandles = st?.candles.orEmpty()
    )
}

@Composable
fun rememberPersistedTradingViewMode(
    tabKey: String,
    defaultMode: TradingViewDisplayMode = TradingViewDisplayMode.CARDS
): Pair<TradingViewDisplayMode, (TradingViewDisplayMode) -> Unit> {
    val context = LocalContext.current
    val store = remember(context) { FastLocalStateStore(context.applicationContext) }
    var mode by remember(tabKey) {
        val savedName = store.getTabViewType(tabKey)
        val resolved = savedName?.let {
            runCatching { TradingViewDisplayMode.valueOf(it) }.getOrNull()
        } ?: defaultMode
        mutableStateOf(resolved)
    }
    val onSelect: (TradingViewDisplayMode) -> Unit = remember(tabKey, store) {
        { next ->
            mode = next
            store.saveTabViewType(tabKey, next.name)
        }
    }
    return mode to onSelect
}

@Composable
fun TradingViewModeSwitcherBar(
    selectedMode: TradingViewDisplayMode,
    onSelectMode: (TradingViewDisplayMode) -> Unit,
    tabKey: String,
    modifier: Modifier = Modifier
) {
    val marketColors = LocalMarketColors.current
    Surface(
        shape = RoundedCornerShape(9.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
        border = BorderStroke(0.75.dp, marketColors.cardBorder),
        modifier = modifier
            .fillMaxWidth()
            .testTag("${tabKey}_view_mode_switcher")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(2.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TradingViewDisplayMode.entries.forEach { mode ->
                val isSelected = selectedMode == mode
                val icon = when (mode) {
                    TradingViewDisplayMode.CARDS -> Icons.Rounded.ViewAgenda
                    TradingViewDisplayMode.TABLE -> Icons.Rounded.TableChart
                    TradingViewDisplayMode.CHARTS -> Icons.Rounded.ShowChart
                    TradingViewDisplayMode.HEATMAP -> Icons.Rounded.GridView
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                    modifier = Modifier
                        .weight(1f)
                        .height(30.dp)
                        .clip(RoundedCornerShape(7.dp))
                        .background(
                            if (isSelected) MaterialTheme.colorScheme.primary else Color.Transparent
                        )
                        .clickable(role = Role.Tab) { onSelectMode(mode) }
                        .semantics { selected = isSelected }
                        .testTag("${tabKey}_mode_${mode.name.lowercase(Locale.US)}")
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = "${mode.label} view",
                        tint = if (isSelected) MaterialTheme.colorScheme.onPrimary else marketColors.subtleText,
                        modifier = Modifier.size(13.dp)
                    )
                    Spacer(modifier = Modifier.width(3.dp))
                    Text(
                        text = mode.label,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 10.5.sp,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                        ),
                        color = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }
    }
}

private enum class CompactTableSortCol(val label: String) {
    SYMBOL("Symbol"),
    LTP("LTP"),
    CHG("1D%"),
    PNL("P&L%"),
    TS("TS"),
    FS("FS"),
    RS("RS"),
    F_PCT("F%"),
    SS("SS"),
    MS("MS")
}

/**
 * Mode 1: Compact sticky-left Symbol Table with synchronized horizontally scrollable metric columns
 * (`LTP`, `1D %`, `P&L%` for Portfolio, `TS`, `FS`, `RS`, `F%`, `SS`, `MS`) and tap-to-sort headers.
 */
@Composable
fun TradingViewCompactTable(
    items: List<MultiModeStockItem>,
    isPortfolio: Boolean,
    onStockClick: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val marketColors = LocalMarketColors.current
    val horizontalScrollState = rememberScrollState()
    val listState = rememberLazyListState()
    var sortCol by rememberSaveable { mutableStateOf(CompactTableSortCol.CHG) }
    var sortAsc by rememberSaveable { mutableStateOf(false) }

    val sortedItems = remember(items, sortCol, sortAsc) {
        val unique = items.distinctBy { it.symbol }
        val base: Comparator<MultiModeStockItem> = when (sortCol) {
            CompactTableSortCol.SYMBOL -> compareBy { it.ticker.uppercase(Locale.US) }
            CompactTableSortCol.LTP -> compareBy { it.ltp }
            CompactTableSortCol.CHG -> compareBy { it.changePct }
            CompactTableSortCol.PNL -> compareBy { it.pnlPct ?: Double.NEGATIVE_INFINITY }
            CompactTableSortCol.TS -> compareBy { it.ts }
            CompactTableSortCol.FS -> compareBy { it.fs }
            CompactTableSortCol.RS -> compareBy { it.rs ?: Int.MIN_VALUE }
            CompactTableSortCol.F_PCT -> compareBy { it.fPct ?: Double.NEGATIVE_INFINITY }
            CompactTableSortCol.SS -> compareBy { it.ss ?: Int.MIN_VALUE }
            CompactTableSortCol.MS -> compareBy { it.ms ?: Int.MIN_VALUE }
        }
        val finalComp = if (sortAsc) base else base.reversed()
        unique.sortedWith(finalComp)
    }

    fun onTapHeader(col: CompactTableSortCol) {
        if (sortCol == col) {
            sortAsc = !sortAsc
        } else {
            sortCol = col
            sortAsc = col == CompactTableSortCol.SYMBOL
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .testTag("tv_compact_table")
    ) {
        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
            border = BorderStroke(0.75.dp, marketColors.cardBorder)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 7.dp, horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .width(96.dp)
                        .clickable { onTapHeader(CompactTableSortCol.SYMBOL) }
                ) {
                    Text(
                        text = "Symbol",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp, fontWeight = FontWeight.Bold),
                        color = if (sortCol == CompactTableSortCol.SYMBOL) MaterialTheme.colorScheme.primary else marketColors.subtleText
                    )
                    if (sortCol == CompactTableSortCol.SYMBOL) {
                        Icon(
                            imageVector = if (sortAsc) Icons.Rounded.ArrowDropUp else Icons.Rounded.ArrowDropDown,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .horizontalScroll(horizontalScrollState),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CompactSortHeader("LTP", 70.dp, sortCol == CompactTableSortCol.LTP, sortAsc) { onTapHeader(CompactTableSortCol.LTP) }
                    CompactSortHeader("1D%", 64.dp, sortCol == CompactTableSortCol.CHG, sortAsc) { onTapHeader(CompactTableSortCol.CHG) }
                    if (isPortfolio) {
                        CompactSortHeader("P&L%", 64.dp, sortCol == CompactTableSortCol.PNL, sortAsc) { onTapHeader(CompactTableSortCol.PNL) }
                    }
                    CompactSortHeader("TS", 44.dp, sortCol == CompactTableSortCol.TS, sortAsc) { onTapHeader(CompactTableSortCol.TS) }
                    CompactSortHeader("FS", 44.dp, sortCol == CompactTableSortCol.FS, sortAsc) { onTapHeader(CompactTableSortCol.FS) }
                    CompactSortHeader("RS", 44.dp, sortCol == CompactTableSortCol.RS, sortAsc) { onTapHeader(CompactTableSortCol.RS) }
                    CompactSortHeader("F%", 54.dp, sortCol == CompactTableSortCol.F_PCT, sortAsc) { onTapHeader(CompactTableSortCol.F_PCT) }
                    CompactSortHeader("SS", 44.dp, sortCol == CompactTableSortCol.SS, sortAsc) { onTapHeader(CompactTableSortCol.SS) }
                    CompactSortHeader("MS", 44.dp, sortCol == CompactTableSortCol.MS, sortAsc) { onTapHeader(CompactTableSortCol.MS) }
                }
            }
        }

        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 14.dp)
        ) {
            items(
                items = sortedItems,
                key = { it.symbol },
                contentType = { "tv_table_row" }
            ) { item ->
                val dayPos = item.changePct >= 0.0
                val dayColor = if (dayPos) marketColors.gain else marketColors.loss
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onStockClick(item.symbol) }
                        .background(MaterialTheme.colorScheme.surface)
                        .padding(vertical = 8.dp, horizontal = 8.dp)
                        .testTag("tv_table_row_${item.ticker}"),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.width(96.dp)) {
                        Text(
                            text = item.ticker,
                            style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.5.sp, fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = item.exchange,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                            color = marketColors.subtleText,
                            maxLines = 1
                        )
                    }
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .horizontalScroll(horizontalScrollState),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CompactValueCell(
                            text = if (item.ltp > 0.0) "₹${Formatters.formatNumber(item.ltp)}" else "—",
                            width = 70.dp,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        CompactValueCell(
                            text = Formatters.formatSignedPercent(item.changePct),
                            width = 64.dp,
                            color = dayColor
                        )
                        if (isPortfolio) {
                            val pnl = item.pnlPct ?: 0.0
                            CompactValueCell(
                                text = Formatters.formatSignedPercent(pnl),
                                width = 64.dp,
                                color = if (pnl >= 0.0) marketColors.gain else marketColors.loss
                            )
                        }
                        CompactValueCell(item.ts.toString(), 44.dp, compactScoreColor(item.ts, marketColors))
                        CompactValueCell(item.fs.toString(), 44.dp, compactScoreColor(item.fs, marketColors))
                        CompactValueCell(
                            text = item.rs?.toString() ?: "—",
                            width = 44.dp,
                            color = item.rs?.let { compactScoreColor(it, marketColors) } ?: marketColors.subtleText
                        )
                        CompactValueCell(
                            text = item.fPct?.let { Formatters.formatSignedPercent(it) } ?: "—",
                            width = 54.dp,
                            color = when {
                                item.fPct == null -> marketColors.subtleText
                                item.fPct >= 0.0 -> marketColors.gain
                                else -> marketColors.loss
                            }
                        )
                        CompactValueCell(
                            text = item.ss?.toString() ?: "—",
                            width = 44.dp,
                            color = item.ss?.let { compactScoreColor(it, marketColors) } ?: marketColors.subtleText
                        )
                        CompactValueCell(
                            text = item.ms?.toString() ?: "—",
                            width = 44.dp,
                            color = item.ms?.let { compactScoreColor(it, marketColors) } ?: marketColors.subtleText
                        )
                    }
                }
                HorizontalDivider(thickness = 0.5.dp, color = marketColors.cardBorder.copy(alpha = 0.45f))
            }
        }
    }
}

@Composable
private fun CompactSortHeader(
    label: String,
    width: Dp,
    active: Boolean,
    ascending: Boolean,
    onClick: () -> Unit
) {
    Row(
        horizontalArrangement = Arrangement.End,
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .width(width)
            .clickable(onClick = onClick)
            .padding(end = 4.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp, fontWeight = FontWeight.Bold),
            color = if (active) MaterialTheme.colorScheme.primary else LocalMarketColors.current.subtleText,
            textAlign = TextAlign.End,
            maxLines = 1
        )
        if (active) {
            Icon(
                imageVector = if (ascending) Icons.Rounded.ArrowDropUp else Icons.Rounded.ArrowDropDown,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(13.dp)
            )
        }
    }
}

@Composable
private fun CompactValueCell(
    text: String,
    width: Dp,
    color: Color
) {
    Text(
        text = text,
        style = TabularPriceStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
        color = color,
        textAlign = TextAlign.End,
        maxLines = 1,
        modifier = Modifier
            .width(width)
            .padding(end = 6.dp)
    )
}

private fun compactScoreColor(score: Int, marketColors: com.example.ui.theme.MarketColors): Color = when {
    score >= 65 -> marketColors.gain
    score >= 45 -> marketColors.signalAmber
    else -> marketColors.loss
}

private data class CachedChartSeries(
    val candles: List<OhlcCandle>,
    val ema50: List<Double?> = emptyList(),
    val ema200: List<Double?> = emptyList()
)

private fun computeEmaOverlaySeries(
    candles: List<OhlcCandle>,
    period: Int
): List<Double?> {
    val n = candles.size
    if (n < 2 || period <= 0) return List(n) { null }
    val out = arrayOfNulls<Double>(n)
    val k = 2.0 / (period + 1.0)
    if (n >= period) {
        var sum = 0.0
        for (i in 0 until period) {
            sum += candles[i].close
        }
        var ema = sum / period
        out[period - 1] = ema
        for (i in period until n) {
            ema = candles[i].close * k + ema * (1.0 - k)
            out[i] = ema
        }
    } else if (n >= 5) {
        // Progressive EMA warmup when fewer than `period` bars exist (e.g. recent IPO / short feed)
        var ema = candles[0].close
        out[0] = ema
        for (i in 1 until n) {
            ema = candles[i].close * k + ema * (1.0 - k)
            out[i] = ema
        }
    }
    return out.toList()
}

private fun buildCachedChartSeries(
    rawCandles: List<OhlcCandle>,
    includeEma50And200: Boolean,
    visibleCount: Int = 70
): CachedChartSeries {
    val valid = rawCandles.filter {
        it.open.isFinite() && it.high.isFinite() && it.low.isFinite() && it.close.isFinite() && it.high >= it.low
    }
    if (valid.isEmpty()) return CachedChartSeries(emptyList())
    val visibleStart = (valid.size - visibleCount).coerceAtLeast(0)
    val visibleCandles = valid.subList(visibleStart, valid.size)
    if (!includeEma50And200) {
        return CachedChartSeries(candles = visibleCandles)
    }
    val fullEma50 = computeEmaOverlaySeries(valid, 50)
    val fullEma200 = computeEmaOverlaySeries(valid, 200)
    return CachedChartSeries(
        candles = visibleCandles,
        ema50 = fullEma50.subList(visibleStart, valid.size),
        ema200 = fullEma200.subList(visibleStart, valid.size)
    )
}

/**
 * Mode 2: Edge-to-Edge Live Wide Charts View (`Candle` | `Line` | `Area` + `5m`, `15m`, `30m`, `1h`, `1D`).
 * Fetches real live OHLCV candles from [MarketRepository] asynchronously ONLY for stocks currently
 * visible in the LazyColumn viewport so scrolling stays 60fps smooth with 100% live market data.
 */
@Composable
fun TradingViewWideChartsList(
    items: List<MultiModeStockItem>,
    marketRepository: MarketRepository?,
    onStockClick: (String) -> Unit,
    showEma50And200: Boolean = false,
    modifier: Modifier = Modifier
) {
    val marketColors = LocalMarketColors.current
    val uniqueItems = remember(items) { items.distinctBy { it.symbol } }
    val listState = rememberLazyListState()
    var chartType by rememberSaveable { mutableStateOf(MultiChartDrawType.CANDLE) }
    var selectedTf by rememberSaveable { mutableStateOf(MultiChartTimeframeOption.M15) }

    // Cache fetched live candles + aligned EMA 50/200 series keyed by "SYMBOL|TF|EMA"
    val candlesCache = remember { mutableStateMapOf<String, CachedChartSeries>() }
    val fetchSemaphore = remember { Semaphore(3) }

    // Fetch real live OHLCV candles strictly for visible viewport items (+ 2 prefetch buffer)
    LaunchedEffect(uniqueItems, selectedTf, marketRepository, showEma50And200) {
        if (marketRepository == null || uniqueItems.isEmpty()) return@LaunchedEffect
        val targetPeriod = if (showEma50And200) selectedTf.emaPeriod else selectedTf.period
        snapshotFlow {
            val info = listState.layoutInfo
            val first = (info.visibleItemsInfo.firstOrNull()?.index ?: 0).coerceAtLeast(0)
            val last = (info.visibleItemsInfo.lastOrNull()?.index ?: minOf(5, uniqueItems.lastIndex))
                .plus(2)
                .coerceAtMost(uniqueItems.lastIndex)
            first..last
        }
            .distinctUntilChanged()
            .collect { range ->
                val toFetch = ArrayList<String>()
                for (idx in range) {
                    val item = uniqueItems.getOrNull(idx) ?: continue
                    val cacheKey = "${item.symbol}|${selectedTf.label}|$showEma50And200"
                    if (!candlesCache.containsKey(cacheKey)) {
                        toFetch.add(item.symbol)
                    }
                }
                if (toFetch.isEmpty()) return@collect

                withContext(Dispatchers.IO) {
                    coroutineScope {
                        toFetch.map { sym ->
                            async {
                                fetchSemaphore.withPermit {
                                    val cacheKey = "$sym|${selectedTf.label}|$showEma50And200"
                                    val result = runCatching {
                                        marketRepository.fetchChartForInterval(
                                            symbol = sym,
                                            period = targetPeriod,
                                            interval = selectedTf.interval,
                                            forceRefresh = false
                                        )
                                    }.getOrElse { e ->
                                        if (e is CancellationException) throw e
                                        Result.failure(e)
                                    }
                                    result.onSuccess { data ->
                                        if (data.candles.isNotEmpty()) {
                                            val computed = buildCachedChartSeries(
                                                rawCandles = data.candles,
                                                includeEma50And200 = showEma50And200,
                                                visibleCount = 70
                                            )
                                            withContext(Dispatchers.Main) {
                                                candlesCache[cacheKey] = computed
                                            }
                                        }
                                    }
                                }
                            }
                        }.awaitAll()
                    }
                }
            }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .testTag("tv_wide_charts_container")
    ) {
        // Toolbar: Candle / Line / Area toggle + 5m / 15m / 30m / 1h / 1D timeframe selector
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                MultiChartDrawType.entries.forEach { type ->
                    val active = chartType == type
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                        border = BorderStroke(
                            0.75.dp,
                            if (active) MaterialTheme.colorScheme.primary else marketColors.cardBorder
                        ),
                        modifier = Modifier
                            .clickable { chartType = type }
                            .testTag("tv_chart_type_${type.name.lowercase(Locale.US)}")
                    ) {
                        Text(
                            text = type.label,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 10.sp,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium
                            ),
                            color = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                        )
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                MultiChartTimeframeOption.entries.forEach { tf ->
                    val active = selectedTf == tf
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = if (active) marketColors.gainContainer else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                        border = BorderStroke(
                            0.75.dp,
                            if (active) marketColors.gain else marketColors.cardBorder
                        ),
                        modifier = Modifier
                            .clickable { selectedTf = tf }
                            .testTag("tv_chart_tf_${tf.label.lowercase(Locale.US)}")
                    ) {
                        Text(
                            text = tf.label,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 9.5.sp,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium
                            ),
                            color = if (active) marketColors.gain else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                        )
                    }
                }
            }
        }

        if (showEma50And200) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 2.dp)
                    .testTag("tv_chart_ema_legend"),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(width = 12.dp, height = 2.dp)
                            .background(marketColors.vwapCyan, RoundedCornerShape(1.dp))
                    )
                    Text(
                        text = "EMA 50",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp, fontWeight = FontWeight.SemiBold),
                        color = marketColors.vwapCyan
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(width = 12.dp, height = 2.dp)
                            .background(marketColors.signalAmber, RoundedCornerShape(1.dp))
                    )
                    Text(
                        text = "EMA 200",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp, fontWeight = FontWeight.SemiBold),
                        color = marketColors.signalAmber
                    )
                }
            }
        }

        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .testTag("tv_wide_charts_list"),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            contentPadding = PaddingValues(top = 2.dp, bottom = 14.dp)
        ) {
            items(
                items = uniqueItems,
                key = { it.symbol },
                contentType = { "tv_wide_chart_card" }
            ) { item ->
                val cacheKey = "${item.symbol}|${selectedTf.label}|$showEma50And200"
                val chartSeries = candlesCache[cacheKey] ?: remember(item.symbol, item.initialCandles, showEma50And200) {
                    buildCachedChartSeries(
                        rawCandles = item.initialCandles,
                        includeEma50And200 = showEma50And200,
                        visibleCount = 70
                    )
                }
                val liveCandles = chartSeries.candles
                val isPositive = item.changePct >= 0.0
                val trendColor = if (isPositive) marketColors.gain else marketColors.loss

                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(0.75.dp, marketColors.cardBorder),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onStockClick(item.symbol) }
                        .testTag("tv_wide_chart_card_${item.ticker}")
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        // Compact stock header with Symbol, LTP, %Chg, and TS / FS / RS pills
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(
                                    text = item.ticker,
                                    style = MaterialTheme.typography.titleSmall.copy(fontSize = 13.sp, fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                MiniScoreChip("TS ${item.ts}", compactScoreColor(item.ts, marketColors))
                                MiniScoreChip("FS ${item.fs}", compactScoreColor(item.fs, marketColors))
                                item.rs?.let { rs ->
                                    MiniScoreChip("RS $rs", compactScoreColor(rs, marketColors))
                                }
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = if (item.ltp > 0.0) "₹${Formatters.formatNumber(item.ltp)}" else "—",
                                    style = TabularPriceStyle.copy(fontSize = 12.5.sp, fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = Formatters.formatSignedPercent(item.changePct),
                                    style = TabularPriceStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
                                    color = trendColor
                                )
                            }
                        }

                        if (liveCandles.size >= 2) {
                            WideLiveMiniChartCanvas(
                                candles = liveCandles,
                                ema50 = chartSeries.ema50,
                                ema200 = chartSeries.ema200,
                                chartType = chartType,
                                gainColor = marketColors.gain,
                                lossColor = marketColors.loss,
                                gridColor = marketColors.cardBorder.copy(alpha = 0.35f),
                                trendColor = trendColor,
                                ema50Color = marketColors.vwapCyan,
                                ema200Color = marketColors.signalAmber,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(144.dp)
                            )
                        } else {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(100.dp)
                            ) {
                                Text(
                                    text = "Loading live ${selectedTf.label} candles…",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = marketColors.subtleText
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
private fun MiniScoreChip(text: String, accent: Color) {
    Surface(
        shape = RoundedCornerShape(4.dp),
        color = accent.copy(alpha = 0.14f)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold),
            color = accent,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
        )
    }
}

@Composable
private fun WideLiveMiniChartCanvas(
    candles: List<OhlcCandle>,
    ema50: List<Double?> = emptyList(),
    ema200: List<Double?> = emptyList(),
    chartType: MultiChartDrawType,
    gainColor: Color,
    lossColor: Color,
    gridColor: Color,
    trendColor: Color,
    ema50Color: Color = Color.Unspecified,
    ema200Color: Color = Color.Unspecified,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier.padding(horizontal = 4.dp, vertical = 4.dp)) {
        if (candles.size < 2 || size.width <= 0f || size.height <= 0f) return@Canvas

        var minPrice = Double.POSITIVE_INFINITY
        var maxPrice = Double.NEGATIVE_INFINITY
        for (c in candles) {
            if (!c.low.isFinite() || !c.high.isFinite()) continue
            if (c.low < minPrice) minPrice = c.low
            if (c.high > maxPrice) maxPrice = c.high
        }
        if (!minPrice.isFinite() || !maxPrice.isFinite()) return@Canvas

        for (v in ema50) {
            if (v != null && v.isFinite()) {
                if (v < minPrice) minPrice = v
                if (v > maxPrice) maxPrice = v
            }
        }
        for (v in ema200) {
            if (v != null && v.isFinite()) {
                if (v < minPrice) minPrice = v
                if (v > maxPrice) maxPrice = v
            }
        }

        val span = (maxPrice - minPrice).takeIf { it.isFinite() && it > 1e-6 } ?: 1.0
        val pad = span * 0.06
        val lowBound = minPrice - pad
        val range = (maxPrice + pad) - lowBound

        val w = size.width
        val h = size.height
        val stepX = w / candles.size.toFloat()

        // Subtle horizontal reference grid lines
        for (i in 1..3) {
            val gy = h * (i / 4f)
            drawLine(color = gridColor, start = Offset(0f, gy), end = Offset(w, gy), strokeWidth = 1f)
        }

        fun priceToY(p: Double): Float = (h - (((p - lowBound) / range) * h).toFloat()).coerceIn(0f, h)

        when (chartType) {
            MultiChartDrawType.CANDLE -> {
                val bodyW = (stepX * 0.66f).coerceIn(2f, 16f)
                candles.forEachIndexed { idx, c ->
                    val cx = idx * stepX + stepX / 2f
                    val color = if (c.close >= c.open) gainColor else lossColor
                    drawLine(
                        color = color,
                        start = Offset(cx, priceToY(c.high)),
                        end = Offset(cx, priceToY(c.low)),
                        strokeWidth = 1.4f
                    )
                    val topY = priceToY(maxOf(c.open, c.close))
                    val botY = priceToY(minOf(c.open, c.close))
                    drawRect(
                        color = color,
                        topLeft = Offset(cx - bodyW / 2f, topY),
                        size = Size(bodyW, (botY - topY).coerceAtLeast(1.8f))
                    )
                }
            }
            MultiChartDrawType.LINE, MultiChartDrawType.AREA -> {
                val linePath = Path()
                candles.forEachIndexed { idx, c ->
                    val x = idx * stepX + stepX / 2f
                    val y = priceToY(c.close)
                    if (idx == 0) linePath.moveTo(x, y) else linePath.lineTo(x, y)
                }
                if (chartType == MultiChartDrawType.AREA) {
                    val fillPath = Path().apply {
                        addPath(linePath)
                        lineTo((candles.size - 1) * stepX + stepX / 2f, h)
                        lineTo(stepX / 2f, h)
                        close()
                    }
                    drawPath(
                        path = fillPath,
                        brush = Brush.verticalGradient(
                            colors = listOf(trendColor.copy(alpha = 0.28f), Color.Transparent)
                        )
                    )
                }
                drawPath(path = linePath, color = trendColor, style = Stroke(width = 2.4f))
            }
        }

        fun drawEmaOverlay(series: List<Double?>, color: Color) {
            if (series.size != candles.size || color == Color.Unspecified) return
            val path = Path()
            var started = false
            var pointCount = 0
            for (idx in series.indices) {
                val value = series[idx]
                if (value != null && value.isFinite()) {
                    val x = idx * stepX + stepX / 2f
                    val y = priceToY(value)
                    if (!started) {
                        path.moveTo(x, y)
                        started = true
                    } else {
                        path.lineTo(x, y)
                    }
                    pointCount++
                }
            }
            if (pointCount >= 2) {
                drawPath(path = path, color = color, style = Stroke(width = 1.9f))
            }
        }

        // Overlay EMA 200 first, then EMA 50 on top for crisp Golden/Death Cross visibility
        drawEmaOverlay(ema200, ema200Color)
        drawEmaOverlay(ema50, ema50Color)
    }
}

private enum class HeatmapMetricToggle(val label: String) {
    DAY_CHG("1D %"),
    PNL("P&L %")
}

private enum class HeatmapSizingToggle(val label: String) {
    EQUAL("Equal"),
    VALUE("By Value")
}

/**
 * Mode 3: Compact Color-Coded Heatmap View with deep green-to-red scaling, minimal gaps,
 * optional `1D %` / `P&L %` metric toggle and `Equal` / `By Value` sizing toggle, plus
 * optional collapsible header (`Portfolio Heatmap ▾`) for Portfolio.
 */
@Composable
fun TradingViewCompactHeatmap(
    items: List<MultiModeStockItem>,
    isPortfolio: Boolean,
    collapsibleHeaderTitle: String? = null,
    onStockClick: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val marketColors = LocalMarketColors.current
    var expanded by rememberSaveable("heatmap_expanded_${collapsibleHeaderTitle ?: "main"}") {
        mutableStateOf(true)
    }
    var metricToggle by rememberSaveable {
        mutableStateOf(if (isPortfolio) HeatmapMetricToggle.DAY_CHG else HeatmapMetricToggle.DAY_CHG)
    }
    var sizingToggle by rememberSaveable { mutableStateOf(HeatmapSizingToggle.EQUAL) }

    val sorted = remember(items, metricToggle, isPortfolio) {
        items.distinctBy { it.symbol }.sortedByDescending { item ->
            if (isPortfolio && metricToggle == HeatmapMetricToggle.PNL) {
                item.pnlPct ?: item.changePct
            } else {
                item.changePct
            }
        }
    }

    val maxHoldingVal = remember(sorted) {
        sorted.maxOfOrNull { it.holdingValue }.takeIf { it != null && it > 0.0 } ?: 1.0
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .testTag("tv_compact_heatmap")
    ) {
        if (collapsibleHeaderTitle != null) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(0.75.dp, marketColors.cardBorder),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 3.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(role = Role.Button) { expanded = !expanded }
                        .padding(horizontal = 10.dp, vertical = 7.dp)
                        .testTag("portfolio_heatmap_collapse_toggle"),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.GridView,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "$collapsibleHeaderTitle (${sorted.size})",
                            style = MaterialTheme.typography.titleSmall.copy(fontSize = 12.5.sp, fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    Icon(
                        imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = if (expanded) "Collapse heatmap" else "Expand heatmap",
                        tint = marketColors.subtleText,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        AnimatedVisibility(
            visible = expanded || collapsibleHeaderTitle == null,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut(),
            modifier = Modifier.weight(1f, fill = true)
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                if (isPortfolio) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 3.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            HeatmapMetricToggle.entries.forEach { opt ->
                                val active = metricToggle == opt
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                                    modifier = Modifier.clickable { metricToggle = opt }
                                ) {
                                    Text(
                                        text = opt.label,
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                                        color = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                                    )
                                }
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            HeatmapSizingToggle.entries.forEach { opt ->
                                val active = sizingToggle == opt
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = if (active) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                                    modifier = Modifier.clickable { sizingToggle = opt }
                                ) {
                                    Text(
                                        text = opt.label,
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.SemiBold),
                                        color = if (active) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 102.dp),
                    contentPadding = PaddingValues(start = 6.dp, end = 6.dp, top = 4.dp, bottom = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(
                        items = sorted,
                        key = { it.symbol },
                        contentType = { "tv_heatmap_tile" }
                    ) { item ->
                        val metric = if (isPortfolio && metricToggle == HeatmapMetricToggle.PNL) {
                            item.pnlPct ?: item.changePct
                        } else {
                            item.changePct
                        }
                        val scale = if (isPortfolio && metricToggle == HeatmapMetricToggle.PNL) 18.0 else 5.0
                        val bg = computeHeatmapTileBg(metric, scale, marketColors.gain, marketColors.loss)
                        val tileHeight = if (isPortfolio && sizingToggle == HeatmapSizingToggle.VALUE) {
                            val ratio = (item.holdingValue / maxHoldingVal).coerceIn(0.0, 1.0)
                            (68 + (ratio * 34).toInt()).dp
                        } else {
                            74.dp
                        }

                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(tileHeight)
                                .clip(RoundedCornerShape(6.dp))
                                .background(bg)
                                .clickable { onStockClick(item.symbol) }
                                .padding(horizontal = 4.dp, vertical = 5.dp)
                                .testTag("tv_heatmap_tile_${item.ticker}")
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(
                                    text = item.ticker,
                                    style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.5.sp, fontWeight = FontWeight.Bold),
                                    color = Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = if (item.ltp > 0.0) "₹${Formatters.formatNumber(item.ltp, decimals = 1)}" else "—",
                                    style = TabularPriceStyle.copy(fontSize = 9.5.sp),
                                    color = Color.White.copy(alpha = 0.9f),
                                    maxLines = 1
                                )
                                Text(
                                    text = Formatters.formatSignedPercent(metric),
                                    style = TabularPriceStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.ExtraBold),
                                    color = Color.White,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun computeHeatmapTileBg(pct: Double, maxScale: Double, gain: Color, loss: Color): Color {
    val safePct = if (pct.isFinite()) pct else 0.0
    val intensity = (abs(safePct) / maxScale).coerceIn(0.22, 1.0).toFloat()
    val base = if (safePct >= 0.0) gain else loss
    return base.copy(alpha = 0.45f + 0.50f * intensity)
}
